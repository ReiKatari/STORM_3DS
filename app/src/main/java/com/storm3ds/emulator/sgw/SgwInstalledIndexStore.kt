package com.storm3ds.emulator.sgw

import android.content.Context
import android.net.Uri
import com.storm3ds.emulator.utils.FileUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

object SgwInstalledIndexStore {

    private const val INDEX_FILE_NAME = "sgw_3ds_installed_index.json"
    private val lock = Any()
    private val byUri = LinkedHashMap<String, SgwInstalledEntry>()
    private val byFileName = HashMap<String, SgwInstalledEntry>()
    @Volatile
    private var loaded = false

    private val _metaFlow = MutableStateFlow<Map<String, SgwInstalledEntry>>(emptyMap())
    val metaFlow: StateFlow<Map<String, SgwInstalledEntry>> = _metaFlow.asStateFlow()

    private val _revisionFlow = MutableStateFlow(0L)
    val revisionFlow: StateFlow<Long> = _revisionFlow.asStateFlow()

    fun getAll(context: Context): Map<String, SgwInstalledEntry> {
        synchronized(lock) {
            ensureLoadedLocked(context)
            return byUri.toMap()
        }
    }

    fun getAllList(context: Context): List<SgwInstalledEntry> {
        synchronized(lock) {
            ensureLoadedLocked(context)
            return byUri.values.toList()
        }
    }

    fun findByUri(context: Context, uri: String): SgwInstalledEntry? {
        if (uri.isBlank()) return null
        synchronized(lock) {
            ensureLoadedLocked(context)
            return byUri[uri]
        }
    }

    fun findByFileName(context: Context, fileName: String): SgwInstalledEntry? {
        val key = normalizeFileKey(fileName)
        if (key.isEmpty()) return null
        synchronized(lock) {
            ensureLoadedLocked(context)
            return byFileName[key]
        }
    }

    fun findForRom(context: Context, romUri: String, fileName: String): SgwInstalledEntry? {
        synchronized(lock) {
            ensureLoadedLocked(context)
            return byUri[romUri] ?: byFileName[normalizeFileKey(fileName)]
        }
    }

    fun recordInstalled(context: Context, entry: SgwInstalledEntry) {
        if (entry.romUri.isBlank()) return
        synchronized(lock) {
            ensureLoadedLocked(context)
            val cleanFileKey = normalizeFileKey(entry.fileName)
            if (cleanFileKey.isNotEmpty()) {
                val previous = byFileName[cleanFileKey]
                if (previous != null && previous.romUri != entry.romUri) {
                    byUri.remove(previous.romUri)
                }
            }
            byUri[entry.romUri] = entry
            rebuildFileNameIndexLocked()
            persistLocked(context)
            _metaFlow.value = byUri.toMap()
            _revisionFlow.value = _revisionFlow.value + 1L
        }
    }

    fun migrateUri(
        context: Context,
        oldUri: String,
        newUri: String,
        updatedEntry: SgwInstalledEntry,
    ) {
        synchronized(lock) {
            ensureLoadedLocked(context)
            if (oldUri.isNotBlank() && oldUri != newUri) {
                byUri.remove(oldUri)
            }
            val cleanFileKey = normalizeFileKey(updatedEntry.fileName)
            if (cleanFileKey.isNotEmpty()) {
                val previous = byFileName[cleanFileKey]
                if (previous != null && previous.romUri != newUri) {
                    byUri.remove(previous.romUri)
                }
            }
            if (newUri.isNotBlank()) {
                byUri[newUri] = updatedEntry.copy(romUri = newUri)
            }
            rebuildFileNameIndexLocked()
            persistLocked(context)
            _metaFlow.value = byUri.toMap()
            _revisionFlow.value = _revisionFlow.value + 1L
        }
    }

    fun upsert(context: Context, entry: SgwInstalledEntry, previousRomUri: String? = null) {
        if (!previousRomUri.isNullOrBlank()) {
            migrateUri(context, previousRomUri, entry.romUri, entry)
        } else {
            recordInstalled(context, entry)
        }
    }

    fun removeByUri(context: Context, romUri: String) {
        if (romUri.isBlank()) return
        synchronized(lock) {
            ensureLoadedLocked(context)
            if (byUri.remove(romUri) != null) {
                rebuildFileNameIndexLocked()
                persistLocked(context)
                _metaFlow.value = byUri.toMap()
                _revisionFlow.value = _revisionFlow.value + 1L
            }
        }
    }

    fun pruneMissingEntries(context: Context) {
        val uris = synchronized(lock) {
            ensureLoadedLocked(context)
            byUri.keys.toList()
        }
        if (uris.isEmpty()) return
        val missing = uris.filterNot { doesUriExist(context, it) }
        if (missing.isEmpty()) return
        synchronized(lock) {
            ensureLoadedLocked(context)
            var changed = false
            for (uri in missing) {
                if (!doesUriExist(context, uri) && byUri.remove(uri) != null) {
                    changed = true
                }
            }
            if (changed) {
                rebuildFileNameIndexLocked()
                persistLocked(context)
                _metaFlow.value = byUri.toMap()
                _revisionFlow.value = _revisionFlow.value + 1L
            }
        }
    }

    private fun doesUriExist(context: Context, uriStr: String): Boolean {
        if (uriStr.isBlank()) return false
        val uri = runCatching { Uri.parse(uriStr) }.getOrNull() ?: return false
        val scheme = uri.scheme
        if (scheme == "file" || scheme == null) {
            val path = uri.path ?: return false
            val f = File(path)
            return f.exists() && f.isFile && f.length() > 0L
        }
        val existsViaSaf = try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize > 0L } ?: false
        } catch (_: Throwable) {
            false
        }
        if (existsViaSaf) return true
        val direct = runCatching { FileUtils.resolveDirectFileFromExternalStorageUri(uri) }.getOrNull()
        return direct != null && direct.exists() && direct.isFile && direct.length() > 0L
    }

    private fun ensureLoadedLocked(context: Context) {
        if (loaded) return
        loaded = true
        val file = File(context.applicationContext.filesDir, INDEX_FILE_NAME)
        if (file.isFile) {
            runCatching {
                val raw = file.readText(Charsets.UTF_8).trim()
                if (raw.startsWith("[")) {
                    // Backward compatibility with legacy JSON array of SgwInstalledRecord
                    val arr = JSONArray(raw)
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val entry = parseEntry(obj.optString("romUri", ""), obj) ?: continue
                        byUri[entry.romUri] = entry
                    }
                } else if (raw.startsWith("{")) {
                    val root = JSONObject(raw)
                    val keys = root.keys()
                    while (keys.hasNext()) {
                        val uriKey = keys.next()
                        val obj = root.optJSONObject(uriKey) ?: continue
                        val entry = parseEntry(uriKey, obj) ?: continue
                        byUri[entry.romUri] = entry
                    }
                }
            }
        }
        rebuildFileNameIndexLocked()
        _metaFlow.value = byUri.toMap()
    }

    private fun rebuildFileNameIndexLocked() {
        byFileName.clear()
        for (entry in byUri.values) {
            val key = normalizeFileKey(entry.fileName)
            if (key.isNotEmpty()) {
                byFileName[key] = entry
            }
        }
    }

    private fun persistLocked(context: Context) {
        val file = File(context.applicationContext.filesDir, INDEX_FILE_NAME)
        runCatching {
            file.parentFile?.mkdirs()
            val root = JSONObject()
            for ((uri, entry) in byUri) {
                root.put(uri, serializeEntry(entry))
            }
            val tmpFile = File(file.parentFile, "${file.name}.tmp")
            tmpFile.writeText(root.toString(), Charsets.UTF_8)
            if (!tmpFile.renameTo(file)) {
                tmpFile.copyTo(file, overwrite = true)
                tmpFile.delete()
            }
        }
    }

    private fun normalizeFileKey(fileName: String): String {
        return fileName.trim().lowercase(Locale.ROOT)
    }

    private fun serializeEntry(entry: SgwInstalledEntry): JSONObject {
        val regionsArray = JSONArray()
        entry.regions.forEach { regionsArray.put(it) }
        return JSONObject().apply {
            put("romUri", entry.romUri)
            put("fileName", entry.fileName)
            put("gameId", entry.gameId)
            put("translationReleaseId", entry.translationReleaseId)
            put("platformId", entry.platformId)
            put("version", entry.version)
            if (!entry.translationVersion.isNullOrBlank()) {
                put("translationVersion", entry.translationVersion)
            }
            put("regions", regionsArray)
            put("isTranslated", entry.isTranslated)
            if (entry.translator.isNotBlank()) put("translator", entry.translator)
            if (entry.isStormTeam) put("isStormTeam", true)
            if (!entry.md5.isNullOrBlank()) put("md5", entry.md5)
            if (!entry.crc.isNullOrBlank()) put("crc", entry.crc)
            if (!entry.serialId.isNullOrBlank()) put("serialId", entry.serialId)
            if (!entry.title.isNullOrBlank()) put("title", entry.title)
            if (!entry.coverUrl.isNullOrBlank()) put("coverUrl", entry.coverUrl)
            if (entry.installedTranslationBuild > 0) put("installedTranslationBuild", entry.installedTranslationBuild)
            if (entry.fileSizeBytes > 0L) put("fileSizeBytes", entry.fileSizeBytes)
            if (entry.installedAtEpochMs > 0L) put("installedAtEpochMs", entry.installedAtEpochMs)
        }
    }

    private fun parseEntry(uriKey: String, obj: JSONObject): SgwInstalledEntry? {
        val romUri = obj.optString("romUri", uriKey).trim()
        val fileName = obj.optString("fileName", "").trim()
        val gameId = obj.optInt("gameId", 0)
        if (romUri.isBlank() || (gameId <= 0 && fileName.isBlank())) return null

        val releaseId = obj.optInt("translationReleaseId", obj.optInt("releaseId", 0))
        val platformName = obj.optString("platformName", "").trim()
        val rawPlatformId = obj.optInt("platformId", 0)
        val platform = if (rawPlatformId == SgwPlatform.NEW_THREEDS.platformId || rawPlatformId == SgwPlatform.THREEDS.platformId) {
            SgwPlatform.fromPlatformId(rawPlatformId)
        } else {
            SgwPlatform.fromPlatformIdOrName(rawPlatformId, platformName) ?: SgwPlatform.THREEDS
        }

        val legacyRussian = obj.optBoolean("isRussian", false)
        val isTranslated = if (obj.has("isTranslated")) {
            obj.optBoolean("isTranslated", legacyRussian)
        } else {
            legacyRussian || releaseId > 0
        }

        val legacyInstalledVer = SgwVersionComparator.cleanVersionString(obj.optString("installedVersion", ""))
        var version = SgwVersionComparator.cleanVersionString(obj.optString("version", ""))
        var translationVersion = SgwVersionComparator.cleanVersionString(obj.optString("translationVersion", ""))
            .takeIf { it.isNotBlank() }

        if (version.isBlank() && !isTranslated && legacyInstalledVer.isNotBlank()) {
            version = legacyInstalledVer
        }
        if (translationVersion.isNullOrBlank() && isTranslated && legacyInstalledVer.isNotBlank()) {
            translationVersion = legacyInstalledVer
        }

        val regionsArr = obj.optJSONArray("regions")
        val regions = if (regionsArr != null) {
            buildList(regionsArr.length()) {
                for (i in 0 until regionsArr.length()) {
                    val r = regionsArr.optString(i, "").trim()
                    if (r.isNotEmpty()) add(r)
                }
            }
        } else {
            emptyList()
        }

        val parsedTranslator = obj.optString("translator", "").trim()
        val parsedStormTeam = obj.optBoolean("isStormTeam", false) ||
            SgwVersionComparator.hasStormTeamMarker(parsedTranslator)

        return SgwInstalledEntry(
            romUri = romUri,
            fileName = fileName,
            gameId = gameId,
            translationReleaseId = releaseId,
            platformId = platform.platformId,
            version = version,
            translationVersion = translationVersion,
            regions = regions,
            isTranslated = isTranslated,
            translator = parsedTranslator,
            isStormTeam = parsedStormTeam,
            md5 = obj.optString("md5", "").trim().takeIf { it.isNotBlank() },
            crc = obj.optString("crc", "").trim().takeIf { it.isNotBlank() },
            serialId = obj.optString("serialId", "").trim().takeIf { it.isNotBlank() },
            title = obj.optString("title", "").trim().takeIf { it.isNotBlank() },
            coverUrl = obj.optString("coverUrl", "").trim().takeIf { it.isNotBlank() },
            installedTranslationBuild = obj.optInt("installedTranslationBuild", 0),
            fileSizeBytes = obj.optLong("fileSizeBytes", 0L),
            installedAtEpochMs = obj.optLong("installedAtEpochMs", 0L),
        )
    }
}
