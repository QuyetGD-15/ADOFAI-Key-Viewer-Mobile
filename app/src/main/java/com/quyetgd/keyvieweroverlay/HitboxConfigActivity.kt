package com.quyetgd.keyvieweroverlay

import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.quyetgd.keyvieweroverlay.data.HitboxRect
import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.ui.AlignRect
import com.quyetgd.keyvieweroverlay.ui.AlignmentCanvasView
import com.quyetgd.keyvieweroverlay.ui.AspectRatioPreset
import com.quyetgd.keyvieweroverlay.ui.ConfigBackgroundLoader
import com.quyetgd.keyvieweroverlay.ui.ViewerAlignmentMath
import com.quyetgd.keyvieweroverlay.ui.suppressCrossOrientationTransition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class HitboxConfigActivity : AppCompatActivity() {

    private val kvPrefs by lazy { KeyViewerPreferences.prefs(this) }
    private val hitboxPrefs by lazy { HitboxRepository.prefs(this) }

    private lateinit var hitboxRoot: FrameLayout
    private lateinit var hitboxStage: FrameLayout
    private lateinit var alignmentCanvas: AlignmentCanvasView
    private lateinit var hitboxes: Array<HitboxView>
    private lateinit var autoPreview: AutoHitboxPreviewView

    private lateinit var hudContainer: LinearLayout
    private lateinit var toolbarCard: View
    private lateinit var optionsCard: View
    private lateinit var btnShowToolbar: MaterialButton
    private lateinit var btnHitboxOptions: ImageButton

    private lateinit var toggleMode: MaterialButtonToggleGroup
    private lateinit var btnModeCustom: MaterialButton
    private lateinit var btnModeAuto: MaterialButton
    private lateinit var tvStatus: TextView

    private lateinit var swSnap: SwitchMaterial
    private lateinit var toggleAspect: MaterialButtonToggleGroup
    private lateinit var btnAspectDevice: MaterialButton
    private lateinit var btnAspect16_9: MaterialButton
    private lateinit var btnAspect4_3: MaterialButton
    private lateinit var btnFitFrame: MaterialButton
    private lateinit var btnClearBg: View
    private lateinit var bgOpacityContainer: View
    private lateinit var tvBgOpacityLabel: TextView
    private lateinit var seekBgOpacity: Slider

    private var keyMode: Int = KeyViewerPreferences.DEFAULT_KEY_MODE
    private var dirty = false
    private var draftReady = false
    private var selectedIndex = 0
    private var draftAutoMode = false
    private var snapEnabled = true
    private var hudAtTop = true
    private var optionsOpen = false

    private var aspectPreset = AspectRatioPreset.DEVICE
    private var bgOpacityPercent = 75
    private var screenWidthPx = 1920f
    private var screenHeightPx = 1080f
    private var safeTopInset = 0
    private var safeBottomInset = 0
    private var safeRightInset = 0

    private var suppressModeCallback = false
    private var suppressAspectCallback = false
    private var suppressBgSliderCallback = false
    private val scratchOtherBoxes = ArrayList<AlignRect>(16)

    private val pickBackgroundLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                importBackgroundImage(uri)
            }
        }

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

        resolveLandscapeScreenSize()
        keyMode = savedInstanceState?.getInt("draft_mode") ?: KeyViewerPreferences.getKeyMode(kvPrefs)
        draftAutoMode = savedInstanceState?.getBoolean("draft_auto_mode") ?: HitboxRepository.isAutoMode(hitboxPrefs)
        val initialDivider = savedInstanceState?.getFloat("draft_auto_divider")
            ?: HitboxRepository.getAutoDividerFraction(hitboxPrefs)
        snapEnabled = savedInstanceState?.getBoolean("draft_snap") ?: true
        hudAtTop = savedInstanceState?.getBoolean("draft_hud_top") ?: true

        aspectPreset = AspectRatioPreset.fromPref(
            kvPrefs.getString(KeyViewerPreferences.KEY_CONFIG_ASPECT_RATIO, AspectRatioPreset.DEVICE.prefValue)
        )
        bgOpacityPercent = kvPrefs.getInt(KeyViewerPreferences.KEY_CONFIG_BG_OPACITY, 75).coerceIn(15, 100)

        bindViews()
        setupHitboxes()
        loadSavedBackgroundAsync()

        autoPreview.dividerFraction = initialDivider
        autoPreview.onDividerChanged = {
            dirty = true
            updateStatus()
        }

        setupListeners()
        syncAspectButtons()
        setHitboxMode(draftAutoMode)
        applyHudPlacement()

        val btnSave = findViewById<View>(R.id.btnSaveHitbox)
        val btnReset = findViewById<View>(R.id.btnResetHitbox)
        btnSave.isEnabled = false
        btnReset.isEnabled = false

        hitboxRoot.doOnLayout {
            val rw = hitboxRoot.width.toFloat()
            val rh = hitboxRoot.height.toFloat()
            if (rw > 1f && rh > 1f) {
                screenWidthPx = rw
                screenHeightPx = rh
            }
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

        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_START_EDIT)
    }

    private fun bindViews() {
        hitboxRoot = findViewById(R.id.hitbox_root)
        hitboxStage = findViewById(R.id.hitbox_stage)
        alignmentCanvas = findViewById(R.id.hitboxAlignmentCanvas)
        autoPreview = findViewById(R.id.auto_hitbox_preview)

        hudContainer = findViewById(R.id.hitbox_hud_container)
        toolbarCard = findViewById(R.id.hitbox_toolbar)
        optionsCard = findViewById(R.id.hitbox_options_card)
        btnShowToolbar = findViewById(R.id.btnShowHitboxToolbar)
        btnHitboxOptions = findViewById(R.id.btnHitboxOptions)

        toggleMode = findViewById(R.id.toggleHitboxMode)
        btnModeCustom = findViewById(R.id.btnHitboxModeCustom)
        btnModeAuto = findViewById(R.id.btnHitboxModeAuto)
        tvStatus = findViewById(R.id.hitbox_status)

        swSnap = findViewById(R.id.swHitboxSnap)
        toggleAspect = findViewById(R.id.toggleHitboxAspect)
        btnAspectDevice = findViewById(R.id.btnHitboxAspectDevice)
        btnAspect16_9 = findViewById(R.id.btnHitboxAspect16_9)
        btnAspect4_3 = findViewById(R.id.btnHitboxAspect4_3)
        btnFitFrame = findViewById(R.id.btnHitboxFitFrame)
        btnClearBg = findViewById(R.id.btnHitboxClearBg)
        bgOpacityContainer = findViewById(R.id.hitboxBgOpacityContainer)
        tvBgOpacityLabel = findViewById(R.id.tvHitboxBgOpacityLabel)
        seekBgOpacity = findViewById(R.id.seekHitboxBgOpacity)

        swSnap.isChecked = snapEnabled
        suppressBgSliderCallback = true
        seekBgOpacity.value = bgOpacityPercent.toFloat().coerceIn(seekBgOpacity.valueFrom, seekBgOpacity.valueTo)
        suppressBgSliderCallback = false
        tvBgOpacityLabel.text = getString(R.string.config_bg_opacity, bgOpacityPercent)

        alignmentCanvas.setBackgroundOpacity(bgOpacityPercent / 100f)
        alignmentCanvas.setAspectPreset(aspectPreset, aspectLabel(aspectPreset))
        alignmentCanvas.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = (right - left).toFloat()
            val h = (bottom - top).toFloat()
            if (w > 1f && h > 1f) {
                screenWidthPx = w
                screenHeightPx = h
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(hitboxRoot) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            safeTopInset = safe.top
            safeBottomInset = safe.bottom
            safeRightInset = safe.right
            applyHudPlacement()
            insets
        }
        ViewCompat.requestApplyInsets(hitboxRoot)
    }

    private fun setupHitboxes() {
        hitboxes = Array(keyMode) { index ->
            HitboxView(this).apply {
                hitboxNumber = (index + 1).toString()
                layoutParams = FrameLayout.LayoutParams(100, 100)
                onSelected = {
                    selectHitbox(this)
                    if (optionsOpen) {
                        optionsOpen = false
                        updateOptionsVisibility()
                    }
                }
                onGeometryChanged = {
                    dirty = true
                    updateStatus()
                }
                snapEnvironmentProvider = {
                    scratchOtherBoxes.clear()
                    for (box in hitboxes) {
                        if (box !== this) {
                            scratchOtherBoxes.add(box.visualBounds())
                        }
                    }
                    HitboxView.SnapEnvironment(
                        screenWidth = screenWidthPx,
                        screenHeight = screenHeightPx,
                        aspectPreset = aspectPreset,
                        snapEnabled = snapEnabled,
                        otherBoxes = scratchOtherBoxes
                    )
                }
                onSnapGuidesChanged = { gx, gy ->
                    alignmentCanvas.setActiveSnapGuides(gx, gy)
                }
            }.also { hitboxStage.addView(it) }
        }
    }

    private fun setupListeners() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = requestClose()
        })

        toggleMode.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressModeCallback) return@addOnButtonCheckedListener
            val nextAuto = checkedId == R.id.btnHitboxModeAuto
            if (nextAuto != draftAutoMode) {
                dirty = true
                setHitboxMode(nextAuto)
            }
        }

        btnHitboxOptions.setOnClickListener {
            optionsOpen = !optionsOpen
            updateOptionsVisibility()
        }

        findViewById<ImageButton>(R.id.btnSwapHitboxHud).setOnClickListener {
            hudAtTop = !hudAtTop
            applyHudPlacement()
        }

        findViewById<ImageButton>(R.id.btnHideHitboxHud).setOnClickListener {
            optionsOpen = false
            updateOptionsVisibility()
            hudContainer.visibility = View.GONE
            btnShowToolbar.visibility = View.VISIBLE
        }

        btnShowToolbar.setOnClickListener {
            btnShowToolbar.visibility = View.GONE
            hudContainer.visibility = View.VISIBLE
        }

        findViewById<View>(R.id.btnCloseHitbox).setOnClickListener {
            onBackPressedDispatcher.onBackPressed()
        }

        findViewById<View>(R.id.btnSaveHitbox).setOnClickListener {
            saveHitboxCoordinates()
        }

        findViewById<View>(R.id.btnResetHitbox).setOnClickListener {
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

        swSnap.setOnCheckedChangeListener { _, checked ->
            snapEnabled = checked
        }

        toggleAspect.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressAspectCallback) return@addOnButtonCheckedListener
            aspectPreset = when (checkedId) {
                R.id.btnHitboxAspect16_9 -> AspectRatioPreset.RATIO_16_9
                R.id.btnHitboxAspect4_3 -> AspectRatioPreset.RATIO_4_3
                else -> AspectRatioPreset.DEVICE
            }
            kvPrefs.edit().putString(KeyViewerPreferences.KEY_CONFIG_ASPECT_RATIO, aspectPreset.prefValue).apply()
            alignmentCanvas.setAspectPreset(aspectPreset, aspectLabel(aspectPreset))
            styleAspectButtons()
        }

        btnFitFrame.setOnClickListener {
            if (!draftAutoMode) {
                fitHitboxesToActiveFrame()
                dirty = true
                updateStatus()
            }
        }

        findViewById<View>(R.id.btnHitboxPickBg).setOnClickListener {
            pickBackgroundLauncher.launch("image/*")
        }

        btnClearBg.setOnClickListener {
            clearSavedBackground()
        }

        seekBgOpacity.setLabelFormatter { value -> "${value.toInt()}%" }
        seekBgOpacity.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressBgSliderCallback) return@addOnChangeListener
            bgOpacityPercent = value.toInt().coerceIn(15, 100)
            kvPrefs.edit().putInt(KeyViewerPreferences.KEY_CONFIG_BG_OPACITY, bgOpacityPercent).apply()
            alignmentCanvas.setBackgroundOpacity(bgOpacityPercent / 100f)
            tvBgOpacityLabel.text = getString(R.string.config_bg_opacity, bgOpacityPercent)
        }
    }

    private fun setHitboxMode(auto: Boolean) {
        draftAutoMode = auto
        suppressModeCallback = true
        toggleMode.check(if (auto) R.id.btnHitboxModeAuto else R.id.btnHitboxModeCustom)
        suppressModeCallback = false

        listOf(btnModeCustom, btnModeAuto).forEach { btn ->
            val selected = btn.id == toggleMode.checkedButtonId
            btn.backgroundTintList = ColorStateList.valueOf(
                if (selected) 0xFF115E59.toInt() else 0xFF1A1A23.toInt()
            )
            btn.strokeColor = ColorStateList.valueOf(
                if (selected) 0xFF2DD4BF.toInt() else 0xFF3E3E50.toInt()
            )
            btn.setTextColor(if (selected) Color.WHITE else 0xFFD1D5DB.toInt())
        }

        autoPreview.visibility = if (auto) View.VISIBLE else View.GONE
        hitboxes.forEach { it.visibility = if (auto) View.GONE else View.VISIBLE }
        btnFitFrame.visibility = if (auto) View.GONE else View.VISIBLE
        swSnap.isEnabled = !auto
        alignmentCanvas.setActiveSnapGuides(null, null)
        updateStatus()
    }

    private fun updateOptionsVisibility() {
        optionsCard.visibility = if (optionsOpen) View.VISIBLE else View.GONE
        btnHitboxOptions.setColorFilter(if (optionsOpen) 0xFF5EEAD4.toInt() else 0xFFE5E7EB.toInt())
    }

    private fun applyHudPlacement() {
        val margin = dp(8)
        val hudLp = hudContainer.layoutParams as FrameLayout.LayoutParams
        hudLp.gravity = (if (hudAtTop) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL
        hudLp.setMargins(
            margin,
            margin + if (hudAtTop) safeTopInset else 0,
            margin,
            margin + if (!hudAtTop) safeBottomInset else 0
        )
        hudContainer.layoutParams = hudLp

        // Keep expandable options card facing inward toward center of screen.
        val firstChild = hudContainer.getChildAt(0)
        if (hudAtTop && firstChild !== toolbarCard) {
            hudContainer.removeView(optionsCard)
            hudContainer.addView(optionsCard, 1)
        } else if (!hudAtTop && firstChild !== optionsCard) {
            hudContainer.removeView(optionsCard)
            hudContainer.addView(optionsCard, 0)
        }

        val showLp = btnShowToolbar.layoutParams as FrameLayout.LayoutParams
        showLp.gravity = (if (hudAtTop) Gravity.TOP else Gravity.BOTTOM) or Gravity.END
        showLp.setMargins(
            dp(12),
            dp(12) + if (hudAtTop) safeTopInset else 0,
            dp(12) + safeRightInset,
            dp(12) + if (!hudAtTop) safeBottomInset else 0
        )
        btnShowToolbar.layoutParams = showLp
    }

    private fun selectHitbox(selected: HitboxView) {
        selectedIndex = hitboxes.indexOf(selected).coerceAtLeast(0)
        hitboxes.forEach { it.editingSelected = it === selected }
        selected.bringToFront()
        updateStatus()
    }

    private fun updateStatus() {
        if (!::tvStatus.isInitialized) return
        val base = if (draftAutoMode) {
            val leftPct = (autoPreview.dividerFraction * 100f).roundToInt()
            "${getString(R.string.hitbox_mode_auto)} ($leftPct% | ${100 - leftPct}%)"
        } else if (::hitboxes.isInitialized && selectedIndex in hitboxes.indices) {
            val vBounds = hitboxes[selectedIndex].visualBounds()
            val vw = vBounds.width.roundToInt().coerceAtLeast(0)
            val vh = vBounds.height.roundToInt().coerceAtLeast(0)
            getString(R.string.hitbox_editor_status_dims, hitboxes[selectedIndex].hitboxNumber, vw, vh)
        } else {
            getString(R.string.hitbox_editor_title)
        }
        tvStatus.text = if (dirty) {
            "$base • ${getString(R.string.hitbox_editor_unsaved)}"
        } else {
            base
        }
    }

    private fun syncAspectButtons() {
        suppressAspectCallback = true
        val id = when (aspectPreset) {
            AspectRatioPreset.DEVICE -> R.id.btnHitboxAspectDevice
            AspectRatioPreset.RATIO_16_9 -> R.id.btnHitboxAspect16_9
            AspectRatioPreset.RATIO_4_3 -> R.id.btnHitboxAspect4_3
        }
        toggleAspect.check(id)
        suppressAspectCallback = false
        styleAspectButtons()
    }

    private fun styleAspectButtons() {
        val checkedId = toggleAspect.checkedButtonId
        listOf(btnAspectDevice, btnAspect16_9, btnAspect4_3).forEach { btn ->
            val selected = btn.id == checkedId
            btn.backgroundTintList = ColorStateList.valueOf(
                if (selected) 0xFF4C1D95.toInt() else 0xFF1A1A23.toInt()
            )
            btn.strokeColor = ColorStateList.valueOf(
                if (selected) 0xFFA78BFA.toInt() else 0xFF3E3E50.toInt()
            )
            btn.setTextColor(if (selected) Color.WHITE else 0xFFD1D5DB.toInt())
        }
    }

    private fun aspectLabel(preset: AspectRatioPreset): String = when (preset) {
        AspectRatioPreset.DEVICE -> getString(R.string.config_aspect_device)
        AspectRatioPreset.RATIO_16_9 -> getString(R.string.config_aspect_16_9)
        AspectRatioPreset.RATIO_4_3 -> getString(R.string.config_aspect_4_3)
    }

    private fun fitHitboxesToActiveFrame() {
        val frame = ViewerAlignmentMath.computeAspectFrame(screenWidthPx, screenHeightPx, aspectPreset)
        val rects = HitboxRepository.computeDefaultHitboxes(
            keyMode = keyMode,
            screenWidthPx = frame.width,
            screenHeightPx = frame.height
        ).map { r ->
            r.copy(x = r.x + frame.left, y = r.y + frame.top)
        }
        applyHitboxRects(rects)
    }

    private fun resetHitboxesToDefault() {
        val defaults = HitboxRepository.computeDefaultHitboxes(keyMode, screenWidthPx, screenHeightPx)
        applyHitboxRects(defaults)
    }

    private fun loadHitboxCoordinates() {
        if (!HitboxRepository.hasSavedHitboxes(hitboxPrefs, keyMode)) {
            resetHitboxesToDefault()
            return
        }
        val rects = HitboxRepository.loadOrInitHitboxes(hitboxPrefs, keyMode, screenWidthPx, screenHeightPx)
        applyHitboxRects(rects)
    }

    private fun applyHitboxRects(rects: List<HitboxRect>) {
        val rootLocation = IntArray(2)
        hitboxStage.getLocationOnScreen(rootLocation)
        hitboxes.forEachIndexed { index, view ->
            val rect = rects[index]
            view.x = rect.x - rootLocation[0].toFloat()
            view.y = rect.y - rootLocation[1].toFloat()
            view.layoutParams = view.layoutParams.apply {
                width = rect.width
                height = rect.height
            }
        }
        updateStatus()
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
            pref = hitboxPrefs,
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

    private fun importBackgroundImage(uri: Uri) {
        val maxEdge = screenWidthPx.toInt().coerceIn(1280, 2560)
        lifecycleScope.launch {
            val bitmap = try {
                ConfigBackgroundLoader.importFromUri(this@HitboxConfigActivity, uri, maxEdge)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (isFinishing || isDestroyed) {
                bitmap?.recycle()
                return@launch
            }
            if (bitmap != null) {
                alignmentCanvas.setBackgroundImage(bitmap)
                setBackgroundControlsVisible(true)
            } else {
                Toast.makeText(this@HitboxConfigActivity, R.string.config_bg_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadSavedBackgroundAsync() {
        lifecycleScope.launch {
            val bitmap = ConfigBackgroundLoader.loadSaved(this@HitboxConfigActivity)
            if (isFinishing || isDestroyed) {
                bitmap?.recycle()
                return@launch
            }
            if (bitmap != null) {
                alignmentCanvas.setBackgroundImage(bitmap)
                setBackgroundControlsVisible(true)
            } else {
                setBackgroundControlsVisible(false)
            }
        }
    }

    private fun clearSavedBackground() {
        lifecycleScope.launch {
            ConfigBackgroundLoader.deleteSaved(this@HitboxConfigActivity)
        }
        alignmentCanvas.setBackgroundImage(null)
        setBackgroundControlsVisible(false)
    }

    private fun setBackgroundControlsVisible(hasBackground: Boolean) {
        val vis = if (hasBackground) View.VISIBLE else View.GONE
        btnClearBg.visibility = vis
        bgOpacityContainer.visibility = vis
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

    private fun resolveLandscapeScreenSize() {
        val rm = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(rm)
        screenWidthPx = maxOf(rm.widthPixels, rm.heightPixels).coerceAtLeast(1).toFloat()
        screenHeightPx = minOf(rm.widthPixels, rm.heightPixels).coerceAtLeast(1).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun hideSystemUI() {
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        if (draftReady) {
            outState.putInt("draft_mode", keyMode)
            outState.putBoolean("draft_dirty", dirty)
            outState.putInt("draft_selected", selectedIndex)
            outState.putBoolean("draft_auto_mode", draftAutoMode)
            outState.putFloat("draft_auto_divider", autoPreview.dividerFraction)
            outState.putBoolean("draft_snap", snapEnabled)
            outState.putBoolean("draft_hud_top", hudAtTop)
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

    override fun finish() {
        super.finish()
        suppressCrossOrientationTransition(isClosing = true)
    }

    override fun onDestroy() {
        alignmentCanvas.releaseBitmap()
        super.onDestroy()
        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_STOP_EDIT)
    }
}
