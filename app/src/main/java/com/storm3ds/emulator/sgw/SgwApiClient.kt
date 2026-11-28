package com.storm3ds.emulator.sgw

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URLDecoder
import java.util.Locale

class SgwHttpDownloadException(
    val httpStatusCode: Int?,
    override val message: String,
) : IOException(message)

object SgwApiClient {

    val PRIMARY_HOSTS = listOf(
        "https://stormgamesworld.ru",
        "https://storm-games.world",
    )

    private const val USER_AGENT = "STORM-3DS/1.13.0 (Android)"
    private const val CACHE_TTL_MS = 10 * 60_000L

    private val REGION_TOKEN_REGEX = Regex("""\[([A-Za-z]{2,4}(?:[,/][A-Za-z]{2,4})*)]""")
    private val KNOWN_REGION_CODES = setOf("EU", "EUR", "US", "USA", "JP", "JPN", "WW", "AU", "KR", "TW", "RU", "RUS", "UK", "FR", "DE", "ES", "IT")
    private val SERIAL_3DS_REGEX = Regex("""\b((?:CTR|KTR)-[A-Z0-9]{1,2}-[A-Z0-9]{3,5})\b""", RegexOption.IGNORE_CASE)
    private val TITLE_ID_HEX_REGEX = Regex("""\b(0004[0-9A-Fa-f]{12})\b""")
    private val DATE_ONLY_REGEX = Regex("""^\d{1,2}\.\d{1,2}\.\d{2,4}$""")
    private val HTML_TAG_REGEX = Regex("""<[^>]+>""")
    private val DASH_SPLIT_REGEX = Regex("\\s*[-\\u2013\\u2014]\\s*")

    private val httpClient: OkHttpClient by lazy {
        SgwSmartDns.createHttpClient(readTimeoutSeconds = 30L)
    }

    private val downloadClient: OkHttpClient by lazy {
        SgwSmartDns.createHttpClient(readTimeoutSeconds = 90L)
    }

    private data class ParsedModTranslation(
        val translator: String = "",
        val translationVersion: String = "",
        val isStormTeam: Boolean = false,
        val modNames: List<String> = emptyList(),
    )

    suspend fun fetchStoreCatalog(
        context: Context,
        forceRefresh: Boolean = false,
    ): List<SgwStoreItem> = withContext(Dispatchers.IO) {
        val catalogGames = mutableListOf<SgwCatalogGame>()
        val translations = mutableListOf<SgwTranslationRelease>()
        var anyPlatformSuccess = false
        var lastError: Throwable? = null

        for (platform in SgwPlatform.entries) {
            runCatching {
                val gamesJson = fetchWithCache(
                    cacheFile = File(context.cacheDir, "sgw_3ds_games_${platform.platformId}.json"),
                    path = "/api/games?platformId=${platform.platformId}",
                    forceRefresh = forceRefresh,
                )
                catalogGames.addAll(parseCatalogGames(gamesJson, platform))
                anyPlatformSuccess = true
            }.onFailure { err ->
                lastError = err
            }

            runCatching {
                val trJson = fetchWithCache(
                    cacheFile = File(context.cacheDir, "sgw_3ds_tr_${platform.platformId}.json"),
                    path = "/api/translations?mode=games&platformId=${platform.platformId}&onlyTranslated=true",
                    forceRefresh = forceRefresh,
                )
                translations.addAll(parseTranslations(trJson, platform))
            }
        }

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
        val trimmed = urlOrPath.trim()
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

    fun expandFallbackUrls(candidateRelativeOrAbsoluteUrls: List<String>): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in candidateRelativeOrAbsoluteUrls) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) continue
            if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
                out.add(trimmed)
                // Also try alternate SGW mirror if URL points to a known SGW host
                for (host in PRIMARY_HOSTS) {
                    val hostNoProto = host.removePrefix("https://").removePrefix("http://")
                    if (trimmed.contains(hostNoProto, ignoreCase = true)) {
                        for (mirrorHost in PRIMARY_HOSTS) {
                            if (!mirrorHost.equals(host, ignoreCase = true)) {
                                val swapped = trimmed.replace(host, mirrorHost, ignoreCase = true)
                                out.add(swapped)
                            }
                        }
                    }
                }
            } else {
                for (host in PRIMARY_HOSTS) {
                    out.add(resolveAbsoluteUrl(trimmed, host))
                }
            }
        }
        return out.toList()
    }

    /**
     * Streams a game ROM or translation archive to [destPartFile] with Range resume and multi-URL fallback.
     * Returns Pair(serverSuggestedFileName, expectedTotalBytes).
     */
    suspend fun downloadFileWithResume(
        relativeOrAbsoluteUrl: String,
        destPartFile: File,
        isCancelled: () -> Boolean,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit,
    ): Pair<String?, Long> = downloadFileWithFallback(
        candidateUrls = listOf(relativeOrAbsoluteUrl),
        destPartFile = destPartFile,
        isCancelled = isCancelled,
        onProgress = onProgress,
    )

    suspend fun downloadFileWithFallback(
        candidateUrls: List<String>,
        destPartFile: File,
        isCancelled: () -> Boolean,
        onProgress: (bytesRead: Long, totalBytes: Long) -> Unit,
    ): Pair<String?, Long> = withContext(Dispatchers.IO) {
        destPartFile.parentFile?.mkdirs()
        val expandedUrls = expandFallbackUrls(candidateUrls)
        if (expandedUrls.isEmpty()) {
            throw SgwHttpDownloadException(null, "Download URL list is empty")
        }

        var lastStatusCode: Int? = null
        var lastErrorMessage = "Download failed"
        var preferred404Message: String? = null

        for ((urlIndex, url) in expandedUrls.withIndex()) {
            if (urlIndex > 0 && destPartFile.exists()) {
                destPartFile.delete()
            }
            var useRange = true
            for (attempt in 0..1) {
                if (isCancelled() || !currentCoroutineContext().isActive) {
                    throw CancellationException("Download cancelled")
                }

                val existingLen = if (useRange && destPartFile.isFile) destPartFile.length() else 0L
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "*/*")
                if (existingLen > 0L) {
                    reqBuilder.header("Range", "bytes=$existingLen-")
                }

                var retryWithoutRange = false
                try {
                    downloadClient.newCall(reqBuilder.build()).execute().use { response ->
                        lastStatusCode = response.code
                        if (response.code == 416) {
                            destPartFile.delete()
                            if (useRange) {
                                useRange = false
                                retryWithoutRange = true
                                return@use
                            }
                            lastErrorMessage = "HTTP 416"
                            return@use
                        }

                        if (!response.isSuccessful && response.code != 206) {
                            val errDetail = extractServerErrorMessage(response.body?.string())
                            val formatted = if (!errDetail.isNullOrBlank()) {
                                "HTTP ${response.code}: $errDetail"
                            } else {
                                "HTTP ${response.code}"
                            }
                            lastErrorMessage = formatted
                            if (response.code == 404 && !errDetail.isNullOrBlank() && preferred404Message == null) {
                                preferred404Message = formatted
                            }
                            return@use
                        }

                        val body = response.body
                        val contentType = (response.header("Content-Type") ?: body.contentType()?.toString())
                            .orEmpty()
                            .lowercase(Locale.ROOT)
                        if (contentType.contains("text/html") || contentType.contains("application/json")) {
                            val errDetail = if (contentType.contains("application/json")) {
                                extractServerErrorMessage(runCatching { body.string() }.getOrNull())
                            } else {
                                null
                            }
                            if (destPartFile.exists()) destPartFile.delete()
                            lastErrorMessage = errDetail ?: "Unexpected response type: $contentType"
                            return@use
                        }

                        val isResuming = response.code == 206 && existingLen > 0L
                        if (!isResuming && destPartFile.exists()) {
                            destPartFile.delete()
                        }

                        val startOffset = if (isResuming) existingLen else 0L
                        val contentLength = body.contentLength()
                        val totalBytes = when {
                            isResuming -> parseTotalBytesFromContentRange(response.header("Content-Range"))
                                ?: if (contentLength > 0L) startOffset + contentLength else -1L
                            contentLength > 0L -> contentLength
                            else -> -1L
                        }
                        val suggestedName = parseContentDispositionFileName(response.header("Content-Disposition"))
                            ?: inferFilenameFromUrl(response.request.url.toString())
                        var currentBytes = startOffset
                        onProgress(currentBytes, totalBytes)

                        val buffer = ByteArray(64 * 1024)
                        RandomAccessFile(destPartFile, "rw").use { raf ->
                            raf.seek(startOffset)
                            body.byteStream().use { input ->
                                while (true) {
                                    if (isCancelled() || !currentCoroutineContext().isActive) {
                                        throw CancellationException("Download cancelled")
                                    }
                                    val read = input.read(buffer)
                                    if (read < 0) break
                                    raf.write(buffer, 0, read)
                                    currentBytes += read
                                    onProgress(currentBytes, totalBytes)
                                }
                            }
                        }

                        if (currentBytes <= 0L) {
                            lastErrorMessage = "Downloaded file is empty"
                            return@use
                        }
                        if (totalBytes > 0L && currentBytes < totalBytes) {
                            lastErrorMessage = "Incomplete download ($currentBytes / $totalBytes bytes)"
                            return@use
                        }
                        return@withContext Pair(suggestedName, currentBytes)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    lastErrorMessage = t.message ?: t::class.java.simpleName
                }

                if (!retryWithoutRange) break
            }
        }

        val finalMessage = preferred404Message ?: lastErrorMessage
        throw SgwHttpDownloadException(lastStatusCode, finalMessage)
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

                val finalTitle = obj.optCleanString("finalTitle")
                val regions = parseRegions(obj, finalTitle)
                val version = SgwVersionComparator.cleanVersionString(obj.optCleanString("version"))
                val codeName = extractCodeName(obj, finalTitle)
                val serialId = extractSerialId(obj, finalTitle)
                val modsInfo = parseModsTranslationInfo(obj.optJSONArray("mods"))
                val fileSizeBytes = obj.optLong("fileSizeBytes", 0L).takeIf { it > 0L }
                    ?: obj.optLong("fileSize", 0L).takeIf { it > 0L }
                    ?: obj.optLong("sizeBytes", 0L)

                add(
                    SgwCatalogGame(
                        id = id,
                        title = siteTitle,
                        correctTitle = obj.optNullableString("correctTitle"),
                        correctTitle2 = obj.optNullableString("correctTitle2"),
                        finalTitle = finalTitle.takeIf { it.isNotBlank() },
                        version = version.takeIf { it.isNotBlank() },
                        codeName = codeName.takeIf { it.isNotBlank() },
                        cover = obj.optNullableString("cover"),
                        size = obj.optNullableString("size"),
                        fileSizeBytes = fileSizeBytes,
                        downloads = obj.optInt("downloads", 0),
                        isRecommended = obj.optBoolean("isRecommended", false),
                        platformId = platform.platformId,
                        platformName = platform.label,
                        developer = obj.optNullableString("developer"),
                        publisher = obj.optNullableString("publisher"),
                        regions = regions,
                        textLangs = obj.optStringList("textLangs"),
                        voiceLangs = obj.optStringList("voiceLangs"),
                        retroachievements = obj.optBoolean("retroachievements", false),
                        serialId = serialId.takeIf { it.isNotBlank() },
                        fileExists = obj.optBoolean("fileExists", false),
                        hasFile = obj.optBoolean("hasFile", false),
                        modNames = modsInfo.modNames,
                        translator = modsInfo.translator.takeIf { it.isNotBlank() },
                        translationVersion = modsInfo.translationVersion.takeIf { it.isNotBlank() },
                        isStormTeam = modsInfo.isStormTeam,
                    ),
                )
            }
        }
    }

    private fun parseTranslations(jsonText: String?, requestedPlatform: SgwPlatform): List<SgwTranslationRelease> {
        if (jsonText.isNullOrBlank()) return emptyList()
        val gamesArr = extractArray(jsonText, "games", "items", "data")
        val releasesOut = mutableListOf<SgwTranslationRelease>()

        for (i in 0 until gamesArr.length()) {
            val g = gamesArr.optJSONObject(i) ?: continue
            val gameId = g.optInt("id", 0)
            val platformId = g.optInt("platformId", requestedPlatform.platformId)
            val platformName = g.optJSONObject("platform")?.optCleanString("name")
                ?.ifBlank { g.optCleanString("platformName") }
                ?: requestedPlatform.label
            val platform = SgwPlatform.fromPlatformIdOrName(platformId, platformName) ?: continue

            val gameTitle = g.optCleanString("title")
                .ifBlank { g.optCleanString("correctTitle") }
                .ifBlank { g.optCleanString("correctTitle2") }
                .ifBlank { g.optCleanString("finalTitle") }
            val gameFinalTitle = g.optCleanString("finalTitle")
            val gameRef = SgwTranslationGameRef(
                id = gameId,
                title = gameTitle,
                correctTitle = g.optNullableString("correctTitle"),
                correctTitle2 = g.optNullableString("correctTitle2"),
                finalTitle = gameFinalTitle.takeIf { it.isNotBlank() },
                serialId = extractSerialId(g, gameFinalTitle).takeIf { it.isNotBlank() },
                codeName = extractCodeName(g, gameFinalTitle).takeIf { it.isNotBlank() },
                cover = g.optNullableString("cover"),
                platformId = platform.platformId,
                platformName = platform.label,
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

                    val rawChangelog = listOf(
                        r.optCleanString("changelog"),
                        r.optCleanString("fixes"),
                        r.optCleanString("notes"),
                        r.optCleanString("description"),
                    ).firstOrNull { it.isNotBlank() }.orEmpty()

                    val progressRaw = when {
                        r.isNull("progress") -> ""
                        else -> r.opt("progress")?.toString()?.trim().orEmpty()
                            .let { if (it.isNotEmpty() && !it.endsWith("%") && it.all(Char::isDigit)) "$it%" else it }
                    }

                    val author = r.optCleanString("author")
                        .ifBlank { r.optCleanString("translator") }
                        .ifBlank { r.optCleanString("team") }
                        .ifBlank { modsInfo.translator }

                    val ver = SgwVersionComparator.cleanVersionString(r.optCleanString("version"))
                        .ifBlank { modsInfo.translationVersion }

                    releasesOut.add(
                        SgwTranslationRelease(
                            id = relId,
                            gameId = r.optInt("gameId", gameId),
                            platformId = platform.platformId,
                            platformName = platform.label,
                            version = ver,
                            internalBuild = r.optInt("internalBuild", 0),
                            gameVersion = SgwVersionComparator.cleanVersionString(
                                r.optCleanString("gameVersion").ifBlank { g.optCleanString("version") },
                            ),
                            translationType = formatTranslationType(r.optCleanString("translationType")),
                            progress = progressRaw,
                            author = author,
                            title = r.optCleanString("title").ifBlank { gameTitle },
                            changelog = stripHtml(rawChangelog),
                            fileUrl = fileUrl,
                            fileName = r.optCleanString("fileName"),
                            fileSize = r.optCleanString("fileSize").ifBlank { g.optCleanString("size") },
                            fileSizeBytes = r.optLong("fileSizeBytes", 0L).takeIf { it > 0L }
                                ?: r.optLong("sizeBytes", 0L),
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
            val translationVersion = SgwVersionComparator.cleanVersionString(
                bestTr?.version?.takeIf { it.isNotBlank() } ?: game.translationVersion.orEmpty(),
            )
            val hasRus = game.textLangs.any { it.contains("RUS", ignoreCase = true) || it.contains("РУС", ignoreCase = true) } ||
                matchedTranslations.isNotEmpty() ||
                resolvedTranslator.isNotBlank() ||
                game.modNames.any { it.contains("RUS", ignoreCase = true) }

            val dlUrls = buildDownloadUrlList(gameId = game.id, translationRelease = bestTr, hasCatalogFile = hasCatalogDownload)

            items.add(
                SgwStoreItem(
                    key = "game_${game.id}",
                    gameId = game.id,
                    title = game.title,
                    rawTitle = game.finalTitle?.takeIf { it.isNotBlank() } ?: game.title,
                    platform = platform,
                    platformName = platform.label,
                    isNew3ds = platform == SgwPlatform.NEW_THREEDS,
                    version = SgwVersionComparator.cleanVersionString(game.version).ifBlank {
                        SgwVersionComparator.cleanVersionString(bestTr?.gameVersion)
                    },
                    codeName = game.codeName.orEmpty(),
                    sizeLabel = game.size?.takeIf { it.isNotBlank() }
                        ?: bestTr?.fileSize.orEmpty(),
                    fileSizeBytes = bestTr?.fileSizeBytes?.takeIf { it > 0L } ?: game.fileSizeBytes,
                    coverUrl = resolveCoverUrl(game.cover),
                    regions = game.regions,
                    textLangs = game.textLangs,
                    hasRetroAchievements = game.retroachievements,
                    serialId = game.serialId.orEmpty(),
                    downloads = game.downloads + matchedTranslations.sumOf { it.downloads },
                    isRecommended = game.isRecommended,
                    catalogGame = game,
                    translations = matchedTranslations,
                    isStandaloneTranslation = !hasCatalogDownload && matchedTranslations.isNotEmpty(),
                    isTranslationRus = hasRus,
                    translator = resolvedTranslator,
                    translationVersion = translationVersion,
                    translationType = bestTr?.translationType.orEmpty(),
                    translationProgress = bestTr?.progress.orEmpty(),
                    translationNotes = bestTr?.changelog.orEmpty(),
                    isStormTeam = isStormTeam,
                    downloadUrls = dlUrls,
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
                ?: "Nintendo 3DS Game"
            val finalTitle = gameRef?.finalTitle?.takeIf { it.isNotBlank() } ?: title
            val translator = best.author
            val isStormTeam = translator.contains("STORM", ignoreCase = true)
            val dlUrls = buildDownloadUrlList(gameId = best.gameId, translationRelease = best, hasCatalogFile = false)

            items.add(
                SgwStoreItem(
                    key = "tr_$groupId",
                    gameId = best.gameId,
                    title = title,
                    rawTitle = finalTitle,
                    platform = platform,
                    platformName = platform.label,
                    isNew3ds = platform == SgwPlatform.NEW_THREEDS,
                    version = SgwVersionComparator.cleanVersionString(best.gameVersion),
                    codeName = gameRef?.codeName.orEmpty(),
                    sizeLabel = best.fileSize,
                    fileSizeBytes = best.fileSizeBytes,
                    coverUrl = resolveCoverUrl(gameRef?.cover),
                    regions = extractRegionsFromTitle(finalTitle),
                    textLangs = listOf("RUS"),
                    hasRetroAchievements = false,
                    serialId = gameRef?.serialId.orEmpty(),
                    downloads = relList.sumOf { it.downloads },
                    isRecommended = false,
                    catalogGame = null,
                    translations = relList,
                    isStandaloneTranslation = true,
                    isTranslationRus = true,
                    translator = translator,
                    translationVersion = SgwVersionComparator.cleanVersionString(best.version),
                    translationType = best.translationType,
                    translationProgress = best.progress,
                    translationNotes = best.changelog,
                    isStormTeam = isStormTeam,
                    downloadUrls = dlUrls,
                ),
            )
        }

        return items.sortedWith(
            compareByDescending<SgwStoreItem> { it.isRecommended }
                .thenByDescending { it.hasRussian }
                .thenByDescending { it.downloads }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
    }

    fun buildDownloadUrlList(
        gameId: Int,
        translationRelease: SgwTranslationRelease?,
        hasCatalogFile: Boolean,
        preferredFormat: String? = null,
    ): List<String> {
        val urls = LinkedHashSet<String>()
        if (translationRelease != null) {
            if (translationRelease.fileUrl.isNotBlank()) urls.add(translationRelease.fileUrl)
            if (translationRelease.id > 0) urls.add("/dl/${translationRelease.id}")
            if (gameId > 0) urls.add("/dl/game/$gameId")
        }
        if (gameId > 0) {
            if (!preferredFormat.isNullOrBlank()) {
                urls.add("/api/games/$gameId/download?format=$preferredFormat")
            }
            if (hasCatalogFile || translationRelease == null) {
                urls.add("/api/games/$gameId/download")
            }
            if (translationRelease == null) {
                urls.add("/dl/game/$gameId")
            } else if (!hasCatalogFile) {
                urls.add("/api/games/$gameId/download")
            }
        }
        return urls.toList()
    }

    private fun parseModsTranslationInfo(modsArr: JSONArray?): ParsedModTranslation {
        if (modsArr == null || modsArr.length() == 0) return ParsedModTranslation()
        val names = mutableListOf<String>()
        var chosenDescription = ""

        for (i in 0 until modsArr.length()) {
            val m = modsArr.optJSONObject(i) ?: continue
            val name = m.optCleanString("name")
            val desc = m.optCleanString("description")
            if (name.isNotBlank()) names.add(name)
            if (desc.isBlank()) continue
            val isPriorityMod = desc.contains("Перевод", ignoreCase = true) ||
                desc.contains("STORM", ignoreCase = true) ||
                name.contains("RUS", ignoreCase = true) ||
                name.contains("MOD", ignoreCase = true)
            if (chosenDescription.isBlank() || isPriorityMod) {
                chosenDescription = desc
                if (desc.contains("STORM", ignoreCase = true)) break
            }
        }

        if (chosenDescription.isBlank()) {
            return ParsedModTranslation(modNames = names)
        }

        var normalized = chosenDescription.trim()
        normalized = normalized.replace(Regex("""^(?:перевод|локализация|русификатор)\s*:\s*""", RegexOption.IGNORE_CASE), "").trim()

        val splitMatch = DASH_SPLIT_REGEX.find(normalized)
        var translator = ""
        var translationVersion = ""

        if (splitMatch != null) {
            translator = normalized.substring(0, splitMatch.range.first).trim()
            val afterDash = normalized.substring(splitMatch.range.last + 1).trim()
            val openParenIdx = afterDash.indexOf('(')
            val beforeParen = (if (openParenIdx >= 0) afterDash.substring(0, openParenIdx) else afterDash).trim()
            val inParen = if (openParenIdx >= 0) {
                val closeIdx = afterDash.indexOf(')', openParenIdx + 1)
                if (closeIdx > openParenIdx) afterDash.substring(openParenIdx + 1, closeIdx).trim() else ""
            } else {
                ""
            }
            translationVersion = when {
                DATE_ONLY_REGEX.matches(beforeParen) && inParen.any(Char::isDigit) ->
                    SgwVersionComparator.cleanVersionString(inParen)
                beforeParen.isNotBlank() && !DATE_ONLY_REGEX.matches(beforeParen) ->
                    SgwVersionComparator.cleanVersionString(beforeParen)
                inParen.any(Char::isDigit) ->
                    SgwVersionComparator.cleanVersionString(inParen)
                else -> ""
            }
        } else {
            val openParenIdx = normalized.indexOf('(')
            if (openParenIdx > 0) {
                translator = normalized.substring(0, openParenIdx).trim()
                val closeIdx = normalized.indexOf(')', openParenIdx + 1)
                val inParen = if (closeIdx > openParenIdx) normalized.substring(openParenIdx + 1, closeIdx).trim() else ""
                if (inParen.any(Char::isDigit)) {
                    translationVersion = SgwVersionComparator.cleanVersionString(inParen)
                }
            } else {
                translator = normalized
            }
        }

        val isStorm = translator.contains("STORM TEAM", ignoreCase = true) ||
            chosenDescription.contains("STORM TEAM", ignoreCase = true)
        return ParsedModTranslation(
            translator = translator,
            translationVersion = translationVersion,
            isStormTeam = isStorm,
            modNames = names,
        )
    }

    private fun parseRegions(obj: JSONObject, finalTitle: String): List<String> {
        val list = obj.optStringList("regions")
        if (list.isNotEmpty()) return list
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
                    found.add(tok)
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

    private fun formatTranslationType(raw: String): String {
        return when (raw.trim().uppercase(Locale.ROOT)) {
            "TEXT_AND_TEXTURES", "TEXT_TEXTURES" -> "Текст и текстуры"
            "FULL" -> "Полный перевод"
            "TEXT" -> "Текст"
            "VOICE" -> "Озвучка"
            else -> raw.trim()
        }
    }

    private fun stripHtml(raw: String): String {
        if (raw.isBlank()) return ""
        return HTML_TAG_REGEX.replace(raw, " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("""\s+"""), " ")
            .trim()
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

    private fun parseContentDispositionFileName(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val utf8Match = Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)
        if (utf8Match != null) {
            return runCatching { URLDecoder.decode(utf8Match.groupValues[1], "UTF-8") }.getOrNull()
        }
        val plainMatch = Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)
        return plainMatch?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
    }

    private fun inferFilenameFromUrl(url: String): String? {
        val tail = url.substringBefore('?').substringAfterLast('/').trim()
        val ext = tail.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return if (ext in setOf("cci", "3ds", "cxi", "cia", "zcci", "z3ds", "3dsx", "zip", "7z", "rar")) tail else null
    }

    private fun parseTotalBytesFromContentRange(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slashIdx = header.lastIndexOf('/')
        if (slashIdx < 0) return null
        return header.substring(slashIdx + 1).trim().toLongOrNull()
    }

    private fun JSONObject.optCleanString(key: String, fallback: String = ""): String {
        if (!has(key) || isNull(key)) return fallback
        val value = optString(key, "").trim()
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
}
