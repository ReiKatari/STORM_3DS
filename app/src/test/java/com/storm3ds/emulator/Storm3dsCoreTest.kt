package com.storm3ds.emulator

import android.content.SharedPreferences
import android.view.MotionEvent
import com.storm3ds.emulator.common.UriFileHandler
import com.storm3ds.emulator.common.cheats.BundledMmjCheatsLoader
import com.storm3ds.emulator.common.network.HttpRedirectHelper
import com.storm3ds.emulator.common.romprocessors.CompressedRomFileProcessor
import com.storm3ds.emulator.common.romprocessors.ThreeDsRomFileProcessor
import com.storm3ds.emulator.domain.model.Input
import com.storm3ds.emulator.domain.model.InputConfig
import com.storm3ds.emulator.domain.model.ThreeDS
import com.storm3ds.emulator.domain.model.Version
import com.storm3ds.emulator.domain.model.layout.LayoutComponent
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.domain.model.rom.config.RomConfig
import com.storm3ds.emulator.github.APK_CONTENT_TYPE
import com.storm3ds.emulator.github.GitHubReleaseSelector
import com.storm3ds.emulator.github.GitHubUpdateChannel
import com.storm3ds.emulator.github.STORM_GAMES_WORLD_HOST
import com.storm3ds.emulator.github.STORM_GAMES_WORLD_RELEASE_URL_PREFIX
import com.storm3ds.emulator.github.StormUpdateMirrorClient
import com.storm3ds.emulator.github.services.UpdateApkMetadata
import com.storm3ds.emulator.github.services.UpdateApkRejectionReason
import com.storm3ds.emulator.github.services.UpdateApkValidationPolicy
import com.storm3ds.emulator.github.dtos.AssetDto
import com.storm3ds.emulator.github.dtos.ReleaseDto
import com.storm3ds.emulator.ui.common.achievements.ui.AchievementSortOrder
import com.storm3ds.emulator.ui.common.achievements.ui.AchievementTypeFilter
import com.storm3ds.emulator.ui.romlist.composables.getGameTdbCover2dUrl
import com.storm3ds.emulator.ui.romlist.composables.getGameTdbCover3dUrl
import me.magnum.rcheevosapi.model.RAAchievement
import me.magnum.rcheevosapi.model.RAGameId
import me.magnum.rcheevosapi.model.RASetId
import java.net.URL
import com.storm3ds.emulator.impl.AdrenoVulkanDriverSupport
import com.storm3ds.emulator.impl.emulator.EmulatorMessageQueue
import com.storm3ds.emulator.impl.input.DefaultControllerConfigurationFactory
import com.storm3ds.emulator.nativebridge.NativeLibrary
import com.storm3ds.emulator.nativebridge.utils.SystemSaveGame
import com.storm3ds.emulator.utils.getFloatCompat
import com.storm3ds.emulator.utils.getLongCompat
import com.storm3ds.emulator.ui.cheats.ui.cheatform.CheatFormState
import com.storm3ds.emulator.ui.common.views.ButtonColorStyle
import com.storm3ds.emulator.ui.common.views.ButtonThemeManager
import com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme
import com.storm3ds.emulator.ui.romdetails.ui.parseDiscoveredLanRooms
import com.storm3ds.emulator.ui.stats.PlayStatsStore
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Storm3dsCoreTest {

    @Test
    fun `threeDs screen constants and aspect ratios match hardware 5to3 and 4to3`() {
        assertEquals(400, ThreeDS.TOP_SCREEN_WIDTH)
        assertEquals(240, ThreeDS.TOP_SCREEN_HEIGHT)
        assertEquals(320, ThreeDS.BOTTOM_SCREEN_WIDTH)
        assertEquals(240, ThreeDS.BOTTOM_SCREEN_HEIGHT)
        assertEquals(400f / 240f, ThreeDS.TOP_SCREEN_ASPECT_RATIO, 0.0001f)
        assertEquals(320f / 240f, ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO, 0.0001f)
        assertEquals(400f / 480f, ThreeDS.HYBRID_SCREEN_ASPECT_RATIO, 0.0001f)
    }

    @Test
    fun `all 17 native 3ds extensions and 3 archive formats are supported`() {
        val nativeExts = listOf(
            "3ds", "cci", "cxi", "app", "cia", "3dsx", "elf", "axf",
            "z3ds", "zcci", "zcxi", "zcia", "z3dsx", "bcci", "bcxi", "bcia", "artic"
        )
        assertEquals(17, ThreeDS.NATIVE_3DS_EXTENSIONS.size)
        for (ext in nativeExts) {
            assertTrue("Expected native ext $ext", ThreeDS.isNative3dsExtension(ext))
            assertTrue("Expected supported ext $ext", ThreeDS.isSupportedExtension(".$ext"))
        }
        for (arc in listOf("zip", "7z", "rar")) {
            assertFalse("Archive $arc is not native", ThreeDS.isNative3dsExtension(arc))
            assertTrue("Expected archive ext $arc", ThreeDS.isSupportedExtension(arc))
        }
        assertFalse(ThreeDS.isSupportedExtension("iso"))
    }

    @Test
    fun `button color styles include all 10 new 3ds styles`() {
        assertTrue(ButtonColorStyle.entries.size >= 34)
        val expectedNew = listOf(
            ButtonColorStyle.N3DS_SFC_COLORED,
            ButtonColorStyle.STORM_CYBER_3D,
            ButtonColorStyle.HYRULE_GOLD_3D,
            ButtonColorStyle.METROID_VISOR,
            ButtonColorStyle.GALAXY_NEBULA,
            ButtonColorStyle.ANIMAL_LEAF,
            ButtonColorStyle.MONSTER_HUNTER_FORGE,
            ButtonColorStyle.POKEMON_POKEBALL,
            ButtonColorStyle.PERSONA_VELVET,
            ButtonColorStyle.CRYSTAL_PRISM_3D,
        )
        assertEquals(10, expectedNew.toSet().size)
    }

    @Test
    fun `console skin theme has 35 3ds vb skins and preserves legacy fallback aliases`() {
        assertEquals(35, ConsoleSkinTheme.entries.size)
        assertEquals(ConsoleSkinTheme.NEW_3DS_XL_GALAXY, ConsoleSkinTheme.fromKey("n3ds_galaxy"))
        assertEquals(ConsoleSkinTheme.CLASSIC_3DS_AQUA_BLUE, ConsoleSkinTheme.fromKey("n3ds_aqua"))
        assertEquals(ConsoleSkinTheme.STORM_3DS_OBSIDIAN_PRO, ConsoleSkinTheme.fromKey("storm_3ds_obsidian_pro"))
    }

    @Test
    fun `controls and stereo modes expose full 3ds hardware set`() {
        assertTrue(LayoutComponent.CIRCLE_PAD in LayoutComponent.entries)
        assertTrue(LayoutComponent.C_STICK in LayoutComponent.entries)
        assertTrue(LayoutComponent.SLIDER_3D_DEPTH in LayoutComponent.entries)
        assertTrue(LayoutComponent.BUTTON_ZL in LayoutComponent.entries)
        assertTrue(LayoutComponent.BUTTON_ZR in LayoutComponent.entries)
        assertTrue(LayoutComponent.BUTTON_HOME in LayoutComponent.entries)
        assertTrue(LayoutComponent.BUTTON_COMBO_1 in LayoutComponent.entries)
        assertTrue(LayoutComponent.BUTTON_COMBO_2 in LayoutComponent.entries)
        assertTrue(Input.ZL in Input.SYSTEM_BUTTONS)
        assertTrue(Input.ZR in Input.SYSTEM_BUTTONS)
        assertTrue(Input.HOME in Input.SYSTEM_BUTTONS)
        assertEquals(7, NativeLibrary.StereoMode.GYRO_PARALLAX.nativeValue)
    }

    @Test
    fun `mmj gateway cheat txt parser extracts multiple cheats and notes`() {
        val sample = """
            [Max Rupees]
            * Sets Rupees to 9999
            0039C120 0000270F

            [Infinite HP]
            20501234 00000063
            10501238 00000063
        """.trimIndent()
        val parsed = BundledMmjCheatsLoader.parseGatewayTxt(sample)
        assertEquals(2, parsed.size)
        assertEquals("Max Rupees", parsed[0].name)
        assertEquals("Sets Rupees to 9999", parsed[0].notes)
        assertEquals("0039C120 0000270F", parsed[0].code)
        assertEquals("20501234 00000063\n10501238 00000063", parsed[1].code)
    }

    @Test
    fun `curated game profiles asset parses cleanly with at least 25 entries`() {
        val candidates = listOf(
            File("src/main/assets/profiles/game_profiles.json"),
            File("app/src/main/assets/profiles/game_profiles.json"),
        )
        val file = candidates.firstOrNull { it.exists() }
        assertTrue("Missing game_profiles.json", file != null)
        val root = Json.parseToJsonElement(file!!.readText()).jsonObject
        val profiles = root["profiles"]!!.jsonArray
        assertTrue("Expected >= 25 profiles, got ${profiles.size}", profiles.size >= 25)
    }

    @Test
    fun `stereo mode enum values match Azahar settings header ordinals 0 to 7`() {
        assertEquals(0, NativeLibrary.StereoMode.OFF.nativeValue)
        assertEquals(1, NativeLibrary.StereoMode.SIDE_BY_SIDE.nativeValue)
        assertEquals(2, NativeLibrary.StereoMode.SIDE_BY_SIDE_FULL.nativeValue)
        assertEquals(3, NativeLibrary.StereoMode.ANAGLYPH.nativeValue)
        assertEquals(4, NativeLibrary.StereoMode.INTERLACED.nativeValue)
        assertEquals(5, NativeLibrary.StereoMode.REVERSE_INTERLACED.nativeValue)
        assertEquals(6, NativeLibrary.StereoMode.CARDBOARD_VR.nativeValue)
        assertEquals(7, NativeLibrary.StereoMode.GYRO_PARALLAX.nativeValue)
    }

    @Test
    fun `emulator message queue starts and stops cleanly without native deadlock`() {
        val queue = EmulatorMessageQueue { _, _ -> }
        queue.start()
        assertTrue(queue.isActive())
        queue.stop()
        assertFalse(queue.isActive())
        queue.cleanup()
        assertFalse(queue.isActive())
    }

    @Test
    fun `rom decryptor returns clean status without missing JNI errors`() {
        assertEquals(
            MelonRomDecryptor.EncryptionStatus.NOT_ENCRYPTED,
            MelonRomDecryptor.checkEncryption("nonexistent_game.3ds"),
        )
        assertEquals(
            MelonRomDecryptor.DecryptResult.ALREADY_DECRYPTED,
            MelonRomDecryptor.decryptRom("nonexistent_game.3ds"),
        )
    }

    @Test
    fun `azahar netplay room parser supports 3-field room entries`() {
        val rooms = parseDiscoveredLanRooms(
            arrayOf("Mario Kart 7 Room|192.168.1.50:24872|2/8"),
            fallbackTitle = "Mario Kart 7",
        )
        assertEquals(1, rooms.size)
        assertEquals("Mario Kart 7 Room", rooms[0].hostName)
        assertEquals("192.168.1.50", rooms[0].hostIp)
        assertEquals(2, rooms[0].currentPlayers)
        assertEquals(8, rooms[0].maxPlayers)
    }

    @Test
    fun `ui branding strings and readme contain zero WaterSTORM or STORM DS leftovers`() {
        val paths = listOf(
            "src/main/res/values/strings.xml",
            "src/main/res/values-b+ru/strings.xml",
            "src/main/java/com/storm3ds/emulator/ui/romlist/composables/RomBrowserComposables.kt",
            "src/main/java/com/storm3ds/emulator/ui/romlist/NoRomSearchDirectoriesFragment.kt",
            "../README.md",
        )
        for (rel in paths) {
            val f = File(rel).takeIf { it.exists() } ?: File("app", rel)
            assertTrue("Missing file $rel", f.exists())
            val txt = f.readText()
            assertFalse("WaterSTORM found in $rel", "WaterSTORM" in txt)
            assertFalse("STORM DS found in $rel", "STORM DS" in txt)
            assertFalse("Nintendo 3DSi found in $rel", "Nintendo 3DSi" in txt)
        }
    }

    @Test
    fun `coreError and installStatus map all 3ds values cleanly`() {
        assertEquals(NativeLibrary.CoreError.Success, NativeLibrary.CoreError.fromInt(0))
        assertEquals(NativeLibrary.CoreError.ErrorSystemFiles, NativeLibrary.CoreError.fromInt(10))
        assertEquals(NativeLibrary.CoreError.ErrorArticDisconnected, NativeLibrary.CoreError.fromInt(12))
        assertEquals(NativeLibrary.CoreError.ErrorShaderCacheCrash, NativeLibrary.CoreError.fromInt(17))
        assertEquals(NativeLibrary.CoreError.ErrorUnknown, NativeLibrary.CoreError.fromInt(18))
        assertEquals(NativeLibrary.CoreError.ErrorUnknown, NativeLibrary.CoreError.fromInt(999))
        assertTrue(NativeLibrary.InstallStatus.ErrorCannotCheckBundle in NativeLibrary.InstallStatus.entries)
    }

    @Test
    fun `default controller configuration binds ZL ZR HOME and excludes AXIS_X AXIS_Y from dpad`() {
        val config = DefaultControllerConfigurationFactory().buildDefaultControllerConfiguration()
        val mappedInputs = config.inputMapper.map { it.input }.toSet()
        assertTrue(Input.ZL in mappedInputs)
        assertTrue(Input.ZR in mappedInputs)
        assertTrue(Input.HOME in mappedInputs)
        assertTrue(config.getInputAssignments(Input.ZL)?.isNotEmpty() == true)
        assertTrue(config.getInputAssignments(Input.ZR)?.isNotEmpty() == true)

        val dpadInputs = setOf(Input.LEFT, Input.RIGHT, Input.UP, Input.DOWN)
        for (entry in config.inputMapper.filter { it.input in dpadInputs }) {
            for (assignment in listOf(entry.assignment, entry.altAssignment)) {
                if (assignment is InputConfig.Assignment.Axis) {
                    assertFalse(
                        "D-Pad ${entry.input} must not consume analog stick AXIS_X",
                        assignment.axisCode == MotionEvent.AXIS_X,
                    )
                    assertFalse(
                        "D-Pad ${entry.input} must not consume analog stick AXIS_Y",
                        assignment.axisCode == MotionEvent.AXIS_Y,
                    )
                }
            }
        }
    }

    @Test
    fun `button theme manager provides valid distinct palettes for all 34 styles`() {
        val styles = ButtonColorStyle.entries
        assertEquals(34, styles.size)
        val palettes = styles.map { style ->
            val p = ButtonThemeManager.paletteFor(style)
            assertTrue("Expected opaque thumbDark for $style", p.thumbDark != 0)
            assertTrue("Expected opaque labelText for $style", p.labelText != 0)
            p
        }
        assertTrue("Expected multiple distinct palettes", palettes.toSet().size >= 30)
    }

    @Test
    fun `cheat form state preserves multiline gateway 3ds code newlines`() {
        val code = "D3000000 10000000\n0039C120 0000270F"
        val form = CheatFormState(
            isNewCheat = true,
            cheatName = "Max Rupees",
            cheatDescription = "Sets 9999 Rupees",
            cheatCode = code,
        )
        assertTrue("Expected valid cheat form", form.validateFields())
        assertEquals(code, form.buildSubmissionForm().code)
    }

    @Test
    fun `play stats classifies 3dsx homebrew separately from retail 3ds titles`() {
        assertTrue(PlayStatsStore.isDsiGame("HB3DS", "homebrew_menu.3dsx"))
        assertFalse(PlayStatsStore.isDsiGame("0004000000030800", "Mario Kart 7"))
    }

    @Test
    fun `all 10 pause_session_hours_minutes resources use positional args and zero em dashes`() {
        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val targetFiles = resRoot.listFiles { f -> f.isDirectory && f.name.startsWith("values") }
            ?.mapNotNull { dir -> File(dir, "strings_v780_emulator.xml").takeIf { it.isFile } }
            .orEmpty()
        assertEquals(10, targetFiles.size)
        val forbidden = listOf('\u2014', '\u2013', '\u2015', '\u2012')
        for (file in targetFiles) {
            val txt = file.readText()
            val line = txt.lines().firstOrNull { "pause_session_hours_minutes" in it }
            assertTrue("Missing pause_session_hours_minutes in ${file.path}", line != null)
            assertTrue("Expected %1\$d in ${file.path}: $line", "%1\$d" in line!!)
            assertTrue("Expected %2\$d in ${file.path}: $line", "%2\$d" in line)
            for (dash in forbidden) {
                assertFalse("Forbidden dash U+${dash.code.toString(16)} in ${file.path}", dash in txt)
            }
        }
    }

    @Test
    fun `threeDs system language defaults to system auto and maps device locales`() {
        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val prefSystem = File(resRoot, "xml/pref_system.xml").readText()
        assertTrue(
            "3ds_system_language must default to -1 (System Default)",
            Regex("""android:key="3ds_system_language"[\s\S]*?android:defaultValue="-1"""").containsMatchIn(prefSystem),
        )

        val arraysTxt = File(resRoot, "values/arrays.xml").readText()
        assertTrue(
            "system_language_values must start with -1",
            Regex("""<string-array\s+name="system_language_values">\s*<item>-1</item>""").containsMatchIn(arraysTxt),
        )
        assertTrue(
            "system_language_options must start with @string/pref_3ds_lang_system_default",
            Regex("""<string-array\s+name="system_language_options">\s*<item>@string/pref_3ds_lang_system_default</item>""").containsMatchIn(arraysTxt),
        )

        assertEquals(0, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale.JAPAN))
        assertEquals(1, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale.US))
        assertEquals(2, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale.FRANCE))
        assertEquals(3, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale.GERMANY))
        assertEquals(4, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale.ITALY))
        assertEquals(5, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale("es", "ES")))
        assertEquals(6, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale.SIMPLIFIED_CHINESE))
        assertEquals(7, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale.KOREA))
        assertEquals(8, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale("nl", "NL")))
        assertEquals(9, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale("pt", "BR")))
        assertEquals(10, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale("ru", "RU")))
        assertEquals(10, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale("uk", "UA")))
        assertEquals(11, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale.TRADITIONAL_CHINESE))
        assertEquals(1, MelonEmulator.resolveDevice3dsSystemLanguage(java.util.Locale("id", "ID")))
    }

    @Test
    fun `all 10 locales have 100 percent string parity and system_3ds_setup is wired`() {
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val sysPrefFrag = File(srcJava, "com/storm3ds/emulator/ui/settings/fragments/SystemPreferencesFragment.kt").readText()
        assertTrue("system_3ds_setup preference must have a click listener", "findPreference<Preference>(\"system_3ds_setup\")" in sysPrefFrag)
        assertTrue("system_3ds_setup click listener must invoke showSystem3dsSetupDialog", "showSystem3dsSetupDialog" in sysPrefFrag)

        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val baseDir = File(resRoot, "values")
        val locales = listOf(
            "values-b+ru", "values-b+es", "values-b+fr", "values-de",
            "values-b+it", "values-b+pt+BR", "values-b+id", "values-b+zh+Hans", "values-ja",
        )
        val docFactory = javax.xml.parsers.DocumentBuilderFactory.newInstance()
        fun readStrings(dir: File): Set<String> {
            val out = mutableSetOf<String>()
            dir.listFiles { f -> f.isFile && f.extension == "xml" }?.forEach { file ->
                val doc = docFactory.newDocumentBuilder().parse(file)
                val nodes = doc.getElementsByTagName("string")
                for (i in 0 until nodes.length) {
                    val el = nodes.item(i) as org.w3c.dom.Element
                    if (el.getAttribute("translatable") != "false") {
                        out.add(el.getAttribute("name"))
                    }
                }
            }
            return out
        }

        val baseKeys = readStrings(baseDir)
        assertTrue("Expected > 2500 base keys, got ${baseKeys.size}", baseKeys.size > 2500)
        for (loc in locales) {
            val locKeys = readStrings(File(resRoot, loc))
            val missing = baseKeys - locKeys
            assertTrue("Locale $loc is missing ${missing.size} strings, sample=${missing.take(10)}", missing.isEmpty())
        }

        val ruFiles = File(resRoot, "values-b+ru").listFiles { f -> f.isFile && f.extension == "xml" }.orEmpty()
        val forbiddenEnInRu = Regex("""\b(CPU|GPU|RAM|Battery\s+Saver|Native\s+3DS|Overclock)\b""", RegexOption.IGNORE_CASE)
        for (f in ruFiles) {
            val doc = docFactory.newDocumentBuilder().parse(f)
            for (tag in listOf("string", "item")) {
                val nodes = doc.getElementsByTagName(tag)
                for (i in 0 until nodes.length) {
                    val txt = nodes.item(i).textContent
                    assertFalse("Unlocalized English term in ${f.name}: $txt", forbiddenEnInRu.containsMatchIn(txt))
                }
            }
        }
    }

    @Test
    fun `app log defaults to true and system video save preferences are pure 3ds`() {
        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")

        val prefSystem = File(resRoot, "xml/pref_system.xml").readText()
        val prefGeneral = File(resRoot, "xml/pref_general.xml").readText()
        val prefRoms = File(resRoot, "xml/pref_roms.xml").readText()
        assertTrue(
            "system_app_log_file_enabled must default to true in pref_general.xml",
            Regex("""android:key="system_app_log_file_enabled"[\s\S]*?android:defaultValue="true"""").containsMatchIn(prefGeneral),
        )
        assertTrue(
            "show_topbar_multiplayer_button must default to false in pref_general.xml",
            Regex("""android:key="show_topbar_multiplayer_button"[\s\S]*?android:defaultValue="false"""").containsMatchIn(prefGeneral),
        )
        assertFalse("pref_system.xml must not reference custom_bios_firmware", "custom_bios_firmware" in prefSystem)
        assertFalse("pref_system.xml must not reference arm9_overclock", "arm9_overclock" in prefSystem)
        assertFalse("pref_system.xml must not reference system_wfc_server", "system_wfc_server" in prefSystem)
        assertFalse("pref_system.xml must not duplicate 3ds_low_end_preset", "3ds_low_end_preset" in prefSystem)
        assertFalse("pref_system.xml must not duplicate 3ds_is_new_3ds", "3ds_is_new_3ds" in prefSystem)
        assertTrue("pref_system.xml must contain 3ds_jit_mode", "3ds_jit_mode" in prefSystem)
        assertTrue("pref_system.xml must contain dsi_camera_source", "dsi_camera_source" in prefSystem)
        assertTrue("pref_system.xml must contain 3ds_system_files_check", "3ds_system_files_check" in prefSystem)
        assertTrue("pref_general.xml must contain app_language", "app_language" in prefGeneral)
        assertTrue("pref_roms.xml must contain rom_card_style", "rom_card_style" in prefRoms)

        assertFalse("Obsolete pref_custom_firmware.xml must be removed", File(resRoot, "xml/pref_custom_firmware.xml").exists())

        val repoTxt = File(srcJava, "com/storm3ds/emulator/impl/SharedPreferencesSettingsRepository.kt").readText()
        assertTrue(
            "SharedPreferencesSettingsRepository.isAppLogFileEnabled must default to true",
            "getBoolean(\"system_app_log_file_enabled\", true)" in repoTxt,
        )
    }

    @Test
    fun `arm dynarmic configures v6K little endian jit modes and adaptive cache`() {
        val dynarmicCpp = File("../core/src/core/arm/dynarmic/arm_dynarmic.cpp").takeIf { it.exists() }
            ?: File("core/src/core/arm/dynarmic/arm_dynarmic.cpp")
        val txt = dynarmicCpp.readText()
        assertTrue("ArchVersion::v6K must be set", "ArchVersion::v6K" in txt)
        assertTrue("always_little_endian must be enabled", "always_little_endian = true" in txt)
        assertTrue("storm_jit_mode must configure optimization levels", "storm_jit_mode" in txt)
        assertTrue("adaptive code_cache_size must be configured", "code_cache_size" in txt)
        assertTrue("IsReadOnlyMemory override must check BackingMemory + Code", "IsReadOnlyMemory" in txt && "MemoryState::Code" in txt)
    }

    @Test
    fun `default 3ds username is STORM 3DS and migrates AZAHAR safely`() {
        assertEquals("STORM 3DS", SystemSaveGame.DEFAULT_3DS_USERNAME)
        assertEquals(10, SystemSaveGame.MAX_USERNAME_UTF16_LEN)
        assertEquals("STORM 3DS", SystemSaveGame.sanitizeUsername(null))
        assertEquals("STORM 3DS", SystemSaveGame.sanitizeUsername("   "))
        assertEquals("ABCDEFGHIJ", SystemSaveGame.sanitizeUsername("ABCDEFGHIJKLM"))
        assertEquals("123456789", SystemSaveGame.sanitizeUsername("123456789\uD83D\uDE00"))

        assertEquals("STORM 3DS", SystemSaveGame.resolveEffectiveUsername("", ""))
        assertEquals("STORM 3DS", SystemSaveGame.resolveEffectiveUsername("AZAHAR", "AZAHAR"))
        assertEquals("STORM 3DS", SystemSaveGame.resolveEffectiveUsername("", "AZAHAR"))
        assertEquals("ReiKa", SystemSaveGame.resolveEffectiveUsername("ReiKa", "AZAHAR"))
        assertEquals("ReiKa", SystemSaveGame.resolveEffectiveUsername("", "ReiKa"))

        val cfgDefaults = File("../core/src/core/hle/service/cfg/cfg_defaults.cpp").takeIf { it.exists() }
            ?: File("core/src/core/hle/service/cfg/cfg_defaults.cpp")
        val cppTxt = cfgDefaults.readText()
        assertTrue("cfg_defaults.cpp must use u\"STORM 3DS\"", """u"STORM 3DS"""" in cppTxt)
        assertFalse("cfg_defaults.cpp must not contain AZAHAR", "AZAHAR" in cppTxt)
    }

    @Test
    fun `mali panvk architecture classification and driver package heuristics`() {
        val v7G52 = AdrenoVulkanDriverSupport.classifyMaliArchFamily("Mali-G52")
        assertEquals(AdrenoVulkanDriverSupport.MaliArchFamily.V7_BIFROST, v7G52)
        assertTrue(v7G52.isSupportedByMalisx2())

        assertEquals(
            AdrenoVulkanDriverSupport.MaliArchFamily.V7_BIFROST,
            AdrenoVulkanDriverSupport.classifyMaliArchFamily("Mali-G76"),
        )
        assertEquals(
            AdrenoVulkanDriverSupport.MaliArchFamily.V9_VALHALL,
            AdrenoVulkanDriverSupport.classifyMaliArchFamily("Mali-G78"),
        )
        assertEquals(
            AdrenoVulkanDriverSupport.MaliArchFamily.V10_VALHALL,
            AdrenoVulkanDriverSupport.classifyMaliArchFamily("Mali-G610"),
        )
        assertEquals(
            AdrenoVulkanDriverSupport.MaliArchFamily.V10_VALHALL,
            AdrenoVulkanDriverSupport.classifyMaliArchFamily("Mali-G710"),
        )
        assertEquals(
            AdrenoVulkanDriverSupport.MaliArchFamily.V11_VALHALL,
            AdrenoVulkanDriverSupport.classifyMaliArchFamily("Immortalis-G715"),
        )
        assertEquals(
            AdrenoVulkanDriverSupport.MaliArchFamily.V12_FIFTH_GEN,
            AdrenoVulkanDriverSupport.classifyMaliArchFamily("Immortalis-G720"),
        )

        val midgard = AdrenoVulkanDriverSupport.classifyMaliArchFamily("Mali-G72")
        assertEquals(AdrenoVulkanDriverSupport.MaliArchFamily.UNSUPPORTED_MIDGARD_OR_V6, midgard)
        assertFalse(midgard.isSupportedByMalisx2())
        assertEquals(
            AdrenoVulkanDriverSupport.MaliArchFamily.UNSUPPORTED_MIDGARD_OR_V6,
            AdrenoVulkanDriverSupport.classifyMaliArchFamily("Mali-T880"),
        )

        val v13Plus = AdrenoVulkanDriverSupport.classifyMaliArchFamily("Immortalis-G925")
        assertEquals(AdrenoVulkanDriverSupport.MaliArchFamily.V13_FIFTH_GEN, v13Plus)
        assertTrue(v13Plus.isSupportedByMalisx2())

        assertTrue(AdrenoVulkanDriverSupport.isDriverLikelyMalisx2Package("malisx2-v1.zip", "Mesa PanVK", "libvulkan_panfrost.so"))
        assertFalse(AdrenoVulkanDriverSupport.isDriverLikelyAdrenoTurnipPackage("malisx2-v1.zip", "Mesa PanVK", "libvulkan_panfrost.so"))

        assertTrue(AdrenoVulkanDriverSupport.isDriverLikelyAdrenoTurnipPackage("Turnip-v25.zip", "Mesa Turnip", "vulkan.ad07xx.so"))
        assertFalse(AdrenoVulkanDriverSupport.isDriverLikelyMalisx2Package("Turnip-v25.zip", "Mesa Turnip", "vulkan.ad07xx.so"))
    }

    @Test
    fun `shared preferences compat heals int stored in float and long keys`() {
        val backing = mutableMapOf<String, Any?>(
            "btn_alpha" to 2,
            "ra_gen" to 2,
        )
        val prefs = object : SharedPreferences {
            override fun getAll(): MutableMap<String, *> = backing.toMutableMap()
            override fun getString(key: String?, defValue: String?): String? =
                (backing[key] as? String) ?: defValue
            @Suppress("UNCHECKED_CAST")
            override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
                (backing[key] as? MutableSet<String>) ?: defValues
            override fun getInt(key: String?, defValue: Int): Int {
                val v = backing[key] ?: return defValue
                return v as? Int ?: throw ClassCastException("Not Int")
            }
            override fun getLong(key: String?, defValue: Long): Long {
                val v = backing[key] ?: return defValue
                return v as? Long ?: throw ClassCastException("Not Long")
            }
            override fun getFloat(key: String?, defValue: Float): Float {
                val v = backing[key] ?: return defValue
                return v as? Float ?: throw ClassCastException("Not Float")
            }
            override fun getBoolean(key: String?, defValue: Boolean): Boolean {
                val v = backing[key] ?: return defValue
                return v as? Boolean ?: throw ClassCastException("Not Boolean")
            }
            override fun contains(key: String?): Boolean = backing.containsKey(key)
            override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
                private val pending = mutableMapOf<String, Any?>()
                private var cleared = false
                override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
                override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
                override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
                override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
                override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
                override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
                override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
                override fun clear() = apply { cleared = true }
                override fun commit(): Boolean {
                    if (cleared) backing.clear()
                    for ((k, v) in pending) {
                        if (v == null) backing.remove(k) else backing[k] = v
                    }
                    return true
                }
                override fun apply() {
                    commit()
                }
            }
            override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
            override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        }

        assertEquals(2.0f, prefs.getFloatCompat("btn_alpha", 1.0f), 0.0001f)
        assertEquals(2L, prefs.getLongCompat("ra_gen", 0L))
        assertTrue(backing["btn_alpha"] is Float)
        assertTrue(backing["ra_gen"] is Long)
    }

    @Test
    fun `uri file handler resolveWriteModes and saf truncation fallback`() {
        assertEquals(listOf("wt", "rwt", "rw"), UriFileHandler.resolveWriteModes("wt"))
        assertEquals(listOf("rwt", "rw"), UriFileHandler.resolveWriteModes("rwt"))
        assertEquals(listOf("r"), UriFileHandler.resolveWriteModes("r"))

        val triedModes = mutableListOf<String>()
        var truncatedCount = 0
        var closedCount = 0
        val fd = UriFileHandler.openSafFileDescriptorWithFallback(
            requestedMode = "wt",
            openDescriptor = { mode ->
                triedModes.add(mode)
                when (mode) {
                    "wt" -> throw UnsupportedOperationException("wt unsupported")
                    "rwt" -> throw SecurityException("rwt unsupported")
                    "rw" -> "fake_pfd"
                    else -> null
                }
            },
            truncateDescriptor = { _ -> truncatedCount += 1 },
            closeDescriptor = { _ -> closedCount += 1 },
            detachDescriptor = { _ -> 42 },
        )
        assertEquals(42, fd)
        assertEquals(listOf("wt", "rwt", "rw"), triedModes)
        assertEquals(1, truncatedCount)
        assertEquals(0, closedCount)
    }

    @Test
    fun `cia installed game path matching handles slash, backslash, and compact title ids`() {
        val tid = 0x000400000f700200L
        val slashPath = "/storage/emulated/0/STORM 3DS/sdmc/Nintendo 3DS/00000000000000000000000000000000/00000000000000000000000000000000/title/00040000/0f700200/content/00000000.app"
        val backslashPath = """C:\STORM_3DS\title\00040000\0F700200\content\00000000.app"""
        val compactPath = "/tmp/000400000F700200.app"
        val otherPath = "/storage/emulated/0/STORM 3DS/sdmc/Nintendo 3DS/00000000000000000000000000000000/00000000000000000000000000000000/title/00040000/00030800/content/00000000.app"

        assertEquals(slashPath, MelonEmulator.matchInstalledGamePathByTitleId(listOf(otherPath, slashPath), tid))
        assertEquals(backslashPath, MelonEmulator.matchInstalledGamePathByTitleId(listOf(otherPath, backslashPath), tid))
        assertEquals(compactPath, MelonEmulator.matchInstalledGamePathByTitleId(listOf(otherPath, compactPath), tid))
        assertEquals(null, MelonEmulator.matchInstalledGamePathByTitleId(listOf(otherPath), tid))
        assertEquals(null, MelonEmulator.matchInstalledGamePathByTitleId(listOf(slashPath), 0L))
    }

    @Test
    fun `compressed rom entry priority prefers playable 3ds formats over cia and homebrew`() {
        assertEquals(3, CompressedRomFileProcessor.romEntryPriority("game.3ds"))
        assertEquals(3, CompressedRomFileProcessor.romEntryPriority("game.zcci"))
        assertEquals(3, CompressedRomFileProcessor.romEntryPriority("game.bcci"))
        assertEquals(3, CompressedRomFileProcessor.romEntryPriority("game.cxi"))
        assertEquals(2, CompressedRomFileProcessor.romEntryPriority("Xenoblade.zcia"))
        assertEquals(2, CompressedRomFileProcessor.romEntryPriority("game.cia"))
        assertEquals(2, CompressedRomFileProcessor.romEntryPriority("bundle.bcia"))
        assertEquals(1, CompressedRomFileProcessor.romEntryPriority("homebrew.elf"))
        assertEquals(0, CompressedRomFileProcessor.romEntryPriority("readme.txt"))
    }

    @Test
    fun `native core guards prevent 4gb overflow, cia read infinite loop, and n3ds rejection`() {
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val ncchCpp = File("../core/src/core/file_sys/ncch_container.cpp").takeIf { it.exists() }
            ?: File("core/src/core/file_sys/ncch_container.cpp")
        val amCpp = File("../core/src/core/hle/service/am/am.cpp").takeIf { it.exists() }
            ?: File("core/src/core/hle/service/am/am.cpp")
        val coreCpp = File("../core/src/core/core.cpp").takeIf { it.exists() }
            ?: File("core/src/core/core.cpp")

        val ncchTxt = ncchCpp.readText()
        assertTrue("ncch_container must cast partition/romfs offsets to u64", "static_cast<u64>(ncch_header.romfs_offset)" in ncchTxt)
        assertTrue("ncch_container must cast NCSD partition offset to u64", "static_cast<u64>(ncsd_header.partitions[partition].offset)" in ncchTxt)

        val amTxt = amCpp.readText()
        assertTrue("MAX_IMPORT_FILE_SIZE must allow 4 GiB content", "0x100000000ULL" in amTxt)
        assertTrue("InstallCIA must break on bytes_read == 0", "bytes_read == 0" in amTxt)
        assertTrue("GetCIAInfos must unwrap Z3DSReadIOFile", "Z3DSReadIOFile::GetUnderlyingFileMagic" in amTxt)

        val coreTxt = coreCpp.readText()
        assertTrue("Core::System::Load must auto-enable is_new_3ds for N3DS exclusives", "auto-enabling New 3DS mode" in coreTxt)

        val workerTxt = File(srcJava, "com/storm3ds/emulator/nativebridge/utils/CiaInstallWorker.kt").readText()
        assertTrue("CiaInstallWorker must strip leading '!' before checking File", "removePrefix(\"!\")" in workerTxt)
    }

    @Test
    fun `storm games world download url normalization handles relative, proxy, and empty urls`() {
        assertEquals(
            "https://stormgamesworld.ru/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
            StormUpdateMirrorClient.normalizeStormGamesWorldDownloadUrl(
                rawDownloadUrl = "/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
                fileName = "STORM_3DS_1.4.0.apk",
                isAltHost = false,
            ),
        )
        assertEquals(
            "https://storm-games.world/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
            StormUpdateMirrorClient.normalizeStormGamesWorldDownloadUrl(
                rawDownloadUrl = "/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
                fileName = "STORM_3DS_1.4.0.apk",
                isAltHost = true,
            ),
        )
        assertEquals(
            "https://stormgamesworld.ru/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
            StormUpdateMirrorClient.normalizeStormGamesWorldDownloadUrl(
                rawDownloadUrl = "https://0.0.0.0:4000/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
                fileName = "STORM_3DS_1.4.0.apk",
                isAltHost = false,
            ),
        )
        assertEquals(
            "https://stormgamesworld.ru/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
            StormUpdateMirrorClient.normalizeStormGamesWorldDownloadUrl(
                rawDownloadUrl = "https://0.0.0.0:4000/api/programs/git?repo=STORM_3DS&action=download_asset",
                fileName = "STORM_3DS_1.4.0.apk",
                isAltHost = false,
            ),
        )
        assertEquals(
            "https://stormgamesworld.ru/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
            StormUpdateMirrorClient.normalizeStormGamesWorldDownloadUrl(
                rawDownloadUrl = "",
                fileName = "STORM_3DS_1.4.0.apk",
                isAltHost = false,
            ),
        )
        assertEquals(
            "https://github.com/ReiKatari/STORM_3DS/releases/download/1.4.0/STORM_3DS_1.4.0.apk",
            StormUpdateMirrorClient.normalizeStormGamesWorldDownloadUrl(
                rawDownloadUrl = "https://github.com/ReiKatari/STORM_3DS/releases/download/1.4.0/STORM_3DS_1.4.0.apk",
                fileName = "STORM_3DS_1.4.0.apk",
                isAltHost = false,
            ),
        )
    }

    @Test
    fun `release selector accepts 1_4_0 from github and both sgw url casings while rejecting relative urls`() {
        val currentVersion = Version.fromString("1.3.0")

        fun makeRelease(htmlUrl: String, downloadUrl: String) = ReleaseDto(
            tagName = "1.4.0",
            name = "STORM 3DS 1.4.0",
            body = "Release notes",
            createdAt = "2026-11-24T00:00:00Z",
            publishedAt = "2026-11-24T00:00:00Z",
            htmlUrl = htmlUrl,
            draft = false,
            prerelease = false,
            assets = listOf(
                AssetDto(
                    id = 1L,
                    url = downloadUrl,
                    name = "STORM_3DS_1.4.0.apk",
                    size = 82_379_898L,
                    contentType = APK_CONTENT_TYPE,
                ),
            ),
        )

        val ghCandidate = GitHubReleaseSelector.selectProduction(
            releases = listOf(
                makeRelease(
                    htmlUrl = "https://github.com/ReiKatari/STORM_3DS/releases/tag/1.4.0",
                    downloadUrl = "https://github.com/ReiKatari/STORM_3DS/releases/download/1.4.0/STORM_3DS_1.4.0.apk",
                ),
            ),
            currentVersion = currentVersion,
            channel = GitHubUpdateChannel.STABLE,
            skippedVersion = null,
            preferLegacyApk = false,
        )
        assertNotNull("GitHub 1.4.0 release should be selected", ghCandidate)
        assertEquals("1.4.0", ghCandidate?.version.toString())

        val sgwLowerCandidate = GitHubReleaseSelector.selectProduction(
            releases = listOf(
                makeRelease(
                    htmlUrl = "https://stormgamesworld.ru/programs?repo=STORM_3DS&tag=1.4.0",
                    downloadUrl = "https://stormgamesworld.ru/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
                ),
            ),
            currentVersion = currentVersion,
            channel = GitHubUpdateChannel.STABLE,
            skippedVersion = null,
            preferLegacyApk = false,
        )
        assertNotNull("SGW lowercase storm_3ds 1.4.0 release should be selected", sgwLowerCandidate)

        val sgwUpperCandidate = GitHubReleaseSelector.selectProduction(
            releases = listOf(
                makeRelease(
                    htmlUrl = "https://stormgamesworld.ru/programs?repo=STORM_3DS&tag=1.4.0",
                    downloadUrl = "https://stormgamesworld.ru/uploads/programs/STORM_3DS/STORM_3DS_1.4.0.apk",
                ),
            ),
            currentVersion = currentVersion,
            channel = GitHubUpdateChannel.STABLE,
            skippedVersion = null,
            preferLegacyApk = false,
        )
        assertNotNull("SGW uppercase STORM_3DS 1.4.0 release should be selected", sgwUpperCandidate)

        val relativeRejected = GitHubReleaseSelector.selectProduction(
            releases = listOf(
                makeRelease(
                    htmlUrl = "https://stormgamesworld.ru/programs?repo=STORM_3DS&tag=1.4.0",
                    downloadUrl = "/uploads/programs/storm_3ds/STORM_3DS_1.4.0.apk",
                ),
            ),
            currentVersion = currentVersion,
            channel = GitHubUpdateChannel.STABLE,
            skippedVersion = null,
            preferLegacyApk = false,
        )
        assertNull("Unnormalized relative asset url should be rejected", relativeRejected)
    }

    @Test
    fun `updater proguard, hilt context unwrap, and mirror guards are configured`() {
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val proguardFile = File("proguard-rules.pro").takeIf { it.exists() } ?: File("app/proguard-rules.pro")
        val proguardTxt = proguardFile.readText()
        assertTrue("proguard-rules.pro must keep github DTOs", "com.storm3ds.emulator.github.dtos.**" in proguardTxt)
        assertTrue("proguard-rules.pro must keep GitHubApi", "com.storm3ds.emulator.github.GitHubApi" in proguardTxt)

        val manualTxt = File(srcJava, "com/storm3ds/emulator/ui/settings/ManualUpdateChecker.kt").readText()
        assertTrue("ManualUpdateChecker must unwrap Hilt ContextWrapper", "unwrapActivity" in manualTxt)
        assertTrue("ManualUpdateChecker must use BuildConfig.VERSION_NAME fallback", "BuildConfig.VERSION_NAME" in manualTxt)
        assertFalse("ManualUpdateChecker must not contain leftover 8.6.0 version string", "8.6.0" in manualTxt)

        val installMgrTxt = File(srcJava, "com/storm3ds/emulator/github/services/GitHubUpdateInstallManager.kt").readText()
        assertTrue("GitHubUpdateInstallManager must compare origin prefixes case-insensitively", "ignoreCase = true" in installMgrTxt)

        val mirrorTxt = File(srcJava, "com/storm3ds/emulator/github/StormUpdateMirrorClient.kt").readText()
        assertTrue("StormUpdateMirrorClient must prefer lightweight releases endpoint", "STORM_GAMES_WORLD_RELEASES_API_URL" in mirrorTxt)
        assertTrue("StormUpdateMirrorClient must check hasAnyValidAsset before skipping redirect fallback", "hasAnyValidAsset" in mirrorTxt)
    }

    @Test
    fun `update apk validation policy enforces package, version, size, and signer`() {
        val installed = UpdateApkMetadata(
            packageName = "com.storm3ds.emulator",
            versionCode = 10400L,
            versionName = "1.4.0",
            signerDigests = setOf("abc123"),
        )
        val valid = UpdateApkMetadata(
            packageName = "com.storm3ds.emulator",
            versionCode = 10500L,
            versionName = "1.5.0",
            signerDigests = setOf("abc123"),
        )
        assertNull(
            UpdateApkValidationPolicy.validate(
                candidate = valid,
                installed = installed,
                expectedVersion = Version.fromString("1.5.0"),
                requireSemanticVersionMatch = true,
                expectedSize = 80_000_000L,
                actualSize = 80_000_000L,
            )
        )
        assertEquals(
            UpdateApkRejectionReason.SIGNATURE_MISMATCH,
            UpdateApkValidationPolicy.validate(
                candidate = valid.copy(signerDigests = setOf("other")),
                installed = installed,
                expectedVersion = Version.fromString("1.5.0"),
                requireSemanticVersionMatch = true,
                expectedSize = 80_000_000L,
                actualSize = 80_000_000L,
            )
        )
        assertEquals(
            UpdateApkRejectionReason.VERSION_CODE_NOT_NEWER,
            UpdateApkValidationPolicy.validate(
                candidate = valid.copy(versionCode = 10400L),
                installed = installed,
                expectedVersion = Version.fromString("1.5.0"),
                requireSemanticVersionMatch = true,
                expectedSize = 0L,
                actualSize = 80_000_000L,
            )
        )
        assertEquals(
            UpdateApkRejectionReason.SIZE_MISMATCH,
            UpdateApkValidationPolicy.validate(
                candidate = valid,
                installed = installed,
                expectedVersion = Version.fromString("1.5.0"),
                requireSemanticVersionMatch = true,
                expectedSize = 100L,
                actualSize = 200L,
            )
        )
        assertNull(
            UpdateApkValidationPolicy.validate(
                candidate = valid.copy(packageName = "com.storm3ds.emulator.nightly"),
                installed = installed.copy(packageName = "com.storm3ds.emulator.nightly"),
                expectedVersion = Version.fromString("1.5.0"),
                requireSemanticVersionMatch = false,
                expectedSize = 0L,
                actualSize = 100L,
            )
        )
    }

    @Test
    fun `http redirect helper permits safe https and relative targets while blocking downgrades`() {
        assertEquals(
            "https://objects.githubusercontent.com/file.apk",
            HttpRedirectHelper.resolveSafeRedirectUrl(
                "https://github.com/ReiKatari/STORM_3DS/releases/download/1.5.0/STORM_3DS_1.5.0.apk",
                "https://objects.githubusercontent.com/file.apk",
            )
        )
        assertEquals(
            "https://stormgamesworld.ru/uploads/programs/storm_3ds/STORM_3DS_1.5.0.apk",
            HttpRedirectHelper.resolveSafeRedirectUrl(
                "https://stormgamesworld.ru/api/programs/releases?repo=STORM_3DS",
                "/uploads/programs/storm_3ds/STORM_3DS_1.5.0.apk",
            )
        )
        var downgradeRejected = false
        try {
            HttpRedirectHelper.resolveSafeRedirectUrl(
                "https://github.com/ReiKatari/STORM_3DS",
                "http://insecure.example.com/update.apk",
            )
        } catch (_: java.io.IOException) {
            downgradeRejected = true
        }
        assertTrue("HTTPS to HTTP downgrade redirect must throw IOException", downgradeRejected)

        var badSchemeRejected = false
        try {
            HttpRedirectHelper.resolveSafeRedirectUrl(
                "https://github.com/ReiKatari/STORM_3DS",
                "file:///etc/passwd",
            )
        } catch (_: java.io.IOException) {
            badSchemeRejected = true
        }
        assertTrue("Non-http(s) redirect scheme must throw IOException", badSchemeRejected)
    }

    @Test
    fun `z3ds extension is supported in ThreeDS and CompressedRomFileProcessor`() {
        assertTrue("z3ds must be in NATIVE_3DS_EXTENSIONS", ThreeDS.isNative3dsExtension("z3ds"))
        assertTrue("z3ds must be supported", ThreeDS.isSupportedExtension("z3ds"))
        assertEquals(3, CompressedRomFileProcessor.romEntryPriority("game.z3ds"))
        assertEquals(400, ThreeDS.TOP_SCREEN_WIDTH)
        assertEquals(240, ThreeDS.TOP_SCREEN_HEIGHT)
    }

    @Test
    fun `single screen 3d depth, updater, performance, and bugfix guards hold`() {
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val srcCpp = File("src/main/cpp/jni").takeIf { it.exists() } ?: File("app/src/main/cpp/jni")
        val resDir = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val coreDir = File("../core/src").takeIf { it.exists() } ?: File("core/src")

        // Crisp single-image 3D depth shaders (no double-image eye blur)
        val vkGyro = File(coreDir, "video_core/host_shaders/vulkan_present_gyro.frag").readText()
        val glGyro = File(coreDir, "video_core/host_shaders/opengl_present_gyro.frag").readText()
        assertFalse("vulkan_present_gyro.frag must not blend left and right eyes", "mix(left_col, right_col" in vkGyro)
        assertFalse("opengl_present_gyro.frag must not blend left and right eyes", "mix(left_col, right_col" in glGyro)
        assertTrue("vulkan_present_gyro.frag must compute EstimateSceneDepth", "EstimateSceneDepth" in vkGyro)
        assertTrue("opengl_present_gyro.frag must compute EstimateSceneDepth", "EstimateSceneDepth" in glGyro)

        val extCpp = File(srcCpp, "storm3ds_extensions.cpp").readText()
        assertTrue("setRender3dMode must request live shader update", "shader_update_requested = true" in extCpp)

        val arraysXml = File(resDir, "values/arrays.xml").readText()
        val offIdx = arraysXml.indexOf("<item>off</item>")
        val gyroIdx = arraysXml.indexOf("<item>gyro_parallax</item>")
        val sbsIdx = arraysXml.indexOf("<item>sbs_xr</item>")
        assertTrue("gyro_parallax must be ordered immediately after off in arrays.xml", offIdx in 0 until gyroIdx && gyroIdx < sbsIdx)

        // End-to-end updater checks
        val manualTxt = File(srcJava, "com/storm3ds/emulator/ui/settings/ManualUpdateChecker.kt").readText()
        assertTrue("ManualUpdateChecker must use UpdateEntryPoint", "UpdateEntryPoint" in manualTxt)
        assertTrue("ManualUpdateChecker must install via UpdateInstallManager", "updateInstallManager" in manualTxt)

        val installMgrTxt = File(srcJava, "com/storm3ds/emulator/github/services/GitHubUpdateInstallManager.kt").readText()
        assertTrue("GitHubUpdateInstallManager must inspect apkContentsSigners", "apkContentsSigners" in installMgrTxt)
        assertTrue("GitHubUpdateInstallManager must check canRequestPackageInstalls", "canRequestPackageInstalls" in installMgrTxt)

        // Performance checks
        val vkPresentTxt = File(coreDir, "video_core/renderer_vulkan/vk_present_window.cpp").readText()
        assertFalse("vk_present_window.cpp must not stall with eAllCommands barriers", "eAllCommands" in vkPresentTxt)

        val glStreamTxt = File(coreDir, "video_core/renderer_opengl/gl_stream_buffer.cpp").readText()
        assertTrue("gl_stream_buffer.cpp must support GLAD_GL_EXT_buffer_storage", "GLAD_GL_EXT_buffer_storage" in glStreamTxt)

        val vkFenceTxt = File(coreDir, "video_core/renderer_vulkan/vk_master_semaphore.cpp").readText()
        assertTrue("vk_master_semaphore.cpp must retry eErrorInitializationFailed", "eErrorInitializationFailed" in vkFenceTxt)

        val melonTxt = File(srcJava, "com/storm3ds/emulator/MelonEmulator.kt").readText()
        assertTrue("3ds_spirv_opt must default to false", """prefs.getBoolean("3ds_spirv_opt", false)""" in melonTxt)
        assertTrue("3ds_log_filter must default to *:Warning", """prefs.getString("3ds_log_filter", "*:Warning")""" in melonTxt)

        // Bugfixes
        val saveStatesTxt = File(srcJava, "com/storm3ds/emulator/impl/FileSystemSaveStatesRepository.kt").readText()
        assertTrue("FileSystemSaveStatesRepository must copy native .cst on duplicate", "copyNativeCstForSlot" in saveStatesTxt)

        val cheatsLoaderTxt = File(srcJava, "com/storm3ds/emulator/common/cheats/BundledMmjCheatsLoader.kt").readText()
        assertTrue("BundledMmjCheatsLoader must expose populateAllBundled3dsCheats", "populateAllBundled3dsCheats" in cheatsLoaderTxt)
    }

    @Test
    fun `desktop qt frontend includes bcxi z3ds storm theme hidpi scale and gyro3d`() {
        val coreDir = File("../core/src").canonicalFile.let {
            if (it.exists()) it else File("core/src")
        }
        val gameListCpp = File(coreDir, "citra_qt/game_list.cpp").readText()
        assertTrue("game_list.cpp must support bcxi", "QStringLiteral(\"bcxi\")" in gameListCpp)
        assertTrue("game_list.cpp must support z3ds", "QStringLiteral(\"z3ds\")" in gameListCpp)

        val uiSettingsCpp = File(coreDir, "citra_qt/uisettings.cpp").readText()
        assertTrue("uisettings.cpp must register storm_flagship theme", "storm_flagship" in uiSettingsCpp)

        val citraQtCpp = File(coreDir, "citra_qt/citra_qt.cpp").readText()
        assertTrue("citra_qt.cpp must use STORM 3DS branding", "QStringLiteral(\"STORM 3DS\")" in citraQtCpp)
        assertTrue("citra_qt.cpp must support ui_scale startup scaling", "ApplyConfiguredUiScaleBeforeQApp" in citraQtCpp)

        val enhCpp = File(coreDir, "citra_qt/configuration/configure_enhancements.cpp").readText()
        assertTrue("configure_enhancements.cpp must expose GyroParallax", "GyroParallax" in enhCpp)
    }

    @Test
    fun `system 3ds setup dialog uses unified STORM watermelon components without raw material controls`() {
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val setupTxt = File(srcJava, "com/storm3ds/emulator/ui/settings/System3dsSetupDialog.kt").readText()

        assertTrue("System3dsSetupDialog must use WatermelonSwitch", "WatermelonSwitch(" in setupTxt)
        assertTrue("System3dsSetupDialog must use SetupSectionCard", "SetupSectionCard" in setupTxt)
        assertTrue("System3dsSetupDialog must use SetupSectionHeader", "SetupSectionHeader" in setupTxt)
        assertTrue("System3dsSetupDialog must use WatermelonMono typography", "WatermelonMono" in setupTxt)
        assertFalse("System3dsSetupDialog must not use raw Material OutlinedButton", "OutlinedButton(" in setupTxt)
        assertFalse("System3dsSetupDialog must not use raw Material OutlinedTextField", "OutlinedTextField(" in setupTxt)
        assertFalse("System3dsSetupDialog must not hardcode KeyBadge dark hex colors", "0xFF123B26" in setupTxt)
        assertFalse("System3dsSetupDialog must not use raw Material Switch", Regex("(?<![A-Za-z0-9_])Switch\\(").containsMatchIn(setupTxt))
    }

    @Test
    fun `storm compiler core optimizations and desktop android mode 3 wiring are present`() {
        val coreDir = File("../core/src").canonicalFile.let {
            if (it.exists()) it else File("core/src")
        }
        val patchesDir = File("../core/patches").canonicalFile.let {
            if (it.exists()) it else File("core/patches")
        }
        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")

        val dynarmicCpp = File(coreDir, "core/arm/dynarmic/arm_dynarmic.cpp").readText()
        assertTrue("arm_dynarmic.cpp must configure ARM64 absolute_offset_page_table", "absolute_offset_page_table = true" in dynarmicCpp)
        assertTrue("arm_dynarmic.cpp must expose generation-coherent RO cache", "ResetRoCache" in dynarmicCpp)
        assertTrue("arm_dynarmic.cpp must configure STORM Compiler code cache tiers", "kMaxCacheMb" in dynarmicCpp)

        val shaderJitCpp = File(coreDir, "video_core/shader/shader_jit.cpp").readText()
        assertTrue("shader_jit.cpp must maintain 1-entry MRU shader cache", "last_cache_key" in shaderJitCpp)

        val vmMgrH = File(coreDir, "core/hle/kernel/vm_manager.h").readText()
        assertTrue("vm_manager.h must expose GetGeneration", "GetGeneration()" in vmMgrH)

        val patchTxt = File(patchesDir, "storm_dynarmic_compiler.patch").readText()
        assertTrue("Dynarmic patch must include ARM64 FastDispatch", "LinkTarget::FastDispatch" in patchTxt)
        assertTrue("Dynarmic patch must pass extend32 for absolute page table", "extend32" in patchTxt)
        assertTrue("Dynarmic patch must guard VerificationPass in Release", "#ifndef NDEBUG" in patchTxt)

        val prefSystem = File(resRoot, "xml/pref_system.xml").readText()
        assertTrue(
            "pref_system.xml 3ds_jit_mode must default to auto",
            Regex("""android:key="3ds_jit_mode"[\s\S]*?android:defaultValue="auto"""").containsMatchIn(prefSystem),
        )
        val arraysXml = File(resRoot, "values/arrays.xml").readText()
        for (profile in listOf("auto", "compatibility", "balanced", "performance", "ultra")) {
            assertTrue("arrays.xml must include STORM Compiler profile $profile", "<item>$profile</item>" in arraysXml)
        }

        val melonTxt = File(srcJava, "com/storm3ds/emulator/MelonEmulator.kt").readText()
        assertTrue("MelonEmulator must resolve 5-profile StormCompilerProfile", "StormCompilerProfile.resolve(" in melonTxt)

        val dbgUi = File(coreDir, "citra_qt/configuration/configure_debug.ui").readText()
        assertTrue("configure_debug.ui must expose storm_jit_mode_combo", "storm_jit_mode_combo" in dbgUi)
    }

    @Test
    fun `azahar 2127 p0 p1 ports and bcxi headless secondary surface guards are intact`() {
        val coreDir = File("../core/src").canonicalFile.let {
            if (it.exists()) it else File("core/src")
        }
        val appMain = File("src/main").takeIf { it.exists() } ?: File("app/src/main")

        val vkRenderer = File(coreDir, "video_core/renderer_vulkan/renderer_vulkan.cpp").readText()
        assertTrue("renderer_vulkan.cpp must define HasValidSecondarySurface", "HasValidSecondarySurface" in vkRenderer)
        assertTrue("renderer_vulkan.cpp must guard swapchain creation with HasValidSecondarySurface", "HasValidSecondarySurface(secondary_window)" in vkRenderer)

        val stylesXml = File(appMain, "res/values/styles.xml").readText()
        assertTrue("EmulatorTheme must define colorSurface for Material dialogs", "colorSurface" in stylesXml)

        val manifestXml = File(appMain, "AndroidManifest.xml").readText()
        assertTrue("AndroidManifest.xml must declare ACCESS_LOCAL_NETWORK", "android.permission.ACCESS_LOCAL_NETWORK" in manifestXml)
        listOf(".z3ds", ".Z3DS", ".ZCCI", ".ZCXI", ".ZCIA", ".Z3DSX", ".BCCI", ".BCXI", ".BCIA").forEach { ext ->
            assertTrue("AndroidManifest.xml must include extension $ext", ext in manifestXml)
        }

        val extCpp = File(appMain, "cpp/jni/storm3ds_extensions.cpp").readText()
        assertTrue("storm3ds_extensions.cpp must expose setAdrenoTurbo", "setAdrenoTurbo" in extCpp)
        assertTrue("storm3ds_extensions.cpp must expose areAllBciaTitlesInstalled", "areAllBciaTitlesInstalled" in extCpp)

        val melonKt = File(appMain, "java/com/storm3ds/emulator/MelonEmulator.kt").readText()
        assertTrue("MelonEmulator.kt must dispatch use_limit_frames_ahead_of_gpu", "use_limit_frames_ahead_of_gpu" in melonKt)

        val repoKt = File(appMain, "java/com/storm3ds/emulator/impl/FileSystemRomsRepository.kt").readText()
        assertTrue("FileSystemRomsRepository.kt must filter dotfiles with startsWith(\".\")", """startsWith(".")""" in repoKt)

        val parcelKt = File(appMain, "java/com/storm3ds/emulator/parcelables/RomConfigParcelable.kt").readText()
        val readMatches = Regex("""(\w+)\s*=\s*parcel\.readNullable""").findAll(parcelKt).map { it.groupValues[1] }.toList()
        val writeMatches = Regex("""dest\.writeNullable\w+\(romConfig\.(\w+)\)""").findAll(parcelKt).map { it.groupValues[1] }.toList()
        assertTrue("RomConfigParcelable must read and write symmetric nullable fields", readMatches.isNotEmpty() && readMatches == writeMatches)
    }

    @Test
    fun `ergonomic layouts, redesigned updater dialogs, pause quick controls, and qt qss are wired for 1_9_0`() {
        val coreRoot = File("../core").canonicalFile.let { if (it.exists()) it else File("core") }
        val appMain = File("src/main").takeIf { it.exists() } ?: File("app/src/main")

        val layoutProvider = File(appMain, "java/com/storm3ds/emulator/impl/layout/DefaultLayoutProvider.kt").readText()
        listOf("C_STICK", "BUTTON_ZL", "BUTTON_ZR", "BUTTON_HOME", "BUTTON_PAUSE", "BUTTON_TOGGLE_EXTRA_BUTTONS").forEach { comp ->
            assertTrue("DefaultLayoutProvider must include $comp", comp in layoutProvider)
        }

        val updateDialogs = File(appMain, "java/com/storm3ds/emulator/ui/updates/StormUpdateDialogs.kt").readText()
        assertTrue("StormUpdateDialogs must expose showStormUpdateAvailableDialog", "fun showStormUpdateAvailableDialog(" in updateDialogs)
        val romListAct = File(appMain, "java/com/storm3ds/emulator/ui/romlist/RomListActivity.kt").readText()
        assertTrue("RomListActivity must use showStormUpdateAvailableDialog", "showStormUpdateAvailableDialog(" in romListAct)
        val manualChecker = File(appMain, "java/com/storm3ds/emulator/ui/settings/ManualUpdateChecker.kt").readText()
        assertTrue("ManualUpdateChecker must use showStormUpdateAvailableDialog", "showStormUpdateAvailableDialog(" in manualChecker)

        val pauseOpt = File(appMain, "java/com/storm3ds/emulator/ui/emulator/rom/RomPauseMenuOption.kt").readText()
        assertTrue("RomPauseMenuOption must define CYCLE_LAYOUT", "CYCLE_LAYOUT(" in pauseOpt)
        assertTrue("RomPauseMenuOption must define TOGGLE_MUTE", "TOGGLE_MUTE(" in pauseOpt)
        val pauseOverlay = File(appMain, "java/com/storm3ds/emulator/ui/emulator/ui/PauseMenuOverlay.kt").readText()
        assertTrue("PauseMenuOverlay must expose onQuick3dChanged", "onQuick3dChanged" in pauseOverlay)

        val coreCmake = File(coreRoot, "CMakeLists.txt").readText()
        assertTrue(
            "core/CMakeLists.txt must enable Qt update checker by default",
            Regex("""option\(ENABLE_QT_UPDATE_CHECKER\b[^\n]*\bON\)""").containsMatchIn(coreCmake),
        )
        val qtUpdateDialog = File(coreRoot, "src/citra_qt/update_dialog.cpp").readText()
        assertTrue("Qt UpdateDialog must render markdown release notes", "setMarkdown(" in qtUpdateDialog)
        val lightQss = File(coreRoot, "dist/qt_themes/storm_light/style.qss").readText()
        listOf("QSlider", "QTextBrowser", "QMessageBox").forEach { sel ->
            assertTrue("storm_light/style.qss must style $sel", sel in lightQss)
        }
    }

    @Test
    fun `retroarch librashader pipeline spans opengl texture mailbox, vulkan, jni, saf, and qt desktop`() {
        val coreDir = File("../core/src").canonicalFile.let { if (it.exists()) it else File("core/src") }
        val appMain = File("src/main").takeIf { it.exists() } ?: File("app/src/main")

        val glMailboxH = File(coreDir, "video_core/renderer_opengl/gl_texture_mailbox.h").readText()
        assertTrue("gl_texture_mailbox.h must store OpenGL::OGLTexture color", "OpenGL::OGLTexture color" in glMailboxH)
        val glMailboxCpp = File(coreDir, "video_core/renderer_opengl/gl_texture_mailbox.cpp").readText()
        assertTrue("gl_texture_mailbox.cpp must attach GL_TEXTURE_2D", "glFramebufferTexture2D" in glMailboxCpp)

        val libraCpp = File(coreDir, "video_core/storm_librashader.cpp").readText()
        listOf(
            "AndroidGlProcLoader",
            "GlStateGuard",
            "libra_gl_filter_chain_set_param",
            "libra_vk_filter_chain_set_param",
            "libra_preset_get_runtime_params",
            "PresetCleanupGuard",
        ).forEach { sym ->
            assertTrue("storm_librashader.cpp must implement $sym", sym in libraCpp)
        }

        val extCpp = File(appMain, "cpp/jni/storm3ds_extensions.cpp").readText()
        listOf("configureLibrashader", "queryLibrashaderParams", "consumeLibrashaderDiagnostics").forEach { sym ->
            assertTrue("storm3ds_extensions.cpp must export $sym", sym in extCpp)
        }

        val melonKt = File(appMain, "java/com/storm3ds/emulator/MelonEmulator.kt").readText()
        assertTrue("MelonEmulator must delegate diagnostics to NativeLibrary", "NativeLibrary.consumeLibrashaderDiagnostics()" in melonKt)
        assertTrue("MelonEmulator must expose queryRetroArchShaderParameters", "fun queryRetroArchShaderParameters(" in melonKt)

        val repoKt = File(appMain, "java/com/storm3ds/emulator/impl/SharedPreferencesSettingsRepository.kt").readText()
        assertTrue("SAF staging must check directory writability", "isDirectoryWritable(" in repoKt)
        assertTrue("SAF staging must copy #reference chains", "RetroArchShaderPreset.referencePaths(" in repoKt)

        val qtEnhancements = File(coreDir, "citra_qt/configuration/configure_enhancements.cpp").readText()
        assertTrue("Qt ConfigureEnhancements must expose OpenRetroArchParametersDialog", "OpenRetroArchParametersDialog" in qtEnhancements)
        val qtConfig = File(coreDir, "citra_qt/configuration/config.cpp").readText()
        assertTrue("QtConfig must persist librashader_preset_path", "Settings::values.librashader_preset_path" in qtConfig)
    }

    @Test
    fun `saves use saves dir without Nintendo 3DS and quicksaves use quicksaves dir`() {
        val coreRoot = File("../core").canonicalFile.let { if (it.exists()) it else File("core") }
        val appMain = File("src/main").takeIf { it.exists() } ?: File("app/src/main")

        val nativeCpp = File(appMain, "cpp/jni/native.cpp").readText()
        assertTrue("SDMCDir must map to saves/", "user_dir + \"saves/\"" in nativeCpp)
        assertTrue("StatesDir must map to quicksaves/", "user_dir + \"quicksaves/\"" in nativeCpp)
        assertFalse("SDMCDir must not use sdmc/", "user_dir + \"sdmc/\"" in nativeCpp)

        val sdSaveCpp = File(coreRoot, "src/core/file_sys/archive_source_sd_savedata.cpp").readText()
        assertTrue("archive_source_sd_savedata.cpp must guard Nintendo 3DS on Android", "#ifdef ANDROID" in sdSaveCpp)

        val melonKt = File(appMain, "java/com/storm3ds/emulator/MelonEmulator.kt").readText()
        assertTrue("resolveCstFileForSlot must use quicksaves", "\"quicksaves\"" in melonKt)
        val ssRepoKt = File(appMain, "java/com/storm3ds/emulator/impl/FileSystemSaveStatesRepository.kt").readText()
        assertTrue("FileSystemSaveStatesRepository must resolve quicksaves", "quicksaves" in ssRepoKt)
        val ssOverlay = File(appMain, "java/com/storm3ds/emulator/ui/emulator/ui/SaveStatesOverlay.kt").readText()
        assertTrue("SaveStatesOverlay must cache-bust slot thumbnails", "memoryCacheKey" in ssOverlay)
    }

    @Test
    fun `covers and badges default to off and 3ds gametdb urls resolve cleanly`() {
        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val prefRoms = File(resRoot, "xml/pref_roms.xml").readText()
        for (key in listOf(
            "rom_ra_covers_enabled",
            "rom_ra_badges_enabled",
            "rom_gametdb_3d_covers_enabled",
        )) {
            assertTrue(
                "$key must default to false",
                Regex("""android:key="$key"[\s\S]*?android:defaultValue="false"""").containsMatchIn(prefRoms),
            )
        }
        for (key in listOf("rom_libretro_covers_enabled", "rom_gametdb_2d_covers_enabled")) {
            assertTrue(
                "$key must default to true",
                Regex("""android:key="$key"[\s\S]*?android:defaultValue="true"""").containsMatchIn(prefRoms),
            )
        }

        assertEquals("https://art.gametdb.com/3ds/cover3D/US/AMKE.png", getGameTdbCover3dUrl("AMKE", "Mario Kart 7 (USA).3ds"))
        assertEquals("https://art.gametdb.com/3ds/cover/US/AMKE.png", getGameTdbCover2dUrl("AMKE", "Mario Kart 7 (USA).3ds"))

        val appMain = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val detailsUi = File(appMain, "com/storm3ds/emulator/ui/romdetails/ui/RomDetailsScreen.kt").readText()
        assertTrue("RomDetailsScreen must render UnifiedBackButton", "UnifiedBackButton" in detailsUi)
        val statsAct = File(appMain, "com/storm3ds/emulator/ui/stats/PlayerStatsActivity.kt").readText()
        assertTrue("PlayerStatsActivity must render UnifiedBackButton", "UnifiedBackButton" in statsAct)
    }

    @Test
    fun `device optimization thermal throttling and 3ds vulkan compat profiles are wired`() {
        val appMain = File("src/main").takeIf { it.exists() } ?: File("app/src/main")
        val vulkanJson = File(appMain, "assets/vulkan_compat.json").readText()
        assertTrue("vulkan_compat.json must include 3DS profiles", "Mario Kart 7" in vulkanJson || "Luigi" in vulkanJson)
        val emuAct = File(appMain, "java/com/storm3ds/emulator/ui/emulator/EmulatorActivity.kt").readText()
        assertTrue("EmulatorActivity must register OnThermalStatusChangedListener", "OnThermalStatusChangedListener" in emuAct)
        val appClass = File(appMain, "java/com/storm3ds/emulator/MelonDSApplication.kt").readText()
        assertTrue("MelonDSApplication must implement onTrimMemory", "override fun onTrimMemory" in appClass)
    }

    @Test
    fun `retroachievements hashing progression win filters sort orders and spectator mode work`() {
        val bytes = "NCCH_3DS_TEST_HEADER".toByteArray(Charsets.UTF_8)
        val h1 = ThreeDsRomFileProcessor.compute3dsHashFromBytes(bytes, 0x0004000000030800L, 1024L, "mk7.3ds")
        val h2 = ThreeDsRomFileProcessor.compute3dsHashFromBytes(bytes, 0x0004000000030800L, 1024L, "mk7.3ds")
        assertEquals(32, h1.length)
        assertEquals(h1, h2)
        assertTrue(h1.all { it in '0'..'9' || it in 'a'..'f' })

        val progAch = RAAchievement(
            id = 1L, gameId = RAGameId(10L), setId = RASetId(1L),
            totalAwardsCasual = 10, totalAwardsHardcore = 5,
            title = "Beat World 1 [p]", description = "Clear stage",
            points = 10, displayOrder = 1,
            badgeUrlUnlocked = URL("https://example.com/u.png"),
            badgeUrlLocked = URL("https://example.com/l.png"),
            memoryAddress = "0x01", type = RAAchievement.Type.CORE,
            categoryTag = "progression",
        )
        val winAch = progAch.copy(id = 2L, title = "Credits [w]", categoryTag = "win_condition")
        assertTrue(progAch.isProgression())
        assertTrue(AchievementTypeFilter.Progression.matchesAchievement(progAch))
        assertTrue(winAch.isWinCondition())
        assertTrue(AchievementTypeFilter.WinCondition.matchesAchievement(winAch))
        assertEquals(listOf(0, 1, 2, 3), AchievementSortOrder.entries.map { it.displayOrder })

        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val prefMain = File(resRoot, "xml/pref_main.xml").readText()
        assertFalse("settings_home_retroachievements must be visible", "settings_home_retroachievements\"\n                app:isPreferenceVisible=\"false\"" in prefMain)
        val prefRa = File(resRoot, "xml/pref_retroachievements.xml").readText()
        assertTrue("pref_retroachievements must include ra_spectator_mode", "ra_spectator_mode" in prefRa)
    }

    @Test
    fun `multiplayer lan udp beacon normalization and endpoint parsing work cleanly`() {
        assertTrue(MelonEmulator.normalizeLanRoomName("A", "P").length in 3..20)
        assertTrue(MelonEmulator.normalizeLanRoomName("X", "Player").length in 3..20)
        assertEquals(20, MelonEmulator.normalizeLanRoomName("VeryLongRoomNameExceedingLimit", "Player").length)

        val payload = MelonEmulator.buildLanBeaconPayload("Race Room", "192.168.1.10", 24872, 2, 6, "Mario Kart 7")
        val parsed = MelonEmulator.parseLanBeaconPayload(payload, "192.168.1.44")
        assertEquals("Race Room|192.168.1.44:24872|2/6|Mario Kart 7", parsed)
        assertEquals("10.0.0.5" to 25000, MelonEmulator.parseHostAndPort("10.0.0.5:25000"))
        assertEquals("10.0.0.5" to 24872, MelonEmulator.parseHostAndPort("10.0.0.5"))
    }

    @Test
    fun `android sgw upload prefix and qt update checker support new releases`() {
        val rel = ReleaseDto(
            tagName = "1.10.0",
            name = "STORM 3DS 1.10.0",
            body = "Release notes",
            createdAt = "2026-11-26T00:00:00Z",
            publishedAt = "2026-11-26T00:00:00Z",
            htmlUrl = "$STORM_GAMES_WORLD_RELEASE_URL_PREFIX&tag=1.10.0",
            draft = false,
            prerelease = false,
            assets = listOf(
                AssetDto(
                    id = 10L,
                    url = "$STORM_GAMES_WORLD_HOST/uploads/programs/STORM_3DS_1.10.0.apk",
                    name = "STORM_3DS_1.10.0.apk",
                    size = 123456L,
                    contentType = APK_CONTENT_TYPE,
                ),
            ),
        )
        val selected = GitHubReleaseSelector.selectProduction(
            releases = listOf(rel),
            currentVersion = Version.fromString("1.9.0"),
            channel = GitHubUpdateChannel.STABLE,
            skippedVersion = null,
        )
        assertNotNull("SGW direct /uploads/programs/ URL must be accepted", selected)
        assertEquals("1.10.0", selected!!.release.tagName)

        val coreRoot = File("../core").canonicalFile.let { if (it.exists()) it else File("core") }
        val checkerCpp = File(coreRoot, "src/citra_qt/update_checker.cpp").readText()
        assertTrue("update_checker.cpp must read SGW notes field", "JsonString(rel, \"notes\")" in checkerCpp)
        assertTrue("update_checker.cpp must unwrap repository.releases", "parsed[\"repository\"][\"releases\"]" in checkerCpp)
    }

    @Test
    fun `settings preference arrays match across all locales and crash guards hold`() {
        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val proguardFile = File("proguard-rules.pro").takeIf { it.exists() } ?: File("app/proguard-rules.pro")
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        val andNs = "http://schemas.android.com/apk/res/android"
        val appNs = "http://schemas.android.com/apk/res-auto"

        val localeDirs = resRoot.listFiles { f -> f.isDirectory && f.name.startsWith("values") }
            ?.sortedBy { it.name }
            ?: emptyList()
        assertTrue("Must have all 10 locale directories", localeDirs.size >= 10)

        val arraysByLocale = mutableMapOf<String, MutableMap<String, List<String>>>()
        for (dir in localeDirs) {
            val map = mutableMapOf<String, List<String>>()
            for (xmlFile in dir.listFiles { f -> f.extension == "xml" } ?: emptyArray()) {
                val doc = factory.newDocumentBuilder().parse(xmlFile)
                val arrayNodes = doc.getElementsByTagName("string-array")
                for (i in 0 until arrayNodes.length) {
                    val el = arrayNodes.item(i) as org.w3c.dom.Element
                    val name = el.getAttribute("name")
                    val items = mutableListOf<String>()
                    val itemNodes = el.getElementsByTagName("item")
                    for (j in 0 until itemNodes.length) {
                        items += itemNodes.item(j).textContent.trim()
                    }
                    map[name] = items
                }
            }
            arraysByLocale[dir.name] = map
        }

        val baseArrays = arraysByLocale.getValue("values")
        val xmlDir = File(resRoot, "xml")
        for (prefXml in xmlDir.listFiles { f -> f.name.startsWith("pref_") && f.extension == "xml" } ?: emptyArray()) {
            val doc = factory.newDocumentBuilder().parse(prefXml)
            val allNodes = doc.getElementsByTagName("*")
            for (i in 0 until allNodes.length) {
                val el = allNodes.item(i) as org.w3c.dom.Element
                val tag = el.tagName
                if (!tag.contains("ListPreference") && tag != "com.storm3ds.emulator.ui.settings.preferences.SoftwareInputBehaviourPreference") {
                    continue
                }
                val entriesAttr = el.getAttributeNS(andNs, "entries").ifBlank { el.getAttributeNS(appNs, "entries") }
                val valuesAttr = el.getAttributeNS(andNs, "entryValues").ifBlank { el.getAttributeNS(appNs, "entryValues") }
                if (!entriesAttr.startsWith("@array/") || !valuesAttr.startsWith("@array/")) {
                    continue
                }
                val entriesName = entriesAttr.removePrefix("@array/")
                val valuesName = valuesAttr.removePrefix("@array/")
                val valuesItems = baseArrays[valuesName] ?: emptyList()
                val key = el.getAttributeNS(andNs, "key")

                for ((localeName, locMap) in arraysByLocale) {
                    val locEntries = locMap[entriesName] ?: baseArrays[entriesName]
                    val locValues = locMap[valuesName] ?: valuesItems
                    assertNotNull("Missing $entriesName for $key in $localeName", locEntries)
                    assertEquals(
                        "${prefXml.name} key=$key ($entriesName vs $valuesName) length mismatch in $localeName",
                        locValues.size,
                        locEntries!!.size,
                    )
                }

                val defaultVal = el.getAttributeNS(andNs, "defaultValue")
                if (defaultVal.isNotBlank() && !defaultVal.startsWith("@array/") && valuesItems.isNotEmpty()) {
                    assertTrue(
                        "${prefXml.name} key=$key defaultValue=$defaultVal missing from $valuesName",
                        defaultVal in valuesItems,
                    )
                }
            }
        }

        // Guard 1: Firmware nickname does not conflict useSimpleSummaryProvider with .summary updates
        val prefFw = File(resRoot, "xml/pref_internal_firmware_settings.xml").readText()
        assertFalse(
            "firmware_settings_nickname must not set useSimpleSummaryProvider=true while code sets .summary",
            "firmware_settings_nickname" in prefFw && "useSimpleSummaryProvider=\"true\"" in prefFw,
        )

        // Guard 2: StoragePickerPreference loop uses 0 until count (never 0..count)
        val storagePickerTxt = File(srcJava, "com/storm3ds/emulator/ui/settings/preferences/StoragePickerPreference.kt").readText()
        assertTrue("StoragePickerPreference must iterate 0 until count", "for (i in 0 until count)" in storagePickerTxt)

        // Guard 3: BasePreferenceFragment guards detached fragments inside view.post/rv.post
        val baseFragTxt = File(srcJava, "com/storm3ds/emulator/ui/settings/fragments/BasePreferenceFragment.kt").readText()
        assertTrue("BasePreferenceFragment must guard isAdded inside post callbacks", "isAdded && context != null" in baseFragTxt)

        // Guard 4: VideoPreferencesFragment guards lateinit properties on subscreens and avoids ListPreference.summaryProvider conflict
        val videoFragTxt = File(srcJava, "com/storm3ds/emulator/ui/settings/fragments/VideoPreferencesFragment.kt").readText()
        assertTrue("VideoPreferencesFragment must guard dualScreenPresetsPreference initialization", "this::dualScreenPresetsPreference.isInitialized" in videoFragTxt)
        assertTrue("VideoPreferencesFragment must guard adrenoVulkanDriverManager in onResume", "::adrenoVulkanDriverManager.isInitialized" in videoFragTxt)
        assertFalse("VideoPreferencesFragment must not set summary = \"%s\" after SummaryProvider", "videoFilteringPreference.summary = \"%s\"" in videoFragTxt)

        // Guard 5: ProGuard keeps custom preferences
        val proguardTxt = proguardFile.readText()
        assertTrue(
            "proguard-rules.pro must keep ui.settings.preferences.**",
            "-keep class com.storm3ds.emulator.ui.settings.preferences.** { *; }" in proguardTxt,
        )
    }

    @Test
    fun `setup 3ds dialog jni local ref hygiene and stable-only update channel hold`() {
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val coreDir = File("../core").canonicalFile.let { if (it.exists()) it else File("core") }

        // 1. android_utils.cpp cleans up local JNI references to prevent local ref table overflow
        val androidUtilsTxt = File(coreDir, "src/common/android_utils.cpp").readText()
        assertTrue("GetUserDirectory must DeleteLocalRef(j_user_directory)", "DeleteLocalRef(j_user_directory)" in androidUtilsTxt)
        assertTrue("GetBuildFlavor must DeleteLocalRef(jflavor)", "DeleteLocalRef(jflavor)" in androidUtilsTxt)
        assertTrue("Single-path JNI wrapper must DeleteLocalRef(j_filepath)", "DeleteLocalRef(j_filepath)" in androidUtilsTxt)

        // 2. System3dsSetupDialog runs native loading/queries on Dispatchers.IO via LaunchedEffect
        val setupTxt = File(srcJava, "com/storm3ds/emulator/ui/settings/System3dsSetupDialog.kt").readText()
        assertTrue("System3dsSetupDialog must use LaunchedEffect", "LaunchedEffect(" in setupTxt)
        assertTrue("System3dsSetupDialog must use Dispatchers.IO", "Dispatchers.IO" in setupTxt)
        assertTrue("System3dsSetupDialog must bind NativeLibrary.setUserDirectory", "NativeLibrary.setUserDirectory" in setupTxt)

        // 3. Update channel only offers Stable across all 10 locales and defaults to STABLE
        val localeDirs = resRoot.listFiles { f -> f.isDirectory && f.name.startsWith("values") }
            ?.sortedBy { it.name }
            ?: emptyList()
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
        for (dir in localeDirs) {
            val arraysFile = File(dir, "arrays.xml")
            if (!arraysFile.exists()) continue
            val doc = factory.newDocumentBuilder().parse(arraysFile)
            val arrays = doc.getElementsByTagName("string-array")
            for (i in 0 until arrays.length) {
                val el = arrays.item(i) as org.w3c.dom.Element
                val name = el.getAttribute("name")
                if (name == "update_channel_options" || name == "update_channel_values") {
                    val items = el.getElementsByTagName("item")
                    assertEquals("${dir.name}/arrays.xml $name must only have 1 option (stable)", 1, items.length)
                    if (name == "update_channel_values") {
                        assertEquals("stable", items.item(0).textContent.trim())
                    }
                }
            }
        }
        assertEquals(GitHubUpdateChannel.STABLE, GitHubUpdateChannel.fromPreference("stable_and_prerelease"))
        assertEquals(GitHubUpdateChannel.STABLE, GitHubUpdateChannel.fromPreference("stable"))
    }

    @Test
    fun `release 1_11_0 enforces zero v version prefixes, list selectors, lower skin-safe layout, and jni hygiene`() {
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val coreDir = File("../core").canonicalFile.let { if (it.exists()) it else File("core") }

        // 1. Zero leading v before app/os version labels
        val updateDialogs = File(srcJava, "com/storm3ds/emulator/ui/updates/StormUpdateDialogs.kt").readText()
        assertFalse("StormUpdateDialogs must not display v prefix", ("\"" + "v$" + "clean") in updateDialogs)
        assertFalse("StormUpdateDialogs badge must not prepend v", ("\"" + "v$" + "{versionBadge") in updateDialogs)

        val bootScreen = File(srcJava, "com/storm3ds/emulator/ui/emulator/composables/Console3DBootScreen.kt").readText()
        assertFalse("BootScreen OS text must not contain v11.17", "v11.17" in bootScreen)

        val qtUpdateDialog = File(coreDir, "src/citra_qt/update_dialog.cpp").readText()
        assertFalse("Qt UpdateDialog must not prepend QStringLiteral(\"v\")", "QStringLiteral(\"v\")" in qtUpdateDialog)

        // 2. Zero arrow steppers; popup list dialogs/menus in setup, pause 3D, and translator settings
        val setupTxt = File(srcJava, "com/storm3ds/emulator/ui/settings/System3dsSetupDialog.kt").readText()
        assertFalse("SetupIconStepperButton arrow cycler must be removed", "SetupIconStepperButton" in setupTxt)
        assertFalse("System3dsSetupDialog must not duplicate 3D mode selector", "3ds_render_mode" in setupTxt)

        val pauseTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/ui/PauseMenuOverlay.kt").readText()
        assertTrue("Pause 3D quick selector must use selectable modal dialog", "showStereo3dDialog" in pauseTxt && "PauseStereo3dModal(" in pauseTxt)

        val translatorTxt = File(srcJava, "com/storm3ds/emulator/translator/ui/TranslatorSettingsBottomSheet.kt").readText()
        assertTrue("TranslatorSettings must open choice dialogs instead of tap-cycling", "showEngineDialog" in translatorTxt && "showTriggerModeDialog" in translatorTxt && "showOverlayStyleDialog" in translatorTxt)

        // 3. Skin-aware lower default portrait layout & skin contrast fixes
        val layoutTxt = File(srcJava, "com/storm3ds/emulator/impl/layout/DefaultLayoutProvider.kt").readText()
        assertTrue("DefaultLayoutProvider must check video_console_skin_enabled", "video_console_skin_enabled" in layoutTxt)
        assertTrue("DefaultLayoutProvider must reserve skinHingeGap and minDeckHeight/minSkinY", "skinHingeGap" in layoutTxt && ("minSkinY" in layoutTxt || "minDeckHeight" in layoutTxt))

        val skinTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/skin/ConsoleSkinOverlayView.kt").readText()
        assertTrue("ConsoleSkinOverlayView must auto-adjust light surface brand text contrast", "effectiveBrandColor" in skinTxt)
        assertFalse(
            "Landscape drawLandscapeLayout must not paint duplicate decorative SELECT|HOME|START pills over real controls",
            Regex("""private fun DrawScope\.drawLandscapeLayout\b.*?^private fun DrawScope\.drawLandscapeSideWing""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE))
                .find(skinTxt)?.value?.contains("drawSelectHomeStartBar(") == true,
        )

        // 4. Shared JNI declarations in android_utils.h must use extern, not header-static
        val androidUtilsH = File(coreDir, "src/common/android_utils.h").readText()
        assertTrue("android_utils.h must declare extern JavaVM* g_jvm", "extern JavaVM* g_jvm;" in androidUtilsH)
        assertFalse("android_utils.h must not declare static JavaVM* g_jvm", "static JavaVM* g_jvm" in androidUtilsH)
        assertTrue("Qt UpdateDialog must select localized release notes", "SelectLocalizedReleaseNotes(" in qtUpdateDialog)
    }

    @Test
    fun `update changelog selector picks system language across markdown headings and comment markers`() {
        val mdNotes = """
            # STORM 3DS 1.11.0

            ## Русский
            - Исправлен ввод и раскладка

            ## English
            - Fixed input and layout

            ## Deutsch
            - Eingabe und Layout behoben

            ## Bahasa Indonesia
            - Tata letak diperbaiki

            ## 日本語
            - レイアウト修正

            ## Português
            - Layout corrigido

            ## 简体中文
            - 修复布局
        """.trimIndent()

        assertTrue(com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(mdNotes, java.util.Locale("ru", "RU")).contains("Исправлен ввод"))
        assertTrue(com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(mdNotes, java.util.Locale.ENGLISH).contains("Fixed input"))
        assertTrue(com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(mdNotes, java.util.Locale.GERMAN).contains("behoben"))
        assertTrue(com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(mdNotes, java.util.Locale("id")).contains("diperbaiki"))
        assertTrue(com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(mdNotes, java.util.Locale("in")).contains("diperbaiki"))
        assertTrue(com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(mdNotes, java.util.Locale.JAPANESE).contains("レイアウト"))
        assertTrue(com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(mdNotes, java.util.Locale("pt", "BR")).contains("corrigido"))
        assertTrue(com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(mdNotes, java.util.Locale.SIMPLIFIED_CHINESE).contains("修复布局"))
        // Unsupported locale falls back cleanly to English
        assertTrue(com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(mdNotes, java.util.Locale("ko")).contains("Fixed input"))

        val markerNotes = """
            <!-- lang:ru -->
            - Русский текст
            <!-- /lang -->
            <!-- lang:en -->
            - English text
            <!-- /lang -->
        """.trimIndent()
        assertEquals("- Русский текст", com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(markerNotes, java.util.Locale("ru")))
        assertEquals("- English text", com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(markerNotes, java.util.Locale.US))

        val plainNotes = "- Plain changelog line"
        assertEquals(plainNotes, com.storm3ds.emulator.ui.updates.selectLocalizedReleaseNotes(plainNotes, java.util.Locale("ru")))
    }

    @Test
    fun `release 1_11_1 enforces amiibo surface guard, unified netplay dialog, and non-overlapping layouts`() {
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val srcCpp = File("src/main/cpp").takeIf { it.exists() } ?: File("app/src/main/cpp")

        val nativeTxt = File(srcCpp, "jni/native.cpp").readText()
        assertTrue("native.cpp must gate RunCitra loop with has_live_surface", "has_live_surface.load(" in nativeTxt)
        assertTrue("native.cpp must route loadAmiibo through ExecuteOnEmuThreadImpl", "nfc->LoadAmiibo(filepath)" in nativeTxt && "ExecuteOnEmuThreadImpl([filepath]" in nativeTxt)

        val actTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/EmulatorActivity.kt").readText()
        assertTrue("EmulatorActivity must gate resumes on tryResumeEmulatorIfReady()", "tryResumeEmulatorIfReady()" in actTxt)
        assertTrue("EmulatorActivity must only pass cutout insets into uiInsets", "windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())" in actTxt)

        val netplayTxt = File(srcJava, "com/storm3ds/emulator/ui/romdetails/ui/NetplayLobbyDialog.kt").readText()
        assertTrue("NetplayLobbyDialog must use bottom-centered UnifiedBackButton", "UnifiedBackButton(" in netplayTxt)
        assertFalse("NetplayHubTab must not truncate tabs with ellipsis", "TextOverflow.Ellipsis" in netplayTxt.substringAfter("private fun NetplayHubTab(").substringBefore("private fun NetplayInputBox("))
        assertTrue("NetplayLobbyDialog tab bar must wrap via FlowRow (E311)", "FlowRow(" in netplayTxt)
        assertFalse("NetplayLobbyDialog tab bar must not scroll horizontally (E311)", "horizontalScroll(" in netplayTxt)

        val layoutTxt = File(srcJava, "com/storm3ds/emulator/impl/layout/DefaultLayoutProvider.kt").readText()
        assertTrue("DefaultLayoutProvider must set minBottom = dp(4f)", "val minBottom = dp(4f)" in layoutTxt)
        assertTrue("DefaultLayoutProvider must reserve leftRail and rightRail in landscape", "val leftRail =" in layoutTxt && "val rightRail =" in layoutTxt)
        assertTrue("DefaultLayoutProvider must separate coreBarY and shoulderY in portrait", "coreBarY" in layoutTxt && "desiredShoulderY" in layoutTxt)
    }

    @Test
    fun `default overlay layout enlarges controls symmetrically without overlaps or out of bounds`() {
        val scale = 3f
        val provider = com.storm3ds.emulator.impl.layout.DefaultLayoutProvider(scale)
        val extraStripComponents = setOf(
            LayoutComponent.BUTTON_QUICK_SAVE,
            LayoutComponent.BUTTON_QUICK_LOAD,
            LayoutComponent.BUTTON_MICROPHONE_TOGGLE,
            LayoutComponent.BUTTON_HINGE,
            LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT,
        )

        fun rectsOverlap(a: com.storm3ds.emulator.domain.model.Rect, b: com.storm3ds.emulator.domain.model.Rect): Boolean {
            return a.x < b.x + b.width && a.x + a.width > b.x && a.y < b.y + b.height && a.y + a.height > b.y
        }

        fun assertLayoutClean(wDp: Int, hDp: Int, orientation: com.storm3ds.emulator.domain.model.ui.Orientation) {
            val w = (wDp * scale).toInt()
            val h = (hDp * scale).toInt()
            val display = com.storm3ds.emulator.domain.model.layout.LayoutDisplay(
                id = 0,
                type = com.storm3ds.emulator.domain.model.layout.LayoutDisplay.Type.BUILT_IN,
                width = w,
                height = h,
            )
            val variant = com.storm3ds.emulator.domain.model.layout.UILayoutVariant(
                uiSize = com.storm3ds.emulator.domain.model.Point(w, h),
                uiInsets = com.storm3ds.emulator.domain.model.layout.Insets.Zero,
                orientation = orientation,
                folds = emptyList(),
                displays = com.storm3ds.emulator.domain.model.layout.LayoutDisplayPair(display, null),
            )
            val screenLayout = provider.buildDefaultLayout(variant).mainScreenLayout
            val components = screenLayout.components.orEmpty()
            val map = components.associateBy { it.component }

            val dpad = map.getValue(LayoutComponent.DPAD).rect
            val buttons = map.getValue(LayoutComponent.BUTTONS).rect
            assertEquals("DPAD and BUTTONS size must match in $orientation ${wDp}x$hDp", dpad.width, buttons.width)
            assertEquals("DPAD and BUTTONS Y baseline must match in $orientation ${wDp}x$hDp", dpad.y, buttons.y)
            assertTrue("DPAD must be enlarged >= 114dp", dpad.width >= (114 * scale).toInt())

            val visibleControls = components.filter {
                !it.component.isScreen() && it.component !in extraStripComponents
            }
            visibleControls.forEach { item ->
                assertTrue("${item.component} X out of bounds in ${wDp}x$hDp", item.rect.x >= 0 && item.rect.x + item.rect.width <= w)
                assertTrue("${item.component} Y out of bounds in ${wDp}x$hDp", item.rect.y >= 0 && item.rect.y + item.rect.height <= h)
            }
            for (i in visibleControls.indices) {
                for (j in i + 1 until visibleControls.size) {
                    val a = visibleControls[i]
                    val b = visibleControls[j]
                    assertFalse(
                        "Overlap between ${a.component} (${a.rect}) and ${b.component} (${b.rect}) in $orientation ${wDp}x$hDp",
                        rectsOverlap(a.rect, b.rect),
                    )
                }
            }
        }

        assertLayoutClean(360, 780, com.storm3ds.emulator.domain.model.ui.Orientation.PORTRAIT)
        assertLayoutClean(412, 915, com.storm3ds.emulator.domain.model.ui.Orientation.PORTRAIT)
        assertLayoutClean(740, 340, com.storm3ds.emulator.domain.model.ui.Orientation.LANDSCAPE)
        assertLayoutClean(915, 412, com.storm3ds.emulator.domain.model.ui.Orientation.LANDSCAPE)
    }

    @Test
    fun `updater source preference migration and alt host mirror detection match STORM DS`() {
        assertEquals(
            com.storm3ds.emulator.github.UpdateDownloadSource.ASK,
            com.storm3ds.emulator.github.UpdateDownloadSource.fromPreference("auto"),
        )
        assertEquals(
            com.storm3ds.emulator.github.UpdateDownloadSource.ASK,
            com.storm3ds.emulator.github.UpdateDownloadSource.fromPreference(null),
        )
        assertEquals(
            com.storm3ds.emulator.github.UpdateDownloadSource.STORM_GAMES_WORLD,
            com.storm3ds.emulator.github.UpdateDownloadSource.fromPreference("storm_games_world"),
        )
        assertEquals(
            "STORM GAMES WORLD",
            com.storm3ds.emulator.ui.updates.detectMirrorLabel(
                "https://storm-games.world/programs?repo=STORM_3DS&tag=1.14.4",
                "https://storm-games.world/uploads/programs/storm_3ds/STORM_3DS_1.14.4.apk",
            ),
        )
    }

    @Test
    fun `virtual boy rom header parser extracts title publisher code region and 5642 program id`() {
        val romBytes = ByteArray(1024)
        val hdr = romBytes.size - 0x220
        "MARIO TENNIS        ".toByteArray(Charsets.US_ASCII).copyInto(romBytes, hdr)
        "01".toByteArray(Charsets.US_ASCII).copyInto(romBytes, hdr + 0x19)
        "VBTE".toByteArray(Charsets.US_ASCII).copyInto(romBytes, hdr + 0x1B)

        val parsed = com.storm3ds.emulator.common.romprocessors.VirtualBoyRomFileProcessor.parseVirtualBoyHeader(
            romBytes = romBytes,
            fallbackFileName = "Mario Tennis (USA).vb",
        )
        assertTrue(parsed.valid)
        assertEquals("MARIO TENNIS", parsed.title)
        assertEquals("01", parsed.publisherCode)
        assertEquals("VBTE", parsed.romCode)
        assertEquals("USA", parsed.regionCode)
        assertTrue(parsed.formattedProgramId.startsWith("5642"))
        assertEquals(32, parsed.raHash.length)
    }

    @Test
    fun `virtual boy dual dpad layout and 2ds hardware revision profile filtering are clean`() {
        val scale = 3f
        val provider = com.storm3ds.emulator.impl.layout.DefaultLayoutProvider(scale)
        val extraStrip = setOf(
            LayoutComponent.BUTTON_QUICK_SAVE,
            LayoutComponent.BUTTON_QUICK_LOAD,
            LayoutComponent.BUTTON_MICROPHONE_TOGGLE,
            LayoutComponent.BUTTON_HINGE,
            LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT,
        )

        fun overlaps(a: com.storm3ds.emulator.domain.model.Rect, b: com.storm3ds.emulator.domain.model.Rect): Boolean {
            return a.x < b.x + b.width && a.x + a.width > b.x && a.y < b.y + b.height && a.y + a.height > b.y
        }

        fun checkVb(wDp: Int, hDp: Int, orientation: com.storm3ds.emulator.domain.model.ui.Orientation) {
            val w = (wDp * scale).toInt()
            val h = (hDp * scale).toInt()
            val display = com.storm3ds.emulator.domain.model.layout.LayoutDisplay(
                id = 0,
                type = com.storm3ds.emulator.domain.model.layout.LayoutDisplay.Type.BUILT_IN,
                width = w,
                height = h,
            )
            val variant = com.storm3ds.emulator.domain.model.layout.UILayoutVariant(
                uiSize = com.storm3ds.emulator.domain.model.Point(w, h),
                uiInsets = com.storm3ds.emulator.domain.model.layout.Insets.Zero,
                orientation = orientation,
                folds = emptyList(),
                displays = com.storm3ds.emulator.domain.model.layout.LayoutDisplayPair(display, null),
            )
            val layout = provider.buildVirtualBoyLayout(variant)
            val comps = layout.mainScreenLayout.components.orEmpty()
            val map = comps.associateBy { it.component }

            assertFalse("VB layout must not include BOTTOM_SCREEN", map.containsKey(LayoutComponent.BOTTOM_SCREEN))
            val top = map.getValue(LayoutComponent.TOP_SCREEN).rect
            val ratio = top.width.toFloat() / top.height.toFloat()
            assertTrue("VB top screen ratio $ratio must match 384:224", kotlin.math.abs(ratio - com.storm3ds.emulator.domain.model.ThreeDS.VB_SCREEN_ASPECT_RATIO) < 0.08f)

            val lpad = map.getValue(LayoutComponent.DPAD).rect
            val rpad = map.getValue(LayoutComponent.RIGHT_DPAD).rect
            assertEquals("Left and Right D-Pads must have matching size", lpad.width, rpad.width)
            assertEquals("Left and Right D-Pads must share Y baseline", lpad.y, rpad.y)
            assertTrue("VB D-Pads must be >= 114dp", lpad.width >= (114 * scale).toInt())
            assertTrue("VB layout must include BUTTON_A and BUTTON_B", map.containsKey(LayoutComponent.BUTTON_A) && map.containsKey(LayoutComponent.BUTTON_B))

            val visible = comps.filter { !it.component.isScreen() && it.component !in extraStrip }
            visible.forEach { item ->
                assertTrue("${item.component} X out of bounds in ${wDp}x$hDp", item.rect.x >= 0 && item.rect.x + item.rect.width <= w)
                assertTrue("${item.component} Y out of bounds in ${wDp}x$hDp", item.rect.y >= 0 && item.rect.y + item.rect.height <= h)
            }
            for (i in visible.indices) {
                for (j in i + 1 until visible.size) {
                    assertFalse(
                        "VB overlap between ${visible[i].component} and ${visible[j].component} in $orientation ${wDp}x$hDp",
                        overlaps(visible[i].rect, visible[j].rect),
                    )
                }
            }

            val base3ds = provider.buildDefaultLayout(variant)
            val old2ds = provider.applyConsoleModelControlProfile(base3ds, consoleModel = 3, isVirtualBoy = false, variant = variant)
            val old2dsSet = old2ds.mainScreenLayout.components.orEmpty().map { it.component }.toSet()
            assertFalse(LayoutComponent.C_STICK in old2dsSet)
            assertFalse(LayoutComponent.BUTTON_ZL in old2dsSet)
            assertFalse(LayoutComponent.BUTTON_ZR in old2dsSet)
            assertFalse(LayoutComponent.SLIDER_3D_DEPTH in old2dsSet)

            val new2dsXl = provider.applyConsoleModelControlProfile(base3ds, consoleModel = 5, isVirtualBoy = false, variant = variant)
            val new2dsXlSet = new2dsXl.mainScreenLayout.components.orEmpty().map { it.component }.toSet()
            assertTrue(LayoutComponent.C_STICK in new2dsXlSet)
            assertTrue(LayoutComponent.BUTTON_ZL in new2dsXlSet)
            assertTrue(LayoutComponent.BUTTON_ZR in new2dsXlSet)
            assertFalse(LayoutComponent.SLIDER_3D_DEPTH in new2dsXlSet)
        }

        checkVb(360, 780, com.storm3ds.emulator.domain.model.ui.Orientation.PORTRAIT)
        checkVb(412, 915, com.storm3ds.emulator.domain.model.ui.Orientation.PORTRAIT)
        checkVb(740, 340, com.storm3ds.emulator.domain.model.ui.Orientation.LANDSCAPE)
        checkVb(915, 412, com.storm3ds.emulator.domain.model.ui.Orientation.LANDSCAPE)
    }

    @Test
    fun `console skins locales and ru translation pass parity and dash checks`() {
        val skinKeys = listOf(
            "threeds_xl_nes_retro" to com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.THREEDS_XL_NES_RETRO,
            "new_3ds_xl_snes" to com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.NEW_3DS_XL_SNES,
            "virtual_boy_classic" to com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.VIRTUAL_BOY_CLASSIC,
            "virtual_boy_crimson_edition" to com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.VIRTUAL_BOY_CRIMSON_EDITION,
            "virtual_boy_carbon_vr" to com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.VIRTUAL_BOY_CARBON_VR,
        )
        for ((key, expected) in skinKeys) {
            assertEquals(expected, com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.fromKey(key))
        }

        val resDir = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val locales = listOf(
            "values", "values-b+es", "values-b+fr", "values-b+id", "values-b+it",
            "values-b+pt+BR", "values-b+ru", "values-b+zh+Hans", "values-de", "values-ja",
        )
        val forbiddenDashes = listOf('\u2012', '\u2013', '\u2014', '\u2015')
        for (loc in locales) {
            val skinsFile = File(resDir, "$loc/strings_v792_skins.xml")
            assertTrue("Missing $skinsFile", skinsFile.exists())
            val txt = skinsFile.readText()
            assertTrue("Missing virtual_boy_carbon_vr in $loc", "virtual_boy_carbon_vr" in txt)
            for (xmlFile in File(resDir, loc).listFiles().orEmpty().filter { it.extension == "xml" }) {
                val content = xmlFile.readText()
                for (dash in forbiddenDashes) {
                    assertFalse("Forbidden dash in $loc/${xmlFile.name}", dash in content)
                }
            }
        }
        val ruTs = File("../core/dist/languages/ru.ts").takeIf { it.exists() } ?: File("core/dist/languages/ru.ts")
        assertTrue("Missing core/dist/languages/ru.ts", ruTs.exists())
        val ruTxt = ruTs.readText()
        for (dash in forbiddenDashes) {
            assertFalse("Forbidden dash in ru.ts", dash in ruTxt)
        }
    }

    @Test
    fun `sgw platforms and catalog filters expose all four linked platforms with full labels`() {
        val platforms = com.storm3ds.emulator.sgw.SgwPlatform.entries
        assertEquals(4, platforms.size)
        assertEquals("Nintendo 3DS", com.storm3ds.emulator.sgw.SgwPlatform.THREEDS.label)
        assertEquals("Nintendo 2DS", com.storm3ds.emulator.sgw.SgwPlatform.TWO_DS.label)
        assertEquals("New Nintendo 3DS", com.storm3ds.emulator.sgw.SgwPlatform.NEW_THREEDS.label)
        assertEquals("Nintendo Virtual Boy", com.storm3ds.emulator.sgw.SgwPlatform.VIRTUAL_BOY.label)

        assertEquals(180, com.storm3ds.emulator.sgw.SgwPlatform.THREEDS.platformId)
        assertEquals(519, com.storm3ds.emulator.sgw.SgwPlatform.NEW_THREEDS.platformId)
        assertEquals(320, com.storm3ds.emulator.sgw.SgwPlatform.VIRTUAL_BOY.platformId)

        assertEquals(
            com.storm3ds.emulator.sgw.SgwPlatform.VIRTUAL_BOY,
            com.storm3ds.emulator.sgw.SgwPlatform.fromPlatformIdOrName(320, null),
        )
        assertEquals(
            com.storm3ds.emulator.sgw.SgwPlatform.NEW_THREEDS,
            com.storm3ds.emulator.sgw.SgwPlatform.fromPlatformIdOrName(999, "New Nintendo 2DS XL"),
        )
        assertEquals(
            com.storm3ds.emulator.sgw.SgwPlatform.THREEDS,
            com.storm3ds.emulator.sgw.SgwPlatform.fromPlatformIdOrName(179, "Nintendo 2DS"),
        )
        assertEquals(7, com.storm3ds.emulator.sgw.SgwCatalogFilter.entries.size)
        assertTrue(com.storm3ds.emulator.sgw.SgwCatalogFilter.TWO_DS in com.storm3ds.emulator.sgw.SgwCatalogFilter.entries)
    }

    @Test
    fun `system save game username sanitization and resolution work safely`() {
        assertEquals(SystemSaveGame.DEFAULT_3DS_USERNAME, SystemSaveGame.sanitizeUsername(null))
        assertEquals(SystemSaveGame.DEFAULT_3DS_USERNAME, SystemSaveGame.sanitizeUsername("   "))
        assertEquals("ReiKa", SystemSaveGame.sanitizeUsername("  ReiKa  "))
        assertEquals("1234567890", SystemSaveGame.sanitizeUsername("1234567890ABCDEF"))

        assertEquals(
            SystemSaveGame.DEFAULT_3DS_USERNAME,
            SystemSaveGame.resolveEffectiveUsername("AZAHAR", "AZAHAR"),
        )
        assertEquals(
            "PlayerOne",
            SystemSaveGame.resolveEffectiveUsername(null, "PlayerOne"),
        )
        assertEquals(
            "StormUser",
            SystemSaveGame.resolveEffectiveUsername("StormUser", "OldName"),
        )
    }

    @Test
    fun `cheats search helper filters across all folders or current folder cleanly`() {
        val cheat1 = com.storm3ds.emulator.domain.model.Cheat(1L, 1L, "Infinite HP", null, "00000001", false)
        val cheat2 = com.storm3ds.emulator.domain.model.Cheat(2L, 1L, "Max Coins", null, "00000002", true)
        val folderA = com.storm3ds.emulator.domain.model.CheatFolder(10L, "Player", listOf(cheat1))
        val folderB = com.storm3ds.emulator.domain.model.CheatFolder(20L, "Coins", listOf(cheat2))
        val folders = listOf(folderA, folderB)

        val allMatches = com.storm3ds.emulator.ui.cheats.findMatchingCheats(
            folders = folders,
            query = "coins",
            onlyCurrentFolder = false,
            selectedFolderId = 10L,
        )
        assertEquals(1, allMatches.size)
        assertEquals(cheat2, allMatches.first().second)

        val scopedMatches = com.storm3ds.emulator.ui.cheats.findMatchingCheats(
            folders = folders,
            query = "coins",
            onlyCurrentFolder = true,
            selectedFolderId = 10L,
        )
        assertTrue(scopedMatches.isEmpty())

        val scopedFound = com.storm3ds.emulator.ui.cheats.findMatchingCheats(
            folders = folders,
            query = "infinite",
            onlyCurrentFolder = true,
            selectedFolderId = 10L,
        )
        assertEquals(1, scopedFound.size)
        assertEquals(cheat1, scopedFound.first().second)
    }

    @Test
    fun `play stats default label and qt sgw dialog expose full platform names and vb extensions`() {
        val statItem = PlayStatsStore.GameStatItem(
            uriString = "file:///game.3ds",
            displayName = "Test Game",
            gameCode = "CTR-P-TEST",
            playTimeMs = 1000L,
            launchCount = 1,
            lastPlayedEpochMs = 1L,
            rom = null,
        )
        assertEquals("Nintendo 3DS", statItem.platformLabel)

        val qtSgw = File("../core/src/citra_qt/sgw_store_dialog.cpp").takeIf { it.exists() }
            ?: File("core/src/citra_qt/sgw_store_dialog.cpp")
        assertTrue("Missing sgw_store_dialog.cpp", qtSgw.exists())
        val qtTxt = qtSgw.readText()
        for (name in listOf("Nintendo 3DS", "New Nintendo 3DS", "Nintendo Virtual Boy")) {
            assertTrue("Missing $name in sgw_store_dialog.cpp", name in qtTxt)
        }
        assertFalse("Nintendo 2DS must not remain in sgw_store_dialog.cpp", "Nintendo 2DS" in qtTxt)
        assertFalse("New Nintendo 2DS XL must not remain in sgw_store_dialog.cpp", "New Nintendo 2DS XL" in qtTxt)
        assertTrue("Missing .vb extension in sgw_store_dialog.cpp", "\".vb\"" in qtTxt)
        assertTrue("Missing .vboy extension in sgw_store_dialog.cpp", "\".vboy\"" in qtTxt)
    }

    @Test
    fun `storm core and storm compiler branding and home screen parity hold`() {
        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val forbiddenDashes = listOf("\u2014", "\u2013", "\u2012", "\u2015")

        for (loc in listOf("values", "values-b+ru")) {
            val strings = File(resRoot, "$loc/strings.xml").readText()
            val arrays = File(resRoot, "$loc/arrays.xml").readText()
            assertTrue("Missing STORM CORE in $loc/strings.xml", "STORM CORE" in strings)
            assertTrue("Missing STORM COMPILER in $loc/strings.xml", "STORM COMPILER" in strings)
            assertTrue("Missing STORM COMPILER in $loc/arrays.xml", "STORM COMPILER" in arrays)
            val compilerSummary = strings.lineSequence().firstOrNull { "enable_storm_compiler_summary" in it }.orEmpty()
            assertTrue("Missing compiler summary ($loc)", compilerSummary.isNotBlank())
            assertFalse("Dynarmic leaked into compiler summary ($loc)", "Dynarmic" in compilerSummary)
            for (dash in forbiddenDashes) {
                assertFalse("Forbidden dash in $loc/strings.xml", dash in strings)
                assertFalse("Forbidden dash in $loc/arrays.xml", dash in arrays)
            }
        }

        val dynarmicCpp = (File("../core/src/core/arm/dynarmic/arm_dynarmic.cpp").takeIf { it.exists() }
            ?: File("core/src/core/arm/dynarmic/arm_dynarmic.cpp")).readText()
        assertTrue("FastRead fast-path must exist in arm_dynarmic.cpp", "FastRead" in dynarmicCpp)
        assertTrue("16-slot RoRangeSlot cache must exist", "std::array<RoRangeSlot, 16>" in dynarmicCpp)
        assertTrue("x86_64 absolute_offset_page_table must be enabled", "CITRA_ARCH(x86_64)" in dynarmicCpp)

        val composables = File(srcJava, "com/storm3ds/emulator/ui/romlist/composables/RomBrowserComposables.kt").readText()
        val headerStart = composables.indexOf("fun WatermelonLibraryHeader(")
        val headerEnd = composables.indexOf("fun WatermelonChip(")
        assertTrue(headerStart >= 0 && headerEnd > headerStart)
        val headerBlock = composables.substring(headerStart, headerEnd)
        assertFalse("TopBar WatermelonLibraryHeader must not contain ViewList/GridView button", "ViewList" in headerBlock || "GridView" in headerBlock)
        assertTrue("TopBar WatermelonLibraryHeader must support optional NetPlay button", "showTopBarMultiplayerButton" in headerBlock)
        assertTrue("FilterChipsRow must use full RetroAchievements label", "RomFilter.WITH_RETRO_ACHIEVEMENTS, stringResource(R.string.rom_filter_retro_achievements)" in composables)
        assertFalse("FilterChipsRow must not abbreviate RetroAchievements as RA", "\"\uD83C\uDFC6 RA\"" in composables)

        val setupDialog = File(srcJava, "com/storm3ds/emulator/ui/settings/System3dsSetupDialog.kt").readText()
        assertFalse("System3dsSetupDialog must not duplicate 3ds_fmv_hack", "3ds_fmv_hack" in setupDialog)
        assertFalse("System3dsSetupDialog must not duplicate 3ds_skip_slow_draw", "3ds_skip_slow_draw" in setupDialog)
        assertFalse("System3dsSetupDialog must not duplicate 3ds_console_model", "3ds_console_model" in setupDialog)

        val romListRow = File(srcJava, "com/storm3ds/emulator/ui/romlist/composables/RomListRow.kt").readText()
        assertEquals("RomListRow must not render platform badge over covers (user rule)", -1, romListRow.indexOf("StormCoverPlatformPill("))
    }

    @Test
    fun `pause menu defaults match STORM DS compact grid with Stereo 3D and extended options`() {
        val ext = com.storm3ds.emulator.ui.emulator.rom.PauseMenuCustomizationStore.DEFAULT_EXTENDED_OPTIONS
        val standardOptions = com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.entries
            .filter { it !in ext && it != com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.VIEW_ACHIEVEMENTS }
        assertTrue(
            "Default visible standard tiles (${standardOptions.size}) must fit <= 12 (compact STORM DS grid)",
            standardOptions.size <= 12,
        )
        assertTrue(
            "STEREO_3D must be in standard tiles",
            com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.STEREO_3D !in ext,
        )
        for (expectedExt in listOf(
            com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.QUICK_SAVE,
            com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.QUICK_LOAD,
            com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.LOAD_AMIIBO,
            com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.REMOVE_AMIIBO,
            com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.NETPLAY,
            com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.VB_PALETTE,
            com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.CYCLE_LAYOUT,
            com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.TOGGLE_MUTE,
        )) {
            assertTrue("$expectedExt must be in DEFAULT_EXTENDED_OPTIONS", expectedExt in ext)
        }
    }

    @Test
    fun `sgw platforms and rom filters include all 4 full platform names`() {
        val sgwLabels = com.storm3ds.emulator.sgw.SgwPlatform.entries.map { it.label }
        assertEquals(
            listOf(
                "Nintendo 3DS",
                "Nintendo 2DS",
                "New Nintendo 3DS",
                "Nintendo Virtual Boy",
            ),
            sgwLabels,
        )
        assertTrue(
            com.storm3ds.emulator.domain.model.RomFilter.THREEDS_ONLY in com.storm3ds.emulator.domain.model.RomFilter.entries,
        )
        assertTrue(
            com.storm3ds.emulator.domain.model.RomFilter.NEW_THREEDS_ONLY in com.storm3ds.emulator.domain.model.RomFilter.entries,
        )
        assertTrue(
            com.storm3ds.emulator.domain.model.RomFilter.VIRTUAL_BOY_ONLY in com.storm3ds.emulator.domain.model.RomFilter.entries,
        )
    }

    @Test
    fun `console shell defaults off with explicit toggle and screen settings avoid internal overlaps`() {
        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val resDir = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val prefVideoTxt = File(resDir, "xml/pref_video.xml").readText()
        val skinKeyIdx = prefVideoTxt.indexOf("""android:key="skin_bezel_unified"""")
        assertTrue("pref_video.xml must contain skin_bezel_unified", skinKeyIdx >= 0)
        val layoutProviderTxt = File(srcJava, "com/storm3ds/emulator/impl/layout/DefaultLayoutProvider.kt").readText()
        assertTrue(
            "3D console shell preference must default to false",
            """getBoolean("video_console_skin_enabled", false)""" in layoutProviderTxt,
        )

        val skinPickerTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/skin/ConsoleSkinPickerDialog.kt").readText()
        assertTrue("ConsoleSkinPickerDialog must expose CONSOLE_SKIN_OFF_KEY", "CONSOLE_SKIN_OFF_KEY" in skinPickerTxt)

        val layoutMgrXml = File(resDir, "layout/view_layout_editor_manager.xml").readText()
        assertTrue(
            "barrier_labels must include layout_button_scale_labels so seek_bar_button_scale never overlaps label",
            "layout_spread_labels,layout_button_scale_labels,layout_alpha_labels" in layoutMgrXml,
        )
        assertTrue(
            "Top editor actions must be scrollable and bounded before button_hide_controls",
            "scroll_editor_actions" in layoutMgrXml && """app:layout_constraintEnd_toStartOf="@id/button_hide_controls"""" in layoutMgrXml,
        )

        val interactiveEditorTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/ui/InteractiveScreenEditorOverlay.kt").readText()
        assertTrue(
            "Screen badge must sit at Alignment.Center away from Top EdgeHandle",
            ".align(Alignment.Center)" in interactiveEditorTxt,
        )
        assertTrue(
            "Interactive screen editor action pills must ellipsize without overflow",
            "TextOverflow.Ellipsis" in interactiveEditorTxt,
        )
    }

    @Test
    fun `sgw platform filters place All strictly first on Android and Windows Qt`() {
        val entries = com.storm3ds.emulator.sgw.SgwCatalogFilter.entries
        assertEquals(
            "SgwCatalogFilter.ALL must be the very first platform filter",
            com.storm3ds.emulator.sgw.SgwCatalogFilter.ALL,
            entries.first(),
        )
        val defaultState = com.storm3ds.emulator.sgw.SgwStoreUiState()
        assertEquals(
            "SgwStoreUiState must default to ALL filter",
            com.storm3ds.emulator.sgw.SgwCatalogFilter.ALL,
            defaultState.filter,
        )

        val coreDir = File("../core").canonicalFile.let { if (it.exists()) it else File("core") }
        val qtSgw = File(coreDir, "src/citra_qt/sgw_store_dialog.cpp").readText()
        val allTabIdx = qtSgw.indexOf("""platform_combo->setItemText(0, tr("All (%1)")""")
        val threeDsTabIdx = qtSgw.indexOf("""platform_combo->setItemText(1, tr("Nintendo 3DS (%1)")""")
        assertTrue("Qt SGW dialog must add All tab before Nintendo 3DS", allTabIdx in 0 until threeDsTabIdx)
    }

    @Test
    fun `retroarch shaders bundle dot glsl and slang and support glsl transpilation with native grid`() {
        val assetsDir = File("src/main/assets/shaders").takeIf { it.exists() } ?: File("app/src/main/assets/shaders")
        for (name in listOf("dot.glsl", "dot.glslp", "dot.slang", "dot.slangp")) {
            val f = File(assetsDir, name)
            assertTrue("Bundled RetroArch shader $name must exist in assets/shaders", f.exists() && f.length() > 32L)
        }

        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val mgrTxt = File(srcJava, "com/storm3ds/emulator/impl/RetroArchShaderLibraryManager.kt").readText()
        assertTrue("RetroArchShaderLibraryManager must support .glsl/.glslp/.slang/.slangp", "isSupportedShaderFileName" in mgrTxt)
        assertTrue("RetroArchShaderLibraryManager must fetch shaders_glsl.zip", "shaders_glsl.zip" in mgrTxt)

        val coreDir = File("../core").canonicalFile.let { if (it.exists()) it else File("core") }
        val libraCpp = File(coreDir, "src/video_core/storm_librashader.cpp").readText()
        assertTrue("storm_librashader.cpp must implement ResolveEffectivePresetPath", "ResolveEffectivePresetPath(" in libraCpp)
        assertTrue("storm_librashader.cpp must implement TranspileRetroArchGlslToSlang", "TranspileRetroArchGlslToSlang(" in libraCpp)
        assertTrue("storm_librashader.cpp must implement ComputeEffectiveSourceLayout", "ComputeEffectiveSourceLayout(" in libraCpp)
    }

    @Test
    fun `per-system auto-adapting console bezels default off and cover all 3 platforms`() {
        val resDir = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")
        val prefVideoTxt = File(resDir, "xml/pref_video.xml").readText()
        val bezelKeyIdx = prefVideoTxt.indexOf("""android:key="skin_bezel_unified"""")
        assertTrue("pref_video.xml must contain skin_bezel_unified", bezelKeyIdx >= 0)

        val coreDir = File("../core").canonicalFile.let { if (it.exists()) it else File("core") }
        val settingsH = File(coreDir, "src/common/settings.h").readText()
        assertTrue("C++ settings.h must default bezel_enabled to false", "Setting<bool> bezel_enabled{false" in settingsH)

        // Verify all 3 BezelSystem platforms have dedicated curated bezel styles
        val systems = com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.entries
        assertEquals(3, systems.size)
        for (sys in systems) {
            val matching = com.storm3ds.emulator.ui.emulator.bezel.ConsoleBezelStyle.entries.filter { it.system == sys }
            assertTrue("System ${sys.name} must have at least 3 distinct bezel variants", matching.size >= 3)
            assertEquals(sys, com.storm3ds.emulator.ui.emulator.bezel.ConsoleBezelStyle.AUTO_SYSTEM.resolveForSystem(sys).system)
        }
        assertEquals(
            com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.VIRTUAL_BOY,
            com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.detect(isVirtualBoy = true, isNew3ds = true, consoleModel = 2),
        )
        assertEquals(
            com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.THREEDS,
            com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.detect(isVirtualBoy = false, isNew3ds = false, consoleModel = 3),
        )
        assertEquals(
            com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.NEW_THREEDS,
            com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.detect(isVirtualBoy = false, isNew3ds = true, consoleModel = 5),
        )

        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val pickerTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/bezel/ConsoleBezelPickerDialog.kt").readText()
        assertTrue("ConsoleBezelPickerDialog must expose CONSOLE_BEZEL_OFF_KEY", "CONSOLE_BEZEL_OFF_KEY" in pickerTxt)
        assertTrue("ConsoleBezelPickerDialog must preview both landscape and portrait", "previewLandscape" in pickerTxt)
    }

    @Test
    fun `vulkan 1_0 midgard mali fallback and panvk driver support hold`() {
        val jniNative = File("src/main/cpp/jni/native.cpp").takeIf { it.exists() } ?: File("app/src/main/cpp/jni/native.cpp")
        val nativeTxt = jniNative.readText()
        assertTrue("native.cpp must accept Vulkan 1.0 custom ICDs", "api_version < VK_API_VERSION_1_0" in nativeTxt)
        assertTrue("native.cpp must configure PanVK/MaliSX2 env flags", "PAN_I_WANT_A_BROKEN_VULKAN_DRIVER" in nativeTxt)

        val coreDir = File("../core").canonicalFile.let { if (it.exists()) it else File("core") }
        val vkPlatformTxt = File(coreDir, "src/video_core/renderer_vulkan/vk_platform.cpp").readText()
        assertTrue("vk_platform.cpp must retry with Vulkan 1.0 compatibility", "retrying with Vulkan 1.0 compatibility" in vkPlatformTxt)

        val vkInstanceTxt = File(coreDir, "src/video_core/renderer_vulkan/vk_instance.cpp").readText()
        assertTrue("vk_instance.cpp must fall back to minimal device setup", "retrying minimal device setup" in vkInstanceTxt)

        val libraTxt = File(coreDir, "src/video_core/storm_librashader.cpp").readText()
        assertTrue("storm_librashader.cpp must disable dynamic rendering for Mali compat", "c_opt.use_dynamic_rendering = false;" in libraTxt)
    }

    @Test
    fun `touch responsiveness custom layout retry and gamepad hotkey preservation hold`() {
        val jniDir = File("src/main/cpp/jni").takeIf { it.exists() } ?: File("app/src/main/cpp/jni")
        val nativeTxt = File(jniDir, "native.cpp").readText()
        val extTxt = File(jniDir, "storm3ds_extensions.cpp").readText()
        val unlockIdx = nativeTxt.indexOf("surface_lock.unlock();")
        val loadIdx = nativeTxt.indexOf("system.Load(*window")
        assertTrue("surface_lock must unlock before system.Load to prevent UI/touch stalls", unlockIdx in 1 until loadIdx)
        assertTrue("setCustomScreenLayout must return jboolean", "jboolean JNICALL Java_com_storm3ds_emulator_nativebridge_NativeLibrary_setCustomScreenLayout" in extTxt)

        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val coordTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/render/Storm3dsSurfaceRenderCoordinator.kt").readText()
        assertTrue("Coordinator must retry layout if window wasn't ready", "lastSentLayout = if (applied) key else null" in coordTxt)

        val skinTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/skin/ConsoleSkinOverlayView.kt").readText()
        assertFalse("ConsoleSkinOverlayView must not spin 60fps infiniteTransition during play", "rememberInfiniteTransition" in skinTxt)

        val runtimeTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/RuntimeLayoutView.kt").readText()
        assertTrue("RuntimeLayoutView must support input_keep_hotkeys_on_gamepad", "input_keep_hotkeys_on_gamepad" in runtimeTxt)
        assertTrue(LayoutComponent.BUTTON_PAUSE.isHotkeyButton())
        assertTrue(LayoutComponent.BUTTON_QUICK_SAVE.isHotkeyButton())
        assertFalse(LayoutComponent.BUTTON_A.isHotkeyButton())
    }

    @Test
    fun `v1_21_5 platform auto discovery, sgw revision flow, branding and ru localization hold`() {
        assertEquals("1.25.13", BuildConfig.VERSION_NAME)
        assertEquals(12513, BuildConfig.VERSION_CODE)

        val tempRoot = java.nio.file.Files.createTempDirectory("storm3ds_platform_test").toFile()
        try {
            val expectedRelPaths = listOf(
                "GAMES/HANDHELDS/Nintendo 3DS",
                "GAMES/HANDHELDS/New Nintendo 3DS",
                "GAMES/VR AR HEADSETS/Nintendo Virtual Boy",
            )
            for (rel in expectedRelPaths) {
                assertTrue(File(tempRoot, rel).mkdirs())
            }
            val existing = listOf(
                "content://com.android.externalstorage.documents/tree/primary%3AGAMES%2FHANDHELDS%2FNintendo%203DS",
                "content://com.android.externalstorage.documents/tree/primary%3ACustomRoms",
            )
            val missing = com.storm3ds.emulator.impl.FileSystemRomsRepository.findMissingReadablePlatformUriStrings(
                existingDirectoryUris = existing,
                storageRoots = listOf(tempRoot),
            )
            assertEquals(2, missing.size)
            assertTrue(missing.none { it.endsWith("%2FNintendo%203DS") })
            assertTrue(missing.any { it.endsWith("New%20Nintendo%203DS") })
            assertTrue(missing.any { it.endsWith("Nintendo%20Virtual%20Boy") })
        } finally {
            tempRoot.deleteRecursively()
        }

        assertEquals(0L, com.storm3ds.emulator.sgw.SgwInstalledIndexStore.revisionFlow.value)

        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val resRoot = File("src/main/res").takeIf { it.exists() } ?: File("app/src/main/res")

        val aboutFrag = File(srcJava, "com/storm3ds/emulator/ui/settings/fragments/AboutPreferencesFragment.kt").readText()
        assertFalse("WatermelonDS must not remain in AboutPreferencesFragment", "WatermelonDS" in aboutFrag)

        val ruStrings = File(resRoot, "values-b+ru/strings.xml").readText()
        val ruStrings3ds = File(resRoot, "values-b+ru/strings_3ds.xml").readText()
        val ruStringsV930 = File(resRoot, "values-b+ru/strings_v930.xml").readText()
        val enStrings3ds = File(resRoot, "values/strings_3ds.xml").readText()

        val ruStringsNonCredits = ruStrings.lineSequence()
            .filterNot { "about_credits_watermelonds_" in it }
            .joinToString("\n")
        assertFalse("WatermelonDS must not remain in values-b+ru/strings.xml", "WatermelonDS" in ruStringsNonCredits)
        for (abbr in listOf("мин.", "доп.", "макс.", "сек.")) {
            assertFalse("Abbreviation $abbr found in values-b+ru/strings.xml", abbr in ruStrings)
            assertFalse("Abbreviation $abbr found in values-b+ru/strings_3ds.xml", abbr in ruStrings3ds)
            assertFalse("Abbreviation $abbr found in values-b+ru/strings_v930.xml", abbr in ruStringsV930)
        }
        assertTrue("""<string name="update_dialog_update_now">Обновить</string>""" in ruStrings3ds)
        assertTrue("""<string name="update_dialog_update_now">Update</string>""" in enStrings3ds)
    }

    @Test
    fun `portrait fallback geometry, startup skin gating, and e242 smooth audio envelope hold`() {
        val density = 3f
        val surfaceW = (412 * density).toInt()
        val surfaceH = (915 * density).toInt()

        val (skinTop, skinBottom) = com.storm3ds.emulator.impl.layout.DefaultLayoutProvider.computeDefaultPortraitScreenRects(
            surfaceW = surfaceW,
            surfaceH = surfaceH,
            density = density,
            skinEnabled = true,
        )
        assertTrue("Skin top screen must have side margin", skinTop.x >= (16f * density).toInt() - 2)
        assertTrue("Skin top screen must have top margin", skinTop.y >= (28f * density).toInt())
        assertEquals(
            "Top screen must keep 5:3 aspect ratio",
            ThreeDS.TOP_SCREEN_ASPECT_RATIO,
            skinTop.width.toFloat() / skinTop.height.toFloat(),
            0.05f,
        )
        assertEquals(
            "Bottom screen must keep 4:3 aspect ratio",
            ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO,
            skinBottom.width.toFloat() / skinBottom.height.toFloat(),
            0.05f,
        )
        assertTrue("Bottom screen must sit below top screen with hinge gap", skinBottom.y >= skinTop.bottom + (18f * density).toInt())
        assertTrue("Lower deck must reserve >= 392dp for controls", surfaceH - skinBottom.bottom >= (390f * density).toInt())

        val (plainTop, plainBottom) = com.storm3ds.emulator.impl.layout.DefaultLayoutProvider.computeDefaultPortraitScreenRects(
            surfaceW = surfaceW,
            surfaceH = surfaceH,
            density = density,
            skinEnabled = false,
        )
        assertEquals(
            "Plain portrait bottom screen must keep 4:3 aspect ratio",
            ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO,
            plainBottom.width.toFloat() / plainBottom.height.toFloat(),
            0.05f,
        )
        assertTrue("Plain lower deck must reserve >= 376dp for controls", surfaceH - plainBottom.bottom >= (374f * density).toInt())
        assertTrue("Plain top screen must sit inside surface", plainTop.right <= surfaceW)

        val srcJava = File("src/main/java").takeIf { it.exists() } ?: File("app/src/main/java")
        val actTxt = File(srcJava, "com/storm3ds/emulator/ui/emulator/EmulatorActivity.kt").readText()
        assertTrue("EmulatorActivity must gate skin visibility on instantiated screen views", "hasInstantiatedScreenViews()" in actTxt)
        assertTrue("EmulatorActivity must keep layoutConsoleSkin INVISIBLE before soft input completes", "View.INVISIBLE" in actTxt)
        assertTrue("EmulatorActivity portrait fallback must use DefaultLayoutProvider geometry", "computeDefaultPortraitScreenRects(" in actTxt)

        val melonTxt = File(srcJava, "com/storm3ds/emulator/MelonEmulator.kt").readText()
        assertTrue("MelonEmulator must configure FF stretching for 1x..4x and mute for >4x", "setFastForwardAudioState(" in melonTxt)
        assertTrue("MelonEmulator must mute/flush audio cleanly on rewind", "setRewindAudioMuted(" in melonTxt)

        val coreDir = File("../core").takeIf { it.exists() } ?: File("core")
        val dspTxt = File(coreDir, "src/audio_core/dsp_interface.cpp").readText()
        assertTrue("DspInterface must flush FIFO on rewind", "FlushForRewind()" in dspTxt && "rewind_flush_requested" in dspTxt)
        assertTrue("DspInterface must ramp volume smoothly instead of holding DC last_frame", "smoothed_volume_scale" in dspTxt)
        assertFalse("DspInterface must not hold last_frame forever across frames", "Hold last emitted frame" in dspTxt)
    }

    @Test
    fun `ecosystem rules 1 to 24 parity checks hold for android and windows`() {
        val appRoot = File("src/main").takeIf { it.exists() } ?: File("app/src/main")
        val projRoot = if (File("core").exists()) File(".") else File("..")

        // Rule 15 & Rule 24: Version bump + bezels/icons deployed
        assertEquals("1.25.13", BuildConfig.VERSION_NAME)
        assertEquals(12513, BuildConfig.VERSION_CODE)
        val bezelStyles = listOf(
            "hardware_art.webp", "hardware_art_portrait.webp",
            "classic_cartridge.webp", "classic_cartridge_portrait.webp",
            "super_border.webp", "super_border_portrait.webp",
            "cyber_arcade.webp", "cyber_arcade_portrait.webp",
            "museum_dark.webp", "museum_dark_portrait.webp",
            "retro_magazine.webp", "retro_magazine_portrait.webp",
        )
        for (b in bezelStyles) {
            assertTrue("Android bezel missing: $b", File(appRoot, "assets/bezels/$b").isFile)
            assertTrue("Core bezel missing: $b", File(projRoot, "core/dist/bezels/$b").isFile)
            assertTrue("Windows Rust bezel missing: $b", File(projRoot, "windows/assets/bezels/$b").isFile)
        }
        val cargoToml = File(projRoot, "windows/Cargo.toml").readText()
        assertTrue("Windows Cargo.toml must match 1.25.13", cargoToml.contains("version = \"1.25.13\""))
        val programCs = File(projRoot, "windows/installer/Program.cs").readText()
        assertTrue("Windows Program.cs must match 1.25.13", programCs.contains("AppVersion = \"1.25.13\""))
        val winI18n = File(projRoot, "windows/ui/i18n.js").readText()
        assertTrue("Windows i18n.js must contain nav_sgw", winI18n.contains("nav_sgw"))
        val manifestTxt = File(appRoot, "assets/bezels/bezels_catalog.json").readText()
        assertFalse("RetroArch must not appear in built-in bezel catalog", "RetroArch" in manifestTxt)
        assertFalse("Bezel Project must not appear in built-in bezel catalog", "Bezel Project" in manifestTxt)

        // Rule 1, 4, 14, 16: Settings XML + ru strings
        val prefRoms = File(appRoot, "res/xml/pref_roms.xml").readText()
        assertTrue("sgw_direct_play_enabled must exist in pref_roms.xml", "sgw_direct_play_enabled" in prefRoms)
        val prefRewind = File(appRoot, "res/xml/pref_rewind.xml").readText()
        assertTrue("rewind_speed_multiplier must exist in pref_rewind.xml", "rewind_speed_multiplier" in prefRewind)
        val prefInput = File(appRoot, "res/xml/pref_input.xml").readText()
        assertTrue("pref_touch_dpad_mode must exist in pref_input.xml", "pref_touch_dpad_mode" in prefInput)
        assertTrue("pref_touch_swap_dpad_and_stick must exist in pref_input.xml", "pref_touch_swap_dpad_and_stick" in prefInput)
        for (xmlFile in File(appRoot, "res/xml").listFiles { _, n -> n.startsWith("pref_") && n.endsWith(".xml") }.orEmpty()) {
            assertFalse("Raw %s summary in ${xmlFile.name}", """android:summary="%s"""" in xmlFile.readText())
        }
        val ruStr = File(appRoot, "res/values-b+ru/strings.xml").readText()
        assertTrue("Rule 4 RU badge term missing", "Бейджи RetroAchievements" in ruStr)
        assertFalse("Rule 4 RU cover leak remains", "в качестве обложек" in ruStr)

        // Rule 15, 16, 21, 23, 24: Compose & Activity wiring
        val radialTxt = File(appRoot, "java/com/storm3ds/emulator/ui/emulator/ui/SpeedRadialWheelMenu.kt").readText()
        assertTrue("StormRewindRadialMenu missing", "fun StormRewindRadialMenu(" in radialTxt)
        assertTrue("StormFastForwardRadialMenu missing", "fun StormFastForwardRadialMenu(" in radialTxt)
        val actTxt = File(appRoot, "java/com/storm3ds/emulator/ui/emulator/EmulatorActivity.kt").readText()
        assertTrue("Activity OnBackPressedCallback missing", "OnBackPressedCallback(true)" in actTxt)
        assertTrue("Continuous hold-rewind loop missing", "startHoldRewindLoop()" in actTxt)
        assertTrue("Reactive emulatorPrefsListener missing", "emulatorPrefsListener" in actTxt)
        val inputProcTxt = File(appRoot, "java/com/storm3ds/emulator/ui/emulator/input/InputProcessor.kt").readText()
        assertTrue("P2 controller routing missing in InputProcessor", "secondaryControllerConfiguration" in inputProcTxt)
        val runtimeTxt = File(appRoot, "java/com/storm3ds/emulator/ui/emulator/RuntimeLayoutView.kt").readText()
        assertTrue("Auto-hide touch default must be true", "getBoolean(\"input_hide_touch_on_gamepad\", true)" in runtimeTxt)
    }
}
