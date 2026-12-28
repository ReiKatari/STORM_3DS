package com.storm3ds.emulator.ui.emulator.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storm3ds.emulator.R
import com.storm3ds.emulator.ui.common.UnifiedBackButton
import com.storm3ds.emulator.ui.common.bouncingClickable
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.watermelon
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class RadialSpeedOption<T>(
    val value: T,
    val label: String,
    val subtitle: String? = null,
)

@Composable
fun StormRewindRadialMenu(
    currentSpeed: Float,
    isRewindActive: Boolean,
    onSelectSpeed: (Float) -> Unit,
    onOpenTimeline: () -> Unit,
    onDismiss: () -> Unit,
) {
    val speedOptions = remember {
        listOf(
            RadialSpeedOption(0.5f, "0.5x"),
            RadialSpeedOption(1.0f, "1x"),
            RadialSpeedOption(2.0f, "2x"),
            RadialSpeedOption(3.0f, "3x"),
            RadialSpeedOption(4.0f, "4x"),
        )
    }
    val selectedIndex = remember(currentSpeed) {
        speedOptions.indices.minByOrNull { idx ->
            kotlin.math.abs(speedOptions[idx].value - currentSpeed)
        } ?: 1
    }
    StormSpeedRadialWheelOverlay(
        title = stringResource(R.string.radial_wheel_rewind_title),
        centerLabel = speedOptions[selectedIndex].label,
        centerIcon = Icons.Filled.FastRewind,
        accentColor = Color(0xFF00E5FF),
        options = speedOptions,
        selectedIndex = selectedIndex,
        isEffectActive = isRewindActive,
        secondaryActionLabel = stringResource(R.string.radial_wheel_open_timeline),
        onSecondaryAction = onOpenTimeline,
        onSelectOption = { opt -> onSelectSpeed(opt.value) },
        onDismiss = onDismiss,
    )
}

@Composable
fun StormFastForwardRadialMenu(
    currentSpeedPref: String,
    isFastForwardActive: Boolean,
    onSelectSpeedPref: (String) -> Unit,
    onToggleFastForward: () -> Unit,
    onDismiss: () -> Unit,
) {
    val maxLabel = stringResource(R.string.radial_wheel_max)
    val speedOptions = remember(maxLabel) {
        listOf(
            RadialSpeedOption("0.5", "0.5x"),
            RadialSpeedOption("1", "1x"),
            RadialSpeedOption("2", "2x"),
            RadialSpeedOption("3", "3x"),
            RadialSpeedOption("4", "4x"),
            RadialSpeedOption("5", "5x"),
            RadialSpeedOption("6", "6x"),
            RadialSpeedOption("-1", maxLabel),
        )
    }
    val selectedIndex = remember(currentSpeedPref, speedOptions) {
        val norm = currentSpeedPref.removeSuffix(".0")
        val exact = speedOptions.indexOfFirst { it.value == norm || it.value == currentSpeedPref }
        if (exact >= 0) exact else speedOptions.lastIndex
    }
    StormSpeedRadialWheelOverlay(
        title = stringResource(R.string.radial_wheel_fast_forward_title),
        centerLabel = speedOptions[selectedIndex].label,
        centerIcon = Icons.Filled.FastForward,
        accentColor = Color(0xFF10B981),
        options = speedOptions,
        selectedIndex = selectedIndex,
        isEffectActive = isFastForwardActive,
        secondaryActionLabel = if (isFastForwardActive) {
            stringResource(R.string.radial_wheel_disable_ff)
        } else {
            stringResource(R.string.radial_wheel_enable_ff)
        },
        onSecondaryAction = onToggleFastForward,
        onSelectOption = { opt -> onSelectSpeedPref(opt.value) },
        onDismiss = onDismiss,
    )
}

@Composable
private fun <T> StormSpeedRadialWheelOverlay(
    title: String,
    centerLabel: String,
    centerIcon: ImageVector,
    accentColor: Color,
    options: List<RadialSpeedOption<T>>,
    selectedIndex: Int,
    isEffectActive: Boolean,
    secondaryActionLabel: String,
    onSecondaryAction: () -> Unit,
    onSelectOption: (RadialSpeedOption<T>) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = watermelon
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.screenWidthDp > configuration.screenHeightDp
    BackHandler { onDismiss() }

    val pulseTransition = rememberInfiniteTransition(label = "radial_glow_pulse")
    val pulseFactor by pulseTransition.animateFloat(
        initialValue = 0.38f,
        targetValue = 0.88f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (isEffectActive) 750 else 1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "radial_glow_alpha",
    )

    val wheelSizeDp = if (isLandscape) 236.dp else 264.dp
    val ringRadiusPx = with(androidx.compose.ui.platform.LocalDensity.current) {
        (if (isLandscape) 88.dp else 98.dp).toPx()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (colors.isDark) 0.80f else 0.68f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .systemBarsPadding()
            .padding(vertical = if (isLandscape) 4.dp else 10.dp),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { /* consume clicks inside wheel column */ },
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                color = colors.text,
                fontFamily = SpaceGrotesk,
                fontSize = if (isLandscape) 14.sp else 16.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(if (isLandscape) 6.dp else 12.dp))

            Box(
                modifier = Modifier.size(wheelSizeDp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val outerGlowRadius = size.minDimension * 0.48f
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                accentColor.copy(alpha = (if (isEffectActive) 0.34f else 0.18f) * pulseFactor),
                                accentColor.copy(alpha = 0.04f),
                                Color.Transparent,
                            ),
                            center = center,
                            radius = outerGlowRadius,
                        ),
                        center = center,
                        radius = outerGlowRadius,
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = if (isEffectActive) 0.55f * pulseFactor else 0.28f),
                        radius = ringRadiusPx,
                        center = center,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }

                // Center Active Multiplier Core
                Box(
                    modifier = Modifier
                        .size(if (isLandscape) 78.dp else 86.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    accentColor.copy(alpha = if (isEffectActive) 0.30f else 0.18f),
                                    colors.surface,
                                )
                            )
                        )
                        .border(
                            width = if (isEffectActive) 2.2.dp else 1.5.dp,
                            color = accentColor.copy(alpha = if (isEffectActive) 0.95f else 0.72f),
                            shape = CircleShape,
                        )
                        .bouncingClickable { onSecondaryAction() },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = centerIcon,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = centerLabel,
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 1,
                        )
                    }
                }

                // Speed Nodes arranged evenly around ring
                val count = options.size.coerceAtLeast(1)
                options.forEachIndexed { idx, opt ->
                    val angleRad = (-PI / 2.0) + (2.0 * PI * idx / count)
                    val dx = (cos(angleRad) * ringRadiusPx).roundToInt()
                    val dy = (sin(angleRad) * ringRadiusPx).roundToInt()
                    val isSelected = idx == selectedIndex
                    val scale by animateFloatAsState(
                        targetValue = if (isSelected) 1.12f else 1.0f,
                        animationSpec = tween(160),
                        label = "radial_node_scale_$idx",
                    )

                    Box(
                        modifier = Modifier
                            .offset { IntOffset(dx, dy) }
                            .graphicsLayer(scaleX = scale, scaleY = scale)
                            .size(if (isLandscape) 52.dp else 56.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) accentColor.copy(alpha = 0.28f) else colors.surface2
                            )
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) accentColor else colors.line,
                                shape = CircleShape,
                            )
                            .bouncingClickable { onSelectOption(opt) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = opt.label,
                            color = if (isSelected) accentColor else colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(if (isLandscape) 6.dp else 10.dp))

            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surface2)
                    .border(1.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .bouncingClickable { onSecondaryAction() }
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            ) {
                Text(
                    text = secondaryActionLabel,
                    color = accentColor,
                    fontFamily = SpaceGrotesk,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }

        UnifiedBackButton(
            onClick = onDismiss,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp),
        )
    }
}
