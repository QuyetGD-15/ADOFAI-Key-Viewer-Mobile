package com.quyetgd.keyvieweroverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup

class KeyTrailView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    class Trail {
        var laneIndex: Int = -1
        var x: Float = 0f
        var width: Float = 0f
        var timePressed: Long = 0L
        var timeReleased: Long = 0L
        var isActive: Boolean = false

        fun reset(lane: Int, startX: Float, w: Float, pressTime: Long) {
            this.laneIndex = lane
            this.x = startX
            this.width = w
            this.timePressed = pressTime
            this.timeReleased = 0L
            this.isActive = true
        }
    }

    override fun hasOverlappingRendering(): Boolean = false

    private val MAX_TRAILS = 150
    private val trailPool = Array(MAX_TRAILS) { Trail() }
    private var advancedTrailColors: IntArray? = null
    private var advancedShadowColors: IntArray? = null

    private val trailPaintRow1 = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val shadowPaintRow1 = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val fadePaintRow1 = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val trailPaintRow2 = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val shadowPaintRow2 = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val fadePaintRow2 = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }

    private var isGlobalShadowEnabled = true
    private var isPerformanceShadow = false
    private var edgeFadeRain = false
    private val GLOW_SPREAD = 12f

    // ShadowLayer cache per row (row 0 / row 1)
    private val shadowCacheValid = BooleanArray(2)
    private val shadowCacheKey = LongArray(2)
    private var fakeShadowColor1 = Color.TRANSPARENT
    private var fakeShadowColor2 = Color.TRANSPARENT

    // Cached fade LinearGradients per lane/row so onDraw is zero-allocation.
    private val cachedFadeShaders = arrayOfNulls<LinearGradient>(16)
    private val cachedFadeColors = IntArray(16)
    private var cachedFadeTopY = Float.NaN
    private var cachedFadeEnd = Float.NaN

    // Row 1 & Row 2 fallback colors
    private var rainColor1 = Color.WHITE
    private var rainShadowColor1 = Color.CYAN
    private var rainColor2 = Color.parseColor(ThemeColorStore.DEFAULT_TRAIL_2)
    private var rainShadowColor2 = Color.parseColor(ThemeColorStore.DEFAULT_SHADOW_2)

    private val baseSpeedPerMs = 1.5f
    var trailSpeed: Float = 1.0f
    var trailLimit: Float = 1.0f
    private var edgeFadePx = 40f

    @Volatile private var activeTrailCount = 0
    private var isRendering = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (activeTrailCount > 0 && isShown) {
                invalidate()
                Choreographer.getInstance().postFrameCallback(this)
            } else {
                isRendering = false
                if (!isShown) {
                    clearTrails()
                }
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        post {
            var currentParent = parent as? ViewGroup
            while (currentParent != null) {
                currentParent.clipChildren = false
                currentParent.clipToPadding = false
                currentParent = currentParent.parent as? ViewGroup
            }
        }
    }

    override fun onDetachedFromWindow() {
        stopRendering()
        super.onDetachedFromWindow()
    }

    fun releaseResources() {
        stopRendering()
        advancedTrailColors = null
        advancedShadowColors = null
        cachedFadeShaders.fill(null)
    }

    private fun clearTrails() {
        activeTrailCount = 0
        for (i in trailPool.indices) {
            val trail = trailPool[i]
            if (trail.isActive) {
                trail.isActive = false
                trail.timeReleased = 0L
                trailPool[i] = Trail()
            }
        }
    }

    private fun stopRendering() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        isRendering = false
        clearTrails()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipRect(-200f, 0f, width.toFloat() + 200f, height.toFloat())

        val currentTimeMs = SystemClock.uptimeMillis()
        val actualSpeedPerMs = baseSpeedPerMs * trailSpeed
        val screenHeight = height.toFloat()
        val perLaneTrail = advancedTrailColors
        val perLaneShadow = advancedShadowColors

        // PASS 1: Row 1 (lanes 0..7)
        for (i in 0 until MAX_TRAILS) {
            val trail = trailPool[i]
            if (!trail.isActive || trail.laneIndex >= 8) continue
            drawTrailForRow(
                canvas = canvas,
                trail = trail,
                row = 0,
                trailPaint = trailPaintRow1,
                fadePaint = fadePaintRow1,
                perfShadowPaint = shadowPaintRow1,
                fallbackTrail = rainColor1,
                fallbackShadow = rainShadowColor1,
                perLaneTrail = perLaneTrail,
                perLaneShadow = perLaneShadow,
                currentTimeMs = currentTimeMs,
                actualSpeedPerMs = actualSpeedPerMs,
                screenHeight = screenHeight
            )
        }

        // PASS 2: Row 2 (lanes 8..15, drawn on top)
        for (i in 0 until MAX_TRAILS) {
            val trail = trailPool[i]
            if (!trail.isActive || trail.laneIndex < 8) continue
            drawTrailForRow(
                canvas = canvas,
                trail = trail,
                row = 1,
                trailPaint = trailPaintRow2,
                fadePaint = fadePaintRow2,
                perfShadowPaint = shadowPaintRow2,
                fallbackTrail = rainColor2,
                fallbackShadow = rainShadowColor2,
                perLaneTrail = perLaneTrail,
                perLaneShadow = perLaneShadow,
                currentTimeMs = currentTimeMs,
                actualSpeedPerMs = actualSpeedPerMs,
                screenHeight = screenHeight
            )
        }

        canvas.restore()
    }

    private fun drawTrailForRow(
        canvas: Canvas,
        trail: Trail,
        row: Int,
        trailPaint: Paint,
        fadePaint: Paint,
        perfShadowPaint: Paint,
        fallbackTrail: Int,
        fallbackShadow: Int,
        perLaneTrail: IntArray?,
        perLaneShadow: IntArray?,
        currentTimeMs: Long,
        actualSpeedPerMs: Float,
        screenHeight: Float
    ) {
        val lane = trail.laneIndex
        val trailColor = if (perLaneTrail != null && lane in perLaneTrail.indices) {
            perLaneTrail[lane]
        } else {
            fallbackTrail
        }
        if (trailPaint.color != trailColor) {
            trailPaint.color = trailColor
        }

        val laneShadow = if (perLaneShadow != null && lane in perLaneShadow.indices) {
            perLaneShadow[lane]
        } else {
            fallbackShadow
        }
        val laneShadowAlpha = Color.alpha(laneShadow)
        val laneHasShadow = isGlobalShadowEnabled && laneShadowAlpha > 0

        val activePerfShadow = if (laneHasShadow && isPerformanceShadow) {
            val glowAlpha = (laneShadowAlpha * 0.4f).toInt().coerceIn(1, 255)
            val fakeColor = Color.argb(glowAlpha, Color.red(laneShadow), Color.green(laneShadow), Color.blue(laneShadow))
            if (row == 0) {
                if (fakeShadowColor1 != fakeColor) {
                    fakeShadowColor1 = fakeColor
                    perfShadowPaint.color = fakeColor
                }
            } else {
                if (fakeShadowColor2 != fakeColor) {
                    fakeShadowColor2 = fakeColor
                    perfShadowPaint.color = fakeColor
                }
            }
            perfShadowPaint
        } else {
            null
        }

        configureLanePaint(trailPaint, laneShadow, laneHasShadow, row)
        drawSingleTrail(canvas, trail, trailPaint, fadePaint, activePerfShadow, currentTimeMs, actualSpeedPerMs, screenHeight)
    }

    private fun configureLanePaint(paint: Paint, shadowColor: Int, laneHasShadow: Boolean, row: Int) {
        val useLayer = laneHasShadow && !isPerformanceShadow
        val key = if (useLayer) (shadowColor.toLong() shl 1) or 1L else 0L
        if (shadowCacheValid[row] && shadowCacheKey[row] == key) return

        if (useLayer) {
            paint.setShadowLayer(
                20f,
                0f,
                0f,
                Color.argb(
                    (Color.alpha(shadowColor) * 0.7f).toInt(),
                    Color.red(shadowColor),
                    Color.green(shadowColor),
                    Color.blue(shadowColor)
                )
            )
        } else {
            paint.clearShadowLayer()
        }
        shadowCacheKey[row] = key
        shadowCacheValid[row] = true
    }

    private fun drawSingleTrail(
        canvas: Canvas,
        trail: Trail,
        paint: Paint,
        fadePaint: Paint,
        shadowPaint: Paint?,
        currentTimeMs: Long,
        actualSpeedPerMs: Float,
        screenHeight: Float
    ) {
        val timeSincePressed = currentTimeMs - trail.timePressed
        val bottomY = if (trail.timeReleased == 0L) {
            screenHeight
        } else {
            val timeSinceReleased = currentTimeMs - trail.timeReleased
            screenHeight - (timeSinceReleased * actualSpeedPerMs)
        }

        val topY = screenHeight - (timeSincePressed * actualSpeedPerMs)
        if (bottomY <= 0f) {
            if (trail.isActive) {
                trail.isActive = false
                activeTrailCount--
            }
            return
        }

        val visibleTop = topY.coerceAtLeast(0f)
        val visibleBottom = bottomY.coerceAtMost(screenHeight)
        if (visibleBottom <= visibleTop) return

        if (shadowPaint != null) {
            canvas.drawRect(
                trail.x - GLOW_SPREAD,
                visibleTop - GLOW_SPREAD,
                trail.x + trail.width + GLOW_SPREAD,
                visibleBottom + GLOW_SPREAD,
                shadowPaint
            )
        }

        if (!edgeFadeRain || !edgeFadePx.isFinite() || edgeFadePx <= 0f) {
            canvas.drawRect(trail.x, visibleTop, trail.x + trail.width, visibleBottom, paint)
            return
        }

        val trackHeight = trailLimit.takeIf { it.isFinite() && it > 0f } ?: 1f
        val fadePx = edgeFadePx.coerceIn(0f, trackHeight)
        if (fadePx <= 0f) {
            canvas.drawRect(trail.x, visibleTop, trail.x + trail.width, visibleBottom, paint)
            return
        }

        val fadeStartDistance = trackHeight - fadePx
        val zeroAlphaY = screenHeight - trackHeight
        val fullAlphaY = screenHeight - fadeStartDistance
        val fadeTopY = minOf(zeroAlphaY, fullAlphaY)
        val fadeBottomY = maxOf(zeroAlphaY, fullAlphaY)
        val fadeEnd = fadeBottomY.coerceAtLeast(fadeTopY + 0.001f)

        val solidTop = maxOf(visibleTop, fadeBottomY - 0.5f)
        if (visibleBottom > solidTop) {
            canvas.drawRect(trail.x, solidTop, trail.x + trail.width, visibleBottom, paint)
        }

        val fadeDrawTop = maxOf(visibleTop, fadeTopY)
        val fadeDrawBottom = minOf(visibleBottom, fadeBottomY + 0.5f)
        if (fadeDrawBottom > fadeDrawTop) {
            val shader = getOrCreateFadeShader(trail.laneIndex, paint.color, fadeTopY, fadeEnd)
            fadePaint.shader = shader
            canvas.drawRect(trail.x, fadeDrawTop, trail.x + trail.width, fadeDrawBottom, fadePaint)
            fadePaint.shader = null
        }
    }

    private fun getOrCreateFadeShader(
        laneIndex: Int,
        baseColor: Int,
        fadeTopY: Float,
        fadeEnd: Float
    ): LinearGradient {
        if (cachedFadeTopY != fadeTopY || cachedFadeEnd != fadeEnd) {
            cachedFadeTopY = fadeTopY
            cachedFadeEnd = fadeEnd
            cachedFadeShaders.fill(null)
        }
        val slot = laneIndex.coerceIn(0, cachedFadeShaders.lastIndex)
        val existing = cachedFadeShaders[slot]
        if (existing != null && cachedFadeColors[slot] == baseColor) {
            return existing
        }
        val transparent = Color.argb(0, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
        val opaque = Color.argb(Color.alpha(baseColor), Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
        val gradient = LinearGradient(0f, fadeTopY, 0f, fadeEnd, transparent, opaque, Shader.TileMode.CLAMP)
        cachedFadeColors[slot] = baseColor
        cachedFadeShaders[slot] = gradient
        return gradient
    }

    fun setShadowConfig(enableShadow: Boolean, performanceShadow: Boolean) {
        this.isGlobalShadowEnabled = enableShadow
        this.isPerformanceShadow = performanceShadow
        shadowCacheValid.fill(false)
        invalidate()
    }

    fun setEdgeFadeRain(enabled: Boolean) {
        edgeFadeRain = enabled
        invalidate()
    }

    fun setEdgeFadePixels(value: Float) {
        edgeFadePx = if (value.isFinite()) value.coerceIn(0f, 2000f) else 0f
        invalidate()
    }

    fun setThemeColors(color: Int, shadowColor: Int) {
        this.rainColor1 = color
        this.rainShadowColor1 = shadowColor
        trailPaintRow1.color = color
        shadowCacheValid[0] = false
        invalidate()
    }

    fun setAdvancedColors(colors: Array<ThemeColorSet>?) {
        advancedTrailColors = colors?.let { arr ->
            IntArray(arr.size) { i -> ThemeColorSet.parseOrDefault(arr[i].trail, Color.WHITE) }
        }
        advancedShadowColors = colors?.let { arr ->
            IntArray(arr.size) { i -> ThemeColorSet.parseOrDefault(arr[i].shadow, Color.TRANSPARENT) }
        }
        shadowCacheValid.fill(false)
        cachedFadeShaders.fill(null)
        invalidate()
    }

    fun setRow2ThemeColors(color: Int, shadowColor: Int) {
        this.rainColor2 = color
        this.rainShadowColor2 = shadowColor
        trailPaintRow2.color = color
        shadowCacheValid[1] = false
        invalidate()
    }

    fun addTrail(laneIndex: Int, x: Float, width: Float, pressTime: Long): Trail? {
        if (!isAttachedToWindow || !isShown) return null

        var target: Trail? = null
        for (i in 0 until MAX_TRAILS) {
            if (!trailPool[i].isActive) {
                target = trailPool[i]
                break
            }
        }
        if (target == null) {
            // Pool saturated: recycle the oldest already-released trail rather than dropping input.
            var oldestTime = Long.MAX_VALUE
            for (i in 0 until MAX_TRAILS) {
                val t = trailPool[i]
                if (t.timeReleased > 0L && t.timeReleased < oldestTime) {
                    oldestTime = t.timeReleased
                    target = t
                }
            }
            if (target == null) return null
            activeTrailCount--
        }

        target.reset(laneIndex, x, width, pressTime)
        activeTrailCount++
        if (!isRendering) {
            isRendering = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
        return target
    }

    fun releaseTrail(trail: Trail?, releaseTime: Long) {
        if (trail != null && trail.isActive && trail.timeReleased == 0L) {
            trail.timeReleased = releaseTime
        }
    }

    fun releaseAll() {
        val releaseTime = SystemClock.uptimeMillis()
        for (i in 0 until MAX_TRAILS) {
            if (trailPool[i].isActive && trailPool[i].timeReleased == 0L) {
                trailPool[i].timeReleased = releaseTime
            }
        }
    }

    fun setParameters(speed: Float, limit: Float) {
        this.trailSpeed = speed
        this.trailLimit = limit
        cachedFadeShaders.fill(null)
        invalidate()
    }
}
