package com.storm3ds.emulator.ui.emulator

import android.content.Context
import android.content.SharedPreferences
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.preference.PreferenceManager
import dagger.hilt.android.AndroidEntryPoint
import com.storm3ds.emulator.common.vibration.TouchVibrator
import com.storm3ds.emulator.domain.model.Input
import com.storm3ds.emulator.domain.model.input.SoftInputBehaviour
import com.storm3ds.emulator.domain.model.layout.LayoutComponent
import com.storm3ds.emulator.ui.common.LayoutView
import com.storm3ds.emulator.ui.emulator.input.BaseInputHandler
import com.storm3ds.emulator.ui.emulator.input.ButtonsInputHandler
import com.storm3ds.emulator.ui.emulator.input.DpadInputHandler
import com.storm3ds.emulator.ui.emulator.input.FeedbackInputHandler
import com.storm3ds.emulator.ui.emulator.input.FrontendInputHandler
import com.storm3ds.emulator.ui.emulator.input.HybridScreenTouchscreenInputHandler
import com.storm3ds.emulator.ui.emulator.input.IInputListener
import com.storm3ds.emulator.ui.emulator.input.MultiButtonInputHandler
import com.storm3ds.emulator.ui.emulator.input.SingleButtonInputHandler
import com.storm3ds.emulator.ui.emulator.input.TouchscreenInputHandler
import com.storm3ds.emulator.ui.common.views.IAnimatedInputView
import com.storm3ds.emulator.ui.emulator.input.view.ToggleableImageView
import com.storm3ds.emulator.ui.emulator.model.ConnectedControllersState
import com.storm3ds.emulator.ui.emulator.model.RuntimeInputLayoutConfiguration
import com.storm3ds.emulator.ui.emulator.ui.DpadStyle
import com.storm3ds.emulator.ui.emulator.ui.StormComposeOverlayState
import com.storm3ds.emulator.ui.common.views.ButtonThemeManager
import com.storm3ds.emulator.utils.getFloatCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.storm3ds.emulator.ui.layouteditor.model.LayoutTarget
import javax.inject.Inject

@AndroidEntryPoint
// E281/E292: Circular NES Gold-Standard hotkey buttons (0xCC111827, uniform 0xFFEF4444 idle rim, active cyan Rewind glow)
class RuntimeLayoutView(context: Context, attrs: AttributeSet? = null) : LayoutView(context, attrs) {

    @Inject
    lateinit var touchVibrator: TouchVibrator

    /**
     * When true, non-screen virtual gamepad controls render in Jetpack Compose
     * (StormComposeGamepadOverlay) instead of legacy Modern*View Custom Views, while
     * dual-screen 3DS touch/stylus passthrough remains wired inside this view.
     */
    var composeOverlayEnabled: Boolean = true
    private val _composeOverlayState = MutableStateFlow(StormComposeOverlayState())
    val composeOverlayState: StateFlow<StormComposeOverlayState> = _composeOverlayState.asStateFlow()
    private val composeToggleStates = mutableMapOf<LayoutComponent, Boolean>()
    private var composeHiddenComponents: Set<LayoutComponent> = emptySet()
    private var composeRevision: Int = 0
    private var currentIsLandscape: Boolean = false

    fun getSystemInputListener(): IInputListener? = systemInputHandler
    fun getFrontendInputListener(): IInputListener? = frontendInputHandler

    var onQuickSlotCarouselRequested: (() -> Unit)? = null
    var onRewindSpeedWheelRequested: (() -> Unit)? = null
    var onFastForwardSpeedWheelRequested: (() -> Unit)? = null
    var onWalkthroughRequested: (() -> Unit)? = null
    var activePlatform: String = "3ds"

    private var currentRuntimeLayout: RuntimeInputLayoutConfiguration? = null
    private var frontendInputHandler: IInputListener? = null
    private var systemInputHandler: IInputListener? = null
    private var isSoftInputVisible = true
    private var areScreensSwapped = false
    private var connectedControllersState: ConnectedControllersState = ConnectedControllersState.NoControllers
    private var hasPhysicalGamepadConnected = false
    private val defaultPrefs by lazy { PreferenceManager.getDefaultSharedPreferences(context) }
    private var disableTouchControls = false
    private var hideTouchOnGamepad = true
    private var keepHotkeysOnGamepad = false

    fun isFloatingStickModeEnabled(): Boolean {
        val sp = PreferenceManager.getDefaultSharedPreferences(context)
        val mode = sp.getString("pref_touch_dpad_mode", null)?.toIntOrNull()?.coerceIn(0, 2)
            ?: if (sp.getBoolean("pref_touch_dpad_stick_mode", false)) 1 else 0
        return mode == 2
    }
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == null || key == "input_disable_touch_controls" || key == "input_hide_touch_on_gamepad" || key == "input_keep_hotkeys_on_gamepad") {
            disableTouchControls = prefs.getBoolean("input_disable_touch_controls", false)
            hideTouchOnGamepad = prefs.getBoolean("input_hide_touch_on_gamepad", true)
            keepHotkeysOnGamepad = prefs.getBoolean("input_keep_hotkeys_on_gamepad", false)
            updateVisibility()
        } else if (key == "button_color_theme" || key == DpadStyle.PREF_KEY || key == DpadStyle.LEGACY_STICK_KEY ||
            key == "pref_button_cluster_spread" || key == "pref_button_cluster_inner_scale" ||
            key == "3ds_depth_factor" || key == "video_vulkan_3d_depth_strength"
        ) {
            emitComposeOverlayState()
        }
    }

    init {
        isMotionEventSplittingEnabled = true
        disableTouchControls = defaultPrefs.getBoolean("input_disable_touch_controls", false)
        hideTouchOnGamepad = defaultPrefs.getBoolean("input_hide_touch_on_gamepad", true)
        keepHotkeysOnGamepad = defaultPrefs.getBoolean("input_keep_hotkeys_on_gamepad", false)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        disableTouchControls = defaultPrefs.getBoolean("input_disable_touch_controls", false)
        hideTouchOnGamepad = defaultPrefs.getBoolean("input_hide_touch_on_gamepad", true)
        keepHotkeysOnGamepad = defaultPrefs.getBoolean("input_keep_hotkeys_on_gamepad", false)
        defaultPrefs.registerOnSharedPreferenceChangeListener(prefsListener)
        updateVisibility()
    }

    override fun onDetachedFromWindow() {
        defaultPrefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onDetachedFromWindow()
    }

    fun setHasPhysicalGamepadConnected(connected: Boolean) {
        if (hasPhysicalGamepadConnected != connected) {
            hasPhysicalGamepadConnected = connected
            updateVisibility()
        }
    }

    fun refreshTouchControlPreferences() {
        disableTouchControls = defaultPrefs.getBoolean("input_disable_touch_controls", false)
        hideTouchOnGamepad = defaultPrefs.getBoolean("input_hide_touch_on_gamepad", true)
        keepHotkeysOnGamepad = defaultPrefs.getBoolean("input_keep_hotkeys_on_gamepad", false)
        updateVisibility()
    }

    fun setFrontendInputHandler(frontendInputHandler: FrontendInputHandler) {
        this.frontendInputHandler = frontendInputHandler
        updateInputs()
    }

    fun setSystemInputHandler(systemInputHandler: IInputListener) {
        this.systemInputHandler = systemInputHandler
        updateInputs()
    }

    fun setConnectedControllersState(state: ConnectedControllersState) {
        connectedControllersState = state
        updateVisibility()
    }

    fun toggleSoftInputVisibility() {
        isSoftInputVisible = !isSoftInputVisible
        setLayoutComponentToggleState(LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT, isSoftInputVisible)
        updateVisibility()
    }

    fun swapScreens() {
        areScreensSwapped = !areScreensSwapped
        updateScreenInputs()
    }

    fun areScreensSwapped(): Boolean {
        return areScreensSwapped
    }

    fun setLayoutComponentToggleState(layoutComponent: LayoutComponent, isEnabled: Boolean) {
        composeToggleStates[layoutComponent] = isEnabled
        val view = getLayoutComponentView(layoutComponent)?.view
        (view as? com.storm3ds.emulator.ui.common.views.ModernSingleButtonView)?.setToggleState(isEnabled)
        (view as? ToggleableImageView)?.setToggleState(isEnabled)
        emitComposeOverlayState()
    }

    fun instantiateLayout(runtimeLayout: RuntimeInputLayoutConfiguration, layoutTarget: LayoutTarget) {
        currentRuntimeLayout = runtimeLayout
        currentIsLandscape = when (runtimeLayout.layoutOrientation) {
            com.storm3ds.emulator.domain.model.layout.LayoutConfiguration.LayoutOrientation.LANDSCAPE -> true
            com.storm3ds.emulator.domain.model.layout.LayoutConfiguration.LayoutOrientation.PORTRAIT -> false
            com.storm3ds.emulator.domain.model.layout.LayoutConfiguration.LayoutOrientation.FOLLOW_SYSTEM ->
                resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        }
        instantiateLayout(runtimeLayout.layout, layoutTarget)
        if (composeOverlayEnabled) {
            getLayoutComponentViews().forEach { compView ->
                if (!compView.component.isScreen()) {
                    compView.view.isGone = true
                    compView.view.setOnTouchListener(null)
                }
            }
        }
        updateInputs()
        updateVisibility()
        setLayoutComponentToggleState(LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT, isSoftInputVisible)
        setLayoutComponentToggleState(LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS, areExtraButtonsVisible)
        emitComposeOverlayState()
    }

    private fun emitComposeOverlayState() {
        val rl = currentRuntimeLayout
        if (!composeOverlayEnabled || rl == null) {
            _composeOverlayState.value = StormComposeOverlayState(revision = ++composeRevision)
            return
        }
        val components = rl.layout.mainScreenLayout.components.orEmpty()
        val hidden = mutableSetOf<LayoutComponent>()
        hidden.addAll(composeHiddenComponents)
        components.forEach { item ->
            if (!item.component.isScreen()) {
                val keepVisibleHotkey = !disableTouchControls && hideTouchOnGamepad &&
                    hasPhysicalGamepadConnected && keepHotkeysOnGamepad && item.component.isHotkeyButton()
                if (!keepVisibleHotkey && !areExtraButtonsVisible && isExtraOverlayComponent(item.component)) {
                    hidden.add(item.component)
                }
            }
        }
        val depth = defaultPrefs.getString("video_vulkan_3d_depth_strength", null)?.toIntOrNull()
            ?: defaultPrefs.getInt("3ds_depth_factor", 50)
        val ffMult = defaultPrefs.getString("fast_forward_speed_multiplier", "-1")?.toFloatOrNull() ?: -1f
        val rwMult = defaultPrefs.getFloatCompat("rewind_speed_multiplier", 1.0f)
        ButtonThemeManager.init(context)
        _composeOverlayState.value = StormComposeOverlayState(
            components = components,
            hiddenComponents = hidden,
            toggleStates = composeToggleStates.toMap(),
            baseAlpha = (rl.softInputOpacity.toFloat() / 100f).coerceIn(0.15f, 1.0f),
            isLandscape = currentIsLandscape,
            isHapticEnabled = rl.isHapticFeedbackEnabled,
            buttonStyle = ButtonThemeManager.currentStyle,
            dpadStyle = DpadStyle.fromPreferences(defaultPrefs),
            buttonSpread = defaultPrefs.getFloatCompat("pref_button_cluster_spread", 1.0f),
            buttonInnerScale = defaultPrefs.getFloatCompat("pref_button_cluster_inner_scale", 1.0f),
            depth3dPercent = depth.coerceIn(0, 100),
            areExtraButtonsVisible = areExtraButtonsVisible,
            activePlatform = activePlatform,
            fastForwardSpeedMultiplier = ffMult,
            rewindSpeedMultiplier = rwMult,
            revision = ++composeRevision,
        )
    }

    private fun updateInputs() {
        val currentRuntimeLayout = currentRuntimeLayout
        if (currentRuntimeLayout == null) {
            isGone = true
            return
        }

        isVisible = true
        val inputAlpha = currentRuntimeLayout.softInputOpacity / 100f

        val enableHapticFeedback = currentRuntimeLayout.isHapticFeedbackEnabled
        fun bindTouch(component: LayoutComponent, handler: BaseInputHandler) {
            getLayoutComponentView(component)?.let { comp ->
                comp.baseInputHandler = handler
                comp.view.setOnTouchListener(handler)
            }
        }
        systemInputHandler?.let {
            bindTouch(LayoutComponent.DPAD, DpadInputHandler(it, enableHapticFeedback, touchVibrator))
            bindTouch(
                LayoutComponent.RIGHT_DPAD,
                DpadInputHandler(
                    it,
                    enableHapticFeedback,
                    touchVibrator,
                    Input.VB_R_UP,
                    Input.VB_R_LEFT,
                    Input.VB_R_DOWN,
                    Input.VB_R_RIGHT,
                ),
            )
            bindTouch(LayoutComponent.BUTTONS, ButtonsInputHandler(it, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_A, SingleButtonInputHandler(it, Input.A, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_B, SingleButtonInputHandler(it, Input.B, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_L, SingleButtonInputHandler(it, Input.L, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_R, SingleButtonInputHandler(it, Input.R, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_SELECT, SingleButtonInputHandler(it, Input.SELECT, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_START, SingleButtonInputHandler(it, Input.START, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_HOME, SingleButtonInputHandler(it, Input.HOME, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_ZL, SingleButtonInputHandler(it, Input.ZL, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_ZR, SingleButtonInputHandler(it, Input.ZR, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_HINGE, SingleButtonInputHandler(it, Input.HINGE, enableHapticFeedback, touchVibrator))
            (getLayoutComponentView(LayoutComponent.CIRCLE_PAD)?.view as? com.storm3ds.emulator.ui.common.views.ModernCirclePadView)?.onAxisChanged = { x, y ->
                com.storm3ds.emulator.MelonEmulator.setCirclePadAxis(x, y)
            }
            (getLayoutComponentView(LayoutComponent.C_STICK)?.view as? com.storm3ds.emulator.ui.common.views.ModernCStickView)?.onAxisChanged = { x, y ->
                com.storm3ds.emulator.MelonEmulator.setCStickAxis(x, y)
            }
            (getLayoutComponentView(LayoutComponent.SLIDER_3D_DEPTH)?.view as? com.storm3ds.emulator.ui.common.views.Modern3dDepthSliderView)?.apply {
                val sp = androidx.preference.PreferenceManager.getDefaultSharedPreferences(context)
                val initialDepth = sp.getString("video_vulkan_3d_depth_strength", null)?.toIntOrNull()
                    ?: sp.getInt("3ds_depth_factor", 50)
                setDepth(initialDepth.coerceIn(0, 100))
                onDepthChanged = { depth ->
                    com.storm3ds.emulator.MelonEmulator.setVulkanDepth3DStrength(depth)
                    sp.edit()
                        .putInt("3ds_depth_factor", depth.coerceIn(0, 100))
                        .putString("video_vulkan_3d_depth_strength", depth.coerceIn(0, 100).toString())
                        .apply()
                }
            }
            wireComboComponent(LayoutComponent.BUTTON_COMBO_1, 1, it, enableHapticFeedback)
            wireComboComponent(LayoutComponent.BUTTON_COMBO_2, 2, it, enableHapticFeedback)
        }
        frontendInputHandler?.let {
            bindTouch(LayoutComponent.BUTTON_RESET, SingleButtonInputHandler(it, Input.RESET, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_PAUSE, SingleButtonInputHandler(it, Input.PAUSE, enableHapticFeedback, touchVibrator))
            bindTouch(
                LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE,
                SpeedHotkeyTouchHandler(it, Input.FAST_FORWARD, enableHapticFeedback, touchVibrator),
            )
            bindTouch(LayoutComponent.BUTTON_MICROPHONE_TOGGLE, SingleButtonInputHandler(it, Input.MICROPHONE, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT, SingleButtonInputHandler(it, Input.TOGGLE_SOFT_INPUT, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_SWAP_SCREENS, SingleButtonInputHandler(it, Input.SWAP_SCREENS, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_QUICK_SAVE, SingleButtonInputHandler(it, Input.QUICK_SAVE, enableHapticFeedback, touchVibrator, onLongPress = { onQuickSlotCarouselRequested?.invoke() }))
            bindTouch(LayoutComponent.BUTTON_QUICK_LOAD, SingleButtonInputHandler(it, Input.QUICK_LOAD, enableHapticFeedback, touchVibrator, onLongPress = { onQuickSlotCarouselRequested?.invoke() }))
            bindTouch(
                LayoutComponent.BUTTON_REWIND,
                SpeedHotkeyTouchHandler(it, Input.REWIND, enableHapticFeedback, touchVibrator),
            )
            bindTouch(LayoutComponent.BUTTON_TRANSLATE, SingleButtonInputHandler(it, Input.TRANSLATE, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS, SingleButtonInputHandler(it, Input.TOGGLE_EXTRA_BUTTONS, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_LOCK_ROTATION, SingleButtonInputHandler(it, Input.LOCK_ROTATION, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_TOGGLE_ANALOG_STICK, SingleButtonInputHandler(it, Input.TOGGLE_ANALOG_STICK, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_SCREENSHOT, SingleButtonInputHandler(it, Input.TAKE_SCREENSHOT, enableHapticFeedback, touchVibrator))
            bindTouch(LayoutComponent.BUTTON_WALKTHROUGH, SingleButtonInputHandler(it, Input.WALKTHROUGH, enableHapticFeedback, touchVibrator))
        }

        getLayoutComponentViews().forEach {
            if (!it.component.isScreen()) {
                it.view.apply {
                    alpha = inputAlpha
                }
            }
        }

        updateScreenInputs()
    }

    private var areExtraButtonsVisible = false

    private fun isExtraOverlayComponent(c: LayoutComponent): Boolean {
        val isCore = c == LayoutComponent.DPAD ||
                c == LayoutComponent.RIGHT_DPAD ||
                c == LayoutComponent.CIRCLE_PAD ||
                c == LayoutComponent.BUTTONS ||
                c == LayoutComponent.BUTTON_A ||
                c == LayoutComponent.BUTTON_B ||
                c == LayoutComponent.C_STICK ||
                c == LayoutComponent.BUTTON_L ||
                c == LayoutComponent.BUTTON_R ||
                c == LayoutComponent.BUTTON_ZL ||
                c == LayoutComponent.BUTTON_ZR ||
                c == LayoutComponent.BUTTON_START ||
                c == LayoutComponent.BUTTON_SELECT ||
                c == LayoutComponent.BUTTON_HOME ||
                c == LayoutComponent.BUTTON_PAUSE ||
                c == LayoutComponent.BUTTON_QUICK_SAVE ||
                c == LayoutComponent.BUTTON_QUICK_LOAD ||
                c == LayoutComponent.BUTTON_FAST_FORWARD_TOGGLE ||
                c == LayoutComponent.BUTTON_REWIND ||
                c == LayoutComponent.BUTTON_SCREENSHOT ||
                c == LayoutComponent.BUTTON_SWAP_SCREENS ||
                c == LayoutComponent.BUTTON_WALKTHROUGH ||
                c == LayoutComponent.BUTTON_TOGGLE_ANALOG_STICK ||
                c == LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS ||
                c.isScreen()
        return !isCore
    }

    fun toggleExtraButtonsVisibility() {
        areExtraButtonsVisible = !areExtraButtonsVisible
        getLayoutComponentViews().forEach { compView ->
            if (isExtraOverlayComponent(compView.component)) {
                compView.view.isVisible = areExtraButtonsVisible
            }
        }
        setLayoutComponentToggleState(LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS, areExtraButtonsVisible)
    }

    private fun updateScreenInputs() {
        val (touchScreenComponent, nonTouchScreenComponent) = if (areScreensSwapped) {
            LayoutComponent.TOP_SCREEN to LayoutComponent.BOTTOM_SCREEN
        } else {
            LayoutComponent.BOTTOM_SCREEN to LayoutComponent.TOP_SCREEN
        }
        systemInputHandler?.let { handler ->
            val touchView = getLayoutComponentView(touchScreenComponent)?.view
            if (touchView != null) {
                touchView.setOnTouchListener(TouchscreenInputHandler(handler))
            } else {
                // Fallback for single-screen layouts where only one screen is rendered on this display
                getLayoutComponentView(nonTouchScreenComponent)?.view?.setOnTouchListener(TouchscreenInputHandler(handler))
            }
            getLayoutComponentView(LayoutComponent.HYBRID_SCREEN)?.view?.setOnTouchListener(HybridScreenTouchscreenInputHandler(handler))
        }
        if (getLayoutComponentView(touchScreenComponent)?.view != null) {
            getLayoutComponentView(nonTouchScreenComponent)?.view?.setOnTouchListener(null)
        }
    }

    private fun updateVisibility() {
        val currentConnectedControllersState = connectedControllersState
        var hiddenComponents = when(currentRuntimeLayout?.softInputBehaviour) {
            SoftInputBehaviour.ALWAYS_VISIBLE -> emptyList()
            SoftInputBehaviour.HIDE_SYSTEM_BUTTONS_WHEN_CONTROLLERS_CONNECTED, null -> {
                when(currentConnectedControllersState) {
                    ConnectedControllersState.NoControllers -> emptyList()
                    is ConnectedControllersState.ControllersConnected -> listOf(
                        LayoutComponent.BUTTONS,
                        LayoutComponent.BUTTON_A,
                        LayoutComponent.BUTTON_B,
                        LayoutComponent.DPAD,
                        LayoutComponent.RIGHT_DPAD,
                        LayoutComponent.BUTTON_L,
                        LayoutComponent.BUTTON_R,
                        LayoutComponent.BUTTON_ZL,
                        LayoutComponent.BUTTON_ZR,
                        LayoutComponent.BUTTON_START,
                        LayoutComponent.BUTTON_SELECT,
                        LayoutComponent.BUTTON_HOME,
                        LayoutComponent.CIRCLE_PAD,
                        LayoutComponent.C_STICK
                    )
                }
            }
            SoftInputBehaviour.HIDE_ALL_BUTTONS_ASSIGNED_TO_CONNECTED_CONTROLLERS -> when(currentConnectedControllersState) {
                ConnectedControllersState.NoControllers -> emptyList()
                is ConnectedControllersState.ControllersConnected -> {
                    LayoutComponent.entries.filter {
                        // The component can be hidden if all matching inputs are assigned to connected controllers
                        it.matchingInputs.all {
                            currentConnectedControllersState.assignedInputs.contains(it)
                        }
                    }
                }
            }
            SoftInputBehaviour.ALWAYS_INVISIBLE -> LayoutComponent.entries.toList()
        }

        val forceHideAllTouchControls = disableTouchControls
        val hideGamepadOnly = !disableTouchControls && hideTouchOnGamepad && hasPhysicalGamepadConnected
        if (forceHideAllTouchControls) {
            hiddenComponents = LayoutComponent.entries.filter { !it.isScreen() }.toList()
        } else if (hideGamepadOnly) {
            hiddenComponents = LayoutComponent.entries.filter {
                !it.isScreen() && !(keepHotkeysOnGamepad && it.isHotkeyButton())
            }.toList()
        } else if (!isSoftInputVisible) {
            // Hide everything except the soft input toggle button if it was not already hidden by the soft input behaviour logic
            hiddenComponents = if (hiddenComponents.contains(LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT)) {
                LayoutComponent.entries.toList()
            } else {
                LayoutComponent.entries.toList().filter { it != LayoutComponent.BUTTON_TOGGLE_SOFT_INPUT}
            }
        }

        val visibleComponents = LayoutComponent.entries.filter { !hiddenComponents.contains(it) }

        fun animateComponentVisibility(view: View?, show: Boolean, targetAlpha: Float) {
            if (view == null) return
            view.animate().cancel()
            if (show) {
                if (!view.isVisible) {
                    view.alpha = 0f
                    view.isVisible = true
                }
                view.animate().alpha(targetAlpha).setDuration(180L).start()
            } else if (view.isVisible) {
                view.animate().alpha(0f).setDuration(180L).withEndAction {
                    view.isVisible = false
                }.start()
            }
        }
        hiddenComponents.forEach { component ->
            if (!component.isScreen()) {
                val componentView = getLayoutComponentView(component)
                if (!composeOverlayEnabled) {
                    animateComponentVisibility(componentView?.view, false, 0f)
                }
                (componentView?.baseInputHandler as? SingleButtonInputHandler)?.release()
                (componentView?.baseInputHandler as? SpeedHotkeyTouchHandler)?.release()
                (componentView?.baseInputHandler as? MultiButtonInputHandler)?.release(componentView.view)
            }
        }
        val baseAlpha = ((currentRuntimeLayout?.softInputOpacity ?: 85).toFloat() / 100f).coerceIn(0.15f, 1.0f)
        visibleComponents.forEach { component ->
            if (!component.isScreen()) {
                val keepVisibleHotkey = hideGamepadOnly && keepHotkeysOnGamepad && component.isHotkeyButton()
                val show = keepVisibleHotkey || areExtraButtonsVisible || !isExtraOverlayComponent(component)
                val componentView = getLayoutComponentView(component)
                val targetAlpha = if (component == LayoutComponent.BUTTON_PAUSE || component == LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS) {
                    baseAlpha.coerceAtLeast(0.75f)
                } else {
                    baseAlpha
                }
                if (!composeOverlayEnabled) {
                    animateComponentVisibility(componentView?.view, show, targetAlpha)
                }
                if (!show) {
                    (componentView?.baseInputHandler as? SingleButtonInputHandler)?.release()
                    (componentView?.baseInputHandler as? SpeedHotkeyTouchHandler)?.release()
                    (componentView?.baseInputHandler as? MultiButtonInputHandler)?.release(componentView.view)
                }
            }
        }
        composeHiddenComponents = hiddenComponents.filter { !it.isScreen() }.toSet()
        setLayoutComponentToggleState(LayoutComponent.BUTTON_TOGGLE_EXTRA_BUTTONS, areExtraButtonsVisible)
        emitComposeOverlayState()
    }

    fun applyConsoleSkinButtonShift(isConsoleSkinEnabled: Boolean, shiftPx: Int) {
        val w = width
        val h = height

        getLayoutComponentViews().forEach { compView ->
            if (!compView.component.isScreen()) {
                val v = compView.view
                val lp = v.layoutParams as? FrameLayout.LayoutParams
                if (lp != null) {
                    val baseTop = compView.initialRect?.y ?: lp.topMargin
                    val baseLeft = compView.initialRect?.x ?: lp.leftMargin

                    val maxTop = if (h > 0 && lp.height > 0) (h - lp.height - 4).coerceAtLeast(0) else Int.MAX_VALUE
                    val newTop = baseTop.coerceIn(0, maxTop)

                    val maxLeft = if (w > 0 && lp.width > 0) (w - lp.width - 4).coerceAtLeast(0) else Int.MAX_VALUE
                    val newLeft = baseLeft.coerceIn(0, maxLeft)

                    var changed = false
                    if (newTop != lp.topMargin) {
                        lp.topMargin = newTop
                        changed = true
                    }
                    if (newLeft != lp.leftMargin) {
                        lp.leftMargin = newLeft
                        changed = true
                    }
                    if (changed) {
                        v.layoutParams = lp
                    }
                }
            }
        }
    }

    fun clearComposeOverlay() {
        composeHiddenComponents = emptySet()
        _composeOverlayState.value = StormComposeOverlayState(revision = ++composeRevision)
    }

    fun invalidateInputControlViews() {
        if (composeOverlayEnabled) {
            emitComposeOverlayState()
            return
        }
        getLayoutComponentViews().forEach { compView ->
            if (!compView.component.isScreen()) {
                compView.view.invalidate()
            }
        }
    }

    private class SpeedHotkeyTouchHandler(
        inputListener: IInputListener,
        private val input: Input,
        enableHapticFeedback: Boolean,
        touchVibrator: TouchVibrator,
    ) : FeedbackInputHandler(inputListener, enableHapticFeedback, touchVibrator) {
        private var touchDown = false
        private var activeView: View? = null

        override fun onTouch(v: View, event: android.view.MotionEvent): Boolean {
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    if (touchDown) return true
                    touchDown = true
                    activeView = v
                    v.isPressed = true
                    (v as? IAnimatedInputView)?.updatePressedInputs(setOf(input))
                    performHapticFeedback(v, HapticFeedbackType.KEY_PRESS)
                    inputListener.onKeyPress(input)
                }
                android.view.MotionEvent.ACTION_UP -> {
                    if (!touchDown) return true
                    touchDown = false
                    v.isPressed = false
                    (v as? IAnimatedInputView)?.updatePressedInputs(emptySet())
                    performHapticFeedback(v, HapticFeedbackType.KEY_RELEASE)
                    inputListener.onKeyReleased(input)
                    activeView = null
                }
                android.view.MotionEvent.ACTION_CANCEL -> release()
            }
            return true
        }

        fun release() {
            if (!touchDown) return
            touchDown = false
            activeView?.let {
                it.isPressed = false
                (it as? IAnimatedInputView)?.updatePressedInputs(emptySet())
            }
            activeView = null
            val handler = inputListener as? FrontendInputHandler
            when (input) {
                Input.FAST_FORWARD -> handler?.onFastForwardCanceled() ?: inputListener.onKeyReleased(input)
                Input.REWIND -> handler?.onRewindCanceled() ?: inputListener.onKeyReleased(input)
                else -> inputListener.onKeyReleased(input)
            }
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun wireComboComponent(
        component: LayoutComponent,
        slotIndex: Int,
        listener: IInputListener,
        haptic: Boolean,
    ) {
        val view = getLayoutComponentView(component)?.view ?: return
        var activeCombo = emptyList<Input>()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        var longPressed = false
        val longPressTask = Runnable {
            longPressed = true
            val current = com.storm3ds.emulator.ui.common.views.loadComboKeyInputs(context, slotIndex)
            com.storm3ds.emulator.ui.common.views.showComboKeyConfigDialog(context, slotIndex, current) { }
        }
        view.setOnTouchListener { v, event ->
            if (com.storm3ds.emulator.MelonEmulator.isRetroAchievementsHardcoreActive) {
                return@setOnTouchListener false
            }
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    longPressed = false
                    handler.postDelayed(longPressTask, 650L)
                    activeCombo = com.storm3ds.emulator.ui.common.views.loadComboKeyInputs(context, slotIndex)
                    if (haptic && touchVibrator.supportsVibration()) touchVibrator.performTouchHapticFeedback()
                    activeCombo.forEach { listener.onKeyPress(it) }
                    true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(longPressTask)
                    activeCombo.forEach { listener.onKeyReleased(it) }
                    activeCombo = emptyList()
                    true
                }
                else -> false
            }
        }
    }
}
