package com.quyetgd.keyvieweroverlay

import android.os.ParcelFileDescriptor
import android.os.Process
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import androidx.annotation.Keep
import java.io.FileDescriptor
import kotlin.system.exitProcess

/**
 * Privileged Shizuku UserService that reads Linux evdev input events directly with raw `Os.read`
 * syscalls, eliminating C stdio 4KB pipe buffering on older/vendor `getevent` binaries.
 */
@Keep
class TouchReaderUserService @Keep constructor() : ITouchReaderService.Stub() {

    private val wakeSignalByte = byteArrayOf(1)
    private val stateLock = Any()
    @Volatile
    private var destroyed = false
    @Volatile
    private var activeGeneration = 0
    private var activeWakeWriteFd: FileDescriptor? = null
    private var activeThread: Thread? = null

    @Keep
    override fun getEventDevicesInfo(): String {
        if (destroyed) return ""
        var process: java.lang.Process? = null
        return try {
            process = ProcessBuilder("getevent", "-p", "-l").start()
            val text = process.inputStream.bufferedReader().use { it.readText() }
            try {
                process.errorStream.close()
            } catch (_: Exception) {
            }
            process.waitFor()
            text
        } catch (_: Exception) {
            ""
        } finally {
            try {
                process?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    @Keep
    override fun openTouchPipe(devicePath: String?): ParcelFileDescriptor? {
        if (destroyed || devicePath.isNullOrBlank()) return null

        stopReading()

        val pipe = try {
            ParcelFileDescriptor.createPipe()
        } catch (_: Exception) {
            return null
        }
        val readPfd = pipe[0]
        val writePfd = pipe[1]

        val generation: Int
        synchronized(stateLock) {
            if (destroyed) {
                safeClose(readPfd)
                safeClose(writePfd)
                return null
            }
            activeGeneration++
            generation = activeGeneration
        }

        val readerThread = Thread({
            runTouchLoop(devicePath, writePfd, generation)
        }, "TouchEvdevReader").apply {
            isDaemon = true
            start()
        }

        synchronized(stateLock) {
            if (activeGeneration == generation && !destroyed) {
                activeThread = readerThread
            }
        }

        return readPfd
    }

    @Keep
    override fun stopReading() {
        val wakeFd: FileDescriptor?
        val thread: Thread?
        synchronized(stateLock) {
            activeGeneration++
            wakeFd = activeWakeWriteFd
            activeWakeWriteFd = null
            thread = activeThread
            activeThread = null
        }
        signalWake(wakeFd)
        thread?.interrupt()
    }

    @Keep
    override fun destroy() {
        destroyed = true
        stopReading()
        exitProcess(0)
    }

    private fun runTouchLoop(devicePath: String, writePfd: ParcelFileDescriptor, generation: Int) {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY)
        } catch (_: Exception) {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            } catch (_: Exception) {
            }
        }

        var evdevFd: FileDescriptor? = null
        var wakeReadFd: FileDescriptor? = null
        var wakeWriteFd: FileDescriptor? = null

        try {
            evdevFd = Os.open(devicePath, OsConstants.O_RDONLY or OsConstants.O_NONBLOCK, 0)
            val wakePipe = Os.pipe()
            wakeReadFd = wakePipe[0]
            wakeWriteFd = wakePipe[1]

            synchronized(stateLock) {
                if (destroyed || generation != activeGeneration) {
                    return
                }
                activeWakeWriteFd = wakeWriteFd
            }

            val evdevPoll = StructPollfd().apply {
                fd = evdevFd
                events = OsConstants.POLLIN.toShort()
            }
            val wakePoll = StructPollfd().apply {
                fd = wakeReadFd
                events = OsConstants.POLLIN.toShort()
            }
            val pollFds = arrayOf(evdevPoll, wakePoll)

            val eventSize = if (Process.is64Bit()) {
                EvdevProtocol.EVENT_SIZE_64
            } else {
                EvdevProtocol.EVENT_SIZE_32
            }
            val rawBuf = ByteArray(eventSize * 64)
            val outBuf = ByteArray(EvdevProtocol.COMPACT_EVENT_SIZE * 64)
            var pendingBytes = 0

            while (!destroyed && generation == activeGeneration && !Thread.currentThread().isInterrupted) {
                evdevPoll.revents = 0
                wakePoll.revents = 0

                val ready = try {
                    Os.poll(pollFds, -1)
                } catch (e: ErrnoException) {
                    if (e.errno == OsConstants.EINTR) continue
                    break
                }
                if (ready <= 0) continue

                val wakeRevents = wakePoll.revents.toInt()
                if ((wakeRevents and (OsConstants.POLLIN or OsConstants.POLLERR or OsConstants.POLLHUP)) != 0) {
                    break
                }

                val evdevRevents = evdevPoll.revents.toInt()
                if ((evdevRevents and (OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL)) != 0) {
                    break
                }
                if ((evdevRevents and OsConstants.POLLIN) == 0) continue

                var pipeClosed = false
                while (!destroyed && generation == activeGeneration) {
                    val bytesRead = try {
                        Os.read(evdevFd, rawBuf, pendingBytes, rawBuf.size - pendingBytes)
                    } catch (e: ErrnoException) {
                        if (e.errno == OsConstants.EAGAIN) break
                        if (e.errno == OsConstants.EINTR) continue
                        pipeClosed = true
                        break
                    }
                    if (bytesRead <= 0) {
                        pipeClosed = true
                        break
                    }

                    val total = pendingBytes + bytesRead
                    var consumedBytes = 0
                    val outLen = EvdevProtocol.packRawInputEvents(
                        rawBuf = rawBuf,
                        totalBytes = total,
                        eventSize = eventSize,
                        outBuf = outBuf
                    ) { consumed ->
                        consumedBytes = consumed
                    }

                    if (outLen > 0 && !writeAll(writePfd.fileDescriptor, outBuf, outLen)) {
                        pipeClosed = true
                        break
                    }

                    val rem = total - consumedBytes
                    if (rem > 0) {
                        System.arraycopy(rawBuf, consumedBytes, rawBuf, 0, rem)
                    }
                    pendingBytes = rem
                }
                if (pipeClosed) break
            }
        } catch (_: Exception) {
            // Stream closed or device unavailable; OverlayService handles fallback/restart.
        } finally {
            synchronized(stateLock) {
                if (activeWakeWriteFd === wakeWriteFd) {
                    activeWakeWriteFd = null
                }
                if (activeThread === Thread.currentThread()) {
                    activeThread = null
                }
            }
            safeCloseFd(evdevFd)
            safeCloseFd(wakeReadFd)
            safeCloseFd(wakeWriteFd)
            safeClose(writePfd)
        }
    }

    private fun writeAll(fd: FileDescriptor, data: ByteArray, length: Int): Boolean {
        var offset = 0
        while (offset < length && !destroyed) {
            val written = try {
                Os.write(fd, data, offset, length - offset)
            } catch (e: ErrnoException) {
                if (e.errno == OsConstants.EINTR) continue
                return false
            } catch (_: Exception) {
                return false
            }
            if (written <= 0) return false
            offset += written
        }
        return offset == length
    }

    private fun signalWake(fd: FileDescriptor?) {
        if (fd == null) return
        try {
            Os.write(fd, wakeSignalByte, 0, 1)
        } catch (_: Exception) {
        }
    }

    private fun safeCloseFd(fd: FileDescriptor?) {
        if (fd == null) return
        try {
            Os.close(fd)
        } catch (_: Exception) {
        }
    }

    private fun safeClose(pfd: ParcelFileDescriptor?) {
        if (pfd == null) return
        try {
            pfd.close()
        } catch (_: Exception) {
        }
    }
}
