package com.quyetgd.keyvieweroverlay

import android.content.SharedPreferences
import android.graphics.Color

data class ThemeColorSet(
    val textNormal: String = "#FFFFFFFF",
    val textPressed: String = "#FF000000",
    val bgNormal: String = "#FF000000",
    val bgPressed: String = "#FFFFFFFF",
    val borderNormal: String = "#FFFFFFFF",
    val borderPressed: String = "#FFFFFFFF",
    val trail: String = "#FFFFFFFF",
    val shadow: String = "#FF000000"
) {
    fun normalized(): ThemeColorSet = copy(
        textNormal = normalize(textNormal),
        textPressed = normalize(textPressed),
        bgNormal = normalize(bgNormal),
        bgPressed = normalize(bgPressed),
        borderNormal = normalize(borderNormal),
        borderPressed = normalize(borderPressed),
        trail = normalize(trail),
        shadow = normalize(shadow)
    )

    companion object {
        fun normalize(value: String): String = try {
            String.format("#%08X", Color.parseColor(value).toLong() and 0xFFFFFFFFL)
        } catch (_: Exception) {
            "#FFFFFFFF"
        }

        fun parseOrDefault(value: String, fallback: Int = Color.WHITE): Int = try {
            Color.parseColor(value)
        } catch (_: Exception) {
            fallback
        }
    }
}

data class ThemePresetId(
    val mode: String,
    val key: String,
    val isSystem: Boolean
)

data class ThemePresetDescriptor(
    val id: ThemePresetId,
    val name: String,
    val canSave: Boolean
)

data class ThemePresetSnapshot(
    val basic: ThemeColorSet,
    val trail2: String,
    val shadow2: String,
    val advanced: LinkedHashMap<String, ThemeColorSet>
)

/** A system preset is shared by Basic and Advanced and contains a color set for every key. */
data class SystemThemePreset(
    val name: String,
    val keys: Array<ThemeColorSet>,
    val kps: ThemeColorSet,
    val total: ThemeColorSet
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SystemThemePreset) return false
        return name == other.name && keys.contentEquals(other.keys) && kps == other.kps && total == other.total
    }

    override fun hashCode(): Int {
        var result = name.hashCode()
        result = 31 * result + keys.contentHashCode()
        result = 31 * result + kps.hashCode()
        result = 31 * result + total.hashCode()
        return result
    }
}

object ThemeColorStore {
    const val BASIC = "basic"
    const val ADVANCED = "advanced"
    const val SYSTEM_PRESET_COUNT = 5
    const val DEFAULT_TRAIL_2 = "#FFA78BFA"
    const val DEFAULT_SHADOW_2 = "#FF7C3AED"

    private const val MODE_PREFIX = "theme_color_mode_"
    private const val ADV_PREFIX = "advanced_colors_"
    private const val NEW_PRESET_PREFIX = "theme_user_preset_"
    private const val CUSTOM_BASIC_COUNT = 3
    private const val CUSTOM_ADVANCED_COUNT = 3

    private fun gradientKey(accentHex: String, bgAlphaPrefix: String = "#3F", isRow2: Boolean = false): ThemeColorSet {
        val hex6 = accentHex.removePrefix("#").takeLast(6)
        val border = "#$hex6"
        val bg = "$bgAlphaPrefix$hex6"
        return ThemeColorSet(
            textNormal = "#FFFFFFFF",
            textPressed = "#FF000000",
            bgNormal = bg,
            bgPressed = "#FFFFFFFF",
            borderNormal = border,
            borderPressed = "#FFFFFFFF",
            trail = if (isRow2) "#FFFFFFFF" else border,
            shadow = if (isRow2) "#FF989898" else border
        )
    }

    private fun buildSystemPresetTable(
        name: String,
        palettes: Map<Int, List<String>>
    ): Map<Int, SystemThemePreset> {
        val result = LinkedHashMap<Int, SystemThemePreset>(palettes.size)
        for ((mode, row1Hexes) in palettes) {
            val keys = when (mode) {
                10 -> Array(10) { idx ->
                    when (idx) {
                        8 -> gradientKey(row1Hexes[3], isRow2 = true)
                        9 -> gradientKey(row1Hexes[4], isRow2 = true)
                        else -> gradientKey(row1Hexes[idx])
                    }
                }
                12 -> Array(12) { idx ->
                    if (idx >= 8) gradientKey(row1Hexes[idx - 6], isRow2 = true)
                    else gradientKey(row1Hexes[idx])
                }
                16 -> Array(16) { idx ->
                    if (idx >= 8) gradientKey(row1Hexes[idx - 8], isRow2 = true)
                    else gradientKey(row1Hexes[idx])
                }
                else -> Array(mode) { idx -> gradientKey(row1Hexes[idx]) }
            }
            val firstColor = gradientKey(row1Hexes.first())
            val lastColor = gradientKey(row1Hexes.last())
            result[mode] = SystemThemePreset(
                name = name,
                keys = keys,
                kps = ThemeColorSet(
                    textNormal = "#FFFFFFFF",
                    borderNormal = firstColor.borderNormal,
                    bgNormal = firstColor.bgNormal,
                    textPressed = "#FF000000",
                    borderPressed = "#FFFFFFFF",
                    bgPressed = "#FFFFFFFF",
                    trail = "#FFFFFFFF",
                    shadow = "#FF000000"
                ),
                total = ThemeColorSet(
                    textNormal = "#FFFFFFFF",
                    borderNormal = lastColor.borderNormal,
                    bgNormal = lastColor.bgNormal,
                    textPressed = "#FF000000",
                    borderPressed = "#FFFFFFFF",
                    bgPressed = "#FFFFFFFF",
                    trail = "#FFFFFFFF",
                    shadow = "#FF000000"
                )
            )
        }
        return result
    }

    private val MINHLE_8 = listOf("CF203E", "BD294C", "AB315A", "993A68", "864376", "744C84", "625492", "505DA0")
    private val CANDY_8 = listOf("58EFEC", "6DDADF", "81C5D2", "96B0C5", "AA9BB7", "BF86AA", "D3719D", "E85C90")
    private val FEEL_GOOD_8 = listOf("8C3EFF", "835AE7", "7B75CE", "7291B6", "69AC9D", "60C885", "58E36C", "4FFF54")
    private val TIKI_8 = listOf("8C3EFF", "8457FC", "7D70FA", "758AF8", "6EA3F5", "66BCF4", "5FD6F1", "58EFEC")

    private val JIPPER_BASE = ThemeColorSet(
        textNormal = "#FFFFFFFF",
        borderNormal = "#8C3EFF",
        bgNormal = "#3F8C3EFF",
        textPressed = "#FF000000",
        borderPressed = "#FFFFFFFF",
        bgPressed = "#FFFFFFFF",
        trail = "#8C3EFF",
        shadow = "#FF000000"
    )

    private val JIPPER_SPECIAL = JIPPER_BASE.copy(
        trail = "#FFFFFFFF",
        shadow = "#FF989898"
    )

    private val PRESET_JIPPER_TABLE: Map<Int, SystemThemePreset> by lazy {
        listOf(4, 6, 8, 10, 12, 16).associateWith { mode ->
            SystemThemePreset(
                name = "Jipper",
                keys = Array(mode) { idx -> if (idx >= 8) JIPPER_SPECIAL else JIPPER_BASE },
                kps = JIPPER_BASE,
                total = JIPPER_BASE
            )
        }
    }

    fun jipperPreset(keyMode: Int): SystemThemePreset =
        PRESET_JIPPER_TABLE[keyMode] ?: PRESET_JIPPER_TABLE.getValue(8).let { base ->
            val clamped = keyMode.coerceIn(4, 16)
            base.copy(keys = Array(clamped) { idx -> if (idx >= 8) JIPPER_SPECIAL else JIPPER_BASE })
        }

    private val SYSTEM_PRESET_TABLES: List<Map<Int, SystemThemePreset>> by lazy {
        listOf(
            buildSystemPresetTable(
                "minhle",
                mapOf(
                    4 to listOf("CF203E", "A5345F", "7A497F", "505DA0"),
                    6 to listOf("CF203E", "B62C52", "9C3865", "834579", "69518C", "505DA0"),
                    8 to MINHLE_8,
                    10 to MINHLE_8,
                    12 to MINHLE_8,
                    16 to MINHLE_8
                )
            ),
            buildSystemPresetTable(
                "Candy Floss Delight",
                mapOf(
                    4 to listOf("58EFEC", "88BECD", "B88DAF", "E85C90"),
                    6 to listOf("58EFEC", "75D2DA", "92B4C7", "AE97B5", "CB79A2", "E85C90"),
                    8 to CANDY_8,
                    10 to CANDY_8,
                    12 to CANDY_8,
                    16 to CANDY_8
                )
            ),
            buildSystemPresetTable(
                "Feel good",
                mapOf(
                    4 to listOf("8C3EFF", "787EC6", "63BF8D", "4FFF54"),
                    6 to listOf("8C3EFF", "8065DD", "748BBB", "67B298", "5BD876", "4FFF54"),
                    8 to FEEL_GOOD_8,
                    10 to FEEL_GOOD_8,
                    12 to FEEL_GOOD_8,
                    16 to FEEL_GOOD_8
                )
            ),
            buildSystemPresetTable(
                "tiki",
                mapOf(
                    4 to listOf("8C3EFF", "7A79F8", "69B4F2", "58EFEC"),
                    6 to listOf("8C3EFF", "8161FB", "7784F7", "6CA8F3", "62CBEF", "58EFEC"),
                    8 to TIKI_8,
                    10 to TIKI_8,
                    12 to TIKI_8,
                    16 to TIKI_8
                )
            ),
            PRESET_JIPPER_TABLE
        )
    }

    fun systemPreset(keyMode: Int, slot: Int): SystemThemePreset {
        val table = SYSTEM_PRESET_TABLES[slot.coerceIn(0, SYSTEM_PRESET_COUNT - 1)]
        table[keyMode]?.let { return it }
        val base = table.getValue(8)
        val clamped = keyMode.coerceIn(4, 16)
        return base.copy(keys = Array(clamped) { idx -> base.keys[idx % base.keys.size] })
    }

    fun mode(pref: SharedPreferences, keyMode: Int): String =
        pref.getString(MODE_PREFIX + keyMode, BASIC).let { if (it == ADVANCED) ADVANCED else BASIC }

    fun setMode(editor: SharedPreferences.Editor, keyMode: Int, mode: String) {
        editor.putString(MODE_PREFIX + keyMode, if (mode == ADVANCED) ADVANCED else BASIC)
    }

    fun basic(pref: SharedPreferences): ThemeColorSet = ThemeColorSet(
        textNormal = pref.getString("theme_text_color", "#FFFFFFFF") ?: "#FFFFFFFF",
        textPressed = pref.getString("theme_text_color_pressed", "#FF000000") ?: "#FF000000",
        bgNormal = pref.getString("theme_bg_normal", "#FF000000") ?: "#FF000000",
        bgPressed = pref.getString("theme_bg_pressed", "#FFFFFFFF") ?: "#FFFFFFFF",
        borderNormal = pref.getString("theme_border_normal", "#FFFFFFFF") ?: "#FFFFFFFF",
        borderPressed = pref.getString("theme_border_pressed", "#FFFFFFFF") ?: "#FFFFFFFF",
        trail = pref.getString("theme_rain_color", "#FFFFFFFF") ?: "#FFFFFFFF",
        shadow = pref.getString("theme_rain_shadow", "#FF000000") ?: "#FF000000"
    ).normalized()

    fun basicTrail2(pref: SharedPreferences): Pair<String, String> =
        ThemeColorSet.normalize(pref.getString("theme_rain_color_2", DEFAULT_TRAIL_2) ?: DEFAULT_TRAIL_2) to
            ThemeColorSet.normalize(pref.getString("theme_rain_shadow_2", DEFAULT_SHADOW_2) ?: DEFAULT_SHADOW_2)

    fun writeBasic(
        editor: SharedPreferences.Editor,
        colors: ThemeColorSet,
        trail2: String? = null,
        shadow2: String? = null
    ) {
        val c = colors.normalized()
        editor.putString("theme_text_color", c.textNormal)
            .putString("theme_text_color_pressed", c.textPressed)
            .putString("theme_bg_normal", c.bgNormal)
            .putString("theme_bg_pressed", c.bgPressed)
            .putString("theme_border_normal", c.borderNormal)
            .putString("theme_border_pressed", c.borderPressed)
            .putString("theme_rain_color", c.trail)
            .putString("theme_rain_shadow", c.shadow)
        trail2?.let { editor.putString("theme_rain_color_2", ThemeColorSet.normalize(it)) }
        shadow2?.let { editor.putString("theme_rain_shadow_2", ThemeColorSet.normalize(it)) }
    }

    private fun prefix(keyMode: Int, target: String): String = "$ADV_PREFIX${keyMode}_${target}_"

    fun advanced(pref: SharedPreferences, keyMode: Int, target: String, fallback: ThemeColorSet): ThemeColorSet =
        readSet(pref, prefix(keyMode, target), fallback)

    fun writeAdvanced(editor: SharedPreferences.Editor, keyMode: Int, target: String, colors: ThemeColorSet) {
        writeSet(editor, prefix(keyMode, target), colors)
    }

    fun descriptors(
        mode: String,
        keyMode: Int,
        defaultName: String = "Default",
        customName: (Int) -> String = { index -> "Custom $index" }
    ): List<ThemePresetDescriptor> {
        val system = (0 until SYSTEM_PRESET_COUNT).map { index ->
            ThemePresetDescriptor(
                ThemePresetId(mode, "system_$index", true),
                systemPreset(keyMode, index).name,
                canSave = false
            )
        }
        val customCount = if (mode == BASIC) CUSTOM_BASIC_COUNT else CUSTOM_ADVANCED_COUNT
        val custom = (0 until customCount).map { index ->
            ThemePresetDescriptor(
                ThemePresetId(mode, "custom_$index", false),
                customName(index + 1),
                canSave = true
            )
        }
        return listOf(ThemePresetDescriptor(ThemePresetId(mode, "default", true), defaultName, canSave = false)) +
            system + custom
    }

    private fun userPresetPrefix(id: ThemePresetId, keyMode: Int): String =
        "$NEW_PRESET_PREFIX${keyMode}_${id.mode}_${id.key}_"

    fun loadUserPreset(
        pref: SharedPreferences,
        id: ThemePresetId,
        keyMode: Int,
        fallback: ThemeColorSet
    ): ThemePresetSnapshot? {
        if (id.isSystem) return null
        val p = userPresetPrefix(id, keyMode)
        if (!pref.getBoolean(p + "saved", false)) return null
        val basic = readSet(pref, p + "basic_", fallback)
        val advanced = LinkedHashMap<String, ThemeColorSet>(keyMode + 2)
        repeat(keyMode) { index ->
            advanced["key_$index"] = readSet(pref, p + "advanced_key_$index-", basic)
        }
        advanced["kps"] = readSet(pref, p + "advanced_kps-", basic)
        advanced["total"] = readSet(pref, p + "advanced_total-", basic)
        val trail2 = ThemeColorSet.normalize(pref.getString(p + "trail2", DEFAULT_TRAIL_2) ?: DEFAULT_TRAIL_2)
        val shadow2 = ThemeColorSet.normalize(pref.getString(p + "shadow2", DEFAULT_SHADOW_2) ?: DEFAULT_SHADOW_2)
        return ThemePresetSnapshot(basic, trail2, shadow2, advanced)
    }

    fun saveUserPreset(
        editor: SharedPreferences.Editor,
        id: ThemePresetId,
        keyMode: Int,
        snapshot: ThemePresetSnapshot
    ): Boolean {
        if (id.isSystem || !id.key.startsWith("custom_")) return false
        val p = userPresetPrefix(id, keyMode)
        writeSet(editor, p + "basic_", snapshot.basic)
        editor.putString(p + "trail2", ThemeColorSet.normalize(snapshot.trail2))
            .putString(p + "shadow2", ThemeColorSet.normalize(snapshot.shadow2))
        snapshot.advanced.forEach { (target, colors) ->
            writeSet(editor, p + "advanced_$target-", colors)
        }
        editor.putBoolean(p + "saved", true)
        return true
    }

    private fun readSet(pref: SharedPreferences, prefix: String, fallback: ThemeColorSet): ThemeColorSet =
        ThemeColorSet(
            textNormal = pref.getString(prefix + "text", fallback.textNormal) ?: fallback.textNormal,
            textPressed = pref.getString(prefix + "text_pressed", fallback.textPressed) ?: fallback.textPressed,
            bgNormal = pref.getString(prefix + "bg", fallback.bgNormal) ?: fallback.bgNormal,
            bgPressed = pref.getString(prefix + "bg_pressed", fallback.bgPressed) ?: fallback.bgPressed,
            borderNormal = pref.getString(prefix + "border", fallback.borderNormal) ?: fallback.borderNormal,
            borderPressed = pref.getString(prefix + "border_pressed", fallback.borderPressed) ?: fallback.borderPressed,
            trail = pref.getString(prefix + "trail", fallback.trail) ?: fallback.trail,
            shadow = pref.getString(prefix + "shadow", fallback.shadow) ?: fallback.shadow
        ).normalized()

    private fun writeSet(editor: SharedPreferences.Editor, prefix: String, colors: ThemeColorSet) {
        val c = colors.normalized()
        editor.putString(prefix + "text", c.textNormal)
            .putString(prefix + "text_pressed", c.textPressed)
            .putString(prefix + "bg", c.bgNormal)
            .putString(prefix + "bg_pressed", c.bgPressed)
            .putString(prefix + "border", c.borderNormal)
            .putString(prefix + "border_pressed", c.borderPressed)
            .putString(prefix + "trail", c.trail)
            .putString(prefix + "shadow", c.shadow)
    }
}
