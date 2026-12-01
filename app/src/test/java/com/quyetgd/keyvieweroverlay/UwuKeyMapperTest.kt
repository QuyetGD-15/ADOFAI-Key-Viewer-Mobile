package com.quyetgd.keyvieweroverlay

import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.UwuCharacter
import com.quyetgd.keyvieweroverlay.data.UwuViewerSettings
import com.quyetgd.keyvieweroverlay.uwu.UwuKeyMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UwuKeyMapperTest {

    @Test
    fun mapLaneToUwuKey_mapsEveryModeToDistinctSymmetricKeys() {
        assertEquals(listOf(3, 4, 5, 6), (0 until 4).map { UwuKeyMapper.mapLaneToUwuKey(4, it) })
        assertEquals(listOf(2, 3, 4, 5, 6, 7), (0 until 6).map { UwuKeyMapper.mapLaneToUwuKey(6, it) })
        assertEquals((1..8).toList(), (0 until 8).map { UwuKeyMapper.mapLaneToUwuKey(8, it) })
        assertEquals(
            listOf(1, 2, 3, 4, 5, 6, 7, 8, 12, 13),
            (0 until 10).map { UwuKeyMapper.mapLaneToUwuKey(10, it) }
        )
        assertEquals(
            listOf(1, 2, 3, 4, 5, 6, 7, 8, 11, 12, 13, 14),
            (0 until 12).map { UwuKeyMapper.mapLaneToUwuKey(12, it) }
        )
        assertEquals((1..16).toList(), (0 until 16).map { UwuKeyMapper.mapLaneToUwuKey(16, it) })
    }

    @Test
    fun mapLaneToUwuKey_flippedMirrorsRow1AndRow2WithoutCollisions() {
        for (mode in KeyViewerPreferences.ALL_KEY_MODES) {
            val mappedUnflipped = (0 until mode).map { UwuKeyMapper.mapLaneToUwuKey(mode, it, flipHorizontal = false) }
            val mappedFlipped = (0 until mode).map { UwuKeyMapper.mapLaneToUwuKey(mode, it, flipHorizontal = true) }
            assertEquals("Mode $mode unflipped must have distinct keys", mode, mappedUnflipped.toSet().size)
            assertEquals("Mode $mode flipped must have distinct keys", mode, mappedFlipped.toSet().size)
            assertTrue(mappedUnflipped.all { it in 1..16 })
            assertTrue(mappedFlipped.all { it in 1..16 })
        }

        // Leftmost lane in 4K maps to 3 normally, and 6 when flipped (which draws on visual left after canvas mirror)
        assertEquals(6, UwuKeyMapper.mapLaneToUwuKey(4, 0, flipHorizontal = true))
        assertEquals(3, UwuKeyMapper.mapLaneToUwuKey(4, 3, flipHorizontal = true))
        assertEquals(8, UwuKeyMapper.mapLaneToUwuKey(8, 0, flipHorizontal = true))
        assertEquals(16, UwuKeyMapper.mapLaneToUwuKey(16, 8, flipHorizontal = true))
    }

    @Test
    fun mapLaneToUwuKey_rejectsOutOfBoundsLanes() {
        assertEquals(-1, UwuKeyMapper.mapLaneToUwuKey(4, -1))
        assertEquals(-1, UwuKeyMapper.mapLaneToUwuKey(4, 4))
        assertEquals(-1, UwuKeyMapper.mapLaneToUwuKey(16, 16))
    }

    @Test
    fun shouldHeadSlam_triggersOnlyWhenAllFrontLeftAndRightKeysPressed() {
        assertFalse(UwuKeyMapper.shouldHeadSlam(emptyList()))
        assertFalse(UwuKeyMapper.shouldHeadSlam(listOf(1, 2, 3, 4)))
        assertFalse(UwuKeyMapper.shouldHeadSlam(listOf(1, 2, 3, 4, 5, 6, 7)))
        assertTrue(UwuKeyMapper.shouldHeadSlam(listOf(1, 2, 3, 4, 5, 6, 7, 8)))

        val refCounts = IntArray(UwuKeyMapper.TOTAL_UWU_KEYS + 1)
        assertFalse(UwuKeyMapper.shouldHeadSlam(refCounts))
        for (k in 1..4) refCounts[k] = 1
        assertFalse(UwuKeyMapper.shouldHeadSlam(refCounts))
        for (k in 5..7) refCounts[k] = 1
        assertFalse(UwuKeyMapper.shouldHeadSlam(refCounts))
        refCounts[8] = 1
        assertTrue(UwuKeyMapper.shouldHeadSlam(refCounts))
    }

    @Test
    fun hitTestKeyInView_resolvesKeyCentersAccuratelyForNormalAndFlipped() {
        val w = 364f
        val h = 346f
        val key1Spec = UwuKeyMapper.KEY_SPECS[0]
        val viewX = (key1Spec.x + key1Spec.width * 0.5f) - UwuKeyMapper.CROP_LEFT
        val viewY = (key1Spec.y + key1Spec.height * 0.5f) - UwuKeyMapper.CROP_TOP

        assertEquals(1, UwuKeyMapper.hitTestKeyInView(viewX, viewY, w, h, flipHorizontal = false))
        assertEquals(1, UwuKeyMapper.hitTestKeyInView(w - viewX, viewY, w, h, flipHorizontal = true))
    }

    @Test
    fun resolveViewerEnabledPair_preventsBothDisabledWhileAllowingAllOtherStates() {
        assertEquals(true to true, KeyViewerPreferences.resolveViewerEnabledPair(true, true))
        assertEquals(true to false, KeyViewerPreferences.resolveViewerEnabledPair(true, false))
        assertEquals(false to true, KeyViewerPreferences.resolveViewerEnabledPair(false, true))
        assertEquals(true to false, KeyViewerPreferences.resolveViewerEnabledPair(false, false))
    }

    @Test
    fun uwuCharacter_fromPrefFallsBackToLine() {
        assertEquals(UwuCharacter.LINE, UwuCharacter.fromPref("line"))
        assertEquals(UwuCharacter.CAT, UwuCharacter.fromPref("cat"))
        assertEquals(UwuCharacter.YOON, UwuCharacter.fromPref("yoon"))
        assertEquals(UwuCharacter.DELEBI, UwuCharacter.fromPref("delebi"))
        assertEquals(UwuCharacter.LINE, UwuCharacter.fromPref("unknown"))
        assertEquals(UwuCharacter.LINE, UwuCharacter.fromPref(null))
        assertEquals(10, UwuCharacter.DELEBI.keyCount)
        assertFalse(UwuCharacter.DELEBI.hasDesk)
        assertTrue(UwuCharacter.YOON.hasDesk)
    }

    @Test
    fun resolveViewport_usesTightOnlyWhenTableHiddenAndBackgroundTransparent() {
        assertEquals(UwuKeyMapper.TIGHT_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = true, backgroundColor = 0x00000000))
        assertEquals(UwuKeyMapper.TIGHT_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = true, backgroundColor = 0x00FFFFFF))
        assertEquals(UwuKeyMapper.FULL_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = false, backgroundColor = 0x00000000))
        assertEquals(UwuKeyMapper.FULL_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = true, backgroundColor = 0xFF000000.toInt()))
        assertEquals(UwuKeyMapper.FULL_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = true, backgroundColor = 0x01000000))
        assertEquals(UwuKeyMapper.FULL_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = false, backgroundColor = 0xFF1E293B.toInt()))

        assertEquals(UwuKeyMapper.YOON_TIGHT_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = true, backgroundColor = 0x00000000, character = UwuCharacter.YOON))
        assertEquals(UwuKeyMapper.YOON_DESK_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = false, backgroundColor = 0x00000000, character = UwuCharacter.YOON))
        assertEquals(UwuKeyMapper.YOON_BG_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = true, backgroundColor = 0xFF000000.toInt(), character = UwuCharacter.YOON))

        assertEquals(UwuKeyMapper.DELEBI_TIGHT_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = false, backgroundColor = 0x00000000, character = UwuCharacter.DELEBI))
        assertEquals(UwuKeyMapper.DELEBI_BG_VIEWPORT, UwuKeyMapper.resolveViewport(hideTable = true, backgroundColor = 0xFF123456.toInt(), character = UwuCharacter.DELEBI))
    }

    @Test
    fun mapLaneToUwuKey_delebiMapsAllModesInto10KeysAndMirrorsCleanly() {
        assertEquals(listOf(3, 4, 5, 6), (0 until 4).map { UwuKeyMapper.mapLaneToUwuKey(4, it, character = UwuCharacter.DELEBI) })
        assertEquals((1..10).toList(), (0 until 10).map { UwuKeyMapper.mapLaneToUwuKey(10, it, character = UwuCharacter.DELEBI) })
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 9, 10, 10), (0 until 12).map { UwuKeyMapper.mapLaneToUwuKey(12, it, character = UwuCharacter.DELEBI) })
        for (mode in KeyViewerPreferences.ALL_KEY_MODES) {
            val flipped = (0 until mode).map { UwuKeyMapper.mapLaneToUwuKey(mode, it, flipHorizontal = true, character = UwuCharacter.DELEBI) }
            assertTrue("Delebi mode $mode keys must stay in 1..10", flipped.all { it in 1..10 })
        }
        assertEquals(10, UwuKeyMapper.mapLaneToUwuKey(10, 8, flipHorizontal = true, character = UwuCharacter.DELEBI))
        assertEquals(9, UwuKeyMapper.mapLaneToUwuKey(10, 9, flipHorizontal = true, character = UwuCharacter.DELEBI))
    }

    @Test
    fun sideKeyClassification_respectsDelebi10KeyRightTopKeyVs16KeyCharacters() {
        assertTrue(UwuKeyMapper.isViewerLeftSideKey(10, UwuCharacter.LINE))
        assertTrue(UwuKeyMapper.isViewerLeftSideKey(10, UwuCharacter.YOON))
        assertFalse(UwuKeyMapper.isViewerLeftSideKey(10, UwuCharacter.DELEBI))
        assertTrue(UwuKeyMapper.isViewerRightSideKey(10, UwuCharacter.DELEBI))
        assertTrue(UwuKeyMapper.isViewerLeftSideKey(9, UwuCharacter.DELEBI))
    }

    @Test
    fun hitTestKeyInView_resolvesKeyCentersForFullViewportAndNewCharacters() {
        val w = UwuKeyMapper.FULL_SOURCE_WIDTH
        val h = UwuKeyMapper.FULL_SOURCE_HEIGHT
        val key1Spec = UwuKeyMapper.KEY_SPECS[0]
        val x1 = key1Spec.x + key1Spec.width * 0.5f
        val y1 = key1Spec.y + key1Spec.height * 0.5f
        assertEquals(1, UwuKeyMapper.hitTestKeyInView(x1, y1, w, h, flipHorizontal = false, viewport = UwuKeyMapper.FULL_VIEWPORT))
        assertEquals(1, UwuKeyMapper.hitTestKeyInView(w - x1, y1, w, h, flipHorizontal = true, viewport = UwuKeyMapper.FULL_VIEWPORT))

        val key16Spec = UwuKeyMapper.KEY_SPECS[15]
        val x16 = key16Spec.x + key16Spec.width * 0.5f
        val y16 = key16Spec.y + key16Spec.height * 0.5f
        assertEquals(16, UwuKeyMapper.hitTestKeyInView(x16, y16, w, h, flipHorizontal = false, viewport = UwuKeyMapper.FULL_VIEWPORT))
        assertEquals(16, UwuKeyMapper.hitTestKeyInView(w - x16, y16, w, h, flipHorizontal = true, viewport = UwuKeyMapper.FULL_VIEWPORT))

        val yoonVp = UwuKeyMapper.YOON_TIGHT_VIEWPORT
        val yKey16 = UwuKeyMapper.YOON_KEY_SPECS[15]
        val yx = (yKey16.x + yKey16.width * 0.5f) - yoonVp.cropLeft
        val yy = (yKey16.y + yKey16.height * 0.5f) - yoonVp.cropTop
        assertEquals(16, UwuKeyMapper.hitTestKeyInView(yx, yy, yoonVp.width, yoonVp.height, flipHorizontal = false, viewport = yoonVp, character = UwuCharacter.YOON))

        val delebiVp = UwuKeyMapper.DELEBI_TIGHT_VIEWPORT
        val dKey3 = UwuKeyMapper.DELEBI_KEY_SPECS[2]
        val dx = (dKey3.x + dKey3.width * 0.5f) - delebiVp.cropLeft
        val dy = (dKey3.y + dKey3.height * 0.5f) - delebiVp.cropTop
        assertEquals(3, UwuKeyMapper.hitTestKeyInView(dx, dy, delebiVp.width, delebiVp.height, flipHorizontal = false, viewport = delebiVp, character = UwuCharacter.DELEBI))
    }

    @Test
    fun uwuSettingsDefaults_andPerCharacterConfigIsolation() {
        assertTrue(KeyViewerPreferences.DEFAULT_UWU_HIDE_TABLE)
        assertEquals(0x00000000, KeyViewerPreferences.DEFAULT_UWU_BACKGROUND_COLOR)
        assertEquals(300f, KeyViewerPreferences.DEFAULT_UWU_NERVOUS_BPM)
        val defaults = UwuViewerSettings()
        assertTrue(defaults.hideTable)
        assertEquals(0x00000000, defaults.backgroundColor)
        assertEquals(300f, defaults.nervousBpm)

        val updated = defaults
            .withUpdatedActiveConfig { it.copy(x = 123f, nervousBpm = 450f) }
            .copy(character = UwuCharacter.DELEBI)
            .withUpdatedActiveConfig { it.copy(x = 77f, hideTable = false) }
        assertEquals(123f, updated.configFor(UwuCharacter.LINE).x)
        assertEquals(450f, updated.configFor(UwuCharacter.LINE).nervousBpm)
        assertEquals(77f, updated.x)
        assertTrue("Delebi has no desk so hideTable must remain true", updated.hideTable)
    }
}
