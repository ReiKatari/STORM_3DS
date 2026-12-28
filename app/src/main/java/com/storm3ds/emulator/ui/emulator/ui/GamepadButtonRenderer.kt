package com.storm3ds.emulator.ui.emulator.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.storm3ds.emulator.ui.theme.SpaceGroteskExtraBold
import kotlin.math.roundToInt

/**
 * Ported from STORM NES GamepadButtonRenderer.kt.
 * Uses Jetpack Compose graphicsLayer 3D tilt/press compression and SpaceGrotesk ExtraBold.
 */
@Composable
fun StormConcaveCircleButton(
    label: String,
    center: Offset,
    radius: Float,
    topColor: Color,
    bottomColor: Color,
    borderGlow: Color,
    textColor: Color,
    pressed: Boolean,
    overrideIcon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val padPx = with(density) { 6.dp.toPx() }
    val boxR = radius + padPx
    val boxDp = with(density) { (boxR * 2f).toDp() }
    val skirtDepthPx = with(density) { 4.4.dp.toPx() }.coerceAtMost(radius * 0.20f)
    val pressAnim by animateFloatAsState(
        if (pressed) 1f else 0f,
        spring(stiffness = 780f, dampingRatio = 0.72f),
        label = "3dsCirclePress_$label",
    )
    val normalStrokePx = with(density) { 1.4.dp.toPx() }
    val pressedStrokePx = with(density) { 2.5.dp.toPx() }
    val skirtDark = remember(bottomColor) { lerp(bottomColor, Color.Black, 0.58f) }
    val skirtMid = remember(bottomColor) { lerp(bottomColor, Color.Black, 0.34f) }

    Box(
        modifier = modifier
            .offset { IntOffset((center.x - boxR).roundToInt(), (center.y - boxR).roundToInt()) }
            .size(boxDp)
            .drawBehind {
                val c = Offset(boxR, boxR)
                val capY = c.y + skirtDepthPx * 0.80f * pressAnim
                val capR = radius * (1f - 0.032f * pressAnim)

                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xCC030509), Color(0x88070B12), Color.Transparent),
                        Offset(c.x, c.y + skirtDepthPx * 0.45f),
                        radius + padPx * 0.85f,
                    ),
                    radius = radius + padPx * 0.85f,
                    center = Offset(c.x, c.y + skirtDepthPx * 0.45f),
                )
                drawCircle(
                    lerp(Color.White.copy(alpha = 0.14f), borderGlow.copy(alpha = 0.55f), pressAnim),
                    radius + 1.8f,
                    Offset(c.x, c.y + skirtDepthPx * 0.35f),
                    style = Stroke(width = 1.6f),
                )

                if (pressAnim > 0.01f) {
                    val glowR = radius * (1.16f + 0.14f * pressAnim)
                    drawCircle(
                        Brush.radialGradient(listOf(borderGlow.copy(alpha = 0.44f * pressAnim), Color.Transparent), Offset(c.x, capY), glowR),
                        glowR,
                        Offset(c.x, capY),
                    )
                }

                val baseSkirtY = c.y + skirtDepthPx * (1f - 0.12f * pressAnim)
                drawCircle(Color.Black.copy(alpha = 0.56f), capR * 1.01f, Offset(c.x, baseSkirtY + 2f))
                for (step in 3 downTo 1) {
                    val t = step / 3f
                    drawCircle(lerp(skirtMid, skirtDark, t), capR, Offset(c.x, capY + (baseSkirtY - capY) * t))
                }

                val capCenter = Offset(c.x, capY)
                drawCircle(
                    Brush.verticalGradient(listOf(lerp(topColor, Color.White, 0.18f), bottomColor), capY - capR, capY + capR),
                    capR,
                    capCenter,
                )
                val dishR = capR * 0.78f
                drawCircle(
                    Brush.verticalGradient(listOf(lerp(bottomColor, Color.Black, 0.24f), lerp(bottomColor, topColor, 0.65f)), capY - dishR, capY + dishR),
                    dishR,
                    capCenter,
                )
                drawArc(
                    color = lerp(Color.White.copy(alpha = 0.30f), borderGlow.copy(alpha = 0.75f), pressAnim),
                    startAngle = 205f,
                    sweepAngle = 130f,
                    useCenter = false,
                    topLeft = Offset(c.x - capR + 2.5f, capY - capR + 2.5f),
                    size = Size((capR - 2.5f) * 2f, (capR - 2.5f) * 2f),
                    style = Stroke(width = 2.0f, cap = StrokeCap.Round),
                )
                drawCircle(
                    lerp(borderGlow.copy(alpha = 0.70f), borderGlow, pressAnim),
                    capR - 0.8f,
                    capCenter,
                    style = Stroke(width = normalStrokePx + (pressedStrokePx - normalStrokePx) * pressAnim),
                )
                if (pressAnim > 0.01f) {
                    drawCircle(borderGlow.copy(alpha = 0.42f * pressAnim), dishR, capCenter, style = Stroke(width = 1.6f))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val labelFontSp = remember(radius, label) {
            val baseSp = (radius / density.density * 0.60f).coerceIn(13f, 22f)
            if (label.length >= 2) (baseSp * 0.78f).sp else baseSp.sp
        }
        Box(
            modifier = Modifier.graphicsLayer {
                val s = 1f - 0.032f * pressAnim
                scaleX = s
                scaleY = s
                translationY = skirtDepthPx * 0.80f * pressAnim
            },
            contentAlignment = Alignment.Center,
        ) {
            if (overrideIcon != null) {
                Icon(overrideIcon, contentDescription = label, tint = textColor, modifier = Modifier.size(with(density) { (radius * 0.90f).toDp() }))
            } else {
                Text(
                    text = label,
                    color = textColor,
                    fontFamily = SpaceGroteskExtraBold,
                    fontSize = labelFontSp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
fun StormPillButton(
    label: String,
    center: Offset,
    widthPx: Float,
    heightPx: Float,
    bgColor: Color,
    borderColor: Color,
    glowColor: Color,
    textColor: Color,
    pressed: Boolean,
    overrideIcon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val wDp = with(density) { widthPx.toDp() }
    val hDp = with(density) { heightPx.toDp() }
    val skirtPx = with(density) { 2.6.dp.toPx() }.coerceAtMost(heightPx * 0.22f)
    val pressAnim by animateFloatAsState(
        if (pressed) 1f else 0f,
        spring(stiffness = 780f, dampingRatio = 0.72f),
        label = "3dsPillPress_$label",
    )
    val corner = remember(heightPx) { CornerRadius(heightPx / 2f, heightPx / 2f) }
    val normalStroke = with(density) { 1.2.dp.toPx() }
    val pressedStroke = with(density) { 2.1.dp.toPx() }
    val skirtCol = remember(bgColor) { lerp(bgColor, Color.Black, 0.56f) }

    Box(
        modifier = modifier
            .offset { IntOffset((center.x - widthPx / 2f).roundToInt(), (center.y - heightPx / 2f).roundToInt()) }
            .size(wDp, hDp)
            .drawBehind {
                val skirtOffset = skirtPx * (1f - 0.72f * pressAnim)
                drawRoundRect(Color.Black.copy(alpha = 0.50f), Offset(0f, skirtOffset + 1.5f), Size(widthPx, heightPx), corner)
                drawRoundRect(skirtCol, Offset(0f, skirtOffset), Size(widthPx, heightPx), corner)
                if (pressAnim > 0.01f) {
                    val glowR = widthPx * 0.62f
                    drawCircle(
                        Brush.radialGradient(listOf(glowColor.copy(alpha = 0.38f * pressAnim), Color.Transparent), Offset(widthPx * 0.5f, heightPx * 0.5f), glowR),
                        glowR,
                    )
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = 1f - 0.05f * pressAnim
                    scaleX = s
                    scaleY = s
                    translationY = skirtPx * 0.75f * pressAnim
                }
                .drawBehind {
                    drawRoundRect(
                        Brush.verticalGradient(listOf(lerp(bgColor, Color.White, 0.12f * (1f - pressAnim)), lerp(bgColor, glowColor.copy(alpha = 0.48f), pressAnim))),
                        cornerRadius = corner,
                    )
                    drawRoundRect(
                        lerp(borderColor.copy(alpha = 0.85f), glowColor, pressAnim),
                        cornerRadius = corner,
                        style = Stroke(width = normalStroke + (pressedStroke - normalStroke) * pressAnim),
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            if (overrideIcon != null) {
                Icon(overrideIcon, contentDescription = label, tint = textColor, modifier = Modifier.size(with(density) { (minOf(widthPx, heightPx) * 0.60f).toDp() }))
            } else {
                Text(
                    text = label,
                    color = textColor,
                    fontFamily = SpaceGroteskExtraBold,
                    fontSize = remember(heightPx, density.density) { (heightPx / density.density * 0.34f).coerceIn(8.5f, 11.5f).sp },
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 0.4.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
fun StormShoulderButton(
    label: String,
    isLeft: Boolean,
    center: Offset,
    widthPx: Float,
    heightPx: Float,
    topColor: Color,
    bottomColor: Color,
    borderGlow: Color,
    textColor: Color,
    pressed: Boolean,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val wDp = with(density) { widthPx.toDp() }
    val hDp = with(density) { heightPx.toDp() }
    val skirtPx = with(density) { 3.5.dp.toPx() }.coerceAtMost(heightPx * 0.25f)
    val pressAnim by animateFloatAsState(
        if (pressed) 1f else 0f,
        spring(stiffness = 780f, dampingRatio = 0.72f),
        label = "3dsShoulderPress_$label",
    )
    val normalStrokePx = with(density) { 1.4.dp.toPx() }
    val pressedStrokePx = with(density) { 2.4.dp.toPx() }

    val bumperPath = remember(isLeft, widthPx, heightPx) {
        val outerTopR = heightPx * 0.72f
        val innerTopR = heightPx * 0.28f
        val bottomR = heightPx * 0.26f
        val tl = if (isLeft) outerTopR else innerTopR
        val tr = if (isLeft) innerTopR else outerTopR
        Path().apply {
            addRoundRect(
                RoundRect(
                    Rect(0f, 0f, widthPx, heightPx),
                    CornerRadius(tl, tl),
                    CornerRadius(tr, tr),
                    CornerRadius(bottomR, bottomR),
                    CornerRadius(bottomR, bottomR),
                ),
            )
        }
    }

    Box(
        modifier = modifier
            .offset { IntOffset((center.x - widthPx / 2f).roundToInt(), (center.y - heightPx / 2f).roundToInt()) }
            .size(wDp, hDp)
            .graphicsLayer {
                val s = 1f - 0.06f * pressAnim
                scaleX = s
                scaleY = s
                translationY = skirtPx * 0.85f * pressAnim
            }
            .drawBehind {
                if (pressAnim > 0.01f) {
                    val glowR = widthPx * 0.60f
                    drawCircle(
                        Brush.radialGradient(listOf(borderGlow.copy(alpha = 0.36f * pressAnim), Color.Transparent), Offset(widthPx * 0.5f, heightPx * 0.5f), glowR),
                        glowR,
                    )
                }
                drawPath(bumperPath, Brush.verticalGradient(listOf(lerp(topColor, bottomColor, pressAnim * 0.65f), lerp(bottomColor, borderGlow.copy(alpha = 0.45f), pressAnim * 0.40f)), 0f, heightPx))
                drawPath(bumperPath, lerp(borderGlow.copy(alpha = 0.72f), borderGlow, pressAnim), style = Stroke(width = normalStrokePx + (pressedStrokePx - normalStrokePx) * pressAnim, join = StrokeJoin.Round))
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontFamily = SpaceGroteskExtraBold,
            fontSize = 13.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun StormQuickHotkeyButton(
    icon: ImageVector,
    contentDescription: String,
    sizeWPx: Float,
    sizeHPx: Float,
    accent: Color,
    borderGlow: Color,
    active: Boolean,
    pressed: Boolean,
    alpha: Float,
    shape: Shape = CircleShape,
    pulseWhenActive: Boolean = false,
    speedBadgeText: String? = null,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val wDp = with(density) { sizeWPx.toDp() }
    val hDp = with(density) { sizeHPx.toDp() }
    val iconDp = with(density) { (minOf(sizeWPx, sizeHPx) * 0.53f).toDp().coerceIn(13.dp, 21.dp) }
    val pressAnim by animateFloatAsState(
        if (pressed) 1f else 0f,
        spring(stiffness = 780f, dampingRatio = 0.72f),
        label = "3dsQuickBtnPress",
    )
    val activeAnim by animateFloatAsState(if (active) 1f else 0f, tween(220), label = "3dsQuickBtnActive")
    val pulsePhase = if (active && pulseWhenActive) {
        val t = rememberInfiniteTransition(label = "3dsQuickPulse")
        val p by t.animateFloat(
            initialValue = 0.50f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "3dsQuickPulsePhase",
        )
        p
    } else {
        1.0f
    }
    val resolvedShape = CircleShape
    val bgTop by animateColorAsState(
        if (active) accent.copy(alpha = 0.36f) else Color(0xCC111827),
        tween(220),
        label = "3dsQuickBgTop",
    )
    val borderCol by animateColorAsState(
        if (active || pressed) accent else borderGlow.copy(alpha = 0.44f),
        tween(220),
        label = "3dsQuickBorder",
    )
    val iconTint by animateColorAsState(if (active || pressed) Color.White else accent, tween(220), label = "3dsQuickTint")
    val pressDepthPx = with(density) { 2.0.dp.toPx() }

    Box(
        modifier = modifier
            .size(wDp, hDp)
            .graphicsLayer {
                val s = (1f + 0.05f * activeAnim) * (1f - 0.08f * pressAnim)
                scaleX = s
                scaleY = s
                translationY = pressDepthPx * pressAnim
            }
            .drawBehind {
                if (pressAnim > 0.01f || activeAnim > 0.01f) {
                    val intensity = maxOf(0.55f * activeAnim * pulsePhase, pressAnim)
                    val ringR = minOf(sizeWPx, sizeHPx) * (0.58f + 0.14f * maxOf(pressAnim, activeAnim * pulsePhase * 0.6f))
                    drawCircle(
                        brush = Brush.radialGradient(listOf(accent.copy(alpha = 0.42f * intensity), Color.Transparent), Offset(sizeWPx / 2f, sizeHPx / 2f), ringR),
                        radius = ringR,
                        center = Offset(sizeWPx / 2f, sizeHPx / 2f),
                    )
                }
            }
            .alpha(alpha.coerceIn(0.45f, 1f))
            .shadow(if (active) 8.dp else 4.dp, resolvedShape, spotColor = if (active) accent else borderGlow)
            .clip(resolvedShape)
            .background(Brush.verticalGradient(listOf(bgTop, Color(0xDD090C14))))
            .border(if (active || pressed) 1.6.dp else 1.0.dp, borderCol, resolvedShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = iconTint, modifier = Modifier.size(iconDp))
        if (!speedBadgeText.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(1.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xE60B0F1A))
                    .border(0.6.dp, accent.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 2.5.dp, vertical = 0.5.dp),
            ) {
                Text(
                    text = speedBadgeText,
                    color = Color.White,
                    fontSize = 7.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
fun StormComposeDepth3dSlider(
    widthPx: Float,
    heightPx: Float,
    depthPercent: Int,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val frac = (depthPercent.coerceIn(0, 100) / 100f)
    Box(modifier = modifier.size(with(density) { widthPx.toDp() }, with(density) { heightPx.toDp() })) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val pad = size.width * 0.35f
            val trackTop = pad
            val trackBot = (size.height - pad).coerceAtLeast(trackTop + 4f)
            val trackW = (size.width * 0.24f).coerceAtLeast(3f)
            drawRoundRect(Color(0xCC0D1320), Offset(cx - trackW / 2f, trackTop), Size(trackW, trackBot - trackTop), CornerRadius(trackW / 2f, trackW / 2f))
            val thumbY = trackBot - (trackBot - trackTop) * frac
            drawRoundRect(accent.copy(alpha = 0.85f), Offset(cx - trackW / 2f, thumbY), Size(trackW, trackBot - thumbY), CornerRadius(trackW / 2f, trackW / 2f))
            val knobW = size.width * 0.78f
            val knobH = (size.height * 0.22f).coerceAtLeast(10f)
            drawRoundRect(Color(0xFF1F2937), Offset(cx - knobW / 2f, thumbY - knobH / 2f), Size(knobW, knobH), CornerRadius(4f, 4f))
            drawRoundRect(if (depthPercent > 0) accent else Color(0x8894A3B8), Offset(cx - knobW / 2f, thumbY - knobH / 2f), Size(knobW, knobH), CornerRadius(4f, 4f), style = Stroke(width = 1.6f))
        }
    }
}
