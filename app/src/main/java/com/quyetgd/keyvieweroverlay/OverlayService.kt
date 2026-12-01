package com.quyetgd.keyvieweroverlay

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.InputDevice
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import android.os.SystemClock
import java.lang.ref.WeakReference

class OverlayService : Service() {

    companion object {
        var isRunning = false
        private var instanceRef: WeakReference<OverlayService>? = null
        val instance: OverlayService? get() = instanceRef?.get()
        const val ACTION_START_FOREGROUND = "com.quyetgd.keyvieweroverlay.ACTION_START_FOREGROUND"
        const val ACTION_TOGGLE_KEY_VIEWER = "com.quyetgd.keyvieweroverlay.ACTION_TOGGLE_KEY_VIEWER"
        const val ACTION_TOGGLE_TOUCHES = "com.quyetgd.keyvieweroverlay.ACTION_TOGGLE_TOUCHES"
        const val ACTION_OPEN_APP = "com.quyetgd.keyvieweroverlay.ACTION_OPEN_APP"

        const val ACTION_START_EDIT = "com.quyetgd.keyvieweroverlay.ACTION_START_EDIT"
        const val ACTION_STOP_EDIT = "com.quyetgd.keyvieweroverlay.ACTION_STOP_EDIT"
        const val ACTION_UPDATE_CONFIG = "com.quyetgd.keyvieweroverlay.UPDATE_OVERLAY_CONFIG"
        const val ACTION_VISIBILITY = "com.quyetgd.keyvieweroverlay.VISIBILITY_OVERLAY"
        const val CHANNEL_ID = "overlay_service_channel"
        const val NOTIFICATION_ID = 1
    }

    private var currentInputSource = "touch"
    private lateinit var windowManager: WindowManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var usageStatsManager: UsageStatsManager
    private lateinit var wrapper: FrameLayout
    private lateinit var viewerContainer: View
    private lateinit var viewerParams: WindowManager.LayoutParams

    private var kpsContainer: View? = null
    private var tvKpsLabel: TextView? = null
    private var tvKpsValue: FastCounterView? = null
    private var totalContainer: View? = null
    private var tvTotalLabel: TextView? = null
    private var tvTotalValue: FastCounterView? = null
    private var lastRenderedKps = -1
    private var lastRenderedTotal = -1

    private var cachedOffsetX = 0f
    private var cachedOffsetY = 0f
    private var absMaxScreenDim = 0f
    private var absMinScreenDim = 0f
    private var cachedPhysWidth = 0f
    private var cachedPhysHeight = 0f
    private var invHwMaxX = 1f
    private var invHwMaxY = 1f

    @Volatile
    private var currentHardwareRotation = Surface.ROTATION_0

    private val decimalFormatter = java.text.NumberFormat.getInstance(java.util.Locale.getDefault())
    private val realMetrics = android.util.DisplayMetrics()

    private var keyMode = 6
    private lateinit var laneOccupants: IntArray
    private lateinit var hitboxCentersX: FloatArray
    private lateinit var hitboxCentersY: FloatArray

    private lateinit var keyContainers: Array<LinearLayout?>
    private lateinit var keyLabels: Array<TextView?>
    private lateinit var keyCountersTv: Array<FastCounterView?>
    private var isOverlayShowing = false
    private var isKeyViewerOn = false
    private var isShowTouchesOn = false

    private var isManualOverride = false
    private var lastForegroundApp = ""
    private var lastIsLandscape = false

    private var themeTextSizeSp = 20f
    private var themeTypeface: Typeface = Typeface.DEFAULT
    private var themeIsUnderline = false
    private var themeTextColor = Color.WHITE
    private var themeTextColorPressed = Color.WHITE

    // Protect the buffer, total mutations and scheduling as one atomic state.
    private val kpsLock = Any()
    private val kpsTimestamps = LongArray(256)
    private var kpsHead = 0
    private var kpsTail = 0
    private var kpsUpdateScheduled = false
    private var kpsStopped = false

    @Volatile
    private var totalClicks = 0
    private lateinit var keyCounters: IntArray
    private lateinit var sharedPrefs: SharedPreferences

    private lateinit var keyDownRunnables: Array<Runnable>
    private lateinit var keyUpRunnables: Array<Runnable>
    private lateinit var pendingKeyDownTimes: LongArray
    private lateinit var pendingKeyUpTimes: LongArray
    private lateinit var queuedKeyDownTimes: Array<java.util.ArrayDeque<Long>>
    private lateinit var queuedKeyUpTimes: Array<java.util.ArrayDeque<Long>>

    private fun dpToPx(dp: Float): Float = dp * resources.displayMetrics.density
    private fun dpToPxInt(dp: Int): Int = (dp * resources.displayMetrics.density).toInt()

    private fun getAdofaiBaseFont(): Typeface {
        return try {
            androidx.core.content.res.ResourcesCompat.getFont(this, R.font.adofai_font) ?: Typeface.DEFAULT
        } catch (e: Exception) {
            Typeface.DEFAULT
        }
    }

    private fun reloadThemeConfig(pref: SharedPreferences) {
        themeTextSizeSp = try { pref.getFloat("theme_text_size", 20f) } catch (e: Exception) { 20f }
        val isBold = pref.getBoolean("theme_text_bold", false)
        val isItalic = pref.getBoolean("theme_text_italic", false)
        themeIsUnderline = pref.getBoolean("theme_text_underline", false)
        themeTextColor = try { Color.parseColor(pref.getString("theme_text_color", "#FFFFFF")) } catch (e: Exception) { Color.WHITE }
        themeTextColorPressed = try { Color.parseColor(pref.getString("theme_text_color_pressed", "#FFFFFF")) } catch (e: Exception) { Color.WHITE }

        val style = if (isBold && isItalic) Typeface.BOLD_ITALIC
        else if (isBold) Typeface.BOLD
        else if (isItalic) Typeface.ITALIC
        else Typeface.NORMAL

        themeTypeface = Typeface.create(getAdofaiBaseFont(), style)
    }

    private fun applyThemeToTextView(tv: TextView?) {
        if (tv == null) return
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, themeTextSizeSp)
        tv.setTextColor(themeTextColor)
        tv.setTypeface(themeTypeface, themeTypeface.style)
        if (themeIsUnderline) {
            tv.paintFlags = tv.paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
        } else {
            tv.paintFlags = tv.paintFlags and android.graphics.Paint.UNDERLINE_TEXT_FLAG.inv()
        }
    }

    private fun createTextColorStateList(normalColor: Int, pressedColor: Int): android.content.res.ColorStateList {
        val states = arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf())
        val colors = intArrayOf(pressedColor, normalColor)
        return android.content.res.ColorStateList(states, colors)
    }

    private val sharedUsageEvent = UsageEvents.Event()

    private fun getLatestForegroundApp(): String {
        return try {
            val time = System.currentTimeMillis()
            val events = usageStatsManager.queryEvents(time - 5000, time)
            var latestApp = ""

            while (events.hasNextEvent()) {
                events.getNextEvent(sharedUsageEvent)
                if (sharedUsageEvent.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    latestApp = sharedUsageEvent.packageName ?: ""
                }
            }
            latestApp
        } catch (e: SecurityException) {
            ""
        }
    }

    private fun checkIsLandscape(): Boolean {
        val rotation = currentHardwareRotation
        return rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    }

    private val autoShowRunnable = object : Runnable {
        override fun run() {
            try {
                var currentApp = getLatestForegroundApp()
                if (currentApp.isEmpty() || currentApp == "com.android.systemui") {
                    currentApp = lastForegroundApp
                }

                val isLandscape = checkIsLandscape()

                if (currentApp != lastForegroundApp) {
                    isManualOverride = false
                }

                if (currentApp != lastForegroundApp || isLandscape != lastIsLandscape) {
                    AppLogger.i(this@OverlayService, "AutoShow", "Trạng thái đổi -> App: $currentApp | Cửa sổ ngang: $isLandscape | ManualOverride: $isManualOverride")

                    lastForegroundApp = currentApp
                    lastIsLandscape = isLandscape

                    if (!isManualOverride) {
                        val allowedApps = sharedPrefs.getStringSet("allowed_apps", emptySet()) ?: emptySet()
                        val shouldShow = allowedApps.contains(currentApp) && isLandscape

                        if (shouldShow && !isKeyViewerOn) {
                            AppLogger.i(this@OverlayService, "AutoShow", "Kích hoạt tự động hiện Overlay cho Game")
                            isKeyViewerOn = true
                            tryShowOverlay()
                            updateNotification()
                        } else if (!shouldShow && isKeyViewerOn) {
                            AppLogger.i(this@OverlayService, "AutoShow", "Tự động ẩn Overlay do thoát Game")
                            isKeyViewerOn = false
                            hideOverlay()
                            updateNotification()
                        }
                    }
                }
            } catch (e: Exception) {
                AppLogger.e(this@OverlayService, "OverlayService", "Lỗi AutoShowRunnable", e)
            } finally {
                mainHandler.postDelayed(this, 1500)
            }
        }
    }

    private val frameDecoder = EvdevFrameDecoder()
    private val touchStateLock = Any()
    private var maxRawX = 1f
    private var maxRawY = 1f
    private var diagnosticClickCount = 0

    private lateinit var hitboxLeft: FloatArray
    private lateinit var hitboxRight: FloatArray
    private lateinit var hitboxTop: FloatArray
    private lateinit var hitboxBottom: FloatArray
    private var autoHitboxEnabled = false
    private var autoHitboxDividerFraction = 0.5f
    private lateinit var keyTrailView: KeyTrailView
    private lateinit var activeTrails: Array<KeyTrailView.Trail?>
    private val mainHandler = Handler(Looper.getMainLooper())

    private var eventReaderThread: Thread? = null
    private var touchInitThread: Thread? = null
    @Volatile private var isReadingEvents = false
    private val touchReaderLock = Any()
    private var shizukuProcess: Process? = null
    private var activePipePfd: ParcelFileDescriptor? = null
    private var touchReaderService: ITouchReaderService? = null
    private var userServiceBound = false
    private var readerGeneration = 0
    private var activeDeviceInfo = EvdevDeviceInfo("/dev/input/event2", "", 1f, 1f, hasMtSlot = true)

    private val resetTotalReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == "ACTION_RESET_TOTAL") {
                AppLogger.i(context!!, "OverlayService", "Người dùng yêu cầu Reset Total Clicks")
                synchronized(kpsLock) {
                    totalClicks = 0
                }
                keyCounters.fill(0)
                mainHandler.post {
                    for (i in 0 until keyMode) keyCountersTv[i]?.setCount(0)
                    updateKpsTotalUI(lastRenderedKps, totalClicks, force = true)
                }

                val editor = sharedPrefs.edit()
                editor.putInt("TOTAL_CLICKS", 0)
                for (i in 0 until keyMode) editor.putInt("KEY_COUNT_${keyMode}_$i", 0)
                editor.apply()
            }
        }
    }

    private val editReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                ACTION_STOP_EDIT -> {
                    AppLogger.i(context!!, "OverlayService", "Chế độ Edit dừng lại, tải lại cấu hình")
                    mainHandler.post { loadKeyViewerSettings() }
                    loadHitboxesFromPrefs()
                }
                ACTION_UPDATE_CONFIG -> {
                    AppLogger.i(context!!, "OverlayService", "Nhận lệnh UPDATE_CONFIG từ màn hình Cài đặt")
                    mainHandler.post {
                        val newSource = sharedPrefs.getString("input_source", "touch") ?: "touch"
                        if (newSource != currentInputSource) {
                            AppLogger.i(context, "OverlayService", "Đổi nguồn Input: $currentInputSource -> $newSource")
                            currentInputSource = newSource
                            if (currentInputSource == "keyboard") {
                                stopReadingTouchEvents()
                                isShowTouchesOn = false
                                SharedTouchData.invalidateCallback?.invoke()
                            } else if (currentInputSource == "touch" && hasShizukuPermission()) {
                                initHardwareAndStartReading()
                            }
                        }

                        val newMode = sharedPrefs.getInt("current_key_mode", 6)
                        if (newMode != keyMode) {
                            AppLogger.i(context, "OverlayService", "Đổi số phím KeyMode: $keyMode -> $newMode")
                            keyMode = newMode
                            reinitializeArrays()
                            setupViewerView()
                            if (isOverlayShowing && wrapper.parent != null) {
                                try { updateAccessibilityOverlayLayout() } catch (e: Exception) {}
                            }
                        }
                        loadKeyViewerSettings()
                        loadHitboxesFromPrefs()
                    }
                }
                ACTION_VISIBILITY -> {
                    val isVisible = intent.getBooleanExtra("isVisible", true)
                    AppLogger.d(context!!, "OverlayService", "Lệnh đổi Visibility wrapper: $isVisible")
                    mainHandler.post {
                        wrapper.visibility = if (isVisible) View.VISIBLE else View.GONE
                        if (isVisible) wrapper.post { updateDisplayMetricsCache() }
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        // Do not raise the service main/UI looper to URGENT_DISPLAY. The overlay
        // is rendered by this looper and must cooperate with SurfaceFlinger and
        // vendor compositor threads on devices with aggressive scheduling.
        super.onCreate()
        AppLogger.i(this, "OverlayService", "=== BẮT ĐẦU KHỞI TẠO SERVICE ===")
        isRunning = true
        instanceRef = WeakReference(this)
        createNotificationChannel()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        notificationManager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        sharedPrefs = getSharedPreferences("KeyViewerPrefs", Context.MODE_PRIVATE)
        currentInputSource = sharedPrefs.getString("input_source", "touch") ?: "touch"
        totalClicks = sharedPrefs.getInt("TOTAL_CLICKS", 0)
        keyMode = sharedPrefs.getInt("current_key_mode", 6)

        AppLogger.i(this, "OverlayService", "Thông số ban đầu: Input=$currentInputSource, Mode=$keyMode, TotalClicks=$totalClicks")

        reinitializeArrays()
        setupViewerView()
        updateDisplayMetricsCache()

        mainHandler.post {
            loadKeyViewerSettings()
            loadHitboxesFromPrefs()
        }

        val filter = IntentFilter().apply {
            addAction(ACTION_START_EDIT)
            addAction(ACTION_STOP_EDIT)
            addAction(ACTION_UPDATE_CONFIG)
            addAction(ACTION_VISIBILITY)
        }
        val resetFilter = IntentFilter("ACTION_RESET_TOTAL")

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(editReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(resetTotalReceiver, resetFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(editReceiver, filter)
            registerReceiver(resetTotalReceiver, resetFilter)
        }

        updateKpsTotalUI(0, totalClicks, force = true)

        Shizuku.addBinderReceivedListenerSticky(shizukuBinderReceivedListener)
        Shizuku.addBinderDeadListener(shizukuBinderDeadListener)

        if (currentInputSource == "touch" && hasShizukuPermission()) {
            AppLogger.i(this, "OverlayService", "Đã cấp Shizuku, tiến hành gắn hook cảm ứng")
            initHardwareAndStartReading()
        } else if (currentInputSource == "touch") {
            AppLogger.w(this, "OverlayService", "Input là Touch nhưng không có Shizuku Ping Binder!")
        }

        mainHandler.post(autoShowRunnable)
    }

    private fun reinitializeArrays() {
        synchronized(touchStateLock) {
            releaseActiveTouchSlotsLocked()
            laneOccupants = IntArray(keyMode)
            hitboxCentersX = FloatArray(keyMode)
            hitboxCentersY = FloatArray(keyMode)
            keyContainers = arrayOfNulls(keyMode)
            keyLabels = arrayOfNulls(keyMode)
            keyCountersTv = arrayOfNulls(keyMode)
            hitboxLeft = FloatArray(keyMode)
            hitboxRight = FloatArray(keyMode)
            hitboxTop = FloatArray(keyMode)
            hitboxBottom = FloatArray(keyMode)
            activeTrails = arrayOfNulls(keyMode)

            keyCounters = IntArray(keyMode)
            for (i in 0 until keyMode) {
                keyCounters[i] = sharedPrefs.getInt("KEY_COUNT_${keyMode}_$i", 0)
            }

            pendingKeyDownTimes = LongArray(keyMode)
            pendingKeyUpTimes = LongArray(keyMode)
            queuedKeyDownTimes = Array(keyMode) { java.util.ArrayDeque<Long>() }
            queuedKeyUpTimes = Array(keyMode) { java.util.ArrayDeque<Long>() }
        }

        keyDownRunnables = Array(keyMode) { lane ->
            Runnable {
                val container = keyContainers[lane] ?: return@Runnable

                // 1. ĐỒNG BỘ HỆ QUY CHIẾU THỜI GIAN (FIX LỖI BÀN PHÍM VẬT LÝ)
                var pressTime = synchronized(queuedKeyDownTimes[lane]) {
                    if (queuedKeyDownTimes[lane].isEmpty()) pendingKeyDownTimes[lane]
                    else queuedKeyDownTimes[lane].removeFirst()
                }
                val uptimeNow = SystemClock.uptimeMillis()
                // eventTime is from the uptime clock and remains valid even when
                // the main thread was blocked for a long time. Only zero means
                // that no source timestamp was supplied.
                if (pressTime == 0L) {
                    pressTime = uptimeNow
                }

                if (activeTrails[lane] != null) {
                    keyTrailView.releaseTrail(activeTrails[lane], pressTime)
                }

                // ================= XỬ LÝ KEYRAIN CHO ĐA HÀNG =================
                var trailX = container.x
                var trailW = container.width.toFloat()

                if (keyMode == 10) {
                    val targetIndex = if (lane == 8) 3 else if (lane == 9) 4 else -1
                    if (targetIndex != -1) {
                        val target = keyContainers[targetIndex]
                        if (target != null) {
                            trailW = target.width * 0.7f
                            trailX = target.x + (target.width * 0.15f)
                        }
                    }
                } else if (keyMode == 12) {
                    val targetIndex = when (lane) {
                        8 -> 2; 9 -> 3; 10 -> 4; 11 -> 5; else -> -1
                    }
                    if (targetIndex != -1) {
                        val target = keyContainers[targetIndex]
                        if (target != null) {
                            trailW = target.width * 0.7f
                            trailX = target.x + (target.width * 0.15f)
                        }
                    }
                } else if (keyMode == 16) {
                    // Phím 9-16 (lane 8-15) sẽ tự động bám vào Phím 1-8 (lane 0-7)
                    val targetIndex = lane - 8
                    if (targetIndex in 0..7) {
                        val target = keyContainers[targetIndex]
                        if (target != null) {
                            // Tiếp tục giữ tỷ lệ 70% để 2 lớp vệt sáng không che khuất nhau
                            trailW = target.width * 0.7f
                            trailX = target.x + (target.width * 0.15f)
                        }
                    }
                }
                // =========================================================

                activeTrails[lane] = keyTrailView.addTrail(lane, trailX, trailW, pressTime)

                container.isPressed = true
                keyCounters[lane]++

                val tv = keyCountersTv[lane]
                if (tv != null && tv.visibility == View.VISIBLE) {
                    tv.setCount(keyCounters[lane])
                }
            }
        }

        keyUpRunnables = Array(keyMode) { lane ->
            Runnable {
                keyContainers[lane]?.isPressed = false

                // ĐỒNG BỘ HỆ THỜI GIAN NHẢ PHÍM
                var releaseTime = synchronized(queuedKeyUpTimes[lane]) {
                    if (queuedKeyUpTimes[lane].isEmpty()) pendingKeyUpTimes[lane]
                    else queuedKeyUpTimes[lane].removeFirst()
                }
                val uptimeNow = SystemClock.uptimeMillis()
                // Keep the original input timestamp even after a long main-thread
                // stall; only zero means that no source timestamp was supplied.
                if (releaseTime == 0L) {
                    releaseTime = uptimeNow
                }

                keyTrailView.releaseTrail(activeTrails[lane], releaseTime)
                activeTrails[lane] = null
            }
        }
    }

    private fun updateDisplayMetricsCache() {
        try {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(realMetrics)
            val w = realMetrics.widthPixels.toFloat()
            val h = realMetrics.heightPixels.toFloat()
            absMaxScreenDim = maxOf(w, h)
            absMinScreenDim = minOf(w, h)

            @Suppress("DEPRECATION")
            cachedHardwareRotation = windowManager.defaultDisplay.rotation
            currentHardwareRotation = cachedHardwareRotation

            if (isOverlayShowing && wrapper.parent != null) {
                val windowLocation = IntArray(2)
                wrapper.getLocationOnScreen(windowLocation)
                cachedOffsetX = windowLocation[0].toFloat()
                cachedOffsetY = windowLocation[1].toFloat()
            } else {
                cachedOffsetX = 0f
                cachedOffsetY = 0f
            }
            val rotation = cachedHardwareRotation
            cachedPhysWidth = if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) absMaxScreenDim else absMinScreenDim
            cachedPhysHeight = if (rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270) absMinScreenDim else absMaxScreenDim
        } catch (e: Exception) {
            AppLogger.e(this, "OverlayService", "Lỗi updateDisplayMetricsCache", e)
        }
    }

    private var cachedHardwareRotation = Surface.ROTATION_0
    private var pendingUserServiceGen = -1

    private val retryTouchReaderRunnable = Runnable {
        if (isRunning && currentInputSource == "touch" && hasShizukuPermission()) {
            initHardwareAndStartReading()
        }
    }

    private val shizukuBinderReceivedListener = Shizuku.OnBinderReceivedListener {
        if (isRunning && currentInputSource == "touch" && hasShizukuPermission()) {
            initHardwareAndStartReading()
        }
    }

    private val shizukuBinderDeadListener = Shizuku.OnBinderDeadListener {
        stopReadingTouchEvents(resetServiceCache = true)
    }

    private val userServiceTimeoutRunnable = Runnable {
        val timedOutGen: Int
        synchronized(touchReaderLock) {
            timedOutGen = pendingUserServiceGen
            if (timedOutGen != readerGeneration || isReadingEvents ||
                touchInitThread?.isAlive == true || eventReaderThread?.isAlive == true
            ) {
                return@Runnable
            }
            pendingUserServiceGen = -1
        }
        AppLogger.w(this, "TouchReader", "UserService bind timeout, chuyển sang đọc raw evdev dự phòng")
        unbindUserServiceSafely()
        launchTouchInitThread(timedOutGen) {
            startLegacyFallbackCapture(timedOutGen)
        }
    }

    private val userServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val service = ITouchReaderService.Stub.asInterface(binder)
            val targetGen: Int
            synchronized(touchReaderLock) {
                touchReaderService = service
                mainHandler.removeCallbacks(userServiceTimeoutRunnable)
                if (!isRunning || currentInputSource != "touch" ||
                    pendingUserServiceGen != readerGeneration || isReadingEvents ||
                    touchInitThread?.isAlive == true || eventReaderThread?.isAlive == true
                ) {
                    return
                }
                pendingUserServiceGen = -1
                targetGen = readerGeneration
            }
            launchTouchInitThread(targetGen) {
                startTouchCaptureWithUserService(service, targetGen)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            synchronized(touchReaderLock) {
                touchReaderService = null
            }
        }
    }

    private fun hasShizukuPermission(): Boolean {
        return try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Exception) {
            false
        }
    }

    private fun buildUserServiceArgs(): Shizuku.UserServiceArgs {
        val versionCode = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageManager.getPackageInfo(packageName, 0).longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                packageManager.getPackageInfo(packageName, 0).versionCode
            }
        } catch (_: Exception) {
            1
        }
        return Shizuku.UserServiceArgs(
            ComponentName(packageName, TouchReaderUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("touch_reader")
            .tag("touch_reader_service")
            .version(versionCode)
    }

    private fun unbindUserServiceSafely() {
        val wasBound: Boolean
        synchronized(touchReaderLock) {
            wasBound = userServiceBound
            userServiceBound = false
            touchReaderService = null
        }
        if (wasBound) {
            try {
                Shizuku.unbindUserService(buildUserServiceArgs(), userServiceConnection, false)
            } catch (_: Exception) {
            }
        }
    }

    private fun isSessionValid(gen: Int): Boolean {
        synchronized(touchReaderLock) {
            return isRunning && currentInputSource == "touch" && gen == readerGeneration && !Thread.currentThread().isInterrupted
        }
    }

    private fun launchTouchInitThread(gen: Int, block: () -> Unit) {
        synchronized(touchReaderLock) {
            if (!isRunning || currentInputSource != "touch" || gen != readerGeneration) return
            touchInitThread = Thread({
                try {
                    block()
                } finally {
                    synchronized(touchReaderLock) {
                        if (touchInitThread === Thread.currentThread()) {
                            touchInitThread = null
                        }
                    }
                }
            }, "TouchInitThread").apply { start() }
        }
    }

    private fun initHardwareAndStartReading() {
        if (!hasShizukuPermission()) return
        val existingService: ITouchReaderService?
        val gen: Int
        synchronized(touchReaderLock) {
            if (!isRunning || currentInputSource != "touch") return
            if (isReadingEvents || touchInitThread?.isAlive == true || eventReaderThread?.isAlive == true || pendingUserServiceGen != -1) {
                return
            }
            readerGeneration++
            gen = readerGeneration
            existingService = touchReaderService?.takeIf { it.asBinder().isBinderAlive }
            if (existingService == null) {
                pendingUserServiceGen = gen
            }
        }

        if (existingService != null) {
            launchTouchInitThread(gen) {
                startTouchCaptureWithUserService(existingService, gen)
            }
            return
        }

        try {
            synchronized(touchReaderLock) {
                userServiceBound = true
            }
            mainHandler.removeCallbacks(userServiceTimeoutRunnable)
            mainHandler.postDelayed(userServiceTimeoutRunnable, 2500L)
            Shizuku.bindUserService(buildUserServiceArgs(), userServiceConnection)
        } catch (e: Exception) {
            AppLogger.w(this, "TouchReader", "Không bind được UserService (${e.message}), dùng luồng dự phòng")
            mainHandler.removeCallbacks(userServiceTimeoutRunnable)
            synchronized(touchReaderLock) {
                userServiceBound = false
                if (pendingUserServiceGen == gen) pendingUserServiceGen = -1
            }
            launchTouchInitThread(gen) {
                startLegacyFallbackCapture(gen)
            }
        }
    }

    private fun openShizukuProcess(cmd: Array<String>): Process {
        val newProcessMethod = Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        )
        newProcessMethod.isAccessible = true
        return newProcessMethod.invoke(null, cmd, null, null) as Process
    }

    private fun readShizukuCommandText(command: String): String {
        var process: Process? = null
        return try {
            process = openShizukuProcess(arrayOf("sh", "-c", command))
            val output = process.inputStream.bufferedReader().use { it.readText() }
            try {
                process.errorStream.close()
            } catch (_: Exception) {
            }
            process.waitFor()
            output
        } catch (e: Exception) {
            AppLogger.e(this, "TouchReader", "Lỗi chạy lệnh Shizuku: $command", e)
            ""
        } finally {
            try {
                process?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun probeCatEventSize(): Int? {
        var process: Process? = null
        return try {
            process = openShizukuProcess(arrayOf("sh", "-c", "dd if=/system/bin/cat bs=1 count=5 2>/dev/null"))
            val header = ByteArray(5)
            var readTotal = 0
            process.inputStream.use { stream ->
                while (readTotal < header.size) {
                    val n = stream.read(header, readTotal, header.size - readTotal)
                    if (n <= 0) break
                    readTotal += n
                }
            }
            process.waitFor()
            EvdevProtocol.parseElfClassEventSize(header, readTotal)
        } catch (_: Exception) {
            null
        } finally {
            try {
                process?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun calibrateHardwareAndFindDevice(dumpProvider: () -> String): EvdevDeviceInfo {
        try {
            val inputManager = getSystemService(Context.INPUT_SERVICE) as InputManager
            for (id in inputManager.inputDeviceIds) {
                val device = inputManager.getInputDevice(id) ?: continue
                if (!device.isVirtual && (device.sources and InputDevice.SOURCE_TOUCHSCREEN == InputDevice.SOURCE_TOUCHSCREEN)) {
                    val xRange = device.getMotionRange(MotionEvent.AXIS_X)
                    val yRange = device.getMotionRange(MotionEvent.AXIS_Y)
                    if (xRange != null && yRange != null && xRange.max > 100f) {
                        maxRawX = xRange.max
                        maxRawY = yRange.max
                        AppLogger.d(this, "TouchReader", "Thông số màn hình thực tế qua InputManager: $maxRawX x $maxRawY")
                        break
                    }
                }
            }

            val dump = dumpProvider()
            val candidates = EvdevProtocol.parseGeteventDevices(dump)
            val bestDevice = EvdevProtocol.selectBestTouchDevice(candidates)
            if (bestDevice != null) {
                if (bestDevice.maxX > 1f && bestDevice.maxY > 1f) {
                    maxRawX = bestDevice.maxX
                    maxRawY = bestDevice.maxY
                }
                invHwMaxX = 1f / maxRawX
                invHwMaxY = 1f / maxRawY
                return bestDevice
            }
        } catch (e: Exception) {
            AppLogger.e(this, "TouchReader", "Lỗi trong quá trình calibrate Hardware", e)
        }
        return EvdevDeviceInfo("/dev/input/event2", "", maxRawX, maxRawY, hasMtSlot = true)
    }

    private fun startTouchCaptureWithUserService(service: ITouchReaderService, gen: Int) {
        if (!isSessionValid(gen)) return
        AppLogger.d(this, "TouchReader", "Bắt đầu tìm thiết bị /dev/input qua Shizuku UserService...")
        val device = calibrateHardwareAndFindDevice {
            val dump = try {
                service.eventDevicesInfo.orEmpty()
            } catch (_: Exception) {
                ""
            }
            dump.ifBlank { readShizukuCommandText("getevent -p -l") }
        }
        if (!isSessionValid(gen)) return

        AppLogger.i(this, "TouchReader", "Chốt thiết bị đọc cảm ứng: ${device.path} (MaxX=$maxRawX, MaxY=$maxRawY, MtSlot=${device.hasMtSlot}, InitSlot=${device.initialSlot})")
        val pipe = try {
            service.openTouchPipe(device.path)
        } catch (e: Exception) {
            AppLogger.w(this, "TouchReader", "UserService openTouchPipe lỗi (${e.message}), chuyển dự phòng")
            null
        }
        if (pipe == null) {
            if (isSessionValid(gen)) startLegacyFallbackCapture(gen)
            return
        }

        synchronized(touchReaderLock) {
            if (!isSessionValid(gen)) {
                try { pipe.close() } catch (_: Exception) {}
                return
            }
            activePipePfd = pipe
        }

        startBinaryTouchStream(
            inputStream = ParcelFileDescriptor.AutoCloseInputStream(pipe),
            packetSize = EvdevProtocol.COMPACT_EVENT_SIZE,
            payloadOffset = 0,
            device = device,
            gen = gen,
            sourceTag = "UserService-Evdev"
        )
    }

    private fun startLegacyFallbackCapture(gen: Int) {
        if (!isSessionValid(gen)) return
        AppLogger.d(this, "TouchReader", "Bắt đầu tìm thiết bị /dev/input (Fallback)...")
        val device = calibrateHardwareAndFindDevice { readShizukuCommandText("getevent -p -l") }
        if (!isSessionValid(gen)) return

        AppLogger.i(this, "TouchReader", "Chốt thiết bị đọc cảm ứng: ${device.path} (MaxX=$maxRawX, MaxY=$maxRawY)")
        val catEventSize = probeCatEventSize()
        if (!isSessionValid(gen)) return

        if (catEventSize != null) {
            try {
                val process = openShizukuProcess(arrayOf("sh", "-c", "cat ${device.path}"))
                synchronized(touchReaderLock) {
                    if (!isSessionValid(gen)) {
                        process.destroy()
                        return
                    }
                    shizukuProcess = process
                }
                val payloadOffset = if (catEventSize == EvdevProtocol.EVENT_SIZE_64) {
                    EvdevProtocol.PAYLOAD_OFFSET_64
                } else {
                    EvdevProtocol.PAYLOAD_OFFSET_32
                }
                startBinaryTouchStream(
                    inputStream = process.inputStream,
                    packetSize = catEventSize,
                    payloadOffset = payloadOffset,
                    device = device,
                    gen = gen,
                    sourceTag = "cat-raw($catEventSize)"
                )
                return
            } catch (e: Exception) {
                AppLogger.w(this, "TouchReader", "Fallback cat-raw lỗi (${e.message}), thử getevent")
            }
        }

        startTextGeteventStream(device, gen)
    }

    private fun startBinaryTouchStream(
        inputStream: InputStream,
        packetSize: Int,
        payloadOffset: Int,
        device: EvdevDeviceInfo,
        gen: Int,
        sourceTag: String
    ) {
        val hwMaxX = maxRawX
        val hwMaxY = maxRawY
        synchronized(touchReaderLock) {
            if (!isSessionValid(gen)) {
                try { inputStream.close() } catch (_: Exception) {}
                return
            }
            activeDeviceInfo = device
            isReadingEvents = true
        }

        synchronized(touchStateLock) {
            frameDecoder.reset(device.initialSlot, device.hasMtSlot)
        }

        val readerThread = Thread({
            // Keep the reader responsive, but do not starve the UI/compositor.
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
            try {
                val buffer = ByteArray(packetSize * 128)
                var offset = 0
                AppLogger.i(this, "TouchReader", "Bắt đầu stream sự kiện nhị phân không đệm ($sourceTag)")

                while (isReadingEvents && isSessionValid(gen)) {
                    val bytesRead = inputStream.read(buffer, offset, buffer.size - offset)
                    if (bytesRead == -1) break

                    val total = offset + bytesRead
                    val consumed = synchronized(touchStateLock) {
                        EvdevProtocol.unpackEvents(buffer, total, packetSize, payloadOffset) { type, code, value ->
                            if (frameDecoder.onEvent(type, code, value)) {
                                processSyncLocked(hwMaxX, hwMaxY)
                            }
                        }
                    }
                    val rem = total - consumed
                    if (rem > 0) {
                        System.arraycopy(buffer, consumed, buffer, 0, rem)
                    }
                    offset = rem
                }
            } catch (e: Exception) {
                if (isSessionValid(gen)) {
                    AppLogger.e(this, "TouchReader", "Lỗi đọc luồng evdev nhị phân ($sourceTag)", e)
                }
            } finally {
                try { inputStream.close() } catch (_: Exception) {}
                cleanupReaderAfterExit(gen)
            }
        }, "TouchBinaryReader").apply {
            priority = Thread.NORM_PRIORITY
        }

        synchronized(touchReaderLock) {
            if (!isSessionValid(gen)) {
                isReadingEvents = false
                try { inputStream.close() } catch (_: Exception) {}
                return
            }
            eventReaderThread = readerThread
        }
        readerThread.start()
    }

    private fun startTextGeteventStream(device: EvdevDeviceInfo, gen: Int) {
        val hwMaxX = maxRawX
        val hwMaxY = maxRawY
        synchronized(touchReaderLock) {
            if (!isSessionValid(gen)) return
            activeDeviceInfo = device
            isReadingEvents = true
        }

        synchronized(touchStateLock) {
            frameDecoder.reset(device.initialSlot, device.hasMtSlot)
        }

        val readerThread = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
            var inputStream: InputStream? = null
            try {
                val process = openShizukuProcess(arrayOf("sh", "-c", "getevent ${device.path}"))
                synchronized(touchReaderLock) {
                    if (!isSessionValid(gen)) {
                        process.destroy()
                        return@Thread
                    }
                    shizukuProcess = process
                }

                inputStream = process.inputStream
                val buffer = ByteArray(4096)
                var bytesRead: Int

                var type = 0
                var code = 0
                var value = 0
                var hexTemp = 0
                var tokenCount = 0
                var inToken = false

                AppLogger.i(this, "TouchReader", "Bắt đầu stream sự kiện getevent dự phòng")

                while (isReadingEvents && isSessionValid(gen)) {
                    bytesRead = inputStream.read(buffer)
                    if (bytesRead == -1) break

                    synchronized(touchStateLock) {
                        for (i in 0 until bytesRead) {
                            val b = buffer[i]
                            val char = b.toInt().toChar()

                            if (char == ' ' || char == '\t') {
                                if (inToken) {
                                    when (tokenCount) {
                                        0 -> type = hexTemp
                                        1 -> code = hexTemp
                                    }
                                    tokenCount++
                                    hexTemp = 0
                                    inToken = false
                                }
                            } else if (char == '\n' || char == '\r') {
                                if (inToken) {
                                    value = hexTemp
                                    tokenCount++
                                }

                                if (tokenCount >= 3) {
                                    if (frameDecoder.onEvent(type, code, value)) {
                                        processSyncLocked(hwMaxX, hwMaxY)
                                    }
                                }

                                tokenCount = 0
                                hexTemp = 0
                                inToken = false
                                type = 0; code = 0; value = 0

                            } else {
                                val digit = when (char) {
                                    in '0'..'9' -> char - '0'
                                    in 'a'..'f' -> char - 'a' + 10
                                    in 'A'..'F' -> char - 'A' + 10
                                    else -> -1
                                }
                                if (digit != -1) {
                                    hexTemp = (hexTemp shl 4) or digit
                                    inToken = true
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (isSessionValid(gen)) {
                    AppLogger.e(this, "TouchReader", "Lỗi đọc luồng getevent Byte", e)
                }
            } finally {
                try { inputStream?.close() } catch (_: Exception) {}
                cleanupReaderAfterExit(gen)
            }
        }, "TouchGeteventReader").apply {
            priority = Thread.NORM_PRIORITY
        }

        synchronized(touchReaderLock) {
            if (!isSessionValid(gen)) {
                isReadingEvents = false
                return
            }
            eventReaderThread = readerThread
        }
        readerThread.start()
    }

    private fun cleanupReaderAfterExit(gen: Int) {
        val shouldRetry: Boolean
        synchronized(touchReaderLock) {
            if (eventReaderThread === Thread.currentThread()) {
                eventReaderThread = null
            }
            try { activePipePfd?.close() } catch (_: Exception) {}
            activePipePfd = null
            try { shizukuProcess?.destroy() } catch (_: Exception) {}
            shizukuProcess = null
            if (gen == readerGeneration) {
                isReadingEvents = false
            }
            shouldRetry = isRunning && currentInputSource == "touch" && gen == readerGeneration && hasShizukuPermission()
        }
        synchronized(touchStateLock) {
            releaseActiveTouchSlotsLocked()
        }
        if (shouldRetry) {
            mainHandler.removeCallbacks(retryTouchReaderRunnable)
            mainHandler.postDelayed(retryTouchReaderRunnable, 1000L)
        }
    }

    private fun releaseActiveTouchSlotsLocked() {
        val now = SystemClock.uptimeMillis()
        if (::laneOccupants.isInitialized) {
            for (slot in frameDecoder.slots) {
                if (slot.isActive && slot.mappedLane in laneOccupants.indices) {
                    val lane = slot.mappedLane
                    laneOccupants[lane] = (laneOccupants[lane] - 1).coerceAtLeast(0)
                    pendingKeyUpTimes[lane] = now
                    onKeyUp(lane, now)
                }
            }
        }
        frameDecoder.reset(activeDeviceInfo.initialSlot, activeDeviceInfo.hasMtSlot)
        if (isShowTouchesOn) {
            for (pt in SharedTouchData.points) pt.isActive = false
            SharedTouchData.invalidateCallback?.invoke()
        }
    }

    private fun getAutoLanePriority(leftSide: Boolean): IntArray {
        return when (keyMode) {
            4 -> if (leftSide) intArrayOf(1, 0) else intArrayOf(2, 3)
            6 -> if (leftSide) intArrayOf(2, 1, 0) else intArrayOf(3, 4, 5)
            8 -> if (leftSide) intArrayOf(3, 2, 1, 0) else intArrayOf(4, 5, 6, 7)
            10 -> if (leftSide) intArrayOf(3, 2, 1, 0, 8) else intArrayOf(4, 5, 6, 7, 9)
            12 -> if (leftSide) intArrayOf(5, 4, 3, 2, 1, 0) else intArrayOf(6, 7, 8, 9, 10, 11)
            16 -> if (leftSide) intArrayOf(7, 6, 5, 4, 3, 2, 1, 0) else intArrayOf(8, 9, 10, 11, 12, 13, 14, 15)
            else -> {
                val half = keyMode / 2
                if (leftSide) (half - 1 downTo 0).toList().toIntArray()
                else (half until keyMode).toList().toIntArray()
            }
        }
    }

    private fun chooseAutoLane(x: Float): Int {
        val dividerX = cachedPhysWidth * autoHitboxDividerFraction
        val leftSide = x < dividerX
        return getAutoLanePriority(leftSide).firstOrNull { lane ->
            lane in laneOccupants.indices && laneOccupants[lane] == 0
        } ?: -1
    }

    private fun chooseCustomLane(x: Float, y: Float): Int {
        var directHitLane = -1
        for (j in 0 until keyMode) {
            if (x >= hitboxLeft[j] && x < hitboxRight[j] &&
                y >= hitboxTop[j] && y < hitboxBottom[j]) {
                directHitLane = j
                break
            }
        }
        if (directHitLane == -1) return -1
        if (laneOccupants[directHitLane] == 0) return directHitLane

        var nearestEmptyLane = -1
        var minDistanceSq = Float.MAX_VALUE
        val half = keyMode / 2
        val startLane = if (directHitLane < half) 0 else half
        val endLane = if (directHitLane < half) half else keyMode
        for (j in startLane until endLane) {
            if (j == directHitLane || laneOccupants[j] != 0) continue
            if (hitboxRight[j] <= hitboxLeft[j] || hitboxBottom[j] <= hitboxTop[j]) continue
            val dx = x - hitboxCentersX[j]
            val dy = y - hitboxCentersY[j]
            val distSq = dx * dx + dy * dy
            if (distSq < minDistanceSq) {
                minDistanceSq = distSq
                nearestEmptyLane = j
            }
        }
        return nearestEmptyLane
    }

    private fun processSyncLocked(hwMaxX: Float, hwMaxY: Float) {
        val rotation = currentHardwareRotation
        val invHwMaxX = 1f / hwMaxX
        val invHwMaxY = 1f / hwMaxY
        val showTouches = isShowTouchesOn

        if (!::laneOccupants.isInitialized || !::hitboxLeft.isInitialized) return
        val slots = frameDecoder.slots

        for (i in 0 until 32) {
            val slot = slots[i]
            var finalMappedX = -1f
            var finalMappedY = -1f

            if (slot.isActive && (slot.trackingId == -1 || slot.trackingId != slot.activeTrackingId)) {
                val oldLane = slot.mappedLane
                if (oldLane in laneOccupants.indices) {
                    laneOccupants[oldLane]--
                    if (laneOccupants[oldLane] < 0) laneOccupants[oldLane] = 0
                    val upTime = SystemClock.uptimeMillis()
                    pendingKeyUpTimes[oldLane] = upTime
                    onKeyUp(oldLane, upTime)
                }
                slot.mappedLane = -1
                slot.isActive = false
                slot.activeTrackingId = -1
            }

            if (slot.trackingId != -1) {
                var rawMappedX = 0f
                var rawMappedY = 0f

                when (rotation) {
                    Surface.ROTATION_0 -> { rawMappedX = slot.x * invHwMaxX * cachedPhysWidth; rawMappedY = slot.y * invHwMaxY * cachedPhysHeight }
                    Surface.ROTATION_90 -> { rawMappedX = slot.y * invHwMaxY * cachedPhysWidth; rawMappedY = (hwMaxX - slot.x) * invHwMaxX * cachedPhysHeight }
                    Surface.ROTATION_270 -> { rawMappedX = (hwMaxY - slot.y) * invHwMaxY * cachedPhysWidth; rawMappedY = slot.x * invHwMaxX * cachedPhysHeight }
                    Surface.ROTATION_180 -> { rawMappedX = (hwMaxX - slot.x) * invHwMaxX * cachedPhysWidth; rawMappedY = (hwMaxY - slot.y) * invHwMaxY * cachedPhysHeight }
                }
                finalMappedX = rawMappedX - cachedOffsetX
                finalMappedY = rawMappedY - cachedOffsetY

                if (!slot.isActive) {
                    val finalLaneToActivate = if (autoHitboxEnabled) {
                        chooseAutoLane(finalMappedX)
                    } else {
                        chooseCustomLane(finalMappedX, finalMappedY)
                    }

                    if (finalLaneToActivate != -1) {
                        slot.mappedLane = finalLaneToActivate
                        slot.isActive = true
                        slot.activeTrackingId = slot.trackingId
                        laneOccupants[finalLaneToActivate]++
                        val downTime = SystemClock.uptimeMillis()
                        pendingKeyDownTimes[finalLaneToActivate] = downTime
                        onKeyDown(finalLaneToActivate, downTime)

                        recordClick()
                    }
                }
            }

            if (showTouches && i < SharedTouchData.points.size) {
                val sharedPt = SharedTouchData.points[i]
                if (slot.isActive && slot.trackingId != -1) {
                    sharedPt.x = finalMappedX
                    sharedPt.y = finalMappedY
                    sharedPt.isActive = true
                } else {
                    sharedPt.isActive = false
                }
            }
        }
        if (showTouches) {
            SharedTouchData.invalidateCallback?.invoke()
        }
    }

    private fun onKeyDown(lane: Int, eventTime: Long) {
        synchronized(queuedKeyDownTimes[lane]) {
            queuedKeyDownTimes[lane].addLast(eventTime)
        }
        mainHandler.post(keyDownRunnables[lane])
    }

    private fun onKeyUp(lane: Int, eventTime: Long) {
        if (laneOccupants[lane] > 0) return
        synchronized(queuedKeyUpTimes[lane]) {
            queuedKeyUpTimes[lane].addLast(eventTime)
        }
        mainHandler.post(keyUpRunnables[lane])
    }

    fun triggerKeyPressFromKeyboard(lane: Int, isDown: Boolean, eventTime: Long) {
        if (currentInputSource != "keyboard" || lane !in 0 until keyMode) return

        if (Looper.myLooper() == Looper.getMainLooper()) {
            executeKeyPress(lane, isDown, eventTime)
        } else {
            mainHandler.post { executeKeyPress(lane, isDown, eventTime) }
        }
    }

    private fun executeKeyPress(lane: Int, isDown: Boolean, eventTime: Long) {
        // KeyEvent.eventTime uses the same uptime clock as SystemClock.uptimeMillis().
        // Keep the original input timestamp instead of timestamping when the main
        // thread finally runs this callback; otherwise UI/game stalls shift the trail.
        if (isDown) {
            pendingKeyDownTimes[lane] = eventTime
            laneOccupants[lane]++
            keyDownRunnables[lane].run()
            recordClick()
            updateKpsTotalUI(lastRenderedKps, totalClicks)
        } else {
            pendingKeyUpTimes[lane] = eventTime
            laneOccupants[lane]--
            if (laneOccupants[lane] < 0) laneOccupants[lane] = 0
            if (laneOccupants[lane] == 0) keyUpRunnables[lane].run()
        }
    }

    private fun stopReadingTouchEvents(resetServiceCache: Boolean = false) {
        AppLogger.i(this, "TouchReader", "Nhận lệnh dừng chủ động luồng đọc chạm")
        mainHandler.removeCallbacks(userServiceTimeoutRunnable)
        mainHandler.removeCallbacks(retryTouchReaderRunnable)
        val serviceToStop: ITouchReaderService?
        val wasBound: Boolean
        synchronized(touchReaderLock) {
            readerGeneration++
            pendingUserServiceGen = -1
            isReadingEvents = false
            touchInitThread?.interrupt()
            touchInitThread = null
            eventReaderThread?.interrupt()
            try { activePipePfd?.close() } catch (_: Exception) {}
            activePipePfd = null
            try { shizukuProcess?.destroy() } catch (_: Exception) {}
            shizukuProcess = null
            eventReaderThread = null
            serviceToStop = touchReaderService
            wasBound = userServiceBound
            if (resetServiceCache) {
                touchReaderService = null
                userServiceBound = false
            }
        }
        try {
            serviceToStop?.stopReading()
        } catch (_: Exception) {
        }
        if (resetServiceCache && wasBound) {
            try {
                Shizuku.unbindUserService(buildUserServiceArgs(), userServiceConnection, false)
            } catch (_: Exception) {
            }
        }
        synchronized(touchStateLock) {
            releaseActiveTouchSlotsLocked()
        }
    }

    private fun setupViewerView() {
        AppLogger.d(this, "OverlayService", "Tiến hành nạp layout UI cho KeyViewer")
        if (!::wrapper.isInitialized) {
            wrapper = FrameLayout(this).apply {
                visibility = View.VISIBLE; setBackgroundColor(Color.TRANSPARENT)
            }
        }

        if (::viewerContainer.isInitialized) {
            keyTrailView.releaseResources()
            wrapper.removeView(viewerContainer)
        }

        viewerContainer =
            LayoutInflater.from(this).inflate(R.layout.overlay_view, wrapper, false).apply {
                setBackgroundColor(Color.TRANSPARENT)
            }

        keyTrailView = viewerContainer.findViewById(R.id.keyTrailView)
        keyTrailView.setBackgroundColor(Color.TRANSPARENT)
        wrapper.addView(viewerContainer)

        val keysContainer = viewerContainer.findViewById<LinearLayout>(R.id.keysContainer)
        keysContainer.removeAllViews()

        val keyWidth = 55
        val keyHeight = 60

        // ================= ĐỒNG BỘ KHỞI TẠO TẤT CẢ CÁC MODE VÀO KIẾN TRÚC MỚI =================
        // Ẩn khay XML cũ đi
        viewerContainer.findViewById<View>(
            resources.getIdentifier(
                "bottomCountersContainer",
                "id",
                packageName
            )
        )?.visibility = View.GONE

        // Khởi tạo FrameWorkspace bao trùm cho MỌI MODE
        val frameWorkspace = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            tag = "WORKSPACE_${keyMode}K"
        }
        keysContainer.addView(frameWorkspace)

        // Khởi tạo N phím
        for (i in 0 until keyMode) {
            val container = LinearLayout(this).apply {
                layoutParams = FrameLayout.LayoutParams(dpToPxInt(keyWidth), dpToPxInt(keyHeight))
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            }
            val tvLabel = TextView(this).apply {
                layoutParams =
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f); gravity =
                Gravity.CENTER
                text = if (currentInputSource == "keyboard") getAbbreviatedKeyName(
                    sharedPrefs.getString(
                        "key_name_${keyMode}_$i",
                        null
                    )
                ) else (i + 1).toString()
                setTextColor(Color.WHITE); textSize = 20f; typeface = Typeface.DEFAULT_BOLD
            }
            val tvCount = FastCounterView(this).apply {
                layoutParams =
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpToPxInt(20))
                        .apply { bottomMargin = dpToPxInt(4) }
                setCount(keyCounters[i])
            }
            container.addView(tvLabel); container.addView(tvCount); frameWorkspace.addView(container)
            keyContainers[i] = container; keyLabels[i] = tvLabel; keyCountersTv[i] = tvCount
        }

        // ================= TẠO KPS/TOTAL ẢO CHO MỌI MODE =================
        // Layout Ngang (Horizontal) cho 4, 6, 8, 16. Layout Dọc (Vertical) cho 10, 12 vì hẹp
        val isHorizontal = (keyMode == 4 || keyMode == 6 || keyMode == 8 || keyMode == 16)

        val labelParams =
            if (isHorizontal) LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            else LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        val valueParams = if (isHorizontal) LinearLayout.LayoutParams(
            0,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            1f
        )
        else LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )

        // --- HỘP KPS ---
        val newKpsContainer = LinearLayout(this).apply {
            orientation = if (isHorizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            if (isHorizontal) setPadding(dpToPxInt(8), 0, dpToPxInt(12), 0)
        }
        val newTvKpsLabel = TextView(this).apply {
            text = getString(R.string.kps_label) // <-- Sửa ở đây
            gravity =
                if (isHorizontal) (Gravity.START or Gravity.CENTER_VERTICAL) else Gravity.CENTER
            includeFontPadding = false
        }
        val newTvKpsValue = FastCounterView(this).apply {
            formatWithComma = false
            textAlignment = if (keyMode == 10 || keyMode == 12) Paint.Align.CENTER
            else if (isHorizontal) Paint.Align.RIGHT else Paint.Align.CENTER
            setCount(0)
        }
        newKpsContainer.addView(newTvKpsLabel, labelParams)
        newKpsContainer.addView(newTvKpsValue, valueParams)

        // --- HỘP TOTAL ---
        val newTotalContainer = LinearLayout(this).apply {
            orientation = if (isHorizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            if (isHorizontal) setPadding(dpToPxInt(12), 0, dpToPxInt(8), 0)
        }

        // Xử lý riêng cho 4K: Xóa nhãn Total
        val is4K = (keyMode == 4)
        val newTvTotalLabel = TextView(this).apply {
            text = getString(R.string.total_label) // <-- Sửa ở đây
            gravity =
                if (isHorizontal) (Gravity.START or Gravity.CENTER_VERTICAL) else Gravity.CENTER
            includeFontPadding = false
            visibility = if (is4K) View.GONE else View.VISIBLE
        }

        // 4K: Khi nhãn ẩn đi, ép số Value chiếm toàn bộ width để luôn căn sát lề phải
        val totalValueParams = if (is4K) LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ) else valueParams

        val newTvTotalValue = FastCounterView(this).apply {
            formatWithComma = true
            textAlignment = if (keyMode == 10 || keyMode == 12) Paint.Align.CENTER else Paint.Align.RIGHT
            setCount(0)
        }
        newTotalContainer.addView(newTvTotalLabel, labelParams)
        newTotalContainer.addView(newTvTotalValue, totalValueParams)

        // --- KẾT NỐI VÀO FRAME ---
        kpsContainer = newKpsContainer; tvKpsLabel = newTvKpsLabel; tvKpsValue = newTvKpsValue
        totalContainer = newTotalContainer; tvTotalLabel = newTvTotalLabel; tvTotalValue =
            newTvTotalValue

        frameWorkspace.addView(newKpsContainer)
        frameWorkspace.addView(newTotalContainer)
        // =================================================================================

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            wrapper.isForceDarkAllowed = false; viewerContainer.isForceDarkAllowed =
                false; keyTrailView.isForceDarkAllowed = false
        }

        viewerParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED, PixelFormat.TRANSPARENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun loadKeyViewerSettings() {
        AppLogger.d(this, "OverlayService", "Đọc cấu hình Theme và Tọa độ từ SharedPreferences")
        val pref = getSharedPreferences("KeyViewerPrefs", Context.MODE_PRIVATE)
        reloadThemeConfig(pref)

        val x = pref.getFloat("viewer_x", 100f)
        val y = pref.getFloat("viewer_y", 100f)
        val scale = pref.getFloat("viewer_scale", 1.0f)
        val speed = pref.getFloat("trail_speed", 0.8f)
        val limitPx = pref.getInt("trail_limit_px", 300)

        // [KHÓA CỨNG KÍCH THƯỚC: Mặc định 50px chuẩn C#]
        val keyWidth = 55
        val keyHeight = 60
        val keySpacing = pref.getInt("key_spacing", 7)

        val isKeyRainEnabled = pref.getBoolean("theme_keyrain_enabled", true)
        val isShadowEnabled = pref.getBoolean("theme_shadow_enabled", true)
        val isPerformanceShadow = pref.getBoolean("theme_performance_shadow", false)
        val isEdgeFadeRain = pref.getBoolean("theme_edge_fade_rain", false)
        val edgeFadePx = pref.getInt("theme_edge_fade_px", 40).coerceIn(0, 2000)
        val borderWidthDp = pref.getInt("theme_border_width", 2)
        val cornerRadiusDp = pref.getInt("theme_corner_radius", 6)
        val borderPx = (borderWidthDp * resources.displayMetrics.density).toInt()
        val radiusPx = cornerRadiusDp * resources.displayMetrics.density

        val basicColors = ThemeColorStore.basic(pref)
        val activeMode = ThemeColorStore.mode(pref, keyMode)
        val advancedColors = if (activeMode == ThemeColorStore.ADVANCED) Array(keyMode) { i ->
            ThemeColorStore.advanced(pref, keyMode, "key_$i", basicColors)
        } else null
        val kpsColors = if (activeMode == ThemeColorStore.ADVANCED) ThemeColorStore.advanced(pref, keyMode, "kps", basicColors) else basicColors
        val totalColors = if (activeMode == ThemeColorStore.ADVANCED) ThemeColorStore.advanced(pref, keyMode, "total", basicColors) else basicColors

        val bgNormal = try { Color.parseColor(kpsColors.bgNormal) } catch (e: Exception) { Color.BLACK }
        val borderNormal = try { Color.parseColor(kpsColors.borderNormal) } catch (e: Exception) { Color.WHITE }
        val bgPressed = try { Color.parseColor(kpsColors.bgPressed) } catch (e: Exception) { Color.WHITE }
        val borderPressed = try { Color.parseColor(kpsColors.borderPressed) } catch (e: Exception) { Color.WHITE }
        val rainColor = try { Color.parseColor(pref.getString("theme_rain_color", "#FFFFFF")) } catch (e: Exception) { Color.WHITE }
        val shadowColor = try { Color.parseColor(pref.getString("theme_rain_shadow", "#00FFFF")) } catch (e: Exception) { Color.CYAN }
        // THÊM 2 DÒNG NÀY: Khai báo màu hàng 2 (Mặc định là Tím nếu chưa có trong bộ nhớ)
        val rainColor2 = try { Color.parseColor(pref.getString("theme_rain_color_2", "#A78BFA")) } catch (e: Exception) { Color.parseColor("#A78BFA") }
        val shadowColor2 = try { Color.parseColor(pref.getString("theme_rain_shadow_2", "#7C3AED")) } catch (e: Exception) { Color.parseColor("#7C3AED") }

        val keysContainer = viewerContainer.findViewById<LinearLayout>(R.id.keysContainer)
        val showCounters = pref.getBoolean("show_key_counters", false)

        viewerContainer.post {
            viewerContainer.apply { pivotX = 0f; pivotY = 0f; this.x = x; this.y = y; scaleX = scale; scaleY = scale }

            val keyWidth = 55
            val keyHeight = 60

            // [ĐÃ SỬA]: Duyệt qua mảng keyContainers thay vì childCount của Layout cũ
            for (i in 0 until keyMode) {
                val container = keyContainers[i] ?: continue
                val params = container.layoutParams as ViewGroup.MarginLayoutParams

                params.width = dpToPxInt(keyWidth)
                params.height = dpToPxInt(keyHeight)

                if (keyMode != 10) {
                    if (i > 0) params.leftMargin = dpToPxInt(keySpacing) else params.leftMargin = 0
                }

                container.layoutParams = params

                val tvLabel = keyLabels[i]
                val tvCount = keyCountersTv[i]

                if (currentInputSource == "keyboard") tvLabel?.text = getAbbreviatedKeyName(pref.getString("key_name_${keyMode}_$i", null))
                else tvLabel?.text = (i + 1).toString()

                applyThemeToTextView(tvLabel)
                val keyColors = if (activeMode == ThemeColorStore.ADVANCED) ThemeColorStore.advanced(pref, keyMode, "key_$i", basicColors) else basicColors
                tvLabel?.setTextColor(createTextColorStateList(Color.parseColor(keyColors.textNormal), Color.parseColor(keyColors.textPressed)))

                if (tvCount != null) {
                    tvCount.setTypeface(themeTypeface)
                    tvCount.setUnderline(themeIsUnderline)
                    val keyColors = if (activeMode == ThemeColorStore.ADVANCED) ThemeColorStore.advanced(pref, keyMode, "key_$i", basicColors) else basicColors
                    tvCount.setTextColor(createTextColorStateList(Color.parseColor(keyColors.textNormal), Color.parseColor(keyColors.textPressed)))

                    val countSizePx = (themeTextSizeSp * 0.65f) * resources.displayMetrics.scaledDensity
                    tvCount.setTextSize(countSizePx)

                    tvCount.visibility = if (showCounters) View.VISIBLE else View.GONE
                }
                container.background = createAlphaSelector(Color.parseColor(keyColors.bgNormal), Color.parseColor(keyColors.borderNormal), Color.parseColor(keyColors.bgPressed), Color.parseColor(keyColors.borderPressed), borderPx, radiusPx)
            }

            // KÍCH HOẠT LAYOUT ENGINE CHO CÁC MODE ĐA HÀNG
            // KÍCH HOẠT LAYOUT ENGINE CHO TẤT CẢ CÁC MODE
            val frameWorkspace = keysContainer.findViewWithTag<FrameLayout>("WORKSPACE_${keyMode}K")
            if (frameWorkspace != null) {
                if (keyMode == 4 || keyMode == 6 || keyMode == 8) {
                    LayoutEngine.applyStandardLayout(frameWorkspace, keyContainers, dpToPxInt(keyWidth), dpToPxInt(keyHeight), dpToPxInt(keySpacing), kpsContainer, totalContainer, keyMode)
                } else if (keyMode == 10) {
                    LayoutEngine.apply10KJipperLayout(frameWorkspace, keyContainers, dpToPxInt(keyWidth), dpToPxInt(keyHeight), dpToPxInt(keySpacing), kpsContainer, totalContainer)
                } else if (keyMode == 12) {
                    LayoutEngine.apply12KLayout(frameWorkspace, keyContainers, dpToPxInt(keyWidth), dpToPxInt(keyHeight), dpToPxInt(keySpacing), kpsContainer, totalContainer)
                } else if (keyMode == 16) {
                    LayoutEngine.apply16KLayout(frameWorkspace, keyContainers, dpToPxInt(keyWidth), dpToPxInt(keyHeight), dpToPxInt(keySpacing), kpsContainer, totalContainer)
                }
                // Đồng bộ font với các phím: cả nhãn và giá trị dùng cùng typeface/style.
                applyThemeToTextView(tvKpsLabel)
                applyThemeToTextView(tvTotalLabel)
                tvKpsValue?.setTypeface(themeTypeface)
                tvKpsValue?.setUnderline(themeIsUnderline)
                tvTotalValue?.setTypeface(themeTypeface)
                tvTotalValue?.setUnderline(themeIsUnderline)

                // Cỡ chữ counter hẹp hơn ở 10K/12K, giống quy tắc hiển thị hiện tại.
                val kpsTextSizeSp = if (keyMode == 10 || keyMode == 12) themeTextSizeSp * 0.7f else themeTextSizeSp
                tvKpsLabel?.setTextSize(TypedValue.COMPLEX_UNIT_SP, kpsTextSizeSp)
                tvTotalLabel?.setTextSize(TypedValue.COMPLEX_UNIT_SP, kpsTextSizeSp)
                val countSizePx = kpsTextSizeSp * resources.displayMetrics.scaledDensity
                tvKpsValue?.setTextSize(countSizePx)
                tvTotalValue?.setTextSize(countSizePx)
                val counterAlignment = if (keyMode == 10 || keyMode == 12) Paint.Align.CENTER else Paint.Align.RIGHT
                tvKpsValue?.textAlignment = counterAlignment
                tvTotalValue?.textAlignment = counterAlignment

            } else {
                // Áp dụng khoảng cách (Margin) cũ cho các mode khác
                kpsContainer?.let { (it.layoutParams as ViewGroup.MarginLayoutParams).rightMargin = dpToPxInt(keySpacing) }
                viewerContainer.findViewById<View>(R.id.bottomCountersContainer)?.let { (it.layoutParams as ViewGroup.MarginLayoutParams).topMargin = dpToPxInt(keySpacing) }
            }

            kpsContainer?.background = createAlphaSelector(Color.parseColor(kpsColors.bgNormal), Color.parseColor(kpsColors.borderNormal), Color.parseColor(kpsColors.bgPressed), Color.parseColor(kpsColors.borderPressed), borderPx, radiusPx)
            totalContainer?.background = createAlphaSelector(Color.parseColor(totalColors.bgNormal), Color.parseColor(totalColors.borderNormal), Color.parseColor(totalColors.bgPressed), Color.parseColor(totalColors.borderPressed), borderPx, radiusPx)
            kpsContainer?.let { (it.layoutParams as ViewGroup.MarginLayoutParams).rightMargin = dpToPxInt(keySpacing) }
            viewerContainer.findViewById<View>(R.id.bottomCountersContainer)?.let { (it.layoutParams as ViewGroup.MarginLayoutParams).topMargin = dpToPxInt(keySpacing) }

            applyThemeToTextView(tvKpsLabel)
            tvKpsLabel?.setTextColor(Color.parseColor(kpsColors.textNormal))
            tvKpsValue?.setTypeface(themeTypeface)
            tvKpsValue?.setUnderline(themeIsUnderline)
            tvKpsValue?.textAlignment = if (keyMode == 10 || keyMode == 12) Paint.Align.CENTER else Paint.Align.RIGHT
            tvKpsValue?.setTextColor(createTextColorStateList(Color.parseColor(kpsColors.textNormal), Color.parseColor(kpsColors.textPressed)))

            applyThemeToTextView(tvTotalLabel)
            tvTotalLabel?.setTextColor(Color.parseColor(totalColors.textNormal))
            tvTotalValue?.setTypeface(themeTypeface)
            tvTotalValue?.setUnderline(themeIsUnderline)
            tvTotalValue?.textAlignment = if (keyMode == 10 || keyMode == 12) Paint.Align.CENTER else Paint.Align.RIGHT
            tvTotalValue?.setTextColor(createTextColorStateList(Color.parseColor(totalColors.textNormal), Color.parseColor(totalColors.textPressed)))
            updateKpsTotalUI(lastRenderedKps, lastRenderedTotal, force = true)

            keyTrailView.visibility = if (isKeyRainEnabled) View.VISIBLE else View.GONE
            keyTrailView.layoutParams.height = dpToPxInt(limitPx)
            keyTrailView.setParameters(speed, limitPx.toFloat())
            keyTrailView.setThemeColors(Color.parseColor(basicColors.trail), Color.parseColor(basicColors.shadow))
            keyTrailView.setAdvancedColors(advancedColors)
            // THÊM 1 DÒNG NÀY: Truyền màu và kích hoạt bóng cho hàng 2!
            keyTrailView.setRow2ThemeColors(rainColor2, shadowColor2)
            keyTrailView.setShadowConfig(isShadowEnabled, isPerformanceShadow)
            keyTrailView.setEdgeFadeRain(isEdgeFadeRain)
            keyTrailView.setEdgeFadePixels(edgeFadePx.toFloat())
            // trail_limit_px is stored in dp; KeyTrailView renders in physical px.
            keyTrailView.setParameters(speed, dpToPx(limitPx.toFloat()))
            viewerContainer.requestLayout()
        }
    }

    private fun createBoxDrawable(bgColor: Int, borderColor: Int, strokeWidthPx: Int, cornerRadiusPx: Float): android.graphics.drawable.GradientDrawable {
        return android.graphics.drawable.GradientDrawable().apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusPx
            setColor(bgColor)
            setStroke(strokeWidthPx, borderColor)
        }
    }

    private fun createAlphaSelector(
        bgNormal: Int,
        borderNormal: Int,
        bgPressed: Int,
        borderPressed: Int,
        strokePx: Int,
        radiusPx: Float
    ): android.graphics.drawable.StateListDrawable {
        return android.graphics.drawable.StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_pressed),
                createBoxDrawable(bgPressed, borderPressed, strokePx, radiusPx)
            )
            addState(intArrayOf(), createBoxDrawable(bgNormal, borderNormal, strokePx, radiusPx))
        }
    }

    private fun getAbbreviatedKeyName(keyName: String?): String {
        if (keyName.isNullOrBlank()) return "NULL"
        return when (keyName.uppercase()) {
            "SPACE" -> "␣"
            "ENTER" -> "↵"
            "TAB" -> "⇥"
            "DEL" -> "⌫"
            "FORWARD_DEL" -> "⌦"
            "ESCAPE" -> "⎋"
            "CAPS_LOCK" -> "⇪"
            "NUM_LOCK" -> "⇭"
            "SCROLL_LOCK" -> "⇳"
            "INSERT" -> "⎀"
            "PRINT_SCREEN", "SYSRQ" -> "⎙"
            "PAUSE", "BREAK" -> "⏸"
            "MENU", "APP_SWITCH" -> "☰"
            "SHIFT_LEFT" -> "L⇧"
            "SHIFT_RIGHT" -> "R⇧"
            "CTRL_LEFT" -> "L⌃"
            "CTRL_RIGHT" -> "R⌃"
            "ALT_LEFT" -> "L⌥"
            "ALT_RIGHT" -> "R⌥"
            "META_LEFT", "WINDOWS_LEFT" -> "L⊞"
            "META_RIGHT", "WINDOWS_RIGHT" -> "R⊞"
            "UP" -> "↑"
            "DOWN" -> "↓"
            "LEFT" -> "←"
            "RIGHT" -> "→"
            "DPAD_UP" -> "D↑"
            "DPAD_DOWN" -> "D↓"
            "DPAD_LEFT" -> "D←"
            "DPAD_RIGHT" -> "D→"
            "PAGE_UP" -> "⇞"
            "PAGE_DOWN" -> "⇟"
            "HOME", "MOVE_HOME" -> "⇱"
            "END", "MOVE_END" -> "⇲"
            "NUMPAD_0" -> "N0"
            "NUMPAD_1" -> "N1"
            "NUMPAD_2" -> "N2"
            "NUMPAD_3" -> "N3"
            "NUMPAD_4" -> "N4"
            "NUMPAD_5" -> "N5"
            "NUMPAD_6" -> "N6"
            "NUMPAD_7" -> "N7"
            "NUMPAD_8" -> "N8"
            "NUMPAD_9" -> "N9"
            "NUMPAD_ENTER" -> "N↵"
            "NUMPAD_ADD" -> "N+"
            "NUMPAD_SUBTRACT" -> "N-"
            "NUMPAD_MULTIPLY" -> "N×"
            "NUMPAD_DIVIDE" -> "N÷"
            "NUMPAD_DOT" -> "N."
            "NUMPAD_COMMA" -> "N,"
            "NUMPAD_EQUALS" -> "N="
            "MINUS" -> "-"
            "EQUALS" -> "="
            "PLUS" -> "+"
            "GRAVE" -> "`"
            "BACKSLASH" -> "\\"
            "COMMA" -> ","
            "PERIOD" -> "."
            "SLASH" -> "/"
            "LEFT_BRACKET" -> "["
            "RIGHT_BRACKET" -> "]"
            "SEMICOLON" -> ";"
            "APOSTROPHE" -> "'"
            else -> if (keyName.length > 3) keyName.substring(0, 3) else keyName
        }
    }

    private fun getHitboxKey(index: Int, type: String): String {
        val id = index + 1
        return if (keyMode == 6) "hitbox_${id}_$type"
        else "hitbox_" + (when(type) { "x" -> "left_"; "y" -> "top_"; "w" -> "width_"; "h" -> "height_"; else -> "" }) + "${keyMode}_$index"
    }

    private fun loadHitboxesFromPrefs() {
        val pref = getSharedPreferences("HitboxPrefs", Context.MODE_PRIVATE)
        val autoEnabled = pref.getBoolean("hitbox_auto_mode", false)
        val autoDivider = pref.getFloat("hitbox_auto_divider_fraction", 0.5f).coerceIn(0.12f, 0.88f)
        val checkKey = getHitboxKey(0, "x")

        if (!pref.contains(checkKey)) {
            AppLogger.d(this, "Hitbox", "Hitbox chưa được thiết lập, tiến hành sinh tự động")
            val editor = pref.edit()
            val screenWidth = absMaxScreenDim
            val screenHeight = absMinScreenDim
            val offsetPx = dpToPx(20f)
            val paddingPx = dpToPx(40f)

            if (keyMode == 6) {
                val w1 = screenWidth * 0.10f; val w2 = screenWidth * 0.15f; val w3 = screenWidth * 0.25f
                val widths = floatArrayOf(w1, w2, w3, w3, w2, w1)
                var currentX = 0f
                for (i in 0 until 6) {
                    val w = widths[i]
                    editor.putFloat("hitbox_${i+1}_x", currentX - offsetPx)
                    editor.putFloat("hitbox_${i+1}_y", -offsetPx)
                    editor.putInt("hitbox_${i+1}_w", (w + paddingPx).toInt())
                    editor.putInt("hitbox_${i+1}_h", (screenHeight + paddingPx).toInt())
                    currentX += w
                }
            } else {
                val colWidth = screenWidth / keyMode
                for (i in 0 until keyMode) {
                    editor.putFloat(getHitboxKey(i, "x"), (i * colWidth) - offsetPx)
                    editor.putFloat(getHitboxKey(i, "y"), -offsetPx)
                    editor.putInt(getHitboxKey(i, "w"), (colWidth + paddingPx).toInt())
                    editor.putInt(getHitboxKey(i, "h"), (screenHeight + paddingPx).toInt())
                }
            }
            editor.apply()
        }

        synchronized(touchStateLock) {
            autoHitboxEnabled = autoEnabled
            autoHitboxDividerFraction = autoDivider
            for (i in 0 until keyMode) {
                val x = pref.getFloat(getHitboxKey(i, "x"), 0f)
                val y = pref.getFloat(getHitboxKey(i, "y"), 0f)
                val w = pref.getInt(getHitboxKey(i, "w"), 0)
                val h = pref.getInt(getHitboxKey(i, "h"), 0)

                hitboxLeft[i] = x
                hitboxRight[i] = x + w
                hitboxTop[i] = y
                hitboxBottom[i] = y + h

                hitboxCentersX[i] = x + (w / 2f)
                hitboxCentersY[i] = y + (h / 2f)
            }
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun updateNotification() {
        val flag = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingKeyViewer = PendingIntent.getService(this, 1, Intent(this, OverlayService::class.java).apply { action = ACTION_TOGGLE_KEY_VIEWER }, flag)
        val pendingTouches = if (SharedTouchData.invalidateCallback != null) {
            PendingIntent.getService(this, 2, Intent(this, OverlayService::class.java).apply { action = ACTION_TOGGLE_TOUCHES }, flag)
        } else {
            PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java).apply {
                action = "ACTION_PROMPT_ACCESSIBILITY"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra("EXTRA_SHOW_ACC_PROMPT", true)
            }, flag)
        }
        val pendingOpenApp = PendingIntent.getActivity(this, 3, Intent(this, MainActivity::class.java).apply {
            action = ACTION_OPEN_APP
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }, flag)

        val notificationBuilder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_key)
            .setContentTitle(getString(R.string.notif_content_title))
            .setContentText(getString(R.string.notif_content_text))
            .setOngoing(true).setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, if (isKeyViewerOn) getString(R.string.notif_toggle_on) else getString(R.string.notif_toggle_off), pendingKeyViewer)

        if (currentInputSource == "touch") notificationBuilder.addAction(0, if (isShowTouchesOn) getString(R.string.notif_hide_touches) else getString(R.string.notif_show_touches), pendingTouches)
        notificationBuilder.addAction(0, getString(R.string.notif_open_app), pendingOpenApp)

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notificationBuilder.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, notificationBuilder.build())
            }
        } catch (e: Exception) {
            AppLogger.e(this, "OverlayService", "Lỗi startForeground notification", e)
        }
    }

    // A requested overlay can wait for Android to connect Accessibility. Only this
    // service retains that intent; the host never queues views from a dead owner.
    private val retryOverlayRunnable = Runnable {
        if (isRunning && isKeyViewerOn && !isOverlayShowing) tryShowOverlay()
    }

    fun onAccessibilityHostConnected() {
        if (!isRunning || !::wrapper.isInitialized) return
        // Re-evaluate auto-show after reconnect even if the foreground app has not changed.
        if (!isManualOverride) lastForegroundApp = ""
        if (isKeyViewerOn) tryShowOverlay()
        updateNotification()
    }

    fun onAccessibilityHostDisconnected() {
        isOverlayShowing = false
        isShowTouchesOn = false
        if (currentInputSource == "keyboard") {
            for (i in 0 until keyMode) {
                laneOccupants[i] = 0
                keyUpRunnables[i].run()
            }
        }
        if (isKeyViewerOn) {
            mainHandler.removeCallbacks(retryOverlayRunnable)
            mainHandler.postDelayed(retryOverlayRunnable, 500)
        }
        updateNotification()
    }

    private fun updateAccessibilityOverlayLayout() {
        isOverlayShowing = TouchRendererService.connectedInstance
            ?.showKeyViewer(wrapper, viewerParams) == true
        if (!isOverlayShowing && isKeyViewerOn) {
            mainHandler.removeCallbacks(retryOverlayRunnable)
            mainHandler.postDelayed(retryOverlayRunnable, 500)
        }
    }

    private fun tryShowOverlay(): Boolean {
        mainHandler.removeCallbacks(retryOverlayRunnable)
        if (!isRunning) return false
        if (!TouchRendererService.isEnabled(this)) {
            isKeyViewerOn = false
            hideOverlay()
            Toast.makeText(this, getString(R.string.overlay_accessibility_required), Toast.LENGTH_LONG).show()
            updateNotification()
            return false
        }
        if (AppState.isAppVisible || resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE) {
            isKeyViewerOn = false
            hideOverlay()
            updateNotification()
            return false
        }
        val host = TouchRendererService.connectedInstance
        if (host == null) {
            // Enabled is not connected. Wait without creating an application overlay.
            mainHandler.postDelayed(retryOverlayRunnable, 500)
            return true
        }
        isOverlayShowing = host.showKeyViewer(wrapper, viewerParams)
        if (isOverlayShowing) {
            wrapper.post { if (isRunning && isOverlayShowing) updateDisplayMetricsCache() }
        } else {
            mainHandler.postDelayed(retryOverlayRunnable, 500)
        }
        return true
    }

    private fun hideOverlay() {
        mainHandler.removeCallbacks(retryOverlayRunnable)
        if (isOverlayShowing) {
            val editor = sharedPrefs.edit()
            editor.putInt("TOTAL_CLICKS", totalClicks)
            for (i in 0 until keyMode) editor.putInt("KEY_COUNT_${keyMode}_$i", keyCounters[i])
            editor.apply()
        }
        if (::wrapper.isInitialized) {
            TouchRendererService.connectedInstance?.removeKeyViewer(wrapper)
        }
        isOverlayShowing = false
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLogger.d(this, "OverlayService", "Cấu hình thiết bị thay đổi (Orientation: ${newConfig.orientation})")
        if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) {
            if (isKeyViewerOn) { hideOverlay(); isKeyViewerOn = false }
            if (isShowTouchesOn) { isShowTouchesOn = false; SharedTouchData.invalidateCallback?.invoke() }
            updateNotification()
        }
        if (isOverlayShowing) wrapper.post { updateDisplayMetricsCache() }

        try {
            @Suppress("DEPRECATION") val newRotation = windowManager.defaultDisplay.rotation
            if (newRotation != currentHardwareRotation) {
                AppLogger.d(this, "OverlayService", "Màn hình xoay vật lý từ $currentHardwareRotation sang $newRotation")
                currentHardwareRotation = newRotation
                cachedHardwareRotation = newRotation
                updateDisplayMetricsCache()
                loadKeyViewerSettings()
                if (isOverlayShowing && wrapper.parent != null) updateAccessibilityOverlayLayout()
            }
        } catch (e: Exception) { }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_FOREGROUND -> {
                AppLogger.i(this, "OverlayService", "Lệnh start Foreground Service")
                updateNotification()
            }
            ACTION_TOGGLE_KEY_VIEWER -> {
                AppLogger.i(this, "OverlayService", "Nút gạt Bật/Tắt Overlay trên thông báo được ấn")
                isManualOverride = true
                if (isKeyViewerOn) { hideOverlay(); isKeyViewerOn = false }
                else if (tryShowOverlay()) isKeyViewerOn = true
                updateNotification()
            }
            ACTION_TOGGLE_TOUCHES -> {
                AppLogger.i(this, "OverlayService", "Nút gạt Bật/Tắt Hiển thị Chạm trên thông báo được ấn")
                isShowTouchesOn = if (isShowTouchesOn) { SharedTouchData.invalidateCallback?.invoke(); false }
                else SharedTouchData.invalidateCallback != null
                updateNotification()
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        AppLogger.i(this, "OverlayService", "=== DỪNG VÀ HỦY SERVICE ===")
        val savedTotal = synchronized(kpsLock) {
            // A reader still finishing a frame must not restart the timer after teardown.
            kpsStopped = true
            kpsUpdateScheduled = false
            totalClicks
        }
        val editor = sharedPrefs.edit()
        editor.putInt("TOTAL_CLICKS", savedTotal)
        for (i in 0 until keyMode) editor.putInt("KEY_COUNT_${keyMode}_$i", keyCounters[i])
        editor.apply()
        isRunning = false
        instanceRef = null
        mainHandler.removeCallbacksAndMessages(null)
        Shizuku.removeBinderReceivedListener(shizukuBinderReceivedListener)
        Shizuku.removeBinderDeadListener(shizukuBinderDeadListener)
        stopReadingTouchEvents(resetServiceCache = true)
        try { unregisterReceiver(editReceiver); unregisterReceiver(resetTotalReceiver) } catch (e: Exception) {}
        if (::keyTrailView.isInitialized) keyTrailView.releaseResources()
        isKeyViewerOn = false
        if (::wrapper.isInitialized) {
            TouchRendererService.connectedInstance?.removeKeyViewer(wrapper)
        }
        isOverlayShowing = false
    }

    private fun recordClick() {
        synchronized(kpsLock) {
            if (kpsStopped) return
            // Capture time under the lock so concurrent producers remain ordered.
            kpsTimestamps[kpsHead] = SystemClock.uptimeMillis()
            kpsHead = (kpsHead + 1) and 255
            if (kpsHead == kpsTail) kpsTail = (kpsTail + 1) and 255
            totalClicks++

            if (!kpsUpdateScheduled) {
                kpsUpdateScheduled = true
                mainHandler.post(kpsUpdateRunnable)
            }
        }
    }

    private val kpsUpdateRunnable = object : Runnable {
        override fun run() {
            val currentKps: Int
            val currentTotal: Int
            synchronized(kpsLock) {
                if (kpsStopped) return
                val currentTime = SystemClock.uptimeMillis()
                while (kpsTail != kpsHead && currentTime - kpsTimestamps[kpsTail] > 1000) {
                    kpsTail = (kpsTail + 1) and 255
                }
                currentKps = (kpsHead - kpsTail) and 255
                currentTotal = totalClicks
                // Check emptiness and disarm atomically with producers: no lost wakeup.
                if (kpsTail != kpsHead) {
                    mainHandler.postDelayed(this, 100)
                } else {
                    kpsUpdateScheduled = false
                }
            }
            // Only the main thread renders; never hold the producer lock for UI work.
            updateKpsTotalUI(currentKps, currentTotal)
        }
    }

    private val kpsUiUpdateRunnable = Runnable {
        try {
            tvKpsValue?.setCount(lastRenderedKps)
            tvTotalValue?.setCount(lastRenderedTotal)
        } catch (e: Exception) {}
    }

    private fun updateKpsTotalUI(kps: Int, total: Int, force: Boolean = false) {
        if (!force && kps == lastRenderedKps && total == lastRenderedTotal) return
        lastRenderedKps = kps; lastRenderedTotal = total

        mainHandler.removeCallbacks(kpsUiUpdateRunnable)
        mainHandler.post(kpsUiUpdateRunnable)
    }
}