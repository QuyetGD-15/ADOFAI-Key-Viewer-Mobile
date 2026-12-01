package com.quyetgd.keyvieweroverlay

import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.KeyViewerSettings

/**
 * In-process draft snapshot passed between KeyViewerConfigActivity and ThemeEditorActivity.
 * Only updated on explicit save; canceling ThemeEditorActivity leaves KeyViewerConfigActivity untouched.
 */
data class ThemeDraft(
    var mode: String,
    var basic: ThemeColorSet,
    var trail2: String,
    var shadow2: String,
    val advanced: LinkedHashMap<String, ThemeColorSet>,
    var textSizeSp: Float,
    var bold: Boolean,
    var italic: Boolean,
    var underline: Boolean,
    var showCounters: Boolean,
    var performanceShadow: Boolean,
    var edgeFadeRain: Boolean,
    var edgeFadePx: Int,
    var keySpacing: Int,
    var borderWidth: Int,
    var cornerRadius: Int,
    var keyRainEnabled: Boolean,
    var trailSpeed: Float,
    var trailLimitPx: Int,
    var shadowEnabled: Boolean,
    var activePreset: Int = 0
) {
    fun toSettings(base: KeyViewerSettings): KeyViewerSettings = base.copy(
        colorMode = mode,
        basicColors = basic.normalized(),
        trail2Color = ThemeColorSet.normalize(trail2),
        shadow2Color = ThemeColorSet.normalize(shadow2),
        advancedColors = LinkedHashMap(advanced),
        textSizeSp = textSizeSp.coerceIn(
            KeyViewerPreferences.MIN_TEXT_SIZE_SP,
            KeyViewerPreferences.MAX_TEXT_SIZE_SP
        ),
        textBold = bold,
        textItalic = italic,
        textUnderline = underline,
        showKeyCounters = showCounters,
        performanceShadow = performanceShadow,
        edgeFadeRain = edgeFadeRain,
        edgeFadePx = edgeFadePx.coerceIn(0, KeyViewerPreferences.MAX_EDGE_FADE_PX),
        shadowEnabled = shadowEnabled,
        activePresetIndex = activePreset
    )

    companion object {
        fun fromSettings(settings: KeyViewerSettings): ThemeDraft = ThemeDraft(
            mode = settings.colorMode,
            basic = settings.basicColors,
            trail2 = settings.trail2Color,
            shadow2 = settings.shadow2Color,
            advanced = LinkedHashMap(settings.advancedColors),
            textSizeSp = settings.textSizeSp,
            bold = settings.textBold,
            italic = settings.textItalic,
            underline = settings.textUnderline,
            showCounters = settings.showKeyCounters,
            performanceShadow = settings.performanceShadow,
            edgeFadeRain = settings.edgeFadeRain,
            edgeFadePx = settings.edgeFadePx,
            keySpacing = settings.keySpacingDp,
            borderWidth = settings.borderWidthDp,
            cornerRadius = settings.cornerRadiusDp,
            keyRainEnabled = settings.keyRainEnabled,
            trailSpeed = settings.trailSpeed,
            trailLimitPx = settings.trailLimitDp,
            shadowEnabled = settings.shadowEnabled,
            activePreset = settings.activePresetIndex
        )
    }
}

object ThemeDraftBridge {
    var draft: ThemeDraft? = null
}
