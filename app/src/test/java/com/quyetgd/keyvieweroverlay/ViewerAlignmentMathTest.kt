package com.quyetgd.keyvieweroverlay

import com.quyetgd.keyvieweroverlay.ui.AspectRatioPreset
import com.quyetgd.keyvieweroverlay.ui.ViewerAlignmentMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ViewerAlignmentMathTest {

    @Test
    fun computeAspectFrame_centers16By9And4By3OnUltrawideScreen() {
        val device = ViewerAlignmentMath.computeAspectFrame(2400f, 1080f, AspectRatioPreset.DEVICE)
        assertEquals(0f, device.left, 0.01f)
        assertEquals(2400f, device.right, 0.01f)
        assertEquals(0f, device.top, 0.01f)
        assertEquals(1080f, device.bottom, 0.01f)

        val frame16x9 = ViewerAlignmentMath.computeAspectFrame(2400f, 1080f, AspectRatioPreset.RATIO_16_9)
        assertEquals(240f, frame16x9.left, 0.5f)
        assertEquals(2160f, frame16x9.right, 0.5f)
        assertEquals(0f, frame16x9.top, 0.01f)
        assertEquals(1080f, frame16x9.bottom, 0.01f)

        val frame4x3 = ViewerAlignmentMath.computeAspectFrame(2400f, 1080f, AspectRatioPreset.RATIO_4_3)
        assertEquals(480f, frame4x3.left, 0.5f)
        assertEquals(1920f, frame4x3.right, 0.5f)
        assertEquals(0f, frame4x3.top, 0.01f)
        assertEquals(1080f, frame4x3.bottom, 0.01f)
    }

    @Test
    fun computeAspectFrame_letterboxesWiderRatioOnSquarerScreen() {
        val frame16x9 = ViewerAlignmentMath.computeAspectFrame(1600f, 1200f, AspectRatioPreset.RATIO_16_9)
        assertEquals(0f, frame16x9.left, 0.01f)
        assertEquals(1600f, frame16x9.right, 0.01f)
        assertEquals(150f, frame16x9.top, 0.5f)
        assertEquals(1050f, frame16x9.bottom, 0.5f)
    }

    @Test
    fun snapViewerPosition_snapsToCornersAndEdgesOnDeviceScreen() {
        val snapTopLeft = ViewerAlignmentMath.snapViewerPosition(
            rawX = 18f,
            rawY = 12f,
            viewerScaledWidth = 300f,
            viewerScaledHeight = 140f,
            screenWidth = 2400f,
            screenHeight = 1080f,
            preset = AspectRatioPreset.DEVICE,
            snapThresholdPx = 30f
        )
        assertEquals(0f, snapTopLeft.x, 0.01f)
        assertEquals(0f, snapTopLeft.y, 0.01f)
        assertEquals(0f, snapTopLeft.guideVerticalX ?: -1f, 0.01f)
        assertEquals(0f, snapTopLeft.guideHorizontalY ?: -1f, 0.01f)

        val snapBottomRight = ViewerAlignmentMath.snapViewerPosition(
            rawX = 2085f,
            rawY = 925f,
            viewerScaledWidth = 300f,
            viewerScaledHeight = 140f,
            screenWidth = 2400f,
            screenHeight = 1080f,
            preset = AspectRatioPreset.DEVICE,
            snapThresholdPx = 30f
        )
        assertEquals(2100f, snapBottomRight.x, 0.01f)
        assertEquals(940f, snapBottomRight.y, 0.01f)
        assertEquals(2400f, snapBottomRight.guideVerticalX ?: -1f, 0.01f)
        assertEquals(1080f, snapBottomRight.guideHorizontalY ?: -1f, 0.01f)
    }

    @Test
    fun snapViewerPosition_snapsTo16By9FrameEdgesAndDoesNotSnapToCenter() {
        val snapFrameBottomLeft = ViewerAlignmentMath.snapViewerPosition(
            rawX = 250f,
            rawY = 930f,
            viewerScaledWidth = 300f,
            viewerScaledHeight = 140f,
            screenWidth = 2400f,
            screenHeight = 1080f,
            preset = AspectRatioPreset.RATIO_16_9,
            snapThresholdPx = 24f
        )
        assertEquals(240f, snapFrameBottomLeft.x, 0.5f)
        assertEquals(940f, snapFrameBottomLeft.y, 0.5f)
        assertEquals(240f, snapFrameBottomLeft.guideVerticalX ?: -1f, 0.5f)
        assertEquals(1080f, snapFrameBottomLeft.guideHorizontalY ?: -1f, 0.5f)

        val nearCenter = ViewerAlignmentMath.snapViewerPosition(
            rawX = 1045f,
            rawY = 470f,
            viewerScaledWidth = 300f,
            viewerScaledHeight = 140f,
            screenWidth = 2400f,
            screenHeight = 1080f,
            preset = AspectRatioPreset.RATIO_16_9,
            snapThresholdPx = 24f
        )
        assertEquals(1045f, nearCenter.x, 0.01f)
        assertEquals(470f, nearCenter.y, 0.01f)
        assertNull(nearCenter.guideVerticalX)
        assertNull(nearCenter.guideHorizontalY)
    }

    @Test
    fun snapViewerPosition_clampsOutOfBoundsAndLeavesMidDragUnsnapped() {
        val midDrag = ViewerAlignmentMath.snapViewerPosition(
            rawX = 700f,
            rawY = 300f,
            viewerScaledWidth = 300f,
            viewerScaledHeight = 140f,
            screenWidth = 2400f,
            screenHeight = 1080f,
            preset = AspectRatioPreset.DEVICE,
            snapThresholdPx = 24f
        )
        assertEquals(700f, midDrag.x, 0.01f)
        assertEquals(300f, midDrag.y, 0.01f)
        assertNull(midDrag.guideVerticalX)
        assertNull(midDrag.guideHorizontalY)

        val clampedNeg = ViewerAlignmentMath.snapViewerPosition(
            rawX = -120f,
            rawY = -50f,
            viewerScaledWidth = 300f,
            viewerScaledHeight = 140f,
            screenWidth = 2400f,
            screenHeight = 1080f,
            preset = AspectRatioPreset.DEVICE,
            snapThresholdPx = 24f
        )
        assertEquals(0f, clampedNeg.x, 0.01f)
        assertEquals(0f, clampedNeg.y, 0.01f)
    }
}
