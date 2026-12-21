package com.storm3ds.emulator.sgw

import android.content.Context
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class SgwHttpDownloadException(
    val httpStatusCode: Int?,
    override val message: String,
) : IOException(message)

object SgwApiClient {

    val PRIMARY_HOSTS = listOf(
        "https://stormgamesworld.ru",
        "https://storm-games.world",
    )

    private const val USER_AGENT = "STORM-3DS/1.25.5 (Android)"
    private val TRANSIENT_IMAGE_HTTP_CODES = setOf(408, 429, 500, 502, 503, 504)
    private val LIBRETRO_HOST_PREFIXES = listOf(
        "https://cdn.jsdelivr.net/gh/libretro-thumbnails/",
        "https://fastly.jsdelivr.net/gh/libretro-thumbnails/",
        "https://thumbnails.libretro.com/",
        "https://raw.githubusercontent.com/libretro-thumbnails/",
    )
    private const val CACHE_TTL_MS = 10 * 60_000L

    private val REGION_TOKEN_REGEX = Regex("""\[([A-Za-z]{2,4}(?:[,/][A-Za-z]{2,4})*)]""")
    private val KNOWN_REGION_CODES = setOf(
        "EU", "EUR", "US", "USA", "JP", "JPN", "WW", "AU", "AUS",
        "BR", "BRA", "KR", "KOR", "TW", "CN", "RU", "RUS", "UK", "FR", "DE", "ES", "IT",
    )
    private val SERIAL_3DS_REGEX = Regex("""\b((?:CTR|KTR)-[A-Z0-9]{1,2}-[A-Z0-9]{3,5})\b""", RegexOption.IGNORE_CASE)
    private val TITLE_ID_HEX_REGEX = Regex("""\b(0004[0-9A-Fa-f]{12})\b""")
    private val DATE_DD_MM_YYYY_REGEX = Regex("""\b\d{1,2}\.\d{1,2}\.\d{2,4}\b""")
    private val LEADING_PEREVOD_REGEX = Regex(
        """^\s*(?:Перевод|Озвучка|Локализация|Русификатор)\s*:\s*""",
        RegexOption.IGNORE_CASE,
    )
    private val HTML_LINE_BREAK_REGEX = Regex("""(?i)<\s*(?:br\s*/?|/p|/div|/li)\s*>""")
    private val HTML_LIST_ITEM_REGEX = Regex("""(?i)<\s*li(?:\s[^>]*)?>""")
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val NUMERIC_ENTITY_DEC_REGEX = Regex("""&#(\d+);""")
    private val NUMERIC_ENTITY_HEX_REGEX = Regex("""&#[xX]([0-9A-Fa-f]+);""")
    private val DASH_SPLIT_REGEX = Regex("""\s*[-\u2012\u2013\u2014\u2015]\s*""")

    private val httpClient: OkHttpClient by lazy {
        SgwSmartDns.createHttpClient(readTimeoutSeconds = 30L)
    }

    private val downloadClient: OkHttpClient by lazy {
        SgwSmartDns.createHttpClient(readTimeoutSeconds = 90L)
    }

    val imageHttpClient: OkHttpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 6
        }
        val retryInterceptor = Interceptor { chain ->
            val request = chain.request()
            var lastIo: IOException? = null
            var response: Response? = null
            for (attempt in 0..2) {
                response?.close()
                response = null
                try {
                    val res = chain.proceed(request)
                    if (res.code !in TRANSIENT_IMAGE_HTTP_CODES || attempt == 2) {
                        return@Interceptor res
                    }
                    response = res
                } catch (e: IOException) {
                    lastIo = e
                    if (attempt == 2) throw e
                }
                runCatching { Thread.sleep(150L * (attempt + 1)) }
            }
            response ?: throw (lastIo ?: IOException("Image request failed"))
        }
        SgwSmartDns.createHttpClient(readTimeoutSeconds = 20L)
            .newBuilder()
            .dispatcher(dispatcher)
            .addInterceptor(retryInterceptor)
            .connectTimeout(12, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }

    internal data class ParsedModTranslation(
        val translator: String?,
        val version: String?,
        val rawInfo: String?,
        val isStormTeam: Boolean = false,
        val modNames: List<String> = emptyList(),
    )

    internal data class ModEntryRaw(
        val name: String = "",
        val description: String = "",
        val type: String = "",
        val lang: String = "",
    )

    data class DownloadOutcome(
        val success: Boolean,
        val file: File? = null,
        val suggestedFileName: String? = null,
        val httpStatusCode: Int? = null,
        val errorMessage: String? = null,
    )

    internal fun stripVersionPrefix(raw: String): String {
        return raw.trim().replaceFirst(Regex("""^[vV]+\s*"""), "").trim()
    }

    internal fun stripHtmlTagsAndEntities(raw: String): String {
        if (raw.isBlank()) return ""
        var text = HTML_LINE_BREAK_REGEX.replace(raw, "\n")
        text = HTML_LIST_ITEM_REGEX.replace(text, "- ")
        text = HTML_TAG_REGEX.replace(text, "")
        text = text
            .replace("&nbsp;", " ", ignoreCase = true)
            .replace("&amp;", "&", ignoreCase = true)
            .replace("&lt;", "<", ignoreCase = true)
            .replace("&gt;", ">", ignoreCase = true)
            .replace("&quot;", "\"", ignoreCase = true)
            .replace("&apos;", "'", ignoreCase = true)
            .replace("&#39;", "'")
            .replace("&ndash;", "-", ignoreCase = true)
            .replace("&mdash;", "-", ignoreCase = true)
        text = NUMERIC_ENTITY_DEC_REGEX.replace(text) { match ->
            val code = match.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0x10FFFF) {
                if (code in 0x2012..0x2015) "-" else String(Character.toChars(code))
            } else {
                match.value
            }
        }
        text = NUMERIC_ENTITY_HEX_REGEX.replace(text) { match ->
            val code = match.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0x10FFFF) {
                if (code in 0x2012..0x2015) "-" else String(Character.toChars(code))
            } else {
                match.value
            }
        }
        return text
            .replace(Regex("""[\u2012\u2013\u2014\u2015]"""), "-")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    internal fun parseModsTranslationInfo(modsArray: JSONArray?): ParsedModTranslation {
        if (modsArray == null || modsArray.length() == 0) {
            return ParsedModTranslation(null, null, null)
        }
        val entries = ArrayList<ModEntryRaw>(modsArray.length())
        for (i in 0 until modsArray.length()) {
            val modObj = modsArray.optJSONObject(i) ?: continue
            entries.add(
                ModEntryRaw(
                    name = optCleanStringStatic(modObj, "name"),
                    description = optCleanStringStatic(modObj, "description"),
                    type = optCleanStringStatic(modObj, "type"),
                    lang = optCleanStringStatic(modObj, "lang"),
                ),
            )
        }
        return parseModsTranslationInfo(entries)
    }

    internal fun parseModsTranslationInfo(modsJson: String?): ParsedModTranslation {
        if (modsJson.isNullOrBlank()) return ParsedModTranslation(null, null, null)
        val root = runCatching { JsonParser.parseString(modsJson) }.getOrNull()
            ?: return ParsedModTranslation(null, null, null)
        if (!root.isJsonArray) return ParsedModTranslation(null, null, null)
        val arr = root.asJsonArray
        val entries = ArrayList<ModEntryRaw>(arr.size())
        for (el in arr) {
            if (!el.isJsonObject) continue
            val obj = el.asJsonObject
            fun str(key: String): String {
                val v = obj.get(key) ?: return ""
                if (v.isJsonNull) return ""
                val s = runCatching { v.asString.trim() }.getOrDefault("")
                return if (s.equals("null", ignoreCase = true)) "" else s
            }
            entries.add(
                ModEntryRaw(
                    name = str("name"),
                    description = str("description"),
                    type = str("type"),
                    lang = str("lang"),
                ),
            )
        }
        return parseModsTranslationInfo(entries)
    }

    internal fun parseModsTranslationInfo(entries: List<ModEntryRaw>): ParsedModTranslation {
        if (entries.isEmpty()) {
            return ParsedModTranslation(null, null, null)
        }

        val modNames = entries.mapNotNull { it.name.trim().takeIf { n -> n.isNotBlank() } }
        var legacyStubInfo: String? = null

        // Prefer STORM TEAM or explicit translation/voiceover mods first
        val orderedEntries = entries.sortedByDescending { entry ->
            when {
                entry.description.contains("STORM", ignoreCase = true) -> 3
                entry.description.contains("Перевод", ignoreCase = true) ||
                    entry.description.contains("Озвучка", ignoreCase = true) -> 2
                entry.name.contains("RUS", ignoreCase = true) ||
                    entry.name.contains("MOD", ignoreCase = true) -> 1
                else -> 0
            }
        }

        for (entry in orderedEntries) {
            val name = entry.name.trim()
            val desc = entry.description.trim()
            val type = entry.type.trim()
            val lang = entry.lang.trim()

            val nameRelevant = name.contains("RUS", ignoreCase = true) ||
                name.contains("MOD", ignoreCase = true) ||
                name.contains("Перевод", ignoreCase = true) ||
                name.contains("Озвучка", ignoreCase = true)
            val isLegacyRusStub = lang.equals("RUS", ignoreCase = true) ||
                lang.equals("RU", ignoreCase = true)

            if (!nameRelevant && desc.isBlank() && !isLegacyRusStub) {
                continue
            }

            if (desc.isBlank()) {
                if (isLegacyRusStub || nameRelevant) {
                    val stubLabel = name.ifBlank {
                        listOf(type, lang).filter { it.isNotBlank() }.joinToString(" ")
                    }
                    if (legacyStubInfo == null && stubLabel.isNotBlank()) {
                        legacyStubInfo = stubLabel
                    }
                }
                continue
            }

            val cleaned = LEADING_PEREVOD_REGEX.replace(desc, "").trim()
            if (cleaned.isBlank()) continue

            val splitMatch = DASH_SPLIT_REGEX.find(cleaned)
            if (splitMatch != null) {
                val translator = cleaned.substring(0, splitMatch.range.first).trim().takeIf { it.isNotBlank() }
                val afterSep = cleaned.substring(splitMatch.range.last + 1).trim()
                val openParenIdx = afterSep.indexOf('(')
                val middleText = (if (openParenIdx >= 0) afterSep.substring(0, openParenIdx) else afterSep).trim()
                val parenText = if (openParenIdx >= 0) {
                    afterSep.substring(openParenIdx + 1).substringBefore(')').trim()
                } else {
                    ""
                }

                val version = when {
                    DATE_DD_MM_YYYY_REGEX.containsMatchIn(middleText) -> {
                        stripVersionPrefix(parenText).takeIf { it.isNotBlank() }
                    }
                    middleText.isNotBlank() -> {
                        stripVersionPrefix(middleText).takeIf { it.isNotBlank() }
                    }
                    else -> {
                        stripVersionPrefix(parenText).takeIf { it.isNotBlank() }
                    }
                }
                val isStorm = (translator?.contains("STORM", ignoreCase = true) == true) ||
                    desc.contains("STORM TEAM", ignoreCase = true)
                return ParsedModTranslation(
                    translator = translator,
                    version = version,
                    rawInfo = desc,
                    isStormTeam = isStorm,
                    modNames = modNames,
                )
            }

            val openParenIdx = cleaned.indexOf('(')
            if (openParenIdx >= 0) {
                val translator = cleaned.substring(0, openParenIdx).trim().takeIf { it.isNotBlank() }
                val parenText = cleaned.substring(openParenIdx + 1).substringBefore(')').trim()
                val version = stripVersionPrefix(parenText).takeIf { it.isNotBlank() }
                val isStorm = (translator?.contains("STORM", ignoreCase = true) == true) ||
                    desc.contains("STORM TEAM", ignoreCase = true)
                return ParsedModTranslation(
                    translator = translator,
                    version = version,
                    rawInfo = desc,
                    isStormTeam = isStorm,
                    modNames = modNames,
                )
            }

            val isStorm = cleaned.contains("STORM", ignoreCase = true)
            return ParsedModTranslation(
                translator = cleaned,
                version = null,
                rawInfo = desc,
                isStormTeam = isStorm,
                modNames = modNames,
            )
        }

        if (legacyStubInfo != null) {
            return ParsedModTranslation(
                translator = null,
                version = null,
                rawInfo = legacyStubInfo,
                isStormTeam = false,
                modNames = modNames,
            )
        }

        return ParsedModTranslation(null, null, null, false, modNames)
    }

    private fun resolveDynamicPlatformIds(context: Context, forceRefresh: Boolean): Map<SgwPlatform, Int> {
        val resolved = linkedMapOf<SgwPlatform, Int>()
        for (p in SgwPlatform.entries.filter { it.queryApi && it.platformId > 0 }) {
            if (p.platformId > 0) {
                resolved[p] = p.platformId
            }
        }
        runCatching {
            val platformsJson = fetchWithCache(
                cacheFile = File(context.cacheDir, "sgw_3ds_platforms_all.json"),
                path = "/api/platforms?all=true",
                forceRefresh = forceRefresh,
            )
            val root = platformsJson.trim()
            val arr = when {
                root.startsWith("[") -> JSONArray(root)
                root.startsWith("{") -> {
                    val obj = JSONObject(root)
                    obj.optJSONArray("platforms") ?: obj.optJSONArray("data") ?: JSONArray()
                }
                else -> JSONArray()
            }
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optInt("id", 0)
                val name = item.optCleanString("name")
                if (id > 0 && name.isNotBlank()) {
                    val matched = SgwPlatform.fromPlatformIdOrName(id, name)
                    if (matched != null && resolved[matched] == null) {
                        resolved[matched] = id
                    }
                }
            }
        }
        return resolved
    }

    suspend fun fetchStoreCatalog(
        context: Context,
        forceRefresh: Boolean = false,
    ): List<SgwStoreItem> = withContext(Dispatchers.IO) {
        val catalogGames = mutableListOf<SgwCatalogGame>()
        val perPlatformTranslations = mutableListOf<SgwTranslationRelease>()
        val overviewTranslations = mutableListOf<SgwTranslationRelease>()
        var anyPlatformSuccess = false
        var lastError: Throwable? = null

        val platformIds = resolveDynamicPlatformIds(context, forceRefresh)
        val allowedPlatformIds = platformIds.values.filter { it > 0 }.toSet()

        for ((platform, pid) in platformIds) {
            if (pid <= 0) continue
            runCatching {
                val gamesJson = fetchWithCache(
                    cacheFile = File(context.cacheDir, "sgw_3ds_games_$pid.json"),
                    path = "/api/games?platformId=$pid",
                    forceRefresh = forceRefresh,
                )
                catalogGames.addAll(parseCatalogGames(gamesJson, platform))
                anyPlatformSuccess = true
            }.onFailure { err ->
                lastError = err
            }

            runCatching {
                val trJson = fetchWithCache(
                    cacheFile = File(context.cacheDir, "sgw_3ds_tr_$pid.json"),
                    path = "/api/translations?mode=games&platformId=$pid&onlyTranslated=true",
                    forceRefresh = forceRefresh,
                )
                perPlatformTranslations.addAll(parseTranslations(trJson, platform))
            }
        }

        runCatching {
            val overviewJson = fetchWithCache(
                cacheFile = File(context.cacheDir, "sgw_3ds_tr_overview.json"),
                path = "/api/translations?mode=overview",
                forceRefresh = forceRefresh,
            )
            overviewTranslations.addAll(
                parseTranslations(overviewJson, forcedPlatform = null)
                    .filter { it.platformId in allowedPlatformIds },
            )
        }

        val translations = mergeTranslationReleases(perPlatformTranslations, overviewTranslations)

        if (!anyPlatformSuccess && catalogGames.isEmpty() && translations.isEmpty()) {
            throw (lastError ?: IOException("STORM GAMES WORLD unavailable"))
        }

        buildMergedStoreItems(catalogGames, translations)
    }

    suspend fun fetchDownloadVariants(gameId: Int): List<SgwDownloadVariant> = withContext(Dispatchers.IO) {
        if (gameId <= 0) return@withContext emptyList()
        val body = requestFirstReachable("/api/games/$gameId/download?variants=1") ?: return@withContext emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext emptyList()
        val arr = root.optJSONArray("variants") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    SgwDownloadVariant(
                        format = obj.optCleanString("format"),
                        fileName = obj.optCleanString("fileName"),
                        sizeBytes = obj.optLong("sizeBytes", 0L),
                        downloadUrl = obj.optCleanString("downloadUrl").ifBlank { obj.optCleanString("url") },
                    ),
                )
            }
        }
    }

    fun selectPreferredVariant(variants: List<SgwDownloadVariant>): SgwDownloadVariant? {
        if (variants.isEmpty()) return null
        val priority = listOf("cci", "3ds", "zcci", "z3ds", "cxi", "cia", "zip")
        for (ext in priority) {
            val found = variants.firstOrNull {
                it.format.equals(ext, ignoreCase = true) ||
                    it.fileName.endsWith(".$ext", ignoreCase = true)
            }
            if (found != null) return found
        }
        return variants.firstOrNull()
    }

    fun resolveAbsoluteUrl(urlOrPath: String, host: String = PRIMARY_HOSTS.first()): String {
        val trimmed = urlOrPath.trim().let { u ->
            val qIdx = u.indexOf('?')
            val pathPart = if (qIdx >= 0) u.substring(0, qIdx) else u
            val queryPart = if (qIdx >= 0) u.substring(qIdx) else ""
            pathPart.replace(" ", "%20").replace("[", "%5B").replace("]", "%5D").replace("#", "%23") + queryPart.replace(" ", "%20")
        }
        if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
            return trimmed
        }
        val cleanHost = host.trimEnd('/')
        val cleanPath = if (trimmed.startsWith("/")) trimmed else "/$trimmed"
        return "$cleanHost$cleanPath"
    }

    fun resolveCoverUrl(cover: String?): String? {
        val trimmed = cover?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return null
        return resolveAbsoluteUrl(trimmed)
    }

    fun expandCoverUrls(cover: String?): List<String> {
        val trimmed = cover?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.equals("null", ignoreCase = true)) return emptyList()
        return expandFallbackUrls(listOf(trimmed))
    }

    fun expandFallbackUrls(candidateRelativeOrAbsoluteUrls: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in candidateRelativeOrAbsoluteUrls) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                out.add(trimmed)
                for (host in PRIMARY_HOSTS) {
                    val hostNoProto = host.removePrefix("https://").removePrefix("http://")
                    if (trimmed.contains(hostNoProto, ignoreCase = true)) {
                        for (mirrorHost in PRIMARY_HOSTS) {
                            if (!mirrorHost.equals(host, ignoreCase = true)) {
                                out.add(trimmed.replace(host, mirrorHost, ignoreCase = true))
                            }
                        }
                    }
                }
                expandLibretroMirrorUrl(trimmed).forEach { out.add(it) }
            } else {
                for (host in PRIMARY_HOSTS) {
                    out.add(resolveAbsoluteUrl(trimmed, host))
                }
            }
        }
        return out.toList()
    }

    private fun expandLibretroMirrorUrl(url: String): List<String> {
        val rest = when {
            url.startsWith(LIBRETRO_HOST_PREFIXES[0], ignoreCase = true) ->
                url.substring(LIBRETRO_HOST_PREFIXES[0].length).replace("@master/", "/")
            url.startsWith(LIBRETRO_HOST_PREFIXES[1], ignoreCase = true) ->
                url.substring(LIBRETRO_HOST_PREFIXES[1].length).replace("@master/", "/")
            url.startsWith(LIBRETRO_HOST_PREFIXES[2], ignoreCase = true) ->
                url.substring(LIBRETRO_HOST_PREFIXES[2].length).replace("Nintendo%20-%20", "Nintendo_-_").replace("%20-%20", "_-_")
            url.startsWith(LIBRETRO_HOST_PREFIXES[3], ignoreCase = true) ->
                url.substring(LIBRETRO_HOST_PREFIXES[3].length).replace("/master/", "/")
            else -> return emptyList()
        }
        val slash = rest.indexOf('/')
        if (slash <= 0) return emptyList()
        val repo = rest.substring(0, slash)
        val tail = rest.substring(slash + 1)
        val libretroRepo = repo.replace("_-_", "%20-%20").replace("_", "%20")
        return listOf(
            "https://cdn.jsdelivr.net/gh/libretro-thumbnails/$repo@master/$tail",
            "https://fastly.jsdelivr.net/gh/libretro-thumbnails/$repo@master/$tail",
            "https://thumbnails.libretro.com/$libretroRepo/$tail",
            "https://raw.githubusercontent.com/libretro-thumbnails/$repo/master/$tail",
        )
    }

    suspend fun downloadWithResume(
        candidateUrls: List<String>,
        partFile: File,
        expectedSizeBytes: Long = 0L,
        fallbackFileName: String? = null,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        isCancelled: () -> Boolean,
    ): DownloadOutcome = withContext(Dispatchers.IO) {
        val urls = expandFallbackUrls(candidateUrls)
        if (urls.isEmpty()) {
            return@withContext DownloadOutcome(success = false, errorMessage = "No download URL available")
        }

        var lastError = "Download failed"
        var lastStatus: Int? = null
        var preferred404Message: String? = null
        var all404 = true
        val activeCall = AtomicReference<Call?>(null)
        val completionHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
            activeCall.get()?.cancel()
        }

        try {
            for ((urlIndex, targetUrl) in urls.withIndex()) {
                if (urlIndex > 0 && partFile.exists()) {
                    partFile.delete()
                }
                var useRange = true
                for (attempt in 0..1) {
                    if (isCancelled() || !currentCoroutineContext().isActive) {
                        activeCall.get()?.cancel()
                        return@withContext DownloadOutcome(success = false, errorMessage = "Cancelled by user")
                    }

                    var existingBytes = if (useRange && partFile.isFile) partFile.length() else 0L
                    val reqBuilder = Request.Builder()
                        .url(targetUrl)
                        .header("User-Agent", USER_AGENT)
                        .header("Accept", "*/*")
                        .header("Accept-Encoding", "identity")
                    if (existingBytes > 0L) {
                        reqBuilder.header("Range", "bytes=$existingBytes-")
                    }

                    val call = downloadClient.newCall(reqBuilder.build())
                    activeCall.set(call)
                    if (isCancelled() || !currentCoroutineContext().isActive) {
                        call.cancel()
                        return@withContext DownloadOutcome(success = false, errorMessage = "Cancelled by user")
                    }

                    var retryWithoutRange = false
                    try {
                        call.execute().use { response ->
                            lastStatus = response.code
                            if (response.code != 404) {
                                all404 = false
                            }
                            if (response.code == 416) {
                                partFile.delete()
                                existingBytes = 0L
                                if (useRange) {
                                    useRange = false
                                    retryWithoutRange = true
                                    return@use
                                }
                                lastError = "HTTP 416"
                                return@use
                            }
                            if (!response.isSuccessful && response.code != 206) {
                                val errDetail = extractServerErrorMessage(response.body?.string())
                                val formatted = if (!errDetail.isNullOrBlank()) {
                                    "HTTP ${response.code}: $errDetail"
                                } else {
                                    "HTTP ${response.code}"
                                }
                                lastError = formatted
                                if ((response.code == 404 || response.code == 403 || response.code == 410) && partFile.exists()) {
                                    partFile.delete()
                                }
                                if (response.code == 404 && !errDetail.isNullOrBlank() && preferred404Message == null) {
                                    preferred404Message = formatted
                                }
                                return@use
                            }

                            val body = response.body ?: run {
                                lastError = "Empty response body"
                                return@use
                            }

                            val contentType = (response.header("Content-Type") ?: body.contentType()?.toString())
                                .orEmpty()
                                .lowercase(Locale.ROOT)
                            if (contentType.contains("text/html") || contentType.contains("application/json")) {
                                val errDetail = if (contentType.contains("application/json")) {
                                    extractServerErrorMessage(runCatching { body.string() }.getOrNull())
                                } else {
                                    null
                                }
                                partFile.delete()
                                lastError = errDetail ?: "Unexpected response type: $contentType"
                                return@use
                            }

                            val appendMode = response.code == 206 && existingBytes > 0L
                            if (!appendMode && existingBytes > 0L) {
                                partFile.delete()
                                existingBytes = 0L
                            }

                            val contentLength = body.contentLength()
                            val totalBytes = when {
                                appendMode -> parseTotalBytesFromContentRange(response.header("Content-Range"))
                                    ?: if (contentLength > 0L) existingBytes + contentLength else expectedSizeBytes
                                contentLength > 0L -> contentLength
                                expectedSizeBytes > 0L -> expectedSizeBytes
                                else -> -1L
                            }
                            val dispName = parseFileNameFromHeaders(
                                xFilename = response.header("X-Filename"),
                                contentDisposition = response.header("Content-Disposition"),
                            )
                                ?: fallbackFileName?.trim()?.takeIf { it.isNotBlank() }
                                ?: inferFilenameFromUrl(response.request.url.toString())

                            partFile.parentFile?.mkdirs()
                            body.byteStream().use { input ->
                                FileOutputStream(partFile, appendMode).use { output ->
                                    val buf = ByteArray(64 * 1024)
                                    var copied = existingBytes
                                    onProgress(copied, totalBytes)
                                    while (true) {
                                        if (isCancelled() || !currentCoroutineContext().isActive) {
                                            call.cancel()
                                            throw CancellationException("Cancelled by user")
                                        }
                                        val read = input.read(buf)
                                        if (read < 0) break
                                        output.write(buf, 0, read)
                                        copied += read
                                        onProgress(copied, totalBytes)
                                    }
                                    output.flush()
                                }
                            }

                            val finalLen = partFile.length()
                            if (finalLen <= 0L) {
                                lastError = "Downloaded file is empty"
                                return@use
                            }
                            if (totalBytes > 0L && finalLen < totalBytes) {
                                lastError = "Incomplete download ($finalLen / $totalBytes bytes)"
                                return@use
                            }
                            if (expectedSizeBytes > 0L && finalLen != expectedSizeBytes) {
                                runCatching { partFile.delete() }
                                lastError = "Size mismatch ($finalLen != $expectedSizeBytes bytes)"
                                return@use
                            }

                            return@withContext DownloadOutcome(
                                success = true,
                                file = partFile,
                                suggestedFileName = dispName,
                                httpStatusCode = response.code,
                            )
                        }
                    } catch (e: CancellationException) {
                        call.cancel()
                        return@withContext DownloadOutcome(success = false, errorMessage = "Cancelled by user")
                    } catch (t: Throwable) {
                        all404 = false
                        lastError = t.message ?: t::class.java.simpleName
                        if (isCancelled() || !currentCoroutineContext().isActive) {
                            call.cancel()
                            return@withContext DownloadOutcome(success = false, errorMessage = "Cancelled by user")
                        }
                    } finally {
                        activeCall.compareAndSet(call, null)
                    }

                    if (!retryWithoutRange) break
                }
            }
        } finally {
            completionHandle?.dispose()
        }

        if (all404 && preferred404Message == null) {
            return@withContext DownloadOutcome(
                success = false,
                httpStatusCode = 404,
                errorMessage = "File is missing on server (HTTP 404)",
            )
        }

        DownloadOutcome(
            success = false,
            httpStatusCode = lastStatus,
            errorMessage = preferred404Message ?: lastError,
        )
    }

    suspend fun downloadFileWithFallback(
        candidateUrls: List<String>,
        destPartFile: File,
        isCancelled: () -> Boolean,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit,
    ): Pair<String?, Long> {
        val outcome = downloadWithResume(
            candidateUrls = candidateUrls,
            partFile = destPartFile,
            onProgress = onProgress,
            isCancelled = isCancelled,
        )
        if (!outcome.success) {
            throw SgwHttpDownloadException(outcome.httpStatusCode, outcome.errorMessage ?: "Download failed")
        }
        return outcome.suggestedFileName to destPartFile.length()
    }

    private fun fetchWithCache(cacheFile: File, path: String, forceRefresh: Boolean): String {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cacheFile.isFile && cacheFile.length() > 1L) {
            val ageMs = now - cacheFile.lastModified()
            if (ageMs in 0..CACHE_TTL_MS) {
                val cached = runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull()
                if (!cached.isNullOrBlank()) return cached
            }
        }

        val live = requestFirstReachable(path)
        if (!live.isNullOrBlank()) {
            runCatching { cacheFile.writeText(live, Charsets.UTF_8) }
            return live
        }

        val fallback = if (cacheFile.isFile) runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull() else null
        if (!fallback.isNullOrBlank()) return fallback
        throw IOException("STORM GAMES WORLD unavailable for $path")
    }

    private fun requestFirstReachable(path: String): String? {
        for (host in PRIMARY_HOSTS) {
            val url = resolveAbsoluteUrl(path, host)
            val result = runCatching {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/json")
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body.string()
                    if (body.trimStart().startsWith("<")) return@use null
                    body
                }
            }.getOrNull()
            if (!result.isNullOrBlank()) return result
        }
        return null
    }

    private fun parseCatalogGames(jsonText: String, requestedPlatform: SgwPlatform): List<SgwCatalogGame> {
        val arr = extractArray(jsonText, "games", "items", "data")
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val platformId = obj.optInt("platformId", requestedPlatform.platformId)
                val platformName = obj.optCleanString("platformName")
                    .ifBlank { obj.optJSONObject("platform")?.optCleanString("name").orEmpty() }
                    .ifBlank { requestedPlatform.label }
                val platform = SgwPlatform.fromPlatformIdOrName(platformId, platformName) ?: continue

                val id = obj.optInt("id", 0)
                val siteTitle = obj.optCleanString("title")
                    .ifBlank { obj.optCleanString("correctTitle") }
                    .ifBlank { obj.optCleanString("correctTitle2") }
                    .ifBlank { obj.optCleanString("name") }
                    .ifBlank { obj.optCleanString("finalTitle") }
                if (id <= 0 || siteTitle.isBlank()) continue
                val explicitFileExists = obj.has("fileExists") && !obj.optBoolean("fileExists", true) && !obj.optBoolean("hasFile", false)
                val rawVariantsArr = obj.optJSONArray("variants")
                val variantsExplicitlyEmpty = obj.has("variants") && (rawVariantsArr == null || rawVariantsArr.length() == 0)
                val inlineVariants = buildList {
                    if (rawVariantsArr != null) {
                        for (vIdx in 0 until rawVariantsArr.length()) {
                            val vObj = rawVariantsArr.optJSONObject(vIdx) ?: continue
                            add(
                                SgwDownloadVariant(
                                    format = vObj.optCleanString("format"),
                                    fileName = vObj.optCleanString("fileName"),
                                    sizeBytes = vObj.optLong("sizeBytes", 0L),
                                    downloadUrl = vObj.optCleanString("downloadUrl").ifBlank { vObj.optCleanString("url") },
                                ),
                            )
                        }
                    }
                }
                if (explicitFileExists) continue

                val finalTitle = obj.optCleanString("finalTitle")
                val regions = parseRegions(obj, finalTitle)
                val rawGameVersion = stripVersionPrefix(
                    obj.optCleanString("gameVersion").ifBlank { obj.optCleanString("version") },
                )
                val codeName = extractCodeName(obj, finalTitle)
                val serialId = extractSerialId(obj, finalTitle)
                val modsInfo = parseModsTranslationInfo(obj.optJSONArray("mods"))
                val apiTranslator = obj.optCleanString("translator")
                    .ifBlank { obj.optCleanString("team") }
                    .ifBlank { obj.optCleanString("author") }
                    .takeIf { it.isNotBlank() }
                val translator = apiTranslator ?: modsInfo.translator.orEmpty()
                val transVer = stripVersionPrefix(obj.optCleanString("translationVersion"))
                    .ifBlank { stripVersionPrefix(obj.optCleanString("rusVersion")) }
                    .takeIf { it.isNotBlank() }
                    ?: modsInfo.version.orEmpty()
                val fileSizeBytes = obj.optLong("fileSizeBytes", 0L).takeIf { it > 0L }
                    ?: obj.optLong("fileSize", 0L).takeIf { it > 0L }
                    ?: obj.optLong("sizeBytes", 0L)
                val fileName = obj.optCleanString("fileName")
                    .ifBlank { obj.optCleanString("filename") }
                    .ifBlank { obj.optCleanString("romFileName") }
                    .takeIf { it.isNotBlank() }

                add(
                    SgwCatalogGame(
                        id = id,
                        title = siteTitle,
                        correctTitle = obj.optNullableString("correctTitle"),
                        correctTitle2 = obj.optNullableString("correctTitle2"),
                        finalTitle = finalTitle.takeIf { it.isNotBlank() },
                        version = rawGameVersion.takeIf { it.isNotBlank() },
                        gameVersion = rawGameVersion.takeIf { it.isNotBlank() },
                        codeName = codeName.takeIf { it.isNotBlank() },
                        cover = obj.optNullableString("cover")
                            ?: obj.optNullableString("coverUrl")
                            ?: obj.optNullableString("boxArtUrl"),
                        size = obj.optNullableString("size"),
                        fileSizeBytes = fileSizeBytes,
                        downloads = obj.optInt("downloads", 0),
                        isRecommended = obj.optBoolean("isRecommended", false),
                        platformId = platform.platformId,
                        platformName = platform.label,
                        developer = obj.optNullableString("developer"),
                        publisher = obj.optNullableString("publisher"),
                        franchise = obj.optNullableString("franchise"),
                        releaseDate = formatReleaseDate(obj.optCleanString("releaseDate")),
                        genres = obj.optNamedOrStringList("genres"),
                        playersCount = obj.optNullableString("playersCount"),
                        description = stripHtmlTagsAndEntities(obj.optCleanString("description")).takeIf { it.isNotBlank() },
                        averageRating = obj.optDouble("averageRating", 0.0).takeIf { !it.isNaN() && it > 0.0 },
                        updatedAt = formatReleaseDate(obj.optCleanString("updatedAt")),
                        regions = regions,
                        textLangs = obj.optStringList("textLangs"),
                        voiceLangs = obj.optStringList("voiceLangs"),
                        retroachievements = obj.optBoolean("retroachievements", false),
                        serialId = serialId.takeIf { it.isNotBlank() },
                        fileExists = obj.optBoolean("fileExists", false),
                        hasFile = obj.optBoolean("hasFile", false),
                        modNames = modsInfo.modNames,
                        translator = translator.takeIf { it.isNotBlank() },
                        translationVersion = transVer.takeIf { it.isNotBlank() },
                        isStormTeam = modsInfo.isStormTeam || translator.contains("STORM", ignoreCase = true),
                        md5 = obj.optCleanString("md5").ifBlank { obj.optCleanString("romMd5") }.takeIf { it.isNotBlank() },
                        crc = obj.optCleanString("crc").ifBlank { obj.optCleanString("crc32") }.takeIf { it.isNotBlank() },
                        chdSha1 = obj.optCleanString("chdSha1").ifBlank { obj.optCleanString("chd_sha1") }.ifBlank { obj.optCleanString("sha1") }.ifBlank { obj.optCleanString("romSha1") }.takeIf { it.isNotBlank() },
                        latestVersion = stripVersionPrefix(obj.optCleanString("latestVersion")).takeIf { it.isNotBlank() },
                        latestReleaseId = obj.optInt("latestReleaseId", 0).takeIf { it > 0 },
                        fileName = fileName,
                        variants = inlineVariants,
                        variantsExplicitlyEmpty = variantsExplicitlyEmpty,
                    ),
                )
            }
        }
    }

    private fun parseTranslations(jsonText: String?, forcedPlatform: SgwPlatform?): List<SgwTranslationRelease> {
        if (jsonText.isNullOrBlank()) return emptyList()
        val gamesArr = extractArray(jsonText, "translatedGames", "games", "items", "data")
        val releasesOut = mutableListOf<SgwTranslationRelease>()

        for (i in 0 until gamesArr.length()) {
            val g = gamesArr.optJSONObject(i) ?: continue
            val gameId = g.optInt("id", 0)
            val platformId = g.optInt("platformId", forcedPlatform?.platformId ?: 0)
            val platformName = g.optJSONObject("platform")?.optCleanString("name")
                ?.ifBlank { g.optCleanString("platformName") }
                ?: forcedPlatform?.label.orEmpty()
            val platform = forcedPlatform ?: SgwPlatform.fromPlatformIdOrName(platformId, platformName) ?: continue

            val gameTitle = g.optCleanString("title")
                .ifBlank { g.optCleanString("correctTitle") }
                .ifBlank { g.optCleanString("correctTitle2") }
                .ifBlank { g.optCleanString("name") }
                .ifBlank { g.optCleanString("finalTitle") }
            val gameFinalTitle = g.optCleanString("finalTitle").ifBlank { gameTitle }
            val gameRegions = parseRegions(g, gameFinalTitle)
            val baseGameVersion = stripVersionPrefix(
                g.optCleanString("gameVersion").ifBlank { g.optCleanString("version") },
            )
            val gameRef = SgwTranslationGameRef(
                id = gameId,
                title = gameTitle,
                correctTitle = g.optNullableString("correctTitle"),
                correctTitle2 = g.optNullableString("correctTitle2"),
                finalTitle = gameFinalTitle.takeIf { it.isNotBlank() },
                serialId = extractSerialId(g, gameFinalTitle).takeIf { it.isNotBlank() },
                codeName = extractCodeName(g, gameFinalTitle).takeIf { it.isNotBlank() },
                cover = g.optNullableString("cover")
                    ?: g.optNullableString("coverUrl")
                    ?: g.optNullableString("boxArtUrl"),
                platformId = platform.platformId,
                platformName = platform.label,
                version = baseGameVersion.takeIf { it.isNotBlank() },
                gameVersion = baseGameVersion.takeIf { it.isNotBlank() },
                regions = gameRegions,
                developer = g.optNullableString("developer"),
                publisher = g.optNullableString("publisher"),
                franchise = g.optNullableString("franchise"),
                releaseDate = formatReleaseDate(g.optCleanString("releaseDate")),
                genres = g.optNamedOrStringList("genres"),
                playersCount = g.optNullableString("playersCount"),
                description = stripHtmlTagsAndEntities(g.optCleanString("description")).takeIf { it.isNotBlank() },
                textLangs = g.optStringList("textLangs"),
                voiceLangs = g.optStringList("voiceLangs"),
                retroachievements = g.optBoolean("retroachievements", false),
            )

            val modsInfo = parseModsTranslationInfo(g.optJSONArray("mods"))
            val relArr = g.optJSONArray("translationReleases")
            if (relArr != null && relArr.length() > 0) {
                for (rIdx in 0 until relArr.length()) {
                    val r = relArr.optJSONObject(rIdx) ?: continue
                    if (r.optBoolean("isDeleted", false) || r.optCleanString("deletedAt").isNotBlank()) continue
                    val fileUrl = r.optCleanString("fileUrl").ifBlank { r.optCleanString("url") }
                    val relId = r.optInt("id", 0)
                    if (fileUrl.isBlank() && relId <= 0) continue

                    val changelog = stripHtmlTagsAndEntities(r.optCleanString("changelog"))
                    val fixes = stripHtmlTagsAndEntities(r.optCleanString("fixes"))
                    val combinedNotes = listOf(changelog, fixes)
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString("\n")
                        .ifBlank {
                            listOf(
                                stripHtmlTagsAndEntities(r.optCleanString("notes")),
                                stripHtmlTagsAndEntities(r.optCleanString("description")),
                            ).firstOrNull { it.isNotBlank() }.orEmpty()
                        }

                    val progressPercent = parseProgressPercent(r)
                    val progressRaw = progressPercent?.let { "$it%" }
                        ?: r.optCleanString("progress")

                    val author = r.optCleanString("author")
                        .ifBlank { r.optCleanString("translator") }
                        .ifBlank { r.optCleanString("team") }
                        .ifBlank { modsInfo.translator.orEmpty() }

                    val ver = stripVersionPrefix(r.optCleanString("version"))
                        .ifBlank { modsInfo.version.orEmpty() }
                    val relGameVer = stripVersionPrefix(
                        r.optCleanString("gameVersion").ifBlank { baseGameVersion },
                    )
                    val translationType = r.optCleanString("translationType")
                        .ifBlank { r.optCleanString("type") }
                    val relFileName = r.optCleanString("fileName")
                        .ifBlank { r.optCleanString("filename") }
                        .ifBlank { r.optCleanString("romFileName") }
                    val sizeBytes = r.optLong("fileSizeBytes", 0L).takeIf { it > 0L }
                        ?: r.optLong("fileSize", 0L).takeIf { it > 0L }
                        ?: r.optLong("sizeBytes", 0L)

                    releasesOut.add(
                        SgwTranslationRelease(
                            id = relId,
                            gameId = r.optInt("gameId", gameId),
                            platformId = platform.platformId,
                            platformName = platform.label,
                            version = ver,
                            internalBuild = r.optInt("internalBuild", 0),
                            gameVersion = relGameVer,
                            translationType = translationType,
                            progress = progressRaw,
                            progressPercent = progressPercent,
                            author = author,
                            title = r.optCleanString("title").ifBlank { gameTitle },
                            changelog = combinedNotes,
                            fileUrl = fileUrl,
                            fileName = relFileName,
                            fileSize = r.optCleanString("fileSize").ifBlank { g.optCleanString("size") },
                            fileSizeBytes = sizeBytes,
                            md5 = r.optCleanString("md5").ifBlank { r.optCleanString("romMd5") }.ifBlank { g.optCleanString("md5") }.takeIf { it.isNotBlank() },
                            crc = r.optCleanString("crc").ifBlank { r.optCleanString("crc32") }.ifBlank { g.optCleanString("crc") }.takeIf { it.isNotBlank() },
                            chdSha1 = r.optCleanString("chdSha1").ifBlank { r.optCleanString("chd_sha1") }.ifBlank { r.optCleanString("sha1") }.ifBlank { g.optCleanString("chdSha1") }.takeIf { it.isNotBlank() },
                            latestVersion = stripVersionPrefix(r.optCleanString("latestVersion").ifBlank { g.optCleanString("latestVersion") }).takeIf { it.isNotBlank() },
                            latestReleaseId = (r.optInt("latestReleaseId", 0).takeIf { it > 0 } ?: g.optInt("latestReleaseId", 0).takeIf { it > 0 }),
                            downloads = r.optInt("downloads", 0),
                            isCurrent = r.optBoolean("isCurrent", true),
                            isDeleted = false,
                            updatedAt = r.optCleanString("updatedAt").ifBlank { r.optCleanString("createdAt") },
                            game = gameRef,
                        ),
                    )
                }
            }
        }
        return releasesOut
    }

    private fun parseProgressPercent(o: JSONObject): Int? {
        if (!o.has("progress") || o.isNull("progress")) return null
        val raw = o.opt("progress")
        return when (raw) {
            is Number -> raw.toInt().takeIf { it in 0..100 }
            is String -> raw.trim().removeSuffix("%").trim().toIntOrNull()?.takeIf { it in 0..100 }
            else -> null
        }
    }

    private fun buildMergedStoreItems(
        catalogGames: List<SgwCatalogGame>,
        translations: List<SgwTranslationRelease>,
    ): List<SgwStoreItem> {
        val translationsByGameId = translations.groupBy { it.gameId }
        val consumedGameIds = mutableSetOf<Int>()
        val items = mutableListOf<SgwStoreItem>()

        for (game in catalogGames) {
            val platform = SgwPlatform.fromPlatformIdOrName(game.platformId, game.platformName) ?: continue
            val matchedTranslations = translationsByGameId[game.id].orEmpty()
            if (matchedTranslations.isNotEmpty()) {
                consumedGameIds.add(game.id)
            }
            val bestTr = matchedTranslations.maxWithOrNull(
                compareBy<SgwTranslationRelease> { it.isCurrent }
                    .thenComparator { a, b -> SgwVersionComparator.compareVersions(a.version, b.version) }
                    .thenBy { it.internalBuild }
                    .thenBy { it.id },
            )
            val hasCatalogDownload = game.fileExists || game.hasFile
            val translator = when {
                bestTr != null && bestTr.author.isNotBlank() -> bestTr.author
                !game.translator.isNullOrBlank() -> game.translator
                else -> ""
            }
            val isStormTeam = game.isStormTeam ||
                translator.contains("STORM", ignoreCase = true) ||
                bestTr?.author?.contains("STORM", ignoreCase = true) == true
            val resolvedTranslator = if (translator.isBlank() && isStormTeam) "STORM TEAM" else translator
            val translationVersion = stripVersionPrefix(
                bestTr?.latestVersion?.takeIf { it.isNotBlank() }
                    ?: bestTr?.version?.takeIf { it.isNotBlank() }
                    ?: game.latestVersion?.takeIf { it.isNotBlank() }
                    ?: game.translationVersion.orEmpty(),
            )
            val hasTrans = game.textLangs.any { it.contains("RUS", ignoreCase = true) || it.contains("РУС", ignoreCase = true) } ||
                matchedTranslations.isNotEmpty() ||
                resolvedTranslator.isNotBlank() ||
                translationVersion.isNotBlank() ||
                game.modNames.any { it.contains("RUS", ignoreCase = true) }

            val baseGameVersion = stripVersionPrefix(
                game.gameVersion?.takeIf { it.isNotBlank() }
                    ?: game.version?.takeIf { it.isNotBlank() }
                    ?: bestTr?.gameVersion.orEmpty(),
            )

            val preferredCatalogVariant = selectPreferredVariant(game.variants)
            val dlUrls = buildDownloadUrlList(
                gameId = game.id,
                translationRelease = bestTr,
                hasCatalogFile = hasCatalogDownload,
                preferredFormat = preferredCatalogVariant?.format,
                preferredVariantUrl = preferredCatalogVariant?.downloadUrl,
                variants = game.variants,
            )
            val resolvedFileName = bestTr?.fileName?.takeIf { it.isNotBlank() } ?: game.fileName
            val resolvedMd5 = bestTr?.md5 ?: game.md5
            val resolvedCrc = bestTr?.crc ?: game.crc
            val resolvedChdSha1 = bestTr?.chdSha1 ?: game.chdSha1

            items.add(
                SgwStoreItem(
                    key = "game_${game.id}",
                    gameId = game.id,
                    title = game.title,
                    rawTitle = game.finalTitle?.takeIf { it.isNotBlank() } ?: game.title,
                    normalizedTitle = SgwVersionComparator.normalizeGameTitle(game.title),
                    platform = platform,
                    platformName = platform.label,
                    isNew3ds = platform == SgwPlatform.NEW_THREEDS,
                    version = baseGameVersion,
                    gameVersion = baseGameVersion.takeIf { it.isNotBlank() },
                    codeName = game.codeName.orEmpty(),
                    sizeLabel = game.size?.takeIf { it.isNotBlank() } ?: bestTr?.fileSize.orEmpty(),
                    fileSizeBytes = bestTr?.fileSizeBytes?.takeIf { it > 0L } ?: game.fileSizeBytes,
                    coverUrl = resolveCoverUrl(game.cover),
                    developer = game.developer.orEmpty(),
                    publisher = game.publisher.orEmpty(),
                    franchise = game.franchise.orEmpty(),
                    releaseDate = game.releaseDate.orEmpty(),
                    genres = game.genres,
                    playersCount = game.playersCount.orEmpty(),
                    description = game.description.orEmpty(),
                    averageRating = game.averageRating,
                    updatedAt = game.updatedAt.orEmpty().ifBlank { formatReleaseDate(bestTr?.updatedAt.orEmpty()).orEmpty() },
                    regions = game.regions,
                    textLangs = game.textLangs,
                    voiceLangs = game.voiceLangs,
                    hasRetroAchievements = game.retroachievements,
                    serialId = game.serialId.orEmpty(),
                    downloads = game.downloads + matchedTranslations.sumOf { it.downloads },
                    isRecommended = game.isRecommended,
                    catalogGame = game,
                    translations = matchedTranslations,
                    sourceKind = SgwSourceKind.MAIN_CATALOG,
                    isStandaloneTranslation = !hasCatalogDownload && matchedTranslations.isNotEmpty(),
                    hasTranslation = hasTrans,
                    isTranslationRus = hasTrans,
                    translator = resolvedTranslator,
                    translationReleaseId = bestTr?.latestReleaseId?.takeIf { it > 0 } ?: bestTr?.id?.takeIf { it > 0 } ?: game.latestReleaseId?.takeIf { it > 0 },
                    translationVersion = translationVersion,
                    translationType = bestTr?.translationType.orEmpty(),
                    translationProgress = bestTr?.progressPercent,
                    translationNotes = bestTr?.changelog.orEmpty(),
                    isStormTeam = isStormTeam,
                    downloadUrls = dlUrls,
                    md5 = resolvedMd5,
                    crc = resolvedCrc,
                    chdSha1 = resolvedChdSha1,
                    fileName = resolvedFileName,
                ),
            )
        }

        // Standalone /translations entries not present in main platform catalog
        val unconsumedByGameId = translations
            .filter { it.gameId !in consumedGameIds }
            .groupBy { if (it.gameId > 0) it.gameId else -it.id }

        for ((groupId, relList) in unconsumedByGameId) {
            val best = relList.maxWithOrNull(
                compareBy<SgwTranslationRelease> { it.isCurrent }
                    .thenComparator { a, b -> SgwVersionComparator.compareVersions(a.version, b.version) }
                    .thenBy { it.internalBuild }
                    .thenBy { it.id },
            ) ?: continue
            val gameRef = best.game
            val platform = SgwPlatform.fromPlatformIdOrName(best.platformId, best.platformName)
                ?: SgwPlatform.fromPlatformIdOrName(gameRef?.platformId ?: 0, gameRef?.platformName)
                ?: SgwPlatform.THREEDS
            val title = gameRef?.title?.takeIf { it.isNotBlank() }
                ?: gameRef?.correctTitle?.takeIf { it.isNotBlank() }
                ?: best.title.takeIf { it.isNotBlank() }
                ?: "${platform.label} Game"
            val finalTitle = gameRef?.finalTitle?.takeIf { it.isNotBlank() } ?: title
            val translator = best.author
            val isStormTeam = translator.contains("STORM", ignoreCase = true)
            val dlUrls = buildDownloadUrlList(gameId = best.gameId, translationRelease = best, hasCatalogFile = false)
            val baseGameVersion = stripVersionPrefix(
                best.gameVersion.ifBlank { gameRef?.gameVersion ?: gameRef?.version.orEmpty() },
            )
            val regions = gameRef?.regions?.takeIf { it.isNotEmpty() } ?: extractRegionsFromTitle(finalTitle)

            items.add(
                SgwStoreItem(
                    key = "tr_$groupId",
                    gameId = best.gameId,
                    title = title,
                    rawTitle = finalTitle,
                    normalizedTitle = SgwVersionComparator.normalizeGameTitle(title),
                    platform = platform,
                    platformName = platform.label,
                    isNew3ds = platform == SgwPlatform.NEW_THREEDS,
                    version = baseGameVersion,
                    gameVersion = baseGameVersion.takeIf { it.isNotBlank() },
                    codeName = gameRef?.codeName.orEmpty(),
                    sizeLabel = best.fileSize,
                    fileSizeBytes = best.fileSizeBytes,
                    coverUrl = resolveCoverUrl(gameRef?.cover),
                    developer = gameRef?.developer.orEmpty(),
                    publisher = gameRef?.publisher.orEmpty(),
                    franchise = gameRef?.franchise.orEmpty(),
                    releaseDate = gameRef?.releaseDate.orEmpty(),
                    genres = gameRef?.genres.orEmpty(),
                    playersCount = gameRef?.playersCount.orEmpty(),
                    description = gameRef?.description.orEmpty(),
                    updatedAt = formatReleaseDate(best.updatedAt).orEmpty(),
                    regions = regions,
                    textLangs = gameRef?.textLangs?.takeIf { it.isNotEmpty() } ?: listOf("RUS"),
                    voiceLangs = gameRef?.voiceLangs.orEmpty(),
                    hasRetroAchievements = gameRef?.retroachievements == true,
                    serialId = gameRef?.serialId.orEmpty(),
                    downloads = relList.sumOf { it.downloads },
                    isRecommended = false,
                    catalogGame = null,
                    translations = relList,
                    sourceKind = SgwSourceKind.TRANSLATION,
                    isStandaloneTranslation = true,
                    hasTranslation = true,
                    isTranslationRus = true,
                    translator = translator,
                    translationReleaseId = best.id.takeIf { it > 0 },
                    translationVersion = stripVersionPrefix(best.version),
                    translationType = best.translationType,
                    translationProgress = best.progressPercent,
                    translationNotes = best.changelog,
                    isStormTeam = isStormTeam,
                    downloadUrls = dlUrls,
                    md5 = best.md5,
                    crc = best.crc,
                    chdSha1 = best.chdSha1,
                    fileName = best.fileName.takeIf { it.isNotBlank() },
                ),
            )
        }

        return items.sortedWith(
            compareByDescending<SgwStoreItem> { it.isRecommended }
                .thenByDescending { it.hasTranslation }
                .thenByDescending { it.downloads }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
    }

    internal fun readChdV5Sha1(file: File): String? {
        if (!file.isFile || file.length() < 124L) return null
        return runCatching {
            val header = ByteArray(124)
            file.inputStream().use { input ->
                var total = 0
                while (total < header.size) {
                    val r = input.read(header, total, header.size - total)
                    if (r <= 0) break
                    total += r
                }
                if (total < 124) return@runCatching null
            }
            val magic = String(header, 0, 8, Charsets.US_ASCII)
            if (magic != "MComprHD") return@runCatching null
            fun u32be(off: Int): Long =
                ((header[off].toLong() and 0xFFL) shl 24) or
                    ((header[off + 1].toLong() and 0xFFL) shl 16) or
                    ((header[off + 2].toLong() and 0xFFL) shl 8) or
                    (header[off + 3].toLong() and 0xFFL)
            val headerLen = u32be(8)
            val version = u32be(12)
            if (headerLen < 124L || version != 5L) return@runCatching null
            val shaBytes = header.copyOfRange(84, 104)
            if (shaBytes.all { it.toInt() == 0 }) return@runCatching null
            shaBytes.joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    internal fun mergeTranslationReleases(
        perPlatform: List<SgwTranslationRelease>,
        overview: List<SgwTranslationRelease>,
    ): List<SgwTranslationRelease> {
        val merged = LinkedHashMap<String, SgwTranslationRelease>()
        fun keyOf(r: SgwTranslationRelease): String = if (r.id > 0) {
            "id:${r.platformId}:${r.gameId}:${r.id}"
        } else {
            "meta:${r.platformId}:${r.gameId}:${r.author.lowercase(Locale.ROOT)}:${r.version.lowercase(Locale.ROOT)}"
        }
        fun mergePair(primary: SgwTranslationRelease, secondary: SgwTranslationRelease): SgwTranslationRelease {
            return primary.copy(
                version = primary.version.ifBlank { secondary.version },
                latestVersion = primary.latestVersion?.takeIf { it.isNotBlank() } ?: secondary.latestVersion,
                latestReleaseId = primary.latestReleaseId?.takeIf { it > 0 } ?: secondary.latestReleaseId,
                internalBuild = if (primary.internalBuild > 0) primary.internalBuild else secondary.internalBuild,
                gameVersion = primary.gameVersion.ifBlank { secondary.gameVersion },
                translationType = primary.translationType.ifBlank { secondary.translationType },
                progress = primary.progress.ifBlank { secondary.progress },
                progressPercent = primary.progressPercent ?: secondary.progressPercent,
                author = primary.author.ifBlank { secondary.author },
                title = primary.title.ifBlank { secondary.title },
                changelog = primary.changelog.ifBlank { secondary.changelog },
                fileUrl = primary.fileUrl.ifBlank { secondary.fileUrl },
                fileName = primary.fileName.ifBlank { secondary.fileName },
                fileSize = primary.fileSize.ifBlank { secondary.fileSize },
                fileSizeBytes = if (primary.fileSizeBytes > 0L) primary.fileSizeBytes else secondary.fileSizeBytes,
                md5 = primary.md5?.takeIf { it.isNotBlank() } ?: secondary.md5,
                crc = primary.crc?.takeIf { it.isNotBlank() } ?: secondary.crc,
                chdSha1 = primary.chdSha1?.takeIf { it.isNotBlank() } ?: secondary.chdSha1,
                downloads = maxOf(primary.downloads, secondary.downloads),
                updatedAt = primary.updatedAt.ifBlank { secondary.updatedAt },
                game = primary.game ?: secondary.game,
            )
        }
        for (rel in perPlatform + overview) {
            val k = keyOf(rel)
            val existing = merged[k]
            merged[k] = if (existing == null) rel else mergePair(existing, rel)
        }
        return merged.values.toList()
    }

    fun buildDownloadUrlList(
        gameId: Int,
        translationRelease: SgwTranslationRelease?,
        hasCatalogFile: Boolean,
        preferredFormat: String? = null,
        preferredVariantUrl: String? = null,
        variants: List<SgwDownloadVariant> = emptyList(),
    ): List<String> {
        val urls = LinkedHashSet<String>()
        if (translationRelease != null) {
            val relId = translationRelease.latestReleaseId?.takeIf { it > 0 } ?: translationRelease.id
            if (relId > 0) urls.add("/dl/$relId")
            if (translationRelease.fileUrl.isNotBlank()) urls.add(translationRelease.fileUrl)
        }
        if (gameId > 0) {
            urls.add("/dl/game/$gameId")
        }
        if (!preferredVariantUrl.isNullOrBlank()) {
            urls.add(preferredVariantUrl)
        }
        for (v in variants) {
            if (v.downloadUrl.isNotBlank()) urls.add(v.downloadUrl)
        }
        if (gameId > 0) {
            if (!preferredFormat.isNullOrBlank()) {
                urls.add("/api/games/$gameId/download?format=$preferredFormat")
            }
            urls.add("/api/games/$gameId/download")
        }
        return urls.toList()
    }

    internal fun normalizeRegionCode(raw: String): String? {
        val cleaned = raw.trim().uppercase(Locale.ROOT)
        if (cleaned.isEmpty() || cleaned == "NULL" || cleaned == "-") return null
        return when (cleaned) {
            "US", "USA", "U", "США", "UNITED STATES", "AMERICA", "NTSC-U" -> "USA"
            "EU", "EUR", "EUROPE", "E", "ЕВРОПА", "PAL", "UK", "GBR", "GREAT BRITAIN" -> "EUR"
            "JP", "JPN", "JAPAN", "J", "ЯПОНИЯ", "NTSC-J" -> "JPN"
            "RU", "RUS", "RUSSIA", "РОССИЯ", "РФ" -> "RUS"
            "BR", "BRA", "BRAZIL", "БРАЗИЛИЯ" -> "BRA"
            "KR", "KOR", "KOREA", "КОРЕЯ", "SOUTH KOREA" -> "KOR"
            "CN", "CHN", "CHINA", "КИТАЙ" -> "CHN"
            "AU", "AUS", "AUSTRALIA", "АВСТРАЛИЯ" -> "AUS"
            "TW", "TWN", "TAIWAN", "ТАЙВАНЬ" -> "TWN"
            "FR", "FRA", "FRANCE", "ФРАНЦИЯ" -> "FRA"
            "DE", "GER", "DEU", "GERMANY", "ГЕРМАНИЯ" -> "GER"
            "ES", "ESP", "SPA", "SPAIN", "ИСПАНИЯ" -> "SPA"
            "IT", "ITA", "ITALY", "ИТАЛИЯ" -> "ITA"
            "WW", "WLD", "WORLD", "WORLDWIDE", "REGION FREE", "REGION-FREE", "W", "МИР", "ВЕСЬ МИР" -> "WW"
            else -> when {
                "США" in cleaned || "UNITED STATES" in cleaned -> "USA"
                "ЕВРОП" in cleaned || "EUROPE" in cleaned -> "EUR"
                "ЯПОН" in cleaned || "JAPAN" in cleaned -> "JPN"
                "РОССИ" in cleaned || "RUSSIA" in cleaned -> "RUS"
                "КОРЕ" in cleaned || "KOREA" in cleaned -> "KOR"
                "БРАЗИЛ" in cleaned || "BRAZIL" in cleaned -> "BRA"
                "КИТА" in cleaned || "CHINA" in cleaned -> "CHN"
                "АВСТРАЛ" in cleaned || "AUSTRALIA" in cleaned -> "AUS"
                "ТАЙВАН" in cleaned || "TAIWAN" in cleaned -> "TWN"
                "WORLD" in cleaned || "REGION" in cleaned -> "WW"
                else -> cleaned.takeIf { it.length in 2..4 && it.all { ch -> ch in 'A'..'Z' } }
            }
        }
    }

    private fun parseRegions(obj: JSONObject, finalTitle: String): List<String> {
        val list = obj.optStringList("regions")
            .flatMap { it.split(Regex("""[,/|]+""")) }
            .mapNotNull(::normalizeRegionCode)
            .distinct()
        if (list.isNotEmpty()) return list
        val regionLabel = obj.optCleanString("regionLabel")
        if (regionLabel.isNotBlank()) {
            val split = regionLabel.split(Regex("""[,/|]+"""))
                .mapNotNull(::normalizeRegionCode)
                .distinct()
            if (split.isNotEmpty()) return split
        }
        return extractRegionsFromTitle(finalTitle)
    }

    private fun extractRegionsFromTitle(finalTitle: String): List<String> {
        if (finalTitle.isBlank()) return emptyList()
        val found = LinkedHashSet<String>()
        for (match in REGION_TOKEN_REGEX.findAll(finalTitle)) {
            val raw = match.groupValues[1]
            for (part in raw.split(',', '/')) {
                val tok = part.trim().uppercase(Locale.ROOT)
                if (tok in KNOWN_REGION_CODES) {
                    normalizeRegionCode(tok)?.let { found.add(it) }
                }
            }
        }
        return found.toList()
    }

    private fun extractCodeName(obj: JSONObject, finalTitle: String): String {
        val direct = obj.optCleanString("codeName")
        if (direct.isNotBlank() && direct != "-") return direct
        val serialMatch = SERIAL_3DS_REGEX.find(finalTitle)
        return serialMatch?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT).orEmpty()
    }

    private fun extractSerialId(obj: JSONObject, finalTitle: String): String {
        val direct = obj.optCleanString("serialId")
        if (direct.isNotBlank() && direct != "-") return direct
        val hexTid = TITLE_ID_HEX_REGEX.find(finalTitle)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)
        if (!hexTid.isNullOrBlank()) return hexTid
        return SERIAL_3DS_REGEX.find(finalTitle)?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT).orEmpty()
    }

    private fun extractServerErrorMessage(bodyText: String?): String? {
        if (bodyText.isNullOrBlank()) return null
        val trimmed = bodyText.trim()
        if (!trimmed.startsWith("{")) return null
        return runCatching {
            val json = JSONObject(trimmed)
            json.optCleanString("error").ifBlank { json.optCleanString("message") }.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun extractArray(raw: String, vararg keys: String): JSONArray {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) return JSONArray(trimmed)
        if (trimmed.startsWith("{")) {
            val obj = JSONObject(trimmed)
            for (k in keys) {
                val arr = obj.optJSONArray(k)
                if (arr != null) return arr
            }
        }
        return JSONArray()
    }

    internal fun parseFileNameFromHeaders(xFilename: String?, contentDisposition: String?): String? {
        xFilename?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
            val decoded = decodeHeaderFilename(raw)
            if (decoded.isNotBlank()) return decoded
        }
        return parseContentDispositionFilename(contentDisposition)
    }

    internal fun parseContentDispositionFilename(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val extMatch = Regex("""filename\*\s*=\s*(?:[A-Za-z0-9_-]+)?''([^;\r\n]+)""", RegexOption.IGNORE_CASE).find(header)
        if (extMatch != null) {
            val decoded = decodeHeaderFilename(extMatch.groupValues[1])
            if (decoded.isNotBlank()) return decoded
        }
        val quotedMatch = Regex("""filename\s*=\s*"([^"\r\n]+)"""", RegexOption.IGNORE_CASE).find(header)
        if (quotedMatch != null) {
            val decoded = decodeHeaderFilename(quotedMatch.groupValues[1])
            if (decoded.isNotBlank()) return decoded
        }
        val plainMatch = Regex("""filename\s*=\s*([^;\r\n"]+)""", RegexOption.IGNORE_CASE).find(header)
        if (plainMatch != null) {
            val decoded = decodeHeaderFilename(plainMatch.groupValues[1])
            if (decoded.isNotBlank()) return decoded
        }
        return null
    }

    private fun decodeHeaderFilename(raw: String): String {
        val trimmed = raw.trim().trim('"')
        val decoded = if ('%' in trimmed) {
            runCatching { URLDecoder.decode(trimmed.replace("+", "%2B"), "UTF-8") }.getOrDefault(trimmed)
        } else {
            trimmed
        }
        return decoded.substringAfterLast('/').substringAfterLast('\\').trim()
    }

    private fun inferFilenameFromUrl(url: String): String? {
        val tail = url.substringBefore('?').substringAfterLast('/').trim()
        val ext = tail.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return if (ext in setOf("cci", "3ds", "cxi", "cia", "app", "zcci", "z3ds", "zcxi", "zcia", "3dsx", "vb", "vboy", "zip", "7z", "rar")) tail else null
    }

    private fun parseTotalBytesFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slashIdx = header.lastIndexOf('/')
        if (slashIdx < 0) return null
        return header.substring(slashIdx + 1).trim().toLongOrNull()
    }

    private fun JSONObject.optCleanString(key: String, fallback: String = ""): String {
        return optCleanStringStatic(this, key, fallback)
    }

    private fun optCleanStringStatic(obj: JSONObject, key: String, fallback: String = ""): String {
        if (!obj.has(key) || obj.isNull(key)) return fallback
        val value = obj.optString(key, "").trim()
        return if (value.isEmpty() || value.equals("null", ignoreCase = true)) fallback else value
    }

    private fun JSONObject.optNullableString(key: String): String? {
        return optCleanString(key).takeIf { it.isNotEmpty() }
    }

    private fun JSONObject.optStringList(key: String): List<String> {
        val arr = optJSONArray(key) ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val item = arr.optString(i).trim()
                if (item.isNotEmpty() && !item.equals("null", ignoreCase = true)) add(item)
            }
        }
    }

    private fun JSONObject.optNamedOrStringList(key: String): List<String> {
        val arr = optJSONArray(key) ?: return emptyList()
        return buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                val raw = arr.opt(i)
                val label = when (raw) {
                    is JSONObject -> raw.optCleanString("name").ifBlank { raw.optCleanString("title") }
                    is String -> raw.trim()
                    else -> ""
                }
                if (label.isNotEmpty() && !label.equals("null", ignoreCase = true)) add(label)
            }
        }.distinct()
    }

    private fun formatReleaseDate(raw: String): String? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty() || cleaned.equals("null", ignoreCase = true)) return null
        val tIdx = cleaned.indexOf('T')
        return if (tIdx >= 10) cleaned.substring(0, 10) else cleaned
    }
}
