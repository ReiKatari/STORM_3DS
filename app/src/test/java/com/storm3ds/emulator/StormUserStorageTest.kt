package com.storm3ds.emulator

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StormUserStorageTest {
    @Test
    fun stormUserStorageDeclaresCanonicalRootAndAllStandardSubdirs() {
        assertEquals("STORM 3DS", StormUserStorage.ROOT_FOLDER_NAME)
        val required = listOf(
            "bios", "saves", "states", "cheats", "covers", "screenshots",
            "shaders", "bezels", "roms", "logs", "settings", "drivers", "cache",
        )
        for (sub in required) {
            assertTrue("Missing subdir $sub", sub in StormUserStorage.STANDARD_SUBDIRS)
        }
    }
}
