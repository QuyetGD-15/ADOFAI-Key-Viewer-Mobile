package com.quyetgd.keyvieweroverlay.input

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.hardware.input.InputManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.view.InputDevice
import android.view.MotionEvent
import com.quyetgd.keyvieweroverlay.AppLogger
import com.quyetgd.keyvieweroverlay.EvdevDeviceInfo
import com.quyetgd.keyvieweroverlay.EvdevFrameDecoder
import com.quyetgd.keyvieweroverlay.EvdevProtocol
import com.quyetgd.keyvieweroverlay.ITouchReaderService
import com.quyetgd.keyvieweroverlay.TouchReaderUserService
import com.quyetgd.keyvieweroverlay.TouchSlotState
import rikka.shizuku.Shizuku
import java.io.InputStream

/**
 * Manages Shizuku-backed evdev touch capture (UserService fast path, raw `cat` fallback,
 * and text `getevent` fallback) isolated from overlay rendering and service lifecycle.
 */
class TouchCaptureManager(
    private val context: Context,
    private val mainHandler: Handler,
    private val listener: Listener
) {
    interface Listener {
        fun onSyncFrame(
            slots: Array<TouchSlotState>,
            minX: Float,
            maxX: Float,
            minY: Float,
            maxY: Float
        )

        fun onCaptureReset()
    }

    private val frameDecoder = EvdevFrameDecoder()
    private val frameLock = Any()
    private val readerLock = Any()

    @Volatile private var active = false
    @Volatile private var isReadingEvents = false

    private var eventReaderThread: Thread? = null
    private var touchInitThread: Thread? = null
    private var shizukuProcess: Process? = null
    private var activePipePfd: ParcelFileDescriptor? = null
    private var touchReaderService: ITouchReaderService? = null
    private var userServiceBound = false
    private var readerGeneration = 0
    private var pendingUserServiceGen = -1
    private var activeDeviceInfo = EvdevDeviceInfo("/dev/input/event2", "", 1f, 1f, hasMtSlot = true)

    private var minRawX = 0f
    private var maxRawX = 1f
    private var minRawY = 0f
    private var maxRawY = 1f

    private val retryTouchReaderRunnable = Runnable {
        if (active && hasShizukuPermission()) {
            start()
        }
    }

    private val userServiceTimeoutRunnable = Runnable {
        val timedOutGen: Int
        synchronized(readerLock) {
            timedOutGen = pendingUserServiceGen
            if (!active || timedOutGen != readerGeneration || isReadingEvents ||
                touchInitThread?.isAlive == true || eventReaderThread?.isAlive == true
            ) {
                return@Runnable
            }
            pendingUserServiceGen = -1
        }
        AppLogger.w(context, TAG, "UserService bind timeout, falling back to raw evdev stream")
        unbindUserServiceSafely(remove = true)
        launchTouchInitThread(timedOutGen) {
            startLegacyFallbackCapture(timedOutGen)
        }
    }

    private val userServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val service = ITouchReaderService.Stub.asInterface(binder)
            val targetGen: Int
            synchronized(readerLock) {
                touchReaderService = service
                mainHandler.removeCallbacks(userServiceTimeoutRunnable)
                if (!active || pendingUserServiceGen != readerGeneration || isReadingEvents ||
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
            synchronized(readerLock) {
                touchReaderService = null
            }
        }
    }

    fun hasShizukuPermission(): Boolean = try {
        Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Exception) {
        false
    }

    fun start() {
        active = true
        if (!hasShizukuPermission()) return
        val existingService: ITouchReaderService?
        val gen: Int
        synchronized(readerLock) {
            if (!active) return
            if (isReadingEvents || touchInitThread?.isAlive == true ||
                eventReaderThread?.isAlive == true || pendingUserServiceGen != -1
            ) {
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
            synchronized(readerLock) {
                userServiceBound = true
            }
            mainHandler.removeCallbacks(userServiceTimeoutRunnable)
            mainHandler.postDelayed(userServiceTimeoutRunnable, USER_SERVICE_TIMEOUT_MS)
            Shizuku.bindUserService(buildUserServiceArgs(), userServiceConnection)
        } catch (e: Exception) {
            AppLogger.w(context, TAG, "Cannot bind UserService (${e.message}), using fallback")
            mainHandler.removeCallbacks(userServiceTimeoutRunnable)
            synchronized(readerLock) {
                userServiceBound = false
                if (pendingUserServiceGen == gen) pendingUserServiceGen = -1
            }
            launchTouchInitThread(gen) {
                startLegacyFallbackCapture(gen)
            }
        }
    }

    fun stop(resetServiceCache: Boolean = false) {
        if (resetServiceCache) {
            active = false
        }
        AppLogger.i(context, TAG, "Stopping touch capture (resetServiceCache=$resetServiceCache)")
        mainHandler.removeCallbacks(userServiceTimeoutRunnable)
        mainHandler.removeCallbacks(retryTouchReaderRunnable)

        val serviceToStop: ITouchReaderService?
        val wasBound: Boolean
        synchronized(readerLock) {
            readerGeneration++
            pendingUserServiceGen = -1
            isReadingEvents = false
            touchInitThread?.interrupt()
            touchInitThread = null
            eventReaderThread?.interrupt()
            eventReaderThread = null
            try { activePipePfd?.close() } catch (_: Exception) {}
            activePipePfd = null
            try { shizukuProcess?.destroy() } catch (_: Exception) {}
            shizukuProcess = null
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
                Shizuku.unbindUserService(buildUserServiceArgs(), userServiceConnection, true)
            } catch (_: Exception) {
            }
        }
        resetSlots()
    }

    fun resetSlots() {
        synchronized(frameLock) {
            listener.onCaptureReset()
            frameDecoder.reset(activeDeviceInfo.initialSlot, activeDeviceInfo.hasMtSlot)
        }
    }

    private fun buildUserServiceArgs(): Shizuku.UserServiceArgs {
        val versionCode = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionCode
            }
        } catch (_: Exception) {
            1
        }
        return Shizuku.UserServiceArgs(
            ComponentName(context.packageName, TouchReaderUserService::class.java.name)
        )
            .daemon(false)
            .processNameSuffix("touch_reader")
            .tag("touch_reader_service")
            .version(versionCode)
    }

    private fun unbindUserServiceSafely(remove: Boolean) {
        val wasBound: Boolean
        synchronized(readerLock) {
            wasBound = userServiceBound
            userServiceBound = false
            touchReaderService = null
        }
        if (wasBound) {
            try {
                Shizuku.unbindUserService(buildUserServiceArgs(), userServiceConnection, remove)
            } catch (_: Exception) {
            }
        }
    }

    private fun isSessionValid(gen: Int): Boolean {
        synchronized(readerLock) {
            return active && gen == readerGeneration && !Thread.currentThread().isInterrupted
        }
    }

    private fun launchTouchInitThread(gen: Int, block: () -> Unit) {
        synchronized(readerLock) {
            if (!active || gen != readerGeneration) return
            touchInitThread = Thread({
                try {
                    block()
                } finally {
                    synchronized(readerLock) {
                        if (touchInitThread === Thread.currentThread()) {
                            touchInitThread = null
                        }
                    }
                }
            }, "TouchInitThread").apply { start() }
        }
    }

    private fun openShizukuProcess(cmd: Array<String>): Process {
        return shizukuNewProcessMethod.invoke(null, cmd, null, null) as Process
    }

    private fun readShizukuCommandText(command: String): String {
        var process: Process? = null
        return try {
            process = openShizukuProcess(arrayOf("sh", "-c", command))
            val output = process.inputStream.bufferedReader().use { it.readText() }
            try { process.errorStream.close() } catch (_: Exception) {}
            process.waitFor()
            output
        } catch (e: Exception) {
            AppLogger.e(context, TAG, "Error running Shizuku command: $command", e)
            ""
        } finally {
            try { process?.destroy() } catch (_: Exception) {}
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
            try { process?.destroy() } catch (_: Exception) {}
        }
    }

    private fun calibrateHardwareAndFindDevice(dumpProvider: () -> String): EvdevDeviceInfo {
        try {
            val inputManager = context.getSystemService(Context.INPUT_SERVICE) as InputManager
            for (id in inputManager.inputDeviceIds) {
                val device = inputManager.getInputDevice(id) ?: continue
                if (!device.isVirtual && (device.sources and InputDevice.SOURCE_TOUCHSCREEN == InputDevice.SOURCE_TOUCHSCREEN)) {
                    val xRange = device.getMotionRange(MotionEvent.AXIS_X)
                    val yRange = device.getMotionRange(MotionEvent.AXIS_Y)
                    if (xRange != null && yRange != null && xRange.max > 100f) {
                        minRawX = xRange.min
                        maxRawX = xRange.max
                        minRawY = yRange.min
                        maxRawY = yRange.max
                        AppLogger.d(context, TAG, "InputManager range: [$minRawX..$maxRawX] x [$minRawY..$maxRawY]")
                        break
                    }
                }
            }

            val dump = dumpProvider()
            val candidates = EvdevProtocol.parseGeteventDevices(dump)
            val bestDevice = EvdevProtocol.selectBestTouchDevice(candidates)
            if (bestDevice != null) {
                if (bestDevice.maxX > 1f && bestDevice.maxY > 1f) {
                    minRawX = bestDevice.minX
                    maxRawX = bestDevice.maxX
                    minRawY = bestDevice.minY
                    maxRawY = bestDevice.maxY
                }
                return bestDevice
            }
        } catch (e: Exception) {
            AppLogger.e(context, TAG, "Error calibrating touch hardware", e)
        }
        return EvdevDeviceInfo("/dev/input/event2", "", maxRawX, maxRawY, hasMtSlot = true, minX = minRawX, minY = minRawY)
    }

    private fun startTouchCaptureWithUserService(service: ITouchReaderService, gen: Int) {
        if (!isSessionValid(gen)) return
        AppLogger.d(context, TAG, "Discovering /dev/input via Shizuku UserService...")
        val device = calibrateHardwareAndFindDevice {
            val dump = try {
                service.eventDevicesInfo.orEmpty()
            } catch (_: Exception) {
                ""
            }
            dump.ifBlank { readShizukuCommandText("getevent -p -l") }
        }
        if (!isSessionValid(gen)) return

        AppLogger.i(
            context, TAG,
            "Selected touch device: ${device.path} (X=$minRawX..$maxRawX, Y=$minRawY..$maxRawY, MtSlot=${device.hasMtSlot}, InitSlot=${device.initialSlot})"
        )
        val pipe = try {
            service.openTouchPipe(device.path)
        } catch (e: Exception) {
            AppLogger.w(context, TAG, "UserService openTouchPipe failed (${e.message}), using fallback")
            null
        }
        if (pipe == null) {
            if (isSessionValid(gen)) startLegacyFallbackCapture(gen)
            return
        }

        synchronized(readerLock) {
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
        AppLogger.d(context, TAG, "Discovering /dev/input (Fallback)...")
        val device = calibrateHardwareAndFindDevice { readShizukuCommandText("getevent -p -l") }
        if (!isSessionValid(gen)) return

        AppLogger.i(context, TAG, "Fallback touch device: ${device.path} (X=$minRawX..$maxRawX, Y=$minRawY..$maxRawY)")
        val catEventSize = probeCatEventSize()
        if (!isSessionValid(gen)) return

        if (catEventSize != null) {
            try {
                val process = openShizukuProcess(arrayOf("sh", "-c", "cat ${device.path}"))
                synchronized(readerLock) {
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
                AppLogger.w(context, TAG, "Fallback cat-raw failed (${e.message}), trying getevent")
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
        val hwMinX = minRawX
        val hwMaxX = maxRawX
        val hwMinY = minRawY
        val hwMaxY = maxRawY
        synchronized(readerLock) {
            if (!isSessionValid(gen)) {
                try { inputStream.close() } catch (_: Exception) {}
                return
            }
            activeDeviceInfo = device
            isReadingEvents = true
        }

        synchronized(frameLock) {
            frameDecoder.reset(device.initialSlot, device.hasMtSlot)
        }

        val readerThread = Thread({
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY)
            } catch (_: Exception) {
                try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
                } catch (_: Exception) {
                }
            }
            try {
                val buffer = ByteArray(packetSize * 128)
                var offset = 0
                AppLogger.i(context, TAG, "Starting unbuffered binary evdev stream ($sourceTag)")

                while (isReadingEvents && isSessionValid(gen)) {
                    val bytesRead = inputStream.read(buffer, offset, buffer.size - offset)
                    if (bytesRead == -1) break

                    val total = offset + bytesRead
                    val consumed = synchronized(frameLock) {
                        EvdevProtocol.unpackEvents(buffer, total, packetSize, payloadOffset) { type, code, value ->
                            if (frameDecoder.onEvent(type, code, value)) {
                                listener.onSyncFrame(frameDecoder.slots, hwMinX, hwMaxX, hwMinY, hwMaxY)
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
                    AppLogger.e(context, TAG, "Binary evdev stream error ($sourceTag)", e)
                }
            } finally {
                try { inputStream.close() } catch (_: Exception) {}
                cleanupReaderAfterExit(gen)
            }
        }, "TouchBinaryReader").apply {
            priority = Thread.MAX_PRIORITY
        }

        synchronized(readerLock) {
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
        val hwMinX = minRawX
        val hwMaxX = maxRawX
        val hwMinY = minRawY
        val hwMaxY = maxRawY
        synchronized(readerLock) {
            if (!isSessionValid(gen)) return
            activeDeviceInfo = device
            isReadingEvents = true
        }

        synchronized(frameLock) {
            frameDecoder.reset(device.initialSlot, device.hasMtSlot)
        }

        val readerThread = Thread({
            try {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY)
            } catch (_: Exception) {
                try {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_DISPLAY)
                } catch (_: Exception) {
                }
            }
            var inputStream: InputStream? = null
            try {
                val process = openShizukuProcess(arrayOf("sh", "-c", "getevent ${device.path}"))
                synchronized(readerLock) {
                    if (!isSessionValid(gen)) {
                        process.destroy()
                        return@Thread
                    }
                    shizukuProcess = process
                }

                inputStream = process.inputStream
                val buffer = ByteArray(4096)
                var type = 0
                var code = 0
                var value = 0
                var hexTemp = 0
                var tokenCount = 0
                var inToken = false

                AppLogger.i(context, TAG, "Starting fallback text getevent stream")

                while (isReadingEvents && isSessionValid(gen)) {
                    val bytesRead = inputStream.read(buffer)
                    if (bytesRead == -1) break

                    synchronized(frameLock) {
                        for (i in 0 until bytesRead) {
                            val char = buffer[i].toInt().toChar()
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
                                if (tokenCount >= 3 && frameDecoder.onEvent(type, code, value)) {
                                    listener.onSyncFrame(frameDecoder.slots, hwMinX, hwMaxX, hwMinY, hwMaxY)
                                }
                                tokenCount = 0
                                hexTemp = 0
                                inToken = false
                                type = 0
                                code = 0
                                value = 0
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
                    AppLogger.e(context, TAG, "Text getevent stream error", e)
                }
            } finally {
                try { inputStream?.close() } catch (_: Exception) {}
                cleanupReaderAfterExit(gen)
            }
        }, "TouchGeteventReader").apply {
            priority = Thread.MAX_PRIORITY
        }

        synchronized(readerLock) {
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
        synchronized(readerLock) {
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
            shouldRetry = active && gen == readerGeneration && hasShizukuPermission()
        }
        resetSlots()
        if (shouldRetry) {
            mainHandler.removeCallbacks(retryTouchReaderRunnable)
            mainHandler.postDelayed(retryTouchReaderRunnable, RETRY_DELAY_MS)
        }
    }

    companion object {
        private const val TAG = "TouchReader"
        private const val USER_SERVICE_TIMEOUT_MS = 2500L
        private const val RETRY_DELAY_MS = 1000L

        private val shizukuNewProcessMethod by lazy {
            Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            ).apply { isAccessible = true }
        }
    }
}
