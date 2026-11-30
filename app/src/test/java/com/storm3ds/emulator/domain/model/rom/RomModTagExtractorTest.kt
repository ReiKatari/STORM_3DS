package com.storm3ds.emulator.domain.model.rom

import com.storm3ds.emulator.domain.model.RomModFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RomModTagExtractorTest {

    @Test
    fun `extracts standard and reversed MOD tags with version stripping and M spacing`() {
        assertEquals(
            listOf("MOD - M. RUS"),
            RomModTagExtractor.extractModTags("Xenoblade Chronicles 3D (2015) [JP] [MOD - M. RUS] (1.0).3ds"),
        )
        assertEquals(
            listOf("MOD - RUS"),
            RomModTagExtractor.extractModTags("Fire Emblem - Awakening [EU] [MOD - RUS 1.4].cia"),
        )
        assertEquals(
            listOf("MOD - M. RUS"),
            RomModTagExtractor.extractModTags("Bravely Default [MOD - M. RUS v1.4].z3ds"),
        )
        assertEquals(
            listOf("MOD - RUS"),
            RomModTagExtractor.extractModTags("Shin Megami Tensei IV [US] [RUS - MOD].cci"),
        )
        assertEquals(
            listOf("MOD - M. RUS"),
            RomModTagExtractor.extractModTags("Phoenix Wright [M. RUS - MOD].3ds"),
        )
        assertEquals(
            listOf("MOD - M. RUS"),
            RomModTagExtractor.extractModTags("Castlevania - Mirror of Fate [MOD-M.RUS].3ds"),
        )
        assertEquals(
            listOf("MOD - RUS"),
            RomModTagExtractor.extractModTags("Mario Kart 7 [MOD \u2014 RUS].3ds"),
        )
    }

    @Test
    fun `preserves non-version tokens and mixed-case labels in other MOD tags`() {
        assertEquals(
            listOf("MOD - D-Pad Controls"),
            RomModTagExtractor.extractModTags("The Legend of Zelda - A Link Between Worlds (USA) [MOD - D-Pad Controls].3ds"),
        )
        assertEquals(
            listOf("MOD - 60FPS"),
            RomModTagExtractor.extractModTags("Luigi's Mansion - Dark Moon (USA) [MOD - 60FPS].3ds"),
        )
        assertEquals(
            listOf("MOD - Widescreen 16:9"),
            RomModTagExtractor.extractModTags("Metroid - Samus Returns (USA) [MOD - Widescreen 16:9].3ds"),
        )
        assertEquals(
            listOf("MOD - UNDUB"),
            RomModTagExtractor.extractModTags("Bravely Second (USA) (MOD - UNDUB).3ds"),
        )
        assertEquals(
            listOf("MOD"),
            RomModTagExtractor.extractModTags("Pokemon Ultra Sun [MOD].3dsx"),
        )
    }

    @Test
    fun `extracts multiple distinct tags and deduplicates case-insensitively`() {
        val tags = RomModTagExtractor.extractModTags(
            "Pokemon (USA) [MOD - M. RUS] [MOD - 60FPS].3ds",
            "Pokemon [MOD - m. rus]",
        )
        assertEquals(listOf("MOD - M. RUS", "MOD - 60FPS"), tags)
    }

    @Test
    fun `never produces false positives on normal titles or Modern words`() {
        assertTrue(RomModTagExtractor.extractModTags("Fire Emblem [US] [ENG] (1.0) (1G).3ds").isEmpty())
        assertTrue(RomModTagExtractor.extractModTags("Modern Combat 3D (USA).3ds").isEmpty())
        assertTrue(RomModTagExtractor.extractModTags("Racing Game (Modern Mode) (USA).3ds").isEmpty())
        assertTrue(RomModTagExtractor.extractModTags("ModNation Racers (USA) (1.0).3ds").isEmpty())
    }

    @Test
    fun `detects Russian MOD tags accurately`() {
        assertTrue(RomModTagExtractor.isRussianModTag("MOD - M. RUS"))
        assertTrue(RomModTagExtractor.isRussianModTag("MOD - RUS"))
        assertTrue(RomModTagExtractor.isRussianModTag("MOD - RU TEXT"))
        assertFalse(RomModTagExtractor.isRussianModTag("MOD - 60FPS"))
        assertFalse(RomModTagExtractor.isRussianModTag("MOD - D-Pad Controls"))
        assertFalse(RomModTagExtractor.isRussianModTag("MOD"))
    }

    @Test
    fun `sorts MOD filter options prioritizing M RUS then RUS then other RUS then other MODs`() {
        val sorted = RomModTagExtractor.sortModFilterOptions(
            mapOf(
                "MOD - 60FPS" to 10,
                "MOD - UNDUB" to 2,
                "MOD - RUS" to 3,
                "MOD - M. RUS" to 1,
                "MOD - RU VOICE" to 4,
            ),
        )
        assertEquals(
            listOf(
                "MOD - M. RUS",
                "MOD - RUS",
                "MOD - RU VOICE",
                "MOD - 60FPS",
                "MOD - UNDUB",
            ),
            sorted.map { it.tag },
        )
    }

    @Test
    fun `matches NONE ANY_MOD and SPECIFIC filters case-insensitively`() {
        val modTags = listOf("MOD - M. RUS", "MOD - 60FPS")
        val emptyTags = emptyList<String>()

        assertTrue(RomModTagExtractor.matchesModFilter(modTags, RomModFilter.NONE))
        assertTrue(RomModTagExtractor.matchesModFilter(emptyTags, RomModFilter.NONE))

        assertTrue(RomModTagExtractor.matchesModFilter(modTags, RomModFilter.ANY_MOD))
        assertFalse(RomModTagExtractor.matchesModFilter(emptyTags, RomModFilter.ANY_MOD))

        assertTrue(RomModTagExtractor.matchesModFilter(modTags, RomModFilter.SPECIFIC("MOD - m. rus")))
        assertFalse(RomModTagExtractor.matchesModFilter(modTags, RomModFilter.SPECIFIC("MOD - RUS")))
        assertFalse(RomModTagExtractor.matchesModFilter(emptyTags, RomModFilter.SPECIFIC("MOD - M. RUS")))
    }

    @Test
    fun `primaryModTag prefers Russian MOD when multiple MOD tags exist`() {
        val tags = RomModTagExtractor.extractModTags("Game [MOD - 60FPS] [MOD - RUS].3ds")
        assertEquals(listOf("MOD - 60FPS", "MOD - RUS"), tags)
        val primary = tags.firstOrNull { RomModTagExtractor.isRussianModTag(it) } ?: tags.firstOrNull()
        assertEquals("MOD - RUS", primary)
        assertNull(RomModTagExtractor.extractModTags("Clean Game (USA).3ds").firstOrNull())
    }
}
