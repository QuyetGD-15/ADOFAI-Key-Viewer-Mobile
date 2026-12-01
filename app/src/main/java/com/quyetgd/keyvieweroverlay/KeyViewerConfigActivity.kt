package com.quyetgd.keyvieweroverlay

import android.annotation.SuppressLint
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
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
import com.google.android.material.card.MaterialCardView
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.KeyViewerSettings
import com.quyetgd.keyvieweroverlay.data.UwuCharacter
import com.quyetgd.keyvieweroverlay.data.UwuViewerSettings
import com.quyetgd.keyvieweroverlay.overlay.KeyViewerRenderer
import com.quyetgd.keyvieweroverlay.ui.AlignmentCanvasView
import com.quyetgd.keyvieweroverlay.ui.AspectRatioPreset
import com.quyetgd.keyvieweroverlay.ui.ColorPickerDialog
import com.quyetgd.keyvieweroverlay.ui.ConfigBackgroundLoader
import com.quyetgd.keyvieweroverlay.ui.ViewerAlignmentMath
import com.quyetgd.keyvieweroverlay.ui.suppressCrossOrientationTransition
import com.quyetgd.keyvieweroverlay.uwu.UwUKeyViewerView
import com.quyetgd.keyvieweroverlay.uwu.UwuKeyMapper
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.abs

class KeyViewerConfigActivity : AppCompatActivity() {

    private val prefs by lazy { KeyViewerPreferences.prefs(this) }

    private lateinit var configRoot: FrameLayout
    private lateinit var alignmentCanvas: AlignmentCanvasView
    private lateinit var uwuPreview: UwUKeyViewerView
    private lateinit var viewerContainer: FrameLayout
    private lateinit var panelContainer: FrameLayout
    private lateinit var btnShowPanel: MaterialButton
    private lateinit var renderer: KeyViewerRenderer

    private lateinit var swEnableOriginal: SwitchMaterial
    private lateinit var swEnableUwu: SwitchMaterial
    private lateinit var cardUwuSection: View
    private lateinit var groupOriginalSettings: View
    private lateinit var cardCharLine: MaterialCardView
    private lateinit var cardCharCat: MaterialCardView
    private lateinit var cardCharYoon: MaterialCardView
    private lateinit var cardCharDelebi: MaterialCardView
    private lateinit var tvCharLine: TextView
    private lateinit var tvCharCat: TextView
    private lateinit var tvCharYoon: TextView
    private lateinit var tvCharDelebi: TextView
    private lateinit var tvUwuPosXLabel: TextView
    private lateinit var tvUwuPosYLabel: TextView
    private lateinit var tvUwuScaleLabel: TextView
    private lateinit var nervousBpmContainer: View
    private lateinit var tvUwuNervousBpmLabel: TextView
    private lateinit var seekUwuNervousBpm: Slider
    private lateinit var seekUwuPosX: Slider
    private lateinit var seekUwuPosY: Slider
    private lateinit var seekUwuScale: Slider
    private lateinit var swUwuFlipHorizontal: SwitchMaterial
    private lateinit var swUwuHideTable: SwitchMaterial
    private lateinit var btnUwuBgColor: View
    private lateinit var viewUwuBgColorSwatch: MaterialCardView
    private lateinit var tvUwuBgColorHex: TextView
    private lateinit var btnClearUwuBgColor: View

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
    private lateinit var workingUwuSettings: UwuViewerSettings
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
    private var suppressViewerToggleCallbacks = false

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

        val loadedUwu = KeyViewerPreferences.readUwuSettings(prefs)
        workingUwuSettings = loadedUwu.withUpdatedActiveConfig {
            it.copy(
                x = it.x.coerceIn(0f, screenWidthPx),
                y = it.y.coerceIn(0f, screenHeightPx)
            )
        }

        initViews()
        loadSavedBackgroundAsync()
        syncControlsFromSettings()
        setupListeners()

        viewerContainer.post {
            rebuildPreview()
            applyUwuPreviewTransform()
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
        uwuPreview = findViewById(R.id.uwuPreview)
        uwuPreview.pivotX = 0f
        uwuPreview.pivotY = 0f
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

        swEnableOriginal = findViewById(R.id.swEnableOriginal)
        swEnableUwu = findViewById(R.id.swEnableUwu)
        cardUwuSection = findViewById(R.id.cardUwuSection)
        groupOriginalSettings = findViewById(R.id.groupOriginalSettings)
        cardCharLine = findViewById(R.id.cardCharLine)
        cardCharCat = findViewById(R.id.cardCharCat)
        cardCharYoon = findViewById(R.id.cardCharYoon)
        cardCharDelebi = findViewById(R.id.cardCharDelebi)
        tvCharLine = findViewById(R.id.tvCharLine)
        tvCharCat = findViewById(R.id.tvCharCat)
        tvCharYoon = findViewById(R.id.tvCharYoon)
        tvCharDelebi = findViewById(R.id.tvCharDelebi)
        tvUwuPosXLabel = findViewById(R.id.tvUwuPosXLabel)
        tvUwuPosYLabel = findViewById(R.id.tvUwuPosYLabel)
        tvUwuScaleLabel = findViewById(R.id.tvUwuScaleLabel)
        nervousBpmContainer = findViewById(R.id.nervousBpmContainer)
        tvUwuNervousBpmLabel = findViewById(R.id.tvUwuNervousBpmLabel)
        seekUwuNervousBpm = findViewById(R.id.seekUwuNervousBpm)
        seekUwuPosX = findViewById(R.id.seekUwuPosX)
        seekUwuPosY = findViewById(R.id.seekUwuPosY)
        seekUwuScale = findViewById(R.id.seekUwuScale)
        swUwuFlipHorizontal = findViewById(R.id.swUwuFlipHorizontal)
        swUwuHideTable = findViewById(R.id.swUwuHideTable)
        btnUwuBgColor = findViewById(R.id.btnUwuBgColor)
        viewUwuBgColorSwatch = findViewById(R.id.viewUwuBgColorSwatch)
        tvUwuBgColorHex = findViewById(R.id.tvUwuBgColorHex)
        btnClearUwuBgColor = findViewById(R.id.btnClearUwuBgColor)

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
        seekUwuPosX.valueFrom = 0f
        seekUwuPosX.valueTo = screenWidthPx
        seekUwuPosY.valueFrom = 0f
        seekUwuPosY.valueTo = screenHeightPx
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
            findViewById(R.id.tvSectionUwuHeader),
            findViewById(R.id.sectionUwuContentLayout),
            defaultExpanded = true
        )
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
        setupCollapsibleSection(
            findViewById(R.id.tvSectionBackdropHeader),
            findViewById(R.id.sectionBackdropContentLayout),
            defaultExpanded = false
        )
    }

    private fun updatePositionSliderBounds() {
        suppressSliderCallbacks = true
        val maxW = screenWidthPx.coerceAtLeast(1f)
        val maxH = screenHeightPx.coerceAtLeast(1f)
        seekPosX.valueTo = maxW
        seekPosY.valueTo = maxH
        seekUwuPosX.valueTo = maxW
        seekUwuPosY.valueTo = maxH

        val clampedX = workingSettings.viewerX.coerceIn(0f, maxW)
        val clampedY = workingSettings.viewerY.coerceIn(0f, maxH)
        workingSettings = workingSettings.copy(viewerX = clampedX, viewerY = clampedY)
        seekPosX.value = clampedX
        seekPosY.value = clampedY

        val clampedUwuX = workingUwuSettings.x.coerceIn(0f, maxW)
        val clampedUwuY = workingUwuSettings.y.coerceIn(0f, maxH)
        workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig {
            it.copy(x = clampedUwuX, y = clampedUwuY)
        }
        seekUwuPosX.value = clampedUwuX
        seekUwuPosY.value = clampedUwuY

        suppressSliderCallbacks = false
        applyPreviewTransform()
        applyUwuPreviewTransform()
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

    private fun styleCharacterCards() {
        val active = workingUwuSettings.character
        listOf(
            Triple(UwuCharacter.LINE, cardCharLine, tvCharLine),
            Triple(UwuCharacter.CAT, cardCharCat, tvCharCat),
            Triple(UwuCharacter.YOON, cardCharYoon, tvCharYoon),
            Triple(UwuCharacter.DELEBI, cardCharDelebi, tvCharDelebi)
        ).forEach { (char, card, label) ->
            applyCharacterCardStyle(card, label, selected = active == char)
        }
    }

    private fun applyCharacterCardStyle(card: MaterialCardView, label: TextView, selected: Boolean) {
        card.setCardBackgroundColor(if (selected) 0xFF35285A.toInt() else 0xFF1A1A23.toInt())
        card.strokeColor = if (selected) 0xFFA78BFA.toInt() else 0xFF3E3E50.toInt()
        card.strokeWidth = dp(if (selected) 2 else 1)
        label.setTextColor(if (selected) Color.WHITE else 0xFFD1D5DB.toInt())
    }

    private fun syncViewerModeVisibility() {
        val origOn = workingUwuSettings.originalEnabled
        val uwuOn = workingUwuSettings.uwuEnabled
        val activeChar = workingUwuSettings.character
        viewerContainer.visibility = if (origOn) View.VISIBLE else View.GONE
        groupOriginalSettings.visibility = if (origOn) View.VISIBLE else View.GONE
        uwuPreview.visibility = if (uwuOn) View.VISIBLE else View.GONE
        cardUwuSection.visibility = if (uwuOn) View.VISIBLE else View.GONE
        swUwuHideTable.visibility = if (activeChar.hasDesk) View.VISIBLE else View.GONE
        nervousBpmContainer.visibility = if (activeChar == UwuCharacter.YOON) View.VISIBLE else View.GONE
        if (!uwuOn) {
            uwuPreview.releaseAll()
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
        suppressViewerToggleCallbacks = true

        swEnableOriginal.isChecked = workingUwuSettings.originalEnabled
        swEnableUwu.isChecked = workingUwuSettings.uwuEnabled
        seekUwuPosX.value = workingUwuSettings.x.coerceIn(seekUwuPosX.valueFrom, seekUwuPosX.valueTo)
        seekUwuPosY.value = workingUwuSettings.y.coerceIn(seekUwuPosY.valueFrom, seekUwuPosY.valueTo)
        seekUwuScale.value = (workingUwuSettings.scale * 100f).coerceIn(seekUwuScale.valueFrom, seekUwuScale.valueTo)
        seekUwuNervousBpm.value = workingUwuSettings.nervousBpm
            .coerceIn(seekUwuNervousBpm.valueFrom, seekUwuNervousBpm.valueTo)
        swUwuFlipHorizontal.isChecked = workingUwuSettings.flipHorizontal
        swUwuHideTable.isChecked = workingUwuSettings.hideTable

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

        suppressViewerToggleCallbacks = false
        suppressSliderCallbacks = false

        styleCharacterCards()
        updateUwuBgColorUi()
        syncViewerModeVisibility()
        syncAspectToggleSelection()
        updateLabels()
    }

    private fun updateUwuBgColorUi() {
        val color = workingUwuSettings.backgroundColor
        val alpha = Color.alpha(color)
        viewUwuBgColorSwatch.setCardBackgroundColor(color)
        tvUwuBgColorHex.text = if (alpha == 0) {
            getString(R.string.uwu_bg_transparent)
        } else {
            String.format(Locale.US, "#%08X", color)
        }
        btnClearUwuBgColor.visibility = if (alpha == 0) View.GONE else View.VISIBLE
    }

    private fun setupListeners() {
        seekPosX.setLabelFormatter { value -> value.toInt().toString() }
        seekPosY.setLabelFormatter { value -> value.toInt().toString() }
        seekScale.setLabelFormatter { value -> String.format(Locale.US, "%.2f", value / 100f) }
        seekUwuPosX.setLabelFormatter { value -> value.toInt().toString() }
        seekUwuPosY.setLabelFormatter { value -> value.toInt().toString() }
        seekUwuScale.setLabelFormatter { value -> String.format(Locale.US, "%.2f", value / 100f) }
        seekUwuNervousBpm.setLabelFormatter { value -> value.roundToInt().toString() }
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

        swEnableOriginal.setOnCheckedChangeListener { _, isChecked ->
            if (suppressViewerToggleCallbacks) return@setOnCheckedChangeListener
            if (!isChecked && !workingUwuSettings.uwuEnabled) {
                suppressViewerToggleCallbacks = true
                swEnableOriginal.isChecked = true
                suppressViewerToggleCallbacks = false
                Toast.makeText(this, R.string.kv_require_one_enabled, Toast.LENGTH_SHORT).show()
                return@setOnCheckedChangeListener
            }
            workingUwuSettings = workingUwuSettings.copy(originalEnabled = isChecked)
            syncViewerModeVisibility()
            applyPreviewTransform()
        }

        swEnableUwu.setOnCheckedChangeListener { _, isChecked ->
            if (suppressViewerToggleCallbacks) return@setOnCheckedChangeListener
            if (!isChecked && !workingUwuSettings.originalEnabled) {
                suppressViewerToggleCallbacks = true
                swEnableUwu.isChecked = true
                suppressViewerToggleCallbacks = false
                Toast.makeText(this, R.string.kv_require_one_enabled, Toast.LENGTH_SHORT).show()
                return@setOnCheckedChangeListener
            }
            workingUwuSettings = workingUwuSettings.copy(uwuEnabled = isChecked)
            syncViewerModeVisibility()
            applyUwuPreviewTransform()
        }

        cardCharLine.setOnClickListener { selectUwuCharacter(UwuCharacter.LINE) }
        cardCharCat.setOnClickListener { selectUwuCharacter(UwuCharacter.CAT) }
        cardCharYoon.setOnClickListener { selectUwuCharacter(UwuCharacter.YOON) }
        cardCharDelebi.setOnClickListener { selectUwuCharacter(UwuCharacter.DELEBI) }

        seekUwuPosX.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            val clamped = value.coerceIn(0f, screenWidthPx)
            workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig { it.copy(x = clamped) }
            applyUwuPreviewTransform()
            updateLabels()
        }

        seekUwuPosY.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            val clamped = value.coerceIn(0f, screenHeightPx)
            workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig { it.copy(y = clamped) }
            applyUwuPreviewTransform()
            updateLabels()
        }

        seekUwuScale.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            val scale = (value / 100f).coerceIn(KeyViewerPreferences.MIN_UWU_SCALE, KeyViewerPreferences.MAX_UWU_SCALE)
            workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig { it.copy(scale = scale) }
            applyUwuPreviewTransform()
            updateLabels()
        }

        seekUwuNervousBpm.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            val bpm = value.roundToInt().toFloat().coerceIn(
                KeyViewerPreferences.MIN_UWU_NERVOUS_BPM,
                KeyViewerPreferences.MAX_UWU_NERVOUS_BPM
            )
            workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig { it.copy(nervousBpm = bpm) }
            applyUwuPreviewTransform()
            updateLabels()
        }

        swUwuFlipHorizontal.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSliderCallbacks) return@setOnCheckedChangeListener
            workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig { it.copy(flipHorizontal = isChecked) }
            applyUwuPreviewTransform()
        }

        swUwuHideTable.setOnCheckedChangeListener { _, isChecked ->
            if (suppressSliderCallbacks) return@setOnCheckedChangeListener
            workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig { it.copy(hideTable = isChecked) }
            applyUwuPreviewTransform()
        }

        btnUwuBgColor.setOnClickListener {
            val currentColor = workingUwuSettings.backgroundColor
            val pickerInitial = if (Color.alpha(currentColor) == 0) Color.BLACK else currentColor
            ColorPickerDialog.show(
                context = this,
                title = getString(R.string.uwu_bg_picker_title),
                initialColor = pickerInitial
            ) { selectedColor ->
                workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig {
                    it.copy(backgroundColor = selectedColor)
                }
                updateUwuBgColorUi()
                applyUwuPreviewTransform()
            }
        }

        btnClearUwuBgColor.setOnClickListener {
            workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig {
                it.copy(backgroundColor = KeyViewerPreferences.DEFAULT_UWU_BACKGROUND_COLOR)
            }
            updateUwuBgColorUi()
            applyUwuPreviewTransform()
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
        setupUwuDragAndTapTest()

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

    private fun selectUwuCharacter(character: UwuCharacter) {
        if (workingUwuSettings.character == character) return
        workingUwuSettings = workingUwuSettings.copy(character = character)
        syncControlsFromSettings()
        applyUwuPreviewTransform()
    }

    private fun setupPreviewDragAndTapTest() {
        attachDraggableAlignmentPreview(
            targetView = viewerContainer,
            getPosition = { workingSettings.viewerX to workingSettings.viewerY },
            getScaledSize = {
                val naturalW = (viewerContainer.width.takeIf { it > 0 } ?: renderer.naturalWidth).toFloat()
                val naturalH = (viewerContainer.height.takeIf { it > 0 } ?: renderer.naturalHeight).toFloat()
                (naturalW * workingSettings.viewerScale) to (naturalH * workingSettings.viewerScale)
            },
            onPositionChanged = { newX, newY ->
                workingSettings = workingSettings.copy(viewerX = newX, viewerY = newY)
                applyPreviewTransform()
                suppressSliderCallbacks = true
                seekPosX.value = newX.coerceIn(seekPosX.valueFrom, seekPosX.valueTo)
                seekPosY.value = newY.coerceIn(seekPosY.valueFrom, seekPosY.valueTo)
                suppressSliderCallbacks = false
                updateLabels()
            },
            onTapDown = { event ->
                val lane = findKeyLaneAtRaw(event.rawX, event.rawY)
                if (lane != -1) {
                    renderer.pressLane(lane, SystemClock.uptimeMillis())
                    if (workingUwuSettings.uwuEnabled) {
                        uwuPreview.pressLane(keyMode, lane, workingUwuSettings.flipHorizontal)
                    }
                }
                lane
            },
            onTapRelease = { lane ->
                if (lane != -1) {
                    renderer.releaseLane(lane, SystemClock.uptimeMillis())
                    if (workingUwuSettings.uwuEnabled) {
                        uwuPreview.releaseLane(lane)
                    }
                }
            }
        )
    }

    private fun setupUwuDragAndTapTest() {
        attachDraggableAlignmentPreview(
            targetView = uwuPreview,
            getPosition = { workingUwuSettings.x to workingUwuSettings.y },
            getScaledSize = {
                val naturalW = uwuPreview.naturalWidth.toFloat()
                val naturalH = uwuPreview.naturalHeight.toFloat()
                (naturalW * workingUwuSettings.scale) to (naturalH * workingUwuSettings.scale)
            },
            onPositionChanged = { newX, newY ->
                workingUwuSettings = workingUwuSettings.withUpdatedActiveConfig {
                    it.copy(x = newX, y = newY)
                }
                applyUwuPreviewTransform()
                suppressSliderCallbacks = true
                seekUwuPosX.value = newX.coerceIn(seekUwuPosX.valueFrom, seekUwuPosX.valueTo)
                seekUwuPosY.value = newY.coerceIn(seekUwuPosY.valueFrom, seekUwuPosY.valueTo)
                suppressSliderCallbacks = false
                updateLabels()
            },
            onTapDown = { event ->
                val key = UwuKeyMapper.hitTestKeyInView(
                    localX = event.x,
                    localY = event.y,
                    viewWidth = uwuPreview.naturalWidth.toFloat(),
                    viewHeight = uwuPreview.naturalHeight.toFloat(),
                    flipHorizontal = workingUwuSettings.flipHorizontal,
                    viewport = uwuPreview.currentViewport(),
                    character = workingUwuSettings.character
                )
                if (key != -1) {
                    uwuPreview.pressRawKey(key)
                }
                key
            },
            onTapRelease = { key ->
                if (key != -1) {
                    uwuPreview.releaseRawKey(key)
                }
            }
        )
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDraggableAlignmentPreview(
        targetView: View,
        getPosition: () -> Pair<Float, Float>,
        getScaledSize: () -> Pair<Float, Float>,
        onPositionChanged: (Float, Float) -> Unit,
        onTapDown: (MotionEvent) -> Int,
        onTapRelease: (Int) -> Unit
    ) {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        val snapThresholdPx = 18f * resources.displayMetrics.density
        var downRawX = 0f
        var downRawY = 0f
        var dragStartX = 0f
        var dragStartY = 0f
        var dragging = false
        var activeTapToken = -1
        var lastGuideX: Float? = null
        var lastGuideY: Float? = null

        targetView.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    val (startX, startY) = getPosition()
                    dragStartX = startX
                    dragStartY = startY
                    dragging = false
                    lastGuideX = null
                    lastGuideY = null
                    activeTapToken = onTapDown(event)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val totalDx = event.rawX - downRawX
                    val totalDy = event.rawY - downRawY
                    if (!dragging && (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop)) {
                        dragging = true
                        if (activeTapToken != -1) {
                            onTapRelease(activeTapToken)
                            activeTapToken = -1
                        }
                    }
                    if (dragging) {
                        val (scaledW, scaledH) = getScaledSize()
                        val snap = ViewerAlignmentMath.snapViewerPosition(
                            rawX = dragStartX + totalDx,
                            rawY = dragStartY + totalDy,
                            viewerScaledWidth = scaledW,
                            viewerScaledHeight = scaledH,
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
                        onPositionChanged(snap.x, snap.y)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (activeTapToken != -1) {
                        onTapRelease(activeTapToken)
                        activeTapToken = -1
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
        val maxEdge = screenWidthPx.toInt().coerceIn(1280, 2560)
        lifecycleScope.launch {
            val bitmap = try {
                ConfigBackgroundLoader.importFromUri(this@KeyViewerConfigActivity, uri, maxEdge)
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
        lifecycleScope.launch {
            val bitmap = ConfigBackgroundLoader.loadSaved(this@KeyViewerConfigActivity)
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
            ConfigBackgroundLoader.deleteSaved(this@KeyViewerConfigActivity)
        }
        alignmentCanvas.setBackgroundImage(null)
        setBackgroundControlsVisible(false)
    }

    private fun setBackgroundControlsVisible(hasBackground: Boolean) {
        val vis = if (hasBackground) View.VISIBLE else View.GONE
        btnClearBackground.visibility = vis
        bgOpacityContainer.visibility = vis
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

    private fun applyUwuPreviewTransform() {
        uwuPreview.applySettings(workingUwuSettings)
        uwuPreview.apply {
            pivotX = 0f
            pivotY = 0f
            x = workingUwuSettings.x
            y = workingUwuSettings.y
            scaleX = workingUwuSettings.scale
            scaleY = workingUwuSettings.scale
        }
    }

    private fun updateLabels() {
        tvUwuPosXLabel.text = getString(R.string.pos_x_label, workingUwuSettings.x.toInt())
        tvUwuPosYLabel.text = getString(R.string.pos_y_label, workingUwuSettings.y.toInt())
        tvUwuScaleLabel.text = getString(R.string.scale_label, workingUwuSettings.scale)
        tvUwuNervousBpmLabel.text = getString(
            R.string.uwu_nervous_bpm_label,
            workingUwuSettings.nervousBpm.roundToInt()
        )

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
            KeyViewerPreferences.writeUwuSettings(this, workingUwuSettings)
        }.apply()
        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_UPDATE_CONFIG)
        ThemeDraftBridge.draft = null
        Toast.makeText(this, getString(R.string.toast_config_saved), Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun resetToDefault() {
        workingSettings = KeyViewerPreferences.defaultSettings(keyMode)
        workingUwuSettings = UwuViewerSettings(
            originalEnabled = workingUwuSettings.originalEnabled,
            uwuEnabled = workingUwuSettings.uwuEnabled
        )
        prefs.edit().apply {
            KeyViewerPreferences.writeSettings(this, workingSettings)
            KeyViewerPreferences.writeUwuSettings(this, workingUwuSettings)
        }.apply()
        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_UPDATE_CONFIG)
        syncControlsFromSettings()
        rebuildPreview()
        applyUwuPreviewTransform()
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
        if (::uwuPreview.isInitialized) {
            uwuPreview.release()
        }
        if (::renderer.isInitialized) {
            renderer.release()
        }
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        AppState.isAppVisible = true
        OverlayService.instance?.onAppVisibilityChanged()
        hideSystemUI()
        stopService(Intent(this, OverlayService::class.java))
    }

    override fun onPause() {
        super.onPause()
        AppState.isAppVisible = false
        OverlayService.instance?.onAppVisibilityChanged()
    }
}
