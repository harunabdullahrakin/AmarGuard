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
    URGE_SHIELD_ACTIVATED,
    VISUAL_CONTENT_DETECTED,
    CALM_MODE_STARTED,
    CALM_MODE_BLOCKED,
    PARENT_EMERGENCY_UNLOCK
}

enum class AppThemeColor(val label: String, val accentHex: Long) {
    TANGERINE("Logo Orange", 0xFFFF7A2F),
    EMERALD("Emerald", 0xFF00D492),
    OCEAN("Ocean", 0xFF38BDF8),
    VIOLET("Violet", 0xFFA855F7),
    AMBER("Amber", 0xFFF59E0B),
    CRIMSON("Crimson", 0xFFEF4444),
    INDIGO("Indigo", 0xFF6366F1)
}

enum class DnsFilterProfile(
    val label: String,
    val shortLabel: String,
    val primaryIp: String,
    val secondaryIp: String,
    val fallbackIps: List<String>,
    val summary: String
) {
    CLEANBROWSING_FAMILY(
        label = "CleanBrowsing Family",
        shortLabel = "CB Family",
        primaryIp = "185.228.168.168",
        secondaryIp = "185.228.169.168",
        fallbackIps = listOf("1.1.1.3", "1.0.0.3"),
        summary = "Recommended: blocks adult content, phishing, proxies & enforces SafeSearch"
    ),
    CLEANBROWSING_ADULT(
        label = "CleanBrowsing Adult",
        shortLabel = "CB Adult",
        primaryIp = "185.228.168.10",
        secondaryIp = "185.228.169.11",
        fallbackIps = listOf("1.1.1.3", "1.0.0.3"),
        summary = "Blocks explicit & phishing domains without blocking general forums"
    ),
    CLEANBROWSING_SECURITY(
        label = "CleanBrowsing Security",
        shortLabel = "CB Security",
        primaryIp = "185.228.168.9",
        secondaryIp = "185.228.169.9",
        fallbackIps = listOf("8.8.8.8", "1.1.1.1"),
        summary = "Blocks malware & phishing domains with standard web access"
    ),
    CLOUDFLARE_FAMILY(
        label = "Cloudflare Family",
        shortLabel = "1.1.1.3",
        primaryIp = "1.1.1.3",
        secondaryIp = "1.0.0.3",
        fallbackIps = listOf("185.228.168.168", "185.228.169.168"),
        summary = "Fast malware & adult domain filter backed by CleanBrowsing fallback"
    ),
    GOOGLE_STANDARD(
        label = "Standard DNS",
        shortLabel = "8.8.8.8",
        primaryIp = "8.8.8.8",
        secondaryIp = "8.8.4.4",
        fallbackIps = listOf("1.1.1.1"),
        summary = "General DNS enforcing only your custom AmarGuard blocklist rules"
    );

    fun resolveUpstreamChain(): List<String> =
        (listOf(primaryIp, secondaryIp) + fallbackIps).distinct()
}

enum class VisualShieldActionMode {
    BLUR_ONLY,
    BLUR_AND_BLOCK,
    BLOCK_ALL
}

enum class VisualSensitivity {
    LOW,
    BALANCED,
    STRICT
}

enum class AppLockType(val label: String) {
    NONE("Off"),
    PIN_4("4-Digit PIN"),
    PASSWORD("Password")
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
    val shieldEnabled: Boolean = true,
    val blockYoutubeShorts: Boolean = true,
    val blockFacebookReels: Boolean = true,
    val blockInstagramReels: Boolean = true,
    val blockTiktok: Boolean = true,
    val blockSnapchatSpotlight: Boolean = false,
    val shortsLockUntilMs: Long = 0L,
    val antiSettingsView: Boolean = true,
    val antiPowerRestart: Boolean = true,
    val autoBlockNewApps: Boolean = false,
    val autoBlockNewBrowsers: Boolean = false,
    val reinstallMemoryLock: Boolean = true,
    val strictModeActive: Boolean = false,
    val masterLockUntilMs: Long = 0L,
    val vpnFilterEnabled: Boolean = false,
    val dnsFilterProfile: DnsFilterProfile = DnsFilterProfile.CLEANBROWSING_FAMILY,
    val warningCount: Int = 0,
    val warningThreshold: Int = 3,
    val lockdownDurationMinutes: Int = 5,
    val lockdownUntilMs: Long = 0L,
    val totalLockdownsTriggered: Int = 0,
    val totalBlocksCount: Int = 0,
    val urgeShieldActive: Boolean = false,
    val darkModePreferred: Boolean = true,
    val themeColor: AppThemeColor = AppThemeColor.TANGERINE,
    val scheduleEnabled: Boolean = false,
    val scheduleStartMinutes: Int = 9 * 60,
    val scheduleEndMinutes: Int = 17 * 60,
    val scheduleDaysMask: Int = 127,
    val scheduleTimeZoneId: String = "",
    val scheduleBlockOnlyDuringWindow: Boolean = true,
    val challengeLockEnabled: Boolean = true,
    val settingChangeCooldownEnabled: Boolean = false,
    val settingChangeCooldownMinutes: Int = 15,
    val visualShieldEnabled: Boolean = false,
    val visualShieldMode: VisualShieldActionMode = VisualShieldActionMode.BLUR_AND_BLOCK,
    val visualSensitivity: VisualSensitivity = VisualSensitivity.BALANCED,
    val visualScanIntervalMs: Long = 1000L,
    val blockSemiNudeContent: Boolean = true,
    val blockNudeContent: Boolean = true,
    val parentEmergencyEmail: String = "",
    val parentEmergencyEmailLocked: Boolean = false,
    val emergencyUnlockCodeHash: String = "",
    val emergencyUnlockSalt: String = "",
    val emergencyUnlockExpiresAtMs: Long = 0L,
    val emergencyUnlockAttempts: Int = 0,
    val streakStartMs: Long = 0L,
    val bestStreakDays: Int = 0,
    val lastCheckInDayKey: Int = 0,
    val accountabilityPartnerName: String = "",
    val accountabilityPartnerContact: String = "",
    val dailyAffirmationsEnabled: Boolean = true,
    val calmModeActive: Boolean = false,
    val calmModeUntilMs: Long = 0L,
    val calmPreventExit: Boolean = true,
    val calmAllowedPackages: Set<String> = emptySet(),
    val totalCalmSessions: Int = 0,
    val totalCalmMinutes: Int = 0,
    val appLockType: AppLockType = AppLockType.NONE,
    val appLockHash: String = "",
    val appLockOnBackground: Boolean = true,
    val termsAccepted: Boolean = false,
    val permissionsSkipped: Boolean = false
) {
    val hasAppLock: Boolean
        get() = appLockType != AppLockType.NONE && appLockHash.isNotBlank()

    val hasParentEmergencyEmail: Boolean
        get() = ParentEmergencyEmailSender.isValidEmail(parentEmergencyEmail)

    fun hasPendingEmergencyCode(nowMs: Long = System.currentTimeMillis()): Boolean =
        emergencyUnlockCodeHash.isNotBlank() &&
            emergencyUnlockSalt.isNotBlank() &&
            emergencyUnlockExpiresAtMs > nowMs
}

data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val isInstalled: Boolean,
    val isSystemCategoryHint: String = "Installed"
)

data class AppUsageStat(
    val packageName: String,
    val appName: String,
    val usageMs: Long,
    val launchCount: Int = 0
)

data class DayUsageSummary(
    val dayKey: Int,
    val shortLabel: String,
    val fullLabel: String,
    val startMs: Long,
    val endMs: Long,
    val totalScreenTimeMs: Long,
    val appUsages: List<AppUsageStat>,
    val blockedCount: Int
)

sealed class RecommendationAction {
    data class LockApp(val packageName: String, val appName: String) : RecommendationAction()
    data object EnableAutoBlockBrowsers : RecommendationAction()
    data object OpenCalm : RecommendationAction()
    data object OpenBlocklist : RecommendationAction()
    data object GrantUsageAccess : RecommendationAction()
}

data class StatsRecommendation(
    val id: String,
    val title: String,
    val subtitle: String,
    val actionLabel: String,
    val action: RecommendationAction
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
