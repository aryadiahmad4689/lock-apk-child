package com.kidtouchlock.app

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Full-screen immersive touch-blocking overlay.
 *
 * - Uses near-zero non-transparent alpha (#01000000) so OEMs never treat it as touch-passthrough.
 * - Focusable + Sticky Immersive mode hides status bar and navigation bar (Home/Back/Recents).
 * - Blocks all touch/swipe events, Back key, and Android 13+ predictive Back edge gestures.
 * - Tapping anywhere briefly reveals a small unlock badge in the top-right corner;
 *   holding it continuously for [holdDurationMs] unlocks the screen.
 */
class LockOverlayView(
    context: Context,
    private val holdDurationMs: Long,
    private val lockVolumeKeys: Boolean,
    private val onUnlock: () -> Unit
) : FrameLayout(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val badgeContainer: LinearLayout
    private val ringButton: HoldRingButton
    private val hintText: TextView

    private var holdAnimator: ValueAnimator? = null
    private var isHolding = false
    private var isUnlocked = false
    private var backCallback: Any? = null

    private val hideBadgeRunnable = Runnable {
        if (!isHolding) {
            badgeContainer.animate()
                .alpha(0f)
                .setDuration(300L)
                .start()
        }
    }

    private val rehideSystemBarsRunnable = Runnable {
        applyImmersiveMode()
    }

    init {
        isClickable = true
        isFocusable = true
        isFocusableInTouchMode = true
        // Almost completely invisible (1/255 alpha) so video looks untouched,
        // while guaranteeing every Android OEM delivers touches to this view.
        setBackgroundColor(Color.argb(1, 0, 0, 0))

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

        setupRingTouchHandler()
        scheduleHideBadge(3000L)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        requestFocus()
        applyImmersiveMode()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback {
                // Swallow Back edge gesture completely
                revealBadgeTemporarily()
                applyImmersiveMode()
            }
            backCallback = callback
            findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_OVERLAY,
                callback
            )
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            applyImmersiveMode()
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val w = right - left
            val h = bottom - top
            if (w > 0 && h > 0) {
                val edgeWidth = dp(48)
                val exclHeight = minOf(dp(200), h)
                val centerTop = (h - exclHeight) / 2
                // Suppress Android Back edge gestures on left & right edges
                systemGestureExclusionRects = listOf(
                    Rect(0, centerTop, edgeWidth, centerTop + exclHeight),
                    Rect(w - edgeWidth, centerTop, w, centerTop + exclHeight)
                )
            }
        }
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

        // If transient system bars appear after an edge swipe, re-hide them right away
        mainHandler.removeCallbacks(rehideSystemBarsRunnable)
        mainHandler.postDelayed(rehideSystemBarsRunnable, 800L)

        return super.onApplyWindowInsets(insets)
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        // Allow touches aimed directly at the unlock ring button; block everything else
        val loc = IntArray(2)
        ringButton.getLocationOnScreen(loc)
        val x = ev.rawX
        val y = ev.rawY
        val insideRing = x >= loc[0] && x <= loc[0] + ringButton.width &&
            y >= loc[1] && y <= loc[1] + ringButton.height
        if (insideRing) {
            return false
        }
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            revealBadgeTemporarily()
            applyImmersiveMode()
        }
        // Always consume ALL touch & swipe events so underlying YouTube receives nothing
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        return when (event.keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_SEARCH,
            KeyEvent.KEYCODE_ASSIST,
            KeyEvent.KEYCODE_VOICE_ASSIST -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    revealBadgeTemporarily()
                    applyImmersiveMode()
                }
                true
            }
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (lockVolumeKeys) {
                    true
                } else {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        adjustMediaVolume(AudioManager.ADJUST_RAISE)
                    }
                    true
                }
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (lockVolumeKeys) {
                    true
                } else {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        adjustMediaVolume(AudioManager.ADJUST_LOWER)
                    }
                    true
                }
            }
            KeyEvent.KEYCODE_VOLUME_MUTE -> lockVolumeKeys
            else -> super.dispatchKeyEvent(event)
        }
    }

    fun applyImmersiveMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowInsetsController?.let { controller ->
                controller.hide(
                    WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
                )
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            systemUiVisibility = (
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                )
        }
    }

    private fun adjustMediaVolume(direction: Int) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audio.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
    }

    private fun setupRingTouchHandler() {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backCallback as? OnBackInvokedCallback)?.let { cb ->
                findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(cb)
            }
            backCallback = null
        }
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
