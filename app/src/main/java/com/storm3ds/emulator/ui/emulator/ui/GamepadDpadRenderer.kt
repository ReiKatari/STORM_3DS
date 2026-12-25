package com.storm3ds.emulator.ui.emulator.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storm3ds.emulator.domain.model.Input
import com.storm3ds.emulator.ui.common.views.ButtonStylePalette
import com.storm3ds.emulator.ui.theme.SpaceGroteskExtraBold
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Ported from STORM NES GamepadDpadRenderer.kt + GamepadDpadDrawHelpers.kt.
 * Uses Jetpack Compose graphicsLayer 3D perspective tilt and press compression.
 */
@Composable
fun StormModern3DDpad(
    center: Offset,
    radius: Float,
    palette: ButtonStylePalette,
    dpadStyle: DpadStyle,
    upPressed: Boolean,
    downPressed: Boolean,
    leftPressed: Boolean,
    rightPressed: Boolean,
    floatingActive: Boolean = false,
    floatingOrigin: Offset = Offset.Zero,
    floatingThumb: Offset = Offset.Zero,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val dpadSpring = remember { spring<Float>(stiffness = 780f, dampingRatio = 0.72f) }
    val upAnim by animateFloatAsState(if (upPressed) 1f else 0f, dpadSpring, label = "3dsDpadUp")
    val downAnim by animateFloatAsState(if (downPressed) 1f else 0f, dpadSpring, label = "3dsDpadDown")
    val leftAnim by animateFloatAsState(if (leftPressed) 1f else 0f, dpadSpring, label = "3dsDpadLeft")
    val rightAnim by animateFloatAsState(if (rightPressed) 1f else 0f, dpadSpring, label = "3dsDpadRight")

    val dpadBgTop = remember(palette) { Color(palette.thumbLight) }
    val dpadBgBottom = remember(palette) { Color(palette.thumbDark) }
    val dpadBorder = remember(palette) { Color(palette.housingStroke) }
    val glow = remember(palette) { Color(palette.accentGlow) }
    val labelCol = remember(palette) { Color(palette.labelText) }

    when (dpadStyle) {
        DpadStyle.FLOATING -> {
            if (!floatingActive) return
            val maxR = radius * 0.86f
            val dx = floatingThumb.x - floatingOrigin.x
            val dy = floatingThumb.y - floatingOrigin.y
            val dist = hypot(dx, dy)
            val knobPos = if (dist > maxR && dist > 0f) {
                Offset(floatingOrigin.x + dx / dist * maxR, floatingOrigin.y + dy / dist * maxR)
            } else {
                floatingThumb
            }
            val press = (dist / maxR).coerceIn(0f, 1f)
            Canvas(modifier = modifier.fillMaxSize()) {
                drawStickGateAndKnob(
                    origin = floatingOrigin,
                    knobCenter = knobPos,
                    trackR = maxR,
                    knobR = maxR * 0.50f,
                    press = press,
                    topCol = dpadBgTop,
                    botCol = dpadBgBottom,
                    borderCol = dpadBorder,
                    glowCol = glow,
                )
            }
            return
        }
        DpadStyle.STICK -> {
            val tiltX = rightAnim - leftAnim
            val tiltY = downAnim - upAnim
            val press = maxOf(upAnim, downAnim, leftAnim, rightAnim)
            val trackR = radius * 0.90f
            val knobOffset = Offset(tiltX * trackR * 0.42f, tiltY * trackR * 0.42f)
            Canvas(modifier = modifier.fillMaxSize()) {
                drawStickGateAndKnob(
                    origin = center,
                    knobCenter = center + knobOffset,
                    trackR = trackR,
                    knobR = trackR * 0.56f,
                    press = press,
                    topCol = dpadBgTop,
                    botCol = dpadBgBottom,
                    borderCol = dpadBorder,
                    glowCol = glow,
                )
            }
            return
        }
        DpadStyle.CROSS -> Unit
    }

    val skirtDepthPx = with(density) { 5.5.dp.toPx() }.coerceAtMost(radius * 0.14f)
    val armWidth = radius * 0.56f
    val armLen = radius * 1.80f
    val outerCornerR = armWidth * 0.21f
    val innerFilletR = armWidth * 0.16f
    val bevelInsetPx = with(density) { 2.8.dp.toPx() }.coerceAtMost(armWidth * 0.14f)
    val boxHalf = radius * 1.18f
    val boxDp = with(density) { (boxHalf * 2f).toDp() }
    val normalStrokePx = with(density) { 1.4.dp.toPx() }
    val pressedStrokePx = with(density) { 2.3.dp.toPx() }

    val crossPathLocal = remember(boxHalf, armWidth, armLen, outerCornerR, innerFilletR) {
        buildUnifiedCrossPath(boxHalf, boxHalf, armWidth, armLen, outerCornerR, innerFilletR)
    }
    val innerCrossPathLocal = remember(boxHalf, armWidth, armLen, outerCornerR, innerFilletR, bevelInsetPx) {
        buildUnifiedCrossPath(
            cx = boxHalf,
            cy = boxHalf,
            armWidth = (armWidth - bevelInsetPx * 2f).coerceAtLeast(8f),
            armLen = (armLen - bevelInsetPx * 2f).coerceAtLeast(16f),
            outerCornerRadius = (outerCornerR - bevelInsetPx * 0.4f).coerceAtLeast(1f),
            innerFilletRadius = (innerFilletR + bevelInsetPx * 0.3f).coerceAtLeast(1f),
        )
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val tiltX = rightAnim - leftAnim
        val tiltY = downAnim - upAnim
        val press = maxOf(upAnim, downAnim, leftAnim, rightAnim)

        drawCrossSocketHousing(center, armWidth, armLen, outerCornerR, innerFilletR, dpadBorder, glow, press)

        val capAnchor = Offset(
            center.x + tiltX * skirtDepthPx * 0.14f,
            center.y + press * skirtDepthPx * 0.36f + tiltY * skirtDepthPx * 0.22f,
        )
        val skirtBase = Offset(
            center.x - tiltX * skirtDepthPx * 0.24f,
            center.y + skirtDepthPx * (1f - 0.30f * downAnim + 0.22f * upAnim),
        )
        val skirtDark = lerp(dpadBgBottom, Color.Black, 0.62f)
        val skirtMid = lerp(dpadBgBottom, Color.Black, 0.38f)

        drawPath(
            buildUnifiedCrossPath(skirtBase.x, skirtBase.y + 3f, armWidth, armLen, outerCornerR, innerFilletR),
            Color.Black.copy(alpha = 0.56f),
        )
        for (step in 5 downTo 1) {
            val t = step / 5f
            val lx = skirtBase.x + (capAnchor.x - skirtBase.x) * (1f - t)
            val ly = skirtBase.y + (capAnchor.y - skirtBase.y) * (1f - t)
            drawPath(
                buildUnifiedCrossPath(lx, ly, armWidth, armLen, outerCornerR, innerFilletR),
                lerp(skirtMid, skirtDark, t),
            )
        }
    }

    Box(
        modifier = modifier
            .offset { IntOffset((center.x - boxHalf).roundToInt(), (center.y - boxHalf).roundToInt()) }
            .size(boxDp)
            .graphicsLayer {
                val tiltX = rightAnim - leftAnim
                val tiltY = downAnim - upAnim
                val press = maxOf(upAnim, downAnim, leftAnim, rightAnim)
                rotationX = -tiltY * 8.5f
                rotationY = tiltX * 8.5f
                cameraDistance = 28f * density.density
                scaleX = 1f - 0.015f * press
                scaleY = 1f - 0.015f * press
                translationX = tiltX * skirtDepthPx * 0.14f
                translationY = press * skirtDepthPx * 0.36f + tiltY * skirtDepthPx * 0.22f
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val c = Offset(boxHalf, boxHalf)
            val tiltX = rightAnim - leftAnim
            val tiltY = downAnim - upAnim
            val press = maxOf(upAnim, downAnim, leftAnim, rightAnim)
            val strokeW = normalStrokePx + (pressedStrokePx - normalStrokePx) * press
            drawSculptedCrossCap(
                c = c,
                outerPath = crossPathLocal,
                innerPath = innerCrossPathLocal,
                armWidth = armWidth,
                armLen = armLen,
                dpadBgTop = dpadBgTop,
                dpadBgBottom = dpadBgBottom,
                dpadBorder = dpadBorder,
                glow = glow,
                labelColor = labelCol,
                upAnim = upAnim,
                downAnim = downAnim,
                leftAnim = leftAnim,
                rightAnim = rightAnim,
                tiltX = tiltX,
                tiltY = tiltY,
                press = press,
                strokeW = strokeW,
            )
        }
    }
}

@Composable
fun StormComposeCirclePad(
    sizePx: Float,
    axisX: Float,
    axisY: Float,
    palette: ButtonStylePalette,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val wellBg = remember(palette) { Color(palette.housingBg) }
    val rim = remember(palette) { Color(palette.housingStroke) }
    val capTop = remember(palette) { Color(palette.thumbLight) }
    val capBot = remember(palette) { Color(palette.thumbDark) }
    val glow = remember(palette) { Color(palette.accentGlow) }
    val mag = hypot(axisX, axisY).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .size(with(density) { sizePx.toDp() })
            .graphicsLayer {
                rotationX = -axisY * 5f
                rotationY = axisX * 5f
                cameraDistance = 24f * density.density
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val s = min(size.width, size.height)
            val c = Offset(size.width / 2f, size.height / 2f)
            val outerR = s * 0.44f
            val thumbR = s * 0.25f
            val maxTravel = (outerR - thumbR * 0.85f).coerceAtLeast(1f)

            drawCircle(lerp(wellBg, Color.Black, 0.45f), outerR, c)
            drawCircle(Color.Black.copy(alpha = 0.35f), outerR - 3f, c, style = Stroke(width = 6f))
            drawCircle(lerp(rim, glow, mag * 0.5f), outerR, c, style = Stroke(width = 3f))

            val tickIn = outerR * 0.80f
            val tickOut = outerR * 0.94f
            drawLine(rim, Offset(c.x, c.y - tickOut), Offset(c.x, c.y - tickIn), strokeWidth = 2.2f, cap = StrokeCap.Round)
            drawLine(rim, Offset(c.x, c.y + tickIn), Offset(c.x, c.y + tickOut), strokeWidth = 2.2f, cap = StrokeCap.Round)
            drawLine(rim, Offset(c.x - tickOut, c.y), Offset(c.x - tickIn, c.y), strokeWidth = 2.2f, cap = StrokeCap.Round)
            drawLine(rim, Offset(c.x + tickIn, c.y), Offset(c.x + tickOut, c.y), strokeWidth = 2.2f, cap = StrokeCap.Round)

            val thumbC = Offset(c.x + axisX * maxTravel, c.y + axisY * maxTravel)
            drawCircle(Color.Black.copy(alpha = 0.42f), thumbR * 1.03f, Offset(thumbC.x + 1.5f, thumbC.y + 2.5f))
            if (mag > 0.05f) {
                drawCircle(glow.copy(alpha = 0.28f + 0.40f * mag), thumbR * 1.15f, thumbC)
            }
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(lerp(capTop, Color.White, 0.16f), capBot),
                    center = Offset(thumbC.x - thumbR * 0.25f, thumbC.y - thumbR * 0.28f),
                    radius = thumbR * 1.4f,
                ),
                radius = thumbR,
                center = thumbC,
            )
            val grooveCol = rim.copy(alpha = 0.45f)
            drawCircle(grooveCol, thumbR * 0.80f, thumbC, style = Stroke(width = 1.8f))
            drawCircle(grooveCol, thumbR * 0.58f, thumbC, style = Stroke(width = 1.8f))
            drawCircle(grooveCol, thumbR * 0.36f, thumbC, style = Stroke(width = 1.8f))
            drawCircle(lerp(capBot, Color.Black, 0.18f), thumbR * 0.28f, thumbC)
            drawArc(
                color = Color.White.copy(alpha = 0.38f),
                startAngle = 195f,
                sweepAngle = 140f,
                useCenter = false,
                topLeft = Offset(thumbC.x - thumbR + 1.5f, thumbC.y - thumbR + 1.5f),
                size = Size((thumbR - 1.5f) * 2f, (thumbR - 1.5f) * 2f),
                style = Stroke(width = 2.0f, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
fun StormComposeCStick(
    sizePx: Float,
    axisX: Float,
    axisY: Float,
    palette: ButtonStylePalette,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val bezelBg = remember(palette) { Color(palette.housingBg) }
    val bezelStroke = remember(palette) { Color(palette.housingStroke) }
    val nubTop = remember(palette) { Color(palette.thumbLight) }
    val nubBot = remember(palette) { Color(palette.thumbDark) }
    val glow = remember(palette) { Color(palette.accentGlow) }
    val labelCol = remember(palette) { Color(palette.labelText) }
    val mag = hypot(axisX, axisY).coerceIn(0f, 1f)
    val maxTravelDp = with(density) { (sizePx * 0.19f).toDp() }

    Box(
        modifier = modifier.size(with(density) { sizePx.toDp() }),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val s = min(size.width, size.height)
            val c = Offset(size.width / 2f, size.height / 2f)
            val bezelR = s * 0.44f
            val nubR = s * 0.25f
            val maxTravel = (bezelR - nubR * 0.85f).coerceAtLeast(1f)

            drawCircle(bezelBg, bezelR, c)
            drawCircle(bezelStroke, bezelR, c, style = Stroke(width = 2.5f))
            val dotR = s * 0.025f
            val dotDist = bezelR * 0.85f
            drawCircle(bezelStroke, dotR, Offset(c.x, c.y - dotDist))
            drawCircle(bezelStroke, dotR, Offset(c.x, c.y + dotDist))
            drawCircle(bezelStroke, dotR, Offset(c.x - dotDist, c.y))
            drawCircle(bezelStroke, dotR, Offset(c.x + dotDist, c.y))

            if (mag > 0.06f) {
                val angleDeg = Math.toDegrees(atan2(axisY.toDouble(), axisX.toDouble())).toFloat()
                val arcR = bezelR * 0.90f
                drawArc(
                    color = glow.copy(alpha = (0.35f + 0.65f * mag).coerceIn(0f, 1f)),
                    startAngle = angleDeg - 38f,
                    sweepAngle = 76f,
                    useCenter = false,
                    topLeft = Offset(c.x - arcR, c.y - arcR),
                    size = Size(arcR * 2f, arcR * 2f),
                    style = Stroke(width = 4.2f, cap = StrokeCap.Round),
                )
            }

            val nubC = Offset(c.x + axisX * maxTravel, c.y + axisY * maxTravel)
            drawCircle(Color.Black.copy(alpha = 0.45f), nubR * 1.03f, Offset(nubC.x + 1.5f, nubC.y + 2.5f))
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(nubTop, nubBot),
                    center = Offset(nubC.x - nubR * 0.25f, nubC.y - nubR * 0.30f),
                    radius = nubR * 1.35f,
                ),
                radius = nubR,
                center = nubC,
            )
            val dishR = nubR * 0.72f
            drawCircle(Brush.linearGradient(listOf(nubBot, nubTop), Offset(nubC.x - dishR, nubC.y - dishR), Offset(nubC.x + dishR, nubC.y + dishR)), dishR, nubC)
            val rimCol = if (mag > 0.06f) glow else Color.White.copy(alpha = 0.40f)
            drawCircle(rimCol, dishR, nubC, style = Stroke(width = 2.0f))
            drawCircle(rimCol, nubR, nubC, style = Stroke(width = 2.0f))
        }
        Text(
            text = "C",
            color = labelCol.copy(alpha = 0.85f),
            fontFamily = SpaceGroteskExtraBold,
            fontWeight = FontWeight.ExtraBold,
            fontSize = with(density) { (sizePx * 0.14f).toSp() },
            textAlign = TextAlign.Center,
            modifier = Modifier
                .offset(x = maxTravelDp * axisX, y = maxTravelDp * axisY)
                .graphicsLayer {
                    scaleX = 1f - 0.06f * mag
                    scaleY = 1f - 0.06f * mag
                },
        )
    }
}

private fun DrawScope.drawStickGateAndKnob(
    origin: Offset,
    knobCenter: Offset,
    trackR: Float,
    knobR: Float,
    press: Float,
    topCol: Color,
    botCol: Color,
    borderCol: Color,
    glowCol: Color,
) {
    drawCircle(lerp(botCol, Color.Black, 0.55f).copy(alpha = 0.78f), trackR, origin)
    drawCircle(lerp(borderCol.copy(alpha = 0.50f), glowCol.copy(alpha = 0.75f), press * 0.45f), trackR, origin, style = Stroke(width = 2.0f))
    val tick = trackR * 0.14f
    drawLine(borderCol.copy(alpha = 0.55f), Offset(origin.x, origin.y - trackR), Offset(origin.x, origin.y - trackR + tick), strokeWidth = 2f)
    drawLine(borderCol.copy(alpha = 0.55f), Offset(origin.x, origin.y + trackR - tick), Offset(origin.x, origin.y + trackR), strokeWidth = 2f)
    drawLine(borderCol.copy(alpha = 0.55f), Offset(origin.x - trackR, origin.y), Offset(origin.x - trackR + tick, origin.y), strokeWidth = 2f)
    drawLine(borderCol.copy(alpha = 0.55f), Offset(origin.x + trackR - tick, origin.y), Offset(origin.x + trackR, origin.y), strokeWidth = 2f)

    drawCircle(Color.Black.copy(alpha = 0.48f), knobR * 1.04f, Offset(knobCenter.x, knobCenter.y + 3f))
    if (press > 0.02f) {
        drawCircle(glowCol.copy(alpha = 0.34f * press), knobR * 1.24f, knobCenter)
    }
    drawCircle(
        brush = Brush.radialGradient(
            listOf(lerp(topCol, Color.White, 0.18f), botCol),
            center = Offset(knobCenter.x - knobR * 0.25f, knobCenter.y - knobR * 0.25f),
            radius = knobR * 1.4f,
        ),
        radius = knobR,
        center = knobCenter,
    )
    drawCircle(lerp(borderCol, glowCol, press), knobR, knobCenter, style = Stroke(width = 2.0f + 1.2f * press))
}

internal fun buildUnifiedCrossPath(
    cx: Float,
    cy: Float,
    armWidth: Float,
    armLen: Float,
    outerCornerRadius: Float,
    innerFilletRadius: Float,
): Path {
    val hw = armWidth * 0.5f
    val hl = armLen * 0.5f
    val maxCorner = (hl - hw) * 0.45f
    val rOut = outerCornerRadius.coerceIn(1f, minOf(hw * 0.85f, maxCorner).coerceAtLeast(1f))
    val rIn = innerFilletRadius.coerceIn(1f, (hl - hw - rOut).coerceAtLeast(1f))

    val x0 = cx - hl
    val x1 = cx - hw
    val x2 = cx + hw
    val x3 = cx + hl
    val y0 = cy - hl
    val y1 = cy - hw
    val y2 = cy + hw
    val y3 = cy + hl

    return Path().apply {
        moveTo(x1 + rOut, y0)
        lineTo(x2 - rOut, y0)
        quadraticTo(x2, y0, x2, y0 + rOut)
        lineTo(x2, y1 - rIn)
        quadraticTo(x2, y1, x2 + rIn, y1)
        lineTo(x3 - rOut, y1)
        quadraticTo(x3, y1, x3, y1 + rOut)
        lineTo(x3, y2 - rOut)
        quadraticTo(x3, y2, x3 - rOut, y2)
        lineTo(x2 + rIn, y2)
        quadraticTo(x2, y2, x2, y2 + rIn)
        lineTo(x2, y3 - rOut)
        quadraticTo(x2, y3, x2 - rOut, y3)
        lineTo(x1 + rOut, y3)
        quadraticTo(x1, y3, x1, y3 - rOut)
        lineTo(x1, y2 + rIn)
        quadraticTo(x1, y2, x1 - rIn, y2)
        lineTo(x0 + rOut, y2)
        quadraticTo(x0, y2, x0, y2 - rOut)
        lineTo(x0, y1 + rOut)
        quadraticTo(x0, y1, x0 + rOut, y1)
        lineTo(x1 - rIn, y1)
        quadraticTo(x1, y1, x1, y1 - rIn)
        lineTo(x1, y0 + rOut)
        quadraticTo(x1, y0, x1 + rOut, y0)
        close()
    }
}

private fun buildDirectionalWedgePath(
    armCenter: Offset,
    dirX: Float,
    dirY: Float,
    width: Float,
    depth: Float,
): Path {
    val px = -dirY
    val py = dirX
    val tip = Offset(armCenter.x + dirX * depth * 0.72f, armCenter.y + dirY * depth * 0.72f)
    val baseL = Offset(armCenter.x - dirX * depth * 0.48f + px * width * 0.5f, armCenter.y - dirY * depth * 0.48f + py * width * 0.5f)
    val baseR = Offset(armCenter.x - dirX * depth * 0.48f - px * width * 0.5f, armCenter.y - dirY * depth * 0.48f - py * width * 0.5f)
    return Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(baseL.x, baseL.y)
        lineTo(baseR.x, baseR.y)
        close()
    }
}

private fun DrawScope.drawCrossSocketHousing(
    center: Offset,
    armWidth: Float,
    armLen: Float,
    outerCornerR: Float,
    innerFilletR: Float,
    dpadBorder: Color,
    glow: Color,
    press: Float,
) {
    val pad = (armWidth * 0.14f).coerceIn(4f, 11f)
    val sockPath = buildUnifiedCrossPath(
        cx = center.x,
        cy = center.y + 1.5f,
        armWidth = armWidth + pad * 2f,
        armLen = armLen + pad * 2f,
        outerCornerRadius = outerCornerR + pad * 0.35f,
        innerFilletRadius = (innerFilletR - pad * 0.15f).coerceAtLeast(1.5f),
    )
    drawPath(sockPath, Color(0xD805070B))
    drawPath(path = sockPath, color = Color.Black.copy(alpha = 0.72f), style = Stroke(width = 2.4f))
    drawPath(path = sockPath, color = lerp(dpadBorder.copy(alpha = 0.38f), glow.copy(alpha = 0.70f), press * 0.50f), style = Stroke(width = 1.5f))
}

private fun DrawScope.drawSculptedCrossCap(
    c: Offset,
    outerPath: Path,
    innerPath: Path,
    armWidth: Float,
    armLen: Float,
    dpadBgTop: Color,
    dpadBgBottom: Color,
    dpadBorder: Color,
    glow: Color,
    labelColor: Color,
    upAnim: Float,
    downAnim: Float,
    leftAnim: Float,
    rightAnim: Float,
    tiltX: Float,
    tiltY: Float,
    press: Float,
    strokeW: Float,
) {
    val halfArmL = armLen * 0.5f
    val armDist = armLen * 0.33f
    val lightTop = lerp(dpadBgTop, Color.White, 0.14f)
    val darkBot = lerp(dpadBgBottom, Color.Black, 0.20f)
    val lx = (-tiltX).coerceIn(-1f, 1f)
    val ly = (-1f - tiltY * 0.6f).coerceIn(-1.4f, 0.6f)

    clipPath(outerPath) {
        drawPath(
            path = outerPath,
            brush = Brush.linearGradient(
                colors = listOf(lightTop, dpadBgTop, darkBot),
                start = Offset(c.x + lx * halfArmL, c.y + ly * halfArmL),
                end = Offset(c.x - lx * halfArmL, c.y - ly * halfArmL),
            ),
        )
        if (press > 0.01f) {
            val glowCenter = Offset(c.x + tiltX * halfArmL * 0.62f, c.y + tiltY * halfArmL * 0.62f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(glow.copy(alpha = 0.50f * press), Color.Transparent),
                    center = glowCenter,
                    radius = armLen * 0.50f,
                ),
                radius = armLen * 0.50f,
                center = glowCenter,
            )
        }
    }

    val satinTop = lerp(dpadBgTop, dpadBgBottom, 0.25f)
    val satinBot = lerp(dpadBgBottom, Color.Black, 0.12f)
    clipPath(innerPath) {
        drawPath(
            path = innerPath,
            brush = Brush.linearGradient(
                colors = listOf(satinTop, satinBot),
                start = Offset(c.x - tiltX * halfArmL * 0.4f, c.y - halfArmL * 0.85f - tiltY * 14f),
                end = Offset(c.x + tiltX * halfArmL * 0.4f, c.y + halfArmL * 0.85f + tiltY * 14f),
            ),
        )
    }
    drawPath(innerPath, color = Color.White.copy(alpha = 0.10f), style = Stroke(width = 1.2f, join = StrokeJoin.Round))
    drawPath(outerPath, color = lerp(dpadBorder.copy(alpha = 0.68f), glow, press), style = Stroke(width = strokeW, join = StrokeJoin.Round))

    drawEmbossedWedge(c, armDist, armWidth, 0f, -1f, upAnim, dpadBgBottom, labelColor, glow)
    drawEmbossedWedge(c, armDist, armWidth, 0f, 1f, downAnim, dpadBgBottom, labelColor, glow)
    drawEmbossedWedge(c, armDist, armWidth, -1f, 0f, leftAnim, dpadBgBottom, labelColor, glow)
    drawEmbossedWedge(c, armDist, armWidth, 1f, 0f, rightAnim, dpadBgBottom, labelColor, glow)
    drawCenterThumbCradle(c, armWidth * 0.35f, tiltX, tiltY, press, dpadBgBottom, glow)
}

private fun DrawScope.drawEmbossedWedge(
    c: Offset,
    armDist: Float,
    armWidth: Float,
    dirX: Float,
    dirY: Float,
    anim: Float,
    dpadBgBottom: Color,
    labelColor: Color,
    glow: Color,
) {
    val armCenter = Offset(c.x + dirX * armDist, c.y + dirY * armDist)
    val w = armWidth * 0.34f
    val d = armWidth * 0.21f
    drawPath(buildDirectionalWedgePath(Offset(armCenter.x, armCenter.y + 1.2f), dirX, dirY, w, d), Color.Black.copy(alpha = 0.52f))
    val wedge = buildDirectionalWedgePath(armCenter, dirX, dirY, w, d)
    drawPath(wedge, color = lerp(lerp(dpadBgBottom, labelColor, 0.24f), glow, anim))
    if (anim > 0.01f) {
        drawPath(wedge, color = glow.copy(alpha = 0.85f * anim), style = Stroke(width = 1.6f, join = StrokeJoin.Round))
    }
}

private fun DrawScope.drawCenterThumbCradle(
    c: Offset,
    cradleR: Float,
    tiltX: Float,
    tiltY: Float,
    press: Float,
    dpadBgBottom: Color,
    glow: Color,
) {
    val focus = Offset(c.x - tiltX * cradleR * 0.24f, c.y + 1.4f - tiltY * cradleR * 0.24f)
    drawCircle(
        brush = Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.54f), dpadBgBottom.copy(alpha = 0.82f)), center = focus, radius = cradleR),
        radius = cradleR,
        center = c,
    )
    val crescentAngle = if (hypot(tiltX, tiltY) > 0.05f) {
        Math.toDegrees(atan2((-tiltY).toDouble(), (-tiltX).toDouble())).toFloat() - 55f
    } else 205f
    drawArc(
        color = lerp(Color.White.copy(alpha = 0.18f), glow.copy(alpha = 0.45f), press * 0.5f),
        startAngle = crescentAngle,
        sweepAngle = 110f,
        useCenter = false,
        topLeft = Offset(c.x - cradleR, c.y - cradleR),
        size = Size(cradleR * 2f, cradleR * 2f),
        style = Stroke(width = 1.5f, cap = StrokeCap.Round),
    )
}

internal fun resolveDpadInputsForTouch(
    touch: Offset,
    origin: Offset,
    deadzonePx: Float,
    topInput: Input,
    bottomInput: Input,
    leftInput: Input,
    rightInput: Input,
): Set<Input> {
    val dx = touch.x - origin.x
    val dy = touch.y - origin.y
    if (hypot(dx, dy) < deadzonePx) return emptySet()
    var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    if (angle < 0f) angle += 360f
    return when {
        angle >= 337.5f || angle < 22.5f -> setOf(rightInput)
        angle in 22.5f..67.5f -> setOf(rightInput, bottomInput)
        angle in 67.5f..112.5f -> setOf(bottomInput)
        angle in 112.5f..157.5f -> setOf(bottomInput, leftInput)
        angle in 157.5f..202.5f -> setOf(leftInput)
        angle in 202.5f..247.5f -> setOf(leftInput, topInput)
        angle in 247.5f..292.5f -> setOf(topInput)
        else -> setOf(topInput, rightInput)
    }
}
