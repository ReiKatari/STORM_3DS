package com.storm3ds.emulator.ui.settings.fragments

import com.storm3ds.emulator.extensions.setSummarySafe

import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.lifecycle.lifecycleScope
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreference
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.storm3ds.emulator.R
import com.storm3ds.emulator.common.DirectoryAccessValidator
import com.storm3ds.emulator.common.UriPermissionManager
import com.storm3ds.emulator.domain.model.camera.DSiCameraSourceType
import com.storm3ds.emulator.ui.settings.PreferenceFragmentHelper
import com.storm3ds.emulator.ui.settings.PreferenceFragmentTitleProvider
import com.storm3ds.emulator.ui.settings.dialogs.SettingsChoiceDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.SettingsConfirmDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.showSettingsComposeDialog
import com.storm3ds.emulator.ui.settings.preferences.StoragePickerPreference
import com.storm3ds.emulator.ui.settings.showThreeDsSystemFilesCheckDialog
import com.storm3ds.emulator.utils.enumValueOfIgnoreCase
import javax.inject.Inject

@AndroidEntryPoint
class SystemPreferencesFragment : BasePreferenceFragment(), PreferenceFragmentTitleProvider {

    @Inject lateinit var uriPermissionManager: UriPermissionManager
    @Inject lateinit var directoryAccessValidator: DirectoryAccessValidator
    private val helper by lazy { PreferenceFragmentHelper(this, uriPermissionManager, directoryAccessValidator) }

    override fun getTitle() = getString(R.string.category_system)

    override fun resolveListPreferenceDescriptions(preference: ListPreference): List<CharSequence>? {
        val resId = when (preference.key) {
            "3ds_jit_mode" -> R.array.jit_perf_mode_descriptions
            "3ds_optimization_profile" -> R.array.opt_profile_descriptions
            "3ds_console_model" -> R.array.console_model_descriptions
            "3ds_cpu_clock_percentage" -> R.array.cpu_clock_percentage_descriptions
            else -> return null
        }
        return runCatching { resources.getStringArray(resId).toList() }.getOrNull()
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceManager.sharedPreferences?.let {
            com.storm3ds.emulator.common.device.StormCompilerProfile.migratePreferenceIfNeeded(it)
        }
        setPreferencesFromResource(R.xml.pref_system, rootKey)
        val jitPreference = findPreference<SwitchPreference>("enable_jit")
        val stormCompilerPreference = findPreference<SwitchPreference>("enable_storm_compiler")
        val sharedPrefs = preferenceManager.sharedPreferences

        val consoleModelPref = findPreference<ListPreference>("3ds_console_model")
        consoleModelPref?.let { bindDescribedListPreferenceSummary(it, R.array.console_model_descriptions) }
        consoleModelPref?.setOnPreferenceChangeListener { _, newValue ->
            val model = (newValue as? String)?.toIntOrNull()?.coerceIn(-1, 5) ?: -1
            if (model in 0..5) {
                sharedPrefs?.edit()?.putBoolean("3ds_is_new_3ds", model in setOf(2, 4, 5))?.apply()
            }
            if (com.storm3ds.emulator.nativebridge.NativeLibrary.isRunning()) {
                runCatching {
                    com.storm3ds.emulator.nativebridge.NativeLibrary.setConsoleModel(model)
                }
            }
            true
        }
        findPreference<ListPreference>("3ds_cpu_clock_percentage")?.let {
            bindDescribedListPreferenceSummary(it, R.array.cpu_clock_percentage_descriptions)
        }

        jitPreference?.isVisible = false
        val jitModePref = findPreference<ListPreference>("3ds_jit_mode")
        jitModePref?.let { bindDescribedListPreferenceSummary(it, R.array.jit_perf_mode_descriptions) }
        findPreference<ListPreference>("3ds_optimization_profile")?.let {
            bindDescribedListPreferenceSummary(it, R.array.opt_profile_descriptions)
        }
        if (Build.SUPPORTED_64_BIT_ABIS.isEmpty()) {
            jitPreference?.isChecked = false
            stormCompilerPreference?.isChecked = false
            stormCompilerPreference?.isVisible = false
            jitModePref?.isVisible = false
            sharedPrefs?.edit()?.putBoolean("enable_jit", false)?.apply()
        } else {
            val legacyJitEnabled = jitPreference?.isChecked == true || sharedPrefs?.getBoolean("enable_jit", false) == true
            if (legacyJitEnabled && stormCompilerPreference?.isChecked == false) {
                stormCompilerPreference.isChecked = true
                sharedPrefs?.edit()?.putBoolean("enable_storm_compiler", true)?.apply()
            }
            if (legacyJitEnabled) {
                jitPreference?.isChecked = false
                sharedPrefs?.edit()?.putBoolean("enable_jit", false)?.apply()
            }
            jitModePref?.isEnabled = stormCompilerPreference?.isChecked != false
            stormCompilerPreference?.setOnPreferenceChangeListener { _, newValue ->
                val enabled = newValue as? Boolean ?: true
                jitModePref?.isEnabled = enabled
                if (!enabled) {
                    jitPreference?.isChecked = false
                    sharedPrefs?.edit()?.putBoolean("enable_jit", false)?.apply()
                }
                true
            }
        }

        val dsiCameraSourcePreference = findPreference<ListPreference>("dsi_camera_source")
        val dsiCameraImagePreference = findPreference<StoragePickerPreference>("dsi_camera_static_image")
        dsiCameraSourcePreference?.let { sourcePref ->
            helper.bindPreferenceSummaryToValue(sourcePref)
            sourcePref.setOnPreferenceChangeListener { _, newValue ->
                dsiCameraImagePreference?.let { updateDsiCameraImagePreference(it, newValue as String) }
                true
            }
        }
        dsiCameraImagePreference?.let { helper.setupStoragePickerPreference(it) }
        if (dsiCameraImagePreference != null && dsiCameraSourcePreference != null) {
            updateDsiCameraImagePreference(dsiCameraImagePreference, dsiCameraSourcePreference.value)
        }

        findPreference<Preference>("system_3ds_setup")?.setOnPreferenceClickListener {
            com.storm3ds.emulator.ui.settings.showSystem3dsSetupDialog(requireActivity())
            true
        }

        findPreference<Preference>("3ds_system_files_check")?.setOnPreferenceClickListener {
            showThreeDsSystemFilesDialog()
            true
        }

        findPreference<Preference>("3ds_installed_titles_manager")?.setOnPreferenceClickListener {
            showInstalledTitlesManagerDialog()
            true
        }
    }

    private fun updateDsiCameraImagePreference(preference: StoragePickerPreference, dsiCameraSourceValue: String) {
        val newSource = runCatching { enumValueOfIgnoreCase<DSiCameraSourceType>(dsiCameraSourceValue) }
            .getOrDefault(DSiCameraSourceType.PHYSICAL_CAMERAS)
        preference.isVisible = newSource == DSiCameraSourceType.STATIC_IMAGE
    }

    private fun showThreeDsSystemFilesDialog() {
        val act = activity ?: return
        showThreeDsSystemFilesCheckDialog(act)
    }

    private data class InstalledTitleEntry(
        val title: String,
        val titleId: Long,
        val titleIdHex: String,
        val mediaType: com.storm3ds.emulator.nativebridge.model.GameMediaType,
    )

    private fun showInstalledTitlesManagerDialog() {
        val ctx = context ?: return
        lifecycleScope.launch(Dispatchers.IO) {
            val entries = runCatching {
                com.storm3ds.emulator.NativeCoreLoader.load()
                com.storm3ds.emulator.nativebridge.NativeLibrary.setUserDirectory(
                    com.storm3ds.emulator.nativebridge.NativeBridgeHost.resolveUserDirectoryPath(),
                )
                com.storm3ds.emulator.nativebridge.NativeLibrary.getInstalledGamePaths().mapNotNull { ig ->
                    val tid = runCatching {
                        com.storm3ds.emulator.nativebridge.NativeLibrary.getTitleId(ig.path)
                    }.getOrDefault(0L)
                    if (tid == 0L) return@mapNotNull null
                    val tidHex = String.format(java.util.Locale.ROOT, "%016X", tid)
                    val title = runCatching {
                        com.storm3ds.emulator.nativebridge.model.GameInfo(ig.path).getTitle()
                    }.getOrNull()?.takeIf { it.isNotBlank() } ?: tidHex
                    InstalledTitleEntry(title, tid, tidHex, ig.mediaType)
                }.sortedBy { it.title.lowercase() }
            }.getOrDefault(emptyList())

            withContext(Dispatchers.Main) {
                if (!isAdded) return@withContext
                if (entries.isEmpty()) {
                    showSettingsComposeDialog(ctx) { dismiss ->
                        SettingsConfirmDialogContent(
                            title = getString(R.string.pref_3ds_installed_titles_title),
                            message = getString(R.string.pref_3ds_installed_titles_empty),
                            confirmText = getString(R.string.ok),
                            icon = Icons.Filled.Apps,
                            onConfirm = {},
                            onDismiss = dismiss,
                        )
                    }
                    return@withContext
                }
                val labels = entries.map { "${it.title} (${it.titleIdHex} • ${it.mediaType.name})" }
                val values = entries.indices.map { it.toString() }
                showSettingsComposeDialog(ctx) { dismiss ->
                    SettingsChoiceDialogContent(
                        title = getString(R.string.pref_3ds_installed_titles_title),
                        subtitle = getString(R.string.pref_3ds_installed_titles_summary),
                        icon = Icons.Filled.Apps,
                        options = labels,
                        values = values,
                        selectedValue = null,
                        onSelect = { selected ->
                            val picked = selected.toIntOrNull()?.let { entries.getOrNull(it) } ?: return@SettingsChoiceDialogContent
                            showSettingsComposeDialog(ctx) { confirmDismiss ->
                                SettingsConfirmDialogContent(
                                    title = getString(R.string.pref_3ds_uninstall_title_confirm_title),
                                    message = getString(R.string.pref_3ds_uninstall_title_confirm_msg, picked.title, picked.titleIdHex),
                                    confirmText = getString(R.string.pref_3ds_uninstall_title_action),
                                    cancelText = getString(R.string.cancel),
                                    icon = Icons.Filled.Apps,
                                    isDestructive = true,
                                    onConfirm = {
                                        lifecycleScope.launch(Dispatchers.IO) {
                                            val ok = runCatching {
                                                com.storm3ds.emulator.nativebridge.NativeLibrary.uninstallTitle(picked.titleId, picked.mediaType)
                                            }.getOrDefault(false)
                                            withContext(Dispatchers.Main) {
                                                if (!isAdded) return@withContext
                                                Toast.makeText(
                                                    ctx,
                                                    if (ok) R.string.pref_3ds_uninstall_title_success else R.string.pref_3ds_uninstall_title_failed,
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                                if (ok) showInstalledTitlesManagerDialog()
                                            }
                                        }
                                    },
                                    onDismiss = confirmDismiss,
                                )
                            }
                        },
                        onDismiss = dismiss,
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateThreeDsSystemSummary()
    }

    private fun updateThreeDsSystemSummary() {
        val statusText = runCatching {
            val userDir = com.storm3ds.emulator.nativebridge.NativeBridgeHost.resolveUserDirectoryPath()
            val sysDir = java.io.File(userDir, "sysdata")
            val boot9 = java.io.File(sysDir, "boot9.bin").let { it.exists() && it.length() > 0 }
            val keys = java.io.File(sysDir, "aes_keys.txt").let { it.exists() && it.length() > 0 } ||
                java.io.File(sysDir, "keys.txt").let { it.exists() && it.length() > 0 }
            val ok = getString(R.string.setup_3ds_key_ok)
            val miss = getString(R.string.setup_3ds_key_missing)
            "boot9: ${if (boot9) ok else miss} • aes_keys: ${if (keys) ok else miss}"
        }.getOrNull() ?: return
        findPreference<Preference>("3ds_system_files_check")?.setSummarySafe(statusText)
    }
}
