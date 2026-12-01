package com.quyetgd.keyvieweroverlay.ui

import java.util.Locale

enum class AutoAppFilter {
    ALL,
    GAMES,
    SELECTED
}

data class AutoAppItem(
    val label: String,
    val pkg: String,
    val isGame: Boolean,
    val initiallySelected: Boolean
)

/**
 * Pure sorting, search, and tab-filtering logic for AutoAppsDialog.
 * Keeps initial sort order stable so checking/unchecking rows does not jump items under the finger.
 */
object AutoAppsLogic {

    private val KNOWN_RHYTHM_GAME_PREFIXES = listOf(
        "com.fizzd.adofai",
        "com.SevenDays" // common rhythm packages checked cleanly if needed
    )

    fun isKnownGamePackage(pkg: String): Boolean {
        val lower = pkg.lowercase(Locale.ROOT)
        return lower == "com.fizzd.adofai" ||
            lower.contains(".adofai") ||
            KNOWN_RHYTHM_GAME_PREFIXES.any { lower == it.lowercase(Locale.ROOT) }
    }

    fun sortInitial(items: List<AutoAppItem>): List<AutoAppItem> =
        items.sortedWith(
            compareByDescending<AutoAppItem> { it.initiallySelected }
                .thenByDescending { it.isGame }
                .thenBy { it.label.lowercase(Locale.ROOT) }
                .thenBy { it.pkg }
        )

    fun filterItems(
        items: List<AutoAppItem>,
        filter: AutoAppFilter,
        query: String,
        selectedPackages: Set<String>
    ): List<AutoAppItem> {
        val trimmedQuery = query.trim()
        return items.filter { item ->
            val matchesFilter = when (filter) {
                AutoAppFilter.ALL -> true
                AutoAppFilter.GAMES -> item.isGame
                AutoAppFilter.SELECTED -> item.pkg in selectedPackages
            }
            val matchesQuery = trimmedQuery.isEmpty() ||
                item.label.contains(trimmedQuery, ignoreCase = true) ||
                item.pkg.contains(trimmedQuery, ignoreCase = true)
            matchesFilter && matchesQuery
        }
    }
}
