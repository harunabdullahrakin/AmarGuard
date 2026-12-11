package com.example.data

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        if (expectedUserId != null && uid != expectedUserId) {
            throw IllegalStateException("Signed-in user changed; refusing cross-user write.")
        }
        return uid
    }

    fun observeUserProfile(userId: String): Flow<CloudUserProfile?> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId"
        emitAll(
            db.collection("users").document(userId)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        CloudUserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.GET, path, userId)
                    throw error
                }
        )
    }

    fun observeWebRules(userId: String): Flow<List<CloudWebRule>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/web_rules"
        emitAll(
            db.collection("users").document(userId).collection("web_rules")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudWebRule::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeLockedApps(userId: String): Flow<List<CloudLockedApp>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/locked_apps"
        emitAll(
            db.collection("users").document(userId).collection("locked_apps")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudLockedApp::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeDevices(userId: String): Flow<List<SyncedDevice>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/devices"
        emitAll(
            db.collection("users").document(userId).collection("devices")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SyncedDevice::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.lastSeenMs }
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    fun observeEvents(userId: String): Flow<List<CloudGuardEvent>> = flow {
        require(userId.isNotBlank()) { "userId must not be blank" }
        val path = "users/$userId/events"
        emitAll(
            db.collection("users").document(userId).collection("events")
                .orderBy("timestampMs", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CloudGuardEvent::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    logStreamErrorIfAuthenticated(error, OperationType.LIST, path, userId)
                    throw error
                }
        )
    }

    suspend fun upsertUserSettings(
        userId: String,
        displayName: String,
        email: String?,
        photoUrl: String?,
        settings: GuardSettingsState,
        deviceName: String
    ): Result<Unit> {
        val docPath = "users/$userId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
            val existingSnap = docRef.get().await()

            val mutableFields = buildProfileMutableMap(
                displayName = displayName,
                email = email,
                photoUrl = photoUrl,
                settings = settings,
                deviceName = deviceName
            )

            if (existingSnap.exists()) {
                docRef.update(mutableFields).await()
            } else {
                val createPayload = mutableMapOf<String, Any>(
                    "userId" to uid,
                    "createdAt" to FieldValue.serverTimestamp()
                )
                createPayload.putAll(mutableFields)
                try {
                    docRef.set(createPayload).await()
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        docRef.update(mutableFields).await()
                    } else {
                        throw e
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertWebRule(userId: String, rule: BlockedWebRuleEntity): Result<Unit> {
        val pattern = rule.pattern.trim().take(255)
        if (pattern.isBlank()) {
            return Result.failure(IllegalArgumentException("Web rule pattern cannot be blank."))
        }
        val docId = CloudDocIds.webRuleId(rule.ruleType, pattern)
        val docPath = "users/$userId/web_rules/$docId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid).collection("web_rules").document(docId)
            val existingSnap = docRef.get().await()
            val safeCategory = rule.category.trim().ifBlank { "Custom" }.take(60)
            val safeLockedUntil = rule.lockedUntilMs.coerceAtLeast(0L)
            val safeCreatedAtMs = rule.createdAtMs.coerceAtLeast(0L)

            val updateFields = mapOf<String, Any>(
                "pattern" to pattern,
                "ruleType" to rule.ruleType.name,
                "category" to safeCategory,
                "enabled" to rule.isEnabled,
                "lockedUntilMs" to safeLockedUntil,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingSnap.exists()) {
                docRef.update(updateFields).await()
            } else {
                val createFields = HashMap<String, Any>(updateFields).apply {
                    put("userId", uid)
                    put("createdAtMs", safeCreatedAtMs)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                try {
                    docRef.set(createFields).await()
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        docRef.update(updateFields).await()
                    } else {
                        throw e
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteWebRule(userId: String, ruleType: WebRuleType, pattern: String): Result<Unit> {
        val docId = CloudDocIds.webRuleId(ruleType, pattern)
        val docPath = "users/$userId/web_rules/$docId"
        return try {
            val uid = requireUserId(userId)
            db.collection("users").document(uid).collection("web_rules").document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertLockedApp(
        userId: String,
        platform: DevicePlatform,
        appIdentifier: String,
        appName: String,
        locked: Boolean,
        lockedUntilMs: Long,
        strictLocked: Boolean,
        blockReinstall: Boolean,
        unlockCooldownMinutes: Int,
        createdAtMs: Long
    ): Result<Unit> {
        val safePlatform = when (platform) {
            DevicePlatform.WINDOWS,
            DevicePlatform.MACOS,
            DevicePlatform.LINUX -> platform
            else -> DevicePlatform.ANDROID
        }
        val cleanId = appIdentifier.trim().take(180)
        val cleanName = appName.trim().ifBlank { cleanId }.take(120)
        if (cleanId.isBlank()) {
            return Result.failure(IllegalArgumentException("App identifier cannot be blank."))
        }
        val docId = CloudDocIds.lockedAppId(safePlatform, cleanId)
        val docPath = "users/$userId/locked_apps/$docId"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid).collection("locked_apps").document(docId)
            val existingSnap = docRef.get().await()
            val safeCooldown = unlockCooldownMinutes.coerceIn(0, 1440)
            val safeUntil = lockedUntilMs.coerceAtLeast(0L)
            val safeCreatedMs = createdAtMs.coerceAtLeast(0L)

            val updateFields = mapOf<String, Any>(
                "appName" to cleanName,
                "locked" to locked,
                "lockedUntilMs" to safeUntil,
                "strictLocked" to strictLocked,
                "blockReinstall" to blockReinstall,
                "unlockCooldownMinutes" to safeCooldown,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingSnap.exists()) {
                docRef.update(updateFields).await()
            } else {
                val createFields = HashMap<String, Any>(updateFields).apply {
                    put("userId", uid)
                    put("platform", safePlatform.name)
                    put("appIdentifier", cleanId)
                    put("createdAtMs", safeCreatedMs)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                try {
                    docRef.set(createFields).await()
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        docRef.update(updateFields).await()
                    } else {
                        throw e
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteLockedApp(
        userId: String,
        platform: DevicePlatform,
        appIdentifier: String
    ): Result<Unit> {
        val safePlatform = when (platform) {
            DevicePlatform.WINDOWS,
            DevicePlatform.MACOS,
            DevicePlatform.LINUX -> platform
            else -> DevicePlatform.ANDROID
        }
        val docId = CloudDocIds.lockedAppId(safePlatform, appIdentifier)
        val docPath = "users/$userId/locked_apps/$docId"
        return try {
            val uid = requireUserId(userId)
            db.collection("users").document(uid).collection("locked_apps").document(docId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertDeviceHeartbeat(
        userId: String,
        deviceId: String,
        deviceName: String,
        appVersion: String,
        shieldActive: Boolean
    ): Result<Unit> {
        val docPath = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            val safeName = deviceName.trim().ifBlank { "Android Device" }.take(100)
            val safeVersion = appVersion.trim().ifBlank { "1.0" }.take(40)
            val nowMs = System.currentTimeMillis()
            val docRef = db.collection("users").document(uid).collection("devices").document(deviceId)
            val existingSnap = docRef.get().await()

            val updateFields = mapOf<String, Any>(
                "deviceName" to safeName,
                "appVersion" to safeVersion,
                "shieldActive" to shieldActive,
                "lastSeenMs" to nowMs,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (existingSnap.exists()) {
                docRef.update(updateFields).await()
            } else {
                val createFields = HashMap<String, Any>(updateFields).apply {
                    put("userId", uid)
                    put("platform", DevicePlatform.ANDROID.name)
                    put("createdAt", FieldValue.serverTimestamp())
                }
                try {
                    docRef.set(createFields).await()
                } catch (e: FirebaseFirestoreException) {
                    if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                        docRef.update(updateFields).await()
                    } else {
                        throw e
                    }
                }
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun removeWhatsAppFromCloud(userId: String): Result<Int> {
        return try {
            val uid = requireUserId(userId)
            var deletedCount = 0
            val appsSnap = db.collection("users").document(uid).collection("locked_apps").get().await()
            for (doc in appsSnap.documents) {
                val appId = doc.getString("appIdentifier").orEmpty()
                val appName = doc.getString("appName").orEmpty()
                if (appId.contains("whatsapp", ignoreCase = true) ||
                    appName.contains("whatsapp", ignoreCase = true)
                ) {
                    doc.reference.delete().await()
                    deletedCount++
                }
            }
            val rulesSnap = db.collection("users").document(uid).collection("web_rules").get().await()
            for (doc in rulesSnap.documents) {
                val pattern = doc.getString("pattern").orEmpty()
                if (pattern.contains("whatsapp", ignoreCase = true)) {
                    doc.reference.delete().await()
                    deletedCount++
                }
            }
            Result.success(deletedCount)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun removeDevice(userId: String, deviceId: String): Result<Unit> {
        val docPath = "users/$userId/devices/$deviceId"
        return try {
            val uid = requireUserId(userId)
            require(deviceId.isNotBlank()) { "Device ID cannot be blank" }
            db.collection("users").document(uid).collection("devices").document(deviceId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordCloudEvent(
        userId: String,
        deviceName: String,
        eventType: GuardEventType,
        title: String,
        detail: String,
        timestampMs: Long
    ): Result<Unit> {
        val safeTitle = title.trim().ifBlank { eventType.name }.take(120)
        val safeDetail = detail.trim().take(300)
        val safeDevice = deviceName.trim().ifBlank { "Android Device" }.take(100)
        val docId = CloudDocIds.eventId(DevicePlatform.ANDROID, timestampMs, safeTitle)
        val docPath = "users/$userId/events/$docId"
        return try {
            val uid = requireUserId(userId)
            db.collection("users").document(uid).collection("events").document(docId)
                .set(
                    mapOf(
                        "userId" to uid,
                        "platform" to DevicePlatform.ANDROID.name,
                        "deviceName" to safeDevice,
                        "eventType" to eventType.name,
                        "title" to safeTitle,
                        "detail" to safeDetail,
                        "timestampMs" to timestampMs.coerceAtLeast(0L),
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    private fun buildProfileMutableMap(
        displayName: String,
        email: String?,
        photoUrl: String?,
        settings: GuardSettingsState,
        deviceName: String
    ): Map<String, Any> {
        val raw = mapOf<String, Any?>(
            "displayName" to displayName.trim().take(120),
            "email" to email?.trim()?.take(200)?.takeIf { it.isNotEmpty() },
            "photoUrl" to photoUrl?.trim()?.take(500)?.takeIf { it.isNotEmpty() },
            "shieldEnabled" to settings.shieldEnabled,
            "blockYoutubeShorts" to settings.blockYoutubeShorts,
            "blockFacebookReels" to settings.blockFacebookReels,
            "blockInstagramReels" to settings.blockInstagramReels,
            "blockTiktok" to settings.blockTiktok,
            "blockSnapchatSpotlight" to settings.blockSnapchatSpotlight,
            "blockSemiNudeContent" to settings.blockSemiNudeContent,
            "blockNudeContent" to settings.blockNudeContent,
            "visualShieldMode" to settings.visualShieldMode.name,
            "visualSensitivity" to settings.visualSensitivity.name,
            "parentEmergencyEmail" to settings.parentEmergencyEmail.trim().take(200),
            "parentEmergencyEmailLocked" to settings.parentEmergencyEmailLocked,
            "emergencyUnlockCodeHash" to settings.emergencyUnlockCodeHash.trim().take(128),
            "emergencyUnlockSalt" to settings.emergencyUnlockSalt.trim().take(64),
            "emergencyUnlockExpiresAtMs" to settings.emergencyUnlockExpiresAtMs.coerceAtLeast(0L),
            "emergencyUnlockAttempts" to settings.emergencyUnlockAttempts.coerceIn(0, 20),
            "strictModeActive" to settings.strictModeActive,
            "masterLockUntilMs" to settings.masterLockUntilMs.coerceAtLeast(0L),
            "calmModeActive" to settings.calmModeActive,
            "calmModeUntilMs" to settings.calmModeUntilMs.coerceAtLeast(0L),
            "calmPreventExit" to settings.calmPreventExit,
            "scheduleEnabled" to settings.scheduleEnabled,
            "scheduleStartMinutes" to settings.scheduleStartMinutes.coerceIn(0, 1439),
            "scheduleEndMinutes" to settings.scheduleEndMinutes.coerceIn(0, 1439),
            "scheduleDaysMask" to settings.scheduleDaysMask.coerceIn(1, 127),
            "scheduleTimeZoneId" to settings.scheduleTimeZoneId.trim().ifBlank { java.util.TimeZone.getDefault().id }.take(64),
            "scheduleBlockOnlyDuringWindow" to settings.scheduleBlockOnlyDuringWindow,
            "dnsFilterProfile" to settings.dnsFilterProfile.name,
            "warningThreshold" to settings.warningThreshold.coerceIn(1, 20),
            "lockdownDurationMinutes" to settings.lockdownDurationMinutes.coerceIn(1, 120),
            "streakStartMs" to settings.streakStartMs.coerceAtLeast(0L),
            "bestStreakDays" to settings.bestStreakDays.coerceIn(0, 36500),
            "totalBlocksCount" to settings.totalBlocksCount.coerceAtLeast(0),
            "accountabilityPartnerName" to settings.accountabilityPartnerName.trim().take(100)
                .takeIf { it.isNotEmpty() },
            "accountabilityPartnerContact" to settings.accountabilityPartnerContact.trim().take(120)
                .takeIf { it.isNotEmpty() },
            "lastSyncedDeviceName" to deviceName.trim().ifBlank { "Android Device" }.take(100),
            "lastSyncedPlatform" to DevicePlatform.ANDROID.name,
            "updatedAt" to FieldValue.serverTimestamp()
        )
        @Suppress("UNCHECKED_CAST")
        return raw.filterValues { it != null } as Map<String, Any>
    }

    private fun logStreamErrorIfAuthenticated(
        error: Throwable,
        operationType: OperationType,
        path: String,
        expectedUid: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) {
            throw error
        }
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }
}
