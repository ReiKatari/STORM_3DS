package com.storm3ds.emulator.ui.settings

import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Slider
import androidx.compose.material.SliderDefaults
import androidx.compose.material.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.preference.PreferenceManager
import com.storm3ds.emulator.NativeCoreLoader
import com.storm3ds.emulator.R
import com.storm3ds.emulator.nativebridge.NativeBridgeHost
import com.storm3ds.emulator.nativebridge.NativeLibrary
import com.storm3ds.emulator.nativebridge.features.settings.SettingKeys
import com.storm3ds.emulator.ui.common.WatermelonSwitch
import com.storm3ds.emulator.ui.settings.dialogs.SettingsChoiceDialogContent
import com.storm3ds.emulator.ui.settings.dialogs.SettingsDialogScaffold
import com.storm3ds.emulator.ui.settings.dialogs.showSettingsComposeDialog
import com.storm3ds.emulator.ui.theme.LocalWatermelonColors
import com.storm3ds.emulator.ui.theme.SpaceGrotesk
import com.storm3ds.emulator.ui.theme.WatermelonMono
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private tailrec fun Context.findComponentActivity(): ComponentActivity? = when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findComponentActivity()
    else -> null
}

fun showSystem3dsSetupDialog(context: Context): Dialog {
    return showSettingsComposeDialog(context) { dismiss ->
        System3dsSetupContent(context = context, onDismiss = dismiss)
    }
}

fun showThreeDsSystemFilesCheckDialog(context: Context): Dialog {
    return showSettingsComposeDialog(context) { dismiss ->
        ThreeDsSystemFilesCheckContent(context = context, onDismiss = dismiss)
    }
}

private data class SystemFilesCheckSnapshot(
    val userDir: String = "",
    val sysdataDir: String = "",
    val nandDir: String = "",
    val sdmcDir: String = "",
    val boot9Present: Boolean = false,
    val boot9SizeKb: Long = 0L,
    val aesKeysPresent: Boolean = false,
    val aesKeysFileName: String = "aes_keys.txt",
    val seeddbPresent: Boolean = false,
    val homeMenuPath: String = "",
    val old3dsTitlesInstalled: Boolean = false,
    val new3dsTitlesInstalled: Boolean = false,
    val nandFilesCount: Int = 0,
    val error: String? = null,
)

private fun countDirFilesShallow(dir: File): Int {
    if (!dir.isDirectory) return 0
    return runCatching {
        dir.walkTopDown().maxDepth(5).count { it.isFile }
    }.getOrDefault(0)
}

@Composable
private fun ThreeDsSystemFilesCheckContent(context: Context, onDismiss: () -> Unit) {
    val colors = LocalWatermelonColors.current
    var isScanning by remember { mutableStateOf(true) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf<SystemFilesCheckSnapshot?>(null) }

    LaunchedEffect(refreshTick) {
        isScanning = true
        val res = withContext(Dispatchers.IO) {
            runCatching {
                NativeCoreLoader.load()
                val userDir = NativeBridgeHost.resolveUserDirectoryPath()
                NativeLibrary.setUserDirectory(userDir)

                val sysDir = File(userDir, "sysdata").apply { mkdirs() }
                val nandDir = File(userDir, "nand").apply { mkdirs() }
                val savesSdmc = File(userDir, "saves/Nintendo 3DS")
                val legacySdmc = File(userDir, "sdmc/Nintendo 3DS")
                val effectiveSdmc = when {
                    savesSdmc.exists() -> savesSdmc
                    legacySdmc.exists() -> legacySdmc
                    else -> File(userDir, "saves")
                }

                val boot9File = File(sysDir, "boot9.bin")
                val boot9Ok = boot9File.isFile && boot9File.length() > 0L

                val aesFile = File(sysDir, "aes_keys.txt")
                val legacyKeysFile = File(sysDir, "keys.txt")
                val activeKeysFile = when {
                    aesFile.isFile && aesFile.length() > 0L -> aesFile
                    legacyKeysFile.isFile && legacyKeysFile.length() > 0L -> legacyKeysFile
                    else -> null
                }

                val seedFile = File(sysDir, "seeddb.bin")
                val seedOk = seedFile.isFile && seedFile.length() > 0L

                val homeMenuPath = runCatching {
                    NativeLibrary.getHomeMenuPath(-1)
                }.getOrDefault("")

                val titlesStatus = runCatching {
                    NativeLibrary.areSystemTitlesInstalled()
                }.getOrElse { booleanArrayOf(false, false) }

                SystemFilesCheckSnapshot(
                    userDir = userDir,
                    sysdataDir = sysDir.absolutePath,
                    nandDir = nandDir.absolutePath,
                    sdmcDir = effectiveSdmc.absolutePath,
                    boot9Present = boot9Ok,
                    boot9SizeKb = if (boot9Ok) (boot9File.length() / 1024L).coerceAtLeast(1L) else 0L,
                    aesKeysPresent = activeKeysFile != null,
                    aesKeysFileName = activeKeysFile?.name ?: "aes_keys.txt",
                    seeddbPresent = seedOk,
                    homeMenuPath = homeMenuPath,
                    old3dsTitlesInstalled = titlesStatus.getOrElse(0) { false },
                    new3dsTitlesInstalled = titlesStatus.getOrElse(1) { false },
                    nandFilesCount = countDirFilesShallow(nandDir),
                    error = null,
                )
            }.getOrElse { ex ->
                SystemFilesCheckSnapshot(
                    error = ex.localizedMessage ?: "Unknown error",
                )
            }
        }
        snapshot = res
        isScanning = false
    }

    SettingsDialogScaffold(
        title = stringResource(R.string.pref_3ds_check_system_files_title),
        subtitle = stringResource(R.string.pref_3ds_check_system_files_summary),
        icon = Icons.Filled.Layers,
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val snap = snapshot
            if (isScanning && snap == null) {
                SetupSectionCard {
                    Text(
                        text = stringResource(R.string.setup_3ds_checking_status),
                        color = colors.text2,
                        fontFamily = SpaceGrotesk,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            } else if (snap != null) {
                val okLabel = stringResource(R.string.setup_3ds_key_ok)
                val missingLabel = stringResource(R.string.setup_3ds_key_missing)

                if (snap.error != null) {
                    SetupSectionCard {
                        Text(
                            text = snap.error,
                            color = colors.red,
                            fontFamily = WatermelonMono,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                } else {
                    SetupSectionHeader(stringResource(R.string.setup_3ds_keys_header))
                    SetupSectionCard {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KeyBadge(
                                    label = if (snap.boot9Present) "boot9.bin (${snap.boot9SizeKb} KB)" else "boot9.bin",
                                    present = snap.boot9Present,
                                    modifier = Modifier.weight(1f),
                                )
                                KeyBadge(
                                    label = snap.aesKeysFileName,
                                    present = snap.aesKeysPresent,
                                    modifier = Modifier.weight(1f),
                                )
                                KeyBadge(
                                    label = "seeddb.bin",
                                    present = snap.seeddbPresent,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                KeyBadge(
                                    label = "Nintendo 3DS NAND",
                                    present = snap.old3dsTitlesInstalled,
                                    modifier = Modifier.weight(1f),
                                )
                                KeyBadge(
                                    label = "New Nintendo 3DS NAND",
                                    present = snap.new3dsTitlesInstalled,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }

                    SetupSectionHeader(stringResource(R.string.pref_3ds_profile_nand_cat))
                    SetupSectionCard {
                        SystemCheckDetailRow(
                            label = "HOME Menu (Nintendo 3DS)",
                            value = if (snap.homeMenuPath.isNotBlank()) "$okLabel (${File(snap.homeMenuPath).name})" else missingLabel,
                            ok = snap.homeMenuPath.isNotBlank(),
                        )
                        SetupCardDivider()
                        SystemCheckDetailRow(
                            label = "Nintendo 3DS",
                            value = if (snap.old3dsTitlesInstalled) okLabel else missingLabel,
                            ok = snap.old3dsTitlesInstalled,
                        )
                        SetupCardDivider()
                        SystemCheckDetailRow(
                            label = "New Nintendo 3DS",
                            value = if (snap.new3dsTitlesInstalled) okLabel else missingLabel,
                            ok = snap.new3dsTitlesInstalled,
                        )
                    }

                    SetupSectionHeader(stringResource(R.string.setup_3ds_check_directories_header))
                    SetupSectionCard {
                        SystemCheckDetailRow(label = "STORM 3DS", value = snap.userDir, ok = snap.userDir.isNotBlank())
                        SetupCardDivider()
                        SystemCheckDetailRow(label = "sysdata", value = snap.sysdataDir, ok = File(snap.sysdataDir).exists())
                        SetupCardDivider()
                        SystemCheckDetailRow(
                            label = "NAND (${snap.nandFilesCount})",
                            value = snap.nandDir,
                            ok = File(snap.nandDir).exists(),
                        )
                        SetupCardDivider()
                        SystemCheckDetailRow(label = "SDMC / Saves", value = snap.sdmcDir, ok = File(snap.sdmcDir).exists())
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surface2)
                        .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                        .clickable { refreshTick++ }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.retry),
                        color = colors.text,
                        fontFamily = SpaceGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1.4f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.green)
                        .clickable {
                            onDismiss()
                            showSystem3dsSetupDialog(context)
                        }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.home_menu_3ds_open_setup),
                        color = colors.bg,
                        fontFamily = SpaceGrotesk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun SystemCheckDetailRow(
    label: String,
    value: String,
    ok: Boolean,
) {
    val colors = LocalWatermelonColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = label,
            color = colors.text,
            fontFamily = SpaceGrotesk,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = value,
            color = if (ok) colors.green else colors.text2,
            fontFamily = WatermelonMono,
            fontSize = 11.sp,
            lineHeight = 14.sp,
        )
    }
}

private fun resolveDisplayName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) {
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) return c.getString(idx).orEmpty()
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/').orEmpty()
}

private fun computeLocalKeyMask(userDir: String): Int {
    val sysDir = File(userDir, "sysdata")
    var mask = 0
    if (File(sysDir, "boot9.bin").let { it.isFile && it.length() > 0L }) mask = mask or (1 shl 0)
    if (File(sysDir, "keys.txt").let { it.isFile && it.length() > 0L }) mask = mask or (1 shl 1)
    if (File(sysDir, "aes_keys.txt").let { it.isFile && it.length() > 0L }) mask = mask or (1 shl 2)
    if (File(sysDir, "seeddb.bin").let { it.isFile && it.length() > 0L }) mask = mask or (1 shl 3)
    return mask
}

@Composable
private fun System3dsSetupContent(context: Context, onDismiss: () -> Unit) {
    val colors = LocalWatermelonColors.current
    val coroutineScope = rememberCoroutineScope()
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    var keyMask by remember { mutableIntStateOf(0) }
    var sysTitlesStatus by remember { mutableStateOf(booleanArrayOf(false, false)) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTrigger) {
        val localResult = withContext(Dispatchers.IO) {
            val userDir = runCatching { NativeBridgeHost.resolveUserDirectoryPath() }.getOrDefault("")
            val localMask = if (userDir.isNotBlank()) computeLocalKeyMask(userDir) else 0
            userDir to localMask
        }
        keyMask = localResult.second

        val nativeResult = withContext(Dispatchers.IO) {
            val userDir = localResult.first
            runCatching {
                NativeCoreLoader.load()
                if (userDir.isNotBlank()) {
                    NativeLibrary.setUserDirectory(userDir)
                }
            }
            val nativeMask = runCatching { NativeLibrary.getAesKeyStatusMask() }.getOrNull()
            val nandDir = if (userDir.isNotBlank()) File(userDir, "nand") else null
            val hasNandData = nandDir?.isDirectory == true && !nandDir.list().isNullOrEmpty()
            val titles = if (hasNandData) {
                runCatching { NativeLibrary.areSystemTitlesInstalled() }.getOrNull()
            } else {
                booleanArrayOf(false, false)
            }
            nativeMask to titles
        }
        nativeResult.first?.let { keyMask = it }
        nativeResult.second?.let { sysTitlesStatus = it }
    }

    var fmvHack by remember { mutableStateOf(prefs.getBoolean("3ds_fmv_hack", false)) }
    var skipSlowDraw by remember { mutableStateOf(prefs.getBoolean("3ds_skip_slow_draw", false)) }
    var skipTexCopy by remember { mutableStateOf(prefs.getBoolean("3ds_skip_tex_copy", false)) }
    var accurateMul by remember { mutableStateOf(prefs.getBoolean("3ds_accurate_mul", false)) }
    var audioStretch by remember { mutableStateOf(prefs.getBoolean("3ds_audio_stretch", false)) }
    var spirvOpt by remember { mutableStateOf(prefs.getBoolean("3ds_spirv_opt", false)) }
    var disableRightEye by remember { mutableStateOf(prefs.getBoolean("3ds_disable_right_eye", false)) }
    var consoleModel by remember {
        mutableIntStateOf((prefs.getString("3ds_console_model", "-1") ?: "-1").toIntOrNull()?.coerceIn(-1, 5) ?: -1)
    }
    var vbColorPalette by remember {
        mutableIntStateOf((prefs.getString("vb_color_palette", "0") ?: "0").toIntOrNull()?.coerceIn(0, 6) ?: 0)
    }
    var vbAnaglyphPreset by remember {
        mutableIntStateOf((prefs.getString("vb_anaglyph_preset", "0") ?: "0").toIntOrNull()?.coerceIn(0, 3) ?: 0)
    }
    val consoleModelOptions = stringArrayResource(R.array.console_model_options)
    val consoleModelValues = stringArrayResource(R.array.console_model_values)
    val vbPaletteOptions = stringArrayResource(R.array.vb_color_palette_options)
    val vbPaletteValues = stringArrayResource(R.array.vb_color_palette_values)
    val vbAnaglyphOptions = stringArrayResource(R.array.vb_anaglyph_preset_options)
    val vbAnaglyphValues = stringArrayResource(R.array.vb_anaglyph_preset_values)
    val initialVideoMode = when (prefs.getString("video_vulkan_3d_depth_mode", "off")?.lowercase()) {
        "sbs_xr" -> 1
        "sbs_full" -> 2
        "anaglyph" -> 3
        "interlaced" -> 4
        "reverse_interlaced" -> 5
        "cardboard_vr" -> 6
        "gyro_parallax" -> 7
        else -> 0
    }
    val stereoUiOrder = remember { listOf(0, 7, 3, 1, 2, 4, 5, 6) }
    var render3dMode by remember {
        mutableIntStateOf(runCatching { prefs.getInt("3ds_render_mode", initialVideoMode) }.getOrDefault(initialVideoMode).coerceIn(0, 7))
    }
    val initialVideoDepth = prefs.getString("video_vulkan_3d_depth_strength", "50")?.toIntOrNull()?.coerceIn(0, 100) ?: 50
    var depth3d by remember {
        mutableIntStateOf(runCatching { prefs.getInt("3ds_depth_factor", initialVideoDepth) }.getOrDefault(initialVideoDepth).coerceIn(0, 100))
    }
    var pretendoEnabled by remember { mutableStateOf(prefs.getBoolean("3ds_pretendo_enabled", false)) }
    var articIp by remember { mutableStateOf(prefs.getString("3ds_artic_ip", "192.168.1.100") ?: "192.168.1.100") }
    var articController by remember { mutableStateOf(prefs.getBoolean("3ds_artic_controller", false)) }
    var logFilter by remember { mutableStateOf(prefs.getString("3ds_log_filter", "*:Warning") ?: "*:Warning") }
    var logRegex by remember { mutableStateOf(prefs.getString("3ds_log_regex", "") ?: "") }

    val modes3d = stringArrayResource(R.array.video_vulkan_3d_depth_mode_options)

    fun launchKeyPicker() {
        val activity = context.findComponentActivity()
        if (activity == null) {
            Toast.makeText(context, context.getString(R.string.setup_3ds_place_keys_toast), Toast.LENGTH_LONG).show()
            return
        }
        val key = "storm3ds_key_import_${System.currentTimeMillis()}"
        var regRef: androidx.activity.result.ActivityResultLauncher<Array<String>>? = null
        regRef = activity.activityResultRegistry.register(key, ActivityResultContracts.OpenDocument()) { uri ->
            regRef?.unregister()
            if (uri != null) {
                coroutineScope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        runCatching {
                            val rawName = resolveDisplayName(context, uri)
                            val targetName = when {
                                rawName.contains("boot9", ignoreCase = true) -> "boot9.bin"
                                rawName.contains("aes_keys", ignoreCase = true) -> "aes_keys.txt"
                                rawName.contains("keys", ignoreCase = true) -> "keys.txt"
                                rawName.contains("seeddb", ignoreCase = true) -> "seeddb.bin"
                                rawName.isNotBlank() -> rawName
                                else -> "aes_keys.txt"
                            }
                            val sysDir = File(NativeBridgeHost.resolveUserDirectoryPath(), "sysdata").apply { mkdirs() }
                            val dest = File(sysDir, targetName)
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                dest.outputStream().use { output -> input.copyTo(output) }
                            } ?: error("Cannot open input stream")
                            targetName
                        }
                    }
                    outcome.onSuccess { targetName ->
                        refreshTrigger++
                        Toast.makeText(context, context.getString(R.string.setup_3ds_imported_toast, targetName), Toast.LENGTH_SHORT).show()
                    }.onFailure { ex ->
                        Toast.makeText(context, context.getString(R.string.setup_3ds_import_failed_toast, ex.message ?: ""), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        regRef.launch(arrayOf("*/*"))
    }

    SettingsDialogScaffold(
        title = stringResource(R.string.setup_3ds_dialog_title),
        subtitle = stringResource(R.string.setup_3ds_dialog_subtitle),
        icon = Icons.Filled.Tune,
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            // 1. Decryption Keys
            SetupSectionHeader(stringResource(R.string.setup_3ds_keys_header))
            SetupSectionCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KeyBadge("boot9.bin", (keyMask and 1) != 0, Modifier.weight(1f))
                        KeyBadge("aes_keys", (keyMask and 4) != 0 || (keyMask and 2) != 0, Modifier.weight(1f))
                        KeyBadge("seeddb", (keyMask and 8) != 0, Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        KeyBadge("Nintendo 3DS NAND", sysTitlesStatus.getOrElse(0) { false }, Modifier.weight(1f))
                        KeyBadge("New Nintendo 3DS NAND", sysTitlesStatus.getOrElse(1) { false }, Modifier.weight(1f))
                    }
                    SetupActionButton(
                        text = stringResource(R.string.setup_3ds_import_key_btn),
                        icon = Icons.Filled.FileOpen,
                        onClick = { launchKeyPicker() },
                    )
                }
            }

            // 2. Speedhacks & SPIR-V Optimizer
            SetupSectionHeader(stringResource(R.string.setup_3ds_speedhacks_header))
            SetupSectionCard {
                SetupToggleRow(
                    title = stringResource(R.string.setup_3ds_fmv_hack),
                    summary = stringResource(R.string.setup_3ds_fmv_hack_summary),
                    checked = fmvHack,
                    onCheckedChange = { fmvHack = it },
                )
                SetupCardDivider()
                SetupToggleRow(
                    title = stringResource(R.string.setup_3ds_skip_slow_draw),
                    summary = stringResource(R.string.setup_3ds_skip_slow_draw_summary),
                    checked = skipSlowDraw,
                    onCheckedChange = { skipSlowDraw = it },
                )
                SetupCardDivider()
                SetupToggleRow(
                    title = stringResource(R.string.setup_3ds_skip_tex_copy),
                    summary = stringResource(R.string.setup_3ds_skip_tex_copy_summary),
                    checked = skipTexCopy,
                    onCheckedChange = { skipTexCopy = it },
                )
                SetupCardDivider()
                SetupToggleRow(
                    title = stringResource(R.string.setup_3ds_accurate_mul),
                    summary = stringResource(R.string.setup_3ds_accurate_mul_summary),
                    checked = accurateMul,
                    onCheckedChange = { accurateMul = it },
                )
                SetupCardDivider()
                SetupToggleRow(
                    title = stringResource(R.string.setup_3ds_audio_stretch),
                    summary = stringResource(R.string.setup_3ds_audio_stretch_summary),
                    checked = audioStretch,
                    onCheckedChange = { audioStretch = it },
                )
                SetupCardDivider()
                SetupToggleRow(
                    title = stringResource(R.string.setup_3ds_spirv_opt),
                    summary = stringResource(R.string.setup_3ds_spirv_opt_summary),
                    checked = spirvOpt,
                    onCheckedChange = { spirvOpt = it },
                )
            }

            // 3. Stereoscopic 3D Engine
            val currentUiIdx = stereoUiOrder.indexOf(render3dMode).let { if (it < 0) 0 else it }
            val currentModeLabel = modes3d.getOrElse(currentUiIdx) { stringResource(R.string.video_vulkan_3d_depth_mode_off) }
            SetupSectionHeader(stringResource(R.string.setup_3ds_3d_section_header))
            SetupSectionCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 58.dp)
                        .clickable {
                            showSettingsComposeDialog(context) { dismissChoice ->
                                SettingsChoiceDialogContent(
                                    title = context.getString(R.string.setup_3ds_3d_mode_label),
                                    icon = Icons.Filled.Layers,
                                    options = modes3d.toList(),
                                    values = stereoUiOrder.map { it.toString() },
                                    selectedValue = render3dMode.toString(),
                                    onSelect = { selected ->
                                        render3dMode = selected.toIntOrNull() ?: 0
                                    },
                                    onDismiss = dismissChoice,
                                )
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Layers,
                        contentDescription = null,
                        tint = colors.green,
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.setup_3ds_3d_mode_label),
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = currentModeLabel,
                            color = colors.green,
                            fontFamily = WatermelonMono,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        tint = colors.text2,
                        modifier = Modifier.size(22.dp),
                    )
                }
                SetupCardDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.setup_3ds_3d_depth_label),
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.greenDim)
                                .border(1.dp, colors.green.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = "$depth3d%",
                                color = colors.green,
                                fontFamily = WatermelonMono,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                    Slider(
                        value = depth3d.toFloat(),
                        onValueChange = { depth3d = it.toInt().coerceIn(0, 100) },
                        valueRange = 0f..100f,
                        colors = SliderDefaults.colors(
                            thumbColor = colors.green,
                            activeTrackColor = colors.green,
                            inactiveTrackColor = colors.line,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                SetupCardDivider()
                SetupToggleRow(
                    title = stringResource(R.string.setup_3ds_disable_right_eye),
                    summary = stringResource(R.string.setup_3ds_disable_right_eye_summary),
                    checked = disableRightEye,
                    onCheckedChange = { disableRightEye = it },
                )
                SetupCardDivider()
                val consoleIdx = consoleModelValues.indexOf(consoleModel.toString()).let { if (it < 0) 0 else it }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clickable {
                            showSettingsComposeDialog(context) { dismissChoice ->
                                SettingsChoiceDialogContent(
                                    title = context.getString(R.string.pref_3ds_console_model_title),
                                    icon = Icons.Filled.Tune,
                                    options = consoleModelOptions.toList(),
                                    values = consoleModelValues.toList(),
                                    selectedValue = consoleModel.toString(),
                                    onSelect = { selected ->
                                        consoleModel = selected.toIntOrNull()?.coerceIn(-1, 5) ?: -1
                                    },
                                    onDismiss = dismissChoice,
                                )
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.pref_3ds_console_model_title),
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = consoleModelOptions.getOrElse(consoleIdx) { "" },
                            color = colors.text3,
                            fontSize = 11.5.sp,
                        )
                    }
                }
                SetupCardDivider()
                val vbPalIdx = vbPaletteValues.indexOf(vbColorPalette.toString()).let { if (it < 0) 0 else it }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clickable {
                            showSettingsComposeDialog(context) { dismissChoice ->
                                SettingsChoiceDialogContent(
                                    title = context.getString(R.string.vb_color_palette_title),
                                    icon = Icons.Filled.Layers,
                                    options = vbPaletteOptions.toList(),
                                    values = vbPaletteValues.toList(),
                                    selectedValue = vbColorPalette.toString(),
                                    onSelect = { selected ->
                                        vbColorPalette = selected.toIntOrNull()?.coerceIn(0, 6) ?: 0
                                    },
                                    onDismiss = dismissChoice,
                                )
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.vb_color_palette_title),
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = vbPaletteOptions.getOrElse(vbPalIdx) { "" },
                            color = colors.text3,
                            fontSize = 11.5.sp,
                        )
                    }
                }
                SetupCardDivider()
                val vbAnaglyphIdx = vbAnaglyphValues.indexOf(vbAnaglyphPreset.toString()).let { if (it < 0) 0 else it }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clickable {
                            showSettingsComposeDialog(context) { dismissChoice ->
                                SettingsChoiceDialogContent(
                                    title = context.getString(R.string.vb_anaglyph_preset_title),
                                    icon = Icons.Filled.Layers,
                                    options = vbAnaglyphOptions.toList(),
                                    values = vbAnaglyphValues.toList(),
                                    selectedValue = vbAnaglyphPreset.toString(),
                                    onSelect = { selected ->
                                        vbAnaglyphPreset = selected.toIntOrNull()?.coerceIn(0, 3) ?: 0
                                    },
                                    onDismiss = dismissChoice,
                                )
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.vb_anaglyph_preset_title),
                            color = colors.text,
                            fontFamily = SpaceGrotesk,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = vbAnaglyphOptions.getOrElse(vbAnaglyphIdx) { "" },
                            color = colors.text3,
                            fontSize = 11.5.sp,
                        )
                    }
                }
            }

            // 4. Network: Pretendo / Nimbus & Artic Base
            SetupSectionHeader(stringResource(R.string.setup_3ds_network_header))
            SetupSectionCard {
                SetupToggleRow(
                    title = stringResource(R.string.setup_3ds_pretendo_toggle),
                    summary = stringResource(R.string.setup_3ds_pretendo_summary),
                    checked = pretendoEnabled,
                    onCheckedChange = { pretendoEnabled = it },
                )
                SetupCardDivider()
                SetupToggleRow(
                    title = stringResource(R.string.setup_3ds_artic_controller),
                    summary = stringResource(R.string.setup_3ds_artic_controller_summary),
                    checked = articController,
                    onCheckedChange = { articController = it },
                )
                SetupCardDivider()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SetupTextField(
                        label = stringResource(R.string.setup_3ds_artic_ip_label),
                        value = articIp,
                        onValueChange = { articIp = it },
                        icon = Icons.Filled.Wifi,
                    )
                    SetupActionButton(
                        text = stringResource(R.string.setup_3ds_generate_artic_btn),
                        icon = Icons.Filled.Save,
                        onClick = {
                            val trimmed = articIp.trim()
                            if (trimmed.isNotEmpty()) {
                                val userDir = File(NativeBridgeHost.resolveUserDirectoryPath())
                                val outFile = File(userDir, "ArticBase.artic")
                                runCatching {
                                    outFile.writeText("articbase://$trimmed")
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.setup_3ds_artic_created_toast, outFile.absolutePath),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            }
                        },
                    )
                }
            }

            // 5. Diagnostics & Regex Logs
            SetupSectionHeader(stringResource(R.string.setup_3ds_logs_header))
            SetupSectionCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SetupTextField(
                        label = stringResource(R.string.setup_3ds_log_filter_label),
                        value = logFilter,
                        onValueChange = { logFilter = it },
                        icon = Icons.Filled.Code,
                    )
                    SetupTextField(
                        label = stringResource(R.string.setup_3ds_log_regex_label),
                        value = logRegex,
                        onValueChange = { logRegex = it },
                        icon = Icons.Filled.Code,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        // Sticky Footer CTA matching SettingsComposeDialogs.kt
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(colors.line),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.green)
                    .clickable {
                        prefs.edit()
                            .putBoolean("3ds_fmv_hack", fmvHack)
                            .putBoolean("3ds_skip_slow_draw", skipSlowDraw)
                            .putBoolean("3ds_skip_tex_copy", skipTexCopy)
                            .putBoolean("3ds_accurate_mul", accurateMul)
                            .putBoolean("3ds_audio_stretch", audioStretch)
                            .putBoolean("3ds_spirv_opt", spirvOpt)
                            .putBoolean("3ds_disable_right_eye", disableRightEye)
                            .putString("3ds_console_model", consoleModel.toString())
                            .apply {
                                if (consoleModel in 0..5) {
                                    putBoolean("3ds_is_new_3ds", consoleModel in setOf(2, 4, 5))
                                }
                            }
                            .putString("vb_color_palette", vbColorPalette.toString())
                            .putString("vb_anaglyph_preset", vbAnaglyphPreset.toString())
                            .putInt("3ds_render_mode", render3dMode)
                            .putInt("3ds_depth_factor", depth3d)
                            .putString(
                                "video_vulkan_3d_depth_mode",
                                when (render3dMode) {
                                    1 -> "sbs_xr"
                                    2 -> "sbs_full"
                                    3 -> "anaglyph"
                                    4 -> "interlaced"
                                    5 -> "reverse_interlaced"
                                    6 -> "cardboard_vr"
                                    7 -> "gyro_parallax"
                                    else -> "off"
                                },
                            )
                            .putString("video_vulkan_3d_depth_strength", depth3d.toString())
                            .putBoolean("3ds_pretendo_enabled", pretendoEnabled)
                            .putString("3ds_artic_ip", articIp.trim())
                            .putBoolean("3ds_artic_controller", articController)
                            .putString("3ds_log_filter", logFilter)
                            .putString("3ds_log_regex", logRegex)
                            .apply()

                        CoroutineScope(Dispatchers.IO).launch {
                            runCatching {
                                NativeCoreLoader.load()
                                NativeLibrary.setUserDirectory(NativeBridgeHost.resolveUserDirectoryPath())
                                NativeLibrary.setSpeedhacks(fmvHack, skipSlowDraw, skipTexCopy, accurateMul, audioStretch, false)
                                NativeLibrary.setSpirvOptimization(if (spirvOpt) 1 else 0, false, false)
                                NativeLibrary.setRender3dMode(render3dMode)
                                NativeLibrary.setFactor3d(depth3d)
                                NativeLibrary.setDisableRightEyeRender(disableRightEye)
                                NativeLibrary.setConsoleModel(consoleModel)
                                NativeLibrary.setVbColorPalette(vbColorPalette)
                                NativeLibrary.setVbAnaglyphPreset(vbAnaglyphPreset)
                                NativeLibrary.setLogFilterAndRegex(logFilter, logRegex)
                                NativeLibrary.addDefaultSetting(SettingKeys.last_artic_base_addr(), articIp.trim())
                                NativeLibrary.addDefaultSetting(SettingKeys.use_artic_base_controller(), if (articController) "1" else "0")
                                NativeLibrary.addDefaultSetting(SettingKeys.web_api_url(), if (pretendoEnabled) "https://api.pretendo.cc" else "")
                                NativeLibrary.addDefaultSetting(SettingKeys.enable_required_online_lle_modules(), if (pretendoEnabled) "1" else "0")
                                if (NativeLibrary.isRunning()) {
                                    NativeLibrary.reloadSettings()
                                }
                            }
                        }
                        Toast.makeText(context, context.getString(R.string.setup_3ds_saved_toast), Toast.LENGTH_SHORT).show()
                        onDismiss()
                    }
                    .padding(vertical = 13.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.setup_3ds_save_apply_btn),
                    color = colors.bg,
                    fontFamily = SpaceGrotesk,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun SetupSectionHeader(title: String) {
    val colors = LocalWatermelonColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 12.dp, bottom = 7.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(colors.green),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = title.uppercase(),
            color = colors.text3,
            fontFamily = WatermelonMono,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp,
        )
    }
}

@Composable
private fun SetupSectionCard(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalWatermelonColors.current
    val shape = RoundedCornerShape(15.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface2)
            .border(1.dp, colors.line, shape),
        content = content,
    )
}

@Composable
private fun SetupCardDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(LocalWatermelonColors.current.line),
    )
}

@Composable
private fun KeyBadge(label: String, present: Boolean, modifier: Modifier = Modifier) {
    val colors = LocalWatermelonColors.current
    val bg = if (present) colors.greenDim else colors.red.copy(alpha = 0.12f)
    val border = if (present) colors.green.copy(alpha = 0.65f) else colors.red.copy(alpha = 0.45f)
    val accent = if (present) colors.green else colors.red
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .padding(vertical = 8.dp, horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = if (present) Icons.Filled.CheckCircle else Icons.Filled.Error,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            color = colors.text,
            fontFamily = WatermelonMono,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SetupToggleRow(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalWatermelonColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = colors.text,
                fontFamily = SpaceGrotesk,
                fontSize = 13.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = summary,
                color = colors.text2,
                fontFamily = SpaceGrotesk,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
            )
        }
        WatermelonSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun SetupActionButton(
    text: String,
    icon: ImageVector,
    onClick: () -> Unit,
) {
    val colors = LocalWatermelonColors.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.surface)
            .border(1.dp, colors.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = colors.green,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = text,
            color = colors.text,
            fontFamily = SpaceGrotesk,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SetupTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    icon: ImageVector,
) {
    val colors = LocalWatermelonColors.current
    val shape = RoundedCornerShape(12.dp)
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(
            text = label.uppercase(),
            color = colors.text3,
            fontFamily = WatermelonMono,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            modifier = Modifier.padding(start = 2.dp),
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.surface)
                .border(1.dp, colors.line, shape)
                .padding(horizontal = 12.dp, vertical = 11.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.green,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(9.dp))
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                textStyle = TextStyle(
                    color = colors.text,
                    fontFamily = SpaceGrotesk,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                ),
                cursorBrush = SolidColor(colors.green),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
