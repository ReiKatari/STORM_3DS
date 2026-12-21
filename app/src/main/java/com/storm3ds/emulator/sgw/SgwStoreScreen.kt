package com.storm3ds.emulator.sgw

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import com.storm3ds.emulator.BuildConfig
import com.storm3ds.emulator.R
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import com.storm3ds.emulator.ui.common.StormColorPill
import com.storm3ds.emulator.ui.common.StormDropdownOption
import com.storm3ds.emulator.ui.common.StormPlatformDropdown
import com.storm3ds.emulator.ui.common.StormPillPalette
import com.storm3ds.emulator.ui.common.UnifiedBackButton
import com.storm3ds.emulator.ui.common.WatermelonRowSeparator
import com.storm3ds.emulator.ui.common.bouncingClickable
import com.storm3ds.emulator.ui.common.rememberStormPillPalette
import com.storm3ds.emulator.ui.theme.Manrope
import com.storm3ds.emulator.ui.theme.WatermelonMono
import com.storm3ds.emulator.ui.theme.watermelon
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import java.util.Locale
import com.storm3ds.emulator.ui.common.StormModalDialog

private fun sgwPlatformIconRes(platform: SgwPlatform): Int = when (platform) {
    SgwPlatform.THREEDS -> R.drawable.ic_plat_3ds
    SgwPlatform.TWO_DS -> R.drawable.ic_plat_2ds
    SgwPlatform.NEW_THREEDS -> R.drawable.ic_plat_new_3ds
    SgwPlatform.VIRTUAL_BOY -> R.drawable.ic_plat_virtual_boy
}

private fun sgwPlatformPillColors(platform: SgwPlatform, pills: StormPillPalette): Pair<Color, Color> {
    return when (platform) {
        SgwPlatform.THREEDS,
        SgwPlatform.TWO_DS -> pills.cyanBg to pills.cyanText
        SgwPlatform.NEW_THREEDS -> pills.purpleBg to pills.purpleText
        SgwPlatform.VIRTUAL_BOY -> Color(0xFF7F1D1D) to Color(0xFFFECACA)
    }
}

private enum class SgwSortMode(val labelRes: Int) {
    TITLE_ASC(R.string.sgw_sort_title_asc),
    TITLE_DESC(R.string.sgw_sort_title_desc),
    TRANSLATIONS_FIRST(R.string.sgw_sort_translations_first),
    INSTALLED_FIRST(R.string.sgw_sort_installed_first),
    SIZE_DESC(R.string.sgw_sort_size_desc),
    SIZE_ASC(R.string.sgw_sort_size_asc),
}

private sealed interface SgwSelectedItem {
    val key: String
    val entry: SgwStoreItem
    val updateCandidate: SgwGameUpdateInfo?
    val installStatus: SgwEntryInstallStatus

    data class Catalog(
        override val entry: SgwStoreItem,
        override val installStatus: SgwEntryInstallStatus,
        override val updateCandidate: SgwGameUpdateInfo?,
    ) : SgwSelectedItem {
        override val key: String get() = "cat_${entry.key}"
    }

    data class Update(
        val candidate: SgwGameUpdateInfo,
    ) : SgwSelectedItem {
        override val key: String get() = "upd_${candidate.romUri}"
        override val entry: SgwStoreItem get() = candidate.storeItem
        override val updateCandidate: SgwGameUpdateInfo get() = candidate
        override val installStatus: SgwEntryInstallStatus get() = SgwEntryInstallStatus.UPDATE_AVAILABLE
    }
}

private const val ThreeDsBoxArtAspectRatio = 1.08f

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SgwStoreScreen(
    state: SgwStoreUiState,
    boxArtIndexReady: Boolean = false,
    imageHttpClient: OkHttpClient? = null,
    resolveCoverCandidates: suspend (SgwStoreItem) -> List<String> = { listOfNotNull(it.coverUrl) },
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onFilterChanged: (SgwCatalogFilter) -> Unit,
    onQuickFilterChanged: (SgwQuickFilter) -> Unit = {},
    onDownloadEntry: (SgwStoreItem) -> Unit,
    onUpdateRom: (SgwGameUpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onDismissStatus: () -> Unit,
) {
    val colors = watermelon
    val pills = rememberStormPillPalette()
    val context = LocalContext.current

    val sgwImageLoader = remember(context, imageHttpClient) {
        Coil.imageLoader(context).newBuilder()
            .apply {
                if (imageHttpClient != null) {
                    okHttpClient(imageHttpClient)
                }
            }
            .allowRgb565(true)
            .crossfade(120)
            .build()
    }

    var regionFilter by remember { mutableStateOf(SgwRegionFilter.ALL) }
    var selectedTeamName by remember { mutableStateOf<String?>(null) }
    var sortMode by remember { mutableStateOf(SgwSortMode.TITLE_ASC) }
    var showSortDialog by remember { mutableStateOf(false) }
    var selectedItemKey by remember { mutableStateOf<String?>(null) }

    val hasActiveFilter = state.quickFilter != SgwQuickFilter.ALL ||
        selectedTeamName != null ||
        regionFilter != SgwRegionFilter.ALL ||
        state.searchQuery.isNotBlank()

    val sortedCatalogItems = remember(
        state.items,
        state.entryStatusByKey,
        state.quickFilter,
        selectedTeamName,
        regionFilter,
        sortMode,
    ) {
        val teamFilter = selectedTeamName?.takeIf { state.quickFilter == SgwQuickFilter.OTHER_TEAM }
        val regionFiltered = state.items.filter { item ->
            item.matchesRegionFilter(regionFilter) &&
                (teamFilter == null || item.effectiveTranslator.equals(teamFilter, ignoreCase = true))
        }
        when (sortMode) {
            SgwSortMode.TITLE_ASC -> regionFiltered.sortedBy { it.title.lowercase(Locale.ROOT) }
            SgwSortMode.TITLE_DESC -> regionFiltered.sortedByDescending { it.title.lowercase(Locale.ROOT) }
            SgwSortMode.TRANSLATIONS_FIRST -> regionFiltered.sortedWith(
                compareByDescending<SgwStoreItem> { it.isStormTeam }
                    .thenByDescending { it.hasTranslation || it.hasRussian }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
            SgwSortMode.INSTALLED_FIRST -> regionFiltered.sortedWith(
                compareBy<SgwStoreItem> {
                    when (state.entryStatusByKey[it.key] ?: SgwEntryInstallStatus.NOT_INSTALLED) {
                        SgwEntryInstallStatus.UPDATE_AVAILABLE -> 0
                        SgwEntryInstallStatus.INSTALLED -> 1
                        SgwEntryInstallStatus.NOT_INSTALLED -> 2
                    }
                }.thenBy { it.title.lowercase(Locale.ROOT) },
            )
            SgwSortMode.SIZE_DESC -> regionFiltered.sortedWith(
                compareByDescending<SgwStoreItem> { it.fileSizeBytes }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
            SgwSortMode.SIZE_ASC -> regionFiltered.sortedWith(
                compareBy<SgwStoreItem> { if (it.fileSizeBytes > 0L) it.fileSizeBytes else Long.MAX_VALUE }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
        }
    }

    val sortedUpdateItems = remember(state.updates, state.quickFilter, selectedTeamName, regionFilter, sortMode) {
        val teamFilter = selectedTeamName?.takeIf { state.quickFilter == SgwQuickFilter.OTHER_TEAM }
        val regionFiltered = state.updates.filter { upd ->
            upd.storeItem.matchesRegionFilter(regionFilter) &&
                (teamFilter == null || upd.storeItem.effectiveTranslator.equals(teamFilter, ignoreCase = true))
        }
        when (sortMode) {
            SgwSortMode.TITLE_DESC -> regionFiltered.sortedByDescending { it.storeItem.title.lowercase(Locale.ROOT) }
            SgwSortMode.SIZE_DESC -> regionFiltered.sortedByDescending { it.storeItem.fileSizeBytes }
            SgwSortMode.SIZE_ASC -> regionFiltered.sortedBy {
                if (it.storeItem.fileSizeBytes > 0L) it.storeItem.fileSizeBytes else Long.MAX_VALUE
            }
            SgwSortMode.TRANSLATIONS_FIRST -> regionFiltered.sortedWith(
                compareByDescending<SgwGameUpdateInfo> { it.storeItem.isStormTeam }
                    .thenByDescending { it.storeItem.hasTranslation || it.storeItem.hasRussian }
                    .thenBy { it.storeItem.title.lowercase(Locale.ROOT) },
            )
            else -> regionFiltered.sortedBy { it.storeItem.title.lowercase(Locale.ROOT) }
        }
    }

    val totalCatalogCount = if (state.totalCatalogCount > 0) state.totalCatalogCount else state.threeDsCount + state.virtualBoyCount

    val rawTotalForTab = when (state.filter) {
        SgwCatalogFilter.ALL -> totalCatalogCount
        SgwCatalogFilter.THREEDS,
        SgwCatalogFilter.TWO_DS -> state.threeDsCount
        SgwCatalogFilter.NEW_THREEDS -> state.newThreeDsCount
        SgwCatalogFilter.VIRTUAL_BOY -> state.virtualBoyCount
        SgwCatalogFilter.TRANSLATIONS -> state.translationsCount
        SgwCatalogFilter.UPDATES -> state.updatesCount
    }
    val visibleCount = if (state.filter == SgwCatalogFilter.UPDATES) {
        sortedUpdateItems.size
    } else {
        sortedCatalogItems.size
    }

    val selectedItem: SgwSelectedItem? = remember(
        selectedItemKey,
        state.filter,
        sortedCatalogItems,
        sortedUpdateItems,
        state.entryStatusByKey,
        state.updateByItemKey,
    ) {
        if (selectedItemKey == null) return@remember null
        if (state.filter == SgwCatalogFilter.UPDATES) {
            sortedUpdateItems.firstOrNull { "upd_${it.romUri}" == selectedItemKey }
                ?.let { SgwSelectedItem.Update(it) }
        } else {
            sortedCatalogItems.firstOrNull { "cat_${it.key}" == selectedItemKey }
                ?.let { item ->
                    val status = state.entryStatusByKey[item.key] ?: SgwEntryInstallStatus.NOT_INSTALLED
                    SgwSelectedItem.Catalog(item, status, state.updateByItemKey[item.key])
                }
        }
    }

    LaunchedEffect(sortedCatalogItems, boxArtIndexReady) {
        val semaphore = Semaphore(6)
        coroutineScope {
            for (entry in sortedCatalogItems.take(12)) {
                launch {
                    semaphore.withPermit {
                        val topUrl = resolveCoverCandidates(entry).firstOrNull() ?: return@withPermit
                        sgwImageLoader.enqueue(
                            ImageRequest.Builder(context)
                                .data(topUrl)
                                .size(256, 256)
                                .precision(Precision.INEXACT)
                                .allowRgb565(true)
                                .diskCachePolicy(CachePolicy.ENABLED)
                                .memoryCachePolicy(CachePolicy.ENABLED)
                                .build(),
                        )
                    }
                }
            }
        }
    }

    LaunchedEffect(state.highlightedRomUri, sortedUpdateItems) {
        val targetUri = state.highlightedRomUri ?: return@LaunchedEffect
        val match = sortedUpdateItems.firstOrNull { it.romUri == targetUri }
        if (match != null) {
            selectedItemKey = "upd_${match.romUri}"
        }
    }

    val refreshRotation by if (state.isLoading) {
        val infiniteTransition = rememberInfiniteTransition(label = "sgw_refresh")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "sgw_refresh_deg",
        )
    } else {
        remember { mutableStateOf(0f) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        // 1. Top Header Bar (STORM DS / STORM SWITCH unified header style)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .windowInsetsPadding(
                    WindowInsets.statusBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Top)),
                ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surface2)
                        .border(1.dp, colors.line, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudDownload,
                        contentDescription = null,
                        tint = colors.green,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.sgw_store_title),
                        color = colors.text,
                        fontFamily = Manrope,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val dl = state.activeDownload
                    val subtitleText = when {
                        dl != null -> {
                            val pct = dl.percent
                            if (pct >= 0) {
                                "${dl.stageLabel}: $pct% (${dl.title})"
                            } else {
                                "${dl.stageLabel}: ${dl.title}"
                            }
                        }
                        totalCatalogCount > 0 -> {
                            val parts = buildList {
                                if (state.threeDsCount > 0) add("Nintendo 3DS: ${state.threeDsCount}")
                                if (state.newThreeDsCount > 0) add("New Nintendo 3DS: ${state.newThreeDsCount}")
                                if (state.virtualBoyCount > 0) add("Nintendo Virtual Boy: ${state.virtualBoyCount}")
                            }.joinToString(", ")
                            if (parts.isNotEmpty()) {
                                stringResource(R.string.sgw_catalog_total_summary, totalCatalogCount, parts)
                            } else {
                                stringResource(R.string.sgw_store_subtitle)
                            }
                        }
                        else -> stringResource(R.string.sgw_store_subtitle)
                    }
                    Text(
                        text = subtitleText,
                        color = if (dl != null) colors.green else colors.text2,
                        fontFamily = Manrope,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surface2)
                        .border(1.dp, colors.line, RoundedCornerShape(10.dp))
                        .bouncingClickable(enabled = !state.isLoading, onClick = onRefresh),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.retry),
                        tint = if (state.isLoading) colors.green else colors.text,
                        modifier = Modifier
                            .size(18.dp)
                            .graphicsLayer { rotationZ = refreshRotation },
                    )
                }
            }
            WatermelonRowSeparator()
        }

        // 2. Main Interactive Area
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            // Search Box
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Search,
                    contentDescription = null,
                    tint = colors.green,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (state.searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.sgw_search_hint),
                            color = colors.text3,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChanged,
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 13.sp),
                        cursorBrush = SolidColor(colors.green),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.searchQuery.isNotEmpty()) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        tint = colors.text3,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onSearchQueryChanged("") },
                    )
                }
            }

            // Platform & Section Dropdown with bespoke Nano Banana 3 platform icon on the LEFT
            val tabs = listOf(
                StormDropdownOption(SgwCatalogFilter.ALL, "${stringResource(R.string.sgw_filter_all)} ($totalCatalogCount)", R.drawable.ic_plat_all),
                StormDropdownOption(SgwCatalogFilter.THREEDS, "Nintendo 3DS (${state.threeDsCount})", R.drawable.ic_plat_3ds),
                StormDropdownOption(SgwCatalogFilter.TWO_DS, "Nintendo 2DS (${state.threeDsCount})", R.drawable.ic_plat_2ds),
                StormDropdownOption(SgwCatalogFilter.NEW_THREEDS, "New Nintendo 3DS (${state.newThreeDsCount})", R.drawable.ic_plat_new_3ds),
                StormDropdownOption(SgwCatalogFilter.VIRTUAL_BOY, "Nintendo Virtual Boy (${state.virtualBoyCount})", R.drawable.ic_plat_virtual_boy),
                StormDropdownOption(SgwCatalogFilter.TRANSLATIONS, stringResource(R.string.sgw_tab_translations_count, state.translationsCount), R.drawable.ic_cat_translations),
                StormDropdownOption(SgwCatalogFilter.UPDATES, stringResource(R.string.sgw_tab_updates, state.updatesCount), R.drawable.ic_cat_saves),
            )
            StormPlatformDropdown(
                selected = state.filter,
                options = tabs,
                onSelected = { tab ->
                    selectedItemKey = null
                    onFilterChanged(tab)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp),
            )

            // Unified SGW Source/Team Dropdown + Region Dropdown with bespoke Nano Banana 3 icons on the LEFT
            val otherTeams = remember(state.items, state.updates) {
                (state.items.map { it.effectiveTranslator } + state.updates.map { it.storeItem.effectiveTranslator })
                    .map { it.trim() }
                    .filter { it.isNotBlank() && !it.contains("STORM", ignoreCase = true) }
                    .distinctBy { it.lowercase(Locale.ROOT) }
                    .sortedBy { it.lowercase(Locale.ROOT) }
            }
            val activeSourceOption: SgwSourceFilterOption =
                if (state.quickFilter == SgwQuickFilter.OTHER_TEAM && !selectedTeamName.isNullOrBlank()) {
                    SgwSourceFilterOption.Team(selectedTeamName!!)
                } else {
                    SgwSourceFilterOption.Quick(state.quickFilter)
                }
            val sourceOptions = buildList<StormDropdownOption<SgwSourceFilterOption>> {
                add(
                    StormDropdownOption(
                        value = SgwSourceFilterOption.Quick(SgwQuickFilter.ALL),
                        label = stringResource(R.string.sgw_filter_all),
                        iconRes = SgwFilterIcons.sourceIconRes(SgwQuickFilter.ALL),
                    ),
                )
                add(
                    StormDropdownOption(
                        value = SgwSourceFilterOption.Quick(SgwQuickFilter.STORM_TEAM),
                        label = stringResource(R.string.sgw_filter_storm_team),
                        iconRes = SgwFilterIcons.sourceIconRes(SgwQuickFilter.STORM_TEAM),
                    ),
                )
                add(
                    StormDropdownOption(
                        value = SgwSourceFilterOption.Quick(SgwQuickFilter.TRANSLATIONS),
                        label = stringResource(R.string.sgw_filter_translations),
                        iconRes = SgwFilterIcons.sourceIconRes(SgwQuickFilter.TRANSLATIONS),
                    ),
                )
                add(
                    StormDropdownOption(
                        value = SgwSourceFilterOption.Quick(SgwQuickFilter.INSTALLED),
                        label = stringResource(R.string.sgw_filter_installed),
                        iconRes = SgwFilterIcons.sourceIconRes(SgwQuickFilter.INSTALLED),
                    ),
                )
                add(
                    StormDropdownOption(
                        value = SgwSourceFilterOption.Quick(SgwQuickFilter.OTHER_TEAM),
                        label = stringResource(R.string.sgw_filter_other_teams),
                        iconRes = SgwFilterIcons.sourceIconRes(SgwQuickFilter.OTHER_TEAM),
                    ),
                )
                otherTeams.forEach { team ->
                    add(
                        StormDropdownOption(
                            value = SgwSourceFilterOption.Team(team),
                            label = team,
                            iconRes = SgwFilterIcons.sourceIconRes(SgwQuickFilter.OTHER_TEAM, team),
                        ),
                    )
                }
            }
            val allRegionsLabel = stringResource(R.string.sgw_filter_all_regions)
            val regionOptions = remember(allRegionsLabel) {
                SgwRegionFilter.entries.map { reg ->
                    val label = when (reg) {
                        SgwRegionFilter.ALL -> allRegionsLabel
                        else -> reg.tag ?: reg.name
                    }
                    StormDropdownOption(
                        value = reg,
                        label = label,
                        iconRes = SgwFilterIcons.regionIconRes(reg),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StormPlatformDropdown(
                    selected = activeSourceOption,
                    options = sourceOptions,
                    onSelected = { option ->
                        selectedItemKey = null
                        when (option) {
                            is SgwSourceFilterOption.Quick -> {
                                selectedTeamName = null
                                onQuickFilterChanged(option.filter)
                            }
                            is SgwSourceFilterOption.Team -> {
                                selectedTeamName = option.teamName
                                onQuickFilterChanged(SgwQuickFilter.OTHER_TEAM)
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                StormPlatformDropdown(
                    selected = regionFilter,
                    options = regionOptions,
                    onSelected = { reg ->
                        selectedItemKey = null
                        regionFilter = reg
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            // Persistent Active Download Bar when details panel isn't already showing this item
            val dl = state.activeDownload
            if (dl != null && selectedItem?.entry?.key != dl.itemKey) {
                SgwGlobalDownloadBar(
                    downloadProgress = dl,
                    onCancelDownload = onCancelDownload,
                )
            }

            // Operation Result Feedback Banner
            val replaceResult = state.lastReplaceResult
            if (replaceResult != null) {
                val bgColor = if (replaceResult.success) colors.greenDim else colors.surface2
                val borderColor = if (replaceResult.success) colors.green else colors.red
                val msg = if (replaceResult.success) {
                    stringResource(
                        R.string.sgw_operation_success,
                        replaceResult.newFileName ?: "",
                        replaceResult.migratedSavesCount,
                        replaceResult.migratedStatesCount,
                    )
                } else {
                    val detail = replaceResult.httpStatusCode?.let { code ->
                        if (code == 404) stringResource(R.string.sgw_err_file_missing_on_server) else "HTTP $code"
                    } ?: (replaceResult.errorMessage ?: "Error")
                    stringResource(R.string.sgw_operation_failed, detail)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bgColor)
                        .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(msg, color = colors.text, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        tint = colors.text2,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onDismissStatus() },
                    )
                }
            }

            // Responsive Split Container (Portrait: collapsible details card above list; Landscape: 2-pane split)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                val isSplitLandscape = maxWidth >= 680.dp

                val listPane: @Composable (Modifier) -> Unit = { listMod ->
                    SgwListPane(
                        modifier = listMod,
                        selectedTab = state.filter,
                        isLoading = state.isLoading,
                        totalCatalogCount = totalCatalogCount,
                        updatesCount = state.updatesCount,
                        errorMessage = state.errorMessage,
                        searchQuery = state.searchQuery,
                        hasActiveFilter = hasActiveFilter,
                        catalogItems = sortedCatalogItems,
                        updateItems = sortedUpdateItems,
                        entryStatusByKey = state.entryStatusByKey,
                        updateByItemKey = state.updateByItemKey,
                        selectedKey = selectedItem?.key,
                        downloadProgress = state.activeDownload,
                        isBusy = state.isBusy,
                        highlightedRomUri = state.highlightedRomUri,
                        pills = pills,
                        imageLoader = sgwImageLoader,
                        boxArtIndexReady = boxArtIndexReady,
                        resolveCoverCandidates = resolveCoverCandidates,
                        onSelectItem = { key ->
                            selectedItemKey = if (selectedItemKey == key && !isSplitLandscape) null else key
                        },
                        onDownloadEntry = onDownloadEntry,
                        onUpdateRom = onUpdateRom,
                        onRefresh = onRefresh,
                        onResetFilters = {
                            selectedTeamName = null
                            onQuickFilterChanged(SgwQuickFilter.ALL)
                            regionFilter = SgwRegionFilter.ALL
                            onSearchQueryChanged("")
                        },
                    )
                }

                if (isSplitLandscape) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        listPane(Modifier.weight(0.56f).fillMaxHeight())
                        Box(modifier = Modifier.weight(0.44f).fillMaxHeight()) {
                            if (selectedItem != null) {
                                SgwSelectedDetailsCard(
                                    item = selectedItem,
                                    isBusy = state.isBusy,
                                    downloadProgress = state.activeDownload,
                                    pills = pills,
                                    imageLoader = sgwImageLoader,
                                    boxArtIndexReady = boxArtIndexReady,
                                    resolveCoverCandidates = resolveCoverCandidates,
                                    showCloseButton = false,
                                    onClose = { selectedItemKey = null },
                                    onDownloadEntry = onDownloadEntry,
                                    onUpdateRom = onUpdateRom,
                                    onCancelDownload = onCancelDownload,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                SgwDetailsPlaceholderCard(modifier = Modifier.fillMaxSize())
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        AnimatedVisibility(visible = selectedItem != null) {
                            selectedItem?.let { item ->
                                SgwSelectedDetailsCard(
                                    item = item,
                                    isBusy = state.isBusy,
                                    downloadProgress = state.activeDownload,
                                    pills = pills,
                                    imageLoader = sgwImageLoader,
                                    boxArtIndexReady = boxArtIndexReady,
                                    resolveCoverCandidates = resolveCoverCandidates,
                                    showCloseButton = true,
                                    onClose = { selectedItemKey = null },
                                    onDownloadEntry = onDownloadEntry,
                                    onUpdateRom = onUpdateRom,
                                    onCancelDownload = onCancelDownload,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 4.dp)
                                        .heightIn(max = 290.dp),
                                )
                            }
                        }
                        listPane(Modifier.weight(1f).fillMaxWidth())
                    }
                }
            }
        }

        // 3. Bottom Sort & Count Bar + UnifiedBackButton Bar (100% STORM DS parity)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WatermelonRowSeparator()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surface2)
                        .border(1.dp, colors.line, RoundedCornerShape(8.dp))
                        .clickable { showSortDialog = true }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.FilterList,
                        contentDescription = null,
                        tint = colors.green,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = stringResource(sortMode.labelRes),
                        color = colors.green,
                        fontFamily = Manrope,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }

                if (hasActiveFilter) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.surface2)
                            .border(1.dp, colors.line, RoundedCornerShape(8.dp))
                            .clickable {
                                selectedTeamName = null
                                onQuickFilterChanged(SgwQuickFilter.ALL)
                                regionFilter = SgwRegionFilter.ALL
                                onSearchQueryChanged("")
                            }
                            .padding(horizontal = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.sgw_filter_reset),
                            color = colors.text2,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                Text(
                    text = stringResource(R.string.sgw_shown_count_fmt, visibleCount, rawTotalForTab),
                    color = colors.text2,
                    fontFamily = WatermelonMono,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            WatermelonRowSeparator()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bg)
                    .padding(top = 10.dp, bottom = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                UnifiedBackButton(onClick = onBack)
            }
        }
    }

    if (showSortDialog) {
        StormModalDialog(
            onDismissRequest = { showSortDialog = false },
            backgroundColor = colors.surface,
            contentColor = colors.text,
            title = {
                Text(
                    text = stringResource(R.string.sgw_sort_dialog_title),
                    color = colors.text,
                    fontFamily = Manrope,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SgwSortMode.entries.forEach { mode ->
                        val selected = mode == sortMode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (selected) colors.greenDim else Color.Transparent)
                                .clickable {
                                    sortMode = mode
                                    showSortDialog = false
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(mode.labelRes),
                                color = if (selected) colors.green else colors.text,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.5.sp,
                                modifier = Modifier.weight(1f),
                            )
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = colors.green,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Box(
                    modifier = Modifier
                        .padding(end = 8.dp, bottom = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surface2)
                        .clickable { showSortDialog = false }
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = colors.text,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp,
                    )
                }
            },
        )
    }
}

@Composable
private fun SgwListPane(
    modifier: Modifier,
    selectedTab: SgwCatalogFilter,
    isLoading: Boolean,
    totalCatalogCount: Int,
    updatesCount: Int,
    errorMessage: String?,
    searchQuery: String,
    hasActiveFilter: Boolean,
    catalogItems: List<SgwStoreItem>,
    updateItems: List<SgwGameUpdateInfo>,
    entryStatusByKey: Map<String, SgwEntryInstallStatus>,
    updateByItemKey: Map<String, SgwGameUpdateInfo>,
    selectedKey: String?,
    downloadProgress: SgwDownloadProgress?,
    isBusy: Boolean,
    highlightedRomUri: String?,
    pills: StormPillPalette,
    imageLoader: ImageLoader,
    boxArtIndexReady: Boolean,
    resolveCoverCandidates: suspend (SgwStoreItem) -> List<String>,
    onSelectItem: (String) -> Unit,
    onDownloadEntry: (SgwStoreItem) -> Unit,
    onUpdateRom: (SgwGameUpdateInfo) -> Unit,
    onRefresh: () -> Unit,
    onResetFilters: () -> Unit,
) {
    val colors = watermelon
    Box(modifier = modifier) {
        when {
            isLoading && totalCatalogCount == 0 -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.green)
                }
            }
            selectedTab == SgwCatalogFilter.UPDATES -> {
                if (updateItems.isEmpty()) {
                    val hasCatalogError = updatesCount == 0 && errorMessage != null
                    val message = when {
                        hasActiveFilter -> stringResource(R.string.no_roms_found)
                        hasCatalogError -> errorMessage.orEmpty()
                        else -> stringResource(R.string.sgw_no_updates_found)
                    }
                    SgwEmptyState(
                        message = message,
                        actionLabel = if (hasActiveFilter) stringResource(R.string.sgw_filter_reset) else stringResource(R.string.retry),
                        showAction = hasActiveFilter || (searchQuery.isBlank() && hasCatalogError),
                        isLoading = isLoading,
                        onAction = if (hasActiveFilter) onResetFilters else onRefresh,
                    )
                } else {
                    val listState = rememberLazyListState()
                    LaunchedEffect(highlightedRomUri, updateItems) {
                        val targetUri = highlightedRomUri ?: return@LaunchedEffect
                        val idx = updateItems.indexOfFirst { it.romUri == targetUri }
                        if (idx >= 0) {
                            listState.animateScrollToItem(idx)
                        }
                    }
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(updateItems, key = { it.romUri }) { candidate ->
                            val itemKey = "upd_${candidate.romUri}"
                            val isSelected = selectedKey == itemKey
                            val highlighted = highlightedRomUri != null && candidate.romUri == highlightedRomUri
                            val downloadingThis = downloadProgress != null && downloadProgress.itemKey == candidate.storeItem.key
                            SgwGameCard(
                                entry = candidate.storeItem,
                                installStatus = SgwEntryInstallStatus.UPDATE_AVAILABLE,
                                updateCandidate = candidate,
                                isSelected = isSelected,
                                highlighted = highlighted,
                                downloadingThis = downloadingThis,
                                busy = isBusy,
                                pills = pills,
                                imageLoader = imageLoader,
                                boxArtIndexReady = boxArtIndexReady,
                                resolveCoverCandidates = resolveCoverCandidates,
                                onSelect = { onSelectItem(itemKey) },
                                onActionClick = { onUpdateRom(candidate) },
                            )
                        }
                    }
                }
            }
            else -> {
                if (catalogItems.isEmpty()) {
                    val hasCatalogError = totalCatalogCount == 0 && errorMessage != null
                    val message = when {
                        hasActiveFilter -> stringResource(R.string.no_roms_found)
                        hasCatalogError -> errorMessage.orEmpty()
                        else -> stringResource(R.string.sgw_empty_catalog)
                    }
                    SgwEmptyState(
                        message = message,
                        actionLabel = if (hasActiveFilter) stringResource(R.string.sgw_filter_reset) else stringResource(R.string.retry),
                        showAction = hasActiveFilter || (searchQuery.isBlank() && (totalCatalogCount == 0 || hasCatalogError)),
                        isLoading = isLoading,
                        onAction = if (hasActiveFilter) onResetFilters else onRefresh,
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(catalogItems, key = { it.key }) { entry ->
                            val status = entryStatusByKey[entry.key] ?: SgwEntryInstallStatus.NOT_INSTALLED
                            val updateCandidate = updateByItemKey[entry.key]
                            val itemKey = "cat_${entry.key}"
                            val isSelected = selectedKey == itemKey
                            val downloadingThis = downloadProgress != null && downloadProgress.itemKey == entry.key
                            SgwGameCard(
                                entry = entry,
                                installStatus = status,
                                updateCandidate = updateCandidate,
                                isSelected = isSelected,
                                highlighted = false,
                                downloadingThis = downloadingThis,
                                busy = isBusy,
                                pills = pills,
                                imageLoader = imageLoader,
                                boxArtIndexReady = boxArtIndexReady,
                                resolveCoverCandidates = resolveCoverCandidates,
                                onSelect = { onSelectItem(itemKey) },
                                onActionClick = {
                                    when (status) {
                                        SgwEntryInstallStatus.UPDATE_AVAILABLE -> updateCandidate?.let(onUpdateRom)
                                        SgwEntryInstallStatus.NOT_INSTALLED -> onDownloadEntry(entry)
                                        SgwEntryInstallStatus.INSTALLED -> onSelectItem(itemKey)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SgwGameCard(
    entry: SgwStoreItem,
    installStatus: SgwEntryInstallStatus,
    updateCandidate: SgwGameUpdateInfo?,
    isSelected: Boolean,
    highlighted: Boolean,
    downloadingThis: Boolean,
    busy: Boolean,
    pills: StormPillPalette,
    imageLoader: ImageLoader,
    boxArtIndexReady: Boolean,
    resolveCoverCandidates: suspend (SgwStoreItem) -> List<String>,
    onSelect: () -> Unit,
    onActionClick: () -> Unit,
) {
    val colors = watermelon
    val context = LocalContext.current

    val cleanVersion = (entry.gameVersion ?: entry.version)
        .let(SgwApiClient::stripVersionPrefix)
        .ifBlank { "1.0" }
    val rawTransVer = entry.effectiveTranslationVersion.let(SgwApiClient::stripVersionPrefix)
    val isTranslatedEntry = entry.hasTranslation || entry.hasRussian || entry.isStormTeam
    val cleanTransVer = if (rawTransVer.isNotBlank()) rawTransVer else if (isTranslatedEntry) "1.0" else ""
    val localVerClean = updateCandidate?.currentVersion?.let(SgwApiClient::stripVersionPrefix)?.ifBlank { null }
    val remoteVerClean = entry.effectiveVersion.ifBlank { "1.0" }

    val borderWidth = if (isSelected || highlighted) 1.7.dp else 1.dp
    val borderColor = when {
        isSelected || highlighted -> colors.green
        installStatus == SgwEntryInstallStatus.UPDATE_AVAILABLE -> colors.green.copy(alpha = 0.65f)
        else -> colors.line
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlighted) colors.greenDim else colors.surface)
            .border(borderWidth, borderColor, RoundedCornerShape(10.dp))
            .clickable { onSelect() }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Left: Box Art
        Box(
            modifier = Modifier
                .width(68.dp)
                .aspectRatio(ThreeDsBoxArtAspectRatio),
        ) {
            SgwEntryCoverBox(
                entry = entry,
                imageLoader = imageLoader,
                boxArtIndexReady = boxArtIndexReady,
                resolveCoverCandidates = resolveCoverCandidates,
                isUpdate = installStatus == SgwEntryInstallStatus.UPDATE_AVAILABLE,
                modifier = Modifier.fillMaxSize(),
            )
        }

        Spacer(Modifier.width(11.dp))

        // Middle: Title + Semantic Color Pills + Monospace Title ID
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = entry.title,
                color = colors.text,
                fontFamily = Manrope,
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp,
                lineHeight = 16.5.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            // Row 1: Platform, Version, Translation Version / CodeName, Size
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val (platBg, platTextColor) = sgwPlatformPillColors(entry.platform, pills)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(platBg)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Image(
                        painter = painterResource(sgwPlatformIconRes(entry.platform)),
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = entry.platform.label,
                        color = platTextColor,
                        fontFamily = Manrope,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                val versionBadgeText = if (updateCandidate != null && !localVerClean.isNullOrBlank()) {
                    "$localVerClean -> $remoteVerClean"
                } else {
                    cleanVersion
                }
                StormColorPill(
                    text = versionBadgeText,
                    bg = pills.cyanBg,
                    textColor = pills.cyanText,
                    fontSize = 9.5.sp,
                    mono = true,
                )
                if (cleanTransVer.isNotBlank()) {
                    StormColorPill(
                        text = stringResource(R.string.sgw_translation_ver_short, cleanTransVer),
                        bg = pills.purpleBg,
                        textColor = pills.purpleText,
                        fontSize = 9.5.sp,
                    )
                } else if (entry.codeName.isNotBlank()) {
                    StormColorPill(
                        text = entry.codeName,
                        bg = pills.purpleBg,
                        textColor = pills.purpleText,
                        fontSize = 9.5.sp,
                        mono = true,
                    )
                }
                val sizeLabel = if (entry.fileSizeBytes > 0L) {
                    Formatter.formatShortFileSize(context, entry.fileSizeBytes)
                } else {
                    entry.sizeLabel.trim()
                }
                if (sizeLabel.isNotBlank()) {
                    StormColorPill(
                        text = sizeLabel,
                        bg = pills.amberBg,
                        textColor = pills.amberText,
                        fontSize = 9.5.sp,
                    )
                }
            }

            // Row 2: Region, Translator / STORM TEAM, Translation Type & Progress
            val rawType = entry.translationType.ifBlank { entry.latestTranslation?.translationType.orEmpty() }
            val progressPct = entry.translationProgress ?: entry.latestTranslation?.progressPercent
            val trTeam = entry.effectiveTranslator.ifBlank { if (entry.isStormTeam) "STORM TEAM" else "" }
            val hasRow2 = entry.regions.isNotEmpty() ||
                trTeam.isNotBlank() ||
                rawType.isNotBlank() ||
                progressPct != null ||
                entry.hasRussian

            if (hasRow2) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val normalizedRegions = entry.regions.mapNotNull { SgwApiClient.normalizeRegionCode(it) }.distinct()
                    if (normalizedRegions.isNotEmpty()) {
                        StormColorPill(
                            text = normalizedRegions.joinToString(", "),
                            bg = pills.blueBg,
                            textColor = pills.blueText,
                            fontSize = 9.5.sp,
                        )
                    }
                    if (trTeam.isNotBlank()) {
                        StormColorPill(
                            text = trTeam,
                            bg = pills.emeraldBg,
                            textColor = if (entry.isStormTeam) pills.stormTeamText else pills.emeraldText,
                            fontSize = 9.5.sp,
                        )
                    } else if (entry.hasRussian) {
                        StormColorPill(
                            text = stringResource(R.string.sgw_badge_rus),
                            bg = pills.emeraldBg,
                            textColor = pills.emeraldText,
                            fontSize = 9.5.sp,
                        )
                    }
                    if (entry.hasRetroAchievements) {
                        StormColorPill(
                            text = "RA",
                            bg = pills.amberBg,
                            textColor = pills.amberText,
                            fontSize = 9.5.sp,
                        )
                    }
                    val typePart = rawType.takeIf { it.isNotBlank() }?.let { formatTranslationType(it) }
                    val progPart = progressPct?.let { "$it%" }
                    val typeProgText = listOfNotNull(typePart, progPart).joinToString(" ")
                    if (typeProgText.isNotBlank()) {
                        StormColorPill(
                            text = typeProgText,
                            bg = pills.purpleBg,
                            textColor = pills.purpleText,
                            fontSize = 9.5.sp,
                        )
                    }
                }
            }

            if (updateCandidate != null) {
                val reasonText = when (updateCandidate.reason) {
                    SgwUpdateReason.RUSSIAN_TRANSLATION_AVAILABLE -> stringResource(R.string.sgw_reason_rus_available)
                    SgwUpdateReason.TRANSLATION_UPDATE -> stringResource(R.string.sgw_reason_trans_update)
                    else -> stringResource(R.string.sgw_reason_new_version)
                }
                Text(
                    text = reasonText,
                    color = pills.emeraldText,
                    fontFamily = Manrope,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val serialLine = listOfNotNull(
                entry.serialId.takeIf { it.isNotBlank() },
                entry.codeName.takeIf { it.isNotBlank() && it != entry.serialId },
            ).distinct().joinToString(" · ")
            if (serialLine.isNotBlank()) {
                Text(
                    text = serialLine,
                    color = colors.text3,
                    fontFamily = WatermelonMono,
                    fontSize = 9.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        // Right: Compact Status / Action Button (100% STORM DS parity)
        when {
            downloadingThis -> {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 82.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(pills.amberBg)
                        .border(1.dp, pills.amberText.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.sgw_downloading_short),
                        color = pills.amberText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
            installStatus == SgwEntryInstallStatus.UPDATE_AVAILABLE -> {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 82.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (busy) colors.surface3 else colors.green)
                        .bouncingClickable(enabled = !busy, onClick = onActionClick)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.sgw_update_replace_action),
                        color = MaterialTheme.colors.onPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
            installStatus == SgwEntryInstallStatus.INSTALLED -> {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 82.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(pills.emeraldBg)
                        .border(1.dp, pills.emeraldText.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.sgw_status_installed),
                        color = pills.emeraldText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                    )
                }
            }
            else -> {
                val downloadEnabled = !busy && entry.canDownload
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 82.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (downloadEnabled) colors.red else colors.surface3)
                        .bouncingClickable(enabled = downloadEnabled, onClick = onActionClick)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.sgw_download_action),
                        color = if (downloadEnabled) Color.White else colors.text3,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SgwSelectedDetailsCard(
    item: SgwSelectedItem,
    isBusy: Boolean,
    downloadProgress: SgwDownloadProgress?,
    pills: StormPillPalette,
    imageLoader: ImageLoader,
    boxArtIndexReady: Boolean,
    resolveCoverCandidates: suspend (SgwStoreItem) -> List<String>,
    showCloseButton: Boolean,
    onClose: () -> Unit,
    onDownloadEntry: (SgwStoreItem) -> Unit,
    onUpdateRom: (SgwGameUpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = watermelon
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val entry = item.entry
    val scrollState = rememberScrollState()

    var copiedId by remember(entry.gameId, entry.serialId) { mutableStateOf(false) }
    LaunchedEffect(copiedId) {
        if (copiedId) {
            delay(1600L)
            copiedId = false
        }
    }

    val cleanVersion = (entry.gameVersion ?: entry.version)
        .let(SgwApiClient::stripVersionPrefix)
        .ifBlank { "1.0" }
    val rawTransVer = entry.effectiveTranslationVersion.let(SgwApiClient::stripVersionPrefix)
    val isTranslatedEntry = entry.hasTranslation || entry.hasRussian || entry.isStormTeam
    val cleanTransVer = if (rawTransVer.isNotBlank()) rawTransVer else if (isTranslatedEntry) "1.0" else ""
    val copyTarget = entry.serialId.takeIf { it.isNotBlank() }
        ?: entry.codeName.takeIf { it.isNotBlank() }

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface)
            .border(1.5.dp, colors.green, RoundedCornerShape(12.dp))
            .verticalScroll(scrollState)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header Row: Cover + Title + Pills
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .width(72.dp)
                    .aspectRatio(ThreeDsBoxArtAspectRatio),
            ) {
                SgwEntryCoverBox(
                    entry = entry,
                    imageLoader = imageLoader,
                    boxArtIndexReady = boxArtIndexReady,
                    resolveCoverCandidates = resolveCoverCandidates,
                    isUpdate = item.installStatus == SgwEntryInstallStatus.UPDATE_AVAILABLE,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Spacer(Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Text(
                        text = entry.title,
                        color = colors.text,
                        fontFamily = Manrope,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp,
                        lineHeight = 18.sp,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (showCloseButton) {
                        Spacer(Modifier.width(6.dp))
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = null,
                            tint = colors.text3,
                            modifier = Modifier
                                .size(20.dp)
                                .clickable { onClose() },
                        )
                    }
                }

                // Badges Row 1
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StormColorPill(
                        text = "${stringResource(R.string.sgw_meta_version)}: $cleanVersion",
                        bg = pills.cyanBg,
                        textColor = pills.cyanText,
                        fontSize = 10.sp,
                    )
                    if (entry.codeName.isNotBlank()) {
                        StormColorPill(
                            text = entry.codeName,
                            bg = pills.purpleBg,
                            textColor = pills.purpleText,
                            fontSize = 10.sp,
                            mono = true,
                        )
                    }
                    val sizeDisplay = if (entry.fileSizeBytes > 0L) {
                        Formatter.formatShortFileSize(context, entry.fileSizeBytes)
                    } else {
                        entry.sizeLabel.trim()
                    }
                    if (sizeDisplay.isNotBlank()) {
                        StormColorPill(
                            text = sizeDisplay,
                            bg = pills.amberBg,
                            textColor = pills.amberText,
                            fontSize = 10.sp,
                        )
                    }
                }

                // Badges Row 2
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val normalizedRegions = entry.regions.mapNotNull { SgwApiClient.normalizeRegionCode(it) }.distinct()
                    if (normalizedRegions.isNotEmpty()) {
                        StormColorPill(
                            text = normalizedRegions.joinToString(", "),
                            bg = pills.blueBg,
                            textColor = pills.blueText,
                            fontSize = 10.sp,
                        )
                    }
                    val trTeam = entry.effectiveTranslator
                    if (trTeam.isNotBlank()) {
                        val trProgressPct = entry.translationProgress ?: entry.latestTranslation?.progressPercent
                        val trSuffix = trProgressPct?.let { " $it%" }.orEmpty()
                        StormColorPill(
                            text = "$trTeam$trSuffix",
                            bg = pills.emeraldBg,
                            textColor = if (entry.isStormTeam) pills.stormTeamText else pills.emeraldText,
                            fontSize = 10.sp,
                        )
                    }
                    if (entry.hasRetroAchievements) {
                        StormColorPill(
                            text = "RA",
                            bg = pills.amberBg,
                            textColor = pills.amberText,
                            fontSize = 10.sp,
                        )
                    }
                    val rawType = entry.translationType.ifBlank { entry.latestTranslation?.translationType.orEmpty() }
                    if (cleanTransVer.isNotBlank() || rawType.isNotBlank()) {
                        val typeStr = rawType.takeIf { it.isNotBlank() }?.let { formatTranslationType(it) }
                        val label = listOfNotNull(
                            cleanTransVer.takeIf { it.isNotBlank() }?.let { stringResource(R.string.sgw_translation_ver_short, it) },
                            typeStr,
                        ).joinToString(" ")
                        if (label.isNotBlank()) {
                            StormColorPill(
                                text = label,
                                bg = pills.purpleBg,
                                textColor = pills.purpleText,
                                fontSize = 10.sp,
                            )
                        }
                    }
                }

                // Platform + Copyable Title ID
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val (detailPlatBg, detailPlatText) = sgwPlatformPillColors(entry.platform, pills)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(detailPlatBg)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    ) {
                        Image(
                            painter = painterResource(sgwPlatformIconRes(entry.platform)),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = entry.platform.label,
                            color = detailPlatText,
                            fontFamily = Manrope,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    if (copyTarget != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(5.dp))
                                .background(colors.surface2)
                                .border(0.8.dp, colors.line, RoundedCornerShape(5.dp))
                                .clickable {
                                    clipboard.setText(AnnotatedString(copyTarget))
                                    copiedId = true
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = "ID: $copyTarget",
                                color = pills.blueText,
                                fontFamily = WatermelonMono,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            Icon(
                                imageVector = if (copiedId) Icons.Filled.Check else Icons.Filled.ContentCopy,
                                contentDescription = stringResource(R.string.sgw_copy_id),
                                tint = if (copiedId) pills.emeraldText else colors.text3,
                                modifier = Modifier.size(11.dp),
                            )
                            Text(
                                text = stringResource(if (copiedId) R.string.sgw_copied else R.string.sgw_copy_id),
                                color = if (copiedId) pills.emeraldText else colors.text2,
                                fontSize = 9.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        // Update Diff / Save Migration Hint
        item.updateCandidate?.let { upd ->
            val localVer = upd.currentVersion?.let(SgwApiClient::stripVersionPrefix)?.ifBlank { null } ?: "1.0"
            val remoteVer = entry.effectiveVersion.ifBlank { "1.0" }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(pills.emeraldBg)
                    .border(0.8.dp, pills.emeraldText.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "$localVer -> $remoteVer",
                    color = pills.emeraldText,
                    fontFamily = WatermelonMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                )
                Text(
                    text = stringResource(R.string.sgw_save_preserve_hint),
                    color = colors.text2,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                )
            }
        }

        // Description & Release Notes (direct display matching STORM DS)
        val combinedDetails = entry.translationNotes.trim().ifBlank { entry.description.trim() }
        if (combinedDetails.isNotBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surface2)
                    .border(1.dp, colors.line, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = stringResource(R.string.sgw_details_description_title),
                    color = colors.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.5.sp,
                )
                Text(
                    text = combinedDetails,
                    color = colors.text2,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                )
            }
        }

        // Action Button or Live Progress Bar for Selected Entry
        val isDownloadingThis = downloadProgress != null && downloadProgress.itemKey == entry.key
        if (isDownloadingThis && downloadProgress != null) {
            SgwInlineDownloadProgress(
                downloadProgress = downloadProgress,
                onCancelDownload = onCancelDownload,
            )
        } else {
            when (item.installStatus) {
                SgwEntryInstallStatus.UPDATE_AVAILABLE -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isBusy) colors.surface3 else colors.green)
                            .bouncingClickable(enabled = !isBusy) {
                                item.updateCandidate?.let(onUpdateRom)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.sgw_update_replace_action),
                            color = MaterialTheme.colors.onPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }
                SgwEntryInstallStatus.INSTALLED -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(pills.emeraldBg)
                            .border(1.dp, pills.emeraldText.copy(alpha = 0.65f), RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.sgw_status_installed),
                            color = pills.emeraldText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }
                SgwEntryInstallStatus.NOT_INSTALLED -> {
                    val downloadEnabled = !isBusy && entry.canDownload
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (downloadEnabled) colors.red else colors.surface3)
                            .bouncingClickable(enabled = downloadEnabled) {
                                onDownloadEntry(entry)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(R.string.sgw_download_action),
                            color = if (downloadEnabled) Color.White else colors.text3,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SgwDetailsPlaceholderCard(modifier: Modifier = Modifier) {
    val colors = watermelon
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface)
            .border(1.dp, colors.line, RoundedCornerShape(12.dp))
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.CloudDownload,
            contentDescription = null,
            tint = colors.green.copy(alpha = 0.7f),
            modifier = Modifier.size(34.dp),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.sgw_select_game_hint),
            color = colors.text2,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SgwInlineDownloadProgress(
    downloadProgress: SgwDownloadProgress,
    onCancelDownload: () -> Unit,
) {
    val colors = watermelon
    val context = LocalContext.current
    val dlStr = Formatter.formatShortFileSize(context, downloadProgress.bytesDownloaded)
    val totStr = if (downloadProgress.totalBytes > 0L) {
        " / ${Formatter.formatShortFileSize(context, downloadProgress.totalBytes)}"
    } else {
        ""
    }
    val frac = if (downloadProgress.totalBytes > 0L) {
        (downloadProgress.bytesDownloaded.toFloat() / downloadProgress.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surface2)
            .border(1.dp, colors.green, RoundedCornerShape(8.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (frac != null) {
            LinearProgressIndicator(
                progress = frac,
                color = colors.green,
                backgroundColor = colors.surface3,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearProgressIndicator(
                color = colors.green,
                backgroundColor = colors.surface3,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${downloadProgress.stageLabel}: $dlStr$totStr",
                color = colors.text2,
                fontSize = 11.sp,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.surface3)
                    .clickable { onCancelDownload() }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.cancel),
                    color = colors.red,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun SgwGlobalDownloadBar(
    downloadProgress: SgwDownloadProgress,
    onCancelDownload: () -> Unit,
) {
    val colors = watermelon
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface2)
            .border(1.dp, colors.green, RoundedCornerShape(10.dp))
            .padding(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = downloadProgress.title,
                    color = colors.text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val dlStr = Formatter.formatShortFileSize(context, downloadProgress.bytesDownloaded)
                val totStr = if (downloadProgress.totalBytes > 0L) {
                    " / ${Formatter.formatShortFileSize(context, downloadProgress.totalBytes)}"
                } else {
                    ""
                }
                Text(
                    text = "${downloadProgress.stageLabel}: $dlStr$totStr",
                    color = colors.text2,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = stringResource(R.string.cancel),
                color = colors.red,
                fontWeight = FontWeight.Bold,
                fontSize = 11.5.sp,
                modifier = Modifier
                    .clickable { onCancelDownload() }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(5.dp))
        val frac = if (downloadProgress.totalBytes > 0L) {
            (downloadProgress.bytesDownloaded.toFloat() / downloadProgress.totalBytes.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }
        if (frac != null) {
            LinearProgressIndicator(
                progress = frac,
                color = colors.green,
                backgroundColor = colors.surface3,
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            LinearProgressIndicator(
                color = colors.green,
                backgroundColor = colors.surface3,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun SgwEmptyState(
    message: String,
    actionLabel: String,
    showAction: Boolean,
    isLoading: Boolean,
    onAction: () -> Unit,
) {
    val colors = watermelon
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = message,
                color = colors.text2,
                fontSize = 13.5.sp,
                textAlign = TextAlign.Center,
            )
            if (showAction) {
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isLoading) colors.surface3 else colors.red)
                        .clickable(enabled = !isLoading, onClick = onAction)
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = actionLabel,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.5.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SgwEntryCoverBox(
    entry: SgwStoreItem,
    imageLoader: ImageLoader,
    boxArtIndexReady: Boolean,
    resolveCoverCandidates: suspend (SgwStoreItem) -> List<String>,
    isUpdate: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = watermelon
    val context = LocalContext.current
    var candidates by remember(entry.gameId, entry.platform, entry.coverUrl, entry.regions, entry.serialId) {
        mutableStateOf(listOfNotNull(entry.coverUrl?.takeIf { it.isNotBlank() }))
    }
    var candidateIndex by remember(entry.gameId, entry.platform, entry.coverUrl, entry.regions, entry.serialId) {
        mutableIntStateOf(0)
    }

    LaunchedEffect(entry.gameId, entry.platform, entry.coverUrl, entry.regions, entry.serialId, boxArtIndexReady) {
        val resolved = resolveCoverCandidates(entry).filter { it.isNotBlank() }.distinct()
        if (resolved != candidates && resolved.isNotEmpty()) {
            val currentActive = candidates.getOrNull(candidateIndex)
            val preservedIdx = if (currentActive != null) resolved.indexOf(currentActive).coerceAtLeast(0) else 0
            candidates = resolved
            candidateIndex = preservedIdx
        }
    }

    val activeUrl = candidates.getOrNull(candidateIndex)

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.surface2)
            .border(1.dp, colors.line, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = when {
                isUpdate -> Icons.Filled.SystemUpdateAlt
                entry.hasTranslation || entry.hasRussian -> Icons.Filled.Translate
                else -> Icons.Filled.CloudDownload
            },
            contentDescription = null,
            tint = if (isUpdate || entry.hasTranslation || entry.hasRussian) colors.green else colors.red,
            modifier = Modifier.size(24.dp),
        )
        if (!activeUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(activeUrl)
                    .addHeader("User-Agent", "Mozilla/5.0 STORM_3DS/${BuildConfig.VERSION_NAME}")
                    .addHeader("Accept", "image/*,*/*")
                    .size(256, 256)
                    .precision(Precision.INEXACT)
                    .allowRgb565(true)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .crossfade(120)
                    .build(),
                imageLoader = imageLoader,
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                onError = {
                    if (candidateIndex + 1 < candidates.size) {
                        candidateIndex += 1
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun formatTranslationType(raw: String): String {
    val normalized = raw.trim().uppercase(Locale.ROOT).replace('-', '_').replace(' ', '_')
    return when (normalized) {
        "TEXT_AND_TEXTURES", "TEXT_TEXTURES" -> stringResource(R.string.sgw_trans_type_text_and_textures)
        "TEXT_ONLY", "TEXT" -> stringResource(R.string.sgw_trans_type_text_only)
        "TEXT_AND_VOICE" -> stringResource(R.string.sgw_trans_type_text_and_voice)
        "FULL", "TEXT_TEXTURES_VOICE" -> stringResource(R.string.sgw_trans_type_full)
        "VOICE", "VOICE_ONLY" -> stringResource(R.string.sgw_trans_type_voice)
        "SUBTITLES" -> stringResource(R.string.sgw_trans_type_subtitles)
        else -> {
            val locale = Locale.getDefault()
            raw.trim()
                .replace('_', ' ')
                .lowercase(locale)
                .split(Regex("""\s+"""))
                .filter { it.isNotBlank() }
                .joinToString(" ") { word ->
                    word.replaceFirstChar { ch ->
                        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
                    }
                }
        }
    }
}

private fun SgwStoreItem.matchesRegionFilter(regionFilter: SgwRegionFilter): Boolean {
    val tag = regionFilter.tag ?: return true
    if (regions.isEmpty()) return tag == "WW"
    return regions.any { reg ->
        val canonical = SgwApiClient.normalizeRegionCode(reg) ?: reg.trim().uppercase(Locale.ROOT)
        when (tag) {
            "USA", "US" -> canonical == "USA"
            "EUR", "EU" -> canonical == "EUR"
            "JPN", "JP" -> canonical == "JPN"
            "WW" -> canonical == "WW"
            "BRA", "BR" -> canonical == "BRA"
            "KOR", "KR" -> canonical == "KOR"
            else -> canonical == tag
        }
    }
}
