package com.storm3ds.emulator.config

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DefaultIniKeysTest {
    private fun resolveRepoFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("..", relativePath),
            File("../..", relativePath),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("Could not locate $relativePath from working dir ${File(".").absolutePath}")
    }

    @Test
    fun allAndroidSettingKeysAreDeclaredOrOmittedInDefaultIni() {
        val cmakeFile = resolveRepoFile("core/CMakeModules/GenerateSettingKeys.cmake")
        val defaultIniFile = resolveRepoFile("app/src/main/cpp/jni/default_ini.h")

        val cmakeText = cmakeFile.readText(Charsets.UTF_8)
        val foreachKeyLists = Regex("""foreach\s*\(\s*KEY\s+IN\s+ITEMS(.*?)\)""", RegexOption.DOT_MATCHES_ALL)
            .findAll(cmakeText)
            .map { it.groupValues[1] }
            .toList()
        assertTrue("Expected at least 3 foreach blocks in GenerateSettingKeys.cmake", foreachKeyLists.size >= 3)

        // Block 0 = Shared setting keys, Block 2 = Android setting keys
        val expectedKeys = buildSet {
            Regex(""""([a-z0-9_]+)"""").findAll(foreachKeyLists[0]).forEach { add(it.groupValues[1]) }
            Regex(""""([a-z0-9_]+)"""").findAll(foreachKeyLists[2]).forEach { add(it.groupValues[1]) }
        }
        assertTrue("Expected >150 Android keys", expectedKeys.size > 150)

        val iniText = defaultIniFile.readText(Charsets.UTF_8)
        val declared = Regex("""DECLARE_KEY\(\s*([a-z0-9_]+)\s*\)""")
            .findAll(iniText)
            .map { it.groupValues[1] }
            .toSet()
        val omitted = Regex("""Settings::Keys::([a-z0-9_]+)""")
            .findAll(iniText)
            .map { it.groupValues[1] }
            .toSet()
        val covered = declared + omitted

        val missing = expectedKeys.filterNot { it in covered }.sorted()
        assertTrue(
            "Keys in GenerateSettingKeys.cmake missing from app/src/main/cpp/jni/default_ini.h: $missing",
            missing.isEmpty(),
        )
    }
}
