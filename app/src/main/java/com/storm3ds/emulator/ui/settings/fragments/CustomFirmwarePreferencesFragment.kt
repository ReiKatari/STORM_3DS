package com.storm3ds.emulator.ui.settings.fragments

import android.os.Bundle
import androidx.preference.Preference
import com.storm3ds.emulator.R
import com.storm3ds.emulator.ui.settings.PreferenceFragmentTitleProvider
import com.storm3ds.emulator.ui.settings.showSystem3dsSetupDialog
import com.storm3ds.emulator.ui.settings.showThreeDsSystemFilesCheckDialog
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class CustomFirmwarePreferencesFragment : BasePreferenceFragment(), PreferenceFragmentTitleProvider {

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.pref_custom_firmware, rootKey)

        findPreference<Preference>("system_3ds_setup")?.setOnPreferenceClickListener {
            showSystem3dsSetupDialog(requireActivity())
            true
        }

        findPreference<Preference>("3ds_system_files_check")?.setOnPreferenceClickListener {
            showThreeDsSystemFilesCheckDialog(requireActivity())
            true
        }
    }

    override fun getTitle() = getString(R.string.pref_3ds_setup_title)
}
