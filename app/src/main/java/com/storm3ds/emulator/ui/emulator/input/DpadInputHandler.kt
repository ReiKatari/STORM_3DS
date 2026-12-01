package com.storm3ds.emulator.ui.emulator.input

import com.storm3ds.emulator.common.vibration.TouchVibrator
import com.storm3ds.emulator.domain.model.Input

class DpadInputHandler(
    inputListener: IInputListener,
    enableHapticFeedback: Boolean,
    touchVibrator: TouchVibrator,
    private val upInput: Input = Input.UP,
    private val leftInput: Input = Input.LEFT,
    private val downInput: Input = Input.DOWN,
    private val rightInput: Input = Input.RIGHT,
) : MultiButtonInputHandler(inputListener, enableHapticFeedback, touchVibrator) {

    override val isRadialDpad: Boolean = true

    override fun getTopInput() = upInput
    override fun getLeftInput() = leftInput
    override fun getBottomInput() = downInput
    override fun getRightInput() = rightInput
}