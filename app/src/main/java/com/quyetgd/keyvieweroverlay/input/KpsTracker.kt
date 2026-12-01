package com.quyetgd.keyvieweroverlay.input

/**
 * Thread-safe, zero-allocation rolling 1-second KPS and total click tracker.
 */
class KpsTracker(initialTotal: Int = 0) {
    private val lock = Any()
    private val timestamps = LongArray(BUFFER_SIZE)
    private var head = 0
    private var tail = 0
    private var total = initialTotal.coerceAtLeast(0)
    private var updateScheduled = false
    private var stopped = false

    companion object {
        private const val BUFFER_SIZE = 256
        private const val BUFFER_MASK = BUFFER_SIZE - 1
        private const val WINDOW_MS = 1000L
    }

    /**
     * Records one click at [nowMs]. Returns `true` if the caller should schedule the
     * periodic KPS decay loop.
     */
    fun recordClick(nowMs: Long): Boolean {
        synchronized(lock) {
            if (stopped) return false
            timestamps[head] = nowMs
            head = (head + 1) and BUFFER_MASK
            if (head == tail) {
                tail = (tail + 1) and BUFFER_MASK
            }
            total++
            if (!updateScheduled) {
                updateScheduled = true
                return true
            }
            return false
        }
    }

    data class Snapshot(val kps: Int, val total: Int, val hasActiveWindow: Boolean)

    fun snapshot(nowMs: Long): Snapshot {
        synchronized(lock) {
            if (stopped) return Snapshot(0, total, false)
            while (tail != head && nowMs - timestamps[tail] > WINDOW_MS) {
                tail = (tail + 1) and BUFFER_MASK
            }
            val kps = (head - tail) and BUFFER_MASK
            val active = tail != head
            if (!active) {
                updateScheduled = false
            }
            return Snapshot(kps, total, active)
        }
    }

    /** Zero-allocation snapshot writing [kps, total] into [outValues] and returning hasActiveWindow. */
    fun fillSnapshot(nowMs: Long, outValues: IntArray): Boolean {
        synchronized(lock) {
            if (stopped) {
                outValues[0] = 0
                outValues[1] = total
                return false
            }
            while (tail != head && nowMs - timestamps[tail] > WINDOW_MS) {
                tail = (tail + 1) and BUFFER_MASK
            }
            val kps = (head - tail) and BUFFER_MASK
            val active = tail != head
            if (!active) {
                updateScheduled = false
            }
            outValues[0] = kps
            outValues[1] = total
            return active
        }
    }

    fun currentTotal(): Int = synchronized(lock) { total }

    fun setTotal(value: Int) {
        synchronized(lock) {
            total = value.coerceAtLeast(0)
        }
    }

    fun reset() {
        synchronized(lock) {
            total = 0
            head = 0
            tail = 0
            updateScheduled = false
        }
    }

    fun stop(): Int {
        synchronized(lock) {
            stopped = true
            updateScheduled = false
            return total
        }
    }
}
