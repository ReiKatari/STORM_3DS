package com.storm3ds.emulator.common.romprocessors

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.storm3ds.emulator.common.uridelegates.UriHandler
import com.storm3ds.emulator.domain.model.RomInfo
import com.storm3ds.emulator.domain.model.RomMetadata
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.domain.model.rom.config.RomConfig
import com.storm3ds.emulator.nativebridge.NativeLibrary
import com.storm3ds.emulator.utils.FileUtils
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32

data class ParsedVirtualBoyHeader(
    val valid: Boolean,
    val title: String,
    val publisherCode: String,
    val romCode: String,
    val regionCode: String,
    val crc32: Long,
    val programId: Long,
    val formattedProgramId: String,
    val raHash: String,
)

class VirtualBoyRomFileProcessor(
    private val context: Context,
    private val uriHandler: UriHandler,
) : RomFileProcessor {

    companion object {
        private const val VB_TITLE_ID_PREFIX = 0x5642000000000000L
        private const val MAX_VB_ROM_BYTES = 16 * 1024 * 1024

        private fun stemFromFileName(fileName: String): String {
            return fileName.substringAfterLast('/')
                .substringAfterLast('\\')
                .substringBeforeLast('.')
                .substringBefore(" (")
                .trim()
        }

        private fun cleanPrintableAscii(bytes: ByteArray, offset: Int, length: Int): String {
            if (offset < 0 || offset + length > bytes.size) return ""
            val sb = StringBuilder(length)
            for (i in offset until offset + length) {
                val c = bytes[i].toInt() and 0xFF
                when {
                    c in 0x20..0x7E -> sb.append(c.toChar())
                    c != 0 -> sb.append(' ')
                }
            }
            return sb.toString().trim()
        }

        fun computeMd5(romBytes: ByteArray): String {
            val digest = MessageDigest.getInstance("MD5")
            digest.update(romBytes)
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        fun parseVirtualBoyHeader(romBytes: ByteArray, fallbackFileName: String): ParsedVirtualBoyHeader {
            if (romBytes.isEmpty()) {
                return ParsedVirtualBoyHeader(
                    valid = false,
                    title = stemFromFileName(fallbackFileName).ifBlank { "Virtual Boy Game" },
                    publisherCode = "",
                    romCode = "",
                    regionCode = "WW",
                    crc32 = 0L,
                    programId = VB_TITLE_ID_PREFIX,
                    formattedProgramId = String.format("%016X", VB_TITLE_ID_PREFIX),
                    raHash = "",
                )
            }

            val crc = CRC32().apply { update(romBytes) }.value and 0xFFFFFFFFL
            val programId = VB_TITLE_ID_PREFIX or crc
            val formattedProgramId = String.format("%016X", programId)
            val raHash = computeMd5(romBytes)
            val fallbackTitle = stemFromFileName(fallbackFileName).ifBlank { "Virtual Boy Game" }

            if (romBytes.size < 0x220) {
                return ParsedVirtualBoyHeader(
                    valid = true,
                    title = fallbackTitle,
                    publisherCode = "",
                    romCode = "",
                    regionCode = "WW",
                    crc32 = crc,
                    programId = programId,
                    formattedProgramId = formattedProgramId,
                    raHash = raHash,
                )
            }

            val hdr = romBytes.size - 0x220
            var rawTitle = cleanPrintableAscii(romBytes, hdr, 20)
            if (rawTitle.isBlank() ||
                rawTitle == "Sample VB ROM Header" ||
                rawTitle.startsWith("VIRTUAL BOY")
            ) {
                rawTitle = fallbackTitle
            }
            val title = rawTitle.ifBlank { "Virtual Boy Game" }
            val publisherCode = cleanPrintableAscii(romBytes, hdr + 0x19, 2)
            val romCode = cleanPrintableAscii(romBytes, hdr + 0x1B, 4)
            val regionChar = romCode.getOrNull(3)?.uppercaseChar()
            val regionCode = when (regionChar) {
                'E' -> "USA"
                'J' -> "JPN"
                'P' -> "EUR"
                else -> "WW"
            }

            return ParsedVirtualBoyHeader(
                valid = true,
                title = title,
                publisherCode = publisherCode,
                romCode = romCode,
                regionCode = regionCode,
                crc32 = crc,
                programId = programId,
                formattedProgramId = formattedProgramId,
                raHash = raHash,
            )
        }

        fun buildVirtualBoyIconBitmap(size: Int = 48): Bitmap {
            val s = size.coerceAtLeast(16)
            val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(0xFF140508.toInt())

            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = (s / 24f).coerceAtLeast(1.5f)
                color = 0xFFDC2626.toInt()
            }
            val inset = s * 0.08f
            canvas.drawRoundRect(
                RectF(inset, inset, s - inset, s - inset),
                s * 0.16f,
                s * 0.16f,
                borderPaint,
            )

            val visorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFF28090E.toInt()
            }
            val visorRect = RectF(s * 0.16f, s * 0.24f, s * 0.84f, s * 0.66f)
            canvas.drawRoundRect(visorRect, s * 0.12f, s * 0.12f, visorPaint)
            canvas.drawRoundRect(visorRect, s * 0.12f, s * 0.12f, borderPaint)

            val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = 0xFFFF2A2A.toInt()
            }
            canvas.drawCircle(s * 0.36f, s * 0.45f, s * 0.085f, lensPaint)
            canvas.drawCircle(s * 0.64f, s * 0.45f, s * 0.085f, lensPaint)

            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0xFFFCA5A5.toInt()
                textSize = s * 0.18f
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
            canvas.drawText("VB", s * 0.5f, s * 0.85f, labelPaint)
            return bmp
        }
    }

    private fun readRomBytes(uri: Uri): ByteArray? {
        return runCatching {
            val resolved = runCatching { NativeLibrary.resolveNativeOrContentPath(uri) }.getOrDefault("")
                .removePrefix("!")
            val directFile = if (resolved.isNotBlank() && !resolved.startsWith("content://")) {
                File(resolved)
            } else {
                FileUtils.resolveDirectFileFromExternalStorageUri(uri)
            }
            if (directFile != null && directFile.isFile && directFile.length() in 1L..MAX_VB_ROM_BYTES) {
                directFile.readBytes()
            } else {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val bytes = input.readBytes()
                    if (bytes.size in 1..MAX_VB_ROM_BYTES) bytes else null
                }
            }
        }.getOrNull()
    }

    override fun getRomFromUri(romUri: Uri, parentUri: Uri?): Rom? {
        return runCatching {
            val doc = uriHandler.getUriDocument(romUri)
            val fallbackFileName = doc?.name
                ?: romUri.lastPathSegment?.substringAfterLast('/')
                ?: "game.vb"
            val bytes = readRomBytes(romUri)
            val parsed = bytes?.let { parseVirtualBoyHeader(it, fallbackFileName) }
            val fallbackTitle = stemFromFileName(fallbackFileName).ifBlank { "Virtual Boy Game" }
            val title = parsed?.title?.ifBlank { fallbackTitle } ?: fallbackTitle
            val crcSeed = parsed?.formattedProgramId
                ?: String.format("%016X", VB_TITLE_ID_PREFIX or (fallbackFileName.hashCode().toLong() and 0xFFFFFFFFL))

            Rom(
                name = title,
                developerName = if (!parsed?.publisherCode.isNullOrBlank()) "Nintendo VB (${parsed?.publisherCode})" else "Nintendo Virtual Boy",
                fileName = fallbackFileName,
                uri = romUri,
                parentTreeUri = parentUri,
                config = RomConfig.default(),
                lastPlayed = null,
                isDsiWareTitle = false,
                isDsiEnhanced = false,
                retroAchievementsHash = parsed?.raHash.orEmpty(),
                gameCode = crcSeed,
                installedDsiWareTitleId = null,
            )
        }.getOrNull()
    }

    override fun getRomIcon(rom: Rom): Bitmap? = buildVirtualBoyIconBitmap(48)

    override fun getRomInfo(rom: Rom): RomInfo {
        val headerChecksum = rom.gameCode.takeLast(8).toLongOrNull(16)?.toUInt() ?: 0u
        return RomInfo(
            gameCode = rom.gameCode,
            headerChecksum = headerChecksum,
            gameTitle = rom.name,
            gameName = rom.name,
            isDsiWareTitle = false,
        )
    }

    fun getRomMetadata(romUri: Uri): RomMetadata? {
        val doc = uriHandler.getUriDocument(romUri)
        val fallbackFileName = doc?.name
            ?: romUri.lastPathSegment?.substringAfterLast('/')
            ?: "game.vb"
        val bytes = readRomBytes(romUri) ?: return null
        val parsed = parseVirtualBoyHeader(bytes, fallbackFileName)
        return RomMetadata(
            romTitle = parsed.title,
            developerName = if (parsed.publisherCode.isNotBlank()) "Nintendo VB (${parsed.publisherCode})" else "Nintendo Virtual Boy",
            isDSiWareTitle = false,
            isDSiEnhanced = false,
            retroAchievementsHash = parsed.raHash,
            gameCode = parsed.formattedProgramId,
            titleId = parsed.programId,
        )
    }

    override suspend fun getRealRomUri(rom: Rom): Uri = rom.uri
}
