package com.hyper.flow.data

import android.content.Context
import androidx.room.*
import java.util.UUID
import com.hyper.flow.device.Severity

object SyncStatus {
    const val SYNCED = 0
    const val PENDING = 1
}

@Entity(tableName = "users", indices = [Index(value = ["email"], unique = true)])
data class UserEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val name: String,
    val email: String,
    val passwordHash: String,
    val salt: String,
    val createdAt: Long,
    val updatedAt: Long,
    val syncStatus: Int = SyncStatus.PENDING
)

@Dao
interface UserDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(user: UserEntity)

    @Query("SELECT * FROM users WHERE email = :email LIMIT 1")
    suspend fun findByEmail(email: String): UserEntity?

    @Query("SELECT * FROM users WHERE id = :id LIMIT 1")
    suspend fun findById(id: String): UserEntity?

    @Query("SELECT * FROM users WHERE syncStatus = 1")
    suspend fun pending(): List<UserEntity>

    @Query("UPDATE users SET syncStatus = 0 WHERE id IN (:ids)")
    suspend fun markSynced(ids: List<String>)
}

@Entity(tableName = "level_samples", indices = [Index("timestamp")])
data class LevelSampleEntity(@PrimaryKey val id: String = UUID.randomUUID().toString(), val timestamp: Long, val levelPct: Float, val simulated: Boolean, val updatedAt: Long = System.currentTimeMillis(), val syncStatus: Int = SyncStatus.PENDING)

@Entity(tableName = "device_events", indices = [Index("timestamp")])
data class DeviceEventEntity(@PrimaryKey val id: String = UUID.randomUUID().toString(), val timestamp: Long, val title: String, val code: String, val severity: String, val simulated: Boolean = true, val updatedAt: Long = System.currentTimeMillis(), val syncStatus: Int = SyncStatus.PENDING)

@Entity(tableName = "alerts", indices = [Index("timestamp"), Index("isRead")])
data class AlertEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val eventType: String,
    val title: String,
    val description: String,
    val timestamp: Long,
    val severity: String,
    val simulated: Boolean = true,
    val isRead: Boolean = false,
    val resolved: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
    val syncStatus: Int = SyncStatus.PENDING
)

@Dao interface HistoryDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addSample(sample: LevelSampleEntity)
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun addEvents(events: List<DeviceEventEntity>)
    @Query("SELECT * FROM level_samples WHERE timestamp >= :from ORDER BY timestamp") fun samplesSince(from: Long): kotlinx.coroutines.flow.Flow<List<LevelSampleEntity>>
    @Query("SELECT * FROM device_events WHERE timestamp >= :from ORDER BY timestamp DESC") fun eventsSince(from: Long): kotlinx.coroutines.flow.Flow<List<DeviceEventEntity>>
    @Query("DELETE FROM level_samples WHERE timestamp < :before") suspend fun deleteOldSamples(before: Long)
    @Query("DELETE FROM device_events WHERE timestamp < :before") suspend fun deleteOldEvents(before: Long)
    @Query("SELECT COUNT(*) FROM level_samples") suspend fun sampleCount(): Int
    @Query("DELETE FROM level_samples WHERE timestamp < :before AND id NOT IN (SELECT id FROM level_samples WHERE timestamp < :before GROUP BY (timestamp / 300000))") suspend fun downsampleOldSamples(before: Long)
}

@Dao interface AlertDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(alert: AlertEntity)
    @Query("SELECT * FROM alerts WHERE timestamp >= :from ORDER BY timestamp DESC") fun allSince(from: Long): kotlinx.coroutines.flow.Flow<List<AlertEntity>>
    @Query("SELECT COUNT(*) FROM alerts WHERE isRead = 0") fun unreadCount(): kotlinx.coroutines.flow.Flow<Int>
    @Query("UPDATE alerts SET isRead = 1 WHERE id = :id") suspend fun markRead(id: String)
    @Query("UPDATE alerts SET isRead = 1") suspend fun markAllRead()
    @Query("UPDATE alerts SET resolved = 1 WHERE eventType IN (:eventTypes) AND resolved = 0") suspend fun markResolved(eventTypes: List<String>)
    @Query("DELETE FROM alerts WHERE resolved = 1") suspend fun clearResolved()
    @Query("DELETE FROM alerts WHERE timestamp < :before") suspend fun deleteOlderThan(before: Long)
}

@Database(entities = [UserEntity::class, LevelSampleEntity::class, DeviceEventEntity::class, AlertEntity::class], version = 3, exportSchema = true)
abstract class HyperFlowDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun historyDao(): HistoryDao
    abstract fun alertDao(): AlertDao

    companion object {
        @Volatile private var instance: HyperFlowDatabase? = null

        fun get(context: Context): HyperFlowDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(
                context.applicationContext, HyperFlowDatabase::class.java, "hyperflow.db"
            ).addMigrations(MIGRATION_1_2, MIGRATION_2_3).build().also { instance = it }
        }

        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS level_samples (id TEXT NOT NULL PRIMARY KEY, timestamp INTEGER NOT NULL, levelPct REAL NOT NULL, simulated INTEGER NOT NULL, updatedAt INTEGER NOT NULL, syncStatus INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_level_samples_timestamp ON level_samples(timestamp)")
                db.execSQL("CREATE TABLE IF NOT EXISTS device_events (id TEXT NOT NULL PRIMARY KEY, timestamp INTEGER NOT NULL, title TEXT NOT NULL, code TEXT NOT NULL, severity TEXT NOT NULL, simulated INTEGER NOT NULL, updatedAt INTEGER NOT NULL, syncStatus INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_device_events_timestamp ON device_events(timestamp)")
            }
        }
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS alerts (id TEXT NOT NULL PRIMARY KEY, eventType TEXT NOT NULL, title TEXT NOT NULL, description TEXT NOT NULL, timestamp INTEGER NOT NULL, severity TEXT NOT NULL, simulated INTEGER NOT NULL, isRead INTEGER NOT NULL, resolved INTEGER NOT NULL, updatedAt INTEGER NOT NULL, syncStatus INTEGER NOT NULL)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_alerts_timestamp ON alerts(timestamp)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_alerts_isRead ON alerts(isRead)")
            }
        }
    }
}
