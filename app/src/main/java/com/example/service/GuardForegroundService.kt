package com.example.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import com.example.SelfGuardApplication
import com.example.data.GuardDecisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class GuardForegroundService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var dynamicPackageReceiver: BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        val started = runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildStatusNotification("AmarGuard Active", "Monitoring lock rules"),
                serviceType
            )
        }.isSuccess
        if (!started) {
            stopSelf()
            return
        }
        registerDynamicPackageReceiver()
        startHeartbeatMonitor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    private fun startHeartbeatMonitor() {
        scope.launch {
            var lastNotifTitle: String? = null
            var lastNotifText: String? = null
            var lastWidgetUpdateMs = 0L

            while (isActive) {
                val app = SelfGuardApplication.instance
                val snapshot = app.repository.snapshot.value
                val now = System.currentTimeMillis()
                val activeApps = snapshot.lockedApps.values.count {
                    GuardDecisionEngine.isAppActivelyLocked(it, now)
                }
                val lockdownRemaining = snapshot.settings.lockdownUntilMs - now
                val title = if (lockdownRemaining > 0L) {
                    "Lockdown Active (${GuardDecisionEngine.formatRemainingTime(snapshot.settings.lockdownUntilMs, now)})"
                } else {
                    "AmarGuard Active • $activeApps Apps Locked"
                }
                val text = "Warnings: ${snapshot.settings.warningCount}/${snapshot.settings.warningThreshold} • Blocks: ${snapshot.settings.totalBlocksCount}"

                val nm = getSystemService(android.app.NotificationManager::class.java)
                if (title != lastNotifTitle || text != lastNotifText) {
                    lastNotifTitle = title
                    lastNotifText = text
                    nm?.notify(NOTIFICATION_ID, buildStatusNotification(title, text))
                }

                if (snapshot.settings.lockdownUntilMs in 1..now) {
                    app.repository.clearExpiredLockdownIfNeeded()
                    app.overlayManager.forceClearAll()
                }

                if (snapshot.settings.calmModeActive && snapshot.settings.calmModeUntilMs in 1..now) {
                    app.repository.clearExpiredCalmModeIfNeeded()
                }

                val calmActive = GuardDecisionEngine.isCalmModeActive(snapshot.settings, now)
                val widgetRefreshInterval = if (calmActive) 15_000L else 60_000L
                if ((now - lastWidgetUpdateMs) >= widgetRefreshInterval) {
                    lastWidgetUpdateMs = now
                    GuardWidgetUpdater.updateAllWidgets(this@GuardForegroundService)
                }

                if (snapshot.pendingChanges.isNotEmpty()) {
                    val dueChanges = app.repository.getDueUnnotifiedPendingChanges(now)
                    for (item in dueChanges) {
                        app.repository.markPendingChangeNotified(item.id)
                        nm?.notify(
                            3000 + (item.id.hashCode() and 0x7FFF),
                            buildCooldownReadyNotification(item.targetLabel)
                        )
                    }
                }

                val fastLoop = lockdownRemaining > 0L || snapshot.pendingChanges.isNotEmpty()
                delay(if (fastLoop) 3_000L else 15_000L)
            }
        }
    }

    private fun buildCooldownReadyNotification(targetLabel: String): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pending = PendingIntent.getActivity(
            this,
            targetLabel.hashCode(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, SelfGuardApplication.CHANNEL_GUARD_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle("Cooldown Complete")
            .setContentText("Ready to unlock: $targetLabel")
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pending)
            .build()
    }

    private fun registerDynamicPackageReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        val receiver = PackageMonitorReceiver()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            registerReceiver(receiver, filter)
        }
        dynamicPackageReceiver = receiver
    }

    private fun buildStatusNotification(title: String, text: String): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, SelfGuardApplication.CHANNEL_GUARD_STATUS)
            .setSmallIcon(R.drawable.ic_stat_shield)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(pending)
            .build()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        runCatching {
            val restartIntent = Intent(applicationContext, GuardForegroundService::class.java)
            val pending = PendingIntent.getService(
                applicationContext,
                1001,
                restartIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_ONE_SHOT
            )
            val am = getSystemService(android.app.AlarmManager::class.java)
            am?.set(
                android.app.AlarmManager.ELAPSED_REALTIME,
                android.os.SystemClock.elapsedRealtime() + 500L,
                pending
            )
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        dynamicPackageReceiver?.let { runCatching { unregisterReceiver(it) } }
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 2001

        fun ensureRunning(context: Context) {
            val intent = Intent(context, GuardForegroundService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }
}
