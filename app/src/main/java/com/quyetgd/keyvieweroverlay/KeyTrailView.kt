package com.quyetgd.keyvieweroverlay

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.util.AttributeSet
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import kotlin.math.roundToInt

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

    private companion object {
        const val MAX_TRAILS = 150
        const val MAX_LANES = 16
        const val GLOW_SPREAD = 12f
        const val GLOW_BLUR_RADIUS = 20f
        const val GLOW_PAD = 24
        const val GLOW_CORE = 48
        const val GLOW_BMP_SIZE = GLOW_CORE + GLOW_PAD * 2
        const val GLOW_CAP = 44
        const val BASE_SPEED_PER_MS = 1.5f
    }

    private val trailPool = Array(MAX_TRAILS) { Trail() }
    private val freeIndices = IntArray(MAX_TRAILS) { MAX_TRAILS - 1 - it }
    private var freeCount = MAX_TRAILS

    private val row1Active = IntArray(MAX_TRAILS)
    private var row1Count = 0
    private val row2Active = IntArray(MAX_TRAILS)
    private var row2Count = 0

    // Per-frame scratch geometry arrays (zero allocation in onDraw)
    private val tmpTop = FloatArray(MAX_TRAILS)
    private val tmpBottom = FloatArray(MAX_TRAILS)

    private var advancedTrailColors: IntArray? = null
    private var advancedShadowColors: IntArray? = null

    private val laneTrailColors = IntArray(MAX_LANES) { Color.WHITE }
    private val laneShadowColors = IntArray(MAX_LANES) { Color.BLACK }
    private val lanePerfShadowColors = IntArray(MAX_LANES)
    private val laneGlowBitmaps = arrayOfNulls<Bitmap>(MAX_LANES)
    private val glowBitmapCache = HashMap<Int, Bitmap>(4)
    private var glowBitmapsDirty = true

    private val trailPaint = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val shadowPaint = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val fadePaint = Paint().apply { style = Paint.Style.FILL; isAntiAlias = true }
    private val glowBitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val glowSrcRect = Rect()
    private val glowDstRect = RectF()

    private var isGlobalShadowEnabled = true
    private var isPerformanceShadow = false
    private var edgeFadeRain = false

    // Cached fade LinearGradients per lane/row so onDraw is zero-allocation.
    private val cachedFadeShaders = arrayOfNulls<LinearGradient>(MAX_LANES)
    private val cachedFadeColors = IntArray(MAX_LANES)
    private var cachedFadeTopY = Float.NaN
    private var cachedFadeEnd = Float.NaN

    // Row 1 & Row 2 fallback colors
    private var rainColor1 = Color.WHITE
    private var rainShadowColor1 = Color.CYAN
    private var rainColor2 = Color.parseColor(ThemeColorStore.DEFAULT_TRAIL_2)
    private var rainShadowColor2 = Color.parseColor(ThemeColorStore.DEFAULT_SHADOW_2)

    var trailSpeed: Float = 1.0f
    var trailLimit: Float = 1.0f
    private var edgeFadePx = 40f

    @Volatile private var activeTrailCount = 0
    private var isRendering = false
    private val choreographer: Choreographer by lazy { Choreographer.getInstance() }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (activeTrailCount > 0 && isShown) {
                invalidate()
                choreographer.postFrameCallback(this)
            } else {
                isRendering = false
                if (!isShown) {
                    clearTrails()
                }
            }
        }
    }

    init {
        rebuildLaneColorCache()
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
        recycleGlowBitmaps()
    }

    private fun clearTrails() {
        for (i in 0 until row1Count) {
            val poolIdx = row1Active[i]
            val t = trailPool[poolIdx]
            t.isActive = false
            t.timeReleased = 0L
            freeIndices[freeCount++] = poolIdx
        }
        row1Count = 0
        for (i in 0 until row2Count) {
            val poolIdx = row2Active[i]
            val t = trailPool[poolIdx]
            t.isActive = false
            t.timeReleased = 0L
            freeIndices[freeCount++] = poolIdx
        }
        row2Count = 0
        activeTrailCount = 0
    }

    private fun stopRendering() {
        choreographer.removeFrameCallback(frameCallback)
        isRendering = false
        clearTrails()
    }

    override fun onDraw(canvas: Canvas) {
        if (row1Count == 0 && row2Count == 0) return

        canvas.save()
        canvas.clipRect(-200f, 0f, width.toFloat() + 200f, height.toFloat())

        val currentTimeMs = SystemClock.uptimeMillis()
        val actualSpeedPerMs = BASE_SPEED_PER_MS * trailSpeed
        val screenHeight = height.toFloat()

        if (isGlobalShadowEnabled && !isPerformanceShadow && glowBitmapsDirty) {
            ensureGlowBitmaps()
        }

        // Compute fade bounds once per frame if edgeFadeRain is active.
        var useFade = false
        var fadeTopY = 0f
        var fadeBottomY = 0f
        var fadeEnd = 0f
        if (edgeFadeRain && edgeFadePx.isFinite() && edgeFadePx > 0f) {
            val trackHeight = trailLimit.takeIf { it.isFinite() && it > 0f } ?: 1f
            val fadePx = edgeFadePx.coerceIn(0f, trackHeight)
            if (fadePx > 0f) {
                useFade = true
                val fadeStartDistance = trackHeight - fadePx
                val zeroAlphaY = screenHeight - trackHeight
                val fullAlphaY = screenHeight - fadeStartDistance
                fadeTopY = minOf(zeroAlphaY, fullAlphaY)
                fadeBottomY = maxOf(zeroAlphaY, fullAlphaY)
                fadeEnd = fadeBottomY.coerceAtLeast(fadeTopY + 0.001f)
            }
        }

        // PASS 1: Row 1 (lanes 0..7)
        if (row1Count > 0) {
            row1Count = drawRowPass(
                canvas = canvas,
                activeIndices = row1Active,
                activeCount = row1Count,
                currentTimeMs = currentTimeMs,
                actualSpeedPerMs = actualSpeedPerMs,
                screenHeight = screenHeight,
                useFade = useFade,
                fadeTopY = fadeTopY,
                fadeBottomY = fadeBottomY,
                fadeEnd = fadeEnd
            )
        }

        // PASS 2: Row 2 (lanes 8..15, drawn on top)
        if (row2Count > 0) {
            row2Count = drawRowPass(
                canvas = canvas,
                activeIndices = row2Active,
                activeCount = row2Count,
                currentTimeMs = currentTimeMs,
                actualSpeedPerMs = actualSpeedPerMs,
                screenHeight = screenHeight,
                useFade = useFade,
                fadeTopY = fadeTopY,
                fadeBottomY = fadeBottomY,
                fadeEnd = fadeEnd
            )
        }

        activeTrailCount = row1Count + row2Count
        if (activeTrailCount == 0 && isRendering) {
            isRendering = false
            choreographer.removeFrameCallback(frameCallback)
        }

        canvas.restore()
    }

    private fun drawRowPass(
        canvas: Canvas,
        activeIndices: IntArray,
        activeCount: Int,
        currentTimeMs: Long,
        actualSpeedPerMs: Float,
        screenHeight: Float,
        useFade: Boolean,
        fadeTopY: Float,
        fadeBottomY: Float,
        fadeEnd: Float
    ): Int {
        var count = activeCount
        var drawCount = 0
        var i = 0
        while (i < count) {
            val poolIdx = activeIndices[i]
            val trail = trailPool[poolIdx]
            val bottomY = if (trail.timeReleased == 0L) {
                screenHeight
            } else {
                screenHeight - ((currentTimeMs - trail.timeReleased) * actualSpeedPerMs)
            }
            if (!trail.isActive || bottomY <= 0f) {
                trail.isActive = false
                trail.timeReleased = 0L
                activeIndices[i] = activeIndices[--count]
                freeIndices[freeCount++] = poolIdx
                continue
            }
            val topY = screenHeight - ((currentTimeMs - trail.timePressed) * actualSpeedPerMs)
            val visTop = topY.coerceAtLeast(0f)
            val visBottom = bottomY.coerceAtMost(screenHeight)
            tmpTop[i] = visTop
            tmpBottom[i] = visBottom
            if (visBottom > visTop) {
                drawCount++
            }
            i++
        }
        if (drawCount == 0) return count

        // Sub-pass A: Shadows for this row (batched together before bodies)
        if (isGlobalShadowEnabled) {
            for (idx in 0 until count) {
                val visTop = tmpTop[idx]
                val visBottom = tmpBottom[idx]
                if (visBottom <= visTop) continue

                val trail = trailPool[activeIndices[idx]]
                val lane = trail.laneIndex.coerceIn(0, MAX_LANES - 1)
                if (isPerformanceShadow) {
                    val perfColor = lanePerfShadowColors[lane]
                    if (perfColor != 0) {
                        if (shadowPaint.color != perfColor) shadowPaint.color = perfColor
                        canvas.drawRect(
                            trail.x - GLOW_SPREAD,
                            visTop - GLOW_SPREAD,
                            trail.x + trail.width + GLOW_SPREAD,
                            visBottom + GLOW_SPREAD,
                            shadowPaint
                        )
                    }
                } else {
                    val glowBmp = laneGlowBitmaps[lane]
                    if (glowBmp != null && !glowBmp.isRecycled) {
                        val shadowTop = if (useFade) maxOf(visTop, fadeBottomY - 0.5f) else visTop
                        if (visBottom > shadowTop) {
                            val trailAlpha = Color.alpha(laneTrailColors[lane])
                            drawNinePatchGlow(
                                canvas = canvas,
                                bmp = glowBmp,
                                left = trail.x,
                                top = shadowTop,
                                right = trail.x + trail.width,
                                bottom = visBottom,
                                centerOpaque = !useFade && trailAlpha == 255
                            )
                        }
                    }
                }
            }
        }

        // Sub-pass B: Trail bodies (and optional top edge fade)
        for (idx in 0 until count) {
            val visTop = tmpTop[idx]
            val visBottom = tmpBottom[idx]
            if (visBottom <= visTop) continue

            val trail = trailPool[activeIndices[idx]]
            val lane = trail.laneIndex.coerceIn(0, MAX_LANES - 1)
            val trailColor = laneTrailColors[lane]
            if (Color.alpha(trailColor) == 0) continue

            if (trailPaint.color != trailColor) {
                trailPaint.color = trailColor
            }

            if (!useFade) {
                canvas.drawRect(trail.x, visTop, trail.x + trail.width, visBottom, trailPaint)
            } else {
                val solidTop = maxOf(visTop, fadeBottomY - 0.5f)
                if (visBottom > solidTop) {
                    canvas.drawRect(trail.x, solidTop, trail.x + trail.width, visBottom, trailPaint)
                }

                val fadeDrawTop = maxOf(visTop, fadeTopY)
                val fadeDrawBottom = minOf(visBottom, fadeBottomY + 0.5f)
                if (fadeDrawBottom > fadeDrawTop) {
                    fadePaint.shader = getOrCreateFadeShader(lane, trailColor, fadeTopY, fadeEnd)
                    canvas.drawRect(trail.x, fadeDrawTop, trail.x + trail.width, fadeDrawBottom, fadePaint)
                }
            }
        }

        return count
    }

    private fun drawNinePatchGlow(
        canvas: Canvas,
        bmp: Bitmap,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        centerOpaque: Boolean
    ) {
        val pad = GLOW_PAD.toFloat()
        val dstL = left - pad
        val dstT = top - pad
        val dstR = right + pad
        val dstB = bottom + pad
        val dstW = dstR - dstL
        val dstH = dstB - dstT
        if (dstW <= 0f || dstH <= 0f) return

        val twoCap = GLOW_CAP * 2f
        val hasMidX = dstW > twoCap
        val hasMidY = dstH > twoCap
        val capX = if (hasMidX) GLOW_CAP.toFloat() else dstW * 0.5f
        val capY = if (hasMidY) GLOW_CAP.toFloat() else dstH * 0.5f
        val srcCapX = capX.roundToInt().coerceIn(1, GLOW_CAP)
        val srcCapY = capY.roundToInt().coerceIn(1, GLOW_CAP)

        val x0 = dstL
        val x1 = dstL + capX
        val x2 = if (hasMidX) dstR - capX else x1
        val x3 = dstR

        val y0 = dstT
        val y1 = dstT + capY
        val y2 = if (hasMidY) dstB - capY else y1
        val y3 = dstB

        val sx0 = 0
        val sx1 = srcCapX
        val sx2 = GLOW_BMP_SIZE - srcCapX
        val sx3 = GLOW_BMP_SIZE

        val sy0 = 0
        val sy1 = srcCapY
        val sy2 = GLOW_BMP_SIZE - srcCapY
        val sy3 = GLOW_BMP_SIZE

        // Top row: TL, (TC), TR
        drawSlice(canvas, bmp, sx0, sy0, sx1, sy1, x0, y0, x1, y1)
        if (hasMidX) drawSlice(canvas, bmp, sx1, sy0, sx2, sy1, x1, y0, x2, y1)
        drawSlice(canvas, bmp, sx2, sy0, sx3, sy1, x2, y0, x3, y1)

        // Middle row: ML, (MC), MR
        if (hasMidY) {
            drawSlice(canvas, bmp, sx0, sy1, sx1, sy2, x0, y1, x1, y2)
            if (hasMidX && !centerOpaque) {
                drawSlice(canvas, bmp, sx1, sy1, sx2, sy2, x1, y1, x2, y2)
            }
            drawSlice(canvas, bmp, sx2, sy1, sx3, sy2, x2, y1, x3, y2)
        }

        // Bottom row: BL, (BC), BR
        drawSlice(canvas, bmp, sx0, sy2, sx1, sy3, x0, y2, x1, y3)
        if (hasMidX) drawSlice(canvas, bmp, sx1, sy2, sx2, sy3, x1, y2, x2, y3)
        drawSlice(canvas, bmp, sx2, sy2, sx3, sy3, x2, y2, x3, y3)
    }

    private fun drawSlice(
        canvas: Canvas,
        bmp: Bitmap,
        sl: Int,
        st: Int,
        sr: Int,
        sb: Int,
        dl: Float,
        dt: Float,
        dr: Float,
        db: Float
    ) {
        if (sr <= sl || sb <= st || dr <= dl || db <= dt) return
        glowSrcRect.set(sl, st, sr, sb)
        glowDstRect.set(dl, dt, dr, db)
        canvas.drawBitmap(bmp, glowSrcRect, glowDstRect, glowBitmapPaint)
    }

    private fun rebuildLaneColorCache() {
        val perTrail = advancedTrailColors
        val perShadow = advancedShadowColors
        for (lane in 0 until MAX_LANES) {
            val fallbackTrail = if (lane < 8) rainColor1 else rainColor2
            val fallbackShadow = if (lane < 8) rainShadowColor1 else rainShadowColor2
            val tColor = if (perTrail != null && lane < perTrail.size) perTrail[lane] else fallbackTrail
            val sColor = if (perShadow != null && lane < perShadow.size) perShadow[lane] else fallbackShadow

            laneTrailColors[lane] = tColor
            laneShadowColors[lane] = sColor
            val alpha = Color.alpha(sColor)
            lanePerfShadowColors[lane] = if (alpha > 0) {
                val glowAlpha = (alpha * 0.4f).toInt().coerceIn(1, 255)
                Color.argb(glowAlpha, Color.red(sColor), Color.green(sColor), Color.blue(sColor))
            } else {
                0
            }
        }
        glowBitmapsDirty = true
    }

    private fun ensureGlowBitmaps() {
        glowBitmapsDirty = false
        if (!isGlobalShadowEnabled || isPerformanceShadow) {
            laneGlowBitmaps.fill(null)
            return
        }
        for (lane in 0 until MAX_LANES) {
            val rawShadow = laneShadowColors[lane]
            val alpha = Color.alpha(rawShadow)
            if (alpha <= 0) {
                laneGlowBitmaps[lane] = null
                continue
            }
            val bakedColor = Color.argb(
                (alpha * 0.7f).toInt().coerceIn(1, 255),
                Color.red(rawShadow),
                Color.green(rawShadow),
                Color.blue(rawShadow)
            )
            var bmp = glowBitmapCache[bakedColor]
            if (bmp == null || bmp.isRecycled) {
                bmp = createGlowBitmap(bakedColor)
                if (bmp != null) {
                    glowBitmapCache[bakedColor] = bmp
                }
            }
            laneGlowBitmaps[lane] = bmp
        }
    }

    private fun createGlowBitmap(shadowArgb: Int): Bitmap? {
        return try {
            val bmp = Bitmap.createBitmap(GLOW_BMP_SIZE, GLOW_BMP_SIZE, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = shadowArgb
                maskFilter = BlurMaskFilter(GLOW_BLUR_RADIUS, BlurMaskFilter.Blur.NORMAL)
            }
            c.drawRect(
                GLOW_PAD.toFloat(),
                GLOW_PAD.toFloat(),
                (GLOW_PAD + GLOW_CORE).toFloat(),
                (GLOW_PAD + GLOW_CORE).toFloat(),
                p
            )
            bmp.prepareToDraw()
            bmp
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun recycleGlowBitmaps() {
        laneGlowBitmaps.fill(null)
        for (bmp in glowBitmapCache.values) {
            if (!bmp.isRecycled) bmp.recycle()
        }
        glowBitmapCache.clear()
        glowBitmapsDirty = true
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
        if (isGlobalShadowEnabled == enableShadow && isPerformanceShadow == performanceShadow) return
        this.isGlobalShadowEnabled = enableShadow
        this.isPerformanceShadow = performanceShadow
        if (!enableShadow || performanceShadow) {
            recycleGlowBitmaps()
        } else {
            glowBitmapsDirty = true
        }
        invalidate()
    }

    fun setEdgeFadeRain(enabled: Boolean) {
        if (edgeFadeRain == enabled) return
        edgeFadeRain = enabled
        invalidate()
    }

    fun setEdgeFadePixels(value: Float) {
        val clamped = if (value.isFinite()) value.coerceIn(0f, 2000f) else 0f
        if (edgeFadePx == clamped) return
        edgeFadePx = clamped
        invalidate()
    }

    fun setThemeColors(color: Int, shadowColor: Int) {
        if (rainColor1 == color && rainShadowColor1 == shadowColor) return
        this.rainColor1 = color
        this.rainShadowColor1 = shadowColor
        rebuildLaneColorCache()
        invalidate()
    }

    fun setAdvancedColors(colors: Array<ThemeColorSet>?) {
        val nextTrail = colors?.let { arr ->
            IntArray(arr.size) { i -> ThemeColorSet.parseOrDefault(arr[i].trail, Color.WHITE) }
        }
        val nextShadow = colors?.let { arr ->
            IntArray(arr.size) { i -> ThemeColorSet.parseOrDefault(arr[i].shadow, Color.TRANSPARENT) }
        }
        if (nextTrail.contentEqualsOrNull(advancedTrailColors) &&
            nextShadow.contentEqualsOrNull(advancedShadowColors)
        ) {
            return
        }
        advancedTrailColors = nextTrail
        advancedShadowColors = nextShadow
        cachedFadeShaders.fill(null)
        rebuildLaneColorCache()
        invalidate()
    }

    fun setRow2ThemeColors(color: Int, shadowColor: Int) {
        if (rainColor2 == color && rainShadowColor2 == shadowColor) return
        this.rainColor2 = color
        this.rainShadowColor2 = shadowColor
        rebuildLaneColorCache()
        invalidate()
    }

    fun addTrail(laneIndex: Int, x: Float, width: Float, pressTime: Long): Trail? {
        if (!isAttachedToWindow || !isShown) return null

        val poolIdx: Int
        if (freeCount > 0) {
            poolIdx = freeIndices[--freeCount]
        } else {
            // Pool saturated: recycle the oldest already-released trail rather than dropping input.
            val recycled = recycleOldestReleasedTrail()
            if (recycled == -1) return null
            poolIdx = recycled
        }

        val target = trailPool[poolIdx]
        target.reset(laneIndex, x, width, pressTime)
        if (laneIndex < 8) {
            row1Active[row1Count++] = poolIdx
        } else {
            row2Active[row2Count++] = poolIdx
        }
        activeTrailCount = row1Count + row2Count

        if (!isRendering) {
            isRendering = true
            choreographer.postFrameCallback(frameCallback)
        }
        return target
    }

    private fun recycleOldestReleasedTrail(): Int {
        var oldestTime = Long.MAX_VALUE
        var oldestRow = 0
        var oldestPos = -1

        for (i in 0 until row1Count) {
            val t = trailPool[row1Active[i]]
            if (t.timeReleased > 0L && t.timeReleased < oldestTime) {
                oldestTime = t.timeReleased
                oldestRow = 1
                oldestPos = i
            }
        }
        for (i in 0 until row2Count) {
            val t = trailPool[row2Active[i]]
            if (t.timeReleased > 0L && t.timeReleased < oldestTime) {
                oldestTime = t.timeReleased
                oldestRow = 2
                oldestPos = i
            }
        }
        if (oldestPos == -1) return -1

        return if (oldestRow == 1) {
            val poolIdx = row1Active[oldestPos]
            row1Active[oldestPos] = row1Active[--row1Count]
            poolIdx
        } else {
            val poolIdx = row2Active[oldestPos]
            row2Active[oldestPos] = row2Active[--row2Count]
            poolIdx
        }
    }

    fun releaseTrail(trail: Trail?, releaseTime: Long) {
        if (trail != null && trail.isActive && trail.timeReleased == 0L) {
            trail.timeReleased = releaseTime
        }
    }

    fun releaseAll() {
        val releaseTime = SystemClock.uptimeMillis()
        for (i in 0 until row1Count) {
            val t = trailPool[row1Active[i]]
            if (t.isActive && t.timeReleased == 0L) {
                t.timeReleased = releaseTime
            }
        }
        for (i in 0 until row2Count) {
            val t = trailPool[row2Active[i]]
            if (t.isActive && t.timeReleased == 0L) {
                t.timeReleased = releaseTime
            }
        }
    }

    fun setParameters(speed: Float, limit: Float) {
        if (trailSpeed == speed && trailLimit == limit) return
        this.trailSpeed = speed
        this.trailLimit = limit
        cachedFadeShaders.fill(null)
        invalidate()
    }

    private fun IntArray?.contentEqualsOrNull(other: IntArray?): Boolean {
        if (this === other) return true
        if (this == null || other == null) return false
        return this.contentEquals(other)
    }
}
