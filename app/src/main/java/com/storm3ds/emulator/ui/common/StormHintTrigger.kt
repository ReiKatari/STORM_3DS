package com.storm3ds.emulator.ui.common

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Icon
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Text
import androidx.compose.material.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.storm3ds.emulator.R
import com.storm3ds.emulator.ui.theme.LocalWatermelonColors
import com.storm3ds.emulator.ui.theme.Manrope
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.WatermelonMono

/**
 * Canonical STORM hint info trigger button ported from STORM NES / STORM DREAM.
 * Clicking opens a themed modal dialog explaining the target setting or control.
 */
@Composable
fun StormHintTrigger(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    tint: Color = LocalWatermelonColors.current.text3,
    iconSize: Dp = 17.dp,
    onCustomClick: (() -> Unit)? = null,
) {
    val colors = LocalWatermelonColors.current
    var showDialog by remember { mutableStateOf(false) }
    val interactionSource = remember(title) { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(interactionSource = interactionSource, indication = LocalIndication.current) {
                if (onCustomClick != null) {
                    onCustomClick()
                } else {
                    showDialog = true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Info,
            contentDescription = title,
            tint = tint,
            modifier = Modifier.size(iconSize),
        )
    }
    if (showDialog && onCustomClick == null) {
        StormModalDialog(
            onDismissRequest = { showDialog = false },
            backgroundColor = colors.surface2,
            contentColor = colors.text,
            shape = RoundedCornerShape(16.dp),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = colors.green,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = title,
                        color = colors.text,
                        fontFamily = SpaceGrotesk,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }
            },
            text = {
                Text(
                    text = message,
                    color = colors.text2,
                    fontFamily = Manrope,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) {
                    Text(
                        text = stringResource(R.string.storm_hint_close),
                        color = colors.green,
                        fontFamily = SpaceGrotesk,
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
        )
    }
}

@Composable
fun StormDsSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWatermelonColors.current
    val currentChecked by rememberUpdatedState(checked)
    val currentOnChange by rememberUpdatedState(onCheckedChange)
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.green.copy(alpha = 0.45f) else colors.switchOff,
        animationSpec = tween(180),
        label = "ds_switch_track",
    )
    val thumbColor by animateColorAsState(
        targetValue = if (checked) colors.green else colors.text3,
        animationSpec = tween(180),
        label = "ds_switch_thumb",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 0.dp,
        animationSpec = tween(180),
        label = "ds_switch_offset",
    )
    Box(
        modifier = modifier
            .size(width = 44.dp, height = 22.dp)
            .alpha(if (enabled) 1f else 0.38f)
            .let { base ->
                if (onCheckedChange != null && enabled) {
                    base.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { currentOnChange?.invoke(!currentChecked) }
                } else {
                    base
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(trackColor),
        )
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}

@Composable
fun StormDsPreferenceCategory(
    title: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWatermelonColors.current
    Text(
        text = title.uppercase(),
        color = colors.green,
        fontFamily = SpaceGrotesk,
        fontSize = 12.5.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.0.sp,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 8.dp),
    )
}

@Composable
fun StormDsPreferenceCard(
    title: String,
    summary: String? = null,
    icon: ImageVector? = null,
    iconTint: Color? = null,
    enabled: Boolean = true,
    horizontalPadding: Dp = 16.dp,
    hintTitle: String? = null,
    hintMessage: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LocalWatermelonColors.current
    val shape = RoundedCornerShape(13.dp)
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isPressed by interactionSource.collectIsPressedAsState()
    val bgColor = if (isFocused || isPressed) colors.surface3 else colors.surface2
    val contentAlpha = if (enabled) 1f else 0.38f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 4.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .clip(shape)
                .background(bgColor)
                .border(1.dp, if (isFocused) colors.green else colors.line, shape)
                .let { base ->
                    if (onClick != null) {
                        base.clickable(
                            interactionSource = interactionSource,
                            indication = LocalIndication.current,
                            enabled = enabled,
                            onClick = onClick,
                        )
                    } else {
                        base
                    }
                }
                .padding(start = 15.dp, end = 12.dp, top = 11.dp, bottom = 11.dp)
                .alpha(contentAlpha),
        ) {
            if (icon != null) {
                StormSettingsIconBadge(
                    icon = icon,
                    accent = iconTint ?: settingsCategoryAccent(icon),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = colors.text,
                    fontFamily = SpaceGrotesk,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!summary.isNullOrBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = summary,
                        color = colors.text2,
                        fontFamily = Manrope,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
            if (!hintMessage.isNullOrBlank()) {
                Spacer(Modifier.width(6.dp))
                StormHintTrigger(title = hintTitle ?: title, message = hintMessage)
            }
            if (trailing != null) {
                Spacer(Modifier.width(10.dp))
                trailing()
            }
        }
    }
}

@Composable
fun StormDsSwitchPreferenceCard(
    title: String,
    summary: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    horizontalPadding: Dp = 16.dp,
    hintTitle: String? = null,
    hintMessage: String? = null,
) {
    StormDsPreferenceCard(
        title = title,
        summary = summary,
        icon = icon,
        enabled = enabled,
        horizontalPadding = horizontalPadding,
        hintTitle = hintTitle,
        hintMessage = hintMessage,
        onClick = { onCheckedChange(!checked) },
        trailing = {
            StormDsSwitch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                enabled = enabled,
            )
        },
    )
}

@Composable
fun StormDsSeekBarPreferenceCard(
    title: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChangeFinished: (Float) -> Unit,
    formatValue: (Float) -> String = { it.toInt().toString() },
    steps: Int = 0,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    horizontalPadding: Dp = 16.dp,
    summary: String? = null,
    hintTitle: String? = null,
    hintMessage: String? = null,
) {
    val colors = LocalWatermelonColors.current
    var inlineSliderValue by remember(value) {
        mutableFloatStateOf(value.coerceIn(valueRange.start, valueRange.endInclusive))
    }
    val shape = RoundedCornerShape(13.dp)
    val contentAlpha = if (enabled) 1f else 0.38f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = 4.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surface2)
                .border(1.dp, colors.line, shape)
                .padding(start = 15.dp, end = 12.dp, top = 11.dp, bottom = 9.dp)
                .alpha(contentAlpha),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colors.green,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = colors.text,
                        fontFamily = SpaceGrotesk,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (!summary.isNullOrBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = summary,
                            color = colors.text2,
                            fontFamily = Manrope,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                if (!hintMessage.isNullOrBlank()) {
                    Spacer(Modifier.width(6.dp))
                    StormHintTrigger(title = hintTitle ?: title, message = hintMessage)
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
            ) {
                Slider(
                    value = inlineSliderValue,
                    onValueChange = { inlineSliderValue = it },
                    onValueChangeFinished = {
                        if (enabled) onValueChangeFinished(inlineSliderValue)
                    },
                    valueRange = valueRange,
                    steps = steps,
                    enabled = enabled,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.green,
                        activeTrackColor = colors.green,
                        inactiveTrackColor = colors.switchOff,
                    ),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = formatValue(inlineSliderValue),
                    color = colors.text2,
                    fontFamily = WatermelonMono,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        }
    }
}
