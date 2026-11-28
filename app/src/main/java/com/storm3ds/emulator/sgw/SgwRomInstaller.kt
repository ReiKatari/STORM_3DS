package com.storm3ds.emulator.sgw

import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.documentfile.provider.DocumentFile
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.domain.repositories.RomsRepository
import com.storm3ds.emulator.domain.repositories.SettingsRepository
import com.storm3ds.emulator.ui.quickresume.QuickResumeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipInputStream

object SgwRomInstaller {

    private val PLAYABLE_EXTENSIONS = listOf("cci", "3ds", "cxi", "cia", "zcci", "z3ds", "3dsx")

    /**
     * Downloads and installs (or safely updates with save migration) a 3DS ROM from STORM GAMES WORLD.
     * Old ROM is deleted ONLY AFTER the new ROM is completely written, verified by byte size, and saves migrated.
     */
    suspend fun installOrUpdate(
        context: Context,
        settingsRepository: SettingsRepository,
        romsRepository: RomsRepository,
        item: SgwStoreItem,
        choice: SgwDownloadSourceChoice,
        replacingRom: Rom?,
        targetTreeUri: Uri? = null,
        isCancelled: () -> Boolean,
        onProgress: (SgwDownloadProgress) -> Unit,
    ): Result<Uri> = withContext(Dispatchers.IO) {
        val workDir = File(context.cacheDir, "sgw_downloads").apply { mkdirs() }
        var tempPartFile: File? = null
        var extractedRomFile: File? = null

        try {
            val (candidateUrls, fallbackFileName) = resolveDownloadTarget(item, choice)
            val safeKeyName = item.key.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val partFile = File(workDir, "${safeKeyName}.part").also { tempPartFile = it }

            onProgress(
                SgwDownloadProgress(
                    itemKey = item.key,
                    title = item.title,
                    bytesDownloaded = 0L,
                    totalBytes = -1L,
                    stageLabel = "Подключение к STORM GAMES WORLD",
                ),
            )

            val (suggestedName, downloadedBytes) = SgwApiClient.downloadFileWithFallback(
                candidateUrls = candidateUrls,
                destPartFile = partFile,
                isCancelled = isCancelled,
                onProgress = { cur, total ->
                    onProgress(
                        SgwDownloadProgress(
                            itemKey = item.key,
                            title = item.title,
                            bytesDownloaded = cur,
                            totalBytes = total,
                            stageLabel = "Загрузка",
                        ),
                    )
                },
            )

            val rawFileName = sanitizeFileName(suggestedName ?: fallbackFileName)
            if (partFile.length() <= 0L || downloadedBytes <= 0L) {
                throw IllegalStateException("Downloaded file is empty")
            }

            // Prepare final ROM file (extract archive if zip)
            val isZip = rawFileName.endsWith(".zip", ignoreCase = true) || isZipHeader(partFile)
            val sourceFile: File
            val finalRomName: String

            if (isZip) {
                onProgress(
                    SgwDownloadProgress(
                        itemKey = item.key,
                        title = item.title,
                        bytesDownloaded = downloadedBytes,
                        totalBytes = downloadedBytes,
                        stageLabel = "Распаковка архива",
                    ),
                )
                val (unpacked, unpackedName) = extractPlayableRomFromZip(partFile, workDir, rawFileName)
                extractedRomFile = unpacked
                sourceFile = unpacked
                finalRomName = ensurePlayableFileName(unpackedName, item, choice)
            } else {
                sourceFile = partFile
                finalRomName = ensurePlayableFileName(rawFileName, item, choice)
            }

            val expectedSize = sourceFile.length()
            if (expectedSize <= 0L) {
                throw IllegalStateException("ROM image size is zero")
            }

            onProgress(
                SgwDownloadProgress(
                    itemKey = item.key,
                    title = item.title,
                    bytesDownloaded = expectedSize,
                    totalBytes = expectedSize,
                    stageLabel = "Установка в библиотеку",
                ),
            )

            val destParentUri = resolveDestinationDirectory(context, settingsRepository, replacingRom, targetTreeUri)
            val (newRomUri, finalWrittenName) = writeRomToDestination(
                context = context,
                destParentUri = destParentUri,
                sourceFile = sourceFile,
                desiredFileName = finalRomName,
                avoidSameNameAs = replacingRom?.fileName,
            )

            val writtenBytes = queryUriByteSize(context, newRomUri)
            if (writtenBytes != expectedSize) {
                runCatching { deleteUri(context, newRomUri) }
                throw IllegalStateException("Verification mismatch ($writtenBytes != $expectedSize)")
            }

            // Preserve all save data & metadata before deleting old ROM
            if (replacingRom != null) {
                migrateSavesAndMetadata(
                    context = context,
                    settingsRepository = settingsRepository,
                    oldRom = replacingRom,
                    newRomUri = newRomUri,
                    newFileName = finalWrittenName,
                )
                val deletedOld = deleteUri(context, replacingRom.uri)
                if (!deletedOld) {
                    // Do not fail update if SAF denied delete, but do remove old index entry
                    SgwInstalledIndexStore.removeByUri(context, replacingRom.uri.toString())
                }
            }

            val installedBuild = choice.translationRelease?.internalBuild
                ?: SgwVersionComparator.extractBuildNumber(finalWrittenName)
            val installedVer = choice.version.ifBlank {
                SgwVersionComparator.cleanVersionString(item.effectiveVersion).ifBlank {
                    SgwVersionComparator.extractVersionFromFileName(finalWrittenName)
                }
            }
            SgwInstalledIndexStore.upsert(
                context = context,
                record = SgwInstalledRecord(
                    romUri = newRomUri.toString(),
                    fileName = finalWrittenName,
                    gameId = item.gameId,
                    translationReleaseId = choice.translationRelease?.id ?: 0,
                    installedVersion = installedVer,
                    installedTranslationBuild = installedBuild,
                    platformName = item.platformName,
                    isRussian = choice.translationRelease != null || item.hasRussian,
                    fileSizeBytes = expectedSize,
                    installedAtEpochMs = System.currentTimeMillis(),
                ),
                previousRomUri = replacingRom?.uri?.toString(),
            )

            // Trigger library rescan so new ROM appears immediately
            romsRepository.rescanRoms()

            // Best-effort metadata restoration once async scan registers newRom
            if (replacingRom != null) {
                runCatching {
                    var newRom = romsRepository.getRomAtUri(newRomUri)
                    var attempts = 0
                    while (newRom == null && attempts < 20) {
                        kotlinx.coroutines.delay(250L)
                        newRom = romsRepository.getRomAtUri(newRomUri)
                        attempts++
                    }
                    if (newRom != null) {
                        romsRepository.updateRomConfig(newRom, replacingRom.config)
                        if (replacingRom.isFavorite) {
                            romsRepository.setRomFavorite(newRom, true)
                        }
                        if (replacingRom.totalPlayTime.inWholeMilliseconds > 0L) {
                            romsRepository.addRomPlayTime(newRom, replacingRom.totalPlayTime)
                        }
                        replacingRom.lastPlayed?.let { romsRepository.setRomLastPlayed(newRom, it) }
                    }
                }
            }

            Result.success(newRomUri)
        } catch (t: Throwable) {
            Result.failure(t)
        } finally {
            runCatching { tempPartFile?.delete() }
            runCatching { extractedRomFile?.delete() }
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
        val fallbackExt = preferred?.format?.takeIf { it.isNotBlank() } ?: "cci"
        val fallbackName = when {
            tr != null && tr.fileName.isNotBlank() -> tr.fileName
            tr != null -> "${item.title} [RUS].$fallbackExt"
            preferred != null && preferred.fileName.isNotBlank() -> preferred.fileName
            else -> "${item.title}.$fallbackExt"
        }

        val urls = SgwApiClient.buildDownloadUrlList(
            gameId = item.gameId,
            translationRelease = tr,
            hasCatalogFile = hasCatalogFile,
            preferredFormat = preferred?.format,
        )
        return Pair(urls, fallbackName)
    }

    private fun resolveDestinationDirectory(
        context: Context,
        settingsRepository: SettingsRepository,
        replacingRom: Rom?,
        explicitTreeUri: Uri?,
    ): Uri {
        explicitTreeUri?.let { return it }
        replacingRom?.parentTreeUri?.let { return it }
        if (replacingRom != null && replacingRom.uri.scheme == "file") {
            replacingRom.uri.path?.let { path ->
                File(path).parentFile?.let { return Uri.fromFile(it) }
            }
        }
        settingsRepository.getRomSearchDirectories().firstOrNull()?.let { return it }

        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val fallbackDir = if (extRoot != null) {
            File(extRoot, "STORM 3DS/ROMs")
        } else {
            File(context.filesDir, "ROMs")
        }
        fallbackDir.mkdirs()
        val uri = DocumentFile.fromFile(fallbackDir).uri
        runCatching { settingsRepository.addRomSearchDirectory(uri) }
        return uri
    }

    private fun writeRomToDestination(
        context: Context,
        destParentUri: Uri,
        sourceFile: File,
        desiredFileName: String,
        avoidSameNameAs: String?,
    ): Pair<Uri, String> {
        val targetName = if (avoidSameNameAs != null && desiredFileName.equals(avoidSameNameAs, ignoreCase = true)) {
            val base = desiredFileName.substringBeforeLast('.')
            val ext = desiredFileName.substringAfterLast('.', "")
            val updated = "${base}_updated"
            if (ext.isNotEmpty()) "$updated.$ext" else updated
        } else {
            desiredFileName
        }

        if (destParentUri.scheme == "file") {
            val parentDir = File(destParentUri.path ?: throw IllegalStateException("Invalid file directory"))
            parentDir.mkdirs()
            var destFile = File(parentDir, targetName)
            if (destFile.exists()) {
                val base = targetName.substringBeforeLast('.')
                val ext = targetName.substringAfterLast('.', "")
                destFile = File(parentDir, if (ext.isNotEmpty()) "${base}_${System.currentTimeMillis()}.$ext" else "${base}_${System.currentTimeMillis()}")
            }
            sourceFile.inputStream().use { input ->
                destFile.outputStream().use { output ->
                    copyStream(input, output)
                }
            }
            return Pair(Uri.fromFile(destFile), destFile.name)
        }

        val treeDoc = DocumentFile.fromTreeUri(context, destParentUri)
            ?: DocumentFile.fromSingleUri(context, destParentUri)
            ?: throw IllegalStateException("Cannot access target ROM directory")

        // Ensure unique name so DocumentFile never fails or clobbers before verification
        var createName = targetName
        if (treeDoc.findFile(createName) != null) {
            val base = targetName.substringBeforeLast('.')
            val ext = targetName.substringAfterLast('.', "")
            val suffix = (System.currentTimeMillis() % 10000L).toString()
            createName = if (ext.isNotEmpty()) "${base}_$suffix.$ext" else "${base}_$suffix"
        }

        val createdDoc = treeDoc.createFile("application/octet-stream", createName)
            ?: throw IllegalStateException("Cannot create destination ROM file")

        context.contentResolver.openOutputStream(createdDoc.uri, "wt")?.use { output ->
            sourceFile.inputStream().use { input ->
                copyStream(input, output)
            }
        } ?: throw IllegalStateException("Cannot write destination ROM stream")

        val actualName = createdDoc.name ?: createName
        return Pair(createdDoc.uri, actualName)
    }

    private fun extractPlayableRomFromZip(
        zipFile: File,
        workDir: File,
        rawZipName: String,
    ): Pair<File, String> {
        ZipInputStream(zipFile.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val entryName = File(entry.name).name
                    val ext = entryName.substringAfterLast('.', "").lowercase()
                    if (ext in PLAYABLE_EXTENSIONS) {
                        val outFile = File(workDir, "extracted_${System.currentTimeMillis()}.$ext")
                        outFile.outputStream().use { out -> copyStream(zis, out) }
                        if (outFile.length() > 0L) {
                            return Pair(outFile, entryName)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        throw IllegalStateException("No playable 3DS ROM found inside archive $rawZipName")
    }

    private fun migrateSavesAndMetadata(
        context: Context,
        settingsRepository: SettingsRepository,
        oldRom: Rom,
        newRomUri: Uri,
        newFileName: String,
    ) {
        val oldBase = oldRom.fileName.substringBeforeLast('.').ifBlank { return }
        val newBase = newFileName.substringBeforeLast('.').ifBlank { return }

        // 1. Copy filename-keyed save states (.ml0..ml8 and .periodic_autosave.ml)
        if (!oldBase.equals(newBase, ignoreCase = true)) {
            runCatching {
                val saveDirUri = settingsRepository.getSaveStateDirectory(oldRom)
                if (saveDirUri != null) {
                    val saveDirDoc = DocumentFile.fromTreeUri(context, saveDirUri)
                    if (saveDirDoc != null) {
                        val suffixes = (0..8).map { "ml$it" } + listOf("periodic_autosave.ml")
                        for (suffix in suffixes) {
                            val srcFile = saveDirDoc.findFile("$oldBase.$suffix") ?: continue
                            val dstName = "$newBase.$suffix"
                            if (saveDirDoc.findFile(dstName) != null) continue
                            val dstDoc = saveDirDoc.createFile("application/octet-stream", dstName) ?: continue
                            context.contentResolver.openInputStream(srcFile.uri)?.use { inp ->
                                context.contentResolver.openOutputStream(dstDoc.uri, "wt")?.use { out ->
                                    copyStream(inp, out)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Copy save state screenshots keyed by rom.uri.hashCode()
        runCatching {
            val oldHash = oldRom.uri.hashCode().toString()
            val newHash = newRomUri.hashCode().toString()
            if (oldHash != newHash) {
                val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
                val dirs = buildList {
                    if (extRoot != null) add(File(extRoot, "STORM 3DS/screenshots/savestates"))
                    add(File(context.filesDir, "ss_screenshots"))
                }
                for (root in dirs) {
                    val oldDir = File(root, oldHash)
                    if (oldDir.isDirectory) {
                        val newDir = File(root, newHash).apply { mkdirs() }
                        oldDir.listFiles()?.forEach { png ->
                            val target = File(newDir, png.name)
                            if (!target.exists()) {
                                png.copyTo(target, overwrite = false)
                            }
                        }
                    }
                }
            }
        }

        // 3. Copy custom slot names & QuickResume timestamp
        runCatching {
            val oldHash = oldRom.uri.hashCode()
            val newHash = newRomUri.hashCode()
            val prefs = context.getSharedPreferences("save_state_names", Context.MODE_PRIVATE)
            val editor = prefs.edit()
            val prefix = "${oldHash}_slot_"
            for ((k, v) in prefs.all) {
                if (k.startsWith(prefix) && v is String && v.isNotBlank()) {
                    val slotSuffix = k.removePrefix(prefix)
                    editor.putString("${newHash}_slot_$slotSuffix", v)
                }
            }
            editor.apply()

            val oldQuickTs = QuickResumeStore.getQuickSaveTimestamp(context, oldRom.uri.toString())
            if (oldQuickTs != null && oldQuickTs > 0L) {
                QuickResumeStore.markQuickSaveUpdated(context, newRomUri.toString(), oldQuickTs)
            }
        }
    }

    private fun isZipHeader(file: File): Boolean {
        if (!file.isFile || file.length() < 4L) return false
        return runCatching {
            file.inputStream().use { inp ->
                val b = ByteArray(4)
                inp.read(b) == 4 && b[0] == 0x50.toByte() && b[1] == 0x4B.toByte()
            }
        }.getOrDefault(false)
    }

    private fun queryUriByteSize(context: Context, uri: Uri): Long {
        if (uri.scheme == "file") {
            return File(uri.path ?: return -1L).length()
        }
        DocumentFile.fromSingleUri(context, uri)?.let { doc ->
            val len = doc.length()
            if (len > 0L) return len
        }
        return runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
    }

    private fun deleteUri(context: Context, uri: Uri): Boolean {
        if (uri.scheme == "file") {
            val file = File(uri.path ?: return false)
            return !file.exists() || file.delete()
        }
        val doc = DocumentFile.fromSingleUri(context, uri) ?: return false
        return runCatching { doc.delete() }.getOrDefault(false)
    }

    private fun ensurePlayableFileName(
        rawName: String,
        item: SgwStoreItem,
        choice: SgwDownloadSourceChoice,
    ): String {
        val clean = sanitizeFileName(rawName)
        val ext = clean.substringAfterLast('.', "").lowercase()
        if (ext in PLAYABLE_EXTENSIONS) return clean
        val base = clean.substringBeforeLast('.').ifBlank { sanitizeFileName(item.title) }
        val rusTag = if (choice.translationRelease != null && !base.contains("RUS", ignoreCase = true)) " [RUS]" else ""
        val verTag = choice.version.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
        return "$base$rusTag$verTag.cci"
    }

    private fun sanitizeFileName(name: String): String {
        return name.replace(Regex("[\\\\/:*?\"<>|]+"), "_").trim().ifEmpty { "storm_3ds_game.cci" }
    }

    private fun copyStream(input: InputStream, output: OutputStream) {
        val buf = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buf)
            if (read < 0) break
            output.write(buf, 0, read)
        }
        output.flush()
    }
}
