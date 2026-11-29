package com.storm3ds.emulator.extensions

import android.app.Activity
import android.content.pm.ActivityInfo
import com.storm3ds.emulator.domain.model.layout.LayoutConfiguration
import com.storm3ds.emulator.ui.theme.AppOrientationManager

/**
 * Requests the best activity orientation that satisfies the given [layoutOrientation].
 *
 * @return True if a change in [Activity.getRequestedOrientation] has been made, false otherwise.
 */
fun Activity.setLayoutOrientation(layoutOrientation: LayoutConfiguration.LayoutOrientation): Boolean {
    if (AppOrientationManager.isLocked(this)) {
        return AppOrientationManager.applyToActivity(this)
    }

    val desiredSystemOrientation = when(layoutOrientation) {
        LayoutConfiguration.LayoutOrientation.FOLLOW_SYSTEM -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        LayoutConfiguration.LayoutOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        LayoutConfiguration.LayoutOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
    }

    return if (requestedOrientation != desiredSystemOrientation) {
        requestedOrientation = desiredSystemOrientation
        true
    } else {
        false
    }
}