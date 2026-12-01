package com.quyetgd.keyvieweroverlay.permissions

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import java.util.Locale

data class BatteryOptimizationState(
    val ignoringOptimizations: Boolean,
    val backgroundRestricted: Boolean
) {
    val isUnrestricted: Boolean get() = ignoringOptimizations && !backgroundRestricted
}

enum class BatteryIntentAction {
    REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
    XIAOMI_POWERKEEPER,
    IGNORE_BATTERY_OPTIMIZATION_SETTINGS,
    APP_DETAILS_SETTINGS
}

/**
 * Pure system evaluation & Intent routing priority rules for battery optimization
 * and permission settings screens across stock Android, Samsung, and Xiaomi/MIUI/HyperOS.
 */
object BatteryOptimizationEvaluator {

    fun isXiaomiFamily(manufacturer: String, brand: String): Boolean {
        val m = manufacturer.lowercase(Locale.ROOT)
        val b = brand.lowercase(Locale.ROOT)
        return listOf("xiaomi", "redmi", "poco", "blackshark", "black shark").any {
            m.contains(it) || b.contains(it)
        }
    }

    fun evaluate(ignoringOptimizations: Boolean, backgroundRestricted: Boolean): BatteryOptimizationState =
        BatteryOptimizationState(
            ignoringOptimizations = ignoringOptimizations,
            backgroundRestricted = backgroundRestricted
        )

    /**
     * Determines the ordered list of settings screens to try so tapping the CTA opens
     * the exact permission screen directly instead of a generic Settings hub.
     */
    fun batterySettingsActionOrder(
        isXiaomi: Boolean,
        state: BatteryOptimizationState
    ): List<BatteryIntentAction> = buildList {
        if (state.backgroundRestricted) {
            // When background usage was manually restricted in App Info -> Battery, Android
            // ignores the direct REQUEST_IGNORE dialog until the user lifts the restriction.
            if (isXiaomi) add(BatteryIntentAction.XIAOMI_POWERKEEPER)
            add(BatteryIntentAction.APP_DETAILS_SETTINGS)
            add(BatteryIntentAction.IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            add(BatteryIntentAction.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        } else {
            // Direct 1-tap system prompt first on modern Android, with OEM/list fallbacks.
            add(BatteryIntentAction.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            if (isXiaomi) add(BatteryIntentAction.XIAOMI_POWERKEEPER)
            add(BatteryIntentAction.IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            add(BatteryIntentAction.APP_DETAILS_SETTINGS)
        }
    }
}

object BatteryOptimizationHelper {

    fun isXiaomiDevice(): Boolean =
        BatteryOptimizationEvaluator.isXiaomiFamily(Build.MANUFACTURER, Build.BRAND)

    fun readState(context: Context): BatteryOptimizationState {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoring = try {
            pm?.isIgnoringBatteryOptimizations(context.packageName) == true
        } catch (_: Exception) {
            false
        }
        val restricted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                am?.isBackgroundRestricted == true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }
        return BatteryOptimizationEvaluator.evaluate(ignoring, restricted)
    }

    fun isBatteryOptimizationDisabled(context: Context): Boolean = readState(context).isUnrestricted

    @SuppressLint("BatteryLife")
    fun buildBatterySettingsIntents(context: Context): List<Intent> {
        val pkg = context.packageName
        val appLabel = runCatching {
            val ai = context.applicationInfo
            context.packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(pkg)
        val state = readState(context)
        val order = BatteryOptimizationEvaluator.batterySettingsActionOrder(isXiaomiDevice(), state)

        return order.map { action ->
            when (action) {
                BatteryIntentAction.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS -> Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$pkg")
                )
                BatteryIntentAction.XIAOMI_POWERKEEPER -> Intent().apply {
                    component = ComponentName(
                        "com.miui.powerkeeper",
                        "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"
                    )
                    putExtra("package_name", pkg)
                    putExtra("package_label", appLabel)
                }
                BatteryIntentAction.IGNORE_BATTERY_OPTIMIZATION_SETTINGS -> Intent(
                    Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
                )
                BatteryIntentAction.APP_DETAILS_SETTINGS -> Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$pkg")
                )
            }
        }
    }

    /**
     * Launches the exact per-app battery optimization / unrestricted background permission screen.
     * Tries each intent directly so Android 11+ package visibility does not suppress OEM screens.
     * Returns true if an activity started.
     */
    fun openBatteryOptimizationSettings(context: Context): Boolean {
        for (intent in buildBatterySettingsIntents(context)) {
            try {
                context.startActivity(intent)
                return true
            } catch (_: Exception) {
            }
        }
        return false
    }

    fun buildUsageAccessIntents(context: Context): List<Intent> {
        val pkg = context.packageName
        return listOf(
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, Uri.parse("package:$pkg")),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        )
    }

    fun buildAccessibilityIntents(context: Context, serviceClass: Class<*>): List<Intent> {
        val componentName = ComponentName(context.packageName, serviceClass.name).flattenToString()
        val highlighted = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            val bundle = Bundle().apply {
                putString(":settings:fragment_args_key", componentName)
            }
            putExtra(":settings:fragment_args_key", componentName)
            putExtra(":settings:show_fragment_args", bundle)
        }
        return listOf(
            highlighted,
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
    }

    fun buildNotificationSettingsIntents(context: Context): List<Intent> {
        val pkg = context.packageName
        return buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, pkg)
                    }
                )
            }
            add(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
            )
        }
    }
}

/**
 * Pure state-transition policy for auto-enabling the main overlay switch when permissions
 * become complete without fighting an explicit user toggle-off while permissions remain steady.
 */
object OverlayAutoStartPolicy {

    fun shouldAutoEnableMainSwitch(
        permissionsReadyNow: Boolean,
        wasPermissionsReady: Boolean?,
        awaitingPermissionGrant: Boolean,
        overlayWantedPref: Boolean?,
        restoreAfterConfig: Boolean,
        isServiceRunning: Boolean
    ): Boolean {
        if (!permissionsReadyNow || isServiceRunning) return false
        val becameReady = wasPermissionsReady == false
        return becameReady ||
            awaitingPermissionGrant ||
            restoreAfterConfig ||
            overlayWantedPref != false
    }
}
