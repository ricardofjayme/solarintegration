package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "daily_history")
data class DailyHistoryEntity(
  @PrimaryKey val date: String,
  val hoymilesKwh: Double,
  val hyxiKwh: Double,
  val totalKwh: Double,
  val updatedAt: Long,
)
