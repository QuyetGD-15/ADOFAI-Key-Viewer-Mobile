package com.quyetgd.keyvieweroverlay

import com.quyetgd.keyvieweroverlay.input.KpsTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KpsTrackerTest {

    @Test
    fun kpsTracker_decaysOneSecondWindowAndTracksTotal() {
        val tracker = KpsTracker(initialTotal = 10)
        assertEquals(10, tracker.currentTotal())

        assertTrue(tracker.recordClick(1000L))
        assertFalse(tracker.recordClick(1200L))
        assertFalse(tracker.recordClick(1500L))

        val snap1 = tracker.snapshot(1500L)
        assertEquals(3, snap1.kps)
        assertEquals(13, snap1.total)
        assertTrue(snap1.hasActiveWindow)

        // At 2100ms, the 1000ms click expired (> 1000ms ago), 1200ms and 1500ms remain
        val snap2 = tracker.snapshot(2100L)
        assertEquals(2, snap2.kps)
        assertEquals(13, snap2.total)
        assertTrue(snap2.hasActiveWindow)

        // At 3000ms, all clicks expired
        val snap3 = tracker.snapshot(3000L)
        assertEquals(0, snap3.kps)
        assertEquals(13, snap3.total)
        assertFalse(snap3.hasActiveWindow)
    }

    @Test
    fun kpsTracker_resetAndStopWorkCleanly() {
        val tracker = KpsTracker(5)
        tracker.recordClick(100L)
        tracker.reset()
        assertEquals(0, tracker.currentTotal())
        assertEquals(0, tracker.snapshot(150L).kps)

        tracker.recordClick(200L)
        assertEquals(1, tracker.stop())
        assertFalse(tracker.recordClick(250L))
    }

    @Test
    fun fillSnapshot_matchesSnapshotWithoutAllocating() {
        val tracker = KpsTracker(initialTotal = 4)
        tracker.recordClick(1000L)
        tracker.recordClick(1400L)

        val out = IntArray(2)
        assertTrue(tracker.fillSnapshot(1500L, out))
        assertEquals(2, out[0])
        assertEquals(6, out[1])

        assertTrue(tracker.fillSnapshot(2100L, out))
        assertEquals(1, out[0])
        assertEquals(6, out[1])

        assertFalse(tracker.fillSnapshot(2600L, out))
        assertEquals(0, out[0])
        assertEquals(6, out[1])
    }
}
