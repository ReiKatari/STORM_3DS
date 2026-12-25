package com.storm3ds.emulator.ui.settings

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.MenuItem
import android.content.SharedPreferences
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.RecyclerView
import com.storm3ds.emulator.ui.common.StormBlockFocusCycle
import com.storm3ds.emulator.ui.common.StormTvCalibrationOverlayView
import com.storm3ds.emulator.ui.common.TvCalibrationMode
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.appcompat.app.AppCompatActivity
import com.storm3ds.emulator.extensions.applyImmersiveFullscreen
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.commit
import androidx.fragment.app.commitNow
import androidx.core.os.bundleOf
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.PreferenceScreen
import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.width
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.storm3ds.emulator.common.Permission
import com.storm3ds.emulator.common.contracts.FilePickerContract
import com.storm3ds.emulator.extensions.isNotificationPermissionGranted
import com.storm3ds.emulator.impl.SettingsBackupManager
import com.storm3ds.emulator.nativebridge.utils.RemovableStorageHelper
import com.storm3ds.emulator.nativebridge.utils.StorageVolumeKind
import com.storm3ds.emulator.ui.common.LoadingDialog
import com.storm3ds.emulator.ui.settings.dialogs.SettingsChoiceDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.SettingsConfirmDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.SettingsDialogScaffold
import com.storm3ds.emulator.ui.settings.dialogs.SettingsRetroAchievementsLoginDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.showCheatDatabaseSearchDialog
import com.storm3ds.emulator.ui.settings.dialogs.showSettingsComposeDialog
import com.storm3ds.emulator.ui.settings.model.RetroAchievementsAccountState
import com.storm3ds.emulator.ui.settings.viewmodel.CheatsPreferencesViewModel
import com.storm3ds.emulator.ui.settings.viewmodel.OnlineCheatsDownloadResult
import com.storm3ds.emulator.ui.settings.viewmodel.RetroAchievementsSettingsViewModel
import com.storm3ds.emulator.ui.settings.viewmodel.RomPreferencesViewModel
import com.storm3ds.emulator.ui.theme.AppThemeManager
import com.storm3ds.emulator.ui.theme.LocalWatermelonColors
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.WatermelonColors
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import com.storm3ds.emulator.R
import com.storm3ds.emulator.databinding.ActivitySettingsBinding
import com.storm3ds.emulator.ui.settings.fragments.MainPreferencesFragment

/**
 * Canonical 12-page STORM ecosystem Settings hub router (E260).
 */
enum class SettingsPage {
    HOME,
    SYSTEM,
    VIDEO,
    AUDIO,
    CONTROLS,
    GAMEPAD,
    SAVE_FILES,
    MULTIPLAYER,
    RETRO_ACHIEVEMENTS,
    LIBRARY,
    GENERAL,
    ABOUT,
}

@AndroidEntryPoint
class SettingsActivity :
    AppCompatActivity(),
    PreferenceFragmentCompat.OnPreferenceStartFragmentCallback,
    PreferenceFragmentCompat.OnPreferenceStartScreenCallback {

    private val externalInfoController by lazy { com.storm3ds.emulator.ui.common.ExternalInfoDisplayController(this) }
    private val externalSettingsTitle = kotlinx.coroutines.flow.MutableStateFlow("")

    data class FocusedPref(val title: String, val summary: String?, val icon: android.graphics.drawable.Drawable?)
    private val focusedPreference = kotlinx.coroutines.flow.MutableStateFlow<FocusedPref?>(null)

    fun onPreferenceFocused(preference: androidx.preference.Preference) {
        focusedPreference.value = FocusedPref(
            title = preference.title?.toString() ?: "",
            summary = preference.summary?.toString(),
            icon = preference.icon,
        )
    }

    override fun onStart() {
        super.onStart()
        externalInfoController.attach()
        externalSettingsTitle.value = supportActionBar?.title?.toString() ?: getString(com.storm3ds.emulator.R.string.settings)
        supportFragmentManager.addOnBackStackChangedListener(externalTitleListener)
        externalInfoController.setContent {
            val title = externalSettingsTitle.collectAsState().value
            val focused = focusedPreference.collectAsState().value
            com.storm3ds.emulator.ui.common.ExternalSettingInfo(
                iconDrawable = focused?.icon,
                title = focused?.title?.takeIf { it.isNotBlank() } ?: title,
                description = focused?.summary,
                crumb = getString(com.storm3ds.emulator.R.string.settings) + " › " + title,
            )
        }
    }

    override fun onStop() {
        supportFragmentManager.removeOnBackStackChangedListener(externalTitleListener)
        externalInfoController.detach()
        super.onStop()
    }

    private val externalTitleListener = androidx.fragment.app.FragmentManager.OnBackStackChangedListener {
        binding.root.post {
            updateTitle()
            focusedPreference.value = null
        }
    }

    companion object {
        const val KEY_ENTRY_POINT = "entry_point"
        const val KEY_IN_GAME = "in_game"
        const val KEY_LOCK_INPUT_MAPPING = "lock_input_mapping"
        const val KEY_LOCK_INPUT_LAYOUT = "lock_input_layout"
        const val KEY_LOCK_VIDEO_FILTERING = "lock_video_filtering"
        const val KEY_RA_RUNTIME_IDENTITY_LOCKED = "ra_runtime_identity_locked"
        const val KEY_RA_IN_GAME_LOGOUT_SUPPORTED = "ra_in_game_logout_supported"
        const val KEY_RA_LOGOUT_REQUESTED = "ra_logout_requested"

        const val CUSTOM_FIRMWARE_ENTRY_POINT = "custom_firmware_entry_point"
        const val TRANSLATOR_ENTRY_POINT = "translator"
        const val KEY_RETURN_DIRECT_TO_GAME = "return_direct_to_game"
    }

    private lateinit var binding: ActivitySettingsBinding

    @Inject lateinit var settingsBackupManager: SettingsBackupManager

    private val cheatsViewModel by viewModels<CheatsPreferencesViewModel>()
    private val raViewModel by viewModels<RetroAchievementsSettingsViewModel>()
    private val romViewModel by viewModels<RomPreferencesViewModel>()

    private var activeComposeDialog: Dialog? = null
    private var loginProgressDialog: LoadingDialog? = null

    private val romDirLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistTreePermission(uri)
            val prefs = PreferenceManager.getDefaultSharedPreferences(this)
            val updated = prefs.getStringSet("rom_search_dirs", emptySet())?.toMutableSet() ?: mutableSetOf()
            updated.add(uri.toString())
            prefs.edit().putStringSet("rom_search_dirs", updated).apply()
            Toast.makeText(this, R.string.ok, Toast.LENGTH_SHORT).show()
        }
    }

    private val saveStateDirLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistTreePermission(uri)
            PreferenceManager.getDefaultSharedPreferences(this).edit()
                .putStringSet("save_state_custom_dir", setOf(uri.toString()))
                .apply()
            Toast.makeText(this, R.string.ok, Toast.LENGTH_SHORT).show()
        }
    }

    private val shaderRootDirLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistTreePermission(uri)
            PreferenceManager.getDefaultSharedPreferences(this).edit()
                .putStringSet("video_retroarch_shader_root", setOf(uri.toString()))
                .apply()
            Toast.makeText(this, R.string.ok, Toast.LENGTH_SHORT).show()
        }
    }

    private val cameraImageLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            PreferenceManager.getDefaultSharedPreferences(this).edit()
                .putString("dsi_camera_static_image", uri.toString())
                .apply()
            Toast.makeText(this, R.string.ok, Toast.LENGTH_SHORT).show()
        }
    }

    private val cheatFilePickerLauncher = registerForActivityResult(FilePickerContract(Permission.READ)) { uri ->
        if (uri != null) {
            cheatsViewModel.importCheatsDatabase(uri)
            CheatsImportProgressDialog().show(supportFragmentManager, null)
        }
    }

    private val cheatNotificationPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        launchCheatsImportPicker()
    }

    private val backupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistTreePermission(uri)
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { settingsBackupManager.backup(uri) }
                    .onSuccess {
                        withContext(Dispatchers.Main) {
                            if (isFinishing || isDestroyed) return@withContext
                            showSettingsDialog { dismiss ->
                                SettingsConfirmDialogContent(
                                    title = getString(R.string.v780_settings_maintenance_title),
                                    message = getString(R.string.settings_backup_success),
                                    confirmText = getString(android.R.string.ok),
                                    icon = Icons.Filled.CheckCircle,
                                    onConfirm = {},
                                    onDismiss = dismiss,
                                )
                            }
                        }
                    }
                    .onFailure {
                        withContext(Dispatchers.Main) {
                            if (isFinishing || isDestroyed) return@withContext
                            Toast.makeText(this@SettingsActivity, R.string.settings_backup_error, Toast.LENGTH_SHORT).show()
                        }
                    }
            }
        }
    }

    private val restoreLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            persistTreePermission(uri)
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { settingsBackupManager.restore(uri) }
                    .onSuccess {
                        withContext(Dispatchers.Main) {
                            if (isFinishing || isDestroyed) return@withContext
                            showSettingsDialog { dismiss ->
                                SettingsConfirmDialogContent(
                                    title = getString(R.string.v780_settings_maintenance_title),
                                    message = getString(R.string.settings_restore_success),
                                    confirmText = getString(android.R.string.ok),
                                    icon = Icons.Filled.CheckCircle,
                                    onConfirm = { recreate() },
                                    onDismiss = dismiss,
                                )
                            }
                        }
                    }
                    .onFailure {
                        withContext(Dispatchers.Main) {
                            if (isFinishing || isDestroyed) return@withContext
                            Toast.makeText(this@SettingsActivity, R.string.settings_restore_error, Toast.LENGTH_SHORT).show()
                        }
                    }
            }
        }
    }

    private val exportJsonLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) exportSettingsToJson(uri)
    }

    private val importJsonLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) importSettingsFromJson(uri)
    }
    private var accentChangeListener: ((String) -> Unit)? = null
    private var tvCalibrationOverlayView: StormTvCalibrationOverlayView? = null
    private var tvCalibrationPrefs: SharedPreferences? = null
    private var currentThemeBgInt: Int = android.graphics.Color.BLACK
    private val activeSettingsPage = kotlinx.coroutines.flow.MutableStateFlow(SettingsPage.HOME)
    private val isComposeSearchOpen = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val tvCalibrationPrefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "tv_calibration_background" || key == "tv_calibration_mode") {
            refreshTvCalibrationBackground()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        com.storm3ds.emulator.ui.theme.AppThemeManager.applyEdgeToEdgeTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setupTvCalibrationOverlay()
        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(false)

        val updateThemeStyles: (String) -> Unit = { _ ->
            val colors = com.storm3ds.emulator.ui.theme.AppThemeManager.getCurrentWatermelonColors(this)
            val bgInt = colors.bg.toArgb()
            currentThemeBgInt = bgInt
            val surface2Int = colors.surface2.toArgb()
            val accentInt = colors.green.toArgb()
            val textInt = colors.text.toArgb()
            val text2Int = colors.text2.toArgb()
            val lineInt = colors.line.toArgb()
            val density = resources.displayMetrics.density

            refreshTvCalibrationBackground()
            binding.toolbarDivider.setBackgroundColor(lineInt)
            binding.textSettingsTitle.setTextColor(textInt)
            binding.textSettingsSubtitle.setTextColor(text2Int)
            androidx.core.widget.ImageViewCompat.setImageTintList(
                binding.imgSettingsIcon,
                ColorStateList.valueOf(accentInt),
            )

            binding.btnReturnToGame.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 8f * density
                setColor(colors.greenDim.toArgb())
                setStroke((1f * density).toInt().coerceAtLeast(1), accentInt)
            }
            (binding.btnReturnToGame.getChildAt(0) as? ImageView)?.let {
                androidx.core.widget.ImageViewCompat.setImageTintList(it, ColorStateList.valueOf(accentInt))
            }
            (binding.btnReturnToGame.getChildAt(1) as? TextView)?.setTextColor(accentInt)

            binding.settingsFooter.btnSettingsBack.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(surface2Int)
                setStroke((1.5f * density).toInt().coerceAtLeast(1), accentInt)
            }
            (binding.settingsFooter.btnSettingsBack.getChildAt(0) as? ImageView)?.let {
                androidx.core.widget.ImageViewCompat.setImageTintList(it, ColorStateList.valueOf(textInt))
            }
        }
        accentChangeListener = updateThemeStyles
        updateThemeStyles("")
        com.storm3ds.emulator.ui.theme.AppThemeManager.addAccentChangeListener(updateThemeStyles)

        binding.settingsFooter.btnSettingsBack.setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        binding.imgSettingsIcon.setOnClickListener {
            val title = binding.textSettingsTitle.text?.toString().orEmpty().ifBlank { getString(R.string.settings) }
            val focused = focusedPreference.value
            val message = focused?.summary?.takeIf { it.isNotBlank() }
                ?: binding.textSettingsSubtitle.text?.toString().orEmpty().ifBlank { getString(R.string.settings_sub_default) }
            showInfoHintDialog(title = focused?.title?.takeIf { it.isNotBlank() } ?: title, message = message)
        }

        var defaultContentInsetStartWithNavigation = -1
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            if (defaultContentInsetStartWithNavigation == -1) {
                defaultContentInsetStartWithNavigation = binding.toolbar.contentInsetStartWithNavigation
            }

            val startInset = if (binding.toolbar.layoutDirection == View.LAYOUT_DIRECTION_LTR) insets.left else insets.right
            binding.toolbar.contentInsetStartWithNavigation = defaultContentInsetStartWithNavigation + startInset
            binding.toolbar.updatePadding(
                left = insets.left,
                right = insets.right,
            )
            binding.viewStatusBarBackground.updateLayoutParams {
                height = insets.top
            }
            binding.settingsContainer.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = insets.left
                rightMargin = insets.right
            }
            binding.settingsFooter.root.updatePadding(
                left = insets.left,
                right = insets.right,
                bottom = insets.bottom,
            )

            windowInsets.inset(insets.left, insets.top, insets.right, insets.bottom)
        }

        supportFragmentManager.addOnBackStackChangedListener {
            updateTitle()
        }

        if (savedInstanceState == null) {
            val initialPage = when (intent.extras?.getString(KEY_ENTRY_POINT)) {
                CUSTOM_FIRMWARE_ENTRY_POINT -> SettingsPage.SYSTEM
                TRANSLATOR_ENTRY_POINT -> SettingsPage.GENERAL
                else -> SettingsPage.HOME
            }
            activeSettingsPage.value = initialPage
        }

        // Pure Compose 12-page StormSettingsScreen reading/writing the exact same SharedPreferences keys
        val composeHost = androidx.compose.ui.platform.ComposeView(this).apply {
            setViewCompositionStrategy(
                androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
            )
            setContent {
                val page by activeSettingsPage.collectAsState()
                val searchOpen by isComposeSearchOpen.collectAsState()
                com.storm3ds.emulator.ui.theme.MelonTheme {
                    StormSettingsScreen(
                        prefs = PreferenceManager.getDefaultSharedPreferences(this@SettingsActivity),
                        currentPage = page,
                        onNavigatePage = { next ->
                            activeSettingsPage.value = next
                            externalSettingsTitle.value = next.name
                        },
                        searchOpen = searchOpen,
                        onSetSearchOpen = { isComposeSearchOpen.value = it },
                        launchedInGame = intent.getBooleanExtra(KEY_IN_GAME, false),
                        lockInputMapping = intent.getBooleanExtra(KEY_LOCK_INPUT_MAPPING, false),
                        lockInputLayout = intent.getBooleanExtra(KEY_LOCK_INPUT_LAYOUT, false),
                        lockVideoFiltering = intent.getBooleanExtra(KEY_LOCK_VIDEO_FILTERING, false),
                        onReturnToGame = {
                            val returnIntent = android.content.Intent().apply {
                                putExtra(KEY_RETURN_DIRECT_TO_GAME, true)
                            }
                            setResult(RESULT_OK, returnIntent)
                            finish()
                        },
                        onCloseActivity = { finish() },
                        onActionRequested = { key -> handleSettingsAction(key) },
                    )
                }
            }
        }
        binding.toolbar.visibility = View.GONE
        binding.toolbarDivider.visibility = View.GONE
        binding.settingsFooter.root.visibility = View.GONE
        binding.settingsContainer.removeAllViews()
        binding.settingsContainer.addView(
            composeHost,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        observeRetroAchievementsState()
        applyImmersiveMode()
    }

    private fun applyImmersiveMode() {
        window.decorView.post {
            if (!isFinishing && !isDestroyed) {
                window.applyImmersiveFullscreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveMode()
        refreshTvCalibrationBackground()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveMode()
        }
    }

    override fun onDestroy() {
        loginProgressDialog?.dismiss()
        loginProgressDialog = null
        activeComposeDialog?.dismiss()
        activeComposeDialog = null
        tvCalibrationPrefs?.unregisterOnSharedPreferenceChangeListener(tvCalibrationPrefListener)
        tvCalibrationPrefs = null
        accentChangeListener?.let {
            com.storm3ds.emulator.ui.theme.AppThemeManager.removeAccentChangeListener(it)
        }
        accentChangeListener = null
        super.onDestroy()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!StormBlockFocusCycle.isSoftwareKeyboardVisible(window?.decorView) &&
            event.action == KeyEvent.ACTION_DOWN &&
            event.repeatCount == 0
        ) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_L1 -> if (cycleFocusBlock(forward = false)) return true
                KeyEvent.KEYCODE_BUTTON_R1 -> if (cycleFocusBlock(forward = true)) return true
                KeyEvent.KEYCODE_TAB -> if (cycleFocusBlock(forward = !event.isShiftPressed)) return true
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
        val returnBtn = binding.btnReturnToGame.takeIf { it.visibility == View.VISIBLE && it.isFocusable }
        val listBlock: View? = findFirstRecyclerView(binding.settingsContainer) ?: binding.settingsContainer
        val backBtn = binding.settingsFooter.btnSettingsBack.takeIf { it.visibility == View.VISIBLE && it.isFocusable }
        val blocks = listOfNotNull(returnBtn, listBlock, backBtn)
        if (blocks.size <= 1) return false
        val focused = currentFocus
        val curIdx = blocks.indexOfFirst { block -> focused != null && isViewDescendant(block, focused) }
        val nextIdx = if (curIdx < 0) 0 else (curIdx + (if (forward) 1 else -1) + blocks.size) % blocks.size
        val target = blocks[nextIdx]
        if (target is RecyclerView) {
            val child = target.focusedChild ?: target.getChildAt(0)
            if (child?.requestFocus() == true) return true
        }
        return target.requestFocus()
    }

    private fun findFirstRecyclerView(root: View): RecyclerView? {
        if (root is RecyclerView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findFirstRecyclerView(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private fun isViewDescendant(ancestor: View, candidate: View): Boolean {
        var current: View? = candidate
        while (current != null) {
            if (current === ancestor) return true
            current = current.parent as? View
        }
        return false
    }

    private fun setupTvCalibrationOverlay() {
        val root = binding.root as? ViewGroup ?: return
        val overlay = StormTvCalibrationOverlayView(this).apply {
            layoutParams = ConstraintLayout.LayoutParams(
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
        val barBg = if (active) android.graphics.Color.TRANSPARENT else currentThemeBgInt
        binding.root.setBackgroundColor(barBg)
        binding.viewStatusBarBackground.setBackgroundColor(barBg)
        binding.toolbar.setBackgroundColor(barBg)
        binding.settingsContainer.setBackgroundColor(barBg)
        binding.settingsFooter.root.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        val id = item.itemId
        if (id == android.R.id.home) {
            if (!supportFragmentManager.popBackStackImmediate()) {
                finish()
            }
            return true
        } else if (id == R.id.action_search_settings) {
            openSearchDialog()
            return true
        }
        return super.onOptionsItemSelected(item)
    }

    fun openSearchDialog() {
        isComposeSearchOpen.value = true
    }

    fun showInfoHintDialog(title: String, message: String) {
        com.storm3ds.emulator.ui.settings.dialogs.showSettingsComposeDialog(this) { dismiss ->
            val colors = com.storm3ds.emulator.ui.theme.LocalWatermelonColors.current
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable { dismiss() }
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.surface)
                        .border(1.dp, colors.line, RoundedCornerShape(18.dp))
                        .clickable { }
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = title,
                            tint = colors.green,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = title,
                            color = colors.text,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Text(
                        text = message,
                        color = colors.text2,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                    Spacer(Modifier.height(2.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                            .background(colors.green)
                            .clickable { dismiss() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = getString(android.R.string.ok),
                            color = Color.Black,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }

    fun navigateToPreference(fragmentClassName: String, preferenceKey: String?, preferenceRootKey: String? = null) {
        val current = supportFragmentManager.fragments.lastOrNull()
        val currentRootKey = current?.arguments?.getString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT)
        if (current != null &&
            current::class.java.name == fragmentClassName &&
            current is PreferenceFragmentCompat &&
            currentRootKey == preferenceRootKey
        ) {
            if (preferenceKey != null) {
                current.scrollToPreference(preferenceKey)
            }
            return
        }

        val fragment = supportFragmentManager.fragmentFactory.instantiate(classLoader, fragmentClassName).apply {
            if (preferenceKey != null || preferenceRootKey != null) {
                arguments = bundleOf(
                    PreferenceFragmentCompat.ARG_PREFERENCE_ROOT to preferenceRootKey,
                ).apply {
                    if (preferenceKey != null) {
                        putString("target_preference_key", preferenceKey)
                    }
                }
            }
        }

        supportFragmentManager.commit {
            setCustomAnimations(
                R.anim.fragment_translate_enter_push,
                R.anim.fragment_translate_exit_push,
                R.anim.fragment_translate_enter_pop,
                R.anim.fragment_translate_exit_pop
            )
            replace(binding.settingsContainer.id, fragment)
            addToBackStack(null)
        }

        if (preferenceKey != null) {
            supportFragmentManager.registerFragmentLifecycleCallbacks(object : androidx.fragment.app.FragmentManager.FragmentLifecycleCallbacks() {
                override fun onFragmentViewCreated(fm: androidx.fragment.app.FragmentManager, f: androidx.fragment.app.Fragment, v: View, savedInstanceState: Bundle?) {
                    if (f === fragment) {
                        fm.unregisterFragmentLifecycleCallbacks(this)
                        v.post {
                            (f as? PreferenceFragmentCompat)?.scrollToPreference(preferenceKey)
                        }
                    }
                }
            }, false)
        }
    }

    private fun updateTitle() {
        val fragment = supportFragmentManager.fragments.lastOrNull()
        val title = if (fragment is PreferenceFragmentTitleProvider && fragment.isAdded) {
            runCatching { fragment.getTitle() }.getOrDefault(getString(R.string.settings))
        } else {
            getString(R.string.settings)
        }
        supportActionBar?.title = ""
        externalSettingsTitle.value = title

        val (iconRes, subtitle) = getMetadataForFragment(fragment, title)
        binding.textSettingsTitle.text = title
        binding.textSettingsSubtitle.text = subtitle
        binding.imgSettingsIcon.setImageResource(iconRes)

        val isInGame = intent.getBooleanExtra(KEY_IN_GAME, false)
        binding.btnReturnToGame.visibility = if (isInGame) View.VISIBLE else View.GONE
        binding.btnReturnToGame.setOnClickListener {
            val returnIntent = android.content.Intent().apply {
                putExtra(KEY_RETURN_DIRECT_TO_GAME, true)
            }
            setResult(RESULT_OK, returnIntent)
            finish()
        }
    }

    private fun getMetadataForFragment(fragment: androidx.fragment.app.Fragment?, title: String): Pair<Int, String> {
        val lower = title.lowercase()
        return when (fragment) {
            is com.storm3ds.emulator.ui.settings.fragments.GeneralPreferencesFragment ->
                R.drawable.ic_settings to getString(R.string.settings_sub_general)
            is com.storm3ds.emulator.ui.settings.fragments.RomsPreferencesFragment ->
                R.drawable.ic_folder to getString(R.string.settings_sub_roms)
            is com.storm3ds.emulator.ui.settings.fragments.VideoPreferencesFragment ->
                R.drawable.ic_video to getString(R.string.settings_sub_video)
            is com.storm3ds.emulator.ui.settings.fragments.AudioPreferencesFragment ->
                R.drawable.ic_audio to getString(R.string.settings_sub_audio)
            is com.storm3ds.emulator.ui.settings.fragments.InputPreferencesFragment,
            is com.storm3ds.emulator.ui.settings.fragments.SoftInputBehaviourPreferencesFragment ->
                R.drawable.ic_input to getString(R.string.settings_sub_input)
            is com.storm3ds.emulator.ui.settings.fragments.RetroAchievementsPreferencesFragment ->
                R.drawable.ic_trophy to getString(R.string.settings_sub_ra)
            is com.storm3ds.emulator.ui.settings.fragments.RewindPreferencesFragment ->
                R.drawable.ic_clock to getString(R.string.settings_sub_rewind)
            is com.storm3ds.emulator.ui.settings.fragments.TranslatorPreferencesFragment ->
                R.drawable.ic_translate to getString(R.string.settings_sub_translator)
            is com.storm3ds.emulator.ui.settings.fragments.FirmwarePreferencesFragment,
            is com.storm3ds.emulator.ui.settings.fragments.SystemPreferencesFragment ->
                R.drawable.ic_firmware to getString(R.string.settings_sub_firmware)
            is com.storm3ds.emulator.ui.settings.fragments.SaveFilesPreferencesFragment ->
                R.drawable.ic_file to getString(R.string.settings_sub_save)
            is com.storm3ds.emulator.ui.settings.fragments.CheatsPreferencesFragment ->
                R.drawable.ic_cheat to getString(R.string.settings_sub_cheats)
            is com.storm3ds.emulator.ui.settings.fragments.AboutPreferencesFragment ->
                R.drawable.ic_info to getString(R.string.settings_sub_about)
            is com.storm3ds.emulator.ui.settings.fragments.MainPreferencesFragment ->
                R.drawable.ic_settings to getString(R.string.settings_sub_main)
            else -> {
                val rootKey = fragment?.arguments?.getString(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT)
                when {
                    rootKey == "video_retroarch_shader_settings" ||
                        lower.contains("видео") || lower.contains("video") || lower.contains("график") ||
                        lower.contains("vidéo") || lower.contains("graph") || lower.contains("shader") ||
                        lower.contains("视频") || lower.contains("图形") || lower.contains("ビデオ") || lower.contains("映像") ->
                        R.drawable.ic_video to getString(R.string.settings_sub_video)
                    lower.contains("звук") || lower.contains("audio") || lower.contains("микрофон") ||
                        lower.contains("ton") || lower.contains("son") || lower.contains("音频") || lower.contains("オーディオ") ->
                        R.drawable.ic_audio to getString(R.string.settings_sub_audio)
                    lower.contains("управлен") || lower.contains("input") || lower.contains("клавиш") || lower.contains("расклад") ||
                        lower.contains("eingabe") || lower.contains("steuer") || lower.contains("contrôl") || lower.contains("entrée") ||
                        lower.contains("输入") || lower.contains("控制") || lower.contains("入力") || lower.contains("操作") ->
                        R.drawable.ic_input to getString(R.string.settings_sub_input)
                    lower.contains("папк") || lower.contains("rom") || lower.contains("игр") ||
                        lower.contains("spiel") || lower.contains("jeu") || lower.contains("游戏") || lower.contains("ゲーム") ->
                        R.drawable.ic_folder to getString(R.string.settings_sub_roms)
                    lower.contains("достижен") || lower.contains("achievement") ||
                        lower.contains("erfolg") || lower.contains("succès") || lower.contains("成就") || lower.contains("実績") ->
                        R.drawable.ic_trophy to getString(R.string.settings_sub_ra)
                    lower.contains("перемотк") || lower.contains("rewind") ||
                        lower.contains("rückspul") || lower.contains("rembobin") || lower.contains("倒带") || lower.contains("巻き戻し") ->
                        R.drawable.ic_clock to getString(R.string.settings_sub_rewind)
                    lower.contains("перевод") || lower.contains("translat") ||
                        lower.contains("übersetz") || lower.contains("traduc") || lower.contains("翻译") || lower.contains("翻訳") ->
                        R.drawable.ic_translate to getString(R.string.settings_sub_translator)
                    lower.contains("bios") || lower.contains("firmware") || lower.contains("nand") || lower.contains("систем") ||
                        lower.contains("system") || lower.contains("système") || lower.contains("系统") || lower.contains("システム") ->
                        R.drawable.ic_firmware to getString(R.string.settings_sub_firmware)
                    lower.contains("чит") || lower.contains("cheat") ||
                        lower.contains("triche") || lower.contains("金手指") || lower.contains("チート") ->
                        R.drawable.ic_cheat to getString(R.string.settings_sub_cheats)
                    else ->
                        R.drawable.ic_settings to getString(R.string.settings_sub_default)
                }
            }
        }
    }

    override fun onPreferenceStartScreen(caller: PreferenceFragmentCompat, pref: PreferenceScreen): Boolean {
        val classLoader = caller.javaClass.classLoader ?: this.classLoader
        val fragment = supportFragmentManager.fragmentFactory.instantiate(
            classLoader,
            caller::class.java.name,
        ).apply {
            arguments = bundleOf(PreferenceFragmentCompat.ARG_PREFERENCE_ROOT to pref.key)
        }

        supportFragmentManager.commit {
            setCustomAnimations(R.anim.fragment_translate_enter_push, R.anim.fragment_translate_exit_push, R.anim.fragment_translate_enter_pop, R.anim.fragment_translate_exit_pop)
            replace(binding.settingsContainer.id, fragment)
            addToBackStack(null)
        }
        return true
    }

    override fun onPreferenceStartFragment(caller: PreferenceFragmentCompat, pref: Preference): Boolean {
        val fragmentClassName = pref.fragment ?: return false
        val classLoader = caller.javaClass.classLoader ?: this.classLoader

        val fragment = supportFragmentManager.fragmentFactory.instantiate(classLoader, fragmentClassName).apply {
            arguments = pref.extras
        }

        supportFragmentManager.commit {
            setCustomAnimations(R.anim.fragment_translate_enter_push, R.anim.fragment_translate_exit_push, R.anim.fragment_translate_enter_pop, R.anim.fragment_translate_exit_pop)
            replace(binding.settingsContainer.id, fragment)
            addToBackStack(null)
        }
        return true
    }


    private fun persistTreePermission(uri: Uri) {
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
    }

    private fun showSettingsDialog(
        onDismiss: (() -> Unit)? = null,
        content: @androidx.compose.runtime.Composable (dismiss: () -> Unit) -> Unit,
    ) {
        activeComposeDialog?.dismiss()
        val colors = AppThemeManager.getCurrentWatermelonColors(this)
        activeComposeDialog = showSettingsComposeDialog(this, onDismiss = onDismiss) { dismiss ->
            CompositionLocalProvider(LocalWatermelonColors provides colors) {
                content(dismiss)
            }
        }
    }

    private fun observeRetroAchievementsState() {
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                raViewModel.accountState.collect { }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                raViewModel.loggingIn.collect { loggingIn ->
                    loginProgressDialog?.dismiss()
                    loginProgressDialog = null
                    if (loggingIn && !isFinishing && !isDestroyed) {
                        loginProgressDialog = LoadingDialog(this@SettingsActivity).apply { show() }
                    }
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                raViewModel.loginErrorEvent.collect {
                    Toast.makeText(this@SettingsActivity, R.string.retro_achievements_login_error_short, Toast.LENGTH_LONG).show()
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                raViewModel.syncPendingResultEvent.collect { summary ->
                    when {
                        summary.totalCount == 0 -> Toast.makeText(this@SettingsActivity, R.string.ra_sync_pending_all_synced_toast, Toast.LENGTH_SHORT).show()
                        summary.failedCount == 0 -> Toast.makeText(this@SettingsActivity, getString(R.string.ra_sync_pending_result_success, summary.succeededCount), Toast.LENGTH_LONG).show()
                        else -> Toast.makeText(this@SettingsActivity, getString(R.string.ra_sync_pending_result_partial, summary.succeededCount, summary.failedCount), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    private fun handleSettingsAction(key: String) {
        val inGame = intent.getBooleanExtra(KEY_IN_GAME, false)
        when (key) {
            "rom_search_dirs" -> romDirLauncher.launch(null)
            "rom_storage_volumes" -> openStorageVolumesPicker()
            "rom_cache_clear" -> openClearRomCacheDialog()
            "save_state_custom_dir" -> saveStateDirLauncher.launch(null)
            "video_retroarch_shader_root" -> shaderRootDirLauncher.launch(null)
            "dsi_camera_static_image" -> cameraImageLauncher.launch(arrayOf("image/*"))
            "cheats_import" -> requestCheatsImport()
            "cheats_download_online" -> downloadOnlineCheats()
            "cheats_search_database" -> openCheatsSearchDialog()
            "cheats_clear_database" -> openCheatsClearDialog()
            "ra_login", "ra_profile" -> handleRaAccountClick()
            "ra_sync_pending_submissions" -> handleRaSyncPending()
            "ra_test_connection" -> showRaConnectionTestDialog()
            "backup_settings" -> backupLauncher.launch(null)
            "restore_settings" -> {
                if (inGame) {
                    Toast.makeText(this, R.string.video_setting_cannot_change_ingame, Toast.LENGTH_SHORT).show()
                } else {
                    restoreLauncher.launch(null)
                }
            }
            "settings_export_json" -> {
                val dateStr = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                exportJsonLauncher.launch("storm_3ds_settings_$dateStr.json")
            }
            "settings_import_json" -> {
                if (inGame) {
                    Toast.makeText(this, R.string.video_setting_cannot_change_ingame, Toast.LENGTH_SHORT).show()
                } else {
                    importJsonLauncher.launch(arrayOf("application/json", "text/*"))
                }
            }
            "import_storm_folder_settings" -> {
                if (inGame) {
                    Toast.makeText(this, R.string.video_setting_cannot_change_ingame, Toast.LENGTH_SHORT).show()
                } else {
                    importStormFolderSettings()
                }
            }
        }
    }

    private fun openStorageVolumesPicker() {
        val volumes = RemovableStorageHelper.listStorageVolumes(this)
        if (volumes.isEmpty()) {
            romDirLauncher.launch(null)
            return
        }
        val labels = volumes.map { vol ->
            val kind = when (vol.kind) {
                StorageVolumeKind.INTERNAL -> getString(R.string.storage_volume_internal)
                StorageVolumeKind.MICRO_SD -> getString(R.string.storage_volume_microsd)
                StorageVolumeKind.USB_OTG -> getString(R.string.storage_volume_usb)
            }
            val suffix = vol.path?.let { " ($it)" }.orEmpty()
            "$kind$suffix"
        }
        val indices = volumes.indices.map { it.toString() }
        showSettingsDialog { dismiss ->
            SettingsChoiceDialogContent(
                title = getString(R.string.storage_volumes_quick_title),
                options = labels,
                values = indices,
                selectedValue = null,
                onSelect = { idxStr ->
                    val vol = idxStr.toIntOrNull()?.let { volumes.getOrNull(it) }
                    romDirLauncher.launch(vol?.rootTreeUri)
                },
                onDismiss = dismiss,
            )
        }
    }

    private fun openClearRomCacheDialog() {
        showSettingsDialog { dismiss ->
            SettingsConfirmDialogContent(
                title = getString(R.string.v780_clear_rom_cache_confirm_title),
                message = getString(R.string.v780_clear_rom_cache_confirm_message),
                confirmText = getString(R.string.v780_clear_rom_cache_confirm_title),
                cancelText = getString(R.string.cancel),
                icon = Icons.Filled.DeleteSweep,
                isDestructive = true,
                onConfirm = {
                    lifecycleScope.launch {
                        val ok = romViewModel.clearRomCache()
                        if (isFinishing || isDestroyed) return@launch
                        val res = if (ok) R.string.v780_clear_rom_cache_success else R.string.error_clear_rom_cache
                        Toast.makeText(this@SettingsActivity, res, Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = dismiss,
            )
        }
    }

    private fun requestCheatsImport() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !isNotificationPermissionGranted()) {
            cheatNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            launchCheatsImportPicker()
        }
    }

    private fun launchCheatsImportPicker() {
        if (cheatsViewModel.areCheatsBeingImported()) {
            CheatsImportProgressDialog().show(supportFragmentManager, null)
        } else {
            cheatFilePickerLauncher.launch(
                Pair(null, arrayOf("text/xml", "application/xml", "application/zip", "application/octet-stream", "*/*")),
            )
        }
    }

    private fun downloadOnlineCheats() {
        if (cheatsViewModel.areCheatsBeingImported()) {
            CheatsImportProgressDialog().show(supportFragmentManager, null)
            return
        }
        val mirror = PreferenceManager.getDefaultSharedPreferences(this)
            .getString(CheatsPreferencesViewModel.PREF_CHEATS_DOWNLOAD_MIRROR, null)
        lifecycleScope.launch {
            val result = cheatsViewModel.downloadAndImportOnlineCheats(mirror)
            if (isFinishing || isDestroyed) return@launch
            when (result) {
                is OnlineCheatsDownloadResult.OnlineUsrCheatImportStarted -> {
                    CheatsImportProgressDialog().show(supportFragmentManager, null)
                }
                is OnlineCheatsDownloadResult.EmbeddedFallbackLoaded -> {
                    Toast.makeText(
                        this@SettingsActivity,
                        getString(R.string.cheats_download_fallback_embedded, result.gamesCount),
                        Toast.LENGTH_LONG,
                    ).show()
                }
                is OnlineCheatsDownloadResult.Failed -> {
                    Toast.makeText(this@SettingsActivity, R.string.cheats_import_failed, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun openCheatsSearchDialog() {
        lifecycleScope.launch {
            val (games, _) = cheatsViewModel.getDatabaseStats()
            if (isFinishing || isDestroyed) return@launch
            activeComposeDialog?.dismiss()
            activeComposeDialog = showCheatDatabaseSearchDialog(
                context = this@SettingsActivity,
                totalGamesCount = games,
                onSearch = { query -> cheatsViewModel.searchGames(query) },
            )
        }
    }

    private fun openCheatsClearDialog() {
        showSettingsDialog { dismiss ->
            SettingsConfirmDialogContent(
                title = getString(R.string.cheats_clear_database_confirm_title),
                message = getString(R.string.cheats_clear_database_confirm_message),
                confirmText = getString(R.string.cheats_clear_database_confirm_action),
                cancelText = getString(R.string.cancel),
                icon = Icons.Filled.DeleteSweep,
                isDestructive = true,
                onConfirm = {
                    lifecycleScope.launch {
                        cheatsViewModel.clearCheatDatabase()
                        if (isFinishing || isDestroyed) return@launch
                        Toast.makeText(this@SettingsActivity, R.string.cheats_clear_database_success, Toast.LENGTH_SHORT).show()
                    }
                },
                onDismiss = dismiss,
            )
        }
    }

    private fun handleRaAccountClick() {
        val state = raViewModel.accountState.value
        val locked = intent.getBooleanExtra(KEY_RA_RUNTIME_IDENTITY_LOCKED, false)
        when (state) {
            is RetroAchievementsAccountState.LoggedIn -> showRaLogoutConfirmationDialog()
            is RetroAchievementsAccountState.LoginExpired -> {
                if (locked) showRaInGameBlockedDialog() else showRaLoginDialog(state.existingUsername)
            }
            RetroAchievementsAccountState.LoggedOut,
            RetroAchievementsAccountState.Unknown -> {
                if (locked) showRaInGameBlockedDialog() else showRaLoginDialog(null)
            }
        }
    }

    private fun handleRaSyncPending() {
        val state = raViewModel.accountState.value
        val locked = intent.getBooleanExtra(KEY_RA_RUNTIME_IDENTITY_LOCKED, false)
        when (state) {
            is RetroAchievementsAccountState.LoggedIn -> {
                if (raViewModel.pendingSubmissionsCount.value == 0) {
                    Toast.makeText(this, R.string.ra_sync_pending_all_synced_toast, Toast.LENGTH_SHORT).show()
                } else {
                    raViewModel.syncPendingSubmissions()
                }
            }
            is RetroAchievementsAccountState.LoginExpired -> {
                if (locked) {
                    showRaInGameBlockedDialog()
                } else {
                    Toast.makeText(this, R.string.ra_sync_pending_login_prompt, Toast.LENGTH_SHORT).show()
                    showRaLoginDialog(state.existingUsername)
                }
            }
            RetroAchievementsAccountState.LoggedOut,
            RetroAchievementsAccountState.Unknown -> {
                if (locked) {
                    showRaInGameBlockedDialog()
                } else {
                    Toast.makeText(this, R.string.ra_sync_pending_login_prompt, Toast.LENGTH_SHORT).show()
                    showRaLoginDialog(null)
                }
            }
        }
    }

    private fun showRaLoginDialog(existingUsername: String?) {
        showSettingsDialog { dismiss ->
            SettingsRetroAchievementsLoginDialogContent(
                existingUsername = existingUsername,
                onLogin = { username, password -> raViewModel.login(username, password) },
                onDismiss = dismiss,
            )
        }
    }

    private fun showRaLogoutConfirmationDialog() {
        val inGameLocked =
            intent.getBooleanExtra(KEY_IN_GAME, false) &&
                intent.getBooleanExtra(KEY_RA_RUNTIME_IDENTITY_LOCKED, false)
        val inGameLogoutSupported =
            inGameLocked && intent.getBooleanExtra(KEY_RA_IN_GAME_LOGOUT_SUPPORTED, false)
        if (inGameLocked && !inGameLogoutSupported) {
            showRaInGameBlockedDialog()
            return
        }
        val msgRes = if (inGameLogoutSupported) {
            R.string.retroachievements_logout_confirmation_in_game
        } else {
            R.string.retroachievements_logout_confirmation
        }
        showSettingsDialog { dismiss ->
            SettingsConfirmDialogContent(
                title = getString(R.string.retroachievements_logout),
                message = getString(msgRes),
                confirmText = getString(R.string.retroachievements_logout),
                cancelText = getString(R.string.cancel),
                isDestructive = true,
                onConfirm = {
                    if (inGameLogoutSupported) {
                        setResult(RESULT_OK, Intent().putExtra(KEY_RA_LOGOUT_REQUESTED, true))
                        finish()
                    } else {
                        raViewModel.logoutFromRetroAchievements()
                    }
                },
                onDismiss = dismiss,
            )
        }
    }

    private fun showRaInGameBlockedDialog() {
        showSettingsDialog { dismiss ->
            SettingsConfirmDialogContent(
                title = getString(R.string.retroachievements),
                message = getString(R.string.retroachievements_account_change_blocked_in_game),
                confirmText = getString(android.R.string.ok),
                onConfirm = {},
                onDismiss = dismiss,
            )
        }
    }

    private fun showRaConnectionTestDialog() {
        raViewModel.testConnection()
        showSettingsDialog(onDismiss = { raViewModel.resetConnectionTestState() }) { dismiss ->
            val colors = LocalWatermelonColors.current
            val state by raViewModel.connectionTestState.collectAsState()
            val closeDialog = {
                raViewModel.resetConnectionTestState()
                dismiss()
            }
            SettingsDialogScaffold(
                title = stringResource(R.string.ra_test_connection_dialog_title),
                icon = Icons.Filled.Wifi,
                onDismiss = closeDialog,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (val current = state) {
                        RetroAchievementsSettingsViewModel.RetroAchievementsConnectionTestState.Idle,
                        RetroAchievementsSettingsViewModel.RetroAchievementsConnectionTestState.Testing -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                            ) {
                                CircularProgressIndicator(color = colors.green, modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = stringResource(R.string.ra_test_connection_checking),
                                    color = colors.text,
                                    fontFamily = SpaceGrotesk,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        is RetroAchievementsSettingsViewModel.RetroAchievementsConnectionTestState.Result -> {
                            val reachText = if (current.isReachable) {
                                stringResource(R.string.ra_test_connection_reachable_fmt, current.latencyMs ?: 0L)
                            } else {
                                stringResource(R.string.ra_test_connection_unreachable_fmt, current.reachabilityError ?: "Error")
                            }
                            RaDiagRow(
                                label = stringResource(R.string.ra_test_connection_label_reachability),
                                value = "$reachText (${current.targetUrl})",
                                icon = if (current.isReachable) Icons.Filled.CheckCircle else Icons.Filled.Error,
                                tint = if (current.isReachable) colors.green else colors.red,
                            )
                            val (authText, authIcon, authColor) = when (val auth = current.authState) {
                                is RetroAchievementsSettingsViewModel.AuthCheckState.Authenticated -> {
                                    if (auth.hasToken) {
                                        Triple(stringResource(R.string.ra_test_connection_auth_ok_fmt, auth.username), Icons.Filled.CheckCircle, colors.green)
                                    } else {
                                        Triple(stringResource(R.string.ra_test_connection_auth_expired_fmt, auth.username), Icons.Filled.Warning, WatermelonColors.gold)
                                    }
                                }
                                is RetroAchievementsSettingsViewModel.AuthCheckState.Expired ->
                                    Triple(stringResource(R.string.ra_test_connection_auth_expired_fmt, auth.username), Icons.Filled.Warning, WatermelonColors.gold)
                                RetroAchievementsSettingsViewModel.AuthCheckState.NotSignedIn ->
                                    Triple(stringResource(R.string.ra_test_connection_auth_none), Icons.Filled.Warning, WatermelonColors.gold)
                            }
                            RaDiagRow(
                                label = stringResource(R.string.ra_test_connection_label_account),
                                value = authText,
                                icon = authIcon,
                                tint = authColor,
                            )
                            val (proxyText, proxyIcon, proxyColor) = when (val proxy = current.proxyStatus) {
                                RetroAchievementsSettingsViewModel.ProxyCheckState.Direct ->
                                    Triple(stringResource(R.string.ra_test_connection_proxy_direct), Icons.Filled.CheckCircle, colors.green)
                                is RetroAchievementsSettingsViewModel.ProxyCheckState.ProxyActive ->
                                    Triple(stringResource(R.string.ra_test_connection_proxy_active_fmt, proxy.hostUrl), Icons.Filled.CheckCircle, colors.green)
                                RetroAchievementsSettingsViewModel.ProxyCheckState.ProxyUnavailable ->
                                    Triple(stringResource(R.string.ra_test_connection_proxy_unavailable), Icons.Filled.Warning, WatermelonColors.gold)
                            }
                            RaDiagRow(
                                label = stringResource(R.string.ra_test_connection_label_proxy),
                                value = proxyText,
                                icon = proxyIcon,
                                tint = proxyColor,
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.surface2)
                                        .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                                        .clickable { raViewModel.testConnection() }
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(stringResource(R.string.ra_test_connection_retest), color = colors.text, fontFamily = SpaceGrotesk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.green)
                                        .clickable { closeDialog() }
                                        .padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(stringResource(R.string.ra_test_connection_close), color = colors.bg, fontFamily = SpaceGrotesk, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun RaDiagRow(label: String, value: String, icon: ImageVector, tint: Color) {
        val colors = LocalWatermelonColors.current
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(colors.surface2)
                .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(label, color = colors.text2, fontFamily = SpaceGrotesk, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Text(value, color = colors.text, fontFamily = SpaceGrotesk, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    private fun importStormFolderSettings() {
        lifecycleScope.launch(Dispatchers.IO) {
            val ok = runCatching { settingsBackupManager.syncExternalSettingsIfModified(force = true) }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                if (ok) {
                    showSettingsDialog { dismiss ->
                        SettingsConfirmDialogContent(
                            title = getString(R.string.v780_settings_maintenance_title),
                            message = getString(R.string.settings_restore_success),
                            confirmText = getString(android.R.string.ok),
                            icon = Icons.Filled.CheckCircle,
                            onConfirm = { recreate() },
                            onDismiss = dismiss,
                        )
                    }
                } else {
                    Toast.makeText(this@SettingsActivity, R.string.settings_restore_error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun exportSettingsToJson(uri: Uri) {
        val appContext = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
                val sensitiveKeys = listOf("token", "ra_token", "password", "cookie", "secret", "auth", "_key", "api_key")
                val rootJson = JSONObject()
                rootJson.put("app", "STORM 3DS")
                val vName = (runCatching { appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName }.getOrNull() ?: "1.25.9")
                    .removePrefix("v").removePrefix("V")
                rootJson.put("version", vName)
                rootJson.put("timestamp", System.currentTimeMillis())

                val itemsJson = JSONObject()
                for ((key, value) in prefs.all) {
                    val lower = key.lowercase()
                    if (sensitiveKeys.any { lower.contains(it) } || value == null) continue
                    val entry = JSONObject()
                    when (value) {
                        is Boolean -> entry.put("type", "Boolean").put("value", value)
                        is Int -> entry.put("type", "Int").put("value", value)
                        is Long -> entry.put("type", "Long").put("value", value)
                        is Float -> entry.put("type", "Float").put("value", value.toDouble())
                        is String -> entry.put("type", "String").put("value", value)
                        is Set<*> -> {
                            val arr = JSONArray()
                            value.filterIsInstance<String>().forEach { arr.put(it) }
                            entry.put("type", "StringSet").put("value", arr)
                        }
                        else -> continue
                    }
                    itemsJson.put(key, entry)
                }
                rootJson.put("preferences", itemsJson)
                appContext.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(rootJson.toString(2).toByteArray(Charsets.UTF_8))
                } ?: throw IOException("Cannot open output stream")
                itemsJson.length()
            }
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                result.onSuccess {
                    Toast.makeText(this@SettingsActivity, getString(R.string.v780_settings_export_success), Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(this@SettingsActivity, getString(R.string.v780_settings_export_error), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun importSettingsFromJson(uri: Uri) {
        val appContext = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val jsonText = appContext.contentResolver.openInputStream(uri)?.use { ins ->
                    ins.bufferedReader(Charsets.UTF_8).readText()
                } ?: throw IOException("Cannot open input stream")
                val rootJson = JSONObject(jsonText)
                val prefsJson = if (rootJson.has("preferences")) rootJson.getJSONObject("preferences") else rootJson
                val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
                val existingValues = prefs.all.toMap()
                val editor = prefs.edit()
                var appliedCount = 0
                val sensitiveKeys = listOf("token", "ra_token", "password", "cookie", "secret", "auth", "_key", "api_key")
                val keys = prefsJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val lower = key.lowercase()
                    if (sensitiveKeys.any { lower.contains(it) } || key == "app" || key == "version" || key == "timestamp") continue
                    val objOrVal = prefsJson.get(key)
                    if (objOrVal is JSONObject && objOrVal.has("type") && objOrVal.has("value")) {
                        when (objOrVal.getString("type")) {
                            "Boolean" -> {
                                editor.putBoolean(key, objOrVal.getBoolean("value"))
                                appliedCount++
                            }
                            "Int" -> if (SettingsBackupManager.putTypedPreference(editor, key, objOrVal.getInt("value"), existingValues[key])) appliedCount++
                            "Long" -> if (SettingsBackupManager.putTypedPreference(editor, key, objOrVal.getLong("value"), existingValues[key])) appliedCount++
                            "Float" -> {
                                editor.putFloat(key, objOrVal.getDouble("value").toFloat())
                                appliedCount++
                            }
                            "String" -> {
                                editor.putString(key, objOrVal.getString("value"))
                                appliedCount++
                            }
                            "StringSet" -> {
                                val arr = objOrVal.getJSONArray("value")
                                val set = mutableSetOf<String>()
                                for (i in 0 until arr.length()) set.add(arr.getString(i))
                                editor.putStringSet(key, set)
                                appliedCount++
                            }
                        }
                    } else if (SettingsBackupManager.putTypedPreference(editor, key, objOrVal, existingValues[key])) {
                        appliedCount++
                    }
                }
                editor.apply()
                appliedCount
            }
            withContext(Dispatchers.Main) {
                if (isFinishing || isDestroyed) return@withContext
                result.onSuccess { count ->
                    showSettingsDialog { dismiss ->
                        SettingsConfirmDialogContent(
                            title = getString(R.string.v780_settings_maintenance_title),
                            message = getString(R.string.v780_settings_import_success, count),
                            confirmText = getString(android.R.string.ok),
                            icon = Icons.Filled.CheckCircle,
                            onConfirm = { recreate() },
                            onDismiss = dismiss,
                        )
                    }
                }.onFailure {
                    Toast.makeText(this@SettingsActivity, getString(R.string.v780_settings_import_error), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun openSettingsPage(page: SettingsPage) {
        activeSettingsPage.value = page
    }
}
