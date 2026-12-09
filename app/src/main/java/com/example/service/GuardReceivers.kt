package com.example.service

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.example.R
import com.example.SelfGuardApplication
import com.example.data.GuardDecisionEngine
import com.example.data.GuardEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class GuardDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        GuardForegroundService.ensureRunning(context)
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val pending = goAsync()
        val app = SelfGuardApplication.instance
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = app.repository.snapshot.value.settings
                if (settings.antiSettingsView && settings.shieldEnabled) {
                    app.overlayManager.showBlockOverlay(
                        title = "Anti-Uninstall Protection",
                        subtitle = "Turn off AmarGuard or wait for active focus timers before deactivating Device Admin.",
                        lockedUntilMs = settings.masterLockUntilMs,
                        warningCount = settings.warningCount,
                        warningThreshold = settings.warningThreshold
                    )
                    app.repository.recordInfractionAndCheckLockdown(
                        eventType = GuardEventType.SETTINGS_TAMPER_BLOCKED,
                        title = "Device Admin Deactivation Attempt",
                        detail = "Blocked attempt to disable AmarGuard Device Admin."
                    )
                }
            } finally {
                pending.finish()
            }
        }
        return context.getString(R.string.device_admin_disable_warning)
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_USER_UNLOCKED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON" ||
            action == "com.htc.intent.action.QUICKBOOT_POWERON"
        ) {
            GuardForegroundService.ensureRunning(context)
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val app = SelfGuardApplication.instance
                    val settings = runCatching { app.repository.settingsFlow.first() }
                        .getOrElse { app.repository.snapshot.value.settings }
                    if (settings.vpnFilterEnabled && VpnService.prepare(context) == null) {
                        GuardVpnService.start(context)
                    }
                    val now = System.currentTimeMillis()
                    if (settings.lockdownUntilMs > now) {
                        app.overlayManager.showLockdownOverlay(settings.lockdownUntilMs)
                    } else if (GuardDecisionEngine.isCalmModeActive(settings, now)) {
                        GuardForegroundService.ensureRunning(context)
                    }
                    GuardWidgetUpdater.updateAllWidgets(context)
                } finally {
                    pending.finish()
                }
            }
        }
    }
}

class PackageMonitorReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pkg = intent.data?.schemeSpecificPart ?: return
        if (action == Intent.ACTION_PACKAGE_ADDED || action == Intent.ACTION_PACKAGE_REPLACED) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    SelfGuardApplication.instance.repository.onPackageAddedOrReplaced(pkg)
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
