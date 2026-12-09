package com.example.ui

import android.app.Application
import android.content.Intent
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.SelfGuardApplication
import com.example.data.AppLockType
import com.example.data.AppThemeColor
import com.example.data.BlockedWebRuleEntity
import com.example.data.CooldownActionResult
import com.example.data.DayUsageSummary
import com.example.data.DnsFilterProfile
import com.example.data.GuardDecisionEngine
import com.example.data.GuardEventEntity
import com.example.data.GuardEventType
import com.example.data.GuardSettingsState
import com.example.data.InstalledAppInfo
import com.example.data.LockPresetDuration
import com.example.data.LockedAppEntity
import com.example.data.PendingActionType
import com.example.data.PendingChangeEntity
import com.example.data.RecommendationAction
import com.example.data.WebRuleType
import com.example.service.GuardForegroundService
import com.example.service.GuardPermissionHelper
import com.example.service.GuardPermissionStatus
import com.example.service.GuardVpnService
import com.example.service.VisualGuardService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class GuardUiState(
    val settings: GuardSettingsState = GuardSettingsState(),
    val lockedApps: List<LockedAppEntity> = emptyList(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val webRules: List<BlockedWebRuleEntity> = emptyList(),
    val pendingChanges: List<PendingChangeEntity> = emptyList(),
    val events: List<GuardEventEntity> = emptyList(),
    val permissions: GuardPermissionStatus = GuardPermissionStatus(),
    val isVisualCaptureRunning: Boolean = false,
    val nowMs: Long = System.currentTimeMillis(),
    val isLoadingApps: Boolean = true,
    val dailyUsageSummaries: List<DayUsageSummary> = emptyList(),
    val isSettingsLoaded: Boolean = false,
    val isAppUnlocked: Boolean = false,
    val appLockFailedAttempts: Int = 0,
    val appLockCooldownUntilMs: Long = 0L,
    val appLockError: String? = null
) {
    val lockedAppMap: Map<String, LockedAppEntity>
        get() = lockedApps.associateBy { it.packageName }

    val activeLockedAppCount: Int
        get() = lockedApps.count { GuardDecisionEngine.isAppActivelyLocked(it, nowMs) }

    val isMasterLocked: Boolean
        get() = GuardDecisionEngine.isMasterLockActive(settings, nowMs)

    val isLockdownActive: Boolean
        get() = settings.lockdownUntilMs > nowMs

    val isCalmModeActive: Boolean
        get() = GuardDecisionEngine.isCalmModeActive(settings, nowMs)

    val requiresAppLockUnlock: Boolean
        get() = isSettingsLoaded && settings.hasAppLock && !isAppUnlocked
}

class GuardViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SelfGuardApplication
    private val repository = app.repository

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val _permissions = MutableStateFlow(GuardPermissionHelper.getStatus(app))
    private val _nowMs = MutableStateFlow(System.currentTimeMillis())
    private val _isLoadingApps = MutableStateFlow(true)
    private val _dailyUsageSummaries = MutableStateFlow<List<DayUsageSummary>>(emptyList())
    private val _isAppUnlocked = MutableStateFlow(false)
    private val _appLockFailedAttempts = MutableStateFlow(0)
    private val _appLockCooldownUntilMs = MutableStateFlow(0L)
    private val _appLockError = MutableStateFlow<String?>(null)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    val uiState: StateFlow<GuardUiState> = combine(
        repository.settingsFlow.map { it to true },
        repository.lockedAppsFlow,
        repository.webRulesFlow,
        repository.pendingChangesFlow,
        repository.eventsFlow,
        _installedApps,
        _permissions,
        VisualGuardService.isRunningFlow,
        _nowMs,
        _isLoadingApps,
        _dailyUsageSummaries,
        _isAppUnlocked,
        _appLockFailedAttempts,
        _appLockCooldownUntilMs,
        _appLockError
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val settingsLoadedPair = values[0] as Pair<GuardSettingsState, Boolean>
        GuardUiState(
            settings = settingsLoadedPair.first,
            lockedApps = values[1] as List<LockedAppEntity>,
            webRules = values[2] as List<BlockedWebRuleEntity>,
            pendingChanges = values[3] as List<PendingChangeEntity>,
            events = values[4] as List<GuardEventEntity>,
            installedApps = values[5] as List<InstalledAppInfo>,
            permissions = values[6] as GuardPermissionStatus,
            isVisualCaptureRunning = values[7] as Boolean,
            nowMs = values[8] as Long,
            isLoadingApps = values[9] as Boolean,
            dailyUsageSummaries = values[10] as List<DayUsageSummary>,
            isSettingsLoaded = settingsLoadedPair.second,
            isAppUnlocked = values[11] as Boolean,
            appLockFailedAttempts = values[12] as Int,
            appLockCooldownUntilMs = values[13] as Long,
            appLockError = values[14] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = GuardUiState()
    )

    init {
        GuardForegroundService.ensureRunning(app)
        refreshInstalledApps()
        viewModelScope.launch {
            repository.eventsFlow.collect { events ->
                _dailyUsageSummaries.value = repository.loadDailyUsageSummaries(
                    usageAccessGranted = _permissions.value.usageAccessGranted,
                    events = events,
                    installedApps = _installedApps.value
                )
            }
        }
        viewModelScope.launch {
            while (isActive) {
                _nowMs.value = System.currentTimeMillis()
                repository.clearExpiredLockdownIfNeeded()
                repository.clearExpiredCalmModeIfNeeded()
                delay(1000L)
            }
        }
    }

    fun refreshPermissions() {
        _permissions.value = GuardPermissionHelper.getStatus(app)
        refreshUsageStats()
    }

    fun refreshInstalledApps() {
        viewModelScope.launch {
            _isLoadingApps.value = true
            val apps = repository.loadInstalledAndPresetApps()
            _installedApps.value = apps
            _isLoadingApps.value = false
            val events = runCatching { repository.eventsFlow.first() }.getOrDefault(emptyList())
            _dailyUsageSummaries.value = repository.loadDailyUsageSummaries(
                usageAccessGranted = _permissions.value.usageAccessGranted,
                events = events,
                installedApps = apps
            )
        }
    }

    fun refreshUsageStats() {
        viewModelScope.launch {
            val events = runCatching { repository.eventsFlow.first() }.getOrDefault(uiState.value.events)
            _dailyUsageSummaries.value = repository.loadDailyUsageSummaries(
                usageAccessGranted = _permissions.value.usageAccessGranted,
                events = events,
                installedApps = _installedApps.value
            )
        }
    }

    fun toggleMasterShield(enable: Boolean) {
        viewModelScope.launch {
            val res = repository.requestOrUpdateSetting(
                settingKey = "shieldEnabled",
                label = if (enable) "Turn ON SelfGuard" else "Turn OFF SelfGuard"
            ) { it.copy(shieldEnabled = enable) }
            emitCooldownResult(res)
        }
    }

    fun lockApp(
        packageName: String,
        appName: String,
        durationMs: Long,
        strict: Boolean,
        persistOnReinstall: Boolean,
        unlockCooldownMinutes: Int = 0
    ) {
        viewModelScope.launch {
            val result = repository.lockApp(
                packageName = packageName,
                appName = appName,
                durationMs = durationMs,
                isStrictLocked = strict,
                blockInstalledReinstall = persistOnReinstall,
                unlockCooldownMinutes = unlockCooldownMinutes
            )
            result.onSuccess {
                _messages.tryEmit("$appName locked.")
            }.onFailure { err ->
                _messages.tryEmit(err.message ?: "Unable to modify lock.")
            }
        }
    }

    fun unlockApp(packageName: String) {
        viewModelScope.launch {
            emitCooldownResult(repository.requestOrUnlockApp(packageName))
        }
    }

    fun engageUrgeShield(durationMs: Long) {
        viewModelScope.launch {
            repository.activateUrgeShield(durationMs)
            _messages.tryEmit("Urge Shield engaged.")
        }
    }

    fun triggerInstantCooldownLockdown() {
        viewModelScope.launch {
            val mins = uiState.value.settings.lockdownDurationMinutes
            val untilMs = System.currentTimeMillis() + mins * 60_000L
            repository.updateShieldSettings { state ->
                state.copy(
                    lockdownUntilMs = untilMs,
                    totalLockdownsTriggered = state.totalLockdownsTriggered + 1
                )
            }
            repository.recordInfractionAndCheckLockdown(
                eventType = GuardEventType.DEVICE_LOCKDOWN_TRIGGERED,
                title = "Instant Cooldown Activated",
                detail = "${mins}m phone lock started.",
                countsAsWarning = false
            )
            GuardPermissionHelper.lockDeviceNow(app)
            app.overlayManager.showLockdownOverlay(untilMs)
        }
    }

    fun updateSettings(
        settingKey: String,
        label: String,
        transform: (GuardSettingsState) -> GuardSettingsState
    ) {
        viewModelScope.launch {
            val result = repository.requestOrUpdateSetting(settingKey, label, transform)
            emitCooldownResult(result)
        }
    }

    fun engageMasterStrictCommitment(durationMs: Long) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val targetUntil = now + durationMs
            repository.updateShieldSettings { current ->
                current.copy(
                    shieldEnabled = true,
                    strictModeActive = true,
                    masterLockUntilMs = maxOf(current.masterLockUntilMs, targetUntil)
                )
            }.onSuccess {
                _messages.tryEmit("Strict commitment active.")
            }.onFailure { err ->
                _messages.tryEmit(err.message ?: "Unable to update strict commitment.")
            }
        }
    }

    fun addWebRule(pattern: String, ruleType: WebRuleType) {
        viewModelScope.launch {
            repository.addWebRule(pattern, ruleType).onSuccess {
                _messages.tryEmit("Blocked: $pattern")
                if (uiState.value.settings.vpnFilterEnabled && GuardPermissionHelper.getStatus(app).vpnPrepared) {
                    GuardVpnService.stop(app)
                    GuardVpnService.start(app)
                }
            }.onFailure { err ->
                _messages.tryEmit(err.message ?: "Invalid rule.")
            }
        }
    }

    fun toggleWebRule(rule: BlockedWebRuleEntity) {
        viewModelScope.launch {
            emitCooldownResult(repository.requestOrToggleWebRule(rule))
        }
    }

    fun deleteWebRule(rule: BlockedWebRuleEntity) {
        viewModelScope.launch {
            emitCooldownResult(repository.requestOrDeleteWebRule(rule))
        }
    }

    fun setVpnEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                GuardVpnService.start(app)
                repository.setVpnFilterEnabled(true)
                _messages.tryEmit("DNS & IP Shield started (${uiState.value.settings.dnsFilterProfile.label}).")
            } else {
                val res = repository.requestOrUpdateSetting("vpnFilterEnabled", "Turn off DNS & IP Shield") {
                    it.copy(vpnFilterEnabled = false)
                }
                if (res is CooldownActionResult.Completed) {
                    GuardVpnService.stop(app)
                }
                emitCooldownResult(res)
            }
        }
    }

    fun setDnsFilterProfile(profile: DnsFilterProfile) {
        viewModelScope.launch {
            val res = repository.setDnsFilterProfile(profile)
            if (res is CooldownActionResult.Completed) {
                val nowVpnActive = uiState.value.settings.vpnFilterEnabled &&
                    GuardPermissionHelper.getStatus(app).vpnPrepared
                if (nowVpnActive) {
                    GuardVpnService.restart(app)
                }
                _messages.tryEmit("DNS Filter set to ${profile.label}.")
            } else {
                emitCooldownResult(res)
            }
        }
    }

    fun startVisualShield(resultCode: Int, data: Intent) {
        viewModelScope.launch {
            repository.setVisualShieldEnabled(true)
            VisualGuardService.start(app, resultCode, data)
            _messages.tryEmit("Visual Screen Shield started.")
        }
    }

    fun disableVisualShield() {
        viewModelScope.launch {
            val res = repository.requestOrUpdateSetting("visualShieldEnabled", "Turn off Visual Shield") {
                it.copy(visualShieldEnabled = false)
            }
            if (res is CooldownActionResult.Completed) {
                VisualGuardService.stop(app)
                app.overlayManager.clearBlurPatches()
            }
            emitCooldownResult(res)
        }
    }

    fun confirmPendingChange(item: PendingChangeEntity) {
        viewModelScope.launch {
            val res = repository.confirmReadyPendingChange(item)
            if (res is CooldownActionResult.Completed && item.actionType == PendingActionType.DISABLE_SETTING) {
                if (item.targetKey.startsWith("vpnFilterEnabled")) {
                    GuardVpnService.stop(app)
                } else if (item.targetKey.startsWith("dnsFilterProfile")) {
                    if (uiState.value.settings.vpnFilterEnabled && GuardPermissionHelper.getStatus(app).vpnPrepared) {
                        GuardVpnService.restart(app)
                    }
                } else if (item.targetKey.startsWith("visualShieldEnabled")) {
                    VisualGuardService.stop(app)
                    app.overlayManager.clearBlurPatches()
                }
            }
            emitCooldownResult(res)
        }
    }

    fun cancelPendingChange(id: String) {
        viewModelScope.launch {
            repository.cancelPendingChange(id)
            _messages.tryEmit("Cooldown cancelled.")
        }
    }

    fun toggleTheme() {
        viewModelScope.launch {
            repository.setDarkModePreferred(!uiState.value.settings.darkModePreferred)
        }
    }

    fun setThemeColor(color: AppThemeColor) {
        viewModelScope.launch {
            repository.setThemeColor(color)
        }
    }

    fun acceptTerms() {
        viewModelScope.launch {
            repository.acceptTerms()
        }
    }

    fun skipPermissionsOnboarding() {
        viewModelScope.launch {
            repository.setPermissionsSkipped(true)
        }
    }

    fun resumePermissionsOnboarding() {
        viewModelScope.launch {
            repository.setPermissionsSkipped(false)
        }
    }

    fun checkInToday() {
        viewModelScope.launch {
            repository.checkInToday()
            _messages.tryEmit("Daily streak checked in.")
        }
    }

    fun resetStreak() {
        viewModelScope.launch {
            repository.resetStreak()
            _messages.tryEmit("Streak restarted at Day 0.")
        }
    }

    fun updateAccountabilityPartner(name: String, contact: String) {
        viewModelScope.launch {
            repository.updateAccountabilityPartner(name, contact)
            _messages.tryEmit("Accountability partner saved.")
        }
    }

    fun startCalmMode(durationMs: Long, preventExit: Boolean) {
        viewModelScope.launch {
            repository.startCalmMode(durationMs, preventExit)
                .onSuccess {
                    _messages.tryEmit("Calm Mode started.")
                }
                .onFailure { err ->
                    _messages.tryEmit(err.message ?: "Unable to start Calm Mode.")
                }
        }
    }

    fun stopCalmMode() {
        viewModelScope.launch {
            emitCooldownResult(repository.stopCalmMode())
        }
    }

    fun setCalmPreventExit(enabled: Boolean) {
        viewModelScope.launch {
            emitCooldownResult(repository.setCalmPreventExit(enabled))
        }
    }

    fun toggleCalmAllowedApp(packageName: String) {
        viewModelScope.launch {
            val res = repository.toggleCalmAllowedApp(packageName)
            if (res is CooldownActionResult.Blocked) {
                _messages.tryEmit(res.reason)
            }
        }
    }

    fun setCalmAllowedApps(packages: Set<String>) {
        viewModelScope.launch {
            emitCooldownResult(repository.setCalmAllowedPackages(packages))
        }
    }

    fun applyRecommendationAction(action: RecommendationAction) {
        when (action) {
            is RecommendationAction.LockApp -> {
                lockApp(
                    packageName = action.packageName,
                    appName = action.appName,
                    durationMs = LockPresetDuration.DAY_MS,
                    strict = true,
                    persistOnReinstall = true
                )
            }
            RecommendationAction.EnableAutoBlockBrowsers -> {
                updateSettings(
                    settingKey = "autoBlockNewBrowsers",
                    label = "Block Newly Installed Browsers"
                ) { it.copy(autoBlockNewBrowsers = true) }
            }
            else -> Unit
        }
    }

    fun setAppLockOnBackground(enabled: Boolean) {
        viewModelScope.launch {
            emitCooldownResult(repository.setAppLockOnBackground(enabled))
        }
    }

    fun configureAppLock(
        type: AppLockType,
        newSecret: String,
        currentSecret: String?,
        lockOnBackground: Boolean,
        onFinished: (Result<Unit>) -> Unit
    ) {
        viewModelScope.launch {
            val result = repository.configureAppLock(
                type = type,
                newSecret = newSecret,
                currentSecret = currentSecret,
                lockOnBackground = lockOnBackground
            )
            result.onSuccess {
                _isAppUnlocked.value = true
                _appLockFailedAttempts.value = 0
                _appLockCooldownUntilMs.value = 0L
                _appLockError.value = null
                _messages.tryEmit("${type.label} lock enabled.")
            }
            onFinished(result)
        }
    }

    fun disableAppLock(currentSecret: String, onFinished: (CooldownActionResult) -> Unit) {
        viewModelScope.launch {
            val result = repository.disableAppLock(currentSecret)
            if (result is CooldownActionResult.Completed) {
                _isAppUnlocked.value = false
                _appLockFailedAttempts.value = 0
                _appLockCooldownUntilMs.value = 0L
                _appLockError.value = null
                _messages.tryEmit("App Lock turned off.")
            } else {
                emitCooldownResult(result)
            }
            onFinished(result)
        }
    }

    fun unlockAppSession(candidate: String) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val cooldownUntil = _appLockCooldownUntilMs.value
            if (now < cooldownUntil) {
                val secs = ((cooldownUntil - now) / 1000L).coerceAtLeast(1L)
                _appLockError.value = "Too many wrong attempts. Wait ${secs}s."
                return@launch
            }
            val ok = repository.verifyAppLockSecret(candidate)
            if (ok) {
                _isAppUnlocked.value = true
                _appLockFailedAttempts.value = 0
                _appLockCooldownUntilMs.value = 0L
                _appLockError.value = null
            } else {
                val fails = _appLockFailedAttempts.value + 1
                _appLockFailedAttempts.value = fails
                if (fails >= 5) {
                    val cooldownSecs = if (fails >= 10) 60L else 30L
                    _appLockCooldownUntilMs.value = System.currentTimeMillis() + cooldownSecs * 1000L
                    _appLockError.value = "Too many attempts. Locked for ${cooldownSecs}s."
                } else {
                    val left = 5 - fails
                    _appLockError.value = "Incorrect code ($left attempt${if (left == 1) "" else "s"} left)."
                }
            }
        }
    }

    fun clearAppLockError() {
        _appLockError.value = null
    }

    fun lockAppSessionNow() {
        if (uiState.value.settings.hasAppLock) {
            _isAppUnlocked.value = false
            _appLockError.value = null
        }
    }

    fun onAppBackgrounded() {
        val current = uiState.value
        if (current.settings.hasAppLock && current.settings.appLockOnBackground) {
            _isAppUnlocked.value = false
            _appLockError.value = null
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
            _messages.tryEmit("Logs cleared.")
        }
    }

    private fun emitCooldownResult(result: CooldownActionResult) {
        when (result) {
            is CooldownActionResult.Completed -> {
                if (result.message.isNotBlank()) _messages.tryEmit(result.message)
            }
            is CooldownActionResult.Queued -> {
                val waitText = GuardDecisionEngine.formatRemainingTime(result.readyAtMs)
                _messages.tryEmit("Cooldown started ($waitText): ${result.label}")
            }
            is CooldownActionResult.Waiting -> {
                val waitText = GuardDecisionEngine.formatRemainingTime(result.readyAtMs)
                _messages.tryEmit("Cooldown: $waitText remaining")
            }
            is CooldownActionResult.Blocked -> {
                _messages.tryEmit(result.reason)
            }
        }
    }
}
