package com.kidtouchlock.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat

class TouchLockService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: LockPreferences

    private var lockOverlayView: LockOverlayView? = null
    private var lockOverlayAttachedViaAccessibility = false
    private var floatingTriggerView: FloatingTriggerView? = null
    private var isLocked = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = LockPreferences(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()

        val action = intent?.action ?: ACTION_START_STANDBY
        if (action == ACTION_STOP) {
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAccessibility = KidLockAccessibilityService.instance != null
        if (!hasOverlay && !hasAccessibility) {
            Toast.makeText(this, R.string.toast_need_overlay_permission, Toast.LENGTH_LONG).show()
            stopServiceCleanly()
            return START_NOT_STICKY
        }

        when (action) {
            ACTION_START_STANDBY -> {
                if (!isLocked) {
                    syncFloatingTrigger()
                }
                publishState()
            }
            ACTION_LOCK -> {
                lockScreen()
            }
            ACTION_UNLOCK -> {
                unlockScreen(vibrate = true)
            }
            ACTION_TOGGLE_LOCK -> {
                if (isLocked) unlockScreen(vibrate = true) else lockScreen()
            }
            ACTION_REFRESH_SETTINGS -> {
                if (isLocked) {
                    removeLockOverlay()
                    showLockOverlay()
                } else {
                    syncFloatingTrigger()
                }
                publishState()
            }
        }

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        removeLockOverlay()
        removeFloatingTrigger()
        isLocked = false
        KidLockAccessibilityService.lockedAppPackage = null
        LockStateManager.update(serviceRunning = false, screenLocked = false)
        LockTileService.requestTileSync(this)
        super.onDestroy()
    }

    private fun lockScreen() {
        if (isLocked) return
        removeFloatingTrigger()

        // Snapshot whichever video app (YouTube / YouTube Kids / etc.) is currently in front
        KidLockAccessibilityService.lockedAppPackage =
            KidLockAccessibilityService.lastUserAppPackage ?: prefs.lastLaunchedPackage

        showLockOverlay()
        isLocked = true
        vibrateBrief(35L)
        publishState()
    }

    private fun unlockScreen(vibrate: Boolean) {
        if (!isLocked) return
        removeLockOverlay()
        isLocked = false
        KidLockAccessibilityService.lockedAppPackage = null
        if (vibrate) vibrateBrief(60L)
        syncFloatingTrigger()
        publishState()
    }

    private fun stopServiceCleanly() {
        removeLockOverlay()
        removeFloatingTrigger()
        isLocked = false
        KidLockAccessibilityService.lockedAppPackage = null
        LockStateManager.update(serviceRunning = false, screenLocked = false)
        LockTileService.requestTileSync(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun showLockOverlay() {
        if (lockOverlayView != null) return

        val holdDurationMs = prefs.holdDurationSeconds * 1000L
        val overlay = LockOverlayView(
            context = this,
            holdDurationMs = holdDurationMs,
            lockVolumeKeys = prefs.lockVolumeKeys,
            onUnlock = { unlockScreen(vibrate = true) }
        )

        // Intentionally focusable (NO FLAG_NOT_FOCUSABLE) so Sticky Immersive Mode hides the
        // navigation bar & status bar, and Back key / Back edge gestures are intercepted!
        @Suppress("DEPRECATION")
        var windowFlags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_FULLSCREEN

        if (prefs.keepScreenOn) {
            windowFlags = windowFlags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            windowFlags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                // Crucial on Android 11+: span full physical screen including status & nav bars!
                fitInsetsTypes = 0
            }
        }

        val accessibilityService = KidLockAccessibilityService.instance
        if (accessibilityService != null && accessibilityService.attachLockOverlay(overlay, params)) {
            lockOverlayView = overlay
            lockOverlayAttachedViaAccessibility = true
            return
        }

        if (Settings.canDrawOverlays(this)) {
            params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            windowManager.addView(overlay, params)
            lockOverlayView = overlay
            lockOverlayAttachedViaAccessibility = false
        }
    }

    private fun removeLockOverlay() {
        val view = lockOverlayView ?: return
        if (lockOverlayAttachedViaAccessibility) {
            KidLockAccessibilityService.instance?.detachLockOverlay(view)
                ?: runCatching { windowManager.removeViewImmediate(view) }
        } else {
            runCatching { windowManager.removeViewImmediate(view) }
        }
        lockOverlayView = null
        lockOverlayAttachedViaAccessibility = false
    }

    private fun syncFloatingTrigger() {
        if (prefs.showFloatingButton && !isLocked && Settings.canDrawOverlays(this)) {
            showFloatingTrigger()
        } else {
            removeFloatingTrigger()
        }
    }

    private fun showFloatingTrigger() {
        if (floatingTriggerView != null) return

        val sizePx = dp(54)
        val params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = dp(160)
        }

        val bubble = FloatingTriggerView(
            context = this,
            windowManager = windowManager,
            layoutParams = params,
            onLockClicked = { lockScreen() }
        )

        windowManager.addView(bubble, params)
        floatingTriggerView = bubble
    }

    private fun removeFloatingTrigger() {
        floatingTriggerView?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
        }
        floatingTriggerView = null
    }

    private fun publishState() {
        LockStateManager.update(serviceRunning = true, screenLocked = isLocked)
        LockTileService.requestTileSync(this)
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun ensureForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = servicePendingIntent(ACTION_STOP, REQ_STOP)

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(if (isLocked) R.drawable.ic_lock else R.drawable.ic_lock_open)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)

        if (isLocked) {
            builder
                .setContentTitle(getString(R.string.notif_title_locked))
                .setContentText(
                    getString(R.string.notif_text_locked, prefs.holdDurationSeconds)
                )
            if (prefs.allowNotificationUnlock) {
                val unlockIntent = servicePendingIntent(ACTION_UNLOCK, REQ_TOGGLE)
                builder.addAction(
                    R.drawable.ic_lock_open,
                    getString(R.string.action_unlock_screen),
                    unlockIntent
                )
            }
        } else {
            val lockIntent = servicePendingIntent(ACTION_LOCK, REQ_TOGGLE)
            builder
                .setContentTitle(getString(R.string.notif_title_standby))
                .setContentText(getString(R.string.notif_text_standby))
                .addAction(
                    R.drawable.ic_lock,
                    getString(R.string.action_lock_screen),
                    lockIntent
                )
                .addAction(
                    0,
                    getString(R.string.action_stop_service),
                    stopIntent
                )
        }

        return builder.build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, TouchLockService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun vibrateBrief(durationMs: Long) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            vibrator?.vibrate(
                VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
            )
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        const val ACTION_START_STANDBY = "com.kidtouchlock.app.ACTION_START_STANDBY"
        const val ACTION_LOCK = "com.kidtouchlock.app.ACTION_LOCK"
        const val ACTION_UNLOCK = "com.kidtouchlock.app.ACTION_UNLOCK"
        const val ACTION_TOGGLE_LOCK = "com.kidtouchlock.app.ACTION_TOGGLE_LOCK"
        const val ACTION_REFRESH_SETTINGS = "com.kidtouchlock.app.ACTION_REFRESH_SETTINGS"
        const val ACTION_STOP = "com.kidtouchlock.app.ACTION_STOP"

        private const val CHANNEL_ID = "kid_touch_lock_channel"
        private const val NOTIFICATION_ID = 1001
        private const val REQ_OPEN_APP = 10
        private const val REQ_TOGGLE = 11
        private const val REQ_STOP = 12
    }
}
