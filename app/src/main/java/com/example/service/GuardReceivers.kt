package com.example.service

import android.app.admin.DeviceAdminReceiver
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.example.R
import com.example.SelfGuardApplication
import com.example.data.GuardEventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class GuardDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        GuardForegroundService.ensureRunning(context)
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        CoroutineScope(Dispatchers.IO).launch {
            SelfGuardApplication.instance.repository.recordInfractionAndCheckLockdown(
                eventType = GuardEventType.SETTINGS_TAMPER_BLOCKED,
                title = "Device Admin Deactivation Attempt",
                detail = "User attempted to disable SelfGuard Device Admin."
            )
        }
        return context.getString(R.string.device_admin_disable_warning)
    }
}

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            action == "android.intent.action.QUICKBOOT_POWERON"
        ) {
            GuardForegroundService.ensureRunning(context)
            CoroutineScope(Dispatchers.IO).launch {
                val app = SelfGuardApplication.instance
                val settings = app.repository.snapshot.value.settings
                if (settings.vpnFilterEnabled && VpnService.prepare(context) == null) {
                    GuardVpnService.start(context)
                }
                if (settings.lockdownUntilMs > System.currentTimeMillis()) {
                    app.overlayManager.showLockdownOverlay(settings.lockdownUntilMs)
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
            CoroutineScope(Dispatchers.IO).launch {
                SelfGuardApplication.instance.repository.onPackageAddedOrReplaced(pkg)
            }
        }
    }
}
