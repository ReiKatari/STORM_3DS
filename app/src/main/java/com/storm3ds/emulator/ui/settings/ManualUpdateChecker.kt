package com.storm3ds.emulator.ui.settings

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import com.storm3ds.emulator.BuildConfig
import com.storm3ds.emulator.R
import com.storm3ds.emulator.domain.model.DownloadProgress
import com.storm3ds.emulator.domain.model.Version
import com.storm3ds.emulator.domain.model.appupdate.AppUpdate
import com.storm3ds.emulator.domain.model.appupdate.UpdateSourceOption
import com.storm3ds.emulator.domain.services.UpdateInstallManager
import com.storm3ds.emulator.github.GitHubReleaseCandidate
import com.storm3ds.emulator.github.GitHubReleaseSelector
import com.storm3ds.emulator.github.GitHubUpdateChannel
import com.storm3ds.emulator.github.PREF_KEY_GITHUB_UPDATE_CHANNEL
import com.storm3ds.emulator.github.PREF_KEY_UPDATE_DOWNLOAD_SOURCE
import com.storm3ds.emulator.github.StormUpdateMirrorClient
import com.storm3ds.emulator.github.UpdateDownloadSource
import com.storm3ds.emulator.github.services.GitHubUpdateInstallManager
import com.storm3ds.emulator.ui.updates.showStormUpdateAvailableDialog
import com.storm3ds.emulator.ui.updates.showStormUpdateInfoDialog
import com.storm3ds.emulator.ui.updates.showStormUpdateProgressDialog
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import io.noties.markwon.Markwon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.io.File

object ManualUpdateChecker {

    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface UpdateEntryPoint {
        fun updateInstallManager(): UpdateInstallManager
        fun markwon(): Markwon
    }

    private val fallbackScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var activeCheckJob: Job? = null
    private var activeDownloadJob: Job? = null
    private var activeUpdateDialog: Dialog? = null
    private var activeProgressDialog: Dialog? = null
    private var sessionSkippedVersion: Version? = null
    private val progressFlow = MutableStateFlow<DownloadProgress?>(null)

    internal fun unwrapActivity(context: Context?): Activity? {
        var current: Context? = context
        var hops = 0
        while (current is ContextWrapper && hops < 16) {
            if (current is Activity) {
                return current
            }
            current = current.baseContext
            hops++
        }
        return current as? Activity
    }

    private tailrec fun findLifecycleOwner(context: Context?): LifecycleOwner? = when (context) {
        is LifecycleOwner -> context
        is ContextWrapper -> findLifecycleOwner(context.baseContext)
        else -> null
    }

    fun checkNow(context: Context) {
        val appContext = context.applicationContext
        val defaultPrefs = PreferenceManager.getDefaultSharedPreferences(appContext)
        defaultPrefs.edit()
            .remove("github_updates_skip_version")
            .remove("github_updates_last_check")
            .apply()

        runCatching {
            appContext.getSharedPreferences("preferences-github", Context.MODE_PRIVATE)
                .edit()
                .remove("github_updates_skip_version")
                .remove("github_updates_last_check")
                .apply()
        }

        Toast.makeText(appContext, R.string.v800_checking_updates, Toast.LENGTH_SHORT).show()

        val owner = findLifecycleOwner(context)
        val launchScope = owner?.lifecycleScope ?: fallbackScope

        activeCheckJob?.cancel()
        activeCheckJob = launchScope.launch {
            try {
                val currentVersionStr = (runCatching {
                    appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName
                }.getOrNull() ?: BuildConfig.VERSION_NAME).removePrefix("v").removePrefix("V")

                val fetchResult = StormUpdateMirrorClient.fetchReleasesWithStatus()
                if (!fetchResult.anySourceSucceeded && fetchResult.releases.isEmpty()) {
                    Toast.makeText(appContext, R.string.v800_update_error, Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val activity = unwrapActivity(context)
                if (activity == null || activity.isFinishing || activity.isDestroyed) {
                    return@launch
                }

                val currentVersion = Version.parseOrNull(currentVersionStr) ?: Version.fromString(BuildConfig.VERSION_NAME)
                val channel = GitHubUpdateChannel.fromPreference(
                    defaultPrefs.getString(PREF_KEY_GITHUB_UPDATE_CHANNEL, GitHubUpdateChannel.STABLE.preferenceValue)
                )
                val preferLegacyApk = !runCatching {
                    appContext.resources.getBoolean(R.bool.adrenotools_enabled)
                }.getOrDefault(true)

                val candidate = GitHubReleaseSelector.selectProduction(
                    releases = fetchResult.releases,
                    currentVersion = currentVersion,
                    channel = channel,
                    skippedVersion = null,
                    preferLegacyApk = preferLegacyApk,
                )

                if (candidate != null) {
                    val preferredSource = UpdateDownloadSource.fromPreference(
                        defaultPrefs.getString(
                            PREF_KEY_UPDATE_DOWNLOAD_SOURCE,
                            UpdateDownloadSource.AUTO.preferenceValue,
                        ),
                    )
                    val sources = GitHubReleaseSelector.collectSourcesForVersion(
                        releases = fetchResult.releases,
                        targetVersion = candidate.version,
                        preferLegacyApk = preferLegacyApk,
                        preferredSource = preferredSource,
                    )
                    showStyledUpdateDialog(activity, owner, candidate, currentVersionStr, sources)
                } else {
                    activeUpdateDialog?.dismiss()
                    activeUpdateDialog = showStormUpdateInfoDialog(
                        context = activity,
                        title = appContext.getString(R.string.v800_update_up_to_date_title),
                        message = appContext.getString(R.string.v800_update_up_to_date_msg, currentVersionStr),
                        versionBadge = currentVersionStr,
                    )
                }
            } catch (_: Throwable) {
                val activity = unwrapActivity(context)
                if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
                    activeUpdateDialog?.dismiss()
                    activeUpdateDialog = showStormUpdateInfoDialog(
                        context = activity,
                        title = appContext.getString(R.string.v800_update_error),
                        message = appContext.getString(R.string.v800_update_error),
                        isError = true,
                        onRetry = { checkNow(activity) },
                    )
                } else {
                    Toast.makeText(appContext, R.string.v800_update_error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showStyledUpdateDialog(
        activity: Activity,
        owner: LifecycleOwner?,
        candidate: GitHubReleaseCandidate,
        currentVersionStr: String,
        sources: List<UpdateSourceOption>,
    ) {
        val remoteVersion = candidate.release.tagName.removePrefix("v").removePrefix("V")
        val rawBody = candidate.release.body.ifBlank { candidate.release.name }
        val primary = sources.firstOrNull()

        activeUpdateDialog?.dismiss()
        activeUpdateDialog = showStormUpdateAvailableDialog(
            context = activity,
            currentVersion = currentVersionStr,
            newVersion = remoteVersion,
            changelogMd = rawBody,
            binarySizeBytes = primary?.binarySize ?: candidate.asset.size,
            publishedEpochMillis = candidate.publishedAt.toEpochMilliseconds(),
            sourceReleaseUrl = primary?.releaseUrl ?: candidate.release.htmlUrl,
            downloadUrl = primary?.downloadUri?.toString() ?: candidate.asset.url,
            availableSources = sources,
            onUpdateNow = { startVerifiedUpdateDownload(activity, owner, candidate, primary) },
            onSelectSourceUpdate = { chosen ->
                startVerifiedUpdateDownload(activity, owner, candidate, chosen)
            },
            onRemindLater = {},
            onSkipVersion = { sessionSkippedVersion = candidate.version },
        )
    }

    private fun startVerifiedUpdateDownload(
        activity: Activity,
        owner: LifecycleOwner?,
        candidate: GitHubReleaseCandidate,
        selectedSource: UpdateSourceOption? = null,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        if (activeDownloadJob?.isActive == true) return
        val appContext = activity.applicationContext

        val effectiveUrl = selectedSource?.downloadUri ?: Uri.parse(candidate.asset.url)
        val effectiveSize = selectedSource?.binarySize ?: candidate.asset.size
        val effectivePageUrl = selectedSource?.releaseUrl ?: candidate.release.htmlUrl

        val appUpdate = AppUpdate(
            type = AppUpdate.Type.PRODUCTION,
            id = candidate.asset.id,
            downloadUri = effectiveUrl,
            newVersion = candidate.version,
            description = candidate.release.body,
            binarySize = effectiveSize,
            updateDate = candidate.publishedAt,
            releaseTag = candidate.release.tagName,
            sourceReleaseUrl = effectivePageUrl,
        )

        val installManager = runCatching {
            EntryPointAccessors.fromApplication(appContext, UpdateEntryPoint::class.java).updateInstallManager()
        }.getOrElse {
            GitHubUpdateInstallManager(appContext)
        }

        progressFlow.value = DownloadProgress.DownloadUpdate(candidate.asset.size.coerceAtLeast(0L), 0L)
        activeProgressDialog?.dismiss()
        activeProgressDialog = showStormUpdateProgressDialog(
            context = activity,
            versionLabel = candidate.release.tagName,
            progressFlow = progressFlow,
            onMoveToBackground = { activeProgressDialog = null },
        )

        val scope = owner?.lifecycleScope ?: fallbackScope
        activeDownloadJob = scope.launch {
            try {
                installManager.downloadAndInstallUpdate(appUpdate).collectLatest { progress ->
                    when (progress) {
                        is DownloadProgress.DownloadUpdate -> {
                            progressFlow.value = progress
                        }
                        is DownloadProgress.DownloadComplete -> {
                            progressFlow.value = progress
                            runCatching { activeProgressDialog?.dismiss() }
                            activeProgressDialog = null
                        }
                        is DownloadProgress.DownloadFailed -> {
                            progressFlow.value = progress
                            runCatching { activeProgressDialog?.dismiss() }
                            activeProgressDialog = null
                            Toast.makeText(appContext, R.string.update_download_failed, Toast.LENGTH_LONG).show()
                        }
                        is DownloadProgress.InstallPermissionRequired -> {
                            progressFlow.value = progress
                            runCatching { activeProgressDialog?.dismiss() }
                            activeProgressDialog = null
                            Toast.makeText(appContext, R.string.update_install_permission_required, Toast.LENGTH_LONG).show()
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.isFinishing && !activity.isDestroyed) {
                                if (owner != null) {
                                    val pendingFile = File(progress.apkPath)
                                    val resumeObserver = object : LifecycleEventObserver {
                                        override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                                            if (event == Lifecycle.Event.ON_RESUME) {
                                                val concreteMgr = (installManager as? GitHubUpdateInstallManager)
                                                    ?: GitHubUpdateInstallManager(appContext)
                                                if (concreteMgr.canRequestPackageInstalls()) {
                                                    source.lifecycle.removeObserver(this)
                                                    if (!concreteMgr.openInstaller(pendingFile)) {
                                                        Toast.makeText(appContext, R.string.update_download_failed, Toast.LENGTH_LONG).show()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    owner.lifecycle.addObserver(resumeObserver)
                                }
                                runCatching {
                                    activity.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                            Uri.parse("package:${appContext.packageName}"),
                                        )
                                    )
                                }.onFailure {
                                    Toast.makeText(appContext, R.string.update_download_failed, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }
            } catch (_: Throwable) {
                runCatching { activeProgressDialog?.dismiss() }
                activeProgressDialog = null
                Toast.makeText(appContext, R.string.update_download_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
}
