package com.quyetgd.keyvieweroverlay.uwu

import kotlin.math.abs

data class UwuKeyDrawSpec(
    val keyNumber: Int,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

data class UwuViewport(
    val cropLeft: Float,
    val cropTop: Float,
    val width: Float,
    val height: Float
)

/**
 * Pure mapping and geometry specification for the 16-key UwU KeyViewer
 * (ported from Line-KeyViewer-master's 16-key piano coordinate system).
 * Maps original KeyViewer modes (4K, 6K, 8K, 10K, 12K, 16K) onto the 16 UwU keys.
 */
object UwuKeyMapper {

    const val TOTAL_UWU_KEYS = 16

    /** Tight union bounding box around Line + Cat + Piano + Paws in 540x450 source space. */
    const val CROP_LEFT = 81f
    const val CROP_TOP = 23f
    const val SOURCE_WIDTH = 364f
    const val SOURCE_HEIGHT = 346f

    /** Full LineKeyViewer Form1 ClientSize frame (used when table or background is visible). */
    const val FULL_SOURCE_WIDTH = 540f
    const val FULL_SOURCE_HEIGHT = 420f

    val TIGHT_VIEWPORT = UwuViewport(CROP_LEFT, CROP_TOP, SOURCE_WIDTH, SOURCE_HEIGHT)
    val FULL_VIEWPORT = UwuViewport(0f, 0f, FULL_SOURCE_WIDTH, FULL_SOURCE_HEIGHT)

    const val BASE_DP_PER_SOURCE_PX = 0.5f

    const val CAT_OFFSET_Y = 74f
    const val RIGHT_HALF_OFFSET_X = 270f

    private val MAP_4K = intArrayOf(3, 4, 5, 6)
    private val MAP_6K = intArrayOf(2, 3, 4, 5, 6, 7)
    private val MAP_8K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
    private val MAP_10K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 12, 13)
    private val MAP_12K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 11, 12, 13, 14)
    private val MAP_16K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)

    /** Coordinates from LineKeyViewer Form1.cs + native sprite dimensions. Index 0 = key1. */
    val KEY_SPECS: Array<UwuKeyDrawSpec> = arrayOf(
        UwuKeyDrawSpec(1, 117, 232, 61, 39),
        UwuKeyDrawSpec(2, 151, 239, 56, 40),
        UwuKeyDrawSpec(3, 186, 246, 52, 41),
        UwuKeyDrawSpec(4, 217, 254, 50, 39),
        UwuKeyDrawSpec(5, 247, 262, 50, 39),
        UwuKeyDrawSpec(6, 277, 269, 49, 39),
        UwuKeyDrawSpec(7, 307, 275, 47, 39),
        UwuKeyDrawSpec(8, 336, 283, 46, 38),
        UwuKeyDrawSpec(9, 158, 215, 39, 22),
        UwuKeyDrawSpec(10, 185, 221, 40, 23),
        UwuKeyDrawSpec(11, 215, 227, 39, 24),
        UwuKeyDrawSpec(12, 244, 234, 39, 25),
        UwuKeyDrawSpec(13, 273, 240, 38, 26),
        UwuKeyDrawSpec(14, 301, 247, 39, 26),
        UwuKeyDrawSpec(15, 330, 254, 40, 26),
        UwuKeyDrawSpec(16, 359, 261, 39, 26)
    )

    fun resolveViewport(hideTable: Boolean, backgroundColor: Int): UwuViewport {
        val bgAlpha = (backgroundColor ushr 24) and 0xFF
        return if (hideTable && bgAlpha == 0) TIGHT_VIEWPORT else FULL_VIEWPORT
    }

    fun mapLaneToUwuKey(keyMode: Int, lane: Int, flipHorizontal: Boolean = false): Int {
        if (lane < 0) return -1
        val baseKey = when (keyMode) {
            4 -> MAP_4K.getOrNull(lane)
            6 -> MAP_6K.getOrNull(lane)
            8 -> MAP_8K.getOrNull(lane)
            10 -> MAP_10K.getOrNull(lane)
            12 -> MAP_12K.getOrNull(lane)
            16 -> MAP_16K.getOrNull(lane)
            else -> if (lane in 0 until TOTAL_UWU_KEYS) lane + 1 else null
        } ?: return -1

        return if (flipHorizontal) mirrorKey(baseKey) else baseKey
    }

    fun mirrorKey(uwuKey: Int): Int = when (uwuKey) {
        in 1..8 -> 9 - uwuKey
        in 9..16 -> 25 - uwuKey
        else -> uwuKey
    }

    /** Keys on the viewer's left half of the piano (1..4, 9..12). */
    fun isViewerLeftSideKey(uwuKey: Int): Boolean = uwuKey in 1..4 || uwuKey in 9..12

    /** Keys on the viewer's right half of the piano (5..8, 13..16). */
    fun isViewerRightSideKey(uwuKey: Int): Boolean = uwuKey in 5..8 || uwuKey in 13..16

    fun shouldHeadSlam(pressedKeys: Collection<Int>): Boolean {
        if (pressedKeys.isEmpty()) return false
        var leftCount = 0
        var rightCount = 0
        var has1 = false
        var has2 = false
        var has3 = false
        var has4 = false
        var has5 = false
        var has6 = false
        var has7 = false
        var has8 = false
        for (k in pressedKeys) {
            if (isViewerLeftSideKey(k)) leftCount++
            else if (isViewerRightSideKey(k)) rightCount++
            when (k) {
                1 -> has1 = true
                2 -> has2 = true
                3 -> has3 = true
                4 -> has4 = true
                5 -> has5 = true
                6 -> has6 = true
                7 -> has7 = true
                8 -> has8 = true
            }
        }
        val leftTriggered = leftCount >= 8 || (has1 && has2 && has3 && has4)
        val rightTriggered = rightCount >= 8 || (has5 && has6 && has7 && has8)
        return leftTriggered && rightTriggered
    }

    /**
     * Converts a local view touch point in [0..viewWidth] x [0..viewHeight] into the nearest
     * 1-based UwU key (1..16) in pre-flip source space so interactive preview taps light up keys.
     */
    fun hitTestKeyInView(
        localX: Float,
        localY: Float,
        viewWidth: Float,
        viewHeight: Float,
        flipHorizontal: Boolean,
        viewport: UwuViewport = TIGHT_VIEWPORT
    ): Int {
        if (viewWidth <= 0f || viewHeight <= 0f) return -1
        val normalizedX = if (flipHorizontal) (viewWidth - localX) else localX
        val srcX = viewport.cropLeft + (normalizedX / viewWidth) * viewport.width
        val srcY = viewport.cropTop + (localY / viewHeight) * viewport.height

        var bestKey = -1
        var bestDistSq = Float.MAX_VALUE
        for (spec in KEY_SPECS) {
            val cx = spec.x + spec.width * 0.5f
            val cy = spec.y + spec.height * 0.5f
            if (srcX >= spec.x && srcX <= spec.x + spec.width &&
                srcY >= spec.y && srcY <= spec.y + spec.height
            ) {
                return spec.keyNumber
            }
            val dx = srcX - cx
            val dy = srcY - cy
            val distSq = dx * dx + dy * dy
            if (distSq < bestDistSq) {
                bestDistSq = distSq
                bestKey = spec.keyNumber
            }
        }
        if (bestKey == -1 || abs(srcY - 250f) > 120f) {
            return if (srcX < 252f) 3 else 6
        }
        return bestKey
    }
}
