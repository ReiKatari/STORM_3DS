package com.storm3ds.emulator.github

import androidx.core.net.toUri
import com.storm3ds.emulator.domain.model.Version
import com.storm3ds.emulator.domain.model.appupdate.UpdateSourceOption
import com.storm3ds.emulator.github.dtos.AssetDto
import com.storm3ds.emulator.github.dtos.ReleaseDto
import kotlin.time.Instant

data class GitHubReleaseCandidate(
    val release: ReleaseDto,
    val asset: AssetDto,
    val version: Version,
    val publishedAt: Instant,
)

object GitHubReleaseSelector {
    fun selectProduction(
        releases: List<ReleaseDto>,
        currentVersion: Version,
        channel: GitHubUpdateChannel,
        skippedVersion: Version?,
        preferLegacyApk: Boolean = false,
    ): GitHubReleaseCandidate? {
        return releases.asSequence()
            .filter(::belongsToConfiguredRepository)
            .filterNot { it.draft }
            .filter { channel == GitHubUpdateChannel.STABLE_AND_PRERELEASE || !it.prerelease }
            .mapNotNull { release ->
                val cleanTag = release.tagName.trim().removePrefix("v").removePrefix("V")
                val version = Version.parseOrNull(cleanTag) ?: Version.parseOrNull(release.tagName) ?: return@mapNotNull null
                if (version.type == Version.ReleaseType.NIGHTLY || version <= currentVersion) {
                    return@mapNotNull null
                }
                if (skippedVersion != null && version == skippedVersion) {
                    return@mapNotNull null
                }
                val matchingAssets = release.assets.filter(::isProductionApk)
                val asset = matchingAssets.firstOrNull { isLegacyApk(it) == preferLegacyApk }
                    ?: matchingAssets.firstOrNull()
                    ?: return@mapNotNull null
                val published = parsePublishedAt(release) ?: Instant.fromEpochMilliseconds(0L)
                GitHubReleaseCandidate(release, asset, version, published)
            }
            .maxWithOrNull(compareBy<GitHubReleaseCandidate> { it.version }.thenBy { it.publishedAt })
    }

    fun selectNightly(releases: List<ReleaseDto>): GitHubReleaseCandidate? {
        return releases.asSequence()
            .filter(::belongsToConfiguredRepository)
            .filterNot { it.draft }
            .mapNotNull { release ->
                val asset = release.assets.firstOrNull(::isNightlyApk) ?: return@mapNotNull null
                val published = parsePublishedAt(release) ?: return@mapNotNull null
                GitHubReleaseCandidate(release, asset, Version.Nightly, published)
            }
            .maxByOrNull { it.publishedAt }
    }

    fun isProductionApk(asset: AssetDto): Boolean {
        val lowerName = asset.name.lowercase()
        return isRepositoryDownload(asset) &&
            (asset.contentType == APK_CONTENT_TYPE || asset.contentType == "application/octet-stream" || asset.contentType.isEmpty()) &&
            lowerName.endsWith(".apk") &&
            ("storm" in lowerName || "storm_3ds" in lowerName || "app" in lowerName) &&
            "nightly" !in lowerName
    }

    fun isNightlyApk(asset: AssetDto): Boolean {
        val lowerName = asset.name.lowercase()
        return isRepositoryDownload(asset) &&
            (asset.contentType == APK_CONTENT_TYPE || asset.contentType == "application/octet-stream" || asset.contentType.isEmpty()) &&
            lowerName.endsWith(".apk") &&
            ("storm" in lowerName || "storm_3ds" in lowerName || "app" in lowerName) &&
            "nightly" in lowerName
    }

    private fun isLegacyApk(asset: AssetDto): Boolean {
        return "legacy" in asset.name.lowercase()
    }

    private fun belongsToConfiguredRepository(release: ReleaseDto): Boolean {
        return release.htmlUrl.startsWith("${GITHUB_RELEASE_URL_PREFIX}tag/", ignoreCase = true) ||
            release.htmlUrl.startsWith(STORM_GAMES_WORLD_RELEASE_URL_PREFIX, ignoreCase = true) ||
            release.htmlUrl.startsWith(STORM_GAMES_WORLD_ALT_RELEASE_URL_PREFIX, ignoreCase = true)
    }

    private fun isRepositoryDownload(asset: AssetDto): Boolean {
        return asset.id > 0 &&
            asset.size >= 0 &&
            (asset.url.startsWith("${GITHUB_RELEASE_URL_PREFIX}download/", ignoreCase = true) ||
                asset.url.startsWith(STORM_GAMES_WORLD_UPLOADS_PREFIX, ignoreCase = true) ||
                asset.url.startsWith(STORM_GAMES_WORLD_ALT_UPLOADS_PREFIX, ignoreCase = true))
    }

    private fun parsePublishedAt(release: ReleaseDto): Instant? {
        return (release.publishedAt ?: release.createdAt)
            ?.let { runCatching { Instant.parse(it) }.getOrNull() }
    }

    fun collectSourcesForVersion(
        releases: List<ReleaseDto>,
        targetVersion: Version,
        preferLegacyApk: Boolean,
        preferredSource: UpdateDownloadSource,
    ): List<UpdateSourceOption> {
        var sgwOption: UpdateSourceOption? = null
        var ghOption: UpdateSourceOption? = null

        for (release in releases) {
            if (!belongsToConfiguredRepository(release) || release.draft) continue
            val cleanTag = release.tagName.trim().removePrefix("v").removePrefix("V")
            val version = Version.parseOrNull(cleanTag) ?: Version.parseOrNull(release.tagName) ?: continue
            if (version != targetVersion) continue

            val matchingAssets = release.assets.filter(::isProductionApk)
            val asset = matchingAssets.firstOrNull { isLegacyApk(it) == preferLegacyApk }
                ?: matchingAssets.firstOrNull()
                ?: continue

            val isSgw = release.htmlUrl.contains("stormgamesworld.ru", ignoreCase = true) ||
                release.htmlUrl.contains("storm-games.world", ignoreCase = true) ||
                asset.url.contains("stormgamesworld.ru", ignoreCase = true) ||
                asset.url.contains("storm-games.world", ignoreCase = true)

            if (isSgw && sgwOption == null) {
                sgwOption = UpdateSourceOption(
                    source = UpdateDownloadSource.STORM_GAMES_WORLD,
                    label = UpdateDownloadSource.STORM_GAMES_WORLD.displayName,
                    downloadUri = asset.url.toUri(),
                    releaseUrl = release.htmlUrl,
                    binarySize = asset.size,
                )
            } else if (!isSgw && ghOption == null) {
                ghOption = UpdateSourceOption(
                    source = UpdateDownloadSource.GITHUB,
                    label = UpdateDownloadSource.GITHUB.displayName,
                    downloadUri = asset.url.toUri(),
                    releaseUrl = release.htmlUrl,
                    binarySize = asset.size,
                )
            }
        }

        val ordered = mutableListOf<UpdateSourceOption>()
        when (preferredSource) {
            UpdateDownloadSource.GITHUB -> {
                ghOption?.let { ordered.add(it) }
                sgwOption?.let { ordered.add(it) }
            }
            UpdateDownloadSource.STORM_GAMES_WORLD,
            UpdateDownloadSource.AUTO -> {
                sgwOption?.let { ordered.add(it) }
                ghOption?.let { ordered.add(it) }
            }
        }
        return ordered
    }
}
