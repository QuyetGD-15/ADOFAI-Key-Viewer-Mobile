package com.quyetgd.keyvieweroverlay

import com.quyetgd.keyvieweroverlay.ui.AutoAppFilter
import com.quyetgd.keyvieweroverlay.ui.AutoAppItem
import com.quyetgd.keyvieweroverlay.ui.AutoAppsLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoAppsLogicTest {

    @Test
    fun sortInitial_prioritizesSelectedThenGamesThenAlphabetical() {
        val unsorted = listOf(
            AutoAppItem("Zeta Tools", "com.zeta", isGame = false, initiallySelected = false),
            AutoAppItem("Rhythm Box", "com.rhythm", isGame = true, initiallySelected = false),
            AutoAppItem("ADOFAI", "com.fizzd.adofai", isGame = true, initiallySelected = true),
            AutoAppItem("Alpha Notes", "com.alpha", isGame = false, initiallySelected = false)
        )
        val sorted = AutoAppsLogic.sortInitial(unsorted)
        assertEquals(
            listOf("com.fizzd.adofai", "com.rhythm", "com.alpha", "com.zeta"),
            sorted.map { it.pkg }
        )
    }

    @Test
    fun filterItems_handlesAllGamesSelectedAndQuery() {
        val items = listOf(
            AutoAppItem("ADOFAI", "com.fizzd.adofai", isGame = true, initiallySelected = false),
            AutoAppItem("Chrome", "com.android.chrome", isGame = false, initiallySelected = false),
            AutoAppItem("Muse Dash", "com.prpr.musedash", isGame = true, initiallySelected = false)
        )
        val selected = setOf("com.android.chrome")

        assertEquals(3, AutoAppsLogic.filterItems(items, AutoAppFilter.ALL, "", selected).size)
        assertEquals(
            listOf("com.fizzd.adofai", "com.prpr.musedash"),
            AutoAppsLogic.filterItems(items, AutoAppFilter.GAMES, "", selected).map { it.pkg }
        )
        assertEquals(
            listOf("com.android.chrome"),
            AutoAppsLogic.filterItems(items, AutoAppFilter.SELECTED, "", selected).map { it.pkg }
        )
        assertEquals(
            listOf("com.fizzd.adofai"),
            AutoAppsLogic.filterItems(items, AutoAppFilter.GAMES, "ado", selected).map { it.pkg }
        )
        assertTrue(AutoAppsLogic.isKnownGamePackage("com.fizzd.adofai"))
    }
}
