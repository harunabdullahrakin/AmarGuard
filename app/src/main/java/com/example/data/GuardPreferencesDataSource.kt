package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.guardDataStore: DataStore<Preferences> by preferencesDataStore(name = "self_guard_prefs")

class GuardPreferencesDataSource(private val context: Context) {

    private object Keys {
        val SHIELD_ENABLED = booleanPreferencesKey("shield_enabled")
        val BLOCK_YOUTUBE_SHORTS = booleanPreferencesKey("block_youtube_shorts")
        val BLOCK_FACEBOOK_REELS = booleanPreferencesKey("block_facebook_reels")
        val BLOCK_INSTAGRAM_REELS = booleanPreferencesKey("block_instagram_reels")
        val BLOCK_TIKTOK = booleanPreferencesKey("block_tiktok")
        val BLOCK_SNAPCHAT_SPOTLIGHT = booleanPreferencesKey("block_snapchat_spotlight")
        val SHORTS_LOCK_UNTIL_MS = longPreferencesKey("shorts_lock_until_ms")

        val ANTI_SETTINGS_VIEW = booleanPreferencesKey("anti_settings_view")
        val ANTI_POWER_RESTART = booleanPreferencesKey("anti_power_restart")
        val AUTO_BLOCK_NEW_APPS = booleanPreferencesKey("auto_block_new_apps")
        val AUTO_BLOCK_NEW_BROWSERS = booleanPreferencesKey("auto_block_new_browsers")
        val REINSTALL_MEMORY_LOCK = booleanPreferencesKey("reinstall_memory_lock")
        val STRICT_MODE_ACTIVE = booleanPreferencesKey("strict_mode_active")
        val MASTER_LOCK_UNTIL_MS = longPreferencesKey("master_lock_until_ms")
        val VPN_FILTER_ENABLED = booleanPreferencesKey("vpn_filter_enabled")

        val WARNING_COUNT = intPreferencesKey("warning_count")
        val WARNING_THRESHOLD = intPreferencesKey("warning_threshold")
        val LOCKDOWN_DURATION_MINUTES = intPreferencesKey("lockdown_duration_minutes")
        val LOCKDOWN_UNTIL_MS = longPreferencesKey("lockdown_until_ms")
        val TOTAL_LOCKDOWNS = intPreferencesKey("total_lockdowns")
        val TOTAL_BLOCKS = intPreferencesKey("total_blocks")
        val URGE_SHIELD_ACTIVE = booleanPreferencesKey("urge_shield_active")
        val DARK_MODE_PREFERRED = booleanPreferencesKey("dark_mode_preferred")
        val THEME_COLOR = stringPreferencesKey("theme_color")
        val SCHEDULE_ENABLED = booleanPreferencesKey("schedule_enabled")
        val SCHEDULE_START_MINUTES = intPreferencesKey("schedule_start_minutes")
        val SCHEDULE_END_MINUTES = intPreferencesKey("schedule_end_minutes")
        val SCHEDULE_DAYS_MASK = intPreferencesKey("schedule_days_mask")
        val SCHEDULE_TIMEZONE_ID = stringPreferencesKey("schedule_timezone_id")
        val SCHEDULE_BLOCK_ONLY_DURING_WINDOW = booleanPreferencesKey("schedule_block_only_during_window")
        val CHALLENGE_LOCK_ENABLED = booleanPreferencesKey("challenge_lock_enabled")
        val SETTING_CHANGE_COOLDOWN_ENABLED = booleanPreferencesKey("setting_change_cooldown_enabled")
        val SETTING_CHANGE_COOLDOWN_MINUTES = intPreferencesKey("setting_change_cooldown_minutes")
        val VISUAL_SHIELD_ENABLED = booleanPreferencesKey("visual_shield_enabled")
        val VISUAL_SHIELD_MODE = stringPreferencesKey("visual_shield_mode")
        val VISUAL_SENSITIVITY = stringPreferencesKey("visual_sensitivity")
        val VISUAL_SCAN_INTERVAL_MS = longPreferencesKey("visual_scan_interval_ms")
        val BLOCK_SEMI_NUDE_CONTENT = booleanPreferencesKey("block_semi_nude_content")
        val BLOCK_NUDE_CONTENT = booleanPreferencesKey("block_nude_content")
        val PARENT_EMERGENCY_EMAIL = stringPreferencesKey("parent_emergency_email")
        val PARENT_EMERGENCY_EMAIL_LOCKED = booleanPreferencesKey("parent_emergency_email_locked")
        val EMERGENCY_UNLOCK_CODE_HASH = stringPreferencesKey("emergency_unlock_code_hash")
        val EMERGENCY_UNLOCK_SALT = stringPreferencesKey("emergency_unlock_salt")
        val EMERGENCY_UNLOCK_EXPIRES_AT_MS = longPreferencesKey("emergency_unlock_expires_at_ms")
        val EMERGENCY_UNLOCK_ATTEMPTS = intPreferencesKey("emergency_unlock_attempts")

        val STREAK_START_MS = longPreferencesKey("streak_start_ms")
        val BEST_STREAK_DAYS = intPreferencesKey("best_streak_days")
        val LAST_CHECKIN_DAY_KEY = intPreferencesKey("last_checkin_day_key")
        val ACCOUNTABILITY_PARTNER_NAME = stringPreferencesKey("accountability_partner_name")
        val ACCOUNTABILITY_PARTNER_CONTACT = stringPreferencesKey("accountability_partner_contact")
        val DAILY_AFFIRMATIONS_ENABLED = booleanPreferencesKey("daily_affirmations_enabled")

        val CALM_MODE_ACTIVE = booleanPreferencesKey("calm_mode_active")
        val CALM_MODE_UNTIL_MS = longPreferencesKey("calm_mode_until_ms")
        val CALM_PREVENT_EXIT = booleanPreferencesKey("calm_prevent_exit")
        val CALM_ALLOWED_PACKAGES = stringPreferencesKey("calm_allowed_packages")
        val TOTAL_CALM_SESSIONS = intPreferencesKey("total_calm_sessions")
        val TOTAL_CALM_MINUTES = intPreferencesKey("total_calm_minutes")

        val APP_LOCK_TYPE = stringPreferencesKey("app_lock_type")
        val APP_LOCK_HASH = stringPreferencesKey("app_lock_hash")
        val APP_LOCK_ON_BACKGROUND = booleanPreferencesKey("app_lock_on_background")

        val TERMS_ACCEPTED = booleanPreferencesKey("terms_accepted")
        val PERMISSIONS_SKIPPED = booleanPreferencesKey("permissions_skipped")
        val DNS_FILTER_PROFILE = stringPreferencesKey("dns_filter_profile")
    }

    val settingsFlow: Flow<GuardSettingsState> = context.guardDataStore.data.map { prefs ->
        decodeState(prefs)
    }

    suspend fun update(transform: (GuardSettingsState) -> GuardSettingsState) {
        context.guardDataStore.edit { prefs ->
            val current = decodeState(prefs)
            val updated = transform(current)
            prefs[Keys.SHIELD_ENABLED] = updated.shieldEnabled
            prefs[Keys.BLOCK_YOUTUBE_SHORTS] = updated.blockYoutubeShorts
            prefs[Keys.BLOCK_FACEBOOK_REELS] = updated.blockFacebookReels
            prefs[Keys.BLOCK_INSTAGRAM_REELS] = updated.blockInstagramReels
            prefs[Keys.BLOCK_TIKTOK] = updated.blockTiktok
            prefs[Keys.BLOCK_SNAPCHAT_SPOTLIGHT] = updated.blockSnapchatSpotlight
            prefs[Keys.SHORTS_LOCK_UNTIL_MS] = updated.shortsLockUntilMs
            prefs[Keys.ANTI_SETTINGS_VIEW] = updated.antiSettingsView
            prefs[Keys.ANTI_POWER_RESTART] = updated.antiPowerRestart
            prefs[Keys.AUTO_BLOCK_NEW_APPS] = updated.autoBlockNewApps
            prefs[Keys.AUTO_BLOCK_NEW_BROWSERS] = updated.autoBlockNewBrowsers
            prefs[Keys.REINSTALL_MEMORY_LOCK] = updated.reinstallMemoryLock
            prefs[Keys.STRICT_MODE_ACTIVE] = updated.strictModeActive
            prefs[Keys.MASTER_LOCK_UNTIL_MS] = updated.masterLockUntilMs
            prefs[Keys.VPN_FILTER_ENABLED] = updated.vpnFilterEnabled
            prefs[Keys.DNS_FILTER_PROFILE] = updated.dnsFilterProfile.name
            prefs[Keys.WARNING_COUNT] = updated.warningCount
            prefs[Keys.WARNING_THRESHOLD] = updated.warningThreshold
            prefs[Keys.LOCKDOWN_DURATION_MINUTES] = updated.lockdownDurationMinutes
            prefs[Keys.LOCKDOWN_UNTIL_MS] = updated.lockdownUntilMs
            prefs[Keys.TOTAL_LOCKDOWNS] = updated.totalLockdownsTriggered
            prefs[Keys.TOTAL_BLOCKS] = updated.totalBlocksCount
            prefs[Keys.URGE_SHIELD_ACTIVE] = updated.urgeShieldActive
            prefs[Keys.DARK_MODE_PREFERRED] = updated.darkModePreferred
            prefs[Keys.THEME_COLOR] = updated.themeColor.name
            prefs[Keys.SCHEDULE_ENABLED] = updated.scheduleEnabled
            prefs[Keys.SCHEDULE_START_MINUTES] = updated.scheduleStartMinutes
            prefs[Keys.SCHEDULE_END_MINUTES] = updated.scheduleEndMinutes
            prefs[Keys.SCHEDULE_DAYS_MASK] = updated.scheduleDaysMask.coerceIn(1, 127)
            prefs[Keys.SCHEDULE_TIMEZONE_ID] = updated.scheduleTimeZoneId.trim().take(64)
            prefs[Keys.SCHEDULE_BLOCK_ONLY_DURING_WINDOW] = updated.scheduleBlockOnlyDuringWindow
            prefs[Keys.CHALLENGE_LOCK_ENABLED] = updated.challengeLockEnabled
            prefs[Keys.SETTING_CHANGE_COOLDOWN_ENABLED] = updated.settingChangeCooldownEnabled
            prefs[Keys.SETTING_CHANGE_COOLDOWN_MINUTES] = updated.settingChangeCooldownMinutes
            prefs[Keys.VISUAL_SHIELD_ENABLED] = updated.visualShieldEnabled
            prefs[Keys.VISUAL_SHIELD_MODE] = updated.visualShieldMode.name
            prefs[Keys.VISUAL_SENSITIVITY] = updated.visualSensitivity.name
            prefs[Keys.VISUAL_SCAN_INTERVAL_MS] = updated.visualScanIntervalMs
            prefs[Keys.BLOCK_SEMI_NUDE_CONTENT] = updated.blockSemiNudeContent
            prefs[Keys.BLOCK_NUDE_CONTENT] = updated.blockNudeContent
            prefs[Keys.PARENT_EMERGENCY_EMAIL] = updated.parentEmergencyEmail
            prefs[Keys.PARENT_EMERGENCY_EMAIL_LOCKED] = updated.parentEmergencyEmailLocked
            prefs[Keys.EMERGENCY_UNLOCK_CODE_HASH] = updated.emergencyUnlockCodeHash
            prefs[Keys.EMERGENCY_UNLOCK_SALT] = updated.emergencyUnlockSalt
            prefs[Keys.EMERGENCY_UNLOCK_EXPIRES_AT_MS] = updated.emergencyUnlockExpiresAtMs
            prefs[Keys.EMERGENCY_UNLOCK_ATTEMPTS] = updated.emergencyUnlockAttempts
            prefs[Keys.STREAK_START_MS] = updated.streakStartMs
            prefs[Keys.BEST_STREAK_DAYS] = updated.bestStreakDays
            prefs[Keys.LAST_CHECKIN_DAY_KEY] = updated.lastCheckInDayKey
            prefs[Keys.ACCOUNTABILITY_PARTNER_NAME] = updated.accountabilityPartnerName
            prefs[Keys.ACCOUNTABILITY_PARTNER_CONTACT] = updated.accountabilityPartnerContact
            prefs[Keys.DAILY_AFFIRMATIONS_ENABLED] = updated.dailyAffirmationsEnabled
            prefs[Keys.CALM_MODE_ACTIVE] = updated.calmModeActive
            prefs[Keys.CALM_MODE_UNTIL_MS] = updated.calmModeUntilMs
            prefs[Keys.CALM_PREVENT_EXIT] = updated.calmPreventExit
            prefs[Keys.CALM_ALLOWED_PACKAGES] = updated.calmAllowedPackages
                .filter { it.isNotBlank() }
                .sorted()
                .joinToString(",")
            prefs[Keys.TOTAL_CALM_SESSIONS] = updated.totalCalmSessions
            prefs[Keys.TOTAL_CALM_MINUTES] = updated.totalCalmMinutes
            prefs[Keys.APP_LOCK_TYPE] = updated.appLockType.name
            prefs[Keys.APP_LOCK_HASH] = updated.appLockHash
            prefs[Keys.APP_LOCK_ON_BACKGROUND] = updated.appLockOnBackground
            prefs[Keys.TERMS_ACCEPTED] = updated.termsAccepted
            prefs[Keys.PERMISSIONS_SKIPPED] = updated.permissionsSkipped
        }
    }

    private fun decodeState(prefs: Preferences): GuardSettingsState {
        return GuardSettingsState(
            shieldEnabled = prefs[Keys.SHIELD_ENABLED] ?: true,
            blockYoutubeShorts = prefs[Keys.BLOCK_YOUTUBE_SHORTS] ?: true,
            blockFacebookReels = prefs[Keys.BLOCK_FACEBOOK_REELS] ?: true,
            blockInstagramReels = prefs[Keys.BLOCK_INSTAGRAM_REELS] ?: true,
            blockTiktok = prefs[Keys.BLOCK_TIKTOK] ?: true,
            blockSnapchatSpotlight = prefs[Keys.BLOCK_SNAPCHAT_SPOTLIGHT] ?: false,
            shortsLockUntilMs = prefs[Keys.SHORTS_LOCK_UNTIL_MS] ?: 0L,
            antiSettingsView = prefs[Keys.ANTI_SETTINGS_VIEW] ?: true,
            antiPowerRestart = prefs[Keys.ANTI_POWER_RESTART] ?: true,
            autoBlockNewApps = prefs[Keys.AUTO_BLOCK_NEW_APPS] ?: false,
            autoBlockNewBrowsers = prefs[Keys.AUTO_BLOCK_NEW_BROWSERS] ?: false,
            reinstallMemoryLock = prefs[Keys.REINSTALL_MEMORY_LOCK] ?: true,
            strictModeActive = prefs[Keys.STRICT_MODE_ACTIVE] ?: false,
            masterLockUntilMs = prefs[Keys.MASTER_LOCK_UNTIL_MS] ?: 0L,
            vpnFilterEnabled = prefs[Keys.VPN_FILTER_ENABLED] ?: false,
            dnsFilterProfile = prefs[Keys.DNS_FILTER_PROFILE]?.let {
                runCatching { DnsFilterProfile.valueOf(it) }.getOrNull()
            } ?: DnsFilterProfile.CLEANBROWSING_FAMILY,
            warningCount = prefs[Keys.WARNING_COUNT] ?: 0,
            warningThreshold = prefs[Keys.WARNING_THRESHOLD] ?: 3,
            lockdownDurationMinutes = prefs[Keys.LOCKDOWN_DURATION_MINUTES] ?: 5,
            lockdownUntilMs = prefs[Keys.LOCKDOWN_UNTIL_MS] ?: 0L,
            totalLockdownsTriggered = prefs[Keys.TOTAL_LOCKDOWNS] ?: 0,
            totalBlocksCount = prefs[Keys.TOTAL_BLOCKS] ?: 0,
            urgeShieldActive = prefs[Keys.URGE_SHIELD_ACTIVE] ?: false,
            darkModePreferred = prefs[Keys.DARK_MODE_PREFERRED] ?: true,
            themeColor = prefs[Keys.THEME_COLOR]?.let {
                runCatching { AppThemeColor.valueOf(it) }.getOrNull()
            } ?: AppThemeColor.TANGERINE,
            scheduleEnabled = prefs[Keys.SCHEDULE_ENABLED] ?: false,
            scheduleStartMinutes = prefs[Keys.SCHEDULE_START_MINUTES] ?: (9 * 60),
            scheduleEndMinutes = prefs[Keys.SCHEDULE_END_MINUTES] ?: (17 * 60),
            scheduleDaysMask = (prefs[Keys.SCHEDULE_DAYS_MASK] ?: 127).coerceIn(1, 127),
            scheduleTimeZoneId = prefs[Keys.SCHEDULE_TIMEZONE_ID] ?: "",
            scheduleBlockOnlyDuringWindow = prefs[Keys.SCHEDULE_BLOCK_ONLY_DURING_WINDOW] ?: true,
            challengeLockEnabled = prefs[Keys.CHALLENGE_LOCK_ENABLED] ?: true,
            settingChangeCooldownEnabled = prefs[Keys.SETTING_CHANGE_COOLDOWN_ENABLED] ?: false,
            settingChangeCooldownMinutes = prefs[Keys.SETTING_CHANGE_COOLDOWN_MINUTES] ?: 15,
            visualShieldEnabled = prefs[Keys.VISUAL_SHIELD_ENABLED] ?: false,
            visualShieldMode = prefs[Keys.VISUAL_SHIELD_MODE]?.let {
                runCatching { VisualShieldActionMode.valueOf(it) }.getOrNull()
            } ?: VisualShieldActionMode.BLUR_AND_BLOCK,
            visualSensitivity = prefs[Keys.VISUAL_SENSITIVITY]?.let {
                runCatching { VisualSensitivity.valueOf(it) }.getOrNull()
            } ?: VisualSensitivity.BALANCED,
            visualScanIntervalMs = prefs[Keys.VISUAL_SCAN_INTERVAL_MS] ?: 1000L,
            blockSemiNudeContent = prefs[Keys.BLOCK_SEMI_NUDE_CONTENT] ?: true,
            blockNudeContent = prefs[Keys.BLOCK_NUDE_CONTENT] ?: true,
            parentEmergencyEmail = prefs[Keys.PARENT_EMERGENCY_EMAIL] ?: "",
            parentEmergencyEmailLocked = prefs[Keys.PARENT_EMERGENCY_EMAIL_LOCKED] ?: false,
            emergencyUnlockCodeHash = prefs[Keys.EMERGENCY_UNLOCK_CODE_HASH] ?: "",
            emergencyUnlockSalt = prefs[Keys.EMERGENCY_UNLOCK_SALT] ?: "",
            emergencyUnlockExpiresAtMs = prefs[Keys.EMERGENCY_UNLOCK_EXPIRES_AT_MS] ?: 0L,
            emergencyUnlockAttempts = prefs[Keys.EMERGENCY_UNLOCK_ATTEMPTS] ?: 0,
            streakStartMs = prefs[Keys.STREAK_START_MS] ?: 0L,
            bestStreakDays = prefs[Keys.BEST_STREAK_DAYS] ?: 0,
            lastCheckInDayKey = prefs[Keys.LAST_CHECKIN_DAY_KEY] ?: 0,
            accountabilityPartnerName = prefs[Keys.ACCOUNTABILITY_PARTNER_NAME] ?: "",
            accountabilityPartnerContact = prefs[Keys.ACCOUNTABILITY_PARTNER_CONTACT] ?: "",
            dailyAffirmationsEnabled = prefs[Keys.DAILY_AFFIRMATIONS_ENABLED] ?: true,
            calmModeActive = prefs[Keys.CALM_MODE_ACTIVE] ?: false,
            calmModeUntilMs = prefs[Keys.CALM_MODE_UNTIL_MS] ?: 0L,
            calmPreventExit = prefs[Keys.CALM_PREVENT_EXIT] ?: true,
            calmAllowedPackages = prefs[Keys.CALM_ALLOWED_PACKAGES]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?: emptySet(),
            totalCalmSessions = prefs[Keys.TOTAL_CALM_SESSIONS] ?: 0,
            totalCalmMinutes = prefs[Keys.TOTAL_CALM_MINUTES] ?: 0,
            appLockType = prefs[Keys.APP_LOCK_TYPE]?.let {
                runCatching { AppLockType.valueOf(it) }.getOrNull()
            } ?: AppLockType.NONE,
            appLockHash = prefs[Keys.APP_LOCK_HASH] ?: "",
            appLockOnBackground = prefs[Keys.APP_LOCK_ON_BACKGROUND] ?: true,
            termsAccepted = prefs[Keys.TERMS_ACCEPTED] ?: false,
            permissionsSkipped = prefs[Keys.PERMISSIONS_SKIPPED] ?: false
        )
    }
}
