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
  val livoltekKwh: Double = 0.0,
  val livoltekCharges: Int = 0,
  val tuyaImportKwh: Double = 0.0,
  val tuyaExportKwh: Double = 0.0,
) {
  val netBalanceKwh: Double
    get() = totalKwh - livoltekKwh
}
