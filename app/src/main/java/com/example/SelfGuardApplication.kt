package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import androidx.room.Room
import com.example.data.GuardPreferencesDataSource
import com.example.data.GuardRepository
import com.example.data.SelfGuardDatabase
import com.example.service.GuardOverlayManager
import com.example.service.GuardPermissionHelper

class SelfGuardApplication : Application() {

    lateinit var database: SelfGuardDatabase
        private set

    lateinit var preferences: GuardPreferencesDataSource
        private set

    lateinit var repository: GuardRepository
        private set

    lateinit var overlayManager: GuardOverlayManager
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        createNotificationChannels()

        database = Room.databaseBuilder(
            applicationContext,
            SelfGuardDatabase::class.java,
            "self_guard.db"
        ).fallbackToDestructiveMigration(dropAllTables = true).build()

        preferences = GuardPreferencesDataSource(applicationContext)
        repository = GuardRepository(applicationContext, database, preferences)
        overlayManager = GuardOverlayManager(applicationContext)

        repository.onPenaltyLockdownTriggered = { lockdownUntilMs ->
            GuardPermissionHelper.lockDeviceNow(applicationContext)
            overlayManager.showLockdownOverlay(lockdownUntilMs)
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val guardChannel = NotificationChannel(
                CHANNEL_GUARD_STATUS,
                getString(R.string.notification_channel_guard_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_guard_desc)
                setShowBadge(false)
            }
            val alertChannel = NotificationChannel(
                CHANNEL_GUARD_ALERTS,
                getString(R.string.notification_channel_alert_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.notification_channel_alert_desc)
            }
            nm.createNotificationChannel(guardChannel)
            nm.createNotificationChannel(alertChannel)
        }
    }

    companion object {
        const val CHANNEL_GUARD_STATUS = "self_guard_status"
        const val CHANNEL_GUARD_ALERTS = "self_guard_alerts"

        @Volatile
        lateinit var instance: SelfGuardApplication
            private set
    }
}
