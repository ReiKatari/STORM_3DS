package com.storm3ds.emulator

import com.storm3ds.emulator.domain.model.Rect
import com.storm3ds.emulator.domain.model.layout.Insets
import com.storm3ds.emulator.domain.model.layout.LayoutComponent
import com.storm3ds.emulator.domain.model.layout.LayoutConfiguration
import com.storm3ds.emulator.domain.model.layout.LayoutDisplay
import com.storm3ds.emulator.domain.model.layout.LayoutDisplayPair
import com.storm3ds.emulator.domain.model.layout.PositionedLayoutComponent
import com.storm3ds.emulator.domain.model.layout.UILayoutVariant
import com.storm3ds.emulator.domain.model.Point
import com.storm3ds.emulator.domain.model.ui.Orientation
import com.storm3ds.emulator.impl.layout.DefaultLayoutProvider
import com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinPlatform
import com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SkinAndOverlayGeometryTest {

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            if (File(dir, "app/src/main/res/values/strings_v792_skins.xml").exists()) {
                return dir
            }
            dir = dir.parentFile
        }
        return File("F:/STORM 3DS")
    }

    @Test
    fun `every supported platform has at least 10 unique 3d skins in enum and xml`() {
        val grouped = ConsoleSkinTheme.entries.groupBy { it.platformCategory() }
        assertTrue(
            "Nintendo 3DS must have >= 10 skins, found ${grouped[ConsoleSkinPlatform.NINTENDO_3DS]?.size ?: 0}",
            (grouped[ConsoleSkinPlatform.NINTENDO_3DS]?.size ?: 0) >= 10,
        )
        assertTrue(
            "New Nintendo 3DS must have >= 10 skins, found ${grouped[ConsoleSkinPlatform.NEW_NINTENDO_3DS]?.size ?: 0}",
            (grouped[ConsoleSkinPlatform.NEW_NINTENDO_3DS]?.size ?: 0) >= 10,
        )
        assertTrue(
            "Nintendo Virtual Boy must have >= 10 skins, found ${grouped[ConsoleSkinPlatform.VIRTUAL_BOY]?.size ?: 0}",
            (grouped[ConsoleSkinPlatform.VIRTUAL_BOY]?.size ?: 0) >= 10,
        )

        val skinsXml = File(resolveRepoRoot(), "app/src/main/res/values/strings_v792_skins.xml").readText()
        val valuesMatch = Regex("""<string-array name="console_skin_values_v792">(.*?)</string-array>""", RegexOption.DOT_MATCHES_ALL)
            .find(skinsXml)
        val xmlKeys = valuesMatch?.groupValues?.get(1)
            ?.let { Regex("""<item>(.*?)</item>""").findAll(it).map { m -> m.groupValues[1].trim() }.toList() }
            .orEmpty()
        assertEquals(ConsoleSkinTheme.entries.size, xmlKeys.distinct().size)
        val xmlPlatforms = xmlKeys.map { ConsoleSkinTheme.fromKey(it).platformCategory() }.groupingBy { it }.eachCount()
        assertTrue((xmlPlatforms[ConsoleSkinPlatform.NINTENDO_3DS] ?: 0) >= 10)
        assertTrue((xmlPlatforms[ConsoleSkinPlatform.NEW_NINTENDO_3DS] ?: 0) >= 10)
        assertTrue((xmlPlatforms[ConsoleSkinPlatform.VIRTUAL_BOY] ?: 0) >= 10)
    }

    private fun makeVariant(width: Int, height: Int, orientation: Orientation): UILayoutVariant {
        val display = LayoutDisplay(
            id = 0,
            type = LayoutDisplay.Type.BUILT_IN,
            width = width,
            height = height,
        )
        return UILayoutVariant(
            uiSize = Point(width, height),
            uiInsets = Insets.Zero,
            orientation = orientation,
            folds = emptyList(),
            displays = LayoutDisplayPair(mainScreenDisplay = display, secondaryScreenDisplay = null),
        )
    }

    private fun rectOverlaps(a: Rect, b: Rect): Boolean {
        if (a.width <= 0 || a.height <= 0 || b.width <= 0 || b.height <= 0) return false
        return a.x < b.right && a.right > b.x && a.y < b.bottom && a.bottom > b.y
    }

    private fun assertZeroOverlapsAndWithinBounds(
        label: String,
        components: List<PositionedLayoutComponent>,
        width: Int,
        height: Int,
    ) {
        val visible = components.filter { it.rect.width > 0 && it.rect.height > 0 }
        for (item in visible) {
            assertTrue(
                "$label: ${item.component} left/top out of bounds: ${item.rect}",
                item.rect.x >= 0 && item.rect.y >= 0,
            )
            assertTrue(
                "$label: ${item.component} right/bottom out of bounds (${width}x$height): ${item.rect}",
                item.rect.right <= width && item.rect.bottom <= height,
            )
        }
        for (i in visible.indices) {
            for (j in i + 1 until visible.size) {
                val a = visible[i]
                val b = visible[j]
                assertFalse(
                    "$label: overlap between ${a.component} (${a.rect}) and ${b.component} (${b.rect})",
                    rectOverlaps(a.rect, b.rect),
                )
            }
        }
    }

    @Test
    fun `portrait and landscape overlays have zero overlaps and zero clipped controls for 3ds n3ds vb`() {
        val provider = DefaultLayoutProvider(dpScale = 3.0f)
        val portrait = makeVariant(1080, 2400, Orientation.PORTRAIT)
        val landscape = makeVariant(2400, 1080, Orientation.LANDSCAPE)

        val cases = listOf(
            // Original 3DS (consoleModel = 1)
            "3DS Portrait" to Triple(portrait, null, 1 to false),
            "3DS Landscape Default" to Triple(landscape, null, 1 to false),
            "3DS Landscape Uneven" to Triple(landscape, LayoutConfiguration.UNEVEN_LANDSCAPE_ID, 1 to false),
            "3DS Landscape Proportional" to Triple(landscape, LayoutConfiguration.PROPORTIONAL_LANDSCAPE_ID, 1 to false),
            // New 3DS (consoleModel = 4)
            "N3DS Portrait" to Triple(portrait, null, 4 to false),
            "N3DS Landscape Default" to Triple(landscape, null, 4 to false),
            "N3DS Landscape Uneven" to Triple(landscape, LayoutConfiguration.UNEVEN_LANDSCAPE_ID, 4 to false),
            "N3DS Landscape Proportional" to Triple(landscape, LayoutConfiguration.PROPORTIONAL_LANDSCAPE_ID, 4 to false),
            // Virtual Boy (isVirtualBoy = true)
            "VirtualBoy Portrait" to Triple(portrait, null, -1 to true),
            "VirtualBoy Landscape" to Triple(landscape, null, -1 to true),
        )

        for ((label, spec) in cases) {
            val (variant, layoutId, profileSpec) = spec
            val (model, isVb) = profileSpec
            val base = provider.buildDefaultLayout(variant, layoutId)
            val effective = provider.applyConsoleModelControlProfile(
                layout = base,
                consoleModel = model,
                isVirtualBoy = isVb,
                variant = variant,
            )
            val components = effective.mainScreenLayout.components.orEmpty()
            assertTrue("$label must have components", components.isNotEmpty())
            assertTrue("$label must contain TOP_SCREEN", components.any { it.component == LayoutComponent.TOP_SCREEN && it.rect.width > 0 })
            assertZeroOverlapsAndWithinBounds(label, components, variant.uiSize.x, variant.uiSize.y)
        }
    }

    @Test
    fun `bezelInvariantRail keeps dpad and select separated on compact and tablet viewports`() {
        val viewports = listOf(
            Triple(915, 412, 2.5f),
            Triple(800, 360, 2.0f),
            Triple(1024, 768, 1.5f),
        )
        for ((wDp, hDp, scale) in viewports) {
            val w = (wDp * scale).toInt()
            val h = (hDp * scale).toInt()
            val provider = DefaultLayoutProvider(dpScale = scale)
            val variant = makeVariant(w, h, Orientation.LANDSCAPE)
            val layout = provider.applyConsoleModelControlProfile(
                layout = provider.buildDefaultLayout(variant, null),
                consoleModel = 4,
                isVirtualBoy = false,
                variant = variant,
            )
            val components = layout.mainScreenLayout.components.orEmpty()
            val dpad = components.firstOrNull { it.component == LayoutComponent.DPAD }
            val select = components.firstOrNull { it.component == LayoutComponent.BUTTON_SELECT }
            val bezelInvariantRail = dpad?.rect?.width ?: 0
            assertTrue("bezelInvariantRail must stay positive on ${wDp}x$hDp", bezelInvariantRail > 0)
            if (dpad != null && select != null) {
                assertFalse(
                    "dpad (${dpad.rect}) must not overlap btn_select (${select.rect}) on ${wDp}x$hDp",
                    rectOverlaps(dpad.rect, select.rect),
                )
            }
        }
    }

    @Test
    fun `default landscape stacks screens vertically with 12dp hotkey clearance above shoulders`() {
        val viewports = listOf(
            Triple(800, 360, 3.0f),
            Triple(915, 412, 2.5f),
            Triple(800, 360, 2.0f),
            Triple(1024, 768, 1.5f),
        )
        for ((wDp, hDp, scale) in viewports) {
            val w = (wDp * scale).toInt()
            val h = (hDp * scale).toInt()
            val provider = DefaultLayoutProvider(dpScale = scale)
            val variant = makeVariant(w, h, Orientation.LANDSCAPE)
            val layout = provider.applyConsoleModelControlProfile(
                layout = provider.buildDefaultLayout(variant, null),
                consoleModel = 4,
                isVirtualBoy = false,
                variant = variant,
            )
            val comps = layout.mainScreenLayout.components.orEmpty()
            val top = comps.first { it.component == LayoutComponent.TOP_SCREEN }.rect
            val bot = comps.first { it.component == LayoutComponent.BOTTOM_SCREEN }.rect
            assertTrue("Screens must be vertically stacked on ${wDp}x$hDp (top=$top, bot=$bot)", top.bottom <= bot.y)
            val lBtn = comps.first { it.component == LayoutComponent.BUTTON_L }.rect
            val rBtn = comps.first { it.component == LayoutComponent.BUTTON_R }.rect
            val leftHotkeys = comps.filter {
                it.component in setOf(
                    LayoutComponent.BUTTON_PAUSE,
                    LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE,
                    LayoutComponent.BUTTON_SWAP_SCREENS,
                    LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS,
                )
            }
            val rightHotkeys = comps.filter {
                it.component in setOf(
                    LayoutComponent.BUTTON_QUICK_SAVE,
                    LayoutComponent.BUTTON_QUICK_LOAD,
                    LayoutComponent.BUTTON_REWIND,
                    LayoutComponent.BUTTON_MICROPHONE_TOGGLE,
                )
            }
            val minClearance = (12f * scale).toInt()
            assertEquals("Left 2x2 cluster must have 4 buttons on ${wDp}x$hDp", 4, leftHotkeys.size)
            assertEquals("Right 2x2 cluster must have 4 buttons on ${wDp}x$hDp", 4, rightHotkeys.size)
            leftHotkeys.forEach {
                assertTrue("No crushed hotkey (${it.rect.width}) on ${wDp}x$hDp", it.rect.width >= (28f * scale).toInt())
                assertTrue("Left hotkey ${it.component} must sit >=12dp above L (${it.rect.bottom} vs ${lBtn.y}) on ${wDp}x$hDp", lBtn.y - it.rect.bottom >= minClearance)
            }
            rightHotkeys.forEach {
                assertTrue("No crushed hotkey (${it.rect.width}) on ${wDp}x$hDp", it.rect.width >= (28f * scale).toInt())
                assertTrue("Right hotkey ${it.component} must sit >=12dp above R (${it.rect.bottom} vs ${rBtn.y}) on ${wDp}x$hDp", rBtn.y - it.rect.bottom >= minClearance)
            }
            assertZeroOverlapsAndWithinBounds("Stacked ${wDp}x$hDp", comps, w, h)
        }
    }

    @Test
    fun `portrait dock bar sits directly below bottom screen with base 44dp min 36dp symMin 34dp`() {
        val scale = 3.0f
        val provider = DefaultLayoutProvider(dpScale = scale)
        val portrait = makeVariant(1080, 2400, Orientation.PORTRAIT)
        val layout = provider.applyConsoleModelControlProfile(
            layout = provider.buildDefaultLayout(portrait, null),
            consoleModel = 4,
            isVirtualBoy = false,
            variant = portrait,
        )
        val comps = layout.mainScreenLayout.components.orEmpty()
        val bot = comps.first { it.component == LayoutComponent.BOTTOM_SCREEN }.rect
        val pause = comps.first { it.component == LayoutComponent.BUTTON_PAUSE }.rect
        val qsave = comps.first { it.component == LayoutComponent.BUTTON_QUICK_SAVE }.rect
        val lBtn = comps.first { it.component == LayoutComponent.BUTTON_L }.rect

        assertTrue("Portrait dock core row must sit BELOW bottom screen (${pause.y} vs ${bot.bottom})", pause.y >= bot.bottom)
        assertTrue("Portrait dock extra row must sit BELOW core row (${qsave.y} vs ${pause.bottom})", qsave.y >= pause.bottom)
        assertTrue("Portrait dock must sit ABOVE shoulders (${qsave.bottom} vs ${lBtn.y})", qsave.bottom <= lBtn.y)
        assertTrue("Core dock height must be >= 44dp (got ${pause.height / scale}dp)", pause.height >= (DefaultLayoutProvider.PORTRAIT_DOCK_BASE_DP * scale).toInt())
        assertTrue("Extra dock height must be >= 36dp (got ${qsave.height / scale}dp)", qsave.height >= (DefaultLayoutProvider.PORTRAIT_DOCK_MIN_DP * scale).toInt())
        assertTrue("Dock button width must be >= 34dp (got ${qsave.width / scale}dp)", qsave.width >= (DefaultLayoutProvider.PORTRAIT_DOCK_SYM_MIN_DP * scale).toInt())
        assertZeroOverlapsAndWithinBounds("PortraitDock 1080x2400", comps, 1080, 2400)
    }
}
