package com.storm3ds.emulator.ui.emulator.bezel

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
import androidx.compose.material.icons.filled.CropLandscape
import androidx.compose.material.icons.filled.CropPortrait
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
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

const val CONSOLE_BEZEL_OFF_KEY = "__off__"

private enum class BezelPickerFilter(val labelRes: Int?, val rawLabel: String?) {
    ALL(R.string.bezel_filter_all, null),
    AUTO(R.string.bezel_filter_auto, null),
    THREEDS(null, "Nintendo 3DS"),
    NEW_THREEDS(null, "New Nintendo 3DS"),
    TWODS(null, "Nintendo 2DS"),
    NEW_TWODS_XL(null, "New Nintendo 2DS XL"),
    VIRTUAL_BOY(null, "Nintendo Virtual Boy"),
}

fun showConsoleBezelPickerDialog(
    context: Context,
    selectedValue: String?,
    opacityPercent: Int = 100,
    isBezelEnabled: Boolean = false,
    customImageUri: String? = null,
    onSelect: (String) -> Unit,
): Dialog {
    val entries = context.resources.getStringArray(R.array.video_bezel_style_options)
    val values = context.resources.getStringArray(R.array.video_bezel_style_values)
    val pairs = listOf(CONSOLE_BEZEL_OFF_KEY to context.getString(R.string.off)) +
        values.indices.map { i -> values[i] to entries.getOrElse(i) { values[i] } }
    val title = context.getString(R.string.bezel_picker_title)
    val subtitle = context.getString(R.string.bezel_picker_subtitle)

    return showSettingsComposeDialog(context) { dismiss ->
        ConsoleBezelPickerDialogContent(
            title = title,
            subtitle = subtitle,
            bezels = pairs,
            selectedValue = selectedValue ?: "auto_system",
            isBezelEnabled = isBezelEnabled,
            opacityPercent = opacityPercent.coerceIn(30, 100),
            customImageUri = customImageUri,
            onSelect = { key ->
                onSelect(key)
                dismiss()
            },
            onDismiss = dismiss,
        )
    }
}

@Composable
private fun ConsoleBezelPickerDialogContent(
    title: String,
    subtitle: String,
    bezels: List<Pair<String, String>>,
    selectedValue: String,
    isBezelEnabled: Boolean,
    opacityPercent: Int,
    customImageUri: String?,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalWatermelonColors.current
    var activeFilter by remember { mutableStateOf(BezelPickerFilter.ALL) }
    var previewLandscape by remember { mutableStateOf(true) }

    val filteredBezels = remember(bezels, activeFilter) {
        bezels.filter { (key, _) ->
            if (key == CONSOLE_BEZEL_OFF_KEY) return@filter true
            val style = ConsoleBezelStyle.fromKey(key)
            when (activeFilter) {
                BezelPickerFilter.ALL -> true
                BezelPickerFilter.AUTO -> style == ConsoleBezelStyle.AUTO_SYSTEM || style == ConsoleBezelStyle.CUSTOM_PNG
                BezelPickerFilter.THREEDS -> style.system == BezelSystem.THREEDS
                BezelPickerFilter.NEW_THREEDS -> style.system == BezelSystem.NEW_THREEDS
                BezelPickerFilter.TWODS -> style.system == BezelSystem.TWODS
                BezelPickerFilter.NEW_TWODS_XL -> style.system == BezelSystem.NEW_TWODS_XL
                BezelPickerFilter.VIRTUAL_BOY -> style.system == BezelSystem.VIRTUAL_BOY
            }
        }
    }

    SettingsDialogScaffold(
        title = title,
        subtitle = subtitle,
        icon = Icons.Filled.PhotoLibrary,
        onDismiss = onDismiss,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Orientation preview toggle (Horizontal / Vertical live adaptation preview)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OrientationTogglePill(
                    label = stringResource(R.string.bezel_preview_landscape),
                    icon = Icons.Filled.CropLandscape,
                    selected = previewLandscape,
                    onClick = { previewLandscape = true },
                    modifier = Modifier.weight(1f),
                )
                OrientationTogglePill(
                    label = stringResource(R.string.bezel_preview_portrait),
                    icon = Icons.Filled.CropPortrait,
                    selected = !previewLandscape,
                    onClick = { previewLandscape = false },
                    modifier = Modifier.weight(1f),
                )
            }

            // Per-system filter chips (All strictly first)
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(BezelPickerFilter.entries, key = { it.name }) { filter ->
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
                    .heightIn(max = 460.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(filteredBezels, key = { _, pair -> pair.first }) { _, (bezelKey, bezelTitle) ->
                    val isOffCard = bezelKey == CONSOLE_BEZEL_OFF_KEY
                    val isSelected = if (isOffCard) {
                        !isBezelEnabled
                    } else {
                        isBezelEnabled && bezelKey.equals(selectedValue, ignoreCase = true)
                    }
                    val style = remember(bezelKey) {
                        if (isOffCard) ConsoleBezelStyle.AUTO_SYSTEM else ConsoleBezelStyle.fromKey(bezelKey)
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
                            .clickable { onSelect(bezelKey) }
                            .padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(if (previewLandscape) 1.55f else 0.76f)
                                .clip(RoundedCornerShape(10.dp))
                                .border(0.8.dp, colors.line.copy(alpha = 0.7f), RoundedCornerShape(10.dp)),
                        ) {
                            when {
                                isOffCard -> {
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
                                            modifier = Modifier.size(32.dp),
                                        )
                                    }
                                }
                                style == ConsoleBezelStyle.CUSTOM_PNG && customImageUri.isNullOrBlank() -> {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(colors.bg),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Image,
                                            contentDescription = null,
                                            tint = colors.green,
                                            modifier = Modifier.size(32.dp),
                                        )
                                    }
                                }
                                else -> {
                                    BezelMiniPreviewCanvas(
                                        style = style,
                                        previewLandscape = previewLandscape,
                                        opacityPercent = opacityPercent,
                                        customImageUri = customImageUri,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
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
                            text = bezelTitle,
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
private fun OrientationTogglePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWatermelonColors.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.green.copy(alpha = 0.16f) else colors.surface2)
            .border(1.dp, if (selected) colors.green else colors.line, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.green else colors.text2,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            color = if (selected) colors.green else colors.text2,
            fontFamily = SpaceGrotesk,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BezelMiniPreviewCanvas(
    style: ConsoleBezelStyle,
    previewLandscape: Boolean,
    opacityPercent: Int,
    customImageUri: String?,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val previewSystem = style.system ?: BezelSystem.THREEDS
    val isVb = (previewSystem == BezelSystem.VIRTUAL_BOY)

    BoxWithConstraints(modifier = modifier) {
        val wPx = with(density) { maxWidth.toPx() }.toInt().coerceAtLeast(1)
        val hPx = with(density) { maxHeight.toPx() }.toInt().coerceAtLeast(1)

        val topRect: Rect
        val botRect: Rect?
        if (previewLandscape) {
            if (isVb) {
                val gw = (wPx * 0.52f).toInt().coerceAtLeast(16)
                val gh = (gw * 224f / 384f).toInt().coerceAtMost((hPx * 0.80f).toInt().coerceAtLeast(12))
                topRect = Rect((wPx - gw) / 2, (hPx - gh) / 2, gw, gh)
                botRect = null
            } else {
                val scrH = (hPx * 0.72f).toInt().coerceAtLeast(12)
                val tw = (scrH * 0.74f).toInt().coerceAtLeast(14)
                val bw = (scrH * 0.56f).toInt().coerceAtLeast(12)
                val gap = (wPx * 0.02f).toInt().coerceAtLeast(2)
                val totalW = tw + gap + bw
                val sx = ((wPx - totalW) / 2).coerceAtLeast(wPx / 5)
                val effScale = if (totalW > wPx * 0.56f) (wPx * 0.56f) / totalW else 1f
                val tW2 = (tw * effScale).toInt().coerceAtLeast(12)
                val bW2 = (bw * effScale).toInt().coerceAtLeast(10)
                val sH2 = (scrH * effScale).toInt().coerceAtLeast(10)
                val startX = (wPx - (tW2 + gap + bW2)) / 2
                val startY = (hPx - sH2) / 2
                topRect = Rect(startX, startY, tW2, sH2)
                botRect = Rect(startX + tW2 + gap, startY, bW2, sH2)
            }
        } else {
            if (isVb) {
                val gw = (wPx * 0.86f).toInt().coerceAtLeast(16)
                val gh = (gw * 224f / 384f).toInt().coerceAtLeast(12)
                topRect = Rect((wPx - gw) / 2, (hPx * 0.24f).toInt(), gw, gh)
                botRect = null
            } else {
                val tw = (wPx * 0.84f).toInt().coerceAtLeast(16)
                val th = (tw * 0.60f).toInt().coerceAtMost((hPx * 0.28f).toInt().coerceAtLeast(10))
                val bw = (th * 4f / 3f).toInt().coerceAtMost(tw)
                val topY = (hPx * 0.16f).toInt()
                val gap = (hPx * 0.06f).toInt().coerceAtLeast(4)
                topRect = Rect((wPx - tw) / 2, topY, tw, th)
                botRect = Rect((wPx - bw) / 2, topY + th + gap, bw, th)
            }
        }

        // Mock game screens visible through cutout
        Canvas(modifier = Modifier.fillMaxSize()) {
            val topColors = if (isVb) {
                listOf(Color(0xFF2B0308), Color(0xFF991B1B), Color(0xFFDC2626))
            } else {
                listOf(Color(0xFF0F2B46), Color(0xFF1D4E89), Color(0xFF38BDF8))
            }
            drawRect(
                brush = Brush.verticalGradient(topColors, startY = topRect.y.toFloat(), endY = topRect.bottom.toFloat()),
                topLeft = Offset(topRect.x.toFloat(), topRect.y.toFloat()),
                size = androidx.compose.ui.geometry.Size(topRect.width.toFloat(), topRect.height.toFloat()),
            )
            if (botRect != null) {
                drawRect(
                    brush = Brush.verticalGradient(
                        listOf(Color(0xFF111827), Color(0xFF1E293B), Color(0xFF0F172A)),
                        startY = botRect.y.toFloat(),
                        endY = botRect.bottom.toFloat(),
                    ),
                    topLeft = Offset(botRect.x.toFloat(), botRect.y.toFloat()),
                    size = androidx.compose.ui.geometry.Size(botRect.width.toFloat(), botRect.height.toFloat()),
                )
            }
        }

        ConsoleBezelFullFrame(
            bezelStyle = style,
            activeSystem = previewSystem,
            topScreenRect = topRect,
            bottomScreenRect = botRect,
            surfaceWidth = wPx,
            surfaceHeight = hPx,
            opacityPercent = opacityPercent,
            customImageUri = customImageUri,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
