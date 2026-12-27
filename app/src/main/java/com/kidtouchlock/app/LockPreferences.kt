package com.kidtouchlock.app

import android.content.Context
import android.content.SharedPreferences

class LockPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var showFloatingButton: Boolean
        get() = prefs.getBoolean(KEY_SHOW_FLOATING_BUTTON, true)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_FLOATING_BUTTON, value).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean(KEY_KEEP_SCREEN_ON, true)
        set(value) = prefs.edit().putBoolean(KEY_KEEP_SCREEN_ON, value).apply()

    var holdDurationSeconds: Int
        get() = prefs.getInt(KEY_HOLD_DURATION_SECONDS, 3).coerceIn(2, 5)
        set(value) = prefs.edit().putInt(KEY_HOLD_DURATION_SECONDS, value.coerceIn(2, 5)).apply()

    var lockVolumeKeys: Boolean
        get() = prefs.getBoolean(KEY_LOCK_VOLUME_KEYS, false)
        set(value) = prefs.edit().putBoolean(KEY_LOCK_VOLUME_KEYS, value).apply()

    var blockNotificationShade: Boolean
        get() = prefs.getBoolean(KEY_BLOCK_NOTIFICATION_SHADE, true)
        set(value) = prefs.edit().putBoolean(KEY_BLOCK_NOTIFICATION_SHADE, value).apply()

    var allowNotificationUnlock: Boolean
        get() = prefs.getBoolean(KEY_ALLOW_NOTIFICATION_UNLOCK, false)
        set(value) = prefs.edit().putBoolean(KEY_ALLOW_NOTIFICATION_UNLOCK, value).apply()

    var lastLaunchedPackage: String?
        get() = prefs.getString(KEY_LAST_LAUNCHED_PACKAGE, null)
        set(value) = prefs.edit().putString(KEY_LAST_LAUNCHED_PACKAGE, value).apply()

    companion object {
        private const val PREFS_NAME = "kid_touch_lock_prefs"
        private const val KEY_SHOW_FLOATING_BUTTON = "show_floating_button"
        private const val KEY_KEEP_SCREEN_ON = "keep_screen_on"
        private const val KEY_HOLD_DURATION_SECONDS = "hold_duration_seconds"
        private const val KEY_LOCK_VOLUME_KEYS = "lock_volume_keys"
        private const val KEY_BLOCK_NOTIFICATION_SHADE = "block_notification_shade"
        private const val KEY_ALLOW_NOTIFICATION_UNLOCK = "allow_notification_unlock"
        private const val KEY_LAST_LAUNCHED_PACKAGE = "last_launched_package"
    }
}
