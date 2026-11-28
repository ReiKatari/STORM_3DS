package com.storm3ds.emulator.domain.model.appupdate

import android.net.Uri
import com.storm3ds.emulator.domain.model.Version
import com.storm3ds.emulator.github.UpdateDownloadSource
import kotlin.time.Instant

data class UpdateSourceOption(
    val source: UpdateDownloadSource,
    val label: String,
    val downloadUri: Uri,
    val releaseUrl: String,
    val binarySize: Long,
)

data class AppUpdate(
    val type: Type,
    val id: Long,
    val downloadUri: Uri,
    val newVersion: Version,
    val description: String,
    val binarySize: Long,
    val updateDate: Instant,
    val releaseTag: String,
    val sourceReleaseUrl: String,
    val availableSources: List<UpdateSourceOption> = emptyList(),
) {

    enum class Type {
        PRODUCTION,
        NIGHTLY,
    }
}
