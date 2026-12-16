package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "solar_readings")
data class SolarReadingEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val timestampMillis: Long,
  val hoymilesPowerW: Double,
  val hoymilesEnergyTodayKwh: Double,
  val hyxiPowerW: Double,
  val hyxiEnergyTodayKwh: Double,
  val totalPowerW: Double,
  val totalEnergyTodayKwh: Double,
  val hoymilesSuccess: Boolean,
  val hyxiSuccess: Boolean,
)
