package com.example.service

import android.Manifest
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import android.text.TextUtils
import androidx.core.content.ContextCompat

data class GuardPermissionStatus(
    val accessibilityEnabled: Boolean = false,
    val deviceAdminEnabled: Boolean = false,
    val overlayEnabled: Boolean = false,
    val batteryUnrestricted: Boolean = false,
    val vpnPrepared: Boolean = false,
    val notificationsGranted: Boolean = true,
    val usageAccessGranted: Boolean = false
) {
    val coreShieldsReady: Boolean
        get() = accessibilityEnabled && overlayEnabled && deviceAdminEnabled && batteryUnrestricted

    val allRequiredGranted: Boolean
        get() = accessibilityEnabled &&
            deviceAdminEnabled &&
            overlayEnabled &&
            batteryUnrestricted &&
            vpnPrepared &&
            notificationsGranted

    val grantedCount: Int
        get() = listOf(
            accessibilityEnabled,
            deviceAdminEnabled,
            overlayEnabled,
            batteryUnrestricted,
            vpnPrepared,
            notificationsGranted
        ).count { it }
}

object GuardPermissionHelper {

    fun getStatus(context: Context): GuardPermissionStatus {
        val accessibility = isAccessibilityServiceEnabled(context)
        val deviceAdmin = isDeviceAdminActive(context)
        val overlay = Settings.canDrawOverlays(context)
        val batteryUnrestricted = isBatteryOptimizationIgnored(context)
        val vpn = VpnService.prepare(context) == null
        val notifications = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val usageAccess = isUsageAccessGranted(context)
        return GuardPermissionStatus(
            accessibilityEnabled = accessibility,
            deviceAdminEnabled = deviceAdmin,
            overlayEnabled = overlay,
            batteryUnrestricted = batteryUnrestricted,
            vpnPrepared = vpn,
            notificationsGranted = notifications,
            usageAccessGranted = usageAccess
        )
    }

    @Suppress("DEPRECATION")
    fun isUsageAccessGranted(context: Context): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun isBatteryOptimizationIgnored(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expected = ComponentName(context, GuardAccessibilityService::class.java)
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val componentStr = splitter.next()
            val enabledComponent = ComponentName.unflattenFromString(componentStr)
            if (enabledComponent == expected) return true
        }
        return false
    }

    fun isDeviceAdminActive(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        val admin = ComponentName(context, GuardDeviceAdminReceiver::class.java)
        return dpm.isAdminActive(admin)
    }

    fun lockDeviceNow(context: Context): Boolean {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        val admin = ComponentName(context, GuardDeviceAdminReceiver::class.java)
        return if (dpm.isAdminActive(admin)) {
            runCatching { dpm.lockNow() }.isSuccess
        } else {
            false
        }
    }

    fun buildAccessibilitySettingsIntent(): Intent {
        return Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildDeviceAdminIntent(context: Context): Intent {
        val admin = ComponentName(context, GuardDeviceAdminReceiver::class.java)
        return Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                context.getString(com.example.R.string.device_admin_description)
            )
        }
    }

    fun buildOverlayPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildBatteryOptimizationIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildBatterySettingsFallbackIntent(): Intent {
        return Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildUsageAccessSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_USAGE_ACCESS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun buildUsageAccessFallbackIntent(): Intent {
        return Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }
}
