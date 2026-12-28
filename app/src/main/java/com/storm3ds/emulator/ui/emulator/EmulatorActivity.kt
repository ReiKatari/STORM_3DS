package com.storm3ds.emulator.ui.emulator

import com.storm3ds.emulator.extensions.showImmersive

import android.os.Looper
import kotlin.math.roundToInt

import android.content.BroadcastReceiver
import com.storm3ds.emulator.ui.emulator.sensor.RealWorldPeripheralSensorBridge
import com.storm3ds.emulator.ui.emulator.ui.QuickSlotCarouselOverlay
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.text.InputType
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.preference.PreferenceManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.SwitchCompat
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import com.storm3ds.emulator.ui.common.bouncingClickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import androidx.core.os.ConfigurationCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.isGone
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.window.layout.FoldingFeature
import androidx.window.layout.WindowInfoTracker
import com.squareup.picasso.Picasso
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.storm3ds.emulator.MelonEmulator
import com.storm3ds.emulator.R
import com.storm3ds.emulator.common.PermissionHandler
import com.storm3ds.emulator.databinding.ActivityEmulatorBinding
import com.storm3ds.emulator.domain.model.ConsoleType
import com.storm3ds.emulator.domain.model.ControllerConfiguration
import com.storm3ds.emulator.domain.model.DualScreenPreset
import com.storm3ds.emulator.domain.model.ExternalDisplayMode
import com.storm3ds.emulator.domain.model.FpsCounterPosition
import com.storm3ds.emulator.domain.model.Rect
import com.storm3ds.emulator.domain.model.RetroArchShaderSourceResolution
import com.storm3ds.emulator.domain.model.SaveStateSlot
import com.storm3ds.emulator.domain.model.VideoFiltering
import com.storm3ds.emulator.domain.model.VideoRenderer
import com.storm3ds.emulator.domain.model.retroachievements.RaPendingCounts
import com.storm3ds.emulator.domain.model.layout.Insets
import com.storm3ds.emulator.domain.model.layout.LayoutComponent
import com.storm3ds.emulator.domain.model.layout.ScreenFold
import com.storm3ds.emulator.domain.model.rom.Rom
import com.storm3ds.emulator.domain.model.rom.config.RuntimeMicSource
import com.storm3ds.emulator.domain.model.ui.Orientation
import com.storm3ds.emulator.domain.repositories.SettingsRepository
import com.storm3ds.emulator.extensions.insetsControllerCompat
import com.storm3ds.emulator.extensions.setLayoutOrientation
import com.storm3ds.emulator.impl.ShaderCompatibilityLog
import com.storm3ds.emulator.impl.ShaderCompileTimeStore
import com.storm3ds.emulator.impl.emulator.LifecycleOwnerProvider
import com.storm3ds.emulator.impl.emulator.debug.RendererDebugBridge
import com.storm3ds.emulator.impl.layout.DeviceLayoutDisplayMapper
import com.storm3ds.emulator.impl.layout.SecondaryDisplaySelector
import com.storm3ds.emulator.impl.system.AppForegroundStateObserver
import com.storm3ds.emulator.impl.vulkan.VulkanCompatibilityDatabase
import com.storm3ds.emulator.parcelables.RomInfoParcelable
import com.storm3ds.emulator.parcelables.RomParcelable
import com.storm3ds.emulator.ui.cheats.CheatsActivity
import com.storm3ds.emulator.ui.common.rom.EmulatorLaunchValidatorDelegate
import com.storm3ds.emulator.ui.emulator.component.EmulatorOverlayTracker
import com.storm3ds.emulator.ui.emulator.component.RaPendingExitContext
import com.storm3ds.emulator.ui.emulator.component.RaPendingModalState
import com.storm3ds.emulator.ui.emulator.component.RaPendingSyncResult
import com.storm3ds.emulator.ui.emulator.input.ConnectedControllerManager
import com.storm3ds.emulator.ui.emulator.input.EmulatorRumbleManager
import com.storm3ds.emulator.ui.emulator.input.FrontendInputHandler
import com.storm3ds.emulator.ui.emulator.input.INativeInputListener
import com.storm3ds.emulator.ui.emulator.input.InputProcessor
import com.storm3ds.emulator.ui.emulator.input.MelonTouchHandler
import com.storm3ds.emulator.ui.emulator.model.EmulatorOverlay
import com.storm3ds.emulator.ui.emulator.model.EmulatorState
import com.storm3ds.emulator.ui.emulator.model.EmulatorUiEvent
import com.storm3ds.emulator.ui.emulator.model.HardcorePendingExitChoice
import com.storm3ds.emulator.ui.emulator.model.RaPendingSyncResultAction
import com.storm3ds.emulator.ui.emulator.model.LaunchArgs
import com.storm3ds.emulator.ui.emulator.model.OfflineAchievementsSyncChoice
import com.storm3ds.emulator.ui.emulator.model.InGameRomSettingsMenuState
import com.storm3ds.emulator.ui.emulator.model.PauseMenu
import com.storm3ds.emulator.ui.emulator.model.RAEventUi
import com.storm3ds.emulator.ui.emulator.model.RumbleEvent
import com.storm3ds.emulator.ui.emulator.model.RuntimeInputLayoutConfiguration
import com.storm3ds.emulator.ui.emulator.model.RuntimeRendererConfiguration
import com.storm3ds.emulator.ui.emulator.model.ToastEvent
import com.storm3ds.emulator.ui.emulator.model.RetroAchievementsLoadStage
import com.storm3ds.emulator.ui.emulator.model.VulkanCompileProgress
import com.storm3ds.emulator.ui.emulator.model.VulkanPresentationConfig
import com.storm3ds.emulator.ui.emulator.render.ChoreographerFrameRenderer
import com.storm3ds.emulator.ui.emulator.render.ChoreographerFrameRendererFactory
import com.storm3ds.emulator.ui.emulator.render.ExternalPresentation
import com.storm3ds.emulator.ui.emulator.render.FrameRenderCoordinator
import com.storm3ds.emulator.ui.emulator.render.OpenGlFrameRenderCoordinator
import com.storm3ds.emulator.ui.emulator.render.VulkanFrameRenderCoordinator
import com.storm3ds.emulator.ui.emulator.rewind.EdgeSpacingDecorator
import com.storm3ds.emulator.ui.emulator.rewind.RewindSaveStateAdapter
import com.storm3ds.emulator.ui.emulator.rewind.model.RewindWindow
import com.storm3ds.emulator.ui.emulator.rom.SaveStateAdapter
import com.storm3ds.emulator.ui.emulator.ui.AchievementListDialog
import com.storm3ds.emulator.ui.emulator.ui.AchievementUpdatesUi
import com.storm3ds.emulator.ui.emulator.ui.DualScreenPresetsDialog
import com.storm3ds.emulator.ui.emulator.ui.PendingSubmissionsDialog
import com.storm3ds.emulator.ui.inputsetup.InputSetupActivity
import com.storm3ds.emulator.ui.layouts.LayoutSelectorActivity
import com.storm3ds.emulator.ui.layouteditor.model.LayoutTarget
import com.storm3ds.emulator.ui.settings.SettingsActivity
import com.storm3ds.emulator.ui.theme.MelonTheme
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.UUID
import javax.inject.Inject
import kotlin.math.max

@AndroidEntryPoint
class EmulatorActivity : AppCompatActivity() {
    companion object {
        const val KEY_ROM = "rom"
        const val KEY_PATH = "PATH"
        const val KEY_URI = "uri"
        const val KEY_BOOT_FIRMWARE_CONSOLE = "boot_firmware_console"
        const val KEY_BOOT_FIRMWARE_ONLY = "boot_firmware_only"
        const val ACTION_DEBUG_CAPTURE = "com.storm3ds.emulator.DEBUG_CAPTURE"
        private const val DEFAULT_VULKAN_DEBUG_DIR = "/storage/emulated/0/STORM 3DS/debug"
        private val STARTUP_PRESENTATION_REFRESH_DELAYS_MS = longArrayOf(0L, 120L, 350L, 800L)
        private const val OVERLAY_FOCUS_ATTEMPTS = 12
        private const val OVERLAY_FOCUS_RETRY_MS = 32L
        private const val SHADER_DIAGNOSTICS_POLL_MS = 1500L
        private const val DS_SCREEN_WIDTH = 400
        private const val DS_FRAME_ATLAS_HEIGHT = 480
        private const val SHADER_PREWARM_LAYOUT_TIMEOUT_MS = 2000L
        private const val SHADER_PREWARM_LAYOUT_POLL_MS = 50L
        private const val SHADER_PREWARM_MESSAGE_SETTLE_MS = 150L
        private const val LEDGER_EXPIRATION_DAY_MS = 24L * 60L * 60L * 1000L

        fun getRomEmulatorActivityIntent(context: Context, rom: Rom): Intent {
            return Intent(context, EmulatorActivity::class.java).apply {
                putExtra(KEY_ROM, RomParcelable(rom))
            }
        }

        fun getFirmwareEmulatorActivityIntent(context: Context, consoleType: ConsoleType): Intent {
            return Intent(context, EmulatorActivity::class.java).apply {
                putExtra(KEY_BOOT_FIRMWARE_ONLY, true)
                putExtra(KEY_BOOT_FIRMWARE_CONSOLE, consoleType.ordinal)
            }
        }
    }

    private lateinit var binding: ActivityEmulatorBinding
    private var lowBatteryReceiverRegistered = false
    private var isLowBatteryPowerSaverActive = false
    private var lowBatterySavedScale: Int? = null
    private var lowBatterySavedSsao: Boolean? = null
    private var activeGyroActivationMode: String = "always"
    private val lowBatteryReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            handleBatteryStatusIntent(intent)
        }
    }
    private val viewModel: EmulatorViewModel by viewModels(
        extrasProducer = {
            val extras = MutableCreationExtras(defaultViewModelCreationExtras)
            // Inject intent data into view-model creation extras to make it accessible through the SavedStateHandle
            intent.data?.let { dataUri ->
                val existingExtras = extras[DEFAULT_ARGS_KEY]?.let { Bundle(it) } ?: Bundle()
                existingExtras.putString(KEY_URI, dataUri.toString())
                extras[DEFAULT_ARGS_KEY] = existingExtras
            }
            extras
        }
    )

    @Inject
    lateinit var secondaryDisplaySelector: SecondaryDisplaySelector

    @Inject
    lateinit var deviceLayoutDisplayMapper: DeviceLayoutDisplayMapper

    @Inject
    lateinit var picasso: Picasso

    @Inject
    lateinit var permissionHandler: PermissionHandler

    @Inject
    lateinit var lifecycleOwnerProvider: LifecycleOwnerProvider

    @Inject
    lateinit var appForegroundStateObserver: AppForegroundStateObserver

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var boxArtRepository: com.storm3ds.emulator.ui.romlist.boxart.BoxArtRepository

    private val cameraImagePickerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                    )
                } catch (_: Throwable) {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            }
        }
        com.storm3ds.emulator.nativebridge.camera.StillImageCameraHelper.onFilePickerResult(uri?.toString())
        tryResumeEmulatorIfReady()
    }

    private val amiiboPickerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                val userRoot = com.storm3ds.emulator.nativebridge.NativeBridgeHost.resolveUserDirectoryPath()
                val amiiboDir = File(userRoot, "amiibo").apply { mkdirs() }
                val dest = File(amiiboDir, "live_amiibo.bin")
                val ok = runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    }
                    com.storm3ds.emulator.nativebridge.NativeLibrary.loadAmiibo(dest.absolutePath)
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    if (!isFinishing && !isDestroyed) {
                        android.widget.Toast.makeText(
                            this@EmulatorActivity,
                            getString(if (ok) R.string.amiibo_loaded_toast else R.string.amiibo_load_failed_toast),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    tryResumeEmulatorIfReady()
                }
            }
        } else {
            tryResumeEmulatorIfReady()
        }
    }

    private var presentation: ExternalPresentation? = null
    private val defaultPrefs by lazy(LazyThreadSafetyMode.NONE) { PreferenceManager.getDefaultSharedPreferences(this) }
    private var lastFpsHudText: String? = null
    private var lastResHudText: String? = null
    private var lastResHudBg: Boolean? = null
    private var lastKnownGoodTopRect: Rect? = null
    private var lastKnownGoodBottomRect: Rect? = null

    private lateinit var handler: Handler
    private val displayListener = object : DisplayManager.DisplayListener {

        override fun onDisplayAdded(displayId: Int) {
            runOnUiThread {
                updateDisplays()
            }
        }

        override fun onDisplayRemoved(displayId: Int) {
            runOnUiThread {
                updateDisplays()
            }
        }

        override fun onDisplayChanged(displayId: Int) {
            updateDisplays()
        }
    }

    private val connectedControllerManager = ConnectedControllerManager()
    private lateinit var emulatorLaunchValidatorDelegate: EmulatorLaunchValidatorDelegate
    private lateinit var emulatorRumbleManager: EmulatorRumbleManager
    private lateinit var frameRenderCoordinator: FrameRenderCoordinator
    private lateinit var choreographerFrameRenderer: ChoreographerFrameRenderer
    private lateinit var mainScreenRenderer: DSRenderer
    private lateinit var melonTouchHandler: MelonTouchHandler
    private lateinit var nativeInputListener: INativeInputListener
    private var currentRuntimeRendererConfiguration: RuntimeRendererConfiguration? = null
    private var lastOpenGlRetroArchFilterKey: String? = null
    private var prewarmedOpenGlRetroArchFilterKey: String? = null
    private var shaderDiagnosticsRunnable: Runnable? = null
    @Inject lateinit var shaderCompatibilityLog: ShaderCompatibilityLog
    @Inject lateinit var shaderCompileTimeStore: ShaderCompileTimeStore
    @Inject lateinit var cheatsRepository: com.storm3ds.emulator.domain.repositories.CheatsRepository
    @Inject lateinit var saveStatesRepository: com.storm3ds.emulator.domain.repositories.SaveStatesRepository
    private var currentMainScreenBackground = com.storm3ds.emulator.domain.model.RuntimeBackground.None
    private var currentPresentationBackend = PresentationBackend.OPEN_GL
    private var startupPresentationRefreshRunnable: Runnable? = null
    private var startupPresentationRefreshAttempts = 0
    private var rendererDebugPauseEmulation = true
    private var currentVulkanDebugViewMode = 0
    private var cachedResolutionHudPosition: String = "hidden"
    private var cachedFallbackVideoRenderer: VideoRenderer = VideoRenderer.OPENGL
    private var isDebugCaptureReceiverRegistered = false
    private val debugCaptureReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (!isDebuggableBuild() || intent?.action != ACTION_DEBUG_CAPTURE) {
                return
            }
            val outputDir = resolveSafeDebugCaptureDir(intent.getStringExtra("output_dir"))
            if (intent.hasExtra("debug_view_mode")) {
                val mode = intent.getIntExtra("debug_view_mode", 0).coerceIn(0, 3)
                currentVulkanDebugViewMode = mode
                runCatching { MelonEmulator.setVulkanDebugViewMode(mode) }
            }
            if (intent.hasExtra("compositor_mode")) {
                val compMode = intent.getIntExtra("compositor_mode", 0).coerceIn(0, 1)
                runCatching { MelonEmulator.setVulkanCompositorMode(compMode) }
            }
            if (intent.hasExtra("thick_edges")) {
                val thick = intent.getBooleanExtra("thick_edges", false)
                runCatching { MelonEmulator.setVulkanThickHighResEdges(thick) }
            }
            handleDebugCaptureIntent(outputDir)
        }
    }

    private fun resolveSafeDebugCaptureDir(rawDir: String?): String {
        val defaultDir = "$DEFAULT_VULKAN_DEBUG_DIR/regression"
        val trimmed = rawDir?.trim()?.takeIf { it.isNotEmpty() } ?: return defaultDir
        return runCatching {
            val candidate = File(trimmed).canonicalFile
            val allowedRoots = listOfNotNull(
                File(DEFAULT_VULKAN_DEBUG_DIR).canonicalFile,
                filesDir.canonicalFile,
                cacheDir.canonicalFile,
                getExternalFilesDir(null)?.canonicalFile,
            )
            val isAllowed = allowedRoots.any { root ->
                candidate == root || candidate.path.startsWith(root.path + File.separator)
            }
            if (isAllowed) candidate.absolutePath else defaultDir
        }.getOrDefault(defaultDir)
    }
    private var isClosingEmulator = false
    private var isFrameRenderCoordinatorStopped = false
    private var excludeTouchScreenFromSystemGestures = false
    private var externalDisplayMode = ExternalDisplayMode.MELON_DUAL_DS
    private val sessionStartElapsedRealtime = android.os.SystemClock.elapsedRealtime()
    private var baseInternalResolutionScale = 1
    private var liveDrsScale = 1
    private var thermalScaleCap: Int? = null
    private var thermalStatusListener: Any? = null
    private var drsLowFpsCounter = 0
    private var drsStableFpsCounter = 0
    private val drsScaleSteps = intArrayOf(16, 12, 8, 7, 6, 5, 4, 3, 2, 1)
    private val frontendInputHandler = object : FrontendInputHandler() {
        var fastForwardEnabled = false
            private set
        private var fastForwardHoldPressed = false
        private var fastForwardHoldKeyPressed = false
        var microphoneEnabled = true
            private set

        private val fastForwardGestureController by lazy {
            com.storm3ds.emulator.ui.emulator.input.SpeedHotkeyGestureController(
                isCurrentlyActive = { fastForwardEnabled },
                canActivate = { viewModel.onFastForwardToggleRequested() },
                onSetActive = { active -> setFastForwardLatched(active) },
                onOpenRadialWheel = { openFastForwardRadialWheel() },
            )
        }

        private val rewindGestureController by lazy {
            com.storm3ds.emulator.ui.emulator.input.SpeedHotkeyGestureController(
                isCurrentlyActive = { isHoldRewinding },
                canActivate = { canStartRewindPlayback() },
                onSetActive = { active ->
                    if (active) {
                        startHoldRewindLoop()
                    } else {
                        stopHoldRewindLoop()
                    }
                },
                onOpenRadialWheel = { openRewindRadialWheel() },
            )
        }

        override fun onSoftInputTogglePressed() {
            binding.viewLayoutControls.toggleSoftInputVisibility()
            presentation?.layoutView?.toggleSoftInputVisibility()
        }

        override fun onPausePressed() {
            stopHoldRewindLoop()
            rewindGestureController.reset()
            fastForwardGestureController.onCancel()
            viewModel.pauseEmulator(true)
        }

        override fun onFastForwardPressed() {
            fastForwardGestureController.onPressDown()
        }

        override fun onFastForwardReleased() {
            fastForwardGestureController.onPressUp()
        }

        override fun onFastForwardCanceled() {
            fastForwardGestureController.onCancel()
        }

        fun setFastForwardLatched(enabled: Boolean) {
            if (enabled && !viewModel.onFastForwardToggleRequested()) {
                return
            }
            if (enabled) {
                // Mutual exclusion: enabling Fast Forward disables Rewind
                stopHoldRewindLoop()
                rewindGestureController.reset()
            }
            fastForwardEnabled = enabled
            val visualActive = fastForwardEnabled || fastForwardHoldPressed || fastForwardHoldKeyPressed
            binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, visualActive)
            presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, visualActive)
            updateFastForwardState()
        }

        fun disableFastForwardFromRewind() {
            if (!fastForwardEnabled && !fastForwardHoldPressed && !fastForwardHoldKeyPressed) {
                return
            }
            fastForwardEnabled = false
            fastForwardHoldPressed = false
            fastForwardHoldKeyPressed = false
            fastForwardGestureController.reset()
            binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, false)
            presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, false)
            updateFastForwardState()
        }

        override fun onFastForwardHoldPressed() {
            if (fastForwardHoldPressed || !viewModel.onFastForwardToggleRequested()) {
                return
            }
            stopHoldRewindLoop()
            rewindGestureController.reset()
            fastForwardHoldPressed = true
            binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, true)
            presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, true)
            updateFastForwardState()
        }

        override fun onFastForwardHoldReleased() {
            if (!fastForwardHoldPressed) {
                return
            }
            fastForwardHoldPressed = false
            val active = fastForwardEnabled || fastForwardHoldPressed || fastForwardHoldKeyPressed
            binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, active)
            presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, active)
            updateFastForwardState()
        }

        override fun onMicrophonePressed() {
            microphoneEnabled = !microphoneEnabled
            binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_MICROPHONE_TOGGLE, microphoneEnabled)
            presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_MICROPHONE_TOGGLE, microphoneEnabled)
            MelonEmulator.setMicrophoneEnabled(microphoneEnabled)
        }

        override fun onResetPressed() {
            viewModel.resetEmulator()
        }

        override fun onSwapScreens() {
            swapScreen()
        }

        override fun onCycleLayout() {
            if (isScreenViewLocked()) {
                Toast.makeText(this@EmulatorActivity, R.string.screen_view_locked_blocked_toast, Toast.LENGTH_SHORT).show()
                return
            }
            cycleNextLayout()
        }

        override fun onQuickSave() {
            viewModel.doQuickSave(viewModel.getActiveQuickSlot())
        }

        override fun onQuickLoad() {
            requestLoadStateWithHardcoreCheck(targetSlotNumber = viewModel.getActiveQuickSlot())
        }

        override fun onSlowMotion() {
            toggleSlowMotion()
        }

        override fun onFrameAdvance() {
            advanceFrame()
        }

        override fun onTakeScreenshot() {
            takeCleanScreenshot()
        }

        override fun onWalkthrough() {
            walkthroughToggleTokenState.intValue += 1
        }

        override fun onRewind() {
            rewindGestureController.onPressDown()
        }

        override fun onRewindReleased() {
            rewindGestureController.onPressUp()
        }

        override fun onRewindCanceled() {
            rewindGestureController.onCancel()
        }

        override fun onRewindHoldPressed() {
            rewindGestureController.onPressDown()
        }

        override fun onRewindHoldReleased() {
            rewindGestureController.onPressUp()
        }

        fun resetRewindGesture() {
            rewindGestureController.reset()
        }

        override fun onTranslate() {
            translatorManager.triggerTranslation()
        }

        override fun onToggleExtraButtons() {
            binding.viewLayoutControls.toggleExtraButtonsVisibility()
        }

        override fun onLockRotation() {
            toggleRotationLock()
        }

        override fun onToggleAnalogStick() {
            val prefs = PreferenceManager.getDefaultSharedPreferences(this@EmulatorActivity)
            val currentMode = (prefs.getString("pref_touch_dpad_mode", null)?.toIntOrNull()
                ?: if (prefs.getBoolean("pref_touch_dpad_stick_mode", false)) 1 else 0).coerceIn(0, 2)
            val nextMode = (currentMode + 1) % 3
            prefs.edit()
                .putString("pref_touch_dpad_mode", nextMode.toString())
                .putBoolean("pref_touch_dpad_stick_mode", nextMode != 0)
                .apply()
            val msgRes = when (nextMode) {
                0 -> R.string.compat_touch_dpad_mode_enabled
                1 -> R.string.compat_touch_stick_mode_enabled
                else -> R.string.touch_left_mode_floating_enabled
            }
            Toast.makeText(this@EmulatorActivity, msgRes, Toast.LENGTH_SHORT).show()
            binding.viewLayoutControls.invalidateInputControlViews()
            binding.viewLayoutControls.invalidate()
        }

        override fun onToggleScreenViewLock() {
            toggleScreenViewLock()
        }

        fun clearFastForwardHold() {
            fastForwardGestureController.onCancel()
            rewindGestureController.onCancel()
            if (!fastForwardHoldPressed && !fastForwardHoldKeyPressed) {
                return
            }
            fastForwardHoldPressed = false
            fastForwardHoldKeyPressed = false
            binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, fastForwardEnabled)
            presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, fastForwardEnabled)
            updateFastForwardState()
        }

        private fun updateFastForwardState() {
            MelonEmulator.setMuteOnFastForwardEnabled(viewModel.isMuteOnFastForwardEnabled())
            MelonEmulator.setFastForwardEnabled(fastForwardEnabled || fastForwardHoldPressed || fastForwardHoldKeyPressed)
        }
    }

    private val translatorManager by lazy {
        com.storm3ds.emulator.translator.GameTranslatorManager(
            activity = this,
            surfaceProvider = { binding.surfaceMain },
            screenshotProvider = {
                val surfaceView = binding.surfaceMain
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && surfaceView.holder.surface.isValid && surfaceView.width > 0 && surfaceView.height > 0) {
                    val bmp = android.graphics.Bitmap.createBitmap(surfaceView.width, surfaceView.height, android.graphics.Bitmap.Config.ARGB_8888)
                    val latch = java.util.concurrent.CountDownLatch(1)
                    var ok = false
                    runOnUiThread {
                        runCatching {
                            android.view.PixelCopy.request(surfaceView, bmp, { result ->
                                ok = (result == android.view.PixelCopy.SUCCESS)
                                latch.countDown()
                            }, handler)
                        }.onFailure { latch.countDown() }
                    }
                    runCatching { latch.await(400L, java.util.concurrent.TimeUnit.MILLISECONDS) }
                    if (ok) bmp else viewModel.captureScreenshot()
                } else {
                    viewModel.captureScreenshot()
                }
            },
            onPauseEmulator = { viewModel.pauseEmulator(false) },
            onResumeEmulator = { viewModel.resumeEmulator() }
        )
    }

    private val motionSensorManager by lazy {
        com.storm3ds.emulator.ui.emulator.input.MotionSensorManager(
            context = this,
            onShakeDetected = { active ->
                MelonEmulator.setMicrophoneEnabled(active || frontendInputHandler.microphoneEnabled)
            }
        )
    }

    private val screenCaptureLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        translatorManager.onMediaProjectionResult(result.resultCode, result.data)
    }

    private val settingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val logoutRequested =
            result.resultCode == RESULT_OK &&
                result.data?.getBooleanExtra(SettingsActivity.KEY_RA_LOGOUT_REQUESTED, false) == true
        val returnDirectToGame =
            result.resultCode == RESULT_OK &&
                result.data?.getBooleanExtra(SettingsActivity.KEY_RETURN_DIRECT_TO_GAME, false) == true
        if (logoutRequested) {
            viewModel.onRetroAchievementsLogoutRequested()
        } else if (returnDirectToGame) {
            pauseMenuState.value = null
            activeOverlays.clear()
            consoleOverlayStack.clear()
            viewModel.onSettingsChanged(resumeWhenFinished = true)
            resumeGameDirectly()
        } else {
            val pauseMenuStillOpen = pauseMenuState.value != null || activeOverlays.hasActiveOverlays()
            viewModel.onSettingsChanged(resumeWhenFinished = !pauseMenuStillOpen)
            if (pauseMenuStillOpen) {
                requestOverlayHostFocus()
            }
        }
        setupSustainedPerformanceMode()
        setupFpsCounter()
        setupResolutionHud()
        setupConsoleSkin()
        isExtendedPauseMenuState.value = settingsRepository.isExtendedPauseMenuEnabled()
        com.storm3ds.emulator.ui.common.views.ButtonThemeManager.init(this)
        binding.viewLayoutControls.invalidateInputControlViews()
        if (::nativeInputListener.isInitialized) {
            (nativeInputListener as? InputProcessor)?.refreshPreferences()
        }
        ViewCompat.requestApplyInsets(binding.root)
        translatorManager.syncOverlaySettings()
        externalDisplayMode = settingsRepository.getExternalDisplayMode()
        updateDisplays()
        updateRendererScreenAreas()
    }
    private val romInputSettingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onRomCustomInputConfigEdited()
        onReturnedFromRomSettingsActivity()
    }
    private val romLayoutSettingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val layoutId = result.data
                ?.getStringExtra(LayoutSelectorActivity.KEY_SELECTED_LAYOUT_ID)
                ?.let { UUID.fromString(it) }
            viewModel.onRunningRomLayoutSelected(layoutId)
        }
        onReturnedFromRomSettingsActivity()
    }
    private val cheatsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        viewModel.onCheatsChanged()
        viewModel.resumeEmulator()
    }
    private val permissionRequestLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        lifecycleScope.launch {
            it.keys.forEach { permission ->
                permissionHandler.notifyPermissionStatusUpdated(permission)
            }
        }
    }
    private val backPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            handleBackPressed()
        }
    }

    private var offlineSyncChoiceDialog: AlertDialog? = null
    private var offlineSyncProgressDialog: AlertDialog? = null
    private var hardcorePendingExitDialog: AlertDialog? = null
    private var raPendingSyncProgressDialog: AlertDialog? = null
    private var raPendingSyncResultDialog: AlertDialog? = null

    private enum class PresentationBackend {
        OPEN_GL,
        VULKAN,
    }

    private data class ScreenPresentationAreas(
        val topScreenRect: Rect?,
        val bottomScreenRect: Rect?,
        val topAlpha: Float,
        val bottomAlpha: Float,
        val topOnTop: Boolean,
        val bottomOnTop: Boolean,
        val hybridTopScreenRect: Rect?,
        val hybridBottomScreenRect: Rect?,
        val hybridAlpha: Float,
        val hybridOnTop: Boolean,
    )

    private val rewindSaveStateAdapter = RewindSaveStateAdapter {
        viewModel.rewindToState(it)
        closeRewindWindow()
    }
    private val showAchievementList = mutableStateOf(false)
    private val showPendingSubmissionsDialog = mutableStateOf(false)
    private val showDualScreenPresets = mutableStateOf(false)
    private val showScreenLayoutDialog = mutableStateOf(false)
    private val showInteractiveScreenEditor = mutableStateOf(false)
    private val showNetplayDialog = mutableStateOf(false)
    private val cheatsOverlayRomInfo = mutableStateOf<com.storm3ds.emulator.domain.model.RomInfo?>(null)
    private var currentScreenLayoutMode: com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode? = null
    private var customTouchEditorInitialTopRect = Rect(0, 0, 400, 240)
    private var customTouchEditorInitialBottomRect = Rect(0, 240, 320, 240)
    private var customTouchLiveTopRect: Rect? = null
    private var customTouchLiveBottomRect: Rect? = null
    private var customTouchBackupMode: com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode? = null
    private var customTouchBackupTopRect: Rect? = null
    private var customTouchBackupBottomRect: Rect? = null
    private val pauseMenuState = mutableStateOf<com.storm3ds.emulator.ui.emulator.model.PauseMenu?>(null)
    private var pauseToggleConsumedKeyCode: Int? = null

    private val showBootAnimation = mutableStateOf(false)
    private val bootRomReady = mutableStateOf(false)
    private val bootRomTitle = mutableStateOf<String?>(null)
    private val bootIsDsi = mutableStateOf(false)
    private val bootRom = mutableStateOf<Rom?>(null)
    private val bootBoxArtUrl = mutableStateOf<String?>(null)

    private val rewindOverlayState = mutableStateOf<com.storm3ds.emulator.ui.emulator.rewind.model.RewindWindow?>(null)
    private val bootStatus = mutableStateOf<String?>(null)
    private var romLoadingTimeoutJob: kotlinx.coroutines.Job? = null
    private var lastVulkanCompileProgress: VulkanCompileProgress? = null
    private var lastRaLoadStage: RetroAchievementsLoadStage? = null
    private var lastDecryptPromptedRomUri: android.net.Uri? = null
    private var isTranslatorManagerInitialized = false
    private var romLoadErrorDialog: AlertDialog? = null
    private var romNotFoundDialog: AlertDialog? = null
    private var firmwareLoadErrorDialog: AlertDialog? = null

    private data class SaveStatesOverlayData(
        val slots: List<SaveStateSlot>,
        val isSaving: Boolean,
        val onSlotPicked: (SaveStateSlot) -> Unit,
    )
    private val showQuickSlotCarousel = mutableStateOf(false)
    private val raHardcoreLoadConfirmTarget = mutableStateOf<SaveStateSlot?>(null)
    private val raHardcorePeriodicLoadConfirm = mutableStateOf(false)
    private var raHardcoreConfirmOpenedFromPauseMenu = false
    private val isExtendedPauseMenuState = mutableStateOf(false)
    private val showSlowMotionSpeedDialog = mutableStateOf(false)
    private val showRewindRadialWheel = mutableStateOf(false)
    private val showFastForwardRadialWheel = mutableStateOf(false)
    private val walkthroughToggleTokenState = androidx.compose.runtime.mutableIntStateOf(0)
    private val rewindHoldHandler by lazy(LazyThreadSafetyMode.NONE) { Handler(Looper.getMainLooper()) }
    private var isHoldRewinding = false
    private var holdRewindAccumulator = 0f
    private val holdRewindRunnable = object : Runnable {
        override fun run() {
            if (!isHoldRewinding || isDestroyed || isFinishing || isPausedStateOrOverlay() ||
                !com.storm3ds.emulator.nativebridge.NativeLibrary.isRunning()
            ) {
                stopHoldRewindLoop()
                frontendInputHandler.resetRewindGesture()
                return
            }
            val rwRate = com.storm3ds.emulator.ui.emulator.rewind.RewindSpeedStepper.computeStepRate(
                speedMultiplier = settingsRepository.getRewindSpeedMultiplier(),
                rewindInterval = settingsRepository.getRewindPeriodSeconds(),
            )
            holdRewindAccumulator += rwRate
            val steps = holdRewindAccumulator.toInt()
            if (steps >= 1) {
                holdRewindAccumulator -= steps
                val rewound = com.storm3ds.emulator.nativebridge.NativeLibrary.rewindStepsBack(steps)
                val remainingTimestamps = runCatching {
                    com.storm3ds.emulator.nativebridge.NativeLibrary.getRewindTimelineTimestamps().size
                }.getOrDefault(0)
                if (!rewound || remainingTimestamps <= 1) {
                    stopHoldRewindLoop()
                    frontendInputHandler.resetRewindGesture()
                    return
                }
            }
            rewindHoldHandler.postDelayed(
                this,
                com.storm3ds.emulator.ui.emulator.rewind.RewindSpeedStepper.computeStepDelayMs(isHoldRewinding),
            )
        }
    }

    private fun canStartRewindPlayback(): Boolean {
        if (!settingsRepository.isRewindEnabled()) {
            Toast.makeText(this, R.string.rewind_not_enabled, Toast.LENGTH_SHORT).show()
            return false
        }
        if (MelonEmulator.isRetroAchievementsHardcoreActive || viewModel.isRetroAchievementsHardcoreActive()) {
            Toast.makeText(this, R.string.rewind_unavailable_ra_hardcore_enabled, Toast.LENGTH_SHORT).show()
            return false
        }
        return true
    }

    private fun openRewindRadialWheel() {
        if (!canStartRewindPlayback()) {
            return
        }
        stopHoldRewindLoop()
        frontendInputHandler.resetRewindGesture()
        activeOverlays.addActiveOverlay(EmulatorOverlay.REWIND_RADIAL_WHEEL)
        showRewindRadialWheel.value = true
        viewModel.pauseEmulator(false)
        requestOverlayHostFocus()
    }

    private fun openFastForwardRadialWheel() {
        stopHoldRewindLoop()
        frontendInputHandler.resetRewindGesture()
        activeOverlays.addActiveOverlay(EmulatorOverlay.FAST_FORWARD_RADIAL_WHEEL)
        showFastForwardRadialWheel.value = true
        viewModel.pauseEmulator(false)
        requestOverlayHostFocus()
    }

    private fun startHoldRewindLoop() {
        if (!canStartRewindPlayback()) {
            return
        }
        // Mutual exclusion: enabling Rewind disables Fast Forward
        frontendInputHandler.disableFastForwardFromRewind()
        if (isHoldRewinding) return
        val timestamps = runCatching {
            com.storm3ds.emulator.nativebridge.NativeLibrary.getRewindTimelineTimestamps()
        }.getOrElse { LongArray(0) }
        if (timestamps.isEmpty()) {
            binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, false)
            presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, false)
            return
        }
        isHoldRewinding = true
        holdRewindAccumulator = 1.0f
        binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, true)
        presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, true)
        MelonEmulator.setRewindActive(true)
        rewindHoldHandler.post(holdRewindRunnable)
    }

    private fun stopHoldRewindLoop() {
        if (!isHoldRewinding) {
            binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, false)
            presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, false)
            return
        }
        isHoldRewinding = false
        holdRewindAccumulator = 0f
        rewindHoldHandler.removeCallbacks(holdRewindRunnable)
        binding.viewLayoutControls.setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, false)
        presentation?.layoutView?.setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, false)
        MelonEmulator.setRewindActive(false)
        if (!activeOverlays.hasActiveOverlays() && !isPausedStateOrOverlay()) {
            viewModel.resumeEmulator()
        }
    }

    private fun isPausedStateOrOverlay(): Boolean {
        return pauseMenuState.value != null || hasComposeOverlayOpen()
    }

    private val emulatorPrefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (isDestroyed || isClosingEmulator) return@OnSharedPreferenceChangeListener
        when (key) {
            "video_bezel_enabled",
            "video_bezel_style",
            "video_bezel_opacity",
            "video_bezel_custom_image_uri",
            "video_console_skin_enabled",
            "video_console_skin_type",
            "auto_skin_bezel_orientation",
            "video_oled_battery_saver" -> {
                setupConsoleSkin()
                updateRendererScreenAreas()
            }
            "input_hide_touch_on_gamepad",
            "input_disable_touch_controls",
            "input_keep_hotkeys_on_gamepad" -> {
                binding.viewLayoutControls.refreshTouchControlPreferences()
                presentation?.layoutView?.refreshTouchControlPreferences()
            }
            "pref_touch_dpad_mode",
            "pref_touch_dpad_stick_mode" -> {
                binding.viewLayoutControls.invalidateInputControlViews()
                binding.viewLayoutControls.invalidate()
            }
            "pref_touch_swap_dpad_and_stick" -> {
                viewModel.onSettingsChanged(resumeWhenFinished = false)
                binding.viewLayoutControls.invalidateInputControlViews()
            }
            "fps_counter_position",
            "resolution_hud_position" -> {
                setupFpsCounter()
                setupResolutionHud()
            }
            "p1_assigned_device_descriptor",
            "p2_assigned_device_descriptor" -> {
                setupInputHandling(viewModel.controllerConfiguration.value)
            }
        }
    }
    private val isFrameAdvanceHudVisible = mutableStateOf(false)
    private val frameAdvanceCounterState = androidx.compose.runtime.mutableIntStateOf(0)
    private var isSlowMotionActive = false
    private val slowMotionMultiplierState = androidx.compose.runtime.mutableFloatStateOf(0.5f)
    private var slowMotionMultiplier: Float
        get() = slowMotionMultiplierState.floatValue
        set(value) {
            slowMotionMultiplierState.floatValue = value
        }
    private val peripheralSensorBridge by lazy {
        RealWorldPeripheralSensorBridge(this) { delta, total ->
            handler.post { refreshRomSettingsMenuIfOpen() }
        }
    }
    private val requestActivityRecognitionPermissionLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            peripheralSensorBridge.startStepCounter()
            android.widget.Toast.makeText(this, R.string.pedometer_real_sensor_enabled, android.widget.Toast.LENGTH_SHORT).show()
        } else {
            android.widget.Toast.makeText(this, R.string.pedometer_permission_required, android.widget.Toast.LENGTH_LONG).show()
        }
    }
    private val saveStatesOverlayState = mutableStateOf<SaveStatesOverlayData?>(null)
    private val isLidClosedState = mutableStateOf(false)
    private val consoleSkinAreasState = mutableStateOf<ScreenPresentationAreas?>(null)
    private val consoleSkinSurfaceSizeState = mutableStateOf(0 to 0)
    private val consoleSkinEnabledState = mutableStateOf(false)
    private val consoleSkinThemeState = mutableStateOf(com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.AURORA_AUTO_THEME)
    private val bezelEnabledState = mutableStateOf(false)
    private val bezelStyleState = mutableStateOf(com.storm3ds.emulator.ui.emulator.bezel.ConsoleBezelStyle.AUTO_SYSTEM)
    private val bezelSystemState = mutableStateOf(com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.THREEDS)
    private val bezelOpacityState = mutableStateOf(100)
    private val bezelCustomImageState = mutableStateOf<String?>(null)
    private var isSoftInputLayoutInstantiated: Boolean = false
    private var hasResolvedScreenAreasAfterSoftInput: Boolean = false

    private fun hasInstantiatedScreenViews(): Boolean {
        return binding.viewLayoutControls.getLayoutComponentView(LayoutComponent.TOP_SCREEN) != null ||
            binding.viewLayoutControls.getLayoutComponentView(LayoutComponent.BOTTOM_SCREEN) != null ||
            binding.viewLayoutControls.getLayoutComponentView(LayoutComponent.HYBRID_SCREEN) != null
    }

    private sealed interface ConsoleOverlayNode {
        val title: String
        data class Submenu(override val title: String, val entries: List<Pair<String, () -> Unit>>) : ConsoleOverlayNode
        data class Choice(
            override val title: String,
            val labels: List<String>,
            val selectedIndex: Int,
            val onSelect: (Int) -> Unit,
        ) : ConsoleOverlayNode
    }
    private val consoleOverlayStack = androidx.compose.runtime.mutableStateListOf<ConsoleOverlayNode>()
    private var overlayFocusManager: androidx.compose.ui.focus.FocusManager? = null
    private var lastOverlayHatX = 0f
    private var lastOverlayHatY = 0f
    private var lastPauseMenu: com.storm3ds.emulator.ui.emulator.model.PauseMenu? = null
    private var rewindOpenedFromPauseMenu = false

    private fun pushConsoleOverlay(node: ConsoleOverlayNode) {
        activeOverlays.addActiveOverlay(EmulatorOverlay.PAUSE_MENU)
        consoleOverlayStack.add(node)
        requestOverlayHostFocus()
    }

    private fun popConsoleOverlay() {
        if (consoleOverlayStack.isNotEmpty()) {
            consoleOverlayStack.removeAt(consoleOverlayStack.lastIndex)
        }
        if (consoleOverlayStack.isEmpty() && pauseMenuState.value == null) {
            activeOverlays.removeActiveOverlay(EmulatorOverlay.PAUSE_MENU)
            reopenPauseMenu()
        }
    }

    private fun reopenPauseMenu() {
        val menu = lastPauseMenu
        if (menu != null) {
            showPauseMenu(menu)
        } else {
            viewModel.resumeEmulator()
        }
    }

    private fun dismissRaHardcoreLoadConfirmDialog() {
        val reopenMenu = raHardcoreConfirmOpenedFromPauseMenu
        raHardcoreConfirmOpenedFromPauseMenu = false
        raHardcoreLoadConfirmTarget.value = null
        raHardcorePeriodicLoadConfirm.value = false
        if (!hasComposeOverlayOpen()) {
            if (reopenMenu) {
                reopenPauseMenu()
            } else {
                viewModel.resumeEmulator()
            }
        }
    }

    private val activeOverlays = EmulatorOverlayTracker(
        onOverlaysCleared = {
            disableScreenTimeOut()
            presentation?.setPauseOverlayVisibility(false)
            if (::choreographerFrameRenderer.isInitialized &&
                !isClosingEmulator &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                (!::frameRenderCoordinator.isInitialized ||
                    frameRenderCoordinator !is com.storm3ds.emulator.ui.emulator.render.Storm3dsSurfaceRenderCoordinator)
            ) {
                choreographerFrameRenderer.startRendering()
            }
        },
        onOverlaysPresent = {
            enableScreenTimeOut()
            presentation?.setPauseOverlayVisibility(true)
            if (::nativeInputListener.isInitialized) {
                (nativeInputListener as? InputProcessor)?.resetHeldInputs()
            }
        }
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.storm3ds.emulator.ui.theme.AppThemeManager.init(this)
        runCatching {
            val sp = defaultPrefs
            if (!sp.getBoolean(com.storm3ds.emulator.impl.layout.DefaultLayoutProvider.LANDSCAPE_VERTICAL_DEFAULT_MIGRATION_KEY, false)) {
                sp.edit()
                    .putBoolean(com.storm3ds.emulator.impl.layout.DefaultLayoutProvider.LANDSCAPE_VERTICAL_DEFAULT_MIGRATION_KEY, true)
                    .putInt("pref_layout_version", 2)
                    .putBoolean("3ds_custom_touch_active_landscape", false)
                    .putString("input_layout_id", com.storm3ds.emulator.domain.model.layout.LayoutConfiguration.DEFAULT_ID.toString())
                    .apply()
            }
            if (!sp.getBoolean("pref_3ds_dpad_cross_default_v1", false)) {
                sp.edit()
                    .putBoolean("pref_3ds_dpad_cross_default_v1", true)
                    .putString("pref_touch_dpad_mode", "0")
                    .putBoolean("pref_touch_dpad_stick_mode", false)
                    .apply()
            }
        }
        runCatching { com.storm3ds.emulator.StormUserStorage.resolveSubdir(this, "bios") }
        handler = Handler(mainLooper)
        externalDisplayMode = settingsRepository.getExternalDisplayMode()
        lifecycleOwnerProvider.setCurrentLifecycleOwner(this)
        com.storm3ds.emulator.nativebridge.NativeBridgeHost.openImagePickerCallback = {
            cameraImagePickerLauncher.launch(arrayOf("image/*"))
        }
        if (isDebuggableBuild()) {
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    debugCaptureReceiver,
                    IntentFilter(ACTION_DEBUG_CAPTURE),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                isDebugCaptureReceiverRegistered = true
            }
        }
        binding = ActivityEmulatorBinding.inflate(layoutInflater)
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(binding.root)
        setupFullscreen()
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, windowInsets ->
            val safeInsets = windowInsets.getInsets(
                WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.navigationBars() or
                    WindowInsetsCompat.Type.mandatorySystemGestures()
            )
            val cutoutInsets = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
            val statusBarInsets = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars())
            val isPortraitNow = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            val topAnchorInset = if (isPortraitNow) maxOf(cutoutInsets.top, statusBarInsets.top) else cutoutInsets.top
            binding.listRewind.setPadding(safeInsets.left, 0, safeInsets.right, safeInsets.bottom)

            // Anchor Portrait top+bottom 3DS screens cleanly below statusBars() / displayCutout().
            val uiInsets = if (viewModel.shouldIgnoreDisplayCutoutInLayouts()) {
                Insets.Zero
            } else {
                Insets(cutoutInsets.left, topAnchorInset, cutoutInsets.right, cutoutInsets.bottom)
            }
            viewModel.setUiInsets(uiInsets)

            WindowInsetsCompat.CONSUMED
        }

        onBackPressedDispatcher.addCallback(backPressedCallback)

        emulatorLaunchValidatorDelegate = EmulatorLaunchValidatorDelegate(this, object : EmulatorLaunchValidatorDelegate.Callback {
            override fun onRomValidated(rom: Rom) {
                viewModel.onRomLaunchValidated(rom)
            }

            override fun onFirmwareValidated(consoleType: ConsoleType) {
                viewModel.onFirmwareLaunchValidated(consoleType)
            }

            override fun onValidationAborted() {
                finish()
            }
        })
        emulatorRumbleManager = EmulatorRumbleManager(this, lifecycleScope, connectedControllerManager)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                var elapsedMs = 0L
                var lastIntervalMinutes = viewModel.getPeriodicAutoSaveIntervalMinutes()
                while (isActive) {
                    val intervalMinutes = viewModel.getPeriodicAutoSaveIntervalMinutes()
                    if (intervalMinutes != lastIntervalMinutes) {
                        lastIntervalMinutes = intervalMinutes
                        elapsedMs = 0L
                    }
                    if (intervalMinutes > 0) {
                        val targetMs = intervalMinutes * 60_000L
                        val stepMs = 5_000L
                        delay(stepMs)
                        elapsedMs += stepMs
                        if (elapsedMs >= targetMs) {
                            elapsedMs = 0L
                            if (
                                pauseMenuState.value == null &&
                                !activeOverlays.hasActiveOverlays() &&
                                viewModel.emulatorState.value is EmulatorState.RunningRom
                            ) {
                                viewModel.doPeriodicAutoSave()
                            }
                        }
                    } else {
                        elapsedMs = 0L
                        delay(60_000L)
                    }
                }
            }
        }
        isExtendedPauseMenuState.value = settingsRepository.isExtendedPauseMenuEnabled()
        slowMotionMultiplier = settingsRepository.getSlowMotionSpeed()
        currentPresentationBackend = viewModel.getConfiguredVideoRenderer().toPresentationBackend()
        frameRenderCoordinator = createFrameRenderCoordinator(currentPresentationBackend)
        choreographerFrameRenderer = ChoreographerFrameRendererFactory.createFrameRenderer(frameRenderCoordinator)
        melonTouchHandler = MelonTouchHandler(
            onLidStateChanged = { isClosed ->
                isLidClosedState.value = isClosed
                if (isClosed) {
                    activeOverlays.addActiveOverlay(EmulatorOverlay.LID_CLOSED_OVERLAY)
                    requestOverlayHostFocus()
                } else {
                    activeOverlays.removeActiveOverlay(EmulatorOverlay.LID_CLOSED_OVERLAY)
                }
            },
            onStartPressed = {
                if (
                    viewModel.isEmulatorPaused() &&
                    !activeOverlays.hasActiveOverlays() &&
                    pauseMenuState.value == null &&
                    viewModel.canResumeEmulatorFromLifecycle()
                ) {
                    isFrameAdvanceHudVisible.value = false
                    frameAdvanceCounterState.intValue = 0
                    viewModel.resumeEmulator()
                }
            }
        )
        mainScreenRenderer = DSRenderer(this)
        binding.surfaceMain.apply {
            setRenderer(mainScreenRenderer)
        }

        val hudTypeface = com.storm3ds.emulator.ui.theme.spaceGroteskExtraBoldTypeface(this)
        binding.textFps.typeface = hudTypeface
        binding.textResolution.typeface = hudTypeface
        binding.textFps.visibility = View.INVISIBLE
        binding.viewLayoutControls.setLayoutComponentViewBuilderFactory(RuntimeLayoutComponentViewBuilderFactory())
        binding.layoutRewind.setOnClickListener {
            closeRewindWindow()
        }
        binding.listRewind.apply {
            val listLayoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, true)
            layoutManager = listLayoutManager
            addItemDecoration(EdgeSpacingDecorator())
            adapter = rewindSaveStateAdapter
        }
        binding.viewLayoutControls.apply {
            setFrontendInputHandler(frontendInputHandler)
            setSystemInputHandler(melonTouchHandler)
            onQuickSlotCarouselRequested = { openQuickSlotCarousel() }
            onRewindSpeedWheelRequested = { openRewindRadialWheel() }
            onFastForwardSpeedWheelRequested = { openFastForwardRadialWheel() }
            onWalkthroughRequested = { walkthroughToggleTokenState.intValue += 1 }
        }
        binding.layoutComposeGamepadOverlay.setViewCompositionStrategy(
            androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.layoutComposeGamepadOverlay.setContent {
            val overlayState by binding.viewLayoutControls.composeOverlayState.collectAsState()
            if (binding.viewLayoutControls.composeOverlayEnabled && overlayState.components.isNotEmpty()) {
                com.storm3ds.emulator.ui.emulator.ui.StormComposeGamepadOverlay(
                    state = overlayState,
                    systemInputHandler = binding.viewLayoutControls.getSystemInputListener(),
                    frontendInputHandler = binding.viewLayoutControls.getFrontendInputListener(),
                    touchVibrator = binding.viewLayoutControls.touchVibrator,
                    prefs = defaultPrefs,
                    onQuickSlotCarouselRequested = { openQuickSlotCarousel() },
                    onRewindSpeedWheelRequested = { openRewindRadialWheel() },
                    onFastForwardSpeedWheelRequested = { openFastForwardRadialWheel() },
                    onSetFastForwardActive = { active -> frontendInputHandler.setFastForwardLatched(active) },
                    onSetRewindActive = { active ->
                        if (active) startHoldRewindLoop() else stopHoldRewindLoop()
                    },
                    onWalkthroughRequested = { walkthroughToggleTokenState.intValue += 1 },
                )
            }
        }
        translatorManager.attachOverlay(binding.viewTranslationOverlay)
        translatorManager.requestMediaProjectionPermission = { captureIntent ->
            screenCaptureLauncher.launch(captureIntent)
        }
        isTranslatorManagerInitialized = true

        val layoutChangeListener = View.OnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val oldWith = oldRight - oldLeft
            val oldHeight = oldBottom - oldTop

            val newWidth = right - left
            val newHeight = bottom - top

            if (newWidth != oldWith || newHeight != oldHeight) {
                lastKnownGoodTopRect = null
                lastKnownGoodBottomRect = null
                viewModel.setUiSize(newWidth, newHeight)
                handler.post {
                    updateRendererScreenAreas()
                    presentation?.updateRendererScreenAreas()
                    scheduleStartupPresentationRefreshes()
                }
            }
        }
        binding.viewLayoutControls.addOnLayoutChangeListener(layoutChangeListener)
        binding.surfaceMain.addOnLayoutChangeListener(layoutChangeListener)

        updateOrientation(resources.configuration)
        disableScreenTimeOut()

        binding.layoutConsoleSkin.isClickable = false
        binding.layoutConsoleSkin.isFocusable = false
        binding.layoutConsoleSkin.setViewCompositionStrategy(
            androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.layoutConsoleSkin.setContent {
            val areas = consoleSkinAreasState.value
            val (surfW, surfH) = consoleSkinSurfaceSizeState.value
            if (consoleSkinEnabledState.value) {
                val skinPlat = when (bezelSystemState.value) {
                    com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.NEW_THREEDS -> "new3ds"
                    com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.VIRTUAL_BOY -> "virtual_boy"
                    com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.THREEDS -> "3ds"
                }
                com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinFullFrame(
                    skinTheme = consoleSkinThemeState.value,
                    topScreenRect = areas?.topScreenRect,
                    bottomScreenRect = areas?.bottomScreenRect,
                    hybridTopScreenRect = areas?.hybridTopScreenRect,
                    hybridBottomScreenRect = areas?.hybridBottomScreenRect,
                    surfaceWidth = surfW,
                    surfaceHeight = surfH,
                    modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                    activePlatform = skinPlat,
                )
            } else if (bezelEnabledState.value) {
                com.storm3ds.emulator.ui.emulator.bezel.ConsoleBezelFullFrame(
                    bezelStyle = bezelStyleState.value,
                    activeSystem = bezelSystemState.value,
                    topScreenRect = areas?.topScreenRect,
                    bottomScreenRect = areas?.bottomScreenRect,
                    hybridTopScreenRect = areas?.hybridTopScreenRect,
                    hybridBottomScreenRect = areas?.hybridBottomScreenRect,
                    surfaceWidth = surfW,
                    surfaceHeight = surfH,
                    opacityPercent = bezelOpacityState.value,
                    customImageUri = bezelCustomImageState.value,
                    modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                )
            }
        }
        setupConsoleSkin()

        binding.layoutAchievement.setViewCompositionStrategy(
            androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.layoutAchievement.setContent {
            MelonTheme {
                val achievementsViewModel = viewModels<EmulatorRetroAchievementsViewModel>().value

                LaunchedEffect(Unit) {
                    viewModel.achievementsEvent.filterIsInstance<RAEventUi.Reset>().collect {
                        achievementsViewModel.onSessionReset()
                    }
                }

                AchievementUpdatesUi(viewModel)



                if (showPendingSubmissionsDialog.value) {
                    PendingSubmissionsDialog(
                        pendingSubmissionsSummaryFlow = viewModel.pendingSubmissionsSummary,
                        onExit = {
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.PENDING_SUBMISSION_CONFIRM_EXIT)
                            showPendingSubmissionsDialog.value = false
                            viewModel.exitEmulator(force = true)
                        },
                        onCancel = {
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.PENDING_SUBMISSION_CONFIRM_EXIT)
                            viewModel.resumeEmulator()
                            showPendingSubmissionsDialog.value = false
                        },
                    )
                }

            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.raNotificationPosition.collect { position ->
                    val isBottom = position == "bottom"
                    val root = binding.layoutRoot
                    listOf(R.id.rewind_hidden, R.id.rewind_visible).forEach { setId ->
                        root.getConstraintSet(setId)?.let { cs ->
                            if (isBottom) {
                                cs.clear(R.id.layout_achievement, androidx.constraintlayout.widget.ConstraintSet.TOP)
                                cs.connect(
                                    R.id.layout_achievement,
                                    androidx.constraintlayout.widget.ConstraintSet.BOTTOM,
                                    androidx.constraintlayout.widget.ConstraintSet.PARENT_ID,
                                    androidx.constraintlayout.widget.ConstraintSet.BOTTOM,
                                )
                            } else {
                                cs.clear(R.id.layout_achievement, androidx.constraintlayout.widget.ConstraintSet.BOTTOM)
                                cs.connect(
                                    R.id.layout_achievement,
                                    androidx.constraintlayout.widget.ConstraintSet.TOP,
                                    androidx.constraintlayout.widget.ConstraintSet.PARENT_ID,
                                    androidx.constraintlayout.widget.ConstraintSet.TOP,
                                )
                            }
                        }
                    }
                    (binding.layoutAchievement.layoutParams as? androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)?.let { lp ->
                        if (isBottom) {
                            lp.topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.UNSET
                            lp.bottomToBottom = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                        } else {
                            lp.bottomToBottom = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.UNSET
                            lp.topToTop = androidx.constraintlayout.widget.ConstraintLayout.LayoutParams.PARENT_ID
                        }
                        binding.layoutAchievement.layoutParams = lp
                    }
                    binding.layoutAchievement.requestLayout()
                }
            }
        }

        binding.layoutPauseMenu.setViewCompositionStrategy(
            androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )

        // Wave 2: Floating In-Game SGW Walkthrough Overlay (transparent touch passthrough)
        binding.stormWalkthroughOverlay.setViewCompositionStrategy(androidx.compose.ui.platform.ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        binding.stormWalkthroughOverlay.setContent {
            MelonTheme {
                val emuState by viewModel.emulatorState.collectAsState()
                val currentRom = (emuState as? EmulatorState.RunningRom)?.rom
                val title = currentRom?.let { it.config.customName ?: it.name } ?: ""
                StormWalkthroughHudHost(
                    gameTitle = title,
                    platformName = if (currentRom?.isVirtualBoy == true) "Nintendo Virtual Boy" else "Nintendo 3DS",
                    sgwPlatformId = if (currentRom?.isVirtualBoy == true) 86 else 180,
                    isRaHardcore = viewModel.isRetroAchievementsHardcoreActive(),
                    externalToggleToken = walkthroughToggleTokenState.intValue,
                )
            }
        }

        binding.layoutPauseMenu.setContent {
            MelonTheme {
                val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                androidx.compose.runtime.SideEffect {
                    overlayFocusManager = focusManager
                }

                val achievementsViewModel = viewModels<EmulatorRetroAchievementsViewModel>().value
                val saveStatesData = saveStatesOverlayState.value
                val topConsoleNode = consoleOverlayStack.lastOrNull()
                val pauseMenu = pauseMenuState.value
                val rewindWindow = rewindOverlayState.value

                val isAnyComposeModalOpen = rewindWindow != null ||
                    showDualScreenPresets.value ||
                    showScreenLayoutDialog.value ||
                    showInteractiveScreenEditor.value ||
                    showNetplayDialog.value ||
                    topConsoleNode != null ||
                    showQuickSlotCarousel.value ||
                    saveStatesData != null ||
                    showAchievementList.value ||
                    cheatsOverlayRomInfo.value != null ||
                    pauseMenu != null ||
                    showSlowMotionSpeedDialog.value ||
                    showRewindRadialWheel.value ||
                    showFastForwardRadialWheel.value ||
                    raHardcoreLoadConfirmTarget.value != null ||
                    raHardcorePeriodicLoadConfirm.value ||
                    showBootAnimation.value ||
                    isLidClosedState.value
                LaunchedEffect(isAnyComposeModalOpen) {
                    translatorManager.setTemporarilySuppressedByModal(isAnyComposeModalOpen)
                }

                Box(Modifier.fillMaxSize()) {
                when {
                    rewindWindow != null -> {
                        com.storm3ds.emulator.ui.emulator.ui.RewindOverlay(
                            window = rewindWindow,
                            onStateSelected = { state -> onRewindStateSelected(state) },
                            onDismiss = { closeRewindWindow() },
                            onResumeGame = { resumeGameDirectly() },
                        )
                    }
                    showDualScreenPresets.value -> {
                        val preset by viewModel.dualScreenPreset.collectAsState()
                        val keepAspectRatio by viewModel.externalDisplayKeepAspectRatioEnabled.collectAsState()
                        val integerScaleEnabled by viewModel.dualScreenIntegerScaleEnabled.collectAsState()
                        val internalFillHeight by viewModel.dualScreenInternalFillHeightEnabled.collectAsState()
                        val internalFillWidth by viewModel.dualScreenInternalFillWidthEnabled.collectAsState()
                        val externalFillHeight by viewModel.dualScreenExternalFillHeightEnabled.collectAsState()
                        val externalFillWidth by viewModel.dualScreenExternalFillWidthEnabled.collectAsState()
                        val internalAlignmentOverride by viewModel.dualScreenInternalVerticalAlignmentOverride.collectAsState()
                        val externalAlignmentOverride by viewModel.dualScreenExternalVerticalAlignmentOverride.collectAsState()
                        com.storm3ds.emulator.ui.emulator.ui.ConsolePresetsOverlay(
                            dualScreenPreset = preset,
                            onDualScreenPresetSelected = { selectedPreset ->
                                viewModel.setDualScreenPreset(selectedPreset)
                                handler.post {
                                    applyDualScreenPresetSwapState(selectedPreset)
                                    updateRendererScreenAreas()
                                    presentation?.updateRendererScreenAreas()
                                }
                            },
                            keepAspectRatio = keepAspectRatio,
                            onKeepAspectRatioChanged = { enabled -> viewModel.setExternalDisplayKeepAspectRatioEnabled(enabled) },
                            integerScaleEnabled = integerScaleEnabled,
                            onIntegerScaleChanged = { enabled -> viewModel.setDualScreenIntegerScaleEnabled(enabled) },
                            internalFillHeight = internalFillHeight,
                            onInternalFillHeightChanged = { enabled -> viewModel.setDualScreenInternalFillHeightEnabled(enabled) },
                            internalFillWidth = internalFillWidth,
                            onInternalFillWidthChanged = { enabled -> viewModel.setDualScreenInternalFillWidthEnabled(enabled) },
                            externalFillHeight = externalFillHeight,
                            onExternalFillHeightChanged = { enabled -> viewModel.setDualScreenExternalFillHeightEnabled(enabled) },
                            externalFillWidth = externalFillWidth,
                            onExternalFillWidthChanged = { enabled -> viewModel.setDualScreenExternalFillWidthEnabled(enabled) },
                            internalAlignment = internalAlignmentOverride,
                            onInternalAlignmentChanged = { alignment -> viewModel.setDualScreenInternalVerticalAlignmentOverride(alignment) },
                            externalAlignment = externalAlignmentOverride,
                            onExternalAlignmentChanged = { alignment -> viewModel.setDualScreenExternalVerticalAlignmentOverride(alignment) },
                            onBack = {
                                activeOverlays.removeActiveOverlay(EmulatorOverlay.PRESETS_DIALOG)
                                showDualScreenPresets.value = false
                                reopenPauseMenu()
                            },
                            onResumeGame = { resumeGameDirectly() },
                        )
                    }
                    showInteractiveScreenEditor.value -> {
                        val (surfW, surfH) = resolveActiveMainSurfaceSize()
                        var editorViewLocked by remember { mutableStateOf(isScreenViewLocked()) }
                        com.storm3ds.emulator.ui.emulator.ui.InteractiveScreenEditorOverlay(
                            initialTopRect = customTouchEditorInitialTopRect,
                            initialBottomRect = customTouchEditorInitialBottomRect,
                            surfaceWidth = surfW,
                            surfaceHeight = surfH,
                            isScreenViewLocked = editorViewLocked,
                            onToggleScreenViewLocked = {
                                toggleScreenViewLock()
                                editorViewLocked = isScreenViewLocked()
                            },
                            onRectsChanged = { topR, botR ->
                                customTouchLiveTopRect = topR
                                customTouchLiveBottomRect = botR
                                updateRendererScreenAreas()
                            },
                            onResetRequested = {
                                val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                                val (curW, curH) = resolveActiveMainSurfaceSize()
                                computeDefaultEditorScreenRects(curW, curH, isLand)
                            },
                            onCancel = {
                                cancelInteractiveScreenEditor()
                            },
                            onDone = { topR, botR ->
                                finishInteractiveScreenEditor(topR, botR)
                            },
                        )
                    }
                    showScreenLayoutDialog.value -> {
                        com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutOverlay(
                            currentLayoutMode = currentScreenLayoutMode,
                            onLayoutModeSelected = { mode ->
                                applyScreenLayoutMode(mode)
                            },
                            onDismiss = {
                                activeOverlays.removeActiveOverlay(EmulatorOverlay.SCREEN_LAYOUT_DIALOG)
                                showScreenLayoutDialog.value = false
                                if (!showInteractiveScreenEditor.value) {
                                    reopenPauseMenu()
                                }
                            },
                            onResumeGame = { resumeGameDirectly() },
                        )
                    }
                    showNetplayDialog.value -> {
                        val emulatorState by viewModel.emulatorState.collectAsState()
                        val currentRom = (emulatorState as? EmulatorState.RunningRom)?.rom
                        if (currentRom != null) {
                            com.storm3ds.emulator.ui.romdetails.ui.NetplayLobbyDialog(
                                rom = currentRom,
                                onDismiss = {
                                    activeOverlays.removeActiveOverlay(EmulatorOverlay.NETPLAY_DIALOG)
                                    showNetplayDialog.value = false
                                    reopenPauseMenu()
                                },
                                onJoinRoom = {
                                    activeOverlays.removeActiveOverlay(EmulatorOverlay.NETPLAY_DIALOG)
                                    showNetplayDialog.value = false
                                    resumeGameDirectly()
                                },
                            )
                        } else {
                            LaunchedEffect(Unit) {
                                activeOverlays.removeActiveOverlay(EmulatorOverlay.NETPLAY_DIALOG)
                                showNetplayDialog.value = false
                                reopenPauseMenu()
                            }
                        }
                    }
                    topConsoleNode != null -> {
                        when (val node = topConsoleNode!!) {
                            is ConsoleOverlayNode.Submenu -> com.storm3ds.emulator.ui.emulator.ui.ConsoleSubmenuOverlay(
                                title = node.title,
                                entries = node.entries.map { it.first },
                                onEntrySelected = { index -> node.entries[index].second.invoke() },
                                onDismiss = { popConsoleOverlay() },
                                onResumeGame = { resumeGameDirectly() },
                            )
                            is ConsoleOverlayNode.Choice -> com.storm3ds.emulator.ui.emulator.ui.ConsoleChoiceOverlay(
                                title = node.title,
                                options = node.labels,
                                selectedIndex = node.selectedIndex,
                                onOptionSelected = { index ->
                                    node.onSelect(index)
                                    popConsoleOverlay()
                                },
                                onBack = { popConsoleOverlay() },
                                onResumeGame = { resumeGameDirectly() },
                            )
                        }
                    }
                    showQuickSlotCarousel.value -> {
                        val emulatorState by viewModel.emulatorState.collectAsState()
                        val currentRom = (emulatorState as? EmulatorState.RunningRom)?.rom
                        var slots by remember(currentRom) { mutableStateOf<List<SaveStateSlot>>(emptyList()) }
                        LaunchedEffect(currentRom) {
                            slots = currentRom?.let { viewModel.getRomSaveStateSlots(it) } ?: emptyList()
                        }
                        com.storm3ds.emulator.ui.emulator.ui.QuickSlotCarouselOverlay(
                            slots = slots,
                            activeQuickSlot = viewModel.getActiveQuickSlot(),
                            onSelectActiveSlot = { slotNum ->
                                viewModel.setActiveQuickSlot(slotNum)
                            },
                            onSaveToSlot = { slot ->
                                lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                                    viewModel.saveStateToSlot(slot, resumeAfter = false).join()
                                    val updatedSlots = currentRom?.let { viewModel.getRomSaveStateSlots(it) } ?: emptyList()
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                        slots = updatedSlots
                                    }
                                }
                            },
                            onLoadFromSlot = { slot ->
                                dismissQuickSlotCarousel()
                                requestLoadStateWithHardcoreCheck(slot)
                            },
                            onDismiss = {
                                dismissQuickSlotCarousel()
                                reopenPauseMenu()
                            },
                        )
                    }
                    saveStatesData != null -> {
                        val emulatorState by viewModel.emulatorState.collectAsState()
                        val currentRom = (emulatorState as? EmulatorState.RunningRom)?.rom
                        com.storm3ds.emulator.ui.emulator.ui.SaveStatesOverlay(
                            slots = saveStatesData.slots,
                            isSaving = saveStatesData.isSaving,
                            gameTitle = currentRom?.let { it.config.customName ?: it.name },
                            rom = currentRom,
                            saveStatesRepository = saveStatesRepository,
                            undoSlotNumber = viewModel.getUndoOverwriteSlot(),
                            onUndoOverwrite = {
                                val undoSlot = viewModel.getUndoOverwriteSlot() ?: 0
                                viewModel.restoreOverwrittenSaveStateSlot { newSlots ->
                                    saveStatesOverlayState.value = saveStatesData.copy(slots = newSlots)
                                    android.widget.Toast.makeText(
                                        this@EmulatorActivity,
                                        getString(R.string.undo_overwrite_success, undoSlot),
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            },
                            onSlotPicked = { slot ->
                                dismissSaveStatesOverlay()
                                dismissPauseMenu()
                                saveStatesData.onSlotPicked(slot)
                            },
                            onSlotDeleted = { slot ->
                                viewModel.deleteSaveStateSlot(slot) { newSlots ->
                                    saveStatesOverlayState.value = saveStatesData.copy(slots = newSlots)
                                }
                            },
                            onSlotRenamed = { slot, newName ->
                                viewModel.renameSaveStateSlot(slot, newName) { newSlots ->
                                    saveStatesOverlayState.value = saveStatesData.copy(slots = newSlots)
                                }
                            },
                            onSlotDuplicated = { sourceSlot, targetSlotNum ->
                                viewModel.duplicateSaveStateSlot(sourceSlot, targetSlotNum) { newSlots ->
                                    saveStatesOverlayState.value = saveStatesData.copy(slots = newSlots)
                                }
                            },
                            onDismiss = {
                                dismissSaveStatesOverlay()
                                reopenPauseMenu()
                            },
                            onResumeGame = { resumeGameDirectly() },
                        )
                    }
                    showAchievementList.value -> {
                        AchievementListDialog(
                            viewModel = achievementsViewModel,
                            onDismiss = {
                                activeOverlays.removeActiveOverlay(EmulatorOverlay.ACHIEVEMENTS_DIALOG)
                                showAchievementList.value = false
                                presentation?.setInfoOverlayContent(null)
                                reopenPauseMenu()
                            },
                            onAchievementFocused = { model ->
                                presentation?.setInfoOverlayContent {
                                    com.storm3ds.emulator.ui.common.ExternalAchievementInfo(model)
                                }
                            },
                            onResumeGame = { resumeGameDirectly() },
                        )
                    }
                    cheatsOverlayRomInfo.value != null -> {
                        val romInfo = cheatsOverlayRomInfo.value!!
                        com.storm3ds.emulator.ui.emulator.ui.CheatsOverlay(
                            romInfo = romInfo,
                            cheatsRepository = cheatsRepository,
                            onCheatsUpdated = {
                                viewModel.onCheatsChanged()
                            },
                            onDismiss = {
                                cheatsOverlayRomInfo.value = null
                                reopenPauseMenu()
                            },
                            onResumeGame = { resumeGameDirectly() },
                            isHardcoreActive = viewModel.isRetroAchievementsHardcoreActive(),
                            onSwitchToSoftcore = {
                                viewModel.switchToSoftcore()
                                settingsRepository.setCheatsEnabled(true)
                                viewModel.onCheatsChanged()
                            },
                            settingsRepository = settingsRepository,
                        )
                    }
                    pauseMenu != null -> {
                        val emulatorState by viewModel.emulatorState.collectAsState()
                        val currentRom = (emulatorState as? EmulatorState.RunningRom)?.rom
                        val sp = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this@EmulatorActivity)
                        var isMutedState by remember { mutableStateOf(!sp.getBoolean("sound_enabled", true)) }
                        var current3dMode by remember(pauseMenu) { androidx.compose.runtime.mutableIntStateOf(settingsRepository.getVulkan3dDepthMode()) }
                        var current3dStrength by remember(pauseMenu) { androidx.compose.runtime.mutableIntStateOf(settingsRepository.getVulkan3dDepthStrength()) }
                        val initialVbPalette = remember(pauseMenu, currentRom) {
                            (currentRom?.config?.vbColorPalette
                                ?: (sp.getString("vb_color_palette", "0") ?: "0").toIntOrNull()
                                ?: 0).coerceIn(0, 6)
                        }
                        var vbPaletteState by remember(pauseMenu, initialVbPalette) { androidx.compose.runtime.mutableIntStateOf(initialVbPalette) }
                        val is2dsDisabled3d = remember(pauseMenu, currentRom) {
                            com.storm3ds.emulator.MelonEmulator.isActive2dsProfile(this@EmulatorActivity, currentRom?.config)
                        }
                        com.storm3ds.emulator.ui.emulator.ui.PauseMenuOverlay(
                            pauseMenu = pauseMenu,
                            rom = currentRom,
                            achievementsSummary = null,
                            sessionDurationMs = android.os.SystemClock.elapsedRealtime() - sessionStartElapsedRealtime,
                            activeQuickSlot = viewModel.getActiveQuickSlot(),
                            isExtendedPauseMenuEnabled = isExtendedPauseMenuState.value,
                            onToggleExtendedPauseMenu = { enabled ->
                                isExtendedPauseMenuState.value = enabled
                                settingsRepository.setExtendedPauseMenuEnabled(enabled)
                            },
                            slowMotionSpeed = if (isSlowMotionActive) slowMotionMultiplier else 1.0f,
                            isAudioMuted = isMutedState,
                            quick3dMode = current3dMode,
                            quick3dStrength = current3dStrength,
                            onQuick3dChanged = { modeInt, strengthInt ->
                                current3dMode = modeInt
                                current3dStrength = strengthInt
                                settingsRepository.setVulkan3dDepthMode(modeInt)
                                settingsRepository.setVulkan3dDepthStrength(strengthInt)
                                com.storm3ds.emulator.MelonEmulator.setVulkanDepth3DMode(modeInt)
                                com.storm3ds.emulator.MelonEmulator.setVulkanDepth3DStrength(strengthInt)
                                val parallax = (modeInt == com.storm3ds.emulator.nativebridge.NativeLibrary.StereoMode.GYRO_PARALLAX.nativeValue)
                                motionSensorManager.threeDParallaxEnabled = parallax
                                if (parallax) {
                                    motionSensorManager.calibrateCenter()
                                    motionSensorManager.startListening()
                                }
                            },
                            is2dsDisabled3d = is2dsDisabled3d,
                            vbColorPalette = vbPaletteState,
                            onVbColorPaletteChanged = { paletteIdx ->
                                vbPaletteState = paletteIdx.coerceIn(0, 6)
                                sp.edit().putString("vb_color_palette", vbPaletteState.toString()).apply()
                                com.storm3ds.emulator.MelonEmulator.setVbColorPalette(vbPaletteState)
                            },
                            onQuickSlotCarouselClick = {
                                dismissPauseMenu()
                                openQuickSlotCarousel()
                            },
                            onOptionSelected = { option ->
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.QUICK_SAVE) {
                                    dismissPauseMenu()
                                    viewModel.doQuickSave(viewModel.getActiveQuickSlot())
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.QUICK_LOAD) {
                                    dismissPauseMenu()
                                    raHardcoreConfirmOpenedFromPauseMenu = true
                                    requestLoadStateWithHardcoreCheck(targetSlotNumber = viewModel.getActiveQuickSlot())
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.QUICK_SLOT_CAROUSEL) {
                                    dismissPauseMenu()
                                    openQuickSlotCarousel()
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.CYCLE_LAYOUT) {
                                    dismissPauseMenu()
                                    cycleNextLayout()
                                    viewModel.resumeEmulator()
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.TOGGLE_MUTE) {
                                    val newMuted = !isMutedState
                                    isMutedState = newMuted
                                    sp.edit().putBoolean("sound_enabled", !newMuted).apply()
                                    runCatching { com.storm3ds.emulator.nativebridge.NativeLibrary.setAudioMuted(newMuted) }
                                    val msgRes = if (newMuted) R.string.pause_audio_muted_toast else R.string.pause_audio_unmuted_toast
                                    android.widget.Toast.makeText(this@EmulatorActivity, msgRes, android.widget.Toast.LENGTH_SHORT).show()
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.CALIBRATE_GYRO) {
                                    motionSensorManager.calibrateCenter()
                                    android.widget.Toast.makeText(this@EmulatorActivity, R.string.input_gyro_recenter_quick_action, android.widget.Toast.LENGTH_SHORT).show()
                                    isFrameAdvanceHudVisible.value = false
                                    frameAdvanceCounterState.intValue = 0
                                    dismissPauseMenu()
                                    viewModel.resumeEmulator()
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.LOAD_PERIODIC_AUTOSAVE) {
                                    dismissPauseMenu()
                                    raHardcoreConfirmOpenedFromPauseMenu = true
                                    requestLoadPeriodicAutoSaveWithHardcoreCheck()
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.TAKE_SCREENSHOT) {
                                    dismissPauseMenu()
                                    takeCleanScreenshot(resumeAfterCapture = true)
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.SLOW_MOTION) {
                                    if (viewModel.isRetroAchievementsHardcoreActive()) {
                                        android.widget.Toast.makeText(this@EmulatorActivity, R.string.slow_motion_unavailable_hardcore, android.widget.Toast.LENGTH_SHORT).show()
                                        return@PauseMenuOverlay
                                    }
                                    dismissPauseMenu()
                                    activeOverlays.addActiveOverlay(EmulatorOverlay.SLOW_MOTION_DIALOG)
                                    showSlowMotionSpeedDialog.value = true
                                    requestOverlayHostFocus()
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.LOAD_AMIIBO) {
                                    dismissPauseMenu()
                                    amiiboPickerLauncher.launch(arrayOf("*/*"))
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.REMOVE_AMIIBO) {
                                    dismissPauseMenu()
                                    runCatching { com.storm3ds.emulator.nativebridge.NativeLibrary.removeAmiibo() }
                                    android.widget.Toast.makeText(this@EmulatorActivity, getString(R.string.amiibo_removed_toast), android.widget.Toast.LENGTH_SHORT).show()
                                    viewModel.resumeEmulator()
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.NETPLAY) {
                                    dismissPauseMenu()
                                    if (viewModel.isRetroAchievementsHardcoreActive()) {
                                        android.widget.Toast.makeText(
                                            this@EmulatorActivity,
                                            getString(R.string.ra_hardcore_netplay_blocked),
                                            android.widget.Toast.LENGTH_LONG,
                                        ).show()
                                        reopenPauseMenu()
                                        return@PauseMenuOverlay
                                    }
                                    activeOverlays.addActiveOverlay(EmulatorOverlay.NETPLAY_DIALOG)
                                    showNetplayDialog.value = true
                                    requestOverlayHostFocus()
                                    return@PauseMenuOverlay
                                }
                                if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.FRAME_ADVANCE) {
                                    dismissPauseMenu()
                                    advanceFrame()
                                    return@PauseMenuOverlay
                                }
                                val isTerminal = option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.RESET ||
                                    option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.RESET_COMPATIBILITY ||
                                    option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.EXIT ||
                                    option == com.storm3ds.emulator.ui.emulator.firmware.FirmwarePauseMenuOption.RESET ||
                                    option == com.storm3ds.emulator.ui.emulator.firmware.FirmwarePauseMenuOption.EXIT
                                val isViewOverlay = option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.REWIND ||
                                    option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.CHEATS ||
                                    option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.VIEW_ACHIEVEMENTS ||
                                    option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.PRESETS ||
                                    option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.SCREEN_LAYOUT ||
                                    option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.SAVE_STATE ||
                                    option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.LOAD_STATE ||
                                    option == com.storm3ds.emulator.ui.emulator.firmware.FirmwarePauseMenuOption.SCREEN_LAYOUT
                                if (isTerminal) {
                                    dismissPauseMenu()
                                } else if (isViewOverlay) {
                                    dismissPauseMenu()
                                    if (option == com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.REWIND) {
                                        rewindOpenedFromPauseMenu = true
                                    }
                                }
                                viewModel.onPauseMenuOptionSelected(option)
                            },
                            onResume = {
                                isFrameAdvanceHudVisible.value = false
                                frameAdvanceCounterState.intValue = 0
                                dismissPauseMenu()
                                viewModel.resumeEmulator()
                            },
                        )
                    }
                    else -> Unit
                }

                if (showSlowMotionSpeedDialog.value) {
                    com.storm3ds.emulator.ui.emulator.ui.SlowMotionSpeedDialog(
                        currentSpeed = slowMotionMultiplier,
                        isSlowMotionActive = isSlowMotionActive,
                        onSelectSpeed = { speed ->
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.SLOW_MOTION_DIALOG)
                            showSlowMotionSpeedDialog.value = false
                            slowMotionMultiplier = speed
                            settingsRepository.setSlowMotionSpeed(speed)
                            if (speed >= 0.99f) {
                                if (isSlowMotionActive) {
                                    toggleSlowMotion()
                                }
                                slowMotionMultiplier = 1.0f
                            } else {
                                toggleSlowMotion(speed)
                            }
                            isFrameAdvanceHudVisible.value = false
                            frameAdvanceCounterState.intValue = 0
                            viewModel.resumeEmulator()
                        },
                        onDisableSlowMotion = {
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.SLOW_MOTION_DIALOG)
                            showSlowMotionSpeedDialog.value = false
                            if (isSlowMotionActive) {
                                toggleSlowMotion()
                            }
                            slowMotionMultiplier = 1.0f
                            isFrameAdvanceHudVisible.value = false
                            frameAdvanceCounterState.intValue = 0
                            viewModel.resumeEmulator()
                        },
                        onDismiss = {
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.SLOW_MOTION_DIALOG)
                            showSlowMotionSpeedDialog.value = false
                            viewModel.resumeEmulator()
                        },
                    )
                }

                if (showRewindRadialWheel.value) {
                    val activeRewindSpeed = settingsRepository.getRewindSpeedMultiplier()
                    com.storm3ds.emulator.ui.emulator.ui.StormRewindRadialMenu(
                        currentSpeed = activeRewindSpeed,
                        isRewindActive = isHoldRewinding,
                        onSelectSpeed = { speed ->
                            settingsRepository.setRewindSpeedMultiplier(speed)
                            val label = if (speed == 0.5f) "0.5x" else "${speed.toInt()}x"
                            Toast.makeText(
                                this@EmulatorActivity,
                                getString(R.string.rewind_speed_changed_toast, label),
                                Toast.LENGTH_SHORT,
                            ).show()
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.REWIND_RADIAL_WHEEL)
                            showRewindRadialWheel.value = false
                            viewModel.resumeEmulator()
                        },
                        onOpenTimeline = {
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.REWIND_RADIAL_WHEEL)
                            showRewindRadialWheel.value = false
                            viewModel.onOpenRewind()
                        },
                        onDismiss = {
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.REWIND_RADIAL_WHEEL)
                            showRewindRadialWheel.value = false
                            viewModel.resumeEmulator()
                        },
                    )
                }

                if (showFastForwardRadialWheel.value) {
                    val activeFfPref = defaultPrefs.getString("fast_forward_speed_multiplier", "-1") ?: "-1"
                    com.storm3ds.emulator.ui.emulator.ui.StormFastForwardRadialMenu(
                        currentSpeedPref = activeFfPref,
                        isFastForwardActive = frontendInputHandler.fastForwardEnabled,
                        onSelectSpeedPref = { speedPref ->
                            defaultPrefs.edit().putString("fast_forward_speed_multiplier", speedPref).apply()
                            viewModel.onSettingsChanged(resumeWhenFinished = false)
                            if (speedPref == "1" || speedPref == "1.0") {
                                frontendInputHandler.setFastForwardLatched(false)
                            } else {
                                frontendInputHandler.setFastForwardLatched(true)
                            }
                            binding.viewLayoutControls.invalidateInputControlViews()
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.FAST_FORWARD_RADIAL_WHEEL)
                            showFastForwardRadialWheel.value = false
                            viewModel.resumeEmulator()
                        },
                        onToggleFastForward = {
                            frontendInputHandler.setFastForwardLatched(!frontendInputHandler.fastForwardEnabled)
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.FAST_FORWARD_RADIAL_WHEEL)
                            showFastForwardRadialWheel.value = false
                            viewModel.resumeEmulator()
                        },
                        onDismiss = {
                            activeOverlays.removeActiveOverlay(EmulatorOverlay.FAST_FORWARD_RADIAL_WHEEL)
                            showFastForwardRadialWheel.value = false
                            viewModel.resumeEmulator()
                        },
                    )
                }

                com.storm3ds.emulator.ui.emulator.ui.FrameAdvanceHudOverlay(
                    visible = isFrameAdvanceHudVisible.value && pauseMenu == null && !showBootAnimation.value && !showSlowMotionSpeedDialog.value,
                    frameCounter = frameAdvanceCounterState.intValue,
                    onStepNextFrame = { advanceFrame() },
                    onResumeGame = {
                        isFrameAdvanceHudVisible.value = false
                        frameAdvanceCounterState.intValue = 0
                        viewModel.resumeEmulator()
                    },
                )

                if (raHardcoreLoadConfirmTarget.value != null || raHardcorePeriodicLoadConfirm.value) {
                    RaHardcoreLoadConfirmDialog(
                        onConfirm = {
                            val target = raHardcoreLoadConfirmTarget.value
                            val isPeriodic = raHardcorePeriodicLoadConfirm.value
                            raHardcoreConfirmOpenedFromPauseMenu = false
                            raHardcoreLoadConfirmTarget.value = null
                            raHardcorePeriodicLoadConfirm.value = false
                            viewModel.switchToSoftcore()
                            if (isPeriodic) {
                                viewModel.loadPeriodicAutoSave()
                            } else if (target != null) {
                                viewModel.loadStateFromSlot(target)
                            } else {
                                viewModel.doQuickLoad(viewModel.getActiveQuickSlot())
                            }
                        },
                        onDismiss = {
                            dismissRaHardcoreLoadConfirmDialog()
                        }
                    )
                }

                if (showBootAnimation.value) {
                    val rom = bootRom.value
                    if (rom != null) {
                        com.storm3ds.emulator.ui.emulator.ui.BootInfoOverlay(
                            rom = rom,
                            boxArtUrl = bootBoxArtUrl.value,
                            statusText = bootStatus.value,
                            romReady = bootRomReady.value,
                            onFinished = {
                                showBootAnimation.value = false
                                if (!bootRomReady.value) {
                                    showLoadingState()
                                    renderLoadingState(lastVulkanCompileProgress, lastRaLoadStage)
                                }
                            },
                        )
                    } else {
                        com.storm3ds.emulator.ui.emulator.ui.Console3DBootOverlay(
                            romReady = bootRomReady.value,
                            statusText = bootStatus.value,
                            onFinished = {
                                showBootAnimation.value = false
                                if (!bootRomReady.value) {
                                    showLoadingState()
                                    renderLoadingState(lastVulkanCompileProgress, lastRaLoadStage)
                                }
                            },
                        )
                    }
                }

                // Nintendo 3DS has no DS Slot-2 accessory port.

                if (isLidClosedState.value) {
                    com.storm3ds.emulator.ui.emulator.ui.ConsoleLidClosedOverlay(
                        onOpenLid = {
                            melonTouchHandler.handleHingePress()
                        },
                    )
                }
                }
            }
        }
        binding.layoutPauseMenu.isFocusable = true
        binding.layoutPauseMenu.isFocusableInTouchMode = true

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                permissionHandler.observePermissionRequests().collect {
                    permissionRequestLauncher.launch(arrayOf(it))
                }
            }
        }

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.runtimeLayout.collectLatest {
                    setupSoftInput(it)
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.controllerConfiguration.collect {
                    setupInputHandling(it)
                    connectedControllerManager.setCurrentControllerConfiguration(it)
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                connectedControllerManager.controllersState.collect {
                    binding.viewLayoutControls.setConnectedControllersState(it)
                    presentation?.layoutView?.setConnectedControllersState(it)
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                connectedControllerManager.hasPhysicalGamepad.collect { connected ->
                    binding.viewLayoutControls.setHasPhysicalGamepadConnected(connected)
                    presentation?.layoutView?.setHasPhysicalGamepadConnected(connected)
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.mainScreenBackground.collectLatest {
                    currentMainScreenBackground = it
                    mainScreenRenderer.setBackground(it)
                    updateRendererScreenAreas()
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.secondaryScreenBackground.collectLatest {
                    presentation?.updateBackground(it)
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.runtimeRendererConfiguration.collectLatest {
                    currentRuntimeRendererConfiguration = it
                    ensurePresentationBackend(it?.renderer ?: viewModel.getConfiguredVideoRenderer())
                    updateOpenGlRetroArchFilterConfiguration(it)
                    mainScreenRenderer.updateRendererConfiguration(it)
                    presentation?.updateRendererConfiguration(it)
                    updateRendererScreenAreas()
                    scheduleStartupPresentationRefreshes()
                    if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                        if (it?.videoFiltering == VideoFiltering.RETROARCH) {
                            if (shaderDiagnosticsRunnable == null) {
                                startShaderDiagnosticsPolling()
                            }
                        } else {
                            stopShaderDiagnosticsPolling()
                        }
                    }
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.perfStats.collectLatest { snap ->
                    val sysFps = snap?.systemFps?.roundToInt()
                    val nextFpsText = if (sysFps == null) {
                        null
                    } else {
                        val resHidden = cachedResolutionHudPosition == "hidden"
                        val baseFps = getString(R.string.info_fps, sysFps)
                        if (resHidden) {
                            val telemetrySuffix = buildPerfTelemetrySuffix(defaultPrefs, snap, sysFps)
                            if (telemetrySuffix.isNotEmpty()) "$baseFps | $telemetrySuffix" else baseFps
                        } else {
                            baseFps
                        }
                    }
                    if (nextFpsText != lastFpsHudText) {
                        lastFpsHudText = nextFpsText
                        binding.textFps.text = nextFpsText
                    }
                    handleDrsAndHudUpdate(sysFps, snap)
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsRepository.observeTouchScreenSystemGestureExclusionEnabled().collectLatest {
                    excludeTouchScreenFromSystemGestures = it
                    updateRendererScreenAreas()
                    presentation?.setTouchScreenSystemGestureExclusionEnabled(it)
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsRepository.observeExternalDisplayMode().collectLatest {
                    externalDisplayMode = it
                    updateDisplays()
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.toastEvent.collect {
                    val (message, duration) = when (it) {
                        is ToastEvent.EnhancementActiveNotification -> {
                            val items = mutableListOf<String>()
                            if (it.isWidescreen3d) items.add("🖥️ 3D 16:9")
                            getString(R.string.enhancement_active_notification, items.joinToString(" • ")) to Toast.LENGTH_SHORT
                        }
                        ToastEvent.GbaLoadFailed -> getString(R.string.error_load_rom) to Toast.LENGTH_SHORT
                        ToastEvent.QuickSaveSuccessful -> getString(R.string.saved) to Toast.LENGTH_SHORT
                        ToastEvent.QuickLoadSuccessful -> getString(R.string.loaded) to Toast.LENGTH_SHORT
                        ToastEvent.RewindNotEnabled -> getString(R.string.rewind_not_enabled) to Toast.LENGTH_SHORT
                        ToastEvent.RewindNotAvailableWhileRAHardcoreModeEnabled -> getString(R.string.rewind_unavailable_ra_hardcore_enabled) to Toast.LENGTH_LONG
                        ToastEvent.StateLoadFailed -> getString(R.string.failed_load_state) to Toast.LENGTH_SHORT
                        ToastEvent.InvalidAutoLoadState -> getString(R.string.invalid_auto_load_state) to Toast.LENGTH_LONG
                        ToastEvent.StateSaveFailed -> getString(R.string.failed_save_state) to Toast.LENGTH_SHORT
                        ToastEvent.StateStateDoesNotExist -> getString(R.string.cant_load_empty_slot) to Toast.LENGTH_SHORT
                        ToastEvent.PeriodicAutoSaveCompleted -> getString(R.string.periodic_auto_save_completed) to Toast.LENGTH_SHORT
                        ToastEvent.PeriodicAutoSaveLoaded -> getString(R.string.periodic_auto_save_loaded) to Toast.LENGTH_SHORT
                        is ToastEvent.ScreenshotSaved -> getString(R.string.screenshot_saved_toast, it.fileName) to Toast.LENGTH_SHORT
                        ToastEvent.ScreenshotFailed -> getString(R.string.screenshot_failed_toast) to Toast.LENGTH_SHORT
                        is ToastEvent.SlowMotionToggled -> (if (it.enabled) getString(R.string.slow_motion_active_toast, "${it.factor}x") else getString(R.string.slow_motion_disabled_toast)) to Toast.LENGTH_SHORT
                        ToastEvent.SlowMotionDisabledInHardcore -> getString(R.string.slow_motion_unavailable_hardcore) to Toast.LENGTH_SHORT
                        ToastEvent.FrameAdvanceStep -> getString(R.string.frame_advance_step_toast) to Toast.LENGTH_SHORT
                        ToastEvent.FrameAdvanceDisabledInHardcore -> getString(R.string.frame_advance_unavailable_hardcore) to Toast.LENGTH_SHORT
                        is ToastEvent.QuickSlotSelected -> getString(R.string.quick_slot_selected_toast, it.slot) to Toast.LENGTH_SHORT
                        ToastEvent.CannotLoadSaveStatesWhenRAHardcoreIsEnabled -> getString(R.string.load_states_unavailable_ra_hardcore_enabled) to Toast.LENGTH_LONG
                        ToastEvent.CannotUseCheatsWhenRAHardcoreIsEnabled -> getString(R.string.cheats_unavailable_ra_hardcore_enabled) to Toast.LENGTH_LONG
                        ToastEvent.CannotLoadStateWhenRunningFirmware,
                        ToastEvent.CannotSaveStateWhenRunningFirmware -> getString(R.string.save_states_not_supported) to Toast.LENGTH_LONG
                        ToastEvent.CannotSwitchRetroAchievementsMode -> getString(R.string.retro_achievements_relaunch_to_apply_settings) to Toast.LENGTH_LONG
                        ToastEvent.GbaModeNotSupported -> getString(R.string.emulator_stop_internal_error) to Toast.LENGTH_SHORT
                        ToastEvent.InternalError -> getString(R.string.emulator_stop_internal_error) to Toast.LENGTH_LONG
                        ToastEvent.OfflineAchievementsLedgerTampered -> getString(R.string.offline_ra_ledger_tampered_toast) to Toast.LENGTH_LONG
                        ToastEvent.OfflineAchievementsSyncFailed -> getString(R.string.offline_ra_sync_failed_toast) to Toast.LENGTH_LONG
                        ToastEvent.PendingRaStateVerificationFailed ->
                            getString(R.string.ra_pending_state_verification_failed) to Toast.LENGTH_LONG
                        ToastEvent.RetroAchievementsAccountChangedInGame ->
                            getString(R.string.retroachievements_account_changed_in_game) to Toast.LENGTH_LONG
                        ToastEvent.RetroAchievementsLogoutFailed ->
                            getString(R.string.retroachievements_logout_failed) to Toast.LENGTH_LONG
                        ToastEvent.RAOfflineProxyNotActive ->
                            getString(R.string.ra_offline_proxy_not_active) to Toast.LENGTH_LONG
                        ToastEvent.RetroAchievementsProviderChangedRestartRequired ->
                            getString(R.string.ra_offline_proxy_restart_required) to Toast.LENGTH_LONG
                        is ToastEvent.HardcoreOfflineUnsyncedWarning -> {
                            getString(R.string.offline_ra_hardcore_unsynced_warning_toast, it.pendingHardcoreCount) to Toast.LENGTH_LONG
                        }
                        is ToastEvent.HardcoreQueueSyncResult -> {
                            val message = when {
                                it.remainingCount == 0 -> getString(R.string.offline_ra_hardcore_sync_result_all, it.submittedCount)
                                it.submittedCount == 0 -> getString(R.string.offline_ra_hardcore_sync_result_none, it.remainingCount)
                                else -> getString(R.string.offline_ra_hardcore_sync_result_partial, it.submittedCount, it.remainingCount)
                            }
                            message to Toast.LENGTH_LONG
                        }
                        is ToastEvent.RetroAchievementsMode -> {
                            val message = when (it.status) {
                                ToastEvent.RetroAchievementsModeStatus.SOFTCORE -> {
                                    getString(R.string.offline_ra_mode_softcore)
                                }
                                ToastEvent.RetroAchievementsModeStatus.HARDCORE -> {
                                    getString(R.string.offline_ra_mode_hardcore)
                                }
                                ToastEvent.RetroAchievementsModeStatus.SOFTCORE_OFFLINE -> {
                                    if (it.hardcoreOfflineDisabled) {
                                        getString(R.string.offline_ra_mode_softcore_offline_hardcore_disabled)
                                    } else if (it.offlineNoInternetAtStart) {
                                        getString(R.string.offline_ra_mode_softcore_offline_no_internet_start)
                                    } else {
                                        getString(R.string.offline_ra_mode_softcore_offline)
                                    }
                                }
                            }
                            message to Toast.LENGTH_LONG
                        }
                        is ToastEvent.OfflineSoftcorePendingNotice -> {
                            val expirationText = getLedgerExpirationText(it.ledgerExpiresInMs)
                            val message = when {
                                it.ledgerExpiresInMs != null && it.ledgerExpiresInMs <= 0L -> {
                                    getString(R.string.offline_ra_pending_softcore_expired_notice, it.pendingSoftcoreCount)
                                }
                                expirationText != null -> {
                                    getString(R.string.offline_ra_pending_softcore_notice_with_expiration, it.pendingSoftcoreCount, expirationText)
                                }
                                else -> {
                                    getString(R.string.offline_ra_pending_softcore_notice, it.pendingSoftcoreCount)
                                }
                            }
                            message to Toast.LENGTH_LONG
                        }
                        is ToastEvent.OfflineAchievementNotSynced -> {
                            val messageRes = when (it.reason) {
                                ToastEvent.OfflineAchievementNotSyncedReason.MISSING_FROM_CURRENT_SET -> R.string.offline_ra_sync_skipped_missing_toast
                                ToastEvent.OfflineAchievementNotSyncedReason.DEFINITION_CHANGED -> R.string.offline_ra_sync_skipped_definition_changed_toast
                                ToastEvent.OfflineAchievementNotSyncedReason.NOT_IN_PREFETCH_CACHE -> R.string.offline_ra_sync_skipped_cache_mismatch_toast
                                ToastEvent.OfflineAchievementNotSyncedReason.SERVER_REJECTED -> R.string.offline_ra_sync_skipped_server_rejected_toast
                            }
                            val message = if (it.reason == ToastEvent.OfflineAchievementNotSyncedReason.SERVER_REJECTED) {
                                getString(
                                    messageRes,
                                    it.title,
                                    it.reasonDetail ?: getString(R.string.offline_ra_sync_skipped_server_rejected_unknown_reason),
                                )
                            } else {
                                getString(messageRes, it.title)
                            }
                            message to Toast.LENGTH_LONG
                        }
                        is ToastEvent.OfflineAchievementsNotSyncedSummary -> {
                            getString(R.string.offline_ra_sync_skipped_summary_toast, it.skippedCount) to Toast.LENGTH_LONG
                        }
                        is ToastEvent.RendererInitFailed -> {
                            val rendererLabel = when (it.renderer) {
                                VideoRenderer.SOFTWARE -> "Software"
                                VideoRenderer.OPENGL -> "OpenGL"
                                VideoRenderer.VULKAN -> "Vulkan"
                                VideoRenderer.COMPUTE -> "Compute"
                            }
                            getString(R.string.renderer_init_failed_message, rendererLabel) to Toast.LENGTH_LONG
                        }
                        is ToastEvent.RendererDebugCaptureLogged -> {
                            getString(R.string.renderer_debug_capture_logged, it.captureId) to Toast.LENGTH_LONG
                        }
                        ToastEvent.RendererDebugCaptureFailed -> {
                            getString(R.string.renderer_debug_capture_failed) to Toast.LENGTH_LONG
                        }
                    }

                    Toast.makeText(this@EmulatorActivity, message, duration).show()
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.compatNoticeEvent.collect { message ->
                    Toast.makeText(this@EmulatorActivity, message, Toast.LENGTH_LONG).show()
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.CREATED) {
                viewModel.uiEvent.collect {
                    when (it) {
                        EmulatorUiEvent.CloseEmulator -> {
                            closeEmulatorActivity()
                        }
                        is EmulatorUiEvent.OpenScreen.CheatsScreen -> {
                            cheatsOverlayRomInfo.value = it.romInfo
                        }
                        is EmulatorUiEvent.OpenScreen.SettingsScreen -> {
                            val settingsIntent = Intent(this@EmulatorActivity, SettingsActivity::class.java).apply {
                                putExtra(SettingsActivity.KEY_IN_GAME, true)
                                putExtra(SettingsActivity.KEY_LOCK_INPUT_MAPPING, it.romSettingsOverrides.controllerMapping)
                                putExtra(SettingsActivity.KEY_LOCK_INPUT_LAYOUT, it.romSettingsOverrides.controllerLayout)
                                putExtra(SettingsActivity.KEY_LOCK_VIDEO_FILTERING, it.romSettingsOverrides.videoFiltering)
                                putExtra(
                                    SettingsActivity.KEY_RA_RUNTIME_IDENTITY_LOCKED,
                                    it.retroAchievementsRuntimeIdentityLocked,
                                )
                                putExtra(
                                    SettingsActivity.KEY_RA_IN_GAME_LOGOUT_SUPPORTED,
                                    it.retroAchievementsInGameLogoutSupported,
                                )
                            }
                            settingsLauncher.launch(settingsIntent)
                        }
                        is EmulatorUiEvent.ShowPauseMenu -> showPauseMenu(it.pauseMenu)
                        is EmulatorUiEvent.ShowRewindWindow -> showRewindWindow(it.rewindWindow)
                        is EmulatorUiEvent.ShowRomSaveStates -> {
                            val isSaving = it.reason == EmulatorUiEvent.ShowRomSaveStates.Reason.SAVING
                            showSaveStateSlotsDialog(it.saveStates, isSaving) { slot ->
                                if (isSaving) {
                                    viewModel.saveStateToSlot(slot)
                                } else {
                                    requestLoadStateWithHardcoreCheck(slot)
                                }
                            }
                        }
                        EmulatorUiEvent.ShowAchievementList -> {
                            activeOverlays.addActiveOverlay(EmulatorOverlay.ACHIEVEMENTS_DIALOG)
                            showAchievementList.value = true
                        }
                        EmulatorUiEvent.ShowPendingSubmissionsDialog -> {
                            activeOverlays.addActiveOverlay(EmulatorOverlay.PENDING_SUBMISSION_CONFIRM_EXIT)
                            showPendingSubmissionsDialog.value = true
                        }
                        EmulatorUiEvent.ShowDualScreenPresets -> {
                            activeOverlays.addActiveOverlay(EmulatorOverlay.PRESETS_DIALOG)
                            showDualScreenPresets.value = true
                            requestOverlayHostFocus()
                        }
                        EmulatorUiEvent.ShowScreenLayoutDialog -> {
                            activeOverlays.addActiveOverlay(EmulatorOverlay.SCREEN_LAYOUT_DIALOG)
                            showScreenLayoutDialog.value = true
                            requestOverlayHostFocus()
                        }
                        EmulatorUiEvent.ShowRendererDebugMenu -> showRendererDebugMenu()
                        is EmulatorUiEvent.ShowRomSettings -> showRomSettingsMenu(
                            rom = it.rom,
                            renderer = it.renderer,
                            menuState = it.menuState,
                        )
                        EmulatorUiEvent.ShowRenderer2DDebugControls -> {
                            if (isDebuggableBuild()) {
                                showRenderer2DDebugControlsDialog()
                            }
                        }
                        is EmulatorUiEvent.ShowOfflineAchievementsSyncChoice -> {
                            showOfflineAchievementsSyncChoiceDialog(
                                pendingUnlockCount = it.pendingUnlockCount,
                                ledgerExpiresInMs = it.ledgerExpiresInMs,
                            )
                        }
                        is EmulatorUiEvent.ShowOfflineAchievementsSyncProgress -> {
                            showOfflineAchievementsSyncProgressDialog(it.totalUnlockCount)
                        }
                        EmulatorUiEvent.HideOfflineAchievementsSyncProgress -> {
                            offlineSyncProgressDialog?.dismiss()
                            offlineSyncProgressDialog = null
                        }
                    }
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.CREATED) {
                viewModel.pendingRaModalState.collectLatest(::renderRaPendingModalState)
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.rumbleEvent.collect {
                    when (it) {
                        is RumbleEvent.RumbleStart -> emulatorRumbleManager.startRumbling()
                        RumbleEvent.RumbleStop -> emulatorRumbleManager.stopRumbling()
                    }
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.CREATED) {
                viewModel.heavyShaderCompileRequest.collect(::showHeavyShaderCompileDialog)
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.CREATED) {
                viewModel.emulatorState.collectLatest {
                    if (it is EmulatorState.ValidatingFirmware || it is EmulatorState.ValidatingRom ||
                        it is EmulatorState.LoadingFirmware || it is EmulatorState.LoadingRom) {
                        if (romLoadingTimeoutJob == null || romLoadingTimeoutJob?.isActive != true) {
                            romLoadingTimeoutJob = lifecycleScope.launch {
                                val stepMs = 5_000L
                                val maxPrepMs = 600_000L
                                var elapsedPrepMs = 0L
                                var elapsedWaitMs = 0L
                                while (true) {
                                    kotlinx.coroutines.delay(stepMs)
                                    if (com.storm3ds.emulator.MelonEmulator.isLongPreparationInProgress &&
                                        elapsedPrepMs < maxPrepMs
                                    ) {
                                        elapsedPrepMs += stepMs
                                    } else {
                                        elapsedWaitMs += stepMs
                                        if (elapsedWaitMs >= 90_000L) {
                                            break
                                        }
                                    }
                                }
                                if (!bootRomReady.value && !isFinishing && !isDestroyed) {
                                    android.util.Log.e("EmulatorActivity", "ROM launch timed out after 90s")
                                    binding.textLoading.isGone = true
                                    binding.progressLoading.isGone = true
                                    binding.textLoadingDetail.isGone = true
                                    showBootAnimation.value = false
                                    presentation?.setInfoOverlayContent(null)
                                    showRomLoadErrorDialog()
                                }
                            }
                        }
                    } else {
                        romLoadingTimeoutJob?.cancel()
                        romLoadingTimeoutJob = null
                    }

                    when (it) {
                        is EmulatorState.Uninitialized -> {
                            binding.viewLayoutControls.isInvisible = true
                            binding.textFps.isGone = true
                            binding.textLoading.isGone = true
                            binding.progressLoading.isGone = true
                            binding.textLoadingDetail.isGone = true
                            if (bootRomReady.value) {
                                showBootAnimation.value = false
                            }
                            presentation?.setInfoOverlayContent(null)
                        }
                        is EmulatorState.ValidatingFirmware -> {
                            bootRomReady.value = false
                            showBootAnimation.value = settingsRepository.showBootScreen()
                            bootStatus.value = null
                            lastVulkanCompileProgress = null
                            lastRaLoadStage = null
                            bootIsDsi.value = it.consoleType == com.storm3ds.emulator.domain.model.ConsoleType.DSi
                            bootRomTitle.value = "Nintendo 3DS"
                            showLoadingState()
                            emulatorLaunchValidatorDelegate.validateFirmware(it.consoleType)
                        }
                        is EmulatorState.ValidatingRom -> {
                            bootRomReady.value = false
                            showBootAnimation.value = settingsRepository.showBootScreen()
                            bootStatus.value = null
                            lastVulkanCompileProgress = null
                            lastRaLoadStage = null
                            bootIsDsi.value = it.rom.isDsiWareTitle
                            bootRomTitle.value = it.rom.config.customName ?: it.rom.name
                            applyVulkanCompatibilityProfileForRom(it.rom)
                            prepareBootExternalInfo(it.rom)
                            showLoadingState()
                            emulatorLaunchValidatorDelegate.validateRom(it.rom)
                        }
                        is EmulatorState.LoadingFirmware,
                        is EmulatorState.LoadingRom -> {
                            showLoadingState()
                            val compileProgress = when (it) {
                                is EmulatorState.LoadingRom -> it.vulkanCompileProgress
                                is EmulatorState.LoadingFirmware -> it.vulkanCompileProgress
                            }
                            val raLoadStage = (it as? EmulatorState.LoadingRom)?.retroAchievementsLoadStage
                            renderLoadingState(compileProgress, raLoadStage)
                        }
                        is EmulatorState.RunningRom,
                        is EmulatorState.RunningFirmware -> {
                            progressLoadingWatchdogJob?.cancel()
                            progressLoadingWatchdogJob = null
                            prewarmOpenGlShadersIfNeeded()
                            (it as? EmulatorState.RunningRom)?.let { running ->
                                bootIsDsi.value = running.rom.isDsiWareTitle
                                bootRomTitle.value = running.rom.config.customName ?: running.rom.name
                                applyVulkanCompatibilityProfileForRom(running.rom)
                            }
                            (it as? EmulatorState.RunningFirmware)?.let { running ->
                                bootIsDsi.value = running.console == com.storm3ds.emulator.domain.model.ConsoleType.DSi
                                bootRomTitle.value = "Nintendo 3DS"
                            }
                            bootRomReady.value = true
                            showBootAnimation.value = false
                            presentation?.setInfoOverlayContent(null)
                            setupSustainedPerformanceMode()
                            setupFpsCounter()
                            setupResolutionHud()
                            binding.textLoading.isGone = true
                            binding.progressLoading.isGone = true
                            binding.textLoadingDetail.isGone = true
                            setupConsoleSkin()
                            binding.surfaceMain.visibility = View.VISIBLE
                            binding.viewLayoutControls.visibility = View.VISIBLE
                            backPressedCallback.isEnabled = true
                            (frameRenderCoordinator as? com.storm3ds.emulator.ui.emulator.render.VulkanFrameRenderCoordinator)?.reattachPendingSurfaces()
                            scheduleStartupPresentationRefreshes()
                            if (
                                lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                                !activeOverlays.hasActiveOverlays() &&
                                viewModel.canResumeEmulatorFromLifecycle()
                            ) {
                                viewModel.resumeEmulator()
                            }
                        }
                        is EmulatorState.RomLoadError -> {
                            binding.viewLayoutControls.isInvisible = true
                            binding.textFps.isGone = true
                            binding.textLoading.isGone = true
                            binding.progressLoading.isGone = true
                            binding.textLoadingDetail.isGone = true
                            showBootAnimation.value = false
                            presentation?.setInfoOverlayContent(null)
                            val failedRom = bootRom.value
                            if (failedRom != null && lastDecryptPromptedRomUri != failedRom.uri) {
                                lifecycleScope.launch {
                                    val encStatus = withContext(Dispatchers.IO) {
                                        com.storm3ds.emulator.MelonRomDecryptor.checkEncryption(this@EmulatorActivity, failedRom.uri)
                                    }
                                    if (isFinishing || isDestroyed) return@launch
                                    if (encStatus == com.storm3ds.emulator.MelonRomDecryptor.EncryptionStatus.MODCRYPT_ENCRYPTED) {
                                        lastDecryptPromptedRomUri = failedRom.uri
                                        emulatorLaunchValidatorDelegate.validateRom(failedRom)
                                    } else {
                                        showRomLoadErrorDialog()
                                    }
                                }
                            } else {
                                showRomLoadErrorDialog()
                            }
                        }
                        is EmulatorState.FirmwareLoadError -> {
                            binding.viewLayoutControls.isInvisible = true
                            binding.textFps.isGone = true
                            binding.textLoading.isGone = true
                            binding.progressLoading.isGone = true
                            binding.textLoadingDetail.isGone = true
                            showBootAnimation.value = false
                            presentation?.setInfoOverlayContent(null)
                            showFirmwareLoadErrorDialog(it)
                        }
                        is EmulatorState.RomNotFoundError -> {
                            binding.viewLayoutControls.isInvisible = true
                            binding.textFps.isGone = true
                            binding.textLoading.isGone = true
                            binding.progressLoading.isGone = true
                            binding.textLoadingDetail.isGone = true
                            showBootAnimation.value = false
                            presentation?.setInfoOverlayContent(null)
                            showRomNotFoundDialog(it.romPath)
                        }
                    }
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@EmulatorActivity).windowLayoutInfo(this@EmulatorActivity).collect {
                    val folds = it.displayFeatures.mapNotNull {
                        if (it is FoldingFeature) {
                            ScreenFold(
                                orientation = if (it.orientation == FoldingFeature.Orientation.HORIZONTAL) Orientation.LANDSCAPE else Orientation.PORTRAIT,
                                type = if (it.isSeparating) ScreenFold.FoldType.SEAMLESS else ScreenFold.FoldType.GAP,
                                foldBounds = Rect(it.bounds.left, it.bounds.top, it.bounds.width(), it.bounds.height())
                            )
                        } else {
                            null
                        }
                    }
                    viewModel.setScreenFolds(folds)
                }
            }
        }
        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.CREATED) {
                appForegroundStateObserver.onAppMovedToBackgroundEvent.collect {
                    dismissExternalPresentation()
                    viewModel.onAppMovedToBackground()
                }
            }
        }
    }

    private var progressLoadingWatchdogJob: kotlinx.coroutines.Job? = null

    private fun showLoadingState() {
        if (!bootRomReady.value) {
            binding.viewLayoutControls.isInvisible = true
            binding.textFps.isGone = true
            binding.textLoading.isVisible = !showBootAnimation.value
            binding.progressLoading.isVisible = !showBootAnimation.value
            binding.textLoadingDetail.isGone = true
            binding.textLoading.setText(R.string.info_loading)
            if (bootStatus.value == null) {
                bootStatus.value = getString(R.string.info_loading)
            }
            progressLoadingWatchdogJob?.cancel()
            progressLoadingWatchdogJob = lifecycleScope.launch {
                kotlinx.coroutines.delay(4500L)
                if (!bootRomReady.value && (viewModel.emulatorState.value is EmulatorState.RunningRom || viewModel.emulatorState.value is EmulatorState.RunningFirmware)) {
                    bootRomReady.value = true
                    showBootAnimation.value = false
                    binding.textLoading.isGone = true
                    binding.progressLoading.isGone = true
                    binding.textLoadingDetail.isGone = true
                }
            }
        }
    }

    private fun renderLoadingState(progress: VulkanCompileProgress?, raLoadStage: RetroAchievementsLoadStage? = null) {
        lastVulkanCompileProgress = progress
        lastRaLoadStage = raLoadStage

        if (bootRomReady.value || viewModel.emulatorState.value is EmulatorState.RunningRom || viewModel.emulatorState.value is EmulatorState.RunningFirmware) {
            binding.textLoading.isGone = true
            binding.progressLoading.isGone = true
            binding.textLoadingDetail.isGone = true
            return
        }

        val liveStatusText = when {
            raLoadStage == RetroAchievementsLoadStage.FETCHING_LATEST_DATA ->
                getString(R.string.info_refreshing_retroachievements_title)
            progress != null && progress.total > 0 ->
                getVulkanCompileStageLabel(progress.stageId)
            else ->
                getString(R.string.info_loading)
        }
        bootStatus.value = liveStatusText

        if (showBootAnimation.value) {
            binding.textLoading.isGone = true
            binding.progressLoading.isGone = true
            binding.textLoadingDetail.isGone = true
            return
        }

        if (raLoadStage == RetroAchievementsLoadStage.FETCHING_LATEST_DATA) {
            binding.textLoading.setText(R.string.info_refreshing_retroachievements_title)
            binding.progressLoading.isVisible = true
            binding.progressLoading.isIndeterminate = true
            binding.textLoadingDetail.isVisible = true
            binding.textLoadingDetail.setText(R.string.info_refreshing_retroachievements_detail)
            return
        }

        if (progress == null || progress.total <= 0) {
            binding.textLoading.setText(R.string.info_loading)
            binding.progressLoading.isVisible = true
            binding.progressLoading.isIndeterminate = true
            binding.textLoadingDetail.isGone = true
            return
        }

        binding.textLoading.setText(
            if (progress.stageId == 5) {
                R.string.info_retroarch_compiling_title
            } else {
                R.string.info_vulkan_compiling_title
            },
        )
        binding.progressLoading.isVisible = true
        binding.progressLoading.isIndeterminate = true
        binding.textLoadingDetail.isVisible = true
        binding.textLoadingDetail.text = getVulkanCompileStageLabel(progress.stageId)
    }

    private fun getVulkanCompileStageLabel(stageId: Int): String {
        val labelRes = when (stageId) {
            1 -> R.string.info_vulkan_compiling_stage_init
            2 -> R.string.info_vulkan_compiling_stage_pipelines
            3 -> R.string.info_vulkan_compiling_stage_output
            4 -> R.string.info_vulkan_compiling_stage_warmup
            5 -> R.string.info_vulkan_compiling_stage_retroarch
            else -> R.string.info_vulkan_compiling_stage_init
        }
        return getString(labelRes)
    }

    private fun showOfflineAchievementsSyncChoiceDialog(
        pendingUnlockCount: Int,
        ledgerExpiresInMs: Long?,
    ) {
        val expirationText = getLedgerExpirationText(ledgerExpiresInMs)
        val message = if (expirationText != null) {
            getString(R.string.offline_ra_pending_message_with_expiration, pendingUnlockCount, expirationText)
        } else {
            getString(R.string.offline_ra_pending_message, pendingUnlockCount)
        }
        offlineSyncChoiceDialog?.dismiss()
        offlineSyncChoiceDialog = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(getString(R.string.offline_ra_pending_title))
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(R.string.offline_ra_sync_now) { _, _ ->
                viewModel.submitOfflineAchievementsSyncChoice(OfflineAchievementsSyncChoice.SYNC_NOW)
            }
            .setNegativeButton(R.string.offline_ra_continue_offline) { _, _ ->
                viewModel.submitOfflineAchievementsSyncChoice(OfflineAchievementsSyncChoice.CONTINUE_OFFLINE)
            }
            .create().showImmersive()
    }

    private fun getLedgerExpirationText(expiresInMs: Long?): String? {
        if (expiresInMs == null) return null
        if (expiresInMs <= 0L) return getString(R.string.offline_ra_ledger_expired)

        val days = ((expiresInMs + LEDGER_EXPIRATION_DAY_MS - 1L) / LEDGER_EXPIRATION_DAY_MS)
            .coerceAtLeast(1L)
            .toInt()
        return resources.getQuantityString(R.plurals.offline_ra_ledger_expires_days, days, days)
    }

    private fun showHardcorePendingExitWarningDialog(
        requestId: Long,
        pending: RaPendingCounts,
        allowContinuePlaying: Boolean,
    ) {
        hardcorePendingExitDialog?.dismiss()
        activeOverlays.addActiveOverlay(EmulatorOverlay.RA_PENDING_EXIT)
        val builder = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(getString(R.string.ra_pending_exit_title))
            .setMessage(
                getString(
                    R.string.ra_pending_exit_message,
                    pending.total,
                    pending.achievementUnlocks,
                    pending.leaderboardEntries,
                ),
            )
            .setCancelable(false)
            .setPositiveButton(R.string.ra_pending_sync_and_exit) { _, _ ->
                viewModel.submitHardcorePendingExitChoice(
                    requestId,
                    HardcorePendingExitChoice.SYNC_AND_EXIT,
                )
            }
            .setNegativeButton(R.string.ra_pending_discard_and_exit) { _, _ ->
                viewModel.submitHardcorePendingExitChoice(
                    requestId,
                    HardcorePendingExitChoice.DISCARD_AND_EXIT,
                )
            }
        if (allowContinuePlaying) {
            builder.setNeutralButton(R.string.offline_ra_continue_playing_button) { _, _ ->
                viewModel.submitHardcorePendingExitChoice(
                    requestId,
                    HardcorePendingExitChoice.CONTINUE_PLAYING,
                )
            }
        }
        val dialog = builder.create()
        dialog.setOnDismissListener {
            if (hardcorePendingExitDialog === dialog) {
                activeOverlays.removeActiveOverlay(EmulatorOverlay.RA_PENDING_EXIT)
                hardcorePendingExitDialog = null
            }
        }
        hardcorePendingExitDialog = dialog
        dialog.showImmersive()
    }

    private fun showRaPendingSyncProgressDialog(pending: RaPendingCounts) {
        raPendingSyncResultDialog?.dismiss()
        raPendingSyncProgressDialog?.dismiss()
        activeOverlays.addActiveOverlay(EmulatorOverlay.RA_PENDING_SYNC)
        val dialog = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(R.string.ra_pending_syncing_title)
            .setMessage(
                getString(
                    R.string.ra_pending_syncing_message,
                    pending.total,
                    pending.achievementUnlocks,
                    pending.leaderboardEntries,
                ),
            )
            .setCancelable(false)
            .create()
        dialog.setOnDismissListener {
            if (raPendingSyncProgressDialog === dialog) {
                activeOverlays.removeActiveOverlay(EmulatorOverlay.RA_PENDING_SYNC)
                raPendingSyncProgressDialog = null
            }
        }
        raPendingSyncProgressDialog = dialog
        dialog.showImmersive()
    }

    private fun showRaPendingSyncResultDialog(
        requestId: Long,
        result: RaPendingSyncResult,
        action: RaPendingSyncResultAction,
    ) {
        raPendingSyncProgressDialog?.dismiss()
        raPendingSyncProgressDialog = null
        raPendingSyncResultDialog?.dismiss()
        activeOverlays.addActiveOverlay(EmulatorOverlay.RA_PENDING_SYNC)
        val dialog = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(R.string.ra_pending_sync_result_title)
            .setMessage(
                getString(
                    R.string.ra_pending_sync_result_message,
                    result.submittedAchievements,
                    result.submittedLeaderboardEntries,
                    result.alreadyAccepted,
                    result.failedAchievements,
                    result.failedLeaderboardEntries,
                    result.remaining.total,
                    result.remaining.permanentFailures,
                ),
            )
            .setCancelable(false)
            .setPositiveButton(
                when (action) {
                    RaPendingSyncResultAction.REOPEN_PAUSE_MENU -> R.string.pause
                    RaPendingSyncResultAction.RESUME_SESSION ->
                        R.string.offline_ra_continue_playing_button
                    RaPendingSyncResultAction.REOPEN_TERMINAL_EXIT ->
                        R.string.ra_pending_review_submissions
                },
            ) { _, _ ->
                viewModel.submitRaPendingSyncResultAction(requestId, action)
            }
            .create()
        dialog.setOnDismissListener {
            if (raPendingSyncResultDialog === dialog) {
                activeOverlays.removeActiveOverlay(EmulatorOverlay.RA_PENDING_SYNC)
                raPendingSyncResultDialog = null
            }
        }
        raPendingSyncResultDialog = dialog
        dialog.showImmersive()
    }

    private fun renderRaPendingModalState(state: RaPendingModalState) {
        hardcorePendingExitDialog?.setOnDismissListener(null)
        hardcorePendingExitDialog?.dismiss()
        hardcorePendingExitDialog = null
        raPendingSyncProgressDialog?.setOnDismissListener(null)
        raPendingSyncProgressDialog?.dismiss()
        raPendingSyncProgressDialog = null
        raPendingSyncResultDialog?.setOnDismissListener(null)
        raPendingSyncResultDialog?.dismiss()
        raPendingSyncResultDialog = null
        activeOverlays.removeActiveOverlay(EmulatorOverlay.RA_PENDING_EXIT)
        activeOverlays.removeActiveOverlay(EmulatorOverlay.RA_PENDING_SYNC)

        when (state) {
            RaPendingModalState.None -> Unit
            is RaPendingModalState.ExitPrompt -> {
                showHardcorePendingExitWarningDialog(
                    requestId = state.requestId,
                    pending = state.pending,
                    allowContinuePlaying =
                        state.exitContext == RaPendingExitContext.RESUMABLE_SESSION,
                )
            }
            is RaPendingModalState.Syncing -> {
                showRaPendingSyncProgressDialog(state.pending)
            }
            is RaPendingModalState.Result -> {
                showRaPendingSyncResultDialog(
                    requestId = state.requestId,
                    result = state.result,
                    action = state.action,
                )
            }
        }
    }

    private fun showOfflineAchievementsSyncProgressDialog(totalUnlockCount: Int) {
        offlineSyncProgressDialog?.dismiss()
        offlineSyncProgressDialog = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(getString(R.string.offline_ra_syncing_title))
            .setMessage(getString(R.string.offline_ra_syncing_message, totalUnlockCount))
            .setCancelable(false)
            .create()

        offlineSyncProgressDialog?.showImmersive()
    }

    override fun onStart() {
        super.onStart()
        com.storm3ds.emulator.nativebridge.NativeLibrary.setEmulationActivity(this)
        Storm3dsForegroundService.onTogglePauseRequested = {
            runOnUiThread {
                if (com.storm3ds.emulator.nativebridge.NativeLibrary.isRunning()) {
                    if (viewModel.isEmulatorPaused()) {
                        viewModel.resumeEmulator()
                    } else {
                        viewModel.pauseEmulator(false)
                    }
                }
            }
        }
        Storm3dsForegroundService.onStopRequested = { finish() }
        runCatching {
            val svcIntent = Intent(this, Storm3dsForegroundService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(svcIntent)
            } else {
                startService(svcIntent)
            }
        }
        viewModel.setHostActivityRunning(true)
        if (isClosingEmulator) {
            return
        }
        MelonEmulator.captureFrameBitmapCallback = { captureCurrentSurfaceBitmapSync(maxW = 400, maxH = 240) }
        frameRenderCoordinator.addSurface(binding.surfaceMain)
        updateDisplays()
        getSystemService<DisplayManager>()?.registerDisplayListener(displayListener, null)
        getSystemService<InputManager>()?.registerInputDeviceListener(connectedControllerManager, null)
        connectedControllerManager.startTrackingControllers()
        val hasGamepad = connectedControllerManager.hasPhysicalGamepad.value
        binding.viewLayoutControls.setHasPhysicalGamepadConnected(hasGamepad)
        presentation?.layoutView?.setHasPhysicalGamepadConnected(hasGamepad)
        binding.viewLayoutControls.refreshTouchControlPreferences()
        presentation?.layoutView?.refreshTouchControlPreferences()
        defaultPrefs.registerOnSharedPreferenceChangeListener(emulatorPrefsListener)
        registerThermalStatusListener()
    }

    private fun updateThermalScaleCap(status: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            thermalScaleCap = null
            return
        }
        thermalScaleCap = when {
            status >= android.os.PowerManager.THERMAL_STATUS_CRITICAL -> 1
            status >= android.os.PowerManager.THERMAL_STATUS_SEVERE -> 2
            else -> null
        }
    }

    private fun registerThermalStatusListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val powerManager = getSystemService<android.os.PowerManager>() ?: return
        runCatching {
            updateThermalScaleCap(powerManager.currentThermalStatus)
            if (thermalStatusListener == null) {
                thermalStatusListener = android.os.PowerManager.OnThermalStatusChangedListener { status ->
                    runOnUiThread {
                        updateThermalScaleCap(status)
                    }
                }
            }
            val listener = thermalStatusListener as? android.os.PowerManager.OnThermalStatusChangedListener ?: return
            powerManager.addThermalStatusListener(ContextCompat.getMainExecutor(this), listener)
        }
    }

    private fun unregisterThermalStatusListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val listener = thermalStatusListener as? android.os.PowerManager.OnThermalStatusChangedListener ?: return
        runCatching {
            getSystemService<android.os.PowerManager>()?.removeThermalStatusListener(listener)
        }
    }

    private fun updateDisplays() {
        if (isClosingEmulator) {
            return
        }
        val currentDisplay = ContextCompat.getDisplayOrDefault(this)
        val secondaryDisplay = secondaryDisplaySelector.getSecondaryDisplay(this)
            .takeIf { externalDisplayMode == ExternalDisplayMode.MELON_DUAL_DS }

        val displays = deviceLayoutDisplayMapper.mapDisplaysToLayoutDisplays(currentDisplay, secondaryDisplay)
        viewModel.setConnectedDisplays(displays)

        showExternalDisplay(secondaryDisplay)
    }

    private fun dismissExternalPresentation() {
        presentation?.let { activePresentation ->
            runCatching { activePresentation.release() }
            runCatching { activePresentation.dismiss() }
        }
        presentation = null
    }

    private fun showExternalDisplay(secondaryDisplay: Display?) {
        if (isClosingEmulator) {
            return
        }
        if (presentation?.display?.displayId == secondaryDisplay?.displayId) {
            return
        }

        dismissExternalPresentation()

        if (secondaryDisplay != null) {
            presentation = ExternalPresentation(
                context = this,
                display = secondaryDisplay,
                frameRenderCoordinator = frameRenderCoordinator,
                excludeTouchScreenFromSystemGestures = excludeTouchScreenFromSystemGestures,
            ).apply {
                layoutView.apply {
                    setLayoutComponentViewBuilderFactory(RuntimeLayoutComponentViewBuilderFactory())
                    setFrontendInputHandler(frontendInputHandler)
                    setSystemInputHandler(melonTouchHandler)
                    viewModel.runtimeLayout.value?.let {
                        updateLayout(it)
                    }

                    setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, frontendInputHandler.fastForwardEnabled)
                    setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, isHoldRewinding)
                    setLayoutComponentToggleState(LayoutComponent.BUTTON_MICROPHONE_TOGGLE, frontendInputHandler.microphoneEnabled)
                    setConnectedControllersState(connectedControllerManager.controllersState.value)
                }

                updateRendererConfiguration(viewModel.runtimeRendererConfiguration.value)
                updateBackground(viewModel.secondaryScreenBackground.value)
                if (binding.viewLayoutControls.areScreensSwapped()) {
                    swapScreens()
                }
                if (activeOverlays.hasActiveOverlays()) {
                    setPauseOverlayVisibility(true)
                }

                show()
            }
            if (showBootAnimation.value) {
                showBootAnimationOnExternalDisplay()
            }
            scheduleStartupPresentationRefreshes()
        }
    }

    private fun showBootAnimationOnExternalDisplay() {
        presentation?.setInfoOverlayContent {
            com.storm3ds.emulator.ui.emulator.ui.Console3DBootOverlay(
                romReady = bootRomReady.value,
                statusText = bootStatus.value,
                onFinished = { presentation?.setInfoOverlayContent(null) },
            )
        }
    }

    private fun prepareBootExternalInfo(rom: Rom) {
        bootRom.value = rom
        bootBoxArtUrl.value = null
        val gameCode = if (rom.isInstalledDsiWareShortcut) {
            val titleId = rom.installedDsiWareTitleId ?: 0L
            val tLow = (titleId and 0xFFFFFFFFL).toInt()
            val b = byteArrayOf(
                (tLow ushr 24).toByte(),
                (tLow ushr 16).toByte(),
                (tLow ushr 8).toByte(),
                tLow.toByte()
            )
            String(b, java.nio.charset.StandardCharsets.ISO_8859_1).filter { it.isLetterOrDigit() }
        } else {
            rom.name.filter { it.isLetterOrDigit() }.take(4)
        }
        translatorManager.setCurrentGame(rom.name, gameCode, rom.retroAchievementsHash, rom.config.translatorSourceLang)
        lifecycleScope.launch {
            val url = if (settingsRepository.isRaCoverEnabled()) {
                runCatching { boxArtRepository.getBoxArtUrl(rom) }.getOrNull()
            } else null
            if (bootRom.value?.uri == rom.uri) {
                bootBoxArtUrl.value = url
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)

        val launchArgs = LaunchArgs.fromIntent(intent)
        // Invalid arguments. Ignore completely
        if (launchArgs == null)
            return

        if (viewModel.emulatorState.value.isRunning()) {
            viewModel.pauseEmulator(false)

            activeOverlays.addActiveOverlay(EmulatorOverlay.SWITCH_NEW_ROM_DIALOG)
            AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
                    .setTitle(getString(R.string.title_emulator_running))
                    .setMessage(getString(R.string.message_stop_emulation))
                    .setPositiveButton(R.string.ok) { _, _ ->
                        dismissActiveErrorDialogs()
                        lastDecryptPromptedRomUri = null
                        setIntent(intent)
                        viewModel.relaunchWithNewArgs(launchArgs)
                    }
                    .setNegativeButton(R.string.no) { dialog, _ ->
                        dialog.cancel()
                    }
                    .setOnDismissListener {
                        activeOverlays.removeActiveOverlay(EmulatorOverlay.SWITCH_NEW_ROM_DIALOG)
                    }
                    .setOnCancelListener {
                        viewModel.resumeEmulator()
                    }
                    .create().showImmersive()
        } else {
            dismissActiveErrorDialogs()
            lastDecryptPromptedRomUri = null
            setIntent(intent)
            viewModel.relaunchWithNewArgs(launchArgs)
        }
    }

    override fun onResume() {
        super.onResume()
        if (isTranslatorManagerInitialized) {
            translatorManager.onHostResume()
        }
        setupSustainedPerformanceMode()
        setupFpsCounter()
        setupResolutionHud()
        setupConsoleSkin()
        isExtendedPauseMenuState.value = settingsRepository.isExtendedPauseMenuEnabled()
        com.storm3ds.emulator.ui.common.views.ButtonThemeManager.init(this)
        binding.viewLayoutControls.invalidateInputControlViews()
        if (::nativeInputListener.isInitialized) {
            (nativeInputListener as? InputProcessor)?.refreshPreferences()
        }
        if (!activeOverlays.hasActiveOverlays() &&
            (!::frameRenderCoordinator.isInitialized ||
                frameRenderCoordinator !is com.storm3ds.emulator.ui.emulator.render.Storm3dsSurfaceRenderCoordinator)
        ) {
            choreographerFrameRenderer.startRendering()
        }
        startShaderDiagnosticsPolling()
        translatorManager.syncOverlaySettings()

        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        melonTouchHandler.turboMacrosEnabled = prefs.getBoolean("input_turbo_macros_enabled", false)
        melonTouchHandler.turboFrequencyHz = prefs.getString("input_turbo_frequency_hz", "15")?.toIntOrNull()?.coerceIn(1, 60) ?: 15
        if (!prefs.contains("input_gyro_aiming_enabled") && prefs.contains("pref_motion_gyro_enabled")) {
            val legacyGyro = prefs.getBoolean("pref_motion_gyro_enabled", false)
            prefs.edit().putBoolean("input_gyro_aiming_enabled", legacyGyro).remove("pref_motion_gyro_enabled").apply()
        }
        val gyroEnabled = prefs.getBoolean("input_gyro_aiming_enabled", false)
        val gyroMicEnabled = prefs.getBoolean("input_gyro_mic_enabled", false)
        val threeDParallaxActive = settingsRepository.getVulkan3dDepthMode() == com.storm3ds.emulator.nativebridge.NativeLibrary.StereoMode.GYRO_PARALLAX.nativeValue
        motionSensorManager.shakeMicEnabled = gyroMicEnabled
        motionSensorManager.threeDParallaxEnabled = threeDParallaxActive
        activeGyroActivationMode = prefs.getString("input_gyro_activation_mode", "always") ?: "always"
        melonTouchHandler.onShoulderButtonStateChanged = { key, pressed ->
            when (activeGyroActivationMode) {
                "hold_l" -> if (key == com.storm3ds.emulator.domain.model.Input.L) motionSensorManager.isAimButtonPressed = pressed
                "hold_r" -> if (key == com.storm3ds.emulator.domain.model.Input.R) motionSensorManager.isAimButtonPressed = pressed
                else -> Unit
            }
        }
        if (gyroEnabled) {
            val modeStr = prefs.getString("pref_motion_gyro_mode", "touch_aim")
            motionSensorManager.gyroMode = when (modeStr) {
                "dpad_steer" -> com.storm3ds.emulator.ui.emulator.input.MotionSensorManager.GyroMode.DPAD_STEER
                else -> com.storm3ds.emulator.ui.emulator.input.MotionSensorManager.GyroMode.TOUCH_AIM
            }
            val requireHold = activeGyroActivationMode == "hold_l" || activeGyroActivationMode == "hold_r"
            motionSensorManager.gyroAimButtonRequired = requireHold
            motionSensorManager.isAimButtonPressed = !requireHold
            val sensX = prefs.getInt("input_gyro_sensitivity_x", prefs.getInt("pref_motion_gyro_sensitivity_x", 125))
            val sensY = prefs.getInt("input_gyro_sensitivity_y", prefs.getInt("pref_motion_gyro_sensitivity_y", 125))
            motionSensorManager.gyroSensitivityX = sensX / 100f
            motionSensorManager.gyroSensitivityY = sensY / 100f
            motionSensorManager.invertX = prefs.getBoolean("input_gyro_invert_x", prefs.getBoolean("pref_motion_gyro_invert_x", false))
            motionSensorManager.invertY = prefs.getBoolean("input_gyro_invert_y", prefs.getBoolean("pref_motion_gyro_invert_y", false))
            val deadX = prefs.getInt("input_gyro_deadzone_x", 15)
            val deadY = prefs.getInt("input_gyro_deadzone_y", 15)
            motionSensorManager.deadzoneX = deadX / 1000f
            motionSensorManager.deadzoneY = deadY / 1000f
            motionSensorManager.startListening()
        } else {
            motionSensorManager.gyroMode = com.storm3ds.emulator.ui.emulator.input.MotionSensorManager.GyroMode.OFF
            motionSensorManager.gyroAimButtonRequired = false
            motionSensorManager.isAimButtonPressed = false
            if (gyroMicEnabled || threeDParallaxActive || motionSensorManager.pedometerAutoEnabled) {
                motionSensorManager.startListening()
            } else {
                motionSensorManager.stopListening()
            }
        }
        registerLowBatteryMonitor()

        tryResumeEmulatorIfReady()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        setupFullscreen()
    }

    private fun setupFullscreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        window.insetsControllerCompat?.let {
            it.hide(WindowInsetsCompat.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
        )
    }

    private fun setupSustainedPerformanceMode() {
        window.setSustainedPerformanceMode(viewModel.isSustainedPerformanceModeEnabled())
    }

    private fun setupFpsCounter() {
        val position = viewModel.getFpsCounterPosition()
        if (position == FpsCounterPosition.HIDDEN || !bootRomReady.value) {
            binding.textFps.isGone = true
        } else {
            val isSkin = isConsoleSkinActive()
            val newParams = ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.WRAP_CONTENT,
                ConstraintLayout.LayoutParams.WRAP_CONTENT
            )
            val density = resources.displayMetrics.density
            val topMarginVal = if (isSkin) (6 * density).toInt() else (6 * density).toInt()
            val bottomMarginVal = (6 * density).toInt()
            val sideMarginVal = (18 * density).toInt()

            when (position) {
                FpsCounterPosition.TOP_LEFT -> {
                    newParams.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.topMargin = topMarginVal
                    newParams.leftMargin = sideMarginVal
                }
                FpsCounterPosition.TOP_CENTER -> {
                    newParams.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.rightToRight = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.horizontalBias = 0.36f
                    newParams.topMargin = topMarginVal
                }
                FpsCounterPosition.TOP_RIGHT -> {
                    newParams.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.rightToRight = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.topMargin = topMarginVal
                    newParams.rightMargin = sideMarginVal
                }
                FpsCounterPosition.BOTTOM_LEFT -> {
                    newParams.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.bottomMargin = bottomMarginVal
                    newParams.leftMargin = sideMarginVal
                }
                FpsCounterPosition.BOTTOM_CENTER -> {
                    newParams.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.rightToRight = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.horizontalBias = 0.36f
                    newParams.bottomMargin = bottomMarginVal
                }
                FpsCounterPosition.BOTTOM_RIGHT -> {
                    newParams.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.rightToRight = ConstraintLayout.LayoutParams.PARENT_ID
                    newParams.bottomMargin = bottomMarginVal
                    newParams.rightMargin = sideMarginVal
                }
                FpsCounterPosition.HIDDEN -> { /* Do nothing here */ }
            }
            val showBg = PreferenceManager.getDefaultSharedPreferences(this).getBoolean("hud_show_background", true)
            if (showBg) {
                binding.textFps.setBackgroundResource(R.drawable.bg_resolution_hud)
            } else {
                binding.textFps.background = null
            }
            binding.textFps.layoutParams = newParams
            binding.textFps.elevation = 999f
            binding.textFps.bringToFront()
            binding.textFps.isVisible = true
        }
        setupResolutionHud()
    }

    private fun setupResolutionHud() {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val rendererPref = prefs.getString("video_renderer", "opengl") ?: "opengl"
        val fallbackRenderer = runCatching { VideoRenderer.valueOf(rendererPref.uppercase()) }.getOrDefault(VideoRenderer.OPENGL)
        cachedFallbackVideoRenderer = fallbackRenderer
        val renderer = currentRuntimeRendererConfiguration?.renderer ?: fallbackRenderer
        val configuredScale = currentRuntimeRendererConfiguration?.resolutionScaling
            ?: (prefs.getString("video_internal_resolution", "1")?.toIntOrNull() ?: 1)
        baseInternalResolutionScale = configuredScale.coerceIn(1, 16)
        if (liveDrsScale <= 1 || liveDrsScale > baseInternalResolutionScale) {
            liveDrsScale = if (renderer == VideoRenderer.SOFTWARE) 1 else baseInternalResolutionScale
        }
        drsLowFpsCounter = 0
        drsStableFpsCounter = 0

        val position = prefs.getString("resolution_hud_position", "hidden") ?: "hidden"
        cachedResolutionHudPosition = position
        if (position == "hidden" || !bootRomReady.value) {
            binding.textResolution.isGone = true
            return
        }

        updateResolutionHudText(fps = null)

        binding.textResolution.setOnClickListener {
            val drsStatus = if (viewModel.isDrsEnabled()) {
                if (liveDrsScale < baseInternalResolutionScale) {
                    getString(R.string.drs_hud_status_scaled, liveDrsScale, baseInternalResolutionScale)
                } else {
                    getString(R.string.drs_hud_status_active)
                }
            } else {
                getString(R.string.drs_hud_status_disabled)
            }
            val curFps = viewModel.currentFps.value ?: 60
            val frameTime = if (curFps > 0) String.format(java.util.Locale.US, "%.1f", 1000.0 / curFps) else "16.6"
            val scale = if (renderer == VideoRenderer.SOFTWARE) 1 else liveDrsScale
            val width = com.storm3ds.emulator.domain.model.ThreeDS.TOP_SCREEN_WIDTH * scale
            val height = com.storm3ds.emulator.domain.model.ThreeDS.TOP_SCREEN_HEIGHT * scale
            val rendererName = when (renderer) {
                VideoRenderer.SOFTWARE -> "Software"
                VideoRenderer.OPENGL -> "OpenGL"
                VideoRenderer.VULKAN -> "Vulkan"
                else -> "Compute"
            }

            android.widget.Toast.makeText(
                this,
                "$rendererName • ${width}x${height} (${scale}x)\n$curFps FPS ($frameTime ms)\n$drsStatus",
                android.widget.Toast.LENGTH_SHORT
            ).show()
        }

        val isSkin = isConsoleSkinActive()
        val density = resources.displayMetrics.density
        val topMarginVal = if (isSkin) (6 * density).toInt() else (6 * density).toInt()
        val bottomMarginVal = (6 * density).toInt()
        val sideMarginVal = (18 * density).toInt()

        val isFpsVisible = binding.textFps.isVisible && binding.textFps.text?.isNotEmpty() == true
        val fpsPos = viewModel.getFpsCounterPosition()

        val newParams = ConstraintLayout.LayoutParams(
            ConstraintLayout.LayoutParams.WRAP_CONTENT,
            ConstraintLayout.LayoutParams.WRAP_CONTENT
        )
        when (position) {
            "top_left" -> {
                newParams.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.topMargin = if (isFpsVisible && fpsPos == FpsCounterPosition.TOP_LEFT) (topMarginVal + 26 * density).toInt() else topMarginVal
                newParams.leftMargin = sideMarginVal
            }
            "top_center" -> {
                newParams.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.rightToRight = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.horizontalBias = 0.64f
                newParams.topMargin = topMarginVal
            }
            "top_right" -> {
                newParams.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.rightToRight = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.topMargin = if (isFpsVisible && fpsPos == FpsCounterPosition.TOP_RIGHT) (topMarginVal + 26 * density).toInt() else topMarginVal
                newParams.rightMargin = sideMarginVal
            }
            "bottom_left" -> {
                newParams.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.bottomMargin = if (isFpsVisible && fpsPos == FpsCounterPosition.BOTTOM_LEFT) (bottomMarginVal + 26 * density).toInt() else bottomMarginVal
                newParams.leftMargin = sideMarginVal
            }
            "bottom_center" -> {
                newParams.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.rightToRight = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.horizontalBias = 0.64f
                newParams.bottomMargin = bottomMarginVal
            }
            "bottom_right" -> {
                newParams.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.rightToRight = ConstraintLayout.LayoutParams.PARENT_ID
                newParams.bottomMargin = if (isFpsVisible && fpsPos == FpsCounterPosition.BOTTOM_RIGHT) (bottomMarginVal + 26 * density).toInt() else bottomMarginVal
                newParams.rightMargin = sideMarginVal
            }
            else -> {
                binding.textResolution.isGone = true
                return
            }
        }
        val showHudBg = defaultPrefs.getBoolean("hud_show_background", true)
        if (lastResHudBg != showHudBg) {
            lastResHudBg = showHudBg
            if (showHudBg) {
                binding.textResolution.setBackgroundResource(R.drawable.bg_resolution_hud)
            } else {
                binding.textResolution.background = null
            }
        }
        binding.textResolution.layoutParams = newParams
        if (!binding.textResolution.isVisible) {
            binding.textResolution.isVisible = true
            binding.textResolution.bringToFront()
        }
        binding.textResolution.elevation = 999f
    }

    private fun handleDrsAndHudUpdate(fps: Int?, snap: com.storm3ds.emulator.PerfStatsSnapshot? = null) {
        if (!bootRomReady.value) return
        val drsEnabled = viewModel.isDrsEnabled()
        val renderer = currentRuntimeRendererConfiguration?.renderer ?: viewModel.getConfiguredVideoRenderer()
        val supportsScaling = renderer != VideoRenderer.SOFTWARE
        val batteryCap = if (isLowBatteryPowerSaverActive) 2 else baseInternalResolutionScale
        val thermalCap = thermalScaleCap ?: baseInternalResolutionScale
        val effectiveMaxScale = minOf(baseInternalResolutionScale, batteryCap, thermalCap).coerceAtLeast(1)

        if (drsEnabled && supportsScaling && fps != null && fps > 0) {
            if (liveDrsScale > effectiveMaxScale) {
                liveDrsScale = effectiveMaxScale
                viewModel.updateRuntimeResolutionScaling(liveDrsScale)
            } else if (fps < 50) {
                drsStableFpsCounter = 0
                drsLowFpsCounter++
                if (drsLowFpsCounter >= 2) {
                    val currentStepIndex = drsScaleSteps.indexOfFirst { it <= liveDrsScale }.let { if (it == -1) 0 else it }
                    val nextLowerIndex = drsScaleSteps.indices.firstOrNull { it > currentStepIndex && drsScaleSteps[it] < liveDrsScale }
                    if (nextLowerIndex != null) {
                        liveDrsScale = drsScaleSteps[nextLowerIndex]
                        viewModel.updateRuntimeResolutionScaling(liveDrsScale)
                    }
                    drsLowFpsCounter = 0
                }
            } else if (fps >= 58) {
                drsLowFpsCounter = 0
                if (liveDrsScale < effectiveMaxScale) {
                    drsStableFpsCounter++
                    if (drsStableFpsCounter >= 4) {
                        val currentStepIndex = drsScaleSteps.indexOfFirst { it <= liveDrsScale }.let { if (it == -1) drsScaleSteps.lastIndex else it }
                        val nextHigherIndex = drsScaleSteps.indices.reversed().firstOrNull { it < currentStepIndex && drsScaleSteps[it] <= effectiveMaxScale }
                        if (nextHigherIndex != null) {
                            liveDrsScale = drsScaleSteps[nextHigherIndex]
                            viewModel.updateRuntimeResolutionScaling(liveDrsScale)
                        }
                        drsStableFpsCounter = 0
                    }
                } else {
                    drsStableFpsCounter = 0
                }
            } else {
                drsLowFpsCounter = 0
                drsStableFpsCounter = 0
            }
        } else if (!drsEnabled && liveDrsScale != effectiveMaxScale) {
            liveDrsScale = effectiveMaxScale
            viewModel.updateRuntimeResolutionScaling(liveDrsScale)
            drsLowFpsCounter = 0
            drsStableFpsCounter = 0
        }

        updateResolutionHudText(fps, snap)
    }

    private fun readBatteryTemperatureC(): Double? {
        return runCatching {
            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
            val tenths = intent.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            if (tenths == Int.MIN_VALUE || tenths <= 0) null else tenths / 10.0
        }.getOrNull()
    }

    private fun readProcessRssMb(): Long? {
        return runCatching {
            val line = java.io.File("/proc/self/statm").readText().trim()
            val pages = line.split(' ').getOrNull(1)?.toLongOrNull() ?: return@runCatching null
            val pageSize = android.system.Os.sysconf(android.system.OsConstants._SC_PAGESIZE)
            (pages * pageSize) / (1024L * 1024L)
        }.getOrNull() ?: runCatching {
            android.os.Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)
        }.getOrNull()
    }

    private fun readAvailableRamMb(): Long? {
        return runCatching {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager ?: return null
            val info = android.app.ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            info.availMem / (1024L * 1024L)
        }.getOrNull()
    }

    private fun buildPerfTelemetrySuffix(
        prefs: android.content.SharedPreferences,
        snap: com.storm3ds.emulator.PerfStatsSnapshot?,
        fps: Int?,
    ): String {
        val parts = mutableListOf<String>()
        if (prefs.getBoolean("hud_show_frame_time", true)) {
            val ms = when {
                snap != null && snap.frameTimeMs > 0.01 -> snap.frameTimeMs
                fps != null && fps > 0 -> 1000.0 / fps
                else -> 16.6
            }
            parts.add(String.format(java.util.Locale.US, "%.1fms", ms))
        }
        if (prefs.getBoolean("hud_show_speed", true) && snap != null && snap.emulationSpeedPercent > 0.5) {
            parts.add("${snap.emulationSpeedPercent.roundToInt()}%")
        }
        if (prefs.getBoolean("hud_show_battery_temp", false)) {
            readBatteryTemperatureC()?.let { temp ->
                parts.add(String.format(java.util.Locale.US, "%.1f°C", temp))
            }
        }
        val showAppRam = prefs.getBoolean("hud_show_app_ram", false)
        val showAvailRam = prefs.getBoolean("hud_show_available_ram", false)
        if (showAppRam && showAvailRam) {
            val appMb = readProcessRssMb()
            val availMb = readAvailableRamMb()
            if (appMb != null && availMb != null) {
                parts.add("${appMb}MB/${String.format(java.util.Locale.US, "%.1fGB", availMb / 1024.0)}")
            }
        } else if (showAppRam) {
            readProcessRssMb()?.let { parts.add("RAM ${it}MB") }
        } else if (showAvailRam) {
            readAvailableRamMb()?.let { parts.add(String.format(java.util.Locale.US, "Free %.1fGB", it / 1024.0)) }
        }
        return parts.joinToString(" • ")
    }

    private fun cycleNextLayout() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val defaultSet = setOf(
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.UNEVEN_LANDSCAPE.name,
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.EVEN_LANDSCAPE.name,
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.PROPORTIONAL_LANDSCAPE.name,
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.FULLSCREEN_LANDSCAPE.name,
        )
        val rawSelected = prefs.getStringSet("3ds_layouts_to_cycle", defaultSet) ?: defaultSet
        val orderedModes = listOf(
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.UNEVEN_LANDSCAPE,
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.EVEN_LANDSCAPE,
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.PROPORTIONAL_LANDSCAPE,
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.FULLSCREEN_LANDSCAPE,
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.EVEN_PORTRAIT_LOCKED,
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.AUTO_ROTATE,
        ).filter { it.name in rawSelected }
        val cycleList = if (orderedModes.isNotEmpty()) {
            orderedModes
        } else {
            listOf(
                com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.UNEVEN_LANDSCAPE,
                com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.EVEN_LANDSCAPE,
                com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.FULLSCREEN_LANDSCAPE,
            )
        }
        val currentIdx = cycleList.indexOf(currentScreenLayoutMode)
        val nextMode = cycleList[(currentIdx + 1) % cycleList.size]
        applyScreenLayoutMode(nextMode)
    }

    private fun updateResolutionHudText(fps: Int?, snap: com.storm3ds.emulator.PerfStatsSnapshot? = null) {
        val position = cachedResolutionHudPosition
        if (position == "hidden" || !bootRomReady.value) {
            if (!binding.textResolution.isGone) {
                binding.textResolution.isGone = true
            }
            lastResHudText = null
            return
        }

        val renderer = currentRuntimeRendererConfiguration?.renderer ?: cachedFallbackVideoRenderer

        val scale = if (renderer == VideoRenderer.SOFTWARE) 1 else liveDrsScale
        val rendererName = when (renderer) {
            VideoRenderer.SOFTWARE -> "Software"
            VideoRenderer.OPENGL -> "OpenGL"
            VideoRenderer.VULKAN -> "Vulkan"
            else -> "Compute"
        }
        val width = com.storm3ds.emulator.domain.model.ThreeDS.TOP_SCREEN_WIDTH * scale
        val height = com.storm3ds.emulator.domain.model.ThreeDS.TOP_SCREEN_HEIGHT * scale

        val telemetrySuffix = buildPerfTelemetrySuffix(defaultPrefs, snap, fps)
        val telemetryPart = if (telemetrySuffix.isNotEmpty()) " • $telemetrySuffix" else ""

        val drsPart = if (viewModel.isDrsEnabled() && renderer != VideoRenderer.SOFTWARE) {
            if (liveDrsScale < baseInternalResolutionScale) {
                " • DRS: ${liveDrsScale}x ⚡"
            } else {
                " • DRS: AUTO"
            }
        } else {
            ""
        }

        val nextText = "$rendererName | ${width}x${height} (${scale}x)$telemetryPart$drsPart"
        if (nextText != lastResHudText) {
            lastResHudText = nextText
            binding.textResolution.text = nextText
        }
        if (!binding.textResolution.isVisible) {
            binding.textResolution.isVisible = true
        }
    }

    private var instantiatedLayoutIsLandscape: Boolean? = null

    private fun setupSoftInput(layoutConfiguration: RuntimeInputLayoutConfiguration?) {
        if (layoutConfiguration != null) {
            lastKnownGoodTopRect = null
            lastKnownGoodBottomRect = null
            setLayoutOrientation(layoutConfiguration.layoutOrientation)
            with(binding.viewLayoutControls) {
                instantiateLayout(layoutConfiguration, LayoutTarget.MAIN_SCREEN)
                setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, frontendInputHandler.fastForwardEnabled)
                setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, isHoldRewinding)
                setLayoutComponentToggleState(LayoutComponent.BUTTON_MICROPHONE_TOGGLE, frontendInputHandler.microphoneEnabled)
            }
            instantiatedLayoutIsLandscape = when (layoutConfiguration.layoutOrientation) {
                com.storm3ds.emulator.domain.model.layout.LayoutConfiguration.LayoutOrientation.PORTRAIT -> false
                com.storm3ds.emulator.domain.model.layout.LayoutConfiguration.LayoutOrientation.LANDSCAPE -> true
                com.storm3ds.emulator.domain.model.layout.LayoutConfiguration.LayoutOrientation.FOLLOW_SYSTEM ->
                    resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            }
            presentation?.apply {
                updateLayout(layoutConfiguration)
                layoutView.setLayoutComponentToggleState(LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE, frontendInputHandler.fastForwardEnabled)
                layoutView.setLayoutComponentToggleState(LayoutComponent.BUTTON_REWIND, isHoldRewinding)
                layoutView.setLayoutComponentToggleState(LayoutComponent.BUTTON_MICROPHONE_TOGGLE, frontendInputHandler.microphoneEnabled)
            }

            val isSkin = isConsoleSkinActive()
            val shiftPx = (14f * resources.displayMetrics.density).toInt()
            binding.viewLayoutControls.applyConsoleSkinButtonShift(isSkin, shiftPx)
            isSoftInputLayoutInstantiated = hasInstantiatedScreenViews()
            hasResolvedScreenAreasAfterSoftInput = false

            handler.post {
                if (isDestroyed || isClosingEmulator) {
                    return@post
                }
                applyDualScreenPresetSwapState()
                updateRendererScreenAreas()
                presentation?.updateRendererScreenAreas()
                binding.viewLayoutControls.applyConsoleSkinButtonShift(isSkin, shiftPx)
                scheduleStartupPresentationRefreshes()
            }
        } else {
            instantiatedLayoutIsLandscape = null
            isSoftInputLayoutInstantiated = false
            hasResolvedScreenAreasAfterSoftInput = false
            binding.viewLayoutControls.destroyLayout()
            binding.viewLayoutControls.clearComposeOverlay()
            presentation?.layoutView?.destroyLayout()
            if (consoleSkinEnabledState.value || bezelEnabledState.value) {
                binding.layoutConsoleSkin.visibility = View.INVISIBLE
            }
        }
    }

    private fun applyDualScreenPresetSwapState(preset: DualScreenPreset = viewModel.dualScreenPreset.value) {
        if (preset == DualScreenPreset.OFF || presentation == null) {
            return
        }

        val desiredInternalScreen = when (preset) {
            DualScreenPreset.INTERNAL_TOP_EXTERNAL_BOTTOM -> LayoutComponent.TOP_SCREEN
            DualScreenPreset.INTERNAL_BOTTOM_EXTERNAL_TOP -> LayoutComponent.BOTTOM_SCREEN
            DualScreenPreset.OFF -> return
        }

        val baselineInternalScreen = getBaselineInternalScreenComponent() ?: return
        val shouldSwap = baselineInternalScreen != desiredInternalScreen

        if (binding.viewLayoutControls.areScreensSwapped() != shouldSwap) {
            binding.viewLayoutControls.swapScreens()
        }
        presentation?.layoutView?.let { layoutView ->
            if (layoutView.areScreensSwapped() != shouldSwap) {
                layoutView.swapScreens()
            }
        }
    }

    private fun getBaselineInternalScreenComponent(): LayoutComponent? {
        val hasTop = binding.viewLayoutControls.getLayoutComponentView(LayoutComponent.TOP_SCREEN) != null
        val hasBottom = binding.viewLayoutControls.getLayoutComponentView(LayoutComponent.BOTTOM_SCREEN) != null
        return when {
            hasTop && !hasBottom -> LayoutComponent.TOP_SCREEN
            hasBottom && !hasTop -> LayoutComponent.BOTTOM_SCREEN
            hasTop -> LayoutComponent.TOP_SCREEN
            hasBottom -> LayoutComponent.BOTTOM_SCREEN
            else -> null
        }
    }

    private fun swapScreen() {
        binding.viewLayoutControls.swapScreens()
        presentation?.swapScreens()

        updateRendererScreenAreas()
        scheduleStartupPresentationRefreshes()

        try {
            window.decorView.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        } catch (_: Throwable) {
        }

        val isSwapped = binding.viewLayoutControls.areScreensSwapped()
        val text = if (isSwapped) getString(R.string.toast_screens_swapped) else getString(R.string.toast_screens_restored)
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
    }

    private var isRotationLocked = false

    private fun isScreenViewLocked(): Boolean {
        return settingsRepository.isScreenViewLocked()
    }

    private fun toggleScreenViewLock() {
        val next = !isScreenViewLocked()
        settingsRepository.setScreenViewLocked(next)
        if (next) {
            applyOrientationOrRespectGlobalLock(
                if (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                },
                lockRotation = true,
            )
            Toast.makeText(this, R.string.screen_view_locked_toast, Toast.LENGTH_SHORT).show()
        } else {
            applyOrientationOrRespectGlobalLock(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, lockRotation = false)
            Toast.makeText(this, R.string.screen_view_unlocked_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyOrientationOrRespectGlobalLock(desiredOrientation: Int, lockRotation: Boolean) {
        if (com.storm3ds.emulator.ui.theme.AppOrientationManager.isLocked(this)) {
            isRotationLocked = true
            com.storm3ds.emulator.ui.theme.AppOrientationManager.applyToActivity(this)
        } else {
            isRotationLocked = lockRotation
            requestedOrientation = desiredOrientation
        }
    }

    private fun toggleRotationLock() {
        if (isScreenViewLocked()) {
            Toast.makeText(this, R.string.screen_view_locked_blocked_toast, Toast.LENGTH_SHORT).show()
            return
        }
        if (com.storm3ds.emulator.ui.theme.AppOrientationManager.isLocked(this)) {
            isRotationLocked = true
            com.storm3ds.emulator.ui.theme.AppOrientationManager.applyToActivity(this)
            Toast.makeText(this, getString(R.string.toast_rotation_locked), Toast.LENGTH_SHORT).show()
            return
        }
        isRotationLocked = !isRotationLocked
        if (isRotationLocked) {
            val currentOrientation = resources.configuration.orientation
            requestedOrientation = if (currentOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            }
            Toast.makeText(this, getString(R.string.toast_rotation_locked), Toast.LENGTH_SHORT).show()
        } else {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            Toast.makeText(this, getString(R.string.toast_rotation_unlocked), Toast.LENGTH_SHORT).show()
        }
    }

    private fun customTouchPrefKey(isLandscape: Boolean): String =
        if (isLandscape) "3ds_custom_touch_landscape_rects" else "3ds_custom_touch_portrait_rects"

    private fun customTouchActivePrefKey(isLandscape: Boolean): String =
        if (isLandscape) "3ds_custom_touch_active_landscape" else "3ds_custom_touch_active_portrait"

    private fun saveCustomTouchRects(isLandscape: Boolean, surfaceW: Int, surfaceH: Int, top: Rect, bottom: Rect) {
        val sw = surfaceW.coerceAtLeast(1).toFloat()
        val sh = surfaceH.coerceAtLeast(1).toFloat()
        val payload = listOf(
            top.x / sw, top.y / sh, top.width / sw, top.height / sh,
            bottom.x / sw, bottom.y / sh, bottom.width / sw, bottom.height / sh,
        ).joinToString(",") { String.format(java.util.Locale.ROOT, "%.5f", it) }
        defaultPrefs.edit()
            .putString(customTouchPrefKey(isLandscape), payload)
            .putBoolean(customTouchActivePrefKey(isLandscape), true)
            .apply()
    }

    private fun loadCustomTouchRects(isLandscape: Boolean, surfaceW: Int, surfaceH: Int): Pair<Rect, Rect>? {
        val raw = defaultPrefs.getString(customTouchPrefKey(isLandscape), null) ?: return null
        val vals = raw.split(",").mapNotNull { it.toFloatOrNull() }
        if (vals.size != 8) return null
        val minW = 96.coerceAtMost(surfaceW.coerceAtLeast(1))
        val minH = 72.coerceAtMost(surfaceH.coerceAtLeast(1))
        fun decode(off: Int): Rect {
            val w = (vals[off + 2] * surfaceW).roundToInt().coerceIn(minW, surfaceW.coerceAtLeast(minW))
            val h = (vals[off + 3] * surfaceH).roundToInt().coerceIn(minH, surfaceH.coerceAtLeast(minH))
            val x = (vals[off] * surfaceW).roundToInt().coerceIn(0, (surfaceW - w).coerceAtLeast(0))
            val y = (vals[off + 1] * surfaceH).roundToInt().coerceIn(0, (surfaceH - h).coerceAtLeast(0))
            return Rect(x, y, w, h)
        }
        return decode(0) to decode(4)
    }

    private fun computeDefaultEditorScreenRects(surfaceW: Int, surfaceH: Int, isLandscape: Boolean): Pair<Rect, Rect> {
        val topAspect = com.storm3ds.emulator.domain.model.ThreeDS.TOP_SCREEN_ASPECT_RATIO
        val botAspect = com.storm3ds.emulator.domain.model.ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO
        val density = resources.displayMetrics.density
        if (isLandscape) {
            val pad = (16f * density).roundToInt()
            val gap = (12f * density).roundToInt()
            val availW = (surfaceW - pad * 2 - gap).coerceAtLeast(200)
            val availH = (surfaceH - pad * 2).coerceAtLeast(140)
            var h = (availW / (topAspect + botAspect)).toInt().coerceAtMost(availH)
            val topW = (h * topAspect).toInt()
            val botW = (h * botAspect).toInt()
            val totalW = topW + gap + botW
            val startX = ((surfaceW - totalW) / 2).coerceAtLeast(0)
            val startY = ((surfaceH - h) / 2).coerceAtLeast(0)
            return Rect(startX, startY, topW, h) to Rect(startX + topW + gap, startY, botW, h)
        } else {
            val pad = (12f * density).roundToInt()
            val gap = (16f * density).roundToInt()
            val availW = (surfaceW - pad * 2).coerceAtLeast(160)
            var topH = (availW / topAspect).toInt()
            var topW = availW
            var botH = (availW / botAspect).toInt()
            var botW = (botH * botAspect).toInt()
            val maxSumH = (surfaceH * 0.72f).roundToInt() - gap
            if (topH + botH > maxSumH && maxSumH > 120) {
                val scale = maxSumH.toFloat() / (topH + botH).coerceAtLeast(1)
                topH = (topH * scale).roundToInt().coerceAtLeast(80)
                topW = (topH * topAspect).roundToInt().coerceAtMost(availW)
                botH = (botH * scale).roundToInt().coerceAtLeast(72)
                botW = (botH * botAspect).roundToInt().coerceAtMost(availW)
            }
            val topX = ((surfaceW - topW) / 2).coerceAtLeast(0)
            val topY = (28f * density).roundToInt().coerceAtMost((surfaceH - topH - botH - gap).coerceAtLeast(0))
            val botX = ((surfaceW - botW) / 2).coerceAtLeast(0)
            val botY = (topY + topH + gap).coerceIn(0, (surfaceH - botH).coerceAtLeast(0))
            return Rect(topX, topY, topW, topH) to Rect(botX, botY, botW, botH)
        }
    }

    private fun openInteractiveScreenEditor() {
        val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val (surfaceW, surfaceH) = resolveActiveMainSurfaceSize()
        val currentAreas = resolveMainScreenPresentationAreas()
        customTouchBackupMode = currentScreenLayoutMode
        customTouchBackupTopRect = customTouchLiveTopRect
        customTouchBackupBottomRect = customTouchLiveBottomRect

        val saved = loadCustomTouchRects(isLand, surfaceW, surfaceH)
        val defaults = computeDefaultEditorScreenRects(surfaceW, surfaceH, isLand)
        val initTop = saved?.first
            ?: currentAreas.topScreenRect?.takeIf { it.width >= 60 && it.height >= 40 }
            ?: defaults.first
        val initBottom = saved?.second
            ?: currentAreas.bottomScreenRect?.takeIf { it.width >= 60 && it.height >= 40 }
            ?: defaults.second

        customTouchEditorInitialTopRect = initTop
        customTouchEditorInitialBottomRect = initBottom
        customTouchLiveTopRect = initTop
        customTouchLiveBottomRect = initBottom
        currentScreenLayoutMode = com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.CUSTOM_TOUCH

        activeOverlays.removeActiveOverlay(EmulatorOverlay.SCREEN_LAYOUT_DIALOG)
        showScreenLayoutDialog.value = false
        activeOverlays.addActiveOverlay(EmulatorOverlay.INTERACTIVE_SCREEN_EDITOR)
        showInteractiveScreenEditor.value = true
        binding.viewLayoutControls.visibility = View.INVISIBLE
        updateRendererScreenAreas()
        requestOverlayHostFocus()
    }

    private fun cancelInteractiveScreenEditor() {
        currentScreenLayoutMode = customTouchBackupMode
        customTouchLiveTopRect = customTouchBackupTopRect
        customTouchLiveBottomRect = customTouchBackupBottomRect
        activeOverlays.removeActiveOverlay(EmulatorOverlay.INTERACTIVE_SCREEN_EDITOR)
        showInteractiveScreenEditor.value = false
        if (!showBootAnimation.value) {
            binding.viewLayoutControls.visibility = View.VISIBLE
        }
        updateRendererScreenAreas()
        reopenPauseMenu()
    }

    private fun finishInteractiveScreenEditor(topRect: Rect, bottomRect: Rect) {
        val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val (surfaceW, surfaceH) = resolveActiveMainSurfaceSize()
        saveCustomTouchRects(isLand, surfaceW, surfaceH, topRect, bottomRect)
        customTouchLiveTopRect = topRect
        customTouchLiveBottomRect = bottomRect
        currentScreenLayoutMode = com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.CUSTOM_TOUCH
        activeOverlays.removeActiveOverlay(EmulatorOverlay.INTERACTIVE_SCREEN_EDITOR)
        showInteractiveScreenEditor.value = false
        if (!showBootAnimation.value) {
            binding.viewLayoutControls.visibility = View.VISIBLE
        }
        Toast.makeText(this, R.string.screen_editor_saved_toast, Toast.LENGTH_SHORT).show()
        updateRendererScreenAreas()
        scheduleStartupPresentationRefreshes()
        resumeGameDirectly()
    }

    private fun applyScreenLayoutMode(mode: com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode) {
        if (isScreenViewLocked() &&
            mode != com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.CUSTOM_TOUCH &&
            mode != com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.OPEN_LAYOUT_EDITOR
        ) {
            Toast.makeText(this, R.string.screen_view_locked_blocked_toast, Toast.LENGTH_SHORT).show()
            return
        }
        if (mode == com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.CUSTOM_TOUCH) {
            openInteractiveScreenEditor()
            return
        }
        if (mode == com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.OPEN_LAYOUT_EDITOR) {
            val activeLayoutId = viewModel.getActiveLayoutId()
            val intent = Intent(this, com.storm3ds.emulator.ui.layouteditor.LayoutEditorActivity::class.java).apply {
                putExtra(com.storm3ds.emulator.ui.layouteditor.LayoutEditorActivity.KEY_LAYOUT_ID, activeLayoutId.toString())
            }
            startActivity(intent)
            return
        }
        val isLand = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        defaultPrefs.edit().putBoolean(customTouchActivePrefKey(isLand), false).apply()
        customTouchLiveTopRect = null
        customTouchLiveBottomRect = null
        currentScreenLayoutMode = mode
        when (mode) {
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.EVEN_LANDSCAPE -> {
                applyOrientationOrRespectGlobalLock(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, lockRotation = true)
                Toast.makeText(this, getString(R.string.toast_layout_applied, getString(R.string.layout_even_landscape)), Toast.LENGTH_SHORT).show()
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.UNEVEN_LANDSCAPE -> {
                applyOrientationOrRespectGlobalLock(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, lockRotation = true)
                Toast.makeText(this, getString(R.string.toast_layout_applied, getString(R.string.layout_uneven_landscape)), Toast.LENGTH_SHORT).show()
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.EVEN_PORTRAIT_LOCKED -> {
                applyOrientationOrRespectGlobalLock(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, lockRotation = true)
                Toast.makeText(this, getString(R.string.toast_layout_applied, getString(R.string.layout_even_portrait_locked)), Toast.LENGTH_SHORT).show()
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.PROPORTIONAL_LANDSCAPE -> {
                applyOrientationOrRespectGlobalLock(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, lockRotation = true)
                Toast.makeText(this, getString(R.string.toast_layout_applied, getString(R.string.layout_proportional_landscape)), Toast.LENGTH_SHORT).show()
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.FULLSCREEN_LANDSCAPE -> {
                applyOrientationOrRespectGlobalLock(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, lockRotation = true)
                Toast.makeText(this, getString(R.string.toast_layout_applied, getString(R.string.layout_fullscreen_landscape)), Toast.LENGTH_SHORT).show()
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.AUTO_ROTATE -> {
                applyOrientationOrRespectGlobalLock(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, lockRotation = false)
                Toast.makeText(this, getString(R.string.toast_layout_applied, getString(R.string.layout_auto_rotate)), Toast.LENGTH_SHORT).show()
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.CUSTOM_TOUCH,
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.OPEN_LAYOUT_EDITOR -> return
        }

        updateRendererScreenAreas()
        scheduleStartupPresentationRefreshes()
    }

    private fun updateRendererScreenAreas() {
        if (isClosingEmulator || isFrameRenderCoordinatorStopped) {
            return
        }
        val areas = resolveMainScreenPresentationAreas()
        val surfSize = resolveActiveMainSurfaceSize()
        consoleSkinSurfaceSizeState.value = surfSize
        consoleSkinAreasState.value = areas
        val hasRealScreens = isSoftInputLayoutInstantiated && hasInstantiatedScreenViews()
        if (hasRealScreens && (areas.topScreenRect != null || areas.bottomScreenRect != null || areas.hybridTopScreenRect != null)) {
            hasResolvedScreenAreasAfterSoftInput = true
            val frameOverlayActive = consoleSkinEnabledState.value || bezelEnabledState.value
            if (frameOverlayActive && binding.layoutConsoleSkin.visibility != View.VISIBLE) {
                binding.layoutConsoleSkin.visibility = View.VISIBLE
                binding.layoutConsoleSkin.requestLayout()
                binding.layoutConsoleSkin.invalidate()
            }
        }
        translatorManager.updateScreenRects(
            areas.topScreenRect,
            areas.bottomScreenRect,
            surfSize.first,
            surfSize.second,
        )
        if (areas.hybridTopScreenRect != null && areas.hybridBottomScreenRect != null) {
            val hRect = Rect(
                areas.hybridTopScreenRect.x,
                areas.hybridTopScreenRect.y,
                areas.hybridTopScreenRect.width,
                areas.hybridTopScreenRect.height + areas.hybridBottomScreenRect.height
            )
            binding.viewLayoutControls.updateComponentRect(LayoutComponent.HYBRID_SCREEN, hRect)
        }
        updateOpenGlRetroArchFilterConfiguration(currentRuntimeRendererConfiguration)
        mainScreenRenderer.updateScreenAreas(
            areas.topScreenRect,
            areas.bottomScreenRect,
            areas.topAlpha,
            areas.bottomAlpha,
            areas.topOnTop,
            areas.bottomOnTop,
            areas.hybridTopScreenRect,
            areas.hybridBottomScreenRect,
            areas.hybridAlpha,
            areas.hybridOnTop,
        )
        frameRenderCoordinator.updateSurfacePresentation(
            binding.surfaceMain,
            buildVulkanPresentationConfig(
                topScreenRect = areas.topScreenRect,
                bottomScreenRect = areas.bottomScreenRect,
                topAlpha = areas.topAlpha,
                bottomAlpha = areas.bottomAlpha,
                topOnTop = areas.topOnTop,
                bottomOnTop = areas.bottomOnTop,
                hybridTopScreenRect = areas.hybridTopScreenRect,
                hybridBottomScreenRect = areas.hybridBottomScreenRect,
                hybridAlpha = areas.hybridAlpha,
                hybridOnTop = areas.hybridOnTop,
            ),
            currentMainScreenBackground,
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && window?.decorView?.isAttachedToWindow == true) {
            val touchScreenArea = if (excludeTouchScreenFromSystemGestures) {
                listOfNotNull(areas.bottomScreenRect, areas.hybridBottomScreenRect).map {
                    android.graphics.Rect(it.x, it.y, it.right, it.bottom)
                }
            } else null
            window?.systemGestureExclusionRects = touchScreenArea.orEmpty()
        }
    }

    private fun resolveActiveMainSurfaceSize(): Pair<Int, Int> {
        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val (surfW, surfH) = binding.surfaceMain.getCurrentSurfaceSize()
        val rawW = when {
            surfW > 0 -> surfW
            binding.surfaceMain.width > 0 -> binding.surfaceMain.width
            binding.viewLayoutControls.width > 0 -> binding.viewLayoutControls.width
            else -> resources.displayMetrics.widthPixels
        }
        val rawH = when {
            surfH > 0 -> surfH
            binding.surfaceMain.height > 0 -> binding.surfaceMain.height
            binding.viewLayoutControls.height > 0 -> binding.viewLayoutControls.height
            else -> resources.displayMetrics.heightPixels
        }
        val realW = if (isLandscape) maxOf(rawW, rawH) else minOf(rawW, rawH)
        val realH = if (isLandscape) minOf(rawW, rawH) else maxOf(rawW, rawH)
        return realW to realH
    }

    private fun isRectValidForSurface(rect: Rect?, surfaceW: Int, surfaceH: Int): Boolean {
        if (rect == null || rect.width <= 0 || rect.height <= 0) return false
        if (surfaceW <= 0 || surfaceH <= 0) return true
        val tolerance = 8
        return rect.x >= -tolerance &&
            rect.y >= -tolerance &&
            rect.right <= surfaceW + tolerance &&
            rect.bottom <= surfaceH + tolerance
    }

    private fun resolveMainScreenPresentationAreas(): ScreenPresentationAreas {
        val areScreensSwapped = binding.viewLayoutControls.areScreensSwapped()
        val topView = binding.viewLayoutControls.getLayoutComponentView(LayoutComponent.TOP_SCREEN)
        val bottomView = binding.viewLayoutControls.getLayoutComponentView(LayoutComponent.BOTTOM_SCREEN)
        val hybridView = binding.viewLayoutControls.getLayoutComponentView(LayoutComponent.HYBRID_SCREEN)
        val isVbRunning = (viewModel.emulatorState.value as? EmulatorState.RunningRom)?.rom?.isVirtualBoy == true ||
            com.storm3ds.emulator.MelonEmulator.currentRomIsVirtualBoy()
        val isExplicitScreenLayoutMode = currentScreenLayoutMode != null &&
            currentScreenLayoutMode != com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.AUTO_ROTATE &&
            currentScreenLayoutMode != com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.OPEN_LAYOUT_EDITOR
        val (hybridTopRect, hybridBottomRect) = if (isExplicitScreenLayoutMode || isVbRunning) {
            null to null
        } else {
            hybridView?.let { splitHybridScreenRect(it.getRect()) } ?: (null to null)
        }

        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val (surfaceW, surfaceH) = resolveActiveMainSurfaceSize()

        var topRect: Rect? = null
        var bottomRect: Rect? = null
        var topAlpha = topView?.baseAlpha ?: 1f
        var bottomAlpha = bottomView?.baseAlpha ?: 1f
        var usedFallbackForStaleOrientation = false

        val densityPx = resources.displayMetrics.density
        val leftRailPx = if (isLandscape && surfaceW >= (520f * densityPx).roundToInt()) (124f * densityPx).roundToInt() else 0
        val rightRailPx = if (isLandscape && surfaceW >= (520f * densityPx).roundToInt()) (132f * densityPx).roundToInt() else 0
        val topReservePx = if (isLandscape) (42f * densityPx).roundToInt() else 0
        val bottomReservePx = if (isLandscape) (40f * densityPx).roundToInt() else 0
        val centerAreaW = (surfaceW - leftRailPx - rightRailPx).coerceAtLeast((240f * densityPx).roundToInt())

        val effectiveMode = if (showInteractiveScreenEditor.value ||
            (currentScreenLayoutMode == null && defaultPrefs.getBoolean(customTouchActivePrefKey(isLandscape), false))
        ) {
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.CUSTOM_TOUCH
        } else {
            currentScreenLayoutMode
        }

        if (isVbRunning) {
            val vbAspect = com.storm3ds.emulator.domain.model.ThreeDS.VB_SCREEN_ASPECT_RATIO
            val layoutMatchesOrientation = instantiatedLayoutIsLandscape == null || instantiatedLayoutIsLandscape == isLandscape
            val candidateTop = (topView?.initialRect ?: topView?.getRect())?.takeIf {
                it.width > 0 && it.height > 0 && layoutMatchesOrientation && isRectValidForSurface(it, surfaceW, surfaceH)
            }
            val vbRect = when (effectiveMode) {
                com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.FULLSCREEN_LANDSCAPE -> Rect(0, 0, surfaceW.coerceAtLeast(1), surfaceH.coerceAtLeast(1))
                com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.CUSTOM_TOUCH -> {
                    val raw = if (showInteractiveScreenEditor.value && customTouchLiveTopRect != null) {
                        customTouchLiveTopRect!!
                    } else {
                        candidateTop ?: loadCustomTouchRects(isLandscape, surfaceW, surfaceH)?.first
                    }
                    if (raw != null && raw.width > 0 && raw.height > 0) {
                        val w = raw.width.coerceIn(96.coerceAtMost(surfaceW), surfaceW.coerceAtLeast(1))
                        val h = raw.height.coerceIn(60.coerceAtMost(surfaceH), surfaceH.coerceAtLeast(1))
                        Rect(raw.x.coerceIn(0, (surfaceW - w).coerceAtLeast(0)), raw.y.coerceIn(0, (surfaceH - h).coerceAtLeast(0)), w, h)
                    } else {
                        null
                    }
                }
                else -> candidateTop
            } ?: run {
                if (isLandscape) {
                    val availH = (surfaceH - topReservePx - bottomReservePx).coerceAtLeast((surfaceH * 0.66f).roundToInt())
                    var sH = availH
                    var sW = (sH * vbAspect).toInt()
                    if (sW > centerAreaW) {
                        sW = centerAreaW
                        sH = (sW / vbAspect).toInt().coerceAtLeast(60)
                    }
                    Rect(leftRailPx + ((centerAreaW - sW) / 2).coerceAtLeast(0), topReservePx + ((availH - sH) / 2).coerceAtLeast(0), sW, sH)
                } else {
                    val isSkin = isConsoleSkinActive()
                    val sideInset = if (isSkin) (16f * densityPx).roundToInt() else (10f * densityPx).roundToInt()
                    val topInset = if (isSkin) (28f * densityPx).roundToInt() else (8f * densityPx).roundToInt()
                    val minDeckPx = ((if (isSkin) 328f else 312f) * densityPx).roundToInt()
                    val availW = (surfaceW - 2 * sideInset).coerceAtLeast(120)
                    val maxH = (surfaceH - topInset - minDeckPx).coerceAtLeast((surfaceH * 0.34f).roundToInt())
                    var sW = availW
                    var sH = (sW / vbAspect).toInt()
                    if (sH > maxH) {
                        sH = maxH.coerceAtLeast(60)
                        sW = (sH * vbAspect).toInt().coerceAtMost(availW)
                    }
                    Rect(sideInset + ((availW - sW) / 2).coerceAtLeast(0), topInset, sW, sH)
                }
            }
            binding.viewLayoutControls.updateComponentRect(LayoutComponent.TOP_SCREEN, vbRect)
            binding.viewLayoutControls.updateComponentRect(LayoutComponent.BOTTOM_SCREEN, Rect(0, 0, 0, 0))
            lastKnownGoodTopRect = vbRect
            lastKnownGoodBottomRect = null
            return ScreenPresentationAreas(
                topScreenRect = vbRect,
                bottomScreenRect = null,
                topAlpha = topView?.baseAlpha ?: 1f,
                bottomAlpha = 0f,
                topOnTop = topView?.onTop ?: false,
                bottomOnTop = false,
                hybridTopScreenRect = null,
                hybridBottomScreenRect = null,
                hybridAlpha = 0f,
                hybridOnTop = false,
            )
        }

        when (effectiveMode) {
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.CUSTOM_TOUCH -> {
                val pair = (if (showInteractiveScreenEditor.value && customTouchLiveTopRect != null && customTouchLiveBottomRect != null) {
                    customTouchLiveTopRect!! to customTouchLiveBottomRect!!
                } else {
                    loadCustomTouchRects(isLandscape, surfaceW, surfaceH)
                        ?: computeDefaultEditorScreenRects(surfaceW, surfaceH, isLandscape)
                })
                val rawT = pair.first
                val rawB = pair.second
                val tW = rawT.width.coerceIn(96.coerceAtMost(surfaceW), surfaceW.coerceAtLeast(1))
                val tH = rawT.height.coerceIn(72.coerceAtMost(surfaceH), surfaceH.coerceAtLeast(1))
                val clampedTop = Rect(rawT.x.coerceIn(0, (surfaceW - tW).coerceAtLeast(0)), rawT.y.coerceIn(0, (surfaceH - tH).coerceAtLeast(0)), tW, tH)
                val bW = rawB.width.coerceIn(96.coerceAtMost(surfaceW), surfaceW.coerceAtLeast(1))
                val bH = rawB.height.coerceIn(72.coerceAtMost(surfaceH), surfaceH.coerceAtLeast(1))
                val clampedBot = Rect(rawB.x.coerceIn(0, (surfaceW - bW).coerceAtLeast(0)), rawB.y.coerceIn(0, (surfaceH - bH).coerceAtLeast(0)), bW, bH)
                if (areScreensSwapped) {
                    topRect = clampedBot
                    bottomRect = clampedTop
                    topAlpha = bottomView?.baseAlpha ?: 1f
                    bottomAlpha = topView?.baseAlpha ?: 1f
                } else {
                    topRect = clampedTop
                    bottomRect = clampedBot
                    topAlpha = topView?.baseAlpha ?: 1f
                    bottomAlpha = bottomView?.baseAlpha ?: 1f
                }
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.TOP_SCREEN, clampedTop)
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.BOTTOM_SCREEN, clampedBot)
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.EVEN_LANDSCAPE -> {
                val (first, second) = com.storm3ds.emulator.impl.layout.DefaultLayoutProvider.computeLandscapeStackedScreenRects(
                    width = surfaceW,
                    height = surfaceH,
                    insets = com.storm3ds.emulator.domain.model.layout.Insets(0, 0, 0, 0),
                    leftRail = leftRailPx,
                    rightRail = rightRailPx,
                    dpFn = { (it * densityPx).toInt() },
                )
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.TOP_SCREEN, first)
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.BOTTOM_SCREEN, second)
                topRect = if (areScreensSwapped) second else first
                bottomRect = if (areScreensSwapped) first else second
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.UNEVEN_LANDSCAPE -> {
                if (isLandscape) {
                    val availH = (surfaceH - topReservePx - (8f * densityPx).roundToInt()).coerceAtLeast((surfaceH * 0.72f).roundToInt())
                    val gapPx = (8f * densityPx).roundToInt()
                    var mainW = (availH * com.storm3ds.emulator.domain.model.consoleAspectRatio).toInt()
                    var mainH = availH
                    val maxMainW = (centerAreaW * 0.64f).toInt()
                    if (mainW > maxMainW) {
                        mainW = maxMainW
                        mainH = (mainW / com.storm3ds.emulator.domain.model.consoleAspectRatio).toInt()
                    }
                    val subAspect = if (areScreensSwapped) com.storm3ds.emulator.domain.model.ThreeDS.TOP_SCREEN_ASPECT_RATIO else com.storm3ds.emulator.domain.model.ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO
                    val subMaxW = (centerAreaW - mainW - gapPx).coerceAtLeast((84f * densityPx).roundToInt())
                    val desiredSubW = (mainH * 0.62f * subAspect).toInt().coerceAtLeast((84f * densityPx).roundToInt())
                    val subW = subMaxW.coerceAtMost(desiredSubW)
                    val subH = (subW / subAspect).toInt().coerceAtMost((availH - (40f * densityPx).roundToInt()).coerceAtLeast(60))

                    val combinedW = mainW + gapPx + subW
                    val startX = leftRailPx + ((centerAreaW - combinedW) / 2).coerceAtLeast(0)
                    val mainY = topReservePx + ((availH - mainH) / 2).coerceAtLeast(0)
                    val mainRect = Rect(startX, mainY, mainW, mainH)
                    val subRect = Rect(startX + mainW + gapPx, mainY, subW, subH)

                    binding.viewLayoutControls.updateComponentRect(LayoutComponent.TOP_SCREEN, mainRect)
                    binding.viewLayoutControls.updateComponentRect(LayoutComponent.BOTTOM_SCREEN, subRect)

                    topRect = if (areScreensSwapped) subRect else mainRect
                    bottomRect = if (areScreensSwapped) mainRect else subRect
                } else {
                    val mainW = surfaceW
                    val mainH = (mainW / com.storm3ds.emulator.domain.model.consoleAspectRatio).toInt().coerceAtMost((surfaceH * 0.44f).toInt())
                    val mainRect = Rect(0, 0, mainW, mainH)

                    val subAspect = if (areScreensSwapped) com.storm3ds.emulator.domain.model.ThreeDS.TOP_SCREEN_ASPECT_RATIO else com.storm3ds.emulator.domain.model.ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO
                    val subW = (surfaceW * 0.45f).toInt()
                    val subH = (subW / subAspect).toInt()
                    val subX = surfaceW - subW - 12
                    val subY = mainH + 12
                    val subRect = Rect(subX, subY, subW, subH)

                    binding.viewLayoutControls.updateComponentRect(LayoutComponent.TOP_SCREEN, mainRect)
                    binding.viewLayoutControls.updateComponentRect(LayoutComponent.BOTTOM_SCREEN, subRect)

                    topRect = if (areScreensSwapped) subRect else mainRect
                    bottomRect = if (areScreensSwapped) mainRect else subRect
                }
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.EVEN_PORTRAIT_LOCKED -> {
                val isSkin = isConsoleSkinActive()
                val minDeckPx = ((if (isSkin) 356f else 334f) * densityPx).roundToInt()
                val topInsetPx = if (isSkin) (28f * densityPx).roundToInt() else (8f * densityPx).roundToInt()
                val sideInsetPx = if (isSkin) (6f * densityPx).roundToInt() else (10f * densityPx).roundToInt()
                val hingeGapPx = if (isSkin) (20f * densityPx).roundToInt() else 0

                val topAspect = com.storm3ds.emulator.domain.model.ThreeDS.TOP_SCREEN_ASPECT_RATIO
                val botAspect = com.storm3ds.emulator.domain.model.ThreeDS.BOTTOM_SCREEN_ASPECT_RATIO
                val firstAspect = if (areScreensSwapped) botAspect else topAspect
                val secondAspect = if (areScreensSwapped) topAspect else botAspect
                val availableWidth = (surfaceW - 2 * sideInsetPx).coerceAtLeast(100)
                val minScreensPx = (surfaceH * 0.44f).roundToInt()
                val maxCombinedHeight = (surfaceH - topInsetPx - hingeGapPx - minDeckPx).coerceAtLeast(minScreensPx)
                var sHeight = (availableWidth / topAspect).toInt()
                if (sHeight * 2 > maxCombinedHeight && maxCombinedHeight > 100) {
                    sHeight = maxCombinedHeight / 2
                }
                val w1 = (sHeight * firstAspect).toInt().coerceAtMost(availableWidth)
                val w2 = (sHeight * secondAspect).toInt().coerceAtMost(availableWidth)
                val first = Rect(sideInsetPx + (availableWidth - w1) / 2, topInsetPx, w1, sHeight)
                val second = Rect(sideInsetPx + (availableWidth - w2) / 2, topInsetPx + sHeight + hingeGapPx, w2, sHeight)
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.TOP_SCREEN, first)
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.BOTTOM_SCREEN, second)
                topRect = if (areScreensSwapped) second else first
                bottomRect = if (areScreensSwapped) first else second
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.PROPORTIONAL_LANDSCAPE -> {
                val availH = (surfaceH - topReservePx - bottomReservePx).coerceAtLeast((surfaceH * 0.72f).roundToInt())
                var sWidth = (availH * com.storm3ds.emulator.domain.model.consoleAspectRatio).toInt()
                var sHeight = availH
                if (sWidth > centerAreaW) {
                    sWidth = centerAreaW
                    sHeight = (sWidth / com.storm3ds.emulator.domain.model.consoleAspectRatio).toInt()
                }
                val x = leftRailPx + (centerAreaW - sWidth) / 2
                val y = topReservePx + (availH - sHeight) / 2
                val visibleRect = Rect(x, y, sWidth, sHeight)
                val hiddenRect = Rect(0, 0, 0, 0)
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.TOP_SCREEN, visibleRect)
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.BOTTOM_SCREEN, hiddenRect)
                if (areScreensSwapped) {
                    topRect = hiddenRect
                    bottomRect = visibleRect
                    topAlpha = 0f
                    bottomAlpha = 1f
                } else {
                    topRect = visibleRect
                    bottomRect = hiddenRect
                    topAlpha = 1f
                    bottomAlpha = 0f
                }
            }
            com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.FULLSCREEN_LANDSCAPE -> {
                // 5. Полноэкранная альбомная: один большой экран, растянутый на весь дисплей, второй скрыт
                val visibleRect = Rect(0, 0, surfaceW, surfaceH)
                val hiddenRect = Rect(0, 0, 0, 0)
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.TOP_SCREEN, visibleRect)
                binding.viewLayoutControls.updateComponentRect(LayoutComponent.BOTTOM_SCREEN, hiddenRect)
                if (areScreensSwapped) {
                    topRect = hiddenRect
                    bottomRect = visibleRect
                    topAlpha = 0f
                    bottomAlpha = 1f
                } else {
                    topRect = visibleRect
                    bottomRect = hiddenRect
                    topAlpha = 1f
                    bottomAlpha = 0f
                }
            }
            else -> {
                // AUTO_ROTATE / Пользовательский профиль раскладки из редактора
                val layoutMatchesOrientation = instantiatedLayoutIsLandscape == null || instantiatedLayoutIsLandscape == isLandscape
                val candidateTop = (topView?.initialRect ?: topView?.getRect())?.takeIf { it.width > 0 && it.height > 0 }
                val candidateBottom = (bottomView?.initialRect ?: bottomView?.getRect())?.takeIf { it.width > 0 && it.height > 0 }
                val bothFitSurface = layoutMatchesOrientation &&
                    (candidateTop == null || isRectValidForSurface(candidateTop, surfaceW, surfaceH)) &&
                    (candidateBottom == null || isRectValidForSurface(candidateBottom, surfaceW, surfaceH))
                val rawTop = if (bothFitSurface) candidateTop else null
                val rawBottom = if (bothFitSurface) candidateBottom else null
                if (!bothFitSurface) {
                    usedFallbackForStaleOrientation = true
                }

                if (rawTop != null && rawBottom == null && bottomView == null) {
                    // Single-screen layout with only TOP_SCREEN placed (e.g. Ambernic RG406V full screen)
                    if (areScreensSwapped) {
                        topRect = null
                        bottomRect = rawTop
                        topAlpha = 0f
                        bottomAlpha = topView?.baseAlpha ?: 1f
                    } else {
                        topRect = rawTop
                        bottomRect = null
                        topAlpha = topView?.baseAlpha ?: 1f
                        bottomAlpha = 0f
                    }
                } else if (rawBottom != null && rawTop == null && topView == null) {
                    // Single-screen layout with only BOTTOM_SCREEN placed
                    if (areScreensSwapped) {
                        topRect = rawBottom
                        bottomRect = null
                        topAlpha = bottomView?.baseAlpha ?: 1f
                        bottomAlpha = 0f
                    } else {
                        topRect = null
                        bottomRect = rawBottom
                        topAlpha = 0f
                        bottomAlpha = bottomView?.baseAlpha ?: 1f
                    }
                } else {
                    // Two screens placed or fallback default layout
                    val defLayout = if (isLandscape) {
                        val sWidth = surfaceW / 2
                        val sHeight = (sWidth / com.storm3ds.emulator.domain.model.consoleAspectRatio).toInt().coerceAtMost(surfaceH)
                        val vMargin = ((surfaceH - sHeight) / 2).coerceAtLeast(0)
                        Rect(0, vMargin, sWidth, sHeight) to Rect(sWidth, vMargin, sWidth, sHeight)
                    } else {
                        com.storm3ds.emulator.impl.layout.DefaultLayoutProvider.computeDefaultPortraitScreenRects(
                            surfaceW = surfaceW,
                            surfaceH = surfaceH,
                            density = resources.displayMetrics.density,
                            skinEnabled = isConsoleSkinActive(),
                        )
                    }

                    val validLastTop = lastKnownGoodTopRect?.takeIf { isRectValidForSurface(it, surfaceW, surfaceH) }
                    val validLastBottom = lastKnownGoodBottomRect?.takeIf { isRectValidForSurface(it, surfaceW, surfaceH) }
                    var rTop = rawTop ?: validLastTop ?: defLayout.first
                    var rBottom = rawBottom ?: validLastBottom ?: defLayout.second

                    if (isConsoleSkinActive() && !isLandscape) {
                        val density = resources.displayMetrics.density
                        val upperIsTop = rTop.y <= rBottom.y
                        val upper = if (upperIsTop) rTop else rBottom
                        val lower = if (upperIsTop) rBottom else rTop
                        val currentGap = lower.y - upper.bottom
                        val isDefaultFlushPortrait = rawTop == null || rawBottom == null || (
                            upper.x <= 8 &&
                            upper.width >= surfaceW - 16 &&
                            lower.width >= surfaceW - 16 &&
                            upper.y <= (12f * density).roundToInt() &&
                            kotlin.math.abs(currentGap) <= (8f * density).roundToInt()
                        )
                        if (isDefaultFlushPortrait && (upper.y < 24f * density || currentGap < 22f * density)) {
                            val (adjustedUpper, adjustedLower) =
                                com.storm3ds.emulator.impl.layout.DefaultLayoutProvider.computeDefaultPortraitScreenRects(
                                    surfaceW = surfaceW,
                                    surfaceH = surfaceH,
                                    density = density,
                                    skinEnabled = true,
                                )
                            if (upperIsTop) {
                                rTop = adjustedUpper
                                rBottom = adjustedLower
                            } else {
                                rTop = adjustedLower
                                rBottom = adjustedUpper
                            }
                        }
                    }

                    if (areScreensSwapped) {
                        topRect = rBottom
                        bottomRect = rTop
                        topAlpha = bottomView?.baseAlpha ?: 1f
                        bottomAlpha = topView?.baseAlpha ?: 1f
                    } else {
                        topRect = rTop
                        bottomRect = rBottom
                        topAlpha = topView?.baseAlpha ?: 1f
                        bottomAlpha = bottomView?.baseAlpha ?: 1f
                    }
                }
            }
        }

        val hingeGapPx = settingsRepository.getHingeGapPixels()
        val baseTopRect = topRect
        val baseBottomRect = bottomRect
        if (baseTopRect != null && baseBottomRect != null) {
            val isCustomTouch = effectiveMode == com.storm3ds.emulator.ui.emulator.ui.ScreenLayoutMode.CUSTOM_TOUCH
            if (!isCustomTouch && hingeGapPx > 0 && kotlin.math.abs(baseTopRect.x - baseBottomRect.x) < 40) {
                val upperIsTop = baseTopRect.y <= baseBottomRect.y
                val upper = if (upperIsTop) baseTopRect else baseBottomRect
                val lower = if (upperIsTop) baseBottomRect else baseTopRect
                if (lower.y >= upper.bottom - 8) {
                    val halfGap = hingeGapPx / 2
                    val minTopY = if (isConsoleSkinActive()) (28f * resources.displayMetrics.density).roundToInt() else 0
                    val shiftUp = minOf(halfGap, (upper.y - minTopY).coerceAtLeast(0))
                    val maxY = (surfaceH - lower.height).coerceAtLeast(0)
                    val shiftDown = minOf(hingeGapPx - shiftUp, (maxY - lower.y).coerceAtLeast(0))
                    val newUpper = Rect(upper.x, upper.y - shiftUp, upper.width, upper.height)
                    val newLower = Rect(lower.x, lower.y + shiftDown, lower.width, lower.height)
                    if (upperIsTop) {
                        topRect = newUpper
                        bottomRect = newLower
                    } else {
                        bottomRect = newUpper
                        topRect = newLower
                    }
                }
            }
            val topCompRect = if (areScreensSwapped) bottomRect else topRect
            val bottomCompRect = if (areScreensSwapped) topRect else bottomRect
            binding.viewLayoutControls.updateComponentRect(LayoutComponent.TOP_SCREEN, topCompRect)
            binding.viewLayoutControls.updateComponentRect(LayoutComponent.BOTTOM_SCREEN, bottomCompRect)
        }

        if (!usedFallbackForStaleOrientation) {
            lastKnownGoodTopRect = topRect
            lastKnownGoodBottomRect = bottomRect
        }

        return ScreenPresentationAreas(
            topScreenRect = topRect,
            bottomScreenRect = bottomRect,
            topAlpha = topAlpha,
            bottomAlpha = bottomAlpha,
            topOnTop = if (areScreensSwapped) (bottomView?.onTop ?: false) else (topView?.onTop ?: false),
            bottomOnTop = if (areScreensSwapped) (topView?.onTop ?: false) else (bottomView?.onTop ?: false),
            hybridTopScreenRect = hybridTopRect,
            hybridBottomScreenRect = hybridBottomRect,
            hybridAlpha = if (isExplicitScreenLayoutMode) 0f else (hybridView?.baseAlpha ?: 1f),
            hybridOnTop = if (isExplicitScreenLayoutMode) false else (hybridView?.onTop ?: false),
        )
    }

    private fun splitHybridScreenRect(rect: Rect): Pair<Rect, Rect> {
        val topHeight = max(1, rect.height / 2)
        val bottomHeight = max(1, rect.height - topHeight)
        return Rect(rect.x, rect.y, rect.width, topHeight) to Rect(rect.x, rect.y + topHeight, rect.width, bottomHeight)
    }

    private fun ensurePresentationBackend(renderer: VideoRenderer) {
        if (isClosingEmulator) {
            return
        }
        val targetBackend = renderer.toPresentationBackend()
        if (targetBackend == currentPresentationBackend) {
            return
        }

        val wasRendering = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !activeOverlays.hasActiveOverlays()
        choreographerFrameRenderer.stopRendering()

        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            frameRenderCoordinator.removeSurface(binding.surfaceMain)
        }
        dismissExternalPresentation()
        frameRenderCoordinator.stop()

        currentPresentationBackend = targetBackend
        frameRenderCoordinator = createFrameRenderCoordinator(targetBackend)
        prewarmedOpenGlRetroArchFilterKey = null
        isFrameRenderCoordinatorStopped = false
        choreographerFrameRenderer = ChoreographerFrameRendererFactory.createFrameRenderer(frameRenderCoordinator)

        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            frameRenderCoordinator.addSurface(binding.surfaceMain)
            updateDisplays()
        }

        updateRendererScreenAreas()
        scheduleStartupPresentationRefreshes()

        if (wasRendering &&
            frameRenderCoordinator !is com.storm3ds.emulator.ui.emulator.render.Storm3dsSurfaceRenderCoordinator
        ) {
            choreographerFrameRenderer.startRendering()
        }
    }

    private fun scheduleStartupPresentationRefreshes() {
        cancelStartupPresentationRefreshes()
        if (isClosingEmulator) {
            return
        }

        startupPresentationRefreshAttempts = 0
        val refreshRunnable = object : Runnable {
            override fun run() {
                if (isDestroyed || isClosingEmulator) {
                    startupPresentationRefreshRunnable = null
                    return
                }

                (frameRenderCoordinator as? com.storm3ds.emulator.ui.emulator.render.VulkanFrameRenderCoordinator)?.reattachPendingSurfaces()
                updateRendererScreenAreas()
                presentation?.updateRendererScreenAreas()

                val nextIndex = startupPresentationRefreshAttempts + 1
                startupPresentationRefreshAttempts = nextIndex
                if (nextIndex < STARTUP_PRESENTATION_REFRESH_DELAYS_MS.size) {
                    val delayStepMs = (STARTUP_PRESENTATION_REFRESH_DELAYS_MS[nextIndex] - STARTUP_PRESENTATION_REFRESH_DELAYS_MS[nextIndex - 1]).coerceAtLeast(0L)
                    handler.postDelayed(this, delayStepMs)
                } else {
                    startupPresentationRefreshRunnable = null
                }
            }
        }
        startupPresentationRefreshRunnable = refreshRunnable
        handler.postDelayed(refreshRunnable, STARTUP_PRESENTATION_REFRESH_DELAYS_MS[0])
    }

    private fun cancelStartupPresentationRefreshes() {
        startupPresentationRefreshRunnable?.let { handler.removeCallbacks(it) }
        startupPresentationRefreshRunnable = null
        startupPresentationRefreshAttempts = 0
    }

    private fun updateOpenGlRetroArchFilterConfiguration(configuration: RuntimeRendererConfiguration?) {
        val enabled = configuration?.videoFiltering == VideoFiltering.RETROARCH &&
            configuration.renderer != VideoRenderer.VULKAN
        val presetPath = configuration?.retroArchShader?.presetPath.takeIf { enabled }
        val parameterOverrides = if (enabled) {
            configuration?.retroArchShader?.parameterOverrides
                ?.entries
                ?.joinToString(",") { "${it.key}=${it.value}" }
        } else {
            null
        }
        val clearHistory = enabled && configuration?.retroArchShader?.clearHistory == true
        val sourceResolution = configuration?.retroArchShader?.sourceResolution?.name?.lowercase() ?: "vulkan_ir"
        val layoutSize = if (enabled) resolveMaxShaderLayoutSize() else 0 to 0
        val passCount = if (enabled) configuration?.retroArchShader?.passCount ?: 0 else 0

        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val filterMode = (prefs.getString("video_retroarch_shader_filter", "0") ?: "0").toIntOrNull()?.coerceIn(0, 2) ?: 0
        val scaleMode = (prefs.getString("video_retroarch_shader_scale", "0") ?: "0").toIntOrNull()?.coerceIn(0, 4) ?: 0

        val key = "$enabled|$presetPath|$parameterOverrides|$sourceResolution|${layoutSize.first}x${layoutSize.second}|$passCount|$filterMode|$scaleMode"
        if (key == lastOpenGlRetroArchFilterKey && !clearHistory) {
            return
        }
        lastOpenGlRetroArchFilterKey = key

        runCatching {
            MelonEmulator.configureRetroArchShaderOptions(filterMode, scaleMode)
            MelonEmulator.configureOpenGlRetroArchFilter(
                enabled,
                presetPath,
                parameterOverrides,
                clearHistory,
                sourceResolution,
                layoutSize.first,
                layoutSize.second,
                passCount,
            )
        }
    }

    private fun showHeavyShaderCompileDialog(request: EmulatorViewModel.HeavyShaderCompileRequest) {
        val duration = formatShaderCompileDuration(request.estimatedMillis)
        val message = getString(
            if (request.isMeasured) R.string.shader_heavy_compile_measured else R.string.shader_heavy_compile_estimated,
            request.presetName,
            duration,
        )
        AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(R.string.shader_heavy_compile_title)
            .setMessage(message)
            .setCancelable(false)
            .setPositiveButton(R.string.shader_heavy_compile_continue) { _, _ -> request.response.complete(true) }
            .setNegativeButton(R.string.shader_heavy_compile_skip) { _, _ -> request.response.complete(false) }
            .create().showImmersive()
    }

    private fun formatShaderCompileDuration(millis: Long): String {
        val totalSeconds = (millis / 1000).coerceAtLeast(1)
        return if (totalSeconds >= 60) {
            getString(R.string.shader_duration_minutes, totalSeconds / 60, totalSeconds % 60)
        } else {
            getString(R.string.shader_duration_seconds, totalSeconds)
        }
    }

    private suspend fun prewarmOpenGlShadersIfNeeded() {
        val configuration = currentRuntimeRendererConfiguration ?: return
        if (configuration.videoFiltering != VideoFiltering.RETROARCH || configuration.renderer == VideoRenderer.VULKAN) {
            return
        }
        if (configuration.retroArchShader.presetPath.isNullOrEmpty()) {
            return
        }
        if (configuration.retroArchShader.sourceResolution == RetroArchShaderSourceResolution.NATIVE) {
            withTimeoutOrNull(SHADER_PREWARM_LAYOUT_TIMEOUT_MS) {
                while (resolveMaxShaderLayoutSize().first == 0) {
                    delay(SHADER_PREWARM_LAYOUT_POLL_MS)
                }
            }
        }
        updateOpenGlRetroArchFilterConfiguration(configuration)
        val key = lastOpenGlRetroArchFilterKey ?: return
        if (key == prewarmedOpenGlRetroArchFilterKey) {
            return
        }
        prewarmedOpenGlRetroArchFilterKey = key

        val scale = if (configuration.renderer == VideoRenderer.SOFTWARE) 1 else configuration.resolutionScaling.coerceAtLeast(1)
        val atlasWidth = DS_SCREEN_WIDTH * scale
        val atlasHeight = DS_FRAME_ATLAS_HEIGHT * scale

        binding.textLoading.setText(R.string.info_retroarch_compiling_title)
        binding.progressLoading.isVisible = true
        binding.progressLoading.isIndeterminate = true
        binding.textLoadingDetail.isVisible = true
        binding.textLoadingDetail.setText(R.string.info_vulkan_compiling_stage_retroarch)
        bootStatus.value = getString(R.string.info_retroarch_compiling_wait)
        delay(SHADER_PREWARM_MESSAGE_SETTLE_MS)

        val elapsedMillis = withContext(Dispatchers.Default) {
            runCatching { frameRenderCoordinator.prewarmShaders(atlasWidth, atlasHeight) }.getOrDefault(0L)
        }
        bootStatus.value = getString(R.string.info_loading)
        configuration.retroArchShader.presetPath?.let {
            shaderCompileTimeStore.record(it, ShaderCompileTimeStore.Backend.OPEN_GL, elapsedMillis)
        }
        drainShaderDiagnostics()
    }

    private fun startShaderDiagnosticsPolling() {
        stopShaderDiagnosticsPolling()
        val effectiveFiltering = currentRuntimeRendererConfiguration?.videoFiltering
            ?: viewModel.runtimeRendererConfiguration.value?.videoFiltering
            ?: settingsRepository.getCurrentVideoFiltering()
        if (effectiveFiltering != VideoFiltering.RETROARCH) {
            return
        }
        val runnable = object : Runnable {
            override fun run() {
                drainShaderDiagnostics()
                handler.postDelayed(this, SHADER_DIAGNOSTICS_POLL_MS)
            }
        }
        shaderDiagnosticsRunnable = runnable
        handler.postDelayed(runnable, SHADER_DIAGNOSTICS_POLL_MS)
    }

    private fun stopShaderDiagnosticsPolling() {
        shaderDiagnosticsRunnable?.let { handler.removeCallbacks(it) }
        shaderDiagnosticsRunnable = null
    }

    private fun drainShaderDiagnostics() {
        val records = runCatching { MelonEmulator.consumeShaderDiagnostics() }.getOrNull() ?: return
        if (records.isEmpty()) {
            return
        }

        val entries = shaderCompatibilityLog.append(records)
        val failure = entries.firstOrNull { !it.succeeded } ?: return
        val reason = failure.reason.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        Toast.makeText(
            this,
            getString(R.string.shader_compatibility_preset_failed, failure.presetName, reason),
            Toast.LENGTH_LONG,
        ).show()
    }

    private fun resolveMaxShaderLayoutSize(): Pair<Int, Int> {
        var maxWidth = 0
        var maxHeight = 0

        fun include(rect: com.storm3ds.emulator.domain.model.Rect?, alpha: Float) {
            if (rect == null || alpha <= 0f) return
            maxWidth = maxOf(maxWidth, rect.width)
            maxHeight = maxOf(maxHeight, rect.height)
        }

        runCatching {
            val areas = resolveMainScreenPresentationAreas()
            include(areas.topScreenRect, areas.topAlpha)
            include(areas.bottomScreenRect, areas.bottomAlpha)
            include(areas.hybridTopScreenRect, areas.hybridAlpha)
            include(areas.hybridBottomScreenRect, areas.hybridAlpha)
        }
        return maxWidth to maxHeight
    }

    private fun buildVulkanPresentationConfig(
        topScreenRect: Rect?,
        bottomScreenRect: Rect?,
        topAlpha: Float,
        bottomAlpha: Float,
        topOnTop: Boolean,
        bottomOnTop: Boolean,
        hybridTopScreenRect: Rect?,
        hybridBottomScreenRect: Rect?,
        hybridAlpha: Float,
        hybridOnTop: Boolean,
    ): VulkanPresentationConfig? {
        val rendererConfiguration = currentRuntimeRendererConfiguration ?: return null

        val (realW, realH) = resolveActiveMainSurfaceSize()

        val (resolvedTopScreenRect, resolvedBottomScreenRect) = resolveVulkanScreenRects(
            topScreenRect = topScreenRect,
            bottomScreenRect = bottomScreenRect,
            surfaceWidth = realW,
            surfaceHeight = realH,
            fallbackWhenEmpty = hybridTopScreenRect == null && hybridBottomScreenRect == null,
        )

        return VulkanPresentationConfig(
            topScreenRect = resolvedTopScreenRect,
            bottomScreenRect = resolvedBottomScreenRect,
            topAlpha = topAlpha,
            bottomAlpha = bottomAlpha,
            topOnTop = topOnTop,
            bottomOnTop = bottomOnTop,
            hybridTopScreenRect = hybridTopScreenRect?.takeIf { it.width > 0 && it.height > 0 },
            hybridBottomScreenRect = hybridBottomScreenRect?.takeIf { it.width > 0 && it.height > 0 },
            hybridAlpha = hybridAlpha,
            hybridOnTop = hybridOnTop,
            backgroundMode = currentMainScreenBackground.mode,
            videoFiltering = rendererConfiguration.videoFiltering,
            retroShaderEnabled = rendererConfiguration.videoFiltering == VideoFiltering.RETROARCH,
            retroShaderPresetPath = rendererConfiguration.retroArchShader.presetPath,
            retroShaderSourceResolution = rendererConfiguration.retroArchShader.sourceResolution.name.lowercase(),
            retroShaderPassCount = rendererConfiguration.retroArchShader.passCount,
            retroShaderParameterOverrides = rendererConfiguration.retroArchShader.parameterOverrides,
            retroShaderClearHistory = rendererConfiguration.retroArchShader.clearHistory,
        )
    }

    private fun resolveVulkanScreenRects(
        topScreenRect: Rect?,
        bottomScreenRect: Rect?,
        surfaceWidth: Int,
        surfaceHeight: Int,
        fallbackWhenEmpty: Boolean,
    ): Pair<Rect?, Rect?> {
        val sanitizedTopRect = topScreenRect?.takeIf { it.width > 0 && it.height > 0 }
        val sanitizedBottomRect = bottomScreenRect?.takeIf { it.width > 0 && it.height > 0 }

        if (sanitizedTopRect != null || sanitizedBottomRect != null || !fallbackWhenEmpty) {
            return sanitizedTopRect to sanitizedBottomRect
        }

        if (surfaceWidth <= 0 || surfaceHeight <= 0) {
            return null to null
        }

        val topHeight = max(1, surfaceHeight / 2)
        val bottomHeight = max(1, surfaceHeight - topHeight)
        return Rect(0, 0, surfaceWidth, topHeight) to Rect(0, topHeight, surfaceWidth, bottomHeight)
    }

    private fun closeEmulatorActivity() {
        if (isClosingEmulator) {
            return
        }

        isClosingEmulator = true
        releaseEmulatorUiResources()
        finish()
    }

    private fun releaseEmulatorUiResources() {
        cancelStartupPresentationRefreshes()
        offlineSyncChoiceDialog?.dismiss()
        offlineSyncChoiceDialog = null
        offlineSyncProgressDialog?.dismiss()
        offlineSyncProgressDialog = null
        hardcorePendingExitDialog?.dismiss()
        hardcorePendingExitDialog = null
        raPendingSyncProgressDialog?.dismiss()
        raPendingSyncProgressDialog = null
        raPendingSyncResultDialog?.dismiss()
        raPendingSyncResultDialog = null
        showAchievementList.value = false
        showPendingSubmissionsDialog.value = false
        showDualScreenPresets.value = false

        if (::choreographerFrameRenderer.isInitialized) {
            choreographerFrameRenderer.stopRendering()
        }

        presentation?.let {
            runCatching {
                it.release()
                it.dismiss()
            }
        }
        presentation = null

        if (!isFrameRenderCoordinatorStopped && ::frameRenderCoordinator.isInitialized) {
            if (::binding.isInitialized) {
                frameRenderCoordinator.removeSurface(binding.surfaceMain)
            }
            frameRenderCoordinator.stop()
            isFrameRenderCoordinatorStopped = true
        }
    }

    private fun isMainSurfaceReadyForEmulation(): Boolean {
        val coordinator = if (::frameRenderCoordinator.isInitialized) frameRenderCoordinator else null
        return (coordinator as? com.storm3ds.emulator.ui.emulator.render.Storm3dsSurfaceRenderCoordinator)?.isMainSurfaceValid
            ?: (::binding.isInitialized && binding.surfaceMain.getCurrentSurface()?.isValid == true)
    }

    private fun tryResumeEmulatorIfReady() {
        if (
            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            !activeOverlays.hasActiveOverlays() &&
            viewModel.canResumeEmulatorFromLifecycle() &&
            isMainSurfaceReadyForEmulation()
        ) {
            disableScreenTimeOut()
            viewModel.resumeEmulator()
        }
    }

    private fun createFrameRenderCoordinator(backend: PresentationBackend): FrameRenderCoordinator {
        return com.storm3ds.emulator.ui.emulator.render.Storm3dsSurfaceRenderCoordinator(applicationContext).apply {
            onMainSurfaceValidityChanged = { valid ->
                if (valid) {
                    runOnUiThread { tryResumeEmulatorIfReady() }
                }
            }
        }
    }

    private fun VideoRenderer.toPresentationBackend(): PresentationBackend {
        return if (this == VideoRenderer.VULKAN) {
            PresentationBackend.VULKAN
        } else {
            PresentationBackend.OPEN_GL
        }
    }

    private fun setupInputHandling(controllerConfiguration: ControllerConfiguration) {
        nativeInputListener = InputProcessor(
            controllerConfiguration = controllerConfiguration,
            systemInputListener = melonTouchHandler,
            frontendInputListener = frontendInputHandler,
            context = applicationContext,
            secondaryControllerConfiguration = settingsRepository.getControllerConfigurationForPlayer(1),
            p1DeviceDescriptor = settingsRepository.getAssignedDeviceDescriptorForPlayer(0),
            p2DeviceDescriptor = settingsRepository.getAssignedDeviceDescriptorForPlayer(1),
        )
    }

    private fun handleBackPressed() {
        if (!bootRomReady.value) {
            runCatching { viewModel.abortLaunchAndStopEmulator() }
            finish()
            return
        }
        if (showRewindRadialWheel.value) {
            activeOverlays.removeActiveOverlay(EmulatorOverlay.REWIND_RADIAL_WHEEL)
            showRewindRadialWheel.value = false
            viewModel.resumeEmulator()
            return
        }
        if (showFastForwardRadialWheel.value) {
            activeOverlays.removeActiveOverlay(EmulatorOverlay.FAST_FORWARD_RADIAL_WHEEL)
            showFastForwardRadialWheel.value = false
            viewModel.resumeEmulator()
            return
        }
        if (translatorManager.hasActiveTranslationOverlay()) {
            translatorManager.dismissTranslation()
            return
        }
        if (showQuickSlotCarousel.value) {
            dismissQuickSlotCarousel()
            reopenPauseMenu()
            return
        }
        if (raHardcoreLoadConfirmTarget.value != null || raHardcorePeriodicLoadConfirm.value) {
            dismissRaHardcoreLoadConfirmDialog()
            return
        }
        if (isRewindWindowOpen()) {
            closeRewindWindow()
        } else {
            viewModel.pauseEmulator(true)
        }
    }

    private fun showPauseMenu(pauseMenu: PauseMenu) {
        stopHoldRewindLoop()
        frontendInputHandler.resetRewindGesture()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            binding.surfaceMain.holder.surface.isValid &&
            binding.surfaceMain.width > 0 &&
            binding.surfaceMain.height > 0
        ) {
            val bmp = Bitmap.createBitmap(400, 240, Bitmap.Config.ARGB_8888)
            runCatching {
                android.view.PixelCopy.request(binding.surfaceMain, bmp, { res ->
                    if (res == android.view.PixelCopy.SUCCESS) {
                        lastPausedSurfaceBitmap = bmp
                    }
                }, pixelCopyHandler)
            }
        }
        showNetplayDialog.value = false
        lastPauseMenu = pauseMenu
        requestOverlayHostFocus()
        activeOverlays.addActiveOverlay(EmulatorOverlay.PAUSE_MENU)
        pauseMenuState.value = pauseMenu
    }

    private fun resumeGameDirectly() {
        consoleOverlayStack.clear()
        saveStatesOverlayState.value = null
        rewindOverlayState.value = null
        showDualScreenPresets.value = false
        showScreenLayoutDialog.value = false
        if (showInteractiveScreenEditor.value) {
            activeOverlays.removeActiveOverlay(EmulatorOverlay.INTERACTIVE_SCREEN_EDITOR)
            showInteractiveScreenEditor.value = false
            if (!showBootAnimation.value) {
                binding.viewLayoutControls.visibility = View.VISIBLE
            }
        }
        showNetplayDialog.value = false
        showAchievementList.value = false
        cheatsOverlayRomInfo.value = null
        showQuickSlotCarousel.value = false
        raHardcoreLoadConfirmTarget.value = null
        raHardcorePeriodicLoadConfirm.value = false
        showSlowMotionSpeedDialog.value = false
        showRewindRadialWheel.value = false
        showFastForwardRadialWheel.value = false
        isFrameAdvanceHudVisible.value = false
        frameAdvanceCounterState.intValue = 0
        presentation?.setInfoOverlayContent(null)
        activeOverlays.clear()
        dismissPauseMenu()
        viewModel.resumeEmulator()
    }

    private fun dismissPauseMenu() {
        if (pauseMenuState.value != null) {
            pauseMenuState.value = null
            activeOverlays.removeActiveOverlay(EmulatorOverlay.PAUSE_MENU)
            translatorManager.syncOverlaySettings()
        }
    }

    private fun showRomSettingsMenu(
        rom: Rom,
        renderer: VideoRenderer,
        menuState: InGameRomSettingsMenuState,
    ) {
        val entries = buildList<Pair<String, () -> Unit>> {
            add(romSettingsMenuLabel(getString(R.string.key_mapping), menuState.controllerMappingValue) to {
                romInputSettingsLauncher.launch(InputSetupActivity.getRomCustomIntent(this@EmulatorActivity, rom))
            })
            add(romSettingsMenuLabel(getString(R.string.controller_layout), menuState.layoutValue) to {
                val intent = Intent(this@EmulatorActivity, LayoutSelectorActivity::class.java).apply {
                    putExtra(LayoutSelectorActivity.KEY_SELECTED_LAYOUT_ID, rom.config.layoutId?.toString())
                }
                romLayoutSettingsLauncher.launch(intent)
            })
            add(romSettingsMenuLabel(getString(R.string.dual_screen_presets_settings_title), menuState.dualScreenPresetValue) to {
                popConsoleOverlay()
                showDualScreenPresets.value = true
                activeOverlays.addActiveOverlay(EmulatorOverlay.PRESETS_DIALOG)
            })
            val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this@EmulatorActivity)
            val currentResolutionScale = currentRuntimeRendererConfiguration?.resolutionScaling
                ?: (prefs.getString("video_internal_resolution", "1")?.toIntOrNull() ?: 1)
            add(romSettingsMenuLabel(getString(R.string.internal_resolution), "${currentResolutionScale}x") to {
                showRomInternalResolutionChoiceOverlay()
            })
            val currentFfSpeed = prefs.getString("fast_forward_speed_multiplier", "-1") ?: "-1"
            add(romSettingsMenuLabel(getString(R.string.fast_forward_speed), fastForwardMultiplierLabel(currentFfSpeed)) to {
                showFastForwardMultiplierChoiceOverlay()
            })
            add(romSettingsMenuLabel(getString(R.string.filter), menuState.videoFilteringValue) to {
                showRomVideoFilteringDialog(
                    renderer = renderer,
                    selectedFiltering = rom.config.videoFiltering,
                    hasValidRetroArchShaderRoot = menuState.hasValidRetroArchShaderRoot,
                )
            })
            add(romSettingsMenuLabel(getString(R.string.shader_gallery_title), menuState.retroArchPresetPathValue) to {
                showRomShaderGalleryDialog(
                    renderer = renderer,
                    initialFiltering = rom.config.videoFiltering,
                    initialPresetPath = rom.config.retroArchShaderPresetPath,
                    initialParameters = rom.config.retroArchShaderParameters,
                )
            })
            if (renderer != VideoRenderer.SOFTWARE) {
                val fsrModeVal = (prefs.getString("video_fsr_mode", "0") ?: "0").toIntOrNull()?.coerceIn(0, 2) ?: 0
                val fsrModeEntries = resources.getStringArray(R.array.video_fsr_mode_options)
                val fsrModeLabel = fsrModeEntries.getOrNull(fsrModeVal) ?: getString(R.string.off)
                add(romSettingsMenuLabel(getString(R.string.pref_3ds_fsr_mode_title), fsrModeLabel) to {
                    showFsrModeChoiceOverlay()
                })
                if (fsrModeVal != 0) {
                    val fsrQualityVal = (prefs.getString("video_fsr_quality_preset", "1") ?: "1").toIntOrNull()?.coerceIn(0, 5) ?: 1
                    val fsrQualityEntries = resources.getStringArray(R.array.video_fsr_quality_options)
                    val fsrQualityLabel = fsrQualityEntries.getOrNull(fsrQualityVal) ?: ""
                    add(romSettingsMenuLabel(getString(R.string.pref_3ds_fsr_quality_title), fsrQualityLabel) to {
                        showFsrQualityChoiceOverlay()
                    })
                    val fsrSharpnessVal = prefs.getInt("video_fsr_sharpness", 30).coerceIn(0, 100)
                    add(romSettingsMenuLabel(getString(R.string.pref_3ds_fsr_sharpness_title), "$fsrSharpnessVal%") to {
                        showFsrSharpnessChoiceOverlay()
                    })
                }
                if (renderer == VideoRenderer.VULKAN) {
                    val frameGenEnabled = prefs.getBoolean("video_frame_generation", false)
                    val frameGenLabel = getString(if (frameGenEnabled) R.string.on else R.string.off)
                    add(romSettingsMenuLabel(getString(R.string.pref_3ds_frame_gen_title), frameGenLabel) to {
                        val nextEnabled = !prefs.getBoolean("video_frame_generation", false)
                        prefs.edit().putBoolean("video_frame_generation", nextEnabled).apply()
                        pushFsrSettingsToNativeFromMenu(prefs)
                        handler.post { refreshRomSettingsMenuIfOpen() }
                    })
                }
            }
            if (menuState.showRetroArchSettings) {
                add(romSettingsMenuLabel(getString(R.string.video_retroarch_shader_preset_title), menuState.retroArchPresetPathValue) to {
                    showRomRetroArchPresetPathDialog(
                        hasValidRetroArchShaderRoot = menuState.hasValidRetroArchShaderRoot,
                        selectedPresetPath = rom.config.retroArchShaderPresetPath,
                    )
                })
                add(romSettingsMenuLabel(getString(R.string.video_retroarch_shader_parameters_title), menuState.retroArchParametersValue) to {
                    showRomRetroArchParametersDialog(
                        hasValidRetroArchShaderRoot = menuState.hasValidRetroArchShaderRoot,
                        selectedParameters = rom.config.retroArchShaderParameters,
                    )
                })
            }
            add(romSettingsMenuLabel(getString(R.string.microphone_source), menuState.micSourceValue) to {
                showRomMicSourceDialog(rom.config.runtimeMicSource)
            })
            add(romSettingsMenuLabel(getString(R.string.video_vulkan_3d_depth_mode_title), vulkan3dDepthModeLabel(settingsRepository.getVulkan3dDepthMode())) to {
                showVulkan3dDepthModeChoiceOverlay()
            })
            add(romSettingsMenuLabel(getString(R.string.video_vulkan_3d_depth_strength_title), "${settingsRepository.getVulkan3dDepthStrength()}%") to {
                showVulkan3dDepthStrengthChoiceOverlay()
            })
            add(romSettingsMenuLabel(getString(R.string.video_console_skin_title), currentConsoleSkinLabel(prefs)) to {
                showConsoleSkinChoiceOverlay()
            })
            add(romSettingsMenuLabel(getString(R.string.video_bezel_enabled_title), currentBezelLabel(prefs)) to {
                showBezelChoiceOverlay()
            })
        }

        if (entries.isEmpty()) {
            reopenPauseMenu()
            return
        }

        val newNode = ConsoleOverlayNode.Submenu(getString(R.string.rom_settings), entries)
        val topNode = consoleOverlayStack.lastOrNull()
        if (topNode is ConsoleOverlayNode.Submenu && topNode.title == newNode.title) {
            consoleOverlayStack[consoleOverlayStack.lastIndex] = newNode
        } else {
            pushConsoleOverlay(newNode)
        }
    }

    private fun currentConsoleSkinLabel(prefs: android.content.SharedPreferences): String {
        if (!prefs.getBoolean("video_console_skin_enabled", false)) {
            return getString(R.string.off)
        }
        val skinValues = resources.getStringArray(R.array.console_skin_values_v792)
        val skinEntries = resources.getStringArray(R.array.console_skin_entries_v792)
        val currentKey = prefs.getString("video_console_skin_type", "aurora_auto_theme") ?: "aurora_auto_theme"
        val idx = skinValues.indexOf(currentKey)
        return if (idx in skinEntries.indices) skinEntries[idx] else skinEntries.firstOrNull().orEmpty()
    }

    private fun showConsoleSkinChoiceOverlay() {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val skinValues = resources.getStringArray(R.array.console_skin_values_v792)
        val skinEntries = resources.getStringArray(R.array.console_skin_entries_v792)
        val allLabels = listOf(getString(R.string.off)) + skinEntries.toList()
        val isEnabled = prefs.getBoolean("video_console_skin_enabled", false)
        val currentKey = prefs.getString("video_console_skin_type", "aurora_auto_theme") ?: "aurora_auto_theme"
        val selectedIdx = if (!isEnabled) {
            0
        } else {
            val found = skinValues.indexOf(currentKey)
            if (found >= 0) found + 1 else 1
        }
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.video_console_skin_title),
                labels = allLabels,
                selectedIndex = selectedIdx,
                onSelect = { which ->
                    if (which == 0) {
                        prefs.edit().putBoolean("video_console_skin_enabled", false).apply()
                    } else {
                        val chosenKey = skinValues.getOrElse(which - 1) { "aurora_auto_theme" }
                        prefs.edit()
                            .putBoolean("video_console_skin_enabled", true)
                            .putBoolean("video_bezel_enabled", false)
                            .putBoolean("video_oled_battery_saver", false)
                            .putString("video_console_skin_type", chosenKey)
                            .apply()
                    }
                    setupConsoleSkin()
                    viewModel.notifyConsoleSkinChanged()
                    updateRendererScreenAreas()
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun currentBezelLabel(prefs: android.content.SharedPreferences): String {
        if (!prefs.getBoolean("video_bezel_enabled", false) || prefs.getBoolean("video_console_skin_enabled", false)) {
            return getString(R.string.off)
        }
        val bezelValues = resources.getStringArray(R.array.video_bezel_style_values)
        val bezelEntries = resources.getStringArray(R.array.video_bezel_style_options)
        val currentKey = prefs.getString("video_bezel_style", "auto_system") ?: "auto_system"
        val idx = bezelValues.indexOf(currentKey)
        return if (idx in bezelEntries.indices) bezelEntries[idx] else bezelEntries.firstOrNull().orEmpty()
    }

    private fun showBezelChoiceOverlay() {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val bezelValues = resources.getStringArray(R.array.video_bezel_style_values)
        val bezelEntries = resources.getStringArray(R.array.video_bezel_style_options)
        val allLabels = listOf(getString(R.string.off)) + bezelEntries.toList()
        val isEnabled = prefs.getBoolean("video_bezel_enabled", false) && !prefs.getBoolean("video_console_skin_enabled", false)
        val currentKey = prefs.getString("video_bezel_style", "auto_system") ?: "auto_system"
        val selectedIdx = if (!isEnabled) {
            0
        } else {
            val found = bezelValues.indexOf(currentKey)
            if (found >= 0) found + 1 else 1
        }
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.video_bezel_enabled_title),
                labels = allLabels,
                selectedIndex = selectedIdx,
                onSelect = { which ->
                    if (which == 0) {
                        prefs.edit().putBoolean("video_bezel_enabled", false).apply()
                    } else {
                        val chosenKey = bezelValues.getOrElse(which - 1) { "auto_system" }
                        prefs.edit()
                            .putBoolean("video_bezel_enabled", true)
                            .putBoolean("video_console_skin_enabled", false)
                            .putBoolean("video_oled_battery_saver", false)
                            .putString("video_bezel_style", chosenKey)
                            .apply()
                    }
                    setupConsoleSkin()
                    viewModel.notifyConsoleSkinChanged()
                    updateRendererScreenAreas()
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

        private fun fastForwardMultiplierLabel(valueStr: String): String {
        return when (valueStr) {
            "-1", "-1.0" -> getString(R.string.fast_forward_speed_unlimited)
            "1.5" -> "1.5x"
            "2", "2.0" -> "2x"
            "3", "3.0" -> "3x"
            "4", "4.0" -> "4x"
            "8", "8.0" -> "8x"
            else -> "${valueStr}x"
        }
    }

    private fun showFastForwardMultiplierChoiceOverlay() {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val speedValues = resources.getStringArray(R.array.fast_forward_speed_multiplier_values)
        val labels = speedValues.map { fastForwardMultiplierLabel(it) }
        val currentPref = prefs.getString("fast_forward_speed_multiplier", "-1") ?: "-1"
        val currentIdx = speedValues.indexOf(currentPref).let { if (it < 0) 0 else it }
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.fast_forward_speed),
                labels = labels,
                selectedIndex = currentIdx,
                onSelect = { which ->
                    val chosen = speedValues.getOrElse(which) { "-1" }
                    prefs.edit().putString("fast_forward_speed_multiplier", chosen).apply()
                    viewModel.onSettingsChanged(resumeWhenFinished = false)
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun showRomInternalResolutionChoiceOverlay() {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val resolutionValues = resources.getStringArray(R.array.video_internal_resolution_values)
        val labels = resolutionValues.map { "${it}x" }
        val currentScale = currentRuntimeRendererConfiguration?.resolutionScaling
            ?: (prefs.getString("video_internal_resolution", "1")?.toIntOrNull() ?: 1)
        val currentIdx = resolutionValues.indexOf(currentScale.toString()).let { if (it < 0) 0 else it }
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.internal_resolution),
                labels = labels,
                selectedIndex = currentIdx,
                onSelect = { which ->
                    val scale = resolutionValues.getOrElse(which) { "1" }.toIntOrNull() ?: 1
                    baseInternalResolutionScale = scale
                    viewModel.updateRuntimeResolutionScaling(scale)
                    setupResolutionHud()
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun pushFsrSettingsToNativeFromMenu(prefs: android.content.SharedPreferences) {
        val fsrMode = (prefs.getString("video_fsr_mode", "0") ?: "0").toIntOrNull()?.coerceIn(0, 2) ?: 0
        val fsrQuality = (prefs.getString("video_fsr_quality_preset", "1") ?: "1").toIntOrNull()?.coerceIn(0, 5) ?: 1
        val fsrSharpness = prefs.getInt("video_fsr_sharpness", 30).coerceIn(0, 100)
        val frameGen = prefs.getBoolean("video_frame_generation", false)
        runCatching {
            com.storm3ds.emulator.NativeCoreLoader.load()
            com.storm3ds.emulator.nativebridge.NativeLibrary.setFsrSettingsNative(
                fsrMode,
                fsrQuality,
                fsrSharpness,
                frameGen,
            )
        }
    }

    private fun showFsrModeChoiceOverlay() {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val values = resources.getStringArray(R.array.video_fsr_mode_values)
        val entries = resources.getStringArray(R.array.video_fsr_mode_options).toList()
        val current = prefs.getString("video_fsr_mode", "0") ?: "0"
        val currentIdx = values.indexOf(current).let { if (it < 0) 0 else it }
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.pref_3ds_fsr_mode_title),
                labels = entries,
                selectedIndex = currentIdx,
                onSelect = { which ->
                    val chosen = values.getOrElse(which) { "0" }
                    val editor = prefs.edit().putString("video_fsr_mode", chosen)
                    if (chosen != "0" && prefs.getString("video_filtering", "linear") == "retroarch") {
                        editor.putString("video_filtering", "linear")
                        runCatching {
                            com.storm3ds.emulator.NativeCoreLoader.load()
                            MelonEmulator.releaseOpenGlRetroArchFilter()
                        }
                    }
                    editor.apply()
                    pushFsrSettingsToNativeFromMenu(prefs)
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun showFsrQualityChoiceOverlay() {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val values = resources.getStringArray(R.array.video_fsr_quality_values)
        val entries = resources.getStringArray(R.array.video_fsr_quality_options).toList()
        val current = prefs.getString("video_fsr_quality_preset", "1") ?: "1"
        val currentIdx = values.indexOf(current).let { if (it < 0) 1 else it }
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.pref_3ds_fsr_quality_title),
                labels = entries,
                selectedIndex = currentIdx,
                onSelect = { which ->
                    val chosen = values.getOrElse(which) { "1" }
                    val editor = prefs.edit().putString("video_fsr_quality_preset", chosen)
                    val presetSharp = when (chosen) {
                        "0" -> 15
                        "1" -> 30
                        "2" -> 50
                        "3" -> 65
                        "4" -> 80
                        "5" -> 90
                        else -> null
                    }
                    if (presetSharp != null) {
                        editor.putInt("video_fsr_sharpness", presetSharp)
                    }
                    editor.apply()
                    pushFsrSettingsToNativeFromMenu(prefs)
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun showFsrSharpnessChoiceOverlay() {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val levels = listOf(0, 15, 25, 35, 50, 65, 80, 90, 100)
        val labels = levels.map { "$it%" }
        val current = prefs.getInt("video_fsr_sharpness", 30).coerceIn(0, 100)
        val currentIdx = levels.indices.minByOrNull { kotlin.math.abs(levels[it] - current) } ?: 3
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.pref_3ds_fsr_sharpness_title),
                labels = labels,
                selectedIndex = currentIdx,
                onSelect = { which ->
                    val chosen = levels.getOrElse(which) { 30 }
                    prefs.edit()
                        .putInt("video_fsr_sharpness", chosen)
                        .apply()
                    pushFsrSettingsToNativeFromMenu(prefs)
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

private fun refreshRomSettingsMenuIfOpen(): Boolean {
        val topNode = consoleOverlayStack.lastOrNull()
        return if (topNode is ConsoleOverlayNode.Submenu && topNode.title == getString(R.string.rom_settings)) {
            viewModel.onPauseMenuOptionSelected(com.storm3ds.emulator.ui.emulator.rom.RomPauseMenuOption.ROM_SETTINGS)
            true
        } else {
            false
        }
    }

    private fun onReturnedFromRomSettingsActivity() {
        if (::nativeInputListener.isInitialized) {
            (nativeInputListener as? InputProcessor)?.refreshPreferences()
        }
        if (!refreshRomSettingsMenuIfOpen()) {
            viewModel.resumeEmulator()
        } else {
            requestOverlayHostFocus()
        }
    }

    private fun isLandscapeOrientation(): Boolean {
        return resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    private fun isConsoleSkinActive(): Boolean {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val autoOrient = prefs.getBoolean("auto_skin_bezel_orientation", false)
        val skinPref = prefs.getBoolean("video_console_skin_enabled", false)
        return if (autoOrient) {
            !isLandscapeOrientation() && skinPref
        } else {
            skinPref
        }
    }

    fun isConsoleSkinEnabled(): Boolean = isConsoleSkinActive()

    private fun setupConsoleSkin() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val autoOrient = prefs.getBoolean("auto_skin_bezel_orientation", false)
        val isLandscape = isLandscapeOrientation()
        val skinPref = prefs.getBoolean("video_console_skin_enabled", false)
        val bezelPref = prefs.getBoolean("video_bezel_enabled", false)
        val skinEnabled = if (autoOrient) (!isLandscape && skinPref) else skinPref
        val bezelEnabled = if (autoOrient) (isLandscape && bezelPref) else (!skinEnabled && bezelPref)
        val oledBatterySaver = prefs.getBoolean("video_oled_battery_saver", false) && !skinEnabled && !bezelEnabled
        val bgColor = if (oledBatterySaver) {
            android.graphics.Color.BLACK
        } else {
            com.storm3ds.emulator.ui.theme.AppThemeManager.getCurrentWatermelonColors(this).bg.toArgb()
        }
        binding.layoutRoot.setBackgroundColor(bgColor)
        window.decorView.setBackgroundColor(bgColor)
        val skinType = prefs.getString("video_console_skin_type", "aurora_auto_theme") ?: "aurora_auto_theme"
        val isVbRunning = (viewModel.emulatorState.value as? EmulatorState.RunningRom)?.rom?.isVirtualBoy == true ||
            com.storm3ds.emulator.MelonEmulator.currentRomIsVirtualBoy()
        val resolvedSkin = if (isVbRunning) {
            val rawTheme = com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.fromKey(skinType)
            if (rawTheme.platformCategory() == com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinPlatform.VIRTUAL_BOY) {
                rawTheme
            } else {
                when (com.storm3ds.emulator.ui.emulator.skin.Skin3DRepository.resolveEdition(rawTheme, skinType)) {
                    "obsidian_3d" -> com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.VIRTUAL_BOY_CARBON_VR
                    "cobalt_matte_3d" -> com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.VIRTUAL_BOY_GUNMETAL_PRO
                    "atomic_smoke_3d" -> com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.VIRTUAL_BOY_TOKYO_NIGHT
                    "pearl_white_3d" -> com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.VIRTUAL_BOY_STORM_CYBER
                    else -> com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.VIRTUAL_BOY_CLASSIC
                }
            }
        } else {
            com.storm3ds.emulator.ui.emulator.skin.ConsoleSkinTheme.fromKey(skinType)
        }
        consoleSkinThemeState.value = resolvedSkin
        consoleSkinEnabledState.value = skinEnabled

        val modelCode = prefs.getString("3ds_console_model", "-1")?.toIntOrNull() ?: -1
        val isNew3ds = prefs.getBoolean("system_is_new_3ds", true)
        binding.viewLayoutControls.activePlatform = if (isVbRunning) "virtual_boy" else if (isNew3ds) "new3ds" else "3ds"
        binding.viewLayoutControls.invalidateInputControlViews()
        bezelSystemState.value = com.storm3ds.emulator.ui.emulator.bezel.BezelSystem.detect(
            isVirtualBoy = isVbRunning,
            isNew3ds = isNew3ds,
            consoleModel = modelCode,
        )
        bezelStyleState.value = com.storm3ds.emulator.ui.emulator.bezel.ConsoleBezelStyle.fromKey(
            prefs.getString("video_bezel_style", "auto_system")
        )
        bezelOpacityState.value = prefs.getInt("video_bezel_opacity", 100).coerceIn(30, 100)
        bezelCustomImageState.value = com.storm3ds.emulator.ui.emulator.bezel.readCustomBezelImageUri(prefs)
        bezelEnabledState.value = bezelEnabled

        val frameOverlayActive = skinEnabled || bezelEnabled
        if (!frameOverlayActive) {
            binding.layoutConsoleSkin.visibility = View.GONE
        } else if (isSoftInputLayoutInstantiated && hasResolvedScreenAreasAfterSoftInput && hasInstantiatedScreenViews()) {
            binding.layoutConsoleSkin.visibility = View.VISIBLE
            binding.layoutConsoleSkin.requestLayout()
            binding.layoutConsoleSkin.invalidate()
            if (consoleSkinAreasState.value == null) {
                binding.layoutConsoleSkin.post {
                    if (!isClosingEmulator && !isFrameRenderCoordinatorStopped) {
                        updateRendererScreenAreas()
                    }
                }
            }
        } else {
            binding.layoutConsoleSkin.visibility = View.INVISIBLE
        }
        val shiftPx = (14f * resources.displayMetrics.density).toInt()
        binding.viewLayoutControls.applyConsoleSkinButtonShift(skinEnabled, shiftPx)
        runCatching {
            val shaderFilterMode = (prefs.getString("video_retroarch_shader_filter", "0") ?: "0").toIntOrNull()?.coerceIn(0, 2) ?: 0
            val shaderScaleMode = (prefs.getString("video_retroarch_shader_scale", "0") ?: "0").toIntOrNull()?.coerceIn(0, 4) ?: 0
            MelonEmulator.configureRetroArchShaderOptions(shaderFilterMode, shaderScaleMode)
            MelonEmulator.setMicrophoneAgcEnabled(prefs.getBoolean("mic_agc_noise_gate_enabled", true))
            MelonEmulator.setMicrophoneNoiseGateThreshold(prefs.getInt("mic_noise_gate_threshold", 25))
            MelonEmulator.setDisplayLcdGridMode(settingsRepository.getDisplayLcdGridMode())
            MelonEmulator.setMuteOnFastForwardEnabled(viewModel.isMuteOnFastForwardEnabled())
        }
    }

    private fun romSettingsMenuLabel(title: String, value: String): String {
        return "$title: $value"
    }

    private fun showRomVideoFilteringDialog(
        renderer: VideoRenderer,
        selectedFiltering: VideoFiltering?,
        hasValidRetroArchShaderRoot: Boolean,
    ) {
        val allFilteringOptions = resources.getStringArray(R.array.video_filtering_options)
        val items = listOf(null) + VideoFiltering.entries.filter { filtering ->
            filtering.isSupportedByRenderer(renderer) &&
                (filtering != VideoFiltering.RETROARCH || hasValidRetroArchShaderRoot)
        }
        val labels = items.map { filtering ->
            filtering?.let { allFilteringOptions.getOrNull(it.ordinal) ?: it.name } ?: getString(R.string.use_global_preference)
        }.toTypedArray()
        val checkedItem = items.indexOf(selectedFiltering).coerceAtLeast(0)

        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.filter),
                labels = labels.toList(),
                selectedIndex = checkedItem,
                onSelect = { which ->
                    viewModel.onRunningRomVideoFilteringSelected(items[which])
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun showRomShaderGalleryDialog(
        renderer: VideoRenderer,
        initialFiltering: VideoFiltering?,
        initialPresetPath: String?,
        initialParameters: String?,
    ) {
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
        val effectiveFilteringKey = initialFiltering?.name?.lowercase()
            ?: prefs.getString("video_filtering", "quilez")
            ?: "quilez"
        val effectivePresetPath = initialPresetPath
            ?: prefs.getString("video_retroarch_shader_preset", null)
        val effectiveParams = initialParameters
            ?: prefs.getString("video_retroarch_shader_parameters", null)
            ?: ""

        fun applyTemporaryNativeShader(filteringKey: String, presetPath: String?) {
            if (filteringKey == "retroarch" && !presetPath.isNullOrBlank()) {
                val resolved = com.storm3ds.emulator.ui.settings.RetroArchShaderDialogs.resolvePresetFilePath(this, presetPath)
                    ?: presetPath
                runCatching {
                    com.storm3ds.emulator.nativebridge.NativeLibrary.configureLibrashader(
                        true,
                        resolved,
                        effectiveParams,
                        false,
                    )
                }
            } else {
                runCatching {
                    com.storm3ds.emulator.nativebridge.NativeLibrary.configureLibrashader(
                        false,
                        "",
                        "",
                        false,
                    )
                }
            }
        }

        lifecycleScope.launch {
            val capturedBitmap = withContext(Dispatchers.IO) {
                captureCurrentSurfaceBitmapSync(640, 360)
            }
            if (isFinishing || isDestroyed) return@launch
            com.storm3ds.emulator.ui.settings.RetroArchShaderDialogs.showShaderGalleryDialog(
                context = this@EmulatorActivity,
                renderer = renderer,
                initialFiltering = effectiveFilteringKey,
                initialPresetPath = effectivePresetPath,
                allowUseGlobal = true,
                liveGameBitmap = capturedBitmap,
                onLivePreview = { previewFiltering, previewPreset ->
                    applyTemporaryNativeShader(previewFiltering, previewPreset)
                },
                onCancelPreview = {
                    applyTemporaryNativeShader(effectiveFilteringKey, effectivePresetPath)
                },
                onApply = { chosenFiltering, chosenPreset, _ ->
                    if (chosenFiltering == "__use_global__") {
                        viewModel.onRunningRomVideoFilteringSelected(null)
                        viewModel.onRunningRomRetroArchPresetPathSelected(null)
                    } else {
                        val mappedFiltering = VideoFiltering.entries.firstOrNull {
                            it.name.equals(chosenFiltering, ignoreCase = true)
                        }
                        if (mappedFiltering != null) {
                            viewModel.onRunningRomVideoFilteringSelected(mappedFiltering)
                        }
                        if (!chosenPreset.isNullOrBlank()) {
                            viewModel.onRunningRomRetroArchPresetPathSelected(chosenPreset)
                        } else if (mappedFiltering != VideoFiltering.RETROARCH) {
                            viewModel.onRunningRomRetroArchPresetPathSelected(null)
                        }
                    }
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            )
        }
    }

    private fun showRomRetroArchPresetPathDialog(
        hasValidRetroArchShaderRoot: Boolean,
        selectedPresetPath: String?,
    ) {
        if (!hasValidRetroArchShaderRoot) {
            Toast.makeText(this, R.string.retroarch_shader_root_not_valid, Toast.LENGTH_LONG).show()
            return
        }
        val activeRenderer = currentRuntimeRendererConfiguration?.renderer ?: VideoRenderer.VULKAN
        val activeParams = currentRuntimeRendererConfiguration?.retroArchShader?.parameterOverrides
            ?.entries
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString("\n") { "${it.key}=${it.value}" }
        showRomShaderGalleryDialog(
            renderer = activeRenderer,
            initialFiltering = VideoFiltering.RETROARCH,
            initialPresetPath = selectedPresetPath,
            initialParameters = activeParams,
        )
    }

    private fun showRomRetroArchParametersDialog(
        hasValidRetroArchShaderRoot: Boolean,
        selectedParameters: String?,
    ) {
        if (!hasValidRetroArchShaderRoot) {
            Toast.makeText(this, R.string.retroarch_shader_root_not_valid, Toast.LENGTH_LONG).show()
            return
        }
        val activePresetPath = currentRuntimeRendererConfiguration?.retroArchShader?.presetPath
            ?: androidx.preference.PreferenceManager.getDefaultSharedPreferences(this)
                .getString("video_retroarch_shader_preset", null)
        com.storm3ds.emulator.ui.settings.RetroArchShaderDialogs.showShaderParametersDialog(
            context = this,
            rawPresetPath = activePresetPath,
            currentParamsText = selectedParameters,
            onLiveChanged = { liveParams ->
                if (!activePresetPath.isNullOrBlank()) {
                    val resolved = com.storm3ds.emulator.ui.settings.RetroArchShaderDialogs.resolvePresetFilePath(this, activePresetPath)
                        ?: activePresetPath
                    runCatching {
                        com.storm3ds.emulator.nativebridge.NativeLibrary.configureLibrashader(
                            true,
                            resolved,
                            liveParams,
                            false,
                        )
                    }
                }
            },
            onSaved = { savedParams ->
                viewModel.onRunningRomRetroArchParametersSelected(savedParams.ifBlank { null })
                handler.post { refreshRomSettingsMenuIfOpen() }
            },
        )
    }

    private fun showRomMicSourceDialog(selectedMicSource: RuntimeMicSource) {
        val micOptions = resources.getStringArray(R.array.game_runtime_mic_source_options)
        val items = RuntimeMicSource.entries.toList()
        val labels = items.map { micSource ->
            micOptions[micSource.ordinal]
        }.toTypedArray()
        val checkedItem = items.indexOf(selectedMicSource).coerceAtLeast(0)

        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.microphone_source),
                labels = labels.toList(),
                selectedIndex = checkedItem,
                onSelect = { which ->
                    viewModel.onRunningRomMicSourceSelected(items[which])
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun vulkanDebugViewModeLabels(): List<String> {
        return listOf(
            getString(R.string.vulkan_debug_view_normal),
            getString(R.string.vulkan_debug_view_only_3d),
            getString(R.string.vulkan_debug_view_only_2d),
            getString(R.string.vulkan_debug_view_composition_mask),
        )
    }

    private fun vulkanDebugViewModeLabel(mode: Int): String {
        val labels = vulkanDebugViewModeLabels()
        return labels.getOrElse(mode.coerceIn(0, labels.lastIndex)) { labels.first() }
    }

    private fun showVulkanDebugViewModeChoiceOverlay() {
        val labels = vulkanDebugViewModeLabels()
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.vulkan_debug_view_mode_title),
                labels = labels,
                selectedIndex = currentVulkanDebugViewMode.coerceIn(0, labels.lastIndex),
                onSelect = { which ->
                    currentVulkanDebugViewMode = which.coerceIn(0, 3)
                    runCatching { MelonEmulator.setVulkanDebugViewMode(currentVulkanDebugViewMode) }
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun showVulkanDebugViewModeDialog() {
        val labels = vulkanDebugViewModeLabels().toTypedArray()
        AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(R.string.vulkan_debug_view_mode_title)
            .setSingleChoiceItems(labels, currentVulkanDebugViewMode.coerceIn(0, labels.lastIndex)) { dialog, which ->
                currentVulkanDebugViewMode = which.coerceIn(0, 3)
                runCatching { MelonEmulator.setVulkanDebugViewMode(currentVulkanDebugViewMode) }
                onRendererDebugControlApplied()
                dialog.dismiss()
                handler.post { showRendererDebugMenu() }
            }
            .setNegativeButton(R.string.cancel) { _, _ ->
                handler.post { showRendererDebugMenu() }
            }
            .create().showImmersive()
    }

    private fun dumpVulkanDebugReportFromMenu() {
        lifecycleScope.launch(Dispatchers.IO) {
            val outDir = File(DEFAULT_VULKAN_DEBUG_DIR).apply { mkdirs() }.absolutePath
            val ok = runCatching { MelonEmulator.dumpVulkanDebugReport(outDir) }.getOrDefault(false)
            withContext(Dispatchers.Main) {
                val msg = if (ok) {
                    getString(R.string.vulkan_debug_dump_report_success, outDir)
                } else {
                    getString(R.string.vulkan_debug_dump_report_failed)
                }
                Toast.makeText(this@EmulatorActivity, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun applyVulkanCompatibilityProfileForRom(rom: Rom) {
        settingsRepository.setActiveRomContext(
            gameCode = rom.gameCode,
            romName = rom.config.customName ?: rom.name,
            fileName = rom.fileName,
        )
        VulkanCompatibilityDatabase.applyRuntimeControlsForRom(
            context = this,
            gameCode = rom.gameCode,
            romName = rom.config.customName ?: rom.name,
            fileName = rom.fileName,
            autoselectEnabled = settingsRepository.isVulkanCompatAutoselectEnabled(),
            userCompositorMode = settingsRepository.getVulkanCompositorMode(),
            userThickEdges = settingsRepository.isVulkanThickHighResEdgesEnabled(),
        )
        runCatching {
            MelonEmulator.setVulkanDepth3DMode(settingsRepository.getVulkan3dDepthMode())
            MelonEmulator.setVulkanDepth3DStrength(settingsRepository.getVulkan3dDepthStrength())
            MelonEmulator.setVulkanSsaoEnabled(settingsRepository.isVulkanSsaoEnabled())
            MelonEmulator.setDisplayColorProfile(settingsRepository.getDisplayColorProfile())
            MelonEmulator.setHingeGapPixels(settingsRepository.getHingeGapPixels())
        }
    }

    private val stereoModeUiOrder = listOf(0, 7, 3, 1, 2, 4, 5, 6)

    private fun vulkan3dDepthModeLabels(): List<String> =
        resources.getStringArray(R.array.video_vulkan_3d_depth_mode_options).toList()

    private fun vulkan3dDepthModeLabel(mode: Int): String {
        val labels = vulkan3dDepthModeLabels()
        val idx = stereoModeUiOrder.indexOf(mode).let { if (it < 0) 0 else it }
        return labels.getOrElse(idx.coerceIn(0, labels.lastIndex)) { labels.first() }
    }

    private fun showVulkan3dDepthModeChoiceOverlay() {
        val labels = vulkan3dDepthModeLabels()
        val currentMode = settingsRepository.getVulkan3dDepthMode()
        val selectedIdx = stereoModeUiOrder.indexOf(currentMode).let { if (it < 0) 0 else it }.coerceIn(0, labels.lastIndex)
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.video_vulkan_3d_depth_mode_title),
                labels = labels,
                selectedIndex = selectedIdx,
                onSelect = { which ->
                    val mode = stereoModeUiOrder.getOrElse(which) { 0 }.coerceIn(0, 7)
                    settingsRepository.setVulkan3dDepthMode(mode)
                    val parallax = (mode == com.storm3ds.emulator.nativebridge.NativeLibrary.StereoMode.GYRO_PARALLAX.nativeValue)
                    if (parallax && settingsRepository.getVulkan3dDepthStrength() <= 0) {
                        settingsRepository.setVulkan3dDepthStrength(50)
                    }
                    motionSensorManager.threeDParallaxEnabled = parallax
                    if (parallax) {
                        motionSensorManager.calibrateCenter()
                        motionSensorManager.startListening()
                    }
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun showVulkan3dDepthStrengthChoiceOverlay() {
        val options = listOf(25, 50, 75, 100)
        val labels = options.map { "$it%" }
        val currentStrength = settingsRepository.getVulkan3dDepthStrength()
        val selectedIdx = options.indexOfFirst { it >= currentStrength }.let { if (it < 0) 1 else it }
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.video_vulkan_3d_depth_strength_title),
                labels = labels,
                selectedIndex = selectedIdx,
                onSelect = { which ->
                    val strength = options.getOrElse(which) { 50 }
                    settingsRepository.setVulkan3dDepthStrength(strength)
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun displayColorProfileLabels(): List<String> = listOf(
        getString(R.string.video_ds_color_profile_standard),
        getString(R.string.video_ds_color_profile_ds_phat),
        getString(R.string.video_ds_color_profile_ds_lite),
        getString(R.string.video_ds_color_profile_dsi_xl),
    )

    private fun displayColorProfileLabel(profile: Int): String {
        val labels = displayColorProfileLabels()
        return labels.getOrElse(profile.coerceIn(0, labels.lastIndex)) { labels.first() }
    }

    private fun showDisplayColorProfileChoiceOverlay() {
        val labels = displayColorProfileLabels()
        val current = settingsRepository.getDisplayColorProfile().coerceIn(0, labels.lastIndex)
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.video_ds_color_profile_title),
                labels = labels,
                selectedIndex = current,
                onSelect = { which ->
                    settingsRepository.setDisplayColorProfile(which.coerceIn(0, 3))
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun hingeGapOptions(): List<Int> = listOf(0, 32, 64, 90)

    private fun hingeGapLabels(): List<String> = listOf(
        getString(R.string.video_ds_hinge_gap_0),
        getString(R.string.video_ds_hinge_gap_32),
        getString(R.string.video_ds_hinge_gap_64),
        getString(R.string.video_ds_hinge_gap_90),
    )

    private fun hingeGapLabel(pixels: Int): String {
        val idx = hingeGapOptions().indexOf(pixels).let { if (it < 0) 0 else it }
        return hingeGapLabels()[idx]
    }

    private fun showHingeGapChoiceOverlay() {
        val options = hingeGapOptions()
        val labels = hingeGapLabels()
        val currentIdx = options.indexOf(settingsRepository.getHingeGapPixels()).let { if (it < 0) 0 else it }
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.video_ds_hinge_gap_title),
                labels = labels,
                selectedIndex = currentIdx,
                onSelect = { which ->
                    val px = options.getOrElse(which) { 0 }
                    settingsRepository.setHingeGapPixels(px)
                    updateRendererScreenAreas()
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun showIrPedometerChoiceOverlay() {
        val pedometerActive = peripheralSensorBridge.isPedometerActive.value
        val toggleLabel = if (pedometerActive) {
            getString(R.string.pedometer_real_sensor_title) + " (" + getString(R.string.on).uppercase() + ")"
        } else {
            getString(R.string.pedometer_real_sensor_title) + " (" + getString(R.string.off).uppercase() + ")"
        }
        val labels = listOf(
            toggleLabel,
            getString(R.string.compat_ir_pedometer_add_100),
            getString(R.string.compat_ir_pedometer_add_500),
            getString(R.string.compat_ir_pedometer_add_1000),
            getString(R.string.compat_ir_pedometer_add_5000),
            getString(R.string.compat_ir_pedometer_reset),
        )
        pushConsoleOverlay(
            ConsoleOverlayNode.Choice(
                title = getString(R.string.compat_ir_pedometer_title),
                labels = labels,
                selectedIndex = 0,
                onSelect = { which ->
                    when (which) {
                        0 -> {
                            if (pedometerActive) {
                                peripheralSensorBridge.stopStepCounter()
                                android.widget.Toast.makeText(this@EmulatorActivity, R.string.pedometer_real_sensor_disabled, android.widget.Toast.LENGTH_SHORT).show()
                            } else {
                                if (peripheralSensorBridge.hasActivityRecognitionPermission()) {
                                    peripheralSensorBridge.startStepCounter()
                                    android.widget.Toast.makeText(this@EmulatorActivity, R.string.pedometer_real_sensor_enabled, android.widget.Toast.LENGTH_SHORT).show()
                                } else {
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                        requestActivityRecognitionPermissionLauncher.launch(android.Manifest.permission.ACTIVITY_RECOGNITION)
                                    }
                                }
                            }
                        }
                        1 -> runCatching { MelonEmulator.addIrPedometerSteps(100) }
                        2 -> runCatching { MelonEmulator.addIrPedometerSteps(500) }
                        3 -> runCatching { MelonEmulator.addIrPedometerSteps(1000) }
                        4 -> runCatching { MelonEmulator.addIrPedometerSteps(5000) }
                        5 -> runCatching { MelonEmulator.setIrPedometerStepCount(0) }
                    }
                    handler.post { refreshRomSettingsMenuIfOpen() }
                },
            ),
        )
    }

    private fun handleDebugCaptureIntent(outputDir: String) {
        lifecycleScope.launch(Dispatchers.IO) {
            val dir = File(outputDir).apply { mkdirs() }
            val reportOk = runCatching { MelonEmulator.dumpVulkanDebugReport(dir.absolutePath) }.getOrDefault(false)
            val screenshotBitmap = runCatching { viewModel.captureScreenshot() }.getOrNull()
            var screenshotSaved = false
            if (screenshotBitmap != null) {
                screenshotSaved = runCatching {
                    val frameFile = File(dir, "frame.png")
                    FileOutputStream(frameFile).use { out ->
                        screenshotBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                    true
                }.getOrDefault(false)
            }
            runCatching {
                val statusJson = org.json.JSONObject().apply {
                    put("timestamp", System.currentTimeMillis())
                    put("outputDir", dir.absolutePath)
                    put("reportSuccess", reportOk)
                    put("screenshotSaved", screenshotSaved)
                    put("debugViewMode", currentVulkanDebugViewMode)
                }
                File(dir, "capture_done.json").writeText(statusJson.toString(2), Charsets.UTF_8)
            }
        }
    }

    private fun showRendererDebugMenu() {
        showRendererDebugListDialog(
            title = getString(R.string.renderer_debug_menu),
            entries = buildList {
                add(RendererDebugMenuEntry(getString(R.string.renderer_debug_capture)) { viewModel.dumpRendererDebugCapture() })
                add(
                    RendererDebugMenuEntry(
                        "${getString(R.string.vulkan_debug_view_mode_title)}: ${vulkanDebugViewModeLabel(currentVulkanDebugViewMode)}"
                    ) {
                        handler.post { showVulkanDebugViewModeDialog() }
                    },
                )
                add(
                    RendererDebugMenuEntry(getString(R.string.vulkan_debug_dump_report)) {
                        dumpVulkanDebugReportFromMenu()
                    },
                )
                if (isDebuggableBuild()) {
                    add(
                        RendererDebugMenuEntry(rendererDebugPauseLabel()) {
                            toggleRendererDebugPauseEmulation()
                            handler.post { showRendererDebugMenu() }
                        },
                    )
                    add(
                        RendererDebugMenuEntry(getString(R.string.renderer_2d_debug_controls)) {
                            syncRendererDebugEmulationMode()
                            handler.post { showRenderer2DDebugControlsDialog() }
                        },
                    )
                    add(
                        RendererDebugMenuEntry(getString(R.string.renderer_3d_debug_controls)) {
                            syncRendererDebugEmulationMode()
                            handler.post { showRenderer3DDebugControlsDialog() }
                        },
                    )
                }
            },
            backAction = null,
        )
    }

    private fun isDebuggableBuild(): Boolean {
        return (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }

    private fun showRenderer2DDebugControlsDialog() {
        if (!isDebuggableBuild()) {
            return
        }

        showRendererDebugListDialog(
            title = getString(R.string.renderer_2d_debug_controls),
            entries = buildList {
                add(RendererDebugMenuEntry("Background mode override") { handler.post { showRenderer2DModeOverrideDialog() } })
                add(RendererDebugMenuEntry("Packed compMode override") { handler.post { showRenderer2DCompModeOverrideDialog() } })
                add(RendererDebugMenuEntry("BG layers and priorities") { handler.post { showRenderer2DBgLayerDialog() } })
                add(RendererDebugMenuEntry("Background type enables") { handler.post { showRenderer2DBackgroundTypeDialog() } })
                add(RendererDebugMenuEntry("OBJ / Sprites layers") { handler.post { showRenderer2DObjectDialog() } })
                add(RendererDebugMenuEntry(getString(R.string.renderer_2d_debug_controls_reset)) { resetRenderer2DDebugControlState() })
            },
            backAction = { showRendererDebugMenu() },
        )
    }

    private fun rendererDebugPauseLabel(): String {
        return "Pause Emulation: ${if (rendererDebugPauseEmulation) getString(R.string.on) else getString(R.string.off)}"
    }

    private fun toggleRendererDebugPauseEmulation() {
        if (!isDebuggableBuild()) {
            return
        }

        rendererDebugPauseEmulation = !rendererDebugPauseEmulation
        syncRendererDebugEmulationMode()
    }

    private fun syncRendererDebugEmulationMode() {
        if (rendererDebugPauseEmulation) {
            viewModel.pauseEmulator(false)
        } else {
            viewModel.resumeEmulator()
        }
    }

    private fun onRendererDebugControlApplied() {
        if (!isDebuggableBuild()) {
            return
        }

        if (!rendererDebugPauseEmulation) {
            return
        }

        stepRendererDebugForwardFrame()
    }

    private fun stepRendererDebugForwardFrame() {
        if (!isDebuggableBuild()) {
            return
        }

        if (!rendererDebugPauseEmulation) {
            return
        }

        viewModel.debugStepFrame()
    }

    private fun showRendererDebugListDialog(
        title: String,
        entries: List<RendererDebugMenuEntry>,
        backAction: (() -> Unit)?,
    ) {
        val showRuntimeButtons = isDebuggableBuild() && backAction != null
        activeOverlays.addActiveOverlay(EmulatorOverlay.PAUSE_MENU)
        val dialog = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(title)
            .setItems(entries.map { it.title }.toTypedArray()) { _, which ->
                entries[which].action()
            }
            .apply {
                if (backAction != null) {
                    setNegativeButton(R.string.navigate_back, null)
                }
                if (showRuntimeButtons) {
                    setNeutralButton(rendererDebugPauseLabel(), null)
                    setPositiveButton(getString(R.string.frame_advance_plus_1), null)
                }
            }
            .setOnDismissListener {
                activeOverlays.removeActiveOverlay(EmulatorOverlay.PAUSE_MENU)
            }
            .setOnCancelListener {
                syncRendererDebugEmulationMode()
            }
            .create()

        dialog.setOnShowListener {
            if (backAction != null) {
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
                    dialog.dismiss()
                    handler.post(backAction)
                }
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                toggleRendererDebugPauseEmulation()
                updateRendererDebugRuntimeButtons(dialog)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                stepRendererDebugForwardFrame()
            }
            updateRendererDebugRuntimeButtons(dialog)
        }
        dialog.showImmersive()
    }

    private fun showRendererDebugScrollDialog(
        title: String,
        scrollView: ScrollView,
        backAction: () -> Unit,
    ) {
        if (!isDebuggableBuild()) {
            return
        }

        activeOverlays.addActiveOverlay(EmulatorOverlay.PAUSE_MENU)
        val dialog = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(title)
            .setView(scrollView)
            .setNegativeButton(R.string.navigate_back, null)
            .apply {
                setNeutralButton(rendererDebugPauseLabel(), null)
                setPositiveButton(getString(R.string.frame_advance_plus_1), null)
            }
            .setOnDismissListener {
                activeOverlays.removeActiveOverlay(EmulatorOverlay.PAUSE_MENU)
            }
            .setOnCancelListener {
                syncRendererDebugEmulationMode()
            }
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setOnClickListener {
                dialog.dismiss()
                handler.post(backAction)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener {
                toggleRendererDebugPauseEmulation()
                updateRendererDebugRuntimeButtons(dialog)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setOnClickListener {
                stepRendererDebugForwardFrame()
            }
            updateRendererDebugRuntimeButtons(dialog)
        }
        dialog.showImmersive()
    }

    private fun updateRendererDebugRuntimeButtons(dialog: AlertDialog) {
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.text = rendererDebugPauseLabel()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = rendererDebugPauseEmulation
    }

    private fun showRenderer2DModeOverrideDialog() {
        showRendererDebugListDialog(
            title = "Background mode override",
            entries = listOf(
                RendererDebugMenuEntry("Engine A (Main) BG mode") {
                    handler.post { showRenderer2DModeEngineDialog(mainEngine = true) }
                },
                RendererDebugMenuEntry("Engine B (Sub) BG mode") {
                    handler.post { showRenderer2DModeEngineDialog(mainEngine = false) }
                },
            ),
            backAction = { showRenderer2DDebugControlsDialog() },
        )
    }

    private fun showRenderer2DModeEngineDialog(mainEngine: Boolean) {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        val title = if (mainEngine) "Engine A (Main) BG mode" else "Engine B (Sub) BG mode"
        addRenderer2DSection(content, title)
        addRenderer2DDescription(
            content,
            "Forces the Nintendo 3DS BG mode used by `DrawScanline_BGOBJ`. Native keeps `CurUnit->DispCnt & 0x7`.",
        )
        addRenderer2DModeGroup(
            parent = content,
            title = title,
            selectedMode = if (mainEngine) state.mainForcedMode else state.subForcedMode,
            includeMode6 = mainEngine,
        ) {
            if (mainEngine) {
                state.mainForcedMode = it
            } else {
                state.subForcedMode = it
            }
            applyRenderer2DDebugControlState(state)
        }

        showRendererDebugScrollDialog(title, scrollView) {
            showRenderer2DModeOverrideDialog()
        }
    }

    private fun showRenderer2DCompModeOverrideDialog() {
        showRendererDebugListDialog(
            title = "Packed compMode override",
            entries = listOf(
                RendererDebugMenuEntry("Top screen compMode") {
                    handler.post { showRenderer2DCompModeScreenDialog(topScreen = true) }
                },
                RendererDebugMenuEntry("Bottom screen compMode") {
                    handler.post { showRenderer2DCompModeScreenDialog(topScreen = false) }
                },
            ),
            backAction = { showRenderer2DDebugControlsDialog() },
        )
    }

    private fun showRenderer2DCompModeScreenDialog(topScreen: Boolean) {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        val title = if (topScreen) "Top screen compMode" else "Bottom screen compMode"
        addRenderer2DSection(content, title)
        addRenderer2DDescription(
            content,
            "Forces the compositor mode stored in the packed control plane. Native keeps the value produced by `DrawScanline_BGOBJ`; the override is applied independently to top and bottom snapshots before Vulkan consumes them.",
        )
        addRenderer2DCompModeGroup(
            parent = content,
            title = title,
            selectedMode = if (topScreen) state.topForcedCompMode else state.bottomForcedCompMode,
        ) {
            if (topScreen) {
                state.topForcedCompMode = it
            } else {
                state.bottomForcedCompMode = it
            }
            applyRenderer2DDebugControlState(state)
        }

        showRendererDebugScrollDialog(title, scrollView) {
            showRenderer2DCompModeOverrideDialog()
        }
    }

    private fun showRenderer2DBgLayerDialog() {
        showRendererDebugListDialog(
            title = "BG layers and priorities",
            entries = listOf(
                RendererDebugMenuEntry("Engine A (Main) BG layers") {
                    handler.post { showRenderer2DBgLayerEngineDialog(mainEngine = true) }
                },
                RendererDebugMenuEntry("Engine B (Sub) BG layers") {
                    handler.post { showRenderer2DBgLayerEngineDialog(mainEngine = false) }
                },
                RendererDebugMenuEntry("Engine A (Main) BG priorities") {
                    handler.post { showRenderer2DBgPriorityEngineDialog(mainEngine = true) }
                },
                RendererDebugMenuEntry("Engine B (Sub) BG priorities") {
                    handler.post { showRenderer2DBgPriorityEngineDialog(mainEngine = false) }
                },
            ),
            backAction = { showRenderer2DDebugControlsDialog() },
        )
    }

    private fun showRenderer2DBgLayerEngineDialog(mainEngine: Boolean) {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        val title = if (mainEngine) "Engine A (Main) BG layers" else "Engine B (Sub) BG layers"
        addRenderer2DSection(content, title)
        addRenderer2DDescription(
            content,
            "Disables individual BG0-BG3 draw gates before `DrawBG_*` or `DrawBG_3D`; this is independent from the game's DISPCNT enable bits.",
        )
        addRenderer2DBgLayerSwitches(
            parent = content,
            title = title,
            disabledMask = { if (mainEngine) state.disabledMainBgMask else state.disabledSubBgMask },
            updateDisabledMask = {
                if (mainEngine) {
                    state.disabledMainBgMask = it
                } else {
                    state.disabledSubBgMask = it
                }
                applyRenderer2DDebugControlState(state)
            },
        )

        showRendererDebugScrollDialog(title, scrollView) {
            showRenderer2DBgLayerDialog()
        }
    }

    private fun showRenderer2DBgPriorityEngineDialog(mainEngine: Boolean) {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        val title = if (mainEngine) "Engine A (Main) BG priorities" else "Engine B (Sub) BG priorities"
        addRenderer2DSection(content, title)
        addRenderer2DDescription(
            content,
            "Disables BG layers by Nintendo 3DS BGCNT priority bits 0-1. Priority 0 is closest to the viewer; priority 3 is furthest back.",
        )
        addRenderer2DPrioritySwitches(
            parent = content,
            title = title,
            disabledMask = { if (mainEngine) state.disabledMainBgPriorityMask else state.disabledSubBgPriorityMask },
            updateDisabledMask = {
                if (mainEngine) {
                    state.disabledMainBgPriorityMask = it
                } else {
                    state.disabledSubBgPriorityMask = it
                }
                applyRenderer2DDebugControlState(state)
            },
            descriptionPrefix = "BGCNT priority",
            codeDescription = "Code gate: `bgCnt[n] & 0x3` inside `DrawScanlineBGMode`.",
        )

        showRendererDebugScrollDialog(title, scrollView) {
            showRenderer2DBgLayerDialog()
        }
    }

    private fun showRenderer2DBackgroundTypeDialog() {
        showRendererDebugListDialog(
            title = "Background type enables",
            entries = listOf(
                RendererDebugMenuEntry("Tile background types") {
                    handler.post { showRenderer2DBackgroundTileTypesDialog() }
                },
                RendererDebugMenuEntry("Bitmap background types") {
                    handler.post { showRenderer2DBackgroundBitmapTypesDialog() }
                },
                RendererDebugMenuEntry("Special background types") {
                    handler.post { showRenderer2DBackgroundSpecialTypesDialog() }
                },
            ),
            backAction = { showRenderer2DDebugControlsDialog() },
        )
    }

    private fun showRenderer2DBackgroundTileTypesDialog() {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "Tile background types")
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_STATIC_BACKGROUND,
            title = "Static background",
            description = "Nintendo 3DS static BG. Code: `DrawBG_Text`; used by BG0/BG1 and by BG2/BG3 when the active mode selects text/static layers.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_AFFINE_BACKGROUND,
            title = "Affine background",
            description = "Nintendo 3DS affine BG. Code: `DrawBG_Affine`; used for BG2/BG3 in modes that select affine transform layers.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_AFFINE_EXTENDED_TILED_BACKGROUND,
            title = "Affine Extended background - tiled",
            description = "Nintendo 3DS affine extended tiled BG. Code: `DrawBG_Extended` with BGCNT bitmap bit clear; keeps the tile path with H/V flip support.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )

        showRendererDebugScrollDialog("Tile background types", scrollView) {
            showRenderer2DBackgroundTypeDialog()
        }
    }

    private fun showRenderer2DBackgroundBitmapTypesDialog() {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "Bitmap background types")
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_AFFINE_EXTENDED_BITMAP_256_BACKGROUND,
            title = "Affine Extended background - 256 colors bitmap",
            description = "Nintendo 3DS affine extended 256-color bitmap BG. Code: `DrawBG_Extended` bitmap path without direct-color bit; VRAM is treated as a paletted framebuffer.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_AFFINE_EXTENDED_DIRECT_COLOR_BACKGROUND,
            title = "Affine Extended background - direct color bitmap",
            description = "Nintendo 3DS affine extended direct-color bitmap BG. Code: `DrawBG_Extended` bitmap path with BGCNT direct-color bit; VRAM is treated as 15-bit direct color.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_LARGE_SCREEN_BACKGROUND,
            title = "Large screen background",
            description = "Nintendo 3DS large screen BG. Code: `DrawBG_Large`; mode 6 BG2 large framebuffer path, available only on Engine A (Main).",
            applyState = { applyRenderer2DDebugControlState(state) },
        )

        showRendererDebugScrollDialog("Bitmap background types", scrollView) {
            showRenderer2DBackgroundTypeDialog()
        }
    }

    private fun showRenderer2DBackgroundSpecialTypesDialog() {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "Special background types")
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_3D_BACKGROUND,
            title = "3D background",
            description = "Nintendo 3DS 3D background layer. Code: `DrawBG_3D`; Engine A BG0 placeholder/output used to composite GPU3D with the 2D BG/OBJ stack.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )

        showRendererDebugScrollDialog("Special background types", scrollView) {
            showRenderer2DBackgroundTypeDialog()
        }
    }

    private fun showRenderer2DObjectDialog() {
        showRendererDebugListDialog(
            title = "OBJ / Sprites",
            entries = listOf(
                RendererDebugMenuEntry("OBJ master") { handler.post { showRenderer2DObjectMasterDialog() } },
                RendererDebugMenuEntry("OBJ priority enables") { handler.post { showRenderer2DObjectPriorityDialog() } },
                RendererDebugMenuEntry("OBJ OAM order / Z buckets") { handler.post { showRenderer2DObjectOrderDialog() } },
                RendererDebugMenuEntry("OBJ vertical bands") { handler.post { showRenderer2DObjectBandDialog() } },
                RendererDebugMenuEntry("OBJ transform and storage type") { handler.post { showRenderer2DObjectTypeDialog() } },
                RendererDebugMenuEntry("OBJ effects and masks") { handler.post { showRenderer2DObjectEffectsDialog() } },
            ),
            backAction = { showRenderer2DDebugControlsDialog() },
        )
    }

    private fun showRenderer2DObjectMasterDialog() {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "OBJ master")
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_OBJECTS,
            title = "OBJ (Objects / Sprites)",
            description = "Nintendo 3DS sprites from OAM. Code: `DrawSprites`, `DrawSprite_Normal`, `DrawSprite_Rotscale` and `InterleaveSprites`; covers tiled and bitmap OBJ pixels.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )

        showRendererDebugScrollDialog("OBJ master", scrollView) {
            showRenderer2DObjectDialog()
        }
    }

    private fun showRenderer2DObjectPriorityDialog() {
        showRendererDebugListDialog(
            title = "OBJ priority enables",
            entries = listOf(
                RendererDebugMenuEntry("Engine A (Main) OBJ priorities") {
                    handler.post { showRenderer2DObjectPriorityEngineDialog(mainEngine = true) }
                },
                RendererDebugMenuEntry("Engine B (Sub) OBJ priorities") {
                    handler.post { showRenderer2DObjectPriorityEngineDialog(mainEngine = false) }
                },
            ),
            backAction = { showRenderer2DObjectDialog() },
        )
    }

    private fun showRenderer2DObjectPriorityEngineDialog(mainEngine: Boolean) {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        val title = if (mainEngine) "Engine A (Main) OBJ priorities" else "Engine B (Sub) OBJ priorities"
        addRenderer2DSection(content, "OBJ priority enables")
        addRenderer2DDescription(
            content,
            "Disables sprite layers by OAM Attribute 2 priority bits 10-11. Priority 0 is closest to the viewer; priority 3 is furthest back.",
        )
        addRenderer2DPrioritySwitches(
            parent = content,
            title = title,
            disabledMask = { if (mainEngine) state.disabledMainObjPriorityMask else state.disabledSubObjPriorityMask },
            updateDisabledMask = {
                if (mainEngine) {
                    state.disabledMainObjPriorityMask = it
                } else {
                    state.disabledSubObjPriorityMask = it
                }
                applyRenderer2DDebugControlState(state)
            },
            descriptionPrefix = "OBJ priority",
            codeDescription = "Code gate: `attrib[2] & 0x0C00`, then `InterleaveSprites(0x40000 | priority << 16)`.",
        )

        showRendererDebugScrollDialog(title, scrollView) {
            showRenderer2DObjectPriorityDialog()
        }
    }

    private fun showRenderer2DObjectOrderDialog() {
        showRendererDebugListDialog(
            title = "OBJ OAM order / Z buckets",
            entries = listOf(
                RendererDebugMenuEntry("Engine A (Main) OBJ OAM order") {
                    handler.post { showRenderer2DObjectOrderEngineDialog(mainEngine = true) }
                },
                RendererDebugMenuEntry("Engine B (Sub) OBJ OAM order") {
                    handler.post { showRenderer2DObjectOrderEngineDialog(mainEngine = false) }
                },
            ),
            backAction = { showRenderer2DObjectDialog() },
        )
    }

    private fun showRenderer2DObjectOrderEngineDialog(mainEngine: Boolean) {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        val title = if (mainEngine) "Engine A (Main) OBJ OAM order" else "Engine B (Sub) OBJ OAM order"
        addRenderer2DSection(content, "OBJ OAM order / Z buckets")
        addRenderer2DDescription(
            content,
            "Filters sprites by OAM index order. For equal OBJ priority, lower OAM indices are drawn later by `DrawSprites` and appear closer to the viewer; this gives practical Z-position control for composite sprites.",
        )
        addRenderer2DObjectOrderSwitches(
            parent = content,
            title = title,
            disabledMask = { if (mainEngine) state.disabledMainObjOrderMask else state.disabledSubObjOrderMask },
            updateDisabledMask = {
                if (mainEngine) {
                    state.disabledMainObjOrderMask = it
                } else {
                    state.disabledSubObjOrderMask = it
                }
                applyRenderer2DDebugControlState(state)
            },
        )

        showRendererDebugScrollDialog(title, scrollView) {
            showRenderer2DObjectOrderDialog()
        }
    }

    private fun showRenderer2DObjectBandDialog() {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "OBJ vertical bands")
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_OBJECT_UPPER_BAND,
            title = "OBJ upper band - Y 0..63",
            description = "Nintendo 3DS OBJ pixels and OBJ Window mask for the upper third of the current LCD. Code gate: `DrawSprites(line)` returns after clearing `OBJLine`/`OBJWindow` when `line < 64`.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_OBJECT_MIDDLE_BAND,
            title = "OBJ middle band - Y 64..127",
            description = "Nintendo 3DS OBJ pixels and OBJ Window mask for the middle third of the current LCD. Code gate: `DrawSprites(line)` line range 64..127.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_OBJECT_LOWER_BAND,
            title = "OBJ lower band - Y 128..191",
            description = "Nintendo 3DS OBJ pixels and OBJ Window mask for the lower third of the current LCD. Code gate: `DrawSprites(line)` line range 128..191.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )

        showRendererDebugScrollDialog("OBJ vertical bands", scrollView) {
            showRenderer2DObjectDialog()
        }
    }

    private fun showRenderer2DObjectTypeDialog() {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "OBJ transform and storage type")
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_REGULAR_OBJECT,
            title = "OBJ regular transform",
            description = "Nintendo 3DS non-affine OBJ. Code: `DrawSprite_Normal`; OAM Attribute 0 affine flag bit 8 is clear.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_AFFINE_OBJECT,
            title = "OBJ affine / rotscale transform",
            description = "Nintendo 3DS affine OBJ. Code: `DrawSprite_Rotscale`; OAM Attribute 0 affine flag bit 8 is set.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_TILED_4BPP_OBJECT,
            title = "OBJ tiled - 16 colors",
            description = "Nintendo 3DS tiled OBJ using 4bpp/16-color data. Code path in `DrawSprite_*` when Attribute 0 color mode bit 13 is clear.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_TILED_8BPP_OBJECT,
            title = "OBJ tiled - 256 colors",
            description = "Nintendo 3DS tiled OBJ using 8bpp/256-color data. Code path in `DrawSprite_*` when Attribute 0 color mode bit 13 is set.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_BITMAP_OBJECT,
            title = "OBJ bitmap",
            description = "Nintendo 3DS bitmap OBJ. Code path in `DrawSprite_*` when OAM Attribute 0 object mode bits 10-11 equal 3.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )

        showRendererDebugScrollDialog("OBJ transform and storage type", scrollView) {
            showRenderer2DObjectDialog()
        }
    }

    private fun showRenderer2DObjectEffectsDialog() {
        val state = readRenderer2DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "OBJ effects and masks")
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_BLENDED_OBJECT,
            title = "OBJ semi-transparent",
            description = "Nintendo 3DS semi-transparent OBJ. Code path in `DrawSprite_*` when OAM Attribute 0 object mode bits 10-11 equal 1.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_WINDOW_OBJECT,
            title = "OBJ Window",
            description = "Nintendo 3DS OBJ Window mask. Code: `DrawSprite_*<true>` fills `OBJWindow`; affects window clipping rather than visible color directly.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )
        addRenderer2DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_MOSAIC_OBJECT,
            title = "OBJ mosaic",
            description = "Nintendo 3DS OBJ using mosaic. Code: Attribute 0 mosaic bit 12 and `ApplySpriteMosaicX`.",
            applyState = { applyRenderer2DDebugControlState(state) },
        )

        showRendererDebugScrollDialog("OBJ effects and masks", scrollView) {
            showRenderer2DObjectDialog()
        }
    }

    private fun showRenderer3DDebugControlsDialog() {
        if (!isDebuggableBuild()) {
            return
        }

        showRendererDebugListDialog(
            title = getString(R.string.renderer_3d_debug_controls),
            entries = buildList {
                add(RendererDebugMenuEntry("Renderer output and primitive buckets") { handler.post { showRenderer3DPrimitiveDialog() } })
                add(RendererDebugMenuEntry("Polygon material and effects") { handler.post { showRenderer3DMaterialDialog() } })
                add(RendererDebugMenuEntry("Depth, fog and screen bands") { handler.post { showRenderer3DDepthAndBandDialog() } })
                add(RendererDebugMenuEntry(getString(R.string.renderer_3d_debug_controls_reset)) { resetRenderer3DDebugControlState() })
            },
            backAction = { showRendererDebugMenu() },
        )
    }

    private fun showRenderer3DPrimitiveDialog() {
        showRendererDebugListDialog(
            title = "Renderer output and primitives",
            entries = listOf(
                RendererDebugMenuEntry("3D renderer output") { handler.post { showRenderer3DOutputDialog() } },
                RendererDebugMenuEntry("Primitive buckets") { handler.post { showRenderer3DPrimitiveBucketDialog() } },
                RendererDebugMenuEntry("Blend buckets") { handler.post { showRenderer3DBlendBucketDialog() } },
            ),
            backAction = { showRenderer3DDebugControlsDialog() },
        )
    }

    private fun showRenderer3DOutputDialog() {
        val state = readRenderer3DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "3D renderer output")
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_RENDERER_OUTPUT,
            title = "3D renderer output",
            description = "Master GPU3D output gate. Code: Vulkan `buildGraphicsTriangleList` / `buildTriangleList`; disables all 3D polygons before raster queues are populated.",
        )

        showRendererDebugScrollDialog("3D renderer output", scrollView) {
            showRenderer3DPrimitiveDialog()
        }
    }

    private fun showRenderer3DPrimitiveBucketDialog() {
        val state = readRenderer3DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "Primitive buckets")
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_TRIANGLE_POLYGONS,
            title = "Triangle polygons",
            description = "Nintendo 3DS 3D polygon primitives. Code gate: `AcceleratedPrimitiveType::Triangles` or `polygon->Type != 1`.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_LINE_POLYGONS,
            title = "Line polygons",
            description = "Nintendo 3DS 3D line primitives expanded into quads for Vulkan. Code gate: `AcceleratedPrimitiveType::Lines` or `polygon->Type == 1`.",
        )

        showRendererDebugScrollDialog("Primitive buckets", scrollView) {
            showRenderer3DPrimitiveDialog()
        }
    }

    private fun showRenderer3DBlendBucketDialog() {
        val state = readRenderer3DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "Blend buckets")
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_OPAQUE_POLYGONS,
            title = "Opaque polygons",
            description = "Opaque GPU3D polygons. Code bucket: `GraphicsOpaqueDrawIndices`; alpha is 31 and the accelerated translucent flag is clear.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_TRANSLUCENT_POLYGONS,
            title = "Translucent polygons",
            description = "Translucent GPU3D polygons. Code bucket: `GraphicsAlphaDrawIndices`; includes accelerated translucent pass or polygon alpha below 31.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_SHADOW_MASK_POLYGONS,
            title = "Shadow mask polygons",
            description = "Nintendo 3DS shadow mask polygons. Code bucket: `GraphicsShadowMaskDrawIndices` and `AcceleratedPolygonFlagShadowMask`.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_SHADOW_POLYGONS,
            title = "Shadow polygons",
            description = "Nintendo 3DS shadow blend polygons. Code bucket: `GraphicsShadowDrawIndices` and `AcceleratedPolygonFlagShadow`.",
        )

        showRendererDebugScrollDialog("Blend buckets", scrollView) {
            showRenderer3DPrimitiveDialog()
        }
    }

    private fun showRenderer3DMaterialDialog() {
        showRendererDebugListDialog(
            title = "Polygon material and effects",
            entries = listOf(
                RendererDebugMenuEntry("Texture state") { handler.post { showRenderer3DTextureStateDialog() } },
                RendererDebugMenuEntry("Polygon mode") { handler.post { showRenderer3DPolygonModeDialog() } },
            ),
            backAction = { showRenderer3DDebugControlsDialog() },
        )
    }

    private fun showRenderer3DTextureStateDialog() {
        val state = readRenderer3DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "Texture state")
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_TEXTURED_POLYGONS,
            title = "Textured polygons",
            description = "GPU3D polygons with texture mapping enabled and non-zero texture format. Code gate: `RenderDispCnt` texture bit plus `TexParam >> 26`.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_UNTEXTURED_POLYGONS,
            title = "Untextured polygons",
            description = "GPU3D polygons without active texture sampling. Code path uses fallback/untextured material data in Vulkan raster shaders.",
        )

        showRendererDebugScrollDialog("Texture state", scrollView) {
            showRenderer3DMaterialDialog()
        }
    }

    private fun showRenderer3DPolygonModeDialog() {
        val state = readRenderer3DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "Polygon mode")
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_MODULATE_POLYGONS,
            title = "Modulation polygons",
            description = "Nintendo 3DS polygon mode 0 or untextured fallback. Code gate: `PolyAttr` blend mode not decal/toon-highlight.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_DECAL_POLYGONS,
            title = "Decal polygons",
            description = "Nintendo 3DS decal-style textured polygons. Code gate: textured polygon with `PolyAttr` blend mode bit 0 set.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_TOON_HIGHLIGHT_POLYGONS,
            title = "Toon / highlight polygons",
            description = "Nintendo 3DS toon/highlight polygon mode. Code gate: `PolyAttr` blend mode 2; Vulkan chooses toon or highlight from `RenderDispCnt`.",
        )

        showRendererDebugScrollDialog("Polygon mode", scrollView) {
            showRenderer3DMaterialDialog()
        }
    }

    private fun showRenderer3DDepthAndBandDialog() {
        showRendererDebugListDialog(
            title = "Depth, fog and screen bands",
            entries = listOf(
                RendererDebugMenuEntry("Depth and fog mode") { handler.post { showRenderer3DDepthModeDialog() } },
                RendererDebugMenuEntry("Screen bands") { handler.post { showRenderer3DScreenBandDialog() } },
            ),
            backAction = { showRenderer3DDebugControlsDialog() },
        )
    }

    private fun showRenderer3DDepthModeDialog() {
        val state = readRenderer3DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "Depth mode")
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_W_BUFFER_POLYGONS,
            title = "W-buffer polygons",
            description = "Nintendo 3DS W-buffer polygons. Code gate: `AcceleratedPolygonFlagWBuffer`; Vulkan uses perspective W depth interpolation.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_Z_BUFFER_POLYGONS,
            title = "Z-buffer polygons",
            description = "Nintendo 3DS Z-buffer polygons. Code gate: absence of `AcceleratedPolygonFlagWBuffer`; Vulkan uses screen-space linear Z depth.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_DEPTH_WRITE_POLYGONS,
            title = "Depth write polygons",
            description = "GPU3D polygons that update depth. Code gate: `PolyAttr` bit 11; disabling this removes depth-writing polygons from the draw queues.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_FOG_WRITE_POLYGONS,
            title = "Fog write polygons",
            description = "GPU3D polygons that write fog attributes. Code gate: `AcceleratedPolygonFlagFogWrite`; final fog pass consumes the attribute target.",
        )

        showRendererDebugScrollDialog("Depth and fog mode", scrollView) {
            showRenderer3DDepthAndBandDialog()
        }
    }

    private fun showRenderer3DScreenBandDialog() {
        val state = readRenderer3DDebugControlState()
        val (content, scrollView) = createRenderer2DScrollContent()

        addRenderer2DSection(content, "Screen bands")
        addRenderer2DDescription(
            content,
            "Filters whole 3D polygons by their Y range in the active render target. This is a coarse isolation tool: polygons spanning an enabled band remain whole.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_UPPER_BAND,
            title = "3D upper band - Y 0..63",
            description = "GPU3D polygons touching the upper third of the LCD. Code gate uses packed polygon Y bounds scaled to the current internal resolution.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_MIDDLE_BAND,
            title = "3D middle band - Y 64..127",
            description = "GPU3D polygons touching the middle third of the LCD. Code gate uses packed polygon Y bounds scaled to the current internal resolution.",
        )
        addRenderer3DFeatureSwitch(
            parent = content,
            state = state,
            flag = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_LOWER_BAND,
            title = "3D lower band - Y 128..191",
            description = "GPU3D polygons touching the lower third of the LCD. Code gate uses packed polygon Y bounds scaled to the current internal resolution.",
        )

        showRendererDebugScrollDialog("Screen bands", scrollView) {
            showRenderer3DDepthAndBandDialog()
        }
    }

    private fun createRenderer2DScrollContent(): Pair<LinearLayout, ScrollView> {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(8))
        }
        val scrollView = ScrollView(this).apply {
            addView(
                content,
                ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        return content to scrollView
    }

    private fun applyRenderer2DDebugControlState(state: Renderer2DDebugControlState) {
        if (!isDebuggableBuild()) {
            return
        }

        RendererDebugBridge.setRenderer2DDebugControls(
            state.mainForcedMode,
            state.subForcedMode,
            state.topForcedCompMode,
            state.bottomForcedCompMode,
            state.disabledMainBgMask,
            state.disabledSubBgMask,
            state.disabledMainBgPriorityMask,
            state.disabledSubBgPriorityMask,
            state.disabledMainObjPriorityMask,
            state.disabledSubObjPriorityMask,
            state.disabledMainObjOrderMask,
            state.disabledSubObjOrderMask,
            state.featureMask,
        )
        onRendererDebugControlApplied()
    }

    private fun resetRenderer2DDebugControlState() {
        applyRenderer2DDebugControlState(Renderer2DDebugControlState())
    }

    private fun applyRenderer3DDebugControlState(state: Renderer3DDebugControlState) {
        if (!isDebuggableBuild()) {
            return
        }

        RendererDebugBridge.setRenderer3DDebugControls(state.featureMask)
        onRendererDebugControlApplied()
    }

    private fun resetRenderer3DDebugControlState() {
        applyRenderer3DDebugControlState(Renderer3DDebugControlState())
    }

    private fun readRenderer2DDebugControlState(): Renderer2DDebugControlState {
        if (!isDebuggableBuild()) {
            return Renderer2DDebugControlState()
        }

        val state = RendererDebugBridge.getRenderer2DDebugControls()
        return if (state != null && state.size >= RENDERER_2D_STATE_SIZE) {
            Renderer2DDebugControlState(
                mainForcedMode = state[0],
                subForcedMode = state[1],
                topForcedCompMode = state[2],
                bottomForcedCompMode = state[3],
                disabledMainBgMask = state[4],
                disabledSubBgMask = state[5],
                disabledMainBgPriorityMask = state[6],
                disabledSubBgPriorityMask = state[7],
                disabledMainObjPriorityMask = state[8],
                disabledSubObjPriorityMask = state[9],
                disabledMainObjOrderMask = state[10],
                disabledSubObjOrderMask = state[11],
                featureMask = state[12],
            )
        } else {
            Renderer2DDebugControlState()
        }
    }

    private fun readRenderer3DDebugControlState(): Renderer3DDebugControlState {
        if (!isDebuggableBuild()) {
            return Renderer3DDebugControlState()
        }

        val state = RendererDebugBridge.getRenderer3DDebugControls()
        return if (state != null && state.size >= RENDERER_3D_STATE_SIZE) {
            Renderer3DDebugControlState(featureMask = state[0])
        } else {
            Renderer3DDebugControlState()
        }
    }

    private fun addRenderer2DModeGroup(
        parent: LinearLayout,
        title: String,
        selectedMode: Int,
        includeMode6: Boolean,
        onModeChanged: (Int) -> Unit,
    ) {
        addRenderer2DSubsection(parent, title)
        val modes = renderer2DDebugModeItems(includeMode6)
        val radioIds = mutableMapOf<Int, Int>()
        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }
        modes.forEach { modeItem ->
            val radioButton = RadioButton(this).apply {
                id = View.generateViewId()
                text = modeItem.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setSingleLine(false)
                ellipsize = null
                maxLines = 4
            }
            radioIds[radioButton.id] = modeItem.mode
            radioGroup.addView(
                radioButton,
                RadioGroup.LayoutParams(
                    RadioGroup.LayoutParams.MATCH_PARENT,
                    RadioGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        radioGroup.check(
            radioIds.entries.firstOrNull { it.value == selectedMode }?.key
                ?: radioIds.entries.first { it.value == RENDERER_2D_NATIVE_MODE }.key,
        )
        radioGroup.setOnCheckedChangeListener { _, checkedId ->
            radioIds[checkedId]?.let(onModeChanged)
        }
        parent.addView(radioGroup)
    }

    private fun addRenderer2DCompModeGroup(
        parent: LinearLayout,
        title: String,
        selectedMode: Int,
        onModeChanged: (Int) -> Unit,
    ) {
        addRenderer2DSubsection(parent, title)
        val modes = renderer2DDebugCompModeItems
        val radioIds = mutableMapOf<Int, Int>()
        val radioGroup = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
        }
        modes.forEach { modeItem ->
            val radioButton = RadioButton(this).apply {
                id = View.generateViewId()
                text = modeItem.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setSingleLine(false)
                ellipsize = null
                maxLines = 4
            }
            radioIds[radioButton.id] = modeItem.mode
            radioGroup.addView(
                radioButton,
                RadioGroup.LayoutParams(
                    RadioGroup.LayoutParams.MATCH_PARENT,
                    RadioGroup.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        radioGroup.check(
            radioIds.entries.firstOrNull { it.value == selectedMode }?.key
                ?: radioIds.entries.first { it.value == RENDERER_2D_NATIVE_MODE }.key,
        )
        radioGroup.setOnCheckedChangeListener { _, checkedId ->
            radioIds[checkedId]?.let(onModeChanged)
        }
        parent.addView(radioGroup)
    }

    private fun addRenderer2DBgLayerSwitches(
        parent: LinearLayout,
        title: String,
        disabledMask: () -> Int,
        updateDisabledMask: (Int) -> Unit,
    ) {
        addRenderer2DSubsection(parent, title)
        renderer2DDebugBgLayerItems.forEach { item ->
            addRenderer2DSwitch(
                parent = parent,
                title = item.title,
                description = item.description,
                checked = (disabledMask() and (1 shl item.bgIndex)) == 0,
            ) { checked ->
                val bit = 1 shl item.bgIndex
                val nextMask = if (checked) {
                    disabledMask() and bit.inv()
                } else {
                    disabledMask() or bit
                }
                updateDisabledMask(nextMask)
            }
        }
    }

    private fun addRenderer2DPrioritySwitches(
        parent: LinearLayout,
        title: String,
        disabledMask: () -> Int,
        updateDisabledMask: (Int) -> Unit,
        descriptionPrefix: String,
        codeDescription: String,
    ) {
        addRenderer2DSubsection(parent, title)
        renderer2DDebugPriorityItems.forEach { item ->
            addRenderer2DSwitch(
                parent = parent,
                title = item.title,
                description = "$descriptionPrefix ${item.priority}. ${item.description} $codeDescription",
                checked = (disabledMask() and (1 shl item.priority)) == 0,
            ) { checked ->
                val bit = 1 shl item.priority
                val nextMask = if (checked) {
                    disabledMask() and bit.inv()
                } else {
                    disabledMask() or bit
                }
                updateDisabledMask(nextMask)
            }
        }
    }

    private fun addRenderer2DObjectOrderSwitches(
        parent: LinearLayout,
        title: String,
        disabledMask: () -> Int,
        updateDisabledMask: (Int) -> Unit,
    ) {
        addRenderer2DSubsection(parent, title)
        renderer2DDebugObjectOrderItems.forEach { item ->
            addRenderer2DSwitch(
                parent = parent,
                title = item.title,
                description = item.description,
                checked = (disabledMask() and (1 shl item.bucket)) == 0,
            ) { checked ->
                val bit = 1 shl item.bucket
                val nextMask = if (checked) {
                    disabledMask() and bit.inv()
                } else {
                    disabledMask() or bit
                }
                updateDisabledMask(nextMask)
            }
        }
    }

    private fun addRenderer2DFeatureSwitch(
        parent: LinearLayout,
        state: Renderer2DDebugControlState,
        flag: Int,
        title: String,
        description: String,
        applyState: () -> Unit,
    ) {
        addRenderer2DSwitch(
            parent = parent,
            title = title,
            description = description,
            checked = (state.featureMask and flag) != 0,
        ) { checked ->
            state.featureMask = if (checked) {
                state.featureMask or flag
            } else {
                state.featureMask and flag.inv()
            }
            applyState()
        }
    }

    private fun addRenderer3DFeatureSwitch(
        parent: LinearLayout,
        state: Renderer3DDebugControlState,
        flag: Int,
        title: String,
        description: String,
    ) {
        addRenderer2DSwitch(
            parent = parent,
            title = title,
            description = description,
            checked = (state.featureMask and flag) != 0,
        ) { checked ->
            state.featureMask = if (checked) {
                state.featureMask or flag
            } else {
                state.featureMask and flag.inv()
            }
            applyRenderer3DDebugControlState(state)
        }
    }

    private fun addRenderer2DSection(parent: LinearLayout, title: String) {
        parent.addView(
            TextView(this).apply {
                text = title
                setTypeface(typeface, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(0, dp(12), 0, dp(4))
            },
        )
    }

    private fun addRenderer2DSubsection(parent: LinearLayout, title: String) {
        parent.addView(
            TextView(this).apply {
                text = title
                setTypeface(typeface, Typeface.BOLD)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, dp(8), 0, dp(2))
            },
        )
    }

    private fun addRenderer2DDescription(parent: LinearLayout, description: String) {
        parent.addView(
            TextView(this).apply {
                text = description
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, 0, 0, dp(4))
            },
        )
    }

    private fun addRenderer2DSwitch(
        parent: LinearLayout,
        title: String,
        description: String,
        checked: Boolean,
        onCheckedChanged: (Boolean) -> Unit,
    ) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(6))
        }
        val switch = SwitchCompat(this).apply {
            text = title
            isChecked = checked
            gravity = Gravity.CENTER_VERTICAL
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setSingleLine(false)
            ellipsize = null
            setOnCheckedChangeListener { _, isChecked ->
                onCheckedChanged(isChecked)
            }
        }
        item.addView(
            switch,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        item.addView(
            TextView(this).apply {
                text = description
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(dp(4), 0, 0, 0)
            },
        )
        parent.addView(item)
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun disableScreenTimeOut() {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun enableScreenTimeOut() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val imeVisible = runCatching {
            androidx.core.view.ViewCompat.getRootWindowInsets(window.decorView)
                ?.isVisible(androidx.core.view.WindowInsetsCompat.Type.ime()) == true
        }.getOrDefault(false)
        if (imeVisible && event.keyCode != KeyEvent.KEYCODE_BUTTON_B) {
            return super.dispatchKeyEvent(event)
        }
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE && event.action == KeyEvent.ACTION_UP) {
            if (hasComposeOverlayOpen() || activeOverlays.hasActiveOverlays()) {
                onBackPressedDispatcher.onBackPressed()
                return true
            }
        }

        if (pauseMenuState.value != null &&
            !showScreenLayoutDialog.value &&
            !showDualScreenPresets.value &&
            !showAchievementList.value &&
            cheatsOverlayRomInfo.value == null &&
            saveStatesOverlayState.value == null &&
            rewindOverlayState.value == null &&
            !showQuickSlotCarousel.value &&
            raHardcoreLoadConfirmTarget.value == null &&
            !raHardcorePeriodicLoadConfirm.value &&
            !showSlowMotionSpeedDialog.value
        ) {
            if (event.action == KeyEvent.ACTION_UP && pauseToggleConsumedKeyCode == event.keyCode) {
                pauseToggleConsumedKeyCode = null
                return true
            }
            if ((nativeInputListener as? InputProcessor)?.isPauseHotkeyEvent(event) == true) {
                pauseToggleConsumedKeyCode = event.keyCode
                resumeGameDirectly()
                return true
            }
        }

        if (!activeOverlays.hasActiveOverlays() && nativeInputListener.onKeyEvent(event))
            return true

        if (hasComposeOverlayOpen() && event.action == KeyEvent.ACTION_DOWN) {
            val direction = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> androidx.compose.ui.focus.FocusDirection.Up
                KeyEvent.KEYCODE_DPAD_DOWN -> androidx.compose.ui.focus.FocusDirection.Down
                KeyEvent.KEYCODE_DPAD_LEFT -> androidx.compose.ui.focus.FocusDirection.Left
                KeyEvent.KEYCODE_DPAD_RIGHT -> androidx.compose.ui.focus.FocusDirection.Right
                else -> null
            }
            if (direction != null) {
                if (!moveOverlayFocus(direction)) {
                    binding.layoutPauseMenu.dispatchKeyEvent(event)
                }
                return true
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun moveOverlayFocus(direction: androidx.compose.ui.focus.FocusDirection): Boolean {
        val focusManager = overlayFocusManager
        if (!binding.layoutPauseMenu.hasFocus()) {
            binding.layoutPauseMenu.requestFocus()
        }

        var moved = focusManager?.moveFocus(direction) ?: false
        if (!moved) {
            moved = focusManager?.moveFocus(androidx.compose.ui.focus.FocusDirection.Enter) ?: false
        }
        return moved
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (com.storm3ds.emulator.ui.common.StormBlockFocusCycle.isSoftwareKeyboardVisible(window?.decorView)) {
            return super.dispatchGenericMotionEvent(event)
        }
        if (activeOverlays.hasActiveOverlays()) {
            if (hasComposeOverlayOpen() && event.action == MotionEvent.ACTION_MOVE) {
                val hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X)
                val hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y)
                val stickX = event.getAxisValue(MotionEvent.AXIS_X)
                val stickY = event.getAxisValue(MotionEvent.AXIS_Y)

                val effectiveX = if (Math.abs(hatX) > 0.5f) hatX else if (Math.abs(stickX) > 0.5f) stickX else 0f
                val effectiveY = if (Math.abs(hatY) > 0.5f) hatY else if (Math.abs(stickY) > 0.5f) stickY else 0f

                val direction = when {
                    effectiveX > 0.5f && lastOverlayHatX <= 0.5f -> androidx.compose.ui.focus.FocusDirection.Right
                    effectiveX < -0.5f && lastOverlayHatX >= -0.5f -> androidx.compose.ui.focus.FocusDirection.Left
                    effectiveY > 0.5f && lastOverlayHatY <= 0.5f -> androidx.compose.ui.focus.FocusDirection.Down
                    effectiveY < -0.5f && lastOverlayHatY >= -0.5f -> androidx.compose.ui.focus.FocusDirection.Up
                    else -> null
                }
                lastOverlayHatX = effectiveX
                lastOverlayHatY = effectiveY
                if (direction != null) {
                    moveOverlayFocus(direction)
                    return true
                }
            }
            nativeInputListener.onMotionEventSlot2(event)
            return super.dispatchGenericMotionEvent(event)
        }

        if (nativeInputListener.onMotionEvent(event))
            return true

        return super.dispatchGenericMotionEvent(event)
    }

    private fun hasComposeOverlayOpen(): Boolean {
        return pauseMenuState.value != null || saveStatesOverlayState.value != null ||
            consoleOverlayStack.isNotEmpty() || showDualScreenPresets.value ||
            showScreenLayoutDialog.value || showInteractiveScreenEditor.value ||
            showNetplayDialog.value || showAchievementList.value ||
            cheatsOverlayRomInfo.value != null || showQuickSlotCarousel.value ||
            showSlowMotionSpeedDialog.value ||
            showRewindRadialWheel.value ||
            showFastForwardRadialWheel.value ||
            rewindOverlayState.value != null || activeOverlays.hasActiveOverlays()
    }

    private fun requestOverlayHostFocus(attempt: Int = 0) {
        val view = binding.layoutPauseMenu
        view.isFocusable = false
        view.isFocusableInTouchMode = false
        view.descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS

        val target = (view as? ViewGroup)?.takeIf { it.childCount > 0 }?.getChildAt(0) ?: view
        target.isFocusableInTouchMode = true
        if (!target.requestFocusFromTouch()) {
            target.requestFocus()
        }

        if (view.findFocus()?.takeIf { it !== view } == null && attempt < OVERLAY_FOCUS_ATTEMPTS) {
            view.postDelayed({ requestOverlayHostFocus(attempt + 1) }, OVERLAY_FOCUS_RETRY_MS)
        }
    }

    private fun openQuickSlotCarousel() {
        activeOverlays.addActiveOverlay(EmulatorOverlay.QUICK_SLOT_CAROUSEL)
        showQuickSlotCarousel.value = true
        requestOverlayHostFocus()
    }

    private fun dismissQuickSlotCarousel() {
        if (showQuickSlotCarousel.value) {
            showQuickSlotCarousel.value = false
            activeOverlays.removeActiveOverlay(EmulatorOverlay.QUICK_SLOT_CAROUSEL)
        }
    }

    private fun requestLoadStateWithHardcoreCheck(slot: SaveStateSlot? = null, targetSlotNumber: Int? = null) {
        if (viewModel.isRetroAchievementsHardcoreActive()) {
            lifecycleScope.launch {
                val target = slot ?: targetSlotNumber?.let { num ->
                    val rom = (viewModel.emulatorState.value as? EmulatorState.RunningRom)?.rom
                    rom?.let { r ->
                        if (num == 0) viewModel.getRomQuickSaveStateSlot(r)
                        else viewModel.getRomSaveStateSlots(r).firstOrNull { it.slot == num }
                    }
                }
                raHardcoreLoadConfirmTarget.value = target ?: SaveStateSlot(SaveStateSlot.QUICK_SAVE_SLOT, true, null, null)
            }
        } else {
            if (slot != null) {
                viewModel.loadStateFromSlot(slot)
            } else {
                viewModel.doQuickLoad(targetSlotNumber ?: viewModel.getActiveQuickSlot())
            }
        }
    }

    private fun requestLoadPeriodicAutoSaveWithHardcoreCheck() {
        if (viewModel.isRetroAchievementsHardcoreActive()) {
            raHardcorePeriodicLoadConfirm.value = true
        } else {
            viewModel.loadPeriodicAutoSave()
        }
    }

    @Volatile
    private var lastPausedSurfaceBitmap: Bitmap? = null
    private val pixelCopyThread by lazy {
        android.os.HandlerThread("Storm3dsPixelCopy").apply { start() }
    }
    private val pixelCopyHandler by lazy {
        android.os.Handler(pixelCopyThread.looper)
    }

    private fun captureCurrentSurfaceBitmapSync(maxW: Int? = null, maxH: Int? = null): Bitmap? {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            return lastPausedSurfaceBitmap
        }
        val surfaceView = binding.surfaceMain
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || !surfaceView.holder.surface.isValid || surfaceView.width <= 0 || surfaceView.height <= 0) {
            return lastPausedSurfaceBitmap
        }
        val targetW = if (maxW != null && surfaceView.width > maxW) maxW else surfaceView.width
        val targetH = if (maxH != null && surfaceView.height > maxH) maxH else surfaceView.height
        val bmp = Bitmap.createBitmap(targetW.coerceAtLeast(1), targetH.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val latch = java.util.concurrent.CountDownLatch(1)
        var ok = false
        runCatching {
            android.view.PixelCopy.request(surfaceView, bmp, { result ->
                ok = (result == android.view.PixelCopy.SUCCESS)
                latch.countDown()
            }, pixelCopyHandler)
        }.onFailure { latch.countDown() }
        runCatching { latch.await(450L, java.util.concurrent.TimeUnit.MILLISECONDS) }
        if (ok) {
            lastPausedSurfaceBitmap = bmp
            return bmp
        }
        return lastPausedSurfaceBitmap
    }

    private fun takeCleanScreenshot(resumeAfterCapture: Boolean = false) {
        lifecycleScope.launch(Dispatchers.IO) {
            val screenshotBitmap = runCatching {
                val surfaceView = binding.surfaceMain
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && surfaceView.holder.surface.isValid && surfaceView.width > 0 && surfaceView.height > 0) {
                    val bmp = Bitmap.createBitmap(surfaceView.width, surfaceView.height, Bitmap.Config.ARGB_8888)
                    val latch = java.util.concurrent.CountDownLatch(1)
                    var ok = false
                    runOnUiThread {
                        runCatching {
                            android.view.PixelCopy.request(surfaceView, bmp, { result ->
                                ok = (result == android.view.PixelCopy.SUCCESS)
                                latch.countDown()
                            }, handler)
                        }.onFailure { latch.countDown() }
                    }
                    runCatching { latch.await(450L, java.util.concurrent.TimeUnit.MILLISECONDS) }
                    if (ok) bmp else viewModel.captureScreenshot()
                } else {
                    viewModel.captureScreenshot()
                }
            }.getOrNull()
            if (resumeAfterCapture) {
                withContext(Dispatchers.Main) {
                    if (!isFrameAdvanceHudVisible.value) {
                        viewModel.resumeEmulator()
                    }
                }
            }
            if (screenshotBitmap == null) {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(this@EmulatorActivity, R.string.screenshot_failed_toast, android.widget.Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            val currentRom = (viewModel.emulatorState.value as? EmulatorState.RunningRom)?.rom
            val rawName = currentRom?.config?.customName ?: currentRom?.name ?: "Game"
            val sanitizedName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val timeStamp = java.text.SimpleDateFormat("dd.MM.yyyy_HH-mm-ss", java.util.Locale.US).format(java.util.Date())
            val fileName = "${sanitizedName}_${timeStamp}.png"

            val screenshotsDir = File("/storage/emulated/0/STORM 3DS/screenshots").let {
                if (it.isDirectory || it.mkdirs()) it
                else File(android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_PICTURES), "STORM 3DS").apply { mkdirs() }
            }
            val destFile = File(screenshotsDir, fileName)
            var success = false
            runCatching {
                java.io.FileOutputStream(destFile).use { out ->
                    screenshotBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                    success = true
                }
            }

            if (success) {
                android.media.MediaScannerConnection.scanFile(
                    this@EmulatorActivity,
                    arrayOf(destFile.absolutePath),
                    arrayOf("image/png"),
                    null
                )
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(this@EmulatorActivity, getString(R.string.screenshot_saved_toast, fileName), android.widget.Toast.LENGTH_SHORT).show()
                }
            } else {
                withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(this@EmulatorActivity, R.string.screenshot_failed_toast, android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun toggleSlowMotion(targetMultiplier: Float? = null) {
        if (viewModel.isRetroAchievementsHardcoreActive()) {
            android.widget.Toast.makeText(this, R.string.slow_motion_unavailable_hardcore, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (targetMultiplier != null) {
            slowMotionMultiplier = targetMultiplier
            settingsRepository.setSlowMotionSpeed(targetMultiplier)
            isSlowMotionActive = true
        } else {
            slowMotionMultiplier = settingsRepository.getSlowMotionSpeed()
            isSlowMotionActive = !isSlowMotionActive
        }
        val mult = if (isSlowMotionActive) slowMotionMultiplier else 1.0f
        viewModel.setSlowMotionMultiplier(if (isSlowMotionActive) slowMotionMultiplier else null)
        MelonEmulator.setFrameLimitSpeedMultiplier(mult)
        val formattedMult = String.format(java.util.Locale.US, "%.2fx", mult)
        val msg = if (isSlowMotionActive) {
            getString(R.string.slow_motion_active_toast, formattedMult)
        } else {
            getString(R.string.slow_motion_disabled_toast)
        }
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun advanceFrame() {
        if (viewModel.isRetroAchievementsHardcoreActive()) {
            android.widget.Toast.makeText(this, R.string.frame_advance_unavailable_hardcore, android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (pauseMenuState.value == null && !isFrameAdvanceHudVisible.value) {
            viewModel.pauseEmulator(false)
        }
        runCatching { MelonEmulator.debugStepFrame() }
        isFrameAdvanceHudVisible.value = true
        frameAdvanceCounterState.intValue += 1
    }

    private fun isRewindWindowOpen(): Boolean {
        return rewindOverlayState.value != null
    }

    private fun showSaveStateSlotsDialog(slots: List<SaveStateSlot>, isSaving: Boolean, onSlotPicked: (SaveStateSlot) -> Unit) {
        activeOverlays.addActiveOverlay(EmulatorOverlay.SAVE_STATES_DIALOG)
        saveStatesOverlayState.value = SaveStatesOverlayData(slots, isSaving, onSlotPicked)
        requestOverlayHostFocus()
        val title = getString(if (isSaving) R.string.save_state else R.string.load_state)
        presentation?.setInfoOverlayContent {
            com.storm3ds.emulator.ui.common.ExternalSaveStatesInfo(
                title = title,
                slots = slots,
                footer = getString(R.string.external_choose_on_device),
            )
        }
    }

    private fun dismissSaveStatesOverlay() {
        if (saveStatesOverlayState.value != null) {
            saveStatesOverlayState.value = null
            activeOverlays.removeActiveOverlay(EmulatorOverlay.SAVE_STATES_DIALOG)
            presentation?.setInfoOverlayContent(null)
        }
    }

    private fun dismissActiveErrorDialogs() {
        romLoadErrorDialog?.dismiss()
        romLoadErrorDialog = null
        activeOverlays.removeActiveOverlay(EmulatorOverlay.ROM_LOAD_ERROR_DIALOG)
        romNotFoundDialog?.dismiss()
        romNotFoundDialog = null
        activeOverlays.removeActiveOverlay(EmulatorOverlay.ROM_NOT_FOUND_DIALOG)
        firmwareLoadErrorDialog?.dismiss()
        firmwareLoadErrorDialog = null
        activeOverlays.removeActiveOverlay(EmulatorOverlay.FIRMWARE_LOAD_ERROR_DIALOG)
    }

    private fun showRomLoadErrorDialog() {
        dismissActiveErrorDialogs()
        activeOverlays.addActiveOverlay(EmulatorOverlay.ROM_LOAD_ERROR_DIALOG)
        romLoadErrorDialog = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setCancelable(false)
            .setTitle(R.string.error_load_rom)
            .setMessage(R.string.error_load_rom_message)
            .setPositiveButton(R.string.ok) { dialog, _ ->
                dialog.dismiss()
                finish()
            }
            .setOnDismissListener {
                romLoadErrorDialog = null
                activeOverlays.removeActiveOverlay(EmulatorOverlay.ROM_LOAD_ERROR_DIALOG)
            }
            .create().showImmersive()
    }

    private fun showRomNotFoundDialog(romPath: String) {
        dismissActiveErrorDialogs()
        activeOverlays.addActiveOverlay(EmulatorOverlay.ROM_NOT_FOUND_DIALOG)
        romNotFoundDialog = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setTitle(R.string.error_rom_not_found)
            .setMessage(getString(R.string.error_rom_not_found_info, romPath))
            .setPositiveButton(R.string.ok) { _, _ ->
                finish()
            }
            .setOnDismissListener {
                romNotFoundDialog = null
                activeOverlays.removeActiveOverlay(EmulatorOverlay.ROM_NOT_FOUND_DIALOG)
                finish()
            }
            .create().showImmersive()
    }

    private fun showFirmwareLoadErrorDialog(error: EmulatorState.FirmwareLoadError) {
        dismissActiveErrorDialogs()
        activeOverlays.addActiveOverlay(EmulatorOverlay.FIRMWARE_LOAD_ERROR_DIALOG)
        firmwareLoadErrorDialog = AlertDialog.Builder(this, R.style.WatermelonAlertDialog)
            .setCancelable(false)
            .setTitle(R.string.error_load_firmware)
            .setMessage(resources.getString(R.string.error_load_firmware_message, error.reason.toString()))
            .setPositiveButton(R.string.ok) { dialog, _ ->
                dialog.dismiss()
                finish()
            }
            .setOnDismissListener {
                firmwareLoadErrorDialog = null
                activeOverlays.removeActiveOverlay(EmulatorOverlay.FIRMWARE_LOAD_ERROR_DIALOG)
            }
            .create().showImmersive()
    }

    private fun showRewindWindow(rewindWindow: RewindWindow) {
        stopHoldRewindLoop()
        frontendInputHandler.resetRewindGesture()
        MelonEmulator.setRewindActive(true)
        activeOverlays.addActiveOverlay(EmulatorOverlay.REWIND_WINDOW)
        rewindOverlayState.value = rewindWindow
        requestOverlayHostFocus()
    }

    private fun onRewindStateSelected(state: com.storm3ds.emulator.ui.emulator.rewind.model.RewindSaveState) {
        activeOverlays.removeActiveOverlay(EmulatorOverlay.REWIND_WINDOW)
        rewindOverlayState.value = null
        rewindOpenedFromPauseMenu = false
        viewModel.rewindToState(state)
        MelonEmulator.setRewindActive(false)
        viewModel.resumeEmulator()
    }

    private fun closeRewindWindow() {
        MelonEmulator.setRewindActive(false)
        activeOverlays.removeActiveOverlay(EmulatorOverlay.REWIND_WINDOW)
        rewindOverlayState.value = null
        if (rewindOpenedFromPauseMenu) {
            rewindOpenedFromPauseMenu = false
            reopenPauseMenu()
        } else {
            viewModel.resumeEmulator()
        }
    }

    private fun updateOrientation(configuration: Configuration) {
        val orientation = if (configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
            Orientation.PORTRAIT
        } else {
            Orientation.LANDSCAPE
        }
        viewModel.setSystemOrientation(orientation)
    }

    private fun registerLowBatteryMonitor() {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        val enabled = prefs.getBoolean("video_low_battery_saver", false)
        if (!enabled) {
            unregisterLowBatteryMonitor()
            restoreLowBatteryPowerSaverIfNeeded(showToast = false)
            return
        }
        if (!lowBatteryReceiverRegistered) {
            runCatching {
                ContextCompat.registerReceiver(
                    this,
                    lowBatteryReceiver,
                    IntentFilter(Intent.ACTION_BATTERY_CHANGED),
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
            }.onSuccess { sticky ->
                lowBatteryReceiverRegistered = true
                if (sticky != null) {
                    handleBatteryStatusIntent(sticky)
                }
            }
        }
    }

    private fun unregisterLowBatteryMonitor() {
        if (lowBatteryReceiverRegistered) {
            runCatching { unregisterReceiver(lowBatteryReceiver) }
            lowBatteryReceiverRegistered = false
        }
    }

    private fun handleBatteryStatusIntent(intent: Intent) {
        val prefs = PreferenceManager.getDefaultSharedPreferences(this)
        if (!prefs.getBoolean("video_low_battery_saver", false)) {
            restoreLowBatteryPowerSaverIfNeeded(showToast = false)
            return
        }
        val level = intent.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) (level * 100) / scale else 100
        val status = intent.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
            status == android.os.BatteryManager.BATTERY_STATUS_FULL

        if (!isCharging && pct in 1..19) {
            if (!isLowBatteryPowerSaverActive) {
                val curScale = viewModel.runtimeRendererConfiguration.value?.resolutionScaling
                    ?: prefs.getString("video_internal_resolution", "2")?.toIntOrNull()
                    ?: 2
                val curSsao = settingsRepository.isVulkanSsaoEnabled()
                lowBatterySavedScale = curScale
                lowBatterySavedSsao = curSsao
                isLowBatteryPowerSaverActive = true

                val targetScale = minOf(curScale, 2).coerceAtLeast(1)
                if (targetScale < curScale) {
                    liveDrsScale = targetScale
                    viewModel.updateRuntimeResolutionScaling(targetScale)
                    updateResolutionHudText(viewModel.currentFps.value)
                }
                if (curSsao) {
                    runCatching { MelonEmulator.setVulkanSsaoEnabled(false) }
                }
                Toast.makeText(this, R.string.video_low_battery_activated_toast, Toast.LENGTH_LONG).show()
            }
        } else if (isCharging || pct >= 25) {
            restoreLowBatteryPowerSaverIfNeeded(showToast = true)
        }
    }

    private fun restoreLowBatteryPowerSaverIfNeeded(showToast: Boolean) {
        if (!isLowBatteryPowerSaverActive) return
        isLowBatteryPowerSaverActive = false
        lowBatterySavedScale?.let { savedScale ->
            liveDrsScale = savedScale
            viewModel.updateRuntimeResolutionScaling(savedScale)
            updateResolutionHudText(viewModel.currentFps.value)
        }
        lowBatterySavedSsao?.let { savedSsao ->
            runCatching { MelonEmulator.setVulkanSsaoEnabled(savedSsao) }
        }
        lowBatterySavedScale = null
        lowBatterySavedSsao = null
        if (showToast) {
            Toast.makeText(this, R.string.video_low_battery_restored_toast, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onPause() {
        super.onPause()
        if (isTranslatorManagerInitialized) {
            translatorManager.onHostPause()
        }
        unregisterLowBatteryMonitor()
        peripheralSensorBridge.stopAll()
        motionSensorManager.stopListening()
        cancelStartupPresentationRefreshes()
        stopShaderDiagnosticsPolling()
        stopHoldRewindLoop()
        frontendInputHandler.clearFastForwardHold()
        melonTouchHandler.stopAllTurbo()
        enableScreenTimeOut()
        choreographerFrameRenderer.stopRendering()
        if (!isClosingEmulator && !isFinishing) {
            viewModel.pauseEmulator(false)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        lastKnownGoodTopRect = null
        lastKnownGoodBottomRect = null
        updateOrientation(newConfig)
        setupConsoleSkin()
        val isNewLandscape = newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE
        val curW = binding.viewLayoutControls.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val curH = binding.viewLayoutControls.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val targetW = if (isNewLandscape) maxOf(curW, curH) else minOf(curW, curH)
        val targetH = if (isNewLandscape) minOf(curW, curH) else maxOf(curW, curH)
        if (targetW > 0 && targetH > 0) {
            viewModel.setUiSize(targetW, targetH)
        }
        binding.viewLayoutControls.post {
            if (isDestroyed || isClosingEmulator) {
                return@post
            }
            updateDisplays()
            updateRendererScreenAreas()
            presentation?.updateRendererScreenAreas()
            scheduleStartupPresentationRefreshes()
        }
    }

    override fun onStop() {
        super.onStop()
        viewModel.setHostActivityRunning(false)
        cancelStartupPresentationRefreshes()
        getSystemService<DisplayManager>()?.unregisterDisplayListener(displayListener)
        getSystemService<InputManager>()?.unregisterInputDeviceListener(connectedControllerManager)
        connectedControllerManager.stopTrackingControllers()
        runCatching { defaultPrefs.unregisterOnSharedPreferenceChangeListener(emulatorPrefsListener) }
        unregisterThermalStatusListener()
        if (!isFrameRenderCoordinatorStopped) {
            frameRenderCoordinator.removeSurface(binding.surfaceMain)
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        return super.dispatchTouchEvent(event)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            com.storm3ds.emulator.nativebridge.NativeLibrary.REQUEST_CODE_NATIVE_CAMERA -> {
                com.storm3ds.emulator.nativebridge.NativeLibrary.cameraPermissionResult(granted)
            }
            com.storm3ds.emulator.nativebridge.NativeLibrary.REQUEST_CODE_NATIVE_MIC -> {
                com.storm3ds.emulator.nativebridge.NativeLibrary.micPermissionResult(granted)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (com.storm3ds.emulator.nativebridge.NativeLibrary.sEmulationActivity.get() === this) {
            MelonEmulator.captureFrameBitmapCallback = null
            com.storm3ds.emulator.nativebridge.NativeBridgeHost.openImagePickerCallback = null
            com.storm3ds.emulator.nativebridge.camera.StillImageCameraHelper.onFilePickerResult(null)
        }
        Storm3dsForegroundService.onTogglePauseRequested = null
        Storm3dsForegroundService.onStopRequested = null
        com.storm3ds.emulator.nativebridge.NativeLibrary.clearEmulationActivity(this)
        runCatching { stopService(Intent(this, Storm3dsForegroundService::class.java)) }
        if (isDebugCaptureReceiverRegistered) {
            runCatching { unregisterReceiver(debugCaptureReceiver) }
            isDebugCaptureReceiverRegistered = false
        }
        translatorManager.onDestroy()
        if (::mainScreenRenderer.isInitialized) {
            mainScreenRenderer.release()
        }
        releaseEmulatorUiResources()
        if (isFinishing) {
            settingsRepository.setActiveRomContext(gameCode = null, romName = null, fileName = null)
        }
    }
}

private const val RENDERER_2D_NATIVE_MODE = -1
private const val RENDERER_2D_STATE_SIZE = 13
private const val RENDERER_3D_STATE_SIZE = 1

private data class RendererDebugMenuEntry(
    val title: String,
    val action: () -> Unit,
)

private data class Renderer2DDebugControlState(
    var mainForcedMode: Int = RENDERER_2D_NATIVE_MODE,
    var subForcedMode: Int = RENDERER_2D_NATIVE_MODE,
    var topForcedCompMode: Int = RENDERER_2D_NATIVE_MODE,
    var bottomForcedCompMode: Int = RENDERER_2D_NATIVE_MODE,
    var disabledMainBgMask: Int = 0,
    var disabledSubBgMask: Int = 0,
    var disabledMainBgPriorityMask: Int = 0,
    var disabledSubBgPriorityMask: Int = 0,
    var disabledMainObjPriorityMask: Int = 0,
    var disabledSubObjPriorityMask: Int = 0,
    var disabledMainObjOrderMask: Int = 0,
    var disabledSubObjOrderMask: Int = 0,
    var featureMask: Int = RendererDebugBridge.RENDERER_2D_DEBUG_FEATURE_ALL,
)

private data class Renderer3DDebugControlState(
    var featureMask: Int = RendererDebugBridge.RENDERER_3D_DEBUG_FEATURE_ALL,
)

private data class Renderer2DModeItem(
    val mode: Int,
    val label: String,
)

private data class Renderer2DCompModeItem(
    val mode: Int,
    val label: String,
)

private data class Renderer2DBgLayerItem(
    val bgIndex: Int,
    val title: String,
    val description: String,
)

private data class Renderer2DPriorityItem(
    val priority: Int,
    val title: String,
    val description: String,
)

private data class Renderer2DObjectOrderItem(
    val bucket: Int,
    val title: String,
    val description: String,
)

private fun renderer2DDebugModeItems(includeMode6: Boolean): List<Renderer2DModeItem> {
    return buildList {
        add(Renderer2DModeItem(RENDERER_2D_NATIVE_MODE, "Native DISPCNT mode - use CurUnit->DispCnt & 0x7"))
        add(Renderer2DModeItem(0, "Mode 0 - 4 Static layers. Code: DrawScanlineBGMode<0>(); BG0-BG3 use DrawBG_Text."))
        add(Renderer2DModeItem(1, "Mode 1 - 3 Static layers + 1 Affine layer. Code: BG0-BG2 DrawBG_Text, BG3 DrawBG_Affine."))
        add(Renderer2DModeItem(2, "Mode 2 - 2 Static layers + 2 Affine layers. Code: BG0/BG1 DrawBG_Text, BG2/BG3 DrawBG_Affine."))
        add(Renderer2DModeItem(3, "Mode 3 - 3 Static layers + 1 Affine Extended layer. Code: BG3 DrawBG_Extended."))
        add(Renderer2DModeItem(4, "Mode 4 - 2 Static layers + 1 Affine layer + 1 Affine Extended layer. Code: BG2 DrawBG_Affine, BG3 DrawBG_Extended."))
        add(Renderer2DModeItem(5, "Mode 5 - 2 Static layers + 2 Affine Extended layers. Code: BG2/BG3 DrawBG_Extended."))
        if (includeMode6) {
            add(Renderer2DModeItem(6, "Mode 6 - 1 3D background layer + 1 Large screen. Code: BG0 DrawBG_3D, BG2 DrawBG_Large. Main only."))
        }
    }
}

private val renderer2DDebugCompModeItems = listOf(
    Renderer2DCompModeItem(RENDERER_2D_NATIVE_MODE, "Native compMode - keep packed control plane"),
    Renderer2DCompModeItem(0, "compMode 0 - sample 3D path, normal composite branch"),
    Renderer2DCompModeItem(1, "compMode 1 - 3D-aware branch with direct 2D/3D selection"),
    Renderer2DCompModeItem(2, "compMode 2 - 3D-aware blend branch"),
    Renderer2DCompModeItem(3, "compMode 3 - 3D-aware alternate blend branch"),
    Renderer2DCompModeItem(4, "compMode 4 - capture-backed 3D placeholder branch"),
    Renderer2DCompModeItem(5, "compMode 5 - reserved/debug passthrough branch"),
    Renderer2DCompModeItem(6, "compMode 6 - reserved/debug passthrough branch"),
    Renderer2DCompModeItem(7, "compMode 7 - no live 3D sample unless temporal fallback is marked"),
)

private val renderer2DDebugBgLayerItems = listOf(
    Renderer2DBgLayerItem(
        bgIndex = 0,
        title = "BG0 - first static or 3D background layer",
        description = "Nintendo 3DS BG0. Code gate: DISPCNT bit 8; DrawBG_Text, or DrawBG_3D on Engine A when DISPCNT bit 3 selects the 3D background.",
    ),
    Renderer2DBgLayerItem(
        bgIndex = 1,
        title = "BG1 - static background layer",
        description = "Nintendo 3DS BG1. Code gate: DISPCNT bit 9; currently routes through DrawBG_Text in the software 2D compositor.",
    ),
    Renderer2DBgLayerItem(
        bgIndex = 2,
        title = "BG2 - static, affine, affine extended or large screen background",
        description = "Nintendo 3DS BG2. Code gate: DISPCNT bit 10; routes through DrawBG_Text, DrawBG_Affine, DrawBG_Extended or DrawBG_Large depending on BG mode and BGCNT.",
    ),
    Renderer2DBgLayerItem(
        bgIndex = 3,
        title = "BG3 - static, affine or affine extended background",
        description = "Nintendo 3DS BG3. Code gate: DISPCNT bit 11; routes through DrawBG_Text, DrawBG_Affine or DrawBG_Extended depending on BG mode and BGCNT.",
    ),
)

private val renderer2DDebugPriorityItems = listOf(
    Renderer2DPriorityItem(
        priority = 0,
        title = "Priority 0 - frontmost",
        description = "Highest Nintendo 3DS priority; this layer is drawn closest to the viewer.",
    ),
    Renderer2DPriorityItem(
        priority = 1,
        title = "Priority 1",
        description = "Second-highest Nintendo 3DS priority.",
    ),
    Renderer2DPriorityItem(
        priority = 2,
        title = "Priority 2",
        description = "Second-lowest Nintendo 3DS priority.",
    ),
    Renderer2DPriorityItem(
        priority = 3,
        title = "Priority 3 - backmost",
        description = "Lowest Nintendo 3DS priority; this layer is drawn furthest back.",
    ),
)

private val renderer2DDebugObjectOrderItems = listOf(
    Renderer2DObjectOrderItem(
        bucket = 0,
        title = "OBJ OAM index 0..31 - frontmost order bucket",
        description = "OAM entries 0-31. Code gate: `sprnum / 32` in `DrawSprites`; lower OBJ indices are drawn later for equal priority and usually appear in front.",
    ),
    Renderer2DObjectOrderItem(
        bucket = 1,
        title = "OBJ OAM index 32..63",
        description = "OAM entries 32-63. Code gate: `sprnum / 32` in `DrawSprites`; useful for separating grouped composite sprites with the same OBJ priority.",
    ),
    Renderer2DObjectOrderItem(
        bucket = 2,
        title = "OBJ OAM index 64..95",
        description = "OAM entries 64-95. Code gate: `sprnum / 32` in `DrawSprites`; later than 96-127 but behind lower OAM index buckets at equal priority.",
    ),
    Renderer2DObjectOrderItem(
        bucket = 3,
        title = "OBJ OAM index 96..127 - backmost order bucket",
        description = "OAM entries 96-127. Code gate: `sprnum / 32` in `DrawSprites`; highest OBJ indices are drawn first for equal priority and usually sit furthest back.",
    ),
)


@Composable
private fun RaHardcoreLoadConfirmDialog(
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = com.storm3ds.emulator.ui.theme.watermelon
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
    ) {
        com.storm3ds.emulator.extensions.ApplyImmersiveDialogWindow()
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.surface)
                .border(1.5.dp, colors.red, RoundedCornerShape(18.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(text = "⚠️", fontSize = 20.sp)
                Text(
                    text = stringResource(R.string.ra_hardcore_dialog_title),
                    color = colors.red,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = com.storm3ds.emulator.ui.theme.Manrope,
                )
            }

            Spacer(Modifier.height(12.dp))

            Text(
                text = stringResource(R.string.ra_hardcore_dialog_message),
                color = colors.text,
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                fontFamily = com.storm3ds.emulator.ui.theme.Manrope,
            )

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.surface2)
                        .border(1.dp, colors.line, RoundedCornerShape(8.dp))
                        .bouncingClickable { onDismiss() }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.cancel),
                        color = colors.text2,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1.5f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.red)
                        .border(1.dp, colors.red, RoundedCornerShape(8.dp))
                        .bouncingClickable { onConfirm() }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.ra_hardcore_dialog_switch_and_load),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
    }
}
