package com.storm3ds.emulator.ui.emulator.input

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Unified 3-gesture state machine for Fast Forward and Rewind hotkeys:
 * - Single short tap (< 260ms): Toggle ON/OFF.
 * - Hold (>= 260ms): Momentary active while held, turns OFF on release (NO radial wheel).
 * - Fast Double-Tap (<= 280ms between tap-1 release and tap-2 press): Restores pre-tap state
 *   cleanly and opens the Circular Speed Radial Wheel.
 */
class SpeedHotkeyGestureController(
    private val isCurrentlyActive: () -> Boolean,
    private val onSetActive: (Boolean) -> Unit,
    private val onOpenRadialWheel: () -> Unit,
    private val canActivate: () -> Boolean = { true },
    private val immediateHold: Boolean = false,
    private val nowMs: () -> Long = { SystemClock.uptimeMillis() },
    private val scheduler: Scheduler = MainLooperScheduler(),
) {

    interface Scheduler {
        fun postDelayed(delayMs: Long, action: Runnable)
        fun removeCallbacks(action: Runnable)
    }

    private class MainLooperScheduler : Scheduler {
        private val handler = Handler(Looper.getMainLooper())

        override fun postDelayed(delayMs: Long, action: Runnable) {
            handler.postDelayed(action, delayMs)
        }

        override fun removeCallbacks(action: Runnable) {
            handler.removeCallbacks(action)
        }
    }

    private var isPressed = false
    private var isHolding = false
    private var pendingDoubleTap = false
    private var inDoubleTap = false
    private var lastTapUpMs = 0L
    private var preTapActiveState = false

    private val holdRunnable = Runnable {
        if (!isPressed || inDoubleTap) {
            return@Runnable
        }
        if (!canActivate()) {
            return@Runnable
        }
        isHolding = true
        onSetActive(true)
    }

    private val doubleTapExpireRunnable = Runnable {
        pendingDoubleTap = false
    }

    fun isHoldActive(): Boolean = isHolding

    fun onPressDown() {
        if (isPressed) {
            return
        }
        isPressed = true
        isHolding = false
        inDoubleTap = false

        val now = nowMs()
        if (pendingDoubleTap && (now - lastTapUpMs) <= DOUBLE_TAP_WINDOW_MS) {
            scheduler.removeCallbacks(doubleTapExpireRunnable)
            scheduler.removeCallbacks(holdRunnable)
            pendingDoubleTap = false
            inDoubleTap = true
            // Restore state from before the first tap so double-tap does not leave FF/Rewind toggled
            onSetActive(preTapActiveState)
            onOpenRadialWheel()
            return
        }

        scheduler.removeCallbacks(doubleTapExpireRunnable)
        pendingDoubleTap = false
        if (immediateHold && canActivate()) {
            preTapActiveState = isCurrentlyActive()
            onSetActive(true)
        }
        scheduler.postDelayed(HOLD_THRESHOLD_MS, holdRunnable)
    }

    fun onPressUp() {
        if (!isPressed) {
            return
        }
        isPressed = false
        scheduler.removeCallbacks(holdRunnable)

        if (inDoubleTap) {
            inDoubleTap = false
            return
        }

        if (isHolding) {
            isHolding = false
            onSetActive(false)
            return
        }

        if (!canActivate()) {
            onSetActive(false)
            return
        }

        if (immediateHold) {
            onSetActive(!preTapActiveState)
            lastTapUpMs = nowMs()
            pendingDoubleTap = true
            scheduler.postDelayed(DOUBLE_TAP_WINDOW_MS, doubleTapExpireRunnable)
            return
        }

        val before = isCurrentlyActive()
        preTapActiveState = before
        onSetActive(!before)
        lastTapUpMs = nowMs()
        pendingDoubleTap = true
        scheduler.postDelayed(DOUBLE_TAP_WINDOW_MS, doubleTapExpireRunnable)
    }

    fun onCancel() {
        scheduler.removeCallbacks(holdRunnable)
        scheduler.removeCallbacks(doubleTapExpireRunnable)
        val wasHolding = isHolding
        isPressed = false
        isHolding = false
        pendingDoubleTap = false
        inDoubleTap = false
        if (wasHolding) {
            onSetActive(false)
        }
    }

    fun reset() {
        onCancel()
    }

    companion object {
        const val HOLD_THRESHOLD_MS = 260L
        const val DOUBLE_TAP_WINDOW_MS = 450L
    }
}
