package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface EnergyPeriodDao {
  @Query("SELECT * FROM energy_periods WHERE granularity = :granularity ORDER BY dateIso DESC")
  fun observePeriodsByGranularity(granularity: String): Flow<List<EnergyPeriodEntity>>

  @Query("SELECT * FROM energy_periods WHERE periodKey = :periodKey LIMIT 1")
  suspend fun getByKey(periodKey: String): EnergyPeriodEntity?

  @Query(
    "SELECT * FROM energy_periods WHERE granularity = :granularity AND dateIso LIKE :prefix || '%'"
  )
  suspend fun getByGranularityAndPrefix(
    granularity: String,
    prefix: String,
  ): List<EnergyPeriodEntity>

  @Query("SELECT COUNT(*) FROM energy_periods")
  suspend fun countAll(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(period: EnergyPeriodEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertAll(periods: List<EnergyPeriodEntity>)

  @Query("DELETE FROM energy_periods")
  suspend fun clearAll()
}
