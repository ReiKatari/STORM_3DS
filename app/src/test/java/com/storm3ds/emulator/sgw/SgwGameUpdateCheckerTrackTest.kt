package com.storm3ds.emulator.sgw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SgwGameUpdateCheckerTrackTest {

    private fun makeEntry(
        id: Int,
        title: String = "Xenoblade Chronicles 3D",
        version: String = "1.0",
        regions: List<String> = listOf("US"),
        hasTranslation: Boolean = false,
        translationVersion: String = "",
        translator: String = "",
        isStormTeam: Boolean = false,
        releaseId: Int? = null,
    ): SgwStoreItem {
        val tr = if (hasTranslation) {
            listOf(
                SgwTranslationRelease(
                    id = releaseId ?: (id * 10),
                    gameId = id,
                    platformId = SgwPlatform.THREEDS.platformId,
                    platformName = SgwPlatform.THREEDS.label,
                    version = translationVersion,
                    gameVersion = version,
                    author = translator,
                    fileUrl = "/dl/${releaseId ?: (id * 10)}",
                ),
            )
        } else {
            emptyList()
        }
        return SgwStoreItem(
            key = if (hasTranslation) "tr_${id}_${releaseId ?: (id * 10)}" else "orig_$id",
            gameId = id,
            title = title,
            rawTitle = title,
            normalizedTitle = SgwVersionComparator.normalizeGameTitle(title),
            platform = SgwPlatform.THREEDS,
            platformName = SgwPlatform.THREEDS.label,
            version = version,
            gameVersion = version,
            regions = regions,
            catalogGame = if (!hasTranslation) SgwCatalogGame(id = id, title = title, version = version, fileExists = true) else null,
            translations = tr,
            sourceKind = if (hasTranslation) SgwSourceKind.TRANSLATION else SgwSourceKind.MAIN_CATALOG,
            hasTranslation = hasTranslation,
            isTranslationRus = hasTranslation,
            translator = translator,
            translationReleaseId = releaseId ?: if (hasTranslation) id * 10 else null,
            translationVersion = translationVersion,
            isStormTeam = isStormTeam,
            downloadUrls = listOf("/api/games/$id/download"),
        )
    }

    @Test
    fun `original 1_0 never offers translation 1_4 as update and marks original installed`() {
        val original = makeEntry(id = 10, version = "1.0", hasTranslation = false)
        val stormTeam = makeEntry(
            id = 11,
            version = "1.0",
            hasTranslation = true,
            translationVersion = "1.4",
            translator = "STORM TEAM",
            isStormTeam = true,
            releaseId = 101,
        )
        val catalog = listOf(original, stormTeam)
        val localOriginal = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/xb_orig.cci",
            name = "Xenoblade Chronicles 3D",
            fileName = "Xenoblade Chronicles 3D (USA) (1.0).cci",
            platform = SgwPlatform.THREEDS,
            installedMeta = SgwInstalledEntry(
                romUri = "file:///roms/xb_orig.cci",
                fileName = "Xenoblade Chronicles 3D (USA) (1.0).cci",
                gameId = 10,
                version = "1.0",
                regions = listOf("US"),
                isTranslated = false,
            ),
        )

        val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(localOriginal), catalog)
        assertTrue("Original 1.0 must have 0 updates when only STORM TEAM 1.4 is newer", updates.isEmpty())

        val statuses = SgwGameUpdateChecker.evaluateCatalogStatuses(catalog, listOf(localOriginal), updates)
        assertEquals(SgwEntryInstallStatus.INSTALLED, statuses[original.key]?.first)
        assertEquals(SgwEntryInstallStatus.NOT_INSTALLED, statuses[stormTeam.key]?.first)
    }

    @Test
    fun `original 1_0 updates only to newer original 1_2 even when translation 1_4 exists`() {
        val originalNew = makeEntry(id = 20, version = "1.2", hasTranslation = false)
        val stormTeam = makeEntry(
            id = 21,
            version = "1.0",
            hasTranslation = true,
            translationVersion = "1.4",
            translator = "STORM TEAM",
            isStormTeam = true,
            releaseId = 201,
        )
        val catalog = listOf(originalNew, stormTeam)
        val localOriginal = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/xb_orig_10.cci",
            name = "Xenoblade Chronicles 3D",
            fileName = "Xenoblade Chronicles 3D (USA) (1.0).cci",
            platform = SgwPlatform.THREEDS,
        )

        val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(localOriginal), catalog)
        assertEquals(1, updates.size)
        assertEquals(SgwUpdateReason.NEWER_VERSION, updates[0].reason)
        assertEquals(originalNew.key, updates[0].remoteEntry.key)
    }

    @Test
    fun `storm team 1_3 updates only to storm team 1_4 even when original 1_5 exists`() {
        val originalNewer = makeEntry(id = 30, version = "1.5", hasTranslation = false)
        val stormTeam14 = makeEntry(
            id = 31,
            version = "1.0",
            hasTranslation = true,
            translationVersion = "1.4",
            translator = "STORM TEAM",
            isStormTeam = true,
            releaseId = 301,
        )
        val otherTeam16 = makeEntry(
            id = 32,
            version = "1.0",
            hasTranslation = true,
            translationVersion = "1.6",
            translator = "OtherTeam",
            isStormTeam = false,
            releaseId = 302,
        )
        val catalog = listOf(originalNewer, stormTeam14, otherTeam16)
        val localStorm = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/xb_storm_13.cci",
            name = "Xenoblade Chronicles 3D [RUS STORM TEAM 1.3]",
            fileName = "Xenoblade Chronicles 3D (USA) [RUS STORM TEAM 1.3].cci",
            platform = SgwPlatform.THREEDS,
            installedMeta = SgwInstalledEntry(
                romUri = "file:///roms/xb_storm_13.cci",
                fileName = "Xenoblade Chronicles 3D (USA) [RUS STORM TEAM 1.3].cci",
                gameId = 31,
                translationReleaseId = 299,
                version = "1.0",
                translationVersion = "1.3",
                regions = listOf("US"),
                isTranslated = true,
                translator = "STORM TEAM",
                isStormTeam = true,
            ),
        )

        val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(localStorm), catalog)
        assertEquals(1, updates.size)
        assertEquals(SgwUpdateReason.TRANSLATION_UPDATE, updates[0].reason)
        assertEquals(stormTeam14.key, updates[0].remoteEntry.key)
    }

    @Test
    fun `storm team 1_4 does not update to original 1_5 and marks storm team installed`() {
        val original = makeEntry(id = 40, version = "1.5", hasTranslation = false)
        val stormTeam = makeEntry(
            id = 41,
            version = "1.0",
            hasTranslation = true,
            translationVersion = "1.4",
            translator = "STORM TEAM",
            isStormTeam = true,
            releaseId = 401,
        )
        val catalog = listOf(original, stormTeam)
        val localStorm14 = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/xb_storm_14.cci",
            name = "Xenoblade Chronicles 3D [RUS]",
            fileName = "Xenoblade Chronicles 3D (USA) [RUS 1.4].cci",
            platform = SgwPlatform.THREEDS,
            installedMeta = SgwInstalledEntry(
                romUri = "file:///roms/xb_storm_14.cci",
                fileName = "Xenoblade Chronicles 3D (USA) [RUS 1.4].cci",
                gameId = 41,
                translationReleaseId = 401,
                version = "1.0",
                translationVersion = "1.4",
                regions = listOf("US"),
                isTranslated = true,
                translator = "STORM TEAM",
                isStormTeam = true,
            ),
        )

        val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(localStorm14), catalog)
        assertTrue(updates.isEmpty())

        val statuses = SgwGameUpdateChecker.evaluateCatalogStatuses(catalog, listOf(localStorm14), updates)
        assertEquals(SgwEntryInstallStatus.NOT_INSTALLED, statuses[original.key]?.first)
        assertEquals(SgwEntryInstallStatus.INSTALLED, statuses[stormTeam.key]?.first)
    }

    @Test
    fun `non storm team rus 1_0 does not cross update to storm team 1_4`() {
        val stormTeam = makeEntry(
            id = 50,
            version = "1.0",
            hasTranslation = true,
            translationVersion = "1.4",
            translator = "STORM TEAM",
            isStormTeam = true,
            releaseId = 501,
        )
        val catalog = listOf(stormTeam)
        val localOther = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/xb_other_10.cci",
            name = "Xenoblade Chronicles 3D [RUS]",
            fileName = "Xenoblade Chronicles 3D (USA) [RUS 1.0].cci",
            platform = SgwPlatform.THREEDS,
            installedMeta = SgwInstalledEntry(
                romUri = "file:///roms/xb_other_10.cci",
                fileName = "Xenoblade Chronicles 3D (USA) [RUS 1.0].cci",
                gameId = 51,
                translationReleaseId = 509,
                version = "1.0",
                translationVersion = "1.0",
                regions = listOf("US"),
                isTranslated = true,
                translator = "OtherTeam",
                isStormTeam = false,
            ),
        )

        val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(localOther), catalog)
        assertTrue("Non-STORM TEAM translation must not update to STORM TEAM release", updates.isEmpty())
    }

    @Test
    fun `two duplicate local copies of same game produce only one update card`() {
        val remote = makeEntry(id = 60, title = "AlphaBounce", version = "1.3", hasTranslation = false)
        val copy1 = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/folder1/AlphaBounce_v1.2.cci",
            name = "AlphaBounce",
            fileName = "AlphaBounce (USA) (v1.2).cci",
            platform = SgwPlatform.THREEDS,
        )
        val copy2 = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/folder2/AlphaBounce_v1.2.cci",
            name = "AlphaBounce",
            fileName = "AlphaBounce (USA) (v1.2).cci",
            platform = SgwPlatform.THREEDS,
        )

        val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(copy1, copy2), listOf(remote))
        assertEquals(1, updates.size)
        assertEquals(60, updates.first().remoteEntry.gameId)
    }

    @Test
    fun `one outdated local copy and one up to date copy produce zero update cards`() {
        val remote = makeEntry(id = 60, title = "AlphaBounce", version = "1.3", hasTranslation = false)
        val oldCopy = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/folder1/AlphaBounce_v1.2.cci",
            name = "AlphaBounce",
            fileName = "AlphaBounce (USA) (v1.2).cci",
            platform = SgwPlatform.THREEDS,
        )
        val newCopy = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/folder2/AlphaBounce_v1.3.cci",
            name = "AlphaBounce",
            fileName = "AlphaBounce (USA) (v1.3).cci",
            platform = SgwPlatform.THREEDS,
        )

        val updates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(oldCopy, newCopy), listOf(remote))
        assertTrue(updates.isEmpty())
        val statuses = SgwGameUpdateChecker.evaluateCatalogStatuses(listOf(remote), listOf(oldCopy, newCopy), updates)
        assertEquals(SgwEntryInstallStatus.INSTALLED, statuses[remote.key]?.first)
    }

    @Test
    fun `removing local descriptor transitions status to not installed`() {
        val remote = makeEntry(id = 60, title = "AlphaBounce", version = "1.3", hasTranslation = false)
        val localCopy = SgwGameUpdateChecker.LocalRomDescriptor(
            id = "file:///roms/AlphaBounce_v1.3.cci",
            name = "AlphaBounce",
            fileName = "AlphaBounce (USA) (v1.3).cci",
            platform = SgwPlatform.THREEDS,
        )

        val beforeUpdates = SgwGameUpdateChecker.findUpdatesForDescriptors(listOf(localCopy), listOf(remote))
        val beforeStatuses = SgwGameUpdateChecker.evaluateCatalogStatuses(listOf(remote), listOf(localCopy), beforeUpdates)
        assertEquals(SgwEntryInstallStatus.INSTALLED, beforeStatuses[remote.key]?.first)

        val afterUpdates = SgwGameUpdateChecker.findUpdatesForDescriptors(emptyList(), listOf(remote))
        val afterStatuses = SgwGameUpdateChecker.evaluateCatalogStatuses(listOf(remote), emptyList(), afterUpdates)
        assertTrue(afterUpdates.isEmpty())
        assertEquals(SgwEntryInstallStatus.NOT_INSTALLED, afterStatuses[remote.key]?.first)
    }
}
