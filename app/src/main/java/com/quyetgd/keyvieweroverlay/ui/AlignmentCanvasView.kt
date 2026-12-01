package com.quyetgd.keyvieweroverlay.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * Fullscreen alignment backdrop rendered behind KeyViewer during configuration:
 * - Optional game screenshot (fit-center without distortion, adjustable opacity)
 * - Target aspect-ratio frame (Device, 16:9, 4:3) with dimmed outside region & corner markers
 * - Active magnetic snap guide lines while dragging KeyViewer
 */
class AlignmentCanvasView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val density = resources.displayMetrics.density

    private var aspectPreset: AspectRatioPreset = AspectRatioPreset.DEVICE
    private var frameLabel: String = ""
    private var backgroundBitmap: Bitmap? = null
    private var bgOpacity: Float = 0.75f

    private var activeGuideX: Float? = null
    private var activeGuideY: Float? = null

    private val srcRect = Rect()
    private val dstRect = RectF()
    private val frameRect = RectF()
    private val badgeRect = RectF()

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val maskPaint = Paint().apply {
        color = 0xAA07070B.toInt()
        style = Paint.Style.FILL
    }

    private val centerGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x28FFFFFF
        strokeWidth = 1f * density
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 6f * density), 0f)
    }

    private val frameBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x99A78BFA.toInt()
        strokeWidth = 1.5f * density
        style = Paint.Style.STROKE
    }

    private val cornerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFD8C7FF.toInt()
        strokeWidth = 2.5f * density
        strokeCap = Paint.Cap.ROUND
        style = Paint.Style.STROKE
    }

    private val snapHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x4426B9B0
        strokeWidth = 6f * density
        style = Paint.Style.STROKE
    }

    private val snapLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF26B9B0.toInt()
        strokeWidth = 2f * density
        style = Paint.Style.STROKE
    }

    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC181822.toInt()
        style = Paint.Style.FILL
    }

    private val badgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x66A78BFA
        strokeWidth = 1f * density
        style = Paint.Style.STROKE
    }

    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE9D5FF.toInt()
        textSize = 11f * resources.displayMetrics.scaledDensity
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    fun setAspectPreset(preset: AspectRatioPreset, label: String) {
        if (aspectPreset != preset || frameLabel != label) {
            aspectPreset = preset
            frameLabel = label
            invalidate()
        }
    }

    fun setBackgroundImage(bitmap: Bitmap?) {
        if (backgroundBitmap !== bitmap) {
            val previous = backgroundBitmap
            backgroundBitmap = bitmap
            if (previous != null && !previous.isRecycled) {
                previous.recycle()
            }
            invalidate()
        }
    }

    fun setBackgroundOpacity(opacity: Float) {
        val clamped = opacity.coerceIn(0.1f, 1f)
        if (bgOpacity != clamped) {
            bgOpacity = clamped
            invalidate()
        }
    }

    fun setActiveSnapGuides(guideX: Float?, guideY: Float?) {
        if (activeGuideX != guideX || activeGuideY != guideY) {
            activeGuideX = guideX
            activeGuideY = guideY
            invalidate()
        }
    }

    fun releaseBitmap() {
        val current = backgroundBitmap
        backgroundBitmap = null
        if (current != null && !current.isRecycled) {
            current.recycle()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        backgroundBitmap?.let { bmp ->
            if (!bmp.isRecycled && bmp.width > 0 && bmp.height > 0) {
                srcRect.set(0, 0, bmp.width, bmp.height)
                val bmpAspect = bmp.width.toFloat() / bmp.height.toFloat()
                val viewAspect = w / h
                if (bmpAspect > viewAspect) {
                    val drawH = w / bmpAspect
                    val top = (h - drawH) * 0.5f
                    dstRect.set(0f, top, w, top + drawH)
                } else {
                    val drawW = h * bmpAspect
                    val left = (w - drawW) * 0.5f
                    dstRect.set(left, 0f, left + drawW, h)
                }
                bitmapPaint.alpha = (bgOpacity * 255f).toInt().coerceIn(0, 255)
                canvas.drawBitmap(bmp, srcRect, dstRect, bitmapPaint)
            }
        }

        val align = ViewerAlignmentMath.computeAspectFrame(w, h, aspectPreset)
        frameRect.set(align.left, align.top, align.right, align.bottom)

        if (aspectPreset != AspectRatioPreset.DEVICE) {
            if (frameRect.left > 0f) canvas.drawRect(0f, 0f, frameRect.left, h, maskPaint)
            if (frameRect.right < w) canvas.drawRect(frameRect.right, 0f, w, h, maskPaint)
            if (frameRect.top > 0f) canvas.drawRect(frameRect.left, 0f, frameRect.right, frameRect.top, maskPaint)
            if (frameRect.bottom < h) canvas.drawRect(frameRect.left, frameRect.bottom, frameRect.right, h, maskPaint)
        }

        // Faint center axes inside the active alignment frame.
        canvas.drawLine(frameRect.centerX(), frameRect.top, frameRect.centerX(), frameRect.bottom, centerGuidePaint)
        canvas.drawLine(frameRect.left, frameRect.centerY(), frameRect.right, frameRect.centerY(), centerGuidePaint)

        val inset = if (aspectPreset == AspectRatioPreset.DEVICE) 1.5f * density else 0f
        val l = frameRect.left + inset
        val t = frameRect.top + inset
        val r = frameRect.right - inset
        val b = frameRect.bottom - inset

        canvas.drawRect(l, t, r, b, frameBorderPaint)

        val bracketLen = 16f * density
        // Top-left
        canvas.drawLine(l, t, l + bracketLen, t, cornerPaint)
        canvas.drawLine(l, t, l, t + bracketLen, cornerPaint)
        // Top-right
        canvas.drawLine(r - bracketLen, t, r, t, cornerPaint)
        canvas.drawLine(r, t, r, t + bracketLen, cornerPaint)
        // Bottom-left
        canvas.drawLine(l, b, l + bracketLen, b, cornerPaint)
        canvas.drawLine(l, b - bracketLen, l, b, cornerPaint)
        // Bottom-right
        canvas.drawLine(r - bracketLen, b, r, b, cornerPaint)
        canvas.drawLine(r, b - bracketLen, r, b, cornerPaint)

        if (frameLabel.isNotEmpty()) {
            val padX = 10f * density
            val padY = 5f * density
            val textW = badgeTextPaint.measureText(frameLabel)
            val fm = badgeTextPaint.fontMetrics
            val textH = fm.descent - fm.ascent
            val bx = l + 10f * density
            val by = t + 10f * density
            val badgeR = 8f * density
            badgeRect.set(bx, by, bx + textW + padX * 2f, by + textH + padY * 2f)
            canvas.drawRoundRect(badgeRect, badgeR, badgeR, badgeBgPaint)
            canvas.drawRoundRect(badgeRect, badgeR, badgeR, badgeStrokePaint)
            canvas.drawText(frameLabel, bx + padX, by + padY - fm.ascent, badgeTextPaint)
        }

        activeGuideX?.let { gx ->
            val clamped = gx.coerceIn(1f, w - 1f)
            canvas.drawLine(clamped, 0f, clamped, h, snapHaloPaint)
            canvas.drawLine(clamped, 0f, clamped, h, snapLinePaint)
        }
        activeGuideY?.let { gy ->
            val clamped = gy.coerceIn(1f, h - 1f)
            canvas.drawLine(0f, clamped, w, clamped, snapHaloPaint)
            canvas.drawLine(0f, clamped, w, clamped, snapLinePaint)
        }
    }
}
