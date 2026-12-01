package com.quyetgd.keyvieweroverlay

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

object AppLogger {
    private const val LOG_FILE_NAME = "app_execution_log.txt"
    private const val OLD_LOG_FILE_NAME = "app_execution_log_old.txt"
    private const val MAX_LOG_SIZE = 2 * 1024 * 1024L

    private val diskIoExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "AppLoggerIO").apply { isDaemon = true }
    }
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val reusableDate = Date()
    private val lineBuilder = StringBuilder(128)
    private var cachedFilesDir: File? = null
    private var cachedLogFile: File? = null
    private var cachedOldLogFile: File? = null

    enum class Level(val label: String) {
        DEBUG("DEBUG"),
        INFO("INFO "),
        WARN("WARN "),
        ERROR("ERROR")
    }

    fun log(context: Context, message: String) {
        writeLog(context, Level.INFO, "App", message)
    }

    fun d(context: Context, tag: String, message: String) {
        writeLog(context, Level.DEBUG, tag, message)
        Log.d(tag, message)
    }

    fun i(context: Context, tag: String, message: String) {
        writeLog(context, Level.INFO, tag, message)
        Log.i(tag, message)
    }

    fun w(context: Context, tag: String, message: String) {
        writeLog(context, Level.WARN, tag, message)
        Log.w(tag, message)
    }

    fun e(context: Context, tag: String, message: String, throwable: Throwable? = null) {
        val fullMessage = if (throwable != null) {
            "$message\n${Log.getStackTraceString(throwable)}"
        } else {
            message
        }
        writeLog(context, Level.ERROR, tag, fullMessage)
        Log.e(tag, message, throwable)
    }

    private fun writeLog(context: Context, level: Level, tag: String, message: String) {
        val appContext = context.applicationContext
        val nowMs = System.currentTimeMillis()
        diskIoExecutor.execute {
            try {
                val filesDir = cachedFilesDir ?: appContext.filesDir.also { cachedFilesDir = it }
                val currentFile = cachedLogFile ?: File(filesDir, LOG_FILE_NAME).also { cachedLogFile = it }
                if (currentFile.exists() && currentFile.length() > MAX_LOG_SIZE) {
                    val oldFile = cachedOldLogFile ?: File(filesDir, OLD_LOG_FILE_NAME).also { cachedOldLogFile = it }
                    if (oldFile.exists()) oldFile.delete()
                    currentFile.renameTo(oldFile)
                }

                reusableDate.time = nowMs
                lineBuilder.setLength(0)
                lineBuilder.append('[')
                    .append(dateFormat.format(reusableDate))
                    .append("] [")
                    .append(level.label)
                    .append("] [")
                    .append(tag)
                    .append("] ")
                    .append(message)
                    .append('\n')

                FileOutputStream(currentFile, true).use { out ->
                    out.write(lineBuilder.toString().toByteArray(Charsets.UTF_8))
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Blocking streaming export; the caller must use an IO dispatcher and owns [output].
     */
    suspend fun copyLogTo(context: Context, output: OutputStream) {
        val coroutineContext = currentCoroutineContext()
        coroutineContext.ensureActive()
        val file = File(context.applicationContext.filesDir, LOG_FILE_NAME)
        val reader = try {
            if (!file.exists()) return
            file.bufferedReader(Charsets.UTF_8)
        } catch (_: Exception) {
            return
        }
        var snapshot: File? = null
        try {
            val sourceReadSucceeded = reader.use { input ->
                val stagedFile = File.createTempFile("log_export_", ".tmp", context.cacheDir)
                snapshot = stagedFile
                stagedFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                    val buffer = CharArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = try {
                            input.read(buffer)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            return@use false
                        }
                        if (count < 0) break
                        writer.write(buffer, 0, count)
                    }
                    true
                }
            }
            if (!sourceReadSucceeded) return
            snapshot!!.inputStream().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    output.write(buffer, 0, count)
                }
            }
        } finally {
            snapshot?.delete()
        }
    }
}
