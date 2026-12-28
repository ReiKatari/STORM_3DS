package com.storm3ds.emulator.ui.emulator.ui

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PhonelinkSetup
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VideogameAsset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.storm3ds.emulator.MelonEmulator
import com.storm3ds.emulator.R
import com.storm3ds.emulator.common.vibration.TouchVibrator
import com.storm3ds.emulator.domain.model.Input
import com.storm3ds.emulator.domain.model.Rect
import com.storm3ds.emulator.domain.model.layout.LayoutComponent
import com.storm3ds.emulator.domain.model.layout.PositionedLayoutComponent
import com.storm3ds.emulator.ui.common.views.ButtonColorStyle
import com.storm3ds.emulator.ui.common.views.ButtonThemeManager
import com.storm3ds.emulator.ui.emulator.input.IInputListener
import com.storm3ds.emulator.ui.emulator.input.SpeedHotkeyGestureController
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

@Immutable
data class StormComposeOverlayState(
    val components: List<PositionedLayoutComponent> = emptyList(),
    val hiddenComponents: Set<LayoutComponent> = emptySet(),
    val toggleStates: Map<LayoutComponent, Boolean> = emptyMap(),
    val baseAlpha: Float = 0.85f,
    val isLandscape: Boolean = false,
    val isHapticEnabled: Boolean = true,
    val buttonStyle: ButtonColorStyle = ButtonColorStyle.CYBER_CYAN,
    val dpadStyle: DpadStyle = DpadStyle.CROSS,
    val buttonSpread: Float = 1.0f,
    val buttonInnerScale: Float = 1.0f,
    val depth3dPercent: Int = 50,
    val areExtraButtonsVisible: Boolean = false,
    val activePlatform: String = "3ds",
    val fastForwardSpeedMultiplier: Float = -1.0f,
    val rewindSpeedMultiplier: Float = 1.0f,
    val revision: Int = 0,
)

private val PORTRAIT_DOCK_COMPONENTS = setOf(
    LayoutComponent.BUTTON_PAUSE,
    LayoutComponent.BUTTON_QUICK_SAVE,
    LayoutComponent.BUTTON_QUICK_LOAD,
    LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE,
    LayoutComponent.BUTTON_REWIND,
    LayoutComponent.BUTTON_SCREENSHOT,
    LayoutComponent.BUTTON_SWAP_SCREENS,
    LayoutComponent.BUTTON_TOGGLE_ANALOG_STICK,
    LayoutComponent.BUTTON_WALKTHROUGH,
    LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS,
)

/**
 * Full Jetpack Compose virtual gamepad overlay for STORM 3DS.
 * Leaves TOP_SCREEN, BOTTOM_SCREEN, and HYBRID_SCREEN strictly uncovered by touch-consuming boxes
 * so 3DS dual-screen touch/stylus passthrough continues to reach RuntimeLayoutView directly.
 */
@Composable
fun StormComposeGamepadOverlay(
    state: StormComposeOverlayState,
    systemInputHandler: IInputListener?,
    frontendInputHandler: IInputListener?,
    touchVibrator: TouchVibrator?,
    prefs: SharedPreferences,
    onQuickSlotCarouselRequested: (() -> Unit)? = null,
    onRewindSpeedWheelRequested: (() -> Unit)? = null,
    onFastForwardSpeedWheelRequested: (() -> Unit)? = null,
    onSetFastForwardActive: ((Boolean) -> Unit)? = null,
    onSetRewindActive: ((Boolean) -> Unit)? = null,
    onWalkthroughRequested: (() -> Unit)? = null,
    onCirclePadAxisChanged: ((Float, Float) -> Unit)? = null,
    onCStickAxisChanged: ((Float, Float) -> Unit)? = null,
    onDepth3dChanged: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val palette = remember(state.buttonStyle) { ButtonThemeManager.paletteFor(state.buttonStyle) }
    val density = LocalDensity.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val activeInputs = remember { mutableStateMapOf<LayoutComponent, Set<Input>>() }
    var circleAxis by remember { mutableStateOf(Offset.Zero) }
    var cStickAxis by remember { mutableStateOf(Offset.Zero) }
    var localDepth by remember(state.depth3dPercent) { mutableIntStateOf(state.depth3dPercent.coerceIn(0, 100)) }
    var floatingActive by remember { mutableStateOf(false) }
    var floatingOrigin by remember { mutableStateOf(Offset.Zero) }
    var floatingThumb by remember { mutableStateOf(Offset.Zero) }
    var buttonGlowAlpha by remember { mutableFloatStateOf(state.baseAlpha) }
    buttonGlowAlpha = state.baseAlpha

    val isFastForwardLatched by rememberUpdatedState(state.toggleStates[LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE] == true)
    val isRewindLatched by rememberUpdatedState(state.toggleStates[LayoutComponent.BUTTON_REWIND] == true)
    val latestSetFf by rememberUpdatedState(onSetFastForwardActive)
    val latestFfWheel by rememberUpdatedState(onFastForwardSpeedWheelRequested)
    val latestSetRw by rememberUpdatedState(onSetRewindActive)
    val latestRwWheel by rememberUpdatedState(onRewindSpeedWheelRequested)

    val ffGestureController = remember(frontendInputHandler) {
        SpeedHotkeyGestureController(
            isCurrentlyActive = { isFastForwardLatched },
            onSetActive = { active ->
                val cb = latestSetFf
                if (cb != null) {
                    cb(active)
                } else if (active != isFastForwardLatched) {
                    frontendInputHandler?.onKeyPress(Input.FAST_FORWARD)
                    frontendInputHandler?.onKeyReleased(Input.FAST_FORWARD)
                }
            },
            onOpenRadialWheel = { latestFfWheel?.invoke() },
        )
    }
    val rwGestureController = remember(frontendInputHandler) {
        SpeedHotkeyGestureController(
            isCurrentlyActive = { isRewindLatched },
            onSetActive = { active ->
                val cb = latestSetRw
                if (cb != null) {
                    cb(active)
                } else if (active) {
                    frontendInputHandler?.onKeyPress(Input.REWIND)
                } else {
                    frontendInputHandler?.onKeyReleased(Input.REWIND)
                }
            },
            onOpenRadialWheel = { latestRwWheel?.invoke() },
            immediateHold = true,
        )
    }
    DisposableEffect(ffGestureController, rwGestureController) {
        onDispose {
            ffGestureController.onCancel()
            rwGestureController.onCancel()
        }
    }

    val isVirtualBoy = state.activePlatform.equals("virtual_boy", ignoreCase = true)
    val visibleControls = remember(state.components, state.hiddenComponents, state.areExtraButtonsVisible, isVirtualBoy, state.isLandscape) {
        var portraitDockCount = 0
        state.components.filter { item ->
            if (item.component.isScreen() || item.rect.width <= 0 || item.rect.height <= 0 ||
                item.component in state.hiddenComponents ||
                (isVirtualBoy && item.component == LayoutComponent.BUTTON_SWAP_SCREENS)
            ) {
                false
            } else if (!state.isLandscape && item.component in PORTRAIT_DOCK_COMPONENTS) {
                if (portraitDockCount < 8) {
                    portraitDockCount++
                    true
                } else {
                    false
                }
            } else {
                true
            }
        }
    }

    val triggerHaptic: () -> Unit = {
        if (state.isHapticEnabled && touchVibrator?.supportsVibration() == true) {
            runCatching { touchVibrator.performTouchHapticFeedback() }
        }
    }

    // Canonical 48dp PortraitDockBar backdrop directly below screen with subtle top & bottom crimson hairlines
    val portraitDockBounds = remember(visibleControls, state.isLandscape) {
        if (state.isLandscape) {
            null
        } else {
            val dockItems = visibleControls.filter { it.component in PORTRAIT_DOCK_COMPONENTS }.take(8)
            if (dockItems.isEmpty()) {
                null
            } else {
                val minItemTop = dockItems.minOf { it.rect.y }
                val maxItemBot = dockItems.maxOf { it.rect.bottom }
                val centerY = (minItemTop + maxItemBot) / 2
                val dockPx = with(density) { 48.dp.roundToPx() }.coerceAtLeast(maxItemBot - minItemTop + 8)
                val top = (centerY - dockPx / 2).coerceAtLeast(0)
                Rect(0, top, 1, dockPx)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        if (!state.isLandscape && portraitDockBounds != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(0, portraitDockBounds.y) }
                    .height(with(density) { portraitDockBounds.height.toDp() })
                    .background(Color(0xEB0B0F1A))
                    .drawBehind {
                        val stroke = 0.8.dp.toPx()
                        val hairline = Color(0xFFEF4444).copy(alpha = 0.28f)
                        drawLine(hairline, Offset(0f, stroke * 0.5f), Offset(size.width, stroke * 0.5f), strokeWidth = stroke)
                        drawLine(hairline, Offset(0f, size.height - stroke * 0.5f), Offset(size.width, size.height - stroke * 0.5f), strokeWidth = stroke)
                    },
            )
        }

        visibleControls.forEach { item ->
            val comp = item.component
            val r = item.rect
            val wPx = r.width.toFloat()
            val hPx = r.height.toFloat()
            val cx = r.x + wPx / 2f
            val cy = r.y + hPx / 2f
            val isPressed = activeInputs[comp]?.isNotEmpty() == true
            val compAlpha = if (comp == LayoutComponent.BUTTON_PAUSE || comp == LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS) {
                buttonGlowAlpha.coerceAtLeast(0.75f)
            } else {
                buttonGlowAlpha
            }

            when (comp) {
                LayoutComponent.DPAD, LayoutComponent.RIGHT_DPAD -> {
                    val isRight = comp == LayoutComponent.RIGHT_DPAD
                    val topIn = if (isRight) Input.VB_R_UP else Input.UP
                    val botIn = if (isRight) Input.VB_R_DOWN else Input.DOWN
                    val leftIn = if (isRight) Input.VB_R_LEFT else Input.LEFT
                    val rightIn = if (isRight) Input.VB_R_RIGHT else Input.RIGHT
                    val pressedSet = activeInputs[comp].orEmpty()
                    val style = if (isRight) DpadStyle.CROSS else state.dpadStyle

                    StormModern3DDpad(
                        center = Offset(cx, cy),
                        radius = min(wPx, hPx) * 0.46f,
                        palette = palette,
                        dpadStyle = style,
                        upPressed = topIn in pressedSet,
                        downPressed = botIn in pressedSet,
                        leftPressed = leftIn in pressedSet,
                        rightPressed = rightIn in pressedSet,
                        floatingActive = !isRight && floatingActive,
                        floatingOrigin = if (isRight) Offset.Zero else floatingOrigin + Offset(r.x.toFloat(), r.y.toFloat()),
                        floatingThumb = if (isRight) Offset.Zero else floatingThumb + Offset(r.x.toFloat(), r.y.toFloat()),
                    )

                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.x, r.y) }
                            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                            .pointerInput(comp, style, systemInputHandler) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val origin = if (style == DpadStyle.FLOATING) down.position else Offset(wPx / 2f, hPx / 2f)
                                    if (!isRight && style == DpadStyle.FLOATING) {
                                        floatingActive = true
                                        floatingOrigin = origin
                                        floatingThumb = down.position
                                    }
                                    var prev = emptySet<Input>()
                                    fun emit(next: Set<Input>) {
                                        prev.filterNot { it in next }.forEach { systemInputHandler?.onKeyReleased(it) }
                                        val added = next.filterNot { it in prev }
                                        added.forEach { systemInputHandler?.onKeyPress(it) }
                                        if (added.isNotEmpty()) triggerHaptic()
                                        prev = next
                                        activeInputs[comp] = next
                                    }
                                    emit(resolveDpadInputsForTouch(down.position, origin, wPx * 0.10f, topIn, botIn, leftIn, rightIn))
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val pressedPtrs = event.changes.filter { it.pressed }
                                        if (pressedPtrs.isEmpty()) break
                                        val next = mutableSetOf<Input>()
                                        pressedPtrs.forEachIndexed { idx, ch ->
                                            if (!isRight && style == DpadStyle.FLOATING && idx == 0) {
                                                floatingThumb = ch.position
                                            }
                                            next.addAll(resolveDpadInputsForTouch(ch.position, origin, wPx * 0.10f, topIn, botIn, leftIn, rightIn))
                                        }
                                        emit(next)
                                    }
                                    emit(emptySet())
                                    if (!isRight && style == DpadStyle.FLOATING) {
                                        floatingActive = false
                                    }
                                }
                            },
                    )
                }

                LayoutComponent.CIRCLE_PAD -> {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.x, r.y) }
                            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                            .pointerInput(comp) {
                                val c = Offset(wPx / 2f, hPx / 2f)
                                val outerR = min(wPx, hPx) * 0.44f
                                val thumbR = min(wPx, hPx) * 0.25f
                                val maxTravel = (outerR - thumbR * 0.85f).coerceAtLeast(1f)
                                val sendAxis: (Float, Float) -> Unit = { x, y ->
                                    circleAxis = Offset(x, y)
                                    if (onCirclePadAxisChanged != null) onCirclePadAxisChanged(x, y)
                                    else MelonEmulator.setCirclePadAxis(x, y)
                                }
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    fun applyPos(p: Offset) {
                                        val dx = p.x - c.x
                                        val dy = p.y - c.y
                                        val dist = hypot(dx, dy)
                                        val norm = (dist / maxTravel).coerceIn(0f, 1f)
                                        if (norm <= 0.035f || dist <= 0.001f) sendAxis(0f, 0f)
                                        else {
                                            val scaled = ((norm - 0.035f) / 0.965f).coerceIn(0f, 1f)
                                            sendAxis(dx / dist * scaled, dy / dist * scaled)
                                        }
                                    }
                                    applyPos(down.position)
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val p = ev.changes.firstOrNull { it.pressed } ?: break
                                        applyPos(p.position)
                                    }
                                    sendAxis(0f, 0f)
                                }
                            },
                    ) {
                        StormComposeCirclePad(
                            sizePx = min(wPx, hPx),
                            axisX = circleAxis.x,
                            axisY = circleAxis.y,
                            palette = palette,
                        )
                    }
                }

                LayoutComponent.C_STICK -> {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.x, r.y) }
                            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                            .pointerInput(comp) {
                                val c = Offset(wPx / 2f, hPx / 2f)
                                val bezelR = min(wPx, hPx) * 0.44f
                                val nubR = min(wPx, hPx) * 0.25f
                                val maxTravel = ((bezelR - nubR * 0.85f) * 1.45f).coerceAtLeast(1f)
                                val sendAxis: (Float, Float) -> Unit = { x, y ->
                                    cStickAxis = Offset(x, y)
                                    if (onCStickAxisChanged != null) onCStickAxisChanged(x, y)
                                    else MelonEmulator.setCStickAxis(x, y)
                                }
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    fun applyPos(p: Offset) {
                                        val dx = p.x - c.x
                                        val dy = p.y - c.y
                                        val dist = hypot(dx, dy)
                                        val norm = (dist / maxTravel).coerceIn(0f, 1f)
                                        if (norm <= 0.035f || dist <= 0.001f) sendAxis(0f, 0f)
                                        else {
                                            val scaled = ((norm - 0.035f) / 0.965f).coerceIn(0f, 1f)
                                            sendAxis(dx / dist * scaled, dy / dist * scaled)
                                        }
                                    }
                                    applyPos(down.position)
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val p = ev.changes.firstOrNull { it.pressed } ?: break
                                        applyPos(p.position)
                                    }
                                    sendAxis(0f, 0f)
                                }
                            },
                    ) {
                        StormComposeCStick(
                            sizePx = min(wPx, hPx),
                            axisX = cStickAxis.x,
                            axisY = cStickAxis.y,
                            palette = palette,
                        )
                    }
                }

                LayoutComponent.SLIDER_3D_DEPTH -> {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.x, r.y) }
                            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                            .pointerInput(comp) {
                                fun applyY(y: Float) {
                                    val pct = ((1f - (y / hPx).coerceIn(0f, 1f)) * 100f).roundToInt().coerceIn(0, 100)
                                    localDepth = pct
                                    if (onDepth3dChanged != null) onDepth3dChanged(pct)
                                    else {
                                        MelonEmulator.setVulkanDepth3DStrength(pct)
                                        prefs.edit()
                                            .putInt("3ds_depth_factor", pct)
                                            .putString("video_vulkan_3d_depth_strength", pct.toString())
                                            .apply()
                                    }
                                }
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    applyY(down.position.y)
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val p = ev.changes.firstOrNull { it.pressed } ?: break
                                        applyY(p.position.y)
                                    }
                                }
                            },
                    ) {
                        StormComposeDepth3dSlider(
                            widthPx = wPx,
                            heightPx = hPx,
                            depthPercent = localDepth,
                            accent = Color(palette.accentGlow),
                        )
                    }
                }

                LayoutComponent.BUTTONS -> {
                    val size = min(wPx, hPx)
                    val maxExtent = 0.290f * state.buttonSpread + 0.188f * state.buttonInnerScale
                    val autoScale = if (maxExtent > 0.485f) 0.485f / maxExtent else 1f
                    val effSize = size * autoScale
                    val btnR = effSize * 0.188f * state.buttonInnerScale * 0.92f
                    val offsetPx = effSize * 0.290f * state.buttonSpread
                    val pressedSet = activeInputs[comp].orEmpty()

                    val specs = listOf(
                        Triple(Input.X, "X", Offset(cx, cy - offsetPx)),
                        Triple(Input.Y, "Y", Offset(cx - offsetPx, cy)),
                        Triple(Input.B, "B", Offset(cx, cy + offsetPx)),
                        Triple(Input.A, "A", Offset(cx + offsetPx, cy)),
                    )
                    specs.forEach { (input, label, pos) ->
                        val (topCol, botCol, glowCol) = resolveFaceColors(state.buttonStyle, input, palette.thumbLight, palette.thumbDark, palette.accentGlow)
                        StormConcaveCircleButton(
                            label = label,
                            center = pos,
                            radius = btnR,
                            topColor = topCol,
                            bottomColor = botCol,
                            borderGlow = glowCol,
                            textColor = Color(palette.labelText),
                            pressed = input in pressedSet,
                        )
                    }

                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.x, r.y) }
                            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                            .pointerInput(comp, systemInputHandler, state.buttonSpread, state.buttonInnerScale) {
                                val localC = Offset(wPx / 2f, hPx / 2f)
                                val centers = listOf(
                                    Input.X to Offset(localC.x, localC.y - offsetPx),
                                    Input.Y to Offset(localC.x - offsetPx, localC.y),
                                    Input.B to Offset(localC.x, localC.y + offsetPx),
                                    Input.A to Offset(localC.x + offsetPx, localC.y),
                                )
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    var prev = emptySet<Input>()
                                    fun resolveHits(pt: Offset): Set<Input> {
                                        val sorted = centers.map { it.first to hypot(pt.x - it.second.x, pt.y - it.second.y) }.sortedBy { it.second }
                                        val hitR = size * 0.24f
                                        val out = mutableSetOf<Input>()
                                        val first = sorted.first()
                                        if (first.second <= hitR * 1.55f) {
                                            out.add(first.first)
                                            sorted.drop(1).forEach { cand ->
                                                if (cand.second <= hitR * 1.45f && (cand.second - first.second) <= hitR * 0.70f) {
                                                    out.add(cand.first)
                                                }
                                            }
                                        }
                                        return out
                                    }
                                    fun emit(next: Set<Input>) {
                                        prev.filterNot { it in next }.forEach { systemInputHandler?.onKeyReleased(it) }
                                        val added = next.filterNot { it in prev }
                                        added.forEach { systemInputHandler?.onKeyPress(it) }
                                        if (added.isNotEmpty()) triggerHaptic()
                                        prev = next
                                        activeInputs[comp] = next
                                    }
                                    emit(resolveHits(down.position))
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val ptrs = ev.changes.filter { it.pressed }
                                        if (ptrs.isEmpty()) break
                                        val next = mutableSetOf<Input>()
                                        ptrs.forEach { next.addAll(resolveHits(it.position)) }
                                        emit(next)
                                    }
                                    emit(emptySet())
                                }
                            },
                    )
                }

                LayoutComponent.BUTTON_L,
                LayoutComponent.BUTTON_R,
                LayoutComponent.BUTTON_ZL,
                LayoutComponent.BUTTON_ZR -> {
                    val input = comp.matchingInputs.first()
                    val label = when (comp) {
                        LayoutComponent.BUTTON_L -> "L"
                        LayoutComponent.BUTTON_R -> "R"
                        LayoutComponent.BUTTON_ZL -> "ZL"
                        else -> "ZR"
                    }
                    val isLeft = comp == LayoutComponent.BUTTON_L || comp == LayoutComponent.BUTTON_ZL
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.x, r.y) }
                            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                            .pointerInput(comp, systemInputHandler) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    activeInputs[comp] = setOf(input)
                                    triggerHaptic()
                                    systemInputHandler?.onKeyPress(input)
                                    while (awaitPointerEvent().changes.any { it.pressed }) { /* hold */ }
                                    systemInputHandler?.onKeyReleased(input)
                                    activeInputs[comp] = emptySet()
                                }
                            },
                    ) {
                        StormShoulderButton(
                            label = label,
                            isLeft = isLeft,
                            center = Offset(wPx / 2f, hPx / 2f),
                            widthPx = wPx,
                            heightPx = hPx,
                            topColor = Color(palette.thumbLight),
                            bottomColor = Color(palette.thumbDark),
                            borderGlow = Color(palette.accentGlow),
                            textColor = Color(palette.labelText),
                            pressed = isPressed,
                        )
                    }
                }

                LayoutComponent.BUTTON_SELECT,
                LayoutComponent.BUTTON_START,
                LayoutComponent.BUTTON_HOME -> {
                    val input = comp.matchingInputs.first()
                    val label = when (comp) {
                        LayoutComponent.BUTTON_SELECT -> "SELECT"
                        LayoutComponent.BUTTON_START -> "START"
                        else -> "HOME"
                    }
                    val icon = if (comp == LayoutComponent.BUTTON_HOME && wPx < hPx * 1.2f) Icons.Filled.Home else null
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.x, r.y) }
                            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                            .pointerInput(comp, systemInputHandler) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    activeInputs[comp] = setOf(input)
                                    triggerHaptic()
                                    systemInputHandler?.onKeyPress(input)
                                    while (awaitPointerEvent().changes.any { it.pressed }) { /* hold */ }
                                    systemInputHandler?.onKeyReleased(input)
                                    activeInputs[comp] = emptySet()
                                }
                            },
                    ) {
                        StormPillButton(
                            label = label,
                            center = Offset(wPx / 2f, hPx / 2f),
                            widthPx = wPx,
                            heightPx = hPx,
                            bgColor = Color(palette.housingBg),
                            borderColor = Color(palette.housingStroke),
                            glowColor = Color(palette.accentGlow),
                            textColor = Color(palette.labelText),
                            pressed = isPressed,
                            overrideIcon = icon,
                        )
                    }
                }

                LayoutComponent.BUTTON_A,
                LayoutComponent.BUTTON_B,
                LayoutComponent.BUTTON_COMBO_1,
                LayoutComponent.BUTTON_COMBO_2 -> {
                    val input = comp.matchingInputs.first()
                    val label = when (comp) {
                        LayoutComponent.BUTTON_A -> "A"
                        LayoutComponent.BUTTON_B -> "B"
                        LayoutComponent.BUTTON_COMBO_1 -> "C1"
                        else -> "C2"
                    }
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.x, r.y) }
                            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                            .pointerInput(comp, systemInputHandler) {
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    activeInputs[comp] = setOf(input)
                                    triggerHaptic()
                                    systemInputHandler?.onKeyPress(input)
                                    while (awaitPointerEvent().changes.any { it.pressed }) { /* hold */ }
                                    systemInputHandler?.onKeyReleased(input)
                                    activeInputs[comp] = emptySet()
                                }
                            },
                    ) {
                        StormConcaveCircleButton(
                            label = label,
                            center = Offset(wPx / 2f, hPx / 2f),
                            radius = min(wPx, hPx) * 0.41f,
                            topColor = Color(palette.thumbLight),
                            bottomColor = Color(palette.thumbDark),
                            borderGlow = Color(palette.accentGlow),
                            textColor = Color(palette.labelText),
                            pressed = isPressed,
                        )
                    }
                }

                else -> {
                    val input = comp.matchingInputs.firstOrNull() ?: return@forEach
                    val isSystemComp = comp == LayoutComponent.BUTTON_HINGE
                    val handler = if (isSystemComp) systemInputHandler else frontendInputHandler
                    val isToggled = state.toggleStates[comp] == true
                    val isFfBtn = comp == LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE
                    val isRwBtn = comp == LayoutComponent.BUTTON_REWIND
                    val isSpeedToggle = isFfBtn || isRwBtn
                    val iconTint = hotkeyAccentFor(comp, isToggled)
                    val shape = CircleShape
                    val longPressSave = comp == LayoutComponent.BUTTON_QUICK_SAVE || comp == LayoutComponent.BUTTON_QUICK_LOAD
                    val speedBadge = when {
                        isFfBtn && (isToggled || kotlin.math.abs(state.fastForwardSpeedMultiplier - 1.0f) > 0.05f) ->
                            formatHotkeySpeedBadge(state.fastForwardSpeedMultiplier)
                        isRwBtn && isToggled ->
                            formatHotkeySpeedBadge(state.rewindSpeedMultiplier)
                        else -> null
                    }
                    val a11yDesc = stringResource(hotkeyContentDescResFor(comp))
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(r.x, r.y) }
                            .size(with(density) { wPx.toDp() }, with(density) { hPx.toDp() })
                            .pointerInput(comp, handler, ffGestureController, rwGestureController, onWalkthroughRequested) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    activeInputs[comp] = setOf(input)
                                    triggerHaptic()
                                    if (isFfBtn) {
                                        ffGestureController.onPressDown()
                                        val up = waitForUpOrCancellation()
                                        if (up != null) {
                                            up.consume()
                                            ffGestureController.onPressUp()
                                        } else {
                                            ffGestureController.onCancel()
                                        }
                                        activeInputs[comp] = emptySet()
                                    } else if (isRwBtn) {
                                        rwGestureController.onPressDown()
                                        val up = waitForUpOrCancellation()
                                        if (up != null) {
                                            up.consume()
                                            rwGestureController.onPressUp()
                                        } else {
                                            rwGestureController.onCancel()
                                        }
                                        activeInputs[comp] = emptySet()
                                    } else {
                                        var longFired = false
                                        val lpTask = if (longPressSave && onQuickSlotCarouselRequested != null) {
                                            Runnable {
                                                longFired = true
                                                onQuickSlotCarouselRequested()
                                            }.also { mainHandler.postDelayed(it, 550L) }
                                        } else {
                                            null
                                        }
                                        if (comp == LayoutComponent.BUTTON_WALKTHROUGH && onWalkthroughRequested != null) {
                                            val up = waitForUpOrCancellation()
                                            lpTask?.let { mainHandler.removeCallbacks(it) }
                                            if (up != null) {
                                                up.consume()
                                                onWalkthroughRequested()
                                            }
                                            activeInputs[comp] = emptySet()
                                        } else {
                                            handler?.onKeyPress(input)
                                            val up = waitForUpOrCancellation()
                                            lpTask?.let { mainHandler.removeCallbacks(it) }
                                            if (!longFired && up != null) {
                                                up.consume()
                                                handler?.onKeyReleased(input)
                                            }
                                            activeInputs[comp] = emptySet()
                                        }
                                    }
                                }
                            },
                    ) {
                        StormQuickHotkeyButton(
                            icon = hotkeyIconFor(comp, isToggled),
                            contentDescription = a11yDesc,
                            sizeWPx = wPx,
                            sizeHPx = hPx,
                            accent = iconTint,
                            borderGlow = if (comp == LayoutComponent.BUTTON_REWIND && isToggled) Color(0xFF00E5FF) else Color(0xFFEF4444),
                            active = isToggled,
                            pressed = isPressed,
                            alpha = compAlpha,
                            shape = shape,
                            pulseWhenActive = isSpeedToggle,
                            speedBadgeText = speedBadge,
                        )
                    }
                }
            }
        }
    }
}

private fun formatHotkeySpeedBadge(mult: Float): String {
    if (mult < 0f || mult >= 15.5f) return "MAX"
    val rounded = mult.toInt()
    return if (kotlin.math.abs(mult - rounded.toFloat()) < 0.05f) "${rounded}X" else "${mult}X"
}

private fun hotkeyContentDescResFor(comp: LayoutComponent): Int = when (comp) {
    LayoutComponent.BUTTON_PAUSE -> R.string.a11y_hotkey_menu
    LayoutComponent.BUTTON_QUICK_SAVE -> R.string.a11y_hotkey_save
    LayoutComponent.BUTTON_QUICK_LOAD -> R.string.a11y_hotkey_load
    LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE -> R.string.a11y_hotkey_ff
    LayoutComponent.BUTTON_REWIND -> R.string.a11y_hotkey_rewind
    LayoutComponent.BUTTON_SCREENSHOT -> R.string.a11y_hotkey_screenshot
    LayoutComponent.BUTTON_SWAP_SCREENS -> R.string.a11y_hotkey_swap
    LayoutComponent.BUTTON_TOGGLE_ANALOG_STICK -> R.string.a11y_hotkey_mode
    LayoutComponent.BUTTON_WALKTHROUGH -> R.string.storm_walkthrough_title
    LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS -> R.string.input_toggle_extra_buttons
    LayoutComponent.BUTTON_MICROPHONE_TOGGLE -> R.string.input_microphone
    LayoutComponent.BUTTON_HINGE -> R.string.input_lid
    LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT -> R.string.input_toggle_soft_input
    LayoutComponent.BUTTON_LOCK_ROTATION -> R.string.input_lock_rotation
    LayoutComponent.BUTTON_RESET -> R.string.reset
    LayoutComponent.BUTTON_TRANSLATE -> R.string.button_translate
    else -> R.string.app_name
}

private fun hotkeyIconFor(comp: LayoutComponent, toggled: Boolean): ImageVector = when (comp) {
    LayoutComponent.BUTTON_PAUSE -> Icons.Filled.Menu
    LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE -> Icons.Filled.FastForward
    LayoutComponent.BUTTON_REWIND -> Icons.Filled.History
    LayoutComponent.BUTTON_QUICK_SAVE -> Icons.Filled.Save
    LayoutComponent.BUTTON_QUICK_LOAD -> Icons.Filled.Upload
    LayoutComponent.BUTTON_SCREENSHOT -> Icons.Filled.CameraAlt
    LayoutComponent.BUTTON_SWAP_SCREENS -> Icons.Filled.SwapVert
    LayoutComponent.BUTTON_TOGGLE_ANALOG_STICK -> Icons.Filled.SportsEsports
    LayoutComponent.BUTTON_WALKTHROUGH -> Icons.Filled.List
    LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS -> Icons.Filled.MoreHoriz
    LayoutComponent.BUTTON_MICROPHONE_TOGGLE -> if (toggled) Icons.Filled.Mic else Icons.Filled.MicOff
    LayoutComponent.BUTTON_HINGE -> Icons.Filled.PhonelinkSetup
    LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT -> Icons.Filled.TouchApp
    LayoutComponent.BUTTON_LOCK_ROTATION -> Icons.Filled.ScreenRotation
    LayoutComponent.BUTTON_RESET -> Icons.Filled.RestartAlt
    LayoutComponent.BUTTON_TRANSLATE -> Icons.Filled.Translate
    else -> Icons.Filled.VideogameAsset
}

private fun hotkeyAccentFor(comp: LayoutComponent, toggled: Boolean): Color = when (comp) {
    LayoutComponent.BUTTON_PAUSE -> Color.White
    LayoutComponent.BUTTON_QUICK_SAVE -> Color(0xFF38BDF8)
    LayoutComponent.BUTTON_QUICK_LOAD -> Color(0xFFA855F7)
    LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE -> Color(0xFFEF4444)
    LayoutComponent.BUTTON_REWIND -> if (toggled) Color(0xFF00E5FF) else Color(0xFFA855F7)
    LayoutComponent.BUTTON_SCREENSHOT, LayoutComponent.BUTTON_SWAP_SCREENS, LayoutComponent.BUTTON_LOCK_ROTATION -> Color(0xFF00E5FF)
    LayoutComponent.BUTTON_TOGGLE_ANALOG_STICK -> Color(0xFFEF4444)
    LayoutComponent.BUTTON_WALKTHROUGH -> Color(0xFFA78BFA)
    LayoutComponent.BUTTON_RESET -> Color(0xFFEF4444)
    LayoutComponent.BUTTON_MICROPHONE_TOGGLE -> if (toggled) Color(0xFF10B981) else Color(0xFF94A3B8)
    else -> if (toggled) Color(0xFF38BDF8) else Color(0xFFCBD5E1)
}

private fun resolveFaceColors(
    style: ButtonColorStyle,
    input: Input,
    defaultTop: Int,
    defaultBot: Int,
    defaultGlow: Int,
): Triple<Color, Color, Color> = when (style) {
    ButtonColorStyle.SNES_SUPER, ButtonColorStyle.N3DS_SFC_COLORED -> when (input) {
        Input.A -> Triple(Color(0xFFEF4444), Color(0xFF991B1B), Color(0xFFEF4444))
        Input.B -> Triple(Color(0xFFFACC15), Color(0xFFA16207), Color(0xFFFACC15))
        Input.X -> Triple(Color(0xFF3B82F6), Color(0xFF1E40AF), Color(0xFF3B82F6))
        else -> Triple(Color(0xFF22C55E), Color(0xFF15803D), Color(0xFF22C55E))
    }
    ButtonColorStyle.SWITCH_NEON -> when (input) {
        Input.A, Input.B -> Triple(Color(0xFFFF3E3E), Color(0xFFB91C1C), Color(0xFFFF3E3E))
        else -> Triple(Color(0xFF0AB9E6), Color(0xFF0284C7), Color(0xFF0AB9E6))
    }
    else -> Triple(Color(defaultTop), Color(defaultBot), Color(defaultGlow))
}
