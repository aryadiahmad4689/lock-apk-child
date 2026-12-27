package com.kidtouchlock.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Accessibility Guard that powers:
 * 1. TYPE_ACCESSIBILITY_OVERLAY (highest non-system overlay layer on Android).
 * 2. Hardware / navigation key filtering (Back, Recents, Assistant, optional Volume).
 * 3. Anti-Home & Anti-Notification-Shade protection: if a child hits Home, Recents, or swipes
 *    down the notification shade while locked, immediately dismisses the shade and returns to
 *    the locked video app (YouTube / YouTube Kids / etc.).
 */
class KidLockAccessibilityService : AccessibilityService() {

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: LockPreferences
    private val mainHandler = Handler(Looper.getMainLooper())

    private var attachedOverlay: LockOverlayView? = null
    private var lastBounceTimeMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = LockPreferences(this)
        instance = this
        notifyStateChanged()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return
        }

        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString().orEmpty()

        // Never interfere with incoming phone calls or power-off menu
        if (isEmergencyOrCallWindow(pkg, cls)) {
            return
        }

        if (!LockStateManager.isScreenLocked) {
            // Track the last real user app so we know what to bounce back to when locked
            if (isTrackableUserApp(pkg)) {
                lastUserAppPackage = pkg
            }
            return
        }

        // --- Screen IS locked ---
        val targetPkg = lockedAppPackage ?: lastUserAppPackage ?: prefs.lastLaunchedPackage

        if (pkg == packageName) {
            return
        }

        if (pkg == "com.android.systemui") {
            val isShadeOrPanel = cls.contains("Shade", ignoreCase = true) ||
                cls.contains("Notification", ignoreCase = true) ||
                cls.contains("StatusBar", ignoreCase = true) ||
                cls.contains("QuickSettings", ignoreCase = true) ||
                cls.contains("Panel", ignoreCase = true)
            val isRecents = cls.contains("Recents", ignoreCase = true) ||
                cls.contains("Overview", ignoreCase = true)

            if (isShadeOrPanel && prefs.blockNotificationShade && !prefs.allowNotificationUnlock) {
                dismissNotificationShade()
                reassertOverlayImmersive()
            } else if (isRecents) {
                bounceBackToLockedApp(targetPkg)
            }
            return
        }

        // Child pressed Home or switched to Launcher / another app — snap right back!
        if (targetPkg != null && pkg != targetPkg) {
            bounceBackToLockedApp(targetPkg)
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!LockStateManager.isScreenLocked) {
            return super.onKeyEvent(event)
        }

        return when (event.keyCode) {
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_APP_SWITCH,
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_ASSIST,
            KeyEvent.KEYCODE_VOICE_ASSIST,
            KeyEvent.KEYCODE_SEARCH -> true

            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE -> prefs.lockVolumeKeys

            else -> super.onKeyEvent(event)
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanupAndDisconnect()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanupAndDisconnect()
        super.onDestroy()
    }

    fun attachLockOverlay(view: LockOverlayView, params: WindowManager.LayoutParams): Boolean {
        return runCatching {
            params.type = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            windowManager.addView(view, params)
            attachedOverlay = view
            true
        }.getOrDefault(false)
    }

    fun detachLockOverlay(view: View) {
        runCatching { windowManager.removeViewImmediate(view) }
        if (attachedOverlay === view) {
            attachedOverlay = null
        }
    }

    private fun dismissNotificationShade() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        } else {
            performGlobalAction(GLOBAL_ACTION_BACK)
        }
    }

    private fun bounceBackToLockedApp(targetPkg: String?) {
        if (targetPkg.isNullOrBlank()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastBounceTimeMs < 350L) return
        lastBounceTimeMs = now

        mainHandler.post {
            if (!LockStateManager.isScreenLocked) return@post
            val launchIntent = packageManager.getLaunchIntentForPackage(targetPkg) ?: return@post
            launchIntent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            runCatching { startActivity(launchIntent) }
            reassertOverlayImmersive()
        }
    }

    private fun reassertOverlayImmersive() {
        mainHandler.postDelayed({
            attachedOverlay?.applyImmersiveMode()
        }, 120L)
    }

    private fun isTrackableUserApp(pkg: String): Boolean {
        if (pkg == packageName) return false
        if (pkg == "com.android.systemui") return false
        if (pkg == "android") return false
        if (pkg.contains("inputmethod", ignoreCase = true)) return false
        if (pkg.contains("keyboard", ignoreCase = true)) return false
        if (pkg.contains("launcher", ignoreCase = true)) return false
        if (pkg.contains("trebuchet", ignoreCase = true)) return false
        if (pkg == "com.miui.home" || pkg == "com.sec.android.app.launcher") return false
        return true
    }

    private fun isEmergencyOrCallWindow(pkg: String, cls: String): Boolean {
        if (cls.contains("GlobalActions", ignoreCase = true)) return true
        if (cls.contains("PowerMenu", ignoreCase = true)) return true
        if (pkg.contains("incallui", ignoreCase = true)) return true
        if (pkg.contains("telecom", ignoreCase = true)) return true
        if (pkg.contains("emergency", ignoreCase = true)) return true
        return false
    }

    private fun cleanupAndDisconnect() {
        mainHandler.removeCallbacksAndMessages(null)
        attachedOverlay?.let { view ->
            runCatching { windowManager.removeViewImmediate(view) }
        }
        attachedOverlay = null
        lockedAppPackage = null
        if (instance === this) {
            instance = null
        }
        notifyStateChanged()
    }

    private fun notifyStateChanged() {
        // TouchLockService listens or MainActivity re-checks onResume
    }

    companion object {
        @Volatile
        var instance: KidLockAccessibilityService? = null
            private set

        @Volatile
        var lastUserAppPackage: String? = null

        @Volatile
        var lockedAppPackage: String? = null

        fun isEnabledInSettings(context: Context): Boolean {
            if (instance != null) return true
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val expected = "${context.packageName}/${KidLockAccessibilityService::class.java.name}"
            val expectedShort = "${context.packageName}/.${KidLockAccessibilityService::class.java.simpleName}"
            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val component = splitter.next()
                if (component.equals(expected, ignoreCase = true) ||
                    component.equals(expectedShort, ignoreCase = true)
                ) {
                    return true
                }
            }
            return false
        }
    }
}
