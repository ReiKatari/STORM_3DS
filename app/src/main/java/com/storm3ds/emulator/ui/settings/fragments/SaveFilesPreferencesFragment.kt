package com.storm3ds.emulator.ui.settings.fragments

import com.storm3ds.emulator.extensions.showImmersive

import com.storm3ds.emulator.extensions.setSummarySafe

import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.lifecycleScope
import androidx.preference.PreferenceManager
import androidx.preference.SwitchPreference
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.storm3ds.emulator.R
import com.storm3ds.emulator.common.DirectoryAccessValidator
import com.storm3ds.emulator.common.UriPermissionManager
import com.storm3ds.emulator.impl.SettingsBackupManager
import com.storm3ds.emulator.extensions.addOnPreferenceChangeListener
import com.storm3ds.emulator.ui.settings.PreferenceFragmentHelper
import com.storm3ds.emulator.ui.settings.PreferenceFragmentTitleProvider
import com.storm3ds.emulator.ui.settings.preferences.StoragePickerPreference
import javax.inject.Inject

@AndroidEntryPoint
class SaveFilesPreferencesFragment : BasePreferenceFragment(), PreferenceFragmentTitleProvider {

    private val helper by lazy { PreferenceFragmentHelper(this, uriPermissionManager, directoryAccessValidator) }
    @Inject lateinit var uriPermissionManager: UriPermissionManager
    @Inject lateinit var directoryAccessValidator: DirectoryAccessValidator
    @Inject lateinit var settingsBackupManager: SettingsBackupManager

    private var useRomDirPref: SwitchPreference? = null
    private var sramDirPref: StoragePickerPreference? = null
    private var autoLoadStatePref: SwitchPreference? = null

    override fun getTitle() = getString(R.string.category_save_files)

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.pref_save_files, rootKey)
        useRomDirPref = findPreference("use_rom_dir")
        sramDirPref = findPreference("sram_dir")
        autoLoadStatePref = findPreference("auto_load_state_on_launch")

        sramDirPref?.let { pref ->
            helper.bindPreferenceSummaryToValue(pref)
            helper.setupStoragePickerPreference(pref) { uri, persistDirectory ->
                handleSettingsMirror(uri, persistDirectory)
            }
        }
        syncSramDirVisibility(useRomDirPref?.isChecked ?: false)
        useRomDirPref?.addOnPreferenceChangeListener { _, newValue ->
            if (newValue is Boolean) {
                syncSramDirVisibility(newValue)
            }
            true
        }

        val customDirPref = findPreference<StoragePickerPreference>("save_state_custom_dir")
        if (customDirPref != null) {
            helper.bindPreferenceSummaryToValue(customDirPref)
            helper.setupStoragePickerPreference(customDirPref) { _, persistDirectory ->
                persistDirectory()
            }
        }

        findPreference<androidx.preference.ListPreference>("save_state_location")?.let { pref ->
            helper.bindPreferenceSummaryToValue(pref)
            customDirPref?.isVisible = (pref.value == "custom_dir")
            pref.addOnPreferenceChangeListener { _, newValue ->
                customDirPref?.isVisible = (newValue == "custom_dir")
                true
            }
        }

        findPreference<androidx.preference.ListPreference>("periodic_auto_save_interval_minutes")?.let { pref ->
            helper.bindPreferenceSummaryToValue(pref)
        }

        findPreference<androidx.preference.Preference>("3ds_sdmc_saves_info")?.summary =
            getString(
                R.string.pref_3ds_sdmc_saves_summary_path,
                "${com.storm3ds.emulator.nativebridge.NativeBridgeHost.resolveUserDirectoryPath()}/saves",
            )
        findPreference<androidx.preference.Preference>("3ds_quicksaves_info")?.summary =
            getString(
                R.string.pref_3ds_quicksaves_summary_path,
                "${com.storm3ds.emulator.nativebridge.NativeBridgeHost.resolveUserDirectoryPath()}/quicksaves",
            )

        updateAutoLoadStateSummary()
    }

    override fun onResume() {
        super.onResume()
        syncSramDirVisibility(useRomDirPref?.isChecked ?: false)
        findPreference<androidx.preference.Preference>("3ds_sdmc_saves_info")?.summary =
            getString(
                R.string.pref_3ds_sdmc_saves_summary_path,
                "${com.storm3ds.emulator.nativebridge.NativeBridgeHost.resolveUserDirectoryPath()}/saves",
            )
        findPreference<androidx.preference.Preference>("3ds_quicksaves_info")?.summary =
            getString(
                R.string.pref_3ds_quicksaves_summary_path,
                "${com.storm3ds.emulator.nativebridge.NativeBridgeHost.resolveUserDirectoryPath()}/quicksaves",
            )

        updateAutoLoadStateSummary()
    }

    private fun syncSramDirVisibility(useRomDir: Boolean) {
        sramDirPref?.isVisible = !useRomDir
    }

    private fun updateAutoLoadStateSummary() {
        val pref = autoLoadStatePref ?: return
        val ctx = context ?: return
        val baseSummary = getString(R.string.auto_load_state_on_launch_summary)
        val hardcoreEnabled = PreferenceManager.getDefaultSharedPreferences(ctx)
            .getBoolean("ra_hardcore_enabled", false)
        pref.setSummarySafe(if (hardcoreEnabled) {
            "$baseSummary\n${getString(R.string.v820_auto_load_ra_hardcore_notice)}"
        } else {
            baseSummary
        })
    }

    private fun handleSettingsMirror(uri: Uri, persistDirectory: () -> Unit) {
        if (!settingsBackupManager.isMirrorEnabled()) {
            persistDirectory()
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val hasMirror = withContext(Dispatchers.IO) {
                settingsBackupManager.hasMirrorAt(uri)
            }
            if (!hasMirror) {
                persistDirectory()
                settingsBackupManager.requestMirrorWrite()
                return@launch
            }

            if (!isAdded) return@launch
            requireContext().let { dialogCtx -> AlertDialog.Builder(dialogCtx, R.style.WatermelonAlertDialog) }
                .setTitle(R.string.settings_mirror_detected_title)
                .setMessage(R.string.settings_mirror_detected_message)
                .setPositiveButton(R.string.settings_mirror_restore) { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            settingsBackupManager.restoreMirrorFrom(uri)
                        }
                        persistDirectory()
                        settingsBackupManager.requestMirrorWrite()
                    }
                }
                .setNegativeButton(R.string.settings_mirror_ignore) { _, _ ->
                    viewLifecycleOwner.lifecycleScope.launch {
                        persistDirectory()
                        withContext(Dispatchers.IO) {
                            settingsBackupManager.overwriteMirrorAt(uri)
                        }
                        settingsBackupManager.requestMirrorWrite()
                    }
                }
                .create().showImmersive()
        }
    }
}
