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
 * Single-view replacement for the KPS / Total counter box (`LinearLayout + TextView + FastCounterView`).
 * Avoids layout passes and allocates zero objects when counter values update during gameplay.
 */
class CounterBoxView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.RIGHT
    }
    private val boxRect = RectF()

    private var labelText: String = ""
    private var showLabel = true
    private var horizontalLayout = true
    private var padLeftPx = 0f
    private var padRightPx = 0f

    private var labelWidth = 0f
    private var labelAscent = 0f
    private var labelDescent = 0f

    private val digitChars = CharArray(16)
    private var charCount = 0
    private var currentValue = -1
    private var valueWidth = 0f
    private var valueAscent = 0f
    private var valueDescent = 0f

    var formatWithComma = false
        set(value) {
            if (field == value) return
            field = value
            if (currentValue >= 0) {
                rebuildDigits()
                invalidate()
            }
        }

    var valueAlign: Paint.Align = Paint.Align.RIGHT
        set(value) {
            if (field == value) return
            field = value
            valuePaint.textAlign = value
            invalidate()
        }

    private var bgColor = Color.BLACK
    private var borderColor = Color.WHITE
    private var textColor = Color.WHITE
    private var strokeWidthPx = 0f
    private var cornerRadiusPx = 0f
    private var drawCornerRadiusPx = 0f

    override fun hasOverlappingRendering(): Boolean = false

    fun configureLayout(
        label: String,
        showLabelText: Boolean,
        horizontal: Boolean,
        paddingLeftPx: Float,
        paddingRightPx: Float,
        align: Paint.Align
    ) {
        labelText = label
        showLabel = showLabelText
        horizontalLayout = horizontal
        padLeftPx = paddingLeftPx
        padRightPx = paddingRightPx
        valueAlign = align
        valuePaint.textAlign = align
        labelPaint.textAlign = if (horizontal) Paint.Align.LEFT else Paint.Align.CENTER
        refreshLabelMetrics()
        invalidate()
    }

    fun configureStyle(
        typeface: Typeface,
        underline: Boolean,
        textSizePx: Float,
        bgColor: Int,
        borderColor: Int,
        textColor: Int,
        strokePx: Float,
        radiusPx: Float
    ) {
        var changed = false
        var metricsDirty = false

        if (labelPaint.typeface != typeface) {
            labelPaint.typeface = typeface
            valuePaint.typeface = typeface
            metricsDirty = true
            changed = true
        }
        if (labelPaint.isUnderlineText != underline) {
            labelPaint.isUnderlineText = underline
            valuePaint.isUnderlineText = underline
            changed = true
        }
        if (labelPaint.textSize != textSizePx) {
            labelPaint.textSize = textSizePx
            valuePaint.textSize = textSizePx
            metricsDirty = true
            changed = true
        }
        if (this.bgColor != bgColor || this.borderColor != borderColor || this.textColor != textColor) {
            this.bgColor = bgColor
            this.borderColor = borderColor
            this.textColor = textColor
            changed = true
        }
        if (strokeWidthPx != strokePx || cornerRadiusPx != radiusPx) {
            strokeWidthPx = strokePx
            cornerRadiusPx = radiusPx
            borderPaint.strokeWidth = strokePx
            updateBoxBounds(width.toFloat(), height.toFloat())
            changed = true
        }
        if (metricsDirty) {
            refreshLabelMetrics()
            refreshValueMetrics()
        }
        if (changed) {
            invalidate()
        }
    }

    fun setCount(value: Int) {
        val safe = value.coerceAtLeast(0)
        if (currentValue == safe) return
        currentValue = safe
        rebuildDigits()
        invalidate()
    }

    private fun rebuildDigits() {
        var temp = currentValue
        charCount = 0
        if (temp <= 0) {
            digitChars[0] = '0'
            charCount = 1
        } else {
            var digitIndex = 0
            while (temp > 0 && charCount < digitChars.size - 1) {
                if (formatWithComma && digitIndex > 0 && digitIndex % 3 == 0) {
                    digitChars[charCount++] = ','
                }
                digitChars[charCount++] = (temp % 10 + '0'.code).toChar()
                temp /= 10
                digitIndex++
            }
            for (i in 0 until charCount / 2) {
                val t = digitChars[i]
                digitChars[i] = digitChars[charCount - 1 - i]
                digitChars[charCount - 1 - i] = t
            }
        }
        valueWidth = if (charCount > 0) valuePaint.measureText(digitChars, 0, charCount) else 0f
    }

    private fun refreshLabelMetrics() {
        labelWidth = if (showLabel && labelText.isNotEmpty()) labelPaint.measureText(labelText) else 0f
        labelAscent = labelPaint.ascent()
        labelDescent = labelPaint.descent()
    }

    private fun refreshValueMetrics() {
        valueWidth = if (charCount > 0) valuePaint.measureText(digitChars, 0, charCount) else 0f
        valueAscent = valuePaint.ascent()
        valueDescent = valuePaint.descent()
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

        if (Color.alpha(bgColor) > 0) {
            bgPaint.color = bgColor
            if (drawCornerRadiusPx > 0f) {
                canvas.drawRoundRect(boxRect, drawCornerRadiusPx, drawCornerRadiusPx, bgPaint)
            } else {
                canvas.drawRect(boxRect, bgPaint)
            }
        }

        if (strokeWidthPx > 0f && Color.alpha(borderColor) > 0) {
            borderPaint.color = borderColor
            if (drawCornerRadiusPx > 0f) {
                canvas.drawRoundRect(boxRect, drawCornerRadiusPx, drawCornerRadiusPx, borderPaint)
            } else {
                canvas.drawRect(boxRect, borderPaint)
            }
        }

        if (Color.alpha(textColor) == 0) return
        labelPaint.color = textColor
        valuePaint.color = textColor

        val inset = strokeWidthPx
        val clipSave = canvas.save()
        canvas.clipRect(
            inset,
            inset,
            (w - inset).coerceAtLeast(inset),
            (h - inset).coerceAtLeast(inset)
        )

        if (horizontalLayout) {
            val contentW = (w - padLeftPx - padRightPx).coerceAtLeast(1f)
            val maxH = (h - inset * 2f).coerceAtLeast(1f) * 0.92f
            val labelDrawW = if (showLabel && labelText.isNotEmpty()) {
                val labelH = (labelDescent - labelAscent).coerceAtLeast(1f)
                val maxLabelW = (contentW * 0.6f).coerceAtLeast(1f)
                val lScaleX = if (labelWidth > maxLabelW && labelWidth > 0f) maxLabelW / labelWidth else 1f
                val lScaleY = if (labelH > maxH) maxH / labelH else 1f
                val lScale = minOf(lScaleX, lScaleY)
                if (lScale < 1f) {
                    canvas.save()
                    canvas.translate(padLeftPx, h * 0.5f)
                    canvas.scale(lScale, lScale)
                    canvas.drawText(labelText, 0f, -(labelAscent + labelDescent) * 0.5f, labelPaint)
                    canvas.restore()
                } else {
                    val ly = h * 0.5f - (labelAscent + labelDescent) * 0.5f
                    canvas.drawText(labelText, padLeftPx, ly, labelPaint)
                }
                labelWidth * lScale
            } else {
                0f
            }

            if (charCount > 0) {
                val valueAreaW = (contentW - labelDrawW).coerceAtLeast(1f)
                val maxW = valueAreaW * 0.9f
                val valueH = (valueDescent - valueAscent).coerceAtLeast(1f)
                val vScaleX = if (valueWidth > maxW && valueWidth > 0f) maxW / valueWidth else 1f
                val vScaleY = if (valueH > maxH) maxH / valueH else 1f
                val vScale = minOf(vScaleX, vScaleY)
                val vx = when (valueAlign) {
                    Paint.Align.LEFT -> padLeftPx + labelDrawW + valueAreaW * 0.05f
                    Paint.Align.RIGHT -> w - padRightPx - valueAreaW * 0.05f
                    else -> padLeftPx + labelDrawW + valueAreaW * 0.5f
                }
                if (vScale < 1f) {
                    canvas.save()
                    canvas.translate(vx, h * 0.5f)
                    canvas.scale(vScale, vScale)
                    canvas.drawText(digitChars, 0, charCount, 0f, -(valueAscent + valueDescent) * 0.5f, valuePaint)
                    canvas.restore()
                } else {
                    val vy = h * 0.5f - (valueAscent + valueDescent) * 0.5f
                    canvas.drawText(digitChars, 0, charCount, vx, vy, valuePaint)
                }
            }
        } else {
            val cx = w * 0.5f
            val availH = (h - inset * 2f).coerceAtLeast(1f) * 0.94f
            val labelH = if (showLabel && labelText.isNotEmpty()) (labelDescent - labelAscent).coerceAtLeast(0f) else 0f
            val valueH = if (charCount > 0) (valueDescent - valueAscent).coerceAtLeast(0f) else 0f
            val totalH = labelH + valueH
            val fitScaleY = if (totalH > availH && totalH > 0f) availH / totalH else 1f
            var cursorY = (h - totalH * fitScaleY) * 0.5f

            if (showLabel && labelText.isNotEmpty()) {
                val maxLabelW = (w - inset * 2f).coerceAtLeast(1f) * 0.9f
                val lScaleX = if (labelWidth > maxLabelW && labelWidth > 0f) maxLabelW / labelWidth else 1f
                val lScale = minOf(lScaleX, fitScaleY)
                val slotH = labelH * fitScaleY
                if (lScale < 1f) {
                    canvas.save()
                    canvas.translate(cx, cursorY + slotH * 0.5f)
                    canvas.scale(lScale, lScale)
                    canvas.drawText(labelText, 0f, -(labelAscent + labelDescent) * 0.5f, labelPaint)
                    canvas.restore()
                } else {
                    val ly = cursorY - labelAscent
                    canvas.drawText(labelText, cx, ly, labelPaint)
                }
                cursorY += slotH
            }

            if (charCount > 0) {
                val innerW = (w - inset * 2f).coerceAtLeast(1f)
                val maxValueW = innerW * 0.9f
                val vScaleX = if (valueWidth > maxValueW && valueWidth > 0f) maxValueW / valueWidth else 1f
                val vScale = minOf(vScaleX, fitScaleY)
                val slotH = valueH * fitScaleY
                val vx = when (valueAlign) {
                    Paint.Align.LEFT -> inset + innerW * 0.05f
                    Paint.Align.RIGHT -> w - inset - innerW * 0.05f
                    else -> cx
                }
                if (vScale < 1f) {
                    canvas.save()
                    canvas.translate(vx, cursorY + slotH * 0.5f)
                    canvas.scale(vScale, vScale)
                    canvas.drawText(digitChars, 0, charCount, 0f, -(valueAscent + valueDescent) * 0.5f, valuePaint)
                    canvas.restore()
                } else {
                    val vy = cursorY - valueAscent
                    canvas.drawText(digitChars, 0, charCount, vx, vy, valuePaint)
                }
            }
        }
        canvas.restoreToCount(clipSave)
    }
}
