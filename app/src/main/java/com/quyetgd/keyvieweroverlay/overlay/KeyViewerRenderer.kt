package com.quyetgd.keyvieweroverlay.overlay

import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import com.quyetgd.keyvieweroverlay.FastCounterView
import com.quyetgd.keyvieweroverlay.KeyTrailView
import com.quyetgd.keyvieweroverlay.LayoutEngine
import com.quyetgd.keyvieweroverlay.R
import com.quyetgd.keyvieweroverlay.ThemeColorSet
import com.quyetgd.keyvieweroverlay.ThemeColorStore
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.KeyViewerSettings

/**
 * Shared visual engine for building and styling the KeyViewer layout across:
 * - OverlayService (live gameplay overlay)
 * - KeyViewerConfigActivity (positioning & rain geometry preview)
 * - ThemePreviewView (ThemeEditorActivity live preview)
 */
class KeyViewerRenderer(
    private val context: Context,
    val rootView: View,
    val trailView: KeyTrailView,
    val workspace: FrameLayout
) {
    var keyMode: Int = KeyViewerPreferences.DEFAULT_KEY_MODE
        private set

    var keyContainers: Array<LinearLayout?> = emptyArray()
        private set
    private var keyLabels: Array<TextView?> = emptyArray()
    private var keyCountersTv: Array<FastCounterView?> = emptyArray()
    private var activeTrails: Array<KeyTrailView.Trail?> = emptyArray()

    private var kpsContainer: LinearLayout? = null
    private var tvKpsLabel: TextView? = null
    private var tvKpsValue: FastCounterView? = null
    private var totalContainer: LinearLayout? = null
    private var tvTotalLabel: TextView? = null
    private var tvTotalValue: FastCounterView? = null

    private var cachedBaseFont: Typeface? = null
    private var lastAppliedSpacingDp = -1
    private var lastAppliedLimitDp = -1

    val naturalWidth: Int
        get() = (workspace.layoutParams as? ViewGroup.LayoutParams)?.width?.coerceAtLeast(1) ?: 1

    val naturalHeight: Int
        get() {
            val trailH = (trailView.layoutParams as? ViewGroup.LayoutParams)?.height?.coerceAtLeast(0) ?: 0
            val wsH = (workspace.layoutParams as? ViewGroup.LayoutParams)?.height?.coerceAtLeast(1) ?: 1
            return (trailH + wsH).coerceAtLeast(1)
        }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            rootView.isForceDarkAllowed = false
            trailView.isForceDarkAllowed = false
            workspace.isForceDarkAllowed = false
        }
    }

    fun rebuild(
        mode: Int,
        settings: KeyViewerSettings,
        inputSource: String,
        pref: SharedPreferences,
        initialKeyCounts: IntArray? = null,
        initialKps: Int = 0,
        initialTotal: Int = 0
    ) {
        keyMode = mode
        trailView.releaseResources()
        workspace.removeAllViews()

        keyContainers = arrayOfNulls(mode)
        keyLabels = arrayOfNulls(mode)
        keyCountersTv = arrayOfNulls(mode)
        activeTrails = arrayOfNulls(mode)

        val keyW = dpInt(KeyViewerPreferences.FIXED_KEY_WIDTH_DP)
        val keyH = dpInt(KeyViewerPreferences.FIXED_KEY_HEIGHT_DP)

        for (i in 0 until mode) {
            val container = LinearLayout(context).apply {
                layoutParams = FrameLayout.LayoutParams(keyW, keyH)
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            val tvLabel = TextView(context).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
                gravity = Gravity.CENTER
                includeFontPadding = false
            }
            val tvCount = FastCounterView(context).apply {
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dpInt(20)).apply {
                    bottomMargin = dpInt(4)
                }
                setCount(initialKeyCounts?.getOrNull(i) ?: 0)
            }
            container.addView(tvLabel)
            container.addView(tvCount)
            workspace.addView(container)
            keyContainers[i] = container
            keyLabels[i] = tvLabel
            keyCountersTv[i] = tvCount
        }

        val isHorizontal = mode == 4 || mode == 6 || mode == 8 || mode == 16
        val labelParams = if (isHorizontal) {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val valueParams = if (isHorizontal) {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val newKpsContainer = LinearLayout(context).apply {
            orientation = if (isHorizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            if (isHorizontal) setPadding(dpInt(8), 0, dpInt(12), 0)
            layoutParams = FrameLayout.LayoutParams(1, keyH)
        }
        val newTvKpsLabel = TextView(context).apply {
            text = context.getString(R.string.kps_label)
            gravity = if (isHorizontal) (Gravity.START or Gravity.CENTER_VERTICAL) else Gravity.CENTER
            includeFontPadding = false
        }
        val newTvKpsValue = FastCounterView(context).apply {
            formatWithComma = false
            textAlignment = if (mode == 10 || mode == 12) Paint.Align.CENTER
            else if (isHorizontal) Paint.Align.RIGHT else Paint.Align.CENTER
            setCount(initialKps)
        }
        newKpsContainer.addView(newTvKpsLabel, labelParams)
        newKpsContainer.addView(newTvKpsValue, valueParams)

        val is4K = mode == 4
        val newTotalContainer = LinearLayout(context).apply {
            orientation = if (isHorizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            if (isHorizontal) setPadding(dpInt(12), 0, dpInt(8), 0)
            layoutParams = FrameLayout.LayoutParams(1, keyH)
        }
        val newTvTotalLabel = TextView(context).apply {
            text = context.getString(R.string.total_label)
            gravity = if (isHorizontal) (Gravity.START or Gravity.CENTER_VERTICAL) else Gravity.CENTER
            includeFontPadding = false
            visibility = if (is4K) View.GONE else View.VISIBLE
        }
        val totalValueParams = if (is4K) {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        } else {
            LinearLayout.LayoutParams(
                if (isHorizontal) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                if (isHorizontal) 1f else 0f
            )
        }
        val newTvTotalValue = FastCounterView(context).apply {
            formatWithComma = true
            textAlignment = if (mode == 10 || mode == 12) Paint.Align.CENTER else Paint.Align.RIGHT
            setCount(initialTotal)
        }
        newTotalContainer.addView(newTvTotalLabel, labelParams)
        newTotalContainer.addView(newTvTotalValue, totalValueParams)

        kpsContainer = newKpsContainer
        tvKpsLabel = newTvKpsLabel
        tvKpsValue = newTvKpsValue
        totalContainer = newTotalContainer
        tvTotalLabel = newTvTotalLabel
        tvTotalValue = newTvTotalValue

        workspace.addView(newKpsContainer)
        workspace.addView(newTotalContainer)

        lastAppliedSpacingDp = -1
        lastAppliedLimitDp = -1
        applySettings(settings, inputSource, pref, forceLayout = true)
    }

    fun applySettings(
        settings: KeyViewerSettings,
        inputSource: String,
        pref: SharedPreferences,
        forceLayout: Boolean = false
    ) {
        if (keyContainers.size != keyMode) return

        val keyW = dpInt(KeyViewerPreferences.FIXED_KEY_WIDTH_DP)
        val keyH = dpInt(KeyViewerPreferences.FIXED_KEY_HEIGHT_DP)
        val spacingPx = dpInt(settings.keySpacingDp)
        val borderPx = dpInt(settings.borderWidthDp)
        val radiusPx = dpFloat(settings.cornerRadiusDp.toFloat())
        val limitPx = dpInt(settings.trailLimitDp)

        val typeface = buildTypeface(settings.textBold, settings.textItalic)
        val scaledDensity = context.resources.displayMetrics.scaledDensity

        for (i in 0 until keyMode) {
            val container = keyContainers[i] ?: continue
            val keyColors = settings.colorsFor("key_$i")
            val textColorState = textColorStateList(keyColors)

            keyLabels[i]?.apply {
                text = if (inputSource == KeyViewerPreferences.INPUT_KEYBOARD) {
                    KeyNameFormatter.abbreviate(KeyViewerPreferences.getMappedKeyName(pref, keyMode, i))
                } else {
                    (i + 1).toString()
                }
                setTextSize(TypedValue.COMPLEX_UNIT_SP, settings.textSizeSp)
                setTextColor(textColorState)
                setTypeface(typeface, typeface.style)
                paintFlags = if (settings.textUnderline) {
                    paintFlags or Paint.UNDERLINE_TEXT_FLAG
                } else {
                    paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
                }
            }

            keyCountersTv[i]?.apply {
                setTypeface(typeface)
                setUnderline(settings.textUnderline)
                setTextColor(textColorState)
                setTextSize((settings.textSizeSp * 0.65f) * scaledDensity)
                visibility = if (settings.showKeyCounters) View.VISIBLE else View.GONE
            }

            container.background = boxSelector(keyColors, borderPx, radiusPx)
        }

        if (forceLayout || lastAppliedSpacingDp != settings.keySpacingDp) {
            lastAppliedSpacingDp = settings.keySpacingDp
            LayoutEngine.applyLayout(
                workspace,
                keyContainers,
                keyW,
                keyH,
                spacingPx,
                kpsContainer,
                totalContainer,
                keyMode
            )
        }

        val kpsColors = settings.colorsFor("kps")
        val totalColors = settings.colorsFor("total")
        val counterSp = if (keyMode == 10 || keyMode == 12) settings.textSizeSp * 0.7f else settings.textSizeSp
        val counterPx = counterSp * scaledDensity
        val counterAlign = if (keyMode == 10 || keyMode == 12) Paint.Align.CENTER else Paint.Align.RIGHT

        applyCounterBoxStyle(kpsContainer, tvKpsLabel, tvKpsValue, kpsColors, typeface, settings.textUnderline, counterSp, counterPx, counterAlign, borderPx, radiusPx)
        applyCounterBoxStyle(totalContainer, tvTotalLabel, tvTotalValue, totalColors, typeface, settings.textUnderline, counterSp, counterPx, counterAlign, borderPx, radiusPx)

        val trailLp = trailView.layoutParams
        if (forceLayout || lastAppliedLimitDp != settings.trailLimitDp || trailLp.height != limitPx) {
            lastAppliedLimitDp = settings.trailLimitDp
            trailLp.height = limitPx
            trailView.layoutParams = trailLp
        }

        val basic = settings.basicColors
        val isAdvanced = settings.colorMode == ThemeColorStore.ADVANCED
        val perKeyColors = if (isAdvanced) Array(keyMode) { settings.colorsFor("key_$it") } else null

        trailView.visibility = if (settings.keyRainEnabled) View.VISIBLE else View.GONE
        trailView.setParameters(settings.trailSpeed, limitPx.toFloat())
        trailView.setThemeColors(
            ThemeColorSet.parseOrDefault(basic.trail, Color.WHITE),
            ThemeColorSet.parseOrDefault(basic.shadow, Color.BLACK)
        )
        trailView.setRow2ThemeColors(
            ThemeColorSet.parseOrDefault(settings.trail2Color, Color.parseColor(ThemeColorStore.DEFAULT_TRAIL_2)),
            ThemeColorSet.parseOrDefault(settings.shadow2Color, Color.parseColor(ThemeColorStore.DEFAULT_SHADOW_2))
        )
        trailView.setAdvancedColors(perKeyColors)
        trailView.setShadowConfig(settings.shadowEnabled, settings.performanceShadow)
        trailView.setEdgeFadeRain(settings.edgeFadeRain)
        trailView.setEdgeFadePixels(settings.edgeFadePx.toFloat())
        rootView.requestLayout()
    }

    fun pressLane(lane: Int, pressTimeMs: Long, newKeyCount: Int? = null) {
        val container = keyContainers.getOrNull(lane) ?: return
        activeTrails.getOrNull(lane)?.let { existing ->
            trailView.releaseTrail(existing, pressTimeMs)
        }
        val geom = LayoutEngine.trailGeometry(keyMode, lane, keyContainers)
        if (geom != null) {
            activeTrails[lane] = trailView.addTrail(lane, geom.first, geom.second, pressTimeMs)
        }
        container.isPressed = true
        if (newKeyCount != null) {
            val tv = keyCountersTv.getOrNull(lane)
            if (tv != null && tv.visibility == View.VISIBLE) {
                tv.setCount(newKeyCount)
            }
        }
    }

    fun releaseLane(lane: Int, releaseTimeMs: Long) {
        keyContainers.getOrNull(lane)?.isPressed = false
        val trail = activeTrails.getOrNull(lane)
        if (trail != null) {
            trailView.releaseTrail(trail, releaseTimeMs)
            activeTrails[lane] = null
        }
    }

    fun releaseAllVisuals(releaseTimeMs: Long) {
        for (i in keyContainers.indices) {
            keyContainers[i]?.isPressed = false
            activeTrails[i]?.let { trailView.releaseTrail(it, releaseTimeMs) }
            activeTrails[i] = null
        }
    }

    fun updateKeyCount(lane: Int, count: Int) {
        keyCountersTv.getOrNull(lane)?.setCount(count)
    }

    fun updateAllKeyCounts(counts: IntArray) {
        for (i in 0 until minOf(keyMode, counts.size)) {
            keyCountersTv[i]?.setCount(counts[i])
        }
    }

    fun updateKpsAndTotal(kps: Int, total: Int) {
        tvKpsValue?.setCount(kps)
        tvTotalValue?.setCount(total)
    }

    fun release() {
        trailView.releaseResources()
        workspace.removeAllViews()
        keyContainers = emptyArray()
        keyLabels = emptyArray()
        keyCountersTv = emptyArray()
        activeTrails = emptyArray()
        kpsContainer = null
        tvKpsLabel = null
        tvKpsValue = null
        totalContainer = null
        tvTotalLabel = null
        tvTotalValue = null
    }

    private fun applyCounterBoxStyle(
        box: LinearLayout?,
        label: TextView?,
        value: FastCounterView?,
        colors: ThemeColorSet,
        typeface: Typeface,
        underline: Boolean,
        sp: Float,
        px: Float,
        align: Paint.Align,
        borderPx: Int,
        radiusPx: Float
    ) {
        box?.background = boxSelector(colors, borderPx, radiusPx)
        val normalColor = ThemeColorSet.parseOrDefault(colors.textNormal, Color.WHITE)
        val pressedColor = ThemeColorSet.parseOrDefault(colors.textPressed, Color.BLACK)
        label?.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
            setTextColor(normalColor)
            setTypeface(typeface, typeface.style)
            paintFlags = if (underline) paintFlags or Paint.UNDERLINE_TEXT_FLAG else paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
        }
        value?.apply {
            setTypeface(typeface)
            setUnderline(underline)
            setTextSize(px)
            textAlignment = align
            setTextColor(createTextColorStateList(normalColor, pressedColor))
        }
    }

    private fun baseFont(): Typeface {
        cachedBaseFont?.let { return it }
        val loaded = try {
            ResourcesCompat.getFont(context, R.font.adofai_font) ?: Typeface.DEFAULT
        } catch (_: Exception) {
            Typeface.DEFAULT
        }
        cachedBaseFont = loaded
        return loaded
    }

    private fun buildTypeface(bold: Boolean, italic: Boolean): Typeface {
        val style = when {
            bold && italic -> Typeface.BOLD_ITALIC
            bold -> Typeface.BOLD
            italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Typeface.create(baseFont(), style)
    }

    private fun textColorStateList(c: ThemeColorSet): ColorStateList {
        val normal = ThemeColorSet.parseOrDefault(c.textNormal, Color.WHITE)
        val pressed = ThemeColorSet.parseOrDefault(c.textPressed, Color.BLACK)
        return createTextColorStateList(normal, pressed)
    }

    private fun createTextColorStateList(normalColor: Int, pressedColor: Int): ColorStateList {
        val states = arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf())
        val colors = intArrayOf(pressedColor, normalColor)
        return ColorStateList(states, colors)
    }

    private fun boxSelector(c: ThemeColorSet, strokePx: Int, radiusPx: Float): StateListDrawable {
        val bgNormal = ThemeColorSet.parseOrDefault(c.bgNormal, Color.BLACK)
        val borderNormal = ThemeColorSet.parseOrDefault(c.borderNormal, Color.WHITE)
        val bgPressed = ThemeColorSet.parseOrDefault(c.bgPressed, Color.WHITE)
        val borderPressed = ThemeColorSet.parseOrDefault(c.borderPressed, Color.WHITE)
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), createBoxDrawable(bgPressed, borderPressed, strokePx, radiusPx))
            addState(intArrayOf(), createBoxDrawable(bgNormal, borderNormal, strokePx, radiusPx))
        }
    }

    private fun createBoxDrawable(bgColor: Int, borderColor: Int, strokeWidthPx: Int, cornerRadiusPx: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = cornerRadiusPx
            setColor(bgColor)
            setStroke(strokeWidthPx, borderColor)
        }

    private fun dpInt(dp: Int): Int = (dp * context.resources.displayMetrics.density).toInt()
    private fun dpFloat(dp: Float): Float = dp * context.resources.displayMetrics.density
}
