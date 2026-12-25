package com.storm3ds.emulator.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cable
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.storm3ds.emulator.BuildConfig
import com.storm3ds.emulator.R
import com.storm3ds.emulator.ui.common.StormBottomBackBar
import com.storm3ds.emulator.ui.common.StormDsPreferenceCard
import com.storm3ds.emulator.ui.common.StormDsPreferenceCategory
import com.storm3ds.emulator.ui.common.StormDsSeekBarPreferenceCard
import com.storm3ds.emulator.ui.common.StormDsSwitchPreferenceCard
import com.storm3ds.emulator.ui.common.StormHintTrigger
import com.storm3ds.emulator.ui.common.StormModalDialog
import com.storm3ds.emulator.ui.inputsetup.InputSetupActivity
import com.storm3ds.emulator.ui.layouts.LayoutSelectorActivity
import com.storm3ds.emulator.ui.settings.dialogs.SettingsChoiceDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.SettingsDialogScaffold
import com.storm3ds.emulator.ui.settings.dialogs.SettingsEditTextDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.SettingsMultiChoiceDialogContent
import androidx.core.net.toUri
import com.storm3ds.emulator.domain.model.DualScreenPreset
import com.storm3ds.emulator.domain.model.VideoRenderer
import com.storm3ds.emulator.translator.GameTranslatorManager
import com.storm3ds.emulator.translator.engine.TranslationCache
import com.storm3ds.emulator.ui.settings.dialogs.showButtonColorThemePickerDialog
import com.storm3ds.emulator.ui.settings.dialogs.showGamepadTesterDialog
import com.storm3ds.emulator.ui.settings.dialogs.showMlKitModelsManagerDialog
import com.storm3ds.emulator.ui.settings.dialogs.showSettingsComposeDialog
import com.storm3ds.emulator.ui.settings.dialogs.showSettingsRewindDialog
import com.storm3ds.emulator.ui.settings.dialogs.showTranslatorApiTestDialog
import com.storm3ds.emulator.ui.settings.dialogs.showTvCalibrationDialog
import com.storm3ds.emulator.ui.settings.dialogs.showUnifiedSkinBezelDialog
import com.storm3ds.emulator.ui.settings.vulkandriver.VulkanDriverManagerActivity
import com.storm3ds.emulator.ui.theme.LocalWatermelonColors
import com.storm3ds.emulator.ui.theme.Manrope
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.WatermelonMono

/**
 * Pure Jetpack Compose 12-page Settings hub unified with STORM NES.
 * Reads and writes the exact same SharedPreferences keys as the legacy XML PreferenceFragments.
 */
@Composable
fun StormSettingsScreen(
    prefs: SharedPreferences,
    currentPage: SettingsPage,
    onNavigatePage: (SettingsPage) -> Unit,
    searchOpen: Boolean,
    onSetSearchOpen: (Boolean) -> Unit,
    launchedInGame: Boolean,
    lockInputMapping: Boolean,
    lockInputLayout: Boolean,
    lockVideoFiltering: Boolean,
    onReturnToGame: () -> Unit,
    onCloseActivity: () -> Unit,
    onActionRequested: ((String) -> Unit)? = null,
    onOpenLegacyFallback: ((String) -> Unit)? = null,
) {
    val colors = LocalWatermelonColors.current
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val isTabletTwoCol = config.screenWidthDp >= 600

    var prefRevision by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            prefRevision++
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    var activeChoice by remember { mutableStateOf<StormPrefItem.Choice?>(null) }
    var activeMultiChoice by remember { mutableStateOf<StormPrefItem.MultiChoice?>(null) }
    var activeTextInput by remember { mutableStateOf<StormPrefItem.TextInput?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var expandedToolSection by rememberSaveable { mutableStateOf<String?>(null) }

    val handleBack: () -> Unit = {
        when {
            activeChoice != null -> activeChoice = null
            activeMultiChoice != null -> activeMultiChoice = null
            activeTextInput != null -> activeTextInput = null
            showResetConfirm -> showResetConfirm = false
            searchOpen -> {
                onSetSearchOpen(false)
                searchQuery = ""
            }
            expandedToolSection != null -> expandedToolSection = null
            currentPage == SettingsPage.GAMEPAD -> onNavigatePage(SettingsPage.CONTROLS)
            currentPage == SettingsPage.HOME -> onCloseActivity()
            else -> onNavigatePage(SettingsPage.HOME)
        }
    }
    BackHandler(onBack = handleBack)

    val pageTitle = pageTitleFor(currentPage)
    val pageSubtitle = pageSubtitleFor(currentPage)
    val pageIcon = pageIconFor(currentPage)

    val handleChoiceClick: (StormPrefItem.Choice) -> Unit = { choice ->
        when (choice.key) {
            "button_color_theme" -> showButtonColorThemePickerDialog(
                context = context,
                selectedValue = prefs.getString(choice.key, choice.defaultValue),
            ) { selected ->
                prefs.edit { putString(choice.key, selected) }
            }
            "video_shader_catalog" -> {
                val rendererStr = prefs.getString("video_renderer", "vulkan")
                val activeRenderer = VideoRenderer.entries.firstOrNull {
                    it.name.equals(rendererStr, ignoreCase = true)
                } ?: VideoRenderer.VULKAN
                val customFolderUri = prefs.getStringSet("video_retroarch_shader_root", null)
                    ?.firstOrNull()
                    ?.toUri()
                RetroArchShaderDialogs.showShaderGalleryDialog(
                    context = context,
                    renderer = activeRenderer,
                    initialFiltering = prefs.getString("video_filtering", "quilez") ?: "quilez",
                    initialPresetPath = prefs.getString("video_retroarch_shader_preset", null),
                    allowUseGlobal = false,
                    customFolderUri = customFolderUri,
                    onApply = { chosenFiltering, chosenPresetPath, _ ->
                        prefs.edit {
                            putString("video_filtering", chosenFiltering)
                            if (!chosenPresetPath.isNullOrBlank()) {
                                putString("video_retroarch_shader_preset", chosenPresetPath)
                            } else if (chosenFiltering != "retroarch") {
                                remove("video_retroarch_shader_preset")
                            }
                        }
                    },
                )
            }
            "video_retroarch_shader_preset" -> {
                RetroArchShaderDialogs.showPresetPickerDialog(
                    context = context,
                    currentSelection = prefs.getString("video_retroarch_shader_preset", null),
                    allowUseGlobal = false,
                    onSelected = { picked ->
                        prefs.edit {
                            if (picked.isNullOrBlank()) {
                                remove("video_retroarch_shader_preset")
                            } else {
                                putString("video_retroarch_shader_preset", picked)
                            }
                        }
                    },
                )
            }
            else -> activeChoice = choice
        }
    }

    val handleActionKey: (String) -> Unit = { key ->
        when (key) {
            "system_3ds_setup" -> showSystem3dsSetupDialog(context)
            "3ds_system_files_check" -> showThreeDsSystemFilesCheckDialog(context)
            "input_key_mapping" -> if (!lockInputMapping) {
                context.startActivity(InputSetupActivity.getGlobalIntent(context))
            }
            "input_layouts" -> if (!lockInputLayout) {
                context.startActivity(Intent(context, LayoutSelectorActivity::class.java))
            }
            "soft_input_behaviour" -> {
                activeChoice = StormPrefItem.Choice(
                    key = "soft_input_behaviour",
                    titleRes = R.string.soft_input_behaviour,
                    entriesRes = R.array.soft_input_behaviour_options,
                    valuesRes = R.array.soft_input_behaviour,
                    defaultValue = "hide_system_buttons_when_controller_connected",
                )
            }
            "input_gamepad_tester" -> {
                val dz = prefs.getInt("input_gamepad_analog_deadzone", 15).coerceIn(5, 40)
                showGamepadTesterDialog(context, dz)
            }
            "skin_bezel_unified" -> showUnifiedSkinBezelDialog(context)
            "tv_calibration_mode" -> showTvCalibrationDialog(context)
            "dual_screen_presets" -> {
                val presets = DualScreenPreset.entries
                val opts = presets.map { it.name.replace('_', ' ') }
                val vals = presets.map { it.name.lowercase() }
                val cur = prefs.getString("dual_screen_preset", vals.first())
                showSettingsComposeDialog(context) { dismiss ->
                    SettingsChoiceDialogContent(
                        title = context.getString(R.string.dual_screen_presets_settings_title),
                        options = opts,
                        values = vals,
                        selectedValue = cur,
                        onSelect = { picked ->
                            prefs.edit { putString("dual_screen_preset", picked) }
                        },
                        onDismiss = dismiss,
                    )
                }
            }
            "video_vulkan_driver_manager",
            "video_vulkan_driver_import",
            "video_vulkan_driver_remove" -> {
                context.startActivity(Intent(context, VulkanDriverManagerActivity::class.java))
            }
            "video_reset_enhancements" -> {
                prefs.edit {
                    putString("video_internal_resolution", "1")
                    putString("video_filtering", "linear")
                    putString("video_fsr_mode", "0")
                    putBoolean("video_frame_generation", false)
                    putString("video_vulkan_3d_depth_mode", "off")
                }
                Toast.makeText(context, R.string.ok, Toast.LENGTH_SHORT).show()
            }
            "translator_test_api" -> showTranslatorApiTestDialog(context)
            "translator_mlkit_models" -> showMlKitModelsManagerDialog(context) {}
            "pref_translator_regions" -> {
                prefs.edit {
                    prefs.all.keys
                        .filter {
                            it == GameTranslatorManager.PREF_TRANSLATOR_SAVED_REGIONS ||
                                it.startsWith("${GameTranslatorManager.PREF_TRANSLATOR_SAVED_REGIONS}_")
                        }
                        .forEach { remove(it) }
                    remove("pref_translator_float_btn_x_ratio")
                    remove("pref_translator_float_btn_y_ratio")
                }
                Toast.makeText(context, R.string.translator_regions_reset_toast, Toast.LENGTH_SHORT).show()
            }
            "pref_translator_clear_cache" -> {
                TranslationCache(context).clear()
                prefs.edit { putLong("translator_cache_clear_epoch", System.currentTimeMillis()) }
                Toast.makeText(context, R.string.translator_clear_cache_toast, Toast.LENGTH_SHORT).show()
            }
            "manual_check_updates" -> ManualUpdateChecker.checkNow(context)
            "settings_reset_defaults" -> showResetConfirm = true
            "about_version" -> {
                val ver = BuildConfig.VERSION_NAME.trim().removePrefix("v").removePrefix("V")
                Toast.makeText(context, "STORM 3DS $ver", Toast.LENGTH_SHORT).show()
            }
            "about_github" -> runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/STORM-TEAM/STORM-3DS")))
            }
            "about_copy_diagnostics" -> {
                val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
                val ver = BuildConfig.VERSION_NAME.trim().removePrefix("v").removePrefix("V")
                val report = "STORM 3DS $ver | Android ${Build.VERSION.RELEASE} | $abi | ${Build.MANUFACTURER} ${Build.MODEL}"
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("STORM 3DS", report))
                Toast.makeText(context, report, Toast.LENGTH_SHORT).show()
            }
            "internal_firmware_settings" -> {
                expandedToolSection = if (expandedToolSection == "firmware") null else "firmware"
            }
            "enable_rewind" -> showSettingsRewindDialog(context)
            else -> {
                if (onActionRequested != null) {
                    onActionRequested(key)
                } else {
                    onOpenLegacyFallback?.invoke(key)
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg)
            .systemBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header bar with unified StormHintTrigger
            Column(modifier = Modifier.fillMaxWidth().background(colors.bg)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = pageIcon,
                        contentDescription = null,
                        tint = colors.green,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = pageTitle,
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = pageSubtitle,
                            color = colors.text2,
                            fontFamily = Manrope,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    StormHintTrigger(
                        title = pageTitle,
                        message = stringResource(R.string.storm_hint_settings_controls),
                        tint = colors.text2,
                    )
                    if (launchedInGame) {
                        Spacer(Modifier.width(8.dp))
                        val retSrc = remember { MutableInteractionSource() }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.greenDim)
                                .border(1.dp, colors.green, RoundedCornerShape(8.dp))
                                .clickable(interactionSource = retSrc, indication = LocalIndication.current, onClick = onReturnToGame)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = colors.green, modifier = Modifier.size(16.dp))
                            Text(
                                text = stringResource(R.string.pause_resume_button),
                                color = colors.green,
                                fontFamily = SpaceGrotesk,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                    IconButton(
                        onClick = { onSetSearchOpen(true) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = stringResource(R.string.settings_search_hint),
                            tint = colors.text2,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
            }

            // Scrollable page content
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 16.dp),
            ) {
                // Reference prefRevision to ensure reactive recomposition on every SharedPreferences write
                val rev = prefRevision
                if (rev >= 0) {
                    when (currentPage) {
                        SettingsPage.HOME -> StormSettingsHomeContent(
                            prefs = prefs,
                            isTabletTwoCol = isTabletTwoCol,
                            onNavigatePage = onNavigatePage,
                        )
                        SettingsPage.SYSTEM -> {
                            RenderSchemaItems(
                                items = StormSettingsSchema.systemPrefs,
                                pageIcon = pageIcon,
                                prefs = prefs,
                                lockInputMapping = lockInputMapping,
                                lockInputLayout = lockInputLayout,
                                lockVideoFiltering = lockVideoFiltering,
                                onOpenChoice = { choice ->
                                    activeChoice = choice
                                },
                                onOpenMultiChoice = { activeMultiChoice = it },
                                onOpenText = { activeTextInput = it },
                                onAction = handleActionKey,
                            )
                            StormDsPreferenceCategory(stringResource(R.string.settings_firmware_profile_title))
                            RenderSchemaItems(
                                items = StormSettingsSchema.firmwarePrefs,
                                pageIcon = Icons.Filled.Memory,
                                prefs = prefs,
                                lockInputMapping = lockInputMapping,
                                lockInputLayout = lockInputLayout,
                                lockVideoFiltering = lockVideoFiltering,
                                onOpenChoice = { activeChoice = it },
                                onOpenMultiChoice = { activeMultiChoice = it },
                                onOpenText = { activeTextInput = it },
                                onAction = handleActionKey,
                            )
                        }
                        SettingsPage.VIDEO -> RenderSchemaItems(
                            items = StormSettingsSchema.videoPrefs,
                            pageIcon = pageIcon,
                            prefs = prefs,
                            lockInputMapping = lockInputMapping,
                            lockInputLayout = lockInputLayout,
                            lockVideoFiltering = lockVideoFiltering,
                            onOpenChoice = handleChoiceClick,
                            onOpenMultiChoice = { activeMultiChoice = it },
                            onOpenText = { activeTextInput = it },
                            onAction = handleActionKey,
                        )
                        SettingsPage.AUDIO -> RenderSchemaItems(
                            items = StormSettingsSchema.audioPrefs,
                            pageIcon = pageIcon,
                            prefs = prefs,
                            lockInputMapping = lockInputMapping,
                            lockInputLayout = lockInputLayout,
                            lockVideoFiltering = lockVideoFiltering,
                            onOpenChoice = { activeChoice = it },
                            onOpenMultiChoice = { activeMultiChoice = it },
                            onOpenText = { activeTextInput = it },
                            onAction = handleActionKey,
                        )
                        SettingsPage.CONTROLS -> {
                            StormDsPreferenceCategory(stringResource(R.string.pref_cat_input_layouts))
                            StormDsPreferenceCard(
                                title = stringResource(R.string.key_mapping),
                                summary = stringResource(R.string.settings_page_gamepad_sub),
                                icon = Icons.Filled.Gamepad,
                                enabled = !lockInputMapping,
                                hintMessage = stringResource(R.string.storm_hint_settings_controls),
                                onClick = { onNavigatePage(SettingsPage.GAMEPAD) },
                            )
                            RenderSchemaItems(
                                items = StormSettingsSchema.inputPrefs,
                                pageIcon = pageIcon,
                                prefs = prefs,
                                lockInputMapping = lockInputMapping,
                                lockInputLayout = lockInputLayout,
                                lockVideoFiltering = lockVideoFiltering,
                                onOpenChoice = handleChoiceClick,
                                onOpenMultiChoice = { activeMultiChoice = it },
                                onOpenText = { activeTextInput = it },
                                onAction = handleActionKey,
                            )
                        }
                        SettingsPage.GAMEPAD -> {
                            StormDsPreferenceCategory(stringResource(R.string.key_mapping))
                            StormDsPreferenceCard(
                                title = stringResource(R.string.key_mapping),
                                summary = stringResource(R.string.settings_page_gamepad_sub),
                                icon = Icons.Filled.Gamepad,
                                enabled = !lockInputMapping,
                                hintMessage = stringResource(R.string.storm_hint_settings_controls),
                                onClick = { context.startActivity(InputSetupActivity.getGlobalIntent(context)) },
                            )
                            StormDsPreferenceCard(
                                title = stringResource(R.string.input_gamepad_tester_title),
                                summary = stringResource(R.string.input_gamepad_tester_summary),
                                icon = Icons.Filled.Tune,
                                onClick = { handleActionKey("input_gamepad_tester") },
                            )
                            StormDsSeekBarPreferenceCard(
                                title = stringResource(R.string.input_gamepad_analog_deadzone_title),
                                value = prefs.getInt("input_gamepad_analog_deadzone", 15).toFloat(),
                                valueRange = 5f..40f,
                                formatValue = { "${it.toInt()}%" },
                                onValueChangeFinished = { prefs.edit { putInt("input_gamepad_analog_deadzone", it.toInt()) } },
                                icon = Icons.Filled.Gamepad,
                            )
                        }
                        SettingsPage.SAVE_FILES -> RenderSchemaItems(
                            items = StormSettingsSchema.saveFilesPrefs,
                            pageIcon = pageIcon,
                            prefs = prefs,
                            lockInputMapping = lockInputMapping,
                            lockInputLayout = lockInputLayout,
                            lockVideoFiltering = lockVideoFiltering,
                            onOpenChoice = { activeChoice = it },
                            onOpenMultiChoice = { activeMultiChoice = it },
                            onOpenText = { activeTextInput = it },
                            onAction = handleActionKey,
                        )
                        SettingsPage.MULTIPLAYER -> {
                            StormDsPreferenceCategory(stringResource(R.string.multiplayer_title))
                            StormDsSwitchPreferenceCard(
                                title = stringResource(R.string.pref_show_topbar_multiplayer_title),
                                summary = stringResource(R.string.pref_show_topbar_multiplayer_summary),
                                checked = prefs.getBoolean("show_topbar_multiplayer_button", true),
                                onCheckedChange = { prefs.edit { putBoolean("show_topbar_multiplayer_button", it) } },
                                icon = Icons.Filled.Cable,
                                hintMessage = stringResource(R.string.settings_page_multiplayer_sub),
                            )
                            StormDsSwitchPreferenceCard(
                                title = stringResource(R.string.settings_multiplayer_pretendo_title),
                                summary = stringResource(R.string.settings_multiplayer_pretendo_summary),
                                checked = prefs.getBoolean("3ds_pretendo_enabled", false),
                                onCheckedChange = { prefs.edit { putBoolean("3ds_pretendo_enabled", it) } },
                                icon = Icons.Filled.Cable,
                            )
                        }
                        SettingsPage.RETRO_ACHIEVEMENTS -> RenderSchemaItems(
                            items = StormSettingsSchema.retroAchievementsPrefs,
                            pageIcon = pageIcon,
                            prefs = prefs,
                            lockInputMapping = lockInputMapping,
                            lockInputLayout = lockInputLayout,
                            lockVideoFiltering = lockVideoFiltering,
                            onOpenChoice = { activeChoice = it },
                            onOpenMultiChoice = { activeMultiChoice = it },
                            onOpenText = { activeTextInput = it },
                            onAction = handleActionKey,
                        )
                        SettingsPage.LIBRARY -> RenderSchemaItems(
                            items = StormSettingsSchema.libraryPrefs,
                            pageIcon = pageIcon,
                            prefs = prefs,
                            lockInputMapping = lockInputMapping,
                            lockInputLayout = lockInputLayout,
                            lockVideoFiltering = lockVideoFiltering,
                            onOpenChoice = { activeChoice = it },
                            onOpenMultiChoice = { activeMultiChoice = it },
                            onOpenText = { activeTextInput = it },
                            onAction = handleActionKey,
                        )
                        SettingsPage.GENERAL -> {
                            RenderSchemaItems(
                                items = StormSettingsSchema.generalPrefs,
                                pageIcon = pageIcon,
                                prefs = prefs,
                                lockInputMapping = lockInputMapping,
                                lockInputLayout = lockInputLayout,
                                lockVideoFiltering = lockVideoFiltering,
                                onOpenChoice = { activeChoice = it },
                                onOpenMultiChoice = { activeMultiChoice = it },
                                onOpenText = { activeTextInput = it },
                                onAction = handleActionKey,
                            )
                            StormDsPreferenceCategory(stringResource(R.string.settings_page_tools_cat))
                            StormDsPreferenceCard(
                                title = stringResource(R.string.settings_rewind_title),
                                summary = stringResource(R.string.settings_sub_rewind),
                                icon = Icons.Filled.Tune,
                                onClick = { expandedToolSection = if (expandedToolSection == "rewind") null else "rewind" },
                            )
                            if (expandedToolSection == "rewind") {
                                RenderSchemaItems(
                                    items = StormSettingsSchema.rewindPrefs,
                                    pageIcon = Icons.Filled.Tune,
                                    prefs = prefs,
                                    lockInputMapping = lockInputMapping,
                                    lockInputLayout = lockInputLayout,
                                    lockVideoFiltering = lockVideoFiltering,
                                    onOpenChoice = { activeChoice = it },
                                    onOpenMultiChoice = { activeMultiChoice = it },
                                    onOpenText = { activeTextInput = it },
                                    onAction = handleActionKey,
                                )
                            }
                            StormDsPreferenceCard(
                                title = stringResource(R.string.settings_cheats_title),
                                summary = stringResource(R.string.settings_sub_cheats),
                                icon = Icons.Filled.Tune,
                                onClick = { expandedToolSection = if (expandedToolSection == "cheats") null else "cheats" },
                            )
                            if (expandedToolSection == "cheats") {
                                RenderSchemaItems(
                                    items = StormSettingsSchema.cheatsPrefs,
                                    pageIcon = Icons.Filled.Tune,
                                    prefs = prefs,
                                    lockInputMapping = lockInputMapping,
                                    lockInputLayout = lockInputLayout,
                                    lockVideoFiltering = lockVideoFiltering,
                                    onOpenChoice = { activeChoice = it },
                                    onOpenMultiChoice = { activeMultiChoice = it },
                                    onOpenText = { activeTextInput = it },
                                    onAction = handleActionKey,
                                )
                            }
                            StormDsPreferenceCard(
                                title = stringResource(R.string.settings_translator_title),
                                summary = stringResource(R.string.settings_sub_translator),
                                icon = Icons.Filled.Tune,
                                onClick = { expandedToolSection = if (expandedToolSection == "translator") null else "translator" },
                            )
                            if (expandedToolSection == "translator") {
                                RenderSchemaItems(
                                    items = StormSettingsSchema.translatorPrefs,
                                    pageIcon = Icons.Filled.Tune,
                                    prefs = prefs,
                                    lockInputMapping = lockInputMapping,
                                    lockInputLayout = lockInputLayout,
                                    lockVideoFiltering = lockVideoFiltering,
                                    onOpenChoice = { activeChoice = it },
                                    onOpenMultiChoice = { activeMultiChoice = it },
                                    onOpenText = { activeTextInput = it },
                                    onAction = handleActionKey,
                                )
                            }
                        }
                        SettingsPage.ABOUT -> RenderSchemaItems(
                            items = StormSettingsSchema.aboutPrefs,
                            pageIcon = pageIcon,
                            prefs = prefs,
                            lockInputMapping = lockInputMapping,
                            lockInputLayout = lockInputLayout,
                            lockVideoFiltering = lockVideoFiltering,
                            onOpenChoice = { activeChoice = it },
                            onOpenMultiChoice = { activeMultiChoice = it },
                            onOpenText = { activeTextInput = it },
                            onAction = handleActionKey,
                        )
                    }
                }
            }

            StormBottomBackBar(onBack = handleBack)
        }

        // Single-choice modal dialog
        activeChoice?.let { choice ->
            val opts = choice.entriesRes?.let { context.resources.getStringArray(it).toList() }.orEmpty()
            val vals = choice.valuesRes?.let { context.resources.getStringArray(it).toList() }.orEmpty()
            if (opts.isNotEmpty() && vals.isNotEmpty()) {
                SettingsChoiceDialogContent(
                    title = resolveLabel(choice.titleRes, choice.titleLiteral),
                    subtitle = choice.summaryRes?.let { stringResource(it) },
                    icon = pageIcon,
                    options = opts,
                    values = vals,
                    selectedValue = prefs.getString(choice.key, choice.defaultValue),
                    onSelect = { selected -> prefs.edit { putString(choice.key, selected) } },
                    onDismiss = { activeChoice = null },
                )
            } else {
                activeChoice = null
            }
        }

        // Multi-choice modal dialog
        activeMultiChoice?.let { multi ->
            val opts = multi.entriesRes?.let { context.resources.getStringArray(it).toList() }.orEmpty()
            val vals = multi.valuesRes?.let { context.resources.getStringArray(it).toList() }.orEmpty()
            val defs = multi.defaultsRes?.let { context.resources.getStringArray(it).toSet() }.orEmpty()
            SettingsMultiChoiceDialogContent(
                title = resolveLabel(multi.titleRes, multi.titleLiteral),
                subtitle = multi.summaryRes?.let { stringResource(it) },
                icon = pageIcon,
                options = opts,
                values = vals,
                selectedValues = prefs.getStringSet(multi.key, defs) ?: defs,
                onConfirm = { picked -> prefs.edit { putStringSet(multi.key, picked) } },
                onDismiss = { activeMultiChoice = null },
            )
        }

        // Text input modal dialog
        activeTextInput?.let { textItem ->
            SettingsEditTextDialogContent(
                title = resolveLabel(textItem.titleRes, textItem.titleLiteral),
                subtitle = textItem.summaryRes?.let { stringResource(it) },
                icon = pageIcon,
                currentText = prefs.getString(textItem.key, textItem.defaultValue) ?: textItem.defaultValue,
                isPassword = textItem.isSecret,
                onConfirm = { value -> prefs.edit { putString(textItem.key, value) } },
                onDismiss = { activeTextInput = null },
            )
        }

        // Search overlay across all 12 pages / 264 keys
        if (searchOpen) {
            SettingsDialogScaffold(
                title = stringResource(R.string.settings_search_hint),
                icon = Icons.Filled.Search,
                onDismiss = {
                    onSetSearchOpen(false)
                    searchQuery = ""
                },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.surface2)
                            .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    ) {
                        BasicTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = colors.text, fontFamily = Manrope, fontSize = 14.sp),
                            cursorBrush = SolidColor(colors.green),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    val allPages = remember {
                        listOf(
                            SettingsPage.SYSTEM to StormSettingsSchema.systemPrefs,
                            SettingsPage.VIDEO to StormSettingsSchema.videoPrefs,
                            SettingsPage.AUDIO to StormSettingsSchema.audioPrefs,
                            SettingsPage.CONTROLS to StormSettingsSchema.inputPrefs,
                            SettingsPage.SAVE_FILES to StormSettingsSchema.saveFilesPrefs,
                            SettingsPage.RETRO_ACHIEVEMENTS to StormSettingsSchema.retroAchievementsPrefs,
                            SettingsPage.LIBRARY to StormSettingsSchema.libraryPrefs,
                            SettingsPage.GENERAL to (StormSettingsSchema.generalPrefs + StormSettingsSchema.rewindPrefs + StormSettingsSchema.cheatsPrefs + StormSettingsSchema.translatorPrefs),
                            SettingsPage.ABOUT to StormSettingsSchema.aboutPrefs,
                        )
                    }
                    val q = searchQuery.trim().lowercase()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        allPages.forEach { (page, items) ->
                            items.forEach { item ->
                                val title = itemTitle(context, item)
                                if (title.isBlank()) return@forEach
                                if (q.isNotEmpty() && q !in title.lowercase()) return@forEach
                                StormDsPreferenceCard(
                                    title = title,
                                    summary = pageTitleFor(page),
                                    icon = pageIconFor(page),
                                    horizontalPadding = 0.dp,
                                    onClick = {
                                        onNavigatePage(page)
                                        onSetSearchOpen(false)
                                        searchQuery = ""
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }

        if (showResetConfirm) {
            StormModalDialog(
                onDismissRequest = { showResetConfirm = false },
                backgroundColor = colors.surface2,
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, tint = colors.red, modifier = Modifier.size(20.dp))
                        Text(stringResource(R.string.v780_settings_reset_defaults_title), color = colors.text, fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold)
                    }
                },
                text = {
                    Text(stringResource(R.string.v780_settings_reset_defaults_summary), color = colors.text2, fontFamily = Manrope)
                },
                dismissButton = {
                    TextButton(onClick = { showResetConfirm = false }) {
                        Text(stringResource(R.string.cancel), color = colors.text2)
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            prefs.edit { clear() }
                            showResetConfirm = false
                            prefRevision++
                        },
                    ) {
                        Text(stringResource(R.string.ok), color = colors.red, fontWeight = FontWeight.Bold)
                    }
                },
            )
        }
    }
}

@Composable
private fun StormSettingsHomeContent(
    prefs: SharedPreferences,
    isTabletTwoCol: Boolean,
    onNavigatePage: (SettingsPage) -> Unit,
) {
    val renderer = prefs.getString("video_renderer", "vulkan") ?: "vulkan"
    val resScale = prefs.getString("video_internal_resolution", "1") ?: "1"
    val cleanVer = BuildConfig.VERSION_NAME.trim().removePrefix("v").removePrefix("V")
    val volPct = kotlin.math.round(prefs.getInt("volume", 256).coerceIn(0, 512) / 256f * 100f).toInt()
    val romDirsCount = prefs.getStringSet("rom_search_dirs", emptySet())?.size ?: 0
    val raUser = prefs.getString("ra_username", "").orEmpty()

    val renderGroup: @Composable (String, List<Triple<ImageVector, String, Pair<String, SettingsPage>>>) -> Unit = { catTitle, rows ->
        StormDsPreferenceCategory(catTitle)
        if (isTabletTwoCol) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                rows.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { (icon, title, meta) ->
                            Box(modifier = Modifier.weight(1f)) {
                                StormDsPreferenceCard(
                                    title = title,
                                    summary = meta.first,
                                    icon = icon,
                                    horizontalPadding = 0.dp,
                                    hintMessage = meta.first,
                                    onClick = { onNavigatePage(meta.second) },
                                )
                            }
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        } else {
            rows.forEach { (icon, title, meta) ->
                StormDsPreferenceCard(
                    title = title,
                    summary = meta.first,
                    icon = icon,
                    hintMessage = meta.first,
                    onClick = { onNavigatePage(meta.second) },
                )
            }
        }
    }

    renderGroup(
        stringResource(R.string.v794_cat_main_emulation_hardware),
        listOf(
            Triple(Icons.Filled.Memory, stringResource(R.string.category_system), "STORM CORE" to SettingsPage.SYSTEM),
            Triple(Icons.Filled.Videocam, stringResource(R.string.category_video), "${renderer.uppercase()} • ${resScale}x" to SettingsPage.VIDEO),
            Triple(Icons.Filled.GraphicEq, stringResource(R.string.category_audio), "${volPct}%" to SettingsPage.AUDIO),
            Triple(Icons.Filled.Gamepad, stringResource(R.string.input), stringResource(R.string.settings_sub_input) to SettingsPage.CONTROLS),
        ),
    )
    renderGroup(
        stringResource(R.string.v794_cat_main_features_tools),
        listOf(
            Triple(Icons.Filled.EmojiEvents, stringResource(R.string.retroachievements), raUser.ifBlank { stringResource(R.string.settings_sub_ra) } to SettingsPage.RETRO_ACHIEVEMENTS),
            Triple(Icons.Filled.Cable, stringResource(R.string.multiplayer_title), stringResource(R.string.settings_page_multiplayer_sub) to SettingsPage.MULTIPLAYER),
        ),
    )
    renderGroup(
        stringResource(R.string.v794_cat_main_library_data),
        listOf(
            Triple(Icons.Filled.Folder, stringResource(R.string.category_roms), "$romDirsCount • ${stringResource(R.string.settings_sub_roms)}" to SettingsPage.LIBRARY),
            Triple(Icons.Filled.Description, stringResource(R.string.category_save_files), stringResource(R.string.settings_sub_save) to SettingsPage.SAVE_FILES),
        ),
    )
    renderGroup(
        stringResource(R.string.v794_cat_main_app_system),
        listOf(
            Triple(Icons.Filled.Settings, stringResource(R.string.category_general), stringResource(R.string.settings_sub_general) to SettingsPage.GENERAL),
            Triple(Icons.Filled.Info, stringResource(R.string.about_app_title), "STORM 3DS $cleanVer" to SettingsPage.ABOUT),
        ),
    )
}

@Composable
private fun RenderSchemaItems(
    items: List<StormPrefItem>,
    pageIcon: ImageVector,
    prefs: SharedPreferences,
    lockInputMapping: Boolean,
    lockInputLayout: Boolean,
    lockVideoFiltering: Boolean,
    onOpenChoice: (StormPrefItem.Choice) -> Unit,
    onOpenMultiChoice: (StormPrefItem.MultiChoice) -> Unit,
    onOpenText: (StormPrefItem.TextInput) -> Unit,
    onAction: (String) -> Unit,
) {
    val context = LocalContext.current
    items.forEach { item ->
        when (item) {
            is StormPrefItem.Category -> StormDsPreferenceCategory(resolveLabel(item.titleRes, item.titleLiteral))
            is StormPrefItem.Toggle -> {
                val sum = resolveOptionalLabel(item.summaryRes, item.summaryLiteral)
                StormDsSwitchPreferenceCard(
                    title = resolveLabel(item.titleRes, item.titleLiteral),
                    summary = sum,
                    checked = prefs.getBoolean(item.key, item.defaultValue),
                    onCheckedChange = { prefs.edit { putBoolean(item.key, it) } },
                    icon = pageIcon,
                    hintMessage = sum,
                )
            }
            is StormPrefItem.SeekBar -> {
                val sum = item.summaryRes?.let { stringResource(it) }
                StormDsSeekBarPreferenceCard(
                    title = resolveLabel(item.titleRes, item.titleLiteral),
                    summary = sum,
                    value = prefs.getInt(item.key, item.defaultValue).toFloat(),
                    valueRange = item.min.toFloat()..item.max.toFloat(),
                    formatValue = { it.toInt().toString() },
                    onValueChangeFinished = { prefs.edit { putInt(item.key, it.toInt()) } },
                    icon = pageIcon,
                    hintMessage = sum,
                )
            }
            is StormPrefItem.Choice -> {
                val currentVal = prefs.getString(item.key, item.defaultValue) ?: item.defaultValue
                val currentLabel = remember(currentVal, item.entriesRes, item.valuesRes) {
                    val opts = item.entriesRes?.let { runCatching { context.resources.getStringArray(it) }.getOrNull() }
                    val vals = item.valuesRes?.let { runCatching { context.resources.getStringArray(it) }.getOrNull() }
                    val idx = vals?.indexOfFirst { it == currentVal } ?: -1
                    if (opts != null && idx in opts.indices) opts[idx] else currentVal
                }
                val enabled = item.key != "video_filtering" || !lockVideoFiltering
                StormDsPreferenceCard(
                    title = resolveLabel(item.titleRes, item.titleLiteral),
                    summary = currentLabel.ifBlank { item.summaryRes?.let { stringResource(it) } },
                    icon = pageIcon,
                    enabled = enabled,
                    hintMessage = item.summaryRes?.let { stringResource(it) },
                    onClick = { onOpenChoice(item) },
                )
            }
            is StormPrefItem.MultiChoice -> {
                val defs = item.defaultsRes?.let { context.resources.getStringArray(it).toSet() }.orEmpty()
                val selCount = prefs.getStringSet(item.key, defs)?.size ?: 0
                val sum = item.summaryRes?.let { stringResource(it) }
                StormDsPreferenceCard(
                    title = resolveLabel(item.titleRes, item.titleLiteral),
                    summary = if (!sum.isNullOrBlank()) "$sum ($selCount)" else "$selCount",
                    icon = pageIcon,
                    hintMessage = sum,
                    onClick = { onOpenMultiChoice(item) },
                )
            }
            is StormPrefItem.TextInput -> {
                val raw = prefs.getString(item.key, item.defaultValue).orEmpty()
                val display = if (item.isSecret && raw.isNotBlank()) "••••••••" else raw.ifBlank { item.summaryRes?.let { stringResource(it) }.orEmpty() }
                StormDsPreferenceCard(
                    title = resolveLabel(item.titleRes, item.titleLiteral),
                    summary = display.ifBlank { null },
                    icon = pageIcon,
                    hintMessage = item.summaryRes?.let { stringResource(it) },
                    onClick = { onOpenText(item) },
                )
            }
            is StormPrefItem.Action -> {
                val sum = resolveOptionalLabel(item.summaryRes, item.summaryLiteral)
                val enabled = when (item.key) {
                    "input_key_mapping" -> !lockInputMapping
                    "input_layouts" -> !lockInputLayout
                    else -> true
                }
                StormDsPreferenceCard(
                    title = resolveLabel(item.titleRes, item.titleLiteral),
                    summary = sum,
                    icon = pageIcon,
                    enabled = enabled,
                    hintMessage = sum,
                    onClick = { onAction(item.key) },
                )
            }
        }
    }
}

@Composable
private fun resolveLabel(resId: Int?, literal: String?): String = when {
    resId != null -> stringResource(resId)
    !literal.isNullOrBlank() -> literal
    else -> ""
}

@Composable
private fun resolveOptionalLabel(resId: Int?, literal: String?): String? = when {
    resId != null -> stringResource(resId)
    !literal.isNullOrBlank() -> literal
    else -> null
}

private fun itemTitle(context: Context, item: StormPrefItem): String = when (item) {
    is StormPrefItem.Category -> ""
    is StormPrefItem.Toggle -> item.titleRes?.let { context.getString(it) } ?: item.titleLiteral.orEmpty()
    is StormPrefItem.SeekBar -> item.titleRes?.let { context.getString(it) } ?: item.titleLiteral.orEmpty()
    is StormPrefItem.Choice -> item.titleRes?.let { context.getString(it) } ?: item.titleLiteral.orEmpty()
    is StormPrefItem.MultiChoice -> item.titleRes?.let { context.getString(it) } ?: item.titleLiteral.orEmpty()
    is StormPrefItem.TextInput -> item.titleRes?.let { context.getString(it) } ?: item.titleLiteral.orEmpty()
    is StormPrefItem.Action -> item.titleRes?.let { context.getString(it) } ?: item.titleLiteral.orEmpty()
}

@Composable
private fun pageTitleFor(page: SettingsPage): String = when (page) {
    SettingsPage.HOME -> stringResource(R.string.settings)
    SettingsPage.SYSTEM -> stringResource(R.string.category_system)
    SettingsPage.VIDEO -> stringResource(R.string.category_video)
    SettingsPage.AUDIO -> stringResource(R.string.category_audio)
    SettingsPage.CONTROLS -> stringResource(R.string.input)
    SettingsPage.GAMEPAD -> stringResource(R.string.key_mapping)
    SettingsPage.SAVE_FILES -> stringResource(R.string.category_save_files)
    SettingsPage.MULTIPLAYER -> stringResource(R.string.multiplayer_title)
    SettingsPage.RETRO_ACHIEVEMENTS -> stringResource(R.string.retroachievements)
    SettingsPage.LIBRARY -> stringResource(R.string.category_roms)
    SettingsPage.GENERAL -> stringResource(R.string.category_general)
    SettingsPage.ABOUT -> stringResource(R.string.about_app_title)
}

@Composable
private fun pageSubtitleFor(page: SettingsPage): String = when (page) {
    SettingsPage.HOME -> stringResource(R.string.settings_sub_main)
    SettingsPage.SYSTEM -> stringResource(R.string.settings_sub_firmware)
    SettingsPage.VIDEO -> stringResource(R.string.settings_sub_video)
    SettingsPage.AUDIO -> stringResource(R.string.settings_sub_audio)
    SettingsPage.CONTROLS -> stringResource(R.string.settings_sub_input)
    SettingsPage.GAMEPAD -> stringResource(R.string.settings_page_gamepad_sub)
    SettingsPage.SAVE_FILES -> stringResource(R.string.settings_sub_save)
    SettingsPage.MULTIPLAYER -> stringResource(R.string.settings_page_multiplayer_sub)
    SettingsPage.RETRO_ACHIEVEMENTS -> stringResource(R.string.settings_sub_ra)
    SettingsPage.LIBRARY -> stringResource(R.string.settings_sub_roms)
    SettingsPage.GENERAL -> stringResource(R.string.settings_sub_general)
    SettingsPage.ABOUT -> stringResource(R.string.settings_sub_about)
}

private fun pageIconFor(page: SettingsPage): ImageVector = when (page) {
    SettingsPage.HOME -> Icons.Filled.Settings
    SettingsPage.SYSTEM -> Icons.Filled.Memory
    SettingsPage.VIDEO -> Icons.Filled.Videocam
    SettingsPage.AUDIO -> Icons.Filled.GraphicEq
    SettingsPage.CONTROLS, SettingsPage.GAMEPAD -> Icons.Filled.Gamepad
    SettingsPage.SAVE_FILES -> Icons.Filled.Description
    SettingsPage.MULTIPLAYER -> Icons.Filled.Cable
    SettingsPage.RETRO_ACHIEVEMENTS -> Icons.Filled.EmojiEvents
    SettingsPage.LIBRARY -> Icons.Filled.Folder
    SettingsPage.GENERAL -> Icons.Filled.Settings
    SettingsPage.ABOUT -> Icons.Filled.Info
}
