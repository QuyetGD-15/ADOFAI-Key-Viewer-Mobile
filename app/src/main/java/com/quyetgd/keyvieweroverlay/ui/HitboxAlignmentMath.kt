package com.quyetgd.keyvieweroverlay.ui

import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import kotlin.math.abs

data class HitboxSnapResult(
    val x: Float,
    val y: Float,
    val width: Int,
    val height: Int,
    val guideVerticalX: Float? = null,
    val guideHorizontalY: Float? = null
)

/**
 * Pure geometry and magnetic snapping logic for custom Hitbox editing.
 * Accounts for the 20 physical-pixel visual inset around HitboxView's corner handles
 * so snapped visual edges align flush with frame bounds and adjacent hitboxes.
 */
object HitboxAlignmentMath {

    fun moveWithSnap(
        rawViewX: Float,
        rawViewY: Float,
        viewWidth: Int,
        viewHeight: Int,
        screenWidth: Float,
        screenHeight: Float,
        preset: AspectRatioPreset,
        otherBoxes: List<AlignRect>,
        snapEnabled: Boolean,
        snapThresholdPx: Float,
        insetPx: Float = HitboxRepository.CONTENT_INSET_PX
    ): HitboxSnapResult {
        val safeW = screenWidth.coerceAtLeast(1f)
        val safeH = screenHeight.coerceAtLeast(1f)
        val w = viewWidth.toFloat()
        val h = viewHeight.toFloat()

        val minX = -insetPx
        val maxX = (safeW - w + insetPx).coerceAtLeast(minX)
        val minY = -insetPx
        val maxY = (safeH - h + insetPx).coerceAtLeast(minY)

        var clampedX = rawViewX.coerceIn(minX, maxX)
        var clampedY = rawViewY.coerceIn(minY, maxY)

        if (!snapEnabled) {
            return HitboxSnapResult(clampedX, clampedY, viewWidth, viewHeight)
        }

        val frame = ViewerAlignmentMath.computeAspectFrame(safeW, safeH, preset)
        val xTargets = buildXTargets(frame, safeW, preset, otherBoxes)
        val yTargets = buildYTargets(frame, safeH, preset, otherBoxes)

        val visualLeft = clampedX + insetPx
        val visualRight = clampedX + w - insetPx
        val snapX = pickSnapMoveAxis(visualLeft, visualRight, xTargets, snapThresholdPx)
        var guideX: Float? = null
        if (snapX != null) {
            val snappedViewX = if (snapX.first) snapX.second - insetPx else snapX.second - w + insetPx
            if (snappedViewX in (minX - 0.5f)..(maxX + 0.5f)) {
                clampedX = snappedViewX.coerceIn(minX, maxX)
                guideX = snapX.second
            }
        }

        val visualTop = clampedY + insetPx
        val visualBottom = clampedY + h - insetPx
        val snapY = pickSnapMoveAxis(visualTop, visualBottom, yTargets, snapThresholdPx)
        var guideY: Float? = null
        if (snapY != null) {
            val snappedViewY = if (snapY.first) snapY.second - insetPx else snapY.second - h + insetPx
            if (snappedViewY in (minY - 0.5f)..(maxY + 0.5f)) {
                clampedY = snappedViewY.coerceIn(minY, maxY)
                guideY = snapY.second
            }
        }

        return HitboxSnapResult(clampedX, clampedY, viewWidth, viewHeight, guideX, guideY)
    }

    /**
     * Resizes a corner handle ([handle]: 0=TL, 1=TR, 2=BL, 3=BR) while optionally snapping
     * the moving edges to [otherBoxes], [preset] frame edges, and screen bounds.
     */
    fun resizeCornerWithSnap(
        handle: Int,
        initialViewX: Float,
        initialViewY: Float,
        initialWidth: Float,
        initialHeight: Float,
        deltaX: Float,
        deltaY: Float,
        minViewWidth: Float,
        minViewHeight: Float,
        screenWidth: Float,
        screenHeight: Float,
        preset: AspectRatioPreset,
        otherBoxes: List<AlignRect>,
        snapEnabled: Boolean,
        snapThresholdPx: Float,
        insetPx: Float = HitboxRepository.CONTENT_INSET_PX
    ): HitboxSnapResult {
        val safeW = screenWidth.coerceAtLeast(1f)
        val safeH = screenHeight.coerceAtLeast(1f)
        val frame = ViewerAlignmentMath.computeAspectFrame(safeW, safeH, preset)
        val xTargets = if (snapEnabled) buildXTargets(frame, safeW, preset, otherBoxes) else emptyList()
        val yTargets = if (snapEnabled) buildYTargets(frame, safeH, preset, otherBoxes) else emptyList()

        val initLeft = initialViewX + insetPx
        val initTop = initialViewY + insetPx
        val initRight = initialViewX + initialWidth - insetPx
        val initBottom = initialViewY + initialHeight - insetPx
        val minVisualW = (minViewWidth - 2f * insetPx).coerceAtLeast(16f)
        val minVisualH = (minViewHeight - 2f * insetPx).coerceAtLeast(16f)

        val movesLeft = handle == 0 || handle == 2
        val movesTop = handle == 0 || handle == 1

        var vLeft = initLeft
        var vRight = initRight
        var guideX: Float? = null
        if (movesLeft) {
            val candidate = (initLeft + deltaX).coerceIn(0f, initRight - minVisualW)
            val snap = if (snapEnabled) pickNearest(candidate, xTargets, snapThresholdPx) else null
            if (snap != null && snap <= initRight - minVisualW && snap >= 0f) {
                vLeft = snap
                guideX = snap
            } else {
                vLeft = candidate
            }
        } else {
            val candidate = (initRight + deltaX).coerceIn(initLeft + minVisualW, safeW)
            val snap = if (snapEnabled) pickNearest(candidate, xTargets, snapThresholdPx) else null
            if (snap != null && snap >= initLeft + minVisualW && snap <= safeW) {
                vRight = snap
                guideX = snap
            } else {
                vRight = candidate
            }
        }

        var vTop = initTop
        var vBottom = initBottom
        var guideY: Float? = null
        if (movesTop) {
            val candidate = (initTop + deltaY).coerceIn(0f, initBottom - minVisualH)
            val snap = if (snapEnabled) pickNearest(candidate, yTargets, snapThresholdPx) else null
            if (snap != null && snap <= initBottom - minVisualH && snap >= 0f) {
                vTop = snap
                guideY = snap
            } else {
                vTop = candidate
            }
        } else {
            val candidate = (initBottom + deltaY).coerceIn(initTop + minVisualH, safeH)
            val snap = if (snapEnabled) pickNearest(candidate, yTargets, snapThresholdPx) else null
            if (snap != null && snap >= initTop + minVisualH && snap <= safeH) {
                vBottom = snap
                guideY = snap
            } else {
                vBottom = candidate
            }
        }

        val outX = vLeft - insetPx
        val outY = vTop - insetPx
        val outW = (vRight - vLeft + 2f * insetPx).toInt().coerceAtLeast(minViewWidth.toInt())
        val outH = (vBottom - vTop + 2f * insetPx).toInt().coerceAtLeast(minViewHeight.toInt())
        return HitboxSnapResult(outX, outY, outW, outH, guideX, guideY)
    }

    private fun buildXTargets(
        frame: AlignRect,
        screenWidth: Float,
        preset: AspectRatioPreset,
        otherBoxes: List<AlignRect>
    ): List<Float> = buildList(otherBoxes.size * 2 + 4) {
        add(frame.left)
        add(frame.right)
        if (preset != AspectRatioPreset.DEVICE) {
            add(0f)
            add(screenWidth)
        }
        for (other in otherBoxes) {
            add(other.left)
            add(other.right)
        }
    }

    private fun buildYTargets(
        frame: AlignRect,
        screenHeight: Float,
        preset: AspectRatioPreset,
        otherBoxes: List<AlignRect>
    ): List<Float> = buildList(otherBoxes.size * 2 + 4) {
        add(frame.top)
        add(frame.bottom)
        if (preset != AspectRatioPreset.DEVICE) {
            add(0f)
            add(screenHeight)
        }
        for (other in otherBoxes) {
            add(other.top)
            add(other.bottom)
        }
    }

    /** Returns Pair(true if startEdge matched, targetCoordinate), or null. */
    private fun pickSnapMoveAxis(
        startEdge: Float,
        endEdge: Float,
        targets: List<Float>,
        threshold: Float
    ): Pair<Boolean, Float>? {
        var bestDist = threshold
        var best: Pair<Boolean, Float>? = null
        for (t in targets) {
            val dStart = abs(startEdge - t)
            if (dStart < bestDist || (best == null && dStart <= bestDist)) {
                bestDist = dStart
                best = true to t
            }
            val dEnd = abs(endEdge - t)
            if (dEnd < bestDist || (best == null && dEnd <= bestDist)) {
                bestDist = dEnd
                best = false to t
            }
        }
        return best
    }

    private fun pickNearest(value: Float, targets: List<Float>, threshold: Float): Float? {
        var bestDist = threshold
        var best: Float? = null
        for (t in targets) {
            val d = abs(value - t)
            if (d <= bestDist) {
                bestDist = d
                best = t
            }
        }
        return best
    }
}
