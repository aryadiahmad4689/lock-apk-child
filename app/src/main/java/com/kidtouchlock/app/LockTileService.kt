package com.kidtouchlock.app

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

/**
 * Quick Settings Tile so parents can lock/unlock the screen directly from Android's quick panel.
 */
class LockTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileUi()
    }

    override fun onClick() {
        super.onClick()
        val hasPermission = Settings.canDrawOverlays(this) ||
            KidLockAccessibilityService.instance != null
        if (!hasPermission) {
            openMainActivity()
            return
        }

        val action = if (LockStateManager.isScreenLocked) {
            TouchLockService.ACTION_UNLOCK
        } else {
            TouchLockService.ACTION_LOCK
        }

        val intent = Intent(this, TouchLockService::class.java).apply {
            this.action = action
        }
        ContextCompat.startForegroundService(this, intent)
        updateTileUi()
    }

    private fun openMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pendingIntent = PendingIntent.getActivity(
                this,
                200,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            startActivityAndCollapse(pendingIntent)
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTileUi() {
        val tile = qsTile ?: return
        tile.state = if (LockStateManager.isScreenLocked) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = if (LockStateManager.isScreenLocked) {
                getString(R.string.tile_subtitle_locked)
            } else {
                getString(R.string.tile_subtitle_ready)
            }
        }
        tile.updateTile()
    }

    companion object {
        fun requestTileSync(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, LockTileService::class.java)
                )
            }
        }
    }
}
