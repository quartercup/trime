/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.TextView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.osfans.trime.data.prefs.AppPrefs
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max

open class GestureFrame(context: Context) : FrameLayout(context) {

    private var touchId = 0
    private var startX = 0f
    private var startY = 0f
    private var lastX = 0f
    private var startTime = 0L

    private var isLongPressed = false
    private var slideActivated = false
    private var swipeTriggered = false

    private var longPressJob: Job? = null
    private var repeatJob: Job? = null
    private var doubleTapJob: Job? = null

    private var lastTapTime = 0L
    private var lastSwipeBehavior: KeyBehavior = KeyBehavior.CLICK

    private val lifecycleScope by lazy {
        findViewTreeLifecycleOwner()?.lifecycleScope!!
    }

    var onClick: (() -> Unit)? = null
    var onDoubleClick: (() -> Unit)? = null
    var onLazyDoubleClick: (() -> Unit)? = null
    var onLongClick: (() -> Unit)? = null

    var onSwipeLeft: (() -> Unit)? = null
    var onSwipeRight: (() -> Unit)? = null
    var onSwipeUp: (() -> Unit)? = null
    var onSwipeDown: (() -> Unit)? = null

    var onSlide: ((delta: Int, x: Float, y: Float) -> Unit)? = null

    var onPress: (() -> Unit)? = null
    var onRelease: ((behavior: KeyBehavior, longPress: Boolean) -> Unit)? = null
    var onCancel: (() -> Unit)? = null
    var onMove: ((x: Float, y: Float, longPress: Boolean) -> Unit)? = null
    var onSwipe: ((behavior: KeyBehavior) -> Unit)? = null

    var isRepeatable = false
    var isSlideCursor = false
    var isSlideDelete = false

    var hasLongPress = false
    var hasDouble = false
    var hasLazyDouble = false
    var hasPopup = false

    // 统一极速自定义水波纹（与 KeyView 共享 key_ripple_duration 设置）
    var fastRippleEnabled = false
    private var fastRippleBaseColor = Color.WHITE
    private var fastRippleCornerPx = 0f
    private val fastRipplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fastRipplePath = Path()
    private val fastRippleRect = RectF()
    private var fastRippleActive = false
    private var fastRippleStartMs = 0L
    private var fastRippleX = 0f
    private var fastRippleY = 0f
    private var fastRippleMaxR = 0f

    fun applyFastRippleSurface(
        fillColor: Int,
        rippleBaseColor: Int,
        cornerRadiusPx: Float,
        borderColor: Int? = null,
        borderWidthPx: Int = 0,
    ) {
        fastRippleEnabled = true
        fastRippleBaseColor = rippleBaseColor
        fastRippleCornerPx = cornerRadiusPx
        background = if (fillColor == Color.TRANSPARENT && borderColor == null) {
            null
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = cornerRadiusPx
                setColor(fillColor)
                if (borderColor != null && borderWidthPx > 0) {
                    setStroke(borderWidthPx, borderColor)
                }
            }
        }
    }

    private fun triggerFastRipple(x: Float, y: Float) {
        if (!fastRippleEnabled) return
        val dur = keyRippleDurationPref.getValue()
        if (dur <= 0) return
        fastRippleX = x
        fastRippleY = y
        val w = width.toFloat()
        val h = height.toFloat()
        fastRippleMaxR = max(
            max(hypot(x, y), hypot(w - x, y)),
            max(hypot(x, h - y), hypot(w - x, h - y)),
        )
        fastRippleStartMs = SystemClock.uptimeMillis()
        fastRippleActive = true
        postInvalidateOnAnimation()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!fastRippleEnabled || !fastRippleActive) return
        val duration = keyRippleDurationPref.getValue()
        if (duration <= 0) {
            fastRippleActive = false
            return
        }
        val elapsed = SystemClock.uptimeMillis() - fastRippleStartMs
        if (elapsed >= duration) {
            fastRippleActive = false
            return
        }
        val progress = elapsed.toFloat() / duration.toFloat()
        val eased = 1f - (1f - progress) * (1f - progress)
        val radius = fastRippleMaxR * (0.25f + 0.75f * eased)
        val alpha = ((1f - progress) * 70f).toInt().coerceIn(0, 70)
        fastRipplePaint.color = Color.argb(
            alpha,
            Color.red(fastRippleBaseColor),
            Color.green(fastRippleBaseColor),
            Color.blue(fastRippleBaseColor),
        )
        fastRippleRect.set(0f, 0f, width.toFloat(), height.toFloat())
        fastRipplePath.reset()
        fastRipplePath.addRoundRect(fastRippleRect, fastRippleCornerPx, fastRippleCornerPx, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(fastRipplePath)
        canvas.drawCircle(fastRippleX, fastRippleY, radius, fastRipplePaint)
        canvas.restoreToCount(save)
        postInvalidateOnAnimation()
    }

    init {
        // disable system sound effect and haptic feedback
        isSoundEffectsEnabled = false
        isHapticFeedbackEnabled = false
        // avoid gaining focus unexpectedly
        isFocusable = false
        isFocusableInTouchMode = false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (!isEnabled) return false
                touchId = (touchId + 1) and 0xFFFF
                val currentTouchId = touchId
                startX = x
                startY = y
                lastX = startX
                startTime = SystemClock.elapsedRealtime()

                isLongPressed = false
                slideActivated = false
                swipeTriggered = false
                lastSwipeBehavior = KeyBehavior.CLICK

                drawableHotspotChanged(x, y)
                triggerFastRipple(x, y)
                isPressed = true
                if (vibrateOnKeyPress) InputFeedbackManager.keyPressVibrate(this)
                onPress?.invoke()

                if (hasLongPress || isRepeatable || hasPopup) {
                    startLongPressJob(currentTouchId)
                }

                return true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!isEnabled) return false
                drawableHotspotChanged(x, y)

                val dx = x - startX
                val dy = y - startY

                onMove?.invoke(x, y, isLongPressed)

                if ((isSlideCursor || isSlideDelete) && onSlide != null && !isLongPressed && swipeTravel > 0) {
                    if (!slideActivated) {
                        if (abs(dx) >= swipeTravel) {
                            slideActivated = true
                            lastX = startX
                        }
                    }

                    if (slideActivated) {
                        val step = getNStep(lastX, x, slideStepSize.toFloat())
                        if (step != 0) {
                            onSlide?.invoke(step, x, y)
                            lastX = x
                        }
                    }
                }

                if (!isLongPressed) {
                    val behavior = detectSwipe(dx, dy)
                    if (behavior != lastSwipeBehavior) {
                        lastSwipeBehavior = behavior
                        if (behavior != KeyBehavior.CLICK) {
                            onSwipe?.invoke(behavior)
                        }
                    }
                }

                return true
            }

            MotionEvent.ACTION_UP -> {
                isPressed = false
                if (vibrateOnKeyRelease) InputFeedbackManager.keyPressVibrate(this)
                cancelJobs()

                if (slideActivated) {
                    onSlide?.invoke(0, x, y)
                    onCancel?.invoke()
                    return true
                }

                if (isLongPressed) {
                    dispatchBehavior(KeyBehavior.LONG_CLICK, true)
                    return true
                }

                if (swipeTriggered) {
                    dispatchBehavior(lastSwipeBehavior, false)
                    return true
                }

                if (!hasDouble && !hasLazyDouble) {
                    dispatchBehavior(KeyBehavior.CLICK, false)
                    return true
                }

                val now = SystemClock.elapsedRealtime()
                val delta = now - lastTapTime
                if (delta <= doubleTapTimeout) {
                    lastTapTime = 0
                    doubleTapJob?.cancel()
                    if (hasDouble) {
                        dispatchBehavior(KeyBehavior.DOUBLE_CLICK, false)
                    } else {
                        dispatchBehavior(KeyBehavior.LAZY_DOUBLE_CLICK, false)
                    }
                } else {
                    lastTapTime = now
                    if (hasLazyDouble && !hasDouble) {
                        doubleTapJob = lifecycleScope.launch {
                            delay(doubleTapTimeout.toLong())
                            if (lastTapTime == now) {
                                lastTapTime = 0
                                dispatchBehavior(KeyBehavior.CLICK, false)
                            }
                        }
                    } else {
                        dispatchBehavior(KeyBehavior.CLICK, false)
                    }
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                isPressed = false
                cancelJobs()

                isLongPressed = false
                slideActivated = false
                swipeTriggered = false

                onCancel?.invoke()
                return true
            }
        }

        return true
    }

    private fun startLongPressJob(currentTouchId: Int) {
        longPressJob = lifecycleScope.launch {
            delay(longPressTimeout.toLong())
            if (touchId != currentTouchId) return@launch
            if (swipeTriggered || slideActivated) return@launch
            isLongPressed = true

            if (vibrateOnKeyPress) InputFeedbackManager.keyPressVibrate(this@GestureFrame, true)

            if (isRepeatable) {
                startRepeatJob()
            } else {
                performLongClick()
            }
        }
    }

    private fun startRepeatJob() {
        repeatJob = lifecycleScope.launch {
            try {
                while (true) {
                    if (vibrateOnKeyRepeat) InputFeedbackManager.keyPressVibrate(this@GestureFrame)
                    dispatchBehavior(KeyBehavior.CLICK, true)
                    delay(repeatInterval.toLong())
                }
            } finally {
                onCancel?.invoke()
            }
        }
    }

    private fun detectSwipe(dx: Float, dy: Float): KeyBehavior {
        val absDx = abs(dx)
        val absDy = abs(dy)

        val distance = if (absDx > absDy) absDx else absDy
        val elapsed = SystemClock.elapsedRealtime() - startTime

        val velocity = if (elapsed > 0) {
            (distance / elapsed) * 1000f
        } else {
            0f
        }

        val isSwipe =
            (swipeTravel > 0 && distance >= swipeTravel) ||
                (swipeVelocity > 0 && velocity >= swipeVelocity)
        swipeTriggered = isSwipe

        if (!isSwipe) return KeyBehavior.CLICK
        return if (absDx > absDy) {
            if (dx > 0) KeyBehavior.SWIPE_RIGHT else KeyBehavior.SWIPE_LEFT
        } else {
            if (dy > 0) KeyBehavior.SWIPE_DOWN else KeyBehavior.SWIPE_UP
        }
    }

    private fun dispatchBehavior(
        behavior: KeyBehavior,
        longPress: Boolean,
    ) {
        onRelease?.invoke(behavior, longPress)
        when (behavior) {
            KeyBehavior.CLICK -> performClick()
            KeyBehavior.DOUBLE_CLICK -> onDoubleClick?.invoke()
            KeyBehavior.LAZY_DOUBLE_CLICK -> onLazyDoubleClick?.invoke()
            KeyBehavior.SWIPE_LEFT -> onSwipeLeft?.invoke()
            KeyBehavior.SWIPE_RIGHT -> onSwipeRight?.invoke()
            KeyBehavior.SWIPE_UP -> onSwipeUp?.invoke()
            KeyBehavior.SWIPE_DOWN -> onSwipeDown?.invoke()
            else -> {}
        }
    }

    private fun cancelJobs() {
        longPressJob?.cancel()
        repeatJob?.cancel()
        doubleTapJob?.cancel()
    }

    fun getNStep(start: Float, end: Float, step: Float): Int = (if (start < end) 1 else -1) *
        floor(abs(end - start) / step).toInt()

    override fun setOnLongClickListener(l: OnLongClickListener?) {
        hasLongPress = l != null
        super.setOnLongClickListener(l)
    }

    override fun performClick(): Boolean {
        super.performClick()
        onClick?.invoke()
        return true
    }

    override fun performLongClick(): Boolean {
        val handled = super.performLongClick()
        onLongClick?.invoke()
        return handled || onLongClick != null
    }

    companion object {
        internal val keyRippleDurationPref = AppPrefs.defaultInstance().keyboard.keyRippleDuration
        private val swipeTravel by AppPrefs.defaultInstance().keyboard.swipeTravel
        private val swipeVelocity by AppPrefs.defaultInstance().keyboard.swipeVelocity
        private val longPressTimeout by AppPrefs.defaultInstance().keyboard.longPressTimeout
        private val repeatInterval by AppPrefs.defaultInstance().keyboard.repeatInterval
        private val doubleTapTimeout by AppPrefs.defaultInstance().keyboard.doubleTapTimeout
        private val slideStepSize by AppPrefs.defaultInstance().keyboard.slideStepSize
        private val vibrateOnKeyPress by AppPrefs.defaultInstance().keyboard.vibrateOnKeyPress
        private val vibrateOnKeyRelease by AppPrefs.defaultInstance().keyboard.vibrateOnKeyRelease
        private val vibrateOnKeyRepeat by AppPrefs.defaultInstance().keyboard.vibrateOnKeyRepeat
    }
}

/** 与 KeyView 共享 key_ripple_duration 的统一极速水波纹 TextView */
class FastRippleTextView(context: Context) : TextView(context) {
    private var rippleBaseColor = Color.WHITE
    private var cornerPx = 0f
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clipPath = Path()
    private val rect = RectF()
    private var rippleActive = false
    private var rippleStartMs = 0L
    private var rx = 0f
    private var ry = 0f
    private var maxR = 0f

    fun applyFastRippleSurface(
        fillColor: Int,
        rippleColor: Int,
        cornerRadiusPx: Float,
        borderColor: Int? = null,
        borderWidthPx: Int = 0,
    ) {
        rippleBaseColor = rippleColor
        cornerPx = cornerRadiusPx
        background = if (fillColor == Color.TRANSPARENT && borderColor == null) {
            null
        } else {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = cornerRadiusPx
                setColor(fillColor)
                if (borderColor != null && borderWidthPx > 0) {
                    setStroke(borderWidthPx, borderColor)
                }
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            val dur = GestureFrame.keyRippleDurationPref.getValue()
            if (dur > 0) {
                rx = event.x
                ry = event.y
                val w = width.toFloat()
                val h = height.toFloat()
                maxR = max(max(hypot(rx, ry), hypot(w - rx, ry)), max(hypot(rx, h - ry), hypot(w - rx, h - ry)))
                rippleStartMs = SystemClock.uptimeMillis()
                rippleActive = true
                postInvalidateOnAnimation()
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!rippleActive) return
        val duration = GestureFrame.keyRippleDurationPref.getValue()
        if (duration <= 0) {
            rippleActive = false
            return
        }
        val elapsed = SystemClock.uptimeMillis() - rippleStartMs
        if (elapsed >= duration) {
            rippleActive = false
            return
        }
        val progress = elapsed.toFloat() / duration.toFloat()
        val eased = 1f - (1f - progress) * (1f - progress)
        val radius = maxR * (0.25f + 0.75f * eased)
        val alpha = ((1f - progress) * 70f).toInt().coerceIn(0, 70)
        ripplePaint.color = Color.argb(
            alpha,
            Color.red(rippleBaseColor),
            Color.green(rippleBaseColor),
            Color.blue(rippleBaseColor),
        )
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        clipPath.reset()
        clipPath.addRoundRect(rect, cornerPx, cornerPx, Path.Direction.CW)
        val save = canvas.save()
        canvas.clipPath(clipPath)
        canvas.drawCircle(rx, ry, radius, ripplePaint)
        canvas.restoreToCount(save)
        postInvalidateOnAnimation()
    }
}
