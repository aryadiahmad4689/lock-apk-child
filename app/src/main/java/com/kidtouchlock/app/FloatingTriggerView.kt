package com.kidtouchlock.app

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.core.content.ContextCompat
import kotlin.math.abs

/**
 * Small draggable floating button visible while standby mode is active.
 * Single tap immediately locks the screen; drag repositions it anywhere on screen.
 */
class FloatingTriggerView(
    context: Context,
    private val windowManager: WindowManager,
    private val layoutParams: WindowManager.LayoutParams,
    private val onLockClicked: () -> Unit
) : FrameLayout(context) {

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isDragging = false

    init {
        val sizePx = dp(54)
        val iconSizePx = dp(26)

        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(215, 15, 23, 42))
            setStroke(dp(2), Color.parseColor("#38BDF8"))
        }
        elevation = dp(6).toFloat()

        val icon = ImageView(context).apply {
            setImageDrawable(ContextCompat.getDrawable(context, R.drawable.ic_lock))
            setColorFilter(Color.WHITE)
            contentDescription = context.getString(R.string.action_lock_screen)
            layoutParams = LayoutParams(iconSizePx, iconSizePx, Gravity.CENTER)
        }
        addView(icon)

        minimumWidth = sizePx
        minimumHeight = sizePx
        alpha = 0.85f

        setOnTouchListener { _, event -> handleTouch(event) }
    }

    private fun handleTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                initialX = layoutParams.x
                initialY = layoutParams.y
                initialTouchX = event.rawX
                initialTouchY = event.rawY
                isDragging = false
                alpha = 1f
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - initialTouchX).toInt()
                val dy = (event.rawY - initialTouchY).toInt()
                if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                    isDragging = true
                }
                if (isDragging) {
                    // Gravity is TOP | END, so x increases toward the left
                    layoutParams.x = (initialX - dx).coerceAtLeast(0)
                    layoutParams.y = (initialY + dy).coerceAtLeast(0)
                    runCatching {
                        windowManager.updateViewLayout(this, layoutParams)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                alpha = 0.85f
                if (!isDragging) {
                    onLockClicked()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                alpha = 0.85f
                isDragging = false
                return true
            }
        }
        return false
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }
}
