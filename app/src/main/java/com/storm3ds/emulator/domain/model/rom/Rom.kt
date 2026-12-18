package com.storm3ds.emulator.domain.model.rom

import android.net.Uri
import com.storm3ds.emulator.domain.model.rom.config.RomConfig
import java.util.*
import kotlin.time.Duration

data class Rom(
    val name: String,
    val developerName: String,
    val fileName: String,
    val uri: Uri,
    val parentTreeUri: Uri?,
    var config: RomConfig,
    var lastPlayed: Date? = null,
    val isDsiWareTitle: Boolean,
    val retroAchievementsHash: String,
    val totalPlayTime: Duration = Duration.ZERO,
    val isFavorite: Boolean = false,
    val installedDsiWareTitleId: Long? = null,
    val installedDsiWareIcon: ByteArray? = null,
    val isDsiEnhanced: Boolean = false,
    val gameCode: String = "",
    val isCloudSgw: Boolean = false,
    val sgwDownloadUrl: String? = null,
    val sgwPlatformTag: String? = null,
    val sgwSizeBytes: Long = 0L,
) {
    val isInstalledDsiWareShortcut: Boolean
        get() = uri.scheme == INSTALLED_DSIWARE_URI_SCHEME

    val isVirtualBoy: Boolean
        get() = gameCode.startsWith("5642", ignoreCase = true) ||
            fileName.endsWith(".vb", ignoreCase = true) ||
            fileName.endsWith(".vboy", ignoreCase = true) ||
            hasVirtualBoyUriHint(uri) ||
            (parentTreeUri != null && hasVirtualBoyUriHint(parentTreeUri))

    private fun hasVirtualBoyUriHint(targetUri: Uri): Boolean {
        val raw = targetUri.toString()
        val decoded = runCatching {
            java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(raw)
        return decoded.endsWith(".vb", ignoreCase = true) ||
            decoded.endsWith(".vboy", ignoreCase = true) ||
            decoded.contains("Nintendo Virtual Boy", ignoreCase = true)
    }

    fun hasSameFileAsRom(other: Rom): Boolean {
        return uri == other.uri
    }

    companion object {
        const val INSTALLED_DSIWARE_URI_SCHEME = "dsiware-installed"

        fun installedDsiWareUri(titleId: Long): Uri {
            val titleIdHex = (titleId and 0xFFFFFFFFL).toString(16).padStart(8, '0')
            return Uri.parse("$INSTALLED_DSIWARE_URI_SCHEME://00030004/$titleIdHex")
        }
    }
}
