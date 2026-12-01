package com.quyetgd.keyvieweroverlay

import kotlin.math.abs

data class EvdevDeviceInfo(
    val path: String,
    val name: String,
    val maxX: Float,
    val maxY: Float,
    val hasMtSlot: Boolean = false,
    val initialSlot: Int = 0,
    val hasDirectProp: Boolean = false,
    val minX: Float = 0f,
    val minY: Float = 0f
)

object EvdevProtocol {
    const val EV_SYN = 0x0000
    const val SYN_REPORT = 0x0000
    const val SYN_MT_REPORT = 0x0002

    const val EV_KEY = 0x0001
    const val BTN_TOUCH = 0x014a

    const val EV_ABS = 0x0003
    const val ABS_MT_SLOT = 0x002f
    const val ABS_MT_POSITION_X = 0x0035
    const val ABS_MT_POSITION_Y = 0x0036
    const val ABS_MT_TRACKING_ID = 0x0039

    const val COMPACT_EVENT_SIZE = 8
    const val EVENT_SIZE_32 = 16
    const val EVENT_SIZE_64 = 24
    const val PAYLOAD_OFFSET_32 = 8
    const val PAYLOAD_OFFSET_64 = 16

    private val MIN_REGEX = Regex("""min\s+(-?\d+)""")
    private val MAX_REGEX = Regex("""max\s+(-?\d+)""")
    private val VALUE_REGEX = Regex("""value\s+(-?\d+)""")
    private val MT_SLOT_TOKEN = Regex("""(^|\s|:)(ABS_MT_SLOT|002f)(\s|:|$)""")
    private val MT_POS_X_TOKEN = Regex("""(^|\s|:)(ABS_MT_POSITION_X|0035)(\s|:|$)""")
    private val MT_POS_Y_TOKEN = Regex("""(^|\s|:)(ABS_MT_POSITION_Y|0036)(\s|:|$)""")

    private val KNOWN_TOUCH_DRIVERS = listOf(
        "sec_touchscreen",
        "fts",
        "goodix",
        "synaptics",
        "focaltech",
        "novatek",
        "nvt",
        "himax",
        "ilitek",
        "atmel",
        "elan",
        "mxt"
    )

    fun parseGeteventDevices(dump: String): List<EvdevDeviceInfo> {
        val candidates = mutableListOf<EvdevDeviceInfo>()
        var currentDevice: String? = null
        var currentName = ""
        var hasX = false
        var hasY = false
        var tempMinX = 0f
        var tempMinY = 0f
        var tempMaxX = 1f
        var tempMaxY = 1f
        var hasMtSlot = false
        var initialSlot = 0
        var hasDirectProp = false
        var inInputProps = false

        fun flushCurrent() {
            val dev = currentDevice ?: return
            if (hasX && hasY) {
                candidates.add(
                    EvdevDeviceInfo(
                        path = dev,
                        name = currentName,
                        maxX = tempMaxX,
                        maxY = tempMaxY,
                        hasMtSlot = hasMtSlot,
                        initialSlot = initialSlot.coerceIn(0, 31),
                        hasDirectProp = hasDirectProp,
                        minX = tempMinX,
                        minY = tempMinY
                    )
                )
            }
        }

        for (rawLine in dump.lineSequence()) {
            val line = rawLine.trim()
            when {
                rawLine.startsWith("add device") -> {
                    flushCurrent()
                    currentDevice = rawLine.substringAfter(": ").trim()
                    currentName = ""
                    hasX = false
                    hasY = false
                    tempMinX = 0f
                    tempMinY = 0f
                    tempMaxX = 1f
                    tempMaxY = 1f
                    hasMtSlot = false
                    initialSlot = 0
                    hasDirectProp = false
                    inInputProps = false
                }
                line.startsWith("name:") -> {
                    inInputProps = false
                    currentName = line.substringAfter("name:").replace("\"", "").trim().lowercase()
                }
                line.startsWith("events:") -> {
                    inInputProps = false
                }
                line.startsWith("input props:") -> {
                    inInputProps = true
                }
                inInputProps -> {
                    if (line.contains("INPUT_PROP_DIRECT") || line == "0001") {
                        hasDirectProp = true
                    }
                }
                else -> {
                    if (MT_SLOT_TOKEN.containsMatchIn(line)) {
                        hasMtSlot = true
                        VALUE_REGEX.find(line)?.groupValues?.get(1)?.toIntOrNull()?.let {
                            initialSlot = it.coerceIn(0, 31)
                        }
                    }
                    if (MT_POS_X_TOKEN.containsMatchIn(line)) {
                        hasX = true
                        MIN_REGEX.find(line)?.groupValues?.get(1)?.toFloatOrNull()?.let { tempMinX = it }
                        MAX_REGEX.find(line)?.groupValues?.get(1)?.toFloatOrNull()?.let { tempMaxX = it }
                    }
                    if (MT_POS_Y_TOKEN.containsMatchIn(line)) {
                        hasY = true
                        MIN_REGEX.find(line)?.groupValues?.get(1)?.toFloatOrNull()?.let { tempMinY = it }
                        MAX_REGEX.find(line)?.groupValues?.get(1)?.toFloatOrNull()?.let { tempMaxY = it }
                    }
                }
            }
        }
        flushCurrent()
        return candidates
    }

    private fun isExcludedInputName(name: String): Boolean {
        return name.contains("virtual") ||
            name.contains("stylus") ||
            name.contains("e-pen") ||
            name.contains("_pen") ||
            name.contains("pen_") ||
            name == "pen" ||
            name.contains("fingerprint") ||
            name.contains("_fp") ||
            name.contains("fp_") ||
            name.contains("fpcsensor") ||
            name.contains("touchpad") ||
            name.contains("trackpad") ||
            name.contains("mouse")
    }

    fun selectBestTouchDevice(candidates: List<EvdevDeviceInfo>): EvdevDeviceInfo? {
        if (candidates.isEmpty()) return null
        val nonExcluded = candidates.filterNot { isExcludedInputName(it.name) }

        val knownDirect = nonExcluded.firstOrNull { dev ->
            dev.hasDirectProp && KNOWN_TOUCH_DRIVERS.any { dev.name.contains(it) }
        }
        if (knownDirect != null) return knownDirect

        val knownAny = nonExcluded.firstOrNull { dev ->
            KNOWN_TOUCH_DRIVERS.any { dev.name.contains(it) }
        }
        if (knownAny != null) return knownAny

        val touchDirect = nonExcluded.firstOrNull { it.hasDirectProp && it.name.contains("touch") }
        if (touchDirect != null) return touchDirect

        val directAny = nonExcluded.firstOrNull { it.hasDirectProp }
        if (directAny != null) return directAny

        val touchAny = nonExcluded.firstOrNull { it.name.contains("touch") }
        if (touchAny != null) return touchAny

        return (nonExcluded.ifEmpty { candidates }).maxByOrNull { it.maxX }
    }

    /**
     * Parses an ELF header prefix (at least 5 bytes) and returns the Linux `struct input_event`
     * byte size for binaries of that ABI (16 for 32-bit ELF, 24 for 64-bit ELF), or null if invalid.
     */
    fun parseElfClassEventSize(header: ByteArray, length: Int): Int? {
        if (length < 5) return null
        if (header[0] != 0x7F.toByte() ||
            header[1] != 'E'.code.toByte() ||
            header[2] != 'L'.code.toByte() ||
            header[3] != 'F'.code.toByte()
        ) {
            return null
        }
        return when (header[4].toInt() and 0xFF) {
            1 -> EVENT_SIZE_32
            2 -> EVENT_SIZE_64
            else -> null
        }
    }

    /**
     * Packs complete `struct input_event` structs from [rawBuf] (0 until [totalBytes]) into
     * 8-byte compact `(type: u16, code: u16, value: s32)` records in [outBuf].
     * Returns packed byte count in [outBuf] and stores consumed raw bytes via [onConsumed].
     */
    inline fun packRawInputEvents(
        rawBuf: ByteArray,
        totalBytes: Int,
        eventSize: Int,
        outBuf: ByteArray,
        onConsumed: (consumedBytes: Int) -> Unit
    ): Int {
        val typeOffset = if (eventSize == EVENT_SIZE_64) PAYLOAD_OFFSET_64 else PAYLOAD_OFFSET_32
        val completeEvents = totalBytes / eventSize
        val consumed = completeEvents * eventSize
        var outPos = 0
        for (i in 0 until completeEvents) {
            val base = i * eventSize + typeOffset
            System.arraycopy(rawBuf, base, outBuf, outPos, COMPACT_EVENT_SIZE)
            outPos += COMPACT_EVENT_SIZE
        }
        onConsumed(consumed)
        return outPos
    }

    /**
     * Unpacks complete binary events from [buf] (0 until [totalBytes]) and returns bytes consumed.
     */
    inline fun unpackEvents(
        buf: ByteArray,
        totalBytes: Int,
        packetSize: Int,
        payloadOffset: Int,
        onEvent: (type: Int, code: Int, value: Int) -> Unit
    ): Int {
        var pos = 0
        while (pos + packetSize <= totalBytes) {
            val base = pos + payloadOffset
            val type = (buf[base].toInt() and 0xFF) or
                ((buf[base + 1].toInt() and 0xFF) shl 8)
            val code = (buf[base + 2].toInt() and 0xFF) or
                ((buf[base + 3].toInt() and 0xFF) shl 8)
            val value = (buf[base + 4].toInt() and 0xFF) or
                ((buf[base + 5].toInt() and 0xFF) shl 8) or
                ((buf[base + 6].toInt() and 0xFF) shl 16) or
                ((buf[base + 7].toInt() and 0xFF) shl 24)
            onEvent(type, code, value)
            pos += packetSize
        }
        return pos
    }
}

class TouchSlotState {
    var trackingId = -1
    var activeTrackingId = -1
    var x = -1f
    var y = -1f
    var mappedLane = -1
    var isActive = false

    fun reset() {
        trackingId = -1
        activeTrackingId = -1
        x = -1f
        y = -1f
        mappedLane = -1
        isActive = false
    }
}

/**
 * Decodes Linux MT Protocol B (slot + tracking ID) and Protocol A (SYN_MT_REPORT) events into
 * a fixed array of [TouchSlotState] entries without allocating during touch frames.
 */
class EvdevFrameDecoder(
    val slots: Array<TouchSlotState> = Array(32) { TouchSlotState() }
) {
    private var currentSlot = 0
    private var seenMtSlot = false
    private var protocolAActive = false
    private var btnTouchReleased = false

    // Protocol A staging arrays (no per-frame allocations)
    private var protoACount = 0
    private val protoAX = FloatArray(32)
    private val protoAY = FloatArray(32)
    private val protoAId = IntArray(32)
    private val slotMatched = BooleanArray(32)
    private val contactMatched = BooleanArray(32)
    private var curProtoHasCoords = false
    private var curProtoX = 0f
    private var curProtoY = 0f
    private var curProtoId = -1
    private var nextSyntheticId = 1

    fun reset(initialSlot: Int = 0, hasMtSlot: Boolean = true) {
        currentSlot = initialSlot.coerceIn(0, slots.lastIndex)
        seenMtSlot = hasMtSlot
        protocolAActive = false
        btnTouchReleased = false
        protoACount = 0
        curProtoHasCoords = false
        curProtoX = 0f
        curProtoY = 0f
        curProtoId = -1
        nextSyntheticId = 1
        for (slot in slots) slot.reset()
    }

    /**
     * Processes one input event and returns `true` when `SYN_REPORT` completes a touch frame.
     */
    fun onEvent(type: Int, code: Int, value: Int): Boolean {
        when (type) {
            EvdevProtocol.EV_ABS -> {
                when (code) {
                    EvdevProtocol.ABS_MT_SLOT -> {
                        seenMtSlot = true
                        protocolAActive = false
                        currentSlot = value.coerceIn(0, slots.lastIndex)
                    }
                    EvdevProtocol.ABS_MT_TRACKING_ID -> {
                        val normalizedId = if (value < 0) -1 else value
                        if (protocolAActive) {
                            curProtoId = normalizedId
                        } else {
                            slots[currentSlot].trackingId = normalizedId
                        }
                    }
                    EvdevProtocol.ABS_MT_POSITION_X -> {
                        val fx = value.toFloat()
                        if (protocolAActive) {
                            curProtoX = fx
                            curProtoHasCoords = true
                        } else {
                            slots[currentSlot].x = fx
                        }
                    }
                    EvdevProtocol.ABS_MT_POSITION_Y -> {
                        val fy = value.toFloat()
                        if (protocolAActive) {
                            curProtoY = fy
                            curProtoHasCoords = true
                        } else {
                            slots[currentSlot].y = fy
                        }
                    }
                }
            }
            EvdevProtocol.EV_KEY -> {
                if (code == EvdevProtocol.BTN_TOUCH && value == 0) {
                    btnTouchReleased = true
                }
            }
            EvdevProtocol.EV_SYN -> {
                when (code) {
                    EvdevProtocol.SYN_MT_REPORT -> {
                        if (!seenMtSlot) {
                            if (!protocolAActive) {
                                // Promote any initial X/Y already set on slot 0 into staging.
                                protocolAActive = true
                                if ((slots[0].x >= 0f || slots[0].y >= 0f || slots[0].trackingId >= 0) && !curProtoHasCoords) {
                                    curProtoX = slots[0].x
                                    curProtoY = slots[0].y
                                    curProtoId = slots[0].trackingId
                                    curProtoHasCoords = slots[0].x >= 0f || slots[0].y >= 0f
                                    slots[0].x = -1f
                                    slots[0].y = -1f
                                    slots[0].trackingId = -1
                                }
                            }
                            recordProtocolAContact()
                        }
                    }
                    EvdevProtocol.SYN_REPORT -> {
                        if (protocolAActive) {
                            reconcileProtocolAFrame()
                        } else if (btnTouchReleased) {
                            for (slot in slots) {
                                slot.trackingId = -1
                            }
                        }
                        btnTouchReleased = false
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun recordProtocolAContact() {
        if ((curProtoHasCoords || curProtoId >= 0) && protoACount < 32) {
            protoAX[protoACount] = curProtoX
            protoAY[protoACount] = curProtoY
            protoAId[protoACount] = curProtoId
            protoACount++
        }
        curProtoHasCoords = false
        curProtoId = -1
    }

    private fun reconcileProtocolAFrame() {
        if (btnTouchReleased) {
            protoACount = 0
        }
        slotMatched.fill(false)
        contactMatched.fill(false)

        // 1. Match by explicit tracking ID if available
        for (c in 0 until protoACount) {
            val cid = protoAId[c]
            if (cid < 0) continue
            for (s in slots.indices) {
                if (!slotMatched[s] && slots[s].trackingId == cid) {
                    slots[s].x = protoAX[c]
                    slots[s].y = protoAY[c]
                    slotMatched[s] = true
                    contactMatched[c] = true
                    break
                }
            }
        }

        // 2. Match remaining contacts to nearest currently active slot
        for (c in 0 until protoACount) {
            if (contactMatched[c]) continue
            var bestSlot = -1
            var bestDist = Float.MAX_VALUE
            for (s in slots.indices) {
                if (slotMatched[s] || slots[s].trackingId == -1) continue
                val dx = abs(protoAX[c] - slots[s].x)
                val dy = abs(protoAY[c] - slots[s].y)
                val dist = dx * dx + dy * dy
                if (dist < bestDist) {
                    bestDist = dist
                    bestSlot = s
                }
            }
            if (bestSlot != -1) {
                slots[bestSlot].x = protoAX[c]
                slots[bestSlot].y = protoAY[c]
                slotMatched[bestSlot] = true
                contactMatched[c] = true
            }
        }

        // 3. Unmatched slots lifted
        for (s in slots.indices) {
            if (!slotMatched[s]) {
                slots[s].trackingId = -1
            }
        }

        // 4. Allocate free slots for new contacts
        for (c in 0 until protoACount) {
            if (contactMatched[c]) continue
            for (s in slots.indices) {
                if (slots[s].trackingId == -1) {
                    val assignedId = if (protoAId[c] >= 0) protoAId[c] else {
                        val id = nextSyntheticId++
                        if (nextSyntheticId > 1_000_000) nextSyntheticId = 1
                        id
                    }
                    slots[s].trackingId = assignedId
                    slots[s].x = protoAX[c]
                    slots[s].y = protoAY[c]
                    break
                }
            }
        }

        protoACount = 0
        curProtoHasCoords = false
        curProtoId = -1
    }
}
