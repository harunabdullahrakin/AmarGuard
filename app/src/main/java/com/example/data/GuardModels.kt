package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class WebRuleType {
    DOMAIN,
    IP_ADDRESS,
    KEYWORD
}

enum class GuardEventType {
    APP_BLOCKED,
    SHORTS_BLOCKED,
    REELS_BLOCKED,
    WEB_BLOCKED,
    SETTINGS_TAMPER_BLOCKED,
    POWER_MENU_BLOCKED,
    NEW_APP_AUTO_BLOCKED,
    DEVICE_LOCKDOWN_TRIGGERED,
    URGE_SHIELD_ACTIVATED
}

enum class PendingActionType {
    UNLOCK_APP,
    DISABLE_SETTING,
    DISABLE_WEB_RULE,
    DELETE_WEB_RULE
}

@Entity(tableName = "locked_apps")
data class LockedAppEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val isLocked: Boolean = true,
    val lockedUntilMs: Long = 0L,
    val isStrictLocked: Boolean = true,
    val blockInstalledReinstall: Boolean = true,
    val unlockCooldownMinutes: Int = 0,
    val createdAtMs: Long = System.currentTimeMillis(),
    val lastTriggeredMs: Long = 0L,
    val attemptCount: Int = 0
)

@Entity(tableName = "blocked_web_rules")
data class BlockedWebRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val pattern: String,
    val ruleType: WebRuleType,
    val category: String = "Custom",
    val isEnabled: Boolean = true,
    val lockedUntilMs: Long = 0L,
    val createdAtMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "pending_changes")
data class PendingChangeEntity(
    @PrimaryKey val id: String,
    val actionType: PendingActionType,
    val targetKey: String,
    val targetLabel: String,
    val requestedAtMs: Long,
    val readyAtMs: Long,
    val notified: Boolean = false
)

@Entity(tableName = "guard_events")
data class GuardEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val eventType: GuardEventType,
    val title: String,
    val detail: String,
    val packageName: String? = null,
    val countsAsWarning: Boolean = true,
    val timestampMs: Long = System.currentTimeMillis()
)

data class GuardSettingsState(
    val blockYoutubeShorts: Boolean = true,
    val blockFacebookReels: Boolean = true,
    val blockInstagramReels: Boolean = true,
    val blockTiktok: Boolean = true,
    val blockSnapchatSpotlight: Boolean = false,
    val shortsLockUntilMs: Long = 0L,
    val antiSettingsView: Boolean = true,
    val antiPowerRestart: Boolean = true,
    val autoBlockNewApps: Boolean = false,
    val reinstallMemoryLock: Boolean = true,
    val strictModeActive: Boolean = false,
    val masterLockUntilMs: Long = 0L,
    val vpnFilterEnabled: Boolean = false,
    val warningCount: Int = 0,
    val warningThreshold: Int = 3,
    val lockdownDurationMinutes: Int = 5,
    val lockdownUntilMs: Long = 0L,
    val totalLockdownsTriggered: Int = 0,
    val totalBlocksCount: Int = 0,
    val urgeShieldActive: Boolean = false,
    val darkModePreferred: Boolean = true,
    val scheduleEnabled: Boolean = false,
    val scheduleStartMinutes: Int = 9 * 60,
    val scheduleEndMinutes: Int = 17 * 60,
    val challengeLockEnabled: Boolean = true,
    val settingChangeCooldownEnabled: Boolean = false,
    val settingChangeCooldownMinutes: Int = 15
)

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val isInstalled: Boolean,
    val isSystemCategoryHint: String = "Installed"
)

data class LockPresetDuration(
    val label: String,
    val shortLabel: String,
    val durationMs: Long
) {
    companion object {
        const val MINUTE_MS = 60_000L
        const val HOUR_MS = 60 * MINUTE_MS
        const val DAY_MS = 24 * HOUR_MS

        val PRESETS = listOf(
            LockPresetDuration("5 Minutes", "5m", 5 * MINUTE_MS),
            LockPresetDuration("1 Day", "1d", 1 * DAY_MS),
            LockPresetDuration("2 Days", "2d", 2 * DAY_MS),
            LockPresetDuration("7 Days", "7d", 7 * DAY_MS),
            LockPresetDuration("8 Days", "8d", 8 * DAY_MS),
            LockPresetDuration("30 Days", "30d", 30 * DAY_MS)
        )
    }
}
