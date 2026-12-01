package com.quyetgd.keyvieweroverlay

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.SupportedLanguages
import java.lang.ref.WeakReference

class TouchRendererService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    companion object {
        private var connectedRef: WeakReference<TouchRendererService>? = null
        val connectedInstance: TouchRendererService? get() = connectedRef?.get()

        fun isEnabled(context: Context): Boolean {
            val component = ComponentName(context, TouchRendererService::class.java)
            return try {
                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                ) ?: return false
                Settings.Secure.getInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1 &&
                    enabled.split(':').any { ComponentName.unflattenFromString(it) == component }
            } catch (_: SecurityException) {
                false
            }
        }

        fun isReady(context: Context): Boolean = connectedInstance != null && isEnabled(context)
    }

    private var keyViewerView: View? = null
    private var pointerCanvasView: View? = null
    private lateinit var windowManager: WindowManager
    private var currentKeyMap: Map<Int, Int> = emptyMap()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(SupportedLanguages.wrapServiceContext(newBase))
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (connectedInstance === this) return
        connectedInstance?.disconnect()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        connectedRef = WeakReference(this)
        try {
            setupTouchCanvasOverlay()
        } catch (e: Exception) {
            AppLogger.e(this, "AccessibilityOverlay", "Cannot attach touch renderer", e)
        }

        val pref = KeyViewerPreferences.prefs(this)
        pref.registerOnSharedPreferenceChangeListener(this)
        updateKeyMap(pref)
        OverlayService.instance?.onAccessibilityHostConnected()
    }

    fun showKeyViewer(view: View, params: WindowManager.LayoutParams): Boolean {
        if (connectedInstance !== this) return false
        require(params.type == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        if (keyViewerView != null && keyViewerView !== view) {
            removeKeyViewer(keyViewerView!!)
        }
        return try {
            if (keyViewerView === view && view.parent != null) {
                params.token = (view.layoutParams as? WindowManager.LayoutParams)?.token
                windowManager.updateViewLayout(view, params)
            } else {
                params.token = null
                windowManager.addView(view, params)
                keyViewerView = view
            }
            true
        } catch (e: Exception) {
            AppLogger.e(this, "AccessibilityOverlay", "Cannot attach/update KeyViewer", e)
            false
        }
    }

    fun removeKeyViewer(view: View) {
        if (keyViewerView !== view) return
        try {
            windowManager.removeViewImmediate(view)
        } catch (e: Exception) {
            AppLogger.e(this, "AccessibilityOverlay", "Cannot remove KeyViewer", e)
        } finally {
            keyViewerView = null
        }
    }

    private fun updateKeyMap(pref: SharedPreferences) {
        val keyMode = KeyViewerPreferences.getKeyMode(pref)
        currentKeyMap = KeyViewerPreferences.buildKeyMap(pref, keyMode)
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        if (sharedPreferences == null || key == null) return
        if (key.startsWith("key_code_") ||
            key == KeyViewerPreferences.KEY_MODE ||
            key == KeyViewerPreferences.KEY_INPUT_SOURCE
        ) {
            updateKeyMap(sharedPreferences)
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val keyIndex = currentKeyMap[event.keyCode] ?: return false
        val service = OverlayService.instance ?: return false

        when (event.action) {
            KeyEvent.ACTION_DOWN -> {
                if (event.repeatCount == 0) {
                    service.triggerKeyPressFromKeyboard(keyIndex, isDown = true, eventTime = event.eventTime)
                }
            }
            KeyEvent.ACTION_UP -> {
                service.triggerKeyPressFromKeyboard(keyIndex, isDown = false, eventTime = event.eventTime)
            }
        }
        return false
    }

    private fun setupTouchCanvasOverlay() {
        pointerCanvasView = object : View(this) {
            private val blackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                style = Paint.Style.STROKE
                strokeWidth = 10f
                alpha = 204
            }
            private val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 5f
                alpha = 204
            }

            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                for (pt in SharedTouchData.points) {
                    if (pt.isActive) {
                        canvas.drawCircle(pt.x, pt.y, 40f, blackPaint)
                        canvas.drawCircle(pt.x, pt.y, 40f, whitePaint)
                    }
                }
            }
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSPARENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        windowManager.addView(pointerCanvasView, params)
        SharedTouchData.invalidateCallback = {
            pointerCanvasView?.postInvalidate()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        disconnect()
        return super.onUnbind(intent)
    }

    private fun disconnect() {
        val wasConnected = connectedInstance === this
        if (wasConnected) connectedRef = null
        KeyViewerPreferences.prefs(this).unregisterOnSharedPreferenceChangeListener(this)
        keyViewerView?.let { removeKeyViewer(it) }
        pointerCanvasView?.let { view ->
            if (::windowManager.isInitialized) {
                try {
                    windowManager.removeViewImmediate(view)
                } catch (e: Exception) {
                    AppLogger.e(this, "AccessibilityOverlay", "Cannot remove touch renderer", e)
                }
            }
        }
        pointerCanvasView = null
        currentKeyMap = emptyMap()
        if (wasConnected) {
            SharedTouchData.invalidateCallback = null
            OverlayService.instance?.onAccessibilityHostDisconnected()
        }
    }

    override fun onDestroy() {
        disconnect()
        super.onDestroy()
    }
}
