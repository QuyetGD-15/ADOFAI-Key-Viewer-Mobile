package com.quyetgd.keyvieweroverlay.ui

import kotlin.math.abs

enum class AspectRatioPreset(val prefValue: String, val ratio: Float?) {
    DEVICE("device", null),
    RATIO_16_9("16_9", 16f / 9f),
    RATIO_4_3("4_3", 4f / 3f);

    companion object {
        fun fromPref(value: String?): AspectRatioPreset =
            entries.firstOrNull { it.prefValue == value } ?: DEVICE
    }
}

data class AlignRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

data class SnapResult(
    val x: Float,
    val y: Float,
    val guideVerticalX: Float? = null,
    val guideHorizontalY: Float? = null
)

/**
 * Pure geometry helpers for KeyViewer alignment frames (Device, 16:9, 4:3) and
 * edge/corner/center magnetic snapping during drag gestures.
 */
object ViewerAlignmentMath {

    fun computeAspectFrame(screenWidth: Float, screenHeight: Float, preset: AspectRatioPreset): AlignRect {
        val safeW = screenWidth.coerceAtLeast(1f)
        val safeH = screenHeight.coerceAtLeast(1f)
        val targetAspect = preset.ratio ?: return AlignRect(0f, 0f, safeW, safeH)
        val screenAspect = safeW / safeH
        return if (screenAspect > targetAspect) {
            val frameW = safeH * targetAspect
            val left = (safeW - frameW) * 0.5f
            AlignRect(left, 0f, left + frameW, safeH)
        } else {
            val frameH = safeW / targetAspect
            val top = (safeH - frameH) * 0.5f
            AlignRect(0f, top, safeW, top + frameH)
        }
    }

    fun snapViewerPosition(
        rawX: Float,
        rawY: Float,
        viewerScaledWidth: Float,
        viewerScaledHeight: Float,
        screenWidth: Float,
        screenHeight: Float,
        preset: AspectRatioPreset,
        snapThresholdPx: Float
    ): SnapResult {
        val safeW = screenWidth.coerceAtLeast(1f)
        val safeH = screenHeight.coerceAtLeast(1f)
        val boxW = viewerScaledWidth.coerceAtLeast(0f)
        val boxH = viewerScaledHeight.coerceAtLeast(0f)

        val maxX = (safeW - boxW).coerceAtLeast(0f)
        val maxY = (safeH - boxH).coerceAtLeast(0f)
        val clampedX = rawX.coerceIn(0f, maxX)
        val clampedY = rawY.coerceIn(0f, maxY)

        val frame = computeAspectFrame(safeW, safeH, preset)

        val xCandidates = buildList {
            add(frame.left.coerceIn(0f, maxX) to frame.left)
            add((frame.right - boxW).coerceIn(0f, maxX) to frame.right)
            add((frame.centerX - boxW * 0.5f).coerceIn(0f, maxX) to frame.centerX)
            if (preset != AspectRatioPreset.DEVICE) {
                add(0f to 0f)
                add(maxX to safeW)
            }
        }

        val yCandidates = buildList {
            add(frame.top.coerceIn(0f, maxY) to frame.top)
            add((frame.bottom - boxH).coerceIn(0f, maxY) to frame.bottom)
            add((frame.centerY - boxH * 0.5f).coerceIn(0f, maxY) to frame.centerY)
            if (preset != AspectRatioPreset.DEVICE) {
                add(0f to 0f)
                add(maxY to safeH)
            }
        }

        val snappedX = pickNearestSnap(clampedX, xCandidates, snapThresholdPx)
        val snappedY = pickNearestSnap(clampedY, yCandidates, snapThresholdPx)

        return SnapResult(
            x = snappedX?.first ?: clampedX,
            y = snappedY?.first ?: clampedY,
            guideVerticalX = snappedX?.second,
            guideHorizontalY = snappedY?.second
        )
    }

    private fun pickNearestSnap(
        value: Float,
        candidates: List<Pair<Float, Float>>,
        threshold: Float
    ): Pair<Float, Float>? {
        var best: Pair<Float, Float>? = null
        var bestDist = threshold
        for (candidate in candidates) {
            val dist = abs(value - candidate.first)
            if (dist <= bestDist) {
                bestDist = dist
                best = candidate
            }
        }
        return best
    }
}
