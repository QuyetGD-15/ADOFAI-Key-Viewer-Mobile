package com.quyetgd.keyvieweroverlay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.RadioButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.quyetgd.keyvieweroverlay.data.HitboxRect
import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.ui.suppressCrossOrientationTransition

class HitboxConfigActivity : AppCompatActivity() {

    private lateinit var hitboxes: Array<HitboxView>
    private var keyMode: Int = KeyViewerPreferences.DEFAULT_KEY_MODE
    private var dirty = false
    private var draftReady = false
    private var selectedIndex = 0
    private var draftAutoMode = false
    private lateinit var autoPreview: AutoHitboxPreviewView
    private lateinit var gridOverlay: View
    private lateinit var radioCustom: RadioButton
    private lateinit var radioAuto: RadioButton
    private lateinit var tvStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        hideSystemUI()
        suppressCrossOrientationTransition(isClosing = true)
        setContentView(R.layout.activity_hitbox_config)

        val kvPrefs = KeyViewerPreferences.prefs(this)
        val hitboxPrefs = HitboxRepository.prefs(this)
        keyMode = savedInstanceState?.getInt("draft_mode") ?: KeyViewerPreferences.getKeyMode(kvPrefs)
        draftAutoMode = savedInstanceState?.getBoolean("draft_auto_mode") ?: HitboxRepository.isAutoMode(hitboxPrefs)
        val initialDivider = savedInstanceState?.getFloat("draft_auto_divider")
            ?: HitboxRepository.getAutoDividerFraction(hitboxPrefs)

        setupHitboxesAndGrid()
        autoPreview = findViewById(R.id.auto_hitbox_preview)
        radioAuto = findViewById(R.id.radio_hitbox_auto)
        radioCustom = findViewById(R.id.radio_hitbox_custom)
        tvStatus = findViewById(R.id.hitbox_status)

        autoPreview.dividerFraction = initialDivider
        autoPreview.onDividerChanged = {
            dirty = true
            updateStatus()
        }

        radioCustom.setOnClickListener {
            if (draftAutoMode) {
                dirty = true
                setHitboxMode(false)
            }
        }
        radioAuto.setOnClickListener {
            if (!draftAutoMode) {
                dirty = true
                setHitboxMode(true)
            }
        }
        setHitboxMode(draftAutoMode)

        val toolbar = findViewById<View>(R.id.hitbox_toolbar)
        val margin = (8 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(toolbar) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val params = view.layoutParams as FrameLayout.LayoutParams
            params.setMargins(margin + safe.left, margin + safe.top, margin + safe.right, margin)
            view.layoutParams = params
            insets
        }
        ViewCompat.requestApplyInsets(toolbar)

        val btnSave = findViewById<Button>(R.id.btnSaveHitbox)
        val btnReset = findViewById<Button>(R.id.btnResetHitbox)
        btnSave.isEnabled = false
        btnReset.isEnabled = false

        findViewById<FrameLayout>(R.id.hitbox_root).doOnLayout {
            loadHitboxCoordinates()
            val geometry = savedInstanceState?.getFloatArray("draft_geometry")
            if (geometry != null && geometry.size == keyMode * 4) {
                hitboxes.forEachIndexed { index, view ->
                    view.x = geometry[index * 4]
                    view.y = geometry[index * 4 + 1]
                    view.layoutParams = view.layoutParams.apply {
                        width = geometry[index * 4 + 2].toInt()
                        height = geometry[index * 4 + 3].toInt()
                    }
                }
            }
            dirty = savedInstanceState?.getBoolean("draft_dirty") ?: false
            selectedIndex = (savedInstanceState?.getInt("draft_selected") ?: 0).coerceIn(hitboxes.indices)
            selectHitbox(hitboxes[selectedIndex])
            draftReady = true
            btnSave.isEnabled = true
            btnReset.isEnabled = true
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = requestClose()
        })
        findViewById<Button>(R.id.btnCloseHitbox).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }
        btnSave.setOnClickListener { saveHitboxCoordinates() }
        btnReset.setOnClickListener {
            if (draftAutoMode) {
                autoPreview.dividerFraction = HitboxRepository.DEFAULT_AUTO_DIVIDER
                dirty = true
                updateStatus()
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.hitbox_editor_reset_title)
                    .setMessage(R.string.hitbox_editor_reset_message)
                    .setNegativeButton(R.string.hitbox_editor_cancel, null)
                    .setPositiveButton(R.string.reset) { _, _ ->
                        resetHitboxesToDefault()
                        dirty = true
                        updateStatus()
                    }
                    .show()
            }
        }

        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_START_EDIT)
    }

    private fun setHitboxMode(auto: Boolean) {
        draftAutoMode = auto
        radioAuto.isChecked = auto
        radioCustom.isChecked = !auto
        autoPreview.visibility = if (auto) View.VISIBLE else View.GONE
        hitboxes.forEach { it.visibility = if (auto) View.GONE else View.VISIBLE }
        gridOverlay.visibility = if (auto) View.GONE else View.VISIBLE
        updateStatus()
    }

    private fun setupHitboxesAndGrid() {
        val root = findViewById<FrameLayout>(R.id.hitbox_root)
        root.setBackgroundColor(Color.parseColor("#151515"))

        gridOverlay = object : View(this) {
            private val paint = Paint().apply {
                color = Color.parseColor("#252525")
                strokeWidth = 2f
            }

            override fun onDraw(canvas: Canvas) {
                val step = width.toFloat() / keyMode
                for (i in 1 until keyMode) {
                    val x = i * step
                    canvas.drawLine(x, 0f, x, height.toFloat(), paint)
                }
            }
        }
        root.addView(
            gridOverlay,
            0,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        hitboxes = Array(keyMode) { index ->
            HitboxView(this).apply {
                hitboxNumber = (index + 1).toString()
                layoutParams = FrameLayout.LayoutParams(100, 100)
                onSelected = { selectHitbox(this) }
                onGeometryChanged = {
                    dirty = true
                    updateStatus()
                }
            }.also { root.addView(it, index + 1) }
        }
    }

    private fun selectHitbox(selected: HitboxView) {
        selectedIndex = hitboxes.indexOf(selected).coerceAtLeast(0)
        hitboxes.forEach { it.editingSelected = it === selected }
        updateStatus()
    }

    private fun updateStatus() {
        if (!::tvStatus.isInitialized) return
        val base = if (draftAutoMode) {
            getString(R.string.hitbox_mode_auto_status)
        } else {
            getString(R.string.hitbox_editor_status, hitboxes[selectedIndex].hitboxNumber)
        }
        tvStatus.text = if (dirty) {
            "$base • ${getString(R.string.hitbox_editor_unsaved)}"
        } else {
            base
        }
    }

    private fun requestClose() {
        if (!dirty) {
            finish()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.hitbox_editor_discard_title)
            .setMessage(R.string.hitbox_editor_discard_message)
            .setNegativeButton(R.string.hitbox_editor_cancel, null)
            .setPositiveButton(R.string.hitbox_editor_discard) { _, _ -> finish() }
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (draftReady) {
            outState.putInt("draft_mode", keyMode)
            outState.putBoolean("draft_dirty", dirty)
            outState.putInt("draft_selected", selectedIndex)
            outState.putBoolean("draft_auto_mode", draftAutoMode)
            outState.putFloat("draft_auto_divider", autoPreview.dividerFraction)
            outState.putFloatArray("draft_geometry", FloatArray(keyMode * 4).also { geometry ->
                hitboxes.forEachIndexed { index, view ->
                    geometry[index * 4] = view.x
                    geometry[index * 4 + 1] = view.y
                    geometry[index * 4 + 2] = view.layoutParams.width.toFloat()
                    geometry[index * 4 + 3] = view.layoutParams.height.toFloat()
                }
            })
        }
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        hideSystemUI()
        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_VISIBILITY) {
            putExtra("isVisible", false)
        }
    }

    override fun onPause() {
        super.onPause()
        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_VISIBILITY) {
            putExtra("isVisible", true)
        }
    }

    private fun hideSystemUI() {
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    private fun saveHitboxCoordinates() {
        val location = IntArray(2)
        val rects = hitboxes.map { view ->
            view.getLocationOnScreen(location)
            HitboxRect(
                x = location[0].toFloat(),
                y = location[1].toFloat(),
                width = view.layoutParams.width,
                height = view.layoutParams.height
            )
        }
        HitboxRepository.saveAll(
            pref = HitboxRepository.prefs(this),
            keyMode = keyMode,
            hitboxes = rects,
            autoMode = draftAutoMode,
            autoDividerFraction = autoPreview.dividerFraction
        )
        dirty = false
        Toast.makeText(this, getString(R.string.toast_config_saved), Toast.LENGTH_SHORT).show()
        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_STOP_EDIT)
        finish()
    }

    private fun loadHitboxCoordinates() {
        val hitboxPref = HitboxRepository.prefs(this)
        if (!HitboxRepository.hasSavedHitboxes(hitboxPref, keyMode)) {
            resetHitboxesToDefault()
            return
        }

        val (physW, physH) = getLandscapeScreenSize()
        val rects = HitboxRepository.loadOrInitHitboxes(hitboxPref, keyMode, physW, physH)
        val rootLocation = IntArray(2)

        hitboxes.forEachIndexed { index, view ->
            val rect = rects[index]
            val parentView = view.parent as? View
            if (parentView != null) {
                parentView.getLocationOnScreen(rootLocation)
                view.x = rect.x - rootLocation[0].toFloat()
                view.y = rect.y - rootLocation[1].toFloat()
            } else {
                view.x = rect.x
                view.y = rect.y
            }
            view.layoutParams = view.layoutParams.apply {
                width = rect.width
                height = rect.height
            }
        }
    }

    private fun resetHitboxesToDefault() {
        val (screenWidth, screenHeight) = getLandscapeScreenSize()
        val defaults = HitboxRepository.computeDefaultHitboxes(keyMode, screenWidth, screenHeight)
        hitboxes.forEachIndexed { index, view ->
            val rect = defaults[index]
            view.x = rect.x
            view.y = rect.y
            view.layoutParams = view.layoutParams.apply {
                width = rect.width
                height = rect.height
            }
        }
    }

    private fun getLandscapeScreenSize(): Pair<Float, Float> {
        val realMetrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(realMetrics)
        val w = maxOf(realMetrics.widthPixels, realMetrics.heightPixels).toFloat()
        val h = minOf(realMetrics.widthPixels, realMetrics.heightPixels).toFloat()
        return w to h
    }

    override fun finish() {
        super.finish()
        suppressCrossOrientationTransition(isClosing = true)
    }

    override fun onDestroy() {
        super.onDestroy()
        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_STOP_EDIT)
    }
}
