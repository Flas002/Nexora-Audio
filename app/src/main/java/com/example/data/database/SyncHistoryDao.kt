package com.example.data.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SyncHistoryDao {
    @Query("SELECT * FROM sync_history ORDER BY timestampMs DESC")
    fun observeAll(): Flow<List<SyncHistoryEntity>>

    @Query("SELECT * FROM sync_history WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): SyncHistoryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: SyncHistoryEntity): Long

    @Query("UPDATE sync_history SET userFineTuneDelayMs = :delayMs WHERE id = :id")
    suspend fun updateFineTuneDelay(id: Long, delayMs: Long)

    @Query("DELETE FROM sync_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM sync_history")
    suspend fun clearAll()
}
