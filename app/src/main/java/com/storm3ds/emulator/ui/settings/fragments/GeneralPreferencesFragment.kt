package com.storm3ds.emulator.ui.settings.fragments

import com.storm3ds.emulator.extensions.showImmersive

import com.storm3ds.emulator.extensions.setSummarySafe

import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.History
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceManager
import androidx.preference.SwitchPreference
import com.smp.masterswitchpreference.MasterSwitchPreference
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.storm3ds.emulator.R
import com.storm3ds.emulator.common.DirectoryAccessValidator
import com.storm3ds.emulator.common.UriPermissionManager
import com.storm3ds.emulator.extensions.addOnPreferenceChangeListener
import com.storm3ds.emulator.extensions.isSustainedPerformanceModeAvailable
import com.storm3ds.emulator.impl.SettingsBackupManager
import com.storm3ds.emulator.ui.settings.PreferenceFragmentHelper
import com.storm3ds.emulator.ui.settings.PreferenceFragmentTitleProvider
import com.storm3ds.emulator.ui.settings.dialogs.SettingsChoiceDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.SettingsConfirmDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.showSettingsComposeDialog
import javax.inject.Inject

@AndroidEntryPoint
class GeneralPreferencesFragment : BasePreferenceFragment(), PreferenceFragmentTitleProvider {

    private val helper by lazy { PreferenceFragmentHelper(this, uriPermissionManager, directoryAccessValidator) }
    @Inject lateinit var uriPermissionManager: UriPermissionManager
    @Inject lateinit var directoryAccessValidator: DirectoryAccessValidator
    @Inject lateinit var settingsBackupManager: SettingsBackupManager

    private var rewindPreference: Preference? = null
    private lateinit var frameLimitSpeedPreference: ListPreference
    private var updatingMirrorPreference = false

    private val backupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { settingsBackupManager.backup(uri) }
                    .onSuccess {
                        withContext(Dispatchers.Main) {
                            if (!isAdded) return@withContext
                            val ctx = context ?: return@withContext
                            AlertDialog.Builder(ctx, R.style.WatermelonAlertDialog)
                                .setMessage(R.string.settings_backup_success)
                                .setPositiveButton(android.R.string.ok, null)
                                .create().showImmersive()
                        }
                    }
                    .onFailure {
                        withContext(Dispatchers.Main) {
                            if (!isAdded) return@withContext
                            val ctx = context ?: return@withContext
                            Toast.makeText(ctx, R.string.settings_backup_error, Toast.LENGTH_SHORT).show()
                        }
                    }
            }
        }
    }

    private val restoreLauncher = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching { settingsBackupManager.restore(uri) }
                    .onSuccess {
                        withContext(Dispatchers.Main) {
                            if (!isAdded) return@withContext
                            val ctx = context ?: return@withContext
                            com.storm3ds.emulator.ui.theme.AppOrientationManager.applyAll(
                                com.storm3ds.emulator.ui.theme.AppOrientationManager.getOrientation(ctx)
                            )
                            AlertDialog.Builder(ctx, R.style.WatermelonAlertDialog)
                                .setMessage(R.string.settings_restore_success)
                                .setPositiveButton(android.R.string.ok) { _, _ ->
                                    activity?.recreate()
                                }
                                .create().showImmersive()
                        }
                    }
                    .onFailure {
                        withContext(Dispatchers.Main) {
                            if (!isAdded) return@withContext
                            val ctx = context ?: return@withContext
                            Toast.makeText(ctx, R.string.settings_restore_error, Toast.LENGTH_SHORT).show()
                        }
                    }
            }
        }
    }

    private val exportJsonLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) {
            exportSettingsToJson(uri)
        }
    }

    private val importJsonLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importSettingsFromJson(uri)
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        runCatching { setPreferencesFromResource(R.xml.pref_general, rootKey) }

        findPreference<Preference>("settings_export_json")?.setOnPreferenceClickListener {
            val dateStr = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
            exportJsonLauncher.launch("storm_3ds_settings_$dateStr.json")
            true
        }

        findPreference<Preference>("settings_import_json")?.setOnPreferenceClickListener {
            if (isLaunchedInGame()) {
                Toast.makeText(requireContext(), R.string.video_setting_cannot_change_ingame, Toast.LENGTH_SHORT).show()
                return@setOnPreferenceClickListener true
            }
            importJsonLauncher.launch(arrayOf("application/json", "text/*"))
            true
        }

        findPreference<Preference>("settings_reset_defaults")?.setOnPreferenceClickListener {
            if (isLaunchedInGame()) {
                Toast.makeText(requireContext(), R.string.video_setting_cannot_change_ingame, Toast.LENGTH_SHORT).show()
                return@setOnPreferenceClickListener true
            }
            showResetDefaultsConfirmationDialog()
            true
        }

        findPreference<Preference>("enable_rewind")?.let { pref ->
            rewindPreference = pref
            pref.setOnPreferenceClickListener {
                com.storm3ds.emulator.ui.settings.dialogs.showSettingsRewindDialog(requireContext()) {
                    updateRewindSummary()
                }
                true
            }
            updateRewindSummary()
        }
        findPreference<ListPreference>("frame_limit_speed_multiplier")?.let { pref ->
            frameLimitSpeedPreference = pref
            helper.bindPreferenceSummaryToValue(pref)
            pref.sharedPreferences?.registerOnSharedPreferenceChangeListener(sharedPreferenceChangeListener)
        }
        findPreference<SwitchPreference>("enable_sustained_performance")?.let { pref ->
            pref.isVisible = requireContext().isSustainedPerformanceModeAvailable()
        }

        val accentPreference = findPreference<ListPreference>("theme_accent_color")
        if (accentPreference != null) {
            if (accentPreference.value.isNullOrEmpty()) {
                accentPreference.value = com.storm3ds.emulator.ui.theme.AppThemeManager.DEFAULT_ACCENT_KEY
            }
            helper.bindPreferenceSummaryToValue(accentPreference)
            accentPreference.setOnPreferenceChangeListener { _, newValue ->
                val newAccent = newValue as String
                com.storm3ds.emulator.ui.theme.AppThemeManager.accentColorState.value = newAccent
                accentPreference.sharedPreferences?.edit()?.putString("theme_accent_color", newAccent)?.apply()
                view?.post { applyAccentColorToViews() }
                activity?.recreate()
                true
            }
        }

        val themePreference = findPreference<ListPreference>("theme")
        if (themePreference != null) {
            helper.bindPreferenceSummaryToValue(themePreference)
            themePreference.setOnPreferenceChangeListener { _, newValue ->
                val newThemeKey = newValue as String
                com.storm3ds.emulator.ui.theme.AppThemeManager.updateTheme(requireContext(), newThemeKey)
                accentPreference?.let { accPref ->
                    accPref.value = com.storm3ds.emulator.ui.theme.AppThemeManager.DEFAULT_ACCENT_KEY
                }
                activity?.recreate()
                true
            }
        }

        val appOrientationPreference = findPreference<ListPreference>(
            com.storm3ds.emulator.ui.theme.AppOrientationManager.PREF_KEY
        )
        if (appOrientationPreference != null) {
            helper.bindPreferenceSummaryToValue(appOrientationPreference)
            appOrientationPreference.setOnPreferenceChangeListener { _, newValue ->
                com.storm3ds.emulator.ui.theme.AppOrientationManager.applyAll(
                    com.storm3ds.emulator.domain.model.AppOrientation.fromPrefValue(newValue?.toString())
                )
                true
            }
        }

        val appLanguagePreference = findPreference<ListPreference>("app_language")
        appLanguagePreference?.setOnPreferenceChangeListener { _, newValue ->
            val langTag = newValue as? String ?: com.storm3ds.emulator.common.AppLocaleSync.VALUE_DEFAULT
            com.storm3ds.emulator.common.AppLocaleSync.applyLanguageTag(langTag)
            true
        }

        val mirrorPreference = findPreference<SwitchPreference>("save_internal_config_as_file")
        mirrorPreference?.setOnPreferenceChangeListener { _, newValue ->
            if (updatingMirrorPreference) {
                return@setOnPreferenceChangeListener true
            }
            if (newValue != true) {
                preferenceManager.sharedPreferences?.edit()?.putBoolean("save_internal_config_as_file", false)?.apply()
                return@setOnPreferenceChangeListener true
            }

            if (!settingsBackupManager.hasStorageAccess()) {
                Toast.makeText(requireContext(), R.string.settings_mirror_no_storage_permission, Toast.LENGTH_LONG).show()
                return@setOnPreferenceChangeListener false
            }

            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val mirrorDirectory = settingsBackupManager.getActiveMirrorDirectory()
                    val hasMirror = mirrorDirectory != null && runCatching { settingsBackupManager.hasMirrorAt(mirrorDirectory) }.getOrDefault(false)

                    withContext(Dispatchers.Main) {
                        if (!isAdded) return@withContext
                        val ctx = context ?: return@withContext

                        if (!hasMirror || mirrorDirectory == null) {
                            setMirrorEnabled(mirrorPreference)
                            settingsBackupManager.requestMirrorWrite()
                        } else {
                            var decisionHandled = false
                            showSettingsComposeDialog(
                                ctx,
                                onDismiss = {
                                    if (!decisionHandled) {
                                        updatingMirrorPreference = true
                                        mirrorPreference.isChecked = false
                                        preferenceManager.sharedPreferences?.edit()?.putBoolean("save_internal_config_as_file", false)?.apply()
                                        updatingMirrorPreference = false
                                    }
                                },
                            ) { dismiss ->
                                SettingsChoiceDialogContent(
                                    title = getString(R.string.settings_mirror_detected_title),
                                    subtitle = getString(R.string.settings_mirror_detected_message),
                                    icon = Icons.Filled.Backup,
                                    options = listOf(
                                        getString(R.string.settings_mirror_restore),
                                        getString(R.string.settings_mirror_ignore),
                                    ),
                                    values = listOf("restore", "overwrite"),
                                    selectedValue = "restore",
                                    onSelect = { choice ->
                                        decisionHandled = true
                                        setMirrorEnabled(mirrorPreference)
                                        if (choice == "restore") {
                                            lifecycleScope.launch(Dispatchers.IO) {
                                                val restored = runCatching {
                                                    settingsBackupManager.restoreMirrorFrom(mirrorDirectory)
                                                    settingsBackupManager.requestMirrorWrite()
                                                    true
                                                }.getOrDefault(false)
                                                if (restored) {
                                                    withContext(Dispatchers.Main) {
                                                        if (isAdded) {
                                                            activity?.recreate()
                                                        }
                                                    }
                                                }
                                            }
                                        } else {
                                            lifecycleScope.launch(Dispatchers.IO) {
                                                runCatching {
                                                    settingsBackupManager.overwriteMirrorAt(mirrorDirectory)
                                                    settingsBackupManager.requestMirrorWrite()
                                                }
                                            }
                                        }
                                    },
                                    onDismiss = dismiss,
                                )
                            }
                        }
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        if (isAdded) {
                            setMirrorEnabled(mirrorPreference)
                            settingsBackupManager.requestMirrorWrite()
                        }
                    }
                }
            }
            false
        }

        findPreference<Preference>("system_share_app_log")?.setOnPreferenceClickListener {
            shareSystemLogFiles()
            true
        }

        updateFrameLimitSpeedPreferenceState()

        findPreference<Preference>("import_storm_folder_settings")?.setOnPreferenceClickListener {
            if (isLaunchedInGame()) {
                Toast.makeText(requireContext(), R.string.video_setting_cannot_change_ingame, Toast.LENGTH_SHORT).show()
                return@setOnPreferenceClickListener true
            }
            lifecycleScope.launch(Dispatchers.IO) {
                val imported = runCatching { settingsBackupManager.syncExternalSettingsIfModified(force = true) }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    if (!isAdded) return@withContext
                    val ctx = context ?: return@withContext
                    if (imported) {
                        AlertDialog.Builder(ctx, R.style.WatermelonAlertDialog)
                            .setMessage(R.string.settings_restore_success)
                            .setPositiveButton(android.R.string.ok) { _, _ ->
                                activity?.recreate()
                            }
                            .create().showImmersive()
                    } else {
                        Toast.makeText(ctx, R.string.settings_restore_error, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            true
        }
        // Manage pause submenu
        updateManagePauseMenuSummary()
        findPreference<Preference>("manage_pause_menu")?.setOnPreferenceClickListener {
            val store = com.storm3ds.emulator.ui.emulator.rom.PauseMenuCustomizationStore(requireContext())
            val message = "${getString(R.string.v792_general_pause_menu_reset_confirm)}\n\n${getString(R.string.v820_general_pause_menu_customize_hint)}"
            requireContext().let { dialogCtx -> AlertDialog.Builder(dialogCtx, R.style.WatermelonAlertDialog) }
                .setTitle(R.string.v792_general_pause_menu_title)
                .setMessage(message)
                .setPositiveButton(R.string.v792_pause_reset_defaults) { _, _ ->
                    store.resetToDefaults()
                    updateManagePauseMenuSummary()
                    Toast.makeText(requireContext(), R.string.v792_general_pause_menu_reset_done, Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create().showImmersive()
            true
        }

        findPreference<Preference>("manage_setting_snapshots")?.setOnPreferenceClickListener {
            if (isLaunchedInGame()) {
                Toast.makeText(requireContext(), R.string.video_setting_cannot_change_ingame, Toast.LENGTH_SHORT).show()
                return@setOnPreferenceClickListener true
            }
            showSnapshotsDialog()
            true
        }
        findPreference<Preference>("export_import_stormlayout")?.setOnPreferenceClickListener {
            showStormLayoutDialog()
            true
        }
        findPreference<Preference>("backup_settings")?.setOnPreferenceClickListener {
            backupLauncher.launch(null)
            true
        }
        findPreference<Preference>("restore_settings")?.setOnPreferenceClickListener {
            if (isLaunchedInGame()) {
                Toast.makeText(requireContext(), R.string.video_setting_cannot_change_ingame, Toast.LENGTH_SHORT).show()
                return@setOnPreferenceClickListener true
            }
            restoreLauncher.launch(null)
            true
        }
        if (isLaunchedInGame()) {
            lockPreferenceInGame("settings_reset_defaults")
            lockPreferenceInGame("restore_settings")
            lockPreferenceInGame("settings_import_json")
            lockPreferenceInGame("import_storm_folder_settings")
            lockPreferenceInGame("manage_setting_snapshots")
        }
    }

    private fun updateManagePauseMenuSummary() {
        val pref = findPreference<Preference>("manage_pause_menu") ?: return
        val ctx = context ?: return
        val store = com.storm3ds.emulator.ui.emulator.rom.PauseMenuCustomizationStore(ctx)
        val hiddenCount = store.getHiddenItems().size
        val hasCustom = store.getCustomOrder().isNotEmpty()
        val orderStr = getString(if (hasCustom) R.string.v793_general_order_custom else R.string.v793_general_order_default)
        pref.setSummarySafe(getString(R.string.v793_general_pause_summary_fmt, hiddenCount, orderStr))
    }

    private fun showSnapshotsDialog() {
        lifecycleScope.launch(Dispatchers.IO) {
            val snapshots = settingsBackupManager.listSnapshots()
            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                val ctx = context ?: return@withContext
                val createLabel = getString(R.string.v793_general_snapshot_create_now)
                val options = mutableListOf<CharSequence>(createLabel)
                val values = mutableListOf<CharSequence>("__create__")
                snapshots.forEachIndexed { index, snap ->
                    val reasonLabel = when (snap.reason) {
                        "auto" -> getString(R.string.v793_general_snapshot_auto_before_import)
                        else -> getString(R.string.v793_general_snapshot_manual)
                    }
                    options.add("📦 ${snap.displayDate} - $reasonLabel")
                    values.add(index.toString())
                }

                showSettingsComposeDialog(ctx) { dismiss ->
                    SettingsChoiceDialogContent(
                        title = getString(R.string.manage_setting_snapshots),
                        subtitle = getString(R.string.manage_setting_snapshots_summary),
                        icon = Icons.Filled.History,
                        options = options,
                        values = values,
                        selectedValue = null,
                        onSelect = { chosen ->
                            if (chosen == "__create__") {
                                lifecycleScope.launch(Dispatchers.IO) {
                                    val created = settingsBackupManager.createSnapshot("manual")
                                    withContext(Dispatchers.Main) {
                                        val safeCtx = context ?: return@withContext
                                        val msg = if (created != null) {
                                            getString(R.string.v793_general_snapshot_saved_fmt, created.displayDate)
                                        } else {
                                            getString(R.string.settings_backup_error)
                                        }
                                        Toast.makeText(safeCtx, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            } else {
                                val index = chosen.toIntOrNull() ?: return@SettingsChoiceDialogContent
                                val selected = snapshots.getOrNull(index) ?: return@SettingsChoiceDialogContent
                                lifecycleScope.launch(Dispatchers.IO) {
                                    val ok = settingsBackupManager.restoreSnapshot(selected)
                                    withContext(Dispatchers.Main) {
                                        val safeCtx = context ?: return@withContext
                                        if (ok) {
                                            showSettingsComposeDialog(safeCtx) { confirmDismiss ->
                                                SettingsConfirmDialogContent(
                                                    title = getString(R.string.manage_setting_snapshots),
                                                    message = getString(R.string.settings_restore_success),
                                                    confirmText = getString(android.R.string.ok),
                                                    icon = Icons.Filled.CheckCircle,
                                                    onConfirm = { activity?.recreate() },
                                                    onDismiss = confirmDismiss,
                                                )
                                            }
                                        } else {
                                            Toast.makeText(safeCtx, R.string.settings_restore_error, Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        },
                        onDismiss = dismiss,
                    )
                }
            }
        }
    }

    private fun showStormLayoutDialog() {
        val options = arrayOf(
            getString(R.string.v793_general_export_layouts_opt),
            getString(R.string.v793_general_import_layouts_opt)
        )
        requireContext().let { dialogCtx -> AlertDialog.Builder(dialogCtx, R.style.WatermelonAlertDialog) }
            .setTitle(R.string.export_import_stormlayout)
            .setItems(options) { _, which ->
                if (which == 0) {
                    lifecycleScope.launch(Dispatchers.IO) {
                        val exported = settingsBackupManager.exportLayoutsToStormFolder()
                        withContext(Dispatchers.Main) {
                            if (!isAdded) return@withContext
                            val ctx = context ?: return@withContext
                            val msg = if (exported != null) {
                                getString(R.string.v793_general_layouts_saved_fmt, exported.name)
                            } else {
                                getString(R.string.settings_backup_error)
                            }
                            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                } else {
                    lifecycleScope.launch(Dispatchers.IO) {
                        val count = settingsBackupManager.importLayoutsFromStormFolder()
                        withContext(Dispatchers.Main) {
                            if (!isAdded) return@withContext
                            val ctx = context ?: return@withContext
                            if (count >= 0) {
                                val msg = getString(R.string.v793_general_layouts_imported_fmt, count)
                                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                                activity?.recreate()
                            } else {
                                Toast.makeText(ctx, R.string.settings_restore_error, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create()
            .showImmersive()
    }

    override fun onResume() {
        super.onResume()
        updateRewindSummary()
        updateFrameLimitSpeedPreferenceState()
        updateManagePauseMenuSummary()
    }

    private fun updateRewindSummary() {
        val pref = rewindPreference ?: return
        val sp = PreferenceManager.getDefaultSharedPreferences(requireContext())
        val isEnabled = sp.getBoolean("enable_rewind", false)
        val period = sp.getInt("rewind_period", 10)
        val window = sp.getInt("rewind_window", 6) * 10
        pref.setSummarySafe(if (isEnabled) {
            val periodStr = getString(R.string.seconds_short, period)
            val windowStr = getString(R.string.seconds_short, window)
            getString(R.string.v820_rewind_summary_enabled_fmt, periodStr, windowStr)
        } else {
            getString(R.string.v820_rewind_summary_disabled)
        })
    }

    override fun onDestroyView() {
        if (::frameLimitSpeedPreference.isInitialized) {
            frameLimitSpeedPreference.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(sharedPreferenceChangeListener)
        }
        super.onDestroyView()
    }

    override fun onDestroy() {
        if (::frameLimitSpeedPreference.isInitialized) {
            frameLimitSpeedPreference.sharedPreferences?.unregisterOnSharedPreferenceChangeListener(sharedPreferenceChangeListener)
        }
        super.onDestroy()
    }

    override fun getTitle() = getString(R.string.category_general)

    private val sharedPreferenceChangeListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (::frameLimitSpeedPreference.isInitialized && (key == "ra_hardcore_enabled" || key == frameLimitSpeedPreference.key)) {
            updateFrameLimitSpeedPreferenceState()
        }
    }

    private fun updateFrameLimitSpeedPreferenceState() {
        if (!::frameLimitSpeedPreference.isInitialized || !isAdded) return
        val ctx = context ?: return
        val preferences = PreferenceManager.getDefaultSharedPreferences(ctx)
        val hardcoreEnabled = preferences.getBoolean("ra_hardcore_enabled", false)
        frameLimitSpeedPreference.isVisible = !hardcoreEnabled
        if (!hardcoreEnabled && frameLimitSpeedPreference.summaryProvider == null) {
            frameLimitSpeedPreference.summaryProvider = Preference.SummaryProvider<ListPreference> { lp ->
                lp.entry ?: getString(R.string.not_set)
            }
        }
    }
    private fun exportSettingsToJson(uri: android.net.Uri) {
        val appContext = context?.applicationContext ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
                val all = prefs.all
                val sensitiveKeys = listOf("token", "ra_token", "password", "cookie", "secret", "auth", "_key", "api_key")

                val rootJson = org.json.JSONObject()
                rootJson.put("app", "STORM 3DS")
                val vName = (runCatching { appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName }.getOrNull() ?: "8.6.0").removePrefix("v").removePrefix("V")
                rootJson.put("version", vName)
                rootJson.put("timestamp", System.currentTimeMillis())

                val itemsJson = org.json.JSONObject()
                for ((key, value) in all) {
                    val lowerKey = key.lowercase()
                    if (sensitiveKeys.any { lowerKey.contains(it) }) continue
                    if (value == null) continue

                    val entryObj = org.json.JSONObject()
                    when (value) {
                        is Boolean -> {
                            entryObj.put("type", "Boolean")
                            entryObj.put("value", value)
                        }
                        is Int -> {
                            entryObj.put("type", "Int")
                            entryObj.put("value", value)
                        }
                        is Long -> {
                            entryObj.put("type", "Long")
                            entryObj.put("value", value)
                        }
                        is Float -> {
                            entryObj.put("type", "Float")
                            entryObj.put("value", value.toDouble())
                        }
                        is String -> {
                            entryObj.put("type", "String")
                            entryObj.put("value", value)
                        }
                        is Set<*> -> {
                            entryObj.put("type", "StringSet")
                            val array = org.json.JSONArray()
                            for (item in value) {
                                if (item is String) array.put(item)
                            }
                            entryObj.put("value", array)
                        }
                        else -> continue
                    }
                    itemsJson.put(key, entryObj)
                }
                rootJson.put("preferences", itemsJson)

                appContext.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(rootJson.toString(2).toByteArray(Charsets.UTF_8))
                } ?: throw java.io.IOException("Cannot open output stream")
                itemsJson.length()
            }

            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                val ctx = context ?: return@withContext
                result.onSuccess {
                    Toast.makeText(ctx, getString(R.string.v780_settings_export_success), Toast.LENGTH_SHORT).show()
                }.onFailure {
                    Toast.makeText(ctx, getString(R.string.v780_settings_export_error), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun importSettingsFromJson(uri: android.net.Uri) {
        val appContext = context?.applicationContext ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val jsonText = appContext.contentResolver.openInputStream(uri)?.use { ins ->
                    ins.bufferedReader(Charsets.UTF_8).readText()
                } ?: throw java.io.IOException("Cannot open input stream")

                val rootJson = org.json.JSONObject(jsonText)
                val prefsJson = if (rootJson.has("preferences")) rootJson.getJSONObject("preferences") else rootJson

                val prefs = PreferenceManager.getDefaultSharedPreferences(appContext)
                val existingValues = prefs.all.toMap()
                val editor = prefs.edit()
                var appliedCount = 0

                val sensitiveKeys = listOf("token", "ra_token", "password", "cookie", "secret", "auth", "_key", "api_key")

                val keys = prefsJson.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val lowerKey = key.lowercase()
                    if (sensitiveKeys.any { lowerKey.contains(it) }) continue
                    if (key == "app" || key == "version" || key == "timestamp") continue

                    val objOrVal = prefsJson.get(key)
                    if (objOrVal is org.json.JSONObject && objOrVal.has("type") && objOrVal.has("value")) {
                        val type = objOrVal.getString("type")
                        when (type) {
                            "Boolean" -> {
                                editor.putBoolean(key, objOrVal.getBoolean("value"))
                                appliedCount++
                            }
                            "Int" -> {
                                val rawInt = objOrVal.getInt("value")
                                if (com.storm3ds.emulator.impl.SettingsBackupManager.putTypedPreference(editor, key, rawInt, existingValues[key])) {
                                    appliedCount++
                                }
                            }
                            "Long" -> {
                                val rawLong = objOrVal.getLong("value")
                                if (com.storm3ds.emulator.impl.SettingsBackupManager.putTypedPreference(editor, key, rawLong, existingValues[key])) {
                                    appliedCount++
                                }
                            }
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
                                for (i in 0 until arr.length()) {
                                    set.add(arr.getString(i))
                                }
                                editor.putStringSet(key, set)
                                appliedCount++
                            }
                        }
                    } else {
                        if (com.storm3ds.emulator.impl.SettingsBackupManager.putTypedPreference(editor, key, objOrVal, existingValues[key])) {
                            appliedCount++
                        }
                    }
                }
                editor.apply()
                appliedCount
            }

            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                val ctx = context ?: return@withContext
                result.onSuccess { count ->
                    com.storm3ds.emulator.ui.theme.AppOrientationManager.applyAll(
                        com.storm3ds.emulator.ui.theme.AppOrientationManager.getOrientation(ctx)
                    )
                    AlertDialog.Builder(ctx, R.style.WatermelonAlertDialog)
                        .setTitle(R.string.v780_settings_maintenance_title)
                        .setMessage(getString(R.string.v780_settings_import_success, count))
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            activity?.recreate()
                        }
                        .create().showImmersive()
                }.onFailure {
                    Toast.makeText(ctx, getString(R.string.v780_settings_import_error), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun showResetDefaultsConfirmationDialog() {
        requireContext().let { dialogCtx -> AlertDialog.Builder(dialogCtx, R.style.WatermelonAlertDialog) }
            .setTitle(R.string.v780_settings_reset_confirm_title)
            .setMessage(R.string.v780_settings_reset_confirm_message)
            .setPositiveButton(R.string.v780_settings_reset_defaults_title) { _, _ ->
                resetMainSettingsToDefaults()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .create().showImmersive()
    }

    private fun resetMainSettingsToDefaults() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(requireContext())
        val preserved = mutableMapOf<String, Any?>()
        val all = prefs.all

        val preservePrefixes = listOf(
            "ra_",
            "rom_search_dirs",
            "save_state_location",
            "save_state_custom_dir",
            "3ds_",
            "pause_menu_",
            "firmware_pause_menu_",
        )

        for ((key, value) in all) {
            if (preservePrefixes.any { key.startsWith(it) || key == it }) {
                preserved[key] = value
            }
        }

        val editor = prefs.edit()
        editor.clear()

        for ((key, value) in preserved) {
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is String -> editor.putString(key, value)
                is Set<*> -> {
                    @Suppress("UNCHECKED_CAST")
                    editor.putStringSet(key, value as Set<String>)
                }
            }
        }
        editor.putBoolean("enable_storm_compiler", true)
        editor.apply()
        com.storm3ds.emulator.ui.theme.AppOrientationManager.applyAll(
            com.storm3ds.emulator.ui.theme.AppOrientationManager.getOrientation(requireContext())
        )

        Toast.makeText(requireContext(), getString(R.string.v780_settings_reset_defaults_title), Toast.LENGTH_SHORT).show()
        activity?.recreate()
    }

    private fun setMirrorEnabled(mirrorPreference: SwitchPreference) {
        updatingMirrorPreference = true
        mirrorPreference.isChecked = true
        preferenceManager.sharedPreferences?.edit()?.putBoolean("save_internal_config_as_file", true)?.apply()
        updatingMirrorPreference = false
    }

    private fun shareSystemLogFiles() {
        val ctx = context ?: return
        val appContext = ctx.applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            val shareData = runCatching {
                val candidateLogDirs = listOfNotNull(
                    java.io.File(android.os.Environment.getExternalStorageDirectory(), "STORM 3DS/logs"),
                    appContext.getExternalFilesDir(null)?.let { java.io.File(it, "logs") },
                    java.io.File(appContext.filesDir, "logs"),
                )
                fun findNonEmptyLogFile(name: String): java.io.File? {
                    return candidateLogDirs
                        .map { java.io.File(it, name) }
                        .firstOrNull { it.exists() && it.length() > 0L }
                }

                val freshInfoReport = runCatching {
                    com.storm3ds.emulator.impl.StormDeviceSystemInfoReporter.saveUnifiedReport(appContext)
                }.getOrNull()

                val infoFile = findNonEmptyLogFile(com.storm3ds.emulator.impl.StormDeviceSystemInfoReporter.INFO_FILE_NAME)
                val appLogFile = findNonEmptyLogFile("STORM_3DS.log")

                val exportDir = java.io.File(appContext.cacheDir, "shared_logs").apply { mkdirs() }
                val exportFile = java.io.File(exportDir, "STORM_3DS_DIAGNOSTIC_LOG.txt")
                exportFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.appendLine("===== STORM 3DS SYSTEM INFO (STORM_INFO.txt) =====")
                    when {
                        infoFile != null -> writer.appendLine(infoFile.readText(Charsets.UTF_8))
                        !freshInfoReport.isNullOrBlank() -> writer.appendLine(freshInfoReport)
                        else -> writer.appendLine("(No system info generated)")
                    }
                    if (appLogFile != null) {
                        writer.appendLine()
                        writer.appendLine("===== STORM 3DS APP LOG (STORM_3DS.log, last 256 KB) =====")
                        val maxTail = 256 * 1024L
                        java.io.RandomAccessFile(appLogFile, "r").use { raf ->
                            val len = raf.length()
                            if (len > maxTail) raf.seek(len - maxTail)
                            val bytes = ByteArray((len - raf.filePointer).toInt().coerceAtLeast(0))
                            raf.readFully(bytes)
                            writer.write(String(bytes, Charsets.UTF_8))
                        }
                    }
                }
                val uri = androidx.core.content.FileProvider.getUriForFile(
                    appContext,
                    "${appContext.packageName}.fileprovider",
                    exportFile
                )
                exportFile.name to uri
            }.getOrNull()

            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                if (shareData == null) {
                    Toast.makeText(requireContext(), R.string.system_share_log_error, Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                val (fileName, shareUri) = shareData
                val shareIntent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_SUBJECT, "STORM 3DS Log")
                    putExtra(android.content.Intent.EXTRA_STREAM, shareUri)
                    clipData = android.content.ClipData.newUri(appContext.contentResolver, fileName, shareUri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                runCatching {
                    startActivity(android.content.Intent.createChooser(shareIntent, getString(R.string.system_share_log_title)))
                }.onFailure {
                    Toast.makeText(requireContext(), R.string.system_share_log_error, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}