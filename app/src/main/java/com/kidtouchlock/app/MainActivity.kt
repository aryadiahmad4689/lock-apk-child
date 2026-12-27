package com.kidtouchlock.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.ChipGroup
import com.google.android.material.materialswitch.MaterialSwitch

class MainActivity : AppCompatActivity(), LockStateManager.Listener {

    private lateinit var prefs: LockPreferences

    private lateinit var tvStatus: TextView
    private lateinit var btnOpenYouTube: MaterialButton
    private lateinit var btnOpenYouTubeKids: MaterialButton
    private lateinit var btnToggleService: MaterialButton

    private lateinit var tvOverlayStatus: TextView
    private lateinit var btnGrantOverlay: MaterialButton
    private lateinit var tvAccessibilityStatus: TextView
    private lateinit var btnGrantAccessibility: MaterialButton
    private lateinit var tvRestrictedHint: TextView
    private lateinit var btnAppInfo: MaterialButton
    private lateinit var rowNotifPermission: View
    private lateinit var tvNotifStatus: TextView
    private lateinit var btnGrantNotif: MaterialButton

    private lateinit var switchFloating: MaterialSwitch
    private lateinit var switchKeepScreenOn: MaterialSwitch
    private lateinit var switchBlockShade: MaterialSwitch
    private lateinit var switchLockVolume: MaterialSwitch
    private lateinit var switchNotifUnlock: MaterialSwitch
    private lateinit var chipGroupDuration: ChipGroup

    private val requestNotifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            refreshPermissionUi()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = LockPreferences(this)

        val rootScroll = findViewById<View>(R.id.rootScroll)
        ViewCompat.setOnApplyWindowInsetsListener(rootScroll) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        bindViews()
        loadSettingsIntoUi()
        bindActions()
    }

    override fun onStart() {
        super.onStart()
        LockStateManager.addListener(this)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionUi()
    }

    override fun onStop() {
        LockStateManager.removeListener(this)
        super.onStop()
    }

    override fun onLockStateChanged(isServiceRunning: Boolean, isScreenLocked: Boolean) {
        when {
            isScreenLocked -> {
                tvStatus.text = getString(R.string.status_locked)
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_locked))
                btnToggleService.text = getString(R.string.btn_unlock_now)
            }
            isServiceRunning -> {
                tvStatus.text = getString(R.string.status_standby)
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_ok))
                btnToggleService.text = getString(R.string.btn_stop_service)
            }
            else -> {
                tvStatus.text = getString(R.string.status_inactive)
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.text_primary))
                btnToggleService.text = getString(R.string.btn_start_standby)
            }
        }
    }

    private fun bindViews() {
        tvStatus = findViewById(R.id.tvStatus)
        btnOpenYouTube = findViewById(R.id.btnOpenYouTube)
        btnOpenYouTubeKids = findViewById(R.id.btnOpenYouTubeKids)
        btnToggleService = findViewById(R.id.btnToggleService)

        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)
        btnGrantAccessibility = findViewById(R.id.btnGrantAccessibility)
        tvRestrictedHint = findViewById(R.id.tvRestrictedHint)
        btnAppInfo = findViewById(R.id.btnAppInfo)
        rowNotifPermission = findViewById(R.id.rowNotifPermission)
        tvNotifStatus = findViewById(R.id.tvNotifStatus)
        btnGrantNotif = findViewById(R.id.btnGrantNotif)

        switchFloating = findViewById(R.id.switchFloating)
        switchKeepScreenOn = findViewById(R.id.switchKeepScreenOn)
        switchBlockShade = findViewById(R.id.switchBlockShade)
        switchLockVolume = findViewById(R.id.switchLockVolume)
        switchNotifUnlock = findViewById(R.id.switchNotifUnlock)
        chipGroupDuration = findViewById(R.id.chipGroupDuration)
    }

    private fun loadSettingsIntoUi() {
        switchFloating.isChecked = prefs.showFloatingButton
        switchKeepScreenOn.isChecked = prefs.keepScreenOn
        switchBlockShade.isChecked = prefs.blockNotificationShade
        switchLockVolume.isChecked = prefs.lockVolumeKeys
        switchNotifUnlock.isChecked = prefs.allowNotificationUnlock

        val chipId = when (prefs.holdDurationSeconds) {
            2 -> R.id.chip2s
            5 -> R.id.chip5s
            else -> R.id.chip3s
        }
        chipGroupDuration.check(chipId)
    }

    private fun bindActions() {
        btnGrantOverlay.setOnClickListener { openOverlayPermissionSettings() }
        btnGrantAccessibility.setOnClickListener { openAccessibilitySettings() }
        btnAppInfo.setOnClickListener { openAppDetailsSettings() }

        btnGrantNotif.setOnClickListener {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        btnOpenYouTube.setOnClickListener {
            launchTargetApp(PKG_YOUTUBE, "YouTube")
        }

        btnOpenYouTubeKids.setOnClickListener {
            launchTargetApp(PKG_YOUTUBE_KIDS, "YouTube Kids")
        }

        btnToggleService.setOnClickListener {
            when {
                LockStateManager.isScreenLocked -> {
                    sendServiceAction(TouchLockService.ACTION_UNLOCK)
                }
                LockStateManager.isServiceRunning -> {
                    sendServiceAction(TouchLockService.ACTION_STOP)
                }
                else -> {
                    if (!ensureOverlayPermission()) return@setOnClickListener
                    sendServiceAction(TouchLockService.ACTION_START_STANDBY)
                }
            }
        }

        switchFloating.setOnCheckedChangeListener { _, isChecked ->
            prefs.showFloatingButton = isChecked
            notifySettingsChanged()
        }

        switchKeepScreenOn.setOnCheckedChangeListener { _, isChecked ->
            prefs.keepScreenOn = isChecked
            notifySettingsChanged()
        }

        switchBlockShade.setOnCheckedChangeListener { _, isChecked ->
            prefs.blockNotificationShade = isChecked
            notifySettingsChanged()
        }

        switchLockVolume.setOnCheckedChangeListener { _, isChecked ->
            prefs.lockVolumeKeys = isChecked
            notifySettingsChanged()
        }

        switchNotifUnlock.setOnCheckedChangeListener { _, isChecked ->
            prefs.allowNotificationUnlock = isChecked
            notifySettingsChanged()
        }

        chipGroupDuration.setOnCheckedStateChangeListener { _, checkedIds ->
            val seconds = when (checkedIds.firstOrNull()) {
                R.id.chip2s -> 2
                R.id.chip5s -> 5
                else -> 3
            }
            if (prefs.holdDurationSeconds != seconds) {
                prefs.holdDurationSeconds = seconds
                notifySettingsChanged()
            }
        }
    }

    private fun refreshPermissionUi() {
        val hasOverlay = Settings.canDrawOverlays(this)
        tvOverlayStatus.text = getString(
            if (hasOverlay) R.string.perm_granted else R.string.perm_missing
        )
        tvOverlayStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (hasOverlay) R.color.status_ok else R.color.status_warn
            )
        )
        btnGrantOverlay.isEnabled = !hasOverlay

        val hasAccessibility = KidLockAccessibilityService.isEnabledInSettings(this)
        tvAccessibilityStatus.text = getString(
            if (hasAccessibility) R.string.perm_granted else R.string.perm_missing
        )
        tvAccessibilityStatus.setTextColor(
            ContextCompat.getColor(
                this,
                if (hasAccessibility) R.color.status_ok else R.color.status_warn
            )
        )
        btnGrantAccessibility.isEnabled = !hasAccessibility

        val showRestrictedHelp = !hasAccessibility && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        tvRestrictedHint.visibility = if (showRestrictedHelp) View.VISIBLE else View.GONE
        btnAppInfo.visibility = if (showRestrictedHelp) View.VISIBLE else View.GONE

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            rowNotifPermission.visibility = View.VISIBLE
            val hasNotif = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            tvNotifStatus.text = getString(
                if (hasNotif) R.string.perm_granted else R.string.perm_missing
            )
            tvNotifStatus.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (hasNotif) R.color.status_ok else R.color.status_warn
                )
            )
            btnGrantNotif.isEnabled = !hasNotif
        } else {
            rowNotifPermission.visibility = View.GONE
        }
    }

    private fun ensureOverlayPermission(): Boolean {
        if (Settings.canDrawOverlays(this)) return true
        Toast.makeText(this, R.string.toast_need_overlay_permission, Toast.LENGTH_LONG).show()
        openOverlayPermissionSettings()
        return false
    }

    private fun openOverlayPermissionSettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun openAccessibilitySettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openAppDetailsSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:$packageName")
        )
        startActivity(intent)
    }

    private fun sendServiceAction(action: String) {
        val intent = Intent(this, TouchLockService::class.java).apply {
            this.action = action
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun notifySettingsChanged() {
        if (LockStateManager.isServiceRunning) {
            sendServiceAction(TouchLockService.ACTION_REFRESH_SETTINGS)
        }
    }

    private fun launchTargetApp(targetPackage: String, displayName: String) {
        if (!ensureOverlayPermission()) return
        prefs.lastLaunchedPackage = targetPackage
        KidLockAccessibilityService.lastUserAppPackage = targetPackage
        sendServiceAction(TouchLockService.ACTION_START_STANDBY)

        val launchIntent = packageManager.getLaunchIntentForPackage(targetPackage)
        if (launchIntent != null) {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launchIntent)
        } else {
            Toast.makeText(
                this,
                getString(R.string.toast_app_not_found, displayName),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    companion object {
        private const val PKG_YOUTUBE = "com.google.android.youtube"
        private const val PKG_YOUTUBE_KIDS = "com.google.android.apps.youtube.kids"
    }
}
