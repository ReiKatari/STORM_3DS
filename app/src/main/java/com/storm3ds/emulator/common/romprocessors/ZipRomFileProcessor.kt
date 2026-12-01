package com.storm3ds.emulator.common.romprocessors

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.storm3ds.emulator.common.uridelegates.UriHandler
import com.storm3ds.emulator.domain.model.SizeUnit
import com.storm3ds.emulator.domain.model.ThreeDS
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.domain.model.rom.config.RomConfig
import com.storm3ds.emulator.impl.NdsRomCache
import com.storm3ds.emulator.utils.FileUtils
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream

class ZipRomFileProcessor(
    private val context: Context,
    private val uriHandler: UriHandler,
    ndsRomCache: NdsRomCache,
) : CompressedRomFileProcessor(context, uriHandler, ndsRomCache) {

    private class ZipFileEntryInputStream(
        inputStream: InputStream,
        private val zipFile: ZipFile,
    ) : FilterInputStream(inputStream) {
        override fun close() {
            try {
                super.close()
            } finally {
                runCatching { zipFile.close() }
            }
        }
    }

    override fun getRomFromUri(romUri: Uri, parentUri: Uri?): Rom? {
        val romDocument = runCatching { uriHandler.getUriDocument(romUri) }.getOrNull()
        val archiveFileName = romDocument?.name
            ?: romUri.lastPathSegment?.substringAfterLast('/')
            ?: return super.getRomFromUri(romUri, parentUri)

        val inspected = inspectZipForRom(romUri) ?: return null
        val entryExt = inspected.entryName.substringAfterLast('.', "").lowercase()
        if (entryExt in ThreeDS.VIRTUAL_BOY_EXTENSIONS && inspected.vbBytes != null) {
            val parsed = VirtualBoyRomFileProcessor.parseVirtualBoyHeader(inspected.vbBytes, inspected.entryName)
            return Rom(
                name = parsed.title,
                developerName = if (parsed.publisherCode.isNotBlank()) "Nintendo VB (${parsed.publisherCode})" else "Nintendo Virtual Boy",
                fileName = archiveFileName,
                uri = romUri,
                parentTreeUri = parentUri,
                config = RomConfig.default(),
                lastPlayed = null,
                isDsiWareTitle = false,
                isDsiEnhanced = false,
                retroAchievementsHash = parsed.raHash,
                gameCode = parsed.formattedProgramId,
                installedDsiWareTitleId = null,
            )
        }
        return super.getRomFromUri(romUri, parentUri)
    }

    override fun getRomIcon(rom: Rom): Bitmap? {
        return if (rom.isVirtualBoy) {
            VirtualBoyRomFileProcessor.buildVirtualBoyIconBitmap(48)
        } else {
            super.getRomIcon(rom)
        }
    }

    private data class InspectedZipRom(
        val entryName: String,
        val vbBytes: ByteArray?,
    )

    private fun inspectZipForRom(romUri: Uri): InspectedZipRom? {
        val directFile = FileUtils.resolveDirectFileFromExternalStorageUri(romUri)
            ?: romUri.takeIf { it.scheme == "file" || it.scheme == null }?.path?.let(::File)
        if (directFile != null && directFile.isFile && directFile.canRead()) {
            return runCatching {
                ZipFile(directFile).use { zipFile ->
                    val bestEntry = zipFile.entries().asSequence()
                        .filter { !it.isDirectory && isSupportedRomFile(it.name) }
                        .maxWithOrNull(
                            compareBy<ZipEntry> { romEntryPriority(it.name) }
                                .thenBy { it.size.coerceAtLeast(0L) }
                        ) ?: return@use null
                    val ext = bestEntry.name.substringAfterLast('.', "").lowercase()
                    val vbBytes = if (ext in ThreeDS.VIRTUAL_BOY_EXTENSIONS && bestEntry.size in 1L..(16L * 1024L * 1024L)) {
                        zipFile.getInputStream(bestEntry).use { it.readBytes() }
                    } else {
                        null
                    }
                    InspectedZipRom(bestEntry.name, vbBytes)
                }
            }.getOrNull()
        }

        val stream = openRomUriInputStream(romUri) ?: return null
        return runCatching {
            stream.use { raw ->
                ZipInputStream(raw).use { zipStream ->
                    var bestName: String? = null
                    var bestScore = 0
                    var bestVbBytes: ByteArray? = null
                    while (true) {
                        val entry = zipStream.nextEntry ?: break
                        if (entry.isDirectory || !isSupportedRomFile(entry.name)) continue
                        val score = romEntryPriority(entry.name)
                        if (score >= bestScore) {
                            bestScore = score
                            bestName = entry.name
                            val ext = entry.name.substringAfterLast('.', "").lowercase()
                            if (ext in ThreeDS.VIRTUAL_BOY_EXTENSIONS && entry.size <= 16L * 1024L * 1024L) {
                                bestVbBytes = zipStream.readBytes()
                            } else {
                                bestVbBytes = null
                            }
                        }
                    }
                    bestName?.let { InspectedZipRom(it, bestVbBytes) }
                }
            }
        }.getOrNull()
    }

    override fun openBestEntryForUri(romUri: Uri): RomFileStream? {
        val directFile = FileUtils.resolveDirectFileFromExternalStorageUri(romUri)
            ?: romUri.takeIf { it.scheme == "file" || it.scheme == null }?.path?.let(::File)
        if (directFile == null || !directFile.isFile || !directFile.canRead()) {
            return null
        }

        var zipFile: ZipFile? = null
        return try {
            zipFile = ZipFile(directFile)
            val bestEntry = zipFile.entries().asSequence()
                .filter { !it.isDirectory && isSupportedRomFile(it.name) }
                .maxWithOrNull(
                    compareBy<ZipEntry> { romEntryPriority(it.name) }
                        .thenBy { it.size.coerceAtLeast(0L) }
                )
            if (bestEntry == null) {
                runCatching { zipFile.close() }
                return null
            }
            val ext = bestEntry.name.substringAfterLast('.', "3ds").lowercase()
            val entryStream = ZipFileEntryInputStream(
                zipFile.getInputStream(bestEntry).buffered(),
                zipFile,
            )
            RomFileStream(entryStream, SizeUnit.Bytes(bestEntry.size.coerceAtLeast(0L)), ext)
        } catch (_: Throwable) {
            runCatching { zipFile?.close() }
            null
        }
    }

    override fun getNdsEntryStreamInFileStream(fileStream: InputStream): RomFileStream? {
        val zipStream = ZipInputStream(fileStream)
        return getNdsEntryInZipStream(zipStream)?.let { entry ->
            val ext = entry.name.substringAfterLast('.', "3ds").lowercase()
            RomFileStream(zipStream.buffered(), SizeUnit.Bytes(entry.size.coerceAtLeast(0L)), ext)
        }
    }

    private fun getNdsEntryInZipStream(inputStream: ZipInputStream): ZipEntry? {
        while (true) {
            val nextEntry = inputStream.nextEntry ?: break
            if (!nextEntry.isDirectory && isSupportedRomFile(nextEntry.name)) {
                return nextEntry
            }
        }
        return null
    }
}
