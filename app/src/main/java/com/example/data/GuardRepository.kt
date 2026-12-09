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

sealed class CooldownActionResult {
    data class Completed(val message: String) : CooldownActionResult()
    data class Queued(val label: String, val readyAtMs: Long) : CooldownActionResult()
    data class Waiting(val label: String, val readyAtMs: Long) : CooldownActionResult()
    data class Blocked(val reason: String) : CooldownActionResult()
}

class GuardRepository(
    private val context: Context,
    private val database: SelfGuardDatabase,
    private val preferences: GuardPreferencesDataSource
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lockedAppDao = database.lockedAppDao()
    private val webRuleDao = database.blockedWebRuleDao()
    private val pendingChangeDao = database.pendingChangeDao()
    private val eventDao = database.guardEventDao()

    private val _snapshot = MutableStateFlow(GuardRuntimeSnapshot())
    val snapshot: StateFlow<GuardRuntimeSnapshot> = _snapshot.asStateFlow()

    val settingsFlow: Flow<GuardSettingsState> = preferences.settingsFlow
    val lockedAppsFlow: Flow<List<LockedAppEntity>> = lockedAppDao.observeAll()
    val webRulesFlow: Flow<List<BlockedWebRuleEntity>> = webRuleDao.observeAll()
    val pendingChangesFlow: Flow<List<PendingChangeEntity>> = pendingChangeDao.observeAll()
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
            val label = resolveInfo.loadLabel(pm).toString().takeIf { it.isNotBlank() } ?: pkg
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
        blockInstalledReinstall: Boolean = true,
        unlockCooldownMinutes: Int = 0
    ): Result<LockedAppEntity> {
        val now = System.currentTimeMillis()
        val existing = lockedAppDao.getByPackage(packageName)
        val newUntil = if (durationMs <= 0L) 0L else now + durationMs

        // Strict lock prevents shortening an active lock timer or lowering cooldown
        if (existing != null && existing.isLocked && existing.isStrictLocked && existing.lockedUntilMs > now) {
            if (newUntil != 0L && newUntil < existing.lockedUntilMs) {
                return Result.failure(IllegalStateException("Strict lock active: can only extend duration."))
            }
        }
        val effectiveCooldown = if (existing != null && existing.isLocked && existing.unlockCooldownMinutes > unlockCooldownMinutes) {
            existing.unlockCooldownMinutes
        } else {
            unlockCooldownMinutes
        }

        val entity = LockedAppEntity(
            packageName = packageName,
            appName = appName,
            isLocked = true,
            lockedUntilMs = newUntil,
            isStrictLocked = isStrictLocked,
            blockInstalledReinstall = blockInstalledReinstall,
            unlockCooldownMinutes = effectiveCooldown,
            createdAtMs = existing?.createdAtMs ?: now,
            lastTriggeredMs = existing?.lastTriggeredMs ?: 0L,
            attemptCount = existing?.attemptCount ?: 0
        )
        lockedAppDao.upsert(entity)
        pendingChangeDao.deleteById("app:$packageName")
        return Result.success(entity)
    }

    suspend fun requestOrUnlockApp(packageName: String): CooldownActionResult {
        val now = System.currentTimeMillis()
        val existing = lockedAppDao.getByPackage(packageName)
            ?: return CooldownActionResult.Completed("App unlocked.")
        val settings = _snapshot.value.settings
        if (!GuardDecisionEngine.canUnlockOrModifyApp(existing, settings, now)) {
            return CooldownActionResult.Blocked(
                "Locked for ${GuardDecisionEngine.formatRemainingTime(existing.lockedUntilMs, now)}"
            )
        }

        val cooldownMins = maxOf(
            existing.unlockCooldownMinutes,
            if (settings.settingChangeCooldownEnabled) settings.settingChangeCooldownMinutes else 0
        )
        val pendingId = "app:$packageName"
        if (cooldownMins > 0) {
            val pending = pendingChangeDao.getById(pendingId)
            if (pending == null) {
                val readyAt = now + cooldownMins * 60_000L
                pendingChangeDao.upsert(
                    PendingChangeEntity(
                        id = pendingId,
                        actionType = PendingActionType.UNLOCK_APP,
                        targetKey = packageName,
                        targetLabel = "Unlock ${existing.appName}",
                        requestedAtMs = now,
                        readyAtMs = readyAt,
                        notified = false
                    )
                )
                return CooldownActionResult.Queued("Unlock ${existing.appName}", readyAt)
            } else if (now < pending.readyAtMs) {
                return CooldownActionResult.Waiting(pending.targetLabel, pending.readyAtMs)
            } else {
                pendingChangeDao.deleteById(pendingId)
            }
        }

        lockedAppDao.deleteByPackage(packageName)
        return CooldownActionResult.Completed("${existing.appName} unlocked.")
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

    suspend fun requestOrToggleWebRule(rule: BlockedWebRuleEntity): CooldownActionResult {
        val now = System.currentTimeMillis()
        val settings = _snapshot.value.settings
        if (rule.isEnabled && (!GuardDecisionEngine.canDisableShield(settings, now) || rule.lockedUntilMs > now)) {
            return CooldownActionResult.Blocked("Locked during active strict commitment.")
        }
        if (rule.isEnabled && settings.settingChangeCooldownEnabled && settings.settingChangeCooldownMinutes > 0) {
            val pendingId = "web_disable:${rule.id}"
            val pending = pendingChangeDao.getById(pendingId)
            if (pending == null) {
                val readyAt = now + settings.settingChangeCooldownMinutes * 60_000L
                pendingChangeDao.upsert(
                    PendingChangeEntity(
                        id = pendingId,
                        actionType = PendingActionType.DISABLE_WEB_RULE,
                        targetKey = rule.id.toString(),
                        targetLabel = "Disable ${rule.pattern}",
                        requestedAtMs = now,
                        readyAtMs = readyAt
                    )
                )
                return CooldownActionResult.Queued("Disable ${rule.pattern}", readyAt)
            } else if (now < pending.readyAtMs) {
                return CooldownActionResult.Waiting(pending.targetLabel, pending.readyAtMs)
            } else {
                pendingChangeDao.deleteById(pendingId)
            }
        }
        webRuleDao.upsert(rule.copy(isEnabled = !rule.isEnabled))
        return CooldownActionResult.Completed("Updated ${rule.pattern}")
    }

    suspend fun requestOrDeleteWebRule(rule: BlockedWebRuleEntity): CooldownActionResult {
        val now = System.currentTimeMillis()
        val settings = _snapshot.value.settings
        if (rule.isEnabled && (!GuardDecisionEngine.canDisableShield(settings, now) || rule.lockedUntilMs > now)) {
            return CooldownActionResult.Blocked("Locked during active strict commitment.")
        }
        if (rule.isEnabled && settings.settingChangeCooldownEnabled && settings.settingChangeCooldownMinutes > 0) {
            val pendingId = "web_delete:${rule.id}"
            val pending = pendingChangeDao.getById(pendingId)
            if (pending == null) {
                val readyAt = now + settings.settingChangeCooldownMinutes * 60_000L
                pendingChangeDao.upsert(
                    PendingChangeEntity(
                        id = pendingId,
                        actionType = PendingActionType.DELETE_WEB_RULE,
                        targetKey = rule.id.toString(),
                        targetLabel = "Delete ${rule.pattern}",
                        requestedAtMs = now,
                        readyAtMs = readyAt
                    )
                )
                return CooldownActionResult.Queued("Delete ${rule.pattern}", readyAt)
            } else if (now < pending.readyAtMs) {
                return CooldownActionResult.Waiting(pending.targetLabel, pending.readyAtMs)
            } else {
                pendingChangeDao.deleteById(pendingId)
            }
        }
        webRuleDao.deleteById(rule.id)
        return CooldownActionResult.Completed("Removed ${rule.pattern}")
    }

    suspend fun requestOrUpdateSetting(
        settingKey: String,
        label: String,
        transform: (GuardSettingsState) -> GuardSettingsState
    ): CooldownActionResult {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        val proposed = transform(current)
        val weakened = isSettingWeakened(current, proposed)

        if (!GuardDecisionEngine.canDisableShield(current, now) && weakened) {
            return CooldownActionResult.Blocked(
                "Strict lock active (${GuardDecisionEngine.formatRemainingTime(current.masterLockUntilMs, now)})"
            )
        }

        if (weakened && current.settingChangeCooldownEnabled && current.settingChangeCooldownMinutes > 0) {
            val baseKey = settingKey.substringBefore(":")
            val pendingId = "setting:$baseKey"
            val pending = pendingChangeDao.getById(pendingId)
            if (pending == null) {
                val readyAt = now + current.settingChangeCooldownMinutes * 60_000L
                pendingChangeDao.upsert(
                    PendingChangeEntity(
                        id = pendingId,
                        actionType = PendingActionType.DISABLE_SETTING,
                        targetKey = settingKey,
                        targetLabel = label,
                        requestedAtMs = now,
                        readyAtMs = readyAt
                    )
                )
                return CooldownActionResult.Queued(label, readyAt)
            } else if (now < pending.readyAtMs) {
                return CooldownActionResult.Waiting(pending.targetLabel, pending.readyAtMs)
            } else {
                pendingChangeDao.deleteById(pendingId)
            }
        }

        preferences.update { proposed }
        return CooldownActionResult.Completed("Updated")
    }

    suspend fun updateShieldSettings(transform: (GuardSettingsState) -> GuardSettingsState): Result<Unit> {
        return when (val res = requestOrUpdateSetting("general", "Update Settings", transform)) {
            is CooldownActionResult.Completed -> Result.success(Unit)
            is CooldownActionResult.Blocked -> Result.failure(IllegalStateException(res.reason))
            is CooldownActionResult.Queued -> Result.failure(
                IllegalStateException("Cooldown started (${GuardDecisionEngine.formatRemainingTime(res.readyAtMs)})")
            )
            is CooldownActionResult.Waiting -> Result.failure(
                IllegalStateException("Cooldown active (${GuardDecisionEngine.formatRemainingTime(res.readyAtMs)})")
            )
        }
    }

    suspend fun confirmReadyPendingChange(item: PendingChangeEntity): CooldownActionResult {
        val now = System.currentTimeMillis()
        if (now < item.readyAtMs) {
            return CooldownActionResult.Waiting(item.targetLabel, item.readyAtMs)
        }
        return when (item.actionType) {
            PendingActionType.UNLOCK_APP -> requestOrUnlockApp(item.targetKey)
            PendingActionType.DISABLE_WEB_RULE -> {
                val id = item.targetKey.toLongOrNull() ?: return CooldownActionResult.Blocked("Invalid rule")
                val rule = webRuleDao.getById(id) ?: run {
                    pendingChangeDao.deleteById(item.id)
                    return CooldownActionResult.Completed("Rule removed")
                }
                requestOrToggleWebRule(rule)
            }
            PendingActionType.DELETE_WEB_RULE -> {
                val id = item.targetKey.toLongOrNull() ?: return CooldownActionResult.Blocked("Invalid rule")
                val rule = webRuleDao.getById(id) ?: run {
                    pendingChangeDao.deleteById(item.id)
                    return CooldownActionResult.Completed("Rule removed")
                }
                requestOrDeleteWebRule(rule)
            }
            PendingActionType.DISABLE_SETTING -> {
                val res = applyPendingSettingKey(item.targetKey)
                if (res is CooldownActionResult.Completed) {
                    pendingChangeDao.deleteById(item.id)
                }
                res
            }
        }
    }

    suspend fun cancelPendingChange(id: String) {
        pendingChangeDao.deleteById(id)
    }

    suspend fun getDueUnnotifiedPendingChanges(nowMs: Long): List<PendingChangeEntity> {
        return pendingChangeDao.getDueUnnotified(nowMs)
    }

    suspend fun markPendingChangeNotified(id: String) {
        pendingChangeDao.markNotified(id)
    }

    private suspend fun applyPendingSettingKey(key: String): CooldownActionResult {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        if (!GuardDecisionEngine.canDisableShield(current, now)) {
            return CooldownActionResult.Blocked("Strict lock active")
        }
        val baseKey = key.substringBefore(":")
        val intValue = key.substringAfter(":", "").toIntOrNull()
        preferences.update { state ->
            when (baseKey) {
                "blockYoutubeShorts" -> state.copy(blockYoutubeShorts = false)
                "blockFacebookReels" -> state.copy(blockFacebookReels = false)
                "blockInstagramReels" -> state.copy(blockInstagramReels = false)
                "blockTiktok" -> state.copy(blockTiktok = false)
                "blockSnapchatSpotlight" -> state.copy(blockSnapchatSpotlight = false)
                "antiSettingsView" -> state.copy(antiSettingsView = false)
                "antiPowerRestart" -> state.copy(antiPowerRestart = false)
                "autoBlockNewApps" -> state.copy(autoBlockNewApps = false)
                "reinstallMemoryLock" -> state.copy(reinstallMemoryLock = false)
                "challengeLockEnabled" -> state.copy(challengeLockEnabled = false)
                "scheduleEnabled" -> state.copy(scheduleEnabled = false)
                "vpnFilterEnabled" -> state.copy(vpnFilterEnabled = false)
                "settingChangeCooldownEnabled" -> state.copy(settingChangeCooldownEnabled = false)
                "settingChangeCooldownMinutes" -> if (intValue != null) {
                    state.copy(settingChangeCooldownMinutes = intValue.coerceIn(1, 1440))
                } else state
                "warningThreshold" -> if (intValue != null) {
                    state.copy(warningThreshold = intValue.coerceIn(1, 20))
                } else state
                "lockdownDurationMinutes" -> if (intValue != null) {
                    state.copy(lockdownDurationMinutes = intValue.coerceIn(1, 120))
                } else state
                else -> state
            }
        }
        return CooldownActionResult.Completed("Applied")
    }

    private fun isSettingWeakened(current: GuardSettingsState, proposed: GuardSettingsState): Boolean {
        return (!proposed.blockYoutubeShorts && current.blockYoutubeShorts) ||
            (!proposed.blockFacebookReels && current.blockFacebookReels) ||
            (!proposed.blockInstagramReels && current.blockInstagramReels) ||
            (!proposed.blockTiktok && current.blockTiktok) ||
            (!proposed.blockSnapchatSpotlight && current.blockSnapchatSpotlight) ||
            (!proposed.antiSettingsView && current.antiSettingsView) ||
            (!proposed.antiPowerRestart && current.antiPowerRestart) ||
            (!proposed.autoBlockNewApps && current.autoBlockNewApps) ||
            (!proposed.reinstallMemoryLock && current.reinstallMemoryLock) ||
            (!proposed.strictModeActive && current.strictModeActive) ||
            (!proposed.challengeLockEnabled && current.challengeLockEnabled) ||
            (!proposed.scheduleEnabled && current.scheduleEnabled) ||
            (!proposed.vpnFilterEnabled && current.vpnFilterEnabled) ||
            (!proposed.settingChangeCooldownEnabled && current.settingChangeCooldownEnabled) ||
            (current.settingChangeCooldownEnabled && proposed.settingChangeCooldownMinutes < current.settingChangeCooldownMinutes) ||
            (proposed.warningThreshold > current.warningThreshold) ||
            (proposed.lockdownDurationMinutes < current.lockdownDurationMinutes)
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
