package com.storm3ds.emulator.ui.romdetails

import android.content.Context
import android.content.SharedPreferences
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.preference.PreferenceManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import com.storm3ds.emulator.common.Permission
import com.storm3ds.emulator.common.UriPermissionManager
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.domain.model.rom.config.RomConfig
import com.storm3ds.emulator.domain.model.rom.config.RomInputMode
import com.storm3ds.emulator.domain.model.rom.config.RomGbaSlotConfig
import com.storm3ds.emulator.domain.repositories.RomsRepository
import com.storm3ds.emulator.domain.repositories.SettingsRepository
import com.storm3ds.emulator.impl.RomIconProvider
import com.storm3ds.emulator.parcelables.RomParcelable
import com.storm3ds.emulator.ui.romdetails.model.RomConfigUiState
import com.storm3ds.emulator.ui.romdetails.model.RomConfigUpdateEvent
import com.storm3ds.emulator.ui.romdetails.model.RomGbaSlotConfigUiModel
import com.storm3ds.emulator.ui.romlist.RomIcon
import javax.inject.Inject

@HiltViewModel
class RomDetailsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val romDetailsUiMapper: RomDetailsUiMapper,
    private val romsRepository: RomsRepository,
    private val settingsRepository: SettingsRepository,
    private val romIconProvider: RomIconProvider,
    private val uriPermissionManager: UriPermissionManager,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private data class GlobalVideoConfig(
        val renderer: com.storm3ds.emulator.domain.model.VideoRenderer,
        val threadedRendering: Boolean,
        val internalResolutionScaling: Int,
        val filtering: com.storm3ds.emulator.domain.model.VideoFiltering,
        val retroArchShaderPresetPath: String?,
        val retroArchShaderParameters: String?,
        val hasValidRetroArchShaderRoot: Boolean,
    )

    private val _rom = MutableStateFlow(savedStateHandle.get<RomParcelable>(RomDetailsActivity.KEY_ROM)!!.rom)
    val rom = _rom.asStateFlow()

    private val _romConfig = MutableStateFlow(_rom.value.config)

    init {
        refreshRom()
    }

    val romConfigUiState by lazy {
        val uiStateFlow = MutableStateFlow<RomConfigUiState>(RomConfigUiState.Loading)
        viewModelScope.launch {
            val globalCoreVideoConfig = combine(
                settingsRepository.getVideoRenderer(),
                settingsRepository.isThreadedRenderingEnabled(),
                settingsRepository.getVideoInternalResolutionScaling(),
                settingsRepository.getVideoFiltering(),
            ) { renderer, threadedRendering, internalResolutionScaling, filtering ->
                GlobalVideoConfig(
                    renderer = renderer,
                    threadedRendering = threadedRendering,
                    internalResolutionScaling = internalResolutionScaling,
                    filtering = filtering,
                    retroArchShaderPresetPath = null,
                    retroArchShaderParameters = null,
                    hasValidRetroArchShaderRoot = false,
                )
            }
            val globalShaderConfig = combine(
                settingsRepository.observeRetroArchShaderPresetPath(),
                settingsRepository.observeRetroArchShaderParametersText(),
                settingsRepository.observeRetroArchShaderRootValid(),
            ) { presetPath, parameters, hasValidRoot ->
                Triple(presetPath, parameters, hasValidRoot)
            }
            val globalRuntimeConfig = combine(
                settingsRepository.observeDefaultConsoleType(),
                settingsRepository.observeMicSource(),
                observeGlobalRuntimeOverrides(),
            ) { consoleType, micSource, overrides ->
                Triple(consoleType, micSource, overrides)
            }
            combine(
                _romConfig,
                globalRuntimeConfig,
                globalCoreVideoConfig,
                globalShaderConfig,
                settingsRepository.observeRetroAchievementsEnabled(),
            ) { romConfig, globalRuntimeWithOverrides, globalVideoConfig, shaderConfig, globalRetroAchievementsEnabled ->
                val (globalConsoleType, globalMicSource, overrides) = globalRuntimeWithOverrides
                romDetailsUiMapper.mapRomConfigToUi(
                    romConfig = romConfig,
                    globalRuntimeConsoleType = globalConsoleType,
                    globalRuntimeMicSource = globalMicSource,
                    globalVideoRenderer = globalVideoConfig.renderer,
                    globalThreadedRendering = globalVideoConfig.threadedRendering,
                    globalInternalResolutionScaling = globalVideoConfig.internalResolutionScaling,
                    globalVideoFiltering = globalVideoConfig.filtering,
                    globalRetroArchShaderPresetPath = shaderConfig.first,
                    globalRetroArchShaderParameters = shaderConfig.second,
                    hasValidRetroArchShaderRoot = shaderConfig.third,
                    globalRetroAchievementsEnabled = globalRetroAchievementsEnabled,
                    globalArm9Overclock = overrides.arm9Overclock,
                    globalFastForwardSpeedMultiplier = overrides.fastForwardSpeedMultiplier,
                    globalVulkanDriverDisplayName = overrides.activeVulkanDriverLabel,
                    availableVulkanDrivers = overrides.availableVulkanDrivers,
                    isCustomVulkanDriverSupported = overrides.isCustomVulkanSupported,
                    globalIsNew3ds = overrides.isNew3ds,
                    globalCpuClockPercentage = overrides.cpuClockPercentage,
                    globalRender3dMode = overrides.render3dMode,
                    globalRender3dFactor = overrides.render3dFactor,
                    globalUseLimitFramesAheadOfGpu = overrides.useLimitFramesAheadOfGpu,
                    globalSkipDuplicateFrames = overrides.skipDuplicateFrames,
                    globalDisableRightEyeRender = overrides.disableRightEyeRender,
                    globalTextureFilter = overrides.textureFilter,
                    globalSimulate3dsGpuTimings = overrides.simulate3dsGpuTimings,
                    globalSimulateHeadphonesPlugged = overrides.simulateHeadphonesPlugged,
                    globalEnableRealtimeAudio = overrides.enableRealtimeAudio,
                    globalDualScreenKeepAspectRatio = overrides.dualScreenKeepAspectRatio,
                    globalDualScreenIntegerScale = overrides.dualScreenIntegerScale,
                    globalConsoleModel = overrides.consoleModel,
                    globalVbColorPalette = overrides.vbColorPalette,
                )
            }.collect {
                uiStateFlow.value = RomConfigUiState.Ready(it)
            }
        }

        uiStateFlow.asStateFlow()
    }

    fun onRomConfigUpdateEvent(event: RomConfigUpdateEvent) {
        val currentRomConfig = _romConfig.value
        val newRomConfig = when(event) {
            is RomConfigUpdateEvent.RuntimeConsoleUpdate -> currentRomConfig.copy(runtimeConsoleType = event.newRuntimeConsole)
            is RomConfigUpdateEvent.RuntimeMicSourceUpdate -> currentRomConfig.copy(runtimeMicSource = event.newRuntimeMicSource)
            is RomConfigUpdateEvent.UseHgEngineFixUpdate -> currentRomConfig.copy(useHgEngineFix = event.enabled)
            is RomConfigUpdateEvent.InputModeUpdate -> currentRomConfig.copy(
                inputMode = event.inputMode,
                customControllerConfiguration = when {
                    event.inputMode != RomInputMode.CUSTOM -> currentRomConfig.customControllerConfiguration
                    currentRomConfig.customControllerConfiguration != null -> currentRomConfig.customControllerConfiguration
                    else -> settingsRepository.getControllerConfiguration().copy()
                },
            )
            is RomConfigUpdateEvent.LayoutUpdate -> currentRomConfig.copy(layoutId = event.newLayoutId)
            is RomConfigUpdateEvent.GbaSlotTypeUpdated -> currentRomConfig.let {
                val newGbaSlotConfig = when (event.type) {
                    RomGbaSlotConfigUiModel.Type.None -> RomGbaSlotConfig.None
                    RomGbaSlotConfigUiModel.Type.GbaRom -> RomGbaSlotConfig.GbaRom(null, null)
                    RomGbaSlotConfigUiModel.Type.RumblePak -> RomGbaSlotConfig.RumblePak
                    RomGbaSlotConfigUiModel.Type.MemoryExpansion -> RomGbaSlotConfig.MemoryExpansion
                    RomGbaSlotConfigUiModel.Type.AnalogInput -> RomGbaSlotConfig.AnalogInput
                }
                it.copy(gbaSlotConfig = newGbaSlotConfig)
            }
            is RomConfigUpdateEvent.GbaRomPathUpdate -> currentRomConfig.let {
                (currentRomConfig.gbaSlotConfig as? RomGbaSlotConfig.GbaRom)?.let { gbaConfig ->
                    it.copy(gbaSlotConfig = gbaConfig.copy(romPath = event.gbaRomPath))
                }
            }
            is RomConfigUpdateEvent.GbaSavePathUpdate -> currentRomConfig.let {
                (currentRomConfig.gbaSlotConfig as? RomGbaSlotConfig.GbaRom)?.let { gbaConfig ->
                    it.copy(gbaSlotConfig = gbaConfig.copy(savePath = event.gbaSavePath))
                }
            }
            is RomConfigUpdateEvent.CustomNameUpdate -> currentRomConfig.copy(customName = event.customName)
            is RomConfigUpdateEvent.VideoRendererUpdate -> {
                val targetRenderer = event.videoRenderer
                val targetFiltering = currentRomConfig.videoFiltering
                currentRomConfig.copy(
                    videoRenderer = targetRenderer,
                    videoFiltering = targetFiltering?.takeIf { filtering ->
                        targetRenderer == null || filtering.isSupportedByRenderer(targetRenderer)
                    },
                )
            }
            is RomConfigUpdateEvent.ThreadedRenderingUpdate -> currentRomConfig.copy(threadedRendering = event.threadedRendering)
            is RomConfigUpdateEvent.InternalResolutionScalingUpdate -> currentRomConfig.copy(internalResolutionScaling = event.internalResolutionScaling)
            is RomConfigUpdateEvent.VideoFilteringUpdate -> currentRomConfig.copy(videoFiltering = event.videoFiltering)
            is RomConfigUpdateEvent.RetroArchShaderPresetPathUpdate -> currentRomConfig.copy(retroArchShaderPresetPath = event.presetPath)
            is RomConfigUpdateEvent.RetroArchShaderParametersUpdate -> currentRomConfig.copy(retroArchShaderParameters = event.parameters)
            is RomConfigUpdateEvent.RetroAchievementsEnabledUpdate -> currentRomConfig.copy(retroAchievementsEnabled = event.enabled)
            is RomConfigUpdateEvent.DualScreenPresetUpdate -> currentRomConfig.copy(dualScreenPreset = event.preset)
            is RomConfigUpdateEvent.DualScreenKeepAspectRatioUpdate -> currentRomConfig.copy(dualScreenKeepAspectRatio = event.enabled)
            is RomConfigUpdateEvent.DualScreenIntegerScaleUpdate -> currentRomConfig.copy(dualScreenIntegerScale = event.enabled)
            is RomConfigUpdateEvent.ConsoleModelUpdate -> currentRomConfig.copy(consoleModel = event.consoleModel)
            is RomConfigUpdateEvent.VbColorPaletteUpdate -> currentRomConfig.copy(vbColorPalette = event.palette)
            is RomConfigUpdateEvent.TranslatorSourceLangUpdate -> currentRomConfig.copy(translatorSourceLang = event.sourceLang)
            is RomConfigUpdateEvent.Arm9OverclockUpdate -> currentRomConfig.copy(arm9Overclock = event.arm9Overclock)
            is RomConfigUpdateEvent.FastForwardSpeedMultiplierUpdate -> currentRomConfig.copy(fastForwardSpeedMultiplier = event.speedMultiplier)
            is RomConfigUpdateEvent.CustomVulkanDriverUpdate -> currentRomConfig.copy(customVulkanDriverName = event.customVulkanDriverName)
            is RomConfigUpdateEvent.IsNew3dsUpdate -> currentRomConfig.copy(isNew3ds = event.isNew3ds)
            is RomConfigUpdateEvent.CpuClockPercentageUpdate -> currentRomConfig.copy(cpuClockPercentage = event.cpuClockPercentage)
            is RomConfigUpdateEvent.Render3dModeUpdate -> currentRomConfig.copy(render3dMode = event.render3dMode)
            is RomConfigUpdateEvent.Render3dFactorUpdate -> currentRomConfig.copy(render3dFactor = event.render3dFactor)
            is RomConfigUpdateEvent.UseLimitFramesAheadOfGpuUpdate -> currentRomConfig.copy(useLimitFramesAheadOfGpu = event.enabled)
            is RomConfigUpdateEvent.SkipDuplicateFramesUpdate -> currentRomConfig.copy(skipDuplicateFrames = event.enabled)
            is RomConfigUpdateEvent.DisableRightEyeRenderUpdate -> currentRomConfig.copy(disableRightEyeRender = event.enabled)
            is RomConfigUpdateEvent.TextureFilterUpdate -> currentRomConfig.copy(textureFilter = event.filter)
            is RomConfigUpdateEvent.Simulate3dsGpuTimingsUpdate -> currentRomConfig.copy(simulate3dsGpuTimings = event.enabled)
            is RomConfigUpdateEvent.SimulateHeadphonesPluggedUpdate -> currentRomConfig.copy(simulateHeadphonesPlugged = event.enabled)
            is RomConfigUpdateEvent.EnableRealtimeAudioUpdate -> currentRomConfig.copy(enableRealtimeAudio = event.enabled)
            is RomConfigUpdateEvent.ResetToDefaults -> {
                val base = if (_rom.value.isDsiWareTitle) RomConfig.forDsiWareTitle() else RomConfig.default()
                if (event.preserveCustomName) {
                    base.copy(customName = currentRomConfig.customName)
                } else {
                    base
                }
            }
        }

        newRomConfig?.let { newConfig ->
            _romConfig.value = newConfig
            _rom.update { it.copy(config = newConfig) }
            saveRomConfig(newConfig)
        }
    }

    fun refreshRom() {
        viewModelScope.launch {
            val refreshedRom = romsRepository.getRomAtUri(_rom.value.uri) ?: return@launch
            val currentConfig = _romConfig.value
            val refreshedConfig = if (isDefaultConfig(refreshedRom) && !isDefaultConfig(_rom.value.copy(config = currentConfig))) {
                currentConfig
            } else {
                refreshedRom.config
            }
            _rom.value = refreshedRom.copy(config = refreshedConfig)
            _romConfig.value = refreshedConfig
        }
    }

    suspend fun getRomIcon(rom: Rom): RomIcon {
        val romIconBitmap = romIconProvider.getRomIcon(rom)
        val iconFiltering = settingsRepository.getRomIconFiltering()
        return RomIcon(romIconBitmap, iconFiltering)
    }

    private fun saveRomConfig(newConfig: RomConfig) {
        if (newConfig.gbaSlotConfig is RomGbaSlotConfig.GbaRom) {
            newConfig.gbaSlotConfig.romPath?.let { uriPermissionManager.persistFilePermissions(it, Permission.READ) }
            newConfig.gbaSlotConfig.savePath?.let { uriPermissionManager.persistFilePermissions(it, Permission.READ_WRITE) }
        }
        romsRepository.updateRomConfig(_rom.value, newConfig)
    }

    private data class GlobalRuntimeOverrides(
        val arm9Overclock: Int,
        val fastForwardSpeedMultiplier: Float,
        val activeVulkanDriverLabel: String,
        val availableVulkanDrivers: List<Pair<String?, String>>,
        val isCustomVulkanSupported: Boolean,
        val isNew3ds: Boolean,
        val cpuClockPercentage: Int,
        val render3dMode: Int,
        val render3dFactor: Int,
        val useLimitFramesAheadOfGpu: Boolean,
        val skipDuplicateFrames: Boolean,
        val disableRightEyeRender: Boolean,
        val textureFilter: Int,
        val simulate3dsGpuTimings: Boolean,
        val simulateHeadphonesPlugged: Boolean,
        val enableRealtimeAudio: Boolean,
        val dualScreenKeepAspectRatio: Boolean,
        val dualScreenIntegerScale: Boolean,
        val consoleModel: Int,
        val vbColorPalette: Int,
    )

    private fun readGlobalRuntimeOverrides(): GlobalRuntimeOverrides {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val isNew3ds = prefs.getBoolean("3ds_is_new_3ds", true)
        val consoleModel = (prefs.getString("3ds_console_model", "-1") ?: "-1").toIntOrNull()?.coerceIn(-1, 5) ?: -1
        val vbColorPalette = (prefs.getString("vb_color_palette", "0") ?: "0").toIntOrNull()?.coerceIn(0, 6) ?: 0
        val cpuClockPercentage = (prefs.getString("3ds_cpu_clock_percentage", "100") ?: "100").toIntOrNull()?.coerceIn(25, 200) ?: 100
        val render3dMode = settingsRepository.getVulkan3dDepthMode()
        val render3dFactor = settingsRepository.getVulkan3dDepthStrength()
        val useLimitFramesAheadOfGpu = prefs.getBoolean("3ds_limit_frames_ahead_of_gpu", false)
        val skipDuplicateFrames = prefs.getBoolean("3ds_skip_duplicate_frames", false)
        val disableRightEyeRender = prefs.getBoolean("3ds_disable_right_eye", false)
        val textureFilter = (prefs.getString("video_texture_filter", "0") ?: "0").toIntOrNull()?.coerceIn(0, 5) ?: 0
        val simulate3dsGpuTimings = prefs.getBoolean("3ds_simulate_gpu_timings", false)
        val simulateHeadphonesPlugged = prefs.getBoolean("3ds_simulate_headphones", false)
        val enableRealtimeAudio = prefs.getBoolean("3ds_realtime_audio", false)
        val customVulkanSupported = com.storm3ds.emulator.impl.AdrenoVulkanDriverSupport.isSupported(context)
        val systemLabel = context.getString(com.storm3ds.emulator.R.string.rom_config_vulkan_driver_system)
        val globalLabel = context.getString(com.storm3ds.emulator.R.string.rom_config_vulkan_driver_global)
        val activeDriverLabel = if (customVulkanSupported &&
            settingsRepository.getVulkanDriverMode() == com.storm3ds.emulator.domain.model.VulkanDriverMode.CUSTOM
        ) {
            settingsRepository.getCustomVulkanDriverDisplayName() ?: systemLabel
        } else {
            systemLabel
        }
        val driverOptions = if (customVulkanSupported) {
            listOf(Pair(null, globalLabel), Pair("__SYSTEM__", systemLabel)) +
                settingsRepository.getInstalledVulkanDrivers().map { Pair(it.id, it.displayName) }
        } else {
            listOf(Pair(null, systemLabel))
        }
        return GlobalRuntimeOverrides(
            arm9Overclock = settingsRepository.getArm9Overclock(),
            fastForwardSpeedMultiplier = settingsRepository.getFastForwardSpeedMultiplier(),
            activeVulkanDriverLabel = activeDriverLabel,
            availableVulkanDrivers = driverOptions,
            isCustomVulkanSupported = customVulkanSupported,
            isNew3ds = isNew3ds,
            cpuClockPercentage = cpuClockPercentage,
            render3dMode = render3dMode,
            render3dFactor = render3dFactor,
            useLimitFramesAheadOfGpu = useLimitFramesAheadOfGpu,
            skipDuplicateFrames = skipDuplicateFrames,
            disableRightEyeRender = disableRightEyeRender,
            textureFilter = textureFilter,
            simulate3dsGpuTimings = simulate3dsGpuTimings,
            simulateHeadphonesPlugged = simulateHeadphonesPlugged,
            enableRealtimeAudio = enableRealtimeAudio,
            dualScreenKeepAspectRatio = settingsRepository.isExternalDisplayKeepAspectRationEnabled(),
            dualScreenIntegerScale = settingsRepository.isDualScreenIntegerScaleEnabled(),
            consoleModel = consoleModel,
            vbColorPalette = vbColorPalette,
        )
    }

    private fun observeGlobalRuntimeOverrides(): Flow<GlobalRuntimeOverrides> = callbackFlow {
        val prefs = PreferenceManager.getDefaultSharedPreferences(context)
        val watchedKeys = setOf(
            "arm9_overclock",
            "fast_forward_speed_multiplier",
            "video_vulkan_driver_mode",
            "video_vulkan_selected_driver_id",
            "video_vulkan_custom_drivers",
            "video_vulkan_custom_driver_name",
            "video_vulkan_custom_driver_dir",
            "video_vulkan_custom_driver_display_name",
            "3ds_is_new_3ds",
            "3ds_console_model",
            "vb_color_palette",
            "external_display_keep_aspect_ratio",
            "dual_screen_integer_scale",
            "3ds_cpu_clock_percentage",
            "video_vulkan_3d_depth_mode",
            "video_vulkan_3d_depth_strength",
            "3ds_limit_frames_ahead_of_gpu",
            "3ds_skip_duplicate_frames",
            "3ds_disable_right_eye",
            "video_texture_filter",
            "3ds_simulate_gpu_timings",
            "3ds_simulate_headphones",
            "3ds_realtime_audio",
        )
        trySend(readGlobalRuntimeOverrides())
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == null || key in watchedKeys) {
                trySend(readGlobalRuntimeOverrides())
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    private fun isDefaultConfig(rom: Rom): Boolean {
        val defaultConfig = if (rom.isDsiWareTitle) {
            RomConfig.forDsiWareTitle()
        } else {
            RomConfig.default()
        }
        return rom.config == defaultConfig
    }
}
