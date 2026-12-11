package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.security.MessageDigest

enum class DevicePlatform(val label: String) {
    ANDROID("Android"),
    CHROME_EXTENSION("Chrome Extension"),
    WINDOWS("Windows PC"),
    MACOS("macOS"),
    LINUX("Linux");

    val isDesktop: Boolean
        get() = this == WINDOWS || this == MACOS || this == LINUX

    companion object {
        fun fromRaw(raw: String?): DevicePlatform =
            entries.firstOrNull { it.name == raw } ?: ANDROID
    }
}

sealed interface CloudUiState<out T> {
    data object Loading : CloudUiState<Nothing>
    data class Success<T>(val data: T) : CloudUiState<T>
    data class Error(val message: String) : CloudUiState<Nothing>
}

@Keep
@IgnoreExtraProperties
data class CloudUserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    val shieldEnabled: Boolean = true,
    val blockYoutubeShorts: Boolean = true,
    val blockFacebookReels: Boolean = true,
    val blockInstagramReels: Boolean = true,
    val blockTiktok: Boolean = true,
    val blockSnapchatSpotlight: Boolean = false,
    val blockSemiNudeContent: Boolean = true,
    val blockNudeContent: Boolean = true,
    val visualShieldMode: String = VisualShieldActionMode.BLUR_AND_BLOCK.name,
    val visualSensitivity: String = VisualSensitivity.BALANCED.name,
    val parentEmergencyEmail: String? = null,
    val parentEmergencyEmailLocked: Boolean = false,
    val emergencyUnlockCodeHash: String? = null,
    val emergencyUnlockSalt: String? = null,
    val emergencyUnlockExpiresAtMs: Long? = null,
    val emergencyUnlockAttempts: Int? = null,
    val strictModeActive: Boolean = false,
    val masterLockUntilMs: Long = 0L,
    val calmModeActive: Boolean = false,
    val calmModeUntilMs: Long = 0L,
    val calmPreventExit: Boolean = true,
    val scheduleEnabled: Boolean? = null,
    val scheduleStartMinutes: Int? = null,
    val scheduleEndMinutes: Int? = null,
    val scheduleDaysMask: Int? = null,
    val scheduleTimeZoneId: String? = null,
    val scheduleBlockOnlyDuringWindow: Boolean? = null,
    val dnsFilterProfile: String = DnsFilterProfile.CLEANBROWSING_FAMILY.name,
    val warningThreshold: Int = 3,
    val lockdownDurationMinutes: Int = 5,
    val streakStartMs: Long = 0L,
    val bestStreakDays: Int = 0,
    val totalBlocksCount: Int = 0,
    val accountabilityPartnerName: String? = null,
    val accountabilityPartnerContact: String? = null,
    val lastSyncedDeviceName: String? = null,
    val lastSyncedPlatform: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedDnsProfile(): DnsFilterProfile =
        DnsFilterProfile.entries.firstOrNull { it.name == dnsFilterProfile }
            ?: DnsFilterProfile.CLEANBROWSING_FAMILY

    fun resolvedVisualShieldMode(): VisualShieldActionMode =
        VisualShieldActionMode.entries.firstOrNull { it.name == visualShieldMode }
            ?: VisualShieldActionMode.BLUR_AND_BLOCK

    fun resolvedVisualSensitivity(): VisualSensitivity =
        VisualSensitivity.entries.firstOrNull { it.name == visualSensitivity }
            ?: VisualSensitivity.BALANCED
}

@Keep
@IgnoreExtraProperties
data class CloudWebRule(
    @DocumentId val id: String = "",
    val userId: String = "",
    val pattern: String = "",
    val ruleType: String = WebRuleType.DOMAIN.name,
    val category: String = "Custom",
    val enabled: Boolean = true,
    val lockedUntilMs: Long = 0L,
    val createdAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedRuleType(): WebRuleType =
        WebRuleType.entries.firstOrNull { it.name == ruleType } ?: WebRuleType.DOMAIN
}

@Keep
@IgnoreExtraProperties
data class CloudLockedApp(
    @DocumentId val id: String = "",
    val userId: String = "",
    val platform: String = DevicePlatform.ANDROID.name,
    val appIdentifier: String = "",
    val appName: String = "",
    val locked: Boolean = true,
    val lockedUntilMs: Long = 0L,
    val strictLocked: Boolean = true,
    val blockReinstall: Boolean = true,
    val unlockCooldownMinutes: Int = 0,
    val createdAtMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedPlatform(): DevicePlatform = DevicePlatform.fromRaw(platform)
}

@Keep
@IgnoreExtraProperties
data class SyncedDevice(
    @DocumentId val id: String = "",
    val userId: String = "",
    val deviceName: String = "",
    val platform: String = DevicePlatform.ANDROID.name,
    val appVersion: String = "1.0",
    val shieldActive: Boolean = true,
    val lastSeenMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    fun resolvedPlatform(): DevicePlatform = DevicePlatform.fromRaw(platform)

    fun isOnline(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (lastSeenMs <= 0L) return false
        return (nowMs - lastSeenMs) in -60_000L..ONLINE_WINDOW_MS
    }

    companion object {
        const val ONLINE_WINDOW_MS = 180_000L
    }
}

@Keep
@IgnoreExtraProperties
data class CloudGuardEvent(
    @DocumentId val id: String = "",
    val userId: String = "",
    val platform: String = DevicePlatform.ANDROID.name,
    val deviceName: String = "",
    val eventType: String = GuardEventType.WEB_BLOCKED.name,
    val title: String = "",
    val detail: String = "",
    val timestampMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

object CloudDocIds {
    private val SAFE_REGEX = Regex("[^a-zA-Z0-9_\\-]")

    fun sanitizeId(raw: String, prefix: String): String {
        val cleaned = raw.trim().lowercase().replace(SAFE_REGEX, "_").trim('_').take(48)
        val hash = shortSha256(raw.trim().lowercase())
        val base = if (cleaned.isNotBlank()) "${prefix}_${cleaned}_$hash" else "${prefix}_$hash"
        return base.take(120)
    }

    fun webRuleId(ruleType: WebRuleType, pattern: String): String =
        sanitizeId("${ruleType.name}_${pattern.trim().lowercase()}", "rule")

    fun lockedAppId(platform: DevicePlatform, appIdentifier: String): String =
        sanitizeId("${platform.name}_${appIdentifier.trim().lowercase()}", "app")

    fun deviceId(rawSeed: String): String =
        sanitizeId(rawSeed, "dev")

    fun eventId(platform: DevicePlatform, timestampMs: Long, title: String): String =
        sanitizeId("${platform.name}_${timestampMs}_${title.take(24)}", "evt")

    private fun shortSha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
