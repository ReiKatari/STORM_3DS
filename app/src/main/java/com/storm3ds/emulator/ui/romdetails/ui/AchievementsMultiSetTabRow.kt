package com.storm3ds.emulator.ui.romdetails.ui

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.MaterialTheme
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.storm3ds.emulator.R
import com.storm3ds.emulator.ui.romdetails.model.AchievementSetUiModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AchievementsMultiSetTabRow(
    sets: List<AchievementSetUiModel>,
    selectedSetId: Long,
    onSetSelected: (Long) -> Unit,
) {
    val backgroundColor = MaterialTheme.colors.onBackground
    val selectorIndicatorColor = MaterialTheme.colors.secondary
    val selectedSetIndex = remember(sets, selectedSetId) {
        sets.indexOfFirst { it.setId == selectedSetId }
    }
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()
    val transition = updateTransition(isFocused, label = "MultiSetTabFocus")
    val selectorIndicatorAlpha by transition.animateFloat(label = "MultiSetTabAlpha") { if (it) 1f else 0.75f }
    val layoutDirection = LocalLayoutDirection.current

    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .focusable(interactionSource = interactionSource)
            .selectableGroup()
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown && isFocused) {
                    val indexOffset = when (keyEvent.key) {
                        Key.DirectionLeft -> -1
                        Key.DirectionRight -> 1
                        else -> 0
                    }.let {
                        if (layoutDirection == LayoutDirection.Ltr) it else -it
                    }

                    if (indexOffset != 0 && selectedSetIndex + indexOffset in sets.indices) {
                        onSetSelected(sets[selectedSetIndex + indexOffset].setId)
                        true
                    } else {
                        false
                    }
                } else {
                    false
                }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(backgroundColor.copy(alpha = 0.15f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        sets.forEach { set ->
            MultiSetTab(
                set = set,
                selected = set.setId == selectedSetId,
                selectorColor = selectorIndicatorColor.copy(alpha = selectorIndicatorAlpha),
                onTabClick = { onSetSelected(set.setId) },
            )
        }
    }
}

@Composable
private fun MultiSetTab(
    modifier: Modifier = Modifier,
    set: AchievementSetUiModel,
    selected: Boolean,
    selectorColor: Color,
    onTabClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) selectorColor else Color.Transparent)
            .selectable(
                selected = selected,
                onClick = onTabClick,
            )
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp, alignment = Alignment.CenterHorizontally),
    ) {
        if (LocalInspectionMode.current) {
            Box(Modifier.size(24.dp).background(Color.Gray))
        } else {
            AsyncImage(
                modifier = Modifier.size(24.dp),
                model = ImageRequest.Builder(LocalContext.current)
                    .data(set.setIcon.toString())
                    .crossfade(true)
                    .build(),
                contentDescription = null,
            )
        }

        Text(
            text = set.setTitle ?: stringResource(R.string.ra_base_set),
            style = MaterialTheme.typography.body2,
            color = if (selected) MaterialTheme.colors.onSecondary else MaterialTheme.colors.onSurface,
            lineHeight = 16.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
