package com.example.ui

import com.example.data.local.DailyHistoryEntity
import com.example.data.local.EnergyPeriodEntity
import com.example.data.local.PeriodGranularity
import com.example.data.local.SolarReadingEntity
import com.example.data.preferences.InsightsDateRange
import com.example.data.preferences.SolarCredentials
import com.example.data.remote.TuyaRealtimeMetrics
import com.example.data.repository.HistoryBackfillProgress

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

data class WallboxSnapshot(
  val energyTodayKwh: Double = 0.0,
  val chargesToday: Int = 0,
  val hoursToday: Double = 0.0,
  val energyMonthKwh: Double = 0.0,
  val chargesMonth: Int = 0,
  val hoursMonth: Double = 0.0,
  val isConfigured: Boolean = false,
  val isAvailable: Boolean = false,
  val errorMessage: String? = null,
)

data class TuyaMeterSnapshot(
  val realtime: TuyaRealtimeMetrics? = null,
  val importTodayKwh: Double = 0.0,
  val exportTodayKwh: Double = 0.0,
  val importMonthKwh: Double = 0.0,
  val exportMonthKwh: Double = 0.0,
  val isConfigured: Boolean = false,
  val isAvailable: Boolean = false,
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
  val livoltek: WallboxSnapshot = WallboxSnapshot(),
  val tuya: TuyaMeterSnapshot = TuyaMeterSnapshot(),
  val solarMonthTotalKwh: Double = 0.0,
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
  val historyBackfillProgress: HistoryBackfillProgress = HistoryBackfillProgress(),
  val lastHistoryBackfillMillis: Long = 0L,
  val isInitialBackfillCompleted: Boolean = false,
  val insightsDateRange: InsightsDateRange = InsightsDateRange(),
) {
  val hasTuyaTodayData: Boolean
    get() {
      val todayIso = currentLocalDateIso()
      return tuya.importTodayKwh > 0.0001 ||
        tuya.exportTodayKwh > 0.0001 ||
        dailyPeriods.any { it.dateIso == todayIso && it.tuyaAvailable }
    }

  val houseConsumptionTodayKwh: Double
    get() = (totalEnergyTodayKwh + tuya.importTodayKwh - tuya.exportTodayKwh).coerceAtLeast(0.0)

  val selfConsumptionTodayPct: Int?
    get() {
      if (!hasTuyaTodayData || totalEnergyTodayKwh <= 0.01) return null
      val selfUsed = (totalEnergyTodayKwh - tuya.exportTodayKwh).coerceIn(0.0, totalEnergyTodayKwh)
      return ((selfUsed / totalEnergyTodayKwh) * 100.0).toInt().coerceIn(0, 100)
    }

  private val currentMonthTuyaDays: List<EnergyPeriodEntity>
    get() {
      val todayIso = currentLocalDateIso()
      val monthPrefix = "${todayIso.take(7)}-"
      return dailyPeriods.filter { day ->
        day.dateIso.startsWith(monthPrefix) &&
          day.dateIso <= todayIso &&
          (day.tuyaAvailable || day.tuyaImportKwh > 0.0001 || day.tuyaExportKwh > 0.0001)
      }
    }

  val houseConsumptionMonthDayCount: Int
    get() = currentMonthTuyaDays.size

  val hasTuyaMonthData: Boolean
    get() =
      currentMonthTuyaDays.isNotEmpty() ||
        tuya.importMonthKwh > 0.0001 ||
        tuya.exportMonthKwh > 0.0001

  val houseConsumptionMonthKwh: Double
    get() {
      val matched = currentMonthTuyaDays
      return if (matched.isNotEmpty()) {
        matched.sumOf { (it.totalKwh + it.tuyaImportKwh - it.tuyaExportKwh).coerceAtLeast(0.0) }
      } else {
        (solarMonthTotalKwh + tuya.importMonthKwh - tuya.exportMonthKwh).coerceAtLeast(0.0)
      }
    }

  val selfConsumptionMonthPct: Int?
    get() {
      val matched = currentMonthTuyaDays
      val solar = if (matched.isNotEmpty()) matched.sumOf { it.totalKwh } else solarMonthTotalKwh
      val export = if (matched.isNotEmpty()) matched.sumOf { it.tuyaExportKwh } else tuya.exportMonthKwh
      if (!hasTuyaMonthData || solar <= 0.01) return null
      val selfUsed = (solar - export).coerceIn(0.0, solar)
      return ((selfUsed / solar) * 100.0).toInt().coerceIn(0, 100)
    }

  val netBalanceTodayKwh: Double
    get() = totalEnergyTodayKwh - livoltek.energyTodayKwh

  val netBalanceMonthKwh: Double
    get() = solarMonthTotalKwh - livoltek.energyMonthKwh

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
          val todayIso = currentLocalDateIso()
          val prefix = if (selectedMonthIso.isNotBlank()) "$selectedMonthIso-" else ""
          val filtered =
            if (prefix.isNotEmpty()) dailyPeriods.filter { it.dateIso.startsWith(prefix) }
            else dailyPeriods
          filtered.filter { it.dateIso <= todayIso }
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

private fun currentLocalDateIso(): String =
  java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
