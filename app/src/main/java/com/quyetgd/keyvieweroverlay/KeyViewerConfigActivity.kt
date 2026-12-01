package com.quyetgd.keyvieweroverlay

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.KeyViewerSettings
import com.quyetgd.keyvieweroverlay.overlay.KeyViewerRenderer
import java.util.Locale
import kotlin.math.abs

class KeyViewerConfigActivity : AppCompatActivity() {

    private val prefs by lazy { KeyViewerPreferences.prefs(this) }

    private lateinit var viewerContainer: FrameLayout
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

    private lateinit var seekPosX: Slider
    private lateinit var seekPosY: Slider
    private lateinit var seekScale: Slider
    private lateinit var seekSpeed: Slider
    private lateinit var seekLimit: Slider
    private lateinit var seekKeySpacing: Slider
    private lateinit var seekBorderWidth: Slider
    private lateinit var seekCornerRadius: Slider
    private lateinit var swEnableKeyRain: SwitchMaterial

    private lateinit var workingSettings: KeyViewerSettings
    private var keyMode = KeyViewerPreferences.DEFAULT_KEY_MODE
    private var inputSource = KeyViewerPreferences.INPUT_TOUCH
    private var suppressSliderCallbacks = false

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        supportActionBar?.hide()

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setFlags(
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        hideSystemUI()
        setContentView(R.layout.activity_key_viewer_config)

        stopService(Intent(this, OverlayService::class.java))
        KeyViewerPreferences.ensureDefaultsInitialized(this)

        inputSource = KeyViewerPreferences.getInputSource(prefs)
        keyMode = KeyViewerPreferences.getKeyMode(prefs)
        workingSettings = KeyViewerPreferences.readSettings(prefs, keyMode)

        initViews()
        syncControlsFromSettings()
        setupListeners()

        viewerContainer.post {
            rebuildPreview()
        }
    }

    private fun initViews() {
        viewerContainer = findViewById(R.id.viewerContainer)
        viewerContainer.pivotX = 0f
        viewerContainer.pivotY = 0f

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

        seekPosX = findViewById(R.id.seekPosX)
        seekPosY = findViewById(R.id.seekPosY)
        seekScale = findViewById(R.id.seekScale)
        seekSpeed = findViewById(R.id.seekSpeed)
        seekLimit = findViewById(R.id.seekLimit)
        seekKeySpacing = findViewById(R.id.seekKeySpacing)
        seekBorderWidth = findViewById(R.id.seekBorderWidth)
        seekCornerRadius = findViewById(R.id.seekCornerRadius)
        swEnableKeyRain = findViewById(R.id.swEnableKeyRain)

        val dm = resources.displayMetrics
        seekPosX.valueTo = (dm.widthPixels * 2).toFloat()
        seekPosY.valueTo = (dm.heightPixels * 2).toFloat()
        seekKeySpacing.valueTo = 20f

        val menuScroll = findViewById<View>(R.id.menuScroll)
        ViewCompat.setOnApplyWindowInsetsListener(menuScroll) { view, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            view.setPadding(view.paddingLeft, safe.top, safe.right, safe.bottom)
            insets
        }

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
        val dm = resources.displayMetrics
        seekPosX.value = (workingSettings.viewerX + dm.widthPixels).coerceIn(seekPosX.valueFrom, seekPosX.valueTo)
        seekPosY.value = (workingSettings.viewerY + dm.heightPixels).coerceIn(seekPosY.valueFrom, seekPosY.valueTo)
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
        suppressSliderCallbacks = false
        updateLabels()
    }

    private fun setupListeners() {
        val dm = resources.displayMetrics
        val centerX = dm.widthPixels
        val centerY = dm.heightPixels

        seekPosX.setLabelFormatter { value -> (value - centerX).toInt().toString() }
        seekPosY.setLabelFormatter { value -> (value - centerY).toInt().toString() }
        seekScale.setLabelFormatter { value -> String.format(Locale.US, "%.2f", value / 100f) }
        seekSpeed.setLabelFormatter { value -> String.format(Locale.US, "%.2f", value / 100f) }
        seekLimit.setLabelFormatter { value -> (value.toInt() + KeyViewerPreferences.MIN_TRAIL_LIMIT_DP).toString() }
        seekKeySpacing.setLabelFormatter { value -> value.toInt().toString() }
        seekBorderWidth.setLabelFormatter { value -> value.toInt().toString() }
        seekCornerRadius.setLabelFormatter { value -> value.toInt().toString() }

        seekPosX.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(viewerX = value - centerX)
            applyPreviewTransform()
            updateLabels()
        }

        seekPosY.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(viewerY = value - centerY)
            applyPreviewTransform()
            updateLabels()
        }

        seekScale.addOnChangeListener { _, value, fromUser ->
            if (!fromUser || suppressSliderCallbacks) return@addOnChangeListener
            workingSettings = workingSettings.copy(viewerScale = (value / 100f).coerceAtLeast(0.1f))
            applyPreviewTransform()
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

    private fun setupPreviewDragAndTapTest() {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        var downRawX = 0f
        var downRawY = 0f
        var lastRawX = 0f
        var lastRawY = 0f
        var dragging = false
        var testedLane = -1

        viewerContainer.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    dragging = false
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
                        val nextX = view.x + (event.rawX - lastRawX)
                        val nextY = view.y + (event.rawY - lastRawY)
                        lastRawX = event.rawX
                        lastRawY = event.rawY

                        workingSettings = workingSettings.copy(viewerX = nextX, viewerY = nextY)
                        applyPreviewTransform()

                        val dm = resources.displayMetrics
                        suppressSliderCallbacks = true
                        seekPosX.value = (nextX + dm.widthPixels).coerceIn(seekPosX.valueFrom, seekPosX.valueTo)
                        seekPosY.value = (nextY + dm.heightPixels).coerceIn(seekPosY.valueFrom, seekPosY.valueTo)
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
                    dragging = false
                    true
                }
                else -> false
            }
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

    override fun onDestroy() {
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
