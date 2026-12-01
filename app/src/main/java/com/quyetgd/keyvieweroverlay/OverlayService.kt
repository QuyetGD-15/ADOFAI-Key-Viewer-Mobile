package com.quyetgd.keyvieweroverlay

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.Surface
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.KeyViewerSettings
import com.quyetgd.keyvieweroverlay.data.SupportedLanguages
import com.quyetgd.keyvieweroverlay.data.UwuViewerSettings
import com.quyetgd.keyvieweroverlay.input.ForegroundAppMonitor
import com.quyetgd.keyvieweroverlay.input.HitboxLaneMapper
import com.quyetgd.keyvieweroverlay.input.KpsTracker
import com.quyetgd.keyvieweroverlay.input.TouchCaptureManager
import com.quyetgd.keyvieweroverlay.overlay.KeyViewerRenderer
import com.quyetgd.keyvieweroverlay.uwu.UwUKeyViewerView
import rikka.shizuku.Shizuku
import java.lang.ref.WeakReference

class OverlayService : Service() {

    private class PrimitiveLongQueue(initialCapacity: Int = 16) {
        private var buffer = LongArray(initialCapacity)
        private var head = 0
        private var tail = 0
        private var count = 0

        fun addLast(value: Long) {
            synchronized(this) {
                if (count == buffer.size) {
                    val newBuf = LongArray(buffer.size * 2)
                    val firstPart = buffer.size - head
                    System.arraycopy(buffer, head, newBuf, 0, firstPart)
                    if (head > 0) {
                        System.arraycopy(buffer, 0, newBuf, firstPart, head)
                    }
                    buffer = newBuf
                    head = 0
                    tail = count
                }
                buffer[tail] = value
                tail = (tail + 1) and (buffer.size - 1)
                count++
            }
        }

        fun pollFirstOrNow(): Long {
            val v = synchronized(this) {
                if (count == 0) 0L else {
                    val item = buffer[head]
                    head = (head + 1) and (buffer.size - 1)
                    count--
                    item
                }
            }
            return if (v == 0L) SystemClock.uptimeMillis() else v
        }
    }

    companion object {
        @Volatile var isRunning = false
            private set
        private var instanceRef: WeakReference<OverlayService>? = null
        val instance: OverlayService? get() = instanceRef?.get()

        const val ACTION_START_FOREGROUND = "com.quyetgd.keyvieweroverlay.ACTION_START_FOREGROUND"
        const val ACTION_TOGGLE_KEY_VIEWER = "com.quyetgd.keyvieweroverlay.ACTION_TOGGLE_KEY_VIEWER"
        const val ACTION_TOGGLE_TOUCHES = "com.quyetgd.keyvieweroverlay.ACTION_TOGGLE_TOUCHES"
        const val ACTION_OPEN_APP = "com.quyetgd.keyvieweroverlay.ACTION_OPEN_APP"

        const val ACTION_START_EDIT = KeyViewerPreferences.ACTION_START_EDIT
        const val ACTION_STOP_EDIT = KeyViewerPreferences.ACTION_STOP_EDIT
        const val ACTION_UPDATE_CONFIG = KeyViewerPreferences.ACTION_UPDATE_CONFIG
        const val ACTION_VISIBILITY = KeyViewerPreferences.ACTION_VISIBILITY
        const val CHANNEL_ID = "overlay_service_channel"
        const val NOTIFICATION_ID = 1
        private const val TAG = "OverlayService"
    }

    private lateinit var windowManager: WindowManager
    private lateinit var displayManager: DisplayManager
    private lateinit var sharedPrefs: SharedPreferences
    private lateinit var hitboxPrefs: SharedPreferences

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var wrapper: FrameLayout
    private lateinit var viewerContainer: View
    private lateinit var uwuView: UwUKeyViewerView
    private lateinit var viewerParams: WindowManager.LayoutParams
    private lateinit var renderer: KeyViewerRenderer

    private var currentInputSource = KeyViewerPreferences.INPUT_TOUCH
    private var keyMode = KeyViewerPreferences.DEFAULT_KEY_MODE
    private var settings = KeyViewerSettings()
    private var uwuSettings = UwuViewerSettings()

    @Volatile private var isOverlayShowing = false
    @Volatile private var isKeyViewerOn = false
    @Volatile private var isShowTouchesOn = false

    private var isManualOverride = false
    private var lastForegroundApp = ""
    private var lastIsLandscape = false
    private var lastObservedAppVisible = false
    private var allowedAppsCache: Set<String> = emptySet()

    private val touchStateLock = Any()
    private val realMetrics = DisplayMetrics()
    private val screenLocationTmp = IntArray(2)
    private var absMaxScreenDim = 0f
    private var absMinScreenDim = 0f
    private var cachedPhysWidth = 0f
    private var cachedPhysHeight = 0f
    private var cachedOffsetX = 0f
    private var cachedOffsetY = 0f
    @Volatile private var currentHardwareRotation = Surface.ROTATION_0

    private var laneOccupants = IntArray(0)
    private var hitboxLeft = FloatArray(0)
    private var hitboxRight = FloatArray(0)
    private var hitboxTop = FloatArray(0)
    private var hitboxBottom = FloatArray(0)
    private var hitboxCentersX = FloatArray(0)
    private var hitboxCentersY = FloatArray(0)
    private var autoHitboxEnabled = false
    private var autoHitboxDividerFraction = HitboxRepository.DEFAULT_AUTO_DIVIDER
    private var hadActiveTouchIndicator = false

    private var keyCounters = IntArray(0)
    private var keyDownRunnables: Array<Runnable> = emptyArray()
    private var keyUpRunnables: Array<Runnable> = emptyArray()
    private var queuedKeyDownTimes: Array<PrimitiveLongQueue> = emptyArray()
    private var queuedKeyUpTimes: Array<PrimitiveLongQueue> = emptyArray()

    private lateinit var kpsTracker: KpsTracker
    private val kpsSnapshotOut = IntArray(2)
    private var lastRenderedKps = -1
    private var lastRenderedTotal = -1

    private lateinit var touchCapture: TouchCaptureManager
    private lateinit var appMonitor: ForegroundAppMonitor

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(SupportedLanguages.wrapServiceContext(newBase))
    }

    private fun localizedContext(): Context = SupportedLanguages.wrapServiceContext(this)

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (!isRunning) return
            try {
                @Suppress("DEPRECATION")
                val newRotation = windowManager.defaultDisplay.rotation
                if (newRotation != currentHardwareRotation) {
                    currentHardwareRotation = newRotation
                    updateDisplayMetricsCache()
                    if (isLandscape() && isKeyViewerOn && isOverlayShowing && wrapper.parent != null) {
                        updateAccessibilityOverlayLayout()
                    } else if (!isLandscape() && isKeyViewerOn) {
                        isKeyViewerOn = false
                        hideOverlay()
                        if (isShowTouchesOn) {
                            isShowTouchesOn = false
                            clearTouchIndicator()
                            syncTouchCaptureState()
                        }
                        updateNotification()
                    } else if (isLandscape() && !isManualOverride && allowedAppsCache.isNotEmpty() && lastForegroundApp.isNotEmpty()) {
                        handleObservedForegroundApp(lastForegroundApp)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    private val shizukuBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        if (isRunning) syncTouchCaptureState()
    }

    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener {
        touchCapture.stop(resetServiceCache = true)
    }

    private val retryOverlayRunnable = Runnable {
        if (isRunning && isKeyViewerOn && !isOverlayShowing) {
            tryShowOverlay(showFeedbackToasts = false)
        }
    }

    private val kpsUpdateRunnable = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            val hasActive = kpsTracker.fillSnapshot(now, kpsSnapshotOut)
            renderKpsTotalIfChanged(kpsSnapshotOut[0], kpsSnapshotOut[1])
            if (hasActive) {
                mainHandler.postDelayed(this, 100L)
            }
        }
    }

    private val kpsUiUpdateRunnable = Runnable {
        if (!::renderer.isInitialized) return@Runnable
        renderer.updateKpsAndTotal(lastRenderedKps, lastRenderedTotal)
    }

    private val allowedAppsPrefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KeyViewerPreferences.KEY_ALLOWED_APPS) {
            mainHandler.post {
                if (!isRunning) return@post
                refreshAllowedAppsPolicy(forcePollIfUnchanged = false)
            }
        }
    }

    private val configReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_STOP_EDIT -> {
                    mainHandler.post {
                        reloadSettingsAndApply()
                        loadHitboxesFromPrefs()
                    }
                }
                ACTION_UPDATE_CONFIG -> {
                    mainHandler.post { handleConfigUpdate() }
                }
                ACTION_VISIBILITY -> {
                    val isVisible = intent.getBooleanExtra("isVisible", true)
                    mainHandler.post {
                        if (::wrapper.isInitialized) {
                            wrapper.visibility = if (isVisible) View.VISIBLE else View.GONE
                            if (isVisible) wrapper.post { updateDisplayMetricsCache() }
                        }
                    }
                }
                KeyViewerPreferences.ACTION_RESET_TOTAL -> {
                    mainHandler.post { resetCounters() }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        AppLogger.i(this, TAG, "=== Starting OverlayService ===")
        isRunning = true
        instanceRef = WeakReference(this)

        createNotificationChannel()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        sharedPrefs = KeyViewerPreferences.prefs(this)
        hitboxPrefs = HitboxRepository.prefs(this)

        KeyViewerPreferences.ensureDefaultsInitialized(this)
        currentInputSource = KeyViewerPreferences.getInputSource(sharedPrefs)
        keyMode = KeyViewerPreferences.getKeyMode(sharedPrefs)
        settings = KeyViewerPreferences.readSettings(sharedPrefs, keyMode)
        uwuSettings = KeyViewerPreferences.readUwuSettings(sharedPrefs)
        kpsTracker = KpsTracker(sharedPrefs.getInt(KeyViewerPreferences.KEY_TOTAL_CLICKS, 0))

        touchCapture = TouchCaptureManager(this, mainHandler, object : TouchCaptureManager.Listener {
            override fun onSyncFrame(
                slots: Array<TouchSlotState>,
                minX: Float,
                maxX: Float,
                minY: Float,
                maxY: Float
            ) {
                processSyncFrame(slots, minX, maxX, minY, maxY)
            }

            override fun onCaptureReset() {
                releaseActiveTouchSlots()
            }
        })

        appMonitor = ForegroundAppMonitor(this, mainHandler) { pkg ->
            handleObservedForegroundApp(pkg)
        }

        initOverlayViews()
        reinitializeModeState(preserveOldCounts = false)
        updateDisplayMetricsCache()
        loadHitboxesFromPrefs()
        renderKpsTotalIfChanged(0, kpsTracker.currentTotal(), force = true)

        val filter = IntentFilter().apply {
            addAction(ACTION_START_EDIT)
            addAction(ACTION_STOP_EDIT)
            addAction(ACTION_UPDATE_CONFIG)
            addAction(ACTION_VISIBILITY)
            addAction(KeyViewerPreferences.ACTION_RESET_TOTAL)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(configReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(configReceiver, filter)
        }

        displayManager.registerDisplayListener(displayListener, mainHandler)
        Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener)
        Shizuku.addBinderDeadListener(shizukuBinderDeadListener)
        sharedPrefs.registerOnSharedPreferenceChangeListener(allowedAppsPrefListener)

        reloadAllowedAppsCache()
        syncAppMonitorState()
        updateNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_FOREGROUND -> {
                updateNotification()
            }
            ACTION_TOGGLE_KEY_VIEWER -> {
                isManualOverride = true
                if (isKeyViewerOn) {
                    isKeyViewerOn = false
                    hideOverlay()
                } else if (tryShowOverlay(showFeedbackToasts = true)) {
                    isKeyViewerOn = true
                }
                updateNotification()
            }
            ACTION_TOGGLE_TOUCHES -> {
                if (currentInputSource == KeyViewerPreferences.INPUT_TOUCH) {
                    isShowTouchesOn = if (isShowTouchesOn) {
                        clearTouchIndicator()
                        false
                    } else {
                        SharedTouchData.invalidateCallback != null
                    }
                    syncTouchCaptureState()
                    updateNotification()
                }
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) {
            if (isKeyViewerOn) {
                isKeyViewerOn = false
                hideOverlay()
            }
            if (isShowTouchesOn) {
                isShowTouchesOn = false
                clearTouchIndicator()
                syncTouchCaptureState()
            }
            updateNotification()
        }
        updateDisplayMetricsCache()
        if (isOverlayShowing && wrapper.parent != null) {
            wrapper.post { updateDisplayMetricsCache() }
            updateAccessibilityOverlayLayout()
        }
        if (!isManualOverride && allowedAppsCache.isNotEmpty()) {
            if (lastForegroundApp.isNotEmpty()) {
                handleObservedForegroundApp(lastForegroundApp)
            }
            if (newConfig.orientation == Configuration.ORIENTATION_LANDSCAPE && !isKeyViewerOn) {
                appMonitor.forcePoll()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        AppLogger.i(this, TAG, "=== Destroying OverlayService ===")
        val savedTotal = kpsTracker.stop()
        KeyViewerPreferences.saveCounters(sharedPrefs, keyMode, savedTotal, keyCounters)

        isRunning = false
        instanceRef = null
        isKeyViewerOn = false
        isOverlayShowing = false
        isShowTouchesOn = false

        mainHandler.removeCallbacksAndMessages(null)
        appMonitor.shutdown()
        try { sharedPrefs.unregisterOnSharedPreferenceChangeListener(allowedAppsPrefListener) } catch (_: Exception) {}
        try { displayManager.unregisterDisplayListener(displayListener) } catch (_: Exception) {}
        Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener)
        Shizuku.removeBinderDeadListener(shizukuBinderDeadListener)
        touchCapture.stop(resetServiceCache = true)
        try { unregisterReceiver(configReceiver) } catch (_: Exception) {}

        if (::wrapper.isInitialized) {
            TouchRendererService.connectedInstance?.removeKeyViewer(wrapper)
        }
        if (::uwuView.isInitialized) {
            uwuView.release()
        }
        if (::renderer.isInitialized) {
            renderer.release()
        }
    }

    fun onAccessibilityHostConnected() {
        if (!isRunning || !::wrapper.isInitialized) return
        if (!isManualOverride) {
            lastForegroundApp = ""
            appMonitor.resetKnownApp()
            appMonitor.forcePoll()
        }
        if (isKeyViewerOn) {
            tryShowOverlay(showFeedbackToasts = false)
        }
        updateNotification()
    }

    fun onAccessibilityHostDisconnected() {
        isOverlayShowing = false
        isShowTouchesOn = false
        clearTouchIndicator()
        releaseAllActiveKeys()
        syncTouchCaptureState()
        if (isKeyViewerOn) {
            mainHandler.removeCallbacks(retryOverlayRunnable)
            mainHandler.postDelayed(retryOverlayRunnable, 500L)
        }
        updateNotification()
    }

    fun triggerKeyPressFromKeyboard(lane: Int, isDown: Boolean, eventTime: Long) {
        if (!isRunning || currentInputSource != KeyViewerPreferences.INPUT_KEYBOARD) return
        if (!isOverlayShowing || lane !in 0 until keyMode) return

        if (Looper.myLooper() == Looper.getMainLooper()) {
            executeKeyboardKeyPress(lane, isDown, eventTime)
        } else {
            mainHandler.post { executeKeyboardKeyPress(lane, isDown, eventTime) }
        }
    }

    private fun executeKeyboardKeyPress(lane: Int, isDown: Boolean, eventTime: Long) {
        if (!isRunning || !isOverlayShowing || lane !in 0 until keyMode) return
        if (isDown) {
            queuedKeyDownTimes[lane].addLast(eventTime)
            laneOccupants[lane]++
            keyDownRunnables[lane].run()
            recordClickAt(SystemClock.uptimeMillis())
        } else {
            laneOccupants[lane] = (laneOccupants[lane] - 1).coerceAtLeast(0)
            if (laneOccupants[lane] == 0) {
                queuedKeyUpTimes[lane].addLast(eventTime)
                keyUpRunnables[lane].run()
            }
        }
    }

    private fun initOverlayViews() {
        wrapper = FrameLayout(this).apply {
            visibility = View.VISIBLE
            setBackgroundColor(Color.TRANSPARENT)
        }
        uwuView = UwUKeyViewerView(this).apply {
            pivotX = 0f
            pivotY = 0f
            visibility = View.GONE
        }
        wrapper.addView(
            uwuView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT
            )
        )
        viewerContainer = LayoutInflater.from(this).inflate(R.layout.overlay_view, wrapper, false).apply {
            setBackgroundColor(Color.TRANSPARENT)
            pivotX = 0f
            pivotY = 0f
        }
        wrapper.addView(viewerContainer)
        renderer = KeyViewerRenderer(
            context = this,
            rootView = viewerContainer,
            trailView = viewerContainer.findViewById(R.id.keyTrailView),
            workspace = viewerContainer.findViewById(R.id.keysWorkspace)
        )

        viewerParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSPARENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun reinitializeModeState(preserveOldCounts: Boolean, oldKeyMode: Int = keyMode) {
        if (preserveOldCounts && keyCounters.isNotEmpty()) {
            KeyViewerPreferences.saveCounters(sharedPrefs, oldKeyMode, kpsTracker.currentTotal(), keyCounters)
        }
        cancelAllQueuedKeyRunnables()
        if (::uwuView.isInitialized) {
            uwuView.releaseAll()
        }

        val loadedCounts = KeyViewerPreferences.loadKeyCounters(sharedPrefs, keyMode)
        synchronized(touchStateLock) {
            laneOccupants = IntArray(keyMode)
            hitboxLeft = FloatArray(keyMode)
            hitboxRight = FloatArray(keyMode)
            hitboxTop = FloatArray(keyMode)
            hitboxBottom = FloatArray(keyMode)
            hitboxCentersX = FloatArray(keyMode)
            hitboxCentersY = FloatArray(keyMode)
            keyCounters = loadedCounts
            queuedKeyDownTimes = Array(keyMode) { PrimitiveLongQueue() }
            queuedKeyUpTimes = Array(keyMode) { PrimitiveLongQueue() }
        }

        keyDownRunnables = Array(keyMode) { lane ->
            Runnable {
                val pressTime = queuedKeyDownTimes[lane].pollFirstOrNow()

                keyCounters[lane]++
                if (uwuSettings.originalEnabled) {
                    renderer.pressLane(lane, pressTime, keyCounters[lane])
                }
                if (uwuSettings.uwuEnabled && ::uwuView.isInitialized) {
                    uwuView.pressLane(keyMode, lane, uwuSettings.flipHorizontal)
                }
            }
        }

        keyUpRunnables = Array(keyMode) { lane ->
            Runnable {
                val releaseTime = queuedKeyUpTimes[lane].pollFirstOrNow()

                if (uwuSettings.originalEnabled) {
                    renderer.releaseLane(lane, releaseTime)
                }
                if (uwuSettings.uwuEnabled && ::uwuView.isInitialized) {
                    uwuView.releaseLane(lane)
                }
            }
        }

        renderer.rebuild(
            mode = keyMode,
            settings = settings,
            inputSource = currentInputSource,
            pref = sharedPrefs,
            initialKeyCounts = keyCounters,
            initialKps = lastRenderedKps.coerceAtLeast(0),
            initialTotal = kpsTracker.currentTotal()
        )
        applyContainerTransform()
    }

    private fun cancelAllQueuedKeyRunnables() {
        for (r in keyDownRunnables) mainHandler.removeCallbacks(r)
        for (r in keyUpRunnables) mainHandler.removeCallbacks(r)
    }

    private fun handleConfigUpdate() {
        val newSource = KeyViewerPreferences.getInputSource(sharedPrefs)
        val sourceChanged = newSource != currentInputSource
        currentInputSource = newSource

        val newMode = KeyViewerPreferences.getKeyMode(sharedPrefs)
        val oldMode = keyMode
        val modeChanged = newMode != oldMode
        keyMode = newMode
        settings = KeyViewerPreferences.readSettings(sharedPrefs, keyMode)
        uwuSettings = KeyViewerPreferences.readUwuSettings(sharedPrefs)

        if (sourceChanged) {
            if (currentInputSource == KeyViewerPreferences.INPUT_KEYBOARD) {
                isShowTouchesOn = false
                clearTouchIndicator()
                touchCapture.stop(resetServiceCache = false)
            }
            updateNotification()
        }

        if (modeChanged) {
            reinitializeModeState(preserveOldCounts = true, oldKeyMode = oldMode)
            if (isOverlayShowing && wrapper.parent != null) {
                updateAccessibilityOverlayLayout()
            }
        } else {
            reloadSettingsAndApply()
        }

        loadHitboxesFromPrefs()
        syncTouchCaptureState()
        refreshAllowedAppsPolicy(forcePollIfUnchanged = true)
    }

    private fun refreshAllowedAppsPolicy(forcePollIfUnchanged: Boolean) {
        val prevAllowed = allowedAppsCache
        reloadAllowedAppsCache()
        val changed = allowedAppsCache != prevAllowed
        if (changed) {
            isManualOverride = false
        }
        syncAppMonitorState()
        if (allowedAppsCache.isEmpty() && !isManualOverride && isKeyViewerOn) {
            isKeyViewerOn = false
            hideOverlay()
            updateNotification()
        } else if ((changed || forcePollIfUnchanged) && !isManualOverride && allowedAppsCache.isNotEmpty()) {
            lastForegroundApp = ""
            appMonitor.resetKnownApp()
            appMonitor.forcePoll()
        }
    }

    private fun reloadSettingsAndApply() {
        settings = KeyViewerPreferences.readSettings(sharedPrefs, keyMode)
        uwuSettings = KeyViewerPreferences.readUwuSettings(sharedPrefs)
        renderer.applySettings(settings, currentInputSource, sharedPrefs)
        applyContainerTransform()
        renderKpsTotalIfChanged(lastRenderedKps.coerceAtLeast(0), kpsTracker.currentTotal(), force = true)
    }

    private fun applyContainerTransform() {
        viewerContainer.apply {
            visibility = if (uwuSettings.originalEnabled) View.VISIBLE else View.GONE
            pivotX = 0f
            pivotY = 0f
            x = settings.viewerX
            y = settings.viewerY
            scaleX = settings.viewerScale
            scaleY = settings.viewerScale
        }
        if (::uwuView.isInitialized) {
            if (uwuSettings.uwuEnabled) {
                uwuView.apply {
                    visibility = View.VISIBLE
                    pivotX = 0f
                    pivotY = 0f
                    x = uwuSettings.x
                    y = uwuSettings.y
                    scaleX = uwuSettings.scale
                    scaleY = uwuSettings.scale
                }
                uwuView.applySettings(uwuSettings)
            } else {
                uwuView.visibility = View.GONE
                uwuView.releaseAll()
                uwuView.unloadBitmaps()
            }
        }
    }

    private fun loadHitboxesFromPrefs() {
        updateDisplayMetricsCache()
        val physW = absMaxScreenDim.coerceAtLeast(1f)
        val physH = absMinScreenDim.coerceAtLeast(1f)
        val rects = HitboxRepository.loadOrInitHitboxes(hitboxPrefs, keyMode, physW, physH)
        val autoMode = HitboxRepository.isAutoMode(hitboxPrefs)
        val autoDivider = HitboxRepository.getAutoDividerFraction(hitboxPrefs)

        synchronized(touchStateLock) {
            autoHitboxEnabled = autoMode
            autoHitboxDividerFraction = autoDivider
            for (i in 0 until minOf(keyMode, rects.size)) {
                val r = rects[i]
                hitboxLeft[i] = r.x
                hitboxRight[i] = r.x + r.width
                hitboxTop[i] = r.y
                hitboxBottom[i] = r.y + r.height
                hitboxCentersX[i] = r.x + (r.width / 2f)
                hitboxCentersY[i] = r.y + (r.height / 2f)
            }
        }
    }

    private fun resetCounters() {
        kpsTracker.reset()
        keyCounters.fill(0)
        KeyViewerPreferences.resetAllCounters(sharedPrefs)
        if (::renderer.isInitialized) {
            renderer.updateAllKeyCounts(keyCounters)
        }
        renderKpsTotalIfChanged(0, 0, force = true)
    }

    private fun processSyncFrame(
        slots: Array<TouchSlotState>,
        minX: Float,
        maxX: Float,
        minY: Float,
        maxY: Float
    ) {
        val overlayActive = isOverlayShowing
        val showTouches = isShowTouchesOn
        if (!overlayActive && !showTouches) return

        var shouldInvalidateTouches = false
        synchronized(touchStateLock) {
            val rotation = currentHardwareRotation
            val physW = cachedPhysWidth
            val physH = cachedPhysHeight
            val offX = cachedOffsetX
            val offY = cachedOffsetY
            val now = SystemClock.uptimeMillis()
            val showTouchesPointLimit = SharedTouchData.points.size
            var anyTouchVisible = false

            if (showTouches) {
                synchronized(SharedTouchData.lock) {
                    for (i in slots.indices) {
                        val slot = slots[i]

                        if (slot.isActive && (slot.trackingId == -1 || slot.trackingId != slot.activeTrackingId)) {
                            val oldLane = slot.mappedLane
                            if (oldLane in laneOccupants.indices) {
                                laneOccupants[oldLane] = (laneOccupants[oldLane] - 1).coerceAtLeast(0)
                                if (laneOccupants[oldLane] == 0) {
                                    postTouchKeyUp(oldLane, now)
                                }
                            }
                            slot.mappedLane = -1
                            slot.isActive = false
                            slot.activeTrackingId = -1
                        }

                        var mappedX = -1f
                        var mappedY = -1f
                        if (slot.trackingId != -1) {
                            mappedX = HitboxLaneMapper.mapRawX(slot.x, slot.y, minX, maxX, minY, maxY, rotation, physW, offX)
                            mappedY = HitboxLaneMapper.mapRawY(slot.x, slot.y, minX, maxX, minY, maxY, rotation, physH, offY)

                            if (overlayActive && !slot.isActive && keyMode > 0) {
                                val lane = resolveTouchLane(mappedX, mappedY, physW, offX)
                                if (lane != -1) {
                                    slot.mappedLane = lane
                                    slot.isActive = true
                                    slot.activeTrackingId = slot.trackingId
                                    laneOccupants[lane]++
                                    postTouchKeyDown(lane, now)
                                    recordClickAt(now)
                                }
                            } else if (!overlayActive) {
                                slot.isActive = true
                                slot.activeTrackingId = slot.trackingId
                            }
                        }

                        if (i < showTouchesPointLimit) {
                            val pt = SharedTouchData.points[i]
                            if (slot.trackingId != -1) {
                                pt.x = mappedX
                                pt.y = mappedY
                                pt.isActive = true
                                anyTouchVisible = true
                            } else if (pt.isActive) {
                                pt.isActive = false
                            }
                        }
                    }
                }
                shouldInvalidateTouches = anyTouchVisible || hadActiveTouchIndicator
                hadActiveTouchIndicator = anyTouchVisible
            } else {
                for (i in slots.indices) {
                    val slot = slots[i]

                    if (slot.isActive && (slot.trackingId == -1 || slot.trackingId != slot.activeTrackingId)) {
                        val oldLane = slot.mappedLane
                        if (oldLane in laneOccupants.indices) {
                            laneOccupants[oldLane] = (laneOccupants[oldLane] - 1).coerceAtLeast(0)
                            if (laneOccupants[oldLane] == 0) {
                                postTouchKeyUp(oldLane, now)
                            }
                        }
                        slot.mappedLane = -1
                        slot.isActive = false
                        slot.activeTrackingId = -1
                    }

                    // Skip raw->screen math for held fingers once their lane is already assigned.
                    if (slot.trackingId != -1 && overlayActive && !slot.isActive && keyMode > 0) {
                        val mappedX = HitboxLaneMapper.mapRawX(slot.x, slot.y, minX, maxX, minY, maxY, rotation, physW, offX)
                        val mappedY = HitboxLaneMapper.mapRawY(slot.x, slot.y, minX, maxX, minY, maxY, rotation, physH, offY)
                        val lane = resolveTouchLane(mappedX, mappedY, physW, offX)
                        if (lane != -1) {
                            slot.mappedLane = lane
                            slot.isActive = true
                            slot.activeTrackingId = slot.trackingId
                            laneOccupants[lane]++
                            postTouchKeyDown(lane, now)
                            recordClickAt(now)
                        }
                    }
                }
            }
        }

        if (shouldInvalidateTouches) {
            SharedTouchData.invalidateCallback?.invoke()
        }
    }

    private fun resolveTouchLane(mappedX: Float, mappedY: Float, physW: Float, offX: Float): Int =
        if (autoHitboxEnabled) {
            HitboxLaneMapper.chooseAutoLane(
                x = mappedX,
                physWidth = physW,
                offsetX = offX,
                dividerFraction = autoHitboxDividerFraction,
                keyMode = keyMode,
                laneOccupants = laneOccupants
            )
        } else {
            HitboxLaneMapper.chooseCustomLane(
                x = mappedX,
                y = mappedY,
                keyMode = keyMode,
                hitboxLeft = hitboxLeft,
                hitboxRight = hitboxRight,
                hitboxTop = hitboxTop,
                hitboxBottom = hitboxBottom,
                hitboxCentersX = hitboxCentersX,
                hitboxCentersY = hitboxCentersY,
                laneOccupants = laneOccupants
            )
        }

    private fun postTouchKeyDown(lane: Int, eventTime: Long) {
        queuedKeyDownTimes[lane].addLast(eventTime)
        mainHandler.post(keyDownRunnables[lane])
    }

    private fun postTouchKeyUp(lane: Int, eventTime: Long) {
        queuedKeyUpTimes[lane].addLast(eventTime)
        mainHandler.post(keyUpRunnables[lane])
    }

    private fun releaseActiveTouchSlots() {
        val now = SystemClock.uptimeMillis()
        synchronized(touchStateLock) {
            for (i in laneOccupants.indices) {
                if (laneOccupants[i] > 0) {
                    laneOccupants[i] = 0
                    postTouchKeyUp(i, now)
                }
            }
        }
        if (isShowTouchesOn) {
            clearTouchIndicator()
        }
    }

    private fun releaseAllActiveKeys() {
        val now = SystemClock.uptimeMillis()
        synchronized(touchStateLock) {
            laneOccupants.fill(0)
        }
        mainHandler.post {
            if (::renderer.isInitialized) {
                renderer.releaseAllVisuals(now)
            }
            if (::uwuView.isInitialized) {
                uwuView.releaseAll()
            }
        }
    }

    private fun clearTouchIndicator() {
        synchronized(SharedTouchData.lock) {
            for (pt in SharedTouchData.points) pt.isActive = false
        }
        hadActiveTouchIndicator = false
        SharedTouchData.invalidateCallback?.invoke()
    }

    private fun recordClickAt(nowMs: Long) {
        if (kpsTracker.recordClick(nowMs)) {
            mainHandler.post(kpsUpdateRunnable)
        }
    }

    private fun renderKpsTotalIfChanged(kps: Int, total: Int, force: Boolean = false) {
        if (!force && kps == lastRenderedKps && total == lastRenderedTotal) return
        lastRenderedKps = kps
        lastRenderedTotal = total
        if (Looper.myLooper() == Looper.getMainLooper()) {
            if (::renderer.isInitialized) {
                renderer.updateKpsAndTotal(kps, total)
            }
        } else {
            mainHandler.removeCallbacks(kpsUiUpdateRunnable)
            mainHandler.post(kpsUiUpdateRunnable)
        }
    }

    private fun reloadAllowedAppsCache() {
        allowedAppsCache = sharedPrefs.getStringSet(KeyViewerPreferences.KEY_ALLOWED_APPS, emptySet())
            .orEmpty()
            .toHashSet()
    }

    private fun syncAppMonitorState() {
        if (allowedAppsCache.isNotEmpty()) {
            appMonitor.start()
        } else {
            appMonitor.stop()
        }
    }

    fun onAppVisibilityChanged() {
        mainHandler.post {
            if (!isRunning || isManualOverride || allowedAppsCache.isEmpty()) return@post
            if (lastForegroundApp.isNotEmpty()) {
                handleObservedForegroundApp(lastForegroundApp)
            }
            if (!AppState.isAppVisible) {
                appMonitor.forcePoll()
            }
        }
    }

    private fun handleObservedForegroundApp(currentApp: String) {
        val isLandscape = isLandscape()
        val appVisible = AppState.isAppVisible
        if (currentApp != lastForegroundApp) {
            isManualOverride = false
        }
        if (currentApp == lastForegroundApp &&
            isLandscape == lastIsLandscape &&
            appVisible == lastObservedAppVisible
        ) {
            return
        }

        lastForegroundApp = currentApp
        lastIsLandscape = isLandscape
        lastObservedAppVisible = appVisible

        if (isManualOverride) return
        val shouldShow = currentApp.isNotEmpty() && allowedAppsCache.contains(currentApp) && isLandscape && !appVisible

        if (shouldShow && !isKeyViewerOn) {
            isKeyViewerOn = true
            tryShowOverlay(showFeedbackToasts = false)
            updateNotification()
        } else if (!shouldShow && isKeyViewerOn) {
            isKeyViewerOn = false
            hideOverlay()
            updateNotification()
        }
    }

    private fun isLandscape(): Boolean =
        currentHardwareRotation == Surface.ROTATION_90 || currentHardwareRotation == Surface.ROTATION_270

    private fun updateDisplayMetricsCache() {
        try {
            @Suppress("DEPRECATION")
            val display = windowManager.defaultDisplay
            @Suppress("DEPRECATION")
            display.getRealMetrics(realMetrics)
            @Suppress("DEPRECATION")
            val rotation = display.rotation

            val w = realMetrics.widthPixels.toFloat()
            val h = realMetrics.heightPixels.toFloat()
            val maxDim = maxOf(w, h)
            val minDim = minOf(w, h)
            val isLand = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
            val physW = if (isLand) maxDim else minDim
            val physH = if (isLand) minDim else maxDim

            var offX = 0f
            var offY = 0f
            if (isOverlayShowing && ::wrapper.isInitialized && wrapper.parent != null) {
                wrapper.getLocationOnScreen(screenLocationTmp)
                offX = screenLocationTmp[0].toFloat()
                offY = screenLocationTmp[1].toFloat()
            }

            synchronized(touchStateLock) {
                absMaxScreenDim = maxDim
                absMinScreenDim = minDim
                currentHardwareRotation = rotation
                cachedPhysWidth = physW
                cachedPhysHeight = physH
                cachedOffsetX = offX
                cachedOffsetY = offY
            }
        } catch (e: Exception) {
            AppLogger.e(this, TAG, "Error updating display metrics", e)
        }
    }

    private fun syncTouchCaptureState() {
        val shouldCapture = isRunning &&
            currentInputSource == KeyViewerPreferences.INPUT_TOUCH &&
            (isOverlayShowing || isShowTouchesOn) &&
            touchCapture.hasShizukuPermission()
        if (shouldCapture) {
            touchCapture.start()
        } else {
            touchCapture.stop(resetServiceCache = false)
        }
    }

    private fun updateAccessibilityOverlayLayout() {
        isOverlayShowing = TouchRendererService.connectedInstance?.showKeyViewer(wrapper, viewerParams) == true
        syncTouchCaptureState()
        if (!isOverlayShowing && isKeyViewerOn) {
            mainHandler.removeCallbacks(retryOverlayRunnable)
            mainHandler.postDelayed(retryOverlayRunnable, 500L)
        }
    }

    private fun tryShowOverlay(showFeedbackToasts: Boolean): Boolean {
        mainHandler.removeCallbacks(retryOverlayRunnable)
        if (!isRunning) return false
        val lctx = localizedContext()

        if (!TouchRendererService.isEnabled(this)) {
            isKeyViewerOn = false
            hideOverlay()
            if (showFeedbackToasts) {
                Toast.makeText(lctx, lctx.getString(R.string.overlay_accessibility_required), Toast.LENGTH_LONG).show()
            }
            updateNotification()
            return false
        }
        if (AppState.isAppVisible) {
            isKeyViewerOn = false
            hideOverlay()
            if (showFeedbackToasts) {
                Toast.makeText(lctx, lctx.getString(R.string.toast_enter_game), Toast.LENGTH_SHORT).show()
            }
            updateNotification()
            return false
        }
        if (!isLandscape() && resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
            isKeyViewerOn = false
            hideOverlay()
            if (showFeedbackToasts) {
                Toast.makeText(lctx, lctx.getString(R.string.toast_landscape_only), Toast.LENGTH_SHORT).show()
            }
            updateNotification()
            return false
        }

        val host = TouchRendererService.connectedInstance
        if (host == null) {
            mainHandler.postDelayed(retryOverlayRunnable, 500L)
            return true
        }

        isOverlayShowing = host.showKeyViewer(wrapper, viewerParams)
        if (isOverlayShowing) {
            wrapper.post {
                if (isRunning && isOverlayShowing) {
                    updateDisplayMetricsCache()
                }
            }
            syncTouchCaptureState()
        } else {
            mainHandler.postDelayed(retryOverlayRunnable, 500L)
        }
        return true
    }

    private fun hideOverlay() {
        mainHandler.removeCallbacks(retryOverlayRunnable)
        if (isOverlayShowing) {
            KeyViewerPreferences.saveCounters(sharedPrefs, keyMode, kpsTracker.currentTotal(), keyCounters)
        }
        releaseAllActiveKeys()
        if (::wrapper.isInitialized) {
            TouchRendererService.connectedInstance?.removeKeyViewer(wrapper)
        }
        isOverlayShowing = false
        syncTouchCaptureState()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val lctx = localizedContext()
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    lctx.getString(R.string.notif_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    private fun updateNotification() {
        val lctx = localizedContext()
        val flag = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingKeyViewer = PendingIntent.getService(
            this, 1,
            Intent(this, OverlayService::class.java).apply { action = ACTION_TOGGLE_KEY_VIEWER },
            flag
        )
        val pendingTouches = if (SharedTouchData.invalidateCallback != null) {
            PendingIntent.getService(
                this, 2,
                Intent(this, OverlayService::class.java).apply { action = ACTION_TOGGLE_TOUCHES },
                flag
            )
        } else {
            PendingIntent.getActivity(
                this, 2,
                Intent(this, MainActivity::class.java).apply {
                    action = "ACTION_PROMPT_ACCESSIBILITY"
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    putExtra("EXTRA_SHOW_ACC_PROMPT", true)
                },
                flag
            )
        }
        val pendingOpenApp = PendingIntent.getActivity(
            this, 3,
            Intent(this, MainActivity::class.java).apply {
                action = ACTION_OPEN_APP
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            flag
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_key)
            .setContentTitle(lctx.getString(R.string.notif_content_title))
            .setContentText(lctx.getString(R.string.notif_content_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(
                0,
                lctx.getString(if (isKeyViewerOn) R.string.notif_toggle_on else R.string.notif_toggle_off),
                pendingKeyViewer
            )

        if (currentInputSource == KeyViewerPreferences.INPUT_TOUCH) {
            builder.addAction(
                0,
                lctx.getString(if (isShowTouchesOn) R.string.notif_hide_touches else R.string.notif_show_touches),
                pendingTouches
            )
        }
        builder.addAction(0, lctx.getString(R.string.notif_open_app), pendingOpenApp)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, builder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, builder.build())
            }
        } catch (e: Exception) {
            AppLogger.e(this, TAG, "Error starting foreground notification", e)
        }
    }

}
