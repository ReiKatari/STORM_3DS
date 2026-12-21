package com.storm3ds.emulator.ui.romlist

import com.storm3ds.emulator.StormUserStorage
import android.app.Dialog
import android.app.SearchManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.content.SharedPreferences
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import com.storm3ds.emulator.ui.common.StormBlockFocusCycle
import com.storm3ds.emulator.ui.common.StormTvCalibrationOverlayView
import com.storm3ds.emulator.ui.common.TvCalibrationMode
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuItem
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SearchView
import androidx.core.content.getSystemService
import androidx.compose.runtime.collectAsState
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.os.Build
import android.view.View
import android.view.WindowManager
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.commit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import dagger.hilt.android.AndroidEntryPoint
import io.noties.markwon.Markwon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import com.storm3ds.emulator.BuildConfig
import com.storm3ds.emulator.R
import com.storm3ds.emulator.ui.updates.showStormUpdateAvailableDialog
import com.storm3ds.emulator.ui.updates.showStormUpdateInfoDialog
import com.storm3ds.emulator.ui.updates.showStormUpdateProgressDialog
import com.storm3ds.emulator.databinding.ActivityRomListBinding
import com.storm3ds.emulator.domain.model.ConsoleType
import com.storm3ds.emulator.domain.model.DownloadProgress
import com.storm3ds.emulator.domain.model.RomViewMode
import com.storm3ds.emulator.domain.model.SortingMode
import com.storm3ds.emulator.domain.model.Version
import com.storm3ds.emulator.domain.model.appupdate.AppUpdate
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.ui.common.rom.EmulatorLaunchValidatorDelegate
import com.storm3ds.emulator.github.services.GitHubUpdateInstallManager
import com.storm3ds.emulator.ui.emulator.EmulatorActivity
import java.io.File
import com.storm3ds.emulator.ui.settings.SettingsActivity
import javax.inject.Inject

@AndroidEntryPoint
class RomListActivity : AppCompatActivity() {
    companion object {
        private const val FRAGMENT_ROM_LIST = "ROM_LIST"
        private const val FRAGMENT_NO_ROM_DIRECTORIES = "NO_ROM_DIRECTORY"
    }

    @Inject lateinit var markwon: Markwon
    @Inject lateinit var settingsBackupManager: com.storm3ds.emulator.impl.SettingsBackupManager
    private val viewModel: RomListViewModel by viewModels()
    private val updatesViewModel: UpdatesViewModel by viewModels()
    private lateinit var emulatorLauncherValidatorDelegate: EmulatorLaunchValidatorDelegate

    private var activeUpdateDialog: Dialog? = null
    private var downloadProgressDialog: Dialog? = null
    private val updateDownloadProgressFlow = MutableStateFlow<DownloadProgress?>(null)
    private var pendingUpdateApkPath: String? = null
    private var romBrowserDpadDownGate: (() -> Boolean)? = null
    private var romBrowserFocusBlockCycler: ((Boolean) -> Boolean)? = null
    private var tvCalibrationOverlayView: StormTvCalibrationOverlayView? = null
    private var tvCalibrationPrefs: SharedPreferences? = null
    private val tvCalibrationPrefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "tv_calibration_background" || key == "tv_calibration_mode") {
            refreshTvCalibrationBackground()
        }
    }
    private var hasPromptedStoragePermissionThisSession = false
    private var hasPromptedNotificationPermissionThisSession = false
    private var hasCompletedInitialResume = false
    private val externalInfoController by lazy { com.storm3ds.emulator.ui.common.ExternalInfoDisplayController(this) }
    private val highlightedRom = kotlinx.coroutines.flow.MutableStateFlow<Rom?>(null)

    private lateinit var binding: ActivityRomListBinding

    val openSingleRomLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val vm = viewModel
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                } catch (_: Throwable) {
                    try {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                        )
                    } catch (_: Throwable) {}
                }
                val rom = vm.getRomAtUri(uri)
                if (rom != null) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        emulatorLauncherValidatorDelegate.validateRom(rom)
                    }
                } else {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        android.widget.Toast.makeText(this@RomListActivity, getString(R.string.rom_launch_failed), android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    fun openSingleRom() {
        openSingleRomLauncher.launch(arrayOf("*/*"))
    }

    val installCiaLauncher = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            enqueueCiaInstall(uri)
        }
    }

    fun openCiaInstaller() {
        installCiaLauncher.launch(arrayOf("*/*"))
    }

    private fun enqueueCiaInstall(uri: android.net.Uri) {
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                } catch (_: Throwable) {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            val workId = com.storm3ds.emulator.nativebridge.utils.CiaInstallWorker.enqueueInstallAndReturnId(
                applicationContext,
                arrayOf(uri.toString())
            )
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                Toast.makeText(this@RomListActivity, R.string.cia_installing_progress, Toast.LENGTH_SHORT).show()
                androidx.work.WorkManager.getInstance(applicationContext)
                    .getWorkInfoByIdLiveData(workId)
                    .observe(this@RomListActivity) { info ->
                        if (info == null) return@observe
                        when (info.state) {
                            androidx.work.WorkInfo.State.SUCCEEDED -> {
                                Toast.makeText(this@RomListActivity, R.string.cia_install_notification_success_title, Toast.LENGTH_LONG).show()
                                viewModel.refreshRoms()
                            }
                            androidx.work.WorkInfo.State.FAILED -> {
                                val err = info.outputData.getString(com.storm3ds.emulator.nativebridge.utils.CiaInstallWorker.KEY_ERROR_STATUS)
                                val msg = if (!err.isNullOrBlank()) {
                                    "${getString(R.string.cia_install_notification_error_title)} ($err)"
                                } else {
                                    getString(R.string.cia_install_notification_error_title)
                                }
                                Toast.makeText(this@RomListActivity, msg, Toast.LENGTH_LONG).show()
                            }
                            else -> Unit
                        }
                    }
            }
        }
    }

    private fun handleIncomingViewIntent(incomingIntent: Intent?) {
        if (incomingIntent?.action != Intent.ACTION_VIEW) return
        val uri = incomingIntent.data ?: return
        incomingIntent.action = null
        val docName = runCatching {
            androidx.documentfile.provider.DocumentFile.fromSingleUri(this, uri)?.name
        }.getOrNull().orEmpty().ifBlank { uri.lastPathSegment.orEmpty() }
        val lower = docName.lowercase()
        if (lower.endsWith(".cia") || lower.endsWith(".zcia") || lower.endsWith(".bcia")) {
            enqueueCiaInstall(uri)
            return
        }
        val vm = viewModel
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                } catch (_: Throwable) {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
            val rom = vm.getRomAtUri(uri)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (rom != null) {
                    emulatorLauncherValidatorDelegate.validateRom(rom)
                } else {
                    Toast.makeText(this@RomListActivity, R.string.rom_launch_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingViewIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        com.storm3ds.emulator.ui.theme.AppThemeManager.applyEdgeToEdgeTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityRomListBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupTvCalibrationOverlay()
        setSupportActionBar(binding.toolbar)
        supportActionBar?.hide()
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                applyImmersiveMode()
            }
        }
        refreshTvCalibrationBackground()
        // Materialize ViewModelLazy on Main before any Dispatchers.IO intent worker touches it.
        viewModel.hashCode()

        fun applyLaunchTransition() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, android.R.anim.fade_in, android.R.anim.fade_out)
            } else {
                @Suppress("DEPRECATION")
                overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
            }
        }

        emulatorLauncherValidatorDelegate = EmulatorLaunchValidatorDelegate(this, object : EmulatorLaunchValidatorDelegate.Callback {
            override fun onRomValidated(rom: Rom) {
                viewModel.setRomLastPlayedNow(rom)
                com.storm3ds.emulator.ui.quickresume.QuickResumeStore.rememberLastRom(this@RomListActivity, rom)
                com.storm3ds.emulator.ui.stats.PlayStatsStore.recordLaunch(this@RomListActivity, rom)
                val intent = EmulatorActivity.getRomEmulatorActivityIntent(this@RomListActivity, rom)
                startActivity(intent)
                applyLaunchTransition()
            }

            override fun onFirmwareValidated(consoleType: ConsoleType) {
                val intent = EmulatorActivity.getFirmwareEmulatorActivityIntent(this@RomListActivity, consoleType)
                startActivity(intent)
                applyLaunchTransition()
            }

            override fun onValidationAborted() {
                com.storm3ds.emulator.ui.quickresume.QuickResumeRequest.clear()
            }
        })

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.hasSearchDirectories.collectLatest { hasDirectories ->
                    if (hasDirectories) {
                        addRomListFragment()
                    } else {
                        addNoSearchDirectoriesFragment()
                    }
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.invalidDirectoryAccessEvent.collectLatest {
                    showInvalidDirectoryAccessDialog()
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                updatesViewModel.appUpdate.collectLatest {
                    when (it.type) {
                        AppUpdate.Type.PRODUCTION -> showProdUpdateAvailableDialog(it)
                        AppUpdate.Type.NIGHTLY -> showNightlyUpdateAvailableDialog(it)
                    }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                updatesViewModel.updateDownloadProgressEvent.collectLatest {
                    onDownloadProgressUpdated(it)
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                updatesViewModel.manualUpdateResult.collectLatest { result ->
                    when (result) {
                        is ManualUpdateResult.Checking -> {
                            Toast.makeText(this@RomListActivity, R.string.v800_checking_updates, Toast.LENGTH_SHORT).show()
                        }
                        is ManualUpdateResult.UpdateAvailable -> {
                            // Handled by appUpdate flow
                        }
                        is ManualUpdateResult.UpToDate -> {
                            val curVer = (runCatching {
                                packageManager.getPackageInfo(packageName, 0).versionName
                            }.getOrNull() ?: BuildConfig.VERSION_NAME).removePrefix("v").removePrefix("V")
                            activeUpdateDialog?.dismiss()
                            activeUpdateDialog = showStormUpdateInfoDialog(
                                context = this@RomListActivity,
                                title = getString(R.string.v800_update_up_to_date_title),
                                message = getString(R.string.v800_update_up_to_date_msg, curVer),
                                versionBadge = curVer,
                            )
                        }
                        is ManualUpdateResult.Error -> {
                            activeUpdateDialog?.dismiss()
                            activeUpdateDialog = showStormUpdateInfoDialog(
                                context = this@RomListActivity,
                                title = getString(R.string.v800_update_error),
                                message = result.message?.takeIf { it.isNotBlank() } ?: getString(R.string.v800_update_error),
                                isError = true,
                                onRetry = { updatesViewModel.checkForUpdatesManually() },
                            )
                        }
                    }
                }
            }
        }

        handleIncomingViewIntent(intent)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val imeVisible = StormBlockFocusCycle.isSoftwareKeyboardVisible(window?.decorView)
        if (!imeVisible && event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (romBrowserDpadDownGate?.invoke() == true) {
                        return true
                    }
                }
                KeyEvent.KEYCODE_TAB -> {
                    if (event.repeatCount == 0 && cycleFocusBlock(forward = !event.isShiftPressed)) {
                        return true
                    }
                }
                KeyEvent.KEYCODE_BUTTON_L1 -> {
                    if (event.repeatCount == 0) {
                        if (cycleFocusBlock(forward = false)) return true
                        viewModel.cycleFilter(forward = false)
                        return true
                    }
                }
                KeyEvent.KEYCODE_BUTTON_R1 -> {
                    if (event.repeatCount == 0) {
                        if (cycleFocusBlock(forward = true)) return true
                        viewModel.cycleFilter(forward = true)
                        return true
                    }
                }
                KeyEvent.KEYCODE_PAGE_UP -> {
                    viewModel.cycleFilter(forward = false)
                    return true
                }
                KeyEvent.KEYCODE_PAGE_DOWN -> {
                    viewModel.cycleFilter(forward = true)
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (StormBlockFocusCycle.isSoftwareKeyboardVisible(window?.decorView)) {
            return super.dispatchGenericMotionEvent(ev)
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun cycleFocusBlock(forward: Boolean): Boolean {
        if (romBrowserFocusBlockCycler?.invoke(forward) == true) {
            return true
        }
        val root = binding.root as? ViewGroup ?: return false
        val direction = if (forward) View.FOCUS_FORWARD else View.FOCUS_BACKWARD
        val current = currentFocus ?: root
        val next = current.focusSearch(direction) ?: root.focusSearch(direction)
        return next?.requestFocus() == true
    }

    internal fun setRomBrowserFocusBlockCycler(cycler: ((Boolean) -> Boolean)?) {
        romBrowserFocusBlockCycler = cycler
    }

    private fun setupTvCalibrationOverlay() {
        val root = binding.root as? ViewGroup ?: return
        val overlay = StormTvCalibrationOverlayView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            isFocusable = false
            isClickable = false
            visibility = View.GONE
        }
        root.addView(overlay, 0)
        tvCalibrationOverlayView = overlay
        tvCalibrationPrefs = PreferenceManager.getDefaultSharedPreferences(this).also {
            it.registerOnSharedPreferenceChangeListener(tvCalibrationPrefListener)
        }
        refreshTvCalibrationBackground()
    }

    private fun refreshTvCalibrationBackground() {
        val prefs = tvCalibrationPrefs ?: PreferenceManager.getDefaultSharedPreferences(this)
        val bgEnabled = prefs.getBoolean("tv_calibration_background", false)
        val mode = TvCalibrationMode.fromId(prefs.getString("tv_calibration_mode", "off"))
        val active = bgEnabled && mode != TvCalibrationMode.OFF
        tvCalibrationOverlayView?.let { overlay ->
            overlay.mode = mode
            overlay.overlayEnabled = active
            overlay.isDarkTheme = com.storm3ds.emulator.ui.theme.AppThemeManager.isDarkTheme(this)
            overlay.overlayOpacity = if (overlay.isDarkTheme) 0.52f else 0.38f
            overlay.visibility = if (active) View.VISIBLE else View.GONE
        }
        binding.root.setBackgroundColor(
            if (active) android.graphics.Color.TRANSPARENT else ContextCompat.getColor(this, R.color.colorBackground)
        )
    }

    internal fun setRomBrowserDpadDownGate(gate: (() -> Boolean)?) {
        romBrowserDpadDownGate = gate
    }

    internal fun onLibraryRomHighlighted(rom: Rom?) {
        if (rom != null) {
            highlightedRom.value = rom
        }
    }

    override fun onStart() {
        super.onStart()
        updatesViewModel.ensureStartupCheck()
        externalInfoController.attach()
        externalInfoController.setContent {
            val rom = highlightedRom.collectAsState().value
            if (rom != null) {
                val boxArtByUri = viewModel.boxArtByUri.collectAsState().value
                val raCoverByHash = viewModel.raCoverByHash.collectAsState().value
                com.storm3ds.emulator.ui.common.ExternalLibraryGameInfo(
                    rom = rom,
                    boxArtUrl = boxArtByUri[rom.uri.toString()]?.takeIf { it.isNotEmpty() },
                    raCoverUrl = raCoverByHash[rom.retroAchievementsHash],
                )
            } else {
                com.storm3ds.emulator.ui.common.ExternalIdleInfo()
            }
        }
    }

    override fun onStop() {
        externalInfoController.detach()
        super.onStop()
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.rom_list_menu, menu)

        val searchItem =  menu.findItem(R.id.action_search_roms)
        getSystemService<SearchManager>()?.let { searchManager ->
            val searchView = searchItem.actionView as SearchView
            searchView.apply {
                queryHint = getString(R.string.hint_search_roms)
                setSearchableInfo(searchManager.getSearchableInfo(componentName))
                setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                    override fun onQueryTextSubmit(query: String?): Boolean {
                        return true
                    }

                    override fun onQueryTextChange(newText: String?): Boolean {
                        viewModel.setRomSearchQuery(newText)
                        return true
                    }
                })
            }
        }

        // Fix for action items not appearing after closing the search view
        searchItem.setOnActionExpandListener(object : MenuItem.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem): Boolean {
                return true
            }

            override fun onMenuItemActionCollapse(item: MenuItem): Boolean {
                invalidateMenu()
                return true
            }
        })

        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.action_sort_alphabetically -> {
                viewModel.setRomSorting(SortingMode.ALPHABETICALLY)
                return true
            }
            R.id.action_sort_recent -> {
                viewModel.setRomSorting(SortingMode.RECENTLY_PLAYED)
                return true
            }
            R.id.action_sort_most_played -> {
                viewModel.setRomSorting(SortingMode.MOST_PLAYED)
                return true
            }
            R.id.action_boot_firmware_ds -> {
                launchFirmware(ConsoleType.DS)
                return true
            }
            R.id.action_install_cia -> {
                openCiaInstaller()
                return true
            }
            R.id.action_random_rom -> {
                launchRandomRom()
                return true
            }
            R.id.action_rom_list_refresh -> {
                viewModel.refreshRoms()
                updatesViewModel.checkForUpdatesSilently()
                return true
            }
            R.id.action_player_stats -> {
                openPlayerStats()
                return true
            }
            R.id.action_report_problem -> {
                reportProblem(viewModel.browserState.value.continuePlaying.firstOrNull())
                return true
            }
            R.id.action_settings -> {
                val intent = Intent(this, SettingsActivity::class.java)
                startActivity(intent)
                return true
            }
        }
        return false
    }

    internal fun launchRandomRom() {
        val randomRom = viewModel.getRandomRom()
        if (randomRom != null) {
            val displayName = com.storm3ds.emulator.ui.romlist.composables.romDisplayName(randomRom)
            Toast.makeText(
                this,
                getString(R.string.toast_random_rom_selected, displayName),
                Toast.LENGTH_SHORT
            ).show()
            launchRom(randomRom)
        } else {
            Toast.makeText(
                this,
                getString(R.string.toast_no_roms_found),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    fun checkForUpdatesManually() {
        updatesViewModel.checkForUpdatesManually()
    }

    fun checkForUpdatesSilently() {
        updatesViewModel.checkForUpdatesSilently()
    }

    internal fun bootFirmware(consoleType: ConsoleType) {
        launchFirmware(consoleType)
    }

    internal fun openSettings() {
        val intent = Intent(this, SettingsActivity::class.java)
        startActivity(intent)
    }

    internal fun openSgwStore(initialFilter: String? = null) {
        val intent = Intent(this, com.storm3ds.emulator.sgw.SgwStoreActivity::class.java).apply {
            if (!initialFilter.isNullOrBlank()) {
                putExtra(com.storm3ds.emulator.sgw.SgwStoreActivity.EXTRA_INITIAL_FILTER, initialFilter)
            }
        }
        startActivity(intent)
    }

    internal fun openPlayerStats() {
        val intent = Intent(this, com.storm3ds.emulator.ui.stats.PlayerStatsActivity::class.java)
        startActivity(intent)
    }

    internal fun reportProblem(lastRom: Rom? = null) {
        com.storm3ds.emulator.ui.diagnostics.ProblemReportGenerator.showDialogAndShare(this, lastRom)
    }

    private fun addNoSearchDirectoriesFragment() {
        supportActionBar?.hide()
        var noRomDirectoriesFragment = supportFragmentManager.findFragmentByTag(FRAGMENT_NO_ROM_DIRECTORIES) as NoRomSearchDirectoriesFragment?
        if (noRomDirectoriesFragment == null) {
            noRomDirectoriesFragment = NoRomSearchDirectoriesFragment.newInstance()
            supportFragmentManager.commit(allowStateLoss = true) {
                replace(R.id.layout_main, noRomDirectoriesFragment, FRAGMENT_NO_ROM_DIRECTORIES)
            }
        }
    }

    private fun addRomListFragment() {
        supportActionBar?.hide()
        var romListFragment = supportFragmentManager.findFragmentByTag(FRAGMENT_ROM_LIST) as RomListFragment?
        if (romListFragment == null) {
            romListFragment = RomListFragment.newInstance(true, RomListFragment.RomEnableCriteria.ENABLE_ALL)
            supportFragmentManager.commit(allowStateLoss = true) {
                replace(R.id.layout_main, romListFragment, FRAGMENT_ROM_LIST)
            }
        }
        romListFragment.setRomSelectedListener { rom -> launchRom(rom) }
    }

    private fun showProdUpdateAvailableDialog(update: AppUpdate) {
        if (isFinishing || isDestroyed) return
        val currentVersionStr = runCatching {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            pInfo.versionName ?: BuildConfig.VERSION_NAME
        }.getOrDefault(BuildConfig.VERSION_NAME)

        val newVersionStr = getReadableVersionString(update.newVersion)
        val rawDescription = update.description.ifBlank {
            "STORM 3DS ${newVersionStr.removePrefix("v").removePrefix("V")}"
        }

        val defaultPrefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val defaultSource = com.storm3ds.emulator.github.UpdateDownloadSource.fromPreference(
            defaultPrefs.getString(
                com.storm3ds.emulator.github.PREF_KEY_UPDATE_DOWNLOAD_SOURCE,
                com.storm3ds.emulator.github.UpdateDownloadSource.ASK.preferenceValue,
            )
        )

        activeUpdateDialog?.dismiss()
        activeUpdateDialog = showStormUpdateAvailableDialog(
            context = this,
            currentVersion = currentVersionStr,
            newVersion = newVersionStr,
            changelogMd = rawDescription,
            binarySizeBytes = update.binarySize,
            publishedEpochMillis = update.updateDate.toEpochMilliseconds(),
            sourceReleaseUrl = update.sourceReleaseUrl,
            downloadUrl = update.downloadUri.toString(),
            mirrorSources = update.mirrorSources,
            defaultSource = defaultSource,
            onUpdateNow = { chosenSource -> startUpdateDownload(update.withSelectedSource(chosenSource)) },
            onRemindLater = {},
            onSkipVersion = { updatesViewModel.skipUpdate(update) },
        )
    }

    private fun showNightlyUpdateAvailableDialog(update: AppUpdate) {
        if (isFinishing || isDestroyed) return
        val currentVersionStr = runCatching {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            pInfo.versionName ?: BuildConfig.VERSION_NAME
        }.getOrDefault(BuildConfig.VERSION_NAME)

        activeUpdateDialog?.dismiss()
        activeUpdateDialog = showStormUpdateAvailableDialog(
            context = this,
            currentVersion = currentVersionStr,
            newVersion = getReadableVersionString(update.newVersion),
            changelogMd = update.description.ifBlank { getString(R.string.nightly_update_available_message) },
            binarySizeBytes = update.binarySize,
            publishedEpochMillis = update.updateDate.toEpochMilliseconds(),
            sourceReleaseUrl = update.sourceReleaseUrl,
            downloadUrl = update.downloadUri.toString(),
            mirrorSources = update.mirrorSources,
            defaultSource = com.storm3ds.emulator.github.UpdateDownloadSource.GITHUB,
            titleOverride = getString(R.string.nightly_update_available),
            onUpdateNow = { chosenSource -> startUpdateDownload(update.withSelectedSource(chosenSource)) },
            onRemindLater = {},
            onSkipVersion = { updatesViewModel.skipUpdate(update) },
        )
    }

    private fun startUpdateDownload(update: AppUpdate) {
        updateDownloadProgressFlow.value = DownloadProgress.DownloadUpdate(update.binarySize.coerceAtLeast(0L), 0L)
        downloadProgressDialog?.dismiss()
        downloadProgressDialog = showStormUpdateProgressDialog(
            context = this,
            versionLabel = getReadableVersionString(update.newVersion),
            progressFlow = updateDownloadProgressFlow,
            onMoveToBackground = { downloadProgressDialog = null },
        )
        updatesViewModel.downloadUpdate(update)
    }

    private fun onDownloadProgressUpdated(downloadProgress: DownloadProgress) {
        when (downloadProgress) {
            is DownloadProgress.DownloadUpdate -> {
                updateDownloadProgressFlow.value = downloadProgress
            }
            is DownloadProgress.DownloadComplete -> {
                updateDownloadProgressFlow.value = downloadProgress
                runCatching { downloadProgressDialog?.dismiss() }
                downloadProgressDialog = null
            }
            is DownloadProgress.DownloadFailed -> {
                updateDownloadProgressFlow.value = downloadProgress
                runCatching { downloadProgressDialog?.dismiss() }
                downloadProgressDialog = null
                Toast.makeText(this, R.string.update_download_failed, Toast.LENGTH_LONG).show()
            }
            is DownloadProgress.InstallPermissionRequired -> {
                updateDownloadProgressFlow.value = downloadProgress
                runCatching { downloadProgressDialog?.dismiss() }
                downloadProgressDialog = null
                pendingUpdateApkPath = downloadProgress.apkPath
                Toast.makeText(this, R.string.update_install_permission_required, Toast.LENGTH_LONG).show()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    runCatching {
                        startActivity(
                            Intent(
                                android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                android.net.Uri.parse("package:$packageName"),
                            )
                        )
                    }.onFailure {
                        pendingUpdateApkPath = null
                        Toast.makeText(this, R.string.update_download_failed, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun getReadableVersionString(version: Version): String {
        val typeString = when(version.type) {
            Version.ReleaseType.ALPHA -> getString(R.string.version_alpha)
            Version.ReleaseType.BETA -> getString(R.string.version_beta)
            Version.ReleaseType.RC -> getString(R.string.version_rc)
            Version.ReleaseType.FINAL -> ""
            Version.ReleaseType.NIGHTLY -> return getString(R.string.version_nightly)
        }
        return "$typeString${if (typeString.isEmpty()) "" else " "}${version.major}.${version.minor}.${version.patch}"
    }

    private fun launchRom(rom: Rom) {
        emulatorLauncherValidatorDelegate.validateRom(rom)
    }

    private fun launchFirmware(consoleType: ConsoleType) {
        emulatorLauncherValidatorDelegate.validateFirmware(consoleType)
    }

    private fun showInvalidDirectoryAccessDialog() {
        AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(R.string.error_invalid_directory)
            .setMessage(R.string.error_invalid_directory_description)
            .setPositiveButton(R.string.ok, null)
            .setCancelable(true)
            .show()
    }

    override fun onDestroy() {
        tvCalibrationPrefs?.unregisterOnSharedPreferenceChangeListener(tvCalibrationPrefListener)
        tvCalibrationPrefs = null
        activeUpdateDialog?.dismiss()
        activeUpdateDialog = null
        downloadProgressDialog?.dismiss()
        downloadProgressDialog = null
        super.onDestroy()
    }

    private fun applyImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        val windowInsetsController = WindowCompat.getInsetsController(window, window.decorView)
        windowInsetsController.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars())

        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
        )
    }

    override fun onResume() {
        super.onResume()
        runCatching { StormUserStorage.ensureAndMigrateAsync(this, force = true) }
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                applyImmersiveMode()
                checkAndRequestStoragePermission()
            }
        }
        enablePhoneGameBoosterIntegration()
        com.storm3ds.emulator.MelonDSApplication.migrateStorageToRoot(this)
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            settingsBackupManager.syncExternalSettingsIfModified(force = false)
        }
        if (hasCompletedInitialResume) {
            viewModel.refreshSgwUpdatesOnResume()
        } else {
            hasCompletedInitialResume = true
        }
        val pendingPath = pendingUpdateApkPath
        if (pendingPath != null) {
            val installManager = GitHubUpdateInstallManager(this)
            if (installManager.canRequestPackageInstalls()) {
                pendingUpdateApkPath = null
                val apkFile = File(pendingPath)
                if (!installManager.openInstaller(apkFile)) {
                    Toast.makeText(this, R.string.update_download_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun enablePhoneGameBoosterIntegration() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display?.supportedModes?.maxByOrNull { it.refreshRate }?.let { maxMode ->
                    window.attributes = window.attributes.apply {
                        preferredDisplayModeId = maxMode.modeId
                    }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val gameManager = getSystemService(android.app.GameManager::class.java)
                gameManager?.setGameState(
                    android.app.GameState(false, android.app.GameState.MODE_GAMEPLAY_UNINTERRUPTIBLE)
                )
            }
        } catch (_: Throwable) {}
    }

    private fun checkAndRequestStoragePermission() {
        if (hasPromptedStoragePermissionThisSession) {
            return
        }
        hasPromptedStoragePermissionThisSession = true

        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        if (isFinishing || isDestroyed) {
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!android.os.Environment.isExternalStorageManager()) {
                val alreadyPromptedAllFiles = prefs.getBoolean("storage_all_files_prompted", false)
                if (!alreadyPromptedAllFiles) {
                    prefs.edit().putBoolean("storage_all_files_prompted", true).commit()
                    showAllFilesAccessDialog()
                    return
                }
            }
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            val writeGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!writeGranted) {
                val alreadyPromptedLegacy = prefs.getBoolean("storage_legacy_prompted", false)
                if (!alreadyPromptedLegacy) {
                    prefs.edit().putBoolean("storage_legacy_prompted", true).commit()
                    androidx.core.app.ActivityCompat.requestPermissions(
                        this,
                        arrayOf(
                            android.Manifest.permission.READ_EXTERNAL_STORAGE,
                            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                        ),
                        1001
                    )
                    return
                }
            }
        }
        if (!hasPromptedNotificationPermissionThisSession && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPromptedNotificationPermissionThisSession = true
            val notifGranted = androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (!notifGranted) {
                val alreadyPromptedNotif = prefs.getBoolean("notifications_permission_prompted", false)
                if (!alreadyPromptedNotif) {
                    prefs.edit().putBoolean("notifications_permission_prompted", true).commit()
                    androidx.core.app.ActivityCompat.requestPermissions(
                        this,
                        arrayOf(android.Manifest.permission.POST_NOTIFICATIONS),
                        1002
                    )
                }
            }
        }
    }

    private fun showAllFilesAccessDialog() {
        if (isFinishing || isDestroyed || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(R.string.storage_all_files_dialog_title)
            .setMessage(R.string.storage_all_files_dialog_message)
            .setCancelable(true)
            .setNegativeButton(R.string.storage_all_files_dialog_later, null)
            .setPositiveButton(R.string.storage_all_files_dialog_allow) { _, _ ->
                launchAllFilesAccessSettingsSafely()
            }
            .show()
    }

    private fun launchAllFilesAccessSettingsSafely() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        val appIntent = Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
            data = android.net.Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
        }
        try {
            startActivity(appIntent)
        } catch (_: android.content.ActivityNotFoundException) {
            val fallbackIntent = Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                addFlags(Intent.FLAG_ACTIVITY_NO_HISTORY)
            }
            try {
                startActivity(fallbackIntent)
            } catch (_: android.content.ActivityNotFoundException) {
                Toast.makeText(this, R.string.rom_search_dir_saf_fallback_hint, Toast.LENGTH_LONG).show()
            }
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.rom_search_dir_saf_fallback_hint, Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001) {
            val granted = grantResults.isNotEmpty() && grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
            if (!granted) {
                Toast.makeText(this, R.string.rom_search_dir_saf_fallback_hint, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            window.decorView.post {
                if (!isFinishing && !isDestroyed) {
                    applyImmersiveMode()
                }
            }
        }
    }
}
