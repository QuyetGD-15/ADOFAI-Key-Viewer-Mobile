package com.quyetgd.keyvieweroverlay

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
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
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.Slider
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.tabs.TabLayout
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.KeyViewerSettings
import com.quyetgd.keyvieweroverlay.ui.ColorPickerDialog

class ThemeEditorActivity : AppCompatActivity() {

    private companion object {
        val HEX_COLOR_REGEX = Regex("#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")
    }

    private data class ColorFieldSpec(
        val label: String,
        val value: String,
        val onChange: (String) -> Unit
    )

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
        val basePadding = dp(12)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val safe = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(
                basePadding + safe.left,
                basePadding + safe.top,
                basePadding + safe.right,
                basePadding + safe.bottom
            )
            insets
        }
        ViewCompat.requestApplyInsets(root)

        findViewById<TextView>(R.id.tvThemeKeyModeBadge).apply {
            text = getString(R.string.key_mode_format, keyMode)
            background = GradientDrawable().apply {
                setColor(0xFF2A2440.toInt())
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), 0xFF4C3F78.toInt())
            }
        }

        host = findViewById(R.id.themeEditorHost)
        editorScroll = findViewById(R.id.themeEditorScroll)
        editorScroll.isFocusableInTouchMode = true
        editorScroll.requestFocus()
        tabs = findViewById(R.id.themeTabs)
        preview = findViewById(R.id.themePreview)
        preview.autoPreview = false

        findViewById<View>(R.id.btnThemeBack).setOnClickListener { cancelEditing() }
        findViewById<View>(R.id.btnThemeSave).setOnClickListener { saveAndReturn() }

        tabs.background = GradientDrawable().apply {
            setColor(0xFF14141A.toInt())
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), 0xFF323240.toInt())
        }
        tabs.setPadding(dp(3), dp(3), dp(3), dp(3))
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

    private fun cardDrawable(fill: Int = 0xFF24242E.toInt(), stroke: Int = 0xFF363646.toInt(), radiusDp: Int = 14) =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), stroke)
        }

    private fun createCard(bottomMarginDp: Int = 12): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = cardDrawable()
        setPadding(dp(12), dp(12), dp(12), dp(12))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(bottomMarginDp)
        }
    }

    private fun createDivider(verticalMarginDp: Int = 6): View = View(this).apply {
        setBackgroundColor(0x1EFFFFFF)
        layoutParams = LinearLayout.LayoutParams(-1, 1.coerceAtLeast(dp(1))).apply {
            topMargin = dp(verticalMarginDp)
            bottomMargin = dp(verticalMarginDp)
        }
    }

    private fun buildEditor(preserveScroll: Boolean = false) {
        val previousY = if (preserveScroll) editorScroll.scrollY else 0
        val previousX = if (preserveScroll) targetListScroll?.scrollX ?: 0 else 0
        pendingHexCommitters.clear()
        host.removeAllViews()
        targetListScroll = null

        addPresetCard()
        if (mode == ThemeColorStore.ADVANCED) {
            addTargetCard(previousX)
        } else {
            addModeHint(getString(R.string.theme_editor_basic_desc))
        }
        addStyleAndEffectsCard()

        if (mode == ThemeColorStore.BASIC) {
            addColorGroupCard(
                getString(R.string.theme_editor_colors),
                listOf(
                    ColorFieldSpec(getString(R.string.theme_editor_text), basicDraft.textNormal) {
                        basicDraft = basicDraft.copy(textNormal = it)
                        refreshPreview()
                    },
                    ColorFieldSpec(getString(R.string.theme_editor_background), basicDraft.bgNormal) {
                        basicDraft = basicDraft.copy(bgNormal = it)
                        refreshPreview()
                    },
                    ColorFieldSpec(getString(R.string.theme_editor_border), basicDraft.borderNormal) {
                        basicDraft = basicDraft.copy(borderNormal = it)
                        refreshPreview()
                    }
                )
            )
            addColorGroupCard(
                getString(R.string.theme_editor_pressed),
                listOf(
                    ColorFieldSpec(getString(R.string.theme_editor_text_pressed), basicDraft.textPressed) {
                        basicDraft = basicDraft.copy(textPressed = it)
                        refreshPreview()
                    },
                    ColorFieldSpec(getString(R.string.theme_editor_background_pressed), basicDraft.bgPressed) {
                        basicDraft = basicDraft.copy(bgPressed = it)
                        refreshPreview()
                    },
                    ColorFieldSpec(getString(R.string.theme_editor_border_pressed), basicDraft.borderPressed) {
                        basicDraft = basicDraft.copy(borderPressed = it)
                        refreshPreview()
                    }
                )
            )
            addColorGroupCard(
                getString(R.string.theme_editor_rain_row1),
                listOf(
                    ColorFieldSpec(getString(R.string.theme_editor_rain_color_row1), basicDraft.trail) {
                        basicDraft = basicDraft.copy(trail = it)
                        refreshPreview()
                    },
                    ColorFieldSpec(getString(R.string.theme_editor_rain_shadow_row1), basicDraft.shadow) {
                        basicDraft = basicDraft.copy(shadow = it)
                        refreshPreview()
                    }
                )
            )
            if (keyMode > 8) {
                addColorGroupCard(
                    getString(R.string.theme_editor_rain_row2),
                    listOf(
                        ColorFieldSpec(getString(R.string.theme_rain_color_row2), basicTrail2) {
                            basicTrail2 = it
                            refreshPreview()
                        },
                        ColorFieldSpec(getString(R.string.theme_rain_shadow_row2), basicShadow2) {
                            basicShadow2 = it
                            refreshPreview()
                        }
                    )
                )
            }
        } else {
            val c = current(selectedTarget)
            addColorGroupCard(
                getString(R.string.theme_editor_colors),
                listOf(
                    ColorFieldSpec(getString(R.string.theme_editor_text), c.textNormal) {
                        updateTarget(current(selectedTarget).copy(textNormal = it))
                    },
                    ColorFieldSpec(getString(R.string.theme_editor_background), c.bgNormal) {
                        updateTarget(current(selectedTarget).copy(bgNormal = it))
                    },
                    ColorFieldSpec(getString(R.string.theme_editor_border), c.borderNormal) {
                        updateTarget(current(selectedTarget).copy(borderNormal = it))
                    }
                )
            )
            addColorGroupCard(
                getString(R.string.theme_editor_pressed),
                listOf(
                    ColorFieldSpec(getString(R.string.theme_editor_text_pressed), c.textPressed) {
                        updateTarget(current(selectedTarget).copy(textPressed = it))
                    },
                    ColorFieldSpec(getString(R.string.theme_editor_background_pressed), c.bgPressed) {
                        updateTarget(current(selectedTarget).copy(bgPressed = it))
                    },
                    ColorFieldSpec(getString(R.string.theme_editor_border_pressed), c.borderPressed) {
                        updateTarget(current(selectedTarget).copy(borderPressed = it))
                    }
                )
            )
            if (selectedTarget.startsWith("key_")) {
                addColorGroupCard(
                    getString(R.string.theme_editor_rain),
                    listOf(
                        ColorFieldSpec(getString(R.string.theme_color_rain), c.trail) {
                            updateTarget(current(selectedTarget).copy(trail = it))
                        },
                        ColorFieldSpec(getString(R.string.theme_color_rain_shadow), c.shadow) {
                            updateTarget(current(selectedTarget).copy(shadow = it))
                        }
                    )
                )
            }
        }

        refreshPreview()
        editorScroll.post { editorScroll.scrollTo(0, previousY) }
    }

    private fun addModeHint(text: String) {
        TextView(this).apply {
            this.text = text
            setTextColor(0xFF9CA3AF.toInt())
            textSize = 12.5f
            setPadding(dp(4), 0, dp(4), dp(10))
            host.addView(this)
        }
    }

    private fun addPresetCard() {
        val descriptors = descriptorsFor(mode)
        val names = descriptors.map { it.name }
        val card = createCard(bottomMarginDp = 10)

        val header = TextView(this).apply {
            text = getString(R.string.theme_editor_preset_mode, keyMode)
            setTextColor(0xFFD7C7FF.toInt())
            textSize = 13f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, 0, 0, dp(8))
        }
        card.addView(header)

        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, names) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(this@ThemeEditorActivity)
                tv.text = getItem(position)
                tv.setTextColor(Color.WHITE)
                tv.textSize = 14f
                tv.maxLines = 1
                tv.ellipsize = TextUtils.TruncateAt.END
                tv.gravity = Gravity.CENTER_VERTICAL
                tv.setPadding(dp(12), 0, dp(36), 0)
                return tv
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                val tv = (convertView as? TextView) ?: TextView(this@ThemeEditorActivity)
                tv.text = getItem(position)
                tv.setTextColor(Color.WHITE)
                tv.textSize = 14f
                tv.minHeight = dp(44)
                tv.gravity = Gravity.CENTER_VERTICAL
                tv.setPadding(dp(14), dp(8), dp(14), dp(8))
                tv.setBackgroundColor(0xFF282834.toInt())
                return tv
            }
        }

        val spinnerContainer = FrameLayout(this).apply {
            background = cardDrawable(fill = 0xFF16161D.toInt(), stroke = 0xFF424256.toInt(), radiusDp = 10)
        }
        val spinner = Spinner(this).apply {
            isFocusableInTouchMode = false
            background = null
            setPopupBackgroundDrawable(cardDrawable(fill = 0xFF282834.toInt(), stroke = 0xFF46465A.toInt(), radiusDp = 10))
            this.adapter = adapter
            setSelection(presetSelection().coerceIn(0, descriptors.lastIndex))
        }
        val chevron = ImageView(this).apply {
            setImageResource(R.drawable.ic_chevron_down)
            isClickable = false
            isFocusable = false
        }
        spinnerContainer.addView(spinner, FrameLayout.LayoutParams(-1, dp(44)))
        spinnerContainer.addView(
            chevron,
            FrameLayout.LayoutParams(dp(20), dp(20), Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = dp(10)
            }
        )
        card.addView(spinnerContainer, LinearLayout.LayoutParams(-1, dp(44)))

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val loadButton = MaterialButton(this).apply {
            text = getString(R.string.theme_editor_load_preset)
            isAllCaps = false
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(10)
            setTextColor(0xFFEDE9FE.toInt())
            backgroundTintList = ColorStateList.valueOf(0x448B5CF6.toInt())
            strokeWidth = dp(1)
            strokeColor = ColorStateList.valueOf(0xFF7C3AED.toInt())
        }
        val saveButton = MaterialButton(this).apply {
            text = getString(R.string.theme_editor_save_preset)
            isAllCaps = false
            insetTop = 0
            insetBottom = 0
            cornerRadius = dp(10)
            setTextColor(Color.WHITE)
            backgroundTintList = ColorStateList.valueOf(0xFF2F2F3C.toInt())
            strokeWidth = dp(1)
            strokeColor = ColorStateList.valueOf(0xFF4C4C60.toInt())
        }

        val loadParams = LinearLayout.LayoutParams(0, dp(42), 1f)
        val saveParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginStart = dp(8) }
        actionRow.addView(loadButton, loadParams)
        actionRow.addView(saveButton, saveParams)
        card.addView(actionRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        host.addView(card)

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

    private fun addTargetCard(previousX: Int = 0) {
        val card = createCard(bottomMarginDp = 10)
        val title = TextView(this).apply {
            text = getString(R.string.theme_editor_editing_target, label(selectedTarget))
            setTextColor(Color.WHITE)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
        }
        val hint = TextView(this).apply {
            text = getString(R.string.theme_editor_target_hint)
            setTextColor(0xFF9CA3AF.toInt())
            textSize = 12f
            setPadding(0, dp(2), 0, dp(8))
        }
        card.addView(title)
        card.addView(hint)

        val list = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        targets().forEach { target ->
            val selected = target == selectedTarget
            val chip = MaterialButton(this).apply {
                text = label(target)
                isAllCaps = false
                insetTop = 0
                insetBottom = 0
                minWidth = dp(68)
                minimumWidth = dp(68)
                minHeight = dp(38)
                minimumHeight = dp(38)
                textSize = 12.5f
                cornerRadius = dp(19)
                setPadding(dp(14), 0, dp(14), 0)
                setTypeface(typeface, if (selected) Typeface.BOLD else Typeface.NORMAL)
                backgroundTintList = ColorStateList.valueOf(
                    if (selected) 0xFF7C3AED.toInt() else 0xFF2F2F3C.toInt()
                )
                strokeWidth = dp(1)
                strokeColor = ColorStateList.valueOf(
                    if (selected) 0xFFA78BFA.toInt() else 0xFF48485C.toInt()
                )
                setTextColor(if (selected) Color.WHITE else 0xFFE5E7EB.toInt())
                setOnClickListener {
                    flushPendingHexInputs()
                    selectedTarget = target
                    buildEditor(preserveScroll = true)
                }
            }
            list.addView(chip, LinearLayout.LayoutParams(-2, dp(38)).apply { rightMargin = dp(8) })
        }

        val horizontal = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFocusable = false
            addView(list, ViewGroup.LayoutParams(-2, -2))
        }
        targetListScroll = horizontal
        card.addView(horizontal, LinearLayout.LayoutParams(-1, -2))
        host.addView(card)
        horizontal.post { horizontal.scrollTo(previousX, 0) }
    }

    private fun addStyleAndEffectsCard() {
        addSectionTitle(getString(R.string.theme_style_and_effects))
        val card = createCard(bottomMarginDp = 12)

        val toggleGroup = MaterialButtonToggleGroup(this).apply {
            isSingleSelection = false
            isSelectionRequired = false
        }

        fun styleButton(text: String, checked: Boolean, styleType: Int): MaterialButton {
            val btn = MaterialButton(
                this,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                id = View.generateViewId()
                this.text = text
                isAllCaps = false
                isCheckable = true
                isChecked = checked
                insetTop = 0
                insetBottom = 0
                minWidth = 0
                minimumWidth = 0
                textSize = 13f
                when (styleType) {
                    1 -> setTypeface(typeface, Typeface.BOLD)
                    2 -> setTypeface(typeface, Typeface.ITALIC)
                    3 -> paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
                }
            }
            return btn
        }

        fun syncStyleButtonVisual(btn: MaterialButton, active: Boolean) {
            btn.backgroundTintList = ColorStateList.valueOf(
                if (active) 0xFF4C1D95.toInt() else 0xFF1A1A22.toInt()
            )
            btn.strokeColor = ColorStateList.valueOf(
                if (active) 0xFFA78BFA.toInt() else 0xFF3E3E50.toInt()
            )
            btn.strokeWidth = dp(1)
            btn.setTextColor(if (active) Color.WHITE else 0xFFD1D5DB.toInt())
        }

        val btnBold = styleButton(getString(R.string.theme_bold), draftBold, 1)
        val btnItalic = styleButton(getString(R.string.theme_italic), draftItalic, 2)
        val btnUnderline = styleButton(getString(R.string.theme_underline), draftUnderline, 3)

        syncStyleButtonVisual(btnBold, draftBold)
        syncStyleButtonVisual(btnItalic, draftItalic)
        syncStyleButtonVisual(btnUnderline, draftUnderline)

        toggleGroup.addView(btnBold, LinearLayout.LayoutParams(0, dp(42), 1f))
        toggleGroup.addView(btnItalic, LinearLayout.LayoutParams(0, dp(42), 1f))
        toggleGroup.addView(btnUnderline, LinearLayout.LayoutParams(0, dp(42), 1f))

        toggleGroup.addOnButtonCheckedListener { _, checkedId, isChecked ->
            when (checkedId) {
                btnBold.id -> {
                    draftBold = isChecked
                    syncStyleButtonVisual(btnBold, isChecked)
                }
                btnItalic.id -> {
                    draftItalic = isChecked
                    syncStyleButtonVisual(btnItalic, isChecked)
                }
                btnUnderline.id -> {
                    draftUnderline = isChecked
                    syncStyleButtonVisual(btnUnderline, isChecked)
                }
            }
            refreshPreview()
        }
        card.addView(toggleGroup, LinearLayout.LayoutParams(-1, dp(42)))

        card.addView(createDivider(verticalMarginDp = 10))

        val textSizeLabel = TextView(this).apply {
            setTextColor(0xFFF3F4F6.toInt())
            textSize = 13.5f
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
        card.addView(textSizeLabel, LinearLayout.LayoutParams(-1, -2))
        card.addView(textSizeSlider, LinearLayout.LayoutParams(-1, dp(40)))

        val thumbTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(0xFFC4B5FD.toInt(), 0xFF9CA3AF.toInt())
        )
        val trackTint = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(0xFF6D28D9.toInt(), 0xFF3F3F50.toInt())
        )

        fun addSwitchRow(labelRes: Int, initial: Boolean, onToggle: (Boolean) -> Unit) {
            card.addView(createDivider(verticalMarginDp = 4))
            val sw = SwitchMaterial(this).apply {
                text = getString(labelRes)
                isChecked = initial
                setTextColor(0xFFF3F4F6.toInt())
                textSize = 14f
                minHeight = dp(44)
                thumbTintList = thumbTint
                trackTintList = trackTint
                setPadding(dp(2), 0, dp(2), 0)
                setOnCheckedChangeListener { _, value -> onToggle(value) }
            }
            card.addView(sw, LinearLayout.LayoutParams(-1, -2))
        }

        addSwitchRow(R.string.theme_show_counters, draftShowCounters) {
            draftShowCounters = it
            refreshPreview()
        }
        addSwitchRow(R.string.pref_enable_shadow, draftShadowEnabled) {
            draftShadowEnabled = it
            refreshPreview()
        }
        addSwitchRow(R.string.pref_performance_shadow, draftPerformanceShadow) {
            draftPerformanceShadow = it
            refreshPreview()
        }

        val edgeFadeLabel = TextView(this).apply {
            setTextColor(0xFFD1D5DB.toInt())
            textSize = 13f
            setPadding(dp(2), dp(6), dp(2), 0)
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
        fun syncEdgeFadeSlider(enabled: Boolean) {
            edgeFadeLabel.alpha = if (enabled) 1f else 0.45f
            edgeFadeSlider.isEnabled = enabled
            edgeFadeSlider.alpha = if (enabled) 1f else 0.45f
        }

        addSwitchRow(R.string.pref_edge_fade_rain, draftEdgeFadeRain) {
            draftEdgeFadeRain = it
            syncEdgeFadeSlider(it)
            refreshPreview()
        }
        syncEdgeFadeSlider(draftEdgeFadeRain)
        card.addView(edgeFadeLabel, LinearLayout.LayoutParams(-1, -2))
        card.addView(edgeFadeSlider, LinearLayout.LayoutParams(-1, dp(40)))

        host.addView(card)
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
            basicTrail2 = preset.keys.getOrNull(8)?.trail ?: ThemeColorStore.DEFAULT_TRAIL_2
            basicShadow2 = preset.keys.getOrNull(8)?.shadow ?: ThemeColorStore.DEFAULT_SHADOW_2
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

    private fun addSectionTitle(title: String) {
        TextView(this).apply {
            text = title
            setTextColor(0xFFD7C7FF.toInt())
            textSize = 13.5f
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(4), dp(4), dp(4), dp(6))
            host.addView(this)
        }
    }

    private fun addColorGroupCard(title: String, fields: List<ColorFieldSpec>) {
        if (fields.isEmpty()) return
        addSectionTitle(title)
        val card = createCard(bottomMarginDp = 12)
        fields.forEachIndexed { index, spec ->
            if (index > 0) {
                card.addView(createDivider(verticalMarginDp = 6))
            }
            card.addView(createColorRow(spec.label, spec.value, spec.onChange))
        }
        host.addView(card)
    }

    private fun swatchDrawable(colorInt: Int): LayerDrawable {
        val fillLayer = GradientDrawable().apply {
            setColor(colorInt)
            cornerRadius = dp(8).toFloat()
        }
        val borderLayer = GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), 0x88FFFFFF.toInt())
        }
        return LayerDrawable(arrayOf(fillLayer, borderLayer))
    }

    private fun createColorRow(title: String, value: String, onChange: (String) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(44)
        }
        val name = TextView(this).apply {
            text = title
            textSize = 14f
            setTextColor(0xFFF3F4F6.toInt())
            setPadding(0, 0, dp(8), 0)
        }
        val hex = EditText(this).apply {
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            setText(value)
            textSize = 12.5f
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = cardDrawable(fill = 0xFF16161D.toInt(), stroke = 0xFF424256.toInt(), radiusDp = 8)
            setPadding(dp(8), dp(6), dp(8), dp(6))
            setSelectAllOnFocus(true)
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val swatch = View(this).apply {
            background = swatchDrawable(ThemeColorSet.parseOrDefault(value, Color.WHITE))
        }
        var lastCommitted = value
        fun commit(raw: String) {
            val trimmed = raw.trim()
            val normalized = if (trimmed.matches(HEX_COLOR_REGEX)) {
                ThemeColorSet.normalize(trimmed)
            } else {
                null
            }
            if (normalized != null) {
                hex.error = null
                hex.background = cardDrawable(fill = 0xFF16161D.toInt(), stroke = 0xFF424256.toInt(), radiusDp = 8)
                if (normalized != lastCommitted) {
                    lastCommitted = normalized
                    onChange(normalized)
                }
                if (hex.text.toString() != normalized) {
                    hex.setText(normalized)
                }
                swatch.background = swatchDrawable(ThemeColorSet.parseOrDefault(normalized, Color.WHITE))
            } else {
                hex.background = cardDrawable(fill = 0xFF16161D.toInt(), stroke = 0xFFEF4444.toInt(), radiusDp = 8)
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
        row.addView(hex, LinearLayout.LayoutParams(dp(108), dp(38)).apply { marginEnd = dp(8) })
        row.addView(swatch, LinearLayout.LayoutParams(dp(42), dp(38)))
        return row
    }

    private fun updateTarget(value: ThemeColorSet) {
        drafts[selectedTarget] = value
        refreshPreview()
    }

    private fun refreshPreview() {
        val advancedCopy = LinkedHashMap<String, ThemeColorSet>(keyMode + 2)
        targets().forEach { target ->
            val resolved = drafts[target] ?: ThemeColorStore.advanced(pref, keyMode, target, basicDraft).also {
                drafts[target] = it
            }
            advancedCopy[target] = resolved
        }
        val previewSettings = baseSettings.copy(
            keyMode = keyMode,
            colorMode = mode,
            basicColors = basicDraft,
            trail2Color = basicTrail2,
            shadow2Color = basicShadow2,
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
