package com.quyetgd.keyvieweroverlay.overlay

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.content.res.ResourcesCompat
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

    var keyContainers: Array<KeyCapView?> = emptyArray()
        private set
    private var activeTrails: Array<KeyTrailView.Trail?> = emptyArray()

    private val cachedTrailX = FloatArray(16)
    private val cachedTrailW = FloatArray(16)
    private var trailBoundsDirty = true

    private var kpsBox: CounterBoxView? = null
    private var totalBox: CounterBoxView? = null

    private var cachedBaseFont: Typeface? = null
    private val cachedTypefaces = arrayOfNulls<Typeface>(4)
    private var lastAppliedSpacingDp = -1
    private var lastAppliedLimitDp = -1
    private var lastAppliedRainEnabled: Boolean? = null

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
        workspace.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            trailBoundsDirty = true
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
        activeTrails = arrayOfNulls(mode)

        val keyW = dpInt(KeyViewerPreferences.FIXED_KEY_WIDTH_DP)
        val keyH = dpInt(KeyViewerPreferences.FIXED_KEY_HEIGHT_DP)

        for (i in 0 until mode) {
            val keyCap = KeyCapView(context).apply {
                layoutParams = FrameLayout.LayoutParams(keyW, keyH)
                setCount(initialKeyCounts?.getOrNull(i) ?: 0)
            }
            workspace.addView(keyCap)
            keyContainers[i] = keyCap
        }

        val isHorizontal = mode == 4 || mode == 6 || mode == 8 || mode == 16
        val is4K = mode == 4
        val counterAlign = if (mode == 10 || mode == 12) Paint.Align.CENTER else Paint.Align.RIGHT
        val kpsAlign = if (mode == 10 || mode == 12) Paint.Align.CENTER else if (isHorizontal) Paint.Align.RIGHT else Paint.Align.CENTER

        val newKpsBox = CounterBoxView(context).apply {
            layoutParams = FrameLayout.LayoutParams(1, keyH)
            formatWithComma = false
            configureLayout(
                label = context.getString(R.string.kps_label),
                showLabelText = true,
                horizontal = isHorizontal,
                paddingLeftPx = if (isHorizontal) dpFloat(8f) else 0f,
                paddingRightPx = if (isHorizontal) dpFloat(12f) else 0f,
                align = kpsAlign
            )
            setCount(initialKps)
        }

        val newTotalBox = CounterBoxView(context).apply {
            layoutParams = FrameLayout.LayoutParams(1, keyH)
            formatWithComma = true
            configureLayout(
                label = context.getString(R.string.total_label),
                showLabelText = !is4K,
                horizontal = isHorizontal,
                paddingLeftPx = if (isHorizontal) dpFloat(12f) else 0f,
                paddingRightPx = if (isHorizontal) dpFloat(8f) else 0f,
                align = counterAlign
            )
            setCount(initialTotal)
        }

        kpsBox = newKpsBox
        totalBox = newTotalBox

        workspace.addView(newKpsBox)
        workspace.addView(newTotalBox)

        lastAppliedSpacingDp = -1
        lastAppliedLimitDp = -1
        lastAppliedRainEnabled = null
        trailBoundsDirty = true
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
        val borderPx = dpFloat(settings.borderWidthDp.toFloat())
        val radiusPx = dpFloat(settings.cornerRadiusDp.toFloat())
        val limitPx = dpInt(settings.trailLimitDp)

        val typeface = buildTypeface(settings.textBold, settings.textItalic)
        val labelPx = spToPx(settings.textSizeSp)
        val keyCounterPx = spToPx(settings.textSizeSp * 0.65f)

        for (i in 0 until keyMode) {
            val keyCap = keyContainers[i] ?: continue
            val keyColors = settings.colorsFor("key_$i")
            val label = if (inputSource == KeyViewerPreferences.INPUT_KEYBOARD) {
                KeyNameFormatter.abbreviate(KeyViewerPreferences.getMappedKeyName(pref, keyMode, i))
            } else {
                (i + 1).toString()
            }
            keyCap.configureStyle(
                label = label,
                typeface = typeface,
                underline = settings.textUnderline,
                labelSizePx = labelPx,
                counterSizePx = keyCounterPx,
                showKeyCounter = settings.showKeyCounters,
                bgNormal = ThemeColorSet.parseOrDefault(keyColors.bgNormal, Color.BLACK),
                bgPressed = ThemeColorSet.parseOrDefault(keyColors.bgPressed, Color.WHITE),
                borderNormal = ThemeColorSet.parseOrDefault(keyColors.borderNormal, Color.WHITE),
                borderPressed = ThemeColorSet.parseOrDefault(keyColors.borderPressed, Color.WHITE),
                textNormal = ThemeColorSet.parseOrDefault(keyColors.textNormal, Color.WHITE),
                textPressed = ThemeColorSet.parseOrDefault(keyColors.textPressed, Color.BLACK),
                strokePx = borderPx,
                radiusPx = radiusPx
            )
        }

        var layoutDirty = forceLayout
        if (forceLayout || lastAppliedSpacingDp != settings.keySpacingDp) {
            lastAppliedSpacingDp = settings.keySpacingDp
            LayoutEngine.applyLayout(
                workspace,
                keyContainers,
                keyW,
                keyH,
                spacingPx,
                kpsBox,
                totalBox,
                keyMode
            )
            trailBoundsDirty = true
            layoutDirty = true
        }

        val kpsColors = settings.colorsFor("kps")
        val totalColors = settings.colorsFor("total")
        val counterSp = if (keyMode == 10 || keyMode == 12) settings.textSizeSp * 0.7f else settings.textSizeSp
        val counterPx = spToPx(counterSp)

        kpsBox?.configureStyle(
            typeface = typeface,
            underline = settings.textUnderline,
            textSizePx = counterPx,
            bgColor = ThemeColorSet.parseOrDefault(kpsColors.bgNormal, Color.BLACK),
            borderColor = ThemeColorSet.parseOrDefault(kpsColors.borderNormal, Color.WHITE),
            textColor = ThemeColorSet.parseOrDefault(kpsColors.textNormal, Color.WHITE),
            strokePx = borderPx,
            radiusPx = radiusPx
        )
        totalBox?.configureStyle(
            typeface = typeface,
            underline = settings.textUnderline,
            textSizePx = counterPx,
            bgColor = ThemeColorSet.parseOrDefault(totalColors.bgNormal, Color.BLACK),
            borderColor = ThemeColorSet.parseOrDefault(totalColors.borderNormal, Color.WHITE),
            textColor = ThemeColorSet.parseOrDefault(totalColors.textNormal, Color.WHITE),
            strokePx = borderPx,
            radiusPx = radiusPx
        )

        val trailLp = trailView.layoutParams
        if (forceLayout || lastAppliedLimitDp != settings.trailLimitDp || trailLp.height != limitPx) {
            lastAppliedLimitDp = settings.trailLimitDp
            trailLp.height = limitPx
            trailView.layoutParams = trailLp
            layoutDirty = true
        }

        if (lastAppliedRainEnabled != settings.keyRainEnabled) {
            lastAppliedRainEnabled = settings.keyRainEnabled
            trailView.visibility = if (settings.keyRainEnabled) View.VISIBLE else View.GONE
            layoutDirty = true
        }

        val basic = settings.basicColors
        val isAdvanced = settings.colorMode == ThemeColorStore.ADVANCED
        val perKeyColors = if (isAdvanced) Array(keyMode) { settings.colorsFor("key_$it") } else null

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

        if (layoutDirty) {
            rootView.requestLayout()
        }
    }

    fun pressLane(lane: Int, pressTimeMs: Long, newKeyCount: Int? = null) {
        val keyCap = keyContainers.getOrNull(lane) ?: return
        activeTrails.getOrNull(lane)?.let { existing ->
            trailView.releaseTrail(existing, pressTimeMs)
        }
        if (trailBoundsDirty) {
            val laidOut = LayoutEngine.fillTrailBounds(keyMode, keyContainers, cachedTrailX, cachedTrailW)
            if (laidOut) {
                trailBoundsDirty = false
            }
        }
        if (lane in 0 until cachedTrailW.size && cachedTrailW[lane] > 0f) {
            activeTrails[lane] = trailView.addTrail(lane, cachedTrailX[lane], cachedTrailW[lane], pressTimeMs)
        }
        keyCap.setPressedState(true, newKeyCount)
    }

    fun releaseLane(lane: Int, releaseTimeMs: Long) {
        keyContainers.getOrNull(lane)?.setPressedState(false)
        val trail = activeTrails.getOrNull(lane)
        if (trail != null) {
            trailView.releaseTrail(trail, releaseTimeMs)
            activeTrails[lane] = null
        }
    }

    fun releaseAllVisuals(releaseTimeMs: Long) {
        for (i in keyContainers.indices) {
            keyContainers[i]?.setPressedState(false)
            activeTrails[i]?.let { trailView.releaseTrail(it, releaseTimeMs) }
            activeTrails[i] = null
        }
    }

    fun updateKeyCount(lane: Int, count: Int) {
        keyContainers.getOrNull(lane)?.setCount(count)
    }

    fun updateAllKeyCounts(counts: IntArray) {
        for (i in 0 until minOf(keyMode, counts.size)) {
            keyContainers[i]?.setCount(counts[i])
        }
    }

    fun updateKpsAndTotal(kps: Int, total: Int) {
        kpsBox?.setCount(kps)
        totalBox?.setCount(total)
    }

    fun release() {
        trailView.releaseResources()
        workspace.removeAllViews()
        keyContainers = emptyArray()
        activeTrails = emptyArray()
        kpsBox = null
        totalBox = null
        trailBoundsDirty = true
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
        cachedTypefaces[style]?.let { return it }
        return Typeface.create(baseFont(), style).also { cachedTypefaces[style] = it }
    }

    private fun dpInt(dp: Int): Int = (dp * context.resources.displayMetrics.density).toInt()
    private fun dpFloat(dp: Float): Float = dp * context.resources.displayMetrics.density
    private fun spToPx(sp: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics)
}
