package com.storm3ds.emulator.sgw

import android.content.Context
import com.storm3ds.emulator.domain.model.rom.Rom
import java.util.Locale

object SgwGameUpdateChecker {

    data class LocalRomDescriptor(
        val id: String,
        val name: String,
        val fileName: String,
        val customName: String? = null,
        val isShortcut: Boolean = false,
        val platform: SgwPlatform? = null,
        val uriString: String = "",
        val gameCode: String = "",
        val hash: String = "",
        val installedMeta: SgwInstalledEntry? = null,
    )

    data class DescriptorUpdateMatch(
        val descriptor: LocalRomDescriptor,
        val remoteEntry: SgwStoreItem,
        val reason: SgwUpdateReason,
        val localVersion: String?,
    )

    fun fromRom(
        rom: Rom,
        keyId: String = rom.uri.toString(),
        installedMeta: SgwInstalledEntry? = null,
    ): LocalRomDescriptor {
        val inferredPlatform = when {
            rom.isVirtualBoy -> SgwPlatform.VIRTUAL_BOY
            installedMeta != null && installedMeta.platformId > 0 ->
                SgwPlatform.fromPlatformId(installedMeta.platformId)
            rom.fileName.contains("New Nintendo 2DS XL", ignoreCase = true) ||
                rom.fileName.contains("New 2DS XL", ignoreCase = true) ||
                rom.fileName.contains("KTR-", ignoreCase = true) ||
                rom.fileName.contains("New Nintendo 3DS", ignoreCase = true) ||
                rom.fileName.contains("New 3DS", ignoreCase = true) -> SgwPlatform.NEW_THREEDS
            rom.fileName.contains("Nintendo 2DS", ignoreCase = true) -> SgwPlatform.THREEDS
            else -> null
        }
        return LocalRomDescriptor(
            id = keyId,
            name = rom.name,
            fileName = rom.fileName,
            customName = rom.config.customName,
            isShortcut = rom.isDsiWareTitle || rom.isInstalledDsiWareShortcut,
            platform = inferredPlatform,
            uriString = rom.uri.toString(),
            gameCode = rom.gameCode,
            hash = rom.retroAchievementsHash,
            installedMeta = installedMeta,
        )
    }

    fun romsToDescriptors(
        roms: List<Rom>,
        installedMetaByUri: Map<String, SgwInstalledEntry> = emptyMap(),
    ): List<LocalRomDescriptor> {
        if (roms.isEmpty()) return emptyList()
        val metaByFileName = HashMap<String, SgwInstalledEntry>(installedMetaByUri.size)
        for (meta in installedMetaByUri.values) {
            val key = meta.fileName.trim().lowercase(Locale.ROOT)
            if (key.isNotEmpty()) {
                metaByFileName[key] = meta
            }
        }
        return roms.mapIndexed { idx, rom ->
            val uriStr = rom.uri.toString()
            val keyId = if (uriStr.isNotBlank()) uriStr else "$idx:${rom.fileName}"
            val meta = installedMetaByUri[uriStr]
                ?: metaByFileName[rom.fileName.trim().lowercase(Locale.ROOT)]
            fromRom(rom, keyId, meta)
        }
    }

    fun findUpdatesForRoms(
        context: Context,
        roms: List<Rom>,
        storeItems: List<SgwStoreItem>,
        installedMetaByUri: Map<String, SgwInstalledEntry> = SgwInstalledIndexStore.getAll(context),
    ): Map<String, SgwGameUpdateInfo> {
        if (roms.isEmpty() || storeItems.isEmpty()) return emptyMap()
        val romByDescriptorId = HashMap<String, Rom>(roms.size)
        val descriptors = romsToDescriptors(roms, installedMetaByUri)
        descriptors.forEachIndexed { idx, desc ->
            romByDescriptorId[desc.id] = roms[idx]
        }
        val matches = findUpdatesForDescriptors(descriptors, storeItems)
        val result = LinkedHashMap<String, SgwGameUpdateInfo>(matches.size)
        for (match in matches) {
            val rom = romByDescriptorId[match.descriptor.id] ?: continue
            val item = match.remoteEntry
            val choices = buildDownloadChoices(item)
            if (choices.isEmpty()) continue
            val latestVer = SgwVersionComparator.effectiveVersion(item).ifBlank { "1.0" }
            val uriStr = rom.uri.toString()
            result[uriStr] = SgwGameUpdateInfo(
                romUri = uriStr,
                romName = rom.name,
                storeItem = item,
                currentVersion = match.localVersion,
                latestVersion = latestVer,
                reason = match.reason,
                changelog = item.translationNotes.ifBlank { item.latestTranslation?.changelog.orEmpty() },
                downloadChoices = choices,
            )
        }
        return result
    }

    private data class RemoteTargetKey(
        val platform: SgwPlatform,
        val targetIdKey: String,
        val isTranslated: Boolean,
        val translationReleaseId: Int,
    )

    private data class UpdateObservation(
        val descriptor: LocalRomDescriptor,
        val remoteEntry: SgwStoreItem,
        val localVersion: String?,
        val isAlreadyUpToDate: Boolean,
        val candidate: DescriptorUpdateMatch?,
    )

    private fun remoteTargetKey(item: SgwStoreItem): RemoteTargetKey {
        val translated = item.hasTranslation
        val targetIdKey = if (item.gameId > 0) {
            "id:${item.gameId}"
        } else {
            "title:${item.normalizedTitle.ifBlank { SgwVersionComparator.normalizeGameTitle(item.title) }}"
        }
        return RemoteTargetKey(
            platform = item.platform,
            targetIdKey = targetIdKey,
            isTranslated = translated,
            translationReleaseId = if (translated) (item.translationReleaseId ?: 0) else 0,
        )
    }

    fun findUpdatesForDescriptors(
        descriptors: List<LocalRomDescriptor>,
        storeItems: List<SgwStoreItem>,
    ): List<DescriptorUpdateMatch> {
        if (descriptors.isEmpty() || storeItems.isEmpty()) return emptyList()

        val byGameId = storeItems.filter { it.gameId > 0 }.groupBy { it.gameId }
        val bySerialId = HashMap<String, MutableList<SgwStoreItem>>()
        val byNormTitle = HashMap<String, MutableList<SgwStoreItem>>()

        for (item in storeItems) {
            val serialNorm = normalizeSerial(item.serialId)
            if (serialNorm.length >= 6) {
                bySerialId.getOrPut(serialNorm) { ArrayList(2) }.add(item)
            }
            val codeNorm = normalizeSerial(item.codeName)
            if (codeNorm.length >= 6) {
                bySerialId.getOrPut(codeNorm) { ArrayList(2) }.add(item)
            }
            val titleSet = LinkedHashSet<String>()
            fun addTitle(raw: String?) {
                if (raw.isNullOrBlank()) return
                val norm = SgwVersionComparator.normalizeGameTitle(raw)
                if (norm.length >= 2) titleSet.add(norm)
            }
            addTitle(item.title)
            addTitle(item.rawTitle)
            addTitle(item.catalogGame?.correctTitle)
            addTitle(item.catalogGame?.correctTitle2)
            addTitle(item.catalogGame?.title)
            item.translations.forEach { tr ->
                addTitle(tr.title)
                addTitle(tr.game?.title)
                addTitle(tr.game?.correctTitle)
            }
            for (norm in titleSet) {
                byNormTitle.getOrPut(norm) { ArrayList(2) }.add(item)
            }
        }

        val observationsByTarget = LinkedHashMap<RemoteTargetKey, MutableList<UpdateObservation>>()
        for (desc in descriptors) {
            if (desc.isShortcut) continue
            val meta = desc.installedMeta
            val localDisplay = desc.customName?.takeIf { it.isNotBlank() } ?: desc.name
            val keyFile = SgwVersionComparator.normalizeGameTitle(desc.fileName)
            val keyDisplay = SgwVersionComparator.normalizeGameTitle(localDisplay)
            val normGameCode = normalizeSerial(desc.gameCode)
            if (keyFile.length < 2 && keyDisplay.length < 2 && normGameCode.length < 6 && (meta == null || meta.gameId <= 0)) {
                continue
            }

            val rawCandidates = LinkedHashSet<SgwStoreItem>()
            if (meta != null && meta.gameId > 0) {
                rawCandidates.addAll(byGameId[meta.gameId].orEmpty())
            }
            if (normGameCode.length >= 6) {
                rawCandidates.addAll(bySerialId[normGameCode].orEmpty())
            }
            if (keyFile.length >= 2) {
                rawCandidates.addAll(byNormTitle[keyFile].orEmpty())
            }
            if (keyDisplay.length >= 2 && keyDisplay != keyFile) {
                rawCandidates.addAll(byNormTitle[keyDisplay].orEmpty())
            }

            val candidates = rawCandidates.filter { item ->
                (desc.platform == null || item.platform == desc.platform) &&
                    item.canDownload &&
                    hasDownloadableFile(item)
            }
            if (candidates.isEmpty()) continue

            val track = resolveLocalTrack(desc)
            val localTranslated = track.translated

            val localVer = if (localTranslated) {
                meta?.translationVersion?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
                    ?: meta?.version?.takeIf { meta.isTranslated }?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
                    ?: SgwVersionComparator.extractVersion(desc.fileName)
                    ?: SgwVersionComparator.extractVersion(desc.name)
            } else {
                meta?.version?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
                    ?: SgwVersionComparator.extractVersion(desc.fileName)
                    ?: SgwVersionComparator.extractVersion(desc.name)
            }

            val localRegions = (meta?.regions?.mapNotNull(SgwVersionComparator::normalizeRegionTag)?.toSet().orEmpty())
                .ifEmpty { SgwVersionComparator.extractRegionsFromRom(desc.gameCode, desc.fileName, localDisplay) }

            val transAll = if (localTranslated) {
                candidates.filter { (it.hasTranslation || it.latestTranslation != null) && matchesTranslationTrack(track, it) }
            } else {
                emptyList()
            }
            val transCandidates = filterRegionCompatibleIfAvailable(transAll, localRegions)
            val mainAll = if (!localTranslated) {
                candidates.filter { !it.hasTranslation && (it.catalogGame != null || it.downloadUrls.isNotEmpty()) }
            } else {
                emptyList()
            }
            val mainCandidates = mainAll.filter { entry ->
                val entryRegions = entry.regions.mapNotNull(SgwVersionComparator::normalizeRegionTag).toSet()
                localRegions.isEmpty() || entryRegions.isEmpty() || localRegions.any { it in entryRegions }
            }

            val transMatch = pickBestMatchingEntry(transCandidates, desc, localRegions)
            val mainMatch = pickBestMatchingEntry(mainCandidates, desc, localRegions)

            val observation = evaluateDescriptorObservation(desc, localVer, track, mainMatch, transMatch)
            if (observation != null) {
                val targetKey = remoteTargetKey(observation.remoteEntry)
                observationsByTarget.getOrPut(targetKey) { ArrayList(2) }.add(observation)
            }
        }

        val updates = ArrayList<DescriptorUpdateMatch>(observationsByTarget.size)
        for (group in observationsByTarget.values) {
            if (group.any { it.isAlreadyUpToDate }) continue
            pickBestUpdateObservation(group)?.let(updates::add)
        }
        return updates
    }

    private fun evaluateDescriptorObservation(
        desc: LocalRomDescriptor,
        localVer: String?,
        track: LocalTrack,
        mainMatch: SgwStoreItem?,
        transMatch: SgwStoreItem?,
    ): UpdateObservation? {
        val localBuild = desc.installedMeta?.installedTranslationBuild
            ?: SgwVersionComparator.extractBuildNumber(desc.fileName)

        if (track.translated) {
            if (transMatch != null && matchesTranslationTrack(track, transMatch)) {
                val upToDateByHashOrMeta = matchesLocalHashOrMeta(desc, transMatch)
                val remoteTransVer = SgwVersionComparator.effectiveVersion(transMatch)
                val latestTr = transMatch.latestTranslation
                val newerByBuild = latestTr != null && latestTr.internalBuild > 0 && localBuild > 0 &&
                    latestTr.internalBuild > localBuild && !SgwVersionComparator.isRemoteNewer(remoteTransVer, localVer)
                val isNewer = !upToDateByHashOrMeta &&
                    (SgwVersionComparator.isRemoteNewer(localVer, remoteTransVer) || newerByBuild)
                val cand = if (isNewer) {
                    DescriptorUpdateMatch(desc, transMatch, SgwUpdateReason.TRANSLATION_UPDATE, localVer)
                } else {
                    null
                }
                return UpdateObservation(desc, transMatch, localVer, isAlreadyUpToDate = !isNewer, candidate = cand)
            }
            return null
        }

        if (mainMatch != null && !mainMatch.hasTranslation) {
            val remoteMainVer = SgwApiClient.stripVersionPrefix(mainMatch.version)
            val upToDate = matchesLocalHashOrMeta(desc, mainMatch) ||
                !SgwVersionComparator.isRemoteNewer(localVer, remoteMainVer)
            val cand = if (!upToDate) {
                DescriptorUpdateMatch(desc, mainMatch, SgwUpdateReason.NEWER_VERSION, localVer)
            } else {
                null
            }
            return UpdateObservation(desc, mainMatch, localVer, upToDate, cand)
        }
        return null
    }

    private fun pickBestUpdateObservation(observations: List<UpdateObservation>): DescriptorUpdateMatch? {
        val candidates = observations.mapNotNull { obs -> obs.candidate?.let { obs to it } }
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates[0].second
        return candidates.maxWithOrNull { (obsA, candA), (obsB, candB) ->
            val metaIdA = if (obsA.descriptor.installedMeta?.gameId == candA.remoteEntry.gameId && candA.remoteEntry.gameId > 0) 1 else 0
            val metaIdB = if (obsB.descriptor.installedMeta?.gameId == candB.remoteEntry.gameId && candB.remoteEntry.gameId > 0) 1 else 0
            if (metaIdA != metaIdB) return@maxWithOrNull metaIdA.compareTo(metaIdB)

            val platA = if (obsA.descriptor.platform == candA.remoteEntry.platform) 1 else 0
            val platB = if (obsB.descriptor.platform == candB.remoteEntry.platform) 1 else 0
            if (platA != platB) return@maxWithOrNull platA.compareTo(platB)

            val verCmp = SgwVersionComparator.compareVersions(obsA.localVersion ?: "1.0", obsB.localVersion ?: "1.0")
            if (verCmp != 0) return@maxWithOrNull verCmp

            val hasMetaA = if (obsA.descriptor.installedMeta != null) 1 else 0
            val hasMetaB = if (obsB.descriptor.installedMeta != null) 1 else 0
            hasMetaA.compareTo(hasMetaB)
        }?.second
    }

    private fun filterRegionCompatibleIfAvailable(
        candidates: List<SgwStoreItem>,
        localRegions: Set<String>,
    ): List<SgwStoreItem> {
        if (candidates.isEmpty() || localRegions.isEmpty()) return candidates
        val regionMatched = candidates.filter { entry ->
            val entryRegions = entry.regions.mapNotNull(SgwVersionComparator::normalizeRegionTag).toSet()
            entryRegions.isEmpty() || localRegions.any { it in entryRegions }
        }
        return if (regionMatched.isNotEmpty()) regionMatched else candidates
    }

    private fun hasDownloadableFile(item: SgwStoreItem): Boolean {
        val tr = item.latestTranslation
        if (tr != null && (tr.fileUrl.isNotBlank() || tr.id > 0)) return true
        val cat = item.catalogGame
        if (cat != null) {
            if (cat.variants.isNotEmpty()) return true
            if (cat.variantsExplicitlyEmpty) return false
            return cat.fileExists || cat.hasFile || item.downloadUrls.isNotEmpty()
        }
        return item.downloadUrls.isNotEmpty()
    }

    private fun pickBestMatchingEntry(
        candidates: List<SgwStoreItem>,
        desc: LocalRomDescriptor,
        localRegions: Set<String>,
    ): SgwStoreItem? {
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates[0]

        val metaGameId = desc.installedMeta?.gameId ?: 0
        val localHash = desc.hash.trim()
        val normLocalSerial = normalizeSerial(desc.gameCode)

        return candidates.maxWithOrNull { a, b ->
            val aDl = if (hasDownloadableFile(a)) 1 else 0
            val bDl = if (hasDownloadableFile(b)) 1 else 0
            if (aDl != bDl) return@maxWithOrNull aDl.compareTo(bDl)

            val aMeta = if (metaGameId > 0 && a.gameId == metaGameId) 1 else 0
            val bMeta = if (metaGameId > 0 && b.gameId == metaGameId) 1 else 0
            if (aMeta != bMeta) return@maxWithOrNull aMeta.compareTo(bMeta)

            val aHash = if (matchesHash(localHash, a)) 1 else 0
            val bHash = if (matchesHash(localHash, b)) 1 else 0
            if (aHash != bHash) return@maxWithOrNull aHash.compareTo(bHash)

            val aSerial = if (normLocalSerial.length >= 6 &&
                (normalizeSerial(a.serialId) == normLocalSerial || normalizeSerial(a.codeName) == normLocalSerial)
            ) 1 else 0
            val bSerial = if (normLocalSerial.length >= 6 &&
                (normalizeSerial(b.serialId) == normLocalSerial || normalizeSerial(b.codeName) == normLocalSerial)
            ) 1 else 0
            if (aSerial != bSerial) return@maxWithOrNull aSerial.compareTo(bSerial)

            val aReg = if (localRegions.isNotEmpty() && a.regions.mapNotNull(SgwVersionComparator::normalizeRegionTag).any { it in localRegions }) 1 else 0
            val bReg = if (localRegions.isNotEmpty() && b.regions.mapNotNull(SgwVersionComparator::normalizeRegionTag).any { it in localRegions }) 1 else 0
            if (aReg != bReg) return@maxWithOrNull aReg.compareTo(bReg)

            val aPlat = if (desc.platform != null && a.platform == desc.platform) 1 else 0
            val bPlat = if (desc.platform != null && b.platform == desc.platform) 1 else 0
            if (aPlat != bPlat) return@maxWithOrNull aPlat.compareTo(bPlat)

            SgwVersionComparator.compareVersions(
                SgwVersionComparator.effectiveVersion(a),
                SgwVersionComparator.effectiveVersion(b),
            )
        }
    }

    private fun matchesHash(localHash: String, remote: SgwStoreItem): Boolean {
        if (localHash.isBlank()) return false
        val clean = localHash.trim()
        val md5 = remote.md5?.trim()
        if (!md5.isNullOrBlank() && clean.equals(md5, ignoreCase = true)) {
            return true
        }
        val crc = remote.crc?.trim()
        if (!crc.isNullOrBlank() && !crc.equals("00000000", ignoreCase = true)) {
            if (clean.equals(crc, ignoreCase = true) || clean.equals(crc.padStart(8, '0'), ignoreCase = true)) {
                return true
            }
        }
        val chdSha1 = remote.chdSha1?.trim()
        if (!chdSha1.isNullOrBlank() && clean.equals(chdSha1, ignoreCase = true)) {
            return true
        }
        return false
    }

    private fun matchesLocalHashOrMeta(desc: LocalRomDescriptor, remote: SgwStoreItem): Boolean {
        if (matchesHash(desc.hash, remote)) return true
        val meta = desc.installedMeta ?: return false
        if (meta.gameId > 0 && meta.gameId == remote.gameId && meta.platformId == remote.platform.platformId) {
            val remoteReleaseId = remote.translationReleaseId ?: 0
            val metaEffective = meta.translationVersion?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
                ?: SgwApiClient.stripVersionPrefix(meta.version)
            val remoteEffective = SgwVersionComparator.effectiveVersion(remote)
            if (meta.translationReleaseId > 0 && remoteReleaseId > 0 && meta.translationReleaseId == remoteReleaseId) {
                return !SgwVersionComparator.isRemoteNewer(metaEffective, remoteEffective)
            }
            if (meta.isTranslated == remote.hasTranslation && !SgwVersionComparator.isRemoteNewer(metaEffective, remoteEffective)) {
                return true
            }
        }
        return false
    }

    private data class LocalTrack(
        val translated: Boolean,
        val isStormTeam: Boolean,
        val knownTranslator: String,
        val trackKnown: Boolean,
    )

    private fun resolveLocalTrack(desc: LocalRomDescriptor): LocalTrack {
        val meta = desc.installedMeta
        val translated = (meta?.isTranslated == true) ||
            SgwVersionComparator.hasTranslationMarker(desc.fileName) ||
            SgwVersionComparator.hasTranslationMarker(desc.name)
        if (!translated) {
            return LocalTrack(translated = false, isStormTeam = false, knownTranslator = "", trackKnown = true)
        }
        val metaTranslator = meta?.translator?.trim().orEmpty()
        val isStormTeam = (meta?.isStormTeam == true) ||
            SgwVersionComparator.hasStormTeamMarker(metaTranslator) ||
            SgwVersionComparator.hasStormTeamMarker(desc.fileName) ||
            SgwVersionComparator.hasStormTeamMarker(desc.name)
        val trackKnown = isStormTeam || (meta != null && metaTranslator.isNotBlank())
        return LocalTrack(
            translated = true,
            isStormTeam = isStormTeam,
            knownTranslator = metaTranslator,
            trackKnown = trackKnown,
        )
    }

    private fun matchesTranslationTrack(track: LocalTrack, entry: SgwStoreItem): Boolean {
        if (!track.translated) return !entry.hasTranslation
        if (!entry.hasTranslation) return false
        if (track.isStormTeam) return entry.isStormTeam
        if (track.trackKnown) {
            if (entry.isStormTeam) return false
            val remoteTranslator = entry.effectiveTranslator
            return remoteTranslator.isBlank() || remoteTranslator.equals(track.knownTranslator, ignoreCase = true)
        }
        return true
    }

    /**
     * Evaluates install/update status for every catalog entry using a strict 1-to-1 claim guard:
     * each local ROM descriptor can mark at most ONE catalog entry as INSTALLED.
     */
    fun evaluateCatalogStatuses(
        entries: List<SgwStoreItem>,
        descriptors: List<LocalRomDescriptor>,
        updates: List<DescriptorUpdateMatch>,
    ): Map<String, Pair<SgwEntryInstallStatus, DescriptorUpdateMatch?>> {
        val statusMap = LinkedHashMap<String, Pair<SgwEntryInstallStatus, DescriptorUpdateMatch?>>(entries.size)
        if (entries.isEmpty()) return statusMap

        // 1. Mark update targets first
        for (entry in entries) {
            val matchingUpdate = updates.firstOrNull { cand ->
                matchesEntryForUpdate(entry, cand.remoteEntry)
            }
            if (matchingUpdate != null) {
                statusMap[entry.key] = SgwEntryInstallStatus.UPDATE_AVAILABLE to matchingUpdate
            }
        }

        // 2. Collect all valid (entry, descriptor, score) install matches
        data class ClaimCandidate(
            val entryKey: String,
            val descriptorId: String,
            val score: Int,
        )
        val candidates = ArrayList<ClaimCandidate>()
        for (entry in entries) {
            if (statusMap.containsKey(entry.key)) continue
            for (desc in descriptors) {
                val score = scoreInstalledMatch(entry, desc)
                if (score > 0) {
                    candidates.add(ClaimCandidate(entry.key, desc.id, score))
                }
            }
        }

        // 3. Greedily assign 1-to-1 (each descriptor claims at most 1 entry)
        candidates.sortByDescending { it.score }
        val claimedDescriptors = HashSet<String>()
        for (cand in candidates) {
            if (cand.entryKey in statusMap || cand.descriptorId in claimedDescriptors) continue
            statusMap[cand.entryKey] = SgwEntryInstallStatus.INSTALLED to null
            claimedDescriptors.add(cand.descriptorId)
        }

        // 4. Remaining entries are NOT_INSTALLED
        for (entry in entries) {
            if (!statusMap.containsKey(entry.key)) {
                statusMap[entry.key] = SgwEntryInstallStatus.NOT_INSTALLED to null
            }
        }
        return statusMap
    }

    fun evaluateEntryStatus(
        entry: SgwStoreItem,
        descriptors: List<LocalRomDescriptor>,
        updates: List<DescriptorUpdateMatch>,
    ): Pair<SgwEntryInstallStatus, DescriptorUpdateMatch?> {
        val matchingUpdate = updates.firstOrNull { cand ->
            matchesEntryForUpdate(entry, cand.remoteEntry)
        }
        if (matchingUpdate != null) {
            return SgwEntryInstallStatus.UPDATE_AVAILABLE to matchingUpdate
        }
        val bestScore = descriptors.maxOfOrNull { desc -> scoreInstalledMatch(entry, desc) } ?: -1
        return if (bestScore > 0) {
            SgwEntryInstallStatus.INSTALLED to null
        } else {
            SgwEntryInstallStatus.NOT_INSTALLED to null
        }
    }

    private fun matchesEntryForUpdate(entry: SgwStoreItem, remoteEntry: SgwStoreItem): Boolean {
        if (entry.key == remoteEntry.key) return true
        return remoteEntry.platform == entry.platform &&
            remoteEntry.gameId == entry.gameId &&
            (
                remoteEntry.sourceKind == entry.sourceKind ||
                    (entry.translationReleaseId != null && remoteEntry.translationReleaseId == entry.translationReleaseId)
                )
    }

    private fun scoreInstalledMatch(
        entry: SgwStoreItem,
        desc: LocalRomDescriptor,
    ): Int {
        if (desc.isShortcut) return -1
        if (desc.platform != null && desc.platform != entry.platform) return -1

        val entryTargetVer = SgwVersionComparator.effectiveVersion(entry)
        val entryRegions = entry.regions.mapNotNull(SgwVersionComparator::normalizeRegionTag).toSet()
        val localDisplay = desc.customName?.takeIf { it.isNotBlank() } ?: desc.name
        val meta = desc.installedMeta

        val track = resolveLocalTrack(desc)
        val localTranslated = track.translated
        if (!matchesTranslationTrack(track, entry)) {
            return -1
        }

        val localVer = if (localTranslated) {
            meta?.translationVersion?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
                ?: meta?.version?.takeIf { meta.isTranslated }?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
                ?: SgwVersionComparator.extractVersion(desc.fileName)
                ?: SgwVersionComparator.extractVersion(desc.name)
        } else {
            meta?.version?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
                ?: SgwVersionComparator.extractVersion(desc.fileName)
                ?: SgwVersionComparator.extractVersion(desc.name)
        }

        // Strict guard: never mark an older ROM (e.g. 1.4) as INSTALLED on a newer entry (e.g. 1.5)
        if (SgwVersionComparator.isRemoteNewer(localVer, entryTargetVer)) {
            return -1
        }

        val localRegions = (meta?.regions?.mapNotNull(SgwVersionComparator::normalizeRegionTag)?.toSet().orEmpty())
            .ifEmpty { SgwVersionComparator.extractRegionsFromRom(desc.gameCode, desc.fileName, localDisplay) }
        val regionsCompatible = localRegions.isEmpty() || entryRegions.isEmpty() || localRegions.any { it in entryRegions }
        if (!regionsCompatible) {
            return -1
        }

        val platBonus = if (desc.platform == entry.platform) 30 else 0
        val regionBonus = if (localRegions.isNotEmpty() && entryRegions.isNotEmpty()) 50 else 0

        // Check A: recorded installedMeta exact match
        if (meta != null && meta.gameId > 0 && meta.gameId == entry.idCompat) {
            if (meta.isTranslated == entry.hasTranslation) {
                val metaEffectiveVer = meta.translationVersion?.let(SgwApiClient::stripVersionPrefix)?.takeIf { it.isNotBlank() }
                    ?: SgwApiClient.stripVersionPrefix(meta.version)
                val releaseMatches = (entry.translationReleaseId ?: 0) == 0 ||
                    meta.translationReleaseId == 0 ||
                    meta.translationReleaseId == entry.translationReleaseId
                val versionMatches = versionMatchesExactly(metaEffectiveVer, entryTargetVer)
                if (releaseMatches && versionMatches && !SgwVersionComparator.isRemoteNewer(metaEffectiveVer, entryTargetVer)) {
                    return 1000 + platBonus + regionBonus
                }
            }
        }

        // Check B: exact MD5 / CRC hash
        if (matchesHash(desc.hash, entry) && localTranslated == entry.hasTranslation) {
            return 500 + platBonus + regionBonus
        }

        // Check C: unindexed exact platform / title / serial / isTranslated / region / exact-version match
        val localNorm = SgwVersionComparator.normalizeGameTitle(desc.fileName)
            .ifBlank { SgwVersionComparator.normalizeGameTitle(localDisplay) }
        val normLocalSerial = normalizeSerial(desc.gameCode)
        val normEntrySerial = normalizeSerial(entry.serialId)
        val serialMatch = normLocalSerial.length >= 6 && normEntrySerial.length >= 6 && normLocalSerial == normEntrySerial
        val titleMatch = localNorm.length >= 2 && localNorm == entry.normalizedTitle
        if (!serialMatch && !titleMatch) return -1

        if (localTranslated != entry.hasTranslation) return -1
        if (!versionMatchesExactly(localVer, entryTargetVer)) return -1

        return (if (serialMatch) 200 else 0) +
            (if (titleMatch) 100 else 0) +
            regionBonus +
            platBonus +
            20
    }

    private fun versionMatchesExactly(localVer: String?, entryTargetVer: String): Boolean {
        return if (localVer.isNullOrBlank()) {
            entryTargetVer.isBlank() || SgwVersionComparator.compareVersions("1.0", entryTargetVer) == 0
        } else {
            (entryTargetVer.isBlank() && SgwVersionComparator.compareVersions(localVer, "1.0") == 0) ||
                (entryTargetVer.isNotBlank() && SgwVersionComparator.compareVersions(localVer, entryTargetVer) == 0)
        }
    }

    private val SgwStoreItem.idCompat: Int
        get() = gameId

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
        } else if (list.isEmpty() && item.downloadUrls.isNotEmpty()) {
            val ver = SgwVersionComparator.effectiveVersion(item)
            list.add(
                SgwDownloadSourceChoice(
                    id = item.key,
                    label = buildString {
                        append("STORM GAMES WORLD - ")
                        append(item.platformName)
                        if (ver.isNotBlank()) append(" (").append(ver).append(")")
                    },
                    version = ver,
                    sizeLabel = item.sizeLabel,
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
            .uppercase(Locale.ROOT)
    }
}
