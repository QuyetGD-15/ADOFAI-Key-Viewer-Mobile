package com.quyetgd.keyvieweroverlay.input

import android.view.Surface

/**
 * Pure coordinate transformation and lane-selection logic for touch inputs.
 * Zero Android UI/Service dependencies so every rotation and anti-misclick case is unit-testable.
 */
object HitboxLaneMapper {

    fun mapRawX(
        rawX: Float,
        rawY: Float,
        minX: Float,
        maxX: Float,
        minY: Float,
        maxY: Float,
        rotation: Int,
        physWidth: Float,
        offsetX: Float
    ): Float {
        val spanX = (maxX - minX).let { if (it > 1f) it else 1f }
        val spanY = (maxY - minY).let { if (it > 1f) it else 1f }
        val nx = (rawX - minX) / spanX
        val ny = (rawY - minY) / spanY
        val mapped = when (rotation) {
            Surface.ROTATION_90 -> ny * physWidth
            Surface.ROTATION_270 -> (1f - ny) * physWidth
            Surface.ROTATION_180 -> (1f - nx) * physWidth
            else -> nx * physWidth
        }
        return mapped - offsetX
    }

    fun mapRawY(
        rawX: Float,
        rawY: Float,
        minX: Float,
        maxX: Float,
        minY: Float,
        maxY: Float,
        rotation: Int,
        physHeight: Float,
        offsetY: Float
    ): Float {
        val spanX = (maxX - minX).let { if (it > 1f) it else 1f }
        val spanY = (maxY - minY).let { if (it > 1f) it else 1f }
        val nx = (rawX - minX) / spanX
        val ny = (rawY - minY) / spanY
        val mapped = when (rotation) {
            Surface.ROTATION_90 -> (1f - nx) * physHeight
            Surface.ROTATION_270 -> nx * physHeight
            Surface.ROTATION_180 -> (1f - ny) * physHeight
            else -> ny * physHeight
        }
        return mapped - offsetY
    }

    private val AUTO_4_L = intArrayOf(1, 0)
    private val AUTO_4_R = intArrayOf(2, 3)
    private val AUTO_6_L = intArrayOf(2, 1, 0)
    private val AUTO_6_R = intArrayOf(3, 4, 5)
    private val AUTO_8_L = intArrayOf(3, 2, 1, 0)
    private val AUTO_8_R = intArrayOf(4, 5, 6, 7)
    private val AUTO_10_L = intArrayOf(3, 2, 1, 0, 8)
    private val AUTO_10_R = intArrayOf(4, 5, 6, 7, 9)
    private val AUTO_12_L = intArrayOf(5, 4, 3, 2, 1, 0)
    private val AUTO_12_R = intArrayOf(6, 7, 8, 9, 10, 11)
    private val AUTO_16_L = intArrayOf(7, 6, 5, 4, 3, 2, 1, 0)
    private val AUTO_16_R = intArrayOf(8, 9, 10, 11, 12, 13, 14, 15)

    private fun autoLanePriorityRef(keyMode: Int, leftSide: Boolean): IntArray = when (keyMode) {
        4 -> if (leftSide) AUTO_4_L else AUTO_4_R
        6 -> if (leftSide) AUTO_6_L else AUTO_6_R
        8 -> if (leftSide) AUTO_8_L else AUTO_8_R
        10 -> if (leftSide) AUTO_10_L else AUTO_10_R
        12 -> if (leftSide) AUTO_12_L else AUTO_12_R
        16 -> if (leftSide) AUTO_16_L else AUTO_16_R
        else -> {
            val half = keyMode / 2
            if (leftSide) IntArray(half) { half - 1 - it }
            else IntArray(keyMode - half) { half + it }
        }
    }

    fun getAutoLanePriority(keyMode: Int, leftSide: Boolean): IntArray =
        autoLanePriorityRef(keyMode, leftSide).clone()

    fun chooseAutoLane(
        x: Float,
        physWidth: Float,
        offsetX: Float,
        dividerFraction: Float,
        keyMode: Int,
        laneOccupants: IntArray
    ): Int {
        val dividerX = physWidth * dividerFraction - offsetX
        val leftSide = x < dividerX
        val priority = autoLanePriorityRef(keyMode, leftSide)
        for (lane in priority) {
            if (lane in laneOccupants.indices && laneOccupants[lane] == 0) {
                return lane
            }
        }
        return -1
    }

    fun chooseCustomLane(
        x: Float,
        y: Float,
        keyMode: Int,
        hitboxLeft: FloatArray,
        hitboxRight: FloatArray,
        hitboxTop: FloatArray,
        hitboxBottom: FloatArray,
        hitboxCentersX: FloatArray,
        hitboxCentersY: FloatArray,
        laneOccupants: IntArray
    ): Int {
        var directHitLane = -1
        for (j in 0 until keyMode) {
            if (x >= hitboxLeft[j] && x < hitboxRight[j] &&
                y >= hitboxTop[j] && y < hitboxBottom[j]
            ) {
                directHitLane = j
                break
            }
        }
        if (directHitLane == -1) return -1
        if (laneOccupants[directHitLane] == 0) return directHitLane

        var nearestEmptyLane = -1
        var minDistanceSq = Float.MAX_VALUE
        val half = keyMode / 2
        val startLane = if (directHitLane < half) 0 else half
        val endLane = if (directHitLane < half) half else keyMode
        for (j in startLane until endLane) {
            if (j == directHitLane || laneOccupants[j] != 0) continue
            if (hitboxRight[j] <= hitboxLeft[j] || hitboxBottom[j] <= hitboxTop[j]) continue
            val dx = x - hitboxCentersX[j]
            val dy = y - hitboxCentersY[j]
            val distSq = dx * dx + dy * dy
            if (distSq < minDistanceSq) {
                minDistanceSq = distSq
                nearestEmptyLane = j
            }
        }
        return nearestEmptyLane
    }
}
