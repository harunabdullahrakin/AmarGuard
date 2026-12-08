package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class GuardRuntimeSnapshot(
    val settings: GuardSettingsState = GuardSettingsState(),
    val lockedApps: Map<String, LockedAppEntity> = emptyMap(),
    val webRules: List<BlockedWebRuleEntity> = emptyList()
)

class GuardRepository(
    private val context: Context,
    private val database: SelfGuardDatabase,
    private val preferences: GuardPreferencesDataSource
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lockedAppDao = database.lockedAppDao()
    private val webRuleDao = database.blockedWebRuleDao()
    private val eventDao = database.guardEventDao()

    private val _snapshot = MutableStateFlow(GuardRuntimeSnapshot())
    val snapshot: StateFlow<GuardRuntimeSnapshot> = _snapshot.asStateFlow()

    val settingsFlow: Flow<GuardSettingsState> = preferences.settingsFlow
    val lockedAppsFlow: Flow<List<LockedAppEntity>> = lockedAppDao.observeAll()
    val webRulesFlow: Flow<List<BlockedWebRuleEntity>> = webRuleDao.observeAll()
    val eventsFlow: Flow<List<GuardEventEntity>> = eventDao.observeRecent()

    private val lastWarningTimestampByKey = ConcurrentHashMap<String, Long>()

    var onPenaltyLockdownTriggered: ((Long) -> Unit)? = null

    init {
        scope.launch {
            if (webRuleDao.count() == 0) {
                webRuleDao.insertAll(GuardDecisionEngine.DEFAULT_WEB_RULES)
            }
        }
        scope.launch {
            combine(
                preferences.settingsFlow,
                lockedAppDao.observeAll(),
                webRuleDao.observeAll()
            ) { settings, apps, rules ->
                GuardRuntimeSnapshot(
                    settings = settings,
                    lockedApps = apps.associateBy { it.packageName },
                    webRules = rules
                )
            }.collect { snap ->
                _snapshot.value = snap
            }
        }
    }

    suspend fun loadInstalledAndPresetApps(): List<InstalledAppInfo> = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolved = pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        val selfPkg = context.packageName
        val installedMap = LinkedHashMap<String, InstalledAppInfo>()

        for (resolveInfo in resolved) {
            val pkg = resolveInfo.activityInfo?.packageName ?: continue
            if (pkg == selfPkg || pkg in GuardDecisionEngine.SETTINGS_PACKAGES) continue
            val label = resolveInfo.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
            installedMap.putIfAbsent(
                pkg,
                InstalledAppInfo(
                    packageName = pkg,
                    appName = label,
                    isInstalled = true,
                    isSystemCategoryHint = "Installed"
                )
            )
        }

        for (preset in GuardDecisionEngine.DISTRACTION_PRESET_APPS) {
            if (!installedMap.containsKey(preset.packageName)) {
                installedMap[preset.packageName] = preset
            }
        }

        installedMap.values.sortedWith(
            compareByDescending<InstalledAppInfo> { it.isInstalled }.thenBy { it.appName.lowercase() }
        )
    }

    suspend fun lockApp(
        packageName: String,
        appName: String,
        durationMs: Long,
        isStrictLocked: Boolean = true,
        blockInstalledReinstall: Boolean = true
    ): Result<LockedAppEntity> {
        val now = System.currentTimeMillis()
        val existing = lockedAppDao.getByPackage(packageName)
        val newUntil = if (durationMs <= 0L) 0L else now + durationMs

        // Strict lock prevents shortening an active lock timer
        if (existing != null && existing.isLocked && existing.isStrictLocked && existing.lockedUntilMs > now) {
            if (newUntil != 0L && newUntil < existing.lockedUntilMs) {
                return Result.failure(IllegalStateException("Strict lock active: duration can only be extended, not shortened."))
            }
        }

        val entity = LockedAppEntity(
            packageName = packageName,
            appName = appName,
            isLocked = true,
            lockedUntilMs = newUntil,
            isStrictLocked = isStrictLocked,
            blockInstalledReinstall = blockInstalledReinstall,
            createdAtMs = existing?.createdAtMs ?: now,
            lastTriggeredMs = existing?.lastTriggeredMs ?: 0L,
            attemptCount = existing?.attemptCount ?: 0
        )
        lockedAppDao.upsert(entity)
        return Result.success(entity)
    }

    suspend fun unlockApp(packageName: String): Result<Unit> {
        val now = System.currentTimeMillis()
        val existing = lockedAppDao.getByPackage(packageName) ?: return Result.success(Unit)
        val settings = _snapshot.value.settings
        if (!GuardDecisionEngine.canUnlockOrModifyApp(existing, settings, now)) {
            return Result.failure(
                IllegalStateException(
                    "Locked until ${GuardDecisionEngine.formatRemainingTime(existing.lockedUntilMs, now)}"
                )
            )
        }
        lockedAppDao.deleteByPackage(packageName)
        return Result.success(Unit)
    }

    suspend fun activateUrgeShield(durationMs: Long) {
        val now = System.currentTimeMillis()
        val untilMs = now + durationMs
        val installed = loadInstalledAndPresetApps()
        val targets = GuardDecisionEngine.DISTRACTION_PRESET_APPS.map { preset ->
            val actualName = installed.firstOrNull { it.packageName == preset.packageName }?.appName ?: preset.appName
            val existing = lockedAppDao.getByPackage(preset.packageName)
            val effectiveUntil = maxOf(existing?.lockedUntilMs ?: 0L, untilMs)
            LockedAppEntity(
                packageName = preset.packageName,
                appName = actualName,
                isLocked = true,
                lockedUntilMs = effectiveUntil,
                isStrictLocked = true,
                blockInstalledReinstall = true,
                createdAtMs = existing?.createdAtMs ?: now,
                lastTriggeredMs = existing?.lastTriggeredMs ?: 0L,
                attemptCount = existing?.attemptCount ?: 0
            )
        }
        lockedAppDao.upsertAll(targets)
        preferences.update { state ->
            state.copy(
                blockYoutubeShorts = true,
                blockFacebookReels = true,
                blockInstagramReels = true,
                blockTiktok = true,
                antiSettingsView = true,
                antiPowerRestart = true,
                reinstallMemoryLock = true,
                strictModeActive = true,
                urgeShieldActive = true,
                shortsLockUntilMs = maxOf(state.shortsLockUntilMs, untilMs),
                masterLockUntilMs = maxOf(state.masterLockUntilMs, untilMs)
            )
        }
        eventDao.insert(
            GuardEventEntity(
                eventType = GuardEventType.URGE_SHIELD_ACTIVATED,
                title = "Urge Shield Engaged",
                detail = "Strict lock activated for ${GuardDecisionEngine.formatRemainingTime(untilMs, now)}",
                countsAsWarning = false,
                timestampMs = now
            )
        )
    }

    suspend fun addWebRule(patternInput: String, ruleType: WebRuleType, category: String = "Custom"): Result<Unit> {
        val cleaned = if (ruleType == WebRuleType.IP_ADDRESS) {
            patternInput.trim()
        } else {
            GuardDecisionEngine.normalizePattern(patternInput)
        }
        if (cleaned.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter a valid domain, IP address, or keyword."))
        }
        if (ruleType == WebRuleType.IP_ADDRESS && !GuardDecisionEngine.isValidIpV4(cleaned)) {
            return Result.failure(IllegalArgumentException("Enter a valid IPv4 address (e.g., 198.51.100.4)."))
        }
        val now = System.currentTimeMillis()
        val masterUntil = _snapshot.value.settings.masterLockUntilMs
        webRuleDao.upsert(
            BlockedWebRuleEntity(
                pattern = cleaned,
                ruleType = ruleType,
                category = category,
                isEnabled = true,
                lockedUntilMs = if (masterUntil > now) masterUntil else 0L,
                createdAtMs = now
            )
        )
        return Result.success(Unit)
    }

    suspend fun toggleWebRule(rule: BlockedWebRuleEntity): Result<Unit> {
        val now = System.currentTimeMillis()
        val settings = _snapshot.value.settings
        if (rule.isEnabled && (!GuardDecisionEngine.canDisableShield(settings, now) || rule.lockedUntilMs > now)) {
            return Result.failure(IllegalStateException("Cannot disable web rule during an active strict lock."))
        }
        webRuleDao.upsert(rule.copy(isEnabled = !rule.isEnabled))
        return Result.success(Unit)
    }

    suspend fun deleteWebRule(rule: BlockedWebRuleEntity): Result<Unit> {
        val now = System.currentTimeMillis()
        val settings = _snapshot.value.settings
        if (rule.isEnabled && (!GuardDecisionEngine.canDisableShield(settings, now) || rule.lockedUntilMs > now)) {
            return Result.failure(IllegalStateException("Cannot remove active rule during strict lock."))
        }
        webRuleDao.deleteById(rule.id)
        return Result.success(Unit)
    }

    suspend fun updateShieldSettings(transform: (GuardSettingsState) -> GuardSettingsState): Result<Unit> {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        val proposed = transform(current)
        if (!GuardDecisionEngine.canDisableShield(current, now)) {
            // During strict master lock, disallow weakening active shields
            val weakened = (!proposed.blockYoutubeShorts && current.blockYoutubeShorts) ||
                (!proposed.blockFacebookReels && current.blockFacebookReels) ||
                (!proposed.blockInstagramReels && current.blockInstagramReels) ||
                (!proposed.blockTiktok && current.blockTiktok) ||
                (!proposed.antiSettingsView && current.antiSettingsView) ||
                (!proposed.antiPowerRestart && current.antiPowerRestart) ||
                (!proposed.strictModeActive && current.strictModeActive) ||
                (proposed.warningThreshold > current.warningThreshold) ||
                (proposed.lockdownDurationMinutes < current.lockdownDurationMinutes)
            if (weakened) {
                return Result.failure(
                    IllegalStateException(
                        "Strict Guard active for ${GuardDecisionEngine.formatRemainingTime(current.masterLockUntilMs, now)}. Shields cannot be weakened."
                    )
                )
            }
        }
        preferences.update { proposed }
        return Result.success(Unit)
    }

    suspend fun setDarkModePreferred(dark: Boolean) {
        preferences.update { it.copy(darkModePreferred = dark) }
    }

    suspend fun setVpnFilterEnabled(enabled: Boolean) {
        preferences.update { it.copy(vpnFilterEnabled = enabled) }
    }

    suspend fun recordInfractionAndCheckLockdown(
        eventType: GuardEventType,
        title: String,
        detail: String,
        packageName: String? = null,
        countsAsWarning: Boolean = true
    ): Boolean {
        val now = System.currentTimeMillis()
        val dedupeKey = "${eventType.name}:${packageName ?: title}"
        val lastAt = lastWarningTimestampByKey[dedupeKey] ?: 0L
        if (now - lastAt < 2_500L) {
            return false
        }
        lastWarningTimestampByKey[dedupeKey] = now

        if (packageName != null) {
            lockedAppDao.incrementAttempt(packageName, now)
        }

        var triggeredLockdownUntil = 0L
        preferences.update { current ->
            val nextBlocks = current.totalBlocksCount + 1
            if (!countsAsWarning) {
                current.copy(totalBlocksCount = nextBlocks)
            } else {
                val nextWarnings = current.warningCount + 1
                if (nextWarnings >= current.warningThreshold) {
                    val lockdownMs = current.lockdownDurationMinutes * 60_000L
                    triggeredLockdownUntil = now + lockdownMs
                    current.copy(
                        warningCount = 0,
                        lockdownUntilMs = triggeredLockdownUntil,
                        totalLockdownsTriggered = current.totalLockdownsTriggered + 1,
                        totalBlocksCount = nextBlocks
                    )
                } else {
                    current.copy(
                        warningCount = nextWarnings,
                        totalBlocksCount = nextBlocks
                    )
                }
            }
        }

        eventDao.insert(
            GuardEventEntity(
                eventType = eventType,
                title = title,
                detail = detail,
                packageName = packageName,
                countsAsWarning = countsAsWarning,
                timestampMs = now
            )
        )

        if (triggeredLockdownUntil > 0L) {
            eventDao.insert(
                GuardEventEntity(
                    eventType = GuardEventType.DEVICE_LOCKDOWN_TRIGGERED,
                    title = "Auto Phone Lockdown Triggered",
                    detail = "Warning limit reached. Phone locked for ${_snapshot.value.settings.lockdownDurationMinutes} minutes.",
                    countsAsWarning = false,
                    timestampMs = now + 1L
                )
            )
            onPenaltyLockdownTriggered?.invoke(triggeredLockdownUntil)
            return true
        }
        return false
    }

    suspend fun onPackageAddedOrReplaced(packageName: String) {
        if (packageName == context.packageName) return
        val now = System.currentTimeMillis()
        val current = _snapshot.value
        val existing = lockedAppDao.getByPackage(packageName)

        // 1. Re-enforce persistent lock if previously blocked and reinstalled
        if (existing != null && current.settings.reinstallMemoryLock && existing.blockInstalledReinstall) {
            if (existing.lockedUntilMs == 0L || existing.lockedUntilMs > now) {
                lockedAppDao.upsert(existing.copy(isLocked = true))
                eventDao.insert(
                    GuardEventEntity(
                        eventType = GuardEventType.NEW_APP_AUTO_BLOCKED,
                        title = "Reinstalled App Re-Locked",
                        detail = "${existing.appName} lock persisted across reinstall.",
                        packageName = packageName,
                        countsAsWarning = true,
                        timestampMs = now
                    )
                )
                return
            }
        }

        // 2. Auto-block newly installed apps if enabled during an active lock
        val hasActiveCommitment = GuardDecisionEngine.isMasterLockActive(current.settings, now) ||
            current.lockedApps.values.any { GuardDecisionEngine.isAppActivelyLocked(it, now) }
        if (current.settings.autoBlockNewApps && hasActiveCommitment) {
            val label = runCatching {
                val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
                context.packageManager.getApplicationLabel(appInfo).toString()
            }.getOrDefault(packageName)
            val lockUntil = maxOf(
                current.settings.masterLockUntilMs,
                current.lockedApps.values.maxOfOrNull { it.lockedUntilMs } ?: (now + LockPresetDuration.DAY_MS)
            )
            lockedAppDao.upsert(
                LockedAppEntity(
                    packageName = packageName,
                    appName = label,
                    isLocked = true,
                    lockedUntilMs = lockUntil,
                    isStrictLocked = true,
                    blockInstalledReinstall = true,
                    createdAtMs = now
                )
            )
            eventDao.insert(
                GuardEventEntity(
                    eventType = GuardEventType.NEW_APP_AUTO_BLOCKED,
                    title = "New App Auto-Blocked",
                    detail = "$label was installed during active lock and blocked automatically.",
                    packageName = packageName,
                    countsAsWarning = false,
                    timestampMs = now
                )
            )
        }
    }

    suspend fun clearExpiredLockdownIfNeeded() {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        if (current.lockdownUntilMs in 1..now) {
            preferences.update { it.copy(lockdownUntilMs = 0L) }
        }
    }

    suspend fun clearLogs() {
        eventDao.clearAll()
    }
}
