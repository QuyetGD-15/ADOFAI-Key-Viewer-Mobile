package com.quyetgd.keyvieweroverlay

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Build
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.permissions.BatteryOptimizationHelper
import rikka.shizuku.Shizuku

/**
 * Manual permission and system-health UI shared by onboarding and [MainActivity].
 * Evaluates live system state on every refresh and routes buttons directly to the exact OS screen.
 */
class TouchAccessibilitySetup(
    private val activity: AppCompatActivity,
    private val isTouch: () -> Boolean,
    private val refresh: () -> Unit,
    private val onRequestNotifications: (() -> Unit)? = null
) {
    private enum class CardKind {
        SHIZUKU,
        ACCESSIBILITY,
        BATTERY,
        NOTIFICATIONS
    }

    companion object {
        private const val REQUEST_CODE = 100
        private const val REQUEST_NOTIFICATIONS_FALLBACK = 102
        private const val KEY_NOTIF_PROMPTED = "notif_permission_prompted"

        fun available(): Boolean = try {
            Shizuku.pingBinder()
        } catch (_: Exception) {
            false
        }

        fun hasPermission(): Boolean = try {
            available() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }

        fun isNotificationPermissionGranted(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED

        fun openSettings(activity: AppCompatActivity) {
            val intents = BatteryOptimizationHelper.buildAccessibilityIntents(
                activity,
                TouchRendererService::class.java
            )
            for ((index, intent) in intents.withIndex()) {
                try {
                    if (index == intents.lastIndex) {
                        Toast.makeText(activity, R.string.permission_accessibility_steps, Toast.LENGTH_LONG).show()
                    }
                    activity.startActivity(intent)
                    return
                } catch (_: ActivityNotFoundException) {
                } catch (_: SecurityException) {
                }
            }
            showPermissionInfoDialog(
                activity = activity,
                titleRes = R.string.overlay_accessibility_title,
                iconRes = R.drawable.ic_keyboard,
                statusTextRes = R.string.overlay_accessibility_required,
                statusColorRes = R.color.permission_missing,
                purposeRes = R.string.permission_accessibility_purpose,
                stepsRes = R.string.permission_accessibility_steps,
                scopeRes = R.string.permission_accessibility_scope,
                positiveRes = android.R.string.ok,
                onPositive = null
            )
        }

        fun openBatterySettings(activity: AppCompatActivity) {
            if (!BatteryOptimizationHelper.openBatteryOptimizationSettings(activity)) {
                Toast.makeText(activity, R.string.auto_apps_settings_error, Toast.LENGTH_LONG).show()
            }
        }

        fun openNotificationSettings(activity: AppCompatActivity) {
            for (intent in BatteryOptimizationHelper.buildNotificationSettingsIntents(activity)) {
                try {
                    activity.startActivity(intent)
                    return
                } catch (_: ActivityNotFoundException) {
                } catch (_: SecurityException) {
                }
            }
            Toast.makeText(activity, R.string.auto_apps_settings_error, Toast.LENGTH_LONG).show()
        }

        fun showNotificationPermissionDialog(activity: AppCompatActivity) {
            showPermissionInfoDialog(
                activity = activity,
                titleRes = R.string.permission_notifications_title,
                iconRes = R.drawable.ic_notifications,
                statusTextRes = R.string.overlay_accessibility_required,
                statusColorRes = R.color.permission_missing,
                purposeRes = R.string.permission_notifications_purpose,
                stepsRes = R.string.permission_notifications_steps,
                scopeRes = 0,
                positiveRes = R.string.permission_notifications_btn,
                onPositive = { openNotificationSettings(activity) }
            )
        }

        fun handleNotificationPermissionAction(
            activity: AppCompatActivity,
            launchRuntimeRequest: () -> Unit
        ) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                isNotificationPermissionGranted(activity)
            ) {
                return
            }
            val prefs = KeyViewerPreferences.prefs(activity)
            val previouslyPrompted = prefs.getBoolean(KEY_NOTIF_PROMPTED, false)
            val shouldShowRationale = ActivityCompat.shouldShowRequestPermissionRationale(
                activity,
                Manifest.permission.POST_NOTIFICATIONS
            )
            if (previouslyPrompted && !shouldShowRationale) {
                showNotificationPermissionDialog(activity)
            } else {
                prefs.edit().putBoolean(KEY_NOTIF_PROMPTED, true).apply()
                launchRuntimeRequest()
            }
        }

        private fun showPermissionInfoDialog(
            activity: AppCompatActivity,
            @StringRes titleRes: Int,
            @DrawableRes iconRes: Int,
            @StringRes statusTextRes: Int,
            @ColorRes statusColorRes: Int,
            @StringRes purposeRes: Int,
            @StringRes stepsRes: Int,
            @StringRes scopeRes: Int,
            @StringRes positiveRes: Int,
            onPositive: (() -> Unit)?
        ) {
            val builder = MaterialAlertDialogBuilder(activity)
            val content = LayoutInflater.from(builder.context)
                .inflate(R.layout.dialog_permission_info, null)

            val statusColor = ContextCompat.getColor(activity, statusColorRes)
            content.findViewById<View>(R.id.permissionStatusDot).backgroundTintList =
                ColorStateList.valueOf(statusColor)
            content.findViewById<TextView>(R.id.permissionStatusChip).apply {
                setText(statusTextRes)
                setTextColor(statusColor)
            }
            content.findViewById<MaterialCardView>(R.id.permissionStatusBadge).strokeColor =
                (statusColor and 0x00FFFFFF) or 0x55000000

            content.findViewById<TextView>(R.id.permissionPurpose).setText(purposeRes)
            content.findViewById<TextView>(R.id.permissionSteps).setText(stepsRes)

            val privacyView = content.findViewById<TextView>(R.id.permissionPrivacy)
            val privacyCard = privacyView.parent?.parent as? View
            if (scopeRes != 0) {
                privacyView.setText(scopeRes)
                privacyCard?.visibility = View.VISIBLE
            } else {
                privacyCard?.visibility = View.GONE
            }

            builder.setTitle(titleRes)
                .setIcon(iconRes)
                .setView(content)
                .setPositiveButton(positiveRes) { _, _ -> onPositive?.invoke() }
            if (onPositive != null) {
                builder.setNegativeButton(R.string.permission_close, null)
            }
            builder.show()
        }
    }

    private var foreground = false
    private var requesting = false
    private var lastStateSignature = Int.MIN_VALUE
    private var boundViews: CardViews? = null
    private var viewsBoundAttempted = false

    private class CardViews(
        val cardShizuku: View,
        val cardAccessibility: View,
        val headerShizuku: View,
        val headerAccessibility: View,
        val detailsShizuku: View,
        val detailsAccessibility: View,
        val infoShizuku: View,
        val infoAccessibility: View,
        val dotShizuku: View,
        val dotAccessibility: View,
        val tvTitle: TextView,
        val tvShizukuStatus: TextView,
        val btnCheck: Button,
        val tvAccessibilityStatus: TextView,
        val btnAccessibility: Button,
        val cardBattery: View?,
        val headerBattery: View?,
        val detailsBattery: View?,
        val infoBattery: View?,
        val dotBattery: View?,
        val tvBatteryStatus: TextView?,
        val btnBatteryInfo: Button?,
        val btnBatterySettings: Button?,
        val cardNotifications: View?,
        val headerNotifications: View?,
        val detailsNotifications: View?,
        val infoNotifications: View?,
        val dotNotifications: View?,
        val tvNotificationsStatus: TextView?,
        val btnNotificationsInfo: Button?,
        val btnNotifications: Button?
    )

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { code, _ ->
        if (code == REQUEST_CODE) {
            requesting = false
            activity.runOnUiThread { if (foreground) refresh() }
        }
    }

    fun resume() {
        foreground = true
        requesting = false
        Shizuku.addRequestPermissionResultListener(permissionListener)
        refresh()
    }

    fun pause() {
        foreground = false
        requesting = false
        Shizuku.removeRequestPermissionResultListener(permissionListener)
    }

    fun cancel() {
        requesting = false
    }

    fun enterTouchStep() = refresh()

    fun request() {
        if (!foreground || !isTouch() || requesting) return
        if (!available() || hasPermission()) {
            openShizuku()
            return
        }
        try {
            requesting = true
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (_: Exception) {
            requesting = false
            Toast.makeText(activity, R.string.shizuku_error, Toast.LENGTH_LONG).show()
        }
        refresh()
    }

    private fun openShizuku() {
        if (!isTouch()) return
        try {
            val intent = activity.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
            if (intent != null) {
                activity.startActivity(intent)
                return
            }
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
        showDetails(touch = true)
    }

    private fun ensureViewsBound(): CardViews? {
        boundViews?.let { return it }
        if (viewsBoundAttempted) return null
        viewsBoundAttempted = true
        val cardShizuku = activity.findViewById<View?>(R.id.cardShizuku) ?: return null
        val cardBattery = activity.findViewById<View?>(R.id.cardBattery)
        val cardNotifications = activity.findViewById<View?>(R.id.cardNotifications)

        val btnBatteryInfo = activity.findViewById<Button?>(R.id.btnBatteryInfo)?.apply {
            setOnClickListener { showBatteryDetails() }
        }
        val btnBatterySettings = activity.findViewById<Button?>(R.id.btnBatterySettings)?.apply {
            setText(R.string.permission_battery_fix_now)
            setOnClickListener { openBatterySettings(activity) }
        }
        val btnNotificationsInfo = activity.findViewById<Button?>(R.id.btnNotificationsInfo)?.apply {
            setOnClickListener { showNotificationDetails() }
        }
        val btnNotifications = activity.findViewById<Button?>(R.id.btnNotifications)?.apply {
            setOnClickListener {
                val callback = onRequestNotifications
                if (callback != null) {
                    callback.invoke()
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    handleNotificationPermissionAction(activity) {
                        ActivityCompat.requestPermissions(
                            activity,
                            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                            REQUEST_NOTIFICATIONS_FALLBACK
                        )
                    }
                }
            }
        }

        return CardViews(
            cardShizuku = cardShizuku,
            cardAccessibility = activity.findViewById(R.id.cardAccessibility),
            headerShizuku = activity.findViewById(R.id.permissionShizukuHeader),
            headerAccessibility = activity.findViewById(R.id.permissionAccessibilityHeader),
            detailsShizuku = activity.findViewById(R.id.detailsShizuku),
            detailsAccessibility = activity.findViewById(R.id.detailsAccessibility),
            infoShizuku = activity.findViewById(R.id.btnTouchInfo),
            infoAccessibility = activity.findViewById(R.id.btnAccessibilityInfo),
            dotShizuku = activity.findViewById(R.id.dotShizukuStatus),
            dotAccessibility = activity.findViewById(R.id.dotAccessibilityStatus),
            tvTitle = activity.findViewById(R.id.tvStatus),
            tvShizukuStatus = activity.findViewById(R.id.tvShizukuStatus),
            btnCheck = activity.findViewById(R.id.btnCheck),
            tvAccessibilityStatus = activity.findViewById(R.id.tvAccessibilityStatus),
            btnAccessibility = activity.findViewById(R.id.btnAccessibility),
            cardBattery = cardBattery,
            headerBattery = activity.findViewById(R.id.permissionBatteryHeader),
            detailsBattery = activity.findViewById(R.id.detailsBattery),
            infoBattery = activity.findViewById(R.id.btnBatteryInfo),
            dotBattery = activity.findViewById(R.id.dotBatteryStatus),
            tvBatteryStatus = activity.findViewById(R.id.tvBatteryStatus),
            btnBatteryInfo = btnBatteryInfo,
            btnBatterySettings = btnBatterySettings,
            cardNotifications = cardNotifications,
            headerNotifications = activity.findViewById(R.id.permissionNotificationsHeader),
            detailsNotifications = activity.findViewById(R.id.detailsNotifications),
            infoNotifications = activity.findViewById(R.id.btnNotificationsInfo),
            dotNotifications = activity.findViewById(R.id.dotNotificationsStatus),
            tvNotificationsStatus = activity.findViewById(R.id.tvNotificationsStatus),
            btnNotificationsInfo = btnNotificationsInfo,
            btnNotifications = btnNotifications
        ).also { boundViews = it }
    }

    fun updateCards() {
        val views = ensureViewsBound() ?: return
        val touch = isTouch()
        val avail = if (touch) available() else false
        val permitted = if (avail) hasPermission() else false
        val ready = TouchRendererService.isReady(activity)
        val enabled = if (ready) true else TouchRendererService.isEnabled(activity)
        val batteryState = BatteryOptimizationHelper.readState(activity)
        val notifMissing = !isNotificationPermissionGranted(activity)

        val signature = (if (touch) 1 shl 0 else 0) or
            (if (avail) 1 shl 1 else 0) or
            (if (permitted) 1 shl 2 else 0) or
            (if (requesting) 1 shl 3 else 0) or
            (if (ready) 1 shl 4 else 0) or
            (if (enabled) 1 shl 5 else 0) or
            (if (batteryState.isUnrestricted) 1 shl 6 else 0) or
            (if (batteryState.backgroundRestricted) 1 shl 7 else 0) or
            (if (notifMissing) 1 shl 8 else 0)
        if (signature == lastStateSignature) return
        lastStateSignature = signature

        views.cardShizuku.visibility = if (touch) View.VISIBLE else View.GONE
        views.cardAccessibility.visibility = View.VISIBLE

        views.tvTitle.setText(R.string.permission_shizuku_title)
        views.tvShizukuStatus.setText(
            when {
                !avail -> R.string.permission_shizuku_unavailable
                permitted -> R.string.permission_shizuku_ready
                requesting -> R.string.shizuku_requesting_permission
                else -> R.string.permission_shizuku_required
            }
        )
        views.btnCheck.apply {
            setText(
                when {
                    requesting -> R.string.shizuku_requesting_permission
                    !avail || permitted -> R.string.permission_open_shizuku
                    else -> R.string.permission_shizuku_allow
                }
            )
            isEnabled = touch && !requesting
        }

        views.tvAccessibilityStatus.setText(
            when {
                ready -> R.string.overlay_accessibility_connected
                enabled -> R.string.overlay_accessibility_connecting
                else -> R.string.overlay_accessibility_required
            }
        )
        views.btnAccessibility.apply {
            setText(if (enabled) R.string.permission_manage else R.string.permission_open_settings)
            isEnabled = true
        }

        renderCard(
            card = views.cardShizuku,
            header = views.headerShizuku,
            details = views.detailsShizuku,
            info = views.infoShizuku,
            dot = views.dotShizuku,
            status = views.tvShizukuStatus,
            titleId = R.string.permission_shizuku_title,
            ready = permitted,
            colorId = when {
                !touch -> R.color.permission_inactive
                permitted -> R.color.permission_ready
                requesting && avail -> R.color.permission_connecting
                else -> R.color.permission_missing
            },
            kind = CardKind.SHIZUKU
        )
        renderCard(
            card = views.cardAccessibility,
            header = views.headerAccessibility,
            details = views.detailsAccessibility,
            info = views.infoAccessibility,
            dot = views.dotAccessibility,
            status = views.tvAccessibilityStatus,
            titleId = R.string.overlay_accessibility_title,
            ready = ready,
            colorId = when {
                ready -> R.color.permission_ready
                enabled -> R.color.permission_connecting
                else -> R.color.permission_missing
            },
            kind = CardKind.ACCESSIBILITY
        )

        updateBatteryCard(views, batteryState)
        updateNotificationsCard(views, notifMissing)
    }

    private fun updateBatteryCard(views: CardViews, state: com.quyetgd.keyvieweroverlay.permissions.BatteryOptimizationState) {
        val card = views.cardBattery ?: return
        val header = views.headerBattery ?: return
        val details = views.detailsBattery ?: return
        val info = views.infoBattery ?: return
        val dot = views.dotBattery ?: return
        val status = views.tvBatteryStatus ?: return
        val ready = state.isUnrestricted

        card.visibility = View.VISIBLE
        status.setText(
            when {
                ready -> R.string.permission_battery_ready
                state.backgroundRestricted -> R.string.permission_battery_restricted
                else -> R.string.permission_battery_needed
            }
        )

        renderCard(
            card = card,
            header = header,
            details = details,
            info = info,
            dot = dot,
            status = status,
            titleId = R.string.permission_battery_title,
            ready = ready,
            colorId = when {
                ready -> R.color.permission_ready
                state.backgroundRestricted -> R.color.permission_missing
                else -> R.color.permission_connecting
            },
            kind = CardKind.BATTERY
        )
    }

    private fun updateNotificationsCard(views: CardViews, missing: Boolean) {
        val card = views.cardNotifications ?: return
        card.visibility = if (missing) View.VISIBLE else View.GONE
        if (!missing) return

        val header = views.headerNotifications ?: return
        val details = views.detailsNotifications ?: return
        val info = views.infoNotifications ?: return
        val dot = views.dotNotifications ?: return
        val status = views.tvNotificationsStatus ?: return

        renderCard(
            card = card,
            header = header,
            details = details,
            info = info,
            dot = dot,
            status = status,
            titleId = R.string.permission_notifications_title,
            ready = false,
            colorId = R.color.permission_missing,
            kind = CardKind.NOTIFICATIONS
        )
    }

    /** Presentation only: never mutates readiness or stores collapse state. */
    private fun renderCard(
        card: View,
        header: View,
        details: View,
        info: View,
        dot: View,
        status: TextView,
        titleId: Int,
        ready: Boolean,
        colorId: Int,
        kind: CardKind
    ) {
        val color = ContextCompat.getColor(activity, colorId)
        if (kind != CardKind.NOTIFICATIONS) {
            status.setTextColor(color)
        }
        dot.backgroundTintList = ColorStateList.valueOf(color)
        details.visibility = if (ready) View.GONE else View.VISIBLE
        info.visibility = if (ready) View.GONE else View.VISIBLE
        (card as? MaterialCardView)?.strokeColor = when {
            ready -> 0x2A81C784
            colorId == R.color.permission_connecting -> 0x66FFD54F
            else -> 0x44EF9A9A
        }

        header.importantForAccessibility = if (ready) {
            View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        } else {
            View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        }
        card.contentDescription = if (ready) "${activity.getString(titleId)}: ${status.text}" else null
        card.setOnClickListener(
            if (ready) {
                View.OnClickListener {
                    when (kind) {
                        CardKind.SHIZUKU -> showDetails(touch = true)
                        CardKind.ACCESSIBILITY -> showDetails(touch = false)
                        CardKind.BATTERY -> showBatteryDetails()
                        CardKind.NOTIFICATIONS -> showNotificationDetails()
                    }
                }
            } else {
                null
            }
        )
        card.isClickable = ready
        card.isFocusable = ready
        card.importantForAccessibility =
            if (ready) View.IMPORTANT_FOR_ACCESSIBILITY_YES else View.IMPORTANT_FOR_ACCESSIBILITY_NO

        val padding = (activity.resources.displayMetrics.density * if (ready) 10 else 14).toInt()
        val container = header.parent as View
        container.setPadding(container.paddingLeft, padding, container.paddingRight, padding)
    }

    fun showDetails(touch: Boolean = isTouch()) {
        if (touch) {
            val permitted = hasPermission()
            showPermissionInfoDialog(
                activity = activity,
                titleRes = R.string.permission_shizuku_title,
                iconRes = R.drawable.ic_touch_app,
                statusTextRes = when {
                    !available() -> R.string.permission_shizuku_unavailable
                    permitted -> R.string.permission_shizuku_ready
                    else -> R.string.permission_shizuku_required
                },
                statusColorRes = if (permitted) R.color.permission_ready else R.color.permission_missing,
                purposeRes = R.string.permission_shizuku_purpose,
                stepsRes = R.string.permission_shizuku_steps,
                scopeRes = R.string.permission_shizuku_scope,
                positiveRes = if (available() && !permitted) R.string.permission_shizuku_allow else R.string.permission_open_shizuku,
                onPositive = {
                    if (available() && !permitted) request() else openShizuku()
                }
            )
        } else {
            val ready = TouchRendererService.isReady(activity)
            val enabled = TouchRendererService.isEnabled(activity)
            showPermissionInfoDialog(
                activity = activity,
                titleRes = R.string.overlay_accessibility_title,
                iconRes = R.drawable.ic_keyboard,
                statusTextRes = when {
                    ready -> R.string.overlay_accessibility_connected
                    enabled -> R.string.overlay_accessibility_connecting
                    else -> R.string.overlay_accessibility_required
                },
                statusColorRes = when {
                    ready -> R.color.permission_ready
                    enabled -> R.color.permission_connecting
                    else -> R.color.permission_missing
                },
                purposeRes = R.string.permission_accessibility_purpose,
                stepsRes = R.string.permission_accessibility_steps,
                scopeRes = R.string.permission_accessibility_scope,
                positiveRes = if (enabled) R.string.permission_manage else R.string.permission_open_settings,
                onPositive = { openSettings(activity) }
            )
        }
    }

    fun showBatteryDetails() {
        val state = BatteryOptimizationHelper.readState(activity)
        val ready = state.isUnrestricted
        showPermissionInfoDialog(
            activity = activity,
            titleRes = R.string.permission_battery_title,
            iconRes = R.drawable.ic_battery_alert,
            statusTextRes = when {
                ready -> R.string.permission_battery_ready
                state.backgroundRestricted -> R.string.permission_battery_restricted
                else -> R.string.permission_battery_needed
            },
            statusColorRes = when {
                ready -> R.color.permission_ready
                state.backgroundRestricted -> R.color.permission_missing
                else -> R.color.permission_connecting
            },
            purposeRes = R.string.permission_battery_purpose,
            stepsRes = if (BatteryOptimizationHelper.isXiaomiDevice()) {
                R.string.permission_battery_xiaomi_steps
            } else {
                R.string.permission_battery_steps
            },
            scopeRes = R.string.permission_battery_scope,
            positiveRes = if (ready) R.string.permission_battery_manage else R.string.permission_battery_fix_now,
            onPositive = { openBatterySettings(activity) }
        )
    }

    fun showNotificationDetails() {
        showNotificationPermissionDialog(activity)
    }
}
