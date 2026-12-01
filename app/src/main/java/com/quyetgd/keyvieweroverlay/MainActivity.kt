package com.quyetgd.keyvieweroverlay

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Button
import android.widget.Filter
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.SupportedLanguages
import com.quyetgd.keyvieweroverlay.permissions.OverlayAutoStartPolicy
import com.quyetgd.keyvieweroverlay.ui.KeyMappingDialog
import com.quyetgd.keyvieweroverlay.ui.suppressCrossOrientationTransition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        private const val SHIZUKU_ACTION = "moe.shizuku.privileged.api.intent.action.BINDER_RECEIVED"
    }

    private val prefs by lazy { KeyViewerPreferences.prefs(this) }
    private val mainHandler = Handler(Looper.getMainLooper())

    private val touchSetup by lazy {
        TouchAccessibilitySetup(
            activity = this,
            isTouch = { KeyViewerPreferences.getInputSource(prefs) == KeyViewerPreferences.INPUT_TOUCH },
            refresh = { if (::btnAccessibility.isInitialized) refreshPermissionAndOverlayUI() },
            onRequestNotifications = {
                awaitingPermissionGrant = true
                requestNotificationsSmart()
            }
        )
    }

    private lateinit var btnCheck: Button
    private lateinit var cardOverlayHero: MaterialCardView
    private lateinit var dotOverlayState: View
    private lateinit var tvOverlaySubtitle: TextView
    private lateinit var switchOverlay: MaterialSwitch
    private lateinit var btnConfigHitbox: MaterialButton
    private lateinit var btnConfigKeyViewer: Button
    private lateinit var btnSelectApps: Button
    private lateinit var dropdownKeyMode: AutoCompleteTextView
    private lateinit var toggleInputSource: MaterialButtonToggleGroup
    private lateinit var btnSourceTouch: MaterialButton
    private lateinit var btnSourceKeyboard: MaterialButton
    private lateinit var cardShizuku: View
    private lateinit var cardAccessibility: View
    private lateinit var btnAccessibility: Button
    private lateinit var btnToggleLanguage: Button
    private var layoutAccessibilityPrompt: View? = null

    private var suppressOverlaySwitchListener = false
    private var suppressInputSourceListener = false
    private var lastPermissionsReady: Boolean? = null
    private var awaitingPermissionGrant = false
    private var lastSwitchVisualSignature: Long = Long.MIN_VALUE

    private val exportLogLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        contentResolver.openOutputStream(uri)?.use { outputStream ->
                            AppLogger.copyLogTo(applicationContext, outputStream)
                        }
                    }
                    Toast.makeText(this@MainActivity, getString(R.string.log_save_success), Toast.LENGTH_SHORT).show()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, getString(R.string.log_save_error, e.message), Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            awaitingPermissionGrant = true
        } else {
            awaitingPermissionGrant = false
            prefs.edit().putBoolean(KeyViewerPreferences.KEY_OVERLAY_WANTED, false).apply()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
            ) {
                TouchAccessibilitySetup.showNotificationPermissionDialog(this)
            }
        }
        refreshPermissionAndOverlayUI()
    }

    private val shizukuReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == SHIZUKU_ACTION && ::btnAccessibility.isInitialized) {
                refreshPermissionAndOverlayUI()
            }
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread {
            if (!isFinishing && !isDestroyed && ::btnAccessibility.isInitialized) {
                Toast.makeText(this, R.string.shizuku_disconnected, Toast.LENGTH_SHORT).show()
                refreshPermissionAndOverlayUI()
            }
        }
    }

    private val statusSyncRunnable = object : Runnable {
        override fun run() {
            refreshPermissionAndOverlayUI()
            mainHandler.postDelayed(this, 500L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!prefs.getBoolean(KeyViewerPreferences.KEY_FIRST_SETUP_DONE, false)) {
            startActivity(Intent(this, SetupActivity::class.java))
            finish()
            return
        }

        SupportedLanguages.initDefaultIfUnset(this)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)

        KeyViewerPreferences.ensureDefaultsInitialized(this)
        ensureDefaultHitboxesInitialized()

        bindViews()
        setupInsets()
        setupInputSourceToggle()
        setupKeyModeDropdown()
        setupButtons()
        setupOverlaySwitch()
        updateLanguageUI()

        Shizuku.addBinderDeadListener(binderDeadListener)

        handleIncomingIntent(intent)
        checkAndShowCrashDialog()
        GitHubUpdateManager.checkForUpdate(this, manual = false)
    }

    private fun bindViews() {
        btnCheck = findViewById(R.id.btnCheck)
        cardOverlayHero = findViewById(R.id.cardOverlayHero)
        dotOverlayState = findViewById(R.id.dotOverlayState)
        tvOverlaySubtitle = findViewById(R.id.tvOverlaySubtitle)
        switchOverlay = findViewById(R.id.switchOverlay)
        btnConfigHitbox = findViewById(R.id.btnConfigHitbox)
        btnConfigKeyViewer = findViewById(R.id.btnConfigKeyViewer)
        btnSelectApps = findViewById(R.id.btnSelectApps)
        dropdownKeyMode = findViewById(R.id.dropdownKeyMode)
        toggleInputSource = findViewById(R.id.toggleInputSource)
        btnSourceTouch = findViewById(R.id.btnSourceTouch)
        btnSourceKeyboard = findViewById(R.id.btnSourceKeyboard)
        cardShizuku = findViewById(R.id.cardShizuku)
        cardAccessibility = findViewById(R.id.cardAccessibility)
        btnAccessibility = findViewById(R.id.btnAccessibility)
        btnToggleLanguage = findViewById(R.id.btnToggleLanguage)
        layoutAccessibilityPrompt = findViewById(R.id.layoutAccessibilityPrompt)
    }

    private fun setupInsets() {
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
    }

    private fun setupInputSourceToggle() {
        val initialSource = KeyViewerPreferences.getInputSource(prefs)
        suppressInputSourceListener = true
        toggleInputSource.check(
            if (initialSource == KeyViewerPreferences.INPUT_KEYBOARD) R.id.btnSourceKeyboard
            else R.id.btnSourceTouch
        )
        suppressInputSourceListener = false
        styleInputSourceButtons()
        applyInputSourceViews(initialSource)

        toggleInputSource.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked || suppressInputSourceListener) return@addOnButtonCheckedListener
            val newSource = if (checkedId == R.id.btnSourceKeyboard) {
                KeyViewerPreferences.INPUT_KEYBOARD
            } else {
                KeyViewerPreferences.INPUT_TOUCH
            }
            styleInputSourceButtons()
            val currentSource = KeyViewerPreferences.getInputSource(prefs)
            if (newSource == currentSource) return@addOnButtonCheckedListener

            val wasEnabled = switchOverlay.isChecked || OverlayService.isRunning ||
                prefs.getBoolean(KeyViewerPreferences.KEY_OVERLAY_WANTED, false)

            if (newSource == KeyViewerPreferences.INPUT_TOUCH) {
                val rawMode = prefs.getInt(KeyViewerPreferences.KEY_MODE, KeyViewerPreferences.DEFAULT_KEY_MODE)
                if (rawMode > 10) {
                    prefs.edit().putInt(KeyViewerPreferences.KEY_MODE, 10).apply()
                    Toast.makeText(this, getString(R.string.toast_force_10k_touch, rawMode), Toast.LENGTH_LONG).show()
                }
            }

            touchSetup.cancel()
            prefs.edit()
                .putString(KeyViewerPreferences.KEY_INPUT_SOURCE, newSource)
                .putBoolean(KeyViewerPreferences.KEY_OVERLAY_WANTED, wasEnabled)
                .apply()

            setupKeyModeDropdown()
            applyInputSourceViews(newSource)

            if (allOverlayPermissionsReady() && (wasEnabled || OverlayService.isRunning)) {
                if (OverlayService.isRunning) {
                    KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_UPDATE_CONFIG)
                } else {
                    startOverlayService()
                }
                setOverlaySwitchChecked(true)
            } else {
                if (OverlayService.isRunning) {
                    stopService(Intent(this, OverlayService::class.java))
                }
                setOverlaySwitchChecked(false)
            }
            refreshPermissionAndOverlayUI()
        }
    }

    private fun styleInputSourceButtons() {
        val checkedId = toggleInputSource.checkedButtonId
        listOf(btnSourceTouch, btnSourceKeyboard).forEach { btn ->
            val selected = btn.id == checkedId
            btn.backgroundTintList = ColorStateList.valueOf(
                if (selected) 0xFF4C1D95.toInt() else 0xFF161620.toInt()
            )
            btn.strokeColor = ColorStateList.valueOf(
                if (selected) 0xFFA78BFA.toInt() else 0xFF3E3E52.toInt()
            )
            val tintColor = if (selected) Color.WHITE else 0xFF9CA3AF.toInt()
            btn.setTextColor(tintColor)
            btn.iconTint = ColorStateList.valueOf(tintColor)
        }
    }

    private fun applyInputSourceViews(source: String) {
        val isKeyboard = source == KeyViewerPreferences.INPUT_KEYBOARD
        cardShizuku.visibility = if (isKeyboard) View.GONE else View.VISIBLE
        cardAccessibility.visibility = View.VISIBLE
        btnConfigHitbox.setIconResource(if (isKeyboard) R.drawable.ic_keyboard else R.drawable.ic_touch_app)
        btnConfigHitbox.text = getString(if (isKeyboard) R.string.main_btn_mapping else R.string.config_hitbox)
    }

    private fun setupButtons() {
        findViewById<Button>(R.id.btnTouchInfo).setOnClickListener { touchSetup.showDetails(true) }
        findViewById<Button>(R.id.btnAccessibilityInfo).setOnClickListener { touchSetup.showDetails(false) }

        btnAccessibility.setOnClickListener {
            awaitingPermissionGrant = true
            TouchAccessibilitySetup.openSettings(this)
        }
        btnCheck.setOnClickListener {
            awaitingPermissionGrant = true
            touchSetup.request()
            refreshPermissionAndOverlayUI()
        }

        findViewById<ImageButton>(R.id.btnExportLog).setOnClickListener {
            AppLogger.log(this, getString(R.string.log_msg_export))
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            exportLogLauncher.launch("KeyViewer_Log_$timestamp.txt")
        }

        findViewById<ImageButton>(R.id.btnManualCheckUpdate).setOnClickListener {
            Toast.makeText(this, getString(R.string.update_check_manual), Toast.LENGTH_SHORT).show()
            GitHubUpdateManager.checkForUpdate(this, manual = true)
        }

        btnConfigHitbox.setOnClickListener {
            val source = KeyViewerPreferences.getInputSource(prefs)
            if (source == KeyViewerPreferences.INPUT_KEYBOARD) {
                KeyMappingDialog.show(this, KeyViewerPreferences.getKeyMode(prefs))
            } else {
                pauseOverlayForConfig()
                startActivity(Intent(this, HitboxConfigActivity::class.java))
                suppressCrossOrientationTransition()
            }
        }

        btnConfigKeyViewer.setOnClickListener {
            pauseOverlayForConfig()
            startActivity(Intent(this, KeyViewerConfigActivity::class.java))
            suppressCrossOrientationTransition()
        }

        btnSelectApps.setOnClickListener { AutoAppsDialog.show(this) }

        findViewById<Button>(R.id.btnAgreeAccessibility)?.setOnClickListener {
            awaitingPermissionGrant = true
            TouchAccessibilitySetup.openSettings(this)
            layoutAccessibilityPrompt?.visibility = View.GONE
        }
        findViewById<Button>(R.id.btnCancelAccessibility)?.setOnClickListener {
            layoutAccessibilityPrompt?.visibility = View.GONE
        }

        btnToggleLanguage.setOnClickListener {
            val options = SupportedLanguages.all.map { it.label }.toTypedArray()
            val selected = SupportedLanguages.all.indexOfFirst { it.tag == SupportedLanguages.currentTag(this) }
                .coerceAtLeast(0)
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.select_language)
                .setSingleChoiceItems(options, selected) { dialog, which ->
                    SupportedLanguages.apply(this, SupportedLanguages.all[which].tag)
                    updateLanguageUI()
                    if (OverlayService.isRunning) {
                        KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_UPDATE_CONFIG)
                    }
                    dialog.dismiss()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun setupOverlaySwitch() {
        switchOverlay.setOnCheckedChangeListener { _, isChecked ->
            if (suppressOverlaySwitchListener) return@setOnCheckedChangeListener
            if (isChecked) {
                prefs.edit().putBoolean(KeyViewerPreferences.KEY_OVERLAY_WANTED, true).apply()
                if (!allOverlayPermissionsReady()) {
                    awaitingPermissionGrant = true
                    setOverlaySwitchChecked(false)
                    requestMissingOverlayPermission()
                    return@setOnCheckedChangeListener
                }
                awaitingPermissionGrant = false
                startOverlayService()
            } else {
                awaitingPermissionGrant = false
                prefs.edit()
                    .putBoolean(KeyViewerPreferences.KEY_OVERLAY_WANTED, false)
                    .putBoolean(KeyViewerPreferences.KEY_RESTORE_AFTER_CONFIG, false)
                    .apply()
                stopService(Intent(this, OverlayService::class.java))
            }
            syncSwitchVisualState()
        }
        cardOverlayHero.setOnClickListener {
            if (switchOverlay.isEnabled) {
                switchOverlay.toggle()
            } else {
                awaitingPermissionGrant = true
                requestMissingOverlayPermission()
            }
        }
        syncSwitchVisualState()
    }

    private fun setOverlaySwitchChecked(checked: Boolean) {
        suppressOverlaySwitchListener = true
        switchOverlay.isChecked = checked
        suppressOverlaySwitchListener = false
    }

    private fun syncSwitchVisualState() {
        val running = OverlayService.isRunning
        val ready = allOverlayPermissionsReady()
        if (switchOverlay.isChecked != running) {
            setOverlaySwitchChecked(running)
        }
        val enabled = running || ready
        switchOverlay.isEnabled = enabled

        val hintRes = if (!running && !ready) missingPermissionHintRes() else 0
        val signature = ((if (running) 1L else 0L) shl 32) or
            ((if (ready) 1L else 0L) shl 33) or
            ((if (enabled) 1L else 0L) shl 34) or
            (hintRes.toLong() and 0xFFFFFFFFL)
        if (signature == lastSwitchVisualSignature) return
        lastSwitchVisualSignature = signature

        when {
            running -> {
                cardOverlayHero.setCardBackgroundColor(0xFF172529.toInt())
                cardOverlayHero.strokeColor = 0x882DD4BF.toInt()
                dotOverlayState.backgroundTintList = ColorStateList.valueOf(0xFF2DD4BF.toInt())
                tvOverlaySubtitle.setText(R.string.overlay_use_notification)
                tvOverlaySubtitle.setTextColor(0xFF86EFAC.toInt())
            }
            ready -> {
                cardOverlayHero.setCardBackgroundColor(0xFF1D1B2A.toInt())
                cardOverlayHero.strokeColor = 0x668B5CF6.toInt()
                dotOverlayState.backgroundTintList = ColorStateList.valueOf(0xFFA78BFA.toInt())
                tvOverlaySubtitle.setText(R.string.overlay_start_hint)
                tvOverlaySubtitle.setTextColor(0xFFD1D5DB.toInt())
            }
            else -> {
                cardOverlayHero.setCardBackgroundColor(0xFF211C1B.toInt())
                cardOverlayHero.strokeColor = 0x55F59E0B.toInt()
                dotOverlayState.backgroundTintList = ColorStateList.valueOf(0xFFFFD54F.toInt())
                tvOverlaySubtitle.setText(hintRes)
                tvOverlaySubtitle.setTextColor(0xFFFFE082.toInt())
            }
        }
    }

    private fun missingPermissionHintRes(): Int {
        if (!TouchRendererService.isReady(this)) return R.string.overlay_accessibility_required
        if (KeyViewerPreferences.getInputSource(prefs) == KeyViewerPreferences.INPUT_TOUCH &&
            !TouchAccessibilitySetup.hasPermission()
        ) {
            return R.string.permission_shizuku_required
        }
        if (!TouchAccessibilitySetup.isNotificationPermissionGranted(this)) {
            return R.string.permission_notifications_title
        }
        return R.string.overlay_start_hint
    }

    private fun setupKeyModeDropdown() {
        val inputSource = KeyViewerPreferences.getInputSource(prefs)
        val modeNumbers = if (inputSource == KeyViewerPreferences.INPUT_KEYBOARD) {
            KeyViewerPreferences.ALL_KEY_MODES
        } else {
            KeyViewerPreferences.TOUCH_KEY_MODES
        }
        val modeLabels = modeNumbers.map { getString(R.string.key_mode_format, it) }.toTypedArray()

        val noFilterAdapter = object : ArrayAdapter<String>(this, android.R.layout.simple_dropdown_item_1line, modeLabels) {
            override fun getFilter(): Filter = object : Filter() {
                override fun performFiltering(constraint: CharSequence?) = FilterResults().apply {
                    values = modeLabels
                    count = modeLabels.size
                }
                override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                    notifyDataSetChanged()
                }
            }
        }

        dropdownKeyMode.setAdapter(noFilterAdapter)
        val currentMode = KeyViewerPreferences.getKeyMode(prefs)
        dropdownKeyMode.post {
            dropdownKeyMode.setText(getString(R.string.key_mode_format, currentMode), false)
        }

        dropdownKeyMode.setOnItemClickListener { _, _, position, _ ->
            val modeNumber = modeNumbers.getOrElse(position) { KeyViewerPreferences.DEFAULT_KEY_MODE }
            val selectedLabel = modeLabels.getOrElse(position) { getString(R.string.key_mode_format, modeNumber) }
            prefs.edit().putInt(KeyViewerPreferences.KEY_MODE, modeNumber).apply()

            KeyViewerPreferences.sendOverlayBroadcast(this, KeyViewerPreferences.ACTION_UPDATE_CONFIG)
            val toastMsg = if (OverlayService.isRunning) {
                getString(R.string.main_toast_restarted, selectedLabel)
            } else {
                getString(R.string.main_toast_saved_mode, selectedLabel)
            }
            Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show()
        }
    }

    private fun ensureDefaultHitboxesInitialized() {
        HitboxRepository.ensureInitializedForDisplay(
            context = this,
            windowManager = windowManager,
            keyMode = KeyViewerPreferences.getKeyMode(prefs)
        )
    }

    private fun refreshPermissionAndOverlayUI() {
        if (!::btnAccessibility.isInitialized) return
        val readyNow = allOverlayPermissionsReady()
        if (!readyNow && OverlayService.isRunning) {
            stopService(Intent(this, OverlayService::class.java))
        }

        val overlayWantedPref = if (prefs.contains(KeyViewerPreferences.KEY_OVERLAY_WANTED)) {
            prefs.getBoolean(KeyViewerPreferences.KEY_OVERLAY_WANTED, false)
        } else {
            null
        }
        val restoreAfterConfig = prefs.getBoolean(KeyViewerPreferences.KEY_RESTORE_AFTER_CONFIG, false)

        if (OverlayAutoStartPolicy.shouldAutoEnableMainSwitch(
                permissionsReadyNow = readyNow,
                wasPermissionsReady = lastPermissionsReady,
                awaitingPermissionGrant = awaitingPermissionGrant,
                overlayWantedPref = overlayWantedPref,
                restoreAfterConfig = restoreAfterConfig,
                isServiceRunning = OverlayService.isRunning
            )
        ) {
            awaitingPermissionGrant = false
            prefs.edit()
                .putBoolean(KeyViewerPreferences.KEY_OVERLAY_WANTED, true)
                .putBoolean(KeyViewerPreferences.KEY_RESTORE_AFTER_CONFIG, false)
                .apply()
            mainHandler.removeCallbacks(restoreOverlayRunnable)
            if (restoreAfterConfig) {
                // Allow display transition from landscape config back to portrait to settle first.
                setOverlaySwitchChecked(true)
                mainHandler.postDelayed(restoreOverlayRunnable, 200L)
            } else {
                startOverlayService()
            }
        } else if (restoreAfterConfig) {
            prefs.edit().putBoolean(KeyViewerPreferences.KEY_RESTORE_AFTER_CONFIG, false).apply()
        }

        lastPermissionsReady = readyNow
        touchSetup.updateCards()
        syncSwitchVisualState()
    }

    private fun startOverlayService() {
        if (!allOverlayPermissionsReady()) return
        val intent = Intent(this, OverlayService::class.java).apply {
            action = OverlayService.ACTION_START_FOREGROUND
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        setOverlaySwitchChecked(true)
    }

    private fun allOverlayPermissionsReady(): Boolean {
        val inputSource = KeyViewerPreferences.getInputSource(prefs)
        val inputReady = inputSource != KeyViewerPreferences.INPUT_TOUCH || TouchAccessibilitySetup.hasPermission()
        return TouchRendererService.isReady(this) &&
            inputReady &&
            TouchAccessibilitySetup.isNotificationPermissionGranted(this)
    }

    private fun requestMissingOverlayPermission() {
        awaitingPermissionGrant = true
        if (!TouchRendererService.isReady(this)) {
            Toast.makeText(this, getString(R.string.overlay_accessibility_required), Toast.LENGTH_LONG).show()
            TouchAccessibilitySetup.openSettings(this)
        } else if (KeyViewerPreferences.getInputSource(prefs) == KeyViewerPreferences.INPUT_TOUCH &&
            !TouchAccessibilitySetup.hasPermission()
        ) {
            touchSetup.request()
        } else if (!TouchAccessibilitySetup.isNotificationPermissionGranted(this)) {
            requestNotificationsSmart()
        }
    }

    private fun requestNotificationsSmart() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        TouchAccessibilitySetup.handleNotificationPermissionAction(this) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun pauseOverlayForConfig() {
        val wasEnabled = switchOverlay.isChecked || OverlayService.isRunning
        prefs.edit().putBoolean(KeyViewerPreferences.KEY_RESTORE_AFTER_CONFIG, wasEnabled).apply()
        setOverlaySwitchChecked(false)
        stopService(Intent(this, OverlayService::class.java))
    }

    private val restoreOverlayRunnable = Runnable {
        if (!isFinishing && !isDestroyed &&
            prefs.getBoolean(KeyViewerPreferences.KEY_OVERLAY_WANTED, false) &&
            allOverlayPermissionsReady() &&
            !OverlayService.isRunning
        ) {
            startOverlayService()
            syncSwitchVisualState()
        }
    }

    private fun updateLanguageUI() {
        val language = SupportedLanguages.all.firstOrNull { it.tag == SupportedLanguages.currentTag(this) }
        btnToggleLanguage.text = language?.label ?: getString(R.string.select_language)
        btnToggleLanguage.contentDescription =
            "${getString(R.string.select_language)}: ${language?.displayName.orEmpty()}"
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
        checkAndShowCrashDialog()
    }

    private fun checkAndShowCrashDialog() {
        val crashPref = getSharedPreferences(KeyViewerPreferences.PREFS_CRASH, Context.MODE_PRIVATE)
        val crashLog = crashPref.getString(KeyViewerPreferences.KEY_CRASH_LOG, null)
        if (crashLog.isNullOrEmpty()) return

        val displayLog = if (crashLog.length > 500) {
            crashLog.substring(0, 500) + getString(R.string.main_crash_log_truncated)
        } else {
            crashLog
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.crash_dialog_title))
            .setMessage(displayLog)
            .setPositiveButton(getString(R.string.crash_copy_code)) { _, _ ->
                try {
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("KeyViewer Crash Log", crashLog))
                    Toast.makeText(this, getString(R.string.toast_copied), Toast.LENGTH_SHORT).show()
                } catch (_: Exception) {
                    Toast.makeText(this, R.string.main_copy_log_error, Toast.LENGTH_SHORT).show()
                } finally {
                    crashPref.edit().remove(KeyViewerPreferences.KEY_CRASH_LOG).apply()
                }
            }
            .setNegativeButton(getString(R.string.crash_ignore)) { _, _ ->
                crashPref.edit().remove(KeyViewerPreferences.KEY_CRASH_LOG).apply()
            }
            .setCancelable(false)
            .show()
    }

    private fun handleIncomingIntent(currentIntent: Intent?) {
        if (currentIntent?.getBooleanExtra("EXTRA_SHOW_ACC_PROMPT", false) == true) {
            currentIntent.removeExtra("EXTRA_SHOW_ACC_PROMPT")
            layoutAccessibilityPrompt?.visibility = View.VISIBLE
            try {
                @Suppress("DEPRECATION")
                sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
            } catch (_: Exception) {
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(SHIZUKU_ACTION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(shizukuReceiver, filter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(shizukuReceiver, filter)
        }
    }

    override fun onResume() {
        super.onResume()
        if (!::switchOverlay.isInitialized) return
        AppState.isAppVisible = true
        OverlayService.instance?.onAppVisibilityChanged()
        touchSetup.resume()
        mainHandler.removeCallbacks(statusSyncRunnable)
        mainHandler.post(statusSyncRunnable)
    }

    override fun onPause() {
        super.onPause()
        touchSetup.pause()
        AppState.isAppVisible = false
        OverlayService.instance?.onAppVisibilityChanged()
        mainHandler.removeCallbacks(restoreOverlayRunnable)
        mainHandler.removeCallbacks(statusSyncRunnable)
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(shizukuReceiver)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Shizuku.removeBinderDeadListener(binderDeadListener)
    }
}
