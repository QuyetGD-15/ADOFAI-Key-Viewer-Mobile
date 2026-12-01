package com.quyetgd.keyvieweroverlay

import android.view.Surface
import com.quyetgd.keyvieweroverlay.input.HitboxLaneMapper
import org.junit.Assert.assertEquals
import org.junit.Test

class HitboxLaneMapperTest {

    @Test
    fun mapRawCoordinates_handlesAllFourRotations() {
        val minX = 0f
        val maxX = 1079f
        val minY = 0f
        val maxY = 2399f

        // ROTATION_0: 1080 x 2400
        assertEquals(0f, HitboxLaneMapper.mapRawX(0f, 0f, minX, maxX, minY, maxY, Surface.ROTATION_0, 1080f, 0f), 0.01f)
        assertEquals(1080f, HitboxLaneMapper.mapRawX(1079f, 2399f, minX, maxX, minY, maxY, Surface.ROTATION_0, 1080f, 0f), 0.01f)
        assertEquals(2400f, HitboxLaneMapper.mapRawY(1079f, 2399f, minX, maxX, minY, maxY, Surface.ROTATION_0, 2400f, 0f), 0.01f)

        // ROTATION_90 (landscape): physical (rawX=1079, rawY=0) -> screen top-left (x=0, y=0)
        assertEquals(0f, HitboxLaneMapper.mapRawX(1079f, 0f, minX, maxX, minY, maxY, Surface.ROTATION_90, 2400f, 0f), 0.01f)
        assertEquals(0f, HitboxLaneMapper.mapRawY(1079f, 0f, minX, maxX, minY, maxY, Surface.ROTATION_90, 1080f, 0f), 0.01f)

        // ROTATION_270 (reverse landscape): physical (rawX=0, rawY=2399) -> screen top-left (x=0, y=0)
        assertEquals(0f, HitboxLaneMapper.mapRawX(0f, 2399f, minX, maxX, minY, maxY, Surface.ROTATION_270, 2400f, 0f), 0.01f)
        assertEquals(0f, HitboxLaneMapper.mapRawY(0f, 2399f, minX, maxX, minY, maxY, Surface.ROTATION_270, 1080f, 0f), 0.01f)

        // ROTATION_180: inverted
        assertEquals(1080f, HitboxLaneMapper.mapRawX(0f, 0f, minX, maxX, minY, maxY, Surface.ROTATION_180, 1080f, 0f), 0.01f)
        assertEquals(2400f, HitboxLaneMapper.mapRawY(0f, 0f, minX, maxX, minY, maxY, Surface.ROTATION_180, 2400f, 0f), 0.01f)
    }

    @Test
    fun mapRawCoordinates_accountsForNonZeroMinAndWindowOffset() {
        val x = HitboxLaneMapper.mapRawX(
            rawX = 500f,
            rawY = 100f,
            minX = 100f,
            maxX = 900f,
            minY = 0f,
            maxY = 1000f,
            rotation = Surface.ROTATION_0,
            physWidth = 1000f,
            offsetX = 50f
        )
        assertEquals(450f, x, 0.01f)
    }

    @Test
    fun chooseAutoLane_usesMiddleOutPriorityAndExhaustsGracefully() {
        val occ6 = IntArray(6)
        // Left side priority for 6K: 2 -> 1 -> 0
        assertEquals(2, HitboxLaneMapper.chooseAutoLane(100f, 2000f, 0f, 0.5f, 6, occ6))
        occ6[2] = 1
        assertEquals(1, HitboxLaneMapper.chooseAutoLane(100f, 2000f, 0f, 0.5f, 6, occ6))
        occ6[1] = 1
        assertEquals(0, HitboxLaneMapper.chooseAutoLane(100f, 2000f, 0f, 0.5f, 6, occ6))
        occ6[0] = 1
        assertEquals(-1, HitboxLaneMapper.chooseAutoLane(100f, 2000f, 0f, 0.5f, 6, occ6))

        // Right side remains unaffected: 3 -> 4 -> 5
        assertEquals(3, HitboxLaneMapper.chooseAutoLane(1500f, 2000f, 0f, 0.5f, 6, occ6))

        // Mutating the returned priority array must not corrupt internal cached lane priorities.
        val priorityCopy = HitboxLaneMapper.getAutoLanePriority(6, leftSide = true)
        priorityCopy.fill(-1)
        val occ6Fresh = IntArray(6)
        assertEquals(2, HitboxLaneMapper.chooseAutoLane(100f, 2000f, 0f, 0.5f, 6, occ6Fresh))
    }

    @Test
    fun chooseAutoLane_supports10KSecondRowFallback() {
        val occ10 = IntArray(10)
        occ10[3] = 1; occ10[2] = 1; occ10[1] = 1; occ10[0] = 1
        assertEquals(8, HitboxLaneMapper.chooseAutoLane(200f, 2000f, 0f, 0.5f, 10, occ10))
        occ10[4] = 1; occ10[5] = 1; occ10[6] = 1; occ10[7] = 1
        assertEquals(9, HitboxLaneMapper.chooseAutoLane(1800f, 2000f, 0f, 0.5f, 10, occ10))
    }

    @Test
    fun chooseCustomLane_antiMisclickOnlyFallsBackWithinSameHand() {
        val left = floatArrayOf(0f, 200f, 400f, 600f)
        val right = floatArrayOf(200f, 400f, 600f, 800f)
        val top = floatArrayOf(0f, 0f, 0f, 0f)
        val bottom = floatArrayOf(500f, 500f, 500f, 500f)
        val cx = floatArrayOf(100f, 300f, 500f, 700f)
        val cy = floatArrayOf(250f, 250f, 250f, 250f)
        val occ = intArrayOf(1, 0, 0, 0)

        // Touch in occupied lane 0 -> falls back to empty lane 1 (same left hand)
        assertEquals(1, HitboxLaneMapper.chooseCustomLane(150f, 250f, 4, left, right, top, bottom, cx, cy, occ))

        // Fill lane 1 too -> both left-hand lanes occupied -> must NOT cross into lane 2 (right hand)
        occ[1] = 1
        assertEquals(-1, HitboxLaneMapper.chooseCustomLane(150f, 250f, 4, left, right, top, bottom, cx, cy, occ))

        // Outside all hitboxes -> -1
        assertEquals(-1, HitboxLaneMapper.chooseCustomLane(900f, 250f, 4, left, right, top, bottom, cx, cy, occ))
    }
}
