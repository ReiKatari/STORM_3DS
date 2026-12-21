package com.storm3ds.emulator

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.storm3ds.emulator.common.UriFileHandler
import com.storm3ds.emulator.common.uridelegates.UriHandler
import com.storm3ds.emulator.domain.repositories.SettingsRepository
import com.storm3ds.emulator.ui.common.views.ButtonThemeManager
import com.storm3ds.emulator.ui.romlist.RomDisplayNameManager
import com.storm3ds.emulator.ui.theme.AppOrientationManager
import com.storm3ds.emulator.ui.theme.AppThemeManager
import com.storm3ds.emulator.impl.AppLogFileRecorder
import com.storm3ds.emulator.impl.SettingsBackupManager
import com.storm3ds.emulator.impl.retroachievements.offline.HardcoreOfflineLossTracker
import android.system.Os
import android.util.Log
import java.io.File
import com.storm3ds.emulator.migrations.Migrator
import javax.inject.Inject

@HiltAndroidApp
class MelonDSApplication : Application(), Configuration.Provider {
    companion object {
        var appContext: Context? = null
            private set
        const val NOTIFICATION_CHANNEL_ID_BACKGROUND_TASKS = "channel_cheat_importing"
        const val NOTIFICATION_CHANNEL_ID_APP_UPDATES = "channel_app_updates"
        private const val NOTIFICATION_ID_HARDCORE_OFFLINE_LOSS = 2002
        private val isMigrating = java.util.concurrent.atomic.AtomicBoolean(false)
        @Volatile
        private var lastMigrationTime = 0L
        private val migrationScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.Dispatchers.IO + kotlinx.coroutines.SupervisorJob()
        )

        private fun isDirectoryWritable(dir: File): Boolean {
            return runCatching {
                if (!dir.exists() && !dir.mkdirs()) return@runCatching false
                if (!dir.isDirectory || !dir.canWrite()) return@runCatching false
                val probe = File.createTempFile(".storm_write_probe_", null, dir)
                probe.delete()
                true
            }.getOrDefault(false)
        }

        fun migrateStorageToRoot(context: Context, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (!force && (now - lastMigrationTime < 30_000L)) return
            if (!isMigrating.compareAndSet(false, true)) return

            migrationScope.launch {
                try {
                    val rootBase = File(android.os.Environment.getExternalStorageDirectory(), "STORM 3DS")
                    if (!rootBase.exists()) rootBase.mkdirs()
                    val savesDir = File(rootBase, "saves").apply { mkdirs() }
                    val quicksavesDir = File(rootBase, "quicksaves").apply { mkdirs() }
                    val texturesDir = File(rootBase, "textures").apply { mkdirs() }
                    val logsDir = File(rootBase, "logs").apply { mkdirs() }
                    val cheatsDir = File(rootBase, "cheats").apply { mkdirs() }
                    val screenshotsDir = File(rootBase, "screenshots").apply { mkdirs() }

                    // Clean up old /Download/STORM 3DS LOGS folder
                    val downloadDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                    val oldLogsDir = File(downloadDir, "STORM 3DS LOGS")
                    if (oldLogsDir.exists()) {
                        oldLogsDir.deleteRecursively()
                    }

                    val copyDir = { src: File, dst: File ->
                        if (src.exists() && src.isDirectory) {
                            src.listFiles()?.forEach { file ->
                                // Clean up duplicate SAF artifact files like "firmware (1).bin"
                                if (file.name.contains(" (") && file.name.endsWith(").bin")) {
                                    file.delete()
                                    return@forEach
                                }
                                // Skip 0-byte corrupt files
                                if (file.isFile && file.length() == 0L) {
                                    file.delete()
                                    return@forEach
                                }
                                val target = File(dst, file.name)
                                if (!target.exists() || (target.length() == 0L && file.length() > 0L) || (target.length() > 0L && file.length() > 0L && target.lastModified() < file.lastModified())) {
                                    runCatching { file.copyTo(target, overwrite = true) }
                                }
                            }
                        }
                    }

                    // Clean up duplicate/stray files in 3DS sysdata/bios directory if it exists
                    val biosDir = File(rootBase, "bios")
                    if (biosDir.exists() && biosDir.isDirectory) {
                        biosDir.listFiles()?.forEach { f ->
                            if (f.name.contains(" (") && f.name.endsWith(").bin")) {
                                f.delete()
                            }
                        }
                    }

                    // Migrate remaining JSON and cache directories to /storage/emulated/0/STORM 3DS/ before purging
                    val settingsDir = File(rootBase, "settings").apply { mkdirs() }
                    val iconsDir = File(rootBase, "icons").apply { mkdirs() }
                    val saveStateScreenshotsDir = File(screenshotsDir, "savestates").apply { mkdirs() }
                    val cacheRootDir = File(rootBase, "cache").apply { mkdirs() }
                    val translationCacheDir = File(cacheRootDir, "translation_cache").apply { mkdirs() }
                    val shadersDir = File(rootBase, "shaders/retroarch-shaders").apply { mkdirs() }

                    listOf(
                        "rom_data.json",
                        "rom_directory_state.json",
                        "rom_metadata_mirror.json",
                        "layouts.json",
                        "controller_config.json",
                        "backgrounds.json",
                        "STORM_3DS.opts",
                        "settings.json",
                    ).forEach { jsonName ->
                        val src = File(context.filesDir, jsonName)
                        val dst = File(settingsDir, jsonName)
                        if (src.isFile && src.length() > 0L && (!dst.exists() || dst.length() == 0L)) {
                            runCatching { src.copyTo(dst, overwrite = false) }
                        }
                        runCatching { if (src.exists()) src.delete() }
                    }

                    runCatching {
                        val oldIcons = File(context.filesDir, "rom_icons")
                        if (oldIcons.isDirectory) {
                            copyDir(oldIcons, iconsDir)
                            oldIcons.deleteRecursively()
                        }
                        val oldScreenshots = File(context.filesDir, "ss_screenshots")
                        if (oldScreenshots.isDirectory) {
                            oldScreenshots.copyRecursively(saveStateScreenshotsDir, overwrite = false)
                            oldScreenshots.deleteRecursively()
                        }
                        val oldTranslations = File(context.filesDir, "translation_cache")
                        if (oldTranslations.isDirectory) {
                            copyDir(oldTranslations, translationCacheDir)
                            oldTranslations.deleteRecursively()
                        }
                        val oldShaders = File(context.filesDir, "retroarch-shaders")
                        if (oldShaders.isDirectory) {
                            oldShaders.copyRecursively(shadersDir, overwrite = false)
                            oldShaders.deleteRecursively()
                        }
                    }

                    // Purge legacy internal system directories so deleted files are NEVER resurrected
                    val externalCoversWritable = isDirectoryWritable(File(rootBase, "cache/covers_cache"))
                    val legacyInternalDirs = mutableListOf(
                        File(context.filesDir, "bios"),
                        File(context.filesDir, "quicksaves"),
                        File(context.filesDir, "cheats"),
                        File(context.filesDir, "textures"),
                        File(context.filesDir, "dldi"),
                        File(context.filesDir, "saves"),
                        File(context.filesDir, "dsi_sd"),
                        File(context.filesDir, "boxart"),
                        File(context.filesDir, "logs"),
                        File(context.filesDir, "cache"),
                        File(context.cacheDir, "installed_dsiware"),
                        File(context.cacheDir, "save_backups"),
                        File(context.cacheDir, "retroarch-shaders"),
                    )
                    if (externalCoversWritable) {
                        legacyInternalDirs.add(File(context.cacheDir, "covers_cache"))
                    }
                    legacyInternalDirs.forEach { legacyDir ->
                        runCatching { if (legacyDir.exists()) legacyDir.deleteRecursively() }
                    }
                    runCatching {
                        File(rootBase, "cache/installed_dsiware").deleteRecursively()
                    }
                    context.getExternalFilesDir(null)?.let { extFiles ->
                        listOf(
                            File(extFiles, "bios"),
                            File(extFiles, "quicksaves"),
                            File(extFiles, "cheats"),
                            File(extFiles, "textures"),
                            File(extFiles, "dldi"),
                            File(extFiles, "saves"),
                            File(extFiles, "dsi_sd"),
                            File(extFiles, "boxart"),
                            File(extFiles, "tts_models"),
                        ).forEach { legacyDir ->
                            runCatching { if (legacyDir.exists()) legacyDir.deleteRecursively() }
                        }
                    }
                    context.externalCacheDir?.let { extCache ->
                        listOf(
                            File(extCache, "rom_icons"),
                            File(extCache, "extracted_roms"),
                            File(extCache, "background_thumbnails"),
                            File(extCache, "updates"),
                        ).forEach { legacyDir ->
                            runCatching { if (legacyDir.exists()) legacyDir.deleteRecursively() }
                        }
                    }

                    // Migrate legacy custom covers from internal storage to /STORM 3DS/covers/
                    val coversDir = File(rootBase, "covers").apply { mkdirs() }
                    val internalCustomCovers = File(context.filesDir, "custom_covers")
                    if (internalCustomCovers.exists() && internalCustomCovers.isDirectory) {
                        internalCustomCovers.listFiles()?.forEach { f ->
                            if (f.isFile && f.length() > 0L && f.name.endsWith(".png", ignoreCase = true)) {
                                val target = File(coversDir, f.name)
                                runCatching { f.copyTo(target, overwrite = true) }
                            }
                        }
                        runCatching { internalCustomCovers.deleteRecursively() }
                    }

                    // Auto-cleanup corrupted save files in root saves folder (0-byte stubs, .bak clutter, stray 0-byte public saves)
                    if (savesDir.exists() && savesDir.isDirectory) {
                        savesDir.listFiles()?.forEach { f ->
                            if (!f.isFile) return@forEach
                            if (f.length() == 0L) {
                                Log.i("MelonDSApplication", "Auto-cleaned 0-byte corrupt save artifact: ${f.name}")
                                f.delete()
                                return@forEach
                            }
                            if (f.name.endsWith(".sav.bak", ignoreCase = true) || f.name.endsWith(".srm.bak", ignoreCase = true)) {
                                f.delete()
                                return@forEach
                            }
                            if (f.name.endsWith(".public.sav", ignoreCase = true) && f.length() == 0L) {
                                f.delete()
                                return@forEach
                            }
                        }
                    }

                    // Ensure 3DS sysdata directory exists for user keys (boot9.bin / aes_keys.txt / seeddb.bin)
                    File(rootBase, "sysdata").apply { mkdirs() }
                    // Auto-extract bundled 3DS slang shader presets if not yet installed
                    runCatching {
                        com.storm3ds.emulator.impl.RetroArchShaderLibraryManager(
                            context.applicationContext,
                            androidx.preference.PreferenceManager.getDefaultSharedPreferences(context.applicationContext),
                        ).ensureBundledShadersExtracted()
                    }
                    lastMigrationTime = System.currentTimeMillis()
                } catch (e: Throwable) {
                    Log.w("MelonDSApplication", "Failed to complete root storage migration", e)
                } finally {
                    isMigrating.set(false)
                }
            }
        }
    }

    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var migrator: Migrator
    @Inject lateinit var uriHandler: UriHandler
    @Inject lateinit var hardcoreOfflineLossTracker: HardcoreOfflineLossTracker
    @Inject lateinit var settingsBackupManager: SettingsBackupManager
    @Inject lateinit var appLogFileRecorder: AppLogFileRecorder

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        runCatching { com.storm3ds.emulator.impl.FreedrenoSettings.applyAtStartup(base) }
        NativeCoreLoader.load()
    }

    override fun onCreate() {
        appContext = this
        super.onCreate()
        runCatching { StormUserStorage.ensureAndMigrateAsync(this) }
        runCatching { System.setProperty("http.agent", "STORM_3DS/${BuildConfig.VERSION_NAME}") }
        installCrashHandler()
        runCatching { ButtonThemeManager.init(this) }
        runCatching { AppThemeManager.init(this) }
        runCatching { AppOrientationManager.registerLifecycleCallbacks(this) }
        runCatching { createNotificationChannels() }
        runCatching { com.storm3ds.emulator.common.AppLocaleSync.syncFromPreferences(this) }
        runCatching { applyTheme() }
        migrationScope.launch(Dispatchers.IO) {
            runCatching { extractTurnkeySysdataBios() }
            runCatching { giveLibrashaderACacheDirectory() }
            runCatching { RomDisplayNameManager.init(this@MelonDSApplication) }
            runCatching { appLogFileRecorder.start() }
            runCatching { performMigrations() }
            runCatching { settingsBackupManager.initializeMirror() }
            runCatching { com.storm3ds.emulator.impl.StormDeviceSystemInfoReporter.saveUnifiedReport(this@MelonDSApplication) }
        }
        runCatching { migrateStorageToRoot(this) }
        runCatching { recoverUnexpectedHardcoreOfflineLossIfNeeded() }
        runCatching {
            MelonDSAndroidInterface.setup(
                UriFileHandler(this, uriHandler),
                settingsRepository.getVulkanDriverConfiguration(applicationInfo.nativeLibraryDir),
            )
            val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
            MelonEmulator.setMicrophoneAgcEnabled(prefs.getBoolean("mic_agc_noise_gate_enabled", true))
            MelonEmulator.setMicrophoneNoiseGateThreshold(prefs.getInt("mic_noise_gate_threshold", 25))
            MelonEmulator.setMuteOnFastForwardEnabled(settingsRepository.isMuteOnFastForwardEnabled())
        }
    }

    private fun installCrashHandler() {
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val report = buildString {
                    appendLine("================ STORM 3DS CRASH REPORT ================")
                    appendLine("Time: ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS Z", java.util.Locale.US).format(java.util.Date())}")
                    appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE}, API ${Build.VERSION.SDK_INT})")
                    appendLine("Thread: ${thread.name} (id=${thread.id})")
                    appendLine("Exception: ${throwable.javaClass.name}: ${throwable.message}")
                    appendLine("Stacktrace:")
                    appendLine(Log.getStackTraceString(throwable))
                    appendLine("========================================================")
                }

                // Write crash report into /storage/emulated/0/STORM 3DS/logs/STORM_INFO.txt when writable,
                // otherwise fall back to app-specific external/internal files directory.
                runCatching {
                    val externalLogsDir = File(android.os.Environment.getExternalStorageDirectory(), "STORM 3DS/logs")
                    val logsDir = if (isDirectoryWritable(externalLogsDir)) {
                        externalLogsDir
                    } else {
                        val appExternalLogsDir = getExternalFilesDir(null)?.let { File(it, "logs") }
                        if (appExternalLogsDir != null && isDirectoryWritable(appExternalLogsDir)) {
                            appExternalLogsDir
                        } else {
                            File(filesDir, "logs").apply { mkdirs() }
                        }
                    }
                    val crashFile = File(logsDir, "STORM_INFO.txt")
                    crashFile.appendText("\n\n$report")
                }
            }
            previousHandler?.uncaughtException(thread, throwable)
        }
    }

    private fun giveLibrashaderACacheDirectory() {
        runCatching {
            val externalRoot = File(android.os.Environment.getExternalStorageDirectory(), "STORM 3DS")
            val externalCacheDir = File(externalRoot, "cache")
            val (homeDir, xdgCacheDir) = if (isDirectoryWritable(externalRoot) && isDirectoryWritable(externalCacheDir)) {
                externalRoot to externalCacheDir
            } else {
                val internalCache = cacheDir.apply { mkdirs() }
                internalCache to internalCache
            }
            Os.setenv("HOME", homeDir.absolutePath, false)
            Os.setenv("XDG_CACHE_HOME", xdgCacheDir.absolutePath, false)
        }.onFailure {
            Log.w("MelonDSApplication", "Could not point librashader at a cache directory", it)
        }
    }

    private fun createNotificationChannels() {
        val defaultChannel = NotificationChannelCompat.Builder(NOTIFICATION_CHANNEL_ID_BACKGROUND_TASKS, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.notification_channel_background_tasks))
            .build()

        val updatesChannel = NotificationChannelCompat.Builder(NOTIFICATION_CHANNEL_ID_APP_UPDATES, NotificationManagerCompat.IMPORTANCE_LOW)
            .setName(getString(R.string.update_dialog_title))
            .build()

        val notificationManager = NotificationManagerCompat.from(this)
        notificationManager.createNotificationChannel(defaultChannel)
        notificationManager.createNotificationChannel(updatesChannel)
    }

    private fun applyTheme() {
        applicationScope.launch {
            settingsRepository.observeTheme().collect {
                AppCompatDelegate.setDefaultNightMode(it.nightMode)
            }
        }
    }

    private fun performMigrations() {
        migrator.performMigrations()
    }

    private fun recoverUnexpectedHardcoreOfflineLossIfNeeded() {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val pendingLoss = hardcoreOfflineLossTracker.consumePendingUnlocks() ?: return
        if (pendingLoss.totalCount <= 0) return

        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID_BACKGROUND_TASKS)
            .setSmallIcon(R.drawable.ic_melon_small)
            .setContentTitle(getString(R.string.offline_ra_hardcore_loss_notification_title))
            .setContentText(
                getString(
                    R.string.ra_pending_process_loss_notification_message,
                    pendingLoss.totalCount,
                    pendingLoss.achievementCount,
                    pendingLoss.leaderboardCount,
                    pendingLoss.gameTitle,
                )
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        try {
            NotificationManagerCompat.from(this).notify(
                NOTIFICATION_ID_HARDCORE_OFFLINE_LOSS,
                notification,
            )
        } catch (_: SecurityException) {
            hardcoreOfflineLossTracker.markPendingSubmissions(
                userId = pendingLoss.userId,
                contentId = pendingLoss.contentId,
                gameTitle = pendingLoss.gameTitle,
                achievementCount = pendingLoss.achievementCount,
                leaderboardCount = pendingLoss.leaderboardCount,
            )
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW || level == TRIM_MEMORY_UI_HIDDEN) {
            runCatching {
                @Suppress("DEPRECATION")
                coil.Coil.imageLoader(this).memoryCache?.clear()
            }
        }
    }

    override fun onTerminate() {
        super.onTerminate()
        appLogFileRecorder.stop()
        MelonDSAndroidInterface.cleanup()
    }

    
    private fun extractTurnkeySysdataBios() {
        val extRoot = runCatching { android.os.Environment.getExternalStorageDirectory() }.getOrNull()
        val sysTargets = buildList {
            if (extRoot != null) add(File(extRoot, "STORM 3DS/sysdata"))
            add(File(filesDir, "sysdata"))
        }
        val names = listOf("aes_keys.txt", "boot9.bin", "seeddb.bin", "shared_font.bin")
        for (dir in sysTargets) {
            runCatching {
                if (!dir.exists()) dir.mkdirs()
                for (name in names) {
                    val out = File(dir, name)
                    if (!out.exists() || out.length() == 0L) {
                        assets.open("bios/3ds/$name").use { inp ->
                            out.outputStream().use { it.write(inp.readBytes()) }
                        }
                    }
                }
            }
        }
    }

    override val workManagerConfiguration: Configuration get() {
        return Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()
    }
}
