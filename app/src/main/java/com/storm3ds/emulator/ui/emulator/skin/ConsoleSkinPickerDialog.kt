package com.storm3ds.emulator.ui.emulator.skin

import android.app.Dialog
import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storm3ds.emulator.R
import com.storm3ds.emulator.domain.model.Rect
import com.storm3ds.emulator.ui.settings.dialogs.SettingsDialogScaffold
import com.storm3ds.emulator.ui.settings.dialogs.showSettingsComposeDialog
import com.storm3ds.emulator.ui.theme.LocalWatermelonColors
import com.storm3ds.emulator.ui.theme.SpaceGrotesk

const val CONSOLE_SKIN_OFF_KEY = "__off__"

private enum class ConsoleSkinPickerFilter(val labelRes: Int?, val rawLabel: String?) {
    ALL(R.string.bezel_filter_all, null),
    THREEDS(null, "Nintendo 3DS"),
    NEW_THREEDS(null, "New Nintendo 3DS"),
    VIRTUAL_BOY(null, "Nintendo Virtual Boy"),
}

fun showConsoleSkinPickerDialog(
    context: Context,
    selectedValue: String?,
    brightnessPercent: Int = 100,
    isSkinEnabled: Boolean = true,
    onSelect: (String) -> Unit,
): Dialog {
    val entries = context.resources.getStringArray(R.array.console_skin_entries_v792)
    val values = context.resources.getStringArray(R.array.console_skin_values_v792)
    val pairs = listOf(CONSOLE_SKIN_OFF_KEY to context.getString(R.string.off)) +
        values.indices.map { i ->
            values[i] to entries.getOrElse(i) { values[i] }
        }
    val title = context.getString(R.string.video_console_skin_type_title)
    val subtitle = context.getString(R.string.video_console_skin_summary)

    return showSettingsComposeDialog(context) { dismiss ->
        ConsoleSkinPickerDialogContent(
            title = title,
            subtitle = subtitle,
            skins = pairs,
            selectedValue = selectedValue ?: "aurora_auto_theme",
            isSkinEnabled = isSkinEnabled,
            brightnessPercent = brightnessPercent.coerceIn(30, 100),
            onSelect = { key ->
                onSelect(key)
                dismiss()
            },
            onDismiss = dismiss,
        )
    }
}

@Composable
private fun ConsoleSkinPickerDialogContent(
    title: String,
    subtitle: String,
    skins: List<Pair<String, String>>,
    selectedValue: String,
    isSkinEnabled: Boolean,
    brightnessPercent: Int,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalWatermelonColors.current
    var activeFilter by remember { mutableStateOf(ConsoleSkinPickerFilter.ALL) }

    val filteredSkins = remember(skins, activeFilter) {
        skins.filter { (key, _) ->
            if (key == CONSOLE_SKIN_OFF_KEY) return@filter true
            val platform = ConsoleSkinTheme.fromKey(key).platformCategory()
            when (activeFilter) {
                ConsoleSkinPickerFilter.ALL -> true
                ConsoleSkinPickerFilter.THREEDS -> platform == ConsoleSkinPlatform.NINTENDO_3DS
                ConsoleSkinPickerFilter.NEW_THREEDS -> platform == ConsoleSkinPlatform.NEW_NINTENDO_3DS
                ConsoleSkinPickerFilter.VIRTUAL_BOY -> platform == ConsoleSkinPlatform.VIRTUAL_BOY
            }
        }
    }

    SettingsDialogScaffold(
        title = title,
        subtitle = subtitle,
        icon = Icons.Filled.Devices,
        onDismiss = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 4.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(ConsoleSkinPickerFilter.entries, key = { it.name }) { filter ->
                    val isSel = activeFilter == filter
                    val label = filter.labelRes?.let { stringResource(it) } ?: filter.rawLabel.orEmpty()
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSel) colors.green.copy(alpha = 0.16f) else colors.surface2)
                            .border(
                                width = 1.dp,
                                color = if (isSel) colors.green else colors.line,
                                shape = RoundedCornerShape(10.dp),
                            )
                            .clickable { activeFilter = filter }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = label,
                            color = if (isSel) colors.green else colors.text2,
                            fontFamily = SpaceGrotesk,
                            fontSize = 11.5.sp,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
            LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(filteredSkins, key = { _, pair -> pair.first }) { _, (skinKey, skinTitle) ->
                val isOffCard = skinKey == CONSOLE_SKIN_OFF_KEY
                val isSelected = if (isOffCard) {
                    !isSkinEnabled
                } else {
                    isSkinEnabled && skinKey.equals(selectedValue, ignoreCase = true)
                }
                val theme = remember(skinKey) {
                    if (isOffCard) ConsoleSkinTheme.AURORA_AUTO_THEME else ConsoleSkinTheme.fromKey(skinKey)
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) colors.green.copy(alpha = 0.14f) else colors.surface2)
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) colors.green else colors.line,
                            shape = RoundedCornerShape(14.dp),
                        )
                        .clickable { onSelect(skinKey) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(0.82f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(0.8.dp, colors.line.copy(alpha = 0.7f), RoundedCornerShape(10.dp)),
                    ) {
                        if (isOffCard) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(colors.bg),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VisibilityOff,
                                    contentDescription = null,
                                    tint = if (isSelected) colors.green else colors.text2,
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                        } else {
                            SkinMiniPreviewCanvas(
                                theme = theme,
                                brightnessPercent = brightnessPercent,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }

                        if (isSelected) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(colors.green),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = Color.Black,
                                    modifier = Modifier.size(14.dp),
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text = skinTitle,
                        color = if (isSelected) colors.green else colors.text,
                        fontFamily = SpaceGrotesk,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        minLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 14.sp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            }
        }
    }
}

@Composable
private fun SkinMiniPreviewCanvas(
    theme: ConsoleSkinTheme,
    brightnessPercent: Int,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier) {
        val wPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val hPx = with(density) { maxHeight.toPx() }.toInt().coerceAtLeast(1)
        val isVbTheme = theme.name.startsWith("VIRTUAL_BOY")

        if (isVbTheme) {
            // Virtual Boy single 384:224 visor screen preview
            val visW = (wPx * 0.78f).toInt().coerceAtLeast(24)
            val visH = (visW * 224f / 384f).toInt().coerceAtMost((hPx * 0.52f).toInt().coerceAtLeast(16)).coerceAtLeast(14)
            val effW = (visH * 384f / 224f).toInt().coerceAtMost(wPx - 12).coerceAtLeast(20)
            val visX = ((wPx - effW) / 2).coerceAtLeast(4)
            val visY = ((hPx - visH) / 2 - (hPx * 0.05f).toInt()).coerceAtLeast(8)
            val vbRect = remember(wPx, hPx) { Rect(visX, visY, effW, visH) }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val vbBg = Brush.verticalGradient(
                    colors = listOf(Color(0xFF280308), Color(0xFF7F1D1D), Color(0xFFB91C1C)),
                    startY = vbRect.y.toFloat(),
                    endY = vbRect.bottom.toFloat(),
                )
                drawRect(
                    brush = vbBg,
                    topLeft = Offset(vbRect.x.toFloat(), vbRect.y.toFloat()),
                    size = androidx.compose.ui.geometry.Size(vbRect.width.toFloat(), vbRect.height.toFloat()),
                )
            }

            ConsoleSkinFullFrame(
                skinTheme = theme,
                topScreenRect = vbRect,
                bottomScreenRect = null,
                overrideTheme = true,
                brightnessOverride = brightnessPercent,
                modifier = Modifier.fillMaxSize(),
            )
            return@BoxWithConstraints
        }

        // Authentic Nintendo 3DS dual-screen portrait cutouts: 5:3 top screen (400x240) + 4:3 touch screen (320x240)
        val topW = (wPx * 0.68f).toInt().coerceAtLeast(20)
        val screenH = (topW * 0.60f).toInt().coerceAtLeast(12).coerceAtMost((hPx * 0.32f).toInt().coerceAtLeast(12))
        val effectiveTopW = (screenH * 5f / 3f).toInt().coerceAtMost(wPx - 12).coerceAtLeast(16)
        val bottomW = (screenH * 4f / 3f).toInt().coerceAtMost(effectiveTopW).coerceAtLeast(14)

        val topX = ((wPx - effectiveTopW) / 2).coerceAtLeast(4)
        val bottomX = ((wPx - bottomW) / 2).coerceAtLeast(4)
        val topY = (hPx * 0.13f).toInt().coerceAtLeast(8)
        val hingeGap = (hPx * 0.11f).toInt().coerceAtLeast(9)
        val bottomY = (topY + screenH + hingeGap).coerceAtMost(hPx - screenH - 14)

        val topRect = remember(wPx, hPx) { Rect(topX, topY, effectiveTopW, screenH) }
        val bottomRect = remember(wPx, hPx) { Rect(bottomX, bottomY, bottomW, screenH) }

        // Mock lit 3DS game screens visible through the exact Cutout holes
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topBg = Brush.verticalGradient(
                colors = listOf(Color(0xFF0F2B46), Color(0xFF1D4E89), Color(0xFF38BDF8)),
                startY = topRect.y.toFloat(),
                endY = topRect.bottom.toFloat(),
            )
            drawRect(
                brush = topBg,
                topLeft = Offset(topRect.x.toFloat(), topRect.y.toFloat()),
                size = androidx.compose.ui.geometry.Size(topRect.width.toFloat(), topRect.height.toFloat()),
            )
            val botBg = Brush.verticalGradient(
                colors = listOf(Color(0xFF111827), Color(0xFF1E293B), Color(0xFF0F172A)),
                startY = bottomRect.y.toFloat(),
                endY = bottomRect.bottom.toFloat(),
            )
            drawRect(
                brush = botBg,
                topLeft = Offset(bottomRect.x.toFloat(), bottomRect.y.toFloat()),
                size = androidx.compose.ui.geometry.Size(bottomRect.width.toFloat(), bottomRect.height.toFloat()),
            )
        }

        // Real 3D console chassis rendered with the exact ConsoleSkinFullFrame engine
        ConsoleSkinFullFrame(
            skinTheme = theme,
            topScreenRect = topRect,
            bottomScreenRect = bottomRect,
            overrideTheme = true,
            brightnessOverride = brightnessPercent,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
