package com.quyetgd.keyvieweroverlay

import com.quyetgd.keyvieweroverlay.permissions.BatteryIntentAction
import com.quyetgd.keyvieweroverlay.permissions.BatteryOptimizationEvaluator
import com.quyetgd.keyvieweroverlay.permissions.OverlayAutoStartPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionRoutingTest {

    @Test
    fun batteryEvaluator_detectsUnrestrictedOnlyWhenIgnoringAndNotRestricted() {
        assertTrue(BatteryOptimizationEvaluator.evaluate(ignoringOptimizations = true, backgroundRestricted = false).isUnrestricted)
        assertFalse(BatteryOptimizationEvaluator.evaluate(ignoringOptimizations = false, backgroundRestricted = false).isUnrestricted)
        assertFalse(BatteryOptimizationEvaluator.evaluate(ignoringOptimizations = true, backgroundRestricted = true).isUnrestricted)
        assertFalse(BatteryOptimizationEvaluator.evaluate(ignoringOptimizations = false, backgroundRestricted = true).isUnrestricted)
    }

    @Test
    fun batteryEvaluator_routesDirectRequestOrAppDetailsAppropriately() {
        val standardNeeded = BatteryOptimizationEvaluator.evaluate(ignoringOptimizations = false, backgroundRestricted = false)
        assertEquals(
            listOf(
                BatteryIntentAction.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                BatteryIntentAction.IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                BatteryIntentAction.APP_DETAILS_SETTINGS
            ),
            BatteryOptimizationEvaluator.batterySettingsActionOrder(isXiaomi = false, state = standardNeeded)
        )

        assertEquals(
            listOf(
                BatteryIntentAction.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                BatteryIntentAction.XIAOMI_POWERKEEPER,
                BatteryIntentAction.IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                BatteryIntentAction.APP_DETAILS_SETTINGS
            ),
            BatteryOptimizationEvaluator.batterySettingsActionOrder(isXiaomi = true, state = standardNeeded)
        )

        val manuallyRestricted = BatteryOptimizationEvaluator.evaluate(ignoringOptimizations = false, backgroundRestricted = true)
        assertEquals(
            listOf(
                BatteryIntentAction.XIAOMI_POWERKEEPER,
                BatteryIntentAction.APP_DETAILS_SETTINGS,
                BatteryIntentAction.IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
                BatteryIntentAction.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
            ),
            BatteryOptimizationEvaluator.batterySettingsActionOrder(isXiaomi = true, state = manuallyRestricted)
        )
    }

    @Test
    fun batteryEvaluator_detectsXiaomiBrandsCaseInsensitively() {
        assertTrue(BatteryOptimizationEvaluator.isXiaomiFamily("Xiaomi", "Redmi"))
        assertTrue(BatteryOptimizationEvaluator.isXiaomiFamily("QUALCOMM", "POCO"))
        assertFalse(BatteryOptimizationEvaluator.isXiaomiFamily("Samsung", "samsung"))
    }

    @Test
    fun autoEnablePolicy_triggersOnPermissionCompletionWithoutFightingManualOff() {
        assertTrue(
            OverlayAutoStartPolicy.shouldAutoEnableMainSwitch(
                permissionsReadyNow = true,
                wasPermissionsReady = false,
                awaitingPermissionGrant = false,
                overlayWantedPref = false,
                restoreAfterConfig = false,
                isServiceRunning = false
            )
        )
        assertTrue(
            OverlayAutoStartPolicy.shouldAutoEnableMainSwitch(
                permissionsReadyNow = true,
                wasPermissionsReady = null,
                awaitingPermissionGrant = false,
                overlayWantedPref = null,
                restoreAfterConfig = false,
                isServiceRunning = false
            )
        )
        assertFalse(
            OverlayAutoStartPolicy.shouldAutoEnableMainSwitch(
                permissionsReadyNow = true,
                wasPermissionsReady = true,
                awaitingPermissionGrant = false,
                overlayWantedPref = false,
                restoreAfterConfig = false,
                isServiceRunning = false
            )
        )
        assertFalse(
            OverlayAutoStartPolicy.shouldAutoEnableMainSwitch(
                permissionsReadyNow = false,
                wasPermissionsReady = false,
                awaitingPermissionGrant = true,
                overlayWantedPref = true,
                restoreAfterConfig = true,
                isServiceRunning = false
            )
        )
    }
}
