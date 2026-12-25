package com.storm3ds.emulator.ui.emulator.ui

import android.content.SharedPreferences

/**
 * Canonical virtual D-Pad mode enum unified with STORM NES.
 * Persisted via existing key "pref_touch_dpad_mode" ("0"=CROSS, "1"=STICK, "2"=FLOATING)
 * with fallback to legacy boolean "pref_touch_dpad_stick_mode".
 */
enum class DpadStyle(val prefValue: String) {
    CROSS("0"),
    STICK("1"),
    FLOATING("2");

    companion object {
        const val PREF_KEY = "pref_touch_dpad_mode"
        const val LEGACY_STICK_KEY = "pref_touch_dpad_stick_mode"

        fun fromRaw(raw: String?, legacyStick: Boolean = false): DpadStyle = when (raw?.trim()) {
            "1", "stick" -> STICK
            "2", "floating" -> FLOATING
            "0", "cross" -> CROSS
            else -> if (legacyStick) STICK else CROSS
        }

        fun fromPreferences(prefs: SharedPreferences): DpadStyle = fromRaw(
            raw = prefs.getString(PREF_KEY, null),
            legacyStick = prefs.getBoolean(LEGACY_STICK_KEY, false),
        )
    }
}
