package com.quyetgd.keyvieweroverlay

import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.overlay.KeyNameFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {

    @Test
    fun keyNameFormatter_abbreviatesAndTruncatesConsistently() {
        assertEquals("␣", KeyNameFormatter.abbreviate("SPACE"))
        assertEquals("L⇧", KeyNameFormatter.abbreviate("shift_left"))
        assertEquals("N5", KeyNameFormatter.abbreviate("NUMPAD_5"))
        assertEquals("Z", KeyNameFormatter.abbreviate("Z"))
        assertEquals("F12", KeyNameFormatter.abbreviate("F12"))
        assertEquals("ESC", KeyNameFormatter.abbreviate("ESCA"))
        assertEquals("—", KeyNameFormatter.abbreviate(null))
        assertEquals("—", KeyNameFormatter.abbreviate("   "))
    }

    @Test
    fun githubUpdateManager_comparesSemanticVersionsCorrectly() {
        assertTrue(GitHubUpdateManager.isNewerVersion("v1.2.3", "1.2.2"))
        assertTrue(GitHubUpdateManager.isNewerVersion("1.10.0", "1.2.9"))
        assertTrue(GitHubUpdateManager.isNewerVersion("2.0", "1.9.9"))
        assertFalse(GitHubUpdateManager.isNewerVersion("v1.2.2", "1.2.2"))
        assertFalse(GitHubUpdateManager.isNewerVersion("1.2.1", "1.2.2"))
        assertFalse(GitHubUpdateManager.isNewerVersion("1.2.2-rc1", "1.2.2"))
    }

    @Test
    fun normalizeKeyMode_enforcesTouchCapAndValidModes() {
        assertEquals(10, KeyViewerPreferences.normalizeKeyMode(16, KeyViewerPreferences.INPUT_TOUCH))
        assertEquals(10, KeyViewerPreferences.normalizeKeyMode(12, KeyViewerPreferences.INPUT_TOUCH))
        assertEquals(8, KeyViewerPreferences.normalizeKeyMode(8, KeyViewerPreferences.INPUT_TOUCH))
        assertEquals(16, KeyViewerPreferences.normalizeKeyMode(16, KeyViewerPreferences.INPUT_KEYBOARD))
        assertEquals(6, KeyViewerPreferences.normalizeKeyMode(99, KeyViewerPreferences.INPUT_KEYBOARD))
    }

    @Test
    fun systemPresets_coverAllModesWithExpectedColors() {
        for (slot in 0 until ThemeColorStore.SYSTEM_PRESET_COUNT) {
            for (mode in KeyViewerPreferences.ALL_KEY_MODES) {
                val preset = ThemeColorStore.systemPreset(mode, slot)
                assertEquals(mode, preset.keys.size)
                if (mode > 8) {
                    assertEquals("#FFFFFFFF", preset.keys[8].trail)
                    assertEquals("#FF989898", preset.keys[8].shadow)
                }
            }
        }
        assertEquals("minhle", ThemeColorStore.systemPreset(6, 0).name)
        assertEquals("#CF203E", ThemeColorStore.systemPreset(6, 0).keys[0].borderNormal)
        assertEquals("#505DA0", ThemeColorStore.systemPreset(6, 0).keys[5].borderNormal)

        val jipper6 = ThemeColorStore.systemPreset(6, 4)
        assertEquals("Jipper", jipper6.name)
        assertEquals("#8C3EFF", jipper6.keys[0].borderNormal)
        assertEquals("#3F8C3EFF", jipper6.keys[0].bgNormal)
        assertEquals("#FF000000", jipper6.keys[0].shadow)
        assertEquals("#8C3EFF", jipper6.kps.borderNormal)
        assertEquals("#8C3EFF", jipper6.total.borderNormal)
    }
}
