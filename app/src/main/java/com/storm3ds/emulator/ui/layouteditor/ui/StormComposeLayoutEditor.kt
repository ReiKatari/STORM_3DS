package com.storm3ds.emulator.ui.layouteditor.ui

import android.content.SharedPreferences
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Undo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storm3ds.emulator.R
import com.storm3ds.emulator.domain.model.Rect
import com.storm3ds.emulator.domain.model.layout.LayoutComponent
import com.storm3ds.emulator.domain.model.layout.PositionedLayoutComponent
import com.storm3ds.emulator.ui.common.StormHintTrigger
import com.storm3ds.emulator.ui.common.UnifiedBackButton
import com.storm3ds.emulator.ui.common.views.ButtonThemeManager
import com.storm3ds.emulator.ui.emulator.ui.DpadStyle
import com.storm3ds.emulator.ui.emulator.ui.StormComposeCStick
import com.storm3ds.emulator.ui.emulator.ui.StormComposeCirclePad
import com.storm3ds.emulator.ui.emulator.ui.StormComposeDepth3dSlider
import com.storm3ds.emulator.ui.emulator.ui.StormConcaveCircleButton
import com.storm3ds.emulator.ui.emulator.ui.StormModern3DDpad
import com.storm3ds.emulator.ui.emulator.ui.StormPillButton
import com.storm3ds.emulator.ui.emulator.ui.StormShoulderButton
import com.storm3ds.emulator.ui.layouteditor.LayoutEditorActivity.MenuOption
import com.storm3ds.emulator.ui.layouteditor.LayoutEditorViewModel
import com.storm3ds.emulator.ui.layouteditor.model.LayoutTarget
import com.storm3ds.emulator.ui.theme.LocalWatermelonColors
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.WatermelonMono
import java.util.UUID
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure Jetpack Compose Layout Editor backed by [LayoutEditorViewModel] and LayoutsRepository persistence.
 */
@Composable
fun StormComposeLayoutEditor(
    viewModel: LayoutEditorViewModel,
    prefs: SharedPreferences,
    onOpenBackgroundPicker: (LayoutTarget, UUID?) -> Unit,
    onSaveAndExit: (List<PositionedLayoutComponent>) -> Unit,
    onSaveAsNewAndExit: (List<PositionedLayoutComponent>) -> Unit,
    onExitWithoutSaving: () -> Unit,
    onEditorSizeChanged: (Int, Int) -> Unit,
    onLayoutChanged: (List<PositionedLayoutComponent>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWatermelonColors.current
    val density = LocalDensity.current
    val currentState by viewModel.currentLayout.collectAsState()
    val layoutConfig by viewModel.currentLayoutConfiguration.collectAsState()
    val bgProps by viewModel.mainScreenBackgroundProperties.collectAsState()

    val editableComponents = remember { mutableStateListOf<PositionedLayoutComponent>() }
    val undoStack = remember { mutableStateListOf<List<PositionedLayoutComponent>>() }
    var selectedComponent by remember { mutableStateOf<LayoutComponent?>(null) }
    var snapToGrid by remember { mutableStateOf(prefs.getBoolean("layout_editor_snap_to_grid", true)) }
    var showMenuDialog by remember { mutableStateOf(false) }
    var showPropertiesDialog by remember { mutableStateOf(false) }
    var showBackgroundDialog by remember { mutableStateOf(false) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    val resetToken = currentState?.layoutResetToken ?: -1L
    val orientationKey = currentState?.systemOrientation
    LaunchedEffect(resetToken, orientationKey) {
        val loaded = currentState?.layout?.mainScreenLayout?.components.orEmpty()
        if (loaded.isNotEmpty()) {
            editableComponents.clear()
            editableComponents.addAll(loaded)
            undoStack.clear()
            selectedComponent = null
        }
    }

    val palette = remember { ButtonThemeManager.paletteFor(ButtonThemeManager.currentStyle) }
    val dpadStyle = remember { DpadStyle.fromPreferences(prefs) }
    val gridStepPx = with(density) { 12.dp.toPx() }.coerceAtLeast(8f)

    BackHandler {
        when {
            showBackgroundDialog -> {
                viewModel.resetBackgroundProperties(LayoutTarget.MAIN_SCREEN)
                showBackgroundDialog = false
            }
            showPropertiesDialog -> showPropertiesDialog = false
            showMenuDialog -> showMenuDialog = false
            else -> onExitWithoutSaving()
        }
    }

    fun pushUndo() {
        undoStack.add(editableComponents.toList())
        if (undoStack.size > 30) undoStack.removeAt(0)
    }

    fun updateComponentRect(comp: LayoutComponent, nextRect: Rect) {
        val idx = editableComponents.indexOfFirst { it.component == comp }
        if (idx >= 0) {
            editableComponents[idx] = editableComponents[idx].copy(rect = nextRect)
            onLayoutChanged(editableComponents.toList())
        }
    }

    BackHandler { onExitWithoutSaving() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF070A12))
            .onSizeChanged { sz ->
                if (sz != canvasSize && sz.width > 0 && sz.height > 0) {
                    canvasSize = sz
                    onEditorSizeChanged(sz.width, sz.height)
                }
            },
    ) {
        // Optional snap grid overlay
        if (snapToGrid && canvasSize.width > 0 && canvasSize.height > 0) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = gridStepPx * 2f
                var x = step
                while (x < size.width) {
                    drawLine(Color.White.copy(alpha = 0.06f), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = step
                while (y < size.height) {
                    drawLine(Color.White.copy(alpha = 0.06f), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
            }
        }

        // Editable components canvas
        editableComponents.forEach { item ->
            val r = item.rect
            if (r.width <= 0 || r.height <= 0) return@forEach
            val isSelected = selectedComponent == item.component
            val wDp = with(density) { r.width.toDp() }
            val hDp = with(density) { r.height.toDp() }
            val wPx = r.width.toFloat()
            val hPx = r.height.toFloat()
            val borderCol = when {
                isSelected -> colors.green
                item.component.isScreen() -> Color(0x9938BDF8)
                else -> Color.White.copy(alpha = 0.35f)
            }

            Box(
                modifier = Modifier
                    .offset { IntOffset(r.x, r.y) }
                    .size(wDp, hDp)
                    .border(if (isSelected) 2.dp else 1.dp, borderCol, RoundedCornerShape(4.dp))
                    .pointerInput(item.component, snapToGrid, canvasSize) {
                        detectTapGestures {
                            selectedComponent = item.component
                        }
                    }
                    .pointerInput(item.component, snapToGrid, canvasSize) {
                        var dragAccumX = 0f
                        var dragAccumY = 0f
                        var startRect = r
                        detectDragGestures(
                            onDragStart = {
                                selectedComponent = item.component
                                val cur = editableComponents.firstOrNull { it.component == item.component } ?: item
                                startRect = cur.rect
                                dragAccumX = 0f
                                dragAccumY = 0f
                                pushUndo()
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragAccumX += dragAmount.x
                                dragAccumY += dragAmount.y
                                var nx = startRect.x + dragAccumX
                                var ny = startRect.y + dragAccumY
                                if (snapToGrid) {
                                    nx = (nx / gridStepPx).roundToInt() * gridStepPx
                                    ny = (ny / gridStepPx).roundToInt() * gridStepPx
                                }
                                val maxX = (canvasSize.width - startRect.width).coerceAtLeast(0)
                                val maxY = (canvasSize.height - startRect.height).coerceAtLeast(0)
                                updateComponentRect(
                                    item.component,
                                    Rect(nx.roundToInt().coerceIn(0, maxX), ny.roundToInt().coerceIn(0, maxY), startRect.width, startRect.height),
                                )
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                when (item.component) {
                    LayoutComponent.TOP_SCREEN, LayoutComponent.BOTTOM_SCREEN, LayoutComponent.HYBRID_SCREEN -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x66101B2D)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = when (item.component) {
                                    LayoutComponent.TOP_SCREEN -> "TOP SCREEN"
                                    LayoutComponent.BOTTOM_SCREEN -> "BOTTOM SCREEN"
                                    else -> "HYBRID"
                                },
                                color = Color(0xFF93C5FD),
                                fontFamily = WatermelonMono,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    LayoutComponent.DPAD, LayoutComponent.RIGHT_DPAD -> {
                        StormModern3DDpad(
                            center = Offset(wPx / 2f, hPx / 2f),
                            radius = min(wPx, hPx) * 0.44f,
                            palette = palette,
                            dpadStyle = if (item.component == LayoutComponent.RIGHT_DPAD) DpadStyle.CROSS else dpadStyle,
                            upPressed = false,
                            downPressed = false,
                            leftPressed = false,
                            rightPressed = false,
                        )
                    }
                    LayoutComponent.CIRCLE_PAD -> {
                        StormComposeCirclePad(sizePx = min(wPx, hPx), axisX = 0f, axisY = 0f, palette = palette)
                    }
                    LayoutComponent.C_STICK -> {
                        StormComposeCStick(sizePx = min(wPx, hPx), axisX = 0f, axisY = 0f, palette = palette)
                    }
                    LayoutComponent.SLIDER_3D_DEPTH -> {
                        StormComposeDepth3dSlider(widthPx = wPx, heightPx = hPx, depthPercent = 50, accent = Color(palette.accentGlow))
                    }
                    LayoutComponent.BUTTONS -> {
                        val btnR = min(wPx, hPx) * 0.17f
                        val off = min(wPx, hPx) * 0.28f
                        listOf(
                            "X" to Offset(wPx / 2f, hPx / 2f - off),
                            "Y" to Offset(wPx / 2f - off, hPx / 2f),
                            "B" to Offset(wPx / 2f, hPx / 2f + off),
                            "A" to Offset(wPx / 2f + off, hPx / 2f),
                        ).forEach { (lbl, c) ->
                            StormConcaveCircleButton(
                                label = lbl,
                                center = c,
                                radius = btnR,
                                topColor = Color(palette.thumbLight),
                                bottomColor = Color(palette.thumbDark),
                                borderGlow = Color(palette.accentGlow),
                                textColor = Color(palette.labelText),
                                pressed = false,
                            )
                        }
                    }
                    LayoutComponent.BUTTON_L, LayoutComponent.BUTTON_R, LayoutComponent.BUTTON_ZL, LayoutComponent.BUTTON_ZR -> {
                        StormShoulderButton(
                            label = item.component.name.removePrefix("BUTTON_"),
                            isLeft = item.component == LayoutComponent.BUTTON_L || item.component == LayoutComponent.BUTTON_ZL,
                            center = Offset(wPx / 2f, hPx / 2f),
                            widthPx = wPx,
                            heightPx = hPx,
                            topColor = Color(palette.thumbLight),
                            bottomColor = Color(palette.thumbDark),
                            borderGlow = Color(palette.accentGlow),
                            textColor = Color(palette.labelText),
                            pressed = false,
                        )
                    }
                    LayoutComponent.BUTTON_SELECT, LayoutComponent.BUTTON_START, LayoutComponent.BUTTON_HOME -> {
                        StormPillButton(
                            label = item.component.name.removePrefix("BUTTON_"),
                            center = Offset(wPx / 2f, hPx / 2f),
                            widthPx = wPx,
                            heightPx = hPx,
                            bgColor = Color(palette.housingBg),
                            borderColor = Color(palette.housingStroke),
                            glowColor = Color(palette.accentGlow),
                            textColor = Color(palette.labelText),
                            pressed = false,
                        )
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xB8111827)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = item.component.name.removePrefix("BUTTON_").take(4),
                                color = colors.text,
                                fontFamily = WatermelonMono,
                                fontSize = 8.sp,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Top Compose control bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .systemBarsPadding()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface.copy(alpha = 0.92f))
                    .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.layout_editor_compose_title),
                    color = colors.text,
                    fontFamily = SpaceGrotesk,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                StormHintTrigger(
                    title = stringResource(R.string.layout_editor_compose_title),
                    message = stringResource(R.string.layout_editor_compose_hint),
                )
                EditorIconChip(Icons.Filled.GridOn, active = snapToGrid) {
                    snapToGrid = !snapToGrid
                    prefs.edit().putBoolean("layout_editor_snap_to_grid", snapToGrid).apply()
                }
                EditorIconChip(Icons.Filled.Undo, active = undoStack.isNotEmpty()) {
                    if (undoStack.isNotEmpty()) {
                        val prev = undoStack.removeAt(undoStack.lastIndex)
                        editableComponents.clear()
                        editableComponents.addAll(prev)
                        onLayoutChanged(editableComponents.toList())
                    }
                }
                EditorIconChip(Icons.Filled.Menu, active = false) { showMenuDialog = true }
                EditorIconChip(Icons.Filled.Check, active = true) { onSaveAndExit(editableComponents.toList()) }
            }

            // Selected component resize slider panel
            val selComp = selectedComponent
            val selItem = editableComponents.firstOrNull { it.component == selComp }
            if (selComp != null && selItem != null) {
                var sizeScale by remember(selComp, selItem.rect.width) { mutableFloatStateOf(selItem.rect.width.toFloat()) }
                val minW = with(density) { 28.dp.toPx() }
                val maxW = (canvasSize.width.coerceAtLeast(320)).toFloat()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surface2.copy(alpha = 0.94f))
                        .border(1.dp, colors.green.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = selComp.name.removePrefix("BUTTON_"),
                        color = colors.green,
                        fontFamily = WatermelonMono,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(86.dp),
                    )
                    Slider(
                        value = sizeScale.coerceIn(minW, maxW),
                        onValueChange = { nextW ->
                            val ratio = selItem.rect.height.toFloat() / selItem.rect.width.coerceAtLeast(1).toFloat()
                            val newW = nextW.roundToInt().coerceAtLeast(minW.roundToInt())
                            val newH = (newW * ratio).roundToInt().coerceAtLeast(minW.roundToInt())
                            val maxX = (canvasSize.width - newW).coerceAtLeast(0)
                            val maxY = (canvasSize.height - newH).coerceAtLeast(0)
                            sizeScale = nextW
                            updateComponentRect(selComp, Rect(selItem.rect.x.coerceIn(0, maxX), selItem.rect.y.coerceIn(0, maxY), newW, newH))
                        },
                        valueRange = minW..maxW,
                        colors = SliderDefaults.colors(thumbColor = colors.green, activeTrackColor = colors.green),
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "${selItem.rect.width}x${selItem.rect.height}",
                        color = colors.text2,
                        fontFamily = WatermelonMono,
                        fontSize = 10.sp,
                    )
                }
            }
        }

        UnifiedBackButton(
            onClick = onExitWithoutSaving,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 8.dp),
        )
    }

    if (showMenuDialog) {
        LayoutEditorMenuDialog(
            snapToGrid = snapToGrid,
            canUndo = undoStack.isNotEmpty(),
            canSaveAsNew = viewModel.canSaveLayoutAsNew(),
            onToggleSnapToGrid = {
                snapToGrid = it
                prefs.edit().putBoolean("layout_editor_snap_to_grid", it).apply()
            },
            onDismiss = { showMenuDialog = false },
            onOptionSelected = { opt ->
                showMenuDialog = false
                when (opt) {
                    MenuOption.UNDO -> if (undoStack.isNotEmpty()) {
                        val prev = undoStack.removeAt(undoStack.lastIndex)
                        editableComponents.clear()
                        editableComponents.addAll(prev)
                        onLayoutChanged(editableComponents.toList())
                    }
                    MenuOption.PROPERTIES -> showPropertiesDialog = true
                    MenuOption.BACKGROUNDS -> showBackgroundDialog = true
                    MenuOption.REVERT -> viewModel.revertLayoutChanges()
                    MenuOption.RESET -> viewModel.resetLayout()
                    MenuOption.SAVE_AS_NEW -> onSaveAsNewAndExit(editableComponents.toList())
                    MenuOption.SAVE_AND_EXIT -> onSaveAndExit(editableComponents.toList())
                    MenuOption.EXIT_WITHOUT_SAVING -> onExitWithoutSaving()
                    else -> Unit
                }
            },
        )
    }

    if (showPropertiesDialog && layoutConfig != null) {
        LayoutPropertiesDialog(
            layoutConfiguration = layoutConfig!!,
            onDismiss = { showPropertiesDialog = false },
            onSave = { name, orientation, useCustomOpacity, opacity ->
                viewModel.savePropertiesToCurrentConfiguration(name, orientation, useCustomOpacity, opacity)
                showPropertiesDialog = false
            },
        )
    }

    if (showBackgroundDialog && bgProps != null) {
        LayoutBackgroundDialog(
            backgroundId = bgProps!!.backgroundId,
            backgroundMode = bgProps!!.backgroundMode,
            loadBackgroundName = { id -> viewModel.getBackgroundName(id) },
            onOpenBackgroundPicker = { onOpenBackgroundPicker(LayoutTarget.MAIN_SCREEN, bgProps!!.backgroundId) },
            onBackgroundModeUpdate = { viewModel.setBackgroundPropertiesBackgroundMode(LayoutTarget.MAIN_SCREEN, it) },
            onDismiss = {
                viewModel.resetBackgroundProperties(LayoutTarget.MAIN_SCREEN)
                showBackgroundDialog = false
            },
            onSave = {
                viewModel.saveBackgroundToCurrentConfiguration(LayoutTarget.MAIN_SCREEN)
                showBackgroundDialog = false
            },
        )
    }
}

@Composable
private fun EditorIconChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalWatermelonColors.current
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) colors.greenDim else colors.surface2)
            .border(1.dp, if (active) colors.green else colors.line, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (active) colors.green else colors.text2,
            modifier = Modifier.size(18.dp),
        )
    }
}
