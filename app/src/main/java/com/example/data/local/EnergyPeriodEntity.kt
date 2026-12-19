package com.example.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class PeriodGranularity(val storageKey: String, val labelPt: String) {
  DAY("DAY", "Diário"),
  MONTH("MONTH", "Mensal"),
  YEAR("YEAR", "Anual"),
}

@Entity(tableName = "energy_periods")
data class EnergyPeriodEntity(
  @PrimaryKey val periodKey: String,
  val granularity: String,
  val dateIso: String,
  val hoymilesKwh: Double,
  val hyxiKwh: Double,
  val totalKwh: Double,
  val hoymilesAvailable: Boolean,
  val hyxiAvailable: Boolean,
  val updatedAtMillis: Long,
  val livoltekKwh: Double = 0.0,
  val livoltekCharges: Int = 0,
  val livoltekAvailable: Boolean = false,
  val tuyaImportKwh: Double = 0.0,
  val tuyaExportKwh: Double = 0.0,
  val tuyaAvailable: Boolean = false,
) {
  val netBalanceKwh: Double
    get() = totalKwh - livoltekKwh

  companion object {
    fun buildKey(granularity: PeriodGranularity, dateIso: String): String =
      "${granularity.storageKey}:$dateIso"
  }
}
