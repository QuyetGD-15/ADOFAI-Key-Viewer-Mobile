package com.quyetgd.keyvieweroverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import kotlin.math.abs
import kotlin.math.roundToInt

/** Interactive preview for automatic left/right hand hitbox splitting. */
class AutoHitboxPreviewView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    var dividerFraction: Float = HitboxRepository.DEFAULT_AUTO_DIVIDER
        set(value) {
            field = value.coerceIn(HitboxRepository.MIN_AUTO_DIVIDER, HitboxRepository.MAX_AUTO_DIVIDER)
            invalidate()
        }

    var onDividerChanged: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val pillRect = RectF()
    private val badgeRect = RectF()

    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF5EEAD4.toInt()
        strokeWidth = 2.5f * density
        style = Paint.Style.STROKE
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF0D9488.toInt()
        style = Paint.Style.FILL
    }
    private val leftRegionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x2626B9B0
        style = Paint.Style.FILL
    }
    private val rightRegionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x266366F1
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 19f, resources.displayMetrics)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f * density, 0f, 1f * density, 0xCC000000.toInt())
    }
    private val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xDD14141D.toInt()
        style = Paint.Style.FILL
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF5EEAD4.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12f, resources.displayMetrics)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 12.5f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
    }
    private val hintPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCC181822.toInt()
        style = Paint.Style.FILL
    }

    private var draggingDivider = false
    private var snappedCenterLast = false

    init {
        isClickable = true
        contentDescription = context.getString(R.string.hitbox_auto_preview_description)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        val dividerX = width * dividerFraction
        val cy = height * 0.5f

        canvas.drawRect(0f, 0f, dividerX, height.toFloat(), leftRegionPaint)
        canvas.drawRect(dividerX, 0f, width.toFloat(), height.toFloat(), rightRegionPaint)

        canvas.drawLine(dividerX, 0f, dividerX, height.toFloat(), dividerPaint)
        canvas.drawCircle(dividerX, cy, 24f * density, handlePaint)
        canvas.drawCircle(dividerX, cy, 24f * density, dividerPaint)
        pillRect.set(
            dividerX - 3f * density,
            cy - 11f * density,
            dividerX + 3f * density,
            cy + 11f * density
        )
        canvas.drawRoundRect(pillRect, 3f * density, 3f * density, dividerPaint)

        val leftPct = (dividerFraction * 100f).roundToInt()
        val rightPct = 100 - leftPct
        val pctLabel = "$leftPct%  |  $rightPct%"
        val pctW = badgeTextPaint.measureText(pctLabel) + 20f * density
        badgeRect.set(
            dividerX - pctW * 0.5f,
            cy - 54f * density,
            dividerX + pctW * 0.5f,
            cy - 30f * density
        )
        canvas.drawRoundRect(badgeRect, 12f * density, 12f * density, badgePaint)
        val badgeTextY = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) * 0.5f
        canvas.drawText(pctLabel, dividerX, badgeTextY, badgeTextPaint)

        val labelY = cy - (labelPaint.descent() + labelPaint.ascent()) * 0.5f
        canvas.drawText(context.getString(R.string.hitbox_auto_left_hand), dividerX * 0.5f, labelY, labelPaint)
        canvas.drawText(
            context.getString(R.string.hitbox_auto_right_hand),
            dividerX + (width - dividerX) * 0.5f,
            labelY,
            labelPaint
        )

        val hint = context.getString(R.string.hitbox_auto_drag_hint)
        val hintY = height - 24f * density
        val hintWidth = hintPaint.measureText(hint) + 28f * density
        pillRect.set(
            width * 0.5f - hintWidth * 0.5f,
            hintY - 20f * density,
            width * 0.5f + hintWidth * 0.5f,
            hintY + 9f * density
        )
        canvas.drawRoundRect(pillRect, 14f * density, 14f * density, hintPillPaint)
        canvas.drawText(hint, width * 0.5f, hintY, hintPaint)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val dividerX = width * dividerFraction
        val touchRadius = 44f * density
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                draggingDivider = abs(event.x - dividerX) <= touchRadius
                snappedCenterLast = abs(dividerFraction - 0.5f) < 0.001f
                if (draggingDivider) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true
                }
            }
            MotionEvent.ACTION_MOVE -> if (draggingDivider && width > 0) {
                var next = (event.x / width.toFloat()).coerceIn(
                    HitboxRepository.MIN_AUTO_DIVIDER,
                    HitboxRepository.MAX_AUTO_DIVIDER
                )
                val snapCenter = abs(next - 0.5f) <= 0.015f
                if (snapCenter) {
                    next = 0.5f
                    if (!snappedCenterLast) {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                snappedCenterLast = snapCenter
                dividerFraction = next
                onDividerChanged?.invoke()
                return true
            }
            MotionEvent.ACTION_UP -> if (draggingDivider) {
                parent?.requestDisallowInterceptTouchEvent(false)
                draggingDivider = false
                performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> if (draggingDivider) {
                parent?.requestDisallowInterceptTouchEvent(false)
                draggingDivider = false
                return true
            }
        }
        return draggingDivider
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
