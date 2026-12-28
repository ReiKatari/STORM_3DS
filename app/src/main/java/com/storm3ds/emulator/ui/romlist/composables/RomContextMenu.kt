package com.storm3ds.emulator.ui.romlist.composables

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Surface
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.FilterQuality
import coil.compose.AsyncImage
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.DiscFull
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.storm3ds.emulator.R
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.WatermelonColors
import com.storm3ds.emulator.ui.theme.WatermelonMono
import com.storm3ds.emulator.ui.theme.watermelon

@Composable
fun RomContextMenu(
    rom: Rom?,
    onDismiss: () -> Unit,
    onToggleFavorite: (Rom) -> Unit,
    onShowDetails: (Rom) -> Unit,
    onSendSaveFile: (Rom) -> Unit,
    onImportSaveFile: (Rom) -> Unit,
    onLaunchRom: (Rom) -> Unit = {},
    onPickCustomCover: ((Rom) -> Unit)? = null,
    onClearCustomCover: ((Rom) -> Unit)? = null,
    onDeleteShaderCache: ((Rom) -> Unit)? = null,
    onCompressOrDecompressZ3ds: ((Rom) -> Unit)? = null,
    onSetInsertedCartridge: ((Rom) -> Unit)? = null,
    onUninstallInstalledTitle: ((Rom) -> Unit)? = null,
    onDeleteGame: ((Rom) -> Unit)? = null,
) {
    if (rom == null) return
    val colors = watermelon
    val context = LocalContext.current
    var showTechnicalInfo by remember(rom.uri) { mutableStateOf(false) }
    var showDeleteConfirm by remember(rom.uri) { mutableStateOf(false) }
    val boxArtRepo = remember(context) {
        runCatching { com.storm3ds.emulator.di.entrypoint.BoxArtEntryPoint.resolve(context).boxArtRepository() }.getOrNull()
    }
    val hasCustomCover by produceState(initialValue = false, rom.uri, rom.fileName) {
        value = withContext(Dispatchers.IO) {
            boxArtRepo?.hasCustomCover(rom) ?: false
        }
    }

    if (showDeleteConfirm && !rom.isCloudSgw) {
        Dialog(onDismissRequest = { showDeleteConfirm = false }) {
        com.storm3ds.emulator.extensions.ApplyImmersiveDialogWindow()
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = colors.surface,
                elevation = 20.dp,
                modifier = Modifier.widthIn(max = 330.dp),
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = stringResource(R.string.delete_game_confirm_title),
                        color = colors.text,
                        fontFamily = SpaceGrotesk,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(
                            R.string.delete_game_confirm_message,
                            romDisplayName(rom),
                            rom.fileName,
                        ),
                        color = colors.text2,
                        fontSize = 12.5.sp,
                        lineHeight = 17.sp,
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.surface2)
                                .border(1.dp, colors.line, RoundedCornerShape(10.dp))
                                .clickable { showDeleteConfirm = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(android.R.string.cancel),
                                color = colors.text2,
                                fontFamily = SpaceGrotesk,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.red)
                                .clickable {
                                    showDeleteConfirm = false
                                    onDeleteGame?.invoke(rom)
                                    onDismiss()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.delete_game_action),
                                color = androidx.compose.ui.graphics.Color.White,
                                fontFamily = SpaceGrotesk,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
            }
        }
        return
    }

    if (showTechnicalInfo) {
        RomTechnicalInfoDialog(
            rom = rom,
            onDismiss = {
                showTechnicalInfo = false
                onDismiss()
            }
        )
        return
    }

    Dialog(onDismissRequest = onDismiss) {
        com.storm3ds.emulator.extensions.ApplyImmersiveDialogWindow()
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material.LocalElevationOverlay provides null) {
        Surface(
            shape = RoundedCornerShape(17.dp),
            color = colors.surface,
            elevation = 22.dp,
            modifier = Modifier.widthIn(max = 345.dp),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.surface2)
                            .border(1.dp, colors.line, RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        AsyncImage(
                            model = romIconRequest(context, rom),
                            contentDescription = null,
                            filterQuality = FilterQuality.None,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.width(11.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = romDisplayName(rom),
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val hours = formatHoursLabel(context, rom.totalPlayTime)
                        Text(
                            text = if (hours.isNotEmpty()) "${romPlatformLabel(rom)} · $hours" else romPlatformLabel(rom),
                            color = colors.text3,
                            fontFamily = WatermelonMono,
                            fontSize = 9.5.sp,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.line))
                Spacer(Modifier.height(6.dp))

                // Group 1: Launch and Game Profile
                ContextMenuGroup(title = stringResource(R.string.ui_ctx_group_launch)) {
                    ContextItem(
                        icon = Icons.Filled.PlayArrow,
                        iconTint = colors.red,
                        label = stringResource(R.string.play),
                        subtitle = stringResource(R.string.ui_ctx_launch_sub),
                        onClick = {
                            onLaunchRom(rom)
                            onDismiss()
                        },
                    )
                    ContextItem(
                        icon = if (rom.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                        iconTint = if (rom.isFavorite) WatermelonColors.favoriteStar else colors.text2,
                        label = stringResource(
                            if (rom.isFavorite) R.string.rom_action_unfavorite
                            else R.string.rom_action_favorite,
                        ),
                        subtitle = stringResource(R.string.ui_ctx_pin_sub),
                        onClick = {
                            onToggleFavorite(rom)
                        },
                    )
                    ContextItem(
                        icon = Icons.Filled.Info,
                        iconTint = colors.green,
                        label = stringResource(R.string.rom_action_details),
                        subtitle = stringResource(R.string.ui_ctx_config_sub),
                        onClick = {
                            onShowDetails(rom)
                            onDismiss()
                        },
                    )
                }

                Spacer(Modifier.height(4.dp))

                // Group 2: Cover and Save Data
                ContextMenuGroup(title = stringResource(R.string.ui_ctx_group_data)) {
                    ContextItem(
                        icon = Icons.Filled.Share,
                        iconTint = colors.text2,
                        label = stringResource(R.string.rom_action_send_save_file),
                        subtitle = stringResource(R.string.ui_ctx_share_sav_sub),
                        onClick = {
                            onSendSaveFile(rom)
                            onDismiss()
                        },
                    )
                    ContextItem(
                        icon = Icons.Filled.FileDownload,
                        iconTint = colors.text2,
                        label = stringResource(R.string.rom_action_import_save_file),
                        subtitle = stringResource(R.string.ui_ctx_restore_sav_sub),
                        onClick = {
                            onImportSaveFile(rom)
                            onDismiss()
                        },
                    )
                    if (onPickCustomCover != null && !rom.isCloudSgw) {
                        ContextItem(
                            icon = Icons.Filled.Image,
                            iconTint = colors.text2,
                            label = stringResource(R.string.custom_cover_pick),
                            subtitle = stringResource(R.string.ui_ctx_set_cover_sub),
                            onClick = {
                                onPickCustomCover(rom)
                                onDismiss()
                            },
                        )
                    }
                    if (hasCustomCover && onClearCustomCover != null && !rom.isCloudSgw) {
                        ContextItem(
                            icon = Icons.Filled.Delete,
                            iconTint = colors.red,
                            label = stringResource(R.string.custom_cover_reset),
                            subtitle = stringResource(R.string.ui_ctx_reset_cover_sub),
                            onClick = {
                                onClearCustomCover(rom)
                                onDismiss()
                            },
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                // Group 3: Technical Specs & Export
                ContextMenuGroup(title = stringResource(R.string.ui_ctx_group_export)) {
                    val extLower = remember(rom.fileName) {
                        rom.fileName.substringAfterLast('.', "").lowercase()
                    }
                    val isZ3dsCompressible = !rom.isInstalledDsiWareShortcut &&
                        extLower in setOf("3ds", "cci", "cxi", "app", "3dsx", "cia")
                    val isZ3dsCompressed = !rom.isInstalledDsiWareShortcut &&
                        extLower in setOf("z3ds", "zcci", "zcxi", "z3dsx", "zcia")
                    val isInsertableCart = !rom.isInstalledDsiWareShortcut &&
                        extLower in setOf("3ds", "cci", "zcci", "z3ds", "cxi", "zcxi", "bcci", "bcxi")

                    if (onDeleteShaderCache != null && !rom.isInstalledDsiWareShortcut && !rom.isCloudSgw) {
                        ContextItem(
                            icon = Icons.Filled.CleaningServices,
                            iconTint = colors.text2,
                            label = stringResource(R.string.pref_3ds_delete_shader_cache),
                            subtitle = stringResource(R.string.ui_ctx_delete_shader_cache_sub),
                            onClick = {
                                onDeleteShaderCache(rom)
                                onDismiss()
                            },
                        )
                    }
                    if (onCompressOrDecompressZ3ds != null && !rom.isCloudSgw && (isZ3dsCompressible || isZ3dsCompressed)) {
                        ContextItem(
                            icon = Icons.Filled.Archive,
                            iconTint = colors.green,
                            label = stringResource(
                                if (isZ3dsCompressed) R.string.rom_action_decompress_z3ds
                                else R.string.rom_action_compress_z3ds
                            ),
                            subtitle = stringResource(R.string.ui_ctx_z3ds_convert_sub),
                            onClick = {
                                onCompressOrDecompressZ3ds(rom)
                                onDismiss()
                            },
                        )
                    }
                    if (onSetInsertedCartridge != null && !rom.isCloudSgw && isInsertableCart) {
                        ContextItem(
                            icon = Icons.Filled.Album,
                            iconTint = colors.text2,
                            label = stringResource(R.string.rom_action_set_inserted_cart),
                            subtitle = stringResource(R.string.ui_ctx_set_cart_sub),
                            onClick = {
                                onSetInsertedCartridge(rom)
                                onDismiss()
                            },
                        )
                    }
                    if (onUninstallInstalledTitle != null && !rom.isInstalledDsiWareShortcut && !rom.isCloudSgw) {
                        ContextItem(
                            icon = Icons.Filled.DiscFull,
                            iconTint = colors.red,
                            label = stringResource(R.string.pref_3ds_uninstall_title_action),
                            subtitle = stringResource(R.string.ui_ctx_uninstall_title_sub),
                            onClick = {
                                onUninstallInstalledTitle(rom)
                                onDismiss()
                            },
                        )
                    }
                    if (onDeleteGame != null && !rom.isCloudSgw && !rom.isInstalledDsiWareShortcut) {
                        ContextItem(
                            icon = Icons.Filled.Delete,
                            iconTint = colors.red,
                            label = stringResource(R.string.delete_game_action),
                            subtitle = stringResource(R.string.delete_game_subtitle),
                            onClick = {
                                showDeleteConfirm = true
                            },
                        )
                    }
                    ContextItem(
                        icon = Icons.Filled.Info,
                        iconTint = colors.green,
                        label = stringResource(R.string.rom_technical_info_title),
                        subtitle = stringResource(R.string.ui_ctx_specs_sub),
                        onClick = {
                            showTechnicalInfo = true
                        },
                    )
                }
            }
        }
        }
    }
}

@Composable
private fun ContextMenuGroup(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = watermelon
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface2.copy(alpha = 0.5f))
            .border(1.dp, colors.line, RoundedCornerShape(12.dp))
            .padding(vertical = 4.dp),
    ) {
        Text(
            text = title.uppercase(),
            color = colors.text3,
            fontFamily = SpaceGrotesk,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.6.sp,
            modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 2.dp),
        )
        content()
    }
}

@Composable
private fun ContextItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    label: String,
    subtitle: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = watermelon
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surface2),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) iconTint else colors.green,
                modifier = Modifier.size(18.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = if (enabled) colors.text else colors.green,
                fontSize = 13.sp,
                fontFamily = SpaceGrotesk,
                fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Bold,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = colors.text3,
                    fontSize = 10.5.sp,
                    lineHeight = 12.sp,
                )
            }
        }
    }
}
