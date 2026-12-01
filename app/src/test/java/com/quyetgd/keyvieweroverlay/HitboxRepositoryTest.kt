package com.quyetgd.keyvieweroverlay

import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import org.junit.Assert.assertEquals
import org.junit.Test

class HitboxRepositoryTest {

    @Test
    fun computeDefaultHitboxes_coversFullScreenWithoutEdgeGaps() {
        val inset = HitboxRepository.CONTENT_INSET_PX
        for (mode in listOf(4, 6, 8, 10, 12, 16)) {
            val width = 2341f // Intentionally non-divisible width
            val height = 1080f
            val boxes = HitboxRepository.computeDefaultHitboxes(mode, width, height, inset)
            assertEquals(mode, boxes.size)

            // Effective hitboxes (undoing 20px inset on both sides) must start at 0 and reach full width.
            val firstInnerLeft = boxes.first().x + inset
            val lastInnerRight = boxes.last().x + boxes.last().width - inset
            assertEquals(0f, firstInnerLeft, 0.01f)
            assertEquals(width, lastInnerRight, 0.01f)

            for (i in 0 until boxes.size - 1) {
                val curRight = boxes[i].x + boxes[i].width - inset
                val nextLeft = boxes[i + 1].x + inset
                assertEquals(curRight, nextLeft, 0.01f)
            }
        }
    }

    @Test
    fun hitboxKey_preservesLegacy6KAndExtendedModeNaming() {
        assertEquals("hitbox_1_x", HitboxRepository.hitboxKey(6, 0, "x"))
        assertEquals("hitbox_6_h", HitboxRepository.hitboxKey(6, 5, "h"))
        assertEquals("hitbox_left_8_0", HitboxRepository.hitboxKey(8, 0, "x"))
        assertEquals("hitbox_height_10_9", HitboxRepository.hitboxKey(10, 9, "h"))
    }
}
