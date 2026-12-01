package com.quyetgd.keyvieweroverlay.ui

import android.app.Activity
import android.os.Build

/**
 * Disables cross-activity transition animations when switching between portrait and landscape
 * activities so WindowManager performs one clean rotation without bouncing.
 */
fun Activity.suppressCrossOrientationTransition(isClosing: Boolean = false) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        val type = if (isClosing) {
            Activity.OVERRIDE_TRANSITION_CLOSE
        } else {
            Activity.OVERRIDE_TRANSITION_OPEN
        }
        overrideActivityTransition(type, 0, 0)
    } else {
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
