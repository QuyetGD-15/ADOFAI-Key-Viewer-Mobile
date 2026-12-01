package com.quyetgd.keyvieweroverlay

import com.quyetgd.keyvieweroverlay.ui.AlignRect
import com.quyetgd.keyvieweroverlay.ui.AspectRatioPreset
import com.quyetgd.keyvieweroverlay.ui.HitboxAlignmentMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HitboxAlignmentMathTest {

    @Test
    fun moveWithSnap_snapsToFrameAndAdjacentHitboxFlushWithZeroGap() {
        val other = AlignRect(left = 240f, top = 0f, right = 640f, bottom = 1080f)
        // Dragging box whose visual left is 652f (viewX = 632f) near other.right = 640f,
        // and visual top is 12f (viewY = -8f) near frame.top = 0f.
        val snapped = HitboxAlignmentMath.moveWithSnap(
            rawViewX = 632f,
            rawViewY = -8f,
            viewWidth = 440,
            viewHeight = 540,
            screenWidth = 2400f,
            screenHeight = 1080f,
            preset = AspectRatioPreset.RATIO_16_9,
            otherBoxes = listOf(other),
            snapEnabled = true,
            snapThresholdPx = 24f
        )
        // Visual left should align cleanly at 640f => viewX = 620f, visual top at 0f => viewY = -20f.
        assertEquals(620f, snapped.x, 0.5f)
        assertEquals(-20f, snapped.y, 0.5f)
        assertEquals(640f, snapped.guideVerticalX ?: -1f, 0.5f)
        assertEquals(0f, snapped.guideHorizontalY ?: -1f, 0.5f)
    }

    @Test
    fun moveWithSnap_respectsDisabledSnap() {
        val result = HitboxAlignmentMath.moveWithSnap(
            rawViewX = -10f,
            rawViewY = 5f,
            viewWidth = 340,
            viewHeight = 540,
            screenWidth = 2400f,
            screenHeight = 1080f,
            preset = AspectRatioPreset.DEVICE,
            otherBoxes = emptyList(),
            snapEnabled = false,
            snapThresholdPx = 30f
        )
        assertEquals(-10f, result.x, 0.01f)
        assertEquals(5f, result.y, 0.01f)
        assertNull(result.guideVerticalX)
        assertNull(result.guideHorizontalY)
    }

    @Test
    fun resizeCornerWithSnap_snapsRightEdgeToAdjacentBox() {
        val rightNeighbor = AlignRect(left = 900f, top = 0f, right = 1300f, bottom = 1080f)
        // Corner 3 = Bottom-Right; initial visual rect [300, 100] .. [700, 700]
        val resized = HitboxAlignmentMath.resizeCornerWithSnap(
            handle = 3,
            initialViewX = 280f,
            initialViewY = 80f,
            initialWidth = 440f,
            initialHeight = 640f,
            deltaX = 190f, // target visual right = 890f (near 900f)
            deltaY = 365f, // target visual bottom = 1065f (near 1080f)
            minViewWidth = 140f,
            minViewHeight = 140f,
            screenWidth = 2400f,
            screenHeight = 1080f,
            preset = AspectRatioPreset.DEVICE,
            otherBoxes = listOf(rightNeighbor),
            snapEnabled = true,
            snapThresholdPx = 24f
        )
        // visual right = 900 => view width = (900 - 300) + 40 = 640
        // visual bottom = 1080 => view height = (1080 - 100) + 40 = 1020
        assertEquals(280f, resized.x, 0.5f)
        assertEquals(80f, resized.y, 0.5f)
        assertEquals(640, resized.width)
        assertEquals(1020, resized.height)
        assertEquals(900f, resized.guideVerticalX ?: -1f, 0.5f)
        assertEquals(1080f, resized.guideHorizontalY ?: -1f, 0.5f)
    }
}
