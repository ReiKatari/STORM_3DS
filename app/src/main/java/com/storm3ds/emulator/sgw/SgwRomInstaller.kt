package com.storm3ds.emulator.sgw

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.system.Os
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.github.junrar.Archive
import com.storm3ds.emulator.R
import com.storm3ds.emulator.domain.model.SaveStateSlot
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.domain.repositories.RomsRepository
import com.storm3ds.emulator.domain.repositories.SettingsRepository
import com.storm3ds.emulator.ui.quickresume.QuickResumeStore
import com.storm3ds.emulator.ui.romlist.boxart.BoxArtRepository
import com.storm3ds.emulator.utils.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import kotlin.time.Duration

object SgwRomInstaller {

    private const val TAG = "SgwRomInstaller"
    private const val MIN_VALID_ROM_BYTES = 512L
    private const val RESCAN_MATCH_TIMEOUT_MS = 4_000L

    private val PLAYABLE_EXTENSIONS = setOf(
        "cci", "3ds", "cxi", "cia", "app", "3dsx",
        "zcci", "z3ds", "zcxi", "zcia", "z3dsx",
        "bcci", "bcxi", "bcia", "elf", "axf",
        "vb", "vboy",
    )

    /**
     * Downloads and installs (or safely updates/replaces with save migration) a 3DS ROM from STORM GAMES WORLD.
     * Old ROM and any conflicting file with [cleanTargetFileName] are deleted ONLY AFTER the downloaded payload
     * is extracted, verified, and all saves/save-states are migrated, then the ROM is written directly with exact
     * [cleanTargetFileName] (zero _updated / timestamp renaming).
     */
    suspend fun installOrUpdate(
        context: Context,
        settingsRepository: SettingsRepository,
        romsRepository: RomsRepository,
        item: SgwStoreItem,
        choice: SgwDownloadSourceChoice,
        replacingRom: Rom?,
        boxArtRepository: BoxArtRepository? = null,
        targetTreeUri: Uri? = null,
        isCancelled: () -> Boolean,
        onProgress: (SgwDownloadProgress) -> Unit,
    ): SgwReplaceResult = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "sgw_downloads").apply { mkdirs() }
        val safeKeyName = item.key.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val partFile = File(workDir, "${safeKeyName}.part")
        val partMetaFile = File(workDir, "${safeKeyName}.part.meta")
        val expectedReleaseToken = "gid=${item.gameId}|rel=${choice.translationRelease?.id ?: item.translationReleaseId ?: 0}|ver=${choice.version.ifBlank { item.effectiveVersion }}"
        if (partFile.exists()) {
            val savedToken = runCatching { if (partMetaFile.isFile) partMetaFile.readText().trim() else "" }.getOrDefault("")
            if (savedToken != expectedReleaseToken) {
                runCatching { partFile.delete() }
            }
        }
        runCatching { partMetaFile.writeText(expectedReleaseToken) }
        val expectedBytes = choice.translationRelease?.fileSizeBytes?.takeIf { it > 0L } ?: item.fileSizeBytes
        var extractedTempFile: File? = null

        try {
            val (candidateUrls, fallbackFileName) = resolveDownloadTarget(item, choice)

            val stageDownload = if (replacingRom != null) {
                context.getString(R.string.sgw_updating_migrating_status)
            } else {
                context.getString(R.string.sgw_downloading_status)
            }
            onProgress(
                SgwDownloadProgress(
                    itemKey = item.key,
                    title = item.title,
                    bytesDownloaded = 0L,
                    totalBytes = item.fileSizeBytes,
                    stageLabel = stageDownload,
                ),
            )

            val outcome = SgwApiClient.downloadWithResume(
                candidateUrls = candidateUrls,
                partFile = partFile,
                expectedSizeBytes = expectedBytes,
                fallbackFileName = fallbackFileName,
                onProgress = { cur, total ->
                    onProgress(
                        SgwDownloadProgress(
                            itemKey = item.key,
                            title = item.title,
                            bytesDownloaded = cur,
                            totalBytes = total,
                            stageLabel = stageDownload,
                        ),
                    )
                },
                isCancelled = isCancelled,
            )

            if (!outcome.success) {
                return@withContext SgwReplaceResult(
                    success = false,
                    httpStatusCode = outcome.httpStatusCode,
                    errorMessage = if (outcome.httpStatusCode == 404) {
                        context.getString(R.string.sgw_err_file_missing_on_server)
                    } else {
                        outcome.errorMessage ?: "Download failed"
                    },
                )
            }

            if (isCancelled() || !currentCoroutineContext().isActive) {
                return@withContext SgwReplaceResult(success = false, errorMessage = "Cancelled by user")
            }

            val (romPayload, cleanTargetFileName) = prepareRomPayload(partFile, outcome.suggestedFileName ?: fallbackFileName, item, choice)
            extractedTempFile = if (romPayload.absolutePath != partFile.absolutePath) romPayload else null
            verifyRomPayload(romPayload)

            if (isCancelled() || !currentCoroutineContext().isActive) {
                return@withContext SgwReplaceResult(success = false, errorMessage = "Cancelled by user")
            }

            val destParentDoc = resolveDestinationDirectoryDoc(
                context = context,
                settingsRepository = settingsRepository,
                replacingRom = replacingRom,
                explicitTreeUri = targetTreeUri,
            ) ?: return@withContext SgwReplaceResult(
                success = false,
                errorMessage = "ROM folder is read-only or unavailable",
            )

            val staleDoc = findFileIgnoreCase(destParentDoc, cleanTargetFileName)
            val existingLibraryRom = replacingRom ?: if (staleDoc != null) {
                val allRoms = romsRepository.getRoms().firstOrNull().orEmpty()
                allRoms.firstOrNull { isSameDocument(staleDoc, it.uri) }
                    ?: allRoms.firstOrNull { it.fileName.equals(cleanTargetFileName, ignoreCase = true) }
            } else {
                null
            }

            var migratedSaves = 0
            var migratedStates = 0
            if (existingLibraryRom != null) {
                val oldBase = existingLibraryRom.fileName.substringBeforeLast('.')
                val newBase = cleanTargetFileName.substringBeforeLast('.')
                if (oldBase.isNotBlank() && newBase.isNotBlank() && !oldBase.equals(newBase, ignoreCase = true)) {
                    migratedSaves = migrateSaveFilesAndOptions(context, settingsRepository, existingLibraryRom, oldBase, newBase)
                    migratedStates = migrateSaveStates(context, settingsRepository, existingLibraryRom, oldBase, newBase)
                }
            }

            if (isCancelled() || !currentCoroutineContext().isActive) {
                return@withContext SgwReplaceResult(success = false, errorMessage = "Cancelled by user")
            }

            // Delete old ROM and any conflicting file with cleanTargetFileName AFTER verified payload & save migration
            if (existingLibraryRom != null) {
                val deletedOld = deleteDocumentSafely(context, existingLibraryRom.uri)
                if (!deletedOld) {
                    Log.w(TAG, "Failed to delete old ROM before writing replacement: ${existingLibraryRom.uri}")
                }
            }
            if (staleDoc != null && (existingLibraryRom == null || !isSameDocument(staleDoc, existingLibraryRom.uri))) {
                deleteDocumentSafely(context, staleDoc.uri)
            }

            val expectedSize = romPayload.length()
            val writtenDoc = writeFileIntoDocumentDirClean(context, destParentDoc, romPayload, cleanTargetFileName)
                ?: return@withContext SgwReplaceResult(success = false, errorMessage = "Failed to write ROM file")

            val writtenBytes = queryDocumentByteSize(context, writtenDoc)
            if (writtenBytes < MIN_VALID_ROM_BYTES || (writtenBytes > 0L && writtenBytes != expectedSize)) {
                runCatching { deleteDocumentSafely(context, writtenDoc.uri) }
                return@withContext SgwReplaceResult(
                    success = false,
                    errorMessage = "Verification mismatch ($writtenBytes != $expectedSize)",
                )
            }

            val resolvedNewName = writtenDoc.name ?: cleanTargetFileName
            val installedEntry = buildInstalledEntry(
                romUri = writtenDoc.uri.toString(),
                fileName = resolvedNewName,
                fileSizeBytes = expectedSize,
                item = item,
                choice = choice,
            )

            if (existingLibraryRom != null) {
                migrateUriMetadata(
                    context = context,
                    oldRom = existingLibraryRom,
                    newUri = writtenDoc.uri,
                    resolvedNewName = resolvedNewName,
                    boxArtRepository = boxArtRepository,
                )
                SgwInstalledIndexStore.migrateUri(
                    context = context,
                    oldUri = existingLibraryRom.uri.toString(),
                    newUri = writtenDoc.uri.toString(),
                    updatedEntry = installedEntry,
                )
            } else {
                SgwInstalledIndexStore.recordInstalled(context, installedEntry)
            }

            partFile.delete()
            extractedTempFile?.delete()
            romsRepository.rescanRoms()

            if (existingLibraryRom != null) {
                restoreLibraryRomState(romsRepository, existingLibraryRom, writtenDoc.uri, resolvedNewName)
            }

            SgwReplaceResult(
                success = true,
                newRomUri = writtenDoc.uri,
                newFileName = resolvedNewName,
                migratedSavesCount = migratedSaves,
                migratedStatesCount = migratedStates,
            )
        } catch (t: Throwable) {
            SgwReplaceResult(
                success = false,
                httpStatusCode = (t as? SgwHttpDownloadException)?.httpStatusCode,
                errorMessage = t.message ?: t::class.java.simpleName,
            )
        } finally {
            runCatching { partFile.delete() }
            runCatching { partMetaFile.delete() }
            runCatching { extractedTempFile?.takeIf { it.exists() }?.delete() }
        }
    }

    private const val SGW_STREAM_CACHE_MAX_BYTES = 1536L * 1024L * 1024L // 1.5 GB LRU cache

    suspend fun streamToCacheForDirectPlay(
        context: Context,
        rom: Rom,
        isCancelled: () -> Boolean,
        onProgress: (Long, Long) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        if (!rom.isCloudSgw) return@withContext null
        val cacheDir = File(context.cacheDir, "sgw_stream_cache").apply { mkdirs() }
        val safeKey = rom.uri.toString()
            .removePrefix("sgw-cloud://")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(80)
        val existingCached = cacheDir.listFiles()?.firstOrNull { f ->
            f.isFile && f.length() >= MIN_VALID_ROM_BYTES &&
                f.name.startsWith("${safeKey}_") &&
                f.extension.lowercase() in PLAYABLE_EXTENSIONS
        }
        if (existingCached != null) {
            existingCached.setLastModified(System.currentTimeMillis())
            return@withContext existingCached
        }

        val itemKey = rom.uri.toString().removePrefix("sgw-cloud://game/")
        val catalog = runCatching { SgwApiClient.fetchStoreCatalog(context, forceRefresh = false) }.getOrNull().orEmpty()
        val storeItem = catalog.firstOrNull { it.key == itemKey }
        val candidateUrls = buildList {
            rom.sgwDownloadUrl?.takeIf { it.isNotBlank() }?.let { add(it) }
            if (storeItem != null) {
                val (urls, _) = resolveDownloadTarget(storeItem, SgwDownloadSourceChoice("cloud", "", "", "", storeItem.latestTranslation, true))
                addAll(urls)
            }
        }.distinct()
        if (candidateUrls.isEmpty()) return@withContext null

        val partFile = File(cacheDir, "${safeKey}.part")
        var extractedTemp: File? = null
        try {
            val outcome = SgwApiClient.downloadWithResume(
                candidateUrls = candidateUrls,
                partFile = partFile,
                expectedSizeBytes = rom.sgwSizeBytes,
                fallbackFileName = rom.fileName.ifBlank { "${safeKey}.cci" },
                onProgress = onProgress,
                isCancelled = isCancelled,
            )
            if (!outcome.success || isCancelled() || !currentCoroutineContext().isActive) {
                return@withContext null
            }
            val syntheticItem = storeItem ?: SgwStoreItem(
                key = itemKey,
                gameId = 0,
                title = rom.name,
                platform = if (rom.isVirtualBoy) SgwPlatform.VIRTUAL_BOY else SgwPlatform.THREEDS,
            )
            val syntheticChoice = SgwDownloadSourceChoice("cloud", "", "", "", storeItem?.latestTranslation, true)
            val (payload, cleanName) = prepareRomPayload(partFile, outcome.suggestedFileName ?: rom.fileName, syntheticItem, syntheticChoice)
            extractedTemp = if (payload.absolutePath != partFile.absolutePath) payload else null
            verifyRomPayload(payload)

            val ext = cleanName.substringAfterLast('.', "cci").lowercase()
            val finalFile = File(cacheDir, "${safeKey}_${cleanName.substringBeforeLast('.')}.$ext")
            if (finalFile.exists()) finalFile.delete()
            if (!payload.renameTo(finalFile)) {
                payload.copyTo(finalFile, overwrite = true)
            }
            finalFile.setLastModified(System.currentTimeMillis())
            evictLruStreamCache(cacheDir, SGW_STREAM_CACHE_MAX_BYTES)
            finalFile
        } finally {
            runCatching { partFile.delete() }
            runCatching { extractedTemp?.takeIf { it.exists() }?.delete() }
        }
    }

    private fun evictLruStreamCache(cacheDir: File, maxBytes: Long) {
        val files = cacheDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (f in files) {
            if (total <= maxBytes) break
            val sz = f.length()
            if (f.delete()) total -= sz
        }
    }

    private suspend fun resolveDownloadTarget(
        item: SgwStoreItem,
        choice: SgwDownloadSourceChoice,
    ): Pair<List<String>, String> {
        val tr = choice.translationRelease
        val variants = if (item.gameId > 0) SgwApiClient.fetchDownloadVariants(item.gameId) else emptyList()
        val preferred = SgwApiClient.selectPreferredVariant(variants)
        val hasCatalogFile = item.catalogGame?.fileExists == true || item.catalogGame?.hasFile == true
        val defaultExt = if (item.platform == SgwPlatform.VIRTUAL_BOY) "vb" else "cci"
        val fallbackExt = preferred?.format?.takeIf { it.isNotBlank() } ?: defaultExt
        val fallbackName = when {
            tr != null && tr.fileName.isNotBlank() -> tr.fileName
            tr != null -> "${item.title} [RUS].$fallbackExt"
            !item.fileName.isNullOrBlank() -> item.fileName
            preferred != null && preferred.fileName.isNotBlank() -> preferred.fileName
            else -> "${item.title}.$fallbackExt"
        }

        val urls = SgwApiClient.buildDownloadUrlList(
            gameId = item.gameId,
            translationRelease = tr,
            hasCatalogFile = hasCatalogFile,
            preferredFormat = preferred?.format,
            preferredVariantUrl = preferred?.downloadUrl,
            variants = variants,
        )
        return Pair((urls + item.downloadUrls).distinct(), fallbackName)
    }

    private fun prepareRomPayload(
        partFile: File,
        suggestedName: String?,
        item: SgwStoreItem,
        choice: SgwDownloadSourceChoice,
    ): Pair<File, String> {
        val isZip = isZipFile(partFile) || (suggestedName?.endsWith(".zip", ignoreCase = true) == true)
        if (isZip) {
            ZipInputStream(FileInputStream(partFile).buffered()).use { zis ->
                var zipEntry = zis.nextEntry
                while (zipEntry != null) {
                    if (!zipEntry.isDirectory) {
                        val cleanName = sanitizeArchiveRomEntryName(zipEntry.name.orEmpty())
                        if (cleanName != null) {
                            val ext = cleanName.substringAfterLast('.').lowercase()
                            val outTemp = File(partFile.parentFile, "extracted_${item.gameId}_${choice.translationRelease?.id ?: 0}.$ext")
                            FileOutputStream(outTemp, false).use { out ->
                                zis.copyTo(out)
                                out.flush()
                            }
                            if (outTemp.length() > 0L) {
                                return outTemp to cleanName
                            }
                        }
                    }
                    zis.closeEntry()
                    zipEntry = zis.nextEntry
                }
            }
            throw IllegalStateException("ZIP archive contains no playable 3DS ROM file")
        }

        val is7z = isSevenZFile(partFile) || (suggestedName?.endsWith(".7z", ignoreCase = true) == true)
        if (is7z) {
            SevenZFile.Builder().setFile(partFile).get().use { sevenZ ->
                var sevenZEntry = sevenZ.nextEntry
                while (sevenZEntry != null) {
                    if (!sevenZEntry.isDirectory) {
                        val cleanName = sanitizeArchiveRomEntryName(sevenZEntry.name.orEmpty())
                        if (cleanName != null) {
                            val ext = cleanName.substringAfterLast('.').lowercase()
                            val outTemp = File(partFile.parentFile, "extracted_${item.gameId}_${choice.translationRelease?.id ?: 0}.$ext")
                            sevenZ.getInputStream(sevenZEntry).use { input ->
                                FileOutputStream(outTemp, false).use { out ->
                                    input.copyTo(out)
                                    out.flush()
                                }
                            }
                            if (outTemp.length() > 0L) {
                                return outTemp to cleanName
                            }
                        }
                    }
                    sevenZEntry = sevenZ.nextEntry
                }
            }
            throw IllegalStateException("7z archive contains no playable 3DS ROM file")
        }

        val isRar = isRarFile(partFile) || (suggestedName?.endsWith(".rar", ignoreCase = true) == true)
        if (isRar) {
            Archive(partFile).use { archive ->
                val headers = archive.fileHeaders.orEmpty()
                for (header in headers) {
                    if (!header.isDirectory) {
                        val cleanName = sanitizeArchiveRomEntryName(header.fileName.orEmpty())
                        if (cleanName != null) {
                            val ext = cleanName.substringAfterLast('.').lowercase()
                            val outTemp = File(partFile.parentFile, "extracted_${item.gameId}_${choice.translationRelease?.id ?: 0}.$ext")
                            archive.getInputStream(header).use { input ->
                                FileOutputStream(outTemp, false).use { out ->
                                    input.copyTo(out)
                                    out.flush()
                                }
                            }
                            if (outTemp.length() > 0L) {
                                return outTemp to cleanName
                            }
                        }
                    }
                }
            }
            throw IllegalStateException("RAR archive contains no playable 3DS ROM file")
        }

        val defaultExt = if (item.platform == SgwPlatform.VIRTUAL_BOY) "vb" else "cci"
        val rawCandidate = suggestedName?.trim()?.takeIf { it.isNotBlank() }
            ?: item.fileName?.trim()?.takeIf { it.isNotBlank() }
            ?: "${item.title}.$defaultExt"
        val cleanName = normalizeRomFilename(rawCandidate, defaultExt)
        return partFile to cleanName
    }

    private fun sanitizeArchiveRomEntryName(rawEntryName: String): String? {
        val normalized = rawEntryName.replace('\\', '/')
        val segments = normalized.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty() || segments.any { it == ".." }) {
            return null
        }
        val base = segments.last().replace(Regex("""[\\/:*?"<>|]"""), "_").trim()
        if (base.isBlank()) return null
        val ext = base.substringAfterLast('.', "").lowercase()
        return if (ext in PLAYABLE_EXTENSIONS) base else null
    }

    private fun verifyRomPayload(payload: File) {
        if (!payload.isFile || payload.length() < MIN_VALID_ROM_BYTES) {
            throw IllegalStateException("ROM payload is missing or smaller than $MIN_VALID_ROM_BYTES bytes")
        }
        if (isZipFile(payload) || isSevenZFile(payload) || isRarFile(payload)) {
            throw IllegalStateException("ROM payload is still an unextracted archive")
        }
        val head = ByteArray(64)
        val read = FileInputStream(payload).use { it.read(head) }
        if (read > 0) {
            val headText = String(head, 0, read, Charsets.UTF_8).trimStart().lowercase()
            if (
                headText.startsWith("<html") ||
                headText.startsWith("<!doc") ||
                headText.startsWith("<?xml") ||
                headText.startsWith("<head") ||
                headText.startsWith("<body") ||
                headText.startsWith("<script")
            ) {
                throw IllegalStateException("Downloaded payload is HTML/XML instead of a ROM")
            }
        }
    }

    private fun normalizeRomFilename(rawName: String, fallbackExt: String): String {
        val clean = rawName.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("""[\\/:*?"<>|]"""), "_").trim()
        val ext = clean.substringAfterLast('.', "").lowercase()
        val base = clean.substringBeforeLast('.').trim()
        return if (ext in PLAYABLE_EXTENSIONS && base.isNotBlank()) clean else "${base.ifBlank { "game" }}.$fallbackExt"
    }

    private fun resolveDestinationDirectoryDoc(
        context: Context,
        settingsRepository: SettingsRepository,
        replacingRom: Rom?,
        explicitTreeUri: Uri?,
    ): DocumentFile? {
        explicitTreeUri?.let { uri ->
            resolveDirectoryDocumentAccurately(context, uri)?.takeIf { it.exists() && it.canWrite() }?.let { return it }
        }
        replacingRom?.parentTreeUri?.let { treeUri ->
            resolveDirectoryDocumentAccurately(context, treeUri)?.takeIf { it.exists() && it.canWrite() }?.let { return it }
        }
        if (replacingRom != null && replacingRom.uri.scheme == "file") {
            val parent = replacingRom.uri.path?.let(::File)?.parentFile
            if (parent != null && parent.isDirectory && parent.canWrite()) {
                return DocumentFile.fromFile(parent)
            }
        }
        for (dirUri in settingsRepository.getRomSearchDirectories()) {
            val doc = resolveDirectoryDocumentAccurately(context, dirUri)
            if (doc != null && doc.exists() && doc.canWrite()) return doc
        }
        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val fallbackDir = (if (extRoot != null) File(extRoot, "STORM 3DS/ROMs") else File(context.filesDir, "ROMs"))
            .apply { mkdirs() }
        if (fallbackDir.isDirectory && fallbackDir.canWrite()) {
            if (settingsRepository.getRomSearchDirectories().isEmpty()) {
                runCatching { settingsRepository.addRomSearchDirectory(Uri.fromFile(fallbackDir)) }
            }
            return DocumentFile.fromFile(fallbackDir)
        }
        return null
    }

    private fun resolveDirectoryDocumentAccurately(context: Context, uri: Uri): DocumentFile? {
        if (uri.scheme == "file" || uri.scheme == null) {
            val dir = uri.path?.let(::File)
            return if (dir != null && dir.isDirectory) DocumentFile.fromFile(dir) else null
        }
        val directFile = FileUtils.resolveDirectFileFromExternalStorageUri(uri)
        if (directFile != null && directFile.isDirectory && directFile.canWrite()) {
            return DocumentFile.fromFile(directFile)
        }
        val treeRoot = runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        val docId = if (DocumentsContract.isDocumentUri(context, uri)) {
            runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
        } else {
            null
        }
        if (treeRoot != null && treeDocId != null && docId != null && docId != treeDocId && docId.startsWith(treeDocId)) {
            val rel = docId.removePrefix(treeDocId).trimStart('/', ':')
            var current: DocumentFile? = treeRoot
            for (segment in rel.split('/').filter { it.isNotEmpty() }) {
                current = current?.findFile(segment)?.takeIf { it.isDirectory }
                if (current == null) break
            }
            if (current != null && current.exists()) {
                return current
            }
        }
        return DocumentFile.fromTreeUri(context, uri) ?: DocumentFile.fromSingleUri(context, uri)
    }

    private fun findFileIgnoreCase(dirDoc: DocumentFile, fileName: String): DocumentFile? {
        if (dirDoc.uri.scheme == "file" && !dirDoc.uri.path.isNullOrBlank()) {
            val dir = File(dirDoc.uri.path!!)
            val match = dir.listFiles()?.firstOrNull { it.isFile && it.name.equals(fileName, ignoreCase = true) }
            return match?.let(DocumentFile::fromFile)
        }
        return dirDoc.findFile(fileName)?.takeIf { !it.isDirectory }
            ?: dirDoc.listFiles().firstOrNull { !it.isDirectory && it.name.equals(fileName, ignoreCase = true) }
    }

    private fun isSameDocument(a: DocumentFile, bUri: Uri?): Boolean {
        if (bUri == null) return false
        if (a.uri == bUri) return true
        if (a.uri.scheme == "file" && bUri.scheme == "file") {
            return a.uri.path == bUri.path
        }
        val aId = runCatching { DocumentsContract.getDocumentId(a.uri) }.getOrNull()
        val bId = runCatching { DocumentsContract.getDocumentId(bUri) }.getOrNull()
        return aId != null && bId != null && aId == bId
    }

    private fun writeFileIntoDocumentDirClean(
        context: Context,
        dirDoc: DocumentFile,
        source: File,
        fileName: String,
    ): DocumentFile? {
        if (dirDoc.uri.scheme == "file" && !dirDoc.uri.path.isNullOrBlank()) {
            val dest = File(dirDoc.uri.path!!, fileName)
            source.inputStream().use { input ->
                FileOutputStream(dest, false).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            return DocumentFile.fromFile(dest)
        }

        findFileIgnoreCase(dirDoc, fileName)?.let { stale ->
            deleteDocumentSafely(context, stale.uri)
        }

        val created = dirDoc.createFile("application/octet-stream", fileName) ?: return null
        val outStream = runCatching { context.contentResolver.openOutputStream(created.uri, "wt") }.getOrNull()
            ?: runCatching { context.contentResolver.openOutputStream(created.uri, "rwt") }.getOrNull()
            ?: runCatching {
                val pfd = context.contentResolver.openFileDescriptor(created.uri, "rw") ?: return@runCatching null
                try {
                    Os.ftruncate(pfd.fileDescriptor, 0L)
                    ParcelFileDescriptor.AutoCloseOutputStream(pfd)
                } catch (t: Throwable) {
                    runCatching { pfd.close() }
                    throw t
                }
            }.getOrNull()
            ?: return null

        outStream.use { out ->
            source.inputStream().use { input ->
                input.copyTo(out)
                out.flush()
            }
        }
        return created
    }

    private fun queryDocumentByteSize(context: Context, doc: DocumentFile): Long {
        if (doc.uri.scheme == "file") {
            return File(doc.uri.path ?: return -1L).length()
        }
        val len = doc.length()
        if (len > 0L) return len
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(doc.uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
    }

    private fun deleteDocumentSafely(context: Context, uri: Uri): Boolean {
        return runCatching {
            if (uri.scheme == "file") {
                val f = uri.path?.let(::File) ?: return false
                return !f.exists() || f.delete()
            }
            val docDeleted = DocumentFile.fromSingleUri(context, uri)?.delete() == true
            if (docDeleted) return true
            val directFile = FileUtils.resolveDirectFileFromExternalStorageUri(uri)
            if (directFile != null && directFile.exists()) {
                return directFile.delete()
            }
            DocumentFile.fromSingleUri(context, uri)?.exists() != true
        }.getOrDefault(false)
    }

    private fun migrateSaveFilesAndOptions(
        context: Context,
        settingsRepository: SettingsRepository,
        oldRom: Rom,
        oldBase: String,
        newBase: String,
    ): Int {
        var count = 0
        val extensions = listOf("sav", "srm", "dsv", "opts")

        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val savesDir = extRoot?.let { File(it, "STORM 3DS/saves") }?.takeIf { it.isDirectory }
        if (savesDir != null) {
            for (ext in extensions) {
                val src = File(savesDir, "$oldBase.$ext")
                val dst = File(savesDir, "$newBase.$ext")
                if (src.isFile && src.length() > 0L) {
                    src.copyTo(dst, overwrite = true)
                    count++
                }
            }
        }

        val saveDirUri = runCatching { settingsRepository.getSaveFileDirectory(oldRom) }.getOrNull()
        val saveDirectDir = saveDirUri?.let { FileUtils.resolveDirectFileFromExternalStorageUri(it) }
        val isSameAsStormSaves = savesDir != null && saveDirectDir != null && runCatching {
            savesDir.canonicalPath == saveDirectDir.canonicalPath
        }.getOrDefault(false)

        if (!isSameAsStormSaves && saveDirUri != null) {
            val saveDirDoc = runCatching { resolveDirectoryDocumentAccurately(context, saveDirUri) }.getOrNull()
            if (saveDirDoc != null && saveDirDoc.isDirectory) {
                for (ext in extensions) {
                    val srcDoc = saveDirDoc.findFile("$oldBase.$ext") ?: saveDirDoc.findFile("$oldBase.$ext.bin")
                    if (srcDoc != null && srcDoc.length() > 0L) {
                        if (copyDocumentFile(context, srcDoc, saveDirDoc, "$newBase.$ext")) {
                            count++
                        }
                    }
                }
            }
        }
        return count
    }

    private fun migrateSaveStates(
        context: Context,
        settingsRepository: SettingsRepository,
        oldRom: Rom,
        oldBase: String,
        newBase: String,
    ): Int {
        var count = 0
        val stateDirUri = settingsRepository.getSaveStateDirectory(oldRom) ?: return 0
        val stateDirDoc = resolveDirectoryDocumentAccurately(context, stateDirUri) ?: return 0
        val suffixes = (0..8).map { "ml$it" } + "periodic_autosave.ml"

        for (suffix in suffixes) {
            val srcDoc = stateDirDoc.findFile("$oldBase.$suffix")
            if (srcDoc != null && srcDoc.length() > 0L) {
                if (copyDocumentFile(context, srcDoc, stateDirDoc, "$newBase.$suffix")) {
                    count++
                }
            }
        }
        return count
    }

    private fun copyDocumentFile(
        context: Context,
        srcDoc: DocumentFile,
        targetDir: DocumentFile,
        destName: String,
    ): Boolean {
        return runCatching {
            if (targetDir.uri.scheme == "file" && !targetDir.uri.path.isNullOrBlank()) {
                val destFile = File(targetDir.uri.path!!, destName)
                context.contentResolver.openInputStream(srcDoc.uri)?.use { input ->
                    FileOutputStream(destFile, false).use { out ->
                        input.copyTo(out)
                        out.flush()
                    }
                } ?: return false
                return destFile.isFile && destFile.length() > 0L
            }

            val dstDoc = targetDir.findFile(destName) ?: targetDir.createFile("*/*", destName) ?: return false
            val outStream = runCatching { context.contentResolver.openOutputStream(dstDoc.uri, "wt") }.getOrNull()
                ?: runCatching { context.contentResolver.openOutputStream(dstDoc.uri, "rwt") }.getOrNull()
                ?: runCatching {
                    val pfd = context.contentResolver.openFileDescriptor(dstDoc.uri, "rw") ?: return@runCatching null
                    try {
                        Os.ftruncate(pfd.fileDescriptor, 0L)
                        ParcelFileDescriptor.AutoCloseOutputStream(pfd)
                    } catch (t: Throwable) {
                        runCatching { pfd.close() }
                        throw t
                    }
                }.getOrNull()
                ?: return false

            context.contentResolver.openInputStream(srcDoc.uri)?.use { input ->
                outStream.use { out ->
                    input.copyTo(out)
                    out.flush()
                }
            } ?: run {
                runCatching { outStream.close() }
                return false
            }
            dstDoc.length() > 0L
        }.getOrDefault(false)
    }

    private suspend fun migrateUriMetadata(
        context: Context,
        oldRom: Rom,
        newUri: Uri,
        resolvedNewName: String,
        boxArtRepository: BoxArtRepository?,
    ) {
        migrateSaveStateScreenshots(context, oldRom.uri, newUri)
        migrateSaveStateCustomNames(context, oldRom.uri, newUri)
        migrateQuickResumeKeys(context, oldRom, newUri, resolvedNewName)
        boxArtRepository?.migrateCover(oldRom, newUri, resolvedNewName)
        migratePlayStatsPrefs(context, oldRom.uri, newUri)
    }

    private fun migrateSaveStateScreenshots(context: Context, oldUri: Uri, newUri: Uri) {
        val oldHash = oldUri.hashCode().toString()
        val newHash = newUri.hashCode().toString()
        if (oldHash == newHash) return

        val dirs = listOfNotNull(
            runCatching { File(Environment.getExternalStorageDirectory(), "STORM 3DS/screenshots/savestates") }.getOrNull(),
            File(context.filesDir, "ss_screenshots"),
        )
        for (root in dirs) {
            val oldDir = File(root, oldHash)
            if (oldDir.isDirectory) {
                val newDir = File(root, newHash).apply { mkdirs() }
                oldDir.listFiles()?.forEach { file ->
                    if (file.isFile) {
                        runCatching { file.copyTo(File(newDir, file.name), overwrite = true) }
                    }
                }
            }
        }
    }

    private fun migrateSaveStateCustomNames(context: Context, oldUri: Uri, newUri: Uri) {
        val oldHash = oldUri.hashCode()
        val newHash = newUri.hashCode()
        if (oldHash == newHash) return
        val prefs = context.getSharedPreferences("save_state_names", Context.MODE_PRIVATE)
        val editor = prefs.edit()
        val slots = (-1..8).toList() + SaveStateSlot.PERIODIC_AUTO_SAVE_SLOT
        for (slot in slots) {
            val v = prefs.getString("${oldHash}_slot_$slot", null)
            if (!v.isNullOrBlank()) {
                editor.putString("${newHash}_slot_$slot", v)
            }
        }
        editor.apply()
    }

    private fun migrateQuickResumeKeys(context: Context, oldRom: Rom, newUri: Uri, newFileName: String) {
        val oldUriStr = oldRom.uri.toString()
        val newUriStr = newUri.toString()
        if (oldUriStr == newUriStr) return

        runCatching {
            val quickTs = QuickResumeStore.getQuickSaveTimestamp(context, oldUriStr)
            if (quickTs != null && quickTs > 0L) {
                QuickResumeStore.markQuickSaveUpdated(context, newUriStr, quickTs)
                QuickResumeStore.clearQuickSave(context, oldUriStr)
            }
            val lastEntry = QuickResumeStore.getLastRomEntry(context)
            if (lastEntry != null && lastEntry.uriString == oldUriStr) {
                QuickResumeStore.rememberLastRom(
                    context,
                    oldRom.copy(uri = newUri, fileName = newFileName),
                )
            }
        }
    }

    private fun migratePlayStatsPrefs(context: Context, oldUri: Uri, newUri: Uri) {
        val oldStr = oldUri.toString()
        val newStr = newUri.toString()
        if (oldStr == newStr) return

        runCatching {
            val prefs = context.getSharedPreferences("storm_play_stats", Context.MODE_PRIVATE)
            val oldMeta = prefs.getString("rom_meta_$oldStr", null)
            if (oldMeta != null) {
                prefs.edit()
                    .putString("rom_meta_$newStr", oldMeta)
                    .remove("rom_meta_$oldStr")
                    .apply()
            }
        }
    }

    private suspend fun restoreLibraryRomState(
        romsRepository: RomsRepository,
        oldRom: Rom,
        newUri: Uri,
        resolvedNewName: String,
    ) {
        val rescannedRom = withTimeoutOrNull(RESCAN_MATCH_TIMEOUT_MS) {
            romsRepository.getRoms()
                .mapNotNull { list ->
                    list.firstOrNull { it.uri == newUri }
                        ?: list.firstOrNull { it.fileName.equals(resolvedNewName, ignoreCase = true) }
                }
                .first()
        }
        val targetRom = rescannedRom ?: oldRom.copy(
            fileName = resolvedNewName,
            uri = newUri,
        )
        romsRepository.updateRomConfig(targetRom, oldRom.config)
        if (oldRom.isFavorite && !targetRom.isFavorite) {
            romsRepository.setRomFavorite(targetRom, true)
        }
        val oldLastPlayed = oldRom.lastPlayed
        if (oldLastPlayed != null && (targetRom.lastPlayed == null || oldLastPlayed.after(targetRom.lastPlayed))) {
            romsRepository.setRomLastPlayed(targetRom, oldLastPlayed)
        }
        if (oldRom.totalPlayTime > targetRom.totalPlayTime && targetRom.totalPlayTime == Duration.ZERO) {
            val delta = oldRom.totalPlayTime - targetRom.totalPlayTime
            if (delta > Duration.ZERO) {
                romsRepository.addRomPlayTime(targetRom, delta)
            }
        }
    }

    private fun buildInstalledEntry(
        romUri: String,
        fileName: String,
        fileSizeBytes: Long,
        item: SgwStoreItem,
        choice: SgwDownloadSourceChoice,
    ): SgwInstalledEntry {
        val baseVer = item.gameVersion?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
            ?: SgwApiClient.stripVersionPrefix(item.version).ifBlank { "1.0" }
        val transVer = choice.translationRelease?.version?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
            ?: item.translationVersion.let(SgwApiClient::stripVersionPrefix).takeIf { it.isNotBlank() }
        val isTranslated = choice.translationRelease != null || item.hasTranslation
        val resolvedTranslator = if (isTranslated) {
            choice.translationRelease?.author?.takeIf { it.isNotBlank() } ?: item.effectiveTranslator
        } else {
            ""
        }
        val resolvedStormTeam = isTranslated && (
            SgwVersionComparator.hasStormTeamMarker(resolvedTranslator) ||
                (choice.translationRelease == null && item.isStormTeam)
            )
        return SgwInstalledEntry(
            romUri = romUri,
            fileName = fileName,
            gameId = item.gameId,
            translationReleaseId = choice.translationRelease?.id ?: item.translationReleaseId ?: 0,
            platformId = item.platform.platformId,
            version = baseVer,
            translationVersion = transVer,
            regions = item.regions,
            isTranslated = isTranslated,
            translator = resolvedTranslator,
            isStormTeam = resolvedStormTeam,
            md5 = choice.translationRelease?.md5 ?: item.md5,
            crc = choice.translationRelease?.crc ?: item.crc,
            serialId = item.serialId.takeIf { it.isNotBlank() },
            title = item.title,
            coverUrl = item.coverUrl?.takeIf { it.isNotBlank() },
            installedTranslationBuild = choice.translationRelease?.internalBuild
                ?: SgwVersionComparator.extractBuildNumber(fileName),
            fileSizeBytes = fileSizeBytes,
            installedAtEpochMs = System.currentTimeMillis(),
        )
    }

    private fun isZipFile(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val sig = ByteArray(4)
                fis.read(sig) == 4 && sig[0] == 0x50.toByte() && sig[1] == 0x4B.toByte()
            }
        }.getOrDefault(false)
    }

    private fun isSevenZFile(file: File): Boolean {
        if (!file.isFile || file.length() < 6L) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val sig = ByteArray(6)
                fis.read(sig) == 6 &&
                    sig[0] == 0x37.toByte() &&
                    sig[1] == 0x7A.toByte() &&
                    sig[2] == 0xBC.toByte() &&
                    sig[3] == 0xAF.toByte() &&
                    sig[4] == 0x27.toByte() &&
                    sig[5] == 0x1C.toByte()
            }
        }.getOrDefault(false)
    }

    private fun isRarFile(file: File): Boolean {
        if (!file.isFile || file.length() < 7L) return false
        return runCatching {
            FileInputStream(file).use { fis ->
                val sig = ByteArray(4)
                fis.read(sig) == 4 &&
                    sig[0] == 0x52.toByte() &&
                    sig[1] == 0x61.toByte() &&
                    sig[2] == 0x72.toByte() &&
                    sig[3] == 0x21.toByte()
            }
        }.getOrDefault(false)
    }
}
