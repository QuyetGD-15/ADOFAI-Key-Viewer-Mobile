package com.quyetgd.keyvieweroverlay.input

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Handler
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Queries UsageStatsManager off the main thread so periodic auto-show checks never stall
 * overlay rendering or touch feedback.
 */
class ForegroundAppMonitor(
    context: Context,
    private val mainHandler: Handler,
    private val onAppObserved: (packageName: String) -> Unit
) {
    private val usageStatsManager =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "ForegroundAppMonitor").apply { isDaemon = true }
    }
    private val sharedEvent = UsageEvents.Event()

    @Volatile private var started = false
    @Volatile private var lastObservedApp = ""
    @Volatile private var latestEffectiveApp = ""
    @Volatile private var lastQueryTimeMs = 0L
    private var scheduledTask: ScheduledFuture<*>? = null

    private val dispatchRunnable = Runnable {
        if (started) {
            onAppObserved(latestEffectiveApp)
        }
    }

    fun start() {
        if (started || executor.isShutdown) return
        started = true
        lastQueryTimeMs = 0L
        scheduledTask = executor.scheduleWithFixedDelay(
            { pollOnce() },
            0L,
            POLL_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        )
    }

    fun stop() {
        started = false
        scheduledTask?.cancel(false)
        scheduledTask = null
        lastObservedApp = ""
        latestEffectiveApp = ""
        lastQueryTimeMs = 0L
        mainHandler.removeCallbacks(dispatchRunnable)
    }

    fun resetKnownApp() {
        lastObservedApp = ""
        latestEffectiveApp = ""
        lastQueryTimeMs = 0L
    }

    fun forcePoll() {
        if (!started || executor.isShutdown) return
        executor.execute { pollOnce() }
    }

    fun shutdown() {
        stop()
        executor.shutdownNow()
    }

    private fun pollOnce() {
        if (!started) return
        val now = System.currentTimeMillis()
        // First query looks back further so already-running games are detected immediately.
        val beginTime = if (lastObservedApp.isEmpty() || lastQueryTimeMs == 0L) {
            now - INITIAL_LOOKBACK_MS
        } else {
            maxOf(lastQueryTimeMs - OVERLAP_MS, now - STEADY_LOOKBACK_MS)
        }
        val latest = queryLatestForegroundPackage(beginTime, now)
        lastQueryTimeMs = now

        val effectiveApp = if (latest.isEmpty() || latest == SYSTEM_UI_PACKAGE) {
            lastObservedApp
        } else {
            lastObservedApp = latest
            latest
        }
        latestEffectiveApp = effectiveApp
        mainHandler.post(dispatchRunnable)
    }

    private fun queryLatestForegroundPackage(beginTime: Long, endTime: Long): String {
        return try {
            val events = usageStatsManager.queryEvents(beginTime, endTime)
            var latestApp = ""
            while (events.hasNextEvent()) {
                events.getNextEvent(sharedEvent)
                if (sharedEvent.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    val pkg = sharedEvent.packageName
                    if (!pkg.isNullOrEmpty()) {
                        latestApp = pkg
                    }
                }
            }
            latestApp
        } catch (_: SecurityException) {
            ""
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        private const val POLL_INTERVAL_MS = 1200L
        private const val INITIAL_LOOKBACK_MS = 10 * 60 * 1000L
        private const val STEADY_LOOKBACK_MS = 10_000L
        private const val OVERLAP_MS = 2_000L
        private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    }
}
