package com.example.ui

import com.example.data.local.DailyHistoryEntity
import com.example.data.local.EnergyPeriodEntity
import com.example.data.local.PeriodGranularity
import com.example.data.local.SolarReadingEntity
import com.example.data.preferences.InsightsDateRange
import com.example.data.preferences.SolarCredentials

sealed interface SyncStatus {
  data object Idle : SyncStatus

  data object Loading : SyncStatus

  data class Online(val lastUpdatedMillis: Long) : SyncStatus

  data class PartialOrOfflineError(
    val message: String,
    val hasCachedData: Boolean,
    val diagnosticDetails: String? = null,
  ) : SyncStatus

  data object NotConfigured : SyncStatus
}

data class PlantSnapshot(
  val powerW: Double = 0.0,
  val energyTodayKwh: Double = 0.0,
  val isConfigured: Boolean = false,
  val isAvailable: Boolean = false,
  val statusLabel: String? = null,
  val errorMessage: String? = null,
)

data class IntradayPowerPoint(
  val timeLabel: String,
  val minuteOfDay: Int,
  val hoymilesPowerW: Double,
  val hyxiPowerW: Double,
) {
  val totalPowerW: Double get() = hoymilesPowerW + hyxiPowerW
}

data class IntradayPowerSeries(
  val dateIso: String = "",
  val points: List<IntradayPowerPoint> = emptyList(),
  val updatedAtMillis: Long = 0L,
)

data class SolarDashboardUiState(
  val isRefreshing: Boolean = false,
  val syncStatus: SyncStatus = SyncStatus.Idle,
  val credentials: SolarCredentials = SolarCredentials(),
  val hasBuildConfigSecrets: Boolean = false,
  val totalPowerW: Double = 0.0,
  val totalEnergyTodayKwh: Double = 0.0,
  val hoymiles: PlantSnapshot = PlantSnapshot(),
  val hyxi: PlantSnapshot = PlantSnapshot(),
  val latestReading: SolarReadingEntity? = null,
  val history: List<SolarReadingEntity> = emptyList(),
  val intradayPower: IntradayPowerSeries = IntradayPowerSeries(),
  val selectedPeriodGranularity: PeriodGranularity = PeriodGranularity.DAY,
  val selectedMonthIso: String = "",
  val selectedYearIso: String = "",
  val canSelectPreviousMonth: Boolean = true,
  val canSelectNextMonth: Boolean = false,
  val canSelectPreviousYear: Boolean = true,
  val canSelectNextYear: Boolean = false,
  val dailyHistory: List<DailyHistoryEntity> = emptyList(),
  val dailyPeriods: List<EnergyPeriodEntity> = emptyList(),
  val monthlyPeriods: List<EnergyPeriodEntity> = emptyList(),
  val yearlyPeriods: List<EnergyPeriodEntity> = emptyList(),
  val isSyncingHistory: Boolean = false,
  val historySyncMessage: String? = null,
  val historySyncDiagnostic: String? = null,
  val lastHistoryBackfillMillis: Long = 0L,
  val isInitialBackfillCompleted: Boolean = false,
  val insightsDateRange: InsightsDateRange = InsightsDateRange(),
) {
  val activeItemsGranularity: PeriodGranularity
    get() =
      when (selectedPeriodGranularity) {
        PeriodGranularity.DAY,
        PeriodGranularity.MONTH -> PeriodGranularity.DAY
        PeriodGranularity.YEAR -> PeriodGranularity.MONTH
      }

  val activePeriods: List<EnergyPeriodEntity>
    get() =
      when (selectedPeriodGranularity) {
        PeriodGranularity.DAY,
        PeriodGranularity.MONTH -> {
          val prefix = if (selectedMonthIso.isNotBlank()) "$selectedMonthIso-" else ""
          if (prefix.isNotEmpty()) dailyPeriods.filter { it.dateIso.startsWith(prefix) }
          else dailyPeriods
        }
        PeriodGranularity.YEAR -> {
          val year = selectedYearIso.take(4)
          if (year.length == 4) {
            val byMonth =
              monthlyPeriods
                .filter { it.dateIso.startsWith("$year-") }
                .associateBy { it.dateIso }
            (12 downTo 1).map { m ->
              val monthIso = "$year-${m.toString().padStart(2, '0')}"
              byMonth[monthIso]
                ?: EnergyPeriodEntity(
                  periodKey = EnergyPeriodEntity.buildKey(PeriodGranularity.MONTH, monthIso),
                  granularity = PeriodGranularity.MONTH.storageKey,
                  dateIso = monthIso,
                  hoymilesKwh = 0.0,
                  hyxiKwh = 0.0,
                  totalKwh = 0.0,
                  hoymilesAvailable = false,
                  hyxiAvailable = false,
                  updatedAtMillis = 0L,
                )
            }
          } else {
            monthlyPeriods
          }
        }
      }

  val activeCloudTotalOverrideKwh: Double?
    get() =
      when (selectedPeriodGranularity) {
        PeriodGranularity.DAY,
        PeriodGranularity.MONTH ->
          monthlyPeriods.firstOrNull { it.dateIso == selectedMonthIso }?.totalKwh
        PeriodGranularity.YEAR ->
          yearlyPeriods.firstOrNull { it.dateIso == selectedYearIso }?.totalKwh
      }
}
