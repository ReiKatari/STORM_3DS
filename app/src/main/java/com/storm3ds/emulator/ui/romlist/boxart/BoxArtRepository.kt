package com.storm3ds.emulator.ui.romlist.boxart

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.sgw.SgwApiClient
import com.storm3ds.emulator.sgw.SgwPlatform
import com.storm3ds.emulator.sgw.SgwSmartDns
import com.storm3ds.emulator.sgw.SgwVersionComparator
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BoxArtRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
) {
    companion object {
        private const val TAG = "BoxArtRepository"
        private const val LIBRETRO_REPO_3DS = "Nintendo_-_Nintendo_3DS"
        private const val LIBRETRO_PATH_3DS = "Nintendo%20-%20Nintendo%203DS"
        private const val LIBRETRO_REPO_NEW_3DS = "Nintendo_-_New_Nintendo_3DS"
        private const val LIBRETRO_PATH_NEW_3DS = "Nintendo%20-%20New%20Nintendo%203DS"
        private const val LIBRETRO_REPO_NDS = "Nintendo_-_Nintendo_DS"
        private const val LIBRETRO_PATH_NDS = "Nintendo%20-%20Nintendo%20DS"
        private const val LIBRETRO_REPO_DSI = "Nintendo_-_Nintendo_DSi"
        private const val LIBRETRO_PATH_DSI = "Nintendo%20-%20Nintendo%20DSi"
        private const val LIBRETRO_REPO_VB = "Nintendo_-_Virtual_Boy"
        private const val LIBRETRO_PATH_VB = "Nintendo%20-%20Virtual%20Boy"
        private const val CDN_BASE_URL_3DS = "https://cdn.jsdelivr.net/gh/libretro-thumbnails/Nintendo_-_Nintendo_3DS@master/Named_Boxarts/"
        private const val FASTLY_BASE_URL_3DS = "https://fastly.jsdelivr.net/gh/libretro-thumbnails/Nintendo_-_Nintendo_3DS@master/Named_Boxarts/"
        private const val LIBRETRO_BASE_URL_3DS = "https://thumbnails.libretro.com/Nintendo%20-%20Nintendo%203DS/Named_Boxarts/"
        private const val RAW_BASE_URL_3DS = "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Nintendo_3DS/master/Named_Boxarts/"
        private const val CDN_BASE_URL_VB = "https://cdn.jsdelivr.net/gh/libretro-thumbnails/Nintendo_-_Virtual_Boy@master/Named_Boxarts/"
        private val LIBRETRO_FOLDERS = listOf("Named_Boxarts", "Named_Titles", "Named_Snaps")
        private const val GITHUB_TREE_API_3DS = "https://api.github.com/repos/libretro-thumbnails/Nintendo_-_Nintendo_3DS/git/trees/master?recursive=1"
        private const val GITHUB_TREE_API_NEW_3DS = "https://api.github.com/repos/libretro-thumbnails/Nintendo_-_Nintendo_3DS/git/trees/master?recursive=1"
        private const val BUNDLED_INDEX_ASSET = "named_boxarts_3ds_index.txt"
        private const val INDEX_MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000
        private const val NO_MATCH = "-"
        private const val INDEX_RETRY_BACKOFF_MS = 10L * 60 * 1000
        private val GAME_TDB_PRODUCT_REGEX = Regex("""(?:CTR|KTR)-[A-Z0-9]-([A-Z0-9]{4})\b""", RegexOption.IGNORE_CASE)
        private val TRANSIENT_HTTP_CODES = setOf(408, 429, 500, 502, 503, 504)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheDir: File by lazy {
        val primary = File(android.os.Environment.getExternalStorageDirectory(), "STORM 3DS/covers/boxart")
        if (runCatching { primary.mkdirs(); primary.exists() && primary.canWrite() }.getOrDefault(false)) {
            primary
        } else {
            File(context.filesDir, "boxart").apply { mkdirs() }
        }
    }
    private val indexFile: File by lazy { File(cacheDir, "named_boxarts_index_v4.txt") }
    private val matchesFile: File by lazy { File(cacheDir, "matches_v3.json") }

    private val mutex = Mutex()
    private val coverResolveSemaphore = Semaphore(6)
    private val memoryCache = ConcurrentHashMap<String, String>()
    private val sgwCoverCache = ConcurrentHashMap<String, List<String>>()
    private val indexLock = Any()
    @Volatile private var indexEntries: List<IndexEntry>? = null
    private val exactIndexMap = HashMap<String, IndexEntry>()
    private val exactIndexMultiMap = HashMap<String, List<IndexEntry>>()
    private val indexDownloadInFlight = AtomicBoolean(false)
    @Volatile private var lastIndexDownloadFailure = 0L
    private var isMatchesLoaded = false
    @Volatile private var isDirty = false
    private val dirtyVersion = AtomicLong(0L)
    private val persistQueued = AtomicBoolean(false)
    private val httpClient by lazy {
        val dispatcher = Dispatcher().apply {
            maxRequests = 24
            maxRequestsPerHost = 6
        }
        val retryInterceptor = Interceptor { chain ->
            val request = chain.request()
            var lastIo: java.io.IOException? = null
            var response: Response? = null
            for (attempt in 0..2) {
                response?.close()
                response = null
                try {
                    val res = chain.proceed(request)
                    if (res.code !in TRANSIENT_HTTP_CODES || attempt == 2) {
                        return@Interceptor res
                    }
                    response = res
                } catch (e: java.io.IOException) {
                    lastIo = e
                    if (attempt == 2) throw e
                }
                runCatching { Thread.sleep(150L * (attempt + 1)) }
            }
            response ?: throw (lastIo ?: java.io.IOException("Cover HTTP request failed"))
        }
        SgwSmartDns.createHttpClient(readTimeoutSeconds = 45L)
            .newBuilder()
            .dispatcher(dispatcher)
            .addInterceptor(retryInterceptor)
            .readTimeout(45, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    private val _coverUpdates = MutableSharedFlow<Pair<String, String?>>(extraBufferCapacity = 32)
    val coverUpdates: SharedFlow<Pair<String, String?>> = _coverUpdates.asSharedFlow()

    private val _indexReady = MutableStateFlow(false)
    val indexReady: StateFlow<Boolean> = _indexReady.asStateFlow()

    sealed interface BoxArtResult {
        data class Found(val url: String) : BoxArtResult
        data object NotFound : BoxArtResult
        data object IndexPending : BoxArtResult
    }

    private data class LibretroRepoSpec(
        val repo: String,
        val libretroPath: String,
    )

    private data class IndexEntry(
        val fullUrl: String,
        val rawFallbackUrl: String,
        val normalized: String,
        val tokens: Set<String>,
        val regionTag: String = "",
        val regionScore: Int = 0,
        val isNew3ds: Boolean = false,
        val repo: String = LIBRETRO_REPO_3DS,
        val libretroPath: String = LIBRETRO_PATH_3DS,
        val encodedFileName: String = "",
    )

    private val sgwCatalogCoverLock = Any()
    @Volatile private var sgwCatalogCoverBySerial: Map<String, String>? = null
    @Volatile private var sgwCatalogCoverByTitle: Map<String, String>? = null

    init {
        scope.launch {
            val oldCacheDir = File(context.filesDir, "boxart")
            if (oldCacheDir.exists()) {
                runCatching {
                    oldCacheDir.copyRecursively(cacheDir, overwrite = false)
                    oldCacheDir.deleteRecursively()
                }
            }
            loadMatches()
            loadIndex()
        }
    }

    fun getSanitizedCoverKey(rom: Rom): String {
        val base = rom.fileName.substringBeforeLast('.').ifBlank { rom.name }.ifBlank { "game" }
        return base.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
    }

    suspend fun migrateCover(oldRom: Rom, newUri: Uri, newFileName: String) = withContext(Dispatchers.IO) {
        runCatching {
            loadMatches()
            val oldKey = oldRom.uri.toString()
            val newKey = newUri.toString()
            val previousUrl = if (oldKey != newKey) memoryCache.remove(oldKey) else memoryCache[oldKey]
            val oldCover = getCustomCoverFile(oldRom)
            if (oldCover != null && oldCover.isFile && oldCover.length() > 0) {
                val newSanitized = newFileName.substringBeforeLast('.').ifBlank { oldRom.name }
                    .replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
                val ext = oldCover.extension.ifBlank { "png" }
                val dest = File(oldCover.parentFile, "$newSanitized.$ext")
                if (dest.absolutePath != oldCover.absolutePath) {
                    oldCover.copyTo(dest, overwrite = true)
                    memoryCache[newKey] = "file://${dest.absolutePath}?t=${dest.lastModified()}"
                    _coverUpdates.emit(newKey to memoryCache[newKey])
                }
            } else if (previousUrl != null && previousUrl != NO_MATCH) {
                memoryCache[newKey] = previousUrl
                _coverUpdates.emit(newKey to previousUrl)
            }
            if (oldKey != newKey) {
                _coverUpdates.emit(oldKey to null)
            }
            schedulePersistMatches()
        }
    }

    fun getCustomCoverFile(rom: Rom): File? {
        val key = getSanitizedCoverKey(rom)
        val primaryDir = File(android.os.Environment.getExternalStorageDirectory(), "STORM 3DS/covers")
        val fallbackDir = File(context.filesDir, "custom_covers")

        val extensions = listOf("png", "jpg", "jpeg", "webp")
        for (ext in extensions) {
            val f = File(primaryDir, "$key.$ext")
            if (f.isFile && f.length() > 0) return f
        }
        for (ext in extensions) {
            val f = File(fallbackDir, "$key.$ext")
            if (f.isFile && f.length() > 0) return f
        }
        return null
    }

    fun hasCustomCover(rom: Rom): Boolean {
        return getCustomCoverFile(rom) != null
    }

    suspend fun saveCustomCover(context: Context, rom: Rom, sourceUri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(sourceUri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return@withContext false

            val origWidth = options.outWidth
            val origHeight = options.outHeight
            if (origWidth <= 0 || origHeight <= 0) return@withContext false

            var inSampleSize = 1
            val maxDimension = 1024
            while (origWidth / inSampleSize > maxDimension * 2 || origHeight / inSampleSize > maxDimension * 2) {
                inSampleSize *= 2
            }

            val decodeOptions = BitmapFactory.Options().apply {
                this.inSampleSize = inSampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bitmap = context.contentResolver.openInputStream(sourceUri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOptions)
            } ?: return@withContext false

            val scaledBitmap = if (bitmap.width > maxDimension || bitmap.height > maxDimension) {
                val ratio = minOf(maxDimension.toFloat() / bitmap.width, maxDimension.toFloat() / bitmap.height)
                val targetW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
                val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
                if (scaled != bitmap) bitmap.recycle()
                scaled
            } else {
                bitmap
            }

            val key = getSanitizedCoverKey(rom)
            val primaryDir = File(android.os.Environment.getExternalStorageDirectory(), "STORM 3DS/covers").apply { mkdirs() }
            val targetFile = if (primaryDir.exists() && primaryDir.canWrite()) {
                File(primaryDir, "$key.png")
            } else {
                val fallbackDir = File(context.filesDir, "custom_covers").apply { mkdirs() }
                File(fallbackDir, "$key.png")
            }

            FileOutputStream(targetFile).use { out ->
                scaledBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.flush()
            }
            scaledBitmap.recycle()

            loadMatches()
            val cacheBustUrl = "file://${targetFile.absolutePath}?t=${targetFile.lastModified()}"
            val romKey = rom.uri.toString()
            memoryCache[romKey] = cacheBustUrl
            schedulePersistMatches()
            _coverUpdates.emit(romKey to cacheBustUrl)
            true
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to save custom cover for ${rom.name}", e)
            false
        }
    }

    suspend fun clearCustomCover(context: Context, rom: Rom): Boolean = withContext(Dispatchers.IO) {
        try {
            val key = getSanitizedCoverKey(rom)
            val primaryDir = File(android.os.Environment.getExternalStorageDirectory(), "STORM 3DS/covers")
            val fallbackDir = File(context.filesDir, "custom_covers")
            val extensions = listOf("png", "jpg", "jpeg", "webp")
            for (ext in extensions) {
                File(primaryDir, "$key.$ext").takeIf { it.exists() }?.delete()
                File(fallbackDir, "$key.$ext").takeIf { it.exists() }?.delete()
            }

            loadMatches()
            val romKey = rom.uri.toString()
            memoryCache.remove(romKey)
            schedulePersistMatches()
            val fallbackUrl = getBoxArtUrl(rom)
            _coverUpdates.emit(romKey to fallbackUrl)
            true
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to clear custom cover for ${rom.name}", e)
            false
        }
    }

    suspend fun getBoxArtUrl(rom: Rom): String? = when (val result = resolveBoxArt(rom)) {
        is BoxArtResult.Found -> result.url
        BoxArtResult.NotFound, BoxArtResult.IndexPending -> null
    }

    suspend fun resolveBoxArt(rom: Rom): BoxArtResult = withContext(Dispatchers.IO) {
        val key = rom.uri.toString()

        // 1. Check for local user custom cover first
        val customCover = getCustomCoverFile(rom)
        if (customCover != null && customCover.exists() && customCover.length() > 0) {
            val customUrl = "file://${customCover.absolutePath}?t=${customCover.lastModified()}"
            memoryCache[key] = customUrl
            return@withContext BoxArtResult.Found(customUrl)
        }

        if (com.storm3ds.emulator.ui.romlist.composables.isVirtualBoyRom(rom)) {
            val vbStem = rom.fileName.substringBeforeLast('.').trim()
            val vbCandidate = when {
                vbStem.isNotBlank() && vbStem.contains('(') -> vbStem
                rom.name.isNotBlank() -> "${rom.name} (USA)"
                else -> vbStem
            }
            if (vbCandidate.isNotBlank()) {
                val vbUrl = "$CDN_BASE_URL_VB${encodeLibretroFilename("$vbCandidate.png")}"
                memoryCache[key] = vbUrl
                return@withContext BoxArtResult.Found(vbUrl)
            }
            val sgwVbFallback = resolveSgwCoverFallback(rom)
            if (sgwVbFallback != null) {
                memoryCache[key] = sgwVbFallback
                return@withContext BoxArtResult.Found(sgwVbFallback)
            }
            return@withContext BoxArtResult.NotFound
        }

        // 2. Instant in-memory check without lock
        val cached = memoryCache[key]
        if (cached != null) {
            return@withContext if (cached == NO_MATCH) BoxArtResult.NotFound else BoxArtResult.Found(cached)
        }

        if (!isMatchesLoaded) {
            loadMatches()
            val stored = memoryCache[key]
            if (stored != null) {
                return@withContext if (stored == NO_MATCH) BoxArtResult.NotFound else BoxArtResult.Found(stored)
            }
        }

        val entries = indexEntries ?: loadIndex()
        if (entries == null) {
            val sgwPendingFallback = resolveSgwCoverFallback(rom)
            if (sgwPendingFallback != null) {
                return@withContext BoxArtResult.Found(sgwPendingFallback)
            }
            return@withContext BoxArtResult.IndexPending
        }

        val candidates = buildList {
            if (rom.name.isNotBlank()) add(rom.name)
            val fileBase = rom.fileName.substringBeforeLast('.')
            if (fileBase.isNotBlank() && fileBase != rom.name) add(fileBase)
            rom.config.customName?.let { if (it.isNotBlank()) add(it) }
        }.filter { it.isNotBlank() }

        val romRegions = SgwVersionComparator.extractRegionsFromRom(
            gameCode = rom.gameCode,
            fileName = rom.fileName,
            name = rom.name,
        ).toList()
        val preferredRegions = mapSgwRegionsToLibretro(romRegions)
        val wantNew3ds = com.storm3ds.emulator.ui.romlist.composables.isNew3dsRom(rom)

        val match = findBestMatch(candidates, entries, preferredRegions, wantNew3ds)
        if (entries.size < 500) {
            if (match != null) return@withContext BoxArtResult.Found(match.fullUrl)
            val sgwFallback = resolveSgwCoverFallback(rom)
            return@withContext if (sgwFallback != null) BoxArtResult.Found(sgwFallback) else BoxArtResult.IndexPending
        }
        val resolvedUrl = match?.fullUrl ?: resolveSgwCoverFallback(rom)
        val matchValue = resolvedUrl ?: NO_MATCH
        memoryCache[key] = matchValue
        schedulePersistMatches()

        if (matchValue == NO_MATCH) BoxArtResult.NotFound else BoxArtResult.Found(matchValue)
    }

    suspend fun getAllCachedMatches(): Map<String, String> = withContext(Dispatchers.IO) {
        if (!isMatchesLoaded) {
            loadMatches()
        }
        memoryCache.filterValues { value ->
            if (value == NO_MATCH) return@filterValues false
            if (value.startsWith("file://", ignoreCase = true)) {
                val path = value.removePrefix("file://").substringBefore('?')
                File(path).let { it.isFile && it.length() > 0 }
            } else {
                true
            }
        }
    }

    private suspend fun loadMatches() {
        if (isMatchesLoaded) return
        mutex.withLock {
            if (isMatchesLoaded) return
            runCatching {
                if (matchesFile.isFile) {
                    val json = JSONObject(matchesFile.readText())
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        memoryCache[k] = json.optString(k, NO_MATCH)
                    }
                }
            }
            isMatchesLoaded = true
        }
    }

    private fun schedulePersistMatches() {
        isDirty = true
        dirtyVersion.incrementAndGet()
        if (!persistQueued.compareAndSet(false, true)) {
            return
        }
        scope.launch {
            var lastWriteSucceeded = true
            try {
                while (isDirty) {
                    delay(750L)
                    val targetVersion = dirtyVersion.get()
                    val wrote = mutex.withLock {
                        runCatching {
                            matchesFile.parentFile?.mkdirs()
                            val json = JSONObject()
                            memoryCache.forEach { (k, v) ->
                                json.put(k, v)
                            }
                            val tmpFile = File(matchesFile.parentFile, "${matchesFile.name}.tmp")
                            tmpFile.writeText(json.toString())
                            if (!tmpFile.renameTo(matchesFile)) {
                                tmpFile.copyTo(matchesFile, overwrite = true)
                                tmpFile.delete()
                            }
                        }.isSuccess
                    }
                    if (wrote) {
                        if (dirtyVersion.get() == targetVersion) {
                            isDirty = false
                        }
                    } else {
                        lastWriteSucceeded = false
                        break
                    }
                }
            } finally {
                persistQueued.set(false)
                if (lastWriteSucceeded && isDirty) {
                    schedulePersistMatches()
                }
            }
        }
    }

    private fun loadIndex(): List<IndexEntry>? {
        indexEntries?.let { return it }

        if (indexFile.isFile) {
            val raw = runCatching { indexFile.readText() }.getOrNull()
            if (raw != null && raw.contains('\t')) {
                val entries = parseIndex(raw)
                if (entries.size >= 500) {
                    indexEntries = entries
                    if (System.currentTimeMillis() - indexFile.lastModified() >= INDEX_MAX_AGE_MS) {
                        scheduleIndexDownload()
                    }
                    return entries
                }
            }
        }

        val bundledRaw = runCatching {
            context.assets.open(BUNDLED_INDEX_ASSET).bufferedReader(Charsets.UTF_8).use { it.readText() }
        }.getOrNull()
        if (!bundledRaw.isNullOrBlank()) {
            val bundledEntries = parseIndex(bundledRaw)
            if (bundledEntries.isNotEmpty()) {
                runCatching {
                    indexFile.parentFile?.mkdirs()
                    indexFile.writeText(bundledRaw, Charsets.UTF_8)
                }
                indexEntries = bundledEntries
                scheduleIndexDownload()
                return bundledEntries
            }
        }

        scheduleIndexDownload()
        return null
    }

    /**
     * Downloads the libretro index at most once at a time, with a back-off after a failure, so a slow or
     * blocked connection is not flooded by one download per visible cover.
     */
    private fun scheduleIndexDownload() {
        val now = System.currentTimeMillis()
        if (now - lastIndexDownloadFailure < INDEX_RETRY_BACKOFF_MS) return
        if (!indexDownloadInFlight.compareAndSet(false, true)) return
        scope.launch {
            try {
                val content = downloadIndex()
                if (content != null) {
                    runCatching {
                        val tmpIndex = File(indexFile.parentFile, "${indexFile.name}.tmp")
                        tmpIndex.writeText(content)
                        if (!tmpIndex.renameTo(indexFile)) {
                            tmpIndex.copyTo(indexFile, overwrite = true)
                            tmpIndex.delete()
                        }
                        indexEntries = parseIndex(content)
                        memoryCache.entries.removeIf { it.value == NO_MATCH }
                        _coverUpdates.emit("" to null)
                    }
                } else {
                    lastIndexDownloadFailure = System.currentTimeMillis()
                }
            } finally {
                indexDownloadInFlight.set(false)
            }
        }
    }

    private fun repoSpecForPrefix(rawPrefix: String): LibretroRepoSpec {
        return when (rawPrefix.trim().uppercase(Locale.ROOT)) {
            "NEW_3DS", "NEW3DS", "N3DS", "NEW NINTENDO 3DS" ->
                LibretroRepoSpec(LIBRETRO_REPO_3DS, LIBRETRO_PATH_3DS)
            "NDS", "DS", "NINTENDO DS" ->
                LibretroRepoSpec(LIBRETRO_REPO_NDS, LIBRETRO_PATH_NDS)
            "DSI", "DSIWARE", "NINTENDO DSI", "NINTENDO DSIWARE" ->
                LibretroRepoSpec(LIBRETRO_REPO_DSI, LIBRETRO_PATH_DSI)
            "VB", "VIRTUAL_BOY", "NINTENDO VIRTUAL BOY" ->
                LibretroRepoSpec(LIBRETRO_REPO_VB, LIBRETRO_PATH_VB)
            else ->
                LibretroRepoSpec(LIBRETRO_REPO_3DS, LIBRETRO_PATH_3DS)
        }
    }

    private fun parseIndex(raw: String): List<IndexEntry> {
        val newExactMap = HashMap<String, IndexEntry>()
        val newExactMultiMap = HashMap<String, MutableList<IndexEntry>>()
        val entries = raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val separatorIndex = line.indexOf('\t')
                val (prefix, encoded) = if (separatorIndex != -1) {
                    line.substring(0, separatorIndex) to line.substring(separatorIndex + 1)
                } else {
                    "3DS" to line
                }
                val normPrefix = prefix.trim().uppercase(Locale.ROOT)
                val isNew3ds = normPrefix == "NEW_3DS" || normPrefix == "NEW3DS" || normPrefix == "DSI" || normPrefix == "DSIWARE"
                val repoSpec = repoSpecForPrefix(normPrefix)
                val cdnBaseUrl = "https://cdn.jsdelivr.net/gh/libretro-thumbnails/${repoSpec.repo}@master/Named_Boxarts/"
                val rawBaseUrl = "https://raw.githubusercontent.com/libretro-thumbnails/${repoSpec.repo}/master/Named_Boxarts/"
                val decoded = runCatching { URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(encoded)
                val regionScore = when {
                    decoded.contains("(USA, Europe", ignoreCase = true) -> 6
                    decoded.contains("(USA", ignoreCase = true) -> 5
                    decoded.contains("(World", ignoreCase = true) -> 4
                    decoded.contains("(Europe", ignoreCase = true) -> 3
                    decoded.contains("(Russia", ignoreCase = true) -> 2
                    decoded.contains("(Japan", ignoreCase = true) -> 1
                    else -> 0
                }
                val regionTag = when {
                    decoded.contains("(USA", ignoreCase = true) -> "USA"
                    decoded.contains("(Europe", ignoreCase = true) -> "EUROPE"
                    decoded.contains("(Japan", ignoreCase = true) -> "JAPAN"
                    decoded.contains("(World", ignoreCase = true) -> "WORLD"
                    decoded.contains("(Russia", ignoreCase = true) -> "RUSSIA"
                    decoded.contains("(Korea", ignoreCase = true) -> "KOREA"
                    decoded.contains("(China", ignoreCase = true) -> "CHINA"
                    decoded.contains("(Australia", ignoreCase = true) || decoded.contains("(Aus", ignoreCase = true) -> "AUS"
                    decoded.contains("(Germany", ignoreCase = true) -> "GERMANY"
                    decoded.contains("(France", ignoreCase = true) -> "FRANCE"
                    decoded.contains("(Italy", ignoreCase = true) -> "ITALY"
                    decoded.contains("(Spain", ignoreCase = true) -> "SPAIN"
                    else -> ""
                }
                val cleanName = decoded.removeSuffix(".png").substringBefore(" (").substringBefore(" [")
                val normalized = normalize(cleanName)
                if (normalized.isNotBlank()) {
                    val entry = IndexEntry(
                        fullUrl = cdnBaseUrl + encoded,
                        rawFallbackUrl = rawBaseUrl + encoded,
                        normalized = normalized,
                        tokens = normalized.split(' ').filter { it.isNotEmpty() }.toSet(),
                        regionTag = regionTag,
                        regionScore = regionScore,
                        isNew3ds = isNew3ds,
                        repo = repoSpec.repo,
                        libretroPath = repoSpec.libretroPath,
                        encodedFileName = encoded,
                    )
                    val prev = newExactMap[normalized]
                    if (prev == null || entry.regionScore > prev.regionScore) {
                        newExactMap[normalized] = entry
                    }
                    newExactMultiMap.getOrPut(normalized) { ArrayList(2) }.add(entry)
                    entry
                } else null
            }
            .toList()
        synchronized(indexLock) {
            exactIndexMap.clear()
            exactIndexMap.putAll(newExactMap)
            exactIndexMultiMap.clear()
            exactIndexMultiMap.putAll(newExactMultiMap)
            sgwCoverCache.clear()
            indexEntries = entries
            _indexReady.value = entries.size >= 500
        }
        return entries
    }

    private fun sanitizeLibretroFilename(fileName: String): String {
        return fileName
            .replace('&', '_')
            .replace(Regex("[*/:?<>|\"\\\\]"), "_")
    }

    private fun encodeLibretroFilename(fileName: String): String {
        val sanitized = sanitizeLibretroFilename(fileName)
        return URLEncoder.encode(sanitized, "UTF-8")
            .replace("+", "%20")
            .replace("%28", "(")
            .replace("%29", ")")
            .replace("%2C", ",")
            .replace("%27", "'")
            .replace("%21", "!")
            .replace("%7E", "~")
    }

    private fun fetchTreeEntries(apiUrl: String, prefix: String): List<String> {
        return runCatching {
            val request = Request.Builder()
                .url(apiUrl)
                .header("User-Agent", "Mozilla/5.0 STORM_3DS/1.22.1")
                .header("Accept", "application/vnd.github+json")
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body
                if (!response.isSuccessful || body == null) return@runCatching emptyList()
                val json = JSONObject(body.string())
                val tree = json.optJSONArray("tree") ?: return@runCatching emptyList()
                val lines = ArrayList<String>(tree.length())
                for (i in 0 until tree.length()) {
                    val item = tree.optJSONObject(i) ?: continue
                    val path = item.optString("path")
                    if (!path.startsWith("Named_Boxarts/") || !path.endsWith(".png", ignoreCase = true)) continue
                    val fileName = path.removePrefix("Named_Boxarts/")
                    if (fileName.isBlank() || '/' in fileName) continue
                    lines.add("$prefix\t${encodeLibretroFilename(fileName)}")
                }
                lines
            }
        }.getOrDefault(emptyList())
    }

    private fun downloadIndex(): String? {
        val ctrLines = fetchTreeEntries(GITHUB_TREE_API_3DS, "3DS")
        if (ctrLines.size < 500) return null
        val new3dsLines = fetchTreeEntries(GITHUB_TREE_API_NEW_3DS, "NEW_3DS")
        val combined = ArrayList<String>(ctrLines.size + new3dsLines.size).apply {
            addAll(ctrLines)
            addAll(new3dsLines)
            sort()
        }
        return combined.joinToString("\n")
    }

    private fun findBestMatch(
        candidates: List<String>,
        entries: List<IndexEntry>,
        preferredRegions: List<String> = emptyList(),
        wantNew3ds: Boolean = false,
    ): IndexEntry? {
        // Pass 1: Instant O(1) exact map lookup with region preference
        for (candidate in candidates) {
            val fullNormalized = normalize(candidate.substringBefore(" (").substringBefore(" [").ifBlank { candidate })
            if (fullNormalized.isBlank()) continue

            val bucket = synchronized(indexLock) { exactIndexMultiMap[fullNormalized] }
            if (!bucket.isNullOrEmpty()) {
                pickBestSgwEntry(bucket, wantNew3ds, preferredRegions)?.let { return it }
            }
            synchronized(indexLock) { exactIndexMap[fullNormalized] }?.let { return it }
            entries.firstOrNull { it.normalized == fullNormalized }?.let { return it }
        }

        // Pass 2: Token similarity with region preference
        var best: IndexEntry? = null
        var bestScore = 0.0
        for (candidate in candidates) {
            val tokens = normalize(candidate).split(' ').filter { it.isNotEmpty() }.toSet()
            if (tokens.isEmpty()) continue
            for (entry in entries) {
                if (entry.tokens.isEmpty()) continue
                val intersection = tokens.intersect(entry.tokens).size.toDouble()
                if (intersection == 0.0) continue
                val union = tokens.union(entry.tokens).size.toDouble()
                val baseScore = intersection / union
                if (baseScore < 0.70) continue
                val regBonus = if (regionMatchRank(entry, preferredRegions) > 0) 0.04 else 0.0
                val platBonus = if (entry.isNew3ds == wantNew3ds) 0.02 else 0.0
                val score = baseScore + regBonus + platBonus + entry.regionScore * 0.002
                if (score > bestScore) {
                    bestScore = score
                    best = entry
                }
            }
        }
        return best
    }

    suspend fun resolveCoverUrlForSgw(
        title: String,
        platformId: Int,
        regions: List<String>,
        serialId: String? = null,
        apiCoverUrl: String? = null,
    ): String? = resolveCoverCandidatesForSgw(
        title = title,
        platformId = platformId,
        regions = regions,
        serialId = serialId,
        apiCoverUrl = apiCoverUrl,
    ).firstOrNull()

    private fun expandLibretroUrls(
        encodedFileName: String,
        repo: String = LIBRETRO_REPO_3DS,
        libretroPath: String = LIBRETRO_PATH_3DS,
    ): List<String> {
        val out = LinkedHashSet<String>(LIBRETRO_FOLDERS.size * 4)
        for (folder in LIBRETRO_FOLDERS) {
            out.add("https://raw.githubusercontent.com/libretro-thumbnails/$repo/master/$folder/$encodedFileName")
            out.add("https://thumbnails.libretro.com/$libretroPath/$folder/$encodedFileName")
            out.add("https://cdn.jsdelivr.net/gh/libretro-thumbnails/$repo@master/$folder/$encodedFileName")
            out.add("https://fastly.jsdelivr.net/gh/libretro-thumbnails/$repo@master/$folder/$encodedFileName")
        }
        return out.toList()
    }

    suspend fun resolveSgwCoverFallback(rom: Rom): String? = withContext(Dispatchers.IO) {
        val installedCover = com.storm3ds.emulator.sgw.SgwInstalledIndexStore
            .findForRom(context, rom.uri.toString(), rom.fileName)
            ?.coverUrl
            ?.trim()
            ?.takeIf { it.isNotBlank() }
        if (installedCover != null) {
            return@withContext SgwApiClient.expandCoverUrls(installedCover).firstOrNull()
        }

        ensureSgwCatalogCoverCacheLoaded()
        val bySerial = sgwCatalogCoverBySerial.orEmpty()
        val byTitle = sgwCatalogCoverByTitle.orEmpty()

        val serialCandidates = buildList {
            val gc = rom.gameCode.trim().uppercase(Locale.ROOT)
            if (gc.isNotBlank()) {
                add(gc.replace("-", "").replace(" ", ""))
                extractGameTdbProductCode(gc)?.let { add(it) }
            }
            extractGameTdbProductCode(rom.fileName)?.let { add(it) }
            Regex("""\b(0004[0-9A-F]{12})\b""", RegexOption.IGNORE_CASE).find(rom.fileName)
                ?.groupValues?.getOrNull(1)?.uppercase(Locale.ROOT)?.let { add(it) }
        }
        for (s in serialCandidates) {
            bySerial[s]?.let { raw ->
                return@withContext SgwApiClient.expandCoverUrls(raw).firstOrNull()
            }
        }

        val titleCandidates = buildList {
            if (rom.name.isNotBlank()) add(rom.name)
            val stem = rom.fileName.substringBeforeLast('.')
            if (stem.isNotBlank()) add(stem)
        }
        for (t in titleCandidates) {
            for (variant in buildSgwTitleVariants(t)) {
                val norm = normalizeSgwCoverTitle(variant)
                if (norm.isNotBlank()) {
                    byTitle[norm]?.let { raw ->
                        return@withContext SgwApiClient.expandCoverUrls(raw).firstOrNull()
                    }
                }
            }
        }
        null
    }

    private fun ensureSgwCatalogCoverCacheLoaded() {
        if (sgwCatalogCoverByTitle != null && sgwCatalogCoverBySerial != null) return
        synchronized(sgwCatalogCoverLock) {
            if (sgwCatalogCoverByTitle != null && sgwCatalogCoverBySerial != null) return
            val serialMap = HashMap<String, String>()
            val titleMap = HashMap<String, String>()
            runCatching {
                val files = context.cacheDir.listFiles { f ->
                    f.isFile && f.name.startsWith("sgw_3ds_") && f.name.endsWith(".json")
                } ?: emptyArray()
                for (f in files) {
                    val raw = runCatching { f.readText(Charsets.UTF_8).trim() }.getOrNull().orEmpty()
                    if (raw.isBlank()) continue
                    val arr = when {
                        raw.startsWith("[") -> runCatching { org.json.JSONArray(raw) }.getOrNull()
                        raw.startsWith("{") -> runCatching {
                            val obj = JSONObject(raw)
                            obj.optJSONArray("translatedGames")
                                ?: obj.optJSONArray("games")
                                ?: obj.optJSONArray("items")
                                ?: obj.optJSONArray("data")
                        }.getOrNull()
                        else -> null
                    } ?: continue
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val gObj = item.optJSONObject("game") ?: item
                        val cover = (
                            gObj.optString("cover", "").trim().takeIf { it.isNotBlank() && !it.equals("null", true) }
                                ?: gObj.optString("coverUrl", "").trim().takeIf { it.isNotBlank() && !it.equals("null", true) }
                                ?: gObj.optString("boxArtUrl", "").trim().takeIf { it.isNotBlank() && !it.equals("null", true) }
                            ) ?: continue
                        val resolvedCover = SgwApiClient.resolveCoverUrl(cover) ?: continue
                        val serial = gObj.optString("serialId", "").trim().uppercase(Locale.ROOT)
                            .takeIf { it.isNotBlank() && !it.equals("null", true) && it != "-" }
                        if (serial != null) {
                            serialMap.putIfAbsent(serial.replace("-", "").replace(" ", ""), resolvedCover)
                            extractGameTdbProductCode(serial)?.let { serialMap.putIfAbsent(it, resolvedCover) }
                        }
                        val codeName = gObj.optString("codeName", "").trim().uppercase(Locale.ROOT)
                            .takeIf { it.isNotBlank() && !it.equals("null", true) && it != "-" }
                        if (codeName != null) {
                            serialMap.putIfAbsent(codeName.replace("-", "").replace(" ", ""), resolvedCover)
                            extractGameTdbProductCode(codeName)?.let { serialMap.putIfAbsent(it, resolvedCover) }
                        }
                        for (tKey in listOf("title", "correctTitle", "correctTitle2", "finalTitle", "name")) {
                            val tVal = gObj.optString(tKey, "").trim()
                            if (tVal.isBlank() || tVal.equals("null", true)) continue
                            val norm = normalizeSgwCoverTitle(tVal)
                            if (norm.isNotBlank()) {
                                titleMap.putIfAbsent(norm, resolvedCover)
                            }
                        }
                    }
                }
            }
            if (serialMap.isNotEmpty() || titleMap.isNotEmpty()) {
                sgwCatalogCoverBySerial = serialMap
                sgwCatalogCoverByTitle = titleMap
            }
        }
    }

    suspend fun resolveCoverCandidatesForSgw(
        title: String,
        platformId: Int,
        regions: List<String>,
        serialId: String? = null,
        apiCoverUrl: String? = null,
    ): List<String> = withContext(Dispatchers.IO) {
        val candidates = LinkedHashSet<String>()
        val preferredRegions = mapSgwRegionsToLibretro(regions)
        // Always keep explicit SGW API cover URLs at the top with host mirrors.
        SgwApiClient.expandCoverUrls(apiCoverUrl).forEach { candidates.add(it) }
        coverResolveSemaphore.withPermit {
            if (platformId != SgwPlatform.VIRTUAL_BOY.platformId) {
                buildGameTdbCandidates(serialId, regions).forEach { candidates.add(it) }
            } else {
                val cleanTitle = title.trim()
                val vbRegions = (preferredRegions + listOf("USA", "World", "Japan")).distinct()
                for (reg in vbRegions) {
                    val encoded = encodeLibretroFilename("$cleanTitle ($reg).png")
                    candidates.addAll(expandLibretroUrls(encoded, LIBRETRO_REPO_VB, LIBRETRO_PATH_VB))
                }
            }

            val baseNorm = normalizeSgwCoverTitle(title)
            if (platformId != SgwPlatform.VIRTUAL_BOY.platformId && title.isNotBlank() && baseNorm.isNotBlank()) {
                val cacheKey = "$platformId|${preferredRegions.joinToString(",")}|$baseNorm"
                val cachedLibretro = sgwCoverCache[cacheKey]
                val libretroUrls = if (cachedLibretro != null) {
                    cachedLibretro
                } else {
                    val entries = indexEntries ?: loadIndex()
                    if (entries != null) {
                        val wantNew3ds = platformId == SgwPlatform.NEW_THREEDS.platformId
                        val titleVariants = buildSgwTitleVariants(title)
                        val exactMatch = run {
                            var chosen: IndexEntry? = null
                            for (variant in titleVariants) {
                                for (norm in listOf(normalize(variant), normalizeSgwCoverTitle(variant)).distinct()) {
                                    if (norm.isBlank()) continue
                                    val bucket = synchronized(indexLock) { exactIndexMultiMap[norm] }
                                    if (!bucket.isNullOrEmpty()) {
                                        chosen = pickBestSgwEntry(bucket, wantNew3ds, preferredRegions)
                                        if (chosen != null) break
                                    }
                                }
                                if (chosen != null) break
                            }
                            chosen
                        }
                        val resolved = exactMatch ?: findBestSgwFuzzyMatch(titleVariants, entries, wantNew3ds, preferredRegions)
                        val resolvedList = if (resolved != null) {
                            val encodedFile = resolved.encodedFileName.ifBlank {
                                resolved.fullUrl.substringAfterLast('/')
                            }
                            expandLibretroUrls(encodedFile, resolved.repo, resolved.libretroPath)
                        } else {
                            emptyList()
                        }
                        if (entries.size >= 500) {
                            sgwCoverCache[cacheKey] = resolvedList
                        }
                        resolvedList
                    } else {
                        emptyList()
                    }
                }
                candidates.addAll(libretroUrls)
            }
        }
        candidates.toList()
    }

    private fun extractGameTdbProductCode(serialId: String?): String? {
        val trimmed = serialId?.trim()?.uppercase(Locale.ROOT).orEmpty()
        if (trimmed.isEmpty()) return null
        GAME_TDB_PRODUCT_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        if (trimmed.length == 4 && trimmed.all { it in 'A'..'Z' || it in '0'..'9' }) {
            return trimmed
        }
        return null
    }

    private fun buildGameTdbCandidates(serialId: String?, regions: List<String>): List<String> {
        val code4 = extractGameTdbProductCode(serialId) ?: return emptyList()
        val langs = LinkedHashSet<String>()
        for (raw in regions) {
            when (raw.trim().uppercase(Locale.ROOT)) {
                "US", "USA" -> langs.add("US")
                "EU", "EUR", "EUROPE", "UK", "AU", "AUS", "WW", "WORLD" -> langs.add("EN")
                "JP", "JPN", "JAPAN" -> langs.add("JA")
                "RU", "RUS", "RUSSIA" -> {
                    langs.add("RU")
                    langs.add("EN")
                }
                "DE", "DEU", "GER", "GERMANY" -> langs.add("DE")
                "FR", "FRA", "FRANCE" -> langs.add("FR")
                "ES", "ESP", "SPAIN" -> langs.add("ES")
                "IT", "ITA", "ITALY" -> langs.add("IT")
                "KR", "KOR", "KOREA" -> langs.add("KO")
                "CN", "CHN", "CHINA", "TW" -> langs.add("ZH")
            }
        }
        if (langs.isEmpty()) {
            langs.add("EN")
            langs.add("US")
            langs.add("JA")
        } else {
            langs.add("EN")
            langs.add("US")
        }
        return langs.map { lang -> "https://art.gametdb.com/3ds/coverM/$lang/$code4.jpg" }
    }

    private fun mapSgwRegionsToLibretro(regions: List<String>): List<String> {
        if (regions.isEmpty()) return listOf("USA", "EUROPE")
        val mapped = LinkedHashSet<String>()
        for (raw in regions) {
            val u = raw.trim().uppercase(Locale.ROOT)
            when {
                u == "US" || u == "USA" || "USA" in u -> mapped.add("USA")
                u == "EU" || u == "EUR" || u == "EUROPE" || "EUROPE" in u -> mapped.add("EUROPE")
                u == "JP" || u == "JPN" || u == "JAPAN" || "JAPAN" in u -> mapped.add("JAPAN")
                u == "WW" || u == "WORLD" || "WORLD" in u -> mapped.add("WORLD")
                u == "RU" || u == "RUS" || u == "RUSSIA" || "RUSSIA" in u -> mapped.add("RUSSIA")
                u == "KR" || u == "KOR" || u == "KOREA" || "KOREA" in u -> mapped.add("KOREA")
                u == "CN" || u == "CHN" || u == "CHINA" || "CHINA" in u -> mapped.add("CHINA")
                u == "AU" || u == "AUS" || u == "AUSTRALIA" || "AUSTRALIA" in u -> mapped.add("AUS")
                u == "DE" || u == "DEU" || u == "GER" || u == "GERMANY" || "GERMANY" in u -> mapped.add("GERMANY")
                u == "FR" || u == "FRA" || u == "FRANCE" || "FRANCE" in u -> mapped.add("FRANCE")
                u == "IT" || u == "ITA" || u == "ITALY" || "ITALY" in u -> mapped.add("ITALY")
                u == "ES" || u == "ESP" || u == "SPAIN" || "SPAIN" in u -> mapped.add("SPAIN")
            }
        }
        // Always include USA and EUROPE fallbacks so [RU]/[WW] cards never drop available US/EU boxart.
        mapped.add("USA")
        mapped.add("EUROPE")
        return mapped.toList()
    }

    private fun pickBestSgwEntry(
        candidates: List<IndexEntry>,
        wantNew3ds: Boolean,
        preferredRegions: List<String>,
    ): IndexEntry? {
        if (candidates.isEmpty()) return null
        return candidates.maxWithOrNull { a, b ->
            val aRegRank = regionMatchRank(a, preferredRegions)
            val bRegRank = regionMatchRank(b, preferredRegions)
            if (aRegRank != bRegRank) return@maxWithOrNull aRegRank.compareTo(bRegRank)

            val aPlat = if (a.isNew3ds == wantNew3ds) 1 else 0
            val bPlat = if (b.isNew3ds == wantNew3ds) 1 else 0
            if (aPlat != bPlat) return@maxWithOrNull aPlat.compareTo(bPlat)

            a.regionScore.compareTo(b.regionScore)
        }
    }

    private fun regionMatchRank(entry: IndexEntry, preferredRegions: List<String>): Int {
        if (preferredRegions.isEmpty()) return 0
        for ((idx, target) in preferredRegions.withIndex()) {
            val priority = preferredRegions.size - idx
            if (entry.regionTag == target) return priority * 2
            val keyword = when (target) {
                "AUS" -> "Australia"
                else -> target
            }
            if (entry.fullUrl.contains(keyword, ignoreCase = true)) return priority
        }
        return 0
    }

    private fun buildSgwTitleVariants(rawTitle: String): List<String> {
        val stripped = rawTitle
            .replace(Regex("""\[[^]]*]|\([^)]*\)"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
        val out = LinkedHashSet<String>()
        if (stripped.isNotBlank()) {
            out.add(stripped)
            if (stripped.startsWith("The ", ignoreCase = true)) {
                out.add(stripped.drop(4) + ", The")
            }
            if (stripped.contains(" - ")) {
                out.add(stripped.substringBefore(" - ").trim())
            }
            if (stripped.contains(": ")) {
                out.add(stripped.replace(": ", " - "))
            }
        }
        if (rawTitle.isNotBlank()) {
            out.add(rawTitle)
        }
        return out.toList()
    }

    private fun findBestSgwFuzzyMatch(
        variants: List<String>,
        entries: List<IndexEntry>,
        wantNew3ds: Boolean,
        preferredRegions: List<String>,
    ): IndexEntry? {
        var best: IndexEntry? = null
        var bestScore = 0.0
        for (variant in variants) {
            val norm = normalizeSgwCoverTitle(variant)
            if (norm.length < 2) continue
            val tokens = norm.split(' ').filter { it.isNotEmpty() }.toSet()
            if (tokens.isEmpty()) continue
            for (entry in entries) {
                if (entry.tokens.isEmpty()) continue
                val inter = tokens.intersect(entry.tokens).size.toDouble()
                if (inter == 0.0) continue
                val union = tokens.union(entry.tokens).size.toDouble()
                val jaccard = inter / union
                val contain = inter / minOf(tokens.size, entry.tokens.size).toDouble()
                var score = jaccard * 0.72 + contain * 0.28
                if (entry.normalized.startsWith(norm) || norm.startsWith(entry.normalized)) {
                    score += 0.08
                }
                if (entry.isNew3ds == wantNew3ds) {
                    score += 0.05
                }
                if (regionMatchRank(entry, preferredRegions) > 0) {
                    score += 0.04
                }
                score += entry.regionScore * 0.005
                if (score > bestScore) {
                    bestScore = score
                    best = entry
                }
            }
        }
        return best.takeIf { bestScore >= 0.58 }
    }

    private fun normalizeSgwCoverTitle(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace("&", " and ")
            .replace("'", "")
            .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    private fun normalize(value: String): String {
        val decomposed = Normalizer.normalize(value, Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{M}+"), "")
            .lowercase(Locale.ROOT)
            .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }
}
