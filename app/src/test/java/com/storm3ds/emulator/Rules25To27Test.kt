package com.storm3ds.emulator

import com.storm3ds.emulator.sgw.SgwFilterIcons
import com.storm3ds.emulator.sgw.SgwQuickFilter
import com.storm3ds.emulator.sgw.SgwRegionFilter
import com.storm3ds.emulator.sgw.SgwSourceFilterOption
import com.storm3ds.emulator.ui.emulator.input.SpeedHotkeyGestureController
import com.storm3ds.emulator.ui.settings.dialogs.ShaderGalleryItem
import com.storm3ds.emulator.ui.settings.dialogs.StormShaderGalleryLoader
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Rules25To27Test {

    private fun resolveRepoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            if (File(dir, "app/src/main/assets/shaders/shaders_catalog.json").exists()) {
                return dir
            }
            dir = dir.parentFile
        }
        return File("F:/STORM 3DS")
    }

    // --- Rule 25: SGW Region & Source/Team Icons ---

    @Test
    fun `rule 25 maps all 7 sgw regions and unknown fallback to expected icons`() {
        assertEquals(R.drawable.ic_reg_all, SgwFilterIcons.regionIconRes(SgwRegionFilter.ALL))
        assertEquals(R.drawable.ic_reg_usa, SgwFilterIcons.regionIconRes(SgwRegionFilter.USA))
        assertEquals(R.drawable.ic_reg_eur, SgwFilterIcons.regionIconRes(SgwRegionFilter.EUR))
        assertEquals(R.drawable.ic_reg_jpn, SgwFilterIcons.regionIconRes(SgwRegionFilter.JPN))
        assertEquals(R.drawable.ic_reg_ww, SgwFilterIcons.regionIconRes(SgwRegionFilter.WW))
        assertEquals(R.drawable.ic_reg_bra, SgwFilterIcons.regionIconRes(SgwRegionFilter.BRA))
        assertEquals(R.drawable.ic_reg_kor, SgwFilterIcons.regionIconRes(SgwRegionFilter.KOR))

        assertEquals(R.drawable.ic_reg_usa, SgwFilterIcons.regionIconRes("us"))
        assertEquals(R.drawable.ic_reg_bra, SgwFilterIcons.regionIconRes("BRA"))
        assertEquals(R.drawable.ic_reg_kor, SgwFilterIcons.regionIconRes("kr"))
        assertEquals(R.drawable.ic_reg_ww, SgwFilterIcons.regionIconRes("XYZ_UNKNOWN"))
    }

    @Test
    fun `rule 25 maps all sgw source filters and any non-storm team to expected icons`() {
        assertEquals(
            R.drawable.ic_src_all,
            SgwFilterIcons.sourceIconRes(SgwSourceFilterOption.Quick(SgwQuickFilter.ALL)),
        )
        assertEquals(
            R.drawable.ic_src_storm_team,
            SgwFilterIcons.sourceIconRes(SgwSourceFilterOption.Quick(SgwQuickFilter.STORM_TEAM)),
        )
        assertEquals(
            R.drawable.ic_cat_translations,
            SgwFilterIcons.sourceIconRes(SgwSourceFilterOption.Quick(SgwQuickFilter.TRANSLATIONS)),
        )
        assertEquals(
            R.drawable.ic_src_installed,
            SgwFilterIcons.sourceIconRes(SgwSourceFilterOption.Quick(SgwQuickFilter.INSTALLED)),
        )
        assertEquals(
            R.drawable.ic_src_other_team,
            SgwFilterIcons.sourceIconRes(SgwSourceFilterOption.Quick(SgwQuickFilter.OTHER_TEAM)),
        )
        assertEquals(
            R.drawable.ic_src_other_team,
            SgwFilterIcons.sourceIconRes(SgwSourceFilterOption.Team("Shedevr")),
        )
        assertEquals(
            R.drawable.ic_src_storm_team,
            SgwFilterIcons.sourceIconRes(SgwSourceFilterOption.Team("STORM TEAM")),
        )
    }

    // --- Rule 26: Shader Gallery Deduplication & Strict Single-Row Selection ---

    @Test
    fun `rule 26 shaders catalog json has zero duplicate ids or preset paths`() {
        val catalogFile = File(resolveRepoRoot(), "app/src/main/assets/shaders/shaders_catalog.json")
        assertTrue(catalogFile.exists())
        val arr = JsonParser.parseString(catalogFile.readText(Charsets.UTF_8)).asJsonArray
        val ids = mutableSetOf<String>()
        val paths = mutableSetOf<String>()
        for (el in arr) {
            val obj = el.asJsonObject
            val id = (obj.get("id")?.asString ?: "").trim().lowercase()
            val presetPath = StormShaderGalleryLoader.normalizeShaderPath(obj.get("presetPath")?.asString ?: "")
            assertTrue("Duplicate shader id in catalog: $id", ids.add(id))
            if (presetPath.isNotEmpty()) {
                assertTrue("Duplicate shader presetPath in catalog: $presetPath", paths.add(presetPath))
            }
        }
        assertFalse("dot_glsl alias should be removed", "dot_glsl" in ids)
        assertFalse("storm_lcd3x_sharp alias should be removed", "storm_lcd3x_sharp" in ids)
        assertFalse("ds_builtin_lcd duplicate should be removed", "ds_builtin_lcd" in ids)
        assertFalse("ds_builtin_scanlines duplicate should be removed", "ds_builtin_scanlines" in ids)
        assertFalse("ds_builtin_hq4x duplicate should be removed", "ds_builtin_hq4x" in ids)
        assertFalse("ds_builtin_ai_upscale duplicate should be removed", "ds_builtin_ai_upscale" in ids)
    }

    @Test
    fun `rule 26 deduplicates gallery items and enforces strict single-row selection`() {
        val raw = listOf(
            ShaderGalleryItem("builtin_xbr2", "xBR2", "pixel", "xbr2", null, "XBR2", 1, true, isBuiltin = true, isCustom = false),
            ShaderGalleryItem("ra_xbrz_freescale", "xBRZ Freescale HD", "pixel", "retroarch", "edge-smoothing/xbrz/xbrz-freescale.slangp", "", 1, true, isBuiltin = false, isCustom = false),
            ShaderGalleryItem("ra_dot", "Dot Matrix", "handheld", "retroarch", "handheld/dot.slangp", "", 1, true, isBuiltin = false, isCustom = false),
            ShaderGalleryItem("custom_dot", "dot", "custom", "retroarch", "dot.slangp", "", 1, false, isBuiltin = false, isCustom = true),
            ShaderGalleryItem("dup_dot", "Dot Matrix Duplicate", "handheld", "retroarch", "handheld\\dot.slangp", "", 1, false, isBuiltin = false, isCustom = false),
        )
        val deduped = StormShaderGalleryLoader.deduplicateGalleryItems(raw)
        assertEquals(3, deduped.size)

        val selectedId = StormShaderGalleryLoader.resolveInitialSelectedId(
            items = deduped,
            initialFiltering = "retroarch",
            initialPresetPath = "handheld\\dot.slangp",
        )
        assertEquals("ra_dot", selectedId)
        val highlightedCount = deduped.count { StormShaderGalleryLoader.isItemSelected(selectedId, it) }
        assertEquals(1, highlightedCount)
    }

    // --- Rule 27: Unified Fast-Forward & Rewind Gestures ---

    private class FakeScheduler : SpeedHotkeyGestureController.Scheduler {
        data class Scheduled(val runAtMs: Long, val action: Runnable)
        var currentMs: Long = 1000L
        private val pending = mutableListOf<Scheduled>()

        override fun postDelayed(delayMs: Long, action: Runnable) {
            pending.removeAll { it.action === action }
            pending.add(Scheduled(currentMs + delayMs, action))
        }

        override fun removeCallbacks(action: Runnable) {
            pending.removeAll { it.action === action }
        }

        fun advanceBy(deltaMs: Long) {
            val target = currentMs + deltaMs
            while (true) {
                val next = pending.filter { it.runAtMs <= target }.minByOrNull { it.runAtMs } ?: break
                pending.remove(next)
                currentMs = next.runAtMs
                next.action.run()
            }
            currentMs = target
        }
    }

    @Test
    fun `rule 27 short tap toggles on and off without opening radial wheel`() {
        val scheduler = FakeScheduler()
        var active = false
        var radialOpens = 0
        val ctrl = SpeedHotkeyGestureController(
            isCurrentlyActive = { active },
            onSetActive = { active = it },
            onOpenRadialWheel = { radialOpens++ },
            nowMs = { scheduler.currentMs },
            scheduler = scheduler,
        )

        ctrl.onPressDown()
        scheduler.advanceBy(120L)
        ctrl.onPressUp()
        assertTrue(active)
        assertEquals(0, radialOpens)

        scheduler.advanceBy(520L)
        ctrl.onPressDown()
        scheduler.advanceBy(90L)
        ctrl.onPressUp()
        assertFalse(active)
        assertEquals(0, radialOpens)
    }

    @Test
    fun `rule 27 hold activates momentarily and turns off on release with zero radial wheel`() {
        val scheduler = FakeScheduler()
        var active = false
        var radialOpens = 0
        val ctrl = SpeedHotkeyGestureController(
            isCurrentlyActive = { active },
            onSetActive = { active = it },
            onOpenRadialWheel = { radialOpens++ },
            nowMs = { scheduler.currentMs },
            scheduler = scheduler,
        )

        ctrl.onPressDown()
        scheduler.advanceBy(259L)
        assertFalse(active)
        scheduler.advanceBy(1L) // 260ms hold threshold reached
        assertTrue(active)
        assertTrue(ctrl.isHoldActive())
        assertEquals(0, radialOpens)

        scheduler.advanceBy(500L)
        ctrl.onPressUp()
        assertFalse(active)
        assertFalse(ctrl.isHoldActive())
        assertEquals(0, radialOpens)
    }

    @Test
    fun `rule 27 fast double tap restores pre-tap state cleanly and opens radial wheel`() {
        val scheduler = FakeScheduler()
        var active = false
        var radialOpens = 0
        val ctrl = SpeedHotkeyGestureController(
            isCurrentlyActive = { active },
            onSetActive = { active = it },
            onOpenRadialWheel = { radialOpens++ },
            nowMs = { scheduler.currentMs },
            scheduler = scheduler,
        )

        // Case 1: initially OFF -> double-tap restores OFF and opens wheel
        ctrl.onPressDown()
        scheduler.advanceBy(80L)
        ctrl.onPressUp()
        assertTrue(active)
        scheduler.advanceBy(120L) // <= 280ms
        ctrl.onPressDown()
        assertFalse(active)
        assertEquals(1, radialOpens)
        scheduler.advanceBy(60L)
        ctrl.onPressUp()
        assertFalse(active)

        // Case 2: initially ON -> double-tap restores ON and opens wheel
        active = true
        scheduler.advanceBy(520L)
        ctrl.onPressDown()
        scheduler.advanceBy(70L)
        ctrl.onPressUp()
        assertFalse(active)
        scheduler.advanceBy(150L)
        ctrl.onPressDown()
        assertTrue(active)
        assertEquals(2, radialOpens)
        scheduler.advanceBy(50L)
        ctrl.onPressUp()
        assertTrue(active)
    }

    @Test
    fun `rule 27 fast forward and rewind stay mutually exclusive`() {
        val scheduler = FakeScheduler()
        var ffActive = false
        var rewindActive = false

        val ffCtrl = SpeedHotkeyGestureController(
            isCurrentlyActive = { ffActive },
            onSetActive = { enabled ->
                if (enabled) rewindActive = false
                ffActive = enabled
            },
            onOpenRadialWheel = {},
            nowMs = { scheduler.currentMs },
            scheduler = scheduler,
        )
        val rewindCtrl = SpeedHotkeyGestureController(
            isCurrentlyActive = { rewindActive },
            onSetActive = { enabled ->
                if (enabled) ffActive = false
                rewindActive = enabled
            },
            onOpenRadialWheel = {},
            nowMs = { scheduler.currentMs },
            scheduler = scheduler,
        )

        ffCtrl.onPressDown()
        scheduler.advanceBy(100L)
        ffCtrl.onPressUp()
        assertTrue(ffActive)
        assertFalse(rewindActive)

        rewindCtrl.onPressDown()
        scheduler.advanceBy(100L)
        rewindCtrl.onPressUp()
        assertTrue(rewindActive)
        assertFalse(ffActive)

        scheduler.advanceBy(500L) // clear prior FF double-tap window (450ms)
        ffCtrl.onPressDown()
        scheduler.advanceBy(300L) // momentary hold FF disables Rewind
        assertTrue(ffActive)
        assertFalse(rewindActive)
        ffCtrl.onPressUp()
        assertFalse(ffActive)
    }
}
