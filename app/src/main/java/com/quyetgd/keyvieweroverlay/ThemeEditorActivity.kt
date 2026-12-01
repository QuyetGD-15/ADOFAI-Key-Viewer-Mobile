package com.quyetgd.keyvieweroverlay

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.tabs.TabLayout
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.KeyViewerSettings
import com.quyetgd.keyvieweroverlay.ui.ColorPickerDialog

class ThemeEditorActivity : AppCompatActivity() {

    private val pref by lazy { KeyViewerPreferences.prefs(this) }

    private lateinit var preview: ThemePreviewView
    private lateinit var host: LinearLayout
    private lateinit var editorScroll: ScrollView
    private lateinit var tabs: TabLayout
    private var targetListScroll: HorizontalScrollView? = null

    private var resumeAutoPreview = true
    private var keyMode = KeyViewerPreferences.DEFAULT_KEY_MODE
    private var mode = ThemeColorStore.BASIC
    private var selectedTarget = "key_0"
    private lateinit var baseSettings: KeyViewerSettings

    private val drafts = LinkedHashMap<String, ThemeColorSet>()
    private var basicDraft = ThemeColorSet()
    private var basicTrail2 = ThemeColorStore.DEFAULT_TRAIL_2
    private var basicShadow2 = ThemeColorStore.DEFAULT_SHADOW_2
    private val selectedPresets = mutableMapOf<String, Int>()

    private var draftTextSizeSp = KeyViewerPreferences.DEFAULT_TEXT_SIZE_SP
    private var draftBold = false
    private var draftItalic = false
    private var draftUnderline = false
    private var draftShowCounters = false
    private var draftPerformanceShadow = false
    private var draftEdgeFadeRain = false
    private var draftEdgeFadePx = KeyViewerPreferences.DEFAULT_EDGE_FADE_PX
    private var draftShadowEnabled = true

    private var draftSubmitted = false
    private var suppressTabListener = false
    private val pendingHexCommitters = mutableListOf<() -> Unit>()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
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
        setContentView(R.layout.activity_theme_editor)

        keyMode = KeyViewerPreferences.getKeyMode(pref)
        baseSettings = KeyViewerPreferences.readSettings(pref, keyMode)

        val shared = ThemeDraftBridge.draft
        if (shared != null) {
            baseSettings = shared.toSettings(baseSettings).copy(
                keySpacingDp = shared.keySpacing,
                borderWidthDp = shared.borderWidth,
                cornerRadiusDp = shared.cornerRadius,
                keyRainEnabled = shared.keyRainEnabled,
                trailSpeed = shared.trailSpeed,
                trailLimitDp = shared.trailLimitPx
            )
            mode = shared.mode
            basicDraft = shared.basic
            basicTrail2 = shared.trail2
            basicShadow2 = shared.shadow2
            drafts.putAll(shared.advanced)
            draftTextSizeSp = shared.textSizeSp
            draftBold = shared.bold
            draftItalic = shared.italic
            draftUnderline = shared.underline
            draftShowCounters = shared.showCounters
            draftPerformanceShadow = shared.performanceShadow
            draftEdgeFadeRain = shared.edgeFadeRain
            draftEdgeFadePx = shared.edgeFadePx
            draftShadowEnabled = shared.shadowEnabled
            selectedPresets[mode] = shared.activePreset
        } else {
            mode = baseSettings.colorMode
            basicDraft = baseSettings.basicColors
            basicTrail2 = baseSettings.trail2Color
            basicShadow2 = baseSettings.shadow2Color
            drafts.putAll(baseSettings.advancedColors)
            draftTextSizeSp = baseSettings.textSizeSp
            draftBold = baseSettings.textBold
            draftItalic = baseSettings.textItalic
            draftUnderline = baseSettings.textUnderline
            draftShowCounters = baseSettings.showKeyCounters
            draftPerformanceShadow = baseSettings.performanceShadow
            draftEdgeFadeRain = baseSettings.edgeFadeRain
            draftEdgeFadePx = baseSettings.edgeFadePx
            draftShadowEnabled = baseSettings.shadowEnabled
            selectedPresets[mode] = baseSettings.activePresetIndex
        }

        val root = findViewById<View>(R.id.themeEditorRoot)
        val btnBack = findViewById<View>(R.id.btnThemeBack)
        val btnSave = findViewById<View>(R.id.btnThemeSave)
        val baseMargin = dp(10)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(safe.left, safe.top, safe.right, safe.bottom)
            (btnBack.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.marginStart = baseMargin
                it.topMargin = dp(8)
                btnBack.layoutParams = it
            }
            (btnSave.layoutParams as? FrameLayout.LayoutParams)?.let {
                it.marginEnd = baseMargin
                it.topMargin = dp(8)
                btnSave.layoutParams = it
            }
            insets
        }

        host = findViewById(R.id.themeEditorHost)
        editorScroll = findViewById(R.id.themeEditorScroll)
        editorScroll.isFocusableInTouchMode = true
        editorScroll.requestFocus()
        tabs = findViewById(R.id.themeTabs)
        preview = findViewById(R.id.themePreview)
        preview.autoPreview = false

        btnBack.setOnClickListener { cancelEditing() }
        btnSave.setOnClickListener {
            saveAndReturn()
        }

        tabs.background = GradientDrawable().apply {
            setColor(0xFF1D1D1D.toInt())
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), 0xFF414141.toInt())
        }
        tabs.setPadding(dp(4), dp(4), dp(4), dp(4))
        tabs.addTab(tabs.newTab().setText(R.string.theme_mode_basic))
        tabs.addTab(tabs.newTab().setText(R.string.theme_mode_advanced))
        tabs.getTabAt(if (mode == ThemeColorStore.ADVANCED) 1 else 0)?.select()
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                if (suppressTabListener) return
                flushPendingHexInputs()
                mode = if (tab.position == 1) ThemeColorStore.ADVANCED else ThemeColorStore.BASIC
                buildEditor()
            }
            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        buildEditor()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private fun targets(): List<String> = KeyViewerPreferences.colorTargets(keyMode)

    private fun label(target: String): String = when (target) {
        "kps" -> getString(R.string.kps_label)
        "total" -> getString(R.string.total_label)
        else -> getString(R.string.theme_target_key, (target.substringAfter('_').toIntOrNull() ?: 0) + 1)
    }

    private fun presetSelection(targetMode: String = mode): Int {
        val count = descriptorsFor(targetMode).size
        return (selectedPresets[targetMode]
            ?: pref.getInt("theme_editor_preset_${keyMode}_$targetMode", 0))
            .coerceIn(0, (count - 1).coerceAtLeast(0))
    }

    private fun descriptorsFor(targetMode: String): List<ThemePresetDescriptor> =
        ThemeColorStore.descriptors(
            mode = targetMode,
            keyMode = keyMode,
            defaultName = getString(R.string.preset_default),
            customName = { idx -> getString(R.string.theme_editor_custom_preset, idx) }
        )

    private fun current(target: String): ThemeColorSet =
        if (mode == ThemeColorStore.ADVANCED) {
            drafts.getOrPut(target) { ThemeColorStore.advanced(pref, keyMode, target, basicDraft) }
        } else {
            basicDraft
        }

    private fun flushPendingHexInputs() {
        pendingHexCommitters.forEach { it() }
    }

    private fun buildEditor(preserveScroll: Boolean = false) {
        val previousY = if (preserveScroll) editorScroll.scrollY else 0
        val previousX = if (preserveScroll) targetListScroll?.scrollX ?: 0 else 0
        pendingHexCommitters.clear()
        host.removeAllViews()
        targetListScroll = null

        addPresetBar()
        if (mode == ThemeColorStore.ADVANCED) {
            addTargetList(previousX)
        } else {
            addDescription(getString(R.string.theme_editor_basic_desc))
        }
        addStyleControls()

        if (mode == ThemeColorStore.BASIC) {
            addColor(getString(R.string.theme_editor_text), basicDraft.textNormal) {
                basicDraft = basicDraft.copy(textNormal = it)
                refreshPreview()
            }
            addColor(getString(R.string.theme_editor_background), basicDraft.bgNormal) {
                basicDraft = basicDraft.copy(bgNormal = it)
                refreshPreview()
            }
            addColor(getString(R.string.theme_editor_border), basicDraft.borderNormal) {
                basicDraft = basicDraft.copy(borderNormal = it)
                refreshPreview()
            }
            addSectionTitle(getString(R.string.theme_editor_pressed))
            addColor(getString(R.string.theme_editor_text_pressed), basicDraft.textPressed) {
                basicDraft = basicDraft.copy(textPressed = it)
                refreshPreview()
            }
            addColor(getString(R.string.theme_editor_background_pressed), basicDraft.bgPressed) {
                basicDraft = basicDraft.copy(bgPressed = it)
                refreshPreview()
            }
            addColor(getString(R.string.theme_editor_border_pressed), basicDraft.borderPressed) {
                basicDraft = basicDraft.copy(borderPressed = it)
                refreshPreview()
            }
            addSectionTitle(getString(R.string.theme_editor_rain_row1))
            addColor(getString(R.string.theme_editor_rain_color_row1), basicDraft.trail) {
                basicDraft = basicDraft.copy(trail = it)
                refreshPreview()
            }
            addColor(getString(R.string.theme_editor_rain_shadow_row1), basicDraft.shadow) {
                basicDraft = basicDraft.copy(shadow = it)
                refreshPreview()
            }
            if (keyMode > 8) {
                addSectionTitle(getString(R.string.theme_editor_rain_row2))
                addColor(getString(R.string.theme_rain_color_row2), basicTrail2) {
                    basicTrail2 = it
                    refreshPreview()
                }
                addColor(getString(R.string.theme_rain_shadow_row2), basicShadow2) {
                    basicShadow2 = it
                    refreshPreview()
                }
            }
        } else {
            addSectionTitle(getString(R.string.theme_editor_colors))
            val c = current(selectedTarget)
            addColor(getString(R.string.theme_editor_text), c.textNormal) {
                updateTarget(current(selectedTarget).copy(textNormal = it))
            }
            addColor(getString(R.string.theme_editor_background), c.bgNormal) {
                updateTarget(current(selectedTarget).copy(bgNormal = it))
            }
            addColor(getString(R.string.theme_editor_border), c.borderNormal) {
                updateTarget(current(selectedTarget).copy(borderNormal = it))
            }
            addSectionTitle(getString(R.string.theme_editor_pressed))
            addColor(getString(R.string.theme_editor_text_pressed), c.textPressed) {
                updateTarget(current(selectedTarget).copy(textPressed = it))
            }
            addColor(getString(R.string.theme_editor_background_pressed), c.bgPressed) {
                updateTarget(current(selectedTarget).copy(bgPressed = it))
            }
            addColor(getString(R.string.theme_editor_border_pressed), c.borderPressed) {
                updateTarget(current(selectedTarget).copy(borderPressed = it))
            }
            if (selectedTarget.startsWith("key_")) {
                addSectionTitle(getString(R.string.theme_editor_rain))
                addColor(getString(R.string.theme_color_rain), c.trail) {
                    updateTarget(current(selectedTarget).copy(trail = it))
                }
                addColor(getString(R.string.theme_color_rain_shadow), c.shadow) {
                    updateTarget(current(selectedTarget).copy(shadow = it))
                }
            }
        }

        refreshPreview()
        editorScroll.post { editorScroll.scrollTo(0, previousY) }
    }

    private fun addStyleControls() {
        val surface = GradientDrawable().apply {
            setColor(0xFF2B2B2B.toInt())
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), 0xFF414141.toInt())
        }
        val styleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = surface
            setPadding(dp(8), 0, dp(8), 0)
        }
        fun styleCheck(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
            val cb = CheckBox(this).apply {
                this.text = text
                isChecked = checked
                setTextColor(Color.WHITE)
                minHeight = dp(52)
                setOnCheckedChangeListener { _, value -> onChange(value) }
            }
            styleRow.addView(cb, LinearLayout.LayoutParams(0, dp(56), 1f))
        }
        styleCheck(getString(R.string.theme_bold), draftBold) { draftBold = it; refreshPreview() }
        styleCheck(getString(R.string.theme_italic), draftItalic) { draftItalic = it; refreshPreview() }
        styleCheck(getString(R.string.theme_underline), draftUnderline) { draftUnderline = it; refreshPreview() }
        host.addView(styleRow, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(8) })

        val textSizeLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(12), dp(6), dp(12), 0)
            text = getString(R.string.theme_text_size, draftTextSizeSp.toInt())
        }
        val textSizeSlider = Slider(this).apply {
            valueFrom = KeyViewerPreferences.MIN_TEXT_SIZE_SP
            valueTo = KeyViewerPreferences.MAX_TEXT_SIZE_SP
            stepSize = 1f
            value = draftTextSizeSp.coerceIn(valueFrom, valueTo)
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    draftTextSizeSp = value
                    textSizeLabel.text = getString(R.string.theme_text_size, value.toInt())
                    refreshPreview()
                }
            }
        }
        val textSizeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = surface.constantState?.newDrawable()?.mutate()
            setPadding(0, dp(4), 0, dp(4))
            addView(textSizeLabel)
            addView(textSizeSlider)
        }
        host.addView(textSizeCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })

        fun addToggle(labelRes: Int, initial: Boolean, bottomMarginDp: Int = 8, onToggle: (Boolean) -> Unit) {
            val sw = SwitchMaterial(this).apply {
                text = getString(labelRes)
                isChecked = initial
                setTextColor(Color.WHITE)
                background = surface.constantState?.newDrawable()?.mutate()
                setPadding(dp(12), 0, dp(12), 0)
                setOnCheckedChangeListener { _, value -> onToggle(value) }
            }
            host.addView(sw, LinearLayout.LayoutParams(-1, dp(56)).apply { bottomMargin = dp(bottomMarginDp) })
        }

        addToggle(R.string.theme_show_counters, draftShowCounters) { draftShowCounters = it; refreshPreview() }
        addToggle(R.string.pref_enable_shadow, draftShadowEnabled) { draftShadowEnabled = it; refreshPreview() }
        addToggle(R.string.pref_performance_shadow, draftPerformanceShadow) { draftPerformanceShadow = it; refreshPreview() }
        addToggle(R.string.pref_edge_fade_rain, draftEdgeFadeRain, bottomMarginDp = 4) { draftEdgeFadeRain = it; refreshPreview() }

        val edgeFadeLabel = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            setPadding(dp(12), 0, dp(12), 0)
            text = getString(R.string.pref_edge_fade_distance, draftEdgeFadePx)
        }
        val edgeFadeSlider = Slider(this).apply {
            valueFrom = 0f
            valueTo = KeyViewerPreferences.MAX_EDGE_FADE_PX.toFloat()
            stepSize = 1f
            value = draftEdgeFadePx.coerceIn(0, KeyViewerPreferences.MAX_EDGE_FADE_PX).toFloat()
            addOnChangeListener { _, value, fromUser ->
                if (fromUser) {
                    draftEdgeFadePx = value.toInt()
                    edgeFadeLabel.text = getString(R.string.pref_edge_fade_distance, draftEdgeFadePx)
                    refreshPreview()
                }
            }
        }
        host.addView(edgeFadeLabel, LinearLayout.LayoutParams(-1, dp(28)))
        host.addView(edgeFadeSlider, LinearLayout.LayoutParams(-1, dp(42)).apply { bottomMargin = dp(8) })
    }

    private fun addTargetList(previousX: Int = 0) {
        addDescription(getString(R.string.theme_editor_target_hint))
        val title = TextView(this).apply {
            text = getString(R.string.theme_editor_editing_target, label(selectedTarget))
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 4, 0, 8)
        }
        host.addView(title)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        targets().forEach { target ->
            val item = MaterialButton(this).apply {
                text = label(target)
                isAllCaps = false
                minimumWidth = dp(92)
                minimumHeight = dp(48)
                val selected = target == selectedTarget
                backgroundTintList = ColorStateList.valueOf(if (selected) Color.WHITE else 0xFF363636.toInt())
                setTextColor(if (selected) Color.BLACK else Color.WHITE)
                alpha = 1f
                setOnClickListener {
                    flushPendingHexInputs()
                    selectedTarget = target
                    buildEditor(preserveScroll = true)
                }
            }
            list.addView(item, LinearLayout.LayoutParams(-2, dp(60)).apply { rightMargin = dp(8) })
        }

        val horizontal = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            background = GradientDrawable().apply {
                setColor(0xFF2B2B2B.toInt())
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0xFF414141.toInt())
            }
            setPadding(dp(8), 0, dp(8), 0)
            addView(list, ViewGroup.LayoutParams(-2, dp(64)))
        }
        targetListScroll = horizontal
        host.addView(horizontal)
        horizontal.post { horizontal.scrollTo(previousX, 0) }
    }

    private fun addPresetBar() {
        val descriptors = descriptorsFor(mode)
        val names = descriptors.map { it.name }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val selectorSurface = GradientDrawable().apply {
            setColor(0xFF2B2B2B.toInt())
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), 0xFF414141.toInt())
        }
        val spinner = Spinner(this).apply {
            isFocusableInTouchMode = false
            background = selectorSurface
            setPadding(dp(10), 0, dp(10), 0)
            setPopupBackgroundDrawable(GradientDrawable().apply { setColor(0xFF303030.toInt()) })
            adapter = ArrayAdapter(this@ThemeEditorActivity, android.R.layout.simple_spinner_dropdown_item, names)
            setSelection(presetSelection().coerceIn(0, descriptors.lastIndex))
        }
        val caption = TextView(this).apply {
            text = getString(R.string.theme_editor_preset_mode, keyMode)
            setTextColor(Color.WHITE)
            textSize = 14f
        }
        val loadButton = MaterialButton(this).apply {
            text = getString(R.string.theme_editor_load_preset)
            isAllCaps = false
        }
        val saveButton = MaterialButton(this).apply {
            text = getString(R.string.theme_editor_save_preset)
            isAllCaps = false
        }
        row.addView(caption, LinearLayout.LayoutParams(dp(110), dp(52)))
        row.addView(spinner, LinearLayout.LayoutParams(0, dp(52), 1f))
        row.addView(loadButton, LinearLayout.LayoutParams(-2, dp(52)))
        row.addView(saveButton, LinearLayout.LayoutParams(-2, dp(52)))
        host.addView(row)

        fun updateActions(position: Int) {
            saveButton.visibility = if (descriptors[position].id.isSystem) View.GONE else View.VISIBLE
        }
        updateActions(spinner.selectedItemPosition)

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateActions(position)
                selectedPresets[mode] = position
            }
        }
        loadButton.setOnClickListener {
            val pos = spinner.selectedItemPosition
            if (loadPresetDescriptor(descriptors[pos], pos)) {
                buildEditor(preserveScroll = true)
            }
        }
        saveButton.setOnClickListener {
            flushPendingHexInputs()
            val descriptor = descriptors[spinner.selectedItemPosition]
            if (descriptor.id.isSystem) return@setOnClickListener
            savePresetDescriptor(descriptor)
            Toast.makeText(this, getString(R.string.theme_editor_preset_saved, descriptor.name), Toast.LENGTH_SHORT).show()
        }
    }

    private fun loadPresetDescriptor(descriptor: ThemePresetDescriptor, position: Int): Boolean {
        if (descriptor.id.key == "default") {
            val default = ThemeColorSet()
            basicDraft = default
            basicTrail2 = ThemeColorStore.DEFAULT_TRAIL_2
            basicShadow2 = ThemeColorStore.DEFAULT_SHADOW_2
            drafts.clear()
            targets().forEach { drafts[it] = default }
            return true
        }
        if (descriptor.id.isSystem) {
            val index = descriptor.id.key.removePrefix("system_").toIntOrNull() ?: 0
            val preset = ThemeColorStore.systemPreset(keyMode, index)
            basicDraft = preset.keys.firstOrNull() ?: ThemeColorSet()
            drafts.clear()
            preset.keys.forEachIndexed { i, colors -> drafts["key_$i"] = colors }
            drafts["kps"] = preset.kps
            drafts["total"] = preset.total
            // System presets define per-key palettes; switch to Advanced so every edit applies directly.
            mode = ThemeColorStore.ADVANCED
            selectedPresets[ThemeColorStore.ADVANCED] = position
            suppressTabListener = true
            tabs.getTabAt(1)?.select()
            suppressTabListener = false
            return true
        }
        val snapshot = ThemeColorStore.loadUserPreset(pref, descriptor.id, keyMode, basicDraft)
        if (snapshot == null) {
            Toast.makeText(this, R.string.theme_preset_empty, Toast.LENGTH_SHORT).show()
            return false
        }
        basicDraft = snapshot.basic
        basicTrail2 = snapshot.trail2
        basicShadow2 = snapshot.shadow2
        drafts.clear()
        drafts.putAll(snapshot.advanced)
        return true
    }

    private fun savePresetDescriptor(descriptor: ThemePresetDescriptor) {
        val advancedMap = LinkedHashMap<String, ThemeColorSet>(keyMode + 2).apply {
            targets().forEach { put(it, current(it)) }
        }
        val snapshot = ThemePresetSnapshot(basicDraft, basicTrail2, basicShadow2, advancedMap)
        val editor = pref.edit()
        if (ThemeColorStore.saveUserPreset(editor, descriptor.id, keyMode, snapshot)) {
            editor.apply()
        }
    }

    private fun addDescription(text: String) {
        TextView(this).apply {
            this.text = text
            setTextColor(0x99FFFFFF.toInt())
            textSize = 14f
            setPadding(0, dp(12), 0, dp(14))
            host.addView(this)
        }
    }

    private fun addSectionTitle(title: String) {
        TextView(this).apply {
            text = title
            setTextColor(0xFFD7C7FF.toInt())
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(20), 0, dp(10))
            host.addView(this)
        }
    }

    private fun addColor(title: String, value: String, onChange: (String) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(6), dp(12), dp(6))
            background = GradientDrawable().apply {
                setColor(0xFF303030.toInt())
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), 0xFF414141.toInt())
            }
        }
        val name = TextView(this).apply {
            text = title
            textSize = 16f
            setTextColor(Color.WHITE)
        }
        val hex = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setText(value)
            textSize = 14f
            setTextColor(Color.WHITE)
            setSelectAllOnFocus(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val swatch = View(this).apply {
            background = GradientDrawable().apply {
                setColor(ThemeColorSet.parseOrDefault(value, Color.WHITE))
                cornerRadius = dp(8).toFloat()
            }
        }
        var lastCommitted = value
        fun commit(raw: String) {
            val trimmed = raw.trim()
            val normalized = if (trimmed.matches(Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?"))) {
                ThemeColorSet.normalize(trimmed)
            } else {
                null
            }
            if (normalized != null) {
                hex.error = null
                if (normalized != lastCommitted) {
                    lastCommitted = normalized
                    onChange(normalized)
                }
                if (hex.text.toString() != normalized) {
                    hex.setText(normalized)
                }
                swatch.background = GradientDrawable().apply {
                    setColor(ThemeColorSet.parseOrDefault(normalized, Color.WHITE))
                    cornerRadius = dp(8).toFloat()
                }
            } else {
                hex.error = getString(R.string.theme_editor_invalid_hex)
            }
        }
        pendingHexCommitters.add { commit(hex.text.toString()) }
        hex.setOnEditorActionListener { _, _, _ ->
            commit(hex.text.toString())
            true
        }
        hex.setOnFocusChangeListener { _, focus ->
            if (!focus && hex.text.toString() != lastCommitted) {
                commit(hex.text.toString())
            }
        }
        swatch.setOnClickListener {
            ColorPickerDialog.show(
                this,
                title,
                ThemeColorSet.parseOrDefault(hex.text.toString(), Color.WHITE)
            ) { color ->
                commit(String.format("#%08X", color.toLong() and 0xFFFFFFFFL))
            }
        }
        row.addView(name, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(hex, LinearLayout.LayoutParams(dp(116), -2).apply { rightMargin = dp(8) })
        row.addView(swatch, LinearLayout.LayoutParams(dp(50), dp(42)))
        host.addView(row, LinearLayout.LayoutParams(-1, dp(64)).apply { bottomMargin = dp(10) })
    }

    private fun updateTarget(value: ThemeColorSet) {
        drafts[selectedTarget] = value
        refreshPreview()
    }

    private fun refreshPreview() {
        val advancedCopy = LinkedHashMap<String, ThemeColorSet>(keyMode + 2)
        targets().forEach { target ->
            advancedCopy[target] = drafts[target] ?: ThemeColorStore.advanced(pref, keyMode, target, basicDraft)
        }
        val previewSettings = baseSettings.copy(
            keyMode = keyMode,
            colorMode = mode,
            basicColors = basicDraft.normalized(),
            trail2Color = ThemeColorSet.normalize(basicTrail2),
            shadow2Color = ThemeColorSet.normalize(basicShadow2),
            advancedColors = advancedCopy,
            textSizeSp = draftTextSizeSp,
            textBold = draftBold,
            textItalic = draftItalic,
            textUnderline = draftUnderline,
            showKeyCounters = draftShowCounters,
            shadowEnabled = draftShadowEnabled,
            performanceShadow = draftPerformanceShadow,
            edgeFadeRain = draftEdgeFadeRain,
            edgeFadePx = draftEdgeFadePx
        )
        preview.applySettings(previewSettings)
    }

    private fun saveAndReturn() {
        flushPendingHexInputs()
        val advanced = LinkedHashMap<String, ThemeColorSet>(keyMode + 2)
        targets().forEach { target ->
            advanced[target] = drafts[target] ?: ThemeColorStore.advanced(pref, keyMode, target, basicDraft)
        }
        val chosenPreset = presetSelection(mode)
        ThemeDraftBridge.draft = ThemeDraft(
            mode = mode,
            basic = basicDraft.normalized(),
            trail2 = ThemeColorSet.normalize(basicTrail2),
            shadow2 = ThemeColorSet.normalize(basicShadow2),
            advanced = advanced,
            textSizeSp = draftTextSizeSp,
            bold = draftBold,
            italic = draftItalic,
            underline = draftUnderline,
            showCounters = draftShowCounters,
            performanceShadow = draftPerformanceShadow,
            edgeFadeRain = draftEdgeFadeRain,
            edgeFadePx = draftEdgeFadePx,
            keySpacing = baseSettings.keySpacingDp,
            borderWidth = baseSettings.borderWidthDp,
            cornerRadius = baseSettings.cornerRadiusDp,
            keyRainEnabled = baseSettings.keyRainEnabled,
            trailSpeed = baseSettings.trailSpeed,
            trailLimitPx = baseSettings.trailLimitDp,
            shadowEnabled = draftShadowEnabled,
            activePreset = chosenPreset
        )
        draftSubmitted = true
        setResult(RESULT_OK)
        finish()
    }

    private fun cancelEditing() {
        ThemeDraftBridge.draft = null
        draftSubmitted = false
        setResult(RESULT_CANCELED)
        finish()
    }

    private fun hideSystemUI() {
        WindowInsetsControllerCompat(window, window.decorView).let { controller ->
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onStart() {
        super.onStart()
        preview.autoPreview = resumeAutoPreview
    }

    override fun onResume() {
        super.onResume()
        hideSystemUI()
    }

    override fun onStop() {
        resumeAutoPreview = preview.autoPreview
        preview.autoPreview = false
        super.onStop()
    }

    override fun onDestroy() {
        if (isFinishing) {
            preview.releaseResources()
            targetListScroll = null
            if (!draftSubmitted) ThemeDraftBridge.draft = null
            drafts.clear()
            selectedPresets.clear()
            pendingHexCommitters.clear()
        }
        super.onDestroy()
    }
}
