package com.storm3ds.emulator.impl.layout

import android.content.Context
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager
import androidx.core.content.getSystemService
import androidx.preference.PreferenceManager
import com.storm3ds.emulator.domain.model.Rect
import com.storm3ds.emulator.domain.model.SCREEN_HEIGHT
import com.storm3ds.emulator.domain.model.SCREEN_WIDTH
import com.storm3ds.emulator.domain.model.ThreeDS
import com.storm3ds.emulator.domain.model.consoleAspectRatio
import com.storm3ds.emulator.domain.model.layout.Insets
import com.storm3ds.emulator.domain.model.layout.LayoutComponent
import com.storm3ds.emulator.domain.model.layout.LayoutConfiguration
import com.storm3ds.emulator.domain.model.layout.LayoutDisplay
import com.storm3ds.emulator.domain.model.layout.PositionedLayoutComponent
import com.storm3ds.emulator.domain.model.layout.ScreenFold
import com.storm3ds.emulator.domain.model.layout.ScreenLayout
import com.storm3ds.emulator.domain.model.layout.UILayout
import com.storm3ds.emulator.domain.model.layout.UILayoutVariant
import com.storm3ds.emulator.domain.model.ui.Orientation
import com.storm3ds.emulator.impl.ScreenUnitsConverter
import kotlin.math.max
import kotlin.math.min

class DefaultLayoutProvider(
    private val context: Context?,
    private val screenUnitsConverter: ScreenUnitsConverter?,
    private val dpOverride: ((Float) -> Int)? = null,
) {
    constructor(context: Context, screenUnitsConverter: ScreenUnitsConverter) : this(context, screenUnitsConverter, null)

    internal constructor(dpScale: Float) : this(null, null, { (it * dpScale).toInt() })

    private fun dp(value: Float): Int = dpOverride?.invoke(value) ?: screenUnitsConverter!!.dpToPixels(value).toInt()

    private fun isLeftHandedSwapEnabled(): Boolean {
        val ctx = context ?: return false
        return runCatching {
            PreferenceManager.getDefaultSharedPreferences(ctx).getBoolean("pref_touch_swap_dpad_and_stick", false)
        }.getOrDefault(false)
    }

    private fun applyLeftHandedSwapIfEnabled(screenLayout: ScreenLayout, surfaceWidth: Int): ScreenLayout {
        if (!isLeftHandedSwapEnabled() || surfaceWidth <= 0) return screenLayout
        val comps = screenLayout.components ?: return screenLayout
        val swappable = setOf(
            LayoutComponent.DPAD,
            LayoutComponent.RIGHT_DPAD,
            LayoutComponent.CIRCLE_PAD,
            LayoutComponent.C_STICK,
            LayoutComponent.BUTTONS,
            LayoutComponent.BUTTON_A,
            LayoutComponent.BUTTON_B,
            LayoutComponent.BUTTON_L,
            LayoutComponent.BUTTON_R,
            LayoutComponent.BUTTON_ZL,
            LayoutComponent.BUTTON_ZR,
        )
        val swapped = comps.map { item ->
            if (item.component in swappable) {
                val r = item.rect
                item.copy(rect = Rect((surfaceWidth - r.x - r.width).coerceAtLeast(0), r.y, r.width, r.height))
            } else {
                item
            }
        }
        return screenLayout.copy(components = swapped)
    }

    private fun isConsoleSkinEnabled(isLandscape: Boolean = false): Boolean {
        val ctx = context ?: return false
        return runCatching {
            val sp = PreferenceManager.getDefaultSharedPreferences(ctx)
            val skinPref = sp.getBoolean("video_console_skin_enabled", false)
            val autoOrient = sp.getBoolean("auto_skin_bezel_orientation", false)
            if (autoOrient) (!isLandscape && skinPref) else skinPref
        }.getOrDefault(false)
    }

    private fun effectiveInsets(insets: Insets): Insets {
        val minBottom = dp(4f)
        val minTop = dp(8f)
        val minSide = dp(10f)
        return Insets(
            left = max(insets.left, minSide),
            top = max(insets.top, minTop),
            right = max(insets.right, minSide),
            bottom = max(insets.bottom, minBottom),
        )
    }

    private fun centeredStrip(
        centerX: Int,
        y: Int,
        itemSize: Int,
        gap: Int,
        components: List<LayoutComponent>,
    ): List<PositionedLayoutComponent> {
        if (components.isEmpty()) return emptyList()
        val totalWidth = components.size * itemSize + (components.size - 1) * gap
        val startX = centerX - totalWidth / 2
        return components.mapIndexed { index, component ->
            PositionedLayoutComponent(
                Rect(startX + index * (itemSize + gap), y, itemSize, itemSize),
                component,
            )
        }
    }

    private fun centeredRectStrip(
        centerX: Int,
        y: Int,
        itemWidth: Int,
        itemHeight: Int,
        gap: Int,
        components: List<LayoutComponent>,
    ): List<PositionedLayoutComponent> {
        if (components.isEmpty()) return emptyList()
        val totalWidth = components.size * itemWidth + (components.size - 1) * gap
        val startX = centerX - totalWidth / 2
        return components.mapIndexed { index, component ->
            PositionedLayoutComponent(
                Rect(startX + index * (itemWidth + gap), y, itemWidth, itemHeight),
                component,
            )
        }
    }

    /**
     * Builds enlarged, symmetrically aligned New 3DS portrait controls below [deckTopY] down to [bottomAnchor].
     * Places the sharp rectangular horizontal PortraitDockBar directly BELOW the bottom 3DS screen
     * and ABOVE the virtual shoulders, sticks, D-Pad, and face buttons.
     */
    private fun buildPortraitControls(
        width: Int,
        safeLeft: Int,
        safeRight: Int,
        deckTopY: Int,
        bottomAnchor: Int,
        skinEnabled: Boolean = false,
    ): List<PositionedLayoutComponent> {
        val availableHeight = (bottomAnchor - deckTopY).coerceAtLeast(dp(200f))
        val actualWidth = (width - safeLeft - safeRight).coerceAtLeast(120)
        val availableWidth = actualWidth.coerceAtLeast(dp(300f))
        val narrow = availableWidth < dp(380f)
        val compact = availableHeight < dp(360f)

        val dockTopGap = dp(if (skinEnabled) 6f else 4f)
        val dockRowGap = dp(4f)
        val dockBottomGap = dp(6f)
        val utilGap = dp(if (narrow) 5f else 6f)

        val rawDpadSize = dp(if (narrow || compact) 120f else 132f)
        val maxDpadForCenterRow = ((actualWidth - dp(92f)) / 2).coerceAtLeast(dp(78f))
        val dpadSize = min(rawDpadSize, maxDpadForCenterRow)
        val faceButtonsSize = dpadSize
        val circlePadSize = dp(if (compact) 86f else 98f)
        val cStickSize = dp(if (compact) 52f else 60f)

        val lrWidth = dp(if (narrow) 54f else 62f)
        val lrHeight = dp(if (compact) 34f else 38f)
        val zlWidth = dp(if (narrow) 44f else 50f)
        val zlHeight = dp(if (compact) 32f else 34f)

        val selectStartWidth = dp(if (narrow) 46f else 54f)
        val selectStartHeight = dp(34f)
        val homeW = dp(if (narrow) 44f else 48f)
        val homeH = dp(32f)
        val centerX = safeLeft + actualWidth / 2

        val controls = mutableListOf<PositionedLayoutComponent>()

        // 1. Canonical 48dp PortraitDockBar anchored directly BELOW the bottom 3DS screen (8 uniform circular buttons)
        val dockH = dp(PORTRAIT_DOCK_BASE_DP)
        val coreBarY = deckTopY + dockTopGap
        val dockStrip = listOf(
            LayoutComponent.BUTTON_PAUSE,
            LayoutComponent.BUTTON_QUICK_SAVE,
            LayoutComponent.BUTTON_QUICK_LOAD,
            LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE,
            LayoutComponent.BUTTON_REWIND,
            LayoutComponent.BUTTON_SCREENSHOT,
            LayoutComponent.BUTTON_SWAP_SCREENS,
            LayoutComponent.BUTTON_WALKTHROUGH,
        )
        val portGap = dp(if (narrow) 4f else 6f)
        val maxBtnFit = ((actualWidth - dp(12f) - (dockStrip.size - 1) * portGap) / dockStrip.size)
            .coerceAtLeast(dp(26f))
        val btnSize = min(dp(38f), maxBtnFit).coerceAtLeast(dp(PORTRAIT_DOCK_SYM_MIN_DP).coerceAtMost(maxBtnFit))
        val btnY = coreBarY + ((dockH - btnSize) / 2).coerceAtLeast(0)
        controls += centeredStrip(centerX, btnY, btnSize, portGap, dockStrip)

        // 2. Bottom tier flush to bottomAnchor: symmetric DPAD & ABXY, SELECT / START + HOME centered
        val dpadY = bottomAnchor - dpadSize
        val faceButtonsY = bottomAnchor - faceButtonsSize
        val selectStartY = bottomAnchor - selectStartHeight
        val startStopGap = dp(6f)
        val homeY = selectStartY - homeH - dp(8f)

        // 3. Sticks cleanly above D-Pad / ABXY
        val baseCirclePadY = dpadY - circlePadSize - dp(6f)

        // 4. L/ZL + ZR/R shoulder row strictly BELOW PortraitDockBar and ABOVE sticks
        val minShoulderY = coreBarY + dockH + dockBottomGap
        val desiredShoulderY = baseCirclePadY - lrHeight - dp(6f)
        val shoulderY = max(desiredShoulderY, minShoulderY)

        val triggerGap = dp(6f)
        controls += PositionedLayoutComponent(Rect(safeLeft, shoulderY, lrWidth, lrHeight), LayoutComponent.BUTTON_L)
        controls += PositionedLayoutComponent(Rect(safeLeft + lrWidth + triggerGap, shoulderY + (lrHeight - zlHeight) / 2, zlWidth, zlHeight), LayoutComponent.BUTTON_ZL)

        val rightRLeft = width - safeRight - lrWidth
        controls += PositionedLayoutComponent(Rect(rightRLeft, shoulderY, lrWidth, lrHeight), LayoutComponent.BUTTON_R)
        controls += PositionedLayoutComponent(Rect(rightRLeft - triggerGap - zlWidth, shoulderY + (lrHeight - zlHeight) / 2, zlWidth, zlHeight), LayoutComponent.BUTTON_ZR)

        val shoulderClearLeft = safeLeft + lrWidth + triggerGap + zlWidth + dp(8f)
        val shoulderClearRight = rightRLeft - triggerGap - zlWidth - dp(8f)
        val shoulderCenterGap = shoulderClearRight - shoulderClearLeft
        if (shoulderCenterGap >= dp(28f)) {
            val sliderW = min(dp(26f), shoulderCenterGap)
            val sliderH = max(dp(44f), lrHeight + dp(10f))
            controls += PositionedLayoutComponent(
                Rect(centerX - sliderW / 2, shoulderY - (sliderH - lrHeight) / 2, sliderW, sliderH),
                LayoutComponent.SLIDER_3D_DEPTH,
            )
        }

        val minStickY = shoulderY + lrHeight + dp(4f)
        val maxCirclePadY = (dpadY - circlePadSize - dp(4f)).coerceAtLeast(minStickY)
        val circlePadY = baseCirclePadY.coerceIn(minStickY, maxCirclePadY)
        val circlePadX = safeLeft + (dpadSize - circlePadSize) / 2
        controls += PositionedLayoutComponent(Rect(circlePadX, circlePadY, circlePadSize, circlePadSize), LayoutComponent.CIRCLE_PAD)
        controls += PositionedLayoutComponent(Rect(safeLeft, dpadY, dpadSize, dpadSize), LayoutComponent.DPAD)

        val faceButtonsX = width - safeRight - faceButtonsSize
        val cStickX = faceButtonsX + (faceButtonsSize - cStickSize) / 2
        val maxCStickY = (faceButtonsY - cStickSize - dp(4f)).coerceAtLeast(minStickY)
        val cStickY = (circlePadY + (circlePadSize - cStickSize) / 2).coerceIn(minStickY, maxCStickY)
        controls += PositionedLayoutComponent(Rect(cStickX, cStickY, cStickSize, cStickSize), LayoutComponent.C_STICK)
        controls += PositionedLayoutComponent(Rect(faceButtonsX, faceButtonsY, faceButtonsSize, faceButtonsSize), LayoutComponent.BUTTONS)

        val middleClearWidth = (faceButtonsX - (safeLeft + dpadSize) - dp(8f)).coerceAtLeast(dp(32f))
        val clampedSelectStartW = min(selectStartWidth, ((middleClearWidth - startStopGap) / 2).coerceAtLeast(dp(16f)))
        val clampedHomeW = min(homeW, middleClearWidth)
        controls += PositionedLayoutComponent(
            Rect(centerX - clampedSelectStartW - startStopGap / 2, selectStartY, clampedSelectStartW, selectStartHeight),
            LayoutComponent.BUTTON_SELECT,
        )
        controls += PositionedLayoutComponent(
            Rect(centerX + startStopGap / 2, selectStartY, clampedSelectStartW, selectStartHeight),
            LayoutComponent.BUTTON_START,
        )
        controls += PositionedLayoutComponent(
            Rect(centerX - clampedHomeW / 2, homeY.coerceAtLeast(minStickY), clampedHomeW, homeH),
            LayoutComponent.BUTTON_HOME,
        )

        return controls
    }

    private fun buildSideRailUtilityGrid(
        railX: Int,
        railWidth: Int,
        startY: Int,
        maxBottomY: Int,
        preferredSize: Int,
        gap: Int,
        components: List<LayoutComponent>,
        cols: Int = 2,
    ): List<PositionedLayoutComponent> {
        if (components.isEmpty() || railWidth <= 0 || maxBottomY <= startY) return emptyList()
        val effCols = cols.coerceAtMost(components.size).coerceAtLeast(1)
        val rows = (components.size + effCols - 1) / effCols
        val maxW = (railWidth - (effCols - 1) * gap) / effCols
        val maxH = ((maxBottomY - startY) - (rows - 1) * gap) / rows
        val itemSize = min(preferredSize, min(maxW, maxH))
        // Prevent crushed 14dp micro-buttons on compact 340-360dp landscape phones
        if (itemSize < dp(28f)) return emptyList()
        val result = mutableListOf<PositionedLayoutComponent>()
        var idx = 0
        for (r in 0 until rows) {
            val rowCount = min(effCols, components.size - idx)
            val rowW = rowCount * itemSize + (rowCount - 1) * gap
            val rowX = railX + ((railWidth - rowW) / 2).coerceAtLeast(0)
            val y = startY + r * (itemSize + gap)
            if (y + itemSize > maxBottomY) break
            for (c in 0 until rowCount) {
                result += PositionedLayoutComponent(Rect(rowX + c * (itemSize + gap), y, itemSize, itemSize), components[idx++])
            }
        }
        return result
    }

    /**
     * Builds enlarged, symmetrically aligned side-rail landscape controls within [safeInsets].
     */
    private fun buildLandscapeControls(
        width: Int,
        height: Int,
        safeInsets: Insets,
        bottomSystemCenterX: Int? = null,
        screenBounds: List<Rect> = emptyList(),
    ): List<PositionedLayoutComponent> {
        val safeLeft = safeInsets.left
        val safeTop = safeInsets.top
        val safeRight = safeInsets.right
        val safeBottom = safeInsets.bottom
        val availW = (width - safeLeft - safeRight).coerceAtLeast(dp(240f))
        val availH = (height - safeTop - safeBottom).coerceAtLeast(dp(200f))
        val centerX = safeLeft + availW / 2
        val bottomAnchor = height - safeBottom

        val compactHeight = availH < dp(365f)
        val hkGap = dp(6f)
        val hkShoulderClearance = dp(12f)
        val lrHeight = dp(if (compactHeight) 32f else 36f)
        val zlHeight = dp(if (compactHeight) 30f else 34f)
        val lrWidth = dp(if (compactHeight) 56f else 62f)
        val zlWidth = dp(if (compactHeight) 46f else 50f)
        val trigGap = dp(6f)

        val dpadSize = dp(if (compactHeight) 116f else 128f)
        val circlePadSize = dp(if (compactHeight) 74f else 90f)
        val cStickSize = dp(if (compactHeight) 50f else 58f)
        val ctrlGap = dp(if (compactHeight) 4f else 6f)

        // Fit top-left 2x2 and top-right 2x2 circular hotkey clusters cleanly ABOVE shoulders with >= 12dp clearance
        val maxClusterHeight = (bottomAnchor - dpadSize - circlePadSize - lrHeight - ctrlGap * 2 - hkShoulderClearance - safeTop)
        val preferredHk = dp(if (compactHeight) 40f else 44f)
        val hkSize = min(preferredHk, ((maxClusterHeight - hkGap) / 2).coerceAtLeast(dp(34f)))
        val clusterW = hkSize * 2 + hkGap
        val clusterH = hkSize * 2 + hkGap
        val shoulderTopY = safeTop + clusterH + hkShoulderClearance

        val leftClusterX = safeLeft + ((max(dpadSize, lrWidth + trigGap + zlWidth) - clusterW) / 2).coerceAtLeast(0)
        val rightRailW = max(dpadSize, lrWidth + trigGap + zlWidth)
        val rightRailLeft = width - safeRight - rightRailW
        val rightClusterX = rightRailLeft + ((rightRailW - clusterW) / 2).coerceAtLeast(0)

        val controls = mutableListOf<PositionedLayoutComponent>()

        // Top-left 2x2 cluster (core always-visible hotkeys)
        val leftCluster = listOf(
            LayoutComponent.BUTTON_PAUSE,
            LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE,
            LayoutComponent.BUTTON_SWAP_SCREENS,
            LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS,
        )
        leftCluster.forEachIndexed { idx, comp ->
            val r = idx / 2
            val c = idx % 2
            controls += PositionedLayoutComponent(
                Rect(leftClusterX + c * (hkSize + hkGap), safeTop + r * (hkSize + hkGap), hkSize, hkSize),
                comp,
            )
        }

        // Top-right 2x2 cluster (quick actions)
        val rightCluster = listOf(
            LayoutComponent.BUTTON_QUICK_SAVE,
            LayoutComponent.BUTTON_QUICK_LOAD,
            LayoutComponent.BUTTON_REWIND,
            LayoutComponent.BUTTON_MICROPHONE_TOGGLE,
        )
        rightCluster.forEachIndexed { idx, comp ->
            val r = idx / 2
            val c = idx % 2
            controls += PositionedLayoutComponent(
                Rect(rightClusterX + c * (hkSize + hkGap), safeTop + r * (hkSize + hkGap), hkSize, hkSize),
                comp,
            )
        }

        // Shoulders L/ZL (left) and ZR/R (right) cleanly >= 12dp BELOW hotkey clusters
        val minScreenX = screenBounds.minOfOrNull { it.x } ?: centerX
        val maxScreenRight = screenBounds.maxOfOrNull { it.right } ?: centerX
        val leftPocketW = (minScreenX - (safeLeft + dpadSize) - dp(8f)).coerceAtLeast(0)
        val rightPocketW = ((width - safeRight - dpadSize) - maxScreenRight - dp(8f)).coerceAtLeast(0)

        controls += PositionedLayoutComponent(Rect(safeLeft, shoulderTopY, lrWidth, lrHeight), LayoutComponent.BUTTON_L)
        controls += PositionedLayoutComponent(Rect(safeLeft + lrWidth + trigGap, shoulderTopY + (lrHeight - zlHeight) / 2, zlWidth, zlHeight), LayoutComponent.BUTTON_ZL)

        val rLeft = width - safeRight - lrWidth
        controls += PositionedLayoutComponent(Rect(rLeft, shoulderTopY, lrWidth, lrHeight), LayoutComponent.BUTTON_R)
        controls += PositionedLayoutComponent(Rect(rLeft - trigGap - zlWidth, shoulderTopY + (lrHeight - zlHeight) / 2, zlWidth, zlHeight), LayoutComponent.BUTTON_ZR)

        // Sticks & D-pad / ABXY cleanly below shoulders
        val minStickY = shoulderTopY + lrHeight + ctrlGap
        val dpadY = bottomAnchor - dpadSize
        val maxCircleY = (dpadY - circlePadSize - ctrlGap).coerceAtLeast(minStickY)
        val circlePadY = maxCircleY
        val circlePadX = safeLeft + (dpadSize - circlePadSize) / 2
        controls += PositionedLayoutComponent(Rect(circlePadX, circlePadY, circlePadSize, circlePadSize), LayoutComponent.CIRCLE_PAD)
        controls += PositionedLayoutComponent(Rect(safeLeft, dpadY, dpadSize, dpadSize), LayoutComponent.DPAD)

        val faceButtonsX = width - safeRight - dpadSize
        val faceButtonsY = bottomAnchor - dpadSize
        val cStickX = faceButtonsX + (dpadSize - cStickSize) / 2
        val maxCStickY = (faceButtonsY - cStickSize - ctrlGap).coerceAtLeast(minStickY)
        val cStickY = (circlePadY + (circlePadSize - cStickSize) / 2).coerceIn(minStickY, maxCStickY)
        controls += PositionedLayoutComponent(Rect(cStickX, cStickY, cStickSize, cStickSize), LayoutComponent.C_STICK)
        controls += PositionedLayoutComponent(Rect(faceButtonsX, faceButtonsY, dpadSize, dpadSize), LayoutComponent.BUTTONS)

        // Extra toggleable hotkeys: Screenshot & Walkthrough in left inner pocket, Hinge & Soft-Input in right inner pocket
        val leftExtraPair = listOf(LayoutComponent.BUTTON_SCREENSHOT, LayoutComponent.BUTTON_WALKTHROUGH)
        val extraPair = listOf(LayoutComponent.BUTTON_HINGE, LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT)
        val extraBtnSize = min(hkSize, dp(40f))
        val minScreenY = screenBounds.minOfOrNull { it.y } ?: height
        if (leftPocketW >= extraBtnSize * 2 + hkGap + dp(4f)) {
            val exStartX = (minScreenX - dp(6f) - (extraBtnSize * 2 + hkGap)).coerceAtLeast(safeLeft + dpadSize + dp(4f))
            controls += PositionedLayoutComponent(Rect(exStartX, safeTop, extraBtnSize, extraBtnSize), leftExtraPair[0])
            controls += PositionedLayoutComponent(Rect(exStartX + extraBtnSize + hkGap, safeTop, extraBtnSize, extraBtnSize), leftExtraPair[1])
        } else if (leftPocketW >= extraBtnSize + dp(4f) && availH >= extraBtnSize * 2 + hkGap + dp(12f)) {
            val exX = safeLeft + dpadSize + ((minScreenX - (safeLeft + dpadSize) - extraBtnSize) / 2).coerceAtLeast(dp(2f))
            controls += PositionedLayoutComponent(Rect(exX, safeTop, extraBtnSize, extraBtnSize), leftExtraPair[0])
            controls += PositionedLayoutComponent(Rect(exX, safeTop + extraBtnSize + hkGap, extraBtnSize, extraBtnSize), leftExtraPair[1])
        } else {
            val fallbackX = (leftClusterX + clusterW + hkGap).coerceAtMost(centerX - extraBtnSize * 2 - hkGap - dp(48f))
            val pairRight = fallbackX + extraBtnSize * 2 + hkGap
            val fitsAboveOrLeft = pairRight <= minScreenX - dp(4f) || safeTop + extraBtnSize + dp(4f) <= minScreenY
            if (fallbackX > leftClusterX + clusterW && fitsAboveOrLeft) {
                controls += PositionedLayoutComponent(Rect(fallbackX, safeTop, extraBtnSize, extraBtnSize), leftExtraPair[0])
                controls += PositionedLayoutComponent(Rect(fallbackX + extraBtnSize + hkGap, safeTop, extraBtnSize, extraBtnSize), leftExtraPair[1])
            }
        }
        if (rightPocketW >= extraBtnSize * 2 + hkGap + dp(4f)) {
            val exStartX = maxScreenRight + dp(6f)
            controls += PositionedLayoutComponent(Rect(exStartX, safeTop, extraBtnSize, extraBtnSize), extraPair[0])
            controls += PositionedLayoutComponent(Rect(exStartX + extraBtnSize + hkGap, safeTop, extraBtnSize, extraBtnSize), extraPair[1])
        } else if (rightPocketW >= extraBtnSize + dp(4f) && availH >= extraBtnSize * 2 + hkGap + dp(12f)) {
            val exX = maxScreenRight + ((width - safeRight - dpadSize - maxScreenRight - extraBtnSize) / 2).coerceAtLeast(dp(2f))
            controls += PositionedLayoutComponent(Rect(exX, safeTop, extraBtnSize, extraBtnSize), extraPair[0])
            controls += PositionedLayoutComponent(Rect(exX, safeTop + extraBtnSize + hkGap, extraBtnSize, extraBtnSize), extraPair[1])
        }

        // SELECT, HOME, START: place inside bottom pockets flanking narrower stacked bottom screen when wide enough, else centered bottom bar
        val selectStartWidth = dp(52f)
        val selectStartHeight = dp(32f)
        val homeSize = dp(34f)
        val bottomGap = dp(6f)
        val lowerScreens = screenBounds.filter { it.bottom >= bottomAnchor - dp(90f) }
        val lowerMinX = lowerScreens.minOfOrNull { it.x } ?: centerX
        val lowerMaxRight = lowerScreens.maxOfOrNull { it.right } ?: centerX
        val leftBottomPocketW = (lowerMinX - (safeLeft + dpadSize) - dp(8f)).coerceAtLeast(0)
        val rightBottomPocketW = ((width - safeRight - dpadSize) - lowerMaxRight - dp(8f)).coerceAtLeast(0)

        if (lowerScreens.isNotEmpty() && leftBottomPocketW >= selectStartWidth + homeSize + bottomGap && rightBottomPocketW >= selectStartWidth) {
            val lbX = lowerMinX - dp(6f) - (selectStartWidth + bottomGap + homeSize)
            val rbX = lowerMaxRight + dp(6f)
            val rowH = max(selectStartHeight, homeSize)
            val rowCenterY = bottomAnchor - rowH / 2
            controls += PositionedLayoutComponent(Rect(lbX, rowCenterY - selectStartHeight / 2, selectStartWidth, selectStartHeight), LayoutComponent.BUTTON_SELECT)
            controls += PositionedLayoutComponent(Rect(lbX + selectStartWidth + bottomGap, rowCenterY - homeSize / 2, homeSize, homeSize), LayoutComponent.BUTTON_HOME)
            controls += PositionedLayoutComponent(Rect(rbX, rowCenterY - selectStartHeight / 2, selectStartWidth, selectStartHeight), LayoutComponent.BUTTON_START)
        } else {
            val bottomGroupWidth = selectStartWidth * 2 + homeSize + bottomGap * 2
            val minCenter = safeLeft + dpadSize + dp(8f) + bottomGroupWidth / 2
            val maxCenter = (width - safeRight - dpadSize - dp(8f) - bottomGroupWidth / 2).coerceAtLeast(minCenter)
            val targetBottomCenterX = (bottomSystemCenterX ?: centerX).coerceIn(minCenter, maxCenter)
            val bottomStartX = targetBottomCenterX - bottomGroupWidth / 2
            val bottomRowHeight = max(selectStartHeight, homeSize)
            val bottomRowCenterY = bottomAnchor - bottomRowHeight / 2
            controls += PositionedLayoutComponent(Rect(bottomStartX, bottomRowCenterY - selectStartHeight / 2, selectStartWidth, selectStartHeight), LayoutComponent.BUTTON_SELECT)
            controls += PositionedLayoutComponent(Rect(bottomStartX + selectStartWidth + bottomGap, bottomRowCenterY - homeSize / 2, homeSize, homeSize), LayoutComponent.BUTTON_HOME)
            controls += PositionedLayoutComponent(Rect(bottomStartX + selectStartWidth + homeSize + bottomGap * 2, bottomRowCenterY - selectStartHeight / 2, selectStartWidth, selectStartHeight), LayoutComponent.BUTTON_START)
        }

        return controls
    }

    fun buildDefaultLayout(variant: UILayoutVariant, layoutId: java.util.UUID? = null): UILayout {
        val width = variant.uiSize.x
        val height = variant.uiSize.y
        val orientation = variant.orientation
        val folds = variant.folds
        val mainDisplay = variant.displays.mainScreenDisplay
        val secondaryDisplay = variant.displays.secondaryScreenDisplay
        val mainDisplayInsets = variant.uiInsets

        if (secondaryDisplay == null) {
            if (orientation == Orientation.LANDSCAPE) {
                if (layoutId == LayoutConfiguration.UNEVEN_LANDSCAPE_ID) {
                    return UILayout(buildUnevenLandscapeLayout(width, height, mainDisplayInsets), ScreenLayout())
                } else if (layoutId == LayoutConfiguration.PROPORTIONAL_LANDSCAPE_ID) {
                    return UILayout(buildProportionalLandscapeLayout(width, height, mainDisplayInsets), ScreenLayout())
                } else if (layoutId == LayoutConfiguration.FULLSCREEN_LANDSCAPE_ID) {
                    return UILayout(buildFullscreenLandscapeLayout(width, height, mainDisplayInsets), ScreenLayout())
                }
            } else if (orientation == Orientation.PORTRAIT) {
                if (layoutId == LayoutConfiguration.EVEN_PORTRAIT_ID) {
                    return UILayout(buildDefaultPortraitLayout(width, height, mainDisplayInsets), ScreenLayout())
                }
            }
        }

        val (mainScreenLayout, secondaryScreenLayout) = if (secondaryDisplay != null) {
            val secondaryDisplayInsets = getDisplaySafeInsets(secondaryDisplay)

            if (mainDisplay.type == LayoutDisplay.Type.BUILT_IN && secondaryDisplay.type == LayoutDisplay.Type.BUILT_IN) {
                if (mainDisplay.isDefaultDisplay) {
                    val secondaryDisplayOrientation = if (secondaryDisplay.width > secondaryDisplay.height) Orientation.LANDSCAPE else Orientation.PORTRAIT
                    val secondaryLayout = when (secondaryDisplayOrientation) {
                        Orientation.PORTRAIT -> buildDefaultPortraitLayout(secondaryDisplay.width, secondaryDisplay.height, secondaryDisplayInsets, LayoutComponent.BOTTOM_SCREEN)
                        Orientation.LANDSCAPE -> buildDefaultLandscapeLayout(secondaryDisplay.width, secondaryDisplay.height, secondaryDisplayInsets, LayoutComponent.BOTTOM_SCREEN)
                    }
                    buildSingleScreenLayout(width, height, LayoutComponent.TOP_SCREEN) to secondaryLayout
                } else {
                    val mainLayout = when (orientation) {
                        Orientation.PORTRAIT -> buildDefaultPortraitLayout(width, height, mainDisplayInsets, LayoutComponent.BOTTOM_SCREEN)
                        Orientation.LANDSCAPE -> buildDefaultLandscapeLayout(width, height, mainDisplayInsets, LayoutComponent.BOTTOM_SCREEN)
                    }
                    mainLayout to buildSingleScreenLayout(secondaryDisplay.width, secondaryDisplay.height, LayoutComponent.TOP_SCREEN)
                }
            } else {
                val mainLayout = when (orientation) {
                    Orientation.PORTRAIT -> buildDefaultPortraitLayout(width, height, mainDisplayInsets, LayoutComponent.BOTTOM_SCREEN)
                    Orientation.LANDSCAPE -> buildDefaultLandscapeLayout(width, height, mainDisplayInsets, LayoutComponent.BOTTOM_SCREEN)
                }
                mainLayout to buildSingleScreenLayout(secondaryDisplay.width, secondaryDisplay.height, LayoutComponent.TOP_SCREEN)
            }
        } else {
            val mainScreenLayout = when (orientation) {
                Orientation.PORTRAIT -> {
                    if (folds.any { it.orientation == Orientation.LANDSCAPE }) {
                        buildDefaultFoldingPortraitLayout(width, height, folds, mainDisplayInsets)
                    } else {
                        buildDefaultPortraitLayout(width, height, mainDisplayInsets)
                    }
                }
                Orientation.LANDSCAPE -> {
                    if (folds.any { it.orientation == Orientation.PORTRAIT }) {
                        buildDefaultFoldingLandscapeLayout(width, height, folds, mainDisplayInsets)
                    } else {
                        buildDefaultLandscapeLayout(width, height, mainDisplayInsets)
                    }
                }
            }
            mainScreenLayout to ScreenLayout()
        }

        return UILayout(mainScreenLayout, secondaryScreenLayout)
    }

    private fun buildDefaultPortraitLayout(
        width: Int,
        height: Int,
        insets: Insets,
        singleScreenComponent: LayoutComponent? = null,
    ): ScreenLayout {
        require(singleScreenComponent?.isScreen() != false) { "When specifying a single screen component, it must be a screen component" }

        val skinEnabled = isConsoleSkinEnabled()
        val safe = effectiveInsets(insets)
        val skinSideInset = if (skinEnabled) dp(6f) else 0
        val safeLeft = safe.left + skinSideInset
        val safeRight = safe.right + skinSideInset
        val safeTop = if (skinEnabled) max(safe.top, dp(28f)) else safe.top
        val safeBottom = safe.bottom
        val safeWidth = (width - safeLeft - safeRight).coerceAtLeast(120)
        val safeHeight = (height - safeTop - safeBottom).coerceAtLeast(240)
        val skinHingeGap = if (skinEnabled && singleScreenComponent == null) dp(20f) else 0

        // Reserve ergonomic lower deck height + 3D skin hinge/pill-bar clearance
        val minDeckHeight = dp(if (skinEnabled) 392f else 376f)
        val minScreensTotalHeight = (safeHeight * 0.44f).toInt()
        val maxScreenBudget = (safeHeight - minDeckHeight - skinHingeGap).coerceAtLeast(minScreensTotalHeight)

        var topHeight = (safeWidth / ThreeDS.TOP_SCREEN_ASPECT_RATIO).toInt()
        var topWidth = safeWidth
        var bottomWidth = (topHeight * ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(safeWidth)
        var bottomHeight = (bottomWidth / ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt()

        val screenComponents = if (singleScreenComponent == null) {
            val (topScreenView, bottomScreenView, _) = computePortraitDualScreenGeometry(
                width = width,
                height = height,
                insets = insets,
                skinEnabled = skinEnabled,
                dpFn = ::dp,
            )
            topHeight = topScreenView.height
            bottomHeight = bottomScreenView.height

            arrayOf(
                PositionedLayoutComponent(topScreenView, LayoutComponent.TOP_SCREEN),
                PositionedLayoutComponent(bottomScreenView, LayoutComponent.BOTTOM_SCREEN),
            )
        } else {
            val ratio = if (singleScreenComponent == LayoutComponent.BOTTOM_SCREEN) ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO else ThreeDS.TOP_SCREEN_ASPECT_RATIO
            var singleW = safeWidth
            var singleH = (singleW / ratio).toInt()
            if (singleH > maxScreenBudget) {
                singleH = maxScreenBudget
                singleW = (singleH * ratio).toInt().coerceAtMost(safeWidth)
            }
            val screenArea = Rect(safeLeft + (safeWidth - singleW) / 2, safeTop, singleW, singleH)
            topHeight = singleH
            bottomHeight = 0
            arrayOf(PositionedLayoutComponent(screenArea, singleScreenComponent))
        }

        val screensBottom = if (singleScreenComponent == null) {
            safeTop + topHeight + skinHingeGap + bottomHeight
        } else {
            safeTop + topHeight
        }
        val bottomAnchor = height - safeBottom
        val controls = buildPortraitControls(
            width = width,
            safeLeft = safeLeft,
            safeRight = safeRight,
            deckTopY = screensBottom,
            bottomAnchor = bottomAnchor,
            skinEnabled = skinEnabled,
        )

        return applyLeftHandedSwapIfEnabled(ScreenLayout(listOf(*screenComponents) + controls), width)
    }

    private fun buildDefaultLandscapeLayout(
        width: Int,
        height: Int,
        insets: Insets,
        singleScreenComponent: LayoutComponent? = null,
    ): ScreenLayout {
        require(singleScreenComponent?.isScreen() != false) { "When specifying a single screen component, it must be a screen component" }

        val safe = effectiveInsets(insets)
        val safeLeft = safe.left
        val safeRight = safe.right
        val safeWidth = (width - safeLeft - safeRight).coerceAtLeast(240)

        // Symmetric side grip rails so stacked vertical screens stay centered & unobstructed by controls/hotkeys
        val compactHeight = (height - safe.top - safe.bottom) < dp(365f)
        val railSize = dp(if (compactHeight) 124f else 136f)
        val leftRail = if (safeWidth >= dp(480f)) railSize else 0
        val rightRail = if (safeWidth >= dp(480f)) railSize else 0
        val railWidth = leftRail
        val centerAreaWidth = (safeWidth - leftRail - rightRail).coerceAtLeast(dp(240f))
        val centerAreaHeight = (height - safe.top - safe.bottom).coerceAtLeast(180)
        val centerAreaTop = safe.top

        val screenComponents = if (singleScreenComponent == null) {
            val (topScreenView, bottomScreenView) = computeLandscapeStackedScreenRects(
                width = width,
                height = height,
                insets = safe,
                leftRail = leftRail,
                rightRail = rightRail,
                dpFn = ::dp,
            )
            arrayOf(
                PositionedLayoutComponent(topScreenView, LayoutComponent.TOP_SCREEN),
                PositionedLayoutComponent(bottomScreenView, LayoutComponent.BOTTOM_SCREEN),
            )
        } else {
            val screenArea = centerScreenIn(centerAreaWidth, centerAreaHeight)
            val offsetScreen = Rect(
                safeLeft + railWidth + screenArea.x,
                centerAreaTop + screenArea.y,
                screenArea.width,
                screenArea.height,
            )
            arrayOf(PositionedLayoutComponent(offsetScreen, singleScreenComponent))
        }

        val controls = buildLandscapeControls(width, height, safe, screenBounds = screenComponents.map { it.rect })
        return applyLeftHandedSwapIfEnabled(ScreenLayout(listOf(*screenComponents) + controls), width)
    }

    private fun buildDefaultFoldingPortraitLayout(width: Int, height: Int, folds: List<ScreenFold>, insets: Insets): ScreenLayout {
        val mainFold = folds.first()
        val safe = effectiveInsets(insets)
        val safeLeft = safe.left
        val safeTop = safe.top
        val safeRight = safe.right
        val safeBottom = safe.bottom
        val safeWidth = (width - safeLeft - safeRight).coerceAtLeast(120)

        var screenWidth = safeWidth
        var screenHeight = (safeWidth / consoleAspectRatio).toInt()
        val topHalfHeight = (mainFold.foldBounds.y - safeTop).coerceAtLeast(60)
        val bottomHalfHeight = (height - safeBottom - mainFold.foldBounds.bottom).coerceAtLeast(60)
        var screenMargin = 0
        if (screenHeight > topHalfHeight || screenHeight > bottomHalfHeight) {
            val limitingHeight = min(topHalfHeight, bottomHalfHeight)
            screenWidth = (limitingHeight * consoleAspectRatio).toInt()
            screenHeight = limitingHeight
            screenMargin = (safeWidth - screenWidth) / 2
        }

        val topScreenView = Rect(safeLeft + screenMargin, mainFold.foldBounds.y - screenHeight, screenWidth, screenHeight)
        val foldBottomW = (screenHeight * ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(safeWidth)
        val foldBottomH = (foldBottomW / ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(screenHeight)
        val bottomScreenView = Rect(safeLeft + (safeWidth - foldBottomW) / 2, mainFold.foldBounds.bottom, foldBottomW, foldBottomH)

        val deckTop = (bottomScreenView.y + bottomScreenView.height).coerceAtMost(height - safeBottom - dp(210f))
        val controls = buildPortraitControls(
            width = width,
            safeLeft = safeLeft,
            safeRight = safeRight,
            deckTopY = max(mainFold.foldBounds.bottom, deckTop),
            bottomAnchor = height - safeBottom,
            skinEnabled = isConsoleSkinEnabled(),
        )

        return ScreenLayout(
            listOf(
                PositionedLayoutComponent(topScreenView, LayoutComponent.TOP_SCREEN),
                PositionedLayoutComponent(bottomScreenView, LayoutComponent.BOTTOM_SCREEN),
            ) + controls
        )
    }

    private fun buildDefaultFoldingLandscapeLayout(width: Int, height: Int, folds: List<ScreenFold>, insets: Insets): ScreenLayout {
        val mainFold = folds.first()
        val safe = effectiveInsets(insets)
        val safeLeft = safe.left
        val safeTop = safe.top
        val safeRight = safe.right
        val safeBottom = safe.bottom
        val safeHeight = (height - safeTop - safeBottom).coerceAtLeast(120)

        var topScreenWidth = (mainFold.foldBounds.x - safeLeft).coerceAtLeast(60)
        var topScreenHeight = (topScreenWidth / consoleAspectRatio).toInt()
        if (topScreenHeight > safeHeight) {
            topScreenHeight = safeHeight
            topScreenWidth = (safeHeight * consoleAspectRatio).toInt()
        }

        var bottomScreenWidth = (width - safeRight - mainFold.foldBounds.right).coerceAtLeast(60)
        var bottomScreenHeight = (bottomScreenWidth / consoleAspectRatio).toInt()
        if (bottomScreenHeight > safeHeight) {
            bottomScreenHeight = safeHeight
            bottomScreenWidth = (safeHeight * consoleAspectRatio).toInt()
        }

        val topReserve = dp(44f)
        val screenYPos = if (topScreenHeight < safeHeight - topReserve && bottomScreenHeight < safeHeight - topReserve) {
            safeTop + topReserve
        } else {
            safeTop
        }

        val topScreenView = Rect(mainFold.foldBounds.x - topScreenWidth, screenYPos, topScreenWidth, topScreenHeight)
        val bottomScreenView = Rect(mainFold.foldBounds.right, screenYPos, bottomScreenWidth, bottomScreenHeight)
        val controls = buildLandscapeControls(width, height, safe)

        return ScreenLayout(
            listOf(
                PositionedLayoutComponent(topScreenView, LayoutComponent.TOP_SCREEN),
                PositionedLayoutComponent(bottomScreenView, LayoutComponent.BOTTOM_SCREEN),
            ) + controls
        )
    }

    private fun buildSingleScreenLayout(width: Int, height: Int, screenComponent: LayoutComponent): ScreenLayout {
        val screenView = centerScreenIn(width, height)
        val positionedScreenComponent = PositionedLayoutComponent(screenView, screenComponent)
        return ScreenLayout(listOf(positionedScreenComponent))
    }

    private fun centerScreenIn(width: Int, height: Int): Rect {
        val areaAspectRatio = width.toFloat() / height
        return if (areaAspectRatio > consoleAspectRatio) {
            val scale = height.toFloat() / SCREEN_HEIGHT
            val scaledWidth = (SCREEN_WIDTH * scale).toInt()
            Rect((width - scaledWidth) / 2, 0, scaledWidth, height)
        } else {
            val scale = width.toFloat() / SCREEN_WIDTH
            val scaledHeight = (SCREEN_HEIGHT * scale).toInt()
            Rect(0, (height - scaledHeight) / 2, width, scaledHeight)
        }
    }

    private fun getDisplaySafeInsets(display: LayoutDisplay): Insets {
        val ctx = context ?: return Insets.Zero
        if (!display.isDefaultDisplay) {
            return Insets.Zero
        }

        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx)
        if (prefs.getBoolean("system_ignore_display_cutout_in_layouts", false)) {
            return Insets.Zero
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Insets.Zero
        }

        val windowManager = ctx.getSystemService<WindowManager>() ?: return Insets.Zero

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val cutoutInsets = windowManager.currentWindowMetrics.windowInsets.getInsets(
                WindowInsets.Type.displayCutout() or WindowInsets.Type.navigationBars()
            )
            Insets(cutoutInsets.left, cutoutInsets.top, cutoutInsets.right, cutoutInsets.bottom)
        } else {
            @Suppress("DEPRECATION")
            val displayCutout = windowManager.defaultDisplay.cutout ?: return Insets.Zero
            Insets(displayCutout.safeInsetLeft, displayCutout.safeInsetTop, displayCutout.safeInsetRight, displayCutout.safeInsetBottom)
        }
    }

    fun buildUnevenLandscapeLayout(width: Int, height: Int, insets: Insets): ScreenLayout {
        val safe = effectiveInsets(insets)
        val safeLeft = safe.left
        val safeRight = safe.right
        val safeWidth = (width - safeLeft - safeRight).coerceAtLeast(240)

        // Keep both screens inside the clear middle window between the symmetric left & right grip rails
        val leftRail = if (safeWidth >= dp(480f)) dp(130f) else 0
        val rightRail = if (safeWidth >= dp(480f)) dp(130f) else 0
        val centerAreaWidth = (safeWidth - leftRail - rightRail).coerceAtLeast(dp(240f))
        val centerAreaHeight = (height - insets.top - insets.bottom).coerceAtLeast(180)
        val centerAreaTop = insets.top
        val gapBetweenScreens = dp(8f)

        var mainW = (centerAreaHeight * ThreeDS.TOP_SCREEN_ASPECT_RATIO).toInt()
        var mainH = centerAreaHeight
        val maxMainW = (centerAreaWidth * 0.64f).toInt()
        if (mainW > maxMainW) {
            mainW = maxMainW
            mainH = (mainW / ThreeDS.TOP_SCREEN_ASPECT_RATIO).toInt()
        }

        val subMaxW = (centerAreaWidth - mainW - gapBetweenScreens).coerceAtLeast(dp(84f))
        val desiredSubW = (mainH * 0.62f * ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt().coerceAtLeast(dp(84f))
        val subW = subMaxW.coerceAtMost(desiredSubW)
        val subH = (subW / ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(centerAreaHeight.coerceAtLeast(60))

        val combinedW = mainW + gapBetweenScreens + subW
        val startX = safeLeft + leftRail + ((centerAreaWidth - combinedW) / 2).coerceAtLeast(0)
        val mainRect = Rect(startX, centerAreaTop + (centerAreaHeight - mainH) / 2, mainW, mainH)
        val subRect = Rect(startX + mainW + gapBetweenScreens, mainRect.y, subW, subH)
        val hasBottomRightPocket = (subRect.width >= dp(164f)) && (height - safe.bottom - subRect.bottom >= dp(40f))

        val controls = buildLandscapeControls(
            width = width,
            height = height,
            safeInsets = safe,
            bottomSystemCenterX = if (hasBottomRightPocket) subRect.x + subRect.width / 2 else null,
            screenBounds = listOf(mainRect, subRect),
        )
        return ScreenLayout(
            listOf(
                PositionedLayoutComponent(mainRect, LayoutComponent.TOP_SCREEN),
                PositionedLayoutComponent(subRect, LayoutComponent.BOTTOM_SCREEN),
            ) + controls
        )
    }

    fun buildProportionalLandscapeLayout(width: Int, height: Int, insets: Insets): ScreenLayout {
        val safe = effectiveInsets(insets)
        val safeLeft = safe.left
        val safeRight = safe.right
        val safeWidth = (width - safeLeft - safeRight).coerceAtLeast(240)

        val leftRail = if (safeWidth >= dp(480f)) dp(136f) else 0
        val rightRail = if (safeWidth >= dp(480f)) dp(136f) else 0
        val bottomReserve = dp(46f)
        val centerAreaWidth = (safeWidth - leftRail - rightRail).coerceAtLeast(dp(240f))
        val centerAreaHeight = (height - safe.top - safe.bottom - bottomReserve).coerceAtLeast(180)
        val centerAreaTop = safe.top

        var sWidth = (centerAreaHeight * consoleAspectRatio).toInt()
        var sHeight = centerAreaHeight
        if (sWidth > centerAreaWidth) {
            sWidth = centerAreaWidth
            sHeight = (sWidth / consoleAspectRatio).toInt()
        }
        val x = safeLeft + leftRail + (centerAreaWidth - sWidth) / 2
        val y = centerAreaTop + (centerAreaHeight - sHeight) / 2
        val screenRect = Rect(x, y, sWidth, sHeight)

        val controls = buildLandscapeControls(width, height, safe, screenBounds = listOf(screenRect))
        return ScreenLayout(
            listOf(
                PositionedLayoutComponent(screenRect, LayoutComponent.TOP_SCREEN),
                PositionedLayoutComponent(Rect(0, 0, 0, 0), LayoutComponent.BOTTOM_SCREEN),
            ) + controls
        )
    }

    fun buildFullscreenLandscapeLayout(width: Int, height: Int, insets: Insets): ScreenLayout {
        val safe = effectiveInsets(insets)
        val screenRect = Rect(0, 0, width, height)
        val controls = buildLandscapeControls(width, height, safe)

        return ScreenLayout(
            listOf(
                PositionedLayoutComponent(screenRect, LayoutComponent.TOP_SCREEN),
                PositionedLayoutComponent(Rect(0, 0, 0, 0), LayoutComponent.BOTTOM_SCREEN),
            ) + controls
        )
    }

    /**
     * Builds dedicated Nintendo Virtual Boy dual-D-Pad layout with single 384:224 viewport.
     */
    fun buildVirtualBoyLayout(variant: UILayoutVariant): UILayout {
        val width = variant.uiSize.x
        val height = variant.uiSize.y
        val orientation = variant.orientation
        val secondaryDisplay = variant.displays.secondaryScreenDisplay
        val safe = effectiveInsets(variant.uiInsets)
        val skinEnabled = isConsoleSkinEnabled(isLandscape = orientation == Orientation.LANDSCAPE)

        val mainScreenLayout = if (orientation == Orientation.PORTRAIT) {
            val skinSideInset = if (skinEnabled) dp(6f) else 0
            val safeLeft = safe.left + skinSideInset
            val safeRight = safe.right + skinSideInset
            val safeTop = if (skinEnabled) max(safe.top, dp(28f)) else safe.top
            val safeBottom = safe.bottom
            val safeWidth = (width - safeLeft - safeRight).coerceAtLeast(120)
            val safeHeight = (height - safeTop - safeBottom).coerceAtLeast(240)
            val availableW = (width - safeLeft - safeRight).coerceAtLeast(dp(300f))
            val narrow = availableW < dp(380f)

            val minDeckHeight = dp(if (skinEnabled) 328f else 312f)
            val maxScreenBudget = (safeHeight - minDeckHeight).coerceAtLeast((safeHeight * 0.34f).toInt())
            var topWidth = safeWidth
            var topHeight = (topWidth / ThreeDS.VB_SCREEN_ASPECT_RATIO).toInt()
            if (topHeight > maxScreenBudget) {
                topHeight = maxScreenBudget.coerceAtLeast(60)
                topWidth = (topHeight * ThreeDS.VB_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(safeWidth)
            }
            val topX = safeLeft + ((safeWidth - topWidth) / 2).coerceAtLeast(0)
            val topScreenRect = Rect(topX, safeTop, topWidth, topHeight)

            val deckTopY = safeTop + topHeight
            val bottomAnchor = height - safeBottom
            val compact = (bottomAnchor - deckTopY) < dp(330f)
            val rawVbDpadSize = dp(if (narrow || compact) 128f else 140f)
            val maxVbDpadForCenter = ((safeWidth - dp(96f)) / 2).coerceAtLeast(dp(74f))
            val dpadSize = min(rawVbDpadSize, maxVbDpadForCenter)
            val dpadY = bottomAnchor - dpadSize - dp(8f)

            val lrWidth = dp(if (narrow) 58f else 66f)
            val lrHeight = dp(40f)
            val utilGap = dp(if (narrow) 4f else 6f)
            val centerX = safeLeft + safeWidth / 2

            val vbDockH = dp(PORTRAIT_DOCK_BASE_DP)
            val vbCoreBarY = deckTopY + dp(8f)
            val dockBottom = vbCoreBarY + vbDockH
            val shoulderY = dockBottom + dp(16f)

            val abSize = dp(if (narrow || compact) 56f else 62f)
            val abGap = dp(10f)
            val minAbY = shoulderY + lrHeight + dp(12f)
            val maxAbY = (dpadY - abSize - dp(12f)).coerceAtLeast(minAbY)
            val abY = ((minAbY + maxAbY) / 2).coerceIn(minAbY, maxAbY)

            val selectStartW = dp(if (narrow) 46f else 54f)
            val selectStartH = dp(34f)
            val selectStartY = bottomAnchor - selectStartH - dp(8f)
            val startGap = dp(6f)

            val controls = mutableListOf<PositionedLayoutComponent>()
            val vbDockStrip = listOf(
                LayoutComponent.BUTTON_PAUSE,
                LayoutComponent.BUTTON_QUICK_SAVE,
                LayoutComponent.BUTTON_QUICK_LOAD,
                LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE,
                LayoutComponent.BUTTON_REWIND,
                LayoutComponent.BUTTON_SCREENSHOT,
                LayoutComponent.BUTTON_TOGGLE_ANALOG_STICK,
                LayoutComponent.BUTTON_WALKTHROUGH,
            )
            val maxVbBtnFit = ((safeWidth - dp(12f) - (vbDockStrip.size - 1) * utilGap) / vbDockStrip.size)
                .coerceAtLeast(dp(26f))
            val vbBtnSize = min(dp(38f), maxVbBtnFit).coerceAtLeast(dp(PORTRAIT_DOCK_SYM_MIN_DP).coerceAtMost(maxVbBtnFit))
            val vbBtnY = vbCoreBarY + ((vbDockH - vbBtnSize) / 2).coerceAtLeast(0)
            controls += centeredStrip(centerX, vbBtnY, vbBtnSize, utilGap, vbDockStrip)
            controls += PositionedLayoutComponent(Rect(safeLeft, shoulderY, lrWidth, lrHeight), LayoutComponent.BUTTON_L)
            controls += PositionedLayoutComponent(Rect(width - safeRight - lrWidth, shoulderY, lrWidth, lrHeight), LayoutComponent.BUTTON_R)

            val rightPadX = width - safeRight - dpadSize
            val btnAX = width - safeRight - abSize
            val btnBX = btnAX - abSize - abGap
            controls += PositionedLayoutComponent(Rect(btnBX, abY, abSize, abSize), LayoutComponent.BUTTON_B)
            controls += PositionedLayoutComponent(Rect(btnAX, abY, abSize, abSize), LayoutComponent.BUTTON_A)

            val vbMiddleClearW = (rightPadX - (safeLeft + dpadSize) - dp(8f)).coerceAtLeast(dp(32f))
            val clampedVbSelectStartW = min(selectStartW, ((vbMiddleClearW - startGap) / 2).coerceAtLeast(dp(16f)))
            controls += PositionedLayoutComponent(Rect(safeLeft, dpadY, dpadSize, dpadSize), LayoutComponent.DPAD)
            controls += PositionedLayoutComponent(Rect(rightPadX, dpadY, dpadSize, dpadSize), LayoutComponent.RIGHT_DPAD)
            controls += PositionedLayoutComponent(Rect(centerX - clampedVbSelectStartW - startGap / 2, selectStartY, clampedVbSelectStartW, selectStartH), LayoutComponent.BUTTON_SELECT)
            controls += PositionedLayoutComponent(Rect(centerX + startGap / 2, selectStartY, clampedVbSelectStartW, selectStartH), LayoutComponent.BUTTON_START)

            ScreenLayout(listOf(PositionedLayoutComponent(topScreenRect, LayoutComponent.TOP_SCREEN)) + controls)
        } else {
            val safeLeft = safe.left
            val safeTop = safe.top
            val safeRight = safe.right
            val safeBottom = safe.bottom
            val safeWidth = (width - safeLeft - safeRight).coerceAtLeast(240)
            val safeHeight = (height - safeTop - safeBottom).coerceAtLeast(180)
            val bottomAnchor = height - safeBottom
            val centerX = safeLeft + safeWidth / 2

            val leftRail = if (safeWidth >= dp(480f)) dp(130f) else 0
            val rightRail = if (safeWidth >= dp(480f)) dp(130f) else 0
            val centerAreaWidth = (safeWidth - leftRail - rightRail).coerceAtLeast(dp(240f))
            val topReserve = dp(8f)
            val bottomReserve = dp(42f)
            val centerAreaHeight = (safeHeight - topReserve - bottomReserve).coerceAtLeast((safeHeight * 0.66f).toInt())
            val centerAreaTop = safeTop + topReserve

            var screenH = centerAreaHeight
            var screenW = (screenH * ThreeDS.VB_SCREEN_ASPECT_RATIO).toInt()
            if (screenW > centerAreaWidth) {
                screenW = centerAreaWidth
                screenH = (screenW / ThreeDS.VB_SCREEN_ASPECT_RATIO).toInt().coerceAtLeast(60)
            }
            val screenX = safeLeft + leftRail + ((centerAreaWidth - screenW) / 2).coerceAtLeast(0)
            val screenY = centerAreaTop + ((centerAreaHeight - screenH) / 2).coerceAtLeast(0)
            val topScreenRect = Rect(screenX, screenY, screenW, screenH)

            val compactHeight = (bottomAnchor - safeTop) < dp(320f)
            val dpadSize = dp(if (compactHeight) 110f else 124f)
            val dpadY = bottomAnchor - dpadSize
            val abSize = dp(if (compactHeight) 48f else 54f)
            val abGap = dp(8f)
            val lrWidth = dp(60f)
            val lrHeight = dp(34f)
            val utilGap = dp(6f)
            val selectStartW = dp(54f)
            val selectStartH = dp(34f)
            val startGap = dp(8f)

            // Side 2x2 circular hotkey clusters clear the top-center StormWalkthroughHudHost corridor completely
            val hkClearance = dp(10f)
            val maxClusterH = (dpadY - abSize - dp(8f) - lrHeight - hkClearance - safeTop).coerceAtLeast(dp(64f))
            val preferredHk = dp(if (compactHeight) 36f else 40f)
            val utilSize = min(preferredHk, ((maxClusterH - utilGap) / 2).coerceAtLeast(dp(30f)))
            val clusterW = utilSize * 2 + utilGap
            val clusterH = utilSize * 2 + utilGap
            val shoulderTopY = safeTop + clusterH + hkClearance
            val abY = (dpadY - abSize - dp(8f)).coerceAtLeast(shoulderTopY + lrHeight + dp(6f))

            val leftClusterX = safeLeft + ((dpadSize - clusterW) / 2).coerceAtLeast(0)
            val rightRailLeft = width - safeRight - dpadSize
            val rightClusterX = rightRailLeft + ((dpadSize - clusterW) / 2).coerceAtLeast(0)

            val controls = mutableListOf<PositionedLayoutComponent>()
            val vbLeftCluster = listOf(
                LayoutComponent.BUTTON_PAUSE,
                LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE,
                LayoutComponent.BUTTON_QUICK_SAVE,
                LayoutComponent.BUTTON_QUICK_LOAD,
            )
            vbLeftCluster.forEachIndexed { idx, comp ->
                val r = idx / 2
                val c = idx % 2
                controls += PositionedLayoutComponent(
                    Rect(leftClusterX + c * (utilSize + utilGap), safeTop + r * (utilSize + utilGap), utilSize, utilSize),
                    comp,
                )
            }
            val vbRightCluster = listOf(
                LayoutComponent.BUTTON_REWIND,
                LayoutComponent.BUTTON_SCREENSHOT,
                LayoutComponent.BUTTON_TOGGLE_ANALOG_STICK,
                LayoutComponent.BUTTON_WALKTHROUGH,
            )
            vbRightCluster.forEachIndexed { idx, comp ->
                val r = idx / 2
                val c = idx % 2
                controls += PositionedLayoutComponent(
                    Rect(rightClusterX + c * (utilSize + utilGap), safeTop + r * (utilSize + utilGap), utilSize, utilSize),
                    comp,
                )
            }

            controls += PositionedLayoutComponent(Rect(safeLeft, shoulderTopY, lrWidth, lrHeight), LayoutComponent.BUTTON_L)
            controls += PositionedLayoutComponent(Rect(width - safeRight - lrWidth, shoulderTopY, lrWidth, lrHeight), LayoutComponent.BUTTON_R)

            val rightPadX = width - safeRight - dpadSize
            val btnAX = width - safeRight - abSize
            val btnBX = btnAX - abSize - abGap
            controls += PositionedLayoutComponent(Rect(btnBX, abY, abSize, abSize), LayoutComponent.BUTTON_B)
            controls += PositionedLayoutComponent(Rect(btnAX, abY, abSize, abSize), LayoutComponent.BUTTON_A)

            controls += PositionedLayoutComponent(Rect(safeLeft, dpadY, dpadSize, dpadSize), LayoutComponent.DPAD)
            controls += PositionedLayoutComponent(Rect(rightPadX, dpadY, dpadSize, dpadSize), LayoutComponent.RIGHT_DPAD)

            val selectStartY = bottomAnchor - selectStartH
            controls += PositionedLayoutComponent(Rect(centerX - selectStartW - startGap / 2, selectStartY, selectStartW, selectStartH), LayoutComponent.BUTTON_SELECT)
            controls += PositionedLayoutComponent(Rect(centerX + startGap / 2, selectStartY, selectStartW, selectStartH), LayoutComponent.BUTTON_START)

            ScreenLayout(listOf(PositionedLayoutComponent(topScreenRect, LayoutComponent.TOP_SCREEN)) + controls)
        }

        val secondaryScreenLayout = if (secondaryDisplay != null) {
            val secW = secondaryDisplay.width
            val secH = secondaryDisplay.height
            var sW = secW
            var sH = (sW / ThreeDS.VB_SCREEN_ASPECT_RATIO).toInt()
            if (sH > secH && secH > 0) {
                sH = secH
                sW = (sH * ThreeDS.VB_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(secW)
            }
            val rect = Rect(((secW - sW) / 2).coerceAtLeast(0), ((secH - sH) / 2).coerceAtLeast(0), sW.coerceAtLeast(1), sH.coerceAtLeast(1))
            ScreenLayout(listOf(PositionedLayoutComponent(rect, LayoutComponent.TOP_SCREEN)))
        } else {
            ScreenLayout()
        }

        return UILayout(mainScreenLayout, secondaryScreenLayout)
    }

    /**
     * Filters or replaces touch controls to match the active hardware revision profile or Virtual Boy.
     */
    fun applyConsoleModelControlProfile(
        layout: UILayout,
        consoleModel: Int,
        isVirtualBoy: Boolean,
        variant: UILayoutVariant,
    ): UILayout {
        if (isVirtualBoy) {
            val vbLayout = buildVirtualBoyLayout(variant)
            return vbLayout.copy(
                mainScreenLayout = vbLayout.mainScreenLayout.copy(
                    backgroundId = layout.mainScreenLayout.backgroundId,
                    backgroundMode = layout.mainScreenLayout.backgroundMode,
                ),
                secondaryScreenLayout = vbLayout.secondaryScreenLayout.copy(
                    backgroundId = layout.secondaryScreenLayout.backgroundId,
                    backgroundMode = layout.secondaryScreenLayout.backgroundMode,
                ),
            )
        }

        val hiddenForRevision: Set<LayoutComponent> = when (consoleModel) {
            // Nintendo 2DS: no C-Stick, ZL/ZR, or 3D slider
            3 -> setOf(
                LayoutComponent.C_STICK,
                LayoutComponent.BUTTON_ZL,
                LayoutComponent.BUTTON_ZR,
                LayoutComponent.SLIDER_3D_DEPTH,
            )
            // New Nintendo 2DS XL: keeps C-Stick + ZL/ZR, hides 3D slider
            5 -> setOf(LayoutComponent.SLIDER_3D_DEPTH)
            // Old 3DS / 3DS XL: no C-Stick or ZL/ZR
            1, 2 -> setOf(
                LayoutComponent.C_STICK,
                LayoutComponent.BUTTON_ZL,
                LayoutComponent.BUTTON_ZR,
            )
            else -> emptySet()
        }
        if (hiddenForRevision.isEmpty()) {
            return layout
        }
        return layout.copy(
            mainScreenLayout = layout.mainScreenLayout.copy(
                components = layout.mainScreenLayout.components?.filter { it.component !in hiddenForRevision },
            ),
            secondaryScreenLayout = layout.secondaryScreenLayout.copy(
                components = layout.secondaryScreenLayout.components?.filter { it.component !in hiddenForRevision },
            ),
        )
    }

    companion object {
        const val PORTRAIT_DOCK_BASE_DP = 48f
        const val PORTRAIT_DOCK_MIN_DP = 36f
        const val PORTRAIT_DOCK_SYM_MIN_DP = 34f
        const val LANDSCAPE_HOTKEY_MIN_DP = 44f
        const val LANDSCAPE_HOTKEY_TOP_RESERVE_DP = 102f
        const val LANDSCAPE_VERTICAL_DEFAULT_MIGRATION_KEY = "pref_3ds_landscape_vertical_default_v1"

        fun computeLandscapeStackedScreenRects(
            width: Int,
            height: Int,
            insets: Insets,
            leftRail: Int,
            rightRail: Int,
            dpFn: (Float) -> Int,
        ): Pair<Rect, Rect> {
            val safeLeft = insets.left
            val safeRight = insets.right
            val safeTop = insets.top
            val safeBottom = insets.bottom
            val centerAreaWidth = (width - safeLeft - safeRight - leftRail - rightRail).coerceAtLeast(dpFn(200f))
            val centerAreaHeight = (height - safeTop - safeBottom).coerceAtLeast(120)
            val gapPx = dpFn(2f)
            val halfH = ((centerAreaHeight - gapPx) / 2).coerceAtLeast(60)
            var topH = halfH
            var topW = (topH * ThreeDS.TOP_SCREEN_ASPECT_RATIO).toInt()
            if (topW > centerAreaWidth) {
                topW = centerAreaWidth
                topH = (topW / ThreeDS.TOP_SCREEN_ASPECT_RATIO).toInt().coerceAtLeast(48)
            }
            var botH = halfH
            var botW = (botH * ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt()
            if (botW > centerAreaWidth) {
                botW = centerAreaWidth
                botH = (botW / ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt().coerceAtLeast(48)
            }
            val totalH = topH + gapPx + botH
            val topY = safeTop + ((centerAreaHeight - totalH) / 2).coerceAtLeast(0)
            val topX = safeLeft + leftRail + ((centerAreaWidth - topW) / 2).coerceAtLeast(0)
            val botX = safeLeft + leftRail + ((centerAreaWidth - botW) / 2).coerceAtLeast(0)
            return Rect(topX, topY, topW, topH) to Rect(botX, topY + topH + gapPx, botW, botH)
        }

        fun computePortraitDualScreenGeometry(
            width: Int,
            height: Int,
            insets: Insets,
            skinEnabled: Boolean,
            dpFn: (Float) -> Int,
        ): Triple<Rect, Rect, Int> {
            val minBottom = dpFn(4f)
            val minTop = dpFn(8f)
            val minSide = dpFn(10f)
            val safe = Insets(
                left = max(insets.left, minSide),
                top = max(insets.top, minTop),
                right = max(insets.right, minSide),
                bottom = max(insets.bottom, minBottom),
            )
            val skinSideInset = if (skinEnabled) dpFn(6f) else 0
            val safeLeft = safe.left + skinSideInset
            val safeRight = safe.right + skinSideInset
            val safeTop = if (skinEnabled) max(safe.top, dpFn(28f)) else safe.top
            val safeBottom = safe.bottom
            val safeWidth = (width - safeLeft - safeRight).coerceAtLeast(120)
            val safeHeight = (height - safeTop - safeBottom).coerceAtLeast(240)
            val skinHingeGap = if (skinEnabled) dpFn(20f) else 0

            val minDeckHeight = dpFn(if (skinEnabled) 392f else 376f)
            val minScreensTotalHeight = (safeHeight * 0.44f).toInt()
            val maxScreenBudget = (safeHeight - minDeckHeight - skinHingeGap).coerceAtLeast(minScreensTotalHeight)

            var topHeight = (safeWidth / ThreeDS.TOP_SCREEN_ASPECT_RATIO).toInt()
            var topWidth = safeWidth
            var bottomWidth = (topHeight * ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(safeWidth)
            var bottomHeight = (bottomWidth / ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt()

            val totalRawHeight = topHeight + bottomHeight
            if (totalRawHeight > maxScreenBudget && totalRawHeight > 0) {
                val scale = maxScreenBudget.toFloat() / totalRawHeight.toFloat()
                topHeight = (topHeight * scale).toInt().coerceAtLeast(60)
                topWidth = (topHeight * ThreeDS.TOP_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(safeWidth)
                bottomHeight = (maxScreenBudget - topHeight).coerceAtLeast(60)
                bottomWidth = (bottomHeight * ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(safeWidth)
                bottomHeight = (bottomWidth / ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO).toInt().coerceAtMost(bottomHeight)
            }
            val topX = safeLeft + ((safeWidth - topWidth) / 2).coerceAtLeast(0)
            val topScreenView = Rect(topX, safeTop, topWidth, topHeight)
            val bottomX = safeLeft + ((safeWidth - bottomWidth) / 2).coerceAtLeast(0)
            val bottomScreenView = Rect(bottomX, safeTop + topHeight + skinHingeGap, bottomWidth, bottomHeight)
            val screensBottom = safeTop + topHeight + skinHingeGap + bottomHeight
            return Triple(topScreenView, bottomScreenView, screensBottom)
        }

        fun computeDefaultPortraitScreenRects(
            surfaceW: Int,
            surfaceH: Int,
            density: Float,
            skinEnabled: Boolean,
        ): Pair<Rect, Rect> {
            val (topRect, bottomRect, _) = computePortraitDualScreenGeometry(
                width = surfaceW,
                height = surfaceH,
                insets = Insets.Zero,
                skinEnabled = skinEnabled,
                dpFn = { (it * density).toInt() },
            )
            return topRect to bottomRect
        }
    }
}
