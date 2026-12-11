package com.example.ui

import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BlockedWebRuleEntity
import com.example.data.CloudDocIds
import com.example.data.CloudGuardEvent
import com.example.data.CloudLockedApp
import com.example.data.CloudSyncRepository
import com.example.data.CloudUiState
import com.example.data.CloudUserProfile
import com.example.data.CloudWebRule
import com.example.data.DevicePlatform
import com.example.data.GuardRepository
import com.example.data.GuardSettingsState
import com.example.data.LockedAppEntity
import com.example.data.SyncedDevice
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class CloudAccountInfo(
    val userId: String,
    val displayName: String,
    val email: String?,
    val photoUrl: String?
)

data class CloudSyncStatus(
    val isSyncing: Boolean = false,
    val lastSyncedAtMs: Long = 0L,
    val currentDeviceId: String = "",
    val currentDeviceName: String = "",
    val errorMessage: String? = null
)

class CloudSyncViewModel(
    private val cloudRepository: CloudSyncRepository,
    private val localRepository: GuardRepository,
    private val account: CloudAccountInfo,
    private val currentDeviceId: String,
    private val currentDeviceName: String = resolveAndroidDeviceName(),
    private val appVersion: String = "1.0",
    private val prefs: android.content.SharedPreferences? = null
) : ViewModel() {

    private val _syncStatus = MutableStateFlow(
        CloudSyncStatus(
            isSyncing = true,
            currentDeviceId = currentDeviceId,
            currentDeviceName = currentDeviceName
        )
    )
    val syncStatus: StateFlow<CloudSyncStatus> = _syncStatus.asStateFlow()

    private val _syncMessages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val syncMessages = _syncMessages.asSharedFlow()

    val accountInfo: CloudAccountInfo = account

    val devicesState: StateFlow<CloudUiState<List<SyncedDevice>>> = cloudRepository
        .observeDevices(account.userId)
        .map<List<SyncedDevice>, CloudUiState<List<SyncedDevice>>> { CloudUiState.Success(it) }
        .catch { error ->
            val root = unwrapFirestoreOrThrow(error)
            Log.w(TAG, "Error observing devices", root)
            emit(CloudUiState.Error(root.message ?: "Failed to load linked devices"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = CloudUiState.Loading
        )

    val cloudLockedAppsState: StateFlow<CloudUiState<List<CloudLockedApp>>> = cloudRepository
        .observeLockedApps(account.userId)
        .map<List<CloudLockedApp>, CloudUiState<List<CloudLockedApp>>> { CloudUiState.Success(it) }
        .catch { error ->
            val root = unwrapFirestoreOrThrow(error)
            Log.w(TAG, "Error observing locked apps", root)
            emit(CloudUiState.Error(root.message ?: "Failed to load synced apps"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = CloudUiState.Loading
        )

    val cloudEventsState: StateFlow<CloudUiState<List<CloudGuardEvent>>> = cloudRepository
        .observeEvents(account.userId)
        .map<List<CloudGuardEvent>, CloudUiState<List<CloudGuardEvent>>> { CloudUiState.Success(it) }
        .catch { error ->
            val root = unwrapFirestoreOrThrow(error)
            Log.w(TAG, "Error observing cloud events", root)
            emit(CloudUiState.Error(root.message ?: "Failed to load cross-device activity"))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = CloudUiState.Loading
        )

    @Volatile
    private var suppressOutboundSettingsUntilMs = 0L

    @Volatile
    private var suppressOutboundWebRulesUntilMs = 0L

    @Volatile
    private var suppressOutboundLockedAppsUntilMs = 0L

    private var lastPushedSettingsKey: String? = null
    private var lastKnownWebRuleKeys: Map<String, BlockedWebRuleEntity> = emptyMap()
    private var lastKnownAndroidAppKeys: Map<String, LockedAppEntity> = emptyMap()
    private var initialBootstrapCompleted = false

    private val syncJobs = mutableListOf<Job>()

    init {
        startBidirectionalSync()
    }

    private fun startBidirectionalSync() {
        stopSync()

        // 1a. Independent immediate heartbeat + 30s presence loop (never blocked by bootstrap)
        syncJobs += viewModelScope.launch {
            sendDeviceHeartbeatNow()
            while (isActive) {
                delay(HEARTBEAT_INTERVAL_MS)
                sendDeviceHeartbeatNow()
            }
        }

        // 1b. Bootstrap initial rules/profile & run one-time account maintenance
        syncJobs += viewModelScope.launch {
            bootstrapInitialState()
            runRequestedAccountMaintenanceIfNeeded()
        }

        // 2. Inbound remote profile/settings -> local repository
        syncJobs += viewModelScope.launch {
            cloudRepository.observeUserProfile(account.userId)
                .catch { error ->
                    val root = unwrapFirestoreOrThrow(error)
                    Log.w(TAG, "Profile sync stream error", root)
                    _syncStatus.value = _syncStatus.value.copy(
                        isSyncing = false,
                        errorMessage = root.message ?: "Cloud settings sync paused"
                    )
                }
                .collect { remoteProfile ->
                    if (remoteProfile != null) {
                        val remoteKey = settingsSyncKey(remoteProfile)
                        lastPushedSettingsKey = remoteKey
                        suppressOutboundSettingsUntilMs = System.currentTimeMillis() + 1800L
                        localRepository.applyRemoteCloudProfile(remoteProfile)
                        _syncStatus.value = _syncStatus.value.copy(
                            isSyncing = false,
                            lastSyncedAtMs = System.currentTimeMillis(),
                            errorMessage = null
                        )
                    }
                }
        }

        // 3. Inbound remote web rules -> local repository
        syncJobs += viewModelScope.launch {
            cloudRepository.observeWebRules(account.userId)
                .catch { error ->
                    val root = unwrapFirestoreOrThrow(error)
                    Log.w(TAG, "Web rules sync stream error", root)
                    _syncStatus.value = _syncStatus.value.copy(
                        isSyncing = false,
                        errorMessage = root.message ?: "Web rules sync paused"
                    )
                }
                .collect { remoteRules ->
                    if (remoteRules.isNotEmpty() || initialBootstrapCompleted) {
                        suppressOutboundWebRulesUntilMs = System.currentTimeMillis() + 1800L
                        if (remoteRules.isNotEmpty()) {
                            localRepository.applyRemoteCloudWebRules(remoteRules)
                        }
                        lastKnownWebRuleKeys = localRepository.getAllWebRulesOnce()
                            .associateBy { CloudDocIds.webRuleId(it.ruleType, it.pattern) }
                        _syncStatus.value = _syncStatus.value.copy(
                            isSyncing = false,
                            lastSyncedAtMs = System.currentTimeMillis(),
                            errorMessage = null
                        )
                    }
                }
        }

        // 4. Inbound remote Android locked apps -> local repository
        syncJobs += viewModelScope.launch {
            cloudRepository.observeLockedApps(account.userId)
                .catch { error ->
                    val root = unwrapFirestoreOrThrow(error)
                    Log.w(TAG, "Locked apps sync stream error", root)
                }
                .collect { remoteApps ->
                    val androidApps = remoteApps.filter { it.resolvedPlatform() == DevicePlatform.ANDROID }
                    if (androidApps.isNotEmpty()) {
                        suppressOutboundLockedAppsUntilMs = System.currentTimeMillis() + 1800L
                        localRepository.applyRemoteAndroidLockedApps(androidApps)
                        lastKnownAndroidAppKeys = localRepository.getAllLockedAppsOnce()
                            .associateBy { it.packageName }
                        _syncStatus.value = _syncStatus.value.copy(
                            isSyncing = false,
                            lastSyncedAtMs = System.currentTimeMillis(),
                            errorMessage = null
                        )
                    }
                }
        }

        // 5. Outbound local settings changes -> Firestore
        @Suppress("OPT_IN_USAGE")
        syncJobs += viewModelScope.launch {
            localRepository.settingsFlow
                .map { it to settingsSyncKey(it) }
                .distinctUntilChanged { old, new -> old.second == new.second }
                .debounce(650L)
                .collect { (settings, key) ->
                    if (!initialBootstrapCompleted) return@collect
                    if (System.currentTimeMillis() < suppressOutboundSettingsUntilMs) return@collect
                    if (key == lastPushedSettingsKey) return@collect
                    lastPushedSettingsKey = key
                    pushSettingsToCloud(settings)
                }
        }

        // 6. Outbound local web rule changes -> Firestore (fast 150ms sync so new rules push immediately)
        @Suppress("OPT_IN_USAGE")
        syncJobs += viewModelScope.launch {
            localRepository.webRulesFlow
                .debounce(150L)
                .collect { localRules ->
                    if (!initialBootstrapCompleted) return@collect
                    if (System.currentTimeMillis() < suppressOutboundWebRulesUntilMs) return@collect
                    syncLocalWebRuleDelta(localRules)
                }
        }

        // 7. Outbound local Android locked apps -> Firestore
        @Suppress("OPT_IN_USAGE")
        syncJobs += viewModelScope.launch {
            localRepository.lockedAppsFlow
                .debounce(200L)
                .collect { localApps ->
                    if (!initialBootstrapCompleted) return@collect
                    if (System.currentTimeMillis() < suppressOutboundLockedAppsUntilMs) return@collect
                    syncLocalAndroidAppDelta(localApps)
                }
        }
    }

    fun onAppResumed() {
        viewModelScope.launch {
            sendDeviceHeartbeatNow()
        }
    }

    private suspend fun sendDeviceHeartbeatNow() {
        try {
            val shieldOn = localRepository.snapshot.value.settings.shieldEnabled
            cloudRepository.upsertDeviceHeartbeat(
                userId = account.userId,
                deviceId = currentDeviceId,
                deviceName = currentDeviceName,
                appVersion = appVersion,
                shieldActive = shieldOn
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Device heartbeat skipped while offline: ${e.message}")
        }
    }

    private suspend fun runRequestedAccountMaintenanceIfNeeded() {
        val email = account.email?.trim().orEmpty()
        if (!email.equals(WHATSAPP_CLEANUP_ACCOUNT_EMAIL, ignoreCase = true)) return
        val prefKey = "whatsapp_cleanup_v1_${account.userId}"
        if (prefs?.getBoolean(prefKey, false) == true) return

        val removedLocal = runCatching { localRepository.removeWhatsAppBlocksIfPresent() }.getOrDefault(false)
        val cloudResult = runCatching { cloudRepository.removeWhatsAppFromCloud(account.userId) }.getOrNull()
        val removedCloud = cloudResult?.getOrDefault(0) ?: 0
        if (cloudResult?.isSuccess == true) {
            prefs?.edit()?.putBoolean(prefKey, true)?.apply()
        }
        if (removedLocal || removedCloud > 0) {
            lastKnownWebRuleKeys = localRepository.getAllWebRulesOnce()
                .associateBy { CloudDocIds.webRuleId(it.ruleType, it.pattern) }
            lastKnownAndroidAppKeys = localRepository.getAllLockedAppsOnce()
                .associateBy { it.packageName }
            _syncMessages.tryEmit("Removed WhatsApp from your blocklist.")
        }
    }

    private suspend fun bootstrapInitialState() {
        _syncStatus.value = _syncStatus.value.copy(isSyncing = true, errorMessage = null)
        try {
            val localSettings = localRepository.settingsFlow.first()
            val localRules = localRepository.getAllWebRulesOnce()
            val localApps = localRepository.getAllLockedAppsOnce()

            // Ensure remote profile document exists; if brand-new account, seed from local state.
            val existingProfile = runCatching {
                withTimeoutOrNull(BOOTSTRAP_TIMEOUT_MS) {
                    cloudRepository.observeUserProfile(account.userId).first()
                }
            }.getOrNull()

            if (existingProfile == null) {
                pushSettingsToCloud(localSettings)
            } else {
                lastPushedSettingsKey = settingsSyncKey(existingProfile)
                suppressOutboundSettingsUntilMs = System.currentTimeMillis() + 1800L
                localRepository.applyRemoteCloudProfile(existingProfile)
            }

            val existingRemoteRules = runCatching {
                withTimeoutOrNull(BOOTSTRAP_TIMEOUT_MS) {
                    cloudRepository.observeWebRules(account.userId).first()
                }
            }.getOrNull().orEmpty()

            if (existingRemoteRules.isEmpty() && localRules.isNotEmpty()) {
                for (rule in localRules) {
                    cloudRepository.upsertWebRule(account.userId, rule)
                }
            } else if (existingRemoteRules.isNotEmpty()) {
                suppressOutboundWebRulesUntilMs = System.currentTimeMillis() + 1800L
                localRepository.applyRemoteCloudWebRules(existingRemoteRules)
            }

            val existingRemoteApps = runCatching {
                withTimeoutOrNull(BOOTSTRAP_TIMEOUT_MS) {
                    cloudRepository.observeLockedApps(account.userId).first()
                }
            }.getOrNull().orEmpty()

            val remoteAndroid = existingRemoteApps.filter { it.resolvedPlatform() == DevicePlatform.ANDROID }
            if (remoteAndroid.isEmpty() && localApps.isNotEmpty()) {
                for (app in localApps) {
                    cloudRepository.upsertLockedApp(
                        userId = account.userId,
                        platform = DevicePlatform.ANDROID,
                        appIdentifier = app.packageName,
                        appName = app.appName,
                        locked = app.isLocked,
                        lockedUntilMs = app.lockedUntilMs,
                        strictLocked = app.isStrictLocked,
                        blockReinstall = app.blockInstalledReinstall,
                        unlockCooldownMinutes = app.unlockCooldownMinutes,
                        createdAtMs = app.createdAtMs
                    )
                }
            } else if (remoteAndroid.isNotEmpty()) {
                suppressOutboundLockedAppsUntilMs = System.currentTimeMillis() + 1800L
                localRepository.applyRemoteAndroidLockedApps(remoteAndroid)
            }

            lastKnownWebRuleKeys = localRepository.getAllWebRulesOnce()
                .associateBy { CloudDocIds.webRuleId(it.ruleType, it.pattern) }
            lastKnownAndroidAppKeys = localRepository.getAllLockedAppsOnce()
                .associateBy { it.packageName }

            cloudRepository.upsertDeviceHeartbeat(
                userId = account.userId,
                deviceId = currentDeviceId,
                deviceName = currentDeviceName,
                appVersion = appVersion,
                shieldActive = localRepository.snapshot.value.settings.shieldEnabled
            )

            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = false,
                lastSyncedAtMs = System.currentTimeMillis(),
                errorMessage = null
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Initial cloud bootstrap deferred: ${e.message}")
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = false,
                errorMessage = "Offline — using local protection rules"
            )
        } finally {
            initialBootstrapCompleted = true
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            _syncStatus.value = _syncStatus.value.copy(isSyncing = true, errorMessage = null)
            try {
                val localSettings = localRepository.settingsFlow.first()
                val settingsResult = pushSettingsToCloud(localSettings)

                val localRules = localRepository.getAllWebRulesOnce()
                for (rule in localRules) {
                    cloudRepository.upsertWebRule(account.userId, rule)
                }

                val localApps = localRepository.getAllLockedAppsOnce()
                for (app in localApps) {
                    cloudRepository.upsertLockedApp(
                        userId = account.userId,
                        platform = DevicePlatform.ANDROID,
                        appIdentifier = app.packageName,
                        appName = app.appName,
                        locked = app.isLocked,
                        lockedUntilMs = app.lockedUntilMs,
                        strictLocked = app.isStrictLocked,
                        blockReinstall = app.blockInstalledReinstall,
                        unlockCooldownMinutes = app.unlockCooldownMinutes,
                        createdAtMs = app.createdAtMs
                    )
                }

                val heartbeatResult = cloudRepository.upsertDeviceHeartbeat(
                    userId = account.userId,
                    deviceId = currentDeviceId,
                    deviceName = currentDeviceName,
                    appVersion = appVersion,
                    shieldActive = localSettings.shieldEnabled
                )

                val failed = settingsResult.exceptionOrNull() ?: heartbeatResult.exceptionOrNull()
                if (failed != null) {
                    _syncStatus.value = _syncStatus.value.copy(
                        isSyncing = false,
                        errorMessage = failed.localizedMessage ?: "Sync failed"
                    )
                    _syncMessages.tryEmit(failed.localizedMessage ?: "Cloud sync failed.")
                } else {
                    _syncStatus.value = _syncStatus.value.copy(
                        isSyncing = false,
                        lastSyncedAtMs = System.currentTimeMillis(),
                        errorMessage = null
                    )
                    _syncMessages.tryEmit("All rules synced to your Google account.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Cloud sync unavailable while offline."
                _syncStatus.value = _syncStatus.value.copy(isSyncing = false, errorMessage = msg)
                _syncMessages.tryEmit(msg)
            }
        }
    }

    fun lockDesktopApp(
        platform: DevicePlatform,
        processNameInput: String,
        appLabelInput: String,
        durationMs: Long
    ) {
        viewModelScope.launch {
            val safePlatform = if (platform.isDesktop) platform else DevicePlatform.WINDOWS
            val cleanedIdentifier = processNameInput.trim().let { raw ->
                when {
                    raw.isBlank() -> ""
                    safePlatform == DevicePlatform.WINDOWS -> {
                        val lower = raw.lowercase()
                        if (lower.endsWith(".exe")) lower else "$lower.exe"
                    }
                    else -> raw.removeSuffix(".app").trim()
                }
            }
            if (cleanedIdentifier.isBlank() || cleanedIdentifier.length > 180) {
                _syncMessages.tryEmit("Enter a valid ${safePlatform.label} app or process name.")
                return@launch
            }
            val displayName = appLabelInput.trim().ifBlank {
                cleanedIdentifier.removeSuffix(".exe").replaceFirstChar { it.uppercase() }
            }.take(120)
            val now = System.currentTimeMillis()
            val untilMs = if (durationMs <= 0L) 0L else now + durationMs
            val result = cloudRepository.upsertLockedApp(
                userId = account.userId,
                platform = safePlatform,
                appIdentifier = cleanedIdentifier,
                appName = displayName,
                locked = true,
                lockedUntilMs = untilMs,
                strictLocked = true,
                blockReinstall = false,
                unlockCooldownMinutes = 0,
                createdAtMs = now
            )
            result.onSuccess {
                _syncMessages.tryEmit("Synced ${safePlatform.label} block for $displayName ($cleanedIdentifier).")
            }.onFailure { err ->
                _syncMessages.tryEmit(err.localizedMessage ?: "Failed to sync ${safePlatform.label} app block.")
            }
        }
    }

    fun unlockDesktopApp(platform: DevicePlatform, appIdentifier: String, appName: String) {
        viewModelScope.launch {
            val safePlatform = if (platform.isDesktop) platform else DevicePlatform.WINDOWS
            val result = cloudRepository.deleteLockedApp(
                userId = account.userId,
                platform = safePlatform,
                appIdentifier = appIdentifier
            )
            result.onSuccess {
                _syncMessages.tryEmit("Removed ${safePlatform.label} block for $appName.")
            }.onFailure { err ->
                _syncMessages.tryEmit(err.localizedMessage ?: "Unable to remove ${safePlatform.label} block.")
            }
        }
    }

    fun removeLinkedDevice(device: SyncedDevice) {
        viewModelScope.launch {
            val result = cloudRepository.removeDevice(account.userId, device.id)
            result.onSuccess {
                _syncMessages.tryEmit("Removed ${device.deviceName} from linked devices.")
            }.onFailure { err ->
                _syncMessages.tryEmit(err.localizedMessage ?: "Unable to remove device.")
            }
        }
    }

    fun stopSync() {
        syncJobs.forEach { it.cancel() }
        syncJobs.clear()
    }

    override fun onCleared() {
        stopSync()
        super.onCleared()
    }

    private suspend fun pushSettingsToCloud(settings: GuardSettingsState): Result<Unit> {
        val result = cloudRepository.upsertUserSettings(
            userId = account.userId,
            displayName = account.displayName,
            email = account.email,
            photoUrl = account.photoUrl,
            settings = settings,
            deviceName = currentDeviceName
        )
        result.onSuccess {
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = false,
                lastSyncedAtMs = System.currentTimeMillis(),
                errorMessage = null
            )
        }.onFailure { err ->
            _syncStatus.value = _syncStatus.value.copy(
                isSyncing = false,
                errorMessage = err.localizedMessage ?: "Cloud sync error"
            )
        }
        return result
    }

    private suspend fun syncLocalWebRuleDelta(localRules: List<BlockedWebRuleEntity>) {
        val currentMap = localRules.associateBy { CloudDocIds.webRuleId(it.ruleType, it.pattern) }
        val previousMap = lastKnownWebRuleKeys
        lastKnownWebRuleKeys = currentMap

        for ((docId, rule) in currentMap) {
            val prev = previousMap[docId]
            if (prev == null ||
                prev.isEnabled != rule.isEnabled ||
                prev.category != rule.category ||
                prev.lockedUntilMs != rule.lockedUntilMs
            ) {
                val res = cloudRepository.upsertWebRule(account.userId, rule)
                if (res.isSuccess) {
                    localRepository.markLocalWebRuleSynced(rule.ruleType, rule.pattern)
                }
            }
        }
        for ((docId, prevRule) in previousMap) {
            if (docId !in currentMap) {
                cloudRepository.deleteWebRule(account.userId, prevRule.ruleType, prevRule.pattern)
            }
        }
    }

    private suspend fun syncLocalAndroidAppDelta(localApps: List<LockedAppEntity>) {
        val currentMap = localApps.associateBy { it.packageName }
        val previousMap = lastKnownAndroidAppKeys
        lastKnownAndroidAppKeys = currentMap

        for ((pkg, app) in currentMap) {
            val prev = previousMap[pkg]
            if (prev == null ||
                prev.isLocked != app.isLocked ||
                prev.lockedUntilMs != app.lockedUntilMs ||
                prev.isStrictLocked != app.isStrictLocked ||
                prev.blockInstalledReinstall != app.blockInstalledReinstall ||
                prev.unlockCooldownMinutes != app.unlockCooldownMinutes
            ) {
                val res = cloudRepository.upsertLockedApp(
                    userId = account.userId,
                    platform = DevicePlatform.ANDROID,
                    appIdentifier = app.packageName,
                    appName = app.appName,
                    locked = app.isLocked,
                    lockedUntilMs = app.lockedUntilMs,
                    strictLocked = app.isStrictLocked,
                    blockReinstall = app.blockInstalledReinstall,
                    unlockCooldownMinutes = app.unlockCooldownMinutes,
                    createdAtMs = app.createdAtMs
                )
                if (res.isSuccess) {
                    localRepository.markLocalAppSynced(app.packageName)
                }
            }
        }
        for ((pkg, _) in previousMap) {
            if (pkg !in currentMap) {
                cloudRepository.deleteLockedApp(account.userId, DevicePlatform.ANDROID, pkg)
            }
        }
    }

    private fun settingsSyncKey(s: GuardSettingsState): String = listOf(
        s.shieldEnabled,
        s.blockYoutubeShorts,
        s.blockFacebookReels,
        s.blockInstagramReels,
        s.blockTiktok,
        s.blockSnapchatSpotlight,
        s.blockSemiNudeContent,
        s.blockNudeContent,
        s.visualShieldMode.name,
        s.visualSensitivity.name,
        s.parentEmergencyEmail,
        s.parentEmergencyEmailLocked,
        s.emergencyUnlockCodeHash,
        s.emergencyUnlockSalt,
        s.emergencyUnlockExpiresAtMs,
        s.emergencyUnlockAttempts,
        s.strictModeActive,
        s.masterLockUntilMs,
        s.calmModeActive,
        s.calmModeUntilMs,
        s.calmPreventExit,
        s.scheduleEnabled,
        s.scheduleStartMinutes,
        s.scheduleEndMinutes,
        s.scheduleDaysMask,
        s.scheduleTimeZoneId,
        s.scheduleBlockOnlyDuringWindow,
        s.dnsFilterProfile.name,
        s.warningThreshold,
        s.lockdownDurationMinutes,
        s.streakStartMs,
        s.bestStreakDays,
        s.totalBlocksCount,
        s.accountabilityPartnerName,
        s.accountabilityPartnerContact
    ).joinToString("|")

    private fun settingsSyncKey(p: CloudUserProfile): String = listOf(
        p.shieldEnabled,
        p.blockYoutubeShorts,
        p.blockFacebookReels,
        p.blockInstagramReels,
        p.blockTiktok,
        p.blockSnapchatSpotlight,
        p.blockSemiNudeContent,
        p.blockNudeContent,
        p.resolvedVisualShieldMode().name,
        p.resolvedVisualSensitivity().name,
        p.parentEmergencyEmail.orEmpty(),
        p.parentEmergencyEmailLocked,
        p.emergencyUnlockCodeHash.orEmpty(),
        p.emergencyUnlockSalt.orEmpty(),
        p.emergencyUnlockExpiresAtMs ?: 0L,
        p.emergencyUnlockAttempts ?: 0,
        p.strictModeActive,
        p.masterLockUntilMs,
        p.calmModeActive,
        p.calmModeUntilMs,
        p.calmPreventExit,
        p.scheduleEnabled ?: false,
        p.scheduleStartMinutes ?: (9 * 60),
        p.scheduleEndMinutes ?: (17 * 60),
        p.scheduleDaysMask ?: 127,
        p.scheduleTimeZoneId.orEmpty(),
        p.scheduleBlockOnlyDuringWindow ?: true,
        p.resolvedDnsProfile().name,
        p.warningThreshold,
        p.lockdownDurationMinutes,
        p.streakStartMs,
        p.bestStreakDays,
        p.totalBlocksCount,
        p.accountabilityPartnerName.orEmpty(),
        p.accountabilityPartnerContact.orEmpty()
    ).joinToString("|")

    private fun unwrapFirestoreOrThrow(error: Throwable): Throwable {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        return firestoreError ?: error
    }

    companion object {
        private const val TAG = "CloudSyncVM"
        private const val STOP_TIMEOUT_MILLIS = 5000L
        private const val HEARTBEAT_INTERVAL_MS = 30_000L
        private const val BOOTSTRAP_TIMEOUT_MS = 12_000L
        private const val WHATSAPP_CLEANUP_ACCOUNT_EMAIL = "harunabdullahrakin@gmail.com"

        fun resolveAndroidDeviceName(): String {
            val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
            val model = Build.MODEL?.trim().orEmpty()
            val combined = when {
                model.isBlank() -> "Android Device"
                manufacturer.isBlank() -> model
                model.startsWith(manufacturer, ignoreCase = true) -> model
                else -> "$manufacturer $model"
            }
            return combined.replaceFirstChar { it.uppercase() }.take(100)
        }
    }
}
