package com.quyetgd.keyvieweroverlay

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import java.io.PrintWriter
import java.io.StringWriter

class MyApplication : Application() {

    private var startedActivities = 0

    override fun onCreate() {
        super.onCreate()

        AppLogger.log(this, "=== APP STARTED ===")
        AppLogger.log(this, "Device: ${Build.MANUFACTURER} ${Build.MODEL}")
        AppLogger.log(this, "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")

        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                if (startedActivities == 1) {
                    AppLogger.log(this@MyApplication, "=== APP FOREGROUND ===")
                }
            }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                if (startedActivities == 0) {
                    AppLogger.log(this@MyApplication, "=== APP BACKGROUND ===")
                }
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val stackTrace = sw.toString()
                // Must commit synchronously before the process terminates.
                getSharedPreferences(KeyViewerPreferences.PREFS_CRASH, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KeyViewerPreferences.KEY_CRASH_LOG, stackTrace)
                    .commit()
            } catch (_: Throwable) {
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}
