package com.quyetgd.keyvieweroverlay

import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

object GitHubUpdateManager {
    private const val GITHUB_OWNER = "QuyetGD-15"
    private const val GITHUB_REPO = "ADOFAI-Key-Viewer-Mobile"
    private const val API_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    @Volatile private var hasAutoCheckedThisSession = false
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun checkForUpdate(activity: Activity, manual: Boolean = false) {
        if (!manual && hasAutoCheckedThisSession) return
        if (!manual) hasAutoCheckedThisSession = true

        val appContext = activity.applicationContext
        val activityRef = WeakReference(activity)
        thread(name = "GitHubUpdateCheck") {
            var connection: HttpURLConnection? = null
            try {
                val url = URL(API_URL)
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 10_000
                    requestMethod = "GET"
                    setRequestProperty("Accept", "application/vnd.github.v3+json")
                    setRequestProperty("User-Agent", "${appContext.packageName}/update-checker")
                }

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }
                    val jsonObject = JSONObject(response)
                    val latestVersionTag = jsonObject.optString("tag_name", "").trim()
                    val releaseNotes = jsonObject.optString("body", "")
                    val assets = jsonObject.optJSONArray("assets")

                    var apkUrl: String? = null
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.optJSONObject(i) ?: continue
                            val name = asset.optString("name", "")
                            val downloadUrl = asset.optString("browser_download_url", "")
                            if (downloadUrl.isNotEmpty() && name.endsWith(".apk", ignoreCase = true)) {
                                apkUrl = downloadUrl
                                break
                            }
                        }
                        if (apkUrl == null && assets.length() > 0) {
                            apkUrl = assets.optJSONObject(0)?.optString("browser_download_url", "")?.takeIf { it.isNotEmpty() }
                        }
                    }

                    val currentVersion = try {
                        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "1.0.0"
                    } catch (_: Exception) {
                        "1.0.0"
                    }

                    if (latestVersionTag.isNotEmpty() && apkUrl != null && isNewerVersion(latestVersionTag, currentVersion)) {
                        val resolvedUrl = apkUrl
                        mainHandler.post {
                            val currentActivity = activityRef.get()
                            if (currentActivity != null && !currentActivity.isFinishing && !currentActivity.isDestroyed) {
                                showUpdateDialog(currentActivity, latestVersionTag, releaseNotes, resolvedUrl)
                            }
                        }
                    } else if (manual) {
                        mainHandler.post {
                            val currentActivity = activityRef.get()
                            if (currentActivity != null && !currentActivity.isFinishing && !currentActivity.isDestroyed) {
                                Toast.makeText(
                                    currentActivity,
                                    currentActivity.getString(R.string.update_up_to_date, currentVersion),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                } else if (manual) {
                    notifyCheckFailed(activityRef)
                }
            } catch (_: Exception) {
                if (manual) notifyCheckFailed(activityRef)
            } finally {
                connection?.disconnect()
            }
        }
    }

    internal fun isNewerVersion(latestRaw: String, currentRaw: String): Boolean {
        val latestParts = parseVersionParts(latestRaw)
        val currentParts = parseVersionParts(currentRaw)
        val maxLen = maxOf(latestParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val l = latestParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (l != c) return l > c
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
        return cleaned.split('.').mapNotNull { part ->
            part.takeWhile { it.isDigit() }.toIntOrNull()
        }
    }

    private fun notifyCheckFailed(activityRef: WeakReference<Activity>) {
        mainHandler.post {
            val currentActivity = activityRef.get()
            if (currentActivity != null && !currentActivity.isFinishing && !currentActivity.isDestroyed) {
                Toast.makeText(
                    currentActivity,
                    currentActivity.getString(R.string.update_check_failed),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun showUpdateDialog(activity: Activity, version: String, notes: String, downloadUrl: String) {
        val dialogView = activity.layoutInflater.inflate(R.layout.dialog_update, null)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(dialogView)
            .setCancelable(false)
            .create()

        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val tvUpdateTitle = dialogView.findViewById<TextView>(R.id.tvUpdateTitle)
        val tvUpdateNotes = dialogView.findViewById<TextView>(R.id.tvUpdateNotes)
        val btnLater = dialogView.findViewById<MaterialButton>(R.id.btnLater)
        val btnUpdateNow = dialogView.findViewById<MaterialButton>(R.id.btnUpdateNow)

        tvUpdateTitle.text = activity.getString(R.string.update_available_title, version)
        tvUpdateNotes.text = activity.getString(R.string.update_available_msg, notes)
        btnLater.text = activity.getString(R.string.update_btn_later)
        btnUpdateNow.text = activity.getString(R.string.update_btn_now)

        btnLater.setOnClickListener { dialog.dismiss() }
        btnUpdateNow.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !activity.packageManager.canRequestPackageInstalls()
            ) {
                Toast.makeText(
                    activity,
                    activity.getString(R.string.update_install_permission_required),
                    Toast.LENGTH_LONG
                ).show()
                try {
                    activity.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
                    )
                } catch (_: Exception) {
                }
                return@setOnClickListener
            }
            downloadAndInstallUpdate(activity, downloadUrl, version)
            dialog.dismiss()
        }

        dialog.show()
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.9f).toInt(),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun downloadAndInstallUpdate(context: Context, url: String, version: String) {
        val appContext = context.applicationContext
        Toast.makeText(appContext, appContext.getString(R.string.update_toast_downloading), Toast.LENGTH_SHORT).show()

        val safeVersion = version.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val request = DownloadManager.Request(Uri.parse(url)).apply {
            setTitle(appContext.getString(R.string.update_notif_title))
            setDescription(appContext.getString(R.string.update_notif_desc, version))
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            setDestinationInExternalFilesDir(appContext, Environment.DIRECTORY_DOWNLOADS, "ADOFAI_Key_Viewer_$safeVersion.apk")
            setAllowedOverMetered(true)
            setAllowedOverRoaming(true)
        }

        val downloadManager = appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = downloadManager.enqueue(request)

        val onComplete = object : BroadcastReceiver() {
            override fun onReceive(ctxt: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
                if (id != downloadId) return
                try {
                    ctxt.unregisterReceiver(this)
                } catch (_: Exception) {
                }

                val query = DownloadManager.Query().setFilterById(downloadId)
                val succeeded = downloadManager.query(query)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                        statusIdx >= 0 && cursor.getInt(statusIdx) == DownloadManager.STATUS_SUCCESSFUL
                    } else false
                } == true

                if (succeeded) {
                    val uri = downloadManager.getUriForDownloadedFile(downloadId)
                    if (uri != null) {
                        installApk(ctxt, uri)
                    } else {
                        Toast.makeText(ctxt, ctxt.getString(R.string.update_error_install), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            appContext.registerReceiver(onComplete, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            appContext.registerReceiver(onComplete, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
        }
    }

    private fun installApk(context: Context, apkUri: Uri) {
        try {
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
        } catch (_: Exception) {
            Toast.makeText(context, context.getString(R.string.update_error_install), Toast.LENGTH_LONG).show()
        }
    }
}
