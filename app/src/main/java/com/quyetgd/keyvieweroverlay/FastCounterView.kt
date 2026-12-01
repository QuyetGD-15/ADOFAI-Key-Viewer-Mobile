package com.quyetgd.keyvieweroverlay

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View

class FastCounterView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null, defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
    }

    private var currentValue = -1
    private val digitChars = CharArray(16)
    private var charCount = 0
    private var isUnderline = false
    private var colorStateList: ColorStateList? = null
    private var cachedTextWidth = 0f
    private var cachedFontAscent = textPaint.ascent()
    private var cachedFontDescent = textPaint.descent()

    override fun hasOverlappingRendering(): Boolean = false

    var formatWithComma = false
        set(value) {
            if (field == value) return
            field = value
            if (currentValue >= 0) {
                rebuildDigits()
                invalidate()
            }
        }

    var textAlignment: Paint.Align = Paint.Align.CENTER
        set(value) {
            if (field == value) return
            field = value
            textPaint.textAlign = value
            invalidate()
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
        cachedTextWidth = if (charCount > 0) textPaint.measureText(digitChars, 0, charCount) else 0f
    }

    private fun refreshTextMetrics() {
        cachedTextWidth = if (charCount > 0) textPaint.measureText(digitChars, 0, charCount) else 0f
        cachedFontAscent = textPaint.ascent()
        cachedFontDescent = textPaint.descent()
    }

    fun setTypeface(tf: Typeface) {
        if (textPaint.typeface == tf) return
        textPaint.typeface = tf
        refreshTextMetrics()
        invalidate()
    }

    fun setTextSize(sizePx: Float) {
        if (textPaint.textSize == sizePx) return
        textPaint.textSize = sizePx
        refreshTextMetrics()
        invalidate()
    }

    fun setTextColor(colors: ColorStateList) {
        if (colorStateList === colors) return
        colorStateList = colors
        updateTextColor()
    }

    fun setUnderline(underline: Boolean) {
        if (isUnderline == underline) return
        isUnderline = underline
        textPaint.isUnderlineText = underline
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val desiredWidth = cachedTextWidth.toInt() + paddingLeft + paddingRight
        val desiredHeight = (cachedFontDescent - cachedFontAscent).toInt() + paddingTop + paddingBottom
        setMeasuredDimension(
            resolveSize(desiredWidth, widthMeasureSpec),
            resolveSize(desiredHeight, heightMeasureSpec)
        )
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        updateTextColor()
    }

    private fun updateTextColor() {
        colorStateList?.let {
            val color = it.getColorForState(drawableState, it.defaultColor)
            if (textPaint.color != color) {
                textPaint.color = color
                invalidate()
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (charCount == 0) return

        val viewWidth = width.toFloat()
        val viewHeight = height.toFloat()
        val textWidth = cachedTextWidth
        val maxWidth = viewWidth * 0.9f

        val y = viewHeight / 2f - (cachedFontDescent + cachedFontAscent) / 2f
        val x = when (textAlignment) {
            Paint.Align.LEFT -> viewWidth * 0.05f
            Paint.Align.RIGHT -> viewWidth * 0.95f
            else -> viewWidth / 2f
        }

        if (textWidth > maxWidth && textWidth > 0f) {
            val scale = maxWidth / textWidth
            canvas.save()
            canvas.translate(x, y)
            canvas.scale(scale, scale)
            canvas.drawText(digitChars, 0, charCount, 0f, 0f, textPaint)
            canvas.restore()
        } else {
            canvas.drawText(digitChars, 0, charCount, x, y, textPaint)
        }
    }
}
