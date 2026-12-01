package com.quyetgd.keyvieweroverlay.uwu

import com.quyetgd.keyvieweroverlay.data.UwuCharacter
import kotlin.math.abs

data class UwuKeyDrawSpec(
    val keyNumber: Int,
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int
)

data class UwuPos(
    val x: Float,
    val y: Float
)

data class UwuViewport(
    val cropLeft: Float,
    val cropTop: Float,
    val width: Float,
    val height: Float
)

/**
 * Pure mapping and geometry specification for the UwU KeyViewer characters
 * (ported from Line-KeyViewer-master and YoonKeyViewer-main, with foot keys excluded).
 */
object UwuKeyMapper {

    const val TOTAL_UWU_KEYS = 16
    const val DELEBI_UWU_KEYS = 10

    /** Line & Bongo Cat source viewports in 540x420 space. */
    const val CROP_LEFT = 81f
    const val CROP_TOP = 23f
    const val SOURCE_WIDTH = 364f
    const val SOURCE_HEIGHT = 346f
    const val FULL_SOURCE_WIDTH = 540f
    const val FULL_SOURCE_HEIGHT = 420f

    val TIGHT_VIEWPORT = UwuViewport(CROP_LEFT, CROP_TOP, SOURCE_WIDTH, SOURCE_HEIGHT)
    val FULL_VIEWPORT = UwuViewport(0f, 0f, FULL_SOURCE_WIDTH, FULL_SOURCE_HEIGHT)

    /** Yoon source viewports in 600x600 prefab space (bottom foot-key space omitted). */
    val YOON_TIGHT_VIEWPORT = UwuViewport(146f, 23f, 314f, 396f)
    val YOON_DESK_VIEWPORT = UwuViewport(62f, 23f, 495f, 427f)
    val YOON_BG_VIEWPORT = UwuViewport(0f, 0f, 600f, 470f)

    /** Delebi source viewports in 400x425 native sprite space (no desk). */
    val DELEBI_TIGHT_VIEWPORT = UwuViewport(33f, 19f, 341f, 360f)
    val DELEBI_BG_VIEWPORT = UwuViewport(0f, 0f, 400f, 425f)

    const val BASE_DP_PER_SOURCE_PX = 0.5f

    const val CAT_OFFSET_Y = 74f
    const val RIGHT_HALF_OFFSET_X = 270f

    private val MAP_4K = intArrayOf(3, 4, 5, 6)
    private val MAP_6K = intArrayOf(2, 3, 4, 5, 6, 7)
    private val MAP_8K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8)
    private val MAP_10K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 12, 13)
    private val MAP_12K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 11, 12, 13, 14)
    private val MAP_16K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)

    private val MAP_DELEBI_10K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
    private val MAP_DELEBI_12K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 9, 10, 10)
    private val MAP_DELEBI_16K = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 9, 9, 9, 10, 10, 10, 10)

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

    // Yoon trimmed positions & key/hand bounding boxes (600x600 prefab space, no feet/legs)
    val YOON_IDLE_POS = UwuPos(217f, 23f)
    val YOON_WINK_POS = UwuPos(217f, 23f)
    val YOON_NERVOUS_POS = UwuPos(217f, 23f)
    val YOON_SMASH_POS = UwuPos(188f, 106f)
    val YOON_DESK_POS = UwuPos(62f, 280f)
    val YOON_PIANO_POS = UwuPos(146f, 278f)
    val YOON_UNPRESSED_LEFT_POS = UwuPos(248f, 205f)
    val YOON_UNPRESSED_RIGHT_POS = UwuPos(352f, 216f)

    val YOON_KEY_SPECS: Array<UwuKeyDrawSpec> = arrayOf(
        UwuKeyDrawSpec(1, 160, 295, 65, 32),
        UwuKeyDrawSpec(2, 193, 303, 61, 31),
        UwuKeyDrawSpec(3, 225, 309, 58, 33),
        UwuKeyDrawSpec(4, 255, 316, 56, 33),
        UwuKeyDrawSpec(5, 283, 323, 57, 33),
        UwuKeyDrawSpec(6, 313, 330, 58, 33),
        UwuKeyDrawSpec(7, 344, 337, 58, 34),
        UwuKeyDrawSpec(8, 376, 344, 58, 36),
        UwuKeyDrawSpec(9, 195, 280, 55, 26),
        UwuKeyDrawSpec(10, 223, 285, 54, 28),
        UwuKeyDrawSpec(11, 252, 291, 54, 29),
        UwuKeyDrawSpec(12, 282, 297, 52, 29),
        UwuKeyDrawSpec(13, 310, 303, 52, 30),
        UwuKeyDrawSpec(14, 338, 310, 55, 30),
        UwuKeyDrawSpec(15, 369, 316, 54, 32),
        UwuKeyDrawSpec(16, 400, 323, 52, 32)
    )

    val YOON_HAND_SPECS: Array<UwuKeyDrawSpec> = arrayOf(
        UwuKeyDrawSpec(1, 193, 207, 99, 103),
        UwuKeyDrawSpec(2, 219, 208, 74, 117),
        UwuKeyDrawSpec(3, 239, 207, 55, 128),
        UwuKeyDrawSpec(4, 229, 172, 146, 179),
        UwuKeyDrawSpec(5, 281, 172, 144, 191),
        UwuKeyDrawSpec(6, 325, 222, 93, 136),
        UwuKeyDrawSpec(7, 350, 221, 75, 142),
        UwuKeyDrawSpec(8, 366, 222, 68, 148),
        UwuKeyDrawSpec(9, 206, 206, 86, 91),
        UwuKeyDrawSpec(10, 233, 205, 59, 100),
        UwuKeyDrawSpec(11, 252, 205, 47, 107),
        UwuKeyDrawSpec(12, 239, 207, 75, 106),
        UwuKeyDrawSpec(13, 326, 222, 107, 105),
        UwuKeyDrawSpec(14, 347, 221, 86, 114),
        UwuKeyDrawSpec(15, 366, 222, 63, 121),
        UwuKeyDrawSpec(16, 366, 223, 73, 126)
    )

    // Delebi trimmed positions & 10-key/hand bounding boxes (400x425 native space, no desk)
    val DELEBI_IDLE_POS = UwuPos(85f, 19f)
    val DELEBI_WINK_POS = UwuPos(85f, 19f)
    val DELEBI_SMASH_POS = UwuPos(105f, 94f)
    val DELEBI_PIANO_POS = UwuPos(33f, 220f)
    val DELEBI_UNPRESSED_LEFT_POS = UwuPos(114f, 211f)
    val DELEBI_UNPRESSED_RIGHT_POS = UwuPos(221f, 186f)

    val DELEBI_KEY_SPECS: Array<UwuKeyDrawSpec> = arrayOf(
        UwuKeyDrawSpec(1, 92, 298, 48, 32),
        UwuKeyDrawSpec(2, 124, 291, 47, 31),
        UwuKeyDrawSpec(3, 155, 283, 47, 32),
        UwuKeyDrawSpec(4, 186, 276, 45, 31),
        UwuKeyDrawSpec(5, 215, 270, 45, 30),
        UwuKeyDrawSpec(6, 242, 262, 49, 31),
        UwuKeyDrawSpec(7, 272, 255, 50, 31),
        UwuKeyDrawSpec(8, 301, 249, 50, 29),
        UwuKeyDrawSpec(9, 71, 250, 136, 52),
        UwuKeyDrawSpec(10, 193, 226, 125, 46)
    )

    val DELEBI_HAND_SPECS: Array<UwuKeyDrawSpec> = arrayOf(
        UwuKeyDrawSpec(1, 107, 235, 49, 71),
        UwuKeyDrawSpec(2, 115, 227, 37, 74),
        UwuKeyDrawSpec(3, 121, 234, 63, 64),
        UwuKeyDrawSpec(4, 119, 236, 93, 55),
        UwuKeyDrawSpec(5, 211, 205, 40, 72),
        UwuKeyDrawSpec(6, 209, 204, 62, 66),
        UwuKeyDrawSpec(7, 214, 203, 82, 66),
        UwuKeyDrawSpec(8, 212, 204, 98, 52),
        UwuKeyDrawSpec(9, 107, 215, 87, 63),
        UwuKeyDrawSpec(10, 206, 191, 50, 72)
    )

    fun resolveViewport(
        hideTable: Boolean,
        backgroundColor: Int,
        character: UwuCharacter = UwuCharacter.LINE
    ): UwuViewport {
        val bgAlpha = (backgroundColor ushr 24) and 0xFF
        return when (character) {
            UwuCharacter.LINE, UwuCharacter.CAT ->
                if (hideTable && bgAlpha == 0) TIGHT_VIEWPORT else FULL_VIEWPORT
            UwuCharacter.YOON -> when {
                bgAlpha > 0 -> YOON_BG_VIEWPORT
                hideTable -> YOON_TIGHT_VIEWPORT
                else -> YOON_DESK_VIEWPORT
            }
            UwuCharacter.DELEBI ->
                if (bgAlpha > 0) DELEBI_BG_VIEWPORT else DELEBI_TIGHT_VIEWPORT
        }
    }

    fun mapLaneToUwuKey(
        keyMode: Int,
        lane: Int,
        flipHorizontal: Boolean = false,
        character: UwuCharacter = UwuCharacter.LINE
    ): Int {
        if (lane < 0) return -1
        val baseKey = if (character == UwuCharacter.DELEBI) {
            when (keyMode) {
                4 -> MAP_4K.getOrNull(lane)
                6 -> MAP_6K.getOrNull(lane)
                8 -> MAP_8K.getOrNull(lane)
                10 -> MAP_DELEBI_10K.getOrNull(lane)
                12 -> MAP_DELEBI_12K.getOrNull(lane)
                16 -> MAP_DELEBI_16K.getOrNull(lane)
                else -> if (lane in 0 until DELEBI_UWU_KEYS) lane + 1 else null
            }
        } else {
            when (keyMode) {
                4 -> MAP_4K.getOrNull(lane)
                6 -> MAP_6K.getOrNull(lane)
                8 -> MAP_8K.getOrNull(lane)
                10 -> MAP_10K.getOrNull(lane)
                12 -> MAP_12K.getOrNull(lane)
                16 -> MAP_16K.getOrNull(lane)
                else -> if (lane in 0 until TOTAL_UWU_KEYS) lane + 1 else null
            }
        } ?: return -1

        return if (flipHorizontal) mirrorKey(baseKey, character) else baseKey
    }

    fun mirrorKey(uwuKey: Int, character: UwuCharacter = UwuCharacter.LINE): Int {
        if (uwuKey in 1..8) return 9 - uwuKey
        return if (character == UwuCharacter.DELEBI) {
            when (uwuKey) {
                9 -> 10
                10 -> 9
                else -> uwuKey
            }
        } else {
            if (uwuKey in 9..16) 25 - uwuKey else uwuKey
        }
    }

    /** Keys controlled by the viewer-left hand (1..4 + left top keys). */
    fun isViewerLeftSideKey(uwuKey: Int, character: UwuCharacter = UwuCharacter.LINE): Boolean =
        if (character == UwuCharacter.DELEBI) {
            uwuKey in 1..4 || uwuKey == 9
        } else {
            uwuKey in 1..4 || uwuKey in 9..12
        }

    /** Keys controlled by the viewer-right hand (5..8 + right top keys). */
    fun isViewerRightSideKey(uwuKey: Int, character: UwuCharacter = UwuCharacter.LINE): Boolean =
        if (character == UwuCharacter.DELEBI) {
            uwuKey in 5..8 || uwuKey == 10
        } else {
            uwuKey in 5..8 || uwuKey in 13..16
        }

    fun keySpecsFor(character: UwuCharacter): Array<UwuKeyDrawSpec> = when (character) {
        UwuCharacter.YOON -> YOON_KEY_SPECS
        UwuCharacter.DELEBI -> DELEBI_KEY_SPECS
        UwuCharacter.LINE, UwuCharacter.CAT -> KEY_SPECS
    }

    fun shouldHeadSlam(
        pressedKeys: Collection<Int>,
        character: UwuCharacter = UwuCharacter.LINE
    ): Boolean {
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
            if (isViewerLeftSideKey(k, character)) leftCount++
            else if (isViewerRightSideKey(k, character)) rightCount++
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

    /** Zero-allocation head-slam check against an active reference-count array indexed by 1-based UwU key. */
    fun shouldHeadSlam(
        keyRefCounts: IntArray,
        character: UwuCharacter = UwuCharacter.LINE
    ): Boolean {
        var leftCount = 0
        var rightCount = 0
        val maxKey = minOf(character.keyCount, keyRefCounts.size - 1)
        for (k in 1..maxKey) {
            if (keyRefCounts[k] <= 0) continue
            if (isViewerLeftSideKey(k, character)) leftCount++
            else if (isViewerRightSideKey(k, character)) rightCount++
        }
        val hasFrontLeft = maxKey >= 4 &&
            keyRefCounts[1] > 0 && keyRefCounts[2] > 0 && keyRefCounts[3] > 0 && keyRefCounts[4] > 0
        val hasFrontRight = maxKey >= 8 &&
            keyRefCounts[5] > 0 && keyRefCounts[6] > 0 && keyRefCounts[7] > 0 && keyRefCounts[8] > 0
        return (leftCount >= 8 || hasFrontLeft) && (rightCount >= 8 || hasFrontRight)
    }

    /**
     * Converts a local view touch point in [0..viewWidth] x [0..viewHeight] into the nearest
     * 1-based key in pre-flip source space so interactive preview taps light up keys accurately.
     */
    fun hitTestKeyInView(
        localX: Float,
        localY: Float,
        viewWidth: Float,
        viewHeight: Float,
        flipHorizontal: Boolean,
        viewport: UwuViewport = TIGHT_VIEWPORT,
        character: UwuCharacter = UwuCharacter.LINE
    ): Int {
        if (viewWidth <= 0f || viewHeight <= 0f) return -1
        val normalizedX = if (flipHorizontal) (viewWidth - localX) else localX
        val srcX = viewport.cropLeft + (normalizedX / viewWidth) * viewport.width
        val srcY = viewport.cropTop + (localY / viewHeight) * viewport.height

        val specs = keySpecsFor(character)
        var bestInsideKey = -1
        var bestInsideDistSq = Float.MAX_VALUE
        var bestOverallKey = -1
        var bestOverallDistSq = Float.MAX_VALUE

        for (spec in specs) {
            val cx = spec.x + spec.width * 0.5f
            val cy = spec.y + spec.height * 0.5f
            val dx = srcX - cx
            val dy = srcY - cy
            val distSq = dx * dx + dy * dy
            if (srcX >= spec.x && srcX <= spec.x + spec.width &&
                srcY >= spec.y && srcY <= spec.y + spec.height &&
                distSq < bestInsideDistSq
            ) {
                bestInsideDistSq = distSq
                bestInsideKey = spec.keyNumber
            }
            if (distSq < bestOverallDistSq) {
                bestOverallDistSq = distSq
                bestOverallKey = spec.keyNumber
            }
        }
        if (bestInsideKey != -1) return bestInsideKey
        if (bestOverallKey == -1 || abs(srcY - 290f) > 160f) {
            val midX = viewport.cropLeft + viewport.width * 0.5f
            return if (srcX < midX) 3 else 6
        }
        return bestOverallKey
    }
}
