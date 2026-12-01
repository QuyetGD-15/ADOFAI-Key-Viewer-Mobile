package com.quyetgd.keyvieweroverlay.data

import android.content.Context
import android.content.SharedPreferences
import android.view.WindowManager

data class HitboxRect(
    val x: Float,
    val y: Float,
    val width: Int,
    val height: Int
)

/**
 * Single source of truth for HitboxPrefs keys, default golden-ratio/even layouts,
 * and persistence. Uses a literal 20 physical-pixel inset matching HitboxView.contentInset.
 */
object HitboxRepository {
    const val CONTENT_INSET_PX = 20f
    const val KEY_AUTO_MODE = "hitbox_auto_mode"
    const val KEY_AUTO_DIVIDER = "hitbox_auto_divider_fraction"
    const val KEY_FIRST_RUN = "is_first_run"
    const val DEFAULT_AUTO_DIVIDER = 0.5f
    const val MIN_AUTO_DIVIDER = 0.12f
    const val MAX_AUTO_DIVIDER = 0.88f

    private val GOLDEN_RATIO_6K = floatArrayOf(0.10f, 0.15f, 0.25f, 0.25f, 0.15f, 0.10f)

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(KeyViewerPreferences.PREFS_HITBOX, Context.MODE_PRIVATE)

    fun hitboxKey(keyMode: Int, index: Int, type: String): String {
        val id = index + 1
        return if (keyMode == 6) {
            "hitbox_${id}_$type"
        } else {
            val prefix = when (type) {
                "x" -> "hitbox_left_"
                "y" -> "hitbox_top_"
                "w" -> "hitbox_width_"
                "h" -> "hitbox_height_"
                else -> "hitbox_"
            }
            "$prefix${keyMode}_$index"
        }
    }

    fun computeDefaultHitboxes(
        keyMode: Int,
        screenWidthPx: Float,
        screenHeightPx: Float,
        insetPx: Float = CONTENT_INSET_PX
    ): List<HitboxRect> {
        val w = screenWidthPx.coerceAtLeast(1f)
        val h = screenHeightPx.coerceAtLeast(1f)
        val trueHeight = h.toInt()
        val viewHeight = trueHeight + (insetPx * 2f).toInt()
        val viewY = -insetPx

        if (keyMode == 6) {
            var currentX = 0f
            return List(6) { i ->
                val startX = currentX.toInt()
                val nextX = currentX + w * GOLDEN_RATIO_6K[i]
                val endX = if (i == 5) w.toInt() else nextX.toInt()
                currentX = nextX
                val trueWidth = (endX - startX).coerceAtLeast(1)
                HitboxRect(
                    x = startX.toFloat() - insetPx,
                    y = viewY,
                    width = trueWidth + (insetPx * 2f).toInt(),
                    height = viewHeight
                )
            }
        }

        return List(keyMode) { i ->
            val startX = ((i * w) / keyMode).toInt()
            val endX = if (i == keyMode - 1) w.toInt() else (((i + 1) * w) / keyMode).toInt()
            val trueWidth = (endX - startX).coerceAtLeast(1)
            HitboxRect(
                x = startX.toFloat() - insetPx,
                y = viewY,
                width = trueWidth + (insetPx * 2f).toInt(),
                height = viewHeight
            )
        }
    }

    fun hasSavedHitboxes(pref: SharedPreferences, keyMode: Int): Boolean =
        pref.contains(hitboxKey(keyMode, 0, "x")) &&
            pref.contains(hitboxKey(keyMode, 0, "w"))

    fun ensureInitializedForDisplay(
        context: Context,
        windowManager: WindowManager,
        keyMode: Int
    ) {
        val hitboxPref = prefs(context)
        if (!hitboxPref.getBoolean(KEY_FIRST_RUN, true) && hasSavedHitboxes(hitboxPref, keyMode)) {
            return
        }
        val realMetrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(realMetrics)
        val screenWidth = maxOf(realMetrics.widthPixels, realMetrics.heightPixels).toFloat()
        val screenHeight = minOf(realMetrics.widthPixels, realMetrics.heightPixels).toFloat()
        loadOrInitHitboxes(hitboxPref, keyMode, screenWidth, screenHeight)
    }

    fun loadOrInitHitboxes(
        pref: SharedPreferences,
        keyMode: Int,
        screenWidthPx: Float,
        screenHeightPx: Float
    ): List<HitboxRect> {
        if (!hasSavedHitboxes(pref, keyMode)) {
            val defaults = computeDefaultHitboxes(keyMode, screenWidthPx, screenHeightPx)
            saveHitboxRects(pref, keyMode, defaults)
            return defaults
        }

        val defaults = computeDefaultHitboxes(keyMode, screenWidthPx, screenHeightPx)
        return List(keyMode) { i ->
            val xKey = hitboxKey(keyMode, i, "x")
            val yKey = hitboxKey(keyMode, i, "y")
            val wKey = hitboxKey(keyMode, i, "w")
            val hKey = hitboxKey(keyMode, i, "h")
            if (pref.contains(xKey) && pref.contains(yKey) && pref.contains(wKey) && pref.contains(hKey)) {
                HitboxRect(
                    x = pref.getFloat(xKey, defaults[i].x),
                    y = pref.getFloat(yKey, defaults[i].y),
                    width = pref.getInt(wKey, defaults[i].width).coerceAtLeast(1),
                    height = pref.getInt(hKey, defaults[i].height).coerceAtLeast(1)
                )
            } else {
                defaults[i]
            }
        }
    }

    fun saveHitboxRects(pref: SharedPreferences, keyMode: Int, hitboxes: List<HitboxRect>) {
        pref.edit().apply {
            hitboxes.forEachIndexed { index, rect ->
                putFloat(hitboxKey(keyMode, index, "x"), rect.x)
                putFloat(hitboxKey(keyMode, index, "y"), rect.y)
                putInt(hitboxKey(keyMode, index, "w"), rect.width)
                putInt(hitboxKey(keyMode, index, "h"), rect.height)
            }
            putBoolean(KEY_FIRST_RUN, false)
        }.apply()
    }

    fun saveAll(
        pref: SharedPreferences,
        keyMode: Int,
        hitboxes: List<HitboxRect>,
        autoMode: Boolean,
        autoDividerFraction: Float
    ) {
        pref.edit().apply {
            hitboxes.forEachIndexed { index, rect ->
                putFloat(hitboxKey(keyMode, index, "x"), rect.x)
                putFloat(hitboxKey(keyMode, index, "y"), rect.y)
                putInt(hitboxKey(keyMode, index, "w"), rect.width)
                putInt(hitboxKey(keyMode, index, "h"), rect.height)
            }
            putBoolean(KEY_AUTO_MODE, autoMode)
            putFloat(KEY_AUTO_DIVIDER, autoDividerFraction.coerceIn(MIN_AUTO_DIVIDER, MAX_AUTO_DIVIDER))
            putBoolean(KEY_FIRST_RUN, false)
        }.apply()
    }

    fun isAutoMode(pref: SharedPreferences): Boolean = pref.getBoolean(KEY_AUTO_MODE, false)

    fun getAutoDividerFraction(pref: SharedPreferences): Float =
        pref.getFloat(KEY_AUTO_DIVIDER, DEFAULT_AUTO_DIVIDER).coerceIn(MIN_AUTO_DIVIDER, MAX_AUTO_DIVIDER)
}
