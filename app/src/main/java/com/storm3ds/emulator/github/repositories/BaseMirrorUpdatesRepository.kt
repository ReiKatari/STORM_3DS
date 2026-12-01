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
import com.storm3ds.emulator.domain.model.appupdate.UpdateSourceOption
import com.storm3ds.emulator.domain.repositories.UpdatesRepository
import com.storm3ds.emulator.github.GitHubReleaseSelector
import com.storm3ds.emulator.github.GitHubUpdateChannel
import com.storm3ds.emulator.github.GitHubUpdateCheckPolicy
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

    override suspend fun checkNewUpdate(ignorePreferences: Boolean): Result<AppUpdate?> {
        if (ignorePreferences) {
            sessionSkippedVersion = null
        }

        val updatesEnabled = ignorePreferences || settingsPreferences.getBoolean(PREF_KEY_GITHUB_CHECK_FOR_UPDATES, true)
        if (!ignorePreferences) {
            val lastCheckMillis = statePreferences.getLong(KEY_LAST_UPDATE_CHECK, -1L)
            if (!GitHubUpdateCheckPolicy.shouldCheckProduction(updatesEnabled, lastCheckMillis, nowMillis())) {
                return Result.success(null)
            }
        }

        return suspendRunCatching {
            val result = StormUpdateMirrorClient.fetchReleasesWithStatus(primaryFetcher)
            if (!result.anySourceSucceeded && result.releases.isEmpty() && ignorePreferences) {
                throw java.io.IOException("Unable to reach update servers")
            }
            result.releases
        }.suspendMapCatching { releases ->
            updateLastUpdateCheckTime()
            if (releases.isEmpty()) {
                return@suspendMapCatching null
            }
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
            val persistedSkip = if (!ignorePreferences) {
                runCatching {
                    statePreferences.getString(KEY_SKIP_VERSION, null)?.let(Version::fromString)
                }.getOrNull()
            } else {
                null
            }
            val effectiveSkip = sessionSkippedVersion ?: persistedSkip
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

            val preferredSource = UpdateDownloadSource.fromPreference(
                settingsPreferences.getString(
                    PREF_KEY_UPDATE_DOWNLOAD_SOURCE,
                    UpdateDownloadSource.ASK.preferenceValue,
                ),
            )

            GitHubReleaseSelector.selectProduction(
                releases = releases,
                currentVersion = currentVersion,
                channel = channel,
                skippedVersion = effectiveSkip,
                preferLegacyApk = preferLegacyApk,
                preferredSource = preferredSource,
            )?.let { candidate ->
                val options = candidate.mirrorSources.mapValues { (src, item) ->
                    UpdateSourceOption(
                        source = src,
                        id = item.asset.id,
                        downloadUri = item.asset.url.toUri(),
                        binarySize = item.asset.size,
                        sourceReleaseUrl = item.release.htmlUrl,
                        releaseTag = item.release.tagName,
                    )
                }
                AppUpdate(
                    type = AppUpdate.Type.PRODUCTION,
                    id = candidate.asset.id,
                    downloadUri = candidate.asset.url.toUri(),
                    newVersion = candidate.version,
                    description = candidate.release.body,
                    binarySize = candidate.asset.size,
                    updateDate = candidate.publishedAt,
                    releaseTag = candidate.release.tagName,
                    sourceReleaseUrl = candidate.release.htmlUrl,
                    mirrorSources = options,
                )
            }
        }
    }

    override suspend fun checkNewUpdateManually(): Result<AppUpdate?> {
        clearSkippedVersion()
        statePreferences.edit {
            remove(KEY_LAST_UPDATE_CHECK)
        }
        return checkNewUpdate(ignorePreferences = true)
    }

    override fun skipUpdate(update: AppUpdate) {
        sessionSkippedVersion = update.newVersion
        statePreferences.edit {
            putString(KEY_SKIP_VERSION, update.newVersion.toString())
        }
    }

    override fun clearSkippedVersion() {
        sessionSkippedVersion = null
        statePreferences.edit {
            remove(KEY_SKIP_VERSION)
        }
    }

    override fun notifyUpdateDownloaded(update: AppUpdate) = Unit

    private fun updateLastUpdateCheckTime() {
        statePreferences.edit {
            putLong(KEY_LAST_UPDATE_CHECK, nowMillis())
        }
    }
}
