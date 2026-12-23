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
import dagger.hilt.android.AndroidEntryPoint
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
    private var accentChangeListener: ((String) -> Unit)? = null
    private var tvCalibrationOverlayView: StormTvCalibrationOverlayView? = null
    private var tvCalibrationPrefs: SharedPreferences? = null
    private var currentThemeBgInt: Int = android.graphics.Color.BLACK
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
            val entryPoint = when (intent.extras?.getString(KEY_ENTRY_POINT)) {
                CUSTOM_FIRMWARE_ENTRY_POINT -> com.storm3ds.emulator.ui.settings.fragments.SystemPreferencesFragment::class
                TRANSLATOR_ENTRY_POINT -> com.storm3ds.emulator.ui.settings.fragments.TranslatorPreferencesFragment::class
                else -> MainPreferencesFragment::class
            }

            supportFragmentManager.commitNow {
                replace(binding.settingsContainer.id, entryPoint.java, null)
            }
        }
        updateTitle()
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
        SettingsSearchDialog(this, this).show()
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

    fun openSettingsPage(page: SettingsPage) {
        if (page == SettingsPage.GAMEPAD) {
            startActivity(android.content.Intent(this, com.storm3ds.emulator.ui.inputsetup.InputSetupActivity::class.java))
            return
        }
        val fragmentClassName = when (page) {
            SettingsPage.HOME -> MainPreferencesFragment::class.java.name
            SettingsPage.SYSTEM -> com.storm3ds.emulator.ui.settings.fragments.SystemPreferencesFragment::class.java.name
            SettingsPage.VIDEO -> com.storm3ds.emulator.ui.settings.fragments.VideoPreferencesFragment::class.java.name
            SettingsPage.AUDIO -> com.storm3ds.emulator.ui.settings.fragments.AudioPreferencesFragment::class.java.name
            SettingsPage.CONTROLS -> com.storm3ds.emulator.ui.settings.fragments.InputPreferencesFragment::class.java.name
            SettingsPage.SAVE_FILES -> com.storm3ds.emulator.ui.settings.fragments.SaveFilesPreferencesFragment::class.java.name
            SettingsPage.MULTIPLAYER -> com.storm3ds.emulator.ui.settings.fragments.GeneralPreferencesFragment::class.java.name
            SettingsPage.RETRO_ACHIEVEMENTS -> com.storm3ds.emulator.ui.settings.fragments.RetroAchievementsPreferencesFragment::class.java.name
            SettingsPage.LIBRARY -> com.storm3ds.emulator.ui.settings.fragments.RomsPreferencesFragment::class.java.name
            SettingsPage.GENERAL -> com.storm3ds.emulator.ui.settings.fragments.GeneralPreferencesFragment::class.java.name
            SettingsPage.ABOUT -> com.storm3ds.emulator.ui.settings.fragments.AboutPreferencesFragment::class.java.name
            SettingsPage.GAMEPAD -> return
        }
        val fragment = supportFragmentManager.fragmentFactory.instantiate(classLoader, fragmentClassName)
        supportFragmentManager.commit {
            setCustomAnimations(R.anim.fragment_translate_enter_push, R.anim.fragment_translate_exit_push, R.anim.fragment_translate_enter_pop, R.anim.fragment_translate_exit_pop)
            replace(binding.settingsContainer.id, fragment)
            if (page != SettingsPage.HOME) addToBackStack(page.name)
        }
    }
}
