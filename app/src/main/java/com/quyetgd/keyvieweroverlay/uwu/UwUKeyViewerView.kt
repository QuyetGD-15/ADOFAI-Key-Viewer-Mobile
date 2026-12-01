package com.quyetgd.keyvieweroverlay.uwu

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import androidx.annotation.DrawableRes
import com.quyetgd.keyvieweroverlay.R
import com.quyetgd.keyvieweroverlay.data.KeyViewerPreferences
import com.quyetgd.keyvieweroverlay.data.UwuCharacter
import com.quyetgd.keyvieweroverlay.data.UwuViewerSettings
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Renders the Bongo-Cat / Line-KeyViewer style 16-key visual overlay.
 * Decodes sprites lazily and caches only the active character/table mode + shared 16-key piano layers.
 */
class UwUKeyViewerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    companion object {
        private const val WAVE_DURATION_MS = 90L
        private const val WINK_MIN_DELAY_MS = 3000L
        private const val WINK_MAX_DELAY_MS = 7000L
        private const val WINK_MIN_HOLD_MS = 110L
        private const val WINK_MAX_HOLD_MS = 240L

        private val KEY_HIGHLIGHT_RES = intArrayOf(
            R.drawable.uwu_key_1,
            R.drawable.uwu_key_2,
            R.drawable.uwu_key_3,
            R.drawable.uwu_key_4,
            R.drawable.uwu_key_5,
            R.drawable.uwu_key_6,
            R.drawable.uwu_key_7,
            R.drawable.uwu_key_8,
            R.drawable.uwu_key_9,
            R.drawable.uwu_key_10,
            R.drawable.uwu_key_11,
            R.drawable.uwu_key_12,
            R.drawable.uwu_key_13,
            R.drawable.uwu_key_14,
            R.drawable.uwu_key_15,
            R.drawable.uwu_key_16
        )

        private val LINE_PRESSED_HAND_RES = intArrayOf(
            R.drawable.uwu_line_pressed_key_1,
            R.drawable.uwu_line_pressed_key_2,
            R.drawable.uwu_line_pressed_key_3,
            R.drawable.uwu_line_pressed_key_4,
            R.drawable.uwu_line_pressed_key_5,
            R.drawable.uwu_line_pressed_key_6,
            R.drawable.uwu_line_pressed_key_7,
            R.drawable.uwu_line_pressed_key_8,
            R.drawable.uwu_line_pressed_key_9,
            R.drawable.uwu_line_pressed_key_10,
            R.drawable.uwu_line_pressed_key_11,
            R.drawable.uwu_line_pressed_key_12,
            R.drawable.uwu_line_pressed_key_13,
            R.drawable.uwu_line_pressed_key_14,
            R.drawable.uwu_line_pressed_key_15,
            R.drawable.uwu_line_pressed_key_16
        )
    }

    private val density = resources.displayMetrics.density

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bgPaint = Paint().apply { style = Paint.Style.FILL }
    private val spriteDstRect = RectF()
    private val decodeOpts = BitmapFactory.Options().apply {
        inScaled = false
        inDensity = 0
        inTargetDensity = 0
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val random = Random(SystemClock.uptimeMillis())

    private var character: UwuCharacter = UwuCharacter.LINE
    var flipHorizontal: Boolean = false
        private set
    private var hideTable: Boolean = KeyViewerPreferences.DEFAULT_UWU_HIDE_TABLE
    private var backgroundColor: Int = KeyViewerPreferences.DEFAULT_UWU_BACKGROUND_COLOR

    fun currentViewport(): UwuViewport = UwuKeyMapper.resolveViewport(hideTable, backgroundColor)

    val naturalWidth: Int
        get() = (currentViewport().width * UwuKeyMapper.BASE_DP_PER_SOURCE_PX * density)
            .roundToInt().coerceAtLeast(1)

    val naturalHeight: Int
        get() = (currentViewport().height * UwuKeyMapper.BASE_DP_PER_SOURCE_PX * density)
            .roundToInt().coerceAtLeast(1)

    // Active press tracking
    private val activeLaneToKey = HashMap<Int, Int>()
    private val keyRefCounts = IntArray(UwuKeyMapper.TOTAL_UWU_KEYS + 1)
    private val leftSideStack = ArrayList<Int>(8)
    private val rightSideStack = ArrayList<Int>(8)
    private var headSlam = false
    private var isWinking = false
    private var lastLeftPressMs = 0L
    private var lastRightPressMs = 0L

    // Cached bitmaps
    private var bmpPiano: Bitmap? = null
    private var bmpTable: Bitmap? = null
    private val bmpKeys = arrayOfNulls<Bitmap>(UwuKeyMapper.TOTAL_UWU_KEYS)

    private var loadedCharacter: UwuCharacter? = null
    private var loadedHideTable: Boolean? = null
    private var bmpBodyIdle: Bitmap? = null
    private var bmpBodyWink: Bitmap? = null
    private var bmpBodyHead: Bitmap? = null
    private var bmpUnpressedLeftHalf: Bitmap? = null
    private var bmpUnpressedRightHalf: Bitmap? = null
    private val bmpLinePressedHands = arrayOfNulls<Bitmap>(UwuKeyMapper.TOTAL_UWU_KEYS)
    private var bmpCatPressedLeftHalf: Bitmap? = null
    private var bmpCatPressedLeftHalfWave: Bitmap? = null
    private var bmpCatPressedRightHalf: Bitmap? = null
    private var bmpCatPressedRightHalfWave: Bitmap? = null

    private var winkRunning = false
    private val winkOnRunnable = Runnable {
        if (!winkRunning || !isShown) return@Runnable
        if (!headSlam) {
            isWinking = true
            invalidate()
        }
        val holdMs = random.nextLong(WINK_MIN_HOLD_MS, WINK_MAX_HOLD_MS + 1)
        mainHandler.postDelayed(winkOffRunnable, holdMs)
    }

    private val winkOffRunnable = Runnable {
        if (isWinking) {
            isWinking = false
            invalidate()
        }
        if (winkRunning && isShown) {
            scheduleNextWink()
        }
    }

    private val waveExpireRunnable = Runnable {
        invalidate()
    }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isForceDarkAllowed = false
        }
    }

    fun applySettings(settings: UwuViewerSettings) {
        val prevViewport = currentViewport()
        val charChanged = character != settings.character
        val tableChanged = hideTable != settings.hideTable
        val flipChanged = flipHorizontal != settings.flipHorizontal
        if (flipChanged) {
            releaseAll()
        }
        character = settings.character
        flipHorizontal = settings.flipHorizontal
        hideTable = settings.hideTable
        backgroundColor = settings.backgroundColor
        if (charChanged || tableChanged) {
            loadedCharacter = null
            loadedHideTable = null
            releaseCharacterBitmaps()
        }
        if (prevViewport != currentViewport()) {
            requestLayout()
        }
        invalidate()
    }

    fun pressLane(keyMode: Int, lane: Int, flip: Boolean = flipHorizontal) {
        val uwuKey = UwuKeyMapper.mapLaneToUwuKey(keyMode, lane, flip)
        if (uwuKey !in 1..UwuKeyMapper.TOTAL_UWU_KEYS) return
        val previous = activeLaneToKey[lane]
        if (previous == uwuKey) return
        if (previous != null) {
            decrementKey(previous)
        }
        activeLaneToKey[lane] = uwuKey
        incrementKey(uwuKey)
    }

    fun releaseLane(lane: Int) {
        val uwuKey = activeLaneToKey.remove(lane) ?: return
        decrementKey(uwuKey)
    }

    fun pressRawKey(uwuKey: Int) {
        if (uwuKey !in 1..UwuKeyMapper.TOTAL_UWU_KEYS) return
        incrementKey(uwuKey)
    }

    fun releaseRawKey(uwuKey: Int) {
        if (uwuKey !in 1..UwuKeyMapper.TOTAL_UWU_KEYS) return
        decrementKey(uwuKey)
    }

    fun releaseAll() {
        var changed = false
        if (activeLaneToKey.isNotEmpty()) {
            activeLaneToKey.clear()
            changed = true
        }
        for (i in keyRefCounts.indices) {
            if (keyRefCounts[i] != 0) {
                keyRefCounts[i] = 0
                changed = true
            }
        }
        if (leftSideStack.isNotEmpty()) {
            leftSideStack.clear()
            changed = true
        }
        if (rightSideStack.isNotEmpty()) {
            rightSideStack.clear()
            changed = true
        }
        if (headSlam) {
            headSlam = false
            changed = true
        }
        mainHandler.removeCallbacks(waveExpireRunnable)
        if (changed) invalidate()
    }

    private fun incrementKey(uwuKey: Int) {
        keyRefCounts[uwuKey]++
        if (keyRefCounts[uwuKey] == 1) {
            val now = SystemClock.uptimeMillis()
            if (UwuKeyMapper.isViewerLeftSideKey(uwuKey)) {
                leftSideStack.remove(uwuKey)
                leftSideStack.add(uwuKey)
                lastLeftPressMs = now
                if (character == UwuCharacter.CAT) {
                    mainHandler.removeCallbacks(waveExpireRunnable)
                    mainHandler.postDelayed(waveExpireRunnable, WAVE_DURATION_MS)
                }
            } else {
                rightSideStack.remove(uwuKey)
                rightSideStack.add(uwuKey)
                lastRightPressMs = now
                if (character == UwuCharacter.CAT) {
                    mainHandler.removeCallbacks(waveExpireRunnable)
                    mainHandler.postDelayed(waveExpireRunnable, WAVE_DURATION_MS)
                }
            }
            updateHeadSlamState()
        }
        invalidate()
    }

    private fun decrementKey(uwuKey: Int) {
        if (keyRefCounts[uwuKey] <= 0) return
        keyRefCounts[uwuKey]--
        if (keyRefCounts[uwuKey] == 0) {
            if (UwuKeyMapper.isViewerLeftSideKey(uwuKey)) {
                leftSideStack.remove(uwuKey)
            } else {
                rightSideStack.remove(uwuKey)
            }
            updateHeadSlamState()
        }
        invalidate()
    }

    private fun updateHeadSlamState() {
        val activeKeys = buildList {
            for (k in 1..UwuKeyMapper.TOTAL_UWU_KEYS) {
                if (keyRefCounts[k] > 0) add(k)
            }
        }
        headSlam = UwuKeyMapper.shouldHeadSlam(activeKeys)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val wMode = MeasureSpec.getMode(widthMeasureSpec)
        val hMode = MeasureSpec.getMode(heightMeasureSpec)
        val wSize = MeasureSpec.getSize(widthMeasureSpec)
        val hSize = MeasureSpec.getSize(heightMeasureSpec)

        val natW = naturalWidth
        val natH = naturalHeight
        val measuredW = when (wMode) {
            MeasureSpec.EXACTLY -> wSize
            MeasureSpec.AT_MOST -> minOf(natW, wSize)
            else -> natW
        }
        val measuredH = when (hMode) {
            MeasureSpec.EXACTLY -> hSize
            MeasureSpec.AT_MOST -> minOf(natH, hSize)
            else -> natH
        }
        setMeasuredDimension(measuredW.coerceAtLeast(1), measuredH.coerceAtLeast(1))
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        updateWinkLoopState()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateWinkLoopState()
    }

    override fun onDetachedFromWindow() {
        stopWinkLoop()
        mainHandler.removeCallbacks(waveExpireRunnable)
        super.onDetachedFromWindow()
    }

    private fun updateWinkLoopState() {
        if (isAttachedToWindow && visibility == VISIBLE) {
            startWinkLoop()
        } else {
            stopWinkLoop()
        }
    }

    private fun startWinkLoop() {
        if (winkRunning) return
        winkRunning = true
        scheduleNextWink()
    }

    private fun stopWinkLoop() {
        winkRunning = false
        isWinking = false
        mainHandler.removeCallbacks(winkOnRunnable)
        mainHandler.removeCallbacks(winkOffRunnable)
    }

    private fun scheduleNextWink() {
        mainHandler.removeCallbacks(winkOnRunnable)
        val delay = random.nextLong(WINK_MIN_DELAY_MS, WINK_MAX_DELAY_MS + 1)
        mainHandler.postDelayed(winkOnRunnable, delay)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        ensureBitmapsLoaded()
        val vp = currentViewport()

        canvas.save()
        if (Color.alpha(backgroundColor) > 0) {
            bgPaint.color = backgroundColor
            canvas.drawRect(0f, 0f, w, h, bgPaint)
        }
        if (flipHorizontal) {
            canvas.scale(-1f, 1f, w * 0.5f, h * 0.5f)
        }
        val uniformScale = minOf(w / vp.width, h / vp.height)
        val drawOffsetX = (w - vp.width * uniformScale) * 0.5f
        val drawOffsetY = (h - vp.height * uniformScale) * 0.5f
        canvas.translate(drawOffsetX, drawOffsetY)
        canvas.scale(uniformScale, uniformScale)
        canvas.translate(-vp.cropLeft, -vp.cropTop)
        canvas.clipRect(vp.cropLeft, vp.cropTop, vp.cropLeft + vp.width, vp.cropTop + vp.height)

        when (character) {
            UwuCharacter.LINE -> drawLineCharacter(canvas)
            UwuCharacter.CAT -> drawCatCharacter(canvas)
        }

        canvas.restore()
    }

    private fun drawSprite(canvas: Canvas, bmp: Bitmap?, x: Float, y: Float) {
        if (bmp == null || bmp.isRecycled) return
        spriteDstRect.set(x, y, x + bmp.width, y + bmp.height)
        canvas.drawBitmap(bmp, null, spriteDstRect, bitmapPaint)
    }

    private fun drawLineCharacter(canvas: Canvas) {
        if (headSlam) {
            if (!hideTable) {
                drawSprite(canvas, bmpTable, 0f, 0f)
            }
            drawSprite(canvas, bmpPiano, 0f, 0f)
            drawPressedKeyHighlights(canvas)
            drawSprite(canvas, bmpBodyHead, 0f, 0f)
            return
        }

        val body = if (isWinking) bmpBodyWink else bmpBodyIdle
        drawSprite(canvas, body, 0f, 0f)
        drawSprite(canvas, bmpPiano, 0f, 0f)
        drawPressedKeyHighlights(canvas)

        val lastLeftKey = leftSideStack.lastOrNull()
        val leftHandBmp = if (lastLeftKey != null) {
            bmpLinePressedHands.getOrNull(lastLeftKey - 1)
        } else {
            bmpUnpressedLeftHalf
        }
        drawSprite(canvas, leftHandBmp, 0f, 0f)

        val lastRightKey = rightSideStack.lastOrNull()
        val rightHandBmp = if (lastRightKey != null) {
            bmpLinePressedHands.getOrNull(lastRightKey - 1)
        } else {
            bmpUnpressedRightHalf
        }
        drawSprite(canvas, rightHandBmp, UwuKeyMapper.RIGHT_HALF_OFFSET_X, 0f)
    }

    private fun drawCatCharacter(canvas: Canvas) {
        if (!hideTable) {
            drawSprite(canvas, bmpTable, 0f, 0f)
        }
        val body = if (isWinking || headSlam) bmpBodyWink else bmpBodyIdle
        drawSprite(canvas, body, 0f, UwuKeyMapper.CAT_OFFSET_Y)
        drawSprite(canvas, bmpPiano, 0f, 0f)
        drawPressedKeyHighlights(canvas)

        val now = SystemClock.uptimeMillis()

        val leftPaw = if (leftSideStack.isNotEmpty()) {
            if (now - lastLeftPressMs < WAVE_DURATION_MS) bmpCatPressedLeftHalfWave else bmpCatPressedLeftHalf
        } else {
            bmpUnpressedLeftHalf
        }
        drawSprite(canvas, leftPaw, 0f, UwuKeyMapper.CAT_OFFSET_Y)

        val rightPaw = if (rightSideStack.isNotEmpty()) {
            if (now - lastRightPressMs < WAVE_DURATION_MS) bmpCatPressedRightHalfWave else bmpCatPressedRightHalf
        } else {
            bmpUnpressedRightHalf
        }
        drawSprite(canvas, rightPaw, UwuKeyMapper.RIGHT_HALF_OFFSET_X, UwuKeyMapper.CAT_OFFSET_Y)
    }

    private fun drawPressedKeyHighlights(canvas: Canvas) {
        for (i in 0 until UwuKeyMapper.TOTAL_UWU_KEYS) {
            if (keyRefCounts[i + 1] <= 0) continue
            val spec = UwuKeyMapper.KEY_SPECS[i]
            drawSprite(canvas, bmpKeys[i], spec.x.toFloat(), spec.y.toFloat())
        }
    }

    private fun ensureBitmapsLoaded() {
        if (bmpPiano == null) {
            bmpPiano = decodeBitmap(R.drawable.uwu_piano)
            bmpTable = decodeBitmap(R.drawable.uwu_table)
            for (i in 0 until UwuKeyMapper.TOTAL_UWU_KEYS) {
                bmpKeys[i] = decodeBitmap(KEY_HIGHLIGHT_RES[i])
            }
        }
        if (loadedCharacter == character && loadedHideTable == hideTable) return

        releaseCharacterBitmaps()
        loadedCharacter = character
        loadedHideTable = hideTable
        when (character) {
            UwuCharacter.LINE -> {
                bmpBodyIdle = decodeBitmap(if (hideTable) R.drawable.uwu_line_idle else R.drawable.uwu_line_table)
                bmpBodyWink = decodeBitmap(if (hideTable) R.drawable.uwu_line_wink else R.drawable.uwu_line_table_wink)
                bmpBodyHead = decodeBitmap(R.drawable.uwu_line_head)
                bmpUnpressedLeftHalf = decodeBitmap(R.drawable.uwu_line_unpressed_right)
                bmpUnpressedRightHalf = decodeBitmap(R.drawable.uwu_line_unpressed_left)
                for (i in 0 until UwuKeyMapper.TOTAL_UWU_KEYS) {
                    bmpLinePressedHands[i] = decodeBitmap(LINE_PRESSED_HAND_RES[i])
                }
            }
            UwuCharacter.CAT -> {
                bmpBodyIdle = decodeBitmap(if (hideTable) R.drawable.uwu_cat_idle else R.drawable.uwu_cat_table)
                bmpBodyWink = decodeBitmap(if (hideTable) R.drawable.uwu_cat_wink else R.drawable.uwu_cat_table_wink)
                bmpUnpressedLeftHalf = decodeBitmap(R.drawable.uwu_cat_unpressed_right)
                bmpUnpressedRightHalf = decodeBitmap(R.drawable.uwu_cat_unpressed_left)
                bmpCatPressedLeftHalf = decodeBitmap(R.drawable.uwu_cat_pressed_right)
                bmpCatPressedLeftHalfWave = decodeBitmap(R.drawable.uwu_cat_pressed_right_wave)
                bmpCatPressedRightHalf = decodeBitmap(R.drawable.uwu_cat_pressed_left)
                bmpCatPressedRightHalfWave = decodeBitmap(R.drawable.uwu_cat_pressed_left_wave)
            }
        }
    }

    private fun decodeBitmap(@DrawableRes resId: Int): Bitmap? =
        BitmapFactory.decodeResource(resources, resId, decodeOpts)?.apply {
            density = Bitmap.DENSITY_NONE
        }

    private fun releaseCharacterBitmaps() {
        bmpBodyIdle?.recycle(); bmpBodyIdle = null
        bmpBodyWink?.recycle(); bmpBodyWink = null
        bmpBodyHead?.recycle(); bmpBodyHead = null
        bmpUnpressedLeftHalf?.recycle(); bmpUnpressedLeftHalf = null
        bmpUnpressedRightHalf?.recycle(); bmpUnpressedRightHalf = null
        for (i in bmpLinePressedHands.indices) {
            bmpLinePressedHands[i]?.recycle()
            bmpLinePressedHands[i] = null
        }
        bmpCatPressedLeftHalf?.recycle(); bmpCatPressedLeftHalf = null
        bmpCatPressedLeftHalfWave?.recycle(); bmpCatPressedLeftHalfWave = null
        bmpCatPressedRightHalf?.recycle(); bmpCatPressedRightHalf = null
        bmpCatPressedRightHalfWave?.recycle(); bmpCatPressedRightHalfWave = null
    }

    fun release() {
        stopWinkLoop()
        mainHandler.removeCallbacks(waveExpireRunnable)
        releaseAll()
        loadedCharacter = null
        loadedHideTable = null
        releaseCharacterBitmaps()
        bmpPiano?.recycle(); bmpPiano = null
        bmpTable?.recycle(); bmpTable = null
        for (i in bmpKeys.indices) {
            bmpKeys[i]?.recycle()
            bmpKeys[i] = null
        }
    }
}
