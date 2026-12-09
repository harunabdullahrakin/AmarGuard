package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.util.Log
import androidx.room.Room
import com.example.data.GuardPreferencesDataSource
import com.example.data.GuardRepository
import com.example.data.SelfGuardDatabase
import com.example.service.GuardOverlayManager
import com.example.service.GuardPermissionHelper
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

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
        ensureFirebaseInitialized()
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

    /**
     * Guarantees the default FirebaseApp is initialized before any Activity, ViewModel, or
     * Service accesses Firebase Auth or Firestore—even if FirebaseInitProvider skipped
     * auto-init because google-services.json was absent during a build.
     */
    private fun ensureFirebaseInitialized() {
        if (FirebaseApp.getApps(this).isNotEmpty()) return
        val initializedFromResources = runCatching { FirebaseApp.initializeApp(this) }.getOrNull()
        if (initializedFromResources != null) return

        runCatching {
            val options = FirebaseOptions.Builder()
                .setApplicationId(BUILTIN_FIREBASE_APP_ID)
                .setApiKey(BUILTIN_FIREBASE_API_KEY)
                .setProjectId(BUILTIN_FIREBASE_PROJECT_ID)
                .setGcmSenderId(BUILTIN_FIREBASE_SENDER_ID)
                .setStorageBucket(BUILTIN_FIREBASE_STORAGE_BUCKET)
                .build()
            FirebaseApp.initializeApp(this, options)
        }.onFailure { err ->
            Log.e(TAG, "Failed to initialize fallback FirebaseApp", err)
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
        private const val TAG = "AmarGuardApp"
        const val CHANNEL_GUARD_STATUS = "self_guard_status"
        const val CHANNEL_GUARD_ALERTS = "self_guard_alerts"

        private const val BUILTIN_FIREBASE_APP_ID = "1:215267101570:android:e0f4f652522d7608ee1d9b"
        private const val BUILTIN_FIREBASE_API_KEY = "AIzaSyDe1L2RBBzizy5yudbX5Cg-ziSwXGpGJvs"
        private const val BUILTIN_FIREBASE_PROJECT_ID = "gen-lang-client-0498950922"
        private const val BUILTIN_FIREBASE_SENDER_ID = "215267101570"
        private const val BUILTIN_FIREBASE_STORAGE_BUCKET = "gen-lang-client-0498950922.firebasestorage.app"

        @Volatile
        lateinit var instance: SelfGuardApplication
            private set
    }
}
