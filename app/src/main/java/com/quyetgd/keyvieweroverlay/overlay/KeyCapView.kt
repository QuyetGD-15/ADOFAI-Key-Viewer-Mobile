package com.quyetgd.keyvieweroverlay.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

/**
 * Single-view replacement for the legacy (LinearLayout + StateListDrawable + TextView + FastCounterView)
 * keycap stack. Performs zero heap allocations on press/release/counter updates and batches box,
 * border, label, and counter into a single draw pass.
 */
class KeyCapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val counterBoxHeightPx = 20f * density
    private val counterBottomMarginPx = 4f * density

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val counterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    private val boxRect = RectF()

    private var labelText: String = ""
    private var labelWidth = 0f
    private var labelAscent = 0f
    private var labelDescent = 0f

    private val digitChars = CharArray(16)
    private var charCount = 0
    private var currentCount = -1
    private var counterWidth = 0f
    private var counterAscent = 0f
    private var counterDescent = 0f

    private var showCounter = false
    private var pressedState = false

    private var bgNormalColor = Color.BLACK
    private var bgPressedColor = Color.WHITE
    private var borderNormalColor = Color.WHITE
    private var borderPressedColor = Color.WHITE
    private var textNormalColor = Color.WHITE
    private var textPressedColor = Color.BLACK

    private var strokeWidthPx = 0f
    private var cornerRadiusPx = 0f
    private var drawCornerRadiusPx = 0f

    override fun hasOverlappingRendering(): Boolean = false

    fun configureStyle(
        label: String,
        typeface: Typeface,
        underline: Boolean,
        labelSizePx: Float,
        counterSizePx: Float,
        showKeyCounter: Boolean,
        bgNormal: Int,
        bgPressed: Int,
        borderNormal: Int,
        borderPressed: Int,
        textNormal: Int,
        textPressed: Int,
        strokePx: Float,
        radiusPx: Float
    ) {
        var changed = false
        var labelMetricsDirty = false
        var counterMetricsDirty = false

        if (labelText != label) {
            labelText = label
            labelMetricsDirty = true
            changed = true
        }
        if (labelPaint.typeface != typeface) {
            labelPaint.typeface = typeface
            counterPaint.typeface = typeface
            labelMetricsDirty = true
            counterMetricsDirty = true
            changed = true
        }
        if (labelPaint.isUnderlineText != underline) {
            labelPaint.isUnderlineText = underline
            counterPaint.isUnderlineText = underline
            changed = true
        }
        if (labelPaint.textSize != labelSizePx) {
            labelPaint.textSize = labelSizePx
            labelMetricsDirty = true
            changed = true
        }
        if (counterPaint.textSize != counterSizePx) {
            counterPaint.textSize = counterSizePx
            counterMetricsDirty = true
            changed = true
        }
        if (showCounter != showKeyCounter) {
            showCounter = showKeyCounter
            changed = true
        }
        if (bgNormalColor != bgNormal || bgPressedColor != bgPressed ||
            borderNormalColor != borderNormal || borderPressedColor != borderPressed ||
            textNormalColor != textNormal || textPressedColor != textPressed
        ) {
            bgNormalColor = bgNormal
            bgPressedColor = bgPressed
            borderNormalColor = borderNormal
            borderPressedColor = borderPressed
            textNormalColor = textNormal
            textPressedColor = textPressed
            changed = true
        }
        if (strokeWidthPx != strokePx || cornerRadiusPx != radiusPx) {
            strokeWidthPx = strokePx
            cornerRadiusPx = radiusPx
            borderPaint.strokeWidth = strokePx
            updateBoxBounds(width.toFloat(), height.toFloat())
            changed = true
        }

        if (labelMetricsDirty) {
            refreshLabelMetrics()
        }
        if (counterMetricsDirty) {
            refreshCounterMetrics()
        }
        if (changed) {
            invalidate()
        }
    }

    fun setPressedState(pressed: Boolean, newCount: Int? = null) {
        var changed = false
        if (pressedState != pressed) {
            pressedState = pressed
            changed = true
        }
        if (newCount != null) {
            val safe = newCount.coerceAtLeast(0)
            if (currentCount != safe) {
                currentCount = safe
                rebuildDigits()
                if (showCounter) changed = true
            }
        }
        if (changed) {
            invalidate()
        }
    }

    fun setCount(value: Int) {
        val safe = value.coerceAtLeast(0)
        if (currentCount == safe) return
        currentCount = safe
        rebuildDigits()
        if (showCounter) {
            invalidate()
        }
    }

    private fun rebuildDigits() {
        var temp = currentCount
        charCount = 0
        if (temp <= 0) {
            digitChars[0] = '0'
            charCount = 1
        } else {
            while (temp > 0 && charCount < digitChars.size - 1) {
                digitChars[charCount++] = (temp % 10 + '0'.code).toChar()
                temp /= 10
            }
            for (i in 0 until charCount / 2) {
                val t = digitChars[i]
                digitChars[i] = digitChars[charCount - 1 - i]
                digitChars[charCount - 1 - i] = t
            }
        }
        counterWidth = if (charCount > 0) counterPaint.measureText(digitChars, 0, charCount) else 0f
    }

    private fun refreshLabelMetrics() {
        labelWidth = if (labelText.isNotEmpty()) labelPaint.measureText(labelText) else 0f
        labelAscent = labelPaint.ascent()
        labelDescent = labelPaint.descent()
    }

    private fun refreshCounterMetrics() {
        counterWidth = if (charCount > 0) counterPaint.measureText(digitChars, 0, charCount) else 0f
        counterAscent = counterPaint.ascent()
        counterDescent = counterPaint.descent()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateBoxBounds(w.toFloat(), h.toFloat())
    }

    private fun updateBoxBounds(w: Float, h: Float) {
        val halfStroke = strokeWidthPx * 0.5f
        boxRect.set(halfStroke, halfStroke, (w - halfStroke).coerceAtLeast(halfStroke), (h - halfStroke).coerceAtLeast(halfStroke))
        drawCornerRadiusPx = if (cornerRadiusPx > 0f) (cornerRadiusPx - halfStroke).coerceAtLeast(0f) else 0f
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val bgColor = if (pressedState) bgPressedColor else bgNormalColor
        if (Color.alpha(bgColor) > 0) {
            bgPaint.color = bgColor
            if (drawCornerRadiusPx > 0f) {
                canvas.drawRoundRect(boxRect, drawCornerRadiusPx, drawCornerRadiusPx, bgPaint)
            } else {
                canvas.drawRect(boxRect, bgPaint)
            }
        }

        if (strokeWidthPx > 0f) {
            val borderColor = if (pressedState) borderPressedColor else borderNormalColor
            if (Color.alpha(borderColor) > 0) {
                borderPaint.color = borderColor
                if (drawCornerRadiusPx > 0f) {
                    canvas.drawRoundRect(boxRect, drawCornerRadiusPx, drawCornerRadiusPx, borderPaint)
                } else {
                    canvas.drawRect(boxRect, borderPaint)
                }
            }
        }

        val textColor = if (pressedState) textPressedColor else textNormalColor
        if (Color.alpha(textColor) == 0) return

        val cx = w * 0.5f
        if (labelText.isNotEmpty()) {
            labelPaint.color = textColor
            val labelAreaH = if (showCounter) {
                (h - counterBoxHeightPx - counterBottomMarginPx).coerceAtLeast(1f)
            } else {
                h
            }
            val labelY = labelAreaH * 0.5f - (labelAscent + labelDescent) * 0.5f
            val maxLabelW = w * 0.9f
            if (labelWidth > maxLabelW && labelWidth > 0f) {
                val scale = maxLabelW / labelWidth
                canvas.save()
                canvas.translate(cx, labelY)
                canvas.scale(scale, scale)
                canvas.drawText(labelText, 0f, 0f, labelPaint)
                canvas.restore()
            } else {
                canvas.drawText(labelText, cx, labelY, labelPaint)
            }
        }

        if (showCounter && charCount > 0) {
            counterPaint.color = textColor
            val counterCenterY = h - counterBottomMarginPx - counterBoxHeightPx * 0.5f
            val counterY = counterCenterY - (counterAscent + counterDescent) * 0.5f
            val maxCounterW = w * 0.9f
            if (counterWidth > maxCounterW && counterWidth > 0f) {
                val scale = maxCounterW / counterWidth
                canvas.save()
                canvas.translate(cx, counterY)
                canvas.scale(scale, scale)
                canvas.drawText(digitChars, 0, charCount, 0f, 0f, counterPaint)
                canvas.restore()
            } else {
                canvas.drawText(digitChars, 0, charCount, cx, counterY, counterPaint)
            }
        }
    }
}
