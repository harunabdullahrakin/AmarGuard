package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.guardDataStore: DataStore<Preferences> by preferencesDataStore(name = "self_guard_prefs")

class GuardPreferencesDataSource(private val context: Context) {

    private object Keys {
        val BLOCK_YOUTUBE_SHORTS = booleanPreferencesKey("block_youtube_shorts")
        val BLOCK_FACEBOOK_REELS = booleanPreferencesKey("block_facebook_reels")
        val BLOCK_INSTAGRAM_REELS = booleanPreferencesKey("block_instagram_reels")
        val BLOCK_TIKTOK = booleanPreferencesKey("block_tiktok")
        val BLOCK_SNAPCHAT_SPOTLIGHT = booleanPreferencesKey("block_snapchat_spotlight")
        val SHORTS_LOCK_UNTIL_MS = longPreferencesKey("shorts_lock_until_ms")

        val ANTI_SETTINGS_VIEW = booleanPreferencesKey("anti_settings_view")
        val ANTI_POWER_RESTART = booleanPreferencesKey("anti_power_restart")
        val AUTO_BLOCK_NEW_APPS = booleanPreferencesKey("auto_block_new_apps")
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
        val SCHEDULE_ENABLED = booleanPreferencesKey("schedule_enabled")
        val SCHEDULE_START_MINUTES = intPreferencesKey("schedule_start_minutes")
        val SCHEDULE_END_MINUTES = intPreferencesKey("schedule_end_minutes")
        val CHALLENGE_LOCK_ENABLED = booleanPreferencesKey("challenge_lock_enabled")
        val SETTING_CHANGE_COOLDOWN_ENABLED = booleanPreferencesKey("setting_change_cooldown_enabled")
        val SETTING_CHANGE_COOLDOWN_MINUTES = intPreferencesKey("setting_change_cooldown_minutes")
    }

    val settingsFlow: Flow<GuardSettingsState> = context.guardDataStore.data.map { prefs ->
        GuardSettingsState(
            blockYoutubeShorts = prefs[Keys.BLOCK_YOUTUBE_SHORTS] ?: true,
            blockFacebookReels = prefs[Keys.BLOCK_FACEBOOK_REELS] ?: true,
            blockInstagramReels = prefs[Keys.BLOCK_INSTAGRAM_REELS] ?: true,
            blockTiktok = prefs[Keys.BLOCK_TIKTOK] ?: true,
            blockSnapchatSpotlight = prefs[Keys.BLOCK_SNAPCHAT_SPOTLIGHT] ?: false,
            shortsLockUntilMs = prefs[Keys.SHORTS_LOCK_UNTIL_MS] ?: 0L,
            antiSettingsView = prefs[Keys.ANTI_SETTINGS_VIEW] ?: true,
            antiPowerRestart = prefs[Keys.ANTI_POWER_RESTART] ?: true,
            autoBlockNewApps = prefs[Keys.AUTO_BLOCK_NEW_APPS] ?: false,
            reinstallMemoryLock = prefs[Keys.REINSTALL_MEMORY_LOCK] ?: true,
            strictModeActive = prefs[Keys.STRICT_MODE_ACTIVE] ?: false,
            masterLockUntilMs = prefs[Keys.MASTER_LOCK_UNTIL_MS] ?: 0L,
            vpnFilterEnabled = prefs[Keys.VPN_FILTER_ENABLED] ?: false,
            warningCount = prefs[Keys.WARNING_COUNT] ?: 0,
            warningThreshold = prefs[Keys.WARNING_THRESHOLD] ?: 3,
            lockdownDurationMinutes = prefs[Keys.LOCKDOWN_DURATION_MINUTES] ?: 5,
            lockdownUntilMs = prefs[Keys.LOCKDOWN_UNTIL_MS] ?: 0L,
            totalLockdownsTriggered = prefs[Keys.TOTAL_LOCKDOWNS] ?: 0,
            totalBlocksCount = prefs[Keys.TOTAL_BLOCKS] ?: 0,
            urgeShieldActive = prefs[Keys.URGE_SHIELD_ACTIVE] ?: false,
            darkModePreferred = prefs[Keys.DARK_MODE_PREFERRED] ?: true,
            scheduleEnabled = prefs[Keys.SCHEDULE_ENABLED] ?: false,
            scheduleStartMinutes = prefs[Keys.SCHEDULE_START_MINUTES] ?: (9 * 60),
            scheduleEndMinutes = prefs[Keys.SCHEDULE_END_MINUTES] ?: (17 * 60),
            challengeLockEnabled = prefs[Keys.CHALLENGE_LOCK_ENABLED] ?: true,
            settingChangeCooldownEnabled = prefs[Keys.SETTING_CHANGE_COOLDOWN_ENABLED] ?: false,
            settingChangeCooldownMinutes = prefs[Keys.SETTING_CHANGE_COOLDOWN_MINUTES] ?: 15
        )
    }

    suspend fun update(transform: (GuardSettingsState) -> GuardSettingsState) {
        context.guardDataStore.edit { prefs ->
            val current = GuardSettingsState(
                blockYoutubeShorts = prefs[Keys.BLOCK_YOUTUBE_SHORTS] ?: true,
                blockFacebookReels = prefs[Keys.BLOCK_FACEBOOK_REELS] ?: true,
                blockInstagramReels = prefs[Keys.BLOCK_INSTAGRAM_REELS] ?: true,
                blockTiktok = prefs[Keys.BLOCK_TIKTOK] ?: true,
                blockSnapchatSpotlight = prefs[Keys.BLOCK_SNAPCHAT_SPOTLIGHT] ?: false,
                shortsLockUntilMs = prefs[Keys.SHORTS_LOCK_UNTIL_MS] ?: 0L,
                antiSettingsView = prefs[Keys.ANTI_SETTINGS_VIEW] ?: true,
                antiPowerRestart = prefs[Keys.ANTI_POWER_RESTART] ?: true,
                autoBlockNewApps = prefs[Keys.AUTO_BLOCK_NEW_APPS] ?: false,
                reinstallMemoryLock = prefs[Keys.REINSTALL_MEMORY_LOCK] ?: true,
                strictModeActive = prefs[Keys.STRICT_MODE_ACTIVE] ?: false,
                masterLockUntilMs = prefs[Keys.MASTER_LOCK_UNTIL_MS] ?: 0L,
                vpnFilterEnabled = prefs[Keys.VPN_FILTER_ENABLED] ?: false,
                warningCount = prefs[Keys.WARNING_COUNT] ?: 0,
                warningThreshold = prefs[Keys.WARNING_THRESHOLD] ?: 3,
                lockdownDurationMinutes = prefs[Keys.LOCKDOWN_DURATION_MINUTES] ?: 5,
                lockdownUntilMs = prefs[Keys.LOCKDOWN_UNTIL_MS] ?: 0L,
                totalLockdownsTriggered = prefs[Keys.TOTAL_LOCKDOWNS] ?: 0,
                totalBlocksCount = prefs[Keys.TOTAL_BLOCKS] ?: 0,
                urgeShieldActive = prefs[Keys.URGE_SHIELD_ACTIVE] ?: false,
                darkModePreferred = prefs[Keys.DARK_MODE_PREFERRED] ?: true,
                scheduleEnabled = prefs[Keys.SCHEDULE_ENABLED] ?: false,
                scheduleStartMinutes = prefs[Keys.SCHEDULE_START_MINUTES] ?: (9 * 60),
                scheduleEndMinutes = prefs[Keys.SCHEDULE_END_MINUTES] ?: (17 * 60),
                challengeLockEnabled = prefs[Keys.CHALLENGE_LOCK_ENABLED] ?: true,
                settingChangeCooldownEnabled = prefs[Keys.SETTING_CHANGE_COOLDOWN_ENABLED] ?: false,
                settingChangeCooldownMinutes = prefs[Keys.SETTING_CHANGE_COOLDOWN_MINUTES] ?: 15
            )
            val updated = transform(current)
            prefs[Keys.BLOCK_YOUTUBE_SHORTS] = updated.blockYoutubeShorts
            prefs[Keys.BLOCK_FACEBOOK_REELS] = updated.blockFacebookReels
            prefs[Keys.BLOCK_INSTAGRAM_REELS] = updated.blockInstagramReels
            prefs[Keys.BLOCK_TIKTOK] = updated.blockTiktok
            prefs[Keys.BLOCK_SNAPCHAT_SPOTLIGHT] = updated.blockSnapchatSpotlight
            prefs[Keys.SHORTS_LOCK_UNTIL_MS] = updated.shortsLockUntilMs
            prefs[Keys.ANTI_SETTINGS_VIEW] = updated.antiSettingsView
            prefs[Keys.ANTI_POWER_RESTART] = updated.antiPowerRestart
            prefs[Keys.AUTO_BLOCK_NEW_APPS] = updated.autoBlockNewApps
            prefs[Keys.REINSTALL_MEMORY_LOCK] = updated.reinstallMemoryLock
            prefs[Keys.STRICT_MODE_ACTIVE] = updated.strictModeActive
            prefs[Keys.MASTER_LOCK_UNTIL_MS] = updated.masterLockUntilMs
            prefs[Keys.VPN_FILTER_ENABLED] = updated.vpnFilterEnabled
            prefs[Keys.WARNING_COUNT] = updated.warningCount
            prefs[Keys.WARNING_THRESHOLD] = updated.warningThreshold
            prefs[Keys.LOCKDOWN_DURATION_MINUTES] = updated.lockdownDurationMinutes
            prefs[Keys.LOCKDOWN_UNTIL_MS] = updated.lockdownUntilMs
            prefs[Keys.TOTAL_LOCKDOWNS] = updated.totalLockdownsTriggered
            prefs[Keys.TOTAL_BLOCKS] = updated.totalBlocksCount
            prefs[Keys.URGE_SHIELD_ACTIVE] = updated.urgeShieldActive
            prefs[Keys.DARK_MODE_PREFERRED] = updated.darkModePreferred
            prefs[Keys.SCHEDULE_ENABLED] = updated.scheduleEnabled
            prefs[Keys.SCHEDULE_START_MINUTES] = updated.scheduleStartMinutes
            prefs[Keys.SCHEDULE_END_MINUTES] = updated.scheduleEndMinutes
            prefs[Keys.CHALLENGE_LOCK_ENABLED] = updated.challengeLockEnabled
            prefs[Keys.SETTING_CHANGE_COOLDOWN_ENABLED] = updated.settingChangeCooldownEnabled
            prefs[Keys.SETTING_CHANGE_COOLDOWN_MINUTES] = updated.settingChangeCooldownMinutes
        }
    }
}
