package com.quyetgd.keyvieweroverlay

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.KeyViewerSettings
import com.quyetgd.keyvieweroverlay.overlay.KeyViewerRenderer

/**
 * Read-only scaled preview powered by the exact same KeyViewerRenderer used by OverlayService.
 */
class ThemePreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    private val pref = KeyViewerPreferences.prefs(context)
    private val overlayRoot = LayoutInflater.from(context).inflate(R.layout.overlay_view, this, false).apply {
        pivotX = 0f
        pivotY = 0f
    }
    private val renderer = KeyViewerRenderer(
        context = context,
        rootView = overlayRoot,
        trailView = overlayRoot.findViewById(R.id.keyTrailView),
        workspace = overlayRoot.findViewById(R.id.keysWorkspace)
    )

    private val keyCounts = IntArray(16) { it * 7 }
    private var activeKey = -1
    private var currentSettings: KeyViewerSettings = KeyViewerPreferences.readSettings(pref)
    private var currentInputSource: String = KeyViewerPreferences.getInputSource(pref)

    var autoPreview = true
        set(value) {
            field = value
            if (value) scheduleNext() else {
                removeCallbacks(previewStep)
                removeCallbacks(releasePreviewTrail)
                releaseCurrent()
            }
        }

    private val releasePreviewTrail = Runnable { releaseCurrent() }

    private val previewStep = object : Runnable {
        override fun run() {
            if (!autoPreview || !isAttachedToWindow || renderer.keyContainers.isEmpty()) return
            releaseCurrent()
            activeKey = (activeKey + 1) % renderer.keyMode
            press(activeKey)
            removeCallbacks(releasePreviewTrail)
            postDelayed(releasePreviewTrail, 230L)
            postDelayed(this, 650L)
        }
    }

    init {
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = true
        clipToPadding = true
        addView(overlayRoot)
        rebuild(currentSettings)
    }

    fun applySettings(settings: KeyViewerSettings) {
        val modeChanged = renderer.keyMode != settings.keyMode || renderer.keyContainers.isEmpty()
        val rebuildNeeded = modeChanged ||
            currentSettings.keySpacingDp != settings.keySpacingDp ||
            currentSettings.trailLimitDp != settings.trailLimitDp
        currentSettings = settings.copyDeep()
        currentInputSource = KeyViewerPreferences.getInputSource(pref)
        if (modeChanged) {
            rebuild(currentSettings)
        } else {
            renderer.applySettings(currentSettings, currentInputSource, pref, forceLayout = rebuildNeeded)
            if (rebuildNeeded) requestLayout()
        }
    }

    private fun rebuild(settings: KeyViewerSettings) {
        removeCallbacks(previewStep)
        removeCallbacks(releasePreviewTrail)
        releaseCurrent()
        renderer.rebuild(
            mode = settings.keyMode,
            settings = settings,
            inputSource = currentInputSource,
            pref = pref,
            initialKeyCounts = keyCounts,
            initialKps = 12,
            initialTotal = 128
        )
        requestLayout()
        if (autoPreview && isAttachedToWindow) scheduleNext()
    }

    private fun press(lane: Int) {
        if (lane !in 0 until renderer.keyMode) return
        keyCounts[lane]++
        renderer.pressLane(lane, SystemClock.uptimeMillis(), keyCounts[lane])
    }

    private fun releaseCurrent() {
        if (activeKey >= 0) {
            renderer.releaseLane(activeKey, SystemClock.uptimeMillis())
        }
    }

    private fun scheduleNext() {
        removeCallbacks(previewStep)
        postDelayed(previewStep, 250L)
    }

    override fun onDetachedFromWindow() {
        releaseResources()
        super.onDetachedFromWindow()
    }

    fun releaseResources() {
        removeCallbacks(previewStep)
        removeCallbacks(releasePreviewTrail)
        releaseCurrent()
        renderer.release()
        activeKey = -1
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec))
        overlayRoot.measure(
            MeasureSpec.makeMeasureSpec(renderer.naturalWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(renderer.naturalHeight, MeasureSpec.EXACTLY)
        )
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val natW = renderer.naturalWidth
        val natH = renderer.naturalHeight
        overlayRoot.layout(0, 0, natW, natH)
        val pad = dp(8)
        val scale = minOf(
            (width - pad).coerceAtLeast(1).toFloat() / natW,
            (height - pad).coerceAtLeast(1).toFloat() / natH
        ).coerceAtLeast(0.05f)
        overlayRoot.scaleX = scale
        overlayRoot.scaleY = scale
        overlayRoot.translationX = (width - natW * scale) / 2f
        overlayRoot.translationY = (height - natH * scale) / 2f
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
