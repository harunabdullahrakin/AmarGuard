package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.SelfGuardApplication
import com.example.data.BlockedWebRuleEntity
import com.example.data.GuardDecisionEngine
import com.example.data.GuardEventEntity
import com.example.data.GuardEventType
import com.example.data.GuardSettingsState
import com.example.data.InstalledAppInfo
import com.example.data.LockedAppEntity
import com.example.data.WebRuleType
import com.example.service.GuardForegroundService
import com.example.service.GuardPermissionHelper
import com.example.service.GuardPermissionStatus
import com.example.service.GuardVpnService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class GuardUiState(
    val settings: GuardSettingsState = GuardSettingsState(),
    val lockedApps: List<LockedAppEntity> = emptyList(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val webRules: List<BlockedWebRuleEntity> = emptyList(),
    val events: List<GuardEventEntity> = emptyList(),
    val permissions: GuardPermissionStatus = GuardPermissionStatus(),
    val nowMs: Long = System.currentTimeMillis(),
    val isLoadingApps: Boolean = true
) {
    val lockedAppMap: Map<String, LockedAppEntity>
        get() = lockedApps.associateBy { it.packageName }

    val activeLockedAppCount: Int
        get() = lockedApps.count { GuardDecisionEngine.isAppActivelyLocked(it, nowMs) }

    val isMasterLocked: Boolean
        get() = GuardDecisionEngine.isMasterLockActive(settings, nowMs)

    val isLockdownActive: Boolean
        get() = settings.lockdownUntilMs > nowMs
}

class GuardViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SelfGuardApplication
    private val repository = app.repository

    private val _installedApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val _permissions = MutableStateFlow(GuardPermissionHelper.getStatus(app))
    private val _nowMs = MutableStateFlow(System.currentTimeMillis())
    private val _isLoadingApps = MutableStateFlow(true)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages = _messages.asSharedFlow()

    val uiState: StateFlow<GuardUiState> = combine(
        repository.settingsFlow,
        repository.lockedAppsFlow,
        repository.webRulesFlow,
        repository.eventsFlow,
        _installedApps,
        _permissions,
        _nowMs,
        _isLoadingApps
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        GuardUiState(
            settings = values[0] as GuardSettingsState,
            lockedApps = values[1] as List<LockedAppEntity>,
            webRules = values[2] as List<BlockedWebRuleEntity>,
            events = values[3] as List<GuardEventEntity>,
            installedApps = values[4] as List<InstalledAppInfo>,
            permissions = values[5] as GuardPermissionStatus,
            nowMs = values[6] as Long,
            isLoadingApps = values[7] as Boolean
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
            while (isActive) {
                _nowMs.value = System.currentTimeMillis()
                repository.clearExpiredLockdownIfNeeded()
                delay(1000L)
            }
        }
    }

    fun refreshPermissions() {
        _permissions.value = GuardPermissionHelper.getStatus(app)
    }

    fun refreshInstalledApps() {
        viewModelScope.launch {
            _isLoadingApps.value = true
            _installedApps.value = repository.loadInstalledAndPresetApps()
            _isLoadingApps.value = false
        }
    }

    fun lockApp(
        packageName: String,
        appName: String,
        durationMs: Long,
        strict: Boolean,
        persistOnReinstall: Boolean
    ) {
        viewModelScope.launch {
            val result = repository.lockApp(
                packageName = packageName,
                appName = appName,
                durationMs = durationMs,
                isStrictLocked = strict,
                blockInstalledReinstall = persistOnReinstall
            )
            result.onSuccess {
                _messages.tryEmit("$appName locked.")
            }.onFailure { err ->
                _messages.tryEmit(err.message ?: "Unable to modify lock.")
            }
        }
    }

    fun unlockApp(packageName: String, appName: String) {
        viewModelScope.launch {
            val result = repository.unlockApp(packageName)
            result.onSuccess {
                _messages.tryEmit("$appName unlocked.")
            }.onFailure { err ->
                _messages.tryEmit(err.message ?: "Strict lock active.")
            }
        }
    }

    fun engageUrgeShield(durationMs: Long) {
        viewModelScope.launch {
            repository.activateUrgeShield(durationMs)
            _messages.tryEmit("Urge Shield engaged! Distractions locked.")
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
                detail = "Manual ${mins}-minute phone cooldown started.",
                countsAsWarning = false
            )
            GuardPermissionHelper.lockDeviceNow(app)
            app.overlayManager.showLockdownOverlay(untilMs)
        }
    }

    fun updateSettings(transform: (GuardSettingsState) -> GuardSettingsState) {
        viewModelScope.launch {
            val result = repository.updateShieldSettings(transform)
            result.onFailure { err ->
                _messages.tryEmit(err.message ?: "Action blocked by active Strict Guard.")
            }
        }
    }

    fun engageMasterStrictCommitment(durationMs: Long) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val targetUntil = now + durationMs
            repository.updateShieldSettings { current ->
                current.copy(
                    strictModeActive = true,
                    masterLockUntilMs = maxOf(current.masterLockUntilMs, targetUntil)
                )
            }.onSuccess {
                _messages.tryEmit("Strict commitment extended.")
            }.onFailure { err ->
                _messages.tryEmit(err.message ?: "Failed to update strict commitment.")
            }
        }
    }

    fun addWebRule(pattern: String, ruleType: WebRuleType) {
        viewModelScope.launch {
            repository.addWebRule(pattern, ruleType).onSuccess {
                _messages.tryEmit("Added block rule: $pattern")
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
            repository.toggleWebRule(rule).onFailure { err ->
                _messages.tryEmit(err.message ?: "Cannot modify rule during strict lock.")
            }
        }
    }

    fun deleteWebRule(rule: BlockedWebRuleEntity) {
        viewModelScope.launch {
            repository.deleteWebRule(rule).onFailure { err ->
                _messages.tryEmit(err.message ?: "Cannot delete rule during strict lock.")
            }
        }
    }

    fun setVpnEnabled(enabled: Boolean) {
        viewModelScope.launch {
            if (enabled) {
                GuardVpnService.start(app)
                repository.setVpnFilterEnabled(true)
                _messages.tryEmit("Local DNS & IP Shield started.")
            } else {
                val now = System.currentTimeMillis()
                if (!GuardDecisionEngine.canDisableShield(uiState.value.settings, now)) {
                    _messages.tryEmit("Cannot disable VPN shield while Strict Lock is active.")
                    return@launch
                }
                GuardVpnService.stop(app)
                repository.setVpnFilterEnabled(false)
                _messages.tryEmit("Local DNS & IP Shield stopped.")
            }
        }
    }

    fun toggleTheme() {
        viewModelScope.launch {
            repository.setDarkModePreferred(!uiState.value.settings.darkModePreferred)
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            repository.clearLogs()
            _messages.tryEmit("Activity logs cleared.")
        }
    }
}
