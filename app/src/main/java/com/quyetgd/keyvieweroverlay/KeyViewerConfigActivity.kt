package com.quyetgd.keyvieweroverlay

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.KeyViewerSettings
import com.quyetgd.keyvieweroverlay.overlay.KeyViewerRenderer
import com.quyetgd.keyvieweroverlay.ui.AlignmentCanvasView
import com.quyetgd.keyvieweroverlay.ui.AspectRatioPreset
import com.quyetgd.keyvieweroverlay.ui.ViewerAlignmentMath
import com.quyetgd.keyvieweroverlay.ui.suppressCrossOrientationTransition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs

class KeyViewerConfigActivity : AppCompatActivity() {

    private val prefs by lazy { KeyViewerPreferences.prefs(this) }

    private lateinit var configRoot: FrameLayout
    private lateinit var alignmentCanvas: AlignmentCanvasView
    private lateinit var viewerContainer: FrameLayout
    private lateinit var panelContainer: FrameLayout
    private lateinit var btnShowPanel: MaterialButton
    private lateinit var renderer: KeyViewerRenderer

    private lateinit var tvPosXLabel: TextView
    private lateinit var tvPosYLabel: TextView
    private lateinit var tvScaleLabel: TextView
    private lateinit var tvSpeedLabel: TextView
    private lateinit var tvLimitLabel: TextView
    private lateinit var tvKeySpacingLabel: TextView
    private lateinit var tvBorderWidthLabel: TextView
    private lateinit var tvCornerRadiusLabel: TextView
    private lateinit var tvThemeSummary: TextView
    private lateinit var tvBgOpacityLabel: TextView

    private lateinit var seekPosX: Slider
    private lateinit var seekPosY: Slider
    private lateinit var seekScale: Slider
    private lateinit var seekSpeed: Slider
    private lateinit var seekLimit: Slider
    private lateinit var seekKeySpacing: Slider
    private lateinit var seekBorderWidth: Slider
    private lateinit var seekCornerRadius: Slider
    private lateinit var swEnableKeyRain: SwitchMaterial

    private lateinit var toggleAspectRatio: MaterialButtonToggleGroup
    private lateinit var btnAspectDevice: MaterialButton
    private lateinit var btnAspect16_9: MaterialButton
    private lateinit var btnAspect4_3: MaterialButton
    private lateinit var btnClearBackground: View
    private lateinit var bgOpacityContainer: View
    private lateinit var seekBgOpacity: Slider

    private lateinit var workingSettings: KeyViewerSettings
    private var keyMode = KeyViewerPreferences.DEFAULT_KEY_MODE
    private var inputSource = KeyViewerPreferences.INPUT_TOUCH
    private var aspectPreset = AspectRatioPreset.DEVICE
    private var bgOpacityPercent = 75
    private var screenWidthPx = 1920f
    private var screenHeightPx = 1080f
    private var panelOnRight = true
    private var lastCutoutLeft = 0
    private var lastCutoutTop = 0
    private var lastCutoutRight = 0
    private var lastCutoutBottom = 0
    private var suppressSliderCallbacks = false
    private var suppressAspectCallback = false

    private val themeEditorLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                ThemeDraftBridge.draft?.let { draft ->
                    workingSettings = draft.toSettings(workingSettings)
                    ThemeDraftBridge.draft = null
                    applySettingsToPreview()
                }
            }
        }

    private val pickBackgroundLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) {
                importAndApplyBackground(uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        hideSystemUI()
        suppressCrossOrientationTransition(isClosing = true)
        setContentView(R.layout.activity_key_viewer_config)

        stopService(Intent(this, OverlayService::class.java))
        KeyViewerPreferences.ensureDefaultsInitialized(this)

        resolveInitialLandscapeSize()
        inputSource = KeyViewerPreferences.getInputSource(prefs)
        keyMode = KeyViewerPreferences.getKeyMode(prefs)
        aspectPreset = AspectRatioPreset.fromPref(
            prefs.getString(KeyViewerPreferences.KEY_CONFIG_ASPECT_RATIO, AspectRatioPreset.DEVICE.prefValue)
        )
        bgOpacityPercent = prefs.getInt(KeyViewerPreferences.KEY_CONFIG_BG_OPACITY, 75).coerceIn(15, 100)

        val loaded = KeyViewerPreferences.readSettings(prefs, keyMode)
        workingSettings = loaded.copy(
            viewerX = loaded.viewerX.coerceIn(0f, screenWidthPx),
            viewerY = loaded.viewerY.coerceIn(0f, screenHeightPx)
        )

        initViews()
        loadSavedBackgroundAsync()
        syncControlsFromSettings()
        setupListeners()

        viewerContainer.post {
            rebuildPreview()
        }
    }

    private fun resolveInitialLandscapeSize() {
        val rm = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(rm)
        screenWidthPx = maxOf(rm.widthPixels, rm.heightPixels).coerceAtLeast(1).toFloat()
        screenHeightPx = minOf(rm.widthPixels, rm.heightPixels).coerceAtLeast(1).toFloat()
    }

    private fun initViews() {
        configRoot = findViewById(R.id.config_root)
        alignmentCanvas = findViewById(R.id.alignmentCanvas)
        viewerContainer = findViewById(R.id.viewerContainer)
        viewerContainer.pivotX = 0f
        viewerContainer.pivotY = 0f
        panelContainer = findViewById(R.id.panelContainer)
        btnShowPanel = findViewById(R.id.btnShowPanel)

        val trailView = findViewById<KeyTrailView>(R.id.keyTrailView).apply {
            setBackgroundColor(Color.parseColor("#22FFFFFF"))
        }
        val workspace = findViewById<FrameLayout>(R.id.keysWorkspace)
        renderer = KeyViewerRenderer(this, findViewById(R.id.overlay_root), trailView, workspace)

        tvPosXLabel = findViewById(R.id.tvPosXLabel)
        tvPosYLabel = findViewById(R.id.tvPosYLabel)
        tvScaleLabel = findViewById(R.id.tvScaleLabel)
        tvSpeedLabel = findViewById(R.id.tvSpeedLabel)
        tvLimitLabel = findViewById(R.id.tvLimitLabel)
        tvKeySpacingLabel = findViewById(R.id.tvKeySpacingLabel)
        tvBorderWidthLabel = findViewById(R.id.tvBorderWidthLabel)
        tvCornerRadiusLabel = findViewById(R.id.tvCornerRadiusLabel)
        tvThemeSummary = findViewById(R.id.tvThemeSummary)
        tvBgOpacityLabel = findViewById(R.id.tvBgOpacityLabel)

        seekPosX = findViewById(R.id.seekPosX)
        seekPosY = findViewById(R.id.seekPosY)
        seekScale = findViewById(R.id.seekScale)
        seekSpeed = findViewById(R.id.seekSpeed)
        seekLimit = findViewById(R.id.seekLimit)
        seekKeySpacing = findViewById(R.id.seekKeySpacing)
        seekBorderWidth = findViewById(R.id.seekBorderWidth)
        seekCornerRadius = findViewById(R.id.seekCornerRadius)
        swEnableKeyRain = findViewById(R.id.swEnableKeyRain)

        toggleAspectRatio = findViewById(R.id.toggleAspectRatio)
        btnAspectDevice = findViewById(R.id.btnAspectDevice)
        btnAspect16_9 = findViewById(R.id.btnAspect16_9)
        btnAspect4_3 = findViewById(R.id.btnAspect4_3)
        btnClearBackground = findViewById(R.id.btnClearBackground)
        bgOpacityContainer = findViewById(R.id.bgOpacityContainer)
        seekBgOpacity = findViewById(R.id.seekBgOpacity)

        seekPosX.valueFrom = 0f
        seekPosX.valueTo = screenWidthPx
        seekPosY.valueFrom = 0f
        seekPosY.valueTo = screenHeightPx
        seekKeySpacing.valueTo = 20f

        alignmentCanvas.setBackgroundOpacity(bgOpacityPercent / 100f)
        alignmentCanvas.setAspectPreset(aspectPreset, aspectLabel(aspectPreset))
        alignmentCanvas.addOnLayoutChangeListener { _, left, top, right, bottom, _, _, _, _ ->
            val w = (right - left).toFloat()
            val h = (bottom - top).toFloat()
            if (w > 1f && h > 1f && (w != screenWidthPx || h != screenHeightPx)) {
                screenWidthPx = w
                screenHeightPx = h
                updatePositionSliderBounds()
            }
        }

        ViewCompat.setOnApplyWindowInsetsListener(configRoot) { _, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            lastCutoutLeft = safe.left
            lastCutoutTop = safe.top
            lastCutoutRight = safe.right
            lastCutoutBottom = safe.bottom
            applyPanelDocking()
            insets
        }
        ViewCompat.requestApplyInsets(configRoot)

        setupCollapsibleSection(
            findViewById(R.id.tvSectionAlignHeader),
            findViewById(R.id.sectionAlignContentLayout),
            defaultExpanded = true
        )
        setupCollapsibleSection(
            findViewById(R.id.tvSection1Header),
            findViewById(R.id.section1ContentLayout),
            defaultExpanded = false
        )
        setupCollapsibleSection(
            findViewById(R.id.tvSection2Header),
            findViewById(R.id.section2ContentLayout),
            defaultExpanded = false
        )
    }

    private fun updatePositionSliderBounds() {
        suppressSliderCallbacks = true
        seekPosX.valueTo = screenWidthPx.coerceAtLeast(1f)
        seekPosY.valueTo = screenHeightPx.coerceAtLeast(1f)
        val clampedX = workingSettings.viewerX.coerceIn(0f, seekPosX.valueTo)
        val clampedY = workingSettings.viewerY.coerceIn(0f, seekPosY.valueTo)
        workingSettings = workingSettings.copy(viewerX = clampedX, viewerY = clampedY)
        seekPosX.value = clampedX
        seekPosY.value = clampedY
        suppressSliderCallbacks = false
        applyPreviewTransform()
        updateLabels()
    }

    private fun applyPanelDocking() {
        val panelLp = panelContainer.layoutParams as FrameLayout.LayoutParams
        panelLp.gravity = if (panelOnRight) Gravity.END else Gravity.START
        panelContainer.layoutParams = panelLp
        if (panelOnRight) {
            panelContainer.setPadding(0, lastCutoutTop, lastCutoutRight, lastCutoutBottom)
        } else {
            panelContainer.setPadding(lastCutoutLeft, lastCutoutTop, 0, lastCutoutBottom)
        }

        val showLp = btnShowPanel.layoutParams as FrameLayout.LayoutParams
        showLp.gravity = Gravity.TOP or if (panelOnRight) Gravity.END else Gravity.START
        val margin = dp(14)
        showLp.setMargins(
            margin + if (!panelOnRight) lastCutoutLeft else 0,
            margin + lastCutoutTop,
            margin + if (panelOnRight) lastCutoutRight else 0,
            0
        )
        btnShowPanel.layoutParams = showLp
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun aspectLabel(preset: AspectRatioPreset): String = when (preset) {
        AspectRatioPreset.DEVICE -> getString(R.string.config_aspect_device)
        AspectRatioPreset.RATIO_16_9 -> getString(R.string.config_aspect_16_9)
        AspectRatioPreset.RATIO_4_3 -> getString(R.string.config_aspect_4_3)
    }

    private fun syncAspectToggleSelection() {
        suppressAspectCallback = true
        val targetId = when (aspectPreset) {
            AspectRatioPreset.DEVICE -> R.id.btnAspectDevice
            AspectRatioPreset.RATIO_16_9 -> R.id.btnAspect16_9
            AspectRatioPreset.RATIO_4_3 -> R.id.btnAspect4_3
        }
        toggleAspectRatio.check(targetId)
        suppressAspectCallback = false
        styleAspectButtons()
    }

    private fun styleAspectButtons() {
        val checkedId = toggleAspectRatio.checkedButtonId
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

    private fun setupCollapsibleSection(header: TextView, content: View, defaultExpanded: Boolean) {
        val baseTitle = header.text.toString().replace("▼ ", "").replace("▶ ", "").trim()
        var expanded = defaultExpanded
        fun renderHeader() {
            content.visibility = if (expanded) View.VISIBLE else View.GONE
            header.text = if (expanded) "▼ $baseTitle" else "▶ $baseTitle"
        }
        renderHeader()
        header.setOnClickListener {
            expanded = !expanded
            renderHeader()
        }
    }

    private fun syncControlsFromSettings() {
        suppressSliderCallbacks = true
        seekPosX.value = workingSettings.viewerX.coerceIn(seekPosX.valueFrom, seekPosX.valueTo)
        seekPosY.value = workingSettings.viewerY.coerceIn(seekPosY.valueFrom, seekPosY.valueTo)
        seekScale.value = (workingSettings.viewerScale * 100f).coerceIn(seekScale.valueFrom, seekScale.valueTo)
        seekSpeed.value = (workingSettings.trailSpeed * 100f).coerceIn(seekSpeed.valueFrom, seekSpeed.valueTo)
        seekLimit.value = (workingSettings.trailLimitDp - KeyViewerPreferences.MIN_TRAIL_LIMIT_DP).toFloat()
            .coerceIn(seekLimit.valueFrom, seekLimit.valueTo)
        seekKeySpacing.value = workingSettings.keySpacingDp.toFloat()
            .coerceIn(seekKeySpacing.valueFrom, seekKeySpacing.valueTo)
        seekBorderWidth.value = workingSettings.borderWidthDp.toFloat()
            .coerceIn(seekBorderWidth.valueFrom, seekBorderWidth.valueTo)
        seekCornerRadius.value = workingSettings.cornerRadiusDp.toFloat()
            .coerceIn(seekCornerRadius.valueFrom, seekCornerRadius.valueTo)
        swEnableKeyRain.isChecked = workingSettings.keyRainEnabled
        seekBgOpacity.value = bgOpacityPercent.toFloat().coerceIn(seekBgOpacity.valueFrom, seekBgOpacity.valueTo)
        suppressSliderCallbacks = false
        syncAspectToggleSelection()
        updateLabels()
    }

    private fun setupListeners() {
        seekPosX.setLabelFormatter { value -> value.toInt().toString() }
        seekPosY.setLabelFormatter { value -> value.toInt().toString() }
        seekScale.setLabelFormatter { value -> String.format(Locale.US, "%.2f", value / 100f) }
        seekSpeed.setLabelFormatter { value -> String.format(Locale.US, "%.2f", value / 100f) }
        seekLimit.setLabelFormatter { value -> (value.toInt() + KeyViewerPreferences.MIN_TRAIL_LIMIT_DP).toString() }
        seekKeySpacing.setLabelFormatter { value -> value.toInt().toString() }
        seekBorderWidth.setLabelFormatter { value -> value.toInt().toString() }
        seekCornerRadius.setLabelFormatter { value -> value.toInt().toString() }
        seekBgOpacity.setLabelFormatter { value -> "${value.toInt()}%" }

        findViewById<ImageButton>(R.id.btnSwapPanelSide).setOnClickListener {
            panelOnRight = !panelOnRight
            applyPanelDocking()
        }
        findViewById<ImageButton>(R.id.btnHidePanel).setOnClickListener {
            panelContainer.visibility = View.GONE
            btnShowPanel.visibility = View.VISIBLE
        }
        btnShowPanel.setOnClickListener {
            btnShowPanel.visibility = View.GONE
            panelContainer.visibility = View.VISIBLE
        }

        seekPosX.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(viewerX = value.coerceIn(0f, screenWidthPx))
            applyPreviewTransform()
            updateLabels()
        }

        seekPosY.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(viewerY = value.coerceIn(0f, screenHeightPx))
            applyPreviewTransform()
            updateLabels()
        }

        seekScale.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(viewerScale = (value / 100f).coerceAtLeast(0.1f))
            applyPreviewTransform()
            updateLabels()
        }

        toggleAspectRatio.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressAspectCallback) return@addOnButtonCheckedListener
            aspectPreset = when (checkedId) {
                R.id.btnAspect16_9 -> AspectRatioPreset.RATIO_16_9
                R.id.btnAspect4_3 -> AspectRatioPreset.RATIO_4_3
                else -> AspectRatioPreset.DEVICE
            }
            prefs.edit().putString(KeyViewerPreferences.KEY_CONFIG_ASPECT_RATIO, aspectPreset.prefValue).apply()
            alignmentCanvas.setAspectPreset(aspectPreset, aspectLabel(aspectPreset))
            styleAspectButtons()
        }

        findViewById<Button>(R.id.btnPickBackground).setOnClickListener {
            pickBackgroundLauncher.launch("image/*")
        }

        btnClearBackground.setOnClickListener {
            clearSavedBackground()
        }

        seekBgOpacity.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            bgOpacityPercent = value.toInt().coerceIn(15, 100)
            prefs.edit().putInt(KeyViewerPreferences.KEY_CONFIG_BG_OPACITY, bgOpacityPercent).apply()
            alignmentCanvas.setBackgroundOpacity(bgOpacityPercent / 100f)
            updateLabels()
        }

        seekKeySpacing.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(keySpacingDp = value.toInt())
            applySettingsToPreview()
        }

        seekBorderWidth.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(borderWidthDp = value.toInt())
            applySettingsToPreview()
        }

        seekCornerRadius.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(cornerRadiusDp = value.toInt())
            applySettingsToPreview()
        }

        swEnableKeyRain.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSliderCallbacks) return@setOnCheckedChangeListener
            workingSettings = workingSettings.copy(keyRainEnabled = isChecked)
            applySettingsToPreview()
        }

        seekSpeed.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(trailSpeed = (value / 100f).coerceAtLeast(0.1f))
            applySettingsToPreview()
        }

        seekLimit.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(
                trailLimitDp = value.toInt() + KeyViewerPreferences.MIN_TRAIL_LIMIT_DP
            )
            applySettingsToPreview()
        }

        findViewById<View>(R.id.cardThemeEntry).setOnClickListener {
            ThemeDraftBridge.draft = ThemeDraft.fromSettings(workingSettings)
            themeEditorLauncher.launch(Intent(this, ThemeEditorActivity::class.java))
        }

        setupPreviewDragAndTapTest()

        findViewById<Button>(R.id.btnSaveViewer).setOnClickListener { saveAndExit() }
        findViewById<Button>(R.id.btnResetViewer).setOnClickListener { resetToDefault() }
        findViewById<Button>(R.id.btnResetTotal).setOnClickListener {
            KeyViewerPreferences.resetAllCounters(prefs)
            renderer.updateAllKeyCounts(IntArray(keyMode))
            renderer.updateKpsAndTotal(0, 0)
            KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_RESET_TOTAL)
            Toast.makeText(this, getString(R.string.toast_total_reset), Toast.LENGTH_SHORT).show()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupPreviewDragAndTapTest() {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        val snapThresholdPx = 18f * resources.displayMetrics.density
        var downRawX = 0f
        var downRawY = 0f
        var dragStartX = 0f
        var dragStartY = 0f
        var dragging = false
        var testedLane = -1
        var lastGuideX: Float? = null
        var lastGuideY: Float? = null

        viewerContainer.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    dragStartX = workingSettings.viewerX
                    dragStartY = workingSettings.viewerY
                    dragging = false
                    lastGuideX = null
                    lastGuideY = null
                    testedLane = findKeyLaneAtRaw(event.rawX, event.rawY)
                    if (testedLane != -1) {
                        renderer.pressLane(testedLane, SystemClock.uptimeMillis())
                    }
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val totalDx = event.rawX - downRawX
                    val totalDy = event.rawY - downRawY
                    if (!dragging && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                        dragging = true
                        if (testedLane != -1) {
                            renderer.releaseLane(testedLane, SystemClock.uptimeMillis())
                            testedLane = -1
                        }
                    }
                    if (dragging) {
                        val naturalW = (view.width.takeIf { it > 0 } ?: renderer.naturalWidth).toFloat()
                        val naturalH = (view.height.takeIf { it > 0 } ?: renderer.naturalHeight).toFloat()
                        val snap = ViewerAlignmentMath.snapViewerPosition(
                            rawX = dragStartX + totalDx,
                            rawY = dragStartY + totalDy,
                            viewerScaledWidth = naturalW * workingSettings.viewerScale,
                            viewerScaledHeight = naturalH * workingSettings.viewerScale,
                            screenWidth = screenWidthPx,
                            screenHeight = screenHeightPx,
                            preset = aspectPreset,
                            snapThresholdPx = snapThresholdPx
                        )

                        val newlySnappedX = snap.guideVerticalX != null && snap.guideVerticalX != lastGuideX
                        val newlySnappedY = snap.guideHorizontalY != null && snap.guideHorizontalY != lastGuideY
                        if (newlySnappedX || newlySnappedY) {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        }
                        lastGuideX = snap.guideVerticalX
                        lastGuideY = snap.guideHorizontalY
                        alignmentCanvas.setActiveSnapGuides(snap.guideVerticalX, snap.guideHorizontalY)

                        workingSettings = workingSettings.copy(viewerX = snap.x, viewerY = snap.y)
                        applyPreviewTransform()

                        suppressSliderCallbacks = true
                        seekPosX.value = snap.x.coerceIn(seekPosX.valueFrom, seekPosX.valueTo)
                        seekPosY.value = snap.y.coerceIn(seekPosY.valueFrom, seekPosY.valueTo)
                        suppressSliderCallbacks = false
                        updateLabels()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (testedLane != -1) {
                        renderer.releaseLane(testedLane, SystemClock.uptimeMillis())
                        testedLane = -1
                    }
                    if (!dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        view.performClick()
                    }
                    dragging = false
                    lastGuideX = null
                    lastGuideY = null
                    alignmentCanvas.setActiveSnapGuides(null, null)
                    true
                }
                else -> false
            }
        }
    }

    private fun importAndApplyBackground(uri: Uri) {
        val targetFile = KeyViewerPreferences.configBackgroundFile(this)
        val maxEdge = screenWidthPx.toInt().coerceIn(1280, 2560)
        lifecycleScope.launch {
            val bitmap = try {
                withContext(Dispatchers.IO) {
                    val decoded = decodeSampledBitmapFromUri(uri, maxEdge) ?: return@withContext null
                    saveCompressedPreview(decoded, targetFile)
                    decoded
                }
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
                Toast.makeText(this@KeyViewerConfigActivity, R.string.config_bg_error, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun loadSavedBackgroundAsync() {
        val file = KeyViewerPreferences.configBackgroundFile(this)
        if (!file.exists()) {
            setBackgroundControlsVisible(false)
            return
        }
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                try {
                    BitmapFactory.decodeFile(file.absolutePath)
                } catch (_: Exception) {
                    null
                }
            }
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
        val file = KeyViewerPreferences.configBackgroundFile(this)
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                if (file.exists()) file.delete()
            } catch (_: Exception) {
            }
        }
        alignmentCanvas.setBackgroundImage(null)
        setBackgroundControlsVisible(false)
    }

    private fun setBackgroundControlsVisible(hasBackground: Boolean) {
        val vis = if (hasBackground) View.VISIBLE else View.GONE
        btnClearBackground.visibility = vis
        bgOpacityContainer.visibility = vis
    }

    private fun decodeSampledBitmapFromUri(uri: Uri, maxEdgePx: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val largest = maxOf(info.size.width, info.size.height)
                if (largest > maxEdgePx && largest > 0) {
                    val scale = maxEdgePx.toFloat() / largest.toFloat()
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1)
                    )
                }
            }
        }
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
        val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        var sample = 1
        while (maxDim / sample > maxEdgePx) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    }

    private fun saveCompressedPreview(bitmap: Bitmap, dest: File) {
        val temp = File(dest.parentFile, "${dest.name}.tmp")
        FileOutputStream(temp).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
        }
        if (!temp.renameTo(dest)) {
            temp.copyTo(dest, overwrite = true)
            temp.delete()
        }
    }

    private fun findKeyLaneAtRaw(rawX: Float, rawY: Float): Int {
        val loc = IntArray(2)
        for (i in 0 until keyMode) {
            val container = renderer.keyContainers.getOrNull(i) ?: continue
            container.getLocationOnScreen(loc)
            val w = container.width * workingSettings.viewerScale
            val h = container.height * workingSettings.viewerScale
            if (rawX >= loc[0] && rawX <= loc[0] + w && rawY >= loc[1] && rawY <= loc[1] + h) {
                return i
            }
        }
        return -1
    }

    private fun rebuildPreview() {
        val counts = KeyViewerPreferences.loadKeyCounters(prefs, keyMode)
        val total = prefs.getInt(KeyViewerPreferences.KEY_TOTAL_CLICKS, 0)
        renderer.rebuild(
            mode = keyMode,
            settings = workingSettings,
            inputSource = inputSource,
            pref = prefs,
            initialKeyCounts = counts,
            initialKps = 0,
            initialTotal = total
        )
        applyPreviewTransform()
        updateLabels()
    }

    private fun applySettingsToPreview() {
        renderer.applySettings(workingSettings, inputSource, prefs)
        applyPreviewTransform()
        updateLabels()
    }

    private fun applyPreviewTransform() {
        viewerContainer.apply {
            pivotX = 0f
            pivotY = 0f
            x = workingSettings.viewerX
            y = workingSettings.viewerY
            scaleX = workingSettings.viewerScale
            scaleY = workingSettings.viewerScale
        }
    }

    private fun updateLabels() {
        tvPosXLabel.text = getString(R.string.pos_x_label, workingSettings.viewerX.toInt())
        tvPosYLabel.text = getString(R.string.pos_y_label, workingSettings.viewerY.toInt())
        tvScaleLabel.text = getString(R.string.scale_label, workingSettings.viewerScale)
        tvSpeedLabel.text = getString(R.string.speed_label, workingSettings.trailSpeed)
        tvLimitLabel.text = getString(R.string.limit_label, workingSettings.trailLimitDp)
        tvKeySpacingLabel.text = getString(R.string.spacing_label, workingSettings.keySpacingDp)
        tvBorderWidthLabel.text = getString(R.string.border_width_label, workingSettings.borderWidthDp)
        tvCornerRadiusLabel.text = getString(R.string.corner_radius_label, workingSettings.cornerRadiusDp)
        tvBgOpacityLabel.text = getString(R.string.config_bg_opacity, bgOpacityPercent)
        tvThemeSummary.text = if (workingSettings.colorMode == ThemeColorStore.ADVANCED) {
            getString(R.string.theme_summary_advanced, keyMode)
        } else {
            getString(R.string.theme_summary_basic)
        }
    }

    private fun saveAndExit() {
        prefs.edit().apply {
            KeyViewerPreferences.writeSettings(this, workingSettings)
        }.apply()
        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_UPDATE_CONFIG)
        ThemeDraftBridge.draft = null
        Toast.makeText(this, getString(R.string.toast_config_saved), Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun resetToDefault() {
        workingSettings = KeyViewerPreferences.defaultSettings(keyMode)
        prefs.edit().apply {
            KeyViewerPreferences.writeSettings(this, workingSettings)
        }.apply()
        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_UPDATE_CONFIG)
        syncControlsFromSettings()
        rebuildPreview()
        Toast.makeText(this, getString(R.string.toast_reset_default), Toast.LENGTH_SHORT).show()
    }

    private fun hideSystemUI() {
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun finish() {
        super.finish()
        suppressCrossOrientationTransition(isClosing = true)
    }

    override fun onDestroy() {
        alignmentCanvas.releaseBitmap()
        if (isFinishing) {
            ThemeDraftBridge.draft = null
        }
        if (::renderer.isInitialized) {
            renderer.release()
        }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        AppState.isAppVisible = true
        hideSystemUI()
        stopService(Intent(this, OverlayService::class.java))
    }

    override fun onPause() {
        super.onPause()
        AppState.isAppVisible = false
    }
}
