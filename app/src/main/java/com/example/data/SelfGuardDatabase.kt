package com.example.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import kotlinx.coroutines.flow.Flow

class GuardTypeConverters {
    @TypeConverter
    fun fromWebRuleType(value: WebRuleType): String = value.name

    @TypeConverter
    fun toWebRuleType(value: String): WebRuleType =
        runCatching { WebRuleType.valueOf(value) }.getOrDefault(WebRuleType.DOMAIN)

    @TypeConverter
    fun fromGuardEventType(value: GuardEventType): String = value.name

    @TypeConverter
    fun toGuardEventType(value: String): GuardEventType =
        runCatching { GuardEventType.valueOf(value) }.getOrDefault(GuardEventType.APP_BLOCKED)

    @TypeConverter
    fun fromPendingActionType(value: PendingActionType): String = value.name

    @TypeConverter
    fun toPendingActionType(value: String): PendingActionType =
        runCatching { PendingActionType.valueOf(value) }.getOrDefault(PendingActionType.UNLOCK_APP)
}

@Dao
interface LockedAppDao {
    @Query("SELECT * FROM locked_apps ORDER BY isLocked DESC, lockedUntilMs DESC, appName ASC")
    fun observeAll(): Flow<List<LockedAppEntity>>

    @Query("SELECT * FROM locked_apps")
    suspend fun getAllOnce(): List<LockedAppEntity>

    @Query("SELECT * FROM locked_apps WHERE packageName = :packageName LIMIT 1")
    suspend fun getByPackage(packageName: String): LockedAppEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: LockedAppEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(entities: List<LockedAppEntity>)

    @Query("DELETE FROM locked_apps WHERE packageName = :packageName")
    suspend fun deleteByPackage(packageName: String)

    @Query("UPDATE locked_apps SET attemptCount = attemptCount + 1, lastTriggeredMs = :timestampMs WHERE packageName = :packageName")
    suspend fun incrementAttempt(packageName: String, timestampMs: Long)
}

@Dao
interface BlockedWebRuleDao {
    @Query("SELECT * FROM blocked_web_rules ORDER BY isEnabled DESC, createdAtMs DESC")
    fun observeAll(): Flow<List<BlockedWebRuleEntity>>

    @Query("SELECT * FROM blocked_web_rules")
    suspend fun getAllOnce(): List<BlockedWebRuleEntity>

    @Query("SELECT * FROM blocked_web_rules WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): BlockedWebRuleEntity?

    @Query("SELECT COUNT(*) FROM blocked_web_rules")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: BlockedWebRuleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(rules: List<BlockedWebRuleEntity>)

    @Query("DELETE FROM blocked_web_rules WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM blocked_web_rules WHERE pattern = :pattern AND ruleType = :ruleType")
    suspend fun deleteByPatternAndType(pattern: String, ruleType: WebRuleType)
}

@Dao
interface PendingChangeDao {
    @Query("SELECT * FROM pending_changes ORDER BY readyAtMs ASC")
    fun observeAll(): Flow<List<PendingChangeEntity>>

    @Query("SELECT * FROM pending_changes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PendingChangeEntity?

    @Query("SELECT * FROM pending_changes WHERE notified = 0 AND readyAtMs <= :nowMs")
    suspend fun getDueUnnotified(nowMs: Long): List<PendingChangeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PendingChangeEntity)

    @Query("UPDATE pending_changes SET notified = 1 WHERE id = :id")
    suspend fun markNotified(id: String)

    @Query("DELETE FROM pending_changes WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface GuardEventDao {
    @Query("SELECT * FROM guard_events ORDER BY timestampMs DESC LIMIT 1000")
    fun observeRecent(): Flow<List<GuardEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(event: GuardEventEntity)

    @Query("DELETE FROM guard_events")
    suspend fun clearAll()
}

@Database(
    entities = [
        LockedAppEntity::class,
        BlockedWebRuleEntity::class,
        PendingChangeEntity::class,
        GuardEventEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(GuardTypeConverters::class)
abstract class SelfGuardDatabase : RoomDatabase() {
    abstract fun lockedAppDao(): LockedAppDao
    abstract fun blockedWebRuleDao(): BlockedWebRuleDao
    abstract fun pendingChangeDao(): PendingChangeDao
    abstract fun guardEventDao(): GuardEventDao
}
