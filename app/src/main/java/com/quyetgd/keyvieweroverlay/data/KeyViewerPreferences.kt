package com.quyetgd.keyvieweroverlay.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import com.quyetgd.keyvieweroverlay.ThemeColorSet
import com.quyetgd.keyvieweroverlay.ThemeColorStore

/**
 * Single source of truth for KeyViewer SharedPreferences keys, canonical defaults,
 * and cross-component broadcast actions. Preserves all legacy preference key names
 * for backwards compatibility across app upgrades.
 */
object KeyViewerPreferences {
    const val PREFS_KEY_VIEWER = "KeyViewerPrefs"
    const val PREFS_HITBOX = "HitboxPrefs"
    const val PREFS_CRASH = "CrashPrefs"

    const val INPUT_TOUCH = "touch"
    const val INPUT_KEYBOARD = "keyboard"

    val ALL_KEY_MODES = intArrayOf(4, 6, 8, 10, 12, 16)
    val TOUCH_KEY_MODES = intArrayOf(4, 6, 8, 10)

    const val ACTION_UPDATE_CONFIG = "com.quyetgd.keyvieweroverlay.UPDATE_OVERLAY_CONFIG"
    const val ACTION_RESET_TOTAL = "ACTION_RESET_TOTAL"
    const val ACTION_START_EDIT = "com.quyetgd.keyvieweroverlay.ACTION_START_EDIT"
    const val ACTION_STOP_EDIT = "com.quyetgd.keyvieweroverlay.ACTION_STOP_EDIT"
    const val ACTION_VISIBILITY = "com.quyetgd.keyvieweroverlay.VISIBILITY_OVERLAY"

    const val KEY_APP_LANGUAGE = "app_language"
    const val KEY_INPUT_SOURCE = "input_source"
    const val KEY_MODE = "current_key_mode"
    const val KEY_FIRST_SETUP_DONE = "is_first_setup_done"
    const val KEY_CONFIGURED = "is_keyviewer_configured"
    const val KEY_FIRST_THEME_SETUP = "is_first_theme_setup"
    const val KEY_OVERLAY_WANTED = "overlay_wanted"
    const val KEY_RESTORE_AFTER_CONFIG = "overlay_restore_after_config"
    const val KEY_ALLOWED_APPS = "allowed_apps"
    const val KEY_XIAOMI_WARNING_DISMISSED = "xiaomi_warning_dismissed"
    const val KEY_TOTAL_CLICKS = "TOTAL_CLICKS"
    const val KEY_CRASH_LOG = "CRASH_LOG"
    const val KEY_CONFIG_ASPECT_RATIO = "config_aspect_ratio"
    const val KEY_CONFIG_BG_OPACITY = "config_bg_opacity"
    const val CONFIG_BG_FILENAME = "config_bg_preview.jpg"

    const val DEFAULT_KEY_MODE = 6
    const val DEFAULT_VIEWER_X = 0f
    const val DEFAULT_VIEWER_Y = 0f
    const val DEFAULT_VIEWER_SCALE = 0.35f
    const val DEFAULT_TRAIL_SPEED = 0.8f
    const val DEFAULT_TRAIL_LIMIT_DP = 280
    const val MIN_TRAIL_LIMIT_DP = 70
    const val MAX_TRAIL_LIMIT_DP = 600
    const val DEFAULT_KEY_SPACING_DP = 7
    const val DEFAULT_BORDER_WIDTH_DP = 2
    const val DEFAULT_CORNER_RADIUS_DP = 6
    const val DEFAULT_TEXT_SIZE_SP = 20f
    const val MIN_TEXT_SIZE_SP = 10f
    const val MAX_TEXT_SIZE_SP = 50f
    const val DEFAULT_EDGE_FADE_PX = 40
    const val MAX_EDGE_FADE_PX = 400
    const val FIXED_KEY_WIDTH_DP = 55
    const val FIXED_KEY_HEIGHT_DP = 60

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_KEY_VIEWER, Context.MODE_PRIVATE)

    fun configBackgroundFile(context: Context): java.io.File =
        java.io.File(context.filesDir, CONFIG_BG_FILENAME)

    fun normalizeKeyMode(mode: Int, inputSource: String): Int {
        val valid = if (mode in ALL_KEY_MODES) mode else DEFAULT_KEY_MODE
        return if (inputSource == INPUT_TOUCH && valid > 10) 10 else valid
    }

    fun getInputSource(pref: SharedPreferences): String =
        if (pref.getString(KEY_INPUT_SOURCE, INPUT_TOUCH) == INPUT_KEYBOARD) INPUT_KEYBOARD else INPUT_TOUCH

    fun getKeyMode(pref: SharedPreferences): Int =
        normalizeKeyMode(pref.getInt(KEY_MODE, DEFAULT_KEY_MODE), getInputSource(pref))

    fun colorTargets(keyMode: Int): List<String> = buildList(keyMode + 2) {
        repeat(keyMode) { add("key_$it") }
        add("kps")
        add("total")
    }

    fun defaultSettings(keyMode: Int = DEFAULT_KEY_MODE): KeyViewerSettings {
        val basic = ThemeColorSet()
        val advanced = LinkedHashMap<String, ThemeColorSet>(keyMode + 2)
        for (target in colorTargets(keyMode)) {
            advanced[target] = basic
        }
        return KeyViewerSettings(
            keyMode = keyMode,
            basicColors = basic,
            advancedColors = advanced
        )
    }

    fun readSettings(pref: SharedPreferences, keyMode: Int = getKeyMode(pref)): KeyViewerSettings {
        val basic = ThemeColorStore.basic(pref)
        val (trail2, shadow2) = ThemeColorStore.basicTrail2(pref)
        val colorMode = ThemeColorStore.mode(pref, keyMode)
        val advanced = LinkedHashMap<String, ThemeColorSet>(keyMode + 2)
        for (target in colorTargets(keyMode)) {
            advanced[target] = ThemeColorStore.advanced(pref, keyMode, target, basic)
        }
        return KeyViewerSettings(
            keyMode = keyMode,
            viewerX = getFloatCompat(pref, "viewer_x", DEFAULT_VIEWER_X),
            viewerY = getFloatCompat(pref, "viewer_y", DEFAULT_VIEWER_Y),
            viewerScale = getFloatCompat(pref, "viewer_scale", DEFAULT_VIEWER_SCALE).coerceIn(0.1f, 2.0f),
            trailSpeed = getFloatCompat(pref, "trail_speed", DEFAULT_TRAIL_SPEED).coerceIn(0.1f, 2.0f),
            trailLimitDp = pref.getInt("trail_limit_px", DEFAULT_TRAIL_LIMIT_DP)
                .coerceIn(MIN_TRAIL_LIMIT_DP, MAX_TRAIL_LIMIT_DP),
            keySpacingDp = pref.getInt("key_spacing", DEFAULT_KEY_SPACING_DP).coerceIn(0, 20),
            borderWidthDp = pref.getInt("theme_border_width", DEFAULT_BORDER_WIDTH_DP).coerceIn(0, 10),
            cornerRadiusDp = pref.getInt("theme_corner_radius", DEFAULT_CORNER_RADIUS_DP).coerceIn(0, 40),
            keyRainEnabled = pref.getBoolean("theme_keyrain_enabled", true),
            showKeyCounters = pref.getBoolean("show_key_counters", false),
            shadowEnabled = pref.getBoolean("theme_shadow_enabled", true),
            performanceShadow = pref.getBoolean("theme_performance_shadow", false),
            edgeFadeRain = pref.getBoolean("theme_edge_fade_rain", false),
            edgeFadePx = pref.getInt("theme_edge_fade_px", DEFAULT_EDGE_FADE_PX).coerceIn(0, MAX_EDGE_FADE_PX),
            textSizeSp = getFloatCompat(pref, "theme_text_size", DEFAULT_TEXT_SIZE_SP)
                .coerceIn(MIN_TEXT_SIZE_SP, MAX_TEXT_SIZE_SP),
            textBold = pref.getBoolean("theme_text_bold", false),
            textItalic = pref.getBoolean("theme_text_italic", false),
            textUnderline = pref.getBoolean("theme_text_underline", false),
            colorMode = colorMode,
            basicColors = basic,
            trail2Color = trail2,
            shadow2Color = shadow2,
            advancedColors = advanced,
            activePresetIndex = pref.getInt("theme_editor_preset_${keyMode}_$colorMode", 0).coerceAtLeast(0)
        )
    }

    fun writeSettings(editor: SharedPreferences.Editor, settings: KeyViewerSettings) {
        val mode = settings.keyMode
        editor.putFloat("viewer_x", settings.viewerX)
            .putFloat("viewer_y", settings.viewerY)
            .putFloat("viewer_scale", settings.viewerScale)
            .putFloat("trail_speed", settings.trailSpeed)
            .putInt("trail_limit_px", settings.trailLimitDp)
            .putInt("key_spacing", settings.keySpacingDp)
            .putInt("theme_border_width", settings.borderWidthDp)
            .putInt("theme_corner_radius", settings.cornerRadiusDp)
            .putBoolean("theme_keyrain_enabled", settings.keyRainEnabled)
            .putBoolean("show_key_counters", settings.showKeyCounters)
            .putBoolean("theme_shadow_enabled", settings.shadowEnabled)
            .putBoolean("theme_performance_shadow", settings.performanceShadow)
            .putBoolean("theme_edge_fade_rain", settings.edgeFadeRain)
            .putInt("theme_edge_fade_px", settings.edgeFadePx)
            .putFloat("theme_text_size", settings.textSizeSp)
            .putBoolean("theme_text_bold", settings.textBold)
            .putBoolean("theme_text_italic", settings.textItalic)
            .putBoolean("theme_text_underline", settings.textUnderline)
            .putInt("theme_editor_preset_${mode}_${settings.colorMode}", settings.activePresetIndex)
            .putBoolean(KEY_CONFIGURED, true)
            .putBoolean(KEY_FIRST_THEME_SETUP, true)

        ThemeColorStore.setMode(editor, mode, settings.colorMode)
        ThemeColorStore.writeBasic(editor, settings.basicColors, settings.trail2Color, settings.shadow2Color)
        settings.advancedColors.forEach { (target, colors) ->
            ThemeColorStore.writeAdvanced(editor, mode, target, colors)
        }
    }

    fun ensureDefaultsInitialized(context: Context) {
        val pref = prefs(context)
        if (pref.getBoolean(KEY_CONFIGURED, false) && pref.contains(KEY_FIRST_THEME_SETUP)) {
            return
        }
        val mode = getKeyMode(pref)
        val merged = readSettings(pref, mode)
        pref.edit().apply {
            writeSettings(this, merged)
        }.apply()
    }

    fun loadKeyCounters(pref: SharedPreferences, keyMode: Int): IntArray =
        IntArray(keyMode) { i -> pref.getInt("KEY_COUNT_${keyMode}_$i", 0).coerceAtLeast(0) }

    fun saveCounters(pref: SharedPreferences, keyMode: Int, totalClicks: Int, keyCounters: IntArray) {
        pref.edit().apply {
            putInt(KEY_TOTAL_CLICKS, totalClicks.coerceAtLeast(0))
            for (i in 0 until minOf(keyMode, keyCounters.size)) {
                putInt("KEY_COUNT_${keyMode}_$i", keyCounters[i].coerceAtLeast(0))
            }
        }.apply()
    }

    fun resetAllCounters(pref: SharedPreferences) {
        pref.edit().apply {
            putInt(KEY_TOTAL_CLICKS, 0)
            for (mode in ALL_KEY_MODES) {
                for (i in 0 until mode) {
                    putInt("KEY_COUNT_${mode}_$i", 0)
                }
            }
        }.apply()
    }

    fun getMappedKeyCode(pref: SharedPreferences, keyMode: Int, lane: Int): Int =
        pref.getInt("key_code_${keyMode}_$lane", -1)

    fun getMappedKeyName(pref: SharedPreferences, keyMode: Int, lane: Int): String? =
        pref.getString("key_name_${keyMode}_$lane", null)

    /**
     * Binds [keyCode] and [keyName] to [lane] for [keyMode]. Any other lane currently bound
     * to [keyCode] is cleared so the key mapping stays unambiguous, and the conflicting lane
     * index (or -1) is returned.
     */
    fun setMappedKey(
        pref: SharedPreferences,
        keyMode: Int,
        lane: Int,
        keyCode: Int,
        keyName: String
    ): Int {
        var clearedLane = -1
        pref.edit().apply {
            for (i in 0 until keyMode) {
                if (i != lane && pref.getInt("key_code_${keyMode}_$i", -1) == keyCode) {
                    remove("key_code_${keyMode}_$i")
                    remove("key_name_${keyMode}_$i")
                    clearedLane = i
                }
            }
            putInt("key_code_${keyMode}_$lane", keyCode)
            putString("key_name_${keyMode}_$lane", keyName)
        }.apply()
        return clearedLane
    }

    fun clearMappedKey(pref: SharedPreferences, keyMode: Int, lane: Int) {
        pref.edit()
            .remove("key_code_${keyMode}_$lane")
            .remove("key_name_${keyMode}_$lane")
            .apply()
    }

    fun buildKeyMap(pref: SharedPreferences, keyMode: Int): Map<Int, Int> {
        val map = HashMap<Int, Int>(keyMode)
        for (i in 0 until keyMode) {
            val code = getMappedKeyCode(pref, keyMode, i)
            if (code != -1) {
                map[code] = i
            }
        }
        return map
    }

    fun sendOverlayBroadcast(context: Context, action: String, extras: (Intent.() -> Unit)? = null) {
        val intent = Intent(action).setPackage(context.packageName)
        extras?.invoke(intent)
        context.sendBroadcast(intent)
    }

    private fun getFloatCompat(pref: SharedPreferences, key: String, fallback: Float): Float = try {
        pref.getFloat(key, fallback)
    } catch (_: ClassCastException) {
        try {
            pref.getInt(key, fallback.toInt()).toFloat()
        } catch (_: Exception) {
            fallback
        }
    }
}

data class KeyViewerSettings(
    val keyMode: Int = KeyViewerPreferences.DEFAULT_KEY_MODE,
    val viewerX: Float = KeyViewerPreferences.DEFAULT_VIEWER_X,
    val viewerY: Float = KeyViewerPreferences.DEFAULT_VIEWER_Y,
    val viewerScale: Float = KeyViewerPreferences.DEFAULT_VIEWER_SCALE,
    val trailSpeed: Float = KeyViewerPreferences.DEFAULT_TRAIL_SPEED,
    val trailLimitDp: Int = KeyViewerPreferences.DEFAULT_TRAIL_LIMIT_DP,
    val keySpacingDp: Int = KeyViewerPreferences.DEFAULT_KEY_SPACING_DP,
    val borderWidthDp: Int = KeyViewerPreferences.DEFAULT_BORDER_WIDTH_DP,
    val cornerRadiusDp: Int = KeyViewerPreferences.DEFAULT_CORNER_RADIUS_DP,
    val keyRainEnabled: Boolean = true,
    val showKeyCounters: Boolean = false,
    val shadowEnabled: Boolean = true,
    val performanceShadow: Boolean = false,
    val edgeFadeRain: Boolean = false,
    val edgeFadePx: Int = KeyViewerPreferences.DEFAULT_EDGE_FADE_PX,
    val textSizeSp: Float = KeyViewerPreferences.DEFAULT_TEXT_SIZE_SP,
    val textBold: Boolean = false,
    val textItalic: Boolean = false,
    val textUnderline: Boolean = false,
    val colorMode: String = ThemeColorStore.BASIC,
    val basicColors: ThemeColorSet = ThemeColorSet(),
    val trail2Color: String = ThemeColorStore.DEFAULT_TRAIL_2,
    val shadow2Color: String = ThemeColorStore.DEFAULT_SHADOW_2,
    val advancedColors: LinkedHashMap<String, ThemeColorSet> = LinkedHashMap(),
    val activePresetIndex: Int = 0
) {
    fun colorsFor(target: String): ThemeColorSet =
        if (colorMode == ThemeColorStore.ADVANCED) advancedColors[target] ?: basicColors else basicColors

    fun keyColorsArray(): Array<ThemeColorSet> = Array(keyMode) { i ->
        val base = colorsFor("key_$i")
        if (colorMode == ThemeColorStore.BASIC && keyMode > 8 && i >= 8) {
            base.copy(trail = trail2Color, shadow = shadow2Color)
        } else {
            base
        }
    }

    fun copyDeep(): KeyViewerSettings = copy(
        advancedColors = LinkedHashMap(advancedColors)
    )
}
