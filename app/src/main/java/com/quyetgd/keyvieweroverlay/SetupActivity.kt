package com.quyetgd.keyvieweroverlay

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.ViewFlipper
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.SupportedLanguages
import com.quyetgd.keyvieweroverlay.ui.KeyMappingDialog
import com.quyetgd.keyvieweroverlay.ui.suppressCrossOrientationTransition

class SetupActivity : AppCompatActivity() {

    companion object {
        private const val TOTAL_STEPS = 6
        private const val STEP_LANGUAGE = 0
        private const val STEP_INPUT_SOURCE = 1
        private const val STEP_PERMISSIONS = 2
        private const val STEP_KEY_MODE = 3
        private const val STEP_CUSTOMIZATION = 4
        private const val STEP_AUTO_APPS = 5
    }

    private val prefs by lazy { KeyViewerPreferences.prefs(this) }

    private val touchSetup by lazy {
        TouchAccessibilitySetup(
            activity = this,
            isTouch = { selectedInputSource == KeyViewerPreferences.INPUT_TOUCH && currentStep == STEP_PERMISSIONS },
            refresh = { updateUIForStep() },
            onRequestNotifications = { requestNotificationsSmart() }
        )
    }

    private val permissionHandler = Handler(Looper.getMainLooper())
    private val permissionRefresh = object : Runnable {
        override fun run() {
            if (currentStep == STEP_PERMISSIONS) updateUIForStep()
            permissionHandler.postDelayed(this, 500L)
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KeyViewerPreferences.KEY_ALLOWED_APPS && currentStep == STEP_AUTO_APPS) {
            runOnUiThread { updateAutoAppsSummary() }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
        ) {
            TouchAccessibilitySetup.showNotificationPermissionDialog(this)
        }
        updateUIForStep()
    }

    private lateinit var setupFlipper: ViewFlipper
    private lateinit var tvStepBadge: TextView
    private lateinit var pbProgress: LinearProgressIndicator
    private lateinit var btnSkipHeader: MaterialButton
    private lateinit var btnBack: MaterialButton
    private lateinit var btnNext: MaterialButton

    private lateinit var cardStepTouch: MaterialCardView
    private lateinit var cardStepKeyboard: MaterialCardView
    private lateinit var ivStepTouchCheck: ImageView
    private lateinit var ivStepKeyboardCheck: ImageView
    private lateinit var tvStep3Subtitle: TextView

    private lateinit var tvStep4ModePreview: TextView
    private lateinit var toggleModeRow1: MaterialButtonToggleGroup
    private lateinit var toggleModeRow2: MaterialButtonToggleGroup
    private lateinit var modeButtons: List<Pair<MaterialButton, Int>>

    private lateinit var ivStep5DetailsIcon: ImageView
    private lateinit var tvStep5DetailsTitle: TextView
    private lateinit var tvStep5ModePill: TextView
    private lateinit var btnSetupDetails: MaterialButton
    private lateinit var tvStepSelectedAppsCount: TextView

    private var currentStep = STEP_LANGUAGE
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
        currentStep = savedInstanceState.getInt("SAVED_STEP", STEP_LANGUAGE)
            .coerceIn(0, TOTAL_STEPS - 1)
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

        bindViews()
        applyEdgeToEdgeInsets()

        if (savedInstanceState != null) {
            currentStep = savedInstanceState.getInt("SAVED_STEP", STEP_LANGUAGE)
                .coerceIn(0, TOTAL_STEPS - 1)
            selectedLanguage = savedInstanceState.getString("SAVED_LANG")
            selectedInputSource = savedInstanceState.getString("SAVED_SOURCE")
            selectedKeyMode = savedInstanceState.getInt("SAVED_MODE", KeyViewerPreferences.DEFAULT_KEY_MODE)
        } else {
            selectedLanguage = SupportedLanguages.currentTag(this)
        }

        setupFlipper.displayedChild = currentStep
        setupStepListeners()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (currentStep > STEP_LANGUAGE) {
                    navigateBackStep()
                } else {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        })

        refreshLanguageSelection()
        refreshInputSourceSelection()
        syncKeyModeButtons()
        updateUIForStep()
    }

    private fun bindViews() {
        setupFlipper = findViewById(R.id.setupFlipper)
        tvStepBadge = findViewById(R.id.tvSetupStepBadge)
        pbProgress = findViewById(R.id.pbSetupProgress)
        btnSkipHeader = findViewById(R.id.btnSetupSkip)
        btnBack = findViewById(R.id.btnSetupBack)
        btnNext = findViewById(R.id.btnSetupNext)

        cardStepTouch = findViewById(R.id.cardStepTouch)
        cardStepKeyboard = findViewById(R.id.cardStepKeyboard)
        ivStepTouchCheck = findViewById(R.id.ivStepTouchCheck)
        ivStepKeyboardCheck = findViewById(R.id.ivStepKeyboardCheck)
        tvStep3Subtitle = findViewById(R.id.tvStep3Subtitle)

        tvStep4ModePreview = findViewById(R.id.tvStep4ModePreview)
        toggleModeRow1 = findViewById(R.id.toggleStepKeyModeRow1)
        toggleModeRow2 = findViewById(R.id.toggleStepKeyModeRow2)
        modeButtons = listOf(
            findViewById<MaterialButton>(R.id.btnMode4) to 4,
            findViewById<MaterialButton>(R.id.btnMode6) to 6,
            findViewById<MaterialButton>(R.id.btnMode8) to 8,
            findViewById<MaterialButton>(R.id.btnMode10) to 10,
            findViewById<MaterialButton>(R.id.btnMode12) to 12,
            findViewById<MaterialButton>(R.id.btnMode16) to 16
        )

        ivStep5DetailsIcon = findViewById(R.id.ivStep5DetailsIcon)
        tvStep5DetailsTitle = findViewById(R.id.tvStep5DetailsTitle)
        tvStep5ModePill = findViewById(R.id.tvStep5ModePill)
        btnSetupDetails = findViewById(R.id.btnSetupDetails)
        tvStepSelectedAppsCount = findViewById(R.id.tvStepSelectedAppsCount)
    }

    private fun applyEdgeToEdgeInsets() {
        val header = findViewById<View>(R.id.layoutSetupHeader)
        val headerLeft = header.paddingLeft
        val headerTop = header.paddingTop
        val headerRight = header.paddingRight
        val headerBottom = header.paddingBottom

        val footer = findViewById<View>(R.id.bottomButtonContainer)
        val footerLeft = footer.paddingLeft
        val footerTop = footer.paddingTop
        val footerRight = footer.paddingRight
        val footerBottom = footer.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.setupRoot)) { _, windowInsets ->
            val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
            header.setPadding(headerLeft + bars.left, headerTop + bars.top, headerRight + bars.right, headerBottom)
            footer.setPadding(footerLeft + bars.left, footerTop, footerRight + bars.right, footerBottom + bars.bottom)
            windowInsets
        }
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
                minHeight = dpToPx(54)
                maxLines = 1
                setPadding(dpToPx(18), 0, dpToPx(16), 0)
                cornerRadius = dpToPx(16)
                strokeWidth = dpToPx(1)
                setOnClickListener {
                    selectedLanguage = language.tag
                    refreshLanguageSelection()
                    moveToNextStep()
                    SupportedLanguages.apply(this@SetupActivity, language.tag)
                }
            }
            languageOptions.addView(
                button,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpToPx(54)).apply {
                    bottomMargin = dpToPx(8)
                }
            )
        }

        // Step 2: Input Source
        cardStepTouch.setOnClickListener { selectInputSource(KeyViewerPreferences.INPUT_TOUCH) }
        cardStepKeyboard.setOnClickListener { selectInputSource(KeyViewerPreferences.INPUT_KEYBOARD) }

        // Step 3: Permissions
        findViewById<View>(R.id.btnTouchInfo).setOnClickListener { touchSetup.showDetails(true) }
        findViewById<View>(R.id.btnAccessibilityInfo).setOnClickListener { touchSetup.showDetails(false) }
        findViewById<View>(R.id.btnCheck).setOnClickListener { touchSetup.request() }
        findViewById<View>(R.id.btnAccessibility).setOnClickListener { TouchAccessibilitySetup.openSettings(this) }

        // Step 4: Key Mode
        toggleModeRow1.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressModeToggle) return@addOnButtonCheckedListener
            suppressModeToggle = true
            toggleModeRow2.clearChecked()
            suppressModeToggle = false
            selectedKeyMode = when (checkedId) {
                R.id.btnMode4 -> 4
                R.id.btnMode6 -> 6
                R.id.btnMode8 -> 8
                R.id.btnMode10 -> 10
                else -> selectedKeyMode
            }
            styleKeyModeButtons()
        }

        toggleModeRow2.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressModeToggle) return@addOnButtonCheckedListener
            suppressModeToggle = true
            toggleModeRow1.clearChecked()
            suppressModeToggle = false
            selectedKeyMode = when (checkedId) {
                R.id.btnMode12 -> 12
                R.id.btnMode16 -> 16
                else -> selectedKeyMode
            }
            styleKeyModeButtons()
        }

        // Step 5: Controls & KeyViewer Visual Customization
        btnSetupDetails.setOnClickListener {
            val source = selectedInputSource ?: KeyViewerPreferences.INPUT_TOUCH
            val normalizedMode = KeyViewerPreferences.normalizeKeyMode(selectedKeyMode, source)
            selectedKeyMode = normalizedMode
            prefs.edit()
                .putString(KeyViewerPreferences.KEY_INPUT_SOURCE, source)
                .putInt(KeyViewerPreferences.KEY_MODE, normalizedMode)
                .apply()

            if (source == KeyViewerPreferences.INPUT_TOUCH) {
                HitboxRepository.ensureInitializedForDisplay(this, windowManager, normalizedMode)
                startActivity(Intent(this, HitboxConfigActivity::class.java))
                suppressCrossOrientationTransition()
            } else {
                KeyMappingDialog.show(this, normalizedMode)
            }
        }

        findViewById<View>(R.id.btnSetupKeyViewer).setOnClickListener {
            val source = selectedInputSource ?: KeyViewerPreferences.INPUT_TOUCH
            val normalizedMode = KeyViewerPreferences.normalizeKeyMode(selectedKeyMode, source)
            prefs.edit()
                .putString(KeyViewerPreferences.KEY_INPUT_SOURCE, source)
                .putInt(KeyViewerPreferences.KEY_MODE, normalizedMode)
                .apply()
            startActivity(Intent(this, KeyViewerConfigActivity::class.java))
            suppressCrossOrientationTransition()
        }

        // Step 6: Auto-Start Apps & Finish
        findViewById<View>(R.id.btnStepSelectApps).setOnClickListener { AutoAppsDialog.show(this) }
        findViewById<View>(R.id.tvStepSkipApps).setOnClickListener { finishSetup() }
        btnSkipHeader.setOnClickListener { finishSetup() }

        btnBack.setOnClickListener { navigateBackStep() }
        btnNext.setOnClickListener { handleNextClick() }
    }

    private fun selectInputSource(source: String) {
        selectedInputSource = source
        prefs.edit().putString(KeyViewerPreferences.KEY_INPUT_SOURCE, source).apply()
        refreshInputSourceSelection()
        moveToNextStep()
    }

    private fun navigateBackStep() {
        if (currentStep <= STEP_LANGUAGE) return
        touchSetup.cancel()
        currentStep--
        setupFlipper.setInAnimation(this, android.R.anim.slide_in_left)
        setupFlipper.setOutAnimation(this, android.R.anim.slide_out_right)
        setupFlipper.displayedChild = currentStep
        updateUIForStep()
    }

    private fun handleNextClick() {
        when (currentStep) {
            STEP_LANGUAGE -> {
                if (selectedLanguage == null) {
                    Toast.makeText(this, getString(R.string.setup_toast_select_lang), Toast.LENGTH_SHORT).show()
                } else {
                    moveToNextStep()
                }
            }
            STEP_INPUT_SOURCE -> {
                if (selectedInputSource == null) {
                    Toast.makeText(this, getString(R.string.setup_toast_select_source), Toast.LENGTH_SHORT).show()
                } else {
                    moveToNextStep()
                }
            }
            STEP_PERMISSIONS -> {
                if (requiredPermissionsReady()) {
                    moveToNextStep()
                } else {
                    val msg = if (!TouchRendererService.isReady(this)) {
                        getString(R.string.overlay_accessibility_required)
                    } else {
                        getString(R.string.setup_toast_grant_shizuku)
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                }
            }
            STEP_KEY_MODE -> {
                val source = selectedInputSource ?: KeyViewerPreferences.INPUT_TOUCH
                selectedKeyMode = KeyViewerPreferences.normalizeKeyMode(selectedKeyMode, source)
                prefs.edit().putInt(KeyViewerPreferences.KEY_MODE, selectedKeyMode).apply()
                if (source == KeyViewerPreferences.INPUT_TOUCH) {
                    HitboxRepository.ensureInitializedForDisplay(this, windowManager, selectedKeyMode)
                }
                moveToNextStep()
            }
            STEP_CUSTOMIZATION -> moveToNextStep()
            STEP_AUTO_APPS -> finishSetup()
        }
    }

    private fun requiredPermissionsReady(): Boolean =
        TouchRendererService.isReady(this) &&
            (selectedInputSource != KeyViewerPreferences.INPUT_TOUCH || TouchAccessibilitySetup.hasPermission())

    private fun moveToNextStep() {
        if (currentStep < TOTAL_STEPS - 1) {
            touchSetup.cancel()
            currentStep++
            setupFlipper.setInAnimation(this, R.anim.in_from_right)
            setupFlipper.setOutAnimation(this, R.anim.out_to_left)
            setupFlipper.displayedChild = currentStep
            updateUIForStep()
            if (currentStep == STEP_PERMISSIONS) touchSetup.enterTouchStep()
        }
    }

    private fun updateUIForStep() {
        tvStepBadge.text = getString(R.string.setup_step_counter, currentStep + 1, TOTAL_STEPS)
        pbProgress.setProgressCompat(currentStep + 1, true)
        btnBack.visibility = if (currentStep == STEP_LANGUAGE) View.INVISIBLE else View.VISIBLE
        btnSkipHeader.visibility =
            if (currentStep >= STEP_CUSTOMIZATION) View.VISIBLE else View.INVISIBLE
        btnNext.text = getString(
            if (currentStep == STEP_AUTO_APPS) R.string.setup_btn_finish else R.string.setup_btn_next
        )
        btnNext.isEnabled = currentStep != STEP_PERMISSIONS || requiredPermissionsReady()

        when (currentStep) {
            STEP_PERMISSIONS -> {
                val isTouch = selectedInputSource == KeyViewerPreferences.INPUT_TOUCH
                tvStep3Subtitle.setText(
                    if (isTouch) R.string.setup_step3_shizuku_desc else R.string.setup_step3_accessibility_desc
                )
                touchSetup.updateCards()
            }
            STEP_KEY_MODE -> {
                val tvExtendedLabel = findViewById<TextView>(R.id.tvExtendedModeLabel)
                val isKeyboard = selectedInputSource == KeyViewerPreferences.INPUT_KEYBOARD

                for (i in 0 until toggleModeRow2.childCount) {
                    toggleModeRow2.getChildAt(i).isEnabled = isKeyboard
                }

                if (!isKeyboard) {
                    tvExtendedLabel.setText(R.string.setup_step4_extended_disabled)
                    if (selectedKeyMode > 10) {
                        selectedKeyMode = KeyViewerPreferences.DEFAULT_KEY_MODE
                        syncKeyModeButtons()
                    }
                } else {
                    tvExtendedLabel.setText(R.string.setup_step4_extended_enabled)
                }
                styleKeyModeButtons()
            }
            STEP_CUSTOMIZATION -> {
                val isTouch = selectedInputSource == KeyViewerPreferences.INPUT_TOUCH
                ivStep5DetailsIcon.setImageResource(
                    if (isTouch) R.drawable.ic_touch_app else R.drawable.ic_keyboard
                )
                val actionRes = if (isTouch) R.string.setup_step5_btn_hitbox else R.string.setup_step5_btn_mapping
                tvStep5DetailsTitle.setText(actionRes)
                btnSetupDetails.setText(actionRes)
                tvStep5ModePill.text = getString(R.string.key_mode_format, selectedKeyMode)
            }
            STEP_AUTO_APPS -> updateAutoAppsSummary()
        }
    }

    private fun updateAutoAppsSummary() {
        val count = prefs.getStringSet(KeyViewerPreferences.KEY_ALLOWED_APPS, emptySet()).orEmpty().size
        tvStepSelectedAppsCount.text = if (count > 0) {
            getString(R.string.auto_apps_count, count)
        } else {
            getString(R.string.auto_apps_no_selected)
        }
        tvStepSelectedAppsCount.setTextColor(if (count > 0) 0xFF86EFAC.toInt() else 0xFFD1D5DB.toInt())
    }

    private fun syncKeyModeButtons() {
        suppressModeToggle = true
        toggleModeRow1.clearChecked()
        toggleModeRow2.clearChecked()
        when (selectedKeyMode) {
            4 -> toggleModeRow1.check(R.id.btnMode4)
            6 -> toggleModeRow1.check(R.id.btnMode6)
            8 -> toggleModeRow1.check(R.id.btnMode8)
            10 -> toggleModeRow1.check(R.id.btnMode10)
            12 -> toggleModeRow2.check(R.id.btnMode12)
            16 -> toggleModeRow2.check(R.id.btnMode16)
            else -> {
                selectedKeyMode = KeyViewerPreferences.DEFAULT_KEY_MODE
                toggleModeRow1.check(R.id.btnMode6)
            }
        }
        suppressModeToggle = false
        styleKeyModeButtons()
    }

    private fun styleKeyModeButtons() {
        tvStep4ModePreview.text = getString(R.string.key_mode_format, selectedKeyMode)
        modeButtons.forEach { (btn, mode) ->
            val selected = mode == selectedKeyMode
            val enabled = btn.isEnabled
            btn.backgroundTintList = ColorStateList.valueOf(
                when {
                    selected -> 0xFF4C1D95.toInt()
                    enabled -> 0xFF161620.toInt()
                    else -> 0xFF121218.toInt()
                }
            )
            btn.strokeColor = ColorStateList.valueOf(
                when {
                    selected -> 0xFFA78BFA.toInt()
                    enabled -> 0xFF3E3E52.toInt()
                    else -> 0xFF23232E.toInt()
                }
            )
            btn.setTextColor(
                when {
                    selected -> Color.WHITE
                    enabled -> 0xFFD1D5DB.toInt()
                    else -> 0xFF555566.toInt()
                }
            )
        }
    }

    private fun refreshInputSourceSelection() {
        val touchSelected = selectedInputSource == KeyViewerPreferences.INPUT_TOUCH
        val keyboardSelected = selectedInputSource == KeyViewerPreferences.INPUT_KEYBOARD
        applyInputCardStyle(cardStepTouch, ivStepTouchCheck, touchSelected)
        applyInputCardStyle(cardStepKeyboard, ivStepKeyboardCheck, keyboardSelected)
    }

    private fun applyInputCardStyle(card: MaterialCardView, checkView: ImageView, selected: Boolean) {
        card.setCardBackgroundColor(if (selected) 0xFF231D36.toInt() else 0xFF1B1B24.toInt())
        card.strokeColor = if (selected) 0xFFA78BFA.toInt() else 0xFF2D2D3D.toInt()
        card.strokeWidth = dpToPx(if (selected) 2 else 1)
        checkView.visibility = if (selected) View.VISIBLE else View.INVISIBLE
    }

    private fun refreshLanguageSelection() {
        val selected = selectedLanguage ?: SupportedLanguages.currentTag(this)
        val options = findViewById<LinearLayout>(R.id.languageOptions)
        for (i in 0 until options.childCount) {
            val button = options.getChildAt(i) as MaterialButton
            val active = button.tag == selected
            button.backgroundTintList = ColorStateList.valueOf(
                if (active) 0xFF352C47.toInt() else 0xFF1B1B24.toInt()
            )
            button.strokeColor = ColorStateList.valueOf(
                if (active) 0xFFA78BFA.toInt() else 0xFF2D2D3D.toInt()
            )
            button.setTextColor(Color.WHITE)
            button.setIconResource(if (active) R.drawable.ic_language_check else 0)
            button.iconGravity = MaterialButton.ICON_GRAVITY_END
            button.iconPadding = dpToPx(8)
            button.isSelected = active
        }
    }

    private fun requestNotificationsSmart() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        TouchAccessibilitySetup.handleNotificationPermissionAction(this) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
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
        HitboxRepository.ensureInitializedForDisplay(this, windowManager, mode)

        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    private fun dpToPx(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    override fun onResume() {
        super.onResume()
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        touchSetup.resume()
        updateUIForStep()
        permissionHandler.post(permissionRefresh)
    }

    override fun onPause() {
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        touchSetup.pause()
        permissionHandler.removeCallbacks(permissionRefresh)
        super.onPause()
    }
}
