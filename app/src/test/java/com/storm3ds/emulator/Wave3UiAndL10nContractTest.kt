package com.storm3ds.emulator

import com.storm3ds.emulator.domain.model.Point
import com.storm3ds.emulator.domain.model.ThreeDS
import com.storm3ds.emulator.domain.model.layout.Insets
import com.storm3ds.emulator.domain.model.layout.LayoutComponent
import com.storm3ds.emulator.domain.model.layout.LayoutDisplay
import com.storm3ds.emulator.domain.model.layout.LayoutDisplayPair
import com.storm3ds.emulator.domain.model.layout.UILayoutVariant
import com.storm3ds.emulator.domain.model.ui.Orientation
import com.storm3ds.emulator.impl.layout.DefaultLayoutProvider
import com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme
import com.storm3ds.emulator.ui.emulator.skin.Skin3DRepository
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Wave3UiAndL10nContractTest {

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            if (File(dir, "app/src/main/res/values/strings.xml").exists()) {
                return dir
            }
            dir = dir.parentFile
        }
        return File("F:/STORM 3DS")
    }

    @Test
    fun `canonical circular hotkey dock and gesture controller contracts hold`() {
        val root = resolveRepoRoot()
        val overlaySrc = File(root, "app/src/main/java/com/storm3ds/emulator/ui/emulator/ui/StormComposeGamepadOverlay.kt").readText()
        val rendererSrc = File(root, "app/src/main/java/com/storm3ds/emulator/ui/emulator/ui/GamepadButtonRenderer.kt").readText()
        val walkthroughSrc = File(root, "app/src/main/java/com/storm3ds/emulator/ui/emulator/StormWalkthroughOverlay.kt").readText()

        assertFalse("StormComposeGamepadOverlay must not use RectangleShape for dock buttons", "RectangleShape" in overlaySrc)
        assertTrue("StormComposeGamepadOverlay must use SpeedHotkeyGestureController", "SpeedHotkeyGestureController" in overlaySrc)
        assertTrue("StormComposeGamepadOverlay must render speedBadgeText", "speedBadgeText" in overlaySrc && "speedBadgeText" in rendererSrc)
        assertTrue("StormComposeGamepadOverlay must wire localized contentDescription", "hotkeyContentDescResFor" in overlaySrc)
        assertTrue("StormWalkthroughHudHost must not anchor collapsed pill at Alignment.TopEnd", "Alignment.TopCenter" in walkthroughSrc)
        assertFalse("StormWalkthroughHudHost must remove TopEnd collision", ".align(Alignment.TopEnd)" in walkthroughSrc)
    }

    @Test
    fun `virtual boy single screen lock, layout, and 384x224 manifests hold`() {
        val root = resolveRepoRoot()
        assertEquals("virtual_boy", Skin3DRepository.resolvePlatformDir(ConsoleSkinTheme.STORM_3DS_OBSIDIAN_PRO, "virtual_boy"))
        assertEquals("virtual_boy", Skin3DRepository.resolvePlatformDir(ConsoleSkinTheme.NEW_3DS_XL_GALAXY, "virtual_boy"))

        val provider = DefaultLayoutProvider(dpScale = 3.0f)
        val portrait = UILayoutVariant(
            uiSize = Point(1080, 2400),
            uiInsets = Insets.Zero,
            orientation = Orientation.PORTRAIT,
            folds = emptyList(),
            displays = LayoutDisplayPair(LayoutDisplay(0, LayoutDisplay.Type.BUILT_IN, 1080, 2400), null),
        )
        val vbLayout = provider.buildVirtualBoyLayout(portrait)
        val comps = vbLayout.mainScreenLayout.components.orEmpty()
        assertTrue("VB portrait must have TOP_SCREEN", comps.any { it.component == LayoutComponent.TOP_SCREEN && it.rect.width > 0 })
        assertFalse("VB portrait must NEVER emit BOTTOM_SCREEN", comps.any { it.component == LayoutComponent.BOTTOM_SCREEN })
        assertFalse("VB portrait must hide BUTTON_SWAP_SCREENS", comps.any { it.component == LayoutComponent.BUTTON_SWAP_SCREENS })
        assertTrue("VB portrait must replace swap with Mode/D-pad toggle", comps.any { it.component == LayoutComponent.BUTTON_TOGGLE_ANALOG_STICK })

        val topScreen = comps.first { it.component == LayoutComponent.TOP_SCREEN }.rect
        assertEquals(ThreeDS.VB_SCREEN_ASPECT_RATIO, topScreen.width.toFloat() / topScreen.height.toFloat(), 0.05f)
        val pause = comps.first { it.component == LayoutComponent.BUTTON_PAUSE }.rect
        val lBtn = comps.first { it.component == LayoutComponent.BUTTON_L }.rect
        val gapBelowDock = lBtn.y - pause.bottom
        assertTrue("VB lower deck must not have huge dead gap below dock (gap=${gapBelowDock}px)", gapBelowDock in 10..180)

        val skinsJson = JsonParser.parseString(File(root, "app/src/main/assets/skins3d/skins3d_manifest.json").readText()).asJsonObject
        val skinsArr = skinsJson.getAsJsonArray("skins")
        for (el in skinsArr) {
            val obj = el.asJsonObject
            assertTrue("assetFile must point to landscape asset", obj.get("assetFile").asString.endsWith("_landscape.webp"))
            assertEquals(1600, obj.get("width").asInt)
            assertEquals(900, obj.get("height").asInt)
            if (obj.get("platform").asString == "virtual_boy") {
                assertFalse("VB skin must have dual=false", obj.get("dual").asBoolean)
                val cut = obj.getAsJsonArray("cutouts").get(0).asJsonObject
                val w = (cut.get("right").asDouble - cut.get("left").asDouble) * 720.0
                val h = (cut.get("bottom").asDouble - cut.get("top").asDouble) * 1600.0
                assertEquals("VB portrait cutout must match 384:224", 384.0 / 224.0, w / h, 0.04)
            }
        }
    }

    @Test
    fun `speed spectrum 0_5x to max, audio stretch, back buttons, immersive bars, and hygiene hold`() {
        val root = resolveRepoRoot()
        val arraysXml = File(root, "app/src/main/res/values/arrays.xml").readText()
        for (v in listOf("-1", "0.5", "1", "2", "3", "4", "5", "6")) {
            assertTrue("fast_forward_speed_multiplier_values missing $v", "<item>$v</item>" in arraysXml)
        }

        val melonSrc = File(root, "app/src/main/java/com/storm3ds/emulator/MelonEmulator.kt").readText()
        assertTrue("3DS audio stretch must default to true", """prefs.getBoolean("3ds_audio_stretch", true)""" in melonSrc)
        assertTrue("3DS audio stretch must allow up to 6.5x", "0.25f..6.5f" in melonSrc)

        val modalSrc = File(root, "app/src/main/java/com/storm3ds/emulator/ui/common/StormModalDialog.kt").readText()
        assertTrue("StormModalDialog must render UnifiedBackButton", "UnifiedBackButton" in modalSrc)
        assertTrue("StormModalDialog must apply ApplyImmersiveDialogWindow", "ApplyImmersiveDialogWindow" in modalSrc)

        val statsSrc = File(root, "app/src/main/java/com/storm3ds/emulator/ui/stats/PlayerStatsActivity.kt").readText()
        assertFalse("PlayerStatsActivity must not render top-left ArrowBack", "Icons.AutoMirrored.Filled.ArrowBack" in statsSrc)

        val settingsXml = File(root, "app/src/main/res/layout/activity_settings.xml").readText()
        assertTrue("view_status_bar_background must be gone", """android:visibility="gone"""" in settingsXml)

        val biosSrc = File(root, "app/src/main/java/com/storm3ds/emulator/impl/bios/BiosDownloadManager.kt").readText()
        assertFalse("BiosDownloadManager must not contain hardcoded Cyrillic", Regex("""[\u0400-\u04FF]""").containsMatchIn(biosSrc))

        val locales = listOf(
            "values", "values-b+ru", "values-b+es", "values-b+fr", "values-de", "values-b+it",
            "values-b+pt+BR", "values-b+id", "values-ja", "values-ko", "values-b+zh+Hans", "values-b+hi",
        )
        for (loc in locales) {
            val s = File(root, "app/src/main/res/$loc/strings.xml").readText()
            assertTrue("$loc missing a11y_hotkey_menu", "a11y_hotkey_menu" in s)
            assertTrue("$loc missing vb_single_screen_mode", "vb_single_screen_mode" in s)
            assertTrue("$loc missing v870_bios_ds_verify_failed", "v870_bios_ds_verify_failed" in s)
        }

        assertTrue("Root must have zero stray .apk files", root.listFiles { _, n -> n.endsWith(".apk") }.orEmpty().isEmpty())
        assertTrue("Root must have zero replay_pid logs", root.listFiles { _, n -> n.startsWith("replay_pid") }.orEmpty().isEmpty())
        assertFalse("Stale core/src/android/gradle.properties must be removed", File(root, "core/src/android/gradle.properties").exists())
    }
}
