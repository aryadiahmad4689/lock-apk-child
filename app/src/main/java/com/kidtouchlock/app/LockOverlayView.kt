package com.kidtouchlock.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Full-screen transparent overlay that intercepts and blocks all touch events.
 * Tapping anywhere briefly reveals a subtle unlock badge in the top-right corner.
 * Holding the badge continuously for [holdDurationMs] unlocks the screen.
 */
class LockOverlayView(
    context: Context,
    private val holdDurationMs: Long,
    private val onUnlock: () -> Unit
) : FrameLayout(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val badgeContainer: LinearLayout
    private val ringButton: HoldRingButton
    private val hintText: TextView

    private var holdAnimator: ValueAnimator? = null
    private var isHolding = false
    private var isUnlocked = false

    private val hideBadgeRunnable = Runnable {
        if (!isHolding) {
            badgeContainer.animate()
                .alpha(0f)
                .setDuration(300L)
                .start()
        }
    }

    init {
        isClickable = true
        isFocusable = false
        setBackgroundColor(Color.TRANSPARENT)

        badgeContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            alpha = 0.85f
        }

        val buttonSizePx = dp(64)
        ringButton = HoldRingButton(context).apply {
            layoutParams = LinearLayout.LayoutParams(buttonSizePx, buttonSizePx)
        }

        val seconds = (holdDurationMs / 1000L).coerceAtLeast(1L)
        hintText = TextView(context).apply {
            text = context.getString(R.string.hold_to_unlock_short, seconds)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setShadowLayer(4f, 0f, 1f, Color.BLACK)
            setPadding(dp(6), dp(4), dp(6), dp(2))
            gravity = Gravity.CENTER
        }

        badgeContainer.addView(ringButton)
        badgeContainer.addView(hintText)

        val badgeParams = LayoutParams(
            LayoutParams.WRAP_CONTENT,
            LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.END
        ).apply {
            topMargin = dp(40)
            marginEnd = dp(16)
        }
        addView(badgeContainer, badgeParams)

        setupTouchHandlers()
        scheduleHideBadge(3000L)
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        val compat = WindowInsetsCompat.toWindowInsetsCompat(insets, this)
        val safeInsets = compat.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val params = badgeContainer.layoutParams as LayoutParams
        params.topMargin = maxOf(dp(24), safeInsets.top + dp(12))
        params.marginEnd = maxOf(dp(16), safeInsets.right + dp(12))
        badgeContainer.layoutParams = params
        return super.onApplyWindowInsets(insets)
    }

    private fun setupTouchHandlers() {
        // Consume every touch across the entire screen so YouTube receives nothing
        setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                revealBadgeTemporarily()
            }
            true
        }

        ringButton.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startHold()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (isHolding && !isPointInsideView(view, event.x, event.y)) {
                        cancelHold()
                    }
                    true
                }
                MotionEvent.ACTION_UP,
                MotionEvent.ACTION_CANCEL,
                MotionEvent.ACTION_POINTER_DOWN -> {
                    // Multi-touch (e.g., child slapping with whole hand) cancels hold
                    cancelHold()
                    true
                }
                else -> true
            }
        }
    }

    private fun isPointInsideView(view: View, x: Float, y: Float): Boolean {
        val slop = dp(12).toFloat()
        return x >= -slop && x <= view.width + slop && y >= -slop && y <= view.height + slop
    }

    private fun revealBadgeTemporarily() {
        mainHandler.removeCallbacks(hideBadgeRunnable)
        badgeContainer.animate().cancel()
        badgeContainer.animate()
            .alpha(0.85f)
            .setDuration(150L)
            .start()
        scheduleHideBadge(2500L)
    }

    private fun scheduleHideBadge(delayMs: Long) {
        mainHandler.removeCallbacks(hideBadgeRunnable)
        mainHandler.postDelayed(hideBadgeRunnable, delayMs)
    }

    private fun startHold() {
        if (isUnlocked) return
        isHolding = true
        mainHandler.removeCallbacks(hideBadgeRunnable)
        badgeContainer.animate().cancel()
        badgeContainer.alpha = 1f

        holdAnimator?.cancel()
        holdAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = holdDurationMs
            interpolator = LinearInterpolator()
            addUpdateListener { animator ->
                ringButton.progress = animator.animatedValue as Float
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false

                override fun onAnimationCancel(animation: Animator) {
                    cancelled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled && isHolding && !isUnlocked) {
                        isUnlocked = true
                        isHolding = false
                        onUnlock()
                    }
                }
            })
            start()
        }
    }

    private fun cancelHold() {
        if (!isHolding) return
        isHolding = false
        holdAnimator?.cancel()
        holdAnimator = null
        ringButton.progress = 0f
        scheduleHideBadge(2000L)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        mainHandler.removeCallbacksAndMessages(null)
        holdAnimator?.cancel()
        holdAnimator = null
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private class HoldRingButton(context: Context) : FrameLayout(context) {

        var progress: Float = 0f
            set(value) {
                field = value.coerceIn(0f, 1f)
                invalidate()
            }

        private val strokeWidthPx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, 4f, resources.displayMetrics
        )

        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(175, 24, 24, 28)
            style = Paint.Style.FILL
        }

        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(90, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = strokeWidthPx
        }

        private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = strokeWidthPx
        }

        private val arcBounds = RectF()

        init {
            setWillNotDraw(false)
            val iconSize = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 26f, resources.displayMetrics
            ).toInt()
            val icon = ImageView(context).apply {
                setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_lock))
                setColorFilter(Color.WHITE)
                layoutParams = LayoutParams(iconSize, iconSize, Gravity.CENTER)
            }
            addView(icon)
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val cy = height / 2f
            val radius = (minOf(width, height) / 2f) - strokeWidthPx
            canvas.drawCircle(cx, cy, radius, bgPaint)

            arcBounds.set(cx - radius, cy - radius, cx + radius, cy + radius)
            canvas.drawOval(arcBounds, trackPaint)
            if (progress > 0f) {
                canvas.drawArc(arcBounds, -90f, 360f * progress, false, progressPaint)
            }
        }
    }
}
