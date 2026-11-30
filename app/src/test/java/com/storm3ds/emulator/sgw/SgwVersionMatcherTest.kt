package com.storm3ds.emulator.sgw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SgwVersionMatcherTest {

    private fun makeCatalogEntry(
        id: Int,
        title: String,
        platform: SgwPlatform = SgwPlatform.THREEDS,
        version: String = "1.0",
        regions: List<String> = emptyList(),
        hasTranslation: Boolean = false,
        translationVersion: String = "",
        translationReleaseId: Int? = null,
        serialId: String = "",
    ): SgwStoreItem {
        val trList = if (hasTranslation) {
            listOf(
                SgwTranslationRelease(
                    id = translationReleaseId ?: (id * 10),
                    gameId = id,
                    platformId = platform.platformId,
                    platformName = platform.label,
                    version = translationVersion,
                    gameVersion = version,
                    author = "STORM TEAM",
                    fileUrl = "/dl/${translationReleaseId ?: (id * 10)}",
                ),
            )
        } else {
            emptyList()
        }
        return SgwStoreItem(
            key = "game_$id",
            gameId = id,
            title = title,
            rawTitle = title,
            normalizedTitle = SgwVersionComparator.normalizeGameTitle(title),
            platform = platform,
            platformName = platform.label,
            isNew3ds = platform == SgwPlatform.NEW_THREEDS,
            version = version,
            gameVersion = version,
            serialId = serialId,
            regions = regions,
            catalogGame = if (!hasTranslation) SgwCatalogGame(id = id, title = title, version = version, fileExists = true) else null,
            translations = trList,
            sourceKind = if (hasTranslation) SgwSourceKind.TRANSLATION else SgwSourceKind.MAIN_CATALOG,
            hasTranslation = hasTranslation,
            isTranslationRus = hasTranslation,
            translator = if (hasTranslation) "STORM TEAM" else "",
            translationReleaseId = translationReleaseId ?: if (hasTranslation) id * 10 else null,
            translationVersion = translationVersion,
            isStormTeam = hasTranslation,
            downloadUrls = listOf("/api/games/$id/download"),
        )
    }

    @Test
    fun `multi-version site lists EU 1_0 US 1_0 US RUS 1_4 and device has US 1_0 marks ONLY US 1_0 as INSTALLED`() {
        val euEntry = makeCatalogEntry(
            id = 101,
            title = "Luigi's Mansion 2",
            version = "1.0",
            regions = listOf("EU"),
            hasTranslation = false,
        )
        val usEntry = makeCatalogEntry(
            id = 102,
            title = "Luigi's Mansion 2",
            version = "1.0",
            regions = listOf("US"),
            hasTranslation = false,
        )
        val usRusEntry = makeCatalogEntry(
            id = 103,
            title = "Luigi's Mansion 2",
            version = "1.0",
            regions = listOf("US"),
            hasTranslation = true,
            translationVersion = "1.4",
            translationReleaseId = 501,
        )
        val catalog = listOf(euEntry, usEntry, usRusEntry)

        val localDesc = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/Luigis_Mansion_2_USA.cci",
            name = "Luigi's Mansion 2",
            fileName = "Luigi's Mansion 2 (USA).cci",
            platform = SgwPlatform.THREEDS,
            uriString = "file:///roms/Luigis_Mansion_2_USA.cci",
        )

        val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(localDesc), catalog)
        val statuses = SgwGameUpdateChecker.evaluateCatalogStatuses(catalog, listOf(localDesc), updates)

        assertEquals(SgwEntryInstallStatus.NOT_INSTALLED, statuses[euEntry.key]?.first)
        assertEquals(SgwEntryInstallStatus.INSTALLED, statuses[usEntry.key]?.first)
        // Original 1.0 ROMs must never be offered a translation (1.4) as an update
        assertEquals(SgwEntryInstallStatus.NOT_INSTALLED, statuses[usRusEntry.key]?.first)
        assertEquals(1, statuses.values.count { it.first == SgwEntryInstallStatus.INSTALLED })
    }

    @Test
    fun `one-to-one claim guard allows 1 unindexed regionless ROM to claim at most 1 entry`() {
        val euEntry = makeCatalogEntry(id = 201, title = "Bravely Default", version = "1.0", regions = listOf("EU"))
        val usEntry = makeCatalogEntry(id = 202, title = "Bravely Default", version = "1.0", regions = listOf("US"))
        val catalog = listOf(euEntry, usEntry)

        val localDesc = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/Bravely_Default.cci",
            name = "Bravely Default",
            fileName = "Bravely Default.cci",
            platform = SgwPlatform.THREEDS,
        )

        val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(localDesc), catalog)
        val statuses = SgwGameUpdateChecker.evaluateCatalogStatuses(catalog, listOf(localDesc), updates)

        assertEquals(1, statuses.values.count { it.first == SgwEntryInstallStatus.INSTALLED })
        assertEquals(1, statuses.values.count { it.first == SgwEntryInstallStatus.NOT_INSTALLED })
    }

    @Test
    fun `detects 1_4 to 1_5 translation update across filename formats without installedMeta and never marks 1_4 as INSTALLED`() {
        val remoteV15 = makeCatalogEntry(
            id = 301,
            title = "Phoenix Wright Ace Attorney",
            version = "1.0",
            regions = listOf("US"),
            hasTranslation = true,
            translationVersion = "1.5",
            translationReleaseId = 900,
        )
        val catalog = listOf(remoteV15)

        val filenameVariants = listOf(
            "Phoenix Wright Ace Attorney (USA) [RUS 1.4].cci",
            "Phoenix Wright Ace Attorney (USA) [RUS] (1.4).cci",
            "Phoenix Wright Ace Attorney [RUS] v1.4.cci",
            "Phoenix Wright_Ace_Attorney_RUS_v1.4_.cci",
        )

        for (fileName in filenameVariants) {
            val localDesc = SgwGameUpdateChecker.LocalRomDescriptor(
                id = "file:///roms/$fileName",
                name = "Phoenix Wright Ace Attorney [RUS]",
                fileName = fileName,
                platform = SgwPlatform.THREEDS,
                installedMeta = null,
            )

            val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(localDesc), catalog)
            assertEquals("Expected 1 update for $fileName", 1, updates.size)
            assertEquals(SgwUpdateReason.TRANSLATION_UPDATE, updates[0].reason)
            assertEquals("1.4", updates[0].localVersion)

            val statuses = SgwGameUpdateChecker.evaluateCatalogStatuses(catalog, listOf(localDesc), updates)
            assertEquals(
                "1.4 ROM ($fileName) must NEVER be marked INSTALLED on 1.5 entry",
                SgwEntryInstallStatus.UPDATE_AVAILABLE,
                statuses[remoteV15.key]?.first,
            )
        }
    }

    @Test
    fun `1_4 equals 1_4 exact match marks entry INSTALLED with zero updates`() {
        val remoteV14 = makeCatalogEntry(
            id = 401,
            title = "Fire Emblem Awakening",
            version = "1.0",
            regions = listOf("US"),
            hasTranslation = true,
            translationVersion = "1.4",
            translationReleaseId = 700,
        )
        val catalog = listOf(remoteV14)

        val unindexed14 = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/fea_14.cci",
            name = "Fire Emblem Awakening",
            fileName = "Fire Emblem Awakening (USA) [RUS 1.4].cci",
            platform = SgwPlatform.THREEDS,
            installedMeta = null,
        )

        val unindexedUpdates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(unindexed14), catalog)
        assertTrue("1.4 == 1.4 should produce no updates", unindexedUpdates.isEmpty())
        val unindexedStatuses = SgwGameUpdateChecker.evaluateCatalogStatuses(catalog, listOf(unindexed14), unindexedUpdates)
        assertEquals(SgwEntryInstallStatus.INSTALLED, unindexedStatuses[remoteV14.key]?.first)

        val indexed14 = unindexed14.copy(
            installedMeta = SgwInstalledEntry(
                romUri = "file:///roms/fea_14.cci",
                fileName = "Fire Emblem Awakening (USA) [RUS 1.4].cci",
                gameId = 401,
                translationReleaseId = 700,
                platformId = SgwPlatform.THREEDS.platformId,
                version = "1.0",
                translationVersion = "1.4",
                regions = listOf("US"),
                isTranslated = true,
            ),
        )
        val indexedUpdates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(indexed14), catalog)
        assertTrue("Indexed 1.4 == 1.4 should produce no updates", indexedUpdates.isEmpty())
        val indexedStatuses = SgwGameUpdateChecker.evaluateCatalogStatuses(catalog, listOf(indexed14), indexedUpdates)
        assertEquals(SgwEntryInstallStatus.INSTALLED, indexedStatuses[remoteV14.key]?.first)
    }

    @Test
    fun `parseModsTranslationInfo strips both Perevod and Ozvuchka prefixes`() {
        val voiceJson = """
            [
              {
                "name": "MOD - RUS",
                "description": "Озвучка: STORM TEAM - v1.5 (12.11.2026)"
              }
            ]
        """.trimIndent()
        val parsedVoice = SgwApiClient.parseModsTranslationInfo(voiceJson)
        assertEquals("STORM TEAM", parsedVoice.translator)
        assertEquals("1.5", parsedVoice.version)
        assertTrue(parsedVoice.isStormTeam)
        assertFalse(parsedVoice.translator.orEmpty().contains("Озвучка", ignoreCase = true))

        val textJson = """
            [
              {
                "name": "MOD - RUS",
                "description": "Перевод: STORM TEAM - 1.4"
              }
            ]
        """.trimIndent()
        val parsedText = SgwApiClient.parseModsTranslationInfo(textJson)
        assertEquals("STORM TEAM", parsedText.translator)
        assertEquals("1.4", parsedText.version)
        assertTrue(parsedText.isStormTeam)
        assertFalse(parsedText.translator.orEmpty().contains("Перевод", ignoreCase = true))
    }

    @Test
    fun `parseFileNameFromHeaders reads RFC 5987 Content-Disposition and X-Filename cleanly`() {
        val rfc5987 = SgwApiClient.parseFileNameFromHeaders(
            xFilename = null,
            contentDisposition = "attachment; filename=\"fallback.cci\"; filename*=UTF-8''Luigi%27s%20Mansion%202%20%5BRUS%201.5%5D.cci",
        )
        assertNotNull(rfc5987)
        assertEquals("Luigi's Mansion 2 [RUS 1.5].cci", rfc5987)

        val xFile = SgwApiClient.parseFileNameFromHeaders(
            xFilename = "dir/Game+Plus%20%5BRUS%5D.cci",
            contentDisposition = "attachment; filename=\"other.cci\"",
        )
        assertEquals("Game+Plus [RUS].cci", xFile)
    }
}
