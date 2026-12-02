package com.storm3ds.emulator.sgw

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.storm3ds.emulator.R
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.domain.repositories.RomsRepository
import com.storm3ds.emulator.domain.repositories.SettingsRepository
import com.storm3ds.emulator.ui.romlist.boxart.BoxArtRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

data class SgwStoreUiState(
    val isLoading: Boolean = true,
    val errorMessage: String? = null,
    val searchQuery: String = "",
    val filter: SgwCatalogFilter = SgwCatalogFilter.THREEDS,
    val quickFilter: SgwQuickFilter = SgwQuickFilter.ALL,
    val items: List<SgwStoreItem> = emptyList(),
    val updates: List<SgwGameUpdateInfo> = emptyList(),
    val threeDsCount: Int = 0,
    val newThreeDsCount: Int = 0,
    val twoDsCount: Int = 0,
    val newTwoDsXlCount: Int = 0,
    val virtualBoyCount: Int = 0,
    val translationsCount: Int = 0,
    val updatesCount: Int = 0,
    val entryStatusByKey: Map<String, SgwEntryInstallStatus> = emptyMap(),
    val updateByItemKey: Map<String, SgwGameUpdateInfo> = emptyMap(),
    val activeDownload: SgwDownloadProgress? = null,
    val isBusy: Boolean = false,
    val highlightedRomUri: String? = null,
    val lastReplaceResult: SgwReplaceResult? = null,
)

@HiltViewModel
class SgwStoreViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val romsRepository: RomsRepository,
    private val settingsRepository: SettingsRepository,
    private val boxArtRepository: BoxArtRepository,
) : ViewModel() {

    val imageHttpClient: OkHttpClient = SgwApiClient.imageHttpClient
    val boxArtIndexReady: StateFlow<Boolean> = boxArtRepository.indexReady

    private val rawCatalog = MutableStateFlow<List<SgwStoreItem>>(emptyList())
    private val isLoading = MutableStateFlow(true)
    private val errorMessage = MutableStateFlow<String?>(null)
    private val searchQuery = MutableStateFlow("")
    private val filter = MutableStateFlow(SgwCatalogFilter.THREEDS)
    private val quickFilter = MutableStateFlow(SgwQuickFilter.ALL)
    private val activeDownload = MutableStateFlow<SgwDownloadProgress?>(null)
    private val isBusy = MutableStateFlow(false)
    private val highlightedRomUri = MutableStateFlow<String?>(null)
    private val lastReplaceResult = MutableStateFlow<SgwReplaceResult?>(null)

    private var activeJob: Job? = null
    private val operationMutex = Mutex()
    private val cancelRequested = AtomicBoolean(false)
    @Volatile
    private var userSelectedTab = false
    @Volatile
    private var latestRomsSnapshot: List<Rom> = emptyList()

    val uiState: StateFlow<SgwStoreUiState> = combine(
        rawCatalog,
        isLoading,
        errorMessage,
        searchQuery,
        filter,
        romsRepository.getRoms(),
        SgwInstalledIndexStore.metaFlow,
        activeDownload,
        isBusy,
        highlightedRomUri,
        lastReplaceResult,
        quickFilter,
    ) { values: Array<Any?> ->
        @Suppress("UNCHECKED_CAST")
        val catalog = values[0] as List<SgwStoreItem>
        val loading = values[1] as Boolean
        val error = values[2] as String?
        val query = values[3] as String
        val activeFilter = values[4] as SgwCatalogFilter
        @Suppress("UNCHECKED_CAST")
        val localRoms = values[5] as List<Rom>
        @Suppress("UNCHECKED_CAST")
        val installedMeta = values[6] as Map<String, SgwInstalledEntry>
        val download = values[7] as SgwDownloadProgress?
        val busy = values[8] as Boolean
        val highlightUri = values[9] as String?
        val replaceResult = values[10] as SgwReplaceResult?
        val activeQuickFilter = values[11] as SgwQuickFilter

        latestRomsSnapshot = localRoms

        val descriptors = SgwGameUpdateChecker.romsToDescriptors(localRoms, installedMeta)
        val descriptorUpdates = SgwGameUpdateChecker.findUpdatesForDescriptors(descriptors, catalog)
        val updatesByRomUri = SgwGameUpdateChecker.findUpdatesForRoms(context, localRoms, catalog, installedMeta)
        val allUpdates = updatesByRomUri.values.toList()
        val updateByKey = allUpdates.associateBy { it.storeItem.key }

        val catalogStatusPairs = SgwGameUpdateChecker.evaluateCatalogStatuses(
            entries = catalog,
            descriptors = descriptors,
            updates = descriptorUpdates,
        )
        val entryStatusByKey = catalogStatusPairs.mapValues { it.value.first }

        val threeDsCount = catalog.count { it.platform == SgwPlatform.THREEDS }
        val newThreeDsCount = catalog.count { it.platform == SgwPlatform.NEW_THREEDS }
        val twoDsCount = catalog.count { it.platform == SgwPlatform.TWODS }
        val newTwoDsXlCount = catalog.count { it.platform == SgwPlatform.NEW_TWODS_XL }
        val virtualBoyCount = catalog.count { it.platform == SgwPlatform.VIRTUAL_BOY }
        val translationsCount = catalog.count { it.hasTranslation || it.hasRussian }
        val updatesCount = allUpdates.size

        val normQuery = query.trim().lowercase()
        val quickMatches: (SgwStoreItem) -> Boolean = { item ->
            val st = entryStatusByKey[item.key] ?: SgwEntryInstallStatus.NOT_INSTALLED
            when (activeQuickFilter) {
                SgwQuickFilter.ALL -> true
                SgwQuickFilter.STORM_TEAM -> item.isStormTeam
                SgwQuickFilter.TRANSLATIONS -> item.hasTranslation || item.hasRussian
                SgwQuickFilter.INSTALLED ->
                    st == SgwEntryInstallStatus.INSTALLED || st == SgwEntryInstallStatus.UPDATE_AVAILABLE
            }
        }
        val quickMatchesForUpdates: (SgwStoreItem) -> Boolean = { item ->
            when (activeQuickFilter) {
                SgwQuickFilter.ALL, SgwQuickFilter.INSTALLED -> true
                SgwQuickFilter.STORM_TEAM -> item.isStormTeam
                SgwQuickFilter.TRANSLATIONS -> item.hasTranslation || item.hasRussian
            }
        }
        val filteredItems = when (activeFilter) {
            SgwCatalogFilter.THREEDS -> catalog.filter {
                it.platform == SgwPlatform.THREEDS && quickMatches(it) && (normQuery.isEmpty() || it.matchesQuery(normQuery))
            }
            SgwCatalogFilter.NEW_THREEDS -> catalog.filter {
                it.platform == SgwPlatform.NEW_THREEDS && quickMatches(it) && (normQuery.isEmpty() || it.matchesQuery(normQuery))
            }
            SgwCatalogFilter.TWODS -> catalog.filter {
                it.platform == SgwPlatform.TWODS && quickMatches(it) && (normQuery.isEmpty() || it.matchesQuery(normQuery))
            }
            SgwCatalogFilter.NEW_TWODS_XL -> catalog.filter {
                it.platform == SgwPlatform.NEW_TWODS_XL && quickMatches(it) && (normQuery.isEmpty() || it.matchesQuery(normQuery))
            }
            SgwCatalogFilter.VIRTUAL_BOY -> catalog.filter {
                it.platform == SgwPlatform.VIRTUAL_BOY && quickMatches(it) && (normQuery.isEmpty() || it.matchesQuery(normQuery))
            }
            SgwCatalogFilter.TRANSLATIONS -> catalog.filter {
                (it.hasTranslation || it.hasRussian) && quickMatches(it) && (normQuery.isEmpty() || it.matchesQuery(normQuery))
            }
            SgwCatalogFilter.UPDATES -> emptyList()
        }
        val filteredUpdates = if (activeFilter == SgwCatalogFilter.UPDATES) {
            allUpdates.filter { upd ->
                quickMatchesForUpdates(upd.storeItem) && (
                    normQuery.isEmpty() ||
                        upd.romName.lowercase().contains(normQuery) ||
                        upd.storeItem.matchesQuery(normQuery)
                    )
            }
        } else {
            allUpdates
        }

        SgwStoreUiState(
            isLoading = loading,
            errorMessage = error,
            searchQuery = query,
            filter = activeFilter,
            quickFilter = activeQuickFilter,
            items = filteredItems,
            updates = filteredUpdates,
            threeDsCount = threeDsCount,
            newThreeDsCount = newThreeDsCount,
            twoDsCount = twoDsCount,
            newTwoDsXlCount = newTwoDsXlCount,
            virtualBoyCount = virtualBoyCount,
            translationsCount = translationsCount,
            updatesCount = updatesCount,
            entryStatusByKey = entryStatusByKey,
            updateByItemKey = updateByKey,
            activeDownload = download,
            isBusy = busy || download != null,
            highlightedRomUri = highlightUri,
            lastReplaceResult = replaceResult,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, SgwStoreUiState())

    init {
        SgwInstalledIndexStore.getAll(context)
        refreshCatalog(forceRefresh = false)
    }

    suspend fun resolveCoverUrl(entry: SgwStoreItem): String? {
        return resolveCoverCandidates(entry).firstOrNull()
    }

    suspend fun resolveCoverCandidates(entry: SgwStoreItem): List<String> {
        return boxArtRepository.resolveCoverCandidatesForSgw(
            title = entry.title,
            platformId = entry.platform.platformId,
            regions = entry.regions,
            serialId = entry.serialId,
            apiCoverUrl = entry.coverUrl,
        )
    }

    fun selectQuickFilter(newQuickFilter: SgwQuickFilter) {
        quickFilter.value = newQuickFilter
    }

    fun refreshCatalog(forceRefresh: Boolean = true) {
        viewModelScope.launch {
            isLoading.value = true
            errorMessage.value = null
            runCatching {
                SgwApiClient.fetchStoreCatalog(context, forceRefresh = forceRefresh)
            }.onSuccess { list ->
                rawCatalog.value = list
                if (!userSelectedTab && filter.value == SgwCatalogFilter.THREEDS) {
                    val hasThreeDs = list.any { it.platform == SgwPlatform.THREEDS }
                    if (!hasThreeDs) {
                        val fallbackTab = when {
                            list.any { it.platform == SgwPlatform.NEW_THREEDS } -> SgwCatalogFilter.NEW_THREEDS
                            list.any { it.platform == SgwPlatform.TWODS } -> SgwCatalogFilter.TWODS
                            list.any { it.platform == SgwPlatform.NEW_TWODS_XL } -> SgwCatalogFilter.NEW_TWODS_XL
                            list.any { it.platform == SgwPlatform.VIRTUAL_BOY } -> SgwCatalogFilter.VIRTUAL_BOY
                            list.any { it.hasTranslation || it.hasRussian } -> SgwCatalogFilter.TRANSLATIONS
                            else -> SgwCatalogFilter.THREEDS
                        }
                        filter.value = fallbackTab
                    }
                }
                isLoading.value = false
            }.onFailure { err ->
                errorMessage.value = err.message ?: "Network error"
                isLoading.value = false
            }
        }
    }

    fun setSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun setFilter(newFilter: SgwCatalogFilter, fromUser: Boolean = true) {
        if (fromUser) {
            userSelectedTab = true
        }
        filter.value = newFilter
    }

    fun setHighlightedRomUri(uri: String?) {
        highlightedRomUri.value = uri
    }

    fun clearStatusMessage() {
        lastReplaceResult.value = null
    }

    fun downloadEntry(entry: SgwStoreItem) {
        val choice = SgwGameUpdateChecker.buildDownloadChoices(entry).firstOrNull() ?: return
        startInstallOrUpdate(entry, choice, replacingRom = null)
    }

    fun updateRom(updateInfo: SgwGameUpdateInfo) {
        val choice = updateInfo.downloadChoices.firstOrNull()
            ?: SgwGameUpdateChecker.buildDownloadChoices(updateInfo.storeItem).firstOrNull()
            ?: return
        val localRom = latestRomsSnapshot.firstOrNull { it.uri.toString() == updateInfo.romUri }
        startInstallOrUpdate(updateInfo.storeItem, choice, replacingRom = localRom)
    }

    fun startInstallOrUpdate(
        item: SgwStoreItem,
        choice: SgwDownloadSourceChoice,
        replacingRom: Rom?,
    ) {
        if (isBusy.value || operationMutex.isLocked || activeJob?.isActive == true) return
        cancelRequested.set(false)
        activeJob = viewModelScope.launch {
            operationMutex.withLock {
                isBusy.value = true
                try {
                    val stageText = context.getString(
                        if (replacingRom != null) R.string.sgw_updating_migrating_status else R.string.sgw_downloading_status,
                    )
                    activeDownload.value = SgwDownloadProgress(
                        itemKey = item.key,
                        title = item.title,
                        bytesDownloaded = 0L,
                        totalBytes = item.fileSizeBytes,
                        stageLabel = stageText,
                    )
                    var lastProgressMs = 0L
                    val result = SgwRomInstaller.installOrUpdate(
                        context = context,
                        settingsRepository = settingsRepository,
                        romsRepository = romsRepository,
                        item = item,
                        choice = choice,
                        replacingRom = replacingRom,
                        boxArtRepository = boxArtRepository,
                        isCancelled = { cancelRequested.get() },
                        onProgress = { prog ->
                            val now = SystemClock.elapsedRealtime()
                            if ((prog.totalBytes > 0L && prog.bytesDownloaded >= prog.totalBytes) || now - lastProgressMs >= 100L) {
                                lastProgressMs = now
                                activeDownload.value = prog
                            }
                        },
                    )
                    activeDownload.value = null
                    lastReplaceResult.value = result
                    if (result.success) {
                        awaitRefreshedRomList(result.newRomUri)
                    }
                } finally {
                    activeDownload.value = null
                    isBusy.value = false
                }
            }
        }
    }

    private suspend fun awaitRefreshedRomList(expectedUri: Uri?): List<Rom> {
        if (expectedUri != null) {
            val matched = withTimeoutOrNull(4_000L) {
                romsRepository.getRoms().first { list ->
                    list.any { it.uri == expectedUri }
                }
            }
            if (matched != null) return matched
        }
        return romsRepository.getRoms().firstOrNull().orEmpty()
    }

    fun cancelActiveDownload() {
        cancelRequested.set(true)
        activeJob?.cancel()
        activeJob = null
        activeDownload.value = null
        isBusy.value = false
    }

    override fun onCleared() {
        cancelRequested.set(true)
        activeJob?.cancel()
        super.onCleared()
    }
}

private fun SgwStoreItem.matchesQuery(lowerQuery: String): Boolean {
    return title.lowercase().contains(lowerQuery) ||
        rawTitle.lowercase().contains(lowerQuery) ||
        platform.label.lowercase().contains(lowerQuery) ||
        codeName.lowercase().contains(lowerQuery) ||
        serialId.lowercase().contains(lowerQuery) ||
        developer.lowercase().contains(lowerQuery) ||
        publisher.lowercase().contains(lowerQuery) ||
        genres.any { it.lowercase().contains(lowerQuery) } ||
        effectiveTranslator.lowercase().contains(lowerQuery) ||
        regions.any { it.lowercase().contains(lowerQuery) }
}
