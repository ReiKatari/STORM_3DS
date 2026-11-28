package com.storm3ds.emulator.sgw

import android.content.Context
import com.storm3ds.emulator.domain.model.rom.Rom

object SgwGameUpdateChecker {

    fun findUpdatesForRoms(
        context: Context,
        roms: List<Rom>,
        storeItems: List<SgwStoreItem>,
    ): Map<String, SgwGameUpdateInfo> {
        if (roms.isEmpty() || storeItems.isEmpty()) return emptyMap()

        val byGameId = storeItems.filter { it.gameId > 0 }.associateBy { it.gameId }
        val bySerialId = storeItems
            .mapNotNull { item ->
                normalizeSerial(item.serialId).takeIf { it.length >= 6 }?.let { it to item }
            }
            .toMap()
        val result = LinkedHashMap<String, SgwGameUpdateInfo>()

        for (rom in roms) {
            if (rom.isDsiWareTitle) continue
            val uriStr = rom.uri.toString()
            val tracked = SgwInstalledIndexStore.findForRom(context, uriStr, rom.fileName)
            val normGameCode = normalizeSerial(rom.gameCode)

            val matchedItem = (tracked?.gameId?.takeIf { it > 0 }?.let { byGameId[it] })
                ?: normGameCode.takeIf { it.length >= 6 }?.let { bySerialId[it] }
                ?: storeItems.firstOrNull { item ->
                    val altTitles = buildList {
                        add(item.rawTitle)
                        item.catalogGame?.correctTitle?.let { add(it) }
                        item.catalogGame?.correctTitle2?.let { add(it) }
                        item.catalogGame?.title?.let { add(it) }
                        item.translations.forEach { tr ->
                            if (tr.title.isNotBlank()) add(tr.title)
                            tr.game?.title?.let { add(it) }
                        }
                    }
                    SgwVersionComparator.titlesMatch(rom.name, rom.fileName, item.title, altTitles)
                } ?: continue

            val info = evaluateUpdate(rom, matchedItem, tracked) ?: continue
            result[uriStr] = info
        }
        return result
    }

    fun evaluateUpdate(
        rom: Rom,
        item: SgwStoreItem,
        tracked: SgwInstalledRecord?,
    ): SgwGameUpdateInfo? {
        val localIsRus = tracked?.isRussian ?: SgwVersionComparator.hasRussianHint(rom.fileName, rom.name)
        val localVer = SgwVersionComparator.cleanVersionString(tracked?.installedVersion)
            .ifEmpty { SgwVersionComparator.extractVersionFromFileName(rom.fileName) }
        val localBuild = tracked?.installedTranslationBuild
            ?: SgwVersionComparator.extractBuildNumber(rom.fileName)

        val latestTr = item.latestTranslation
        val catalogVer = SgwVersionComparator.cleanVersionString(item.version)
        val remoteTrVer = SgwVersionComparator.cleanVersionString(item.effectiveTranslationVersion)

        val choices = buildDownloadChoices(item)
        if (choices.isEmpty()) return null

        // Case 1: Latest translation update exists for a Russian ROM or tracked translation
        if ((latestTr != null || remoteTrVer.isNotEmpty()) &&
            (localIsRus || (tracked?.translationReleaseId != null && tracked.translationReleaseId > 0))
        ) {
            val newerByBuild = latestTr != null && latestTr.internalBuild > 0 && localBuild > 0 && latestTr.internalBuild > localBuild
            val newerByVer = remoteTrVer.isNotEmpty() && localVer.isNotEmpty() &&
                SgwVersionComparator.compareVersions(remoteTrVer, localVer) > 0
            val newerByReleaseId = latestTr != null &&
                tracked?.translationReleaseId != null &&
                tracked.translationReleaseId > 0 &&
                latestTr.id > tracked.translationReleaseId &&
                (newerByBuild || newerByVer || (remoteTrVer.isNotEmpty() && !remoteTrVer.equals(localVer, ignoreCase = true)))

            if (newerByBuild || newerByVer || newerByReleaseId) {
                return SgwGameUpdateInfo(
                    romUri = rom.uri.toString(),
                    romName = rom.name,
                    storeItem = item,
                    currentVersion = localVer.ifEmpty { if (localBuild > 0) "build $localBuild" else "RUS" },
                    latestVersion = remoteTrVer.ifEmpty { "build ${latestTr?.internalBuild ?: 1}" },
                    updateKind = SgwUpdateKind.TRANSLATION_UPDATE,
                    changelog = item.translationNotes.ifBlank { latestTr?.changelog.orEmpty() },
                    downloadChoices = choices,
                )
            }
        }

        // Case 2: Main site version is newer than tracked or filename-detected version
        if (catalogVer.isNotEmpty() && localVer.isNotEmpty() &&
            SgwVersionComparator.compareVersions(catalogVer, localVer) > 0
        ) {
            return SgwGameUpdateInfo(
                romUri = rom.uri.toString(),
                romName = rom.name,
                storeItem = item,
                currentVersion = localVer,
                latestVersion = catalogVer,
                updateKind = SgwUpdateKind.CATALOG_VERSION,
                changelog = item.translationNotes.ifBlank { latestTr?.changelog.orEmpty() },
                downloadChoices = choices,
            )
        }

        // Case 3: Local game is NOT marked Russian yet, and STORM GAMES WORLD /translations has a Russian version
        if (!localIsRus && latestTr != null && (latestTr.fileUrl.isNotBlank() || latestTr.id > 0)) {
            val trVer = remoteTrVer.ifEmpty { "RUS" }
            return SgwGameUpdateInfo(
                romUri = rom.uri.toString(),
                romName = rom.name,
                storeItem = item,
                currentVersion = localVer.ifEmpty { "ENG" },
                latestVersion = if (trVer.equals("RUS", ignoreCase = true)) "RUS" else "RUS $trVer",
                updateKind = SgwUpdateKind.TRANSLATION_AVAILABLE,
                changelog = item.translationNotes.ifBlank { latestTr.changelog },
                downloadChoices = choices,
            )
        }

        return null
    }

    fun buildDownloadChoices(item: SgwStoreItem): List<SgwDownloadSourceChoice> {
        val list = mutableListOf<SgwDownloadSourceChoice>()
        val tr = item.latestTranslation
        if (tr != null && (tr.fileUrl.isNotBlank() || tr.id > 0)) {
            val ver = SgwVersionComparator.cleanVersionString(tr.version).ifEmpty {
                SgwVersionComparator.cleanVersionString(tr.gameVersion)
            }
            list.add(
                SgwDownloadSourceChoice(
                    id = "tr_${tr.id}",
                    label = buildString {
                        append("STORM GAMES WORLD - ")
                        append(if (tr.author.isNotBlank()) tr.author else if (tr.translationType.isNotBlank()) tr.translationType else "RUS")
                        if (ver.isNotBlank()) append(" (").append(ver).append(")")
                    },
                    version = ver,
                    sizeLabel = tr.fileSize,
                    translationRelease = tr,
                    isCatalogDownload = false,
                ),
            )
        }
        val cat = item.catalogGame
        if (cat != null && (cat.fileExists || cat.hasFile)) {
            val ver = SgwVersionComparator.cleanVersionString(cat.version)
            list.add(
                SgwDownloadSourceChoice(
                    id = "cat_${cat.id}",
                    label = buildString {
                        append("STORM GAMES WORLD - ")
                        append(item.platformName)
                        if (ver.isNotBlank()) append(" (").append(ver).append(")")
                    },
                    version = ver,
                    sizeLabel = cat.size.orEmpty(),
                    translationRelease = null,
                    isCatalogDownload = true,
                ),
            )
        }
        return list
    }

    fun normalizeSerial(raw: String?): String {
        return raw.orEmpty()
            .trim()
            .removePrefix("0x")
            .removePrefix("0X")
            .replace("-", "")
            .replace(" ", "")
            .uppercase()
    }
}
