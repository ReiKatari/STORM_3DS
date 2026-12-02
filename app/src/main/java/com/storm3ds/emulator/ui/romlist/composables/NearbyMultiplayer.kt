package com.storm3ds.emulator.ui.romlist.composables

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.storm3ds.emulator.MelonEmulator
import com.storm3ds.emulator.R
import com.storm3ds.emulator.ui.romdetails.ui.NetplayRoom
import com.storm3ds.emulator.ui.romdetails.ui.parseDiscoveredLanRooms
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.WatermelonMono
import com.storm3ds.emulator.ui.theme.watermelon
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

object Storm3dsNearbyMultiplayer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableRooms = MutableStateFlow<List<NetplayRoom>>(emptyList())
    private val leases = mutableSetOf<Any>()
    private var pollJob: Job? = null

    val rooms: StateFlow<List<NetplayRoom>> = mutableRooms.asStateFlow()

    @Synchronized
    fun acquire(context: android.content.Context): Any {
        val lease = Any()
        leases.add(lease)
        if (pollJob?.isActive != true) {
            val appCtx = context.applicationContext
            val fallbackTitle = appCtx.getString(R.string.app_name)
            pollJob = scope.launch {
                runCatching { MelonEmulator.startLanDiscovery() }
                while (isActive) {
                    val discovered = runCatching {
                        parseDiscoveredLanRooms(
                            rawSessions = MelonEmulator.getLanDiscoveredSessions(),
                            fallbackTitle = fallbackTitle,
                            context = appCtx,
                        )
                    }.getOrDefault(emptyList())
                    mutableRooms.value = discovered
                    delay(2_500L)
                }
            }
        }
        return lease
    }

    @Synchronized
    fun release(lease: Any?) {
        if (lease == null || !leases.remove(lease)) return
        if (leases.isEmpty()) {
            pollJob?.cancel()
            pollJob = null
            runCatching { MelonEmulator.stopLanDiscovery() }
            mutableRooms.value = emptyList()
        }
    }
}

@Composable
fun Pulse() {
    val transition = rememberInfiniteTransition(label = "pulse")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Restart),
        label = "phase",
    )
    Box(Modifier.size(8.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(8.dp)
                .scale(1f + phase * 1.6f)
                .alpha(0.75f * (1f - phase))
                .clip(CircleShape)
                .background(watermelon.green),
        )
        Box(Modifier.size(8.dp).clip(CircleShape).background(watermelon.green))
    }
}

@Composable
fun MultiplayerNearbyWatch() {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        var lease: Any? = null
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (lease == null) lease = Storm3dsNearbyMultiplayer.acquire(context)
                Lifecycle.Event.ON_STOP -> {
                    Storm3dsNearbyMultiplayer.release(lease)
                    lease = null
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            Storm3dsNearbyMultiplayer.release(lease)
        }
    }
}

@Composable
fun MultiplayerInvitePill(onJoin: (NetplayRoom) -> Unit) {
    val colors = watermelon
    val rooms by Storm3dsNearbyMultiplayer.rooms.collectAsState()
    val room = rooms.firstOrNull()
    var last by remember { mutableStateOf(room) }
    if (room != null && room != last) last = room

    AnimatedVisibility(
        visible = room != null,
        enter = expandHorizontally() + fadeIn(),
        exit = shrinkHorizontally() + fadeOut(),
    ) {
        val value = room ?: last ?: return@AnimatedVisibility
        val label = stringResource(R.string.mp_invite_title, value.hostName)
        val interaction = remember { MutableInteractionSource() }
        val focused by interaction.collectIsFocusedAsState()
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier
                .padding(start = 8.dp)
                .height(32.dp)
                .clip(shape)
                .background(if (focused) colors.red.copy(alpha = 0.16f) else colors.green.copy(alpha = 0.14f))
                .border(if (focused) 2.dp else 1.5.dp, if (focused) colors.red else colors.green.copy(alpha = 0.55f), shape)
                .clickable(interactionSource = interaction, indication = null) { onJoin(value) }
                .semantics { contentDescription = label }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Pulse()
            Text(
                text = listOf(value.hostName, value.gameTitle).filter { it.isNotEmpty() }.joinToString(" · "),
                color = colors.text,
                fontFamily = SpaceGrotesk,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
            Text(
                text = listOfNotNull(
                    "${value.currentPlayers}/${value.maxPlayers}",
                    (rooms.size - 1).takeIf { it > 0 }?.let { "+$it" },
                ).joinToString(" "),
                color = colors.green,
                fontFamily = WatermelonMono,
                fontWeight = FontWeight.Medium,
                fontSize = 10.sp,
                letterSpacing = 0.5.sp,
                maxLines = 1,
            )
            Box(
                Modifier
                    .height(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.red)
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.mp_join).uppercase(),
                    color = Color.White,
                    fontFamily = SpaceGrotesk,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                )
            }
        }
    }
}
