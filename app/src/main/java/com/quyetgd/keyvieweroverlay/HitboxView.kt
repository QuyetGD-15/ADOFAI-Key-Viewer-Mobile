package com.quyetgd.keyvieweroverlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import com.quyetgd.keyvieweroverlay.data.HitboxRepository
import com.quyetgd.keyvieweroverlay.ui.AlignRect
import com.quyetgd.keyvieweroverlay.ui.AspectRatioPreset
import com.quyetgd.keyvieweroverlay.ui.HitboxAlignmentMath
import kotlin.math.abs
import kotlin.math.roundToInt

class HitboxView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    data class SnapEnvironment(
        val screenWidth: Float,
        val screenHeight: Float,
        val aspectPreset: AspectRatioPreset,
        val snapEnabled: Boolean,
        val otherBoxes: List<AlignRect>
    )

    var hitboxNumber: String = "1"
        set(value) {
            field = value
            contentDescription = "Hitbox $value"
            invalidate()
        }

    /** True while this hitbox is the active selection in the editor. */
    var editingSelected: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    var onSelected: (() -> Unit)? = null
    var onGeometryChanged: (() -> Unit)? = null
    var snapEnvironmentProvider: (() -> SnapEnvironment)? = null
    var onSnapGuidesChanged: ((Float?, Float?) -> Unit)? = null

    // The overlay contract uses a literal 20 physical-pixel content inset.
    private val contentInset = HitboxRepository.CONTENT_INSET_PX
    private val density = resources.displayMetrics.density
    private val handleRadius = 11f * density
    private val handleInnerRadius = 3.5f * density
    private val handleTouchRadius = 24f * density
    private val snapThresholdPx = 14f * density
    private val minSize = 64f * density

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8f * density, 6f * density), 0f)
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val handleCenterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f, resources.displayMetrics)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        setShadowLayer(4f * density, 0f, 1f * density, 0xCC000000.toInt())
    }
    private val subTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xCCFFFFFF.toInt()
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
        textAlign = Paint.Align.CENTER
        setShadowLayer(3f * density, 0f, 1f * density, 0xCC000000.toInt())
    }

    private var initialX = 0f
    private var initialY = 0f
    private var initialWidth = 0f
    private var initialHeight = 0f
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var activeHandle = -1 // -1: move, 0: TL, 1: TR, 2: BL, 3: BR
    private var gestureChanged = false
    private var tracking = false
    private var lastGuideX: Float? = null
    private var lastGuideY: Float? = null

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Hitbox $hitboxNumber"
    }

    fun visualBounds(): AlignRect {
        val w = (layoutParams?.width?.takeIf { it > 0 } ?: width).toFloat()
        val h = (layoutParams?.height?.takeIf { it > 0 } ?: height).toFloat()
        return AlignRect(
            left = x + contentInset,
            top = y + contentInset,
            right = x + w - contentInset,
            bottom = y + h - contentInset
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= contentInset * 2f || h <= contentInset * 2f) return

        val selected = editingSelected
        val left = contentInset
        val top = contentInset
        val right = w - contentInset
        val bottom = h - contentInset

        borderPaint.color = if (selected) 0xFF5EEAD4.toInt() else 0xAA26B9B0.toInt()
        borderPaint.strokeWidth = if (selected) 2.8f * density else 1.8f * density
        bgPaint.color = if (selected) 0x4226B9B0 else 0x2626B9B0
        handlePaint.color = if (selected) 0xFF14B8A6.toInt() else 0xFF0F766E.toInt()

        canvas.drawRect(left, top, right, bottom, bgPaint)
        canvas.drawRect(left, top, right, bottom, borderPaint)

        canvas.drawCircle(left, top, handleRadius, handlePaint)
        canvas.drawCircle(right, top, handleRadius, handlePaint)
        canvas.drawCircle(left, bottom, handleRadius, handlePaint)
        canvas.drawCircle(right, bottom, handleRadius, handlePaint)

        if (selected) {
            canvas.drawCircle(left, top, handleInnerRadius, handleCenterPaint)
            canvas.drawCircle(right, top, handleInnerRadius, handleCenterPaint)
            canvas.drawCircle(left, bottom, handleInnerRadius, handleCenterPaint)
            canvas.drawCircle(right, bottom, handleInnerRadius, handleCenterPaint)
        }

        val visualW = (right - left).roundToInt().coerceAtLeast(0)
        val visualH = (bottom - top).roundToInt().coerceAtLeast(0)
        val showSub = visualW >= 72f * density && visualH >= 56f * density
        val centerY = h * 0.5f - (textPaint.descent() + textPaint.ascent()) * 0.5f
        if (showSub) {
            canvas.drawText(hitboxNumber, w * 0.5f, centerY - 7f * density, textPaint)
            canvas.drawText("${visualW}×${visualH}", w * 0.5f, centerY + 13f * density, subTextPaint)
        } else {
            canvas.drawText(hitboxNumber, w * 0.5f, centerY, textPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val rawX = event.rawX
        val rawY = event.rawY

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                initialX = x
                initialY = y
                initialWidth = width.toFloat()
                initialHeight = height.toFloat()
                initialTouchX = rawX
                initialTouchY = rawY
                activeHandle = getTouchedHandle(event.x, event.y)
                tracking = true
                gestureChanged = false
                lastGuideX = null
                lastGuideY = null
                editingSelected = true
                parent?.requestDisallowInterceptTouchEvent(true)
                onSelected?.invoke()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                val deltaX = rawX - initialTouchX
                val deltaY = rawY - initialTouchY
                val oldX = x
                val oldY = y
                val params = layoutParams ?: return true
                val oldWidth = params.width.takeIf { it > 0 } ?: width
                val oldHeight = params.height.takeIf { it > 0 } ?: height

                val minWidth = minOf(minSize, initialWidth)
                val minHeight = minOf(minSize, initialHeight)
                val env = snapEnvironmentProvider?.invoke()

                val parentW = (parent as? ViewGroup)?.width?.takeIf { it > 0 }?.toFloat()
                    ?: env?.screenWidth ?: resources.displayMetrics.widthPixels.toFloat()
                val parentH = (parent as? ViewGroup)?.height?.takeIf { it > 0 }?.toFloat()
                    ?: env?.screenHeight ?: resources.displayMetrics.heightPixels.toFloat()

                val snapEnv = env ?: SnapEnvironment(
                    screenWidth = parentW,
                    screenHeight = parentH,
                    aspectPreset = AspectRatioPreset.DEVICE,
                    snapEnabled = false,
                    otherBoxes = emptyList()
                )

                val result = if (activeHandle == -1) {
                    HitboxAlignmentMath.moveWithSnap(
                        rawViewX = initialX + deltaX,
                        rawViewY = initialY + deltaY,
                        viewWidth = initialWidth.toInt(),
                        viewHeight = initialHeight.toInt(),
                        screenWidth = snapEnv.screenWidth,
                        screenHeight = snapEnv.screenHeight,
                        preset = snapEnv.aspectPreset,
                        otherBoxes = snapEnv.otherBoxes,
                        snapEnabled = snapEnv.snapEnabled,
                        snapThresholdPx = snapThresholdPx,
                        insetPx = contentInset
                    )
                } else {
                    HitboxAlignmentMath.resizeCornerWithSnap(
                        handle = activeHandle,
                        initialViewX = initialX,
                        initialViewY = initialY,
                        initialWidth = initialWidth,
                        initialHeight = initialHeight,
                        deltaX = deltaX,
                        deltaY = deltaY,
                        minViewWidth = minWidth,
                        minViewHeight = minHeight,
                        screenWidth = snapEnv.screenWidth,
                        screenHeight = snapEnv.screenHeight,
                        preset = snapEnv.aspectPreset,
                        otherBoxes = snapEnv.otherBoxes,
                        snapEnabled = snapEnv.snapEnabled,
                        snapThresholdPx = snapThresholdPx,
                        insetPx = contentInset
                    )
                }

                val snappedNewX = result.guideVerticalX != null && result.guideVerticalX != lastGuideX
                val snappedNewY = result.guideHorizontalY != null && result.guideHorizontalY != lastGuideY
                if (snappedNewX || snappedNewY) {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                lastGuideX = result.guideVerticalX
                lastGuideY = result.guideHorizontalY
                onSnapGuidesChanged?.invoke(result.guideVerticalX, result.guideHorizontalY)

                val changed = result.x != oldX || result.y != oldY ||
                    result.width != oldWidth || result.height != oldHeight
                if (result.width != oldWidth || result.height != oldHeight) {
                    params.width = result.width
                    params.height = result.height
                    layoutParams = params
                }
                x = result.x
                y = result.y

                gestureChanged = gestureChanged || changed
                if (changed) onGeometryChanged?.invoke()
                return true
            }

            MotionEvent.ACTION_UP -> {
                if (!tracking) return false
                parent?.requestDisallowInterceptTouchEvent(false)
                activeHandle = -1
                tracking = false
                lastGuideX = null
                lastGuideY = null
                onSnapGuidesChanged?.invoke(null, null)
                if (!gestureChanged) performClick()
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                activeHandle = -1
                tracking = false
                gestureChanged = false
                lastGuideX = null
                lastGuideY = null
                onSnapGuidesChanged?.invoke(null, null)
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        editingSelected = true
        onSelected?.invoke()
        super.performClick()
        return true
    }

    private fun getTouchedHandle(touchX: Float, touchY: Float): Int {
        var closest = -1
        var distance = Float.MAX_VALUE
        for (handle in 0..3) {
            val cx = if (handle % 2 == 0) contentInset else width - contentInset
            val cy = if (handle < 2) contentInset else height - contentInset
            val dx = abs(touchX - cx)
            val dy = abs(touchY - cy)
            val squared = dx * dx + dy * dy
            if (dx <= handleTouchRadius && dy <= handleTouchRadius && squared < distance) {
                closest = handle
                distance = squared
            }
        }
        return closest
    }
}
