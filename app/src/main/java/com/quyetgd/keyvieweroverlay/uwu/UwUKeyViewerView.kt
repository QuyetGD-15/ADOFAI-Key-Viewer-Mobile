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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Renders the multi-character Bongo-Cat / Line / Yoon / Delebi key viewer overlay
 * (with foot-key and win/fail components excluded). Decodes and caches only the active
 * character's sprites asynchronously off the main thread.
 */
class UwUKeyViewerView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private class SpriteBundle(
        val character: UwuCharacter,
        val hideTable: Boolean,
        val piano: Bitmap?,
        val table: Bitmap?,
        val keys: Array<Bitmap?>,
        val bodyIdle: Bitmap?,
        val bodyWink: Bitmap?,
        val bodyNervous: Bitmap?,
        val bodySmash: Bitmap?,
        val unpressedLeftHalf: Bitmap?,
        val unpressedRightHalf: Bitmap?,
        val pressedHands: Array<Bitmap?>,
        val catPressedLeftHalfWave: Bitmap?,
        val catPressedRightHalfWave: Bitmap?
    ) {
        fun recycleAll() {
            piano?.recycle()
            table?.recycle()
            for (b in keys) b?.recycle()
            bodyIdle?.recycle()
            bodyWink?.recycle()
            bodyNervous?.recycle()
            bodySmash?.recycle()
            unpressedLeftHalf?.recycle()
            unpressedRightHalf?.recycle()
            for (b in pressedHands) b?.recycle()
            catPressedLeftHalfWave?.recycle()
            catPressedRightHalfWave?.recycle()
        }
    }

    companion object {
        private const val WAVE_DURATION_MS = 90L
        private const val WINK_MIN_DELAY_MS = 3000L
        private const val WINK_MAX_DELAY_MS = 7000L
        private const val WINK_MIN_HOLD_MS = 110L
        private const val WINK_MAX_HOLD_MS = 240L
        private const val NERVOUS_WINDOW_MS = 1000L
        private const val NERVOUS_DECAY_INTERVAL_MS = 150L
        private const val CLICK_BUFFER_SIZE = 256
        private const val CLICK_BUFFER_MASK = CLICK_BUFFER_SIZE - 1

        private val decodeExecutor = Executors.newSingleThreadExecutor { r ->
            Thread(r, "UwuSpriteDecoder").apply { isDaemon = true }
        }

        private val LINE_KEY_RES = intArrayOf(
            R.drawable.uwu_key_1, R.drawable.uwu_key_2, R.drawable.uwu_key_3, R.drawable.uwu_key_4,
            R.drawable.uwu_key_5, R.drawable.uwu_key_6, R.drawable.uwu_key_7, R.drawable.uwu_key_8,
            R.drawable.uwu_key_9, R.drawable.uwu_key_10, R.drawable.uwu_key_11, R.drawable.uwu_key_12,
            R.drawable.uwu_key_13, R.drawable.uwu_key_14, R.drawable.uwu_key_15, R.drawable.uwu_key_16
        )

        private val LINE_HAND_RES = intArrayOf(
            R.drawable.uwu_line_pressed_key_1, R.drawable.uwu_line_pressed_key_2,
            R.drawable.uwu_line_pressed_key_3, R.drawable.uwu_line_pressed_key_4,
            R.drawable.uwu_line_pressed_key_5, R.drawable.uwu_line_pressed_key_6,
            R.drawable.uwu_line_pressed_key_7, R.drawable.uwu_line_pressed_key_8,
            R.drawable.uwu_line_pressed_key_9, R.drawable.uwu_line_pressed_key_10,
            R.drawable.uwu_line_pressed_key_11, R.drawable.uwu_line_pressed_key_12,
            R.drawable.uwu_line_pressed_key_13, R.drawable.uwu_line_pressed_key_14,
            R.drawable.uwu_line_pressed_key_15, R.drawable.uwu_line_pressed_key_16
        )

        private val YOON_KEY_RES = intArrayOf(
            R.drawable.uwu_yoon_key_1, R.drawable.uwu_yoon_key_2,
            R.drawable.uwu_yoon_key_3, R.drawable.uwu_yoon_key_4,
            R.drawable.uwu_yoon_key_5, R.drawable.uwu_yoon_key_6,
            R.drawable.uwu_yoon_key_7, R.drawable.uwu_yoon_key_8,
            R.drawable.uwu_yoon_key_9, R.drawable.uwu_yoon_key_10,
            R.drawable.uwu_yoon_key_11, R.drawable.uwu_yoon_key_12,
            R.drawable.uwu_yoon_key_13, R.drawable.uwu_yoon_key_14,
            R.drawable.uwu_yoon_key_15, R.drawable.uwu_yoon_key_16
        )

        private val YOON_HAND_RES = intArrayOf(
            R.drawable.uwu_yoon_pressed_key_1, R.drawable.uwu_yoon_pressed_key_2,
            R.drawable.uwu_yoon_pressed_key_3, R.drawable.uwu_yoon_pressed_key_4,
            R.drawable.uwu_yoon_pressed_key_5, R.drawable.uwu_yoon_pressed_key_6,
            R.drawable.uwu_yoon_pressed_key_7, R.drawable.uwu_yoon_pressed_key_8,
            R.drawable.uwu_yoon_pressed_key_9, R.drawable.uwu_yoon_pressed_key_10,
            R.drawable.uwu_yoon_pressed_key_11, R.drawable.uwu_yoon_pressed_key_12,
            R.drawable.uwu_yoon_pressed_key_13, R.drawable.uwu_yoon_pressed_key_14,
            R.drawable.uwu_yoon_pressed_key_15, R.drawable.uwu_yoon_pressed_key_16
        )

        private val DELEBI_KEY_RES = intArrayOf(
            R.drawable.uwu_delebi_key_1, R.drawable.uwu_delebi_key_2,
            R.drawable.uwu_delebi_key_3, R.drawable.uwu_delebi_key_4,
            R.drawable.uwu_delebi_key_5, R.drawable.uwu_delebi_key_6,
            R.drawable.uwu_delebi_key_7, R.drawable.uwu_delebi_key_8,
            R.drawable.uwu_delebi_key_9, R.drawable.uwu_delebi_key_10
        )

        private val DELEBI_HAND_RES = intArrayOf(
            R.drawable.uwu_delebi_pressed_key_1, R.drawable.uwu_delebi_pressed_key_2,
            R.drawable.uwu_delebi_pressed_key_3, R.drawable.uwu_delebi_pressed_key_4,
            R.drawable.uwu_delebi_pressed_key_5, R.drawable.uwu_delebi_pressed_key_6,
            R.drawable.uwu_delebi_pressed_key_7, R.drawable.uwu_delebi_pressed_key_8,
            R.drawable.uwu_delebi_pressed_key_9, R.drawable.uwu_delebi_pressed_key_10
        )
    }

    private val density = resources.displayMetrics.density

    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val bgPaint = Paint().apply { style = Paint.Style.FILL }
    private val spriteDstRect = RectF()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val random = Random(SystemClock.uptimeMillis())
    private val loadGeneration = AtomicInteger(0)

    private var character: UwuCharacter = UwuCharacter.LINE
    var flipHorizontal: Boolean = false
        private set
    private var hideTable: Boolean = KeyViewerPreferences.DEFAULT_UWU_HIDE_TABLE
    private var backgroundColor: Int = KeyViewerPreferences.DEFAULT_UWU_BACKGROUND_COLOR
    private var nervousBpmThreshold: Float = KeyViewerPreferences.DEFAULT_UWU_NERVOUS_BPM

    fun currentViewport(): UwuViewport =
        UwuKeyMapper.resolveViewport(hideTable, backgroundColor, character)

    val naturalWidth: Int
        get() = (currentViewport().width * UwuKeyMapper.BASE_DP_PER_SOURCE_PX * density)
            .roundToInt().coerceAtLeast(1)

    val naturalHeight: Int
        get() = (currentViewport().height * UwuKeyMapper.BASE_DP_PER_SOURCE_PX * density)
            .roundToInt().coerceAtLeast(1)

    // Zero-allocation active key state
    private val activeLaneToKey = IntArray(UwuKeyMapper.TOTAL_UWU_KEYS) { -1 }
    private val keyRefCounts = IntArray(UwuKeyMapper.TOTAL_UWU_KEYS + 1)
    private val leftSideStack = IntArray(UwuKeyMapper.TOTAL_UWU_KEYS)
    private var leftStackSize = 0
    private val rightSideStack = IntArray(UwuKeyMapper.TOTAL_UWU_KEYS)
    private var rightStackSize = 0
    private var headSlam = false
    private var isWinking = false
    private var isNervous = false
    private var lastLeftPressMs = 0L
    private var lastRightPressMs = 0L

    // Rolling 1-second click rate ring buffer for Yoon's high-BPM nervous expression
    private val clickTimestamps = LongArray(CLICK_BUFFER_SIZE)
    private var clickHead = 0
    private var clickTail = 0
    private var nervousDecayScheduled = false

    // Scoped cached bitmaps for ONLY the currently loaded character
    private var activeBundle: SpriteBundle? = null
    private var inFlightChar: UwuCharacter? = null
    private var inFlightHideTable: Boolean? = null

    private var winkRunning = false
    private val winkOnRunnable = Runnable {
        if (!winkRunning || !isShown) return@Runnable
        if (!headSlam && !isNervous) {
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

    private val nervousDecayRunnable = object : Runnable {
        override fun run() {
            nervousDecayScheduled = false
            val activeWindow = evaluateNervousState(SystemClock.uptimeMillis())
            if (activeWindow && character == UwuCharacter.YOON) {
                nervousDecayScheduled = true
                mainHandler.postDelayed(this, NERVOUS_DECAY_INTERVAL_MS)
            }
        }
    }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            isForceDarkAllowed = false
        }
    }

    override fun hasOverlappingRendering(): Boolean = false

    fun applySettings(settings: UwuViewerSettings) {
        val prevViewport = currentViewport()
        val charChanged = character != settings.character
        val tableChanged = hideTable != settings.hideTable
        val flipChanged = flipHorizontal != settings.flipHorizontal
        if (charChanged || flipChanged) {
            releaseAll()
        }
        character = settings.character
        flipHorizontal = settings.flipHorizontal
        hideTable = settings.hideTable
        backgroundColor = settings.backgroundColor
        nervousBpmThreshold = settings.nervousBpm

        if (character != UwuCharacter.YOON) {
            clearClickWindow()
        } else {
            evaluateNervousState(SystemClock.uptimeMillis())
        }
        if (prevViewport != currentViewport()) {
            requestLayout()
        }

        if (visibility == VISIBLE && (charChanged || tableChanged || activeBundle == null)) {
            requestBitmapsAsync()
        }
        invalidate()
    }

    fun unloadBitmaps() {
        loadGeneration.incrementAndGet()
        inFlightChar = null
        inFlightHideTable = null
        activeBundle?.recycleAll()
        activeBundle = null
    }

    fun pressLane(keyMode: Int, lane: Int, flip: Boolean = flipHorizontal) {
        if (lane !in activeLaneToKey.indices) return
        val uwuKey = UwuKeyMapper.mapLaneToUwuKey(keyMode, lane, flip, character)
        if (uwuKey !in 1..character.keyCount) return
        val previous = activeLaneToKey[lane]
        if (previous == uwuKey) return
        if (previous != -1) {
            decrementKey(previous)
        }
        activeLaneToKey[lane] = uwuKey
        incrementKey(uwuKey)
    }

    fun releaseLane(lane: Int) {
        if (lane !in activeLaneToKey.indices) return
        val uwuKey = activeLaneToKey[lane]
        if (uwuKey == -1) return
        activeLaneToKey[lane] = -1
        decrementKey(uwuKey)
    }

    fun pressRawKey(uwuKey: Int) {
        if (uwuKey !in 1..character.keyCount) return
        incrementKey(uwuKey)
    }

    fun releaseRawKey(uwuKey: Int) {
        if (uwuKey !in 1..character.keyCount) return
        decrementKey(uwuKey)
    }

    fun releaseAll() {
        var changed = false
        for (i in activeLaneToKey.indices) {
            if (activeLaneToKey[i] != -1) {
                activeLaneToKey[i] = -1
                changed = true
            }
        }
        for (i in keyRefCounts.indices) {
            if (keyRefCounts[i] != 0) {
                keyRefCounts[i] = 0
                changed = true
            }
        }
        if (leftStackSize != 0) {
            leftStackSize = 0
            changed = true
        }
        if (rightStackSize != 0) {
            rightStackSize = 0
            changed = true
        }
        if (headSlam) {
            headSlam = false
            changed = true
        }
        if (isNervous) {
            isNervous = false
            changed = true
        }
        clearClickWindow()
        mainHandler.removeCallbacks(waveExpireRunnable)
        if (changed) invalidate()
    }

    private fun incrementKey(uwuKey: Int) {
        keyRefCounts[uwuKey]++
        if (keyRefCounts[uwuKey] == 1) {
            val now = SystemClock.uptimeMillis()
            if (UwuKeyMapper.isViewerLeftSideKey(uwuKey, character)) {
                leftStackSize = pushUniqueStack(leftSideStack, leftStackSize, uwuKey)
                lastLeftPressMs = now
            } else {
                rightStackSize = pushUniqueStack(rightSideStack, rightStackSize, uwuKey)
                lastRightPressMs = now
            }
            if (character == UwuCharacter.CAT) {
                mainHandler.removeCallbacks(waveExpireRunnable)
                mainHandler.postDelayed(waveExpireRunnable, WAVE_DURATION_MS)
            } else if (character == UwuCharacter.YOON) {
                recordClickForNervous(now)
            }
            headSlam = UwuKeyMapper.shouldHeadSlam(keyRefCounts, character)
        }
        invalidate()
    }

    private fun decrementKey(uwuKey: Int) {
        if (keyRefCounts[uwuKey] <= 0) return
        keyRefCounts[uwuKey]--
        if (keyRefCounts[uwuKey] == 0) {
            if (UwuKeyMapper.isViewerLeftSideKey(uwuKey, character)) {
                leftStackSize = removeFromStack(leftSideStack, leftStackSize, uwuKey)
            } else {
                rightStackSize = removeFromStack(rightSideStack, rightStackSize, uwuKey)
            }
            headSlam = UwuKeyMapper.shouldHeadSlam(keyRefCounts, character)
        }
        invalidate()
    }

    private fun pushUniqueStack(stack: IntArray, size: Int, value: Int): Int {
        val newSize = removeFromStack(stack, size, value)
        if (newSize < stack.size) {
            stack[newSize] = value
            return newSize + 1
        }
        return newSize
    }

    private fun removeFromStack(stack: IntArray, size: Int, value: Int): Int {
        for (i in 0 until size) {
            if (stack[i] == value) {
                for (j in i until size - 1) {
                    stack[j] = stack[j + 1]
                }
                return size - 1
            }
        }
        return size
    }

    private fun recordClickForNervous(nowMs: Long) {
        clickTimestamps[clickHead] = nowMs
        clickHead = (clickHead + 1) and CLICK_BUFFER_MASK
        if (clickHead == clickTail) {
            clickTail = (clickTail + 1) and CLICK_BUFFER_MASK
        }
        val activeWindow = evaluateNervousState(nowMs)
        if (activeWindow && !nervousDecayScheduled) {
            nervousDecayScheduled = true
            mainHandler.postDelayed(nervousDecayRunnable, NERVOUS_DECAY_INTERVAL_MS)
        }
    }

    private fun evaluateNervousState(nowMs: Long): Boolean {
        while (clickTail != clickHead && nowMs - clickTimestamps[clickTail] > NERVOUS_WINDOW_MS) {
            clickTail = (clickTail + 1) and CLICK_BUFFER_MASK
        }
        val kps = (clickHead - clickTail) and CLICK_BUFFER_MASK
        val estimatedBpm = kps * 60f
        val nextNervous = character == UwuCharacter.YOON && estimatedBpm >= nervousBpmThreshold
        if (nextNervous != isNervous) {
            isNervous = nextNervous
            if (isNervous) isWinking = false
            invalidate()
        }
        return clickTail != clickHead
    }

    private fun clearClickWindow() {
        clickHead = 0
        clickTail = 0
        nervousDecayScheduled = false
        mainHandler.removeCallbacks(nervousDecayRunnable)
        isNervous = false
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
        if (visibility == VISIBLE) {
            requestBitmapsAsync()
        }
        updateWinkLoopState()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (isAttachedToWindow && isShown) {
            requestBitmapsAsync()
        }
        updateWinkLoopState()
    }

    override fun onDetachedFromWindow() {
        stopWinkLoop()
        mainHandler.removeCallbacks(waveExpireRunnable)
        mainHandler.removeCallbacks(nervousDecayRunnable)
        nervousDecayScheduled = false
        super.onDetachedFromWindow()
    }

    private fun updateWinkLoopState() {
        if (isAttachedToWindow && isShown) {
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
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val vp = currentViewport()
        val hasBg = Color.alpha(backgroundColor) > 0
        val bundle = activeBundle
        if (bundle == null || bundle.character != character || bundle.hideTable != hideTable) {
            requestBitmapsAsync()
            if (hasBg) {
                bgPaint.color = backgroundColor
                canvas.drawRect(0f, 0f, w, h, bgPaint)
            }
            return
        }

        canvas.save()
        if (hasBg) {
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
            UwuCharacter.LINE -> drawLineCharacter(canvas, bundle)
            UwuCharacter.CAT -> drawCatCharacter(canvas, bundle)
            UwuCharacter.YOON -> drawYoonCharacter(canvas, bundle)
            UwuCharacter.DELEBI -> drawDelebiCharacter(canvas, bundle)
        }

        canvas.restore()
    }

    private fun drawSprite(canvas: Canvas, bmp: Bitmap?, x: Float, y: Float) {
        if (bmp == null || bmp.isRecycled) return
        spriteDstRect.set(x, y, x + bmp.width, y + bmp.height)
        canvas.drawBitmap(bmp, null, spriteDstRect, bitmapPaint)
    }

    private fun drawSprite(canvas: Canvas, bmp: Bitmap?, pos: UwuPos) {
        drawSprite(canvas, bmp, pos.x, pos.y)
    }

    private fun drawLineCharacter(canvas: Canvas, b: SpriteBundle) {
        if (headSlam) {
            if (!hideTable) drawSprite(canvas, b.table, 0f, 0f)
            drawSprite(canvas, b.piano, 0f, 0f)
            drawPressedKeyHighlights(canvas, b, UwuKeyMapper.KEY_SPECS)
            drawSprite(canvas, b.bodySmash, 0f, 0f)
            return
        }

        val body = if (isWinking) b.bodyWink else b.bodyIdle
        drawSprite(canvas, body, 0f, 0f)
        drawSprite(canvas, b.piano, 0f, 0f)
        drawPressedKeyHighlights(canvas, b, UwuKeyMapper.KEY_SPECS)

        val lastLeftKey = if (leftStackSize > 0) leftSideStack[leftStackSize - 1] else -1
        val leftHandBmp = if (lastLeftKey != -1) {
            b.pressedHands.getOrNull(lastLeftKey - 1)
        } else {
            b.unpressedLeftHalf
        }
        drawSprite(canvas, leftHandBmp, 0f, 0f)

        val lastRightKey = if (rightStackSize > 0) rightSideStack[rightStackSize - 1] else -1
        val rightHandBmp = if (lastRightKey != -1) {
            b.pressedHands.getOrNull(lastRightKey - 1)
        } else {
            b.unpressedRightHalf
        }
        drawSprite(canvas, rightHandBmp, UwuKeyMapper.RIGHT_HALF_OFFSET_X, 0f)
    }

    private fun drawCatCharacter(canvas: Canvas, b: SpriteBundle) {
        if (!hideTable) {
            drawSprite(canvas, b.table, 0f, 0f)
        }
        val body = if (isWinking || headSlam) b.bodyWink else b.bodyIdle
        drawSprite(canvas, body, 0f, UwuKeyMapper.CAT_OFFSET_Y)
        drawSprite(canvas, b.piano, 0f, 0f)
        drawPressedKeyHighlights(canvas, b, UwuKeyMapper.KEY_SPECS)

        val now = if (leftStackSize > 0 || rightStackSize > 0) SystemClock.uptimeMillis() else 0L
        val leftPaw = if (leftStackSize > 0) {
            if (now - lastLeftPressMs < WAVE_DURATION_MS) b.catPressedLeftHalfWave else b.pressedHands[0]
        } else {
            b.unpressedLeftHalf
        }
        drawSprite(canvas, leftPaw, 0f, UwuKeyMapper.CAT_OFFSET_Y)

        val rightPaw = if (rightStackSize > 0) {
            if (now - lastRightPressMs < WAVE_DURATION_MS) b.catPressedRightHalfWave else b.pressedHands[1]
        } else {
            b.unpressedRightHalf
        }
        drawSprite(canvas, rightPaw, UwuKeyMapper.RIGHT_HALF_OFFSET_X, UwuKeyMapper.CAT_OFFSET_Y)
    }

    private fun drawYoonCharacter(canvas: Canvas, b: SpriteBundle) {
        if (!hideTable) {
            drawSprite(canvas, b.table, UwuKeyMapper.YOON_DESK_POS)
        }
        if (headSlam) {
            drawSprite(canvas, b.piano, UwuKeyMapper.YOON_PIANO_POS)
            drawPressedKeyHighlights(canvas, b, UwuKeyMapper.YOON_KEY_SPECS)
            drawSprite(canvas, b.bodySmash, UwuKeyMapper.YOON_SMASH_POS)
            return
        }

        when {
            isNervous -> drawSprite(canvas, b.bodyNervous, UwuKeyMapper.YOON_NERVOUS_POS)
            isWinking -> drawSprite(canvas, b.bodyWink, UwuKeyMapper.YOON_WINK_POS)
            else -> drawSprite(canvas, b.bodyIdle, UwuKeyMapper.YOON_IDLE_POS)
        }
        drawSprite(canvas, b.piano, UwuKeyMapper.YOON_PIANO_POS)
        drawPressedKeyHighlights(canvas, b, UwuKeyMapper.YOON_KEY_SPECS)
        drawTrimmedHands(canvas, b, UwuKeyMapper.YOON_HAND_SPECS, UwuKeyMapper.YOON_UNPRESSED_LEFT_POS, UwuKeyMapper.YOON_UNPRESSED_RIGHT_POS)
    }

    private fun drawDelebiCharacter(canvas: Canvas, b: SpriteBundle) {
        if (headSlam) {
            drawSprite(canvas, b.piano, UwuKeyMapper.DELEBI_PIANO_POS)
            drawPressedKeyHighlights(canvas, b, UwuKeyMapper.DELEBI_KEY_SPECS)
            drawSprite(canvas, b.bodySmash, UwuKeyMapper.DELEBI_SMASH_POS)
            return
        }

        if (isWinking) {
            drawSprite(canvas, b.bodyWink, UwuKeyMapper.DELEBI_WINK_POS)
        } else {
            drawSprite(canvas, b.bodyIdle, UwuKeyMapper.DELEBI_IDLE_POS)
        }
        drawSprite(canvas, b.piano, UwuKeyMapper.DELEBI_PIANO_POS)
        drawPressedKeyHighlights(canvas, b, UwuKeyMapper.DELEBI_KEY_SPECS)
        drawTrimmedHands(canvas, b, UwuKeyMapper.DELEBI_HAND_SPECS, UwuKeyMapper.DELEBI_UNPRESSED_LEFT_POS, UwuKeyMapper.DELEBI_UNPRESSED_RIGHT_POS)
    }

    private fun drawTrimmedHands(
        canvas: Canvas,
        b: SpriteBundle,
        handSpecs: Array<UwuKeyDrawSpec>,
        unpressedLeftPos: UwuPos,
        unpressedRightPos: UwuPos
    ) {
        val lastLeftKey = if (leftStackSize > 0) leftSideStack[leftStackSize - 1] else -1
        if (lastLeftKey != -1) {
            val spec = handSpecs.getOrNull(lastLeftKey - 1)
            if (spec != null) {
                drawSprite(canvas, b.pressedHands.getOrNull(lastLeftKey - 1), spec.x.toFloat(), spec.y.toFloat())
            }
        } else {
            drawSprite(canvas, b.unpressedLeftHalf, unpressedLeftPos)
        }

        val lastRightKey = if (rightStackSize > 0) rightSideStack[rightStackSize - 1] else -1
        if (lastRightKey != -1) {
            val spec = handSpecs.getOrNull(lastRightKey - 1)
            if (spec != null) {
                drawSprite(canvas, b.pressedHands.getOrNull(lastRightKey - 1), spec.x.toFloat(), spec.y.toFloat())
            }
        } else {
            drawSprite(canvas, b.unpressedRightHalf, unpressedRightPos)
        }
    }

    private fun drawPressedKeyHighlights(canvas: Canvas, b: SpriteBundle, specs: Array<UwuKeyDrawSpec>) {
        for (i in specs.indices) {
            if (keyRefCounts[i + 1] <= 0) continue
            val spec = specs[i]
            drawSprite(canvas, b.keys[i], spec.x.toFloat(), spec.y.toFloat())
        }
    }

    private fun requestBitmapsAsync() {
        val targetChar = character
        val targetHideTable = hideTable
        val current = activeBundle
        if (current != null && current.character == targetChar && current.hideTable == targetHideTable) {
            loadGeneration.incrementAndGet()
            inFlightChar = null
            inFlightHideTable = null
            return
        }
        if (inFlightChar == targetChar && inFlightHideTable == targetHideTable) {
            return
        }

        val reuseSameChar = current != null && current.character == targetChar
        inFlightChar = targetChar
        inFlightHideTable = targetHideTable
        val gen = loadGeneration.incrementAndGet()
        val res = resources

        decodeExecutor.execute {
            if (gen != loadGeneration.get()) return@execute

            val decodeOpts = BitmapFactory.Options().apply {
                inScaled = false
                inDensity = 0
                inTargetDensity = 0
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            fun decode(@DrawableRes resId: Int): Bitmap? {
                if (gen != loadGeneration.get()) return null
                return BitmapFactory.decodeResource(res, resId, decodeOpts)?.apply {
                    density = Bitmap.DENSITY_NONE
                    prepareToDraw()
                }
            }

            if (reuseSameChar) {
                // Fast selective delta decode when only hideTable toggled on the same character.
                var newTable: Bitmap? = null
                var newBodyIdle: Bitmap? = null
                var newBodyWink: Bitmap? = null
                var replaceIdleAndWink = false

                when (targetChar) {
                    UwuCharacter.LINE -> {
                        replaceIdleAndWink = true
                        newTable = if (targetHideTable) null else decode(R.drawable.uwu_table)
                        newBodyIdle = decode(if (targetHideTable) R.drawable.uwu_line_idle else R.drawable.uwu_line_table)
                        newBodyWink = decode(if (targetHideTable) R.drawable.uwu_line_wink else R.drawable.uwu_line_table_wink)
                    }
                    UwuCharacter.CAT -> {
                        replaceIdleAndWink = true
                        newTable = if (targetHideTable) null else decode(R.drawable.uwu_table)
                        newBodyIdle = decode(if (targetHideTable) R.drawable.uwu_cat_idle else R.drawable.uwu_cat_table)
                        newBodyWink = decode(if (targetHideTable) R.drawable.uwu_cat_wink else R.drawable.uwu_cat_table_wink)
                    }
                    UwuCharacter.YOON -> {
                        newTable = if (targetHideTable) null else decode(R.drawable.uwu_yoon_desk)
                    }
                    UwuCharacter.DELEBI -> Unit
                }

                if (gen != loadGeneration.get()) {
                    newTable?.recycle()
                    newBodyIdle?.recycle()
                    newBodyWink?.recycle()
                    return@execute
                }

                mainHandler.post {
                    if (gen != loadGeneration.get() || activeBundle !== current) {
                        newTable?.recycle()
                        newBodyIdle?.recycle()
                        newBodyWink?.recycle()
                        return@post
                    }
                    inFlightChar = null
                    inFlightHideTable = null
                    val oldTable = current.table
                    val oldIdle = current.bodyIdle
                    val oldWink = current.bodyWink

                    activeBundle = SpriteBundle(
                        character = targetChar,
                        hideTable = targetHideTable,
                        piano = current.piano,
                        table = newTable,
                        keys = current.keys,
                        bodyIdle = if (replaceIdleAndWink) newBodyIdle else current.bodyIdle,
                        bodyWink = if (replaceIdleAndWink) newBodyWink else current.bodyWink,
                        bodyNervous = current.bodyNervous,
                        bodySmash = current.bodySmash,
                        unpressedLeftHalf = current.unpressedLeftHalf,
                        unpressedRightHalf = current.unpressedRightHalf,
                        pressedHands = current.pressedHands,
                        catPressedLeftHalfWave = current.catPressedLeftHalfWave,
                        catPressedRightHalfWave = current.catPressedRightHalfWave
                    )

                    if (oldTable !== newTable) oldTable?.recycle()
                    if (replaceIdleAndWink) {
                        if (oldIdle !== newBodyIdle) oldIdle?.recycle()
                        if (oldWink !== newBodyWink) oldWink?.recycle()
                    }
                    invalidate()
                }
                return@execute
            }

            // Full character bundle decode off the UI thread.
            val keys = arrayOfNulls<Bitmap>(UwuKeyMapper.TOTAL_UWU_KEYS)
            val hands = arrayOfNulls<Bitmap>(UwuKeyMapper.TOTAL_UWU_KEYS)
            var piano: Bitmap? = null
            var table: Bitmap? = null
            var bodyIdle: Bitmap? = null
            var bodyWink: Bitmap? = null
            var bodyNervous: Bitmap? = null
            var bodySmash: Bitmap? = null
            var unpressedLeft: Bitmap? = null
            var unpressedRight: Bitmap? = null
            var catLeftWave: Bitmap? = null
            var catRightWave: Bitmap? = null

            fun buildBundle() = SpriteBundle(
                character = targetChar,
                hideTable = targetHideTable,
                piano = piano,
                table = table,
                keys = keys,
                bodyIdle = bodyIdle,
                bodyWink = bodyWink,
                bodyNervous = bodyNervous,
                bodySmash = bodySmash,
                unpressedLeftHalf = unpressedLeft,
                unpressedRightHalf = unpressedRight,
                pressedHands = hands,
                catPressedLeftHalfWave = catLeftWave,
                catPressedRightHalfWave = catRightWave
            )

            when (targetChar) {
                UwuCharacter.LINE -> {
                    piano = decode(R.drawable.uwu_piano)
                    if (!targetHideTable) table = decode(R.drawable.uwu_table)
                    for (i in LINE_KEY_RES.indices) keys[i] = decode(LINE_KEY_RES[i])
                    bodyIdle = decode(if (targetHideTable) R.drawable.uwu_line_idle else R.drawable.uwu_line_table)
                    bodyWink = decode(if (targetHideTable) R.drawable.uwu_line_wink else R.drawable.uwu_line_table_wink)
                    bodySmash = decode(R.drawable.uwu_line_head)
                    unpressedLeft = decode(R.drawable.uwu_line_unpressed_right)
                    unpressedRight = decode(R.drawable.uwu_line_unpressed_left)
                    for (i in LINE_HAND_RES.indices) hands[i] = decode(LINE_HAND_RES[i])
                }
                UwuCharacter.CAT -> {
                    piano = decode(R.drawable.uwu_piano)
                    if (!targetHideTable) table = decode(R.drawable.uwu_table)
                    for (i in LINE_KEY_RES.indices) keys[i] = decode(LINE_KEY_RES[i])
                    bodyIdle = decode(if (targetHideTable) R.drawable.uwu_cat_idle else R.drawable.uwu_cat_table)
                    bodyWink = decode(if (targetHideTable) R.drawable.uwu_cat_wink else R.drawable.uwu_cat_table_wink)
                    unpressedLeft = decode(R.drawable.uwu_cat_unpressed_right)
                    unpressedRight = decode(R.drawable.uwu_cat_unpressed_left)
                    hands[0] = decode(R.drawable.uwu_cat_pressed_right)
                    hands[1] = decode(R.drawable.uwu_cat_pressed_left)
                    catLeftWave = decode(R.drawable.uwu_cat_pressed_right_wave)
                    catRightWave = decode(R.drawable.uwu_cat_pressed_left_wave)
                }
                UwuCharacter.YOON -> {
                    piano = decode(R.drawable.uwu_yoon_piano)
                    if (!targetHideTable) table = decode(R.drawable.uwu_yoon_desk)
                    for (i in YOON_KEY_RES.indices) keys[i] = decode(YOON_KEY_RES[i])
                    bodyIdle = decode(R.drawable.uwu_yoon_idle)
                    bodyWink = decode(R.drawable.uwu_yoon_wink)
                    bodyNervous = decode(R.drawable.uwu_yoon_nervous)
                    bodySmash = decode(R.drawable.uwu_yoon_smash)
                    unpressedLeft = decode(R.drawable.uwu_yoon_unpressed_left)
                    unpressedRight = decode(R.drawable.uwu_yoon_unpressed_right)
                    for (i in YOON_HAND_RES.indices) hands[i] = decode(YOON_HAND_RES[i])
                }
                UwuCharacter.DELEBI -> {
                    piano = decode(R.drawable.uwu_delebi_piano)
                    for (i in DELEBI_KEY_RES.indices) keys[i] = decode(DELEBI_KEY_RES[i])
                    bodyIdle = decode(R.drawable.uwu_delebi_idle)
                    bodyWink = decode(R.drawable.uwu_delebi_wink)
                    bodySmash = decode(R.drawable.uwu_delebi_smash)
                    unpressedLeft = decode(R.drawable.uwu_delebi_unpressed_left)
                    unpressedRight = decode(R.drawable.uwu_delebi_unpressed_right)
                    for (i in DELEBI_HAND_RES.indices) hands[i] = decode(DELEBI_HAND_RES[i])
                }
            }

            val bundle = buildBundle()
            if (gen != loadGeneration.get()) {
                bundle.recycleAll()
                return@execute
            }

            mainHandler.post {
                if (gen != loadGeneration.get()) {
                    bundle.recycleAll()
                    return@post
                }
                inFlightChar = null
                inFlightHideTable = null
                val previous = activeBundle
                activeBundle = bundle
                previous?.recycleAll()
                invalidate()
            }
        }
    }

    fun release() {
        stopWinkLoop()
        mainHandler.removeCallbacks(waveExpireRunnable)
        releaseAll()
        unloadBitmaps()
    }
}
