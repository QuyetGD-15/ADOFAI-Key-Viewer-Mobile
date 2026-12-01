package com.quyetgd.keyvieweroverlay

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.ViewFlipper
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.SupportedLanguages
import com.quyetgd.keyvieweroverlay.ui.KeyMappingDialog
import com.quyetgd.keyvieweroverlay.ui.suppressCrossOrientationTransition

class SetupActivity : AppCompatActivity() {

    private val prefs by lazy { KeyViewerPreferences.prefs(this) }

    private val touchSetup by lazy {
        TouchAccessibilitySetup(
            activity = this,
            isTouch = { selectedInputSource == KeyViewerPreferences.INPUT_TOUCH && currentStep == 2 },
            refresh = { updateUIForStep() }
        )
    }

    private val permissionHandler = Handler(Looper.getMainLooper())
    private val permissionRefresh = object : Runnable {
        override fun run() {
            if (currentStep == 2) updateUIForStep()
            permissionHandler.postDelayed(this, 500L)
        }
    }

    private lateinit var setupFlipper: ViewFlipper
    private lateinit var btnBack: MaterialButton
    private lateinit var btnNext: MaterialButton
    private lateinit var cardStepTouch: MaterialCardView
    private lateinit var cardStepKeyboard: MaterialCardView
    private var currentStep = 0

    private var selectedLanguage: String? = null
    private var selectedInputSource: String? = null
    private var selectedKeyMode: Int = KeyViewerPreferences.DEFAULT_KEY_MODE
    private var suppressModeToggle = false

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("SAVED_STEP", currentStep)
        outState.putString("SAVED_LANG", selectedLanguage)
        outState.putString("SAVED_SOURCE", selectedInputSource)
        outState.putInt("SAVED_MODE", selectedKeyMode)
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        currentStep = savedInstanceState.getInt("SAVED_STEP", 0)
        selectedLanguage = savedInstanceState.getString("SAVED_LANG")
        selectedInputSource = savedInstanceState.getString("SAVED_SOURCE")
        selectedKeyMode = savedInstanceState.getInt("SAVED_MODE", KeyViewerPreferences.DEFAULT_KEY_MODE)

        setupFlipper.displayedChild = currentStep
        refreshLanguageSelection()
        refreshInputSourceSelection()
        syncKeyModeButtons()
        updateUIForStep()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_setup)

        val bottomContainer = findViewById<View>(R.id.bottomButtonContainer)
        ViewCompat.setOnApplyWindowInsetsListener(bottomContainer) { view, windowInsets ->
            val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            val extraPaddingPx = dpToPx(16)
            view.setPadding(
                view.paddingLeft,
                view.paddingTop,
                view.paddingRight,
                insets.bottom + extraPaddingPx
            )
            windowInsets
        }

        setupFlipper = findViewById(R.id.setupFlipper)
        btnBack = findViewById(R.id.btnSetupBack)
        btnNext = findViewById(R.id.btnSetupNext)
        cardStepTouch = findViewById(R.id.cardStepTouch)
        cardStepKeyboard = findViewById(R.id.cardStepKeyboard)

        setupStepListeners()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentStep > 0) {
                    navigateBackStep()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        if (savedInstanceState != null) {
            selectedLanguage = savedInstanceState.getString("SAVED_LANG")
            selectedInputSource = savedInstanceState.getString("SAVED_SOURCE")
            selectedKeyMode = savedInstanceState.getInt("SAVED_MODE", KeyViewerPreferences.DEFAULT_KEY_MODE)
            refreshLanguageSelection()
            refreshInputSourceSelection()
            syncKeyModeButtons()
        }
        updateUIForStep()
    }

    private fun setupStepListeners() {
        // Step 1: Language
        val languageOptions = findViewById<LinearLayout>(R.id.languageOptions)
        SupportedLanguages.all.forEach { language ->
            val button = MaterialButton(
                this,
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                tag = language.tag
                text = language.label
                isAllCaps = false
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dpToPx(56)
                maxLines = 1
                setPadding(dpToPx(20), 0, dpToPx(16), 0)
                cornerRadius = dpToPx(16)
                strokeWidth = dpToPx(1)
                setOnClickListener {
                    selectedLanguage = language.tag
                    refreshLanguageSelection()
                    SupportedLanguages.apply(this@SetupActivity, language.tag)
                    moveToNextStep()
                }
            }
            languageOptions.addView(
                button,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(56)).apply {
                    bottomMargin = dpToPx(8)
                }
            )
        }
        refreshLanguageSelection()

        // Step 2: Input Source
        cardStepTouch.setOnClickListener {
            selectedInputSource = KeyViewerPreferences.INPUT_TOUCH
            prefs.edit().putString(KeyViewerPreferences.KEY_INPUT_SOURCE, KeyViewerPreferences.INPUT_TOUCH).apply()
            refreshInputSourceSelection()
            moveToNextStep()
        }
        cardStepKeyboard.setOnClickListener {
            selectedInputSource = KeyViewerPreferences.INPUT_KEYBOARD
            prefs.edit().putString(KeyViewerPreferences.KEY_INPUT_SOURCE, KeyViewerPreferences.INPUT_KEYBOARD).apply()
            refreshInputSourceSelection()
            moveToNextStep()
        }
        refreshInputSourceSelection()

        // Step 3: Permissions
        findViewById<Button>(R.id.btnTouchInfo).setOnClickListener { touchSetup.showDetails(true) }
        findViewById<Button>(R.id.btnAccessibilityInfo).setOnClickListener { touchSetup.showDetails(false) }
        findViewById<Button>(R.id.btnCheck).setOnClickListener { touchSetup.request() }
        findViewById<Button>(R.id.btnAccessibility).setOnClickListener { TouchAccessibilitySetup.openSettings(this) }

        // Step 4: Key Mode
        val toggleRow1 = findViewById<MaterialButtonToggleGroup>(R.id.toggleStepKeyModeRow1)
        val toggleRow2 = findViewById<MaterialButtonToggleGroup>(R.id.toggleStepKeyModeRow2)

        toggleRow1.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressModeToggle) return@addOnButtonCheckedListener
            suppressModeToggle = true
            toggleRow2.clearChecked()
            suppressModeToggle = false
            selectedKeyMode = when (checkedId) {
                R.id.btnMode4 -> 4
                R.id.btnMode6 -> 6
                R.id.btnMode8 -> 8
                R.id.btnMode10 -> 10
                else -> selectedKeyMode
            }
        }

        toggleRow2.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressModeToggle) return@addOnButtonCheckedListener
            suppressModeToggle = true
            toggleRow1.clearChecked()
            suppressModeToggle = false
            selectedKeyMode = when (checkedId) {
                R.id.btnMode12 -> 12
                R.id.btnMode16 -> 16
                else -> selectedKeyMode
            }
        }

        // Step 5: Hitbox / Key Mapping
        findViewById<Button>(R.id.btnSetupDetails).setOnClickListener {
            if (selectedInputSource == KeyViewerPreferences.INPUT_TOUCH) {
                startActivity(Intent(this, HitboxConfigActivity::class.java))
                suppressCrossOrientationTransition()
            } else {
                KeyMappingDialog.show(this, selectedKeyMode)
            }
        }

        // Step 6: UI Customization
        findViewById<Button>(R.id.btnSetupKeyViewer).setOnClickListener {
            startActivity(Intent(this, KeyViewerConfigActivity::class.java))
            suppressCrossOrientationTransition()
        }

        // Step 7: App Selection
        findViewById<Button>(R.id.btnStepSelectApps).setOnClickListener { AutoAppsDialog.show(this) }
        findViewById<TextView>(R.id.tvStepSkipApps).setOnClickListener { finishSetup() }

        // Bottom Bar
        btnBack.setOnClickListener { navigateBackStep() }
        btnNext.setOnClickListener { handleNextClick() }
    }

    private fun navigateBackStep() {
        if (currentStep <= 0) return
        touchSetup.cancel()
        currentStep--
        setupFlipper.setInAnimation(this, android.R.anim.slide_in_left)
        setupFlipper.setOutAnimation(this, android.R.anim.slide_out_right)
        setupFlipper.displayedChild = currentStep
        updateUIForStep()
    }

    private fun handleNextClick() {
        when (currentStep) {
            0 -> {
                if (selectedLanguage == null) {
                    Toast.makeText(this, getString(R.string.setup_toast_select_lang), Toast.LENGTH_SHORT).show()
                } else {
                    moveToNextStep()
                }
            }
            1 -> {
                if (selectedInputSource == null) {
                    Toast.makeText(this, getString(R.string.setup_toast_select_source), Toast.LENGTH_SHORT).show()
                } else {
                    moveToNextStep()
                }
            }
            2 -> {
                val hasOverlay = TouchRendererService.isReady(this)
                val hasInputPerm = selectedInputSource != KeyViewerPreferences.INPUT_TOUCH ||
                    TouchAccessibilitySetup.hasPermission()
                if (hasOverlay && hasInputPerm) {
                    moveToNextStep()
                } else {
                    val msg = if (!hasOverlay) getString(R.string.overlay_accessibility_required)
                    else getString(R.string.setup_toast_grant_shizuku)
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
            3 -> {
                selectedKeyMode = KeyViewerPreferences.normalizeKeyMode(
                    selectedKeyMode,
                    selectedInputSource ?: KeyViewerPreferences.INPUT_TOUCH
                )
                prefs.edit().putInt(KeyViewerPreferences.KEY_MODE, selectedKeyMode).apply()
                moveToNextStep()
            }
            4, 5 -> moveToNextStep()
            6 -> finishSetup()
        }
    }

    private fun moveToNextStep() {
        if (currentStep < 6) {
            touchSetup.cancel()
            currentStep++
            setupFlipper.setInAnimation(this, R.anim.in_from_right)
            setupFlipper.setOutAnimation(this, R.anim.out_to_left)
            setupFlipper.displayedChild = currentStep
            updateUIForStep()
            if (currentStep == 2) touchSetup.enterTouchStep()
        }
    }

    private fun updateUIForStep() {
        btnBack.visibility = if (currentStep == 0) View.INVISIBLE else View.VISIBLE
        btnNext.text = getString(if (currentStep == 6) R.string.setup_btn_finish else R.string.setup_btn_next)
        btnNext.isEnabled = currentStep != 2 ||
            (TouchRendererService.isReady(this) &&
                (selectedInputSource != KeyViewerPreferences.INPUT_TOUCH || TouchAccessibilitySetup.hasPermission()))

        when (currentStep) {
            2 -> touchSetup.updateCards()
            3 -> {
                val toggleRow2 = findViewById<MaterialButtonToggleGroup>(R.id.toggleStepKeyModeRow2)
                val tvExtendedLabel = findViewById<TextView>(R.id.tvExtendedModeLabel)
                val isKeyboard = selectedInputSource == KeyViewerPreferences.INPUT_KEYBOARD

                for (i in 0 until toggleRow2.childCount) {
                    toggleRow2.getChildAt(i).isEnabled = isKeyboard
                }

                if (!isKeyboard) {
                    tvExtendedLabel.text = getString(R.string.setup_step4_extended_disabled)
                    if (selectedKeyMode > 10) {
                        selectedKeyMode = KeyViewerPreferences.DEFAULT_KEY_MODE
                        syncKeyModeButtons()
                    }
                } else {
                    tvExtendedLabel.text = getString(R.string.setup_step4_extended_enabled)
                }
            }
            4 -> {
                val btnDetails = findViewById<Button>(R.id.btnSetupDetails)
                btnDetails.setText(
                    if (selectedInputSource == KeyViewerPreferences.INPUT_TOUCH) R.string.setup_step5_btn_hitbox
                    else R.string.setup_step5_btn_mapping
                )
            }
        }
    }

    private fun syncKeyModeButtons() {
        val toggleRow1 = findViewById<MaterialButtonToggleGroup>(R.id.toggleStepKeyModeRow1)
        val toggleRow2 = findViewById<MaterialButtonToggleGroup>(R.id.toggleStepKeyModeRow2)
        suppressModeToggle = true
        toggleRow1.clearChecked()
        toggleRow2.clearChecked()
        when (selectedKeyMode) {
            4 -> toggleRow1.check(R.id.btnMode4)
            6 -> toggleRow1.check(R.id.btnMode6)
            8 -> toggleRow1.check(R.id.btnMode8)
            10 -> toggleRow1.check(R.id.btnMode10)
            12 -> toggleRow2.check(R.id.btnMode12)
            16 -> toggleRow2.check(R.id.btnMode16)
            else -> toggleRow1.check(R.id.btnMode6)
        }
        suppressModeToggle = false
    }

    private fun refreshInputSourceSelection() {
        val activeColor = Color.parseColor("#A78BFA")
        val inactiveColor = Color.parseColor("#33FFFFFF")
        val touchSelected = selectedInputSource == KeyViewerPreferences.INPUT_TOUCH
        val keyboardSelected = selectedInputSource == KeyViewerPreferences.INPUT_KEYBOARD
        cardStepTouch.strokeColor = if (touchSelected) activeColor else inactiveColor
        cardStepTouch.strokeWidth = dpToPx(if (touchSelected) 2 else 1)
        cardStepKeyboard.strokeColor = if (keyboardSelected) activeColor else inactiveColor
        cardStepKeyboard.strokeWidth = dpToPx(if (keyboardSelected) 2 else 1)
    }

    private fun refreshLanguageSelection() {
        val selected = selectedLanguage ?: SupportedLanguages.currentTag(this)
        val options = findViewById<LinearLayout>(R.id.languageOptions)
        for (i in 0 until options.childCount) {
            val button = options.getChildAt(i) as MaterialButton
            val active = button.tag == selected
            button.backgroundTintList = ColorStateList.valueOf(
                Color.parseColor(if (active) "#352C47" else "#1E1E1E")
            )
            button.strokeColor = ColorStateList.valueOf(
                Color.parseColor(if (active) "#A78BFA" else "#44FFFFFF")
            )
            button.setTextColor(Color.WHITE)
            button.setIconResource(if (active) R.drawable.ic_language_check else 0)
            button.iconGravity = MaterialButton.ICON_GRAVITY_END
            button.iconPadding = dpToPx(8)
            button.isSelected = active
        }
    }

    private fun finishSetup() {
        val source = selectedInputSource ?: KeyViewerPreferences.INPUT_TOUCH
        val mode = KeyViewerPreferences.normalizeKeyMode(selectedKeyMode, source)
        prefs.edit()
            .putString(KeyViewerPreferences.KEY_INPUT_SOURCE, source)
            .putInt(KeyViewerPreferences.KEY_MODE, mode)
            .putBoolean(KeyViewerPreferences.KEY_FIRST_SETUP_DONE, true)
            .apply()

        KeyViewerPreferences.ensureDefaultsInitialized(this)
        val realMetrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(realMetrics)
        val w = maxOf(realMetrics.widthPixels, realMetrics.heightPixels).toFloat()
        val h = minOf(realMetrics.widthPixels, realMetrics.heightPixels).toFloat()
        HitboxRepository.loadOrInitHitboxes(HitboxRepository.prefs(this), mode, w, h)

        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    override fun onResume() {
        super.onResume()
        touchSetup.resume()
        updateUIForStep()
        permissionHandler.post(permissionRefresh)
    }

    override fun onPause() {
        touchSetup.pause()
        permissionHandler.removeCallbacks(permissionRefresh)
        super.onPause()
    }
}
