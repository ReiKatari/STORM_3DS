package com.storm3ds.emulator.sgw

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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.AlertDialog
import androidx.compose.material.Button
import androidx.compose.material.ButtonDefaults
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.material.OutlinedButton
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.filled.Translate
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.storm3ds.emulator.R
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.ui.theme.Manrope
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.WatermelonColors
import com.storm3ds.emulator.ui.theme.WatermelonMono
import com.storm3ds.emulator.ui.theme.watermelon

@Composable
fun SgwStoreScreen(
    state: SgwStoreUiState,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onFilterChanged: (SgwCatalogFilter) -> Unit,
    onInstallOrUpdate: (SgwStoreItem, SgwDownloadSourceChoice, Rom?) -> Unit,
    onCancelDownload: () -> Unit,
    onDismissStatus: () -> Unit,
) {
    val colors = watermelon
    var pendingItemDialog by remember { mutableStateOf<Pair<SgwStoreItem, Rom?>?>(null) }

    Surface(color = colors.bg, modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header matching STORM DS
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.close),
                            tint = colors.text,
                        )
                    }
                    Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                        Text(
                            text = stringResource(R.string.sgw_store_title),
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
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
                    IconButton(onClick = onRefresh, enabled = !state.isLoading, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.action_refresh_rom_list),
                            tint = colors.green,
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))

                // Search bar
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
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                        tint = colors.text3,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchQueryChanged,
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 14.sp, fontFamily = Manrope),
                        cursorBrush = SolidColor(colors.green),
                        decorationBox = { inner ->
                            Box(Modifier.fillMaxWidth()) {
                                if (state.searchQuery.isEmpty()) {
                                    Text(
                                        text = stringResource(R.string.sgw_store_search_hint),
                                        color = colors.text3,
                                        fontSize = 14.sp,
                                        fontFamily = Manrope,
                                    )
                                }
                                inner()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    if (state.searchQuery.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.close),
                            tint = colors.text3,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { onSearchQueryChanged("") },
                        )
                    }
                }

                // 4-tab bar matching STORM DS: Nintendo 3DS | New Nintendo 3DS | Переводы | Обновления (N)
                val tabs = listOf(
                    SgwCatalogFilter.THREEDS to stringResource(R.string.sgw_filter_3ds),
                    SgwCatalogFilter.NEW_THREEDS to stringResource(R.string.sgw_filter_new_3ds),
                    SgwCatalogFilter.TRANSLATIONS to stringResource(R.string.sgw_tab_translations),
                    SgwCatalogFilter.UPDATES to stringResource(R.string.sgw_tab_updates, state.updatesCount),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tabs.forEach { (tabFilter, label) ->
                        val selected = state.filter == tabFilter
                        val highlightUpdates = tabFilter == SgwCatalogFilter.UPDATES && state.updatesCount > 0
                        val bg = when {
                            selected && highlightUpdates -> colors.green
                            selected -> colors.red
                            else -> colors.surface
                        }
                        val border = when {
                            selected && highlightUpdates -> colors.green
                            selected -> colors.red
                            highlightUpdates -> colors.green.copy(alpha = 0.6f)
                            else -> colors.line
                        }
                        val fg = when {
                            selected && highlightUpdates -> Color(0xFF071018)
                            selected -> Color.White
                            highlightUpdates -> colors.green
                            else -> colors.text2
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(bg)
                                .border(1.dp, border, RoundedCornerShape(8.dp))
                                .clickable { onFilterChanged(tabFilter) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                color = fg,
                                fontSize = 10.5.sp,
                                fontWeight = if (selected || highlightUpdates) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Active download progress card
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
                                    text = "${dl.stageLabel}: ${dl.title}",
                                    color = colors.text,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                val sizeText = if (dl.totalBytes > 0L) {
                                    "${formatBytes(dl.bytesDownloaded)} / ${formatBytes(dl.totalBytes)} (${dl.percent}%)"
                                } else {
                                    formatBytes(dl.bytesDownloaded)
                                }
                                Text(
                                    text = sizeText,
                                    color = colors.text2,
                                    fontFamily = WatermelonMono,
                                    fontSize = 11.sp,
                                )
                            }
                            TextButton(onClick = onCancelDownload) {
                                Text(
                                    text = stringResource(R.string.cancel),
                                    color = colors.red,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        if (dl.percent >= 0) {
                            LinearProgressIndicator(
                                progress = dl.percent / 100f,
                                color = colors.green,
                                backgroundColor = colors.surface3,
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            )
                        } else {
                            LinearProgressIndicator(
                                color = colors.green,
                                backgroundColor = colors.surface3,
                                modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                            )
                        }
                    }
                }

                // Status / error feedback banner
                val statusMsg = state.lastStatusMessage
                if (!statusMsg.isNullOrBlank()) {
                    val accent = if (state.lastStatusIsError) colors.red else colors.green
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (state.lastStatusIsError) colors.surface2 else colors.greenDim)
                            .border(1.dp, accent, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = statusMsg,
                            color = colors.text,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.close),
                            tint = colors.text2,
                            modifier = Modifier.size(18.dp).clickable { onDismissStatus() },
                        )
                    }
                }

                // Body
                when {
                    state.isLoading && state.items.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator(color = colors.red)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    text = stringResource(R.string.sgw_loading_catalog),
                                    color = colors.text2,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    }
                    state.errorMessage != null && state.items.isEmpty() -> {
                        SgwEmptyState(
                            message = state.errorMessage,
                            showRetry = true,
                            isLoading = state.isLoading,
                            onRetry = onRefresh,
                        )
                    }
                    state.items.isEmpty() -> {
                        SgwEmptyState(
                            message = stringResource(R.string.sgw_empty_results),
                            showRetry = state.searchQuery.isBlank(),
                            isLoading = state.isLoading,
                            onRetry = onRefresh,
                        )
                    }
                    else -> {
                        LazyColumn(
                            contentPadding = PaddingValues(start = 14.dp, top = 8.dp, end = 14.dp, bottom = 76.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            items(state.items, key = { it.key }) { item ->
                                val matchedRom = state.matchedLocalRomByItemKey[item.key]
                                val updateInfo = state.updatesByItemKey[item.key]
                                SgwCatalogCard(
                                    item = item,
                                    matchedRom = matchedRom,
                                    updateInfo = updateInfo,
                                    busy = state.activeDownload != null,
                                    onActionClick = {
                                        val choices = SgwGameUpdateChecker.buildDownloadChoices(item)
                                        if (matchedRom == null && choices.size == 1) {
                                            onInstallOrUpdate(item, choices.first(), null)
                                        } else {
                                            pendingItemDialog = Pair(item, matchedRom)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Bottom circular Back button matching STORM DS visual standard
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 16.dp, bottom = 16.dp)
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(colors.surface2)
                    .border(1.dp, colors.line, CircleShape)
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.close),
                    tint = colors.text,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }

    pendingItemDialog?.let { (item, matchedRom) ->
        SgwInstallChoiceDialog(
            item = item,
            matchedRom = matchedRom,
            updateInfo = state.updatesByItemKey[item.key],
            onDismiss = { pendingItemDialog = null },
            onConfirm = { choice ->
                pendingItemDialog = null
                onInstallOrUpdate(item, choice, matchedRom)
            },
        )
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
                        text = stringResource(R.string.sgw_retry_action),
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
private fun SgwCatalogCard(
    item: SgwStoreItem,
    matchedRom: Rom?,
    updateInfo: SgwGameUpdateInfo?,
    busy: Boolean,
    onActionClick: () -> Unit,
) {
    val colors = watermelon
    val shape = RoundedCornerShape(12.dp)
    val isUpdate = updateInfo != null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(
                width = if (isUpdate) 1.5.dp else 1.dp,
                color = if (isUpdate) colors.green else colors.line,
                shape = shape,
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Cover / Icon box
        Box(
            modifier = Modifier
                .width(54.dp)
                .aspectRatio(0.85f)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surface2),
            contentAlignment = Alignment.Center,
        ) {
            if (!item.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = item.coverUrl,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = if (item.hasRussian) Icons.Filled.Translate else Icons.Filled.CloudDownload,
                    contentDescription = null,
                    tint = if (item.hasRussian) colors.green else colors.red,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            // 1. Game title from site's "title" field (НАЗВАНИЕ ИГРЫ)
            Text(
                text = item.title,
                color = colors.text,
                fontFamily = SpaceGrotesk,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            // Badges row
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmallBadge(
                    text = item.platform.label,
                    bg = colors.surface3,
                    fg = colors.text,
                )
                if (item.hasRussian) {
                    SmallBadge(
                        text = if (item.isStormTeam) "STORM TEAM" else "RUS",
                        bg = colors.greenDim,
                        fg = colors.green,
                    )
                }
                if (item.hasRetroAchievements) {
                    SmallBadge(
                        text = "RA",
                        bg = WatermelonColors.gold.copy(alpha = 0.2f),
                        fg = WatermelonColors.gold,
                    )
                }
            }

            // 2. Region | Game Version | Size
            val regionsText = item.regions.joinToString(", ")
            val sizeText = item.sizeLabel.ifBlank {
                if (item.fileSizeBytes > 0L) formatBytes(item.fileSizeBytes) else ""
            }
            val primaryMeta = buildList {
                if (regionsText.isNotBlank()) add(stringResource(R.string.sgw_field_region, regionsText))
                if (item.version.isNotBlank()) add(stringResource(R.string.sgw_field_version, item.version))
                if (sizeText.isNotBlank()) add(stringResource(R.string.sgw_field_size, sizeText))
            }.joinToString(" | ")
            if (primaryMeta.isNotEmpty()) {
                Text(
                    text = primaryMeta,
                    color = colors.text2,
                    fontFamily = Manrope,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 3. Code Name (when present) and Title ID (when present)
            val idsLine = buildList {
                if (item.codeName.isNotBlank()) add(stringResource(R.string.sgw_field_codename, item.codeName))
                if (item.serialId.isNotBlank()) add(stringResource(R.string.sgw_field_title_id, item.serialId))
            }.joinToString(" | ")
            if (idsLine.isNotEmpty()) {
                Text(
                    text = idsLine,
                    color = colors.text3,
                    fontFamily = WatermelonMono,
                    fontSize = 10.5.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 4. Translator and Translation Version (from mods or /translations for STORM TEAM)
            val translatorText = item.effectiveTranslator
            val transVersionText = item.effectiveTranslationVersion
            val translationLine = buildList {
                if (translatorText.isNotBlank()) add(stringResource(R.string.sgw_field_translator, translatorText))
                if (transVersionText.isNotBlank()) add(stringResource(R.string.sgw_field_translation_version, transVersionText))
            }.joinToString(" | ")
            if (translationLine.isNotEmpty()) {
                Text(
                    text = translationLine,
                    color = colors.green,
                    fontFamily = Manrope,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Extra STORM TEAM /translations details (type, progress) when available
            val extraTrInfo = buildList {
                if (item.translationType.isNotBlank()) add(item.translationType)
                if (item.translationProgress.isNotBlank()) add(item.translationProgress)
            }.joinToString(" | ")
            if (item.isStormTeam && extraTrInfo.isNotEmpty()) {
                Text(
                    text = extraTrInfo,
                    color = colors.text2,
                    fontFamily = Manrope,
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (updateInfo != null) {
                Text(
                    text = "${updateInfo.currentVersion} -> ${updateInfo.latestVersion}",
                    color = colors.green,
                    fontFamily = WatermelonMono,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                )
            } else if (matchedRom != null) {
                Text(
                    text = stringResource(R.string.sgw_installed_badge),
                    color = colors.text2,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        Spacer(Modifier.width(8.dp))

        // Action button matching STORM DS
        val actionEnabled = !busy && item.canDownload
        val btnBg = when {
            !actionEnabled -> colors.surface3
            isUpdate -> colors.green
            else -> colors.red
        }
        val btnFg = if (isUpdate && actionEnabled) Color(0xFF071018) else Color.White
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(btnBg)
                .clickable(enabled = actionEnabled, onClick = onActionClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (isUpdate) {
                    stringResource(R.string.sgw_update_action)
                } else {
                    stringResource(R.string.sgw_download_action)
                },
                color = btnFg,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun SmallBadge(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .padding(horizontal = 5.dp, vertical = 1.5.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun SgwInstallChoiceDialog(
    item: SgwStoreItem,
    matchedRom: Rom?,
    updateInfo: SgwGameUpdateInfo?,
    onDismiss: () -> Unit,
    onConfirm: (SgwDownloadSourceChoice) -> Unit,
) {
    val colors = watermelon
    val choices = remember(item) { SgwGameUpdateChecker.buildDownloadChoices(item) }
    var selectedChoice by remember(choices) { mutableStateOf(choices.firstOrNull()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        backgroundColor = colors.surface,
        title = {
            Text(
                text = if (matchedRom != null) {
                    stringResource(R.string.sgw_dialog_update_title, item.title)
                } else {
                    stringResource(R.string.sgw_dialog_download_title, item.title)
                },
                color = colors.text,
                fontFamily = SpaceGrotesk,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (matchedRom != null) {
                    Text(
                        text = stringResource(R.string.sgw_dialog_replace_notice, matchedRom.fileName),
                        color = colors.text2,
                        fontSize = 12.5.sp,
                    )
                }
                val notes = updateInfo?.changelog?.ifBlank { item.translationNotes }.orEmpty()
                if (notes.isNotBlank()) {
                    Text(
                        text = notes,
                        color = colors.text3,
                        fontSize = 12.sp,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                choices.forEach { choice ->
                    val selected = choice.id == selectedChoice?.id
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) colors.greenDim else colors.surface2)
                            .border(
                                width = if (selected) 1.5.dp else 1.dp,
                                color = if (selected) colors.green else colors.line,
                                shape = RoundedCornerShape(8.dp),
                            )
                            .clickable { selectedChoice = choice }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = choice.label,
                                color = colors.text,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 13.sp,
                            )
                            if (choice.sizeLabel.isNotBlank()) {
                                Text(
                                    text = choice.sizeLabel,
                                    color = colors.text3,
                                    fontFamily = WatermelonMono,
                                    fontSize = 11.sp,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val activeChoice = selectedChoice
            Button(
                onClick = { if (activeChoice != null) onConfirm(activeChoice) },
                enabled = activeChoice != null,
                colors = ButtonDefaults.buttonColors(backgroundColor = colors.green),
            ) {
                Text(
                    text = if (matchedRom != null) {
                        stringResource(R.string.sgw_action_update_replace)
                    } else {
                        stringResource(R.string.sgw_action_download_install)
                    },
                    color = Color(0xFF071018),
                    fontWeight = FontWeight.Bold,
                )
            }
        },
        dismissButton = {
            OutlinedButton(onClick = onDismiss) {
                Text(text = stringResource(R.string.cancel), color = colors.text2)
            }
        },
    )
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(java.util.Locale.US, "%.1f MB", mb)
    val gb = mb / 1024.0
    return String.format(java.util.Locale.US, "%.2f GB", gb)
}
