package com.storm3ds.emulator.domain.model.layout

import com.storm3ds.emulator.domain.model.Input

enum class LayoutComponent(val matchingInputs: List<Input>) {
    TOP_SCREEN(emptyList()),
    BOTTOM_SCREEN(emptyList()),
    HYBRID_SCREEN(emptyList()),
    DPAD(listOf(Input.UP, Input.DOWN, Input.LEFT, Input.RIGHT)),
    RIGHT_DPAD(listOf(Input.VB_R_UP, Input.VB_R_DOWN, Input.VB_R_LEFT, Input.VB_R_RIGHT)),
    BUTTONS(listOf(Input.A, Input.B, Input.X, Input.Y)),
    BUTTON_A(listOf(Input.A)),
    BUTTON_B(listOf(Input.B)),
    BUTTON_START(listOf(Input.START)),
    BUTTON_SELECT(listOf(Input.SELECT)),
    BUTTON_HOME(listOf(Input.HOME)),
    BUTTON_L(listOf(Input.L)),
    BUTTON_R(listOf(Input.R)),
    BUTTON_ZL(listOf(Input.ZL)),
    BUTTON_ZR(listOf(Input.ZR)),
    CIRCLE_PAD(emptyList()),
    C_STICK(emptyList()),
    SLIDER_3D_DEPTH(emptyList()),
    BUTTON_COMBO_1(listOf(Input.COMBO_1)),
    BUTTON_COMBO_2(listOf(Input.COMBO_2)),
    BUTTON_HINGE(listOf(Input.HINGE)),
    BUTTON_FAST_FORWARD_TOGGLE(listOf(Input.FAST_FORWARD)),
    BUTTON_TOGGLE_SOFT_INPUT(listOf(Input.TOGGLE_SOFT_INPUT)),
    BUTTON_RESET(listOf(Input.RESET)),
    BUTTON_PAUSE(listOf(Input.PAUSE)),
    BUTTON_SWAP_SCREENS(listOf(Input.SWAP_SCREENS)),
    BUTTON_QUICK_SAVE(listOf(Input.QUICK_SAVE)),
    BUTTON_QUICK_LOAD(listOf(Input.QUICK_LOAD)),
    BUTTON_REWIND(listOf(Input.REWIND)),
    BUTTON_MICROPHONE_TOGGLE(listOf(Input.MICROPHONE)),
    BUTTON_TRANSLATE(listOf(Input.TRANSLATE)),
    BUTTON_TOGGLE_EXTRA_BUTTONS(listOf(Input.TOGGLE_EXTRA_BUTTONS)),
    BUTTON_LOCK_ROTATION(listOf(Input.LOCK_ROTATION)),
    BUTTON_TOGGLE_ANALOG_STICK(listOf(Input.TOGGLE_ANALOG_STICK)),
    BUTTON_SCREENSHOT(listOf(Input.TAKE_SCREENSHOT)),
    BUTTON_WALKTHROUGH(listOf(Input.WALKTHROUGH));

    fun isScreen(): Boolean {
        return this == TOP_SCREEN || this == BOTTOM_SCREEN || this == HYBRID_SCREEN
    }

    fun isHotkeyButton(): Boolean {
        return this == BUTTON_HINGE ||
            this == BUTTON_FAST_FORWARD_TOGGLE ||
            this == BUTTON_TOGGLE_SOFT_INPUT ||
            this == BUTTON_RESET ||
            this == BUTTON_PAUSE ||
            this == BUTTON_SWAP_SCREENS ||
            this == BUTTON_QUICK_SAVE ||
            this == BUTTON_QUICK_LOAD ||
            this == BUTTON_REWIND ||
            this == BUTTON_MICROPHONE_TOGGLE ||
            this == BUTTON_TRANSLATE ||
            this == BUTTON_TOGGLE_EXTRA_BUTTONS ||
            this == BUTTON_LOCK_ROTATION ||
            this == BUTTON_TOGGLE_ANALOG_STICK ||
            this == BUTTON_SCREENSHOT ||
            this == BUTTON_WALKTHROUGH ||
            this == BUTTON_COMBO_1 ||
            this == BUTTON_COMBO_2
    }
}
