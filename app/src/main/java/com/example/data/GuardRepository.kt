package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.view.inputmethod.InputMethodManager
import com.example.service.GuardWidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class GuardRuntimeSnapshot(
    val settings: GuardSettingsState = GuardSettingsState(),
    val lockedApps: Map<String, LockedAppEntity> = emptyMap(),
    val webRules: List<BlockedWebRuleEntity> = emptyList(),
    val pendingChanges: List<PendingChangeEntity> = emptyList()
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

    @Volatile
    var calmSafeSystemPackages: Set<String> = emptySet()
        private set

    val settingsFlow: Flow<GuardSettingsState> = preferences.settingsFlow
    val lockedAppsFlow: Flow<List<LockedAppEntity>> = lockedAppDao.observeAll()
    val webRulesFlow: Flow<List<BlockedWebRuleEntity>> = webRuleDao.observeAll()
    val pendingChangesFlow: Flow<List<PendingChangeEntity>> = pendingChangeDao.observeAll()
    val eventsFlow: Flow<List<GuardEventEntity>> = eventDao.observeRecent()

    private val lastWarningTimestampByKey = ConcurrentHashMap<String, Long>()
    private val pendingLocalWebRuleKeys = ConcurrentHashMap<String, Long>()
    private val pendingLocalAppPackages = ConcurrentHashMap<String, Long>()

    var onPenaltyLockdownTriggered: ((Long) -> Unit)? = null

    fun markLocalWebRuleSynced(ruleType: WebRuleType, pattern: String) {
        val key = "${ruleType.name}|${pattern.trim().lowercase()}"
        pendingLocalWebRuleKeys.remove(key)
    }

    fun markLocalAppSynced(packageName: String) {
        pendingLocalAppPackages.remove(packageName.trim())
    }

    init {
        scope.launch {
            calmSafeSystemPackages = resolveCalmSafeSystemPackages()
            if (webRuleDao.count() == 0) {
                webRuleDao.insertAll(GuardDecisionEngine.DEFAULT_WEB_RULES)
            }
            val current = preferences.settingsFlow.first()
            val now = System.currentTimeMillis()
            if (current.streakStartMs == 0L) {
                preferences.update { state ->
                    if (state.streakStartMs == 0L) state.copy(streakStartMs = now) else state
                }
            } else {
                val days = GuardDecisionEngine.computeStreakDays(current.streakStartMs, now)
                if (days > current.bestStreakDays) {
                    preferences.update { state ->
                        state.copy(bestStreakDays = maxOf(state.bestStreakDays, days))
                    }
                }
            }
        }
        scope.launch {
            var lastWidgetSyncMs = 0L
            combine(
                preferences.settingsFlow,
                lockedAppDao.observeAll(),
                webRuleDao.observeAll(),
                pendingChangeDao.observeAll()
            ) { settings, apps, rules, pending ->
                GuardRuntimeSnapshot(
                    settings = settings,
                    lockedApps = apps.associateBy { it.packageName },
                    webRules = rules,
                    pendingChanges = pending
                )
            }
                .distinctUntilChanged()
                .collect { snap ->
                    _snapshot.value = snap
                    val now = System.currentTimeMillis()
                    if (now - lastWidgetSyncMs >= 1_500L) {
                        lastWidgetSyncMs = now
                        GuardWidgetUpdater.updateAllWidgets(context)
                    }
                }
        }
    }

    private fun resolveCalmSafeSystemPackages(): Set<String> {
        val safe = LinkedHashSet<String>()
        val pm = context.packageManager
        runCatching {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            pm.queryIntentActivities(homeIntent, PackageManager.MATCH_DEFAULT_ONLY).forEach { info ->
                info.activityInfo?.packageName?.let { safe.add(it) }
            }
        }
        runCatching {
            val imm = context.getSystemService(InputMethodManager::class.java)
            imm?.enabledInputMethodList?.forEach { imi ->
                safe.add(imi.packageName)
            }
        }
        return safe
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
        pendingLocalAppPackages[packageName.trim()] = now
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
                shieldEnabled = true,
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

    suspend fun startCalmMode(durationMs: Long, preventExit: Boolean): Result<Unit> {
        val now = System.currentTimeMillis()
        val existing = _snapshot.value.settings
        if (GuardDecisionEngine.isCalmModeActive(existing, now) && existing.calmPreventExit && now + durationMs < existing.calmModeUntilMs) {
            return Result.failure(IllegalStateException("Prevent Exit is active: cannot shorten Calm Mode."))
        }
        val untilMs = now + durationMs
        val addedMins = (durationMs / LockPresetDuration.MINUTE_MS).toInt().coerceAtLeast(1)
        preferences.update { state ->
            state.copy(
                calmModeActive = true,
                calmModeUntilMs = maxOf(state.calmModeUntilMs, untilMs),
                calmPreventExit = preventExit,
                totalCalmSessions = if (!GuardDecisionEngine.isCalmModeActive(state, now)) {
                    state.totalCalmSessions + 1
                } else {
                    state.totalCalmSessions
                },
                totalCalmMinutes = state.totalCalmMinutes + addedMins
            )
        }
        eventDao.insert(
            GuardEventEntity(
                eventType = GuardEventType.CALM_MODE_STARTED,
                title = "Calm Mode Started",
                detail = "Active for ${GuardDecisionEngine.formatRemainingTime(untilMs, now)}" +
                    if (preventExit) " • Exit Locked" else "",
                countsAsWarning = false,
                timestampMs = now
            )
        )
        return Result.success(Unit)
    }

    suspend fun stopCalmMode(): CooldownActionResult {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        if (!GuardDecisionEngine.isCalmModeActive(current, now)) {
            preferences.update { it.copy(calmModeActive = false, calmModeUntilMs = 0L) }
            return CooldownActionResult.Completed("Calm Mode ended.")
        }
        if (current.calmPreventExit) {
            return CooldownActionResult.Blocked(
                "Prevent Exit is ON (${GuardDecisionEngine.formatRemainingTime(current.calmModeUntilMs, now)} left)"
            )
        }
        preferences.update { it.copy(calmModeActive = false, calmModeUntilMs = 0L) }
        return CooldownActionResult.Completed("Calm Mode ended.")
    }

    suspend fun setCalmPreventExit(enabled: Boolean): CooldownActionResult {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        if (!enabled && GuardDecisionEngine.isCalmModeActive(current, now) && current.calmPreventExit) {
            return CooldownActionResult.Blocked(
                "Locked until Calm Mode timer ends (${GuardDecisionEngine.formatRemainingTime(current.calmModeUntilMs, now)})"
            )
        }
        preferences.update { it.copy(calmPreventExit = enabled) }
        return CooldownActionResult.Completed(if (enabled) "Prevent Exit enabled." else "Prevent Exit disabled.")
    }

    suspend fun toggleCalmAllowedApp(packageName: String): CooldownActionResult {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        val isAllowed = packageName in current.calmAllowedPackages
        if (!isAllowed && GuardDecisionEngine.isCalmModeActive(current, now) && current.calmPreventExit) {
            return CooldownActionResult.Blocked("Cannot allow new apps while Calm Mode Prevent Exit is ON.")
        }
        preferences.update { state ->
            val updated = if (packageName in state.calmAllowedPackages) {
                state.calmAllowedPackages - packageName
            } else {
                state.calmAllowedPackages + packageName
            }
            state.copy(calmAllowedPackages = updated)
        }
        return CooldownActionResult.Completed("Allowed apps updated.")
    }

    suspend fun setCalmAllowedPackages(packages: Set<String>): CooldownActionResult {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        val addingNewApps = (packages - current.calmAllowedPackages).isNotEmpty()
        if (addingNewApps && GuardDecisionEngine.isCalmModeActive(current, now) && current.calmPreventExit) {
            return CooldownActionResult.Blocked("Cannot allow new apps while Calm Mode Prevent Exit is ON.")
        }
        preferences.update { state ->
            state.copy(calmAllowedPackages = packages)
        }
        return CooldownActionResult.Completed("${packages.size} allowed apps saved.")
    }

    suspend fun clearExpiredCalmModeIfNeeded() {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        if (current.calmModeActive && current.calmModeUntilMs in 1..now) {
            preferences.update { it.copy(calmModeActive = false, calmModeUntilMs = 0L) }
        }
    }

    suspend fun checkInToday() {
        val now = System.currentTimeMillis()
        val todayKey = GuardDecisionEngine.currentDayKey(now)
        preferences.update { state ->
            val baseStart = if (state.streakStartMs == 0L) now else state.streakStartMs
            val days = GuardDecisionEngine.computeStreakDays(baseStart, now)
            state.copy(
                streakStartMs = baseStart,
                bestStreakDays = maxOf(state.bestStreakDays, days),
                lastCheckInDayKey = todayKey
            )
        }
    }

    suspend fun resetStreak() {
        val now = System.currentTimeMillis()
        preferences.update { state ->
            val days = GuardDecisionEngine.computeStreakDays(state.streakStartMs, now)
            state.copy(
                streakStartMs = now,
                bestStreakDays = maxOf(state.bestStreakDays, days),
                lastCheckInDayKey = GuardDecisionEngine.currentDayKey(now)
            )
        }
    }

    suspend fun updateAccountabilityPartner(name: String, contact: String) {
        preferences.update { state ->
            state.copy(
                accountabilityPartnerName = name.trim(),
                accountabilityPartnerContact = contact.trim()
            )
        }
    }

    suspend fun setThemeColor(color: AppThemeColor) {
        preferences.update { it.copy(themeColor = color) }
    }

    suspend fun acceptTerms() {
        preferences.update { it.copy(termsAccepted = true) }
    }

    suspend fun setPermissionsSkipped(skipped: Boolean) {
        preferences.update { it.copy(permissionsSkipped = skipped) }
    }

    suspend fun setDnsFilterProfile(profile: DnsFilterProfile): CooldownActionResult {
        return requestOrUpdateSetting(
            settingKey = "dnsFilterProfile:${profile.name}",
            label = "Change DNS Filter to ${profile.label}"
        ) { it.copy(dnsFilterProfile = profile) }
    }

    suspend fun addWebRule(patternInput: String, ruleType: WebRuleType, category: String = "Custom"): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleaned = when (ruleType) {
                    WebRuleType.IP_ADDRESS -> GuardDecisionEngine.normalizeIpPattern(patternInput)
                    WebRuleType.DOMAIN -> GuardDecisionEngine.normalizeDomainPattern(patternInput)
                    WebRuleType.KEYWORD -> GuardDecisionEngine.normalizePattern(patternInput)
                }
                if (cleaned.isBlank()) {
                    throw IllegalArgumentException("Enter a valid domain, IP address, or keyword.")
                }
                if (cleaned.length > 255) {
                    throw IllegalArgumentException("Pattern is too long (max 255 characters).")
                }
                if (ruleType == WebRuleType.DOMAIN && (!cleaned.contains(".") || cleaned.contains(" "))) {
                    throw IllegalArgumentException("Enter a valid domain (e.g., reddit.com).")
                }
                if (ruleType == WebRuleType.IP_ADDRESS) {
                    if (!GuardDecisionEngine.isValidIpV4(cleaned)) {
                        throw IllegalArgumentException("Enter a valid IPv4 address (e.g., 198.51.100.4).")
                    }
                    if (!GuardDecisionEngine.isSafeRoutableIpV4(cleaned)) {
                        throw IllegalArgumentException("Loopback or internal VPN IP addresses cannot be blocked.")
                    }
                }
                val now = System.currentTimeMillis()
                val masterUntil = _snapshot.value.settings.masterLockUntilMs
                val existing = webRuleDao.getAllOnce().firstOrNull {
                    it.ruleType == ruleType && it.pattern.equals(cleaned, ignoreCase = true)
                }
                pendingLocalWebRuleKeys["${ruleType.name}|${cleaned.lowercase()}"] = now
                webRuleDao.upsert(
                    BlockedWebRuleEntity(
                        id = existing?.id ?: 0L,
                        pattern = cleaned,
                        ruleType = ruleType,
                        category = existing?.category ?: category,
                        isEnabled = true,
                        lockedUntilMs = if (masterUntil > now) maxOf(existing?.lockedUntilMs ?: 0L, masterUntil) else (existing?.lockedUntilMs ?: 0L),
                        createdAtMs = existing?.createdAtMs ?: now
                    )
                )
            }
        }

    suspend fun removeWhatsAppBlocksIfPresent(): Boolean = withContext(Dispatchers.IO) {
        var removedAny = false
        val lockedApps = lockedAppDao.getAllOnce()
        for (app in lockedApps) {
            if (app.packageName.equals("com.whatsapp", ignoreCase = true) ||
                app.packageName.equals("com.whatsapp.w4b", ignoreCase = true) ||
                app.packageName.contains("whatsapp", ignoreCase = true) ||
                app.appName.contains("whatsapp", ignoreCase = true)
            ) {
                lockedAppDao.deleteByPackage(app.packageName)
                pendingChangeDao.deleteById("app:${app.packageName}")
                pendingLocalAppPackages.remove(app.packageName)
                removedAny = true
            }
        }
        val webRules = webRuleDao.getAllOnce()
        for (rule in webRules) {
            if (rule.pattern.contains("whatsapp", ignoreCase = true)) {
                webRuleDao.deleteById(rule.id)
                pendingLocalWebRuleKeys.remove("${rule.ruleType.name}|${rule.pattern.lowercase()}")
                removedAny = true
            }
        }
        removedAny
    }

    suspend fun setParentEmergencyEmail(emailInput: String, lockImmediately: Boolean): Result<Unit> {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        val cleanEmail = emailInput.trim()
        if (!ParentEmergencyEmailSender.isValidEmail(cleanEmail)) {
            return Result.failure(IllegalArgumentException("Enter a valid parent or guardian email address."))
        }
        val restrictedNow = !GuardDecisionEngine.canDisableShield(current, now)
        if (current.hasParentEmergencyEmail && (current.parentEmergencyEmailLocked || restrictedNow)) {
            return Result.failure(
                IllegalStateException("Parent emergency email is locked and hidden to prevent changes during urges or lockdowns.")
            )
        }
        preferences.update { state ->
            state.copy(
                parentEmergencyEmail = cleanEmail,
                parentEmergencyEmailLocked = lockImmediately || state.parentEmergencyEmailLocked,
                emergencyUnlockCodeHash = "",
                emergencyUnlockSalt = "",
                emergencyUnlockExpiresAtMs = 0L,
                emergencyUnlockAttempts = 0
            )
        }
        return Result.success(Unit)
    }

    suspend fun lockParentEmergencyEmail(): Result<Unit> {
        val current = _snapshot.value.settings
        if (!current.hasParentEmergencyEmail) {
            return Result.failure(IllegalStateException("Save a parent email first before locking it."))
        }
        preferences.update { it.copy(parentEmergencyEmailLocked = true) }
        return Result.success(Unit)
    }

    suspend fun sendParentEmergencyUnlockCode(deviceName: String): Result<String> {
        val current = _snapshot.value.settings
        if (!current.hasParentEmergencyEmail) {
            return Result.failure(IllegalStateException("Add a parent or guardian email in Settings first."))
        }
        val code = ParentEmergencyEmailSender.generateOneTimeCode()
        val salt = ParentEmergencyEmailSender.generateSaltHex()
        val hash = ParentEmergencyEmailSender.hashCode(salt, code)
        val expiresAtMs = System.currentTimeMillis() + EMERGENCY_CODE_TTL_MS

        val sendResult = ParentEmergencyEmailSender.sendEmergencyCodeEmail(
            parentEmail = current.parentEmergencyEmail,
            code = code,
            deviceName = deviceName
        )
        if (sendResult.isFailure) {
            return Result.failure(
                sendResult.exceptionOrNull() ?: IllegalStateException("Failed to send emergency unlock email.")
            )
        }

        preferences.update { state ->
            state.copy(
                emergencyUnlockCodeHash = hash,
                emergencyUnlockSalt = salt,
                emergencyUnlockExpiresAtMs = expiresAtMs,
                emergencyUnlockAttempts = 0
            )
        }
        return Result.success(ParentEmergencyEmailSender.maskEmail(current.parentEmergencyEmail))
    }

    suspend fun verifyParentEmergencyUnlockCode(codeInput: String): Result<Unit> {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        val candidate = codeInput.filter(Char::isDigit).trim()
        if (candidate.length != 6) {
            return Result.failure(IllegalArgumentException("Enter the 6-digit code sent to your parent's email."))
        }
        if (current.emergencyUnlockCodeHash.isBlank() || current.emergencyUnlockSalt.isBlank()) {
            return Result.failure(IllegalStateException("No active emergency code. Request a new code first."))
        }
        if (current.emergencyUnlockExpiresAtMs <= now) {
            preferences.update {
                it.copy(
                    emergencyUnlockCodeHash = "",
                    emergencyUnlockSalt = "",
                    emergencyUnlockExpiresAtMs = 0L,
                    emergencyUnlockAttempts = 0
                )
            }
            return Result.failure(IllegalStateException("Emergency code expired. Request a fresh code."))
        }
        if (current.emergencyUnlockAttempts >= MAX_EMERGENCY_ATTEMPTS) {
            preferences.update {
                it.copy(
                    emergencyUnlockCodeHash = "",
                    emergencyUnlockSalt = "",
                    emergencyUnlockExpiresAtMs = 0L,
                    emergencyUnlockAttempts = 0
                )
            }
            return Result.failure(IllegalStateException("Too many wrong attempts. Request a new code."))
        }

        val matches = ParentEmergencyEmailSender.verifyCode(
            salt = current.emergencyUnlockSalt,
            candidateCode = candidate,
            expectedHash = current.emergencyUnlockCodeHash
        )
        if (!matches) {
            val nextAttempts = current.emergencyUnlockAttempts + 1
            val remaining = (MAX_EMERGENCY_ATTEMPTS - nextAttempts).coerceAtLeast(0)
            preferences.update {
                if (nextAttempts >= MAX_EMERGENCY_ATTEMPTS) {
                    it.copy(
                        emergencyUnlockCodeHash = "",
                        emergencyUnlockSalt = "",
                        emergencyUnlockExpiresAtMs = 0L,
                        emergencyUnlockAttempts = 0
                    )
                } else {
                    it.copy(emergencyUnlockAttempts = nextAttempts)
                }
            }
            return Result.failure(
                IllegalArgumentException(
                    if (remaining == 0) "Too many wrong attempts. Request a new emergency code."
                    else "Incorrect code ($remaining attempt${if (remaining == 1) "" else "s"} left)."
                )
            )
        }

        preferences.update { state ->
            state.copy(
                strictModeActive = false,
                masterLockUntilMs = 0L,
                lockdownUntilMs = 0L,
                calmModeActive = false,
                calmModeUntilMs = 0L,
                shortsLockUntilMs = 0L,
                warningCount = 0,
                urgeShieldActive = false,
                emergencyUnlockCodeHash = "",
                emergencyUnlockSalt = "",
                emergencyUnlockExpiresAtMs = 0L,
                emergencyUnlockAttempts = 0
            )
        }
        eventDao.insert(
            GuardEventEntity(
                eventType = GuardEventType.PARENT_EMERGENCY_UNLOCK,
                title = "Parent Emergency Unlock Used",
                detail = "Active lockdown, strict commitment, and Calm Mode unlocked with parent email code.",
                countsAsWarning = false,
                timestampMs = now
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
        val strValue = key.substringAfter(":", "")
        val intValue = strValue.toIntOrNull()
        val longValue = strValue.toLongOrNull()
        preferences.update { state ->
            when (baseKey) {
                "shieldEnabled" -> state.copy(shieldEnabled = false)
                "blockYoutubeShorts" -> state.copy(blockYoutubeShorts = false)
                "blockFacebookReels" -> state.copy(blockFacebookReels = false)
                "blockInstagramReels" -> state.copy(blockInstagramReels = false)
                "blockTiktok" -> state.copy(blockTiktok = false)
                "blockSnapchatSpotlight" -> state.copy(blockSnapchatSpotlight = false)
                "antiSettingsView" -> state.copy(antiSettingsView = false)
                "antiPowerRestart" -> state.copy(antiPowerRestart = false)
                "autoBlockNewApps" -> state.copy(autoBlockNewApps = false)
                "autoBlockNewBrowsers" -> state.copy(autoBlockNewBrowsers = false)
                "reinstallMemoryLock" -> state.copy(reinstallMemoryLock = false)
                "challengeLockEnabled" -> state.copy(challengeLockEnabled = false)
                "scheduleEnabled" -> state.copy(scheduleEnabled = false)
                "vpnFilterEnabled" -> state.copy(vpnFilterEnabled = false)
                "dnsFilterProfile" -> runCatching { DnsFilterProfile.valueOf(strValue) }.getOrNull()?.let {
                    state.copy(dnsFilterProfile = it)
                } ?: state
                "visualShieldEnabled" -> state.copy(visualShieldEnabled = false)
                "blockSemiNudeContent" -> state.copy(blockSemiNudeContent = false)
                "blockNudeContent" -> state.copy(blockNudeContent = false)
                "visualShieldMode" -> runCatching { VisualShieldActionMode.valueOf(strValue) }.getOrNull()?.let {
                    state.copy(visualShieldMode = it)
                } ?: state
                "visualSensitivity" -> runCatching { VisualSensitivity.valueOf(strValue) }.getOrNull()?.let {
                    state.copy(visualSensitivity = it)
                } ?: state
                "visualScanIntervalMs" -> if (longValue != null) {
                    state.copy(visualScanIntervalMs = longValue.coerceIn(700L, 4000L))
                } else state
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
                "appLockEnabled" -> state.copy(appLockType = AppLockType.NONE, appLockHash = "")
                "appLockOnBackground" -> state.copy(appLockOnBackground = false)
                else -> state
            }
        }
        return CooldownActionResult.Completed("Applied")
    }

    private fun isSettingWeakened(current: GuardSettingsState, proposed: GuardSettingsState): Boolean {
        return (!proposed.shieldEnabled && current.shieldEnabled) ||
            (!proposed.blockYoutubeShorts && current.blockYoutubeShorts) ||
            (!proposed.blockFacebookReels && current.blockFacebookReels) ||
            (!proposed.blockInstagramReels && current.blockInstagramReels) ||
            (!proposed.blockTiktok && current.blockTiktok) ||
            (!proposed.blockSnapchatSpotlight && current.blockSnapchatSpotlight) ||
            (!proposed.antiSettingsView && current.antiSettingsView) ||
            (!proposed.antiPowerRestart && current.antiPowerRestart) ||
            (!proposed.autoBlockNewApps && current.autoBlockNewApps) ||
            (!proposed.autoBlockNewBrowsers && current.autoBlockNewBrowsers) ||
            (!proposed.reinstallMemoryLock && current.reinstallMemoryLock) ||
            (!proposed.strictModeActive && current.strictModeActive) ||
            (!proposed.challengeLockEnabled && current.challengeLockEnabled) ||
            (!proposed.scheduleEnabled && current.scheduleEnabled) ||
            (!proposed.vpnFilterEnabled && current.vpnFilterEnabled) ||
            (current.vpnFilterEnabled && proposed.dnsFilterProfile.ordinal > current.dnsFilterProfile.ordinal) ||
            (!proposed.visualShieldEnabled && current.visualShieldEnabled) ||
            (!proposed.blockSemiNudeContent && current.blockSemiNudeContent) ||
            (!proposed.blockNudeContent && current.blockNudeContent) ||
            (current.visualShieldEnabled && proposed.visualShieldMode.ordinal < current.visualShieldMode.ordinal) ||
            (current.visualShieldEnabled && proposed.visualSensitivity.ordinal < current.visualSensitivity.ordinal) ||
            (current.visualShieldEnabled && proposed.visualScanIntervalMs > current.visualScanIntervalMs) ||
            (!proposed.settingChangeCooldownEnabled && current.settingChangeCooldownEnabled) ||
            (current.settingChangeCooldownEnabled && proposed.settingChangeCooldownMinutes < current.settingChangeCooldownMinutes) ||
            (proposed.warningThreshold > current.warningThreshold) ||
            (proposed.lockdownDurationMinutes < current.lockdownDurationMinutes) ||
            (current.hasAppLock && !proposed.hasAppLock) ||
            (current.hasAppLock && current.appLockOnBackground && !proposed.appLockOnBackground)
    }

    suspend fun setDarkModePreferred(dark: Boolean) {
        preferences.update { it.copy(darkModePreferred = dark) }
    }

    suspend fun setVpnFilterEnabled(enabled: Boolean) {
        preferences.update { it.copy(vpnFilterEnabled = enabled) }
    }

    suspend fun setVisualShieldEnabled(enabled: Boolean) {
        preferences.update { it.copy(visualShieldEnabled = enabled) }
    }

    suspend fun verifyAppLockSecret(candidate: String): Boolean = withContext(Dispatchers.Default) {
        val current = _snapshot.value.settings
        if (!current.hasAppLock) return@withContext true
        AppLockCrypto.verifySecret(candidate, current.appLockHash)
    }

    suspend fun configureAppLock(
        type: AppLockType,
        newSecret: String,
        currentSecret: String? = null,
        lockOnBackground: Boolean = true
    ): Result<Unit> {
        if (type == AppLockType.NONE) {
            return Result.failure(IllegalArgumentException("Choose 4-Digit PIN or Password."))
        }
        val validationError = AppLockCrypto.validateCredential(type, newSecret)
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }
        val current = _snapshot.value.settings
        if (current.hasAppLock) {
            val verified = withContext(Dispatchers.Default) {
                !currentSecret.isNullOrEmpty() && AppLockCrypto.verifySecret(currentSecret, current.appLockHash)
            }
            if (!verified) {
                return Result.failure(IllegalArgumentException("Current PIN or password is incorrect."))
            }
        }
        val hashed = withContext(Dispatchers.Default) {
            AppLockCrypto.hashSecret(newSecret)
        }
        preferences.update { state ->
            state.copy(
                appLockType = type,
                appLockHash = hashed,
                appLockOnBackground = lockOnBackground
            )
        }
        return Result.success(Unit)
    }

    suspend fun disableAppLock(currentSecret: String): CooldownActionResult {
        val current = _snapshot.value.settings
        if (!current.hasAppLock) {
            return CooldownActionResult.Completed("App Lock is already off.")
        }
        val verified = withContext(Dispatchers.Default) {
            AppLockCrypto.verifySecret(currentSecret, current.appLockHash)
        }
        if (!verified) {
            return CooldownActionResult.Blocked("Current PIN or password is incorrect.")
        }
        return requestOrUpdateSetting("appLockEnabled", "Disable App Lock") {
            it.copy(appLockType = AppLockType.NONE, appLockHash = "")
        }
    }

    suspend fun setAppLockOnBackground(enabled: Boolean): CooldownActionResult {
        return requestOrUpdateSetting("appLockOnBackground", "Disable Lock On Background") {
            it.copy(appLockOnBackground = enabled)
        }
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
        if (now - lastAt < 1_200L) {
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

        if (!current.settings.shieldEnabled) return

        val label = runCatching {
            val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
            context.packageManager.getApplicationLabel(appInfo).toString()
        }.getOrDefault(packageName)

        val isNewBrowser = isBrowserApplication(packageName, label)

        // 2. Auto-block newly installed browser
        if (current.settings.autoBlockNewBrowsers && isNewBrowser) {
            val lockUntil = maxOf(
                current.settings.masterLockUntilMs,
                now + LockPresetDuration.DAY_MS * 7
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
                    title = "New Browser Auto-Blocked",
                    detail = "$label was installed and automatically blocked.",
                    packageName = packageName,
                    countsAsWarning = false,
                    timestampMs = now
                )
            )
            return
        }

        // 3. Auto-block any newly installed app
        if (current.settings.autoBlockNewApps) {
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
                    detail = "$label was installed and automatically blocked.",
                    packageName = packageName,
                    countsAsWarning = false,
                    timestampMs = now
                )
            )
        }
    }

    private fun isBrowserApplication(packageName: String, label: String): Boolean {
        if (packageName in GuardDecisionEngine.BROWSER_PACKAGES) return true
        if (label.contains("browser", ignoreCase = true)) return true
        return runCatching {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                `package` = packageName
            }
            context.packageManager.queryIntentActivities(browserIntent, PackageManager.MATCH_ALL).isNotEmpty()
        }.getOrDefault(false)
    }

    suspend fun clearExpiredLockdownIfNeeded() {
        val now = System.currentTimeMillis()
        val current = _snapshot.value.settings
        if (current.lockdownUntilMs in 1..now) {
            preferences.update { it.copy(lockdownUntilMs = 0L) }
        }
    }

    suspend fun loadDailyUsageSummaries(
        usageAccessGranted: Boolean,
        events: List<GuardEventEntity>,
        installedApps: List<InstalledAppInfo>
    ): List<DayUsageSummary> = withContext(Dispatchers.IO) {
        UsageAnalyticsHelper.queryDailyUsageSummaries(
            context = context,
            usageAccessGranted = usageAccessGranted,
            events = events,
            installedApps = installedApps,
            excludedPackages = setOf(context.packageName)
        )
    }

    suspend fun clearLogs() {
        eventDao.clearAll()
    }

    suspend fun getAllLockedAppsOnce(): List<LockedAppEntity> = lockedAppDao.getAllOnce()

    suspend fun getAllWebRulesOnce(): List<BlockedWebRuleEntity> = webRuleDao.getAllOnce()

    suspend fun applyRemoteCloudProfile(profile: CloudUserProfile) {
        preferences.update { current ->
            val remoteDns = profile.resolvedDnsProfile()
            val mergedBestStreak = maxOf(current.bestStreakDays, profile.bestStreakDays)
            val mergedBlocks = maxOf(current.totalBlocksCount, profile.totalBlocksCount)
            val mergedStreakStart = when {
                profile.streakStartMs > 0L && current.streakStartMs == 0L -> profile.streakStartMs
                profile.streakStartMs > 0L -> profile.streakStartMs
                else -> current.streakStartMs
            }
            val remoteVisualMode = profile.resolvedVisualShieldMode()
            val remoteVisualSens = profile.resolvedVisualSensitivity()
            val next = current.copy(
                shieldEnabled = profile.shieldEnabled,
                blockYoutubeShorts = profile.blockYoutubeShorts,
                blockFacebookReels = profile.blockFacebookReels,
                blockInstagramReels = profile.blockInstagramReels,
                blockTiktok = profile.blockTiktok,
                blockSnapchatSpotlight = profile.blockSnapchatSpotlight,
                blockSemiNudeContent = profile.blockSemiNudeContent,
                blockNudeContent = profile.blockNudeContent,
                visualShieldMode = remoteVisualMode,
                visualSensitivity = remoteVisualSens,
                parentEmergencyEmail = profile.parentEmergencyEmail?.takeIf { it.isNotBlank() }
                    ?: current.parentEmergencyEmail,
                parentEmergencyEmailLocked = profile.parentEmergencyEmailLocked || current.parentEmergencyEmailLocked,
                emergencyUnlockCodeHash = profile.emergencyUnlockCodeHash ?: current.emergencyUnlockCodeHash,
                emergencyUnlockSalt = profile.emergencyUnlockSalt ?: current.emergencyUnlockSalt,
                emergencyUnlockExpiresAtMs = profile.emergencyUnlockExpiresAtMs ?: current.emergencyUnlockExpiresAtMs,
                emergencyUnlockAttempts = profile.emergencyUnlockAttempts ?: current.emergencyUnlockAttempts,
                strictModeActive = profile.strictModeActive,
                masterLockUntilMs = profile.masterLockUntilMs,
                calmModeActive = profile.calmModeActive,
                calmModeUntilMs = profile.calmModeUntilMs,
                calmPreventExit = profile.calmPreventExit,
                scheduleEnabled = profile.scheduleEnabled ?: current.scheduleEnabled,
                scheduleStartMinutes = (profile.scheduleStartMinutes ?: current.scheduleStartMinutes).coerceIn(0, 1439),
                scheduleEndMinutes = (profile.scheduleEndMinutes ?: current.scheduleEndMinutes).coerceIn(0, 1439),
                scheduleDaysMask = (profile.scheduleDaysMask ?: current.scheduleDaysMask).coerceIn(1, 127),
                scheduleTimeZoneId = profile.scheduleTimeZoneId?.trim()?.takeIf { it.isNotEmpty() } ?: current.scheduleTimeZoneId,
                scheduleBlockOnlyDuringWindow = profile.scheduleBlockOnlyDuringWindow ?: current.scheduleBlockOnlyDuringWindow,
                dnsFilterProfile = remoteDns,
                warningThreshold = profile.warningThreshold.coerceIn(1, 20),
                lockdownDurationMinutes = profile.lockdownDurationMinutes.coerceIn(1, 120),
                streakStartMs = mergedStreakStart,
                bestStreakDays = mergedBestStreak,
                totalBlocksCount = mergedBlocks,
                accountabilityPartnerName = profile.accountabilityPartnerName ?: current.accountabilityPartnerName,
                accountabilityPartnerContact = profile.accountabilityPartnerContact ?: current.accountabilityPartnerContact
            )
            next
        }
    }

    suspend fun applyRemoteCloudWebRules(remoteRules: List<CloudWebRule>) {
        if (remoteRules.isEmpty()) return
        val now = System.currentTimeMillis()
        val localExisting = webRuleDao.getAllOnce()
        val localByKey = localExisting.associateBy { "${it.ruleType.name}|${it.pattern.lowercase()}" }
        val remoteKeys = HashSet<String>(remoteRules.size)

        for (remote in remoteRules) {
            val type = remote.resolvedRuleType()
            val cleanPattern = remote.pattern.trim().lowercase()
            if (cleanPattern.isBlank()) continue
            val key = "${type.name}|$cleanPattern"
            remoteKeys.add(key)
            pendingLocalWebRuleKeys.remove(key)
            val existing = localByKey[key]
            val target = BlockedWebRuleEntity(
                id = existing?.id ?: 0L,
                pattern = cleanPattern,
                ruleType = type,
                category = remote.category.ifBlank { "Custom" },
                isEnabled = remote.enabled,
                lockedUntilMs = remote.lockedUntilMs,
                createdAtMs = if (remote.createdAtMs > 0L) remote.createdAtMs else (existing?.createdAtMs ?: now)
            )
            if (existing == null ||
                existing.isEnabled != target.isEnabled ||
                existing.category != target.category ||
                existing.lockedUntilMs != target.lockedUntilMs
            ) {
                webRuleDao.upsert(target)
            }
        }

        // Remove local rules deleted on another device, EXCEPT rules just added locally awaiting outbound push
        for (local in localExisting) {
            val key = "${local.ruleType.name}|${local.pattern.lowercase()}"
            val pendingAddedAt = pendingLocalWebRuleKeys[key]
            val isPendingPush = pendingAddedAt != null && (now - pendingAddedAt) < PENDING_LOCAL_SYNC_GRACE_MS
            if (key !in remoteKeys && !isPendingPush) {
                webRuleDao.deleteById(local.id)
            }
        }
    }

    suspend fun applyRemoteAndroidLockedApps(remoteApps: List<CloudLockedApp>) {
        val androidRemote = remoteApps.filter { it.resolvedPlatform() == DevicePlatform.ANDROID }
        if (androidRemote.isEmpty()) return
        val now = System.currentTimeMillis()
        val localExisting = lockedAppDao.getAllOnce()
        val localByPkg = localExisting.associateBy { it.packageName }
        val remotePkgs = HashSet<String>(androidRemote.size)

        for (remote in androidRemote) {
            val pkg = remote.appIdentifier.trim()
            if (pkg.isBlank()) continue
            remotePkgs.add(pkg)
            pendingLocalAppPackages.remove(pkg)
            val existing = localByPkg[pkg]
            val target = LockedAppEntity(
                packageName = pkg,
                appName = remote.appName.ifBlank { existing?.appName ?: pkg },
                isLocked = remote.locked,
                lockedUntilMs = remote.lockedUntilMs,
                isStrictLocked = remote.strictLocked,
                blockInstalledReinstall = remote.blockReinstall,
                unlockCooldownMinutes = remote.unlockCooldownMinutes.coerceIn(0, 1440),
                createdAtMs = if (remote.createdAtMs > 0L) remote.createdAtMs else (existing?.createdAtMs ?: now),
                lastTriggeredMs = existing?.lastTriggeredMs ?: 0L,
                attemptCount = existing?.attemptCount ?: 0
            )
            if (existing == null ||
                existing.isLocked != target.isLocked ||
                existing.lockedUntilMs != target.lockedUntilMs ||
                existing.isStrictLocked != target.isStrictLocked ||
                existing.blockInstalledReinstall != target.blockInstalledReinstall ||
                existing.unlockCooldownMinutes != target.unlockCooldownMinutes
            ) {
                lockedAppDao.upsert(target)
            }
        }

        for (local in localExisting) {
            val pendingAddedAt = pendingLocalAppPackages[local.packageName]
            val isPendingPush = pendingAddedAt != null && (now - pendingAddedAt) < PENDING_LOCAL_SYNC_GRACE_MS
            if (local.packageName !in remotePkgs && !isPendingPush) {
                lockedAppDao.deleteByPackage(local.packageName)
            }
        }
    }

    companion object {
        private const val EMERGENCY_CODE_TTL_MS = 15L * 60L * 1000L
        private const val MAX_EMERGENCY_ATTEMPTS = 5
        private const val PENDING_LOCAL_SYNC_GRACE_MS = 20_000L
    }
}
