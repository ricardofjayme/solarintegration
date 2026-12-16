package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DailyHistoryDao {
  @Query("SELECT * FROM daily_history ORDER BY date DESC")
  fun observeAll(): Flow<List<DailyHistoryEntity>>

  @Query("SELECT * FROM daily_history ORDER BY date DESC")
  suspend fun getAll(): List<DailyHistoryEntity>

  @Query("SELECT * FROM daily_history WHERE date = :date LIMIT 1")
  suspend fun getByDate(date: String): DailyHistoryEntity?

  @Query("SELECT * FROM daily_history WHERE date LIKE :monthPrefix || '%' ORDER BY date DESC")
  suspend fun getByMonthPrefix(monthPrefix: String): List<DailyHistoryEntity>

  @Query("SELECT COUNT(*) FROM daily_history")
  suspend fun countAll(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(item: DailyHistoryEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAll(items: List<DailyHistoryEntity>)

  @Query("DELETE FROM daily_history")
  suspend fun clearAll()
}
