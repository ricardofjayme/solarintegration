package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SolarReadingDao {
  @Query("SELECT * FROM solar_readings ORDER BY timestampMillis DESC")
  fun getAllReadings(): Flow<List<SolarReadingEntity>>

  @Query("SELECT * FROM solar_readings ORDER BY timestampMillis DESC LIMIT 1")
  fun getLatestReading(): Flow<SolarReadingEntity?>

  @Query("SELECT * FROM solar_readings ORDER BY timestampMillis DESC LIMIT :limit")
  fun getRecentReadings(limit: Int): Flow<List<SolarReadingEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertReading(reading: SolarReadingEntity)

  @Query("DELETE FROM solar_readings")
  suspend fun clearAll()
}
