package com.pulse.collector

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase

@Entity(tableName = "observations")
data class ObservationEntity(@PrimaryKey val id: String, val type: String, val startTime: String, val endTime: String?, val value: Double, val unit: String, val source: String, val synced: Boolean = false)

@Dao
interface ObservationDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertAll(rows: List<ObservationEntity>): List<Long>
    @Query("SELECT * FROM observations WHERE synced = 0 ORDER BY startTime LIMIT :limit") suspend fun pending(limit: Int = 100): List<ObservationEntity>
    @Query("UPDATE observations SET synced = 1 WHERE id IN (:ids)") suspend fun markSynced(ids: List<String>)
    @Query("SELECT COUNT(*) FROM observations WHERE synced = 0") suspend fun pendingCount(): Int
}

@Database(entities = [ObservationEntity::class], version = 1, exportSchema = true)
abstract class PulseDatabase : RoomDatabase() {
    abstract fun observations(): ObservationDao
    companion object {
        @Volatile private var instance: PulseDatabase? = null
        fun get(context: Context): PulseDatabase = instance ?: synchronized(this) { instance ?: Room.databaseBuilder(context.applicationContext, PulseDatabase::class.java, "pulse-local.db").build().also { instance = it } }
    }
}
