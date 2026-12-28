package com.storm3ds.emulator.ui.emulator.input

import com.storm3ds.emulator.domain.model.Input
import com.storm3ds.emulator.domain.model.Point

abstract class FrontendInputHandler : IInputListener {
    override fun onKeyPress(key: Input) {
        when (key) {
            Input.PAUSE -> onPausePressed()
            Input.FAST_FORWARD -> onFastForwardPressed()
            Input.HOLD_FAST_FORWARD -> onFastForwardHoldPressed()
            Input.MICROPHONE -> onMicrophonePressed()
            Input.TOGGLE_SOFT_INPUT -> onSoftInputTogglePressed()
            Input.RESET -> onResetPressed()
            Input.SWAP_SCREENS -> onSwapScreens()
            Input.CYCLE_LAYOUT -> onCycleLayout()
            Input.QUICK_SAVE -> onQuickSave()
            Input.QUICK_LOAD -> onQuickLoad()
            Input.REWIND -> onRewind()
            Input.TRANSLATE -> onTranslate()
            Input.TOGGLE_EXTRA_BUTTONS -> onToggleExtraButtons()
            Input.LOCK_ROTATION -> onLockRotation()
            Input.LOCK_SCREEN_VIEW -> onToggleScreenViewLock()
            Input.TOGGLE_ANALOG_STICK -> onToggleAnalogStick()
            Input.SLOW_MOTION -> onSlowMotion()
            Input.FRAME_ADVANCE -> onFrameAdvance()
            Input.TAKE_SCREENSHOT -> onTakeScreenshot()
            Input.WALKTHROUGH -> onWalkthrough()
            else -> {}
        }
    }

    override fun onKeyReleased(key: Input) {
        when (key) {
            Input.FAST_FORWARD -> onFastForwardReleased()
            Input.HOLD_FAST_FORWARD -> onFastForwardHoldReleased()
            Input.REWIND -> onRewindReleased()
            else -> {}
        }
    }

    override fun onTouch(point: Point) {
    }

    abstract fun onPausePressed()
    abstract fun onFastForwardPressed()
    abstract fun onFastForwardHoldPressed()
    open fun onFastForwardReleased() {}
    open fun onFastForwardCanceled() {
        onFastForwardReleased()
    }
    abstract fun onFastForwardHoldReleased()
    abstract fun onMicrophonePressed()
    abstract fun onSoftInputTogglePressed()
    abstract fun onResetPressed()
    abstract fun onSwapScreens()
    open fun onCycleLayout() {}
    abstract fun onQuickSave()
    abstract fun onQuickLoad()
    abstract fun onRewind()
    open fun onRewindReleased() {}
    open fun onRewindCanceled() {
        onRewindReleased()
    }
    open fun onRewindHoldPressed() {
        onRewind()
    }
    open fun onRewindHoldReleased() {
        onRewindReleased()
    }
    abstract fun onTranslate()
    abstract fun onToggleExtraButtons()
    abstract fun onLockRotation()
    abstract fun onToggleAnalogStick()
    open fun onSlowMotion() {}
    open fun onFrameAdvance() {}
    open fun onTakeScreenshot() {}
    open fun onWalkthrough() {}
    open fun onToggleScreenViewLock() {}
}
