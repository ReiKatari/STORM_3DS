package com.storm3ds.emulator.github.repositories

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.core.net.toUri
import com.storm3ds.emulator.R
import com.storm3ds.emulator.common.suspendMapCatching
import com.storm3ds.emulator.common.suspendRunCatching
import com.storm3ds.emulator.domain.model.Version
import com.storm3ds.emulator.domain.model.appupdate.AppUpdate
import com.storm3ds.emulator.domain.repositories.UpdatesRepository
import com.storm3ds.emulator.github.GitHubReleaseSelector
import com.storm3ds.emulator.github.GitHubUpdateChannel
import com.storm3ds.emulator.github.PREF_KEY_GITHUB_CHECK_FOR_UPDATES
import com.storm3ds.emulator.github.PREF_KEY_GITHUB_UPDATE_CHANNEL
import com.storm3ds.emulator.github.PREF_KEY_UPDATE_DOWNLOAD_SOURCE
import com.storm3ds.emulator.github.StormUpdateMirrorClient
import com.storm3ds.emulator.github.UpdateDownloadSource
import com.storm3ds.emulator.github.dtos.ReleaseDto
import com.storm3ds.emulator.utils.PackageManagerCompat

open class BaseMirrorUpdatesRepository(
    private val context: Context,
    private val settingsPreferences: SharedPreferences,
    private val statePreferences: SharedPreferences,
    private val defaultAdrenotoolsEnabled: Boolean,
    private val primaryFetcher: (suspend () -> List<ReleaseDto>)? = null,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : UpdatesRepository {
    companion object {
        private const val KEY_SKIP_VERSION = "github_updates_skip_version"
        private const val KEY_LAST_UPDATE_CHECK = "github_updates_last_check"
    }

    private var sessionSkippedVersion: Version? = null

    init {
        // Clear old persistent keys on startup so updates are never permanently blocked
        statePreferences.edit {
            remove(KEY_SKIP_VERSION)
            remove(KEY_LAST_UPDATE_CHECK)
        }
    }

    override suspend fun checkNewUpdate(ignorePreferences: Boolean): Result<AppUpdate?> {
        if (ignorePreferences) {
            sessionSkippedVersion = null
        }
        statePreferences.edit {
            remove(KEY_SKIP_VERSION)
            remove(KEY_LAST_UPDATE_CHECK)
        }

        val updatesEnabled = ignorePreferences || settingsPreferences.getBoolean(PREF_KEY_GITHUB_CHECK_FOR_UPDATES, true)
        if (!updatesEnabled) {
            return Result.success(null)
        }

        return suspendRunCatching {
            val result = StormUpdateMirrorClient.fetchReleasesWithStatus(primaryFetcher)
            if (!result.anySourceSucceeded && result.releases.isEmpty()) {
                throw java.io.IOException("Unable to reach update servers")
            }
            result.releases
        }.suspendMapCatching { releases ->
            if (releases.isEmpty()) {
                return@suspendMapCatching null
            }
            updateLastUpdateCheckTime()
            val packageInfo = PackageManagerCompat.getPackageInfo(
                context.packageManager,
                context.packageName,
                0,
            )
            val currentVersion = Version.fromString(
                requireNotNull(packageInfo.versionName) { "Installed versionName is missing" },
            )
            val channel = GitHubUpdateChannel.fromPreference(
                settingsPreferences.getString(
                    PREF_KEY_GITHUB_UPDATE_CHANNEL,
                    GitHubUpdateChannel.STABLE.preferenceValue,
                ),
            )
            val preferLegacyApk = !runCatching {
                context.resources.getBoolean(R.bool.adrenotools_enabled)
            }.getOrDefault(defaultAdrenotoolsEnabled)

            if (currentVersion.type == Version.ReleaseType.NIGHTLY) {
                GitHubReleaseSelector.selectNightly(releases)?.let { candidate ->
                    return@suspendMapCatching AppUpdate(
                        type = AppUpdate.Type.NIGHTLY,
                        id = candidate.asset.id,
                        downloadUri = candidate.asset.url.toUri(),
                        newVersion = candidate.version,
                        description = candidate.release.body,
                        binarySize = candidate.asset.size,
                        updateDate = candidate.publishedAt,
                        releaseTag = candidate.release.tagName,
                        sourceReleaseUrl = candidate.release.htmlUrl,
                    )
                }
            }

            GitHubReleaseSelector.selectProduction(
                releases = releases,
                currentVersion = currentVersion,
                channel = channel,
                skippedVersion = sessionSkippedVersion,
                preferLegacyApk = preferLegacyApk,
            )?.let { candidate ->
                val defaultPrefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                val preferredSource = UpdateDownloadSource.fromPreference(
                    defaultPrefs.getString(
                        PREF_KEY_UPDATE_DOWNLOAD_SOURCE,
                        UpdateDownloadSource.AUTO.preferenceValue,
                    ),
                )
                val sourceOptions = GitHubReleaseSelector.collectSourcesForVersion(
                    releases = releases,
                    targetVersion = candidate.version,
                    preferLegacyApk = preferLegacyApk,
                    preferredSource = preferredSource,
                )
                val primary = sourceOptions.firstOrNull()
                AppUpdate(
                    type = AppUpdate.Type.PRODUCTION,
                    id = candidate.asset.id,
                    downloadUri = primary?.downloadUri ?: candidate.asset.url.toUri(),
                    newVersion = candidate.version,
                    description = candidate.release.body,
                    binarySize = primary?.binarySize ?: candidate.asset.size,
                    updateDate = candidate.publishedAt,
                    releaseTag = candidate.release.tagName,
                    sourceReleaseUrl = primary?.releaseUrl ?: candidate.release.htmlUrl,
                    availableSources = sourceOptions,
                )
            }
        }
    }

    override suspend fun checkNewUpdateManually(): Result<AppUpdate?> {
        sessionSkippedVersion = null
        return checkNewUpdate(ignorePreferences = true)
    }

    override fun skipUpdate(update: AppUpdate) {
        sessionSkippedVersion = update.newVersion
    }

    override fun notifyUpdateDownloaded(update: AppUpdate) = Unit

    private fun updateLastUpdateCheckTime() {
        statePreferences.edit {
            putLong(KEY_LAST_UPDATE_CHECK, nowMillis())
        }
    }
}
