package com.quyetgd.keyvieweroverlay

import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout

object LayoutEngine {

    fun applyLayout(
        frameWorkspace: FrameLayout,
        keyContainers: Array<out View?>,
        keyWidthPx: Int,
        keyHeightPx: Int,
        spacingPx: Int,
        kpsContainer: View?,
        totalContainer: View?,
        keyMode: Int
    ) {
        when (keyMode) {
            10 -> apply10KJipperLayout(frameWorkspace, keyContainers, keyWidthPx, keyHeightPx, spacingPx, kpsContainer, totalContainer)
            12 -> apply12KLayout(frameWorkspace, keyContainers, keyWidthPx, keyHeightPx, spacingPx, kpsContainer, totalContainer)
            16 -> apply16KLayout(frameWorkspace, keyContainers, keyWidthPx, keyHeightPx, spacingPx, kpsContainer, totalContainer)
            else -> applyStandardLayout(frameWorkspace, keyContainers, keyWidthPx, keyHeightPx, spacingPx, kpsContainer, totalContainer, keyMode)
        }
    }

    /**
     * Computes (x, width) for a trail belonging to [lane]. Row-2 lanes in 10K/12K/16K align
     * inside the corresponding Row-1 key at 70% width so dual-row trails remain distinguishable.
     */
    fun trailGeometry(keyMode: Int, lane: Int, keyContainers: Array<out View?>): Pair<Float, Float>? {
        val direct = keyContainers.getOrNull(lane) ?: return null
        val mappedIndex = mappedRow1Lane(keyMode, lane)
        if (mappedIndex != -1) {
            val target = keyContainers.getOrNull(mappedIndex)
            if (target != null) {
                return (target.x + target.width * 0.15f) to (target.width * 0.70f)
            }
        }
        return direct.x to direct.width.toFloat()
    }

    /** Zero-allocation batch computation of trail X and Width for every lane in [keyMode]. */
    fun fillTrailBounds(
        keyMode: Int,
        keyContainers: Array<out View?>,
        outX: FloatArray,
        outWidth: FloatArray
    ): Boolean {
        val count = minOf(keyMode, keyContainers.size, outX.size, outWidth.size)
        var laidOut = count > 0
        for (lane in 0 until count) {
            val direct = keyContainers[lane] ?: continue
            val mappedIndex = mappedRow1Lane(keyMode, lane)
            val target = if (mappedIndex != -1) keyContainers.getOrNull(mappedIndex) else null
            if (target != null) {
                val w = target.width.toFloat()
                if (w <= 0f) laidOut = false
                outX[lane] = target.x + w * 0.15f
                outWidth[lane] = w * 0.70f
            } else {
                val w = direct.width.toFloat()
                if (w <= 0f) laidOut = false
                outX[lane] = direct.x
                outWidth[lane] = w
            }
        }
        return laidOut
    }

    private fun mappedRow1Lane(keyMode: Int, lane: Int): Int = when (keyMode) {
        10 -> when (lane) { 8 -> 3; 9 -> 4; else -> -1 }
        12 -> when (lane) { 8 -> 2; 9 -> 3; 10 -> 4; 11 -> 5; else -> -1 }
        16 -> if (lane in 8..15) lane - 8 else -1
        else -> -1
    }

    fun apply10KJipperLayout(
        frameWorkspace: FrameLayout,
        keyContainers: Array<out View?>,
        keyWidthPx: Int,
        keyHeightPx: Int,
        spacingPx: Int,
        kpsContainer: View?,
        totalContainer: View?
    ) {
        val stepX = keyWidthPx + spacingPx
        val totalWidth = (8 * keyWidthPx) + (7 * spacingPx)
        val totalHeight = (2 * keyHeightPx) + spacingPx
        val backWidthPx = (2.5f * keyWidthPx).toInt() + (2 * spacingPx)
        val centerX = totalWidth / 2f
        val backXLeft = (centerX - (spacingPx / 2f) - backWidthPx).toInt()
        val backXRight = (centerX + (spacingPx / 2f)).toInt()

        for (i in 0 until minOf(10, keyContainers.size)) {
            val container = keyContainers[i] ?: continue
            val params = container.layoutParams as FrameLayout.LayoutParams
            params.gravity = Gravity.BOTTOM or Gravity.START
            params.height = keyHeightPx
            when (i) {
                in 0..7 -> {
                    params.width = keyWidthPx
                    params.leftMargin = i * stepX
                    params.bottomMargin = keyHeightPx + spacingPx
                }
                8 -> {
                    params.width = backWidthPx
                    params.leftMargin = backXLeft
                    params.bottomMargin = 0
                }
                9 -> {
                    params.width = backWidthPx
                    params.leftMargin = backXRight
                    params.bottomMargin = 0
                }
            }
            container.layoutParams = params
        }
        val kpsTotalWidth = backXLeft - spacingPx
        layoutCounterBox(kpsContainer, kpsTotalWidth, keyHeightPx, leftMargin = 0)
        layoutCounterBox(totalContainer, kpsTotalWidth, keyHeightPx, leftMargin = totalWidth - kpsTotalWidth)
        applyWorkspaceSize(frameWorkspace, totalWidth, totalHeight)
    }

    fun apply12KLayout(
        frameWorkspace: FrameLayout,
        keyContainers: Array<out View?>,
        keyWidthPx: Int,
        keyHeightPx: Int,
        spacingPx: Int,
        kpsContainer: View?,
        totalContainer: View?
    ) {
        val stepX = keyWidthPx + spacingPx
        val totalWidth = (8 * keyWidthPx) + (7 * spacingPx)
        val totalHeight = (2 * keyHeightPx) + spacingPx
        val wOuter = keyWidthPx
        val wInner = (1.5f * keyWidthPx).toInt() + spacingPx
        val centerX = totalWidth / 2f
        val key10Left = (centerX - (spacingPx / 2f) - wInner).toInt()
        val key9Left = key10Left - spacingPx - wOuter
        val key11Left = (centerX + (spacingPx / 2f)).toInt()
        val key12Left = key11Left + wInner + spacingPx

        for (i in 0 until minOf(12, keyContainers.size)) {
            val container = keyContainers[i] ?: continue
            val params = container.layoutParams as FrameLayout.LayoutParams
            params.gravity = Gravity.BOTTOM or Gravity.START
            params.height = keyHeightPx
            when (i) {
                in 0..7 -> {
                    params.width = keyWidthPx
                    params.leftMargin = i * stepX
                    params.bottomMargin = keyHeightPx + spacingPx
                }
                8 -> {
                    params.width = wOuter
                    params.leftMargin = key9Left
                    params.bottomMargin = 0
                }
                9 -> {
                    params.width = wInner
                    params.leftMargin = key10Left
                    params.bottomMargin = 0
                }
                10 -> {
                    params.width = wInner
                    params.leftMargin = key11Left
                    params.bottomMargin = 0
                }
                11 -> {
                    params.width = wOuter
                    params.leftMargin = key12Left
                    params.bottomMargin = 0
                }
            }
            container.layoutParams = params
        }
        val kpsTotalWidth = key9Left - spacingPx
        layoutCounterBox(kpsContainer, kpsTotalWidth, keyHeightPx, leftMargin = 0)
        layoutCounterBox(totalContainer, kpsTotalWidth, keyHeightPx, leftMargin = totalWidth - kpsTotalWidth)
        applyWorkspaceSize(frameWorkspace, totalWidth, totalHeight)
    }

    fun apply16KLayout(
        frameWorkspace: FrameLayout,
        keyContainers: Array<out View?>,
        keyWidthPx: Int,
        keyHeightPx: Int,
        spacingPx: Int,
        kpsContainer: View?,
        totalContainer: View?
    ) {
        val stepX = keyWidthPx + spacingPx
        val totalWidth = (8 * keyWidthPx) + (7 * spacingPx)
        val counterHeight = (keyHeightPx * 0.65f).toInt()
        val totalHeight = (2 * keyHeightPx) + (2 * spacingPx) + counterHeight

        for (i in 0 until minOf(16, keyContainers.size)) {
            val container = keyContainers[i] ?: continue
            val params = container.layoutParams as FrameLayout.LayoutParams
            params.gravity = Gravity.BOTTOM or Gravity.START
            params.width = keyWidthPx
            params.height = keyHeightPx
            if (i < 8) {
                params.leftMargin = i * stepX
                params.bottomMargin = keyHeightPx + (2 * spacingPx) + counterHeight
            } else {
                params.leftMargin = (i - 8) * stepX
                params.bottomMargin = counterHeight + spacingPx
            }
            container.layoutParams = params
        }

        val counterWidth = (totalWidth - spacingPx) / 2
        layoutCounterBox(kpsContainer, counterWidth, counterHeight, leftMargin = 0)
        layoutCounterBox(totalContainer, counterWidth, counterHeight, leftMargin = totalWidth - counterWidth)
        applyWorkspaceSize(frameWorkspace, totalWidth, totalHeight)
    }

    fun applyStandardLayout(
        frameWorkspace: FrameLayout,
        keyContainers: Array<out View?>,
        keyWidthPx: Int,
        keyHeightPx: Int,
        spacingPx: Int,
        kpsContainer: View?,
        totalContainer: View?,
        keyCount: Int
    ) {
        val stepX = keyWidthPx + spacingPx
        val totalWidth = (keyCount * keyWidthPx) + ((keyCount - 1) * spacingPx)
        val counterHeight = (keyHeightPx * 0.65f).toInt()
        val totalHeight = keyHeightPx + spacingPx + counterHeight

        for (i in 0 until minOf(keyCount, keyContainers.size)) {
            val container = keyContainers[i] ?: continue
            val params = container.layoutParams as FrameLayout.LayoutParams
            params.gravity = Gravity.BOTTOM or Gravity.START
            params.width = keyWidthPx
            params.height = keyHeightPx
            params.leftMargin = i * stepX
            params.bottomMargin = counterHeight + spacingPx
            container.layoutParams = params
        }

        val counterWidth = (totalWidth - spacingPx) / 2
        layoutCounterBox(kpsContainer, counterWidth, counterHeight, leftMargin = 0)
        layoutCounterBox(totalContainer, counterWidth, counterHeight, leftMargin = totalWidth - counterWidth)
        applyWorkspaceSize(frameWorkspace, totalWidth, totalHeight)
    }

    private fun layoutCounterBox(view: View?, width: Int, height: Int, leftMargin: Int) {
        view ?: return
        val params = view.layoutParams as? FrameLayout.LayoutParams ?: FrameLayout.LayoutParams(0, 0)
        params.width = width
        params.height = height
        params.gravity = Gravity.BOTTOM or Gravity.START
        params.leftMargin = leftMargin
        params.bottomMargin = 0
        params.rightMargin = 0
        view.layoutParams = params
    }

    private fun applyWorkspaceSize(frameWorkspace: FrameLayout, totalWidth: Int, totalHeight: Int) {
        val frameParams = frameWorkspace.layoutParams as LinearLayout.LayoutParams
        frameParams.width = totalWidth
        frameParams.height = totalHeight
        frameParams.gravity = Gravity.CENTER_HORIZONTAL
        frameWorkspace.layoutParams = frameParams
    }
}
