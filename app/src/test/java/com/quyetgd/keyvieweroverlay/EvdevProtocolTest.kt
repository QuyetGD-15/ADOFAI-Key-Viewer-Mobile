package com.quyetgd.keyvieweroverlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class EvdevProtocolTest {

    @Test
    fun parseAndSelectTouchDevice_handlesRealDeviceDumpAndInitialSlot() {
        val dump = """
            add device 1: /dev/input/event2
              name:     "fpcsensor"
              events:
                KEY (0001): KEY_HOME
              input props:
                <none>
            add device 2: /dev/input/event3
              name:     "NVTCapacitiveTouchScreen"
              events:
                KEY (0001): KEY_BACK BTN_TOUCH
                ABS (0003): ABS_MT_SLOT           : value 1, min 0, max 9, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_X     : value 0, min 0, max 1079, fuzz 0, flat 0, resolution 0
                            ABS_MT_POSITION_Y     : value 0, min 0, max 2159, fuzz 0, flat 0, resolution 0
                            ABS_MT_TRACKING_ID    : value 0, min 0, max 65535, fuzz 0, flat 0, resolution 0
              input props:
                INPUT_PROP_DIRECT
        """.trimIndent()

        val devices = EvdevProtocol.parseGeteventDevices(dump)
        assertEquals(1, devices.size)

        val selected = EvdevProtocol.selectBestTouchDevice(devices)
        assertNotNull(selected)
        assertEquals("/dev/input/event3", selected!!.path)
        assertEquals(0f, selected.minX, 0.01f)
        assertEquals(0f, selected.minY, 0.01f)
        assertEquals(1079f, selected.maxX, 0.01f)
        assertEquals(2159f, selected.maxY, 0.01f)
        assertTrue(selected.hasMtSlot)
        assertEquals(1, selected.initialSlot)
        assertTrue(selected.hasDirectProp)
    }

    @Test
    fun selectBestTouchDevice_excludesStylusAndFingerprintOverTouchscreen() {
        val dump = """
            add device 1: /dev/input/event4
              name:     "sec_e-pen"
              events:
                ABS (0003): ABS_MT_POSITION_X     : value 0, min 0, max 4095
                            ABS_MT_POSITION_Y     : value 0, min 0, max 4095
              input props:
                INPUT_PROP_DIRECT
            add device 2: /dev/input/event5
              name:     "goodix_fp"
              events:
                ABS (0003): ABS_MT_POSITION_X     : value 0, min 0, max 200
                            ABS_MT_POSITION_Y     : value 0, min 0, max 200
              input props:
                <none>
            add device 3: /dev/input/event6
              name:     "sec_touchscreen"
              events:
                ABS (0003): ABS_MT_SLOT           : value 0, min 0, max 9
                            ABS_MT_POSITION_X     : value 0, min 0, max 1439
                            ABS_MT_POSITION_Y     : value 0, min 0, max 3119
              input props:
                INPUT_PROP_DIRECT
        """.trimIndent()

        val selected = EvdevProtocol.selectBestTouchDevice(EvdevProtocol.parseGeteventDevices(dump))
        assertNotNull(selected)
        assertEquals("/dev/input/event6", selected!!.path)
    }

    @Test
    fun parseElfClassEventSize_distinguishes32And64BitHeaders() {
        val elf32 = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 1)
        val elf64 = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 2)
        val invalid = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x02)

        assertEquals(16, EvdevProtocol.parseElfClassEventSize(elf32, elf32.size))
        assertEquals(24, EvdevProtocol.parseElfClassEventSize(elf64, elf64.size))
        assertNull(EvdevProtocol.parseElfClassEventSize(invalid, invalid.size))
        assertNull(EvdevProtocol.parseElfClassEventSize(elf64, 4))
    }

    @Test
    fun packAndUnpack_roundTrips64BitAnd32BitEventsAcrossPartialReads() {
        val events = listOf(
            Triple(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_TRACKING_ID, 42),
            Triple(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_X, 540),
            Triple(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_Y, 1200),
            Triple(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_REPORT, 0),
            Triple(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_TRACKING_ID, -1),
            Triple(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_REPORT, 0)
        )

        for (eventSize in listOf(16, 24)) {
            val raw = encodeRawEvents(events, eventSize)
            val packed = ByteArray(events.size * EvdevProtocol.COMPACT_EVENT_SIZE)
            val splitAt = eventSize + 5 // Split in the middle of the 2nd input_event

            var consumed1 = 0
            val outLen1 = EvdevProtocol.packRawInputEvents(raw, splitAt, eventSize, packed) {
                consumed1 = it
            }
            assertEquals(eventSize, consumed1)
            assertEquals(EvdevProtocol.COMPACT_EVENT_SIZE, outLen1)

            val rem = splitAt - consumed1
            val tailBuf = ByteArray(raw.size)
            System.arraycopy(raw, consumed1, tailBuf, 0, rem)
            System.arraycopy(raw, splitAt, tailBuf, rem, raw.size - splitAt)

            var consumed2 = 0
            val outBuf2 = ByteArray(packed.size)
            val outLen2 = EvdevProtocol.packRawInputEvents(tailBuf, rem + (raw.size - splitAt), eventSize, outBuf2) {
                consumed2 = it
            }
            assertEquals(raw.size - consumed1, consumed2)
            System.arraycopy(outBuf2, 0, packed, outLen1, outLen2)

            val decoded = mutableListOf<Triple<Int, Int, Int>>()
            val unpacked = EvdevProtocol.unpackEvents(
                packed,
                outLen1 + outLen2,
                EvdevProtocol.COMPACT_EVENT_SIZE,
                0
            ) { type, code, value ->
                decoded.add(Triple(type, code, value))
            }
            assertEquals(packed.size, unpacked)
            assertEquals(events, decoded)
        }
    }

    @Test
    fun frameDecoder_handlesProtocolBWithNonZeroInitialSlotAndLift() {
        val decoder = EvdevFrameDecoder()
        decoder.reset(initialSlot = 1, hasMtSlot = true)
        var syncCount = 0

        // Finger down on initial slot 1 (no ABS_MT_SLOT emitted first)
        if (decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_TRACKING_ID, 7)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_X, 300)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_Y, 800)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_REPORT, 0)) syncCount++

        assertEquals(1, syncCount)
        assertEquals(7, decoder.slots[1].trackingId)
        assertEquals(300f, decoder.slots[1].x, 0.01f)
        assertEquals(800f, decoder.slots[1].y, 0.01f)

        // Finger up on slot 1
        if (decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_TRACKING_ID, -1)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_REPORT, 0)) syncCount++

        assertEquals(2, syncCount)
        assertEquals(-1, decoder.slots[1].trackingId)
    }

    @Test
    fun frameDecoder_handlesProtocolAFramesAndLift() {
        val decoder = EvdevFrameDecoder()
        decoder.reset(initialSlot = 0, hasMtSlot = false)
        var syncCount = 0

        // Two simultaneous fingers via SYN_MT_REPORT
        if (decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_X, 200)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_Y, 500)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_MT_REPORT, 0)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_X, 900)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_Y, 600)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_MT_REPORT, 0)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_REPORT, 0)) syncCount++

        assertEquals(1, syncCount)
        assertTrue(decoder.slots[0].trackingId >= 0)
        assertTrue(decoder.slots[1].trackingId >= 0)
        assertEquals(200f, decoder.slots[0].x, 0.01f)
        assertEquals(900f, decoder.slots[1].x, 0.01f)

        // Empty SYN_MT_REPORT + SYN_REPORT lifts all contacts
        if (decoder.onEvent(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_MT_REPORT, 0)) syncCount++
        if (decoder.onEvent(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_REPORT, 0)) syncCount++

        assertEquals(2, syncCount)
        assertFalse(decoder.slots[0].trackingId >= 0)
        assertFalse(decoder.slots[1].trackingId >= 0)
    }

    @Test
    fun frameDecoder_btnTouchReleaseClearsStuckSlots() {
        val decoder = EvdevFrameDecoder()
        decoder.reset(initialSlot = 0, hasMtSlot = true)

        decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_TRACKING_ID, 3)
        decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_X, 100)
        decoder.onEvent(EvdevProtocol.EV_ABS, EvdevProtocol.ABS_MT_POSITION_Y, 200)
        assertTrue(decoder.onEvent(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_REPORT, 0))
        assertEquals(3, decoder.slots[0].trackingId)

        // Driver omits ABS_MT_TRACKING_ID -1 and only emits BTN_TOUCH = 0
        decoder.onEvent(EvdevProtocol.EV_KEY, EvdevProtocol.BTN_TOUCH, 0)
        assertTrue(decoder.onEvent(EvdevProtocol.EV_SYN, EvdevProtocol.SYN_REPORT, 0))
        assertEquals(-1, decoder.slots[0].trackingId)
    }

    private fun encodeRawEvents(events: List<Triple<Int, Int, Int>>, eventSize: Int): ByteArray {
        val buf = ByteBuffer.allocate(events.size * eventSize).order(ByteOrder.LITTLE_ENDIAN)
        for ((index, ev) in events.withIndex()) {
            if (eventSize == 24) {
                buf.putLong(1700000000L + index) // tv_sec
                buf.putLong(123456L + index)     // tv_usec
            } else {
                buf.putInt(1700000000 + index)   // tv_sec
                buf.putInt(123456 + index)       // tv_usec
            }
            buf.putShort(ev.first.toShort())
            buf.putShort(ev.second.toShort())
            buf.putInt(ev.third)
        }
        return buf.array()
    }
}
