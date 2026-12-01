package com.storm3ds.emulator.domain.model.appupdate

import android.net.Uri
import com.storm3ds.emulator.domain.model.Version
import com.storm3ds.emulator.github.UpdateDownloadSource
import kotlin.time.Instant

data class UpdateSourceOption(
    val source: UpdateDownloadSource,
    val id: Long,
    val downloadUri: Uri,
    val binarySize: Long,
    val sourceReleaseUrl: String,
    val releaseTag: String,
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
    val mirrorSources: Map<UpdateDownloadSource, UpdateSourceOption> = emptyMap(),
) {

    fun withSelectedSource(source: UpdateDownloadSource): AppUpdate {
        val option = mirrorSources[source] ?: return this
        return copy(
            id = option.id,
            downloadUri = option.downloadUri,
            binarySize = option.binarySize,
            sourceReleaseUrl = option.sourceReleaseUrl,
            releaseTag = option.releaseTag,
        )
    }

    enum class Type {
        PRODUCTION,
        NIGHTLY,
    }
}
