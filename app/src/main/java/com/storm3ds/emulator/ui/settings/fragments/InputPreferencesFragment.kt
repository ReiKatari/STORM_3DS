package com.storm3ds.emulator.ui.settings.fragments

import com.storm3ds.emulator.extensions.setSummarySafe

import android.content.Intent
import android.os.Bundle
import android.view.InputDevice
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SeekBarPreference
import androidx.preference.SwitchPreference
import dagger.hilt.android.AndroidEntryPoint
import com.storm3ds.emulator.R
import com.storm3ds.emulator.common.vibration.TouchVibrator
import com.storm3ds.emulator.ui.inputsetup.InputSetupActivity
import com.storm3ds.emulator.ui.layouts.LayoutListActivity
import com.storm3ds.emulator.ui.settings.PreferenceFragmentTitleProvider
import com.storm3ds.emulator.ui.settings.SettingsActivity
import com.storm3ds.emulator.ui.settings.preferences.InGameLockedPreference
import com.storm3ds.emulator.ui.settings.preferences.SoftwareInputBehaviourPreference
import javax.inject.Inject

@AndroidEntryPoint
class InputPreferencesFragment : BasePreferenceFragment(), PreferenceFragmentTitleProvider {

    @Inject lateinit var vibrator: TouchVibrator

    private lateinit var softInputBehaviourPreference: androidx.preference.ListPreference

    override fun getTitle() = getString(R.string.input)

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.pref_input, rootKey)
        softInputBehaviourPreference = findPreference("soft_input_behaviour")!!
        val touchVibratePreference = findPreference<SwitchPreference>("input_touch_haptic_feedback_enabled")!!
        val vibrationStrengthPreference = findPreference<SeekBarPreference>("input_touch_haptic_feedback_strength")!!
        val keyMappingPreference = findPreference<InGameLockedPreference>("input_key_mapping")!!
        val layoutsPreference = findPreference<InGameLockedPreference>("input_layouts")!!
        keyMappingPreference.isInGameLocked = requireActivity().intent.getBooleanExtra(SettingsActivity.KEY_LOCK_INPUT_MAPPING, false)
        keyMappingPreference.inGameLockedMessageRes = R.string.cannot_change_use_rom_settings
        layoutsPreference.isInGameLocked = requireActivity().intent.getBooleanExtra(SettingsActivity.KEY_LOCK_INPUT_LAYOUT, false)
        layoutsPreference.inGameLockedMessageRes = R.string.cannot_change_use_rom_settings

        val opacityPreference = findPreference<SeekBarPreference>("input_opacity")
        opacityPreference?.let { opPref ->
            opPref.setSummarySafe("${opPref.value}%")
            opPref.setOnPreferenceChangeListener { _, newValue ->
                val v = newValue as? Int ?: opPref.value
                opPref.setSummarySafe("$v%")
                true
            }
        }

        findPreference<androidx.preference.ListPreference>("pref_touch_dpad_mode")?.let { modePref ->
            val sp = preferenceManager.sharedPreferences
            val initialMode = sp?.getString("pref_touch_dpad_mode", null)
                ?: if (sp?.getBoolean("pref_touch_dpad_stick_mode", false) == true) "1" else "0"
            if (modePref.value != initialMode) {
                modePref.value = initialMode
            }
            modePref.setOnPreferenceChangeListener { _, newValue ->
                val modeInt = (newValue as? String)?.toIntOrNull()?.coerceIn(0, 2) ?: 0
                sp?.edit()
                    ?.putBoolean("pref_touch_dpad_stick_mode", modeInt != 0)
                    ?.apply()
                true
            }
        }

        val supportsVibe = vibrator.supportsVibration()
        if (!supportsVibe) {
            touchVibratePreference.isVisible = false
            vibrationStrengthPreference.isVisible = false
        } else {
            vibrationStrengthPreference.isVisible = touchVibratePreference.isChecked
            vibrationStrengthPreference.setSummarySafe("${vibrationStrengthPreference.value}%")
            touchVibratePreference.setOnPreferenceChangeListener { _, newValue ->
                vibrationStrengthPreference.isVisible = (newValue as? Boolean) == true
                true
            }
        }

        vibrationStrengthPreference.setOnPreferenceChangeListener { _, newValue ->
            val strength = newValue as Int
            vibrationStrengthPreference.setSummarySafe("$strength%")
            vibrator.performTouchHapticFeedback(strength)
            true
        }
        keyMappingPreference.setOnPreferenceClickListener {
            val intent = InputSetupActivity.getGlobalIntent(requireContext())
            startActivity(intent)
            true
        }
        layoutsPreference.setOnPreferenceClickListener {
            val intent = Intent(requireContext(), LayoutListActivity::class.java)
            startActivity(intent)
            true
        }

        findPreference<androidx.preference.ListPreference>("pref_motion_gyro_mode")?.apply {
            title = getString(R.string.v870_input_gyro_mode_title)
            entries = arrayOf(
                getString(R.string.v870_input_gyro_stylus),
                getString(R.string.v870_input_gyro_dpad),
                getString(R.string.v870_input_gyro_paddle),
            )
            entryValues = arrayOf("touch_aim", "dpad_steer", "slot2_analog")
            if (value == null) {
                value = "touch_aim"
            }
        }

        findPreference<Preference>("input_gamepad_tester")?.setOnPreferenceClickListener {
            val deadzone = preferenceManager.sharedPreferences?.getInt("input_gamepad_analog_deadzone", 15)?.coerceIn(5, 40) ?: 15
            com.storm3ds.emulator.ui.settings.dialogs.showGamepadTesterDialog(requireContext(), deadzone)
            true
        }

        findPreference<SeekBarPreference>("input_gamepad_analog_deadzone")?.let { dzPref ->
            dzPref.setSummarySafe(getString(R.string.input_gamepad_analog_deadzone_summary, dzPref.value.coerceIn(5, 40)))
            dzPref.setOnPreferenceChangeListener { pref, newValue ->
                val pct = (newValue as? Int)?.coerceIn(5, 40) ?: 15
                pref.setSummarySafe(getString(R.string.input_gamepad_analog_deadzone_summary, pct))
                true
            }
        }

        findPreference<SwitchPreference>("input_gyro_aiming_enabled")?.setOnPreferenceChangeListener { _, newValue ->
            val enabled = newValue as? Boolean ?: false
            preferenceManager.sharedPreferences?.edit()?.remove("pref_motion_gyro_enabled")?.apply()
            listOf(
                "pref_motion_gyro_mode",
                "input_gyro_activation_mode",
                "input_gyro_sensitivity_x",
                "input_gyro_sensitivity_y",
                "input_gyro_invert_x",
                "input_gyro_invert_y",
                "input_gyro_deadzone_x",
                "input_gyro_deadzone_y",
            ).forEach { key ->
                findPreference<Preference>(key)?.isVisible = enabled
            }
            true
        }
        hideDependentsWhenInactive(
            "input_gyro_aiming_enabled",
            "pref_motion_gyro_mode",
            "input_gyro_activation_mode",
            "input_gyro_sensitivity_x",
            "input_gyro_sensitivity_y",
            "input_gyro_invert_x",
            "input_gyro_invert_y",
            "input_gyro_deadzone_x",
            "input_gyro_deadzone_y",
        )

        updateKeyMappingSummary()
    }

    override fun onDisplayPreferenceDialog(preference: Preference) {
        if (preference.key == "button_color_theme" && preference is androidx.preference.ListPreference) {
            val ctx = context ?: return
            com.storm3ds.emulator.ui.settings.dialogs.showButtonColorThemePickerDialog(
                context = ctx,
                selectedValue = preference.value,
            ) { selectedKey ->
                if (preference.callChangeListener(selectedKey)) {
                    preference.value = selectedKey
                }
            }
            return
        }
        super.onDisplayPreferenceDialog(preference)
    }

    override fun onResume() {
        super.onResume()
        if (::softInputBehaviourPreference.isInitialized) {
            softInputBehaviourPreference.value = softInputBehaviourPreference.sharedPreferences?.getString(softInputBehaviourPreference.key, "hide_system_buttons_when_controller_connected")
        }
        updateKeyMappingSummary()
    }

    private fun updateKeyMappingSummary() {
        val keyMappingPreference = findPreference<Preference>("input_key_mapping") ?: return
        val deviceIds = InputDevice.getDeviceIds()
        val controllerNames = mutableListOf<String>()
        for (id in deviceIds) {
            val dev = InputDevice.getDevice(id) ?: continue
            if (dev.isVirtual) continue
            val sources = dev.sources
            val isGamepad = (sources and InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
            val isJoystick = (sources and InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            if (isGamepad || isJoystick) {
                val name = dev.name.takeIf { !it.isNullOrBlank() } ?: "Gamepad $id"
                if (!controllerNames.contains(name)) {
                    controllerNames.add(name)
                }
            }
        }
        val defaultSummary = getString(R.string.key_mapping_summary)
        if (controllerNames.isNotEmpty()) {
            keyMappingPreference.setSummarySafe("$defaultSummary\n🎮 ${getString(R.string.v780_connected_controllers_format, controllerNames.joinToString(", "))}")
        } else {
            keyMappingPreference.setSummarySafe(defaultSummary)
        }
    }
}
