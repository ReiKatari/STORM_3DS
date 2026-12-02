package com.storm3ds.emulator.ui.emulator.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.ui.common.ExternalBootInfo

@Composable
fun BootInfoOverlay(
    rom: Rom,
    boxArtUrl: String?,
    statusText: String?,
    romReady: Boolean,
    onFinished: () -> Unit,
) {
    val exit = remember { Animatable(0f) }

    LaunchedEffect(romReady) {
        if (romReady) {
            exit.animateTo(1f, tween(durationMillis = 180, easing = FastOutSlowInEasing))
            onFinished()
        }
    }
    // Safety watchdog: prevent infinite loading animation under any circumstances
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(20_000L)
        if (!romReady) {
            exit.animateTo(1f, tween(durationMillis = 180, easing = FastOutSlowInEasing))
            onFinished()
        }
    }

    Box(modifier = Modifier.fillMaxSize().alpha(1f - exit.value)) {
        ExternalBootInfo(
            rom = rom,
            boxArtUrl = boxArtUrl,
            statusText = statusText,
        )
    }
}

@Composable
fun Console3DBootOverlay(
    romReady: Boolean,
    statusText: String? = null,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit,
) {
    val intro = remember { Animatable(0f) }
    val exit = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        intro.animateTo(1f, tween(durationMillis = 200, easing = FastOutSlowInEasing))
    }
    LaunchedEffect(romReady) {
        if (romReady) {
            exit.animateTo(1f, tween(durationMillis = 180, easing = FastOutSlowInEasing))
            onFinished()
        }
    }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(20_000L)
        if (!romReady) {
            exit.animateTo(1f, tween(durationMillis = 180, easing = FastOutSlowInEasing))
            onFinished()
        }
    }

    val exitT = exit.value.coerceIn(0f, 1f)
    val smoothExit = exitT * exitT * (3f - 2f * exitT)
    val contentAlpha = (intro.value * (1f - smoothExit)).coerceIn(0f, 1f)

    com.storm3ds.emulator.ui.emulator.composables.Console3DBootScreen(
        statusText = statusText ?: "Launching Nintendo 3DS System...",
        contentAlpha = contentAlpha,
        modifier = modifier,
    )
}
