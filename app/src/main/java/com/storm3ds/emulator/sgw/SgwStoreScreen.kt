package com.storm3ds.emulator.sgw

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Translate
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.storm3ds.emulator.R
import com.storm3ds.emulator.ui.common.UnifiedBackButton
import com.storm3ds.emulator.ui.common.WatermelonRowSeparator
import com.storm3ds.emulator.ui.common.bouncingClickable
import com.storm3ds.emulator.ui.theme.Manrope
import com.storm3ds.emulator.ui.theme.WatermelonMono
import com.storm3ds.emulator.ui.theme.watermelon
import okhttp3.OkHttpClient
import java.util.Locale

@Composable
fun SgwStoreScreen(
    state: SgwStoreUiState,
    boxArtIndexReady: Boolean = false,
    imageHttpClient: OkHttpClient? = null,
    resolveCoverUrl: suspend (SgwStoreItem) -> String? = { it.coverUrl },
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onFilterChanged: (SgwCatalogFilter) -> Unit,
    onDownloadEntry: (SgwStoreItem) -> Unit,
    onUpdateRom: (SgwGameUpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onDismissStatus: () -> Unit,
) {
    val colors = watermelon
    val context = LocalContext.current
    val sgwImageLoader = remember(context, imageHttpClient) {
        ImageLoader.Builder(context)
            .apply {
                if (imageHttpClient != null) {
                    okHttpClient(imageHttpClient)
                }
            }
            .crossfade(true)
            .build()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bg),
    ) {
        // Top Header Bar (uses UnifiedBackButton in bottom bar)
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
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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
                        tint = colors.red,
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
                    Text(
                        text = stringResource(R.string.sgw_store_subtitle),
                        color = colors.text2,
                        fontFamily = Manrope,
                        fontSize = 11.sp,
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
                        contentDescription = null,
                        tint = if (state.isLoading) colors.text3 else colors.text,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            WatermelonRowSeparator()
        }

        // Main Content Area
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        ) {
            // Search input
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.line, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = colors.text3, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (state.searchQuery.isEmpty()) {
                        Text(
                            text = stringResource(R.string.sgw_search_hint),
                            color = colors.text3,
                            fontSize = 14.sp,
                        )
                    }
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChanged,
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 14.sp),
                        cursorBrush = SolidColor(colors.red),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.searchQuery.isNotEmpty()) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = null,
                        tint = colors.text3,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onSearchQueryChanged("") },
                    )
                }
            }

            // 4 equal tabs matching STORM DS: Nintendo 3DS | New Nintendo 3DS | Переводы | Обновления (N)
            val tabs = remember {
                listOf(
                    SgwCatalogFilter.THREEDS to "Nintendo 3DS",
                    SgwCatalogFilter.NEW_THREEDS to "New Nintendo 3DS",
                    SgwCatalogFilter.TRANSLATIONS to null,
                    SgwCatalogFilter.UPDATES to null,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                tabs.forEach { (tabFilter, fixedLabel) ->
                    val selected = state.filter == tabFilter
                    val label = when (tabFilter) {
                        SgwCatalogFilter.TRANSLATIONS -> stringResource(R.string.sgw_tab_translations)
                        SgwCatalogFilter.UPDATES -> stringResource(R.string.sgw_tab_updates, state.updatesCount)
                        else -> fixedLabel ?: tabFilter.name
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) colors.red else colors.surface)
                            .border(1.dp, if (selected) colors.red else colors.line, RoundedCornerShape(8.dp))
                            .clickable { onFilterChanged(tabFilter) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (selected) Color.White else colors.text2,
                            fontSize = 10.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Active download bar
            val dl = state.activeDownload
            if (dl != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surface2)
                        .border(1.dp, colors.green, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = dl.title,
                                color = colors.text,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val dlStr = Formatter.formatShortFileSize(context, dl.bytesDownloaded)
                            val totStr = if (dl.totalBytes > 0L) {
                                " / ${Formatter.formatShortFileSize(context, dl.totalBytes)}"
                            } else {
                                ""
                            }
                            Text("${dl.stageLabel}: $dlStr$totStr", color = colors.text2, fontSize = 11.sp)
                        }
                        Text(
                            text = stringResource(R.string.cancel),
                            color = colors.red,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            modifier = Modifier
                                .clickable { onCancelDownload() }
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    val frac = if (dl.totalBytes > 0L) {
                        (dl.bytesDownloaded.toFloat() / dl.totalBytes.toFloat()).coerceIn(0f, 1f)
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

            // Result feedback banner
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
                        .padding(horizontal = 14.dp, vertical = 4.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(bgColor)
                        .border(1.dp, borderColor, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(msg, color = colors.text, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = null,
                        tint = colors.text2,
                        modifier = Modifier
                            .size(18.dp)
                            .clickable { onDismissStatus() },
                    )
                }
            }

            // Content body
            val hasAnyCatalog = state.threeDsCount > 0 || state.newThreeDsCount > 0 || state.translationsCount > 0
            when {
                state.isLoading && !hasAnyCatalog -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = colors.red)
                    }
                }
                state.filter == SgwCatalogFilter.UPDATES -> {
                    val filtered = state.updates
                    if (filtered.isEmpty()) {
                        val hasCatalogError = state.updatesCount == 0 && state.errorMessage != null
                        val message = when {
                            state.searchQuery.isNotBlank() -> stringResource(R.string.no_roms_found)
                            hasCatalogError -> state.errorMessage.orEmpty()
                            else -> stringResource(R.string.sgw_no_updates_found)
                        }
                        SgwEmptyState(
                            message = message,
                            showRetry = state.searchQuery.isBlank() && hasCatalogError,
                            isLoading = state.isLoading,
                            onRetry = onRefresh,
                        )
                    } else {
                        val listState = rememberLazyListState()
                        LaunchedEffect(state.highlightedRomUri, filtered) {
                            val targetUri = state.highlightedRomUri ?: return@LaunchedEffect
                            val idx = filtered.indexOfFirst { it.romUri == targetUri }
                            if (idx >= 0) {
                                listState.animateScrollToItem(idx)
                            }
                        }
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(filtered, key = { it.romUri }) { candidate ->
                                SgwUpdateCard(
                                    candidate = candidate,
                                    busy = state.isBusy,
                                    highlighted = state.highlightedRomUri != null && candidate.romUri == state.highlightedRomUri,
                                    imageLoader = sgwImageLoader,
                                    boxArtIndexReady = boxArtIndexReady,
                                    resolveCoverUrl = resolveCoverUrl,
                                    onUpdate = { onUpdateRom(candidate) },
                                )
                            }
                        }
                    }
                }
                else -> {
                    val filtered = state.items
                    if (filtered.isEmpty()) {
                        val hasCatalogError = !hasAnyCatalog && state.errorMessage != null
                        val message = when {
                            state.searchQuery.isNotBlank() -> stringResource(R.string.no_roms_found)
                            hasCatalogError -> state.errorMessage.orEmpty()
                            else -> stringResource(R.string.sgw_empty_catalog)
                        }
                        SgwEmptyState(
                            message = message,
                            showRetry = state.searchQuery.isBlank(),
                            isLoading = state.isLoading,
                            onRetry = onRefresh,
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(filtered, key = { it.key }) { entry ->
                                val installStatus = state.entryStatusByKey[entry.key] ?: SgwEntryInstallStatus.NOT_INSTALLED
                                val updateCandidate = state.updateByItemKey[entry.key]
                                SgwCatalogCard(
                                    entry = entry,
                                    busy = state.isBusy,
                                    installStatus = installStatus,
                                    imageLoader = sgwImageLoader,
                                    boxArtIndexReady = boxArtIndexReady,
                                    resolveCoverUrl = resolveCoverUrl,
                                    onDownload = { onDownloadEntry(entry) },
                                    onUpdate = { updateCandidate?.let(onUpdateRom) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // Standard Bottom Bar with centered UnifiedBackButton
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.bg)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            WatermelonRowSeparator()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                UnifiedBackButton(onClick = onBack)
            }
        }
    }
}

@Composable
private fun SgwEmptyState(
    message: String,
    showRetry: Boolean,
    isLoading: Boolean,
    onRetry: () -> Unit,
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
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
            )
            if (showRetry) {
                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isLoading) colors.surface3 else colors.red)
                        .clickable(enabled = !isLoading, onClick = onRetry)
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = stringResource(R.string.retry),
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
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
    resolveCoverUrl: suspend (SgwStoreItem) -> String?,
    isUpdate: Boolean = false,
) {
    val colors = watermelon
    val context = LocalContext.current
    var resolvedCoverUrl by remember(entry.gameId, entry.platform, entry.coverUrl, entry.regions) {
        mutableStateOf(entry.coverUrl?.takeIf { it.isNotBlank() })
    }
    LaunchedEffect(entry.gameId, entry.platform, entry.coverUrl, entry.regions, boxArtIndexReady) {
        if (resolvedCoverUrl.isNullOrBlank()) {
            resolvedCoverUrl = resolveCoverUrl(entry)
        }
    }

    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface2)
            .border(1.dp, colors.line, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = when {
                isUpdate -> Icons.Filled.SystemUpdateAlt
                entry.hasTranslation || entry.hasRussian -> Icons.Filled.Translate
                else -> Icons.Filled.CloudDownload
            },
            contentDescription = null,
            tint = when {
                isUpdate || entry.hasTranslation || entry.hasRussian -> colors.green
                else -> colors.red
            },
            modifier = Modifier.size(22.dp),
        )
        val url = resolvedCoverUrl
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(url)
                    .build(),
                imageLoader = imageLoader,
                contentDescription = entry.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun SgwCatalogCard(
    entry: SgwStoreItem,
    busy: Boolean,
    installStatus: SgwEntryInstallStatus,
    imageLoader: ImageLoader,
    boxArtIndexReady: Boolean,
    resolveCoverUrl: suspend (SgwStoreItem) -> String?,
    onDownload: () -> Unit,
    onUpdate: () -> Unit,
) {
    val colors = watermelon
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface)
            .border(
                1.dp,
                if (installStatus == SgwEntryInstallStatus.UPDATE_AVAILABLE) colors.green else colors.line,
                RoundedCornerShape(12.dp),
            )
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SgwEntryCoverBox(
                entry = entry,
                imageLoader = imageLoader,
                boxArtIndexReady = boxArtIndexReady,
                resolveCoverUrl = resolveCoverUrl,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.title,
                    color = colors.text,
                    fontFamily = Manrope,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SgwPillBadge(
                        text = entry.platform.label,
                        bg = colors.surface2,
                        textColor = colors.text2,
                    )
                    if (entry.isStormTeam) {
                        SgwPillBadge(
                            text = "STORM TEAM",
                            bg = colors.greenDim,
                            textColor = colors.green,
                        )
                    }
                }
            }
            Spacer(Modifier.width(10.dp))
            when (installStatus) {
                SgwEntryInstallStatus.UPDATE_AVAILABLE -> {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (busy) colors.surface3 else colors.green)
                            .bouncingClickable(enabled = !busy, onClick = onUpdate)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.sgw_update_replace_action),
                            color = MaterialTheme.colors.onPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                }
                SgwEntryInstallStatus.INSTALLED -> {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.greenDim)
                            .border(1.dp, colors.green, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.sgw_status_installed),
                            color = colors.green,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                        )
                    }
                }
                SgwEntryInstallStatus.NOT_INSTALLED -> {
                    val downloadEnabled = !busy && entry.canDownload
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (downloadEnabled) colors.red else colors.surface3)
                            .bouncingClickable(enabled = downloadEnabled, onClick = onDownload)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.sgw_download_action),
                            color = if (downloadEnabled) Color.White else colors.text3,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        WatermelonRowSeparator()
        Spacer(Modifier.height(8.dp))

        SgwEntryMetadataBlock(entry = entry, showVersionRow = true)
    }
}

@Composable
private fun SgwUpdateCard(
    candidate: SgwGameUpdateInfo,
    busy: Boolean,
    highlighted: Boolean = false,
    imageLoader: ImageLoader,
    boxArtIndexReady: Boolean,
    resolveCoverUrl: suspend (SgwStoreItem) -> String?,
    onUpdate: () -> Unit,
) {
    val colors = watermelon
    val reasonText = when (candidate.reason) {
        SgwUpdateReason.RUSSIAN_TRANSLATION_AVAILABLE -> stringResource(R.string.sgw_reason_rus_available)
        SgwUpdateReason.TRANSLATION_UPDATE -> stringResource(R.string.sgw_reason_trans_update)
        SgwUpdateReason.NEWER_VERSION -> stringResource(R.string.sgw_reason_new_version)
    }
    val localVerClean = candidate.currentVersion?.let(SgwApiClient::stripVersionPrefix)?.ifBlank { null } ?: "1.0"
    val remoteVerClean = SgwVersionComparator.effectiveVersion(candidate.storeItem)
        .ifBlank { SgwApiClient.stripVersionPrefix(candidate.latestVersion) }
        .ifBlank { "1.0" }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (highlighted) colors.greenDim else colors.surface)
            .border(if (highlighted) 2.dp else 1.dp, colors.green, RoundedCornerShape(12.dp))
            .padding(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SgwEntryCoverBox(
                entry = candidate.storeItem,
                imageLoader = imageLoader,
                boxArtIndexReady = boxArtIndexReady,
                resolveCoverUrl = resolveCoverUrl,
                isUpdate = true,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = candidate.storeItem.title.ifBlank { candidate.romName },
                    color = colors.text,
                    fontFamily = Manrope,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = reasonText,
                    color = colors.green,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "$localVerClean -> $remoteVerClean (${candidate.storeItem.platform.label})",
                    color = colors.text2,
                    fontFamily = WatermelonMono,
                    fontSize = 11.sp,
                )
            }
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (busy) colors.surface3 else colors.green)
                    .bouncingClickable(enabled = !busy, onClick = onUpdate)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(R.string.sgw_update_replace_action),
                    color = MaterialTheme.colors.onPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        WatermelonRowSeparator()
        Spacer(Modifier.height(8.dp))

        SgwEntryMetadataBlock(entry = candidate.storeItem, showVersionRow = true)
    }
}

@Composable
private fun SgwEntryMetadataBlock(
    entry: SgwStoreItem,
    showVersionRow: Boolean,
) {
    val colors = watermelon
    val context = LocalContext.current
    val cleanVersion = (entry.gameVersion ?: entry.version).let(SgwApiClient::stripVersionPrefix)
    val cleanTransVersion = entry.effectiveTranslationVersion.let(SgwApiClient::stripVersionPrefix)
    val translatorName = entry.effectiveTranslator

    Column(modifier = Modifier.fillMaxWidth()) {
        if (entry.regions.isNotEmpty()) {
            SgwMetaRow(
                label = stringResource(R.string.sgw_meta_region),
                value = entry.regions.joinToString(", "),
            )
        }
        if (showVersionRow && cleanVersion.isNotBlank()) {
            SgwMetaRow(
                label = stringResource(R.string.sgw_meta_version),
                value = cleanVersion,
            )
        }
        if (entry.codeName.isNotBlank()) {
            SgwMetaRow(
                label = stringResource(R.string.sgw_meta_codename),
                value = entry.codeName,
            )
        }
        if (entry.serialId.isNotBlank()) {
            SgwMetaRow(
                label = stringResource(R.string.sgw_meta_title_id),
                value = entry.serialId,
            )
        }
        if (translatorName.isNotBlank()) {
            val rawType = entry.translationType.ifBlank { entry.latestTranslation?.translationType.orEmpty() }
            val progressPct = entry.translationProgress ?: entry.latestTranslation?.progressPercent
            val stormExtras = if (entry.isStormTeam || rawType.isNotBlank() || progressPct != null) {
                listOfNotNull(
                    rawType.takeIf { it.isNotBlank() }?.let { formatTranslationType(it) },
                    progressPct?.let { "$it%" },
                ).joinToString(", ")
            } else {
                ""
            }
            val translatorText = if (stormExtras.isNotBlank()) {
                "$translatorName ($stormExtras)"
            } else {
                translatorName
            }
            SgwMetaRow(
                label = stringResource(R.string.sgw_meta_translator),
                value = translatorText,
                valueColor = if (entry.isStormTeam || entry.hasTranslation) colors.green else colors.text,
            )
        }
        if (cleanTransVersion.isNotBlank()) {
            SgwMetaRow(
                label = stringResource(R.string.sgw_meta_translation_version),
                value = cleanTransVersion,
            )
        }
        val sizeDisplay = if (entry.fileSizeBytes > 0L) {
            Formatter.formatShortFileSize(context, entry.fileSizeBytes)
        } else {
            entry.sizeLabel.trim()
        }
        if (sizeDisplay.isNotBlank()) {
            SgwMetaRow(
                label = stringResource(R.string.sgw_meta_size),
                value = sizeDisplay,
            )
        }

        val notes = entry.translationNotes.trim()
        if (notes.isNotBlank() && entry.isStormTeam) {
            var expanded by remember(entry.gameId, entry.translationReleaseId) { mutableStateOf(false) }
            Spacer(Modifier.height(6.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surface2)
                    .border(1.dp, colors.line, RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 10.dp, vertical = 7.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(
                            if (expanded) R.string.sgw_meta_notes_hide else R.string.sgw_meta_notes_show,
                        ),
                        color = colors.green,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = colors.green,
                        modifier = Modifier.size(16.dp),
                    )
                }
                AnimatedVisibility(visible = expanded) {
                    Text(
                        text = notes,
                        color = colors.text2,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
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

@Composable
private fun SgwMetaRow(
    label: String,
    value: String,
    valueColor: Color = watermelon.text,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            color = watermelon.text3,
            fontSize = 11.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(136.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = value,
            color = valueColor,
            fontFamily = WatermelonMono,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun SgwPillBadge(
    text: String,
    bg: Color,
    textColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
