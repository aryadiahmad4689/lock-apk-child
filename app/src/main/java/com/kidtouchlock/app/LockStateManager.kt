package com.kidtouchlock.app

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArraySet

object LockStateManager {

    interface Listener {
        fun onLockStateChanged(isServiceRunning: Boolean, isScreenLocked: Boolean)
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<Listener>()

    @Volatile
    var isServiceRunning: Boolean = false
        private set

    @Volatile
    var isScreenLocked: Boolean = false
        private set

    fun update(serviceRunning: Boolean, screenLocked: Boolean) {
        isServiceRunning = serviceRunning
        isScreenLocked = screenLocked
        mainHandler.post {
            for (listener in listeners) {
                listener.onLockStateChanged(serviceRunning, screenLocked)
            }
        }
    }

    fun addListener(listener: Listener) {
        listeners.add(listener)
        listener.onLockStateChanged(isServiceRunning, isScreenLocked)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }
}
