package com.storm3ds.emulator.ui.settings.fragments

import com.storm3ds.emulator.extensions.setSummarySafe

import android.os.Bundle
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import androidx.preference.EditTextPreference
import androidx.preference.Preference
import androidx.preference.SeekBarPreference
import com.storm3ds.emulator.NativeCoreLoader
import com.storm3ds.emulator.R
import com.storm3ds.emulator.nativebridge.NativeBridgeHost
import com.storm3ds.emulator.nativebridge.NativeLibrary
import com.storm3ds.emulator.nativebridge.utils.SystemSaveGame
import com.storm3ds.emulator.ui.settings.PreferenceFragmentTitleProvider
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@AndroidEntryPoint
class FirmwarePreferencesFragment : BasePreferenceFragment(), PreferenceFragmentTitleProvider {

    @Volatile
    private var nativeProfileReady = false

    private data class ProfileSnapshot(
        val username: String,
        val birthday: String,
        val playCoins: Int,
        val macAddress: String,
        val consoleIdHex: String,
    )

    private suspend fun ensureNativeProfileLoaded(): Boolean = withContext(Dispatchers.IO) {
        if (nativeProfileReady) return@withContext true
        val ok = runCatching {
            NativeCoreLoader.load()
            NativeLibrary.setUserDirectory(NativeBridgeHost.resolveUserDirectoryPath())
            SystemSaveGame.load()
            true
        }.getOrDefault(false)
        nativeProfileReady = ok
        ok
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        setPreferencesFromResource(R.xml.pref_internal_firmware_settings, rootKey)

        val sharedPrefs = preferenceManager.sharedPreferences
        val nicknamePref = findPreference<EditTextPreference>("firmware_settings_nickname")?.apply {
            summaryProvider = null
        }
        val birthdayPref = findPreference<Preference>("firmware_settings_birthday")
        val coinsPref = findPreference<SeekBarPreference>("3ds_play_coins")
        val macPref = findPreference<Preference>("internal_mac_address")
        val regenMacPref = findPreference<Preference>("internal_randomize_mac")
        val regenIdPref = findPreference<Preference>("3ds_regenerate_console_id")

        // Immediate UI hydration from SharedPreferences so opening NEVER blocks or crashes
        val fallbackName = SystemSaveGame.sanitizeUsername(
            sharedPrefs?.getString("firmware_settings_nickname", null),
        )
        nicknamePref?.text = fallbackName
        nicknamePref?.setSummarySafe(fallbackName)
        birthdayPref?.setSummarySafe(sharedPrefs?.getString("firmware_settings_birthday", "01/01") ?: "01/01")
        val fallbackCoins = runCatching { sharedPrefs?.getInt("3ds_play_coins", 300) ?: 300 }
            .getOrDefault(300)
            .coerceIn(0, 300)
        coinsPref?.value = fallbackCoins
        coinsPref?.setSummarySafe("$fallbackCoins / 300")
        macPref?.setSummarySafe(sharedPrefs?.getString("internal_mac_address", null)?.ifBlank { null })
            ?: getString(R.string.not_set)

        // Asynchronous NAND profile synchronization off the main thread
        lifecycleScope.launch {
            val loaded = ensureNativeProfileLoaded()
            if (!loaded || !isAdded) return@launch
            val snapshot = withContext(Dispatchers.IO) {
                runCatching {
                    val prefName = sharedPrefs?.getString("firmware_settings_nickname", null)
                    val nandName = SystemSaveGame.getUsername()
                    val effectiveName = SystemSaveGame.resolveEffectiveUsername(prefName, nandName)
                    if (effectiveName != nandName) {
                        SystemSaveGame.setUsername(effectiveName)
                        SystemSaveGame.save()
                    }
                    if (SystemSaveGame.isLegacyDefaultUsername(prefName) || prefName != effectiveName) {
                        sharedPrefs?.edit()?.putString("firmware_settings_nickname", effectiveName)?.apply()
                    }

                    val bday = SystemSaveGame.getBirthday()
                    val bdayStr = if (bday.size >= 2 && bday[0] > 0 && bday[1] > 0) {
                        String.format(
                            Locale.ROOT,
                            "%02d/%02d",
                            bday[1].toInt().coerceIn(1, 31),
                            bday[0].toInt().coerceIn(1, 12),
                        ).also {
                            sharedPrefs?.edit()?.putString("firmware_settings_birthday", it)?.apply()
                        }
                    } else {
                        sharedPrefs?.getString("firmware_settings_birthday", "01/01") ?: "01/01"
                    }

                    val curCoins = SystemSaveGame.getPlayCoins().coerceIn(0, 300)
                    sharedPrefs?.edit()?.putInt("3ds_play_coins", curCoins)?.apply()

                    val mac = SystemSaveGame.getMac().orEmpty()
                    if (mac.isNotBlank()) {
                        sharedPrefs?.edit()?.putString("internal_mac_address", mac)?.apply()
                    }

                    val consoleId = SystemSaveGame.getConsoleId()
                    val consoleIdHex = if (consoleId != 0L) {
                        String.format(Locale.ROOT, "0x%016X", consoleId)
                    } else {
                        ""
                    }

                    ProfileSnapshot(
                        username = effectiveName,
                        birthday = bdayStr,
                        playCoins = curCoins,
                        macAddress = mac,
                        consoleIdHex = consoleIdHex,
                    )
                }.getOrNull()
            } ?: return@launch

            if (!isAdded) return@launch
            nicknamePref?.text = snapshot.username
            nicknamePref?.setSummarySafe(snapshot.username)
            birthdayPref?.setSummarySafe(snapshot.birthday)
            coinsPref?.value = snapshot.playCoins
            coinsPref?.setSummarySafe("${snapshot.playCoins} / 300")
            macPref?.setSummarySafe(snapshot.macAddress.ifBlank { getString(R.string.not_set) })
            if (snapshot.consoleIdHex.isNotBlank()) {
                regenIdPref?.setSummarySafe("${getString(R.string.pref_3ds_regenerate_console_id_summary)} (${snapshot.consoleIdHex})")
            }
        }

        nicknamePref?.setOnBindEditTextListener { editText ->
            editText.filters = arrayOf(android.text.InputFilter.LengthFilter(SystemSaveGame.MAX_USERNAME_UTF16_LEN))
        }

        nicknamePref?.setOnPreferenceChangeListener { _, newValue ->
            val raw = (newValue as? String).orEmpty().trim()
            if (raw.isEmpty()) return@setOnPreferenceChangeListener false
            val sanitized = SystemSaveGame.sanitizeUsername(raw)
            nicknamePref.text = sanitized
            nicknamePref.setSummarySafe(sanitized)
            sharedPrefs?.edit()?.putString("firmware_settings_nickname", sanitized)?.apply()
            lifecycleScope.launch {
                if (ensureNativeProfileLoaded()) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            SystemSaveGame.setUsername(sanitized)
                            SystemSaveGame.save()
                        }
                    }
                }
            }
            false
        }

        birthdayPref?.setOnPreferenceChangeListener { _, newValue ->
            val str = (newValue as? String).orEmpty()
            val parts = str.split("/")
            if (parts.size == 2) {
                val first = parts[0].toIntOrNull()
                val second = parts[1].toIntOrNull()
                if (first != null && second != null) {
                    val month = (if (second in 1..12) second else first).coerceIn(1, 12).toShort()
                    val day = (if (second in 1..12) first else second).coerceIn(1, 31).toShort()
                    lifecycleScope.launch {
                        if (ensureNativeProfileLoaded()) {
                            withContext(Dispatchers.IO) {
                                runCatching {
                                    SystemSaveGame.setBirthday(month, day)
                                    SystemSaveGame.save()
                                }
                            }
                        }
                    }
                }
            }
            birthdayPref.setSummarySafe(str)
            true
        }

        coinsPref?.setOnPreferenceChangeListener { _, newValue ->
            val coins = (newValue as? Int ?: 0).coerceIn(0, 300)
            coinsPref.setSummarySafe("$coins / 300")
            sharedPrefs?.edit()?.putInt("3ds_play_coins", coins)?.apply()
            lifecycleScope.launch {
                if (ensureNativeProfileLoaded()) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            SystemSaveGame.setPlayCoins(coins)
                            SystemSaveGame.save()
                        }
                    }
                }
            }
            true
        }

        regenMacPref?.setOnPreferenceClickListener {
            lifecycleScope.launch {
                if (!ensureNativeProfileLoaded()) return@launch
                val newMac = withContext(Dispatchers.IO) {
                    runCatching {
                        SystemSaveGame.regenerateMac()
                        SystemSaveGame.save()
                        SystemSaveGame.getMac().orEmpty()
                    }.getOrDefault("")
                }
                if (!isAdded) return@launch
                macPref?.setSummarySafe(newMac.ifBlank { getString(R.string.not_set) })
                if (newMac.isNotBlank()) {
                    sharedPrefs?.edit()?.putString("internal_mac_address", newMac)?.apply()
                }
                Toast.makeText(
                    requireContext(),
                    getString(R.string.v780_mac_generated, newMac),
                    Toast.LENGTH_SHORT,
                ).show()
            }
            true
        }

        regenIdPref?.setOnPreferenceClickListener {
            lifecycleScope.launch {
                if (!ensureNativeProfileLoaded()) return@launch
                val newIdHex = withContext(Dispatchers.IO) {
                    runCatching {
                        SystemSaveGame.regenerateConsoleId()
                        SystemSaveGame.save()
                        val cid = SystemSaveGame.getConsoleId()
                        if (cid != 0L) String.format(Locale.ROOT, "0x%016X", cid) else ""
                    }.getOrDefault("")
                }
                if (!isAdded) return@launch
                if (newIdHex.isNotBlank()) {
                    regenIdPref.setSummarySafe("${getString(R.string.pref_3ds_regenerate_console_id_summary)} ($newIdHex)")
                }
                Toast.makeText(requireContext(), R.string.pref_3ds_console_id_regenerated, Toast.LENGTH_SHORT).show()
            }
            true
        }
    }

    override fun getTitle() = getString(R.string.pref_3ds_system_profile_title)
}
