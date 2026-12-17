package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.DailyHistoryEntity
import com.example.data.local.EnergyPeriodEntity
import com.example.data.local.PeriodGranularity
import com.example.data.local.SolarReadingEntity
import com.example.data.preferences.InsightsDateRange
import com.example.data.preferences.SolarCredentials
import com.example.data.repository.PlantFetchOutcome
import com.example.data.repository.SolarRepository
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SolarViewModel(private val repository: SolarRepository) : ViewModel() {

  private fun currentMonthIso(): String =
    SimpleDateFormat("yyyy-MM", Locale.US).format(Date())

  private fun currentYearIso(): String =
    SimpleDateFormat("yyyy", Locale.US).format(Date())

  private val isRefreshingFlow = MutableStateFlow(false)
  private val lastHoymilesOutcome = MutableStateFlow<PlantFetchOutcome?>(null)
  private val lastHyxiOutcome = MutableStateFlow<PlantFetchOutcome?>(null)
  private val selectedPeriodGranularityFlow = MutableStateFlow(PeriodGranularity.DAY)
  private val selectedMonthIsoFlow = MutableStateFlow(currentMonthIso())
  private val selectedYearIsoFlow = MutableStateFlow(currentYearIso())
  private val isSyncingHistoryFlow = MutableStateFlow(false)
  private val historySyncMessageFlow = MutableStateFlow<String?>(null)
  private val historySyncDiagnosticFlow = MutableStateFlow<String?>(null)

  private data class PeriodBundle(
    val granularity: PeriodGranularity,
    val selectedMonthIso: String,
    val selectedYearIso: String,
    val dailyHistory: List<DailyHistoryEntity>,
    val daily: List<EnergyPeriodEntity>,
    val monthly: List<EnergyPeriodEntity>,
    val yearly: List<EnergyPeriodEntity>,
    val isSyncing: Boolean,
    val syncMessage: String?,
    val syncDiagnostic: String?,
  )

  private val selectionFlow =
    combine(
      selectedPeriodGranularityFlow,
      selectedMonthIsoFlow,
      selectedYearIsoFlow,
    ) { g, m, y -> Triple(g, m, y) }

  private val syncInfoFlow =
    combine(
      isSyncingHistoryFlow,
      historySyncMessageFlow,
      historySyncDiagnosticFlow,
    ) { syncing, msg, diag -> Triple(syncing, msg, diag) }

  private val periodBundleFlow: Flow<PeriodBundle> =
    combine(
      selectionFlow,
      repository.dailyHistory,
      repository.dailyPeriods,
      combine(repository.monthlyPeriods, repository.yearlyPeriods) { m, y -> m to y },
      syncInfoFlow,
    ) { sel, dailyHistory, daily, monthYearPair, syncInfo ->
      PeriodBundle(
        granularity = sel.first,
        selectedMonthIso = sel.second,
        selectedYearIso = sel.third,
        dailyHistory = dailyHistory,
        daily = daily,
        monthly = monthYearPair.first,
        yearly = monthYearPair.second,
        isSyncing = syncInfo.first,
        syncMessage = syncInfo.second,
        syncDiagnostic = syncInfo.third,
      )
    }

  private data class LiveBundle(
    val readings: List<SolarReadingEntity>,
    val credentials: SolarCredentials,
    val isRefreshing: Boolean,
    val hoymilesOutcome: PlantFetchOutcome?,
    val hyxiOutcome: PlantFetchOutcome?,
    val intradayPower: IntradayPowerSeries,
    val insightsDateRange: InsightsDateRange,
  )

  private val liveBundleFlow: Flow<LiveBundle> =
    combine(
      combine(
        repository.allReadings,
        repository.credentialsFlow,
        repository.intradayPowerSeries,
        repository.insightsDateRangeFlow,
      ) { readings, credentials, intraday, insightsRange ->
        listOf(readings, credentials, intraday, insightsRange)
      },
      isRefreshingFlow,
      lastHoymilesOutcome,
      lastHyxiOutcome,
    ) { base, isRefreshing, hoymilesOutcome, hyxiOutcome ->
      @Suppress("UNCHECKED_CAST")
      LiveBundle(
        readings = base[0] as List<SolarReadingEntity>,
        credentials = base[1] as SolarCredentials,
        isRefreshing = isRefreshing,
        hoymilesOutcome = hoymilesOutcome,
        hyxiOutcome = hyxiOutcome,
        intradayPower = base[2] as IntradayPowerSeries,
        insightsDateRange = base[3] as InsightsDateRange,
      )
    }

  val uiState: StateFlow<SolarDashboardUiState> =
    combine(liveBundleFlow, periodBundleFlow) { live, periods ->
        buildUiState(live = live, periods = periods)
      }
      .stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue =
          SolarDashboardUiState(
            credentials = repository.getCredentials(),
            insightsDateRange = repository.getInsightsDateRange(),
          ),
      )

  init {
    refreshIfConfigured()
  }

  fun refreshIfConfigured() {
    if (repository.getCredentials().hasAnyConfigured) {
      refresh()
    }
  }

  fun refresh() {
    if (isRefreshingFlow.value) return
    val credentials = repository.getCredentials()
    if (!credentials.hasAnyConfigured) {
      lastHoymilesOutcome.value = PlantFetchOutcome.NotConfigured
      lastHyxiOutcome.value = PlantFetchOutcome.NotConfigured
      return
    }

    viewModelScope.launch {
      isRefreshingFlow.value = true
      try {
        val outcome = repository.refreshAll()
        lastHoymilesOutcome.value = outcome.hoymiles
        lastHyxiOutcome.value = outcome.hyxi

        // Automatically backfill missed daily history from both APIs on first run, day change, or stale sync
        if (repository.shouldAutoBackfillDailyHistory() && !isSyncingHistoryFlow.value) {
          val includeHoymiles = outcome.hoymiles is PlantFetchOutcome.Success
          val includeHyxi = outcome.hyxi is PlantFetchOutcome.Success
          if (includeHoymiles || includeHyxi) {
            repository.markAutoBackfillAttempted()
            launchHistorySync(
              includeHoymiles = includeHoymiles,
              includeHyxi = includeHyxi,
            )
          }
        }
      } finally {
        isRefreshingFlow.value = false
      }
    }
  }

  private val sessionAutoSyncedPeriodKeys = mutableSetOf<String>()

  fun selectPeriodGranularity(granularity: PeriodGranularity) {
    val normalized =
      if (granularity == PeriodGranularity.MONTH) PeriodGranularity.DAY else granularity
    selectedPeriodGranularityFlow.value = normalized
    if (!repository.getCredentials().hasAnyConfigured || isSyncingHistoryFlow.value) return
    if (repository.isInitialBackfill2022Completed()) return

    when (normalized) {
      PeriodGranularity.DAY,
      PeriodGranularity.MONTH -> {
        val monthIso = selectedMonthIsoFlow.value
        val key = "D:$monthIso"
        val dayCount = uiState.value.dailyPeriods.count { it.dateIso.startsWith("$monthIso-") }
        if (dayCount <= 1 && sessionAutoSyncedPeriodKeys.add(key)) {
          viewModelScope.launch {
            launchHistorySync(targetMonthIso = monthIso, targetYearIso = monthIso.take(4))
          }
        }
      }
      PeriodGranularity.YEAR -> {
        val yearIso = selectedYearIsoFlow.value
        val key = "Y:$yearIso"
        val nonZeroMonths =
          uiState.value.monthlyPeriods.count {
            it.dateIso.startsWith("$yearIso-") && it.totalKwh > 0.0
          }
        if (nonZeroMonths <= 1 && sessionAutoSyncedPeriodKeys.add(key)) {
          viewModelScope.launch {
            launchHistorySync(targetMonthIso = null, targetYearIso = yearIso)
          }
        }
      }
    }
  }

  fun shiftSelectedMonth(deltaMonths: Int) {
    val parts = selectedMonthIsoFlow.value.split("-")
    val y = parts.getOrNull(0)?.toIntOrNull() ?: return
    val m = parts.getOrNull(1)?.toIntOrNull() ?: return
    val cal =
      Calendar.getInstance().apply {
        set(Calendar.YEAR, y)
        set(Calendar.MONTH, m - 1)
        set(Calendar.DAY_OF_MONTH, 1)
        add(Calendar.MONTH, deltaMonths)
      }
    val nextYm = SimpleDateFormat("yyyy-MM", Locale.US).format(cal.time)
    val nowYm = currentMonthIso()
    if (nextYm > nowYm || nextYm < MIN_MONTH_ISO) return
    selectedMonthIsoFlow.value = nextYm

    if (repository.getCredentials().hasAnyConfigured && !isSyncingHistoryFlow.value) {
      val hasDaysForMonth =
        uiState.value.dailyPeriods.any { it.dateIso.startsWith("$nextYm-") }
      if (!hasDaysForMonth && !repository.isInitialBackfill2022Completed()) {
        viewModelScope.launch {
          launchHistorySync(targetMonthIso = nextYm, targetYearIso = nextYm.take(4))
        }
      }
    }
  }

  fun shiftSelectedYear(deltaYears: Int) {
    val y = selectedYearIsoFlow.value.toIntOrNull() ?: return
    val nextYearInt = y + deltaYears
    if (nextYearInt < SolarRepository.INITIAL_BACKFILL_START_YEAR) return
    val nextYear = nextYearInt.toString().padStart(4, '0')
    val nowYear = currentYearIso()
    if (nextYear > nowYear) return
    selectedYearIsoFlow.value = nextYear

    if (
      repository.getCredentials().hasAnyConfigured &&
        !isSyncingHistoryFlow.value &&
        !repository.isInitialBackfill2022Completed()
    ) {
      viewModelScope.launch {
        launchHistorySync(targetMonthIso = null, targetYearIso = nextYear)
      }
    }
  }

  fun syncHistoricalPeriods() {
    if (isSyncingHistoryFlow.value) return
    viewModelScope.launch {
      launchHistorySync(targetMonthIso = null, targetYearIso = null)
    }
  }

  private suspend fun launchHistorySync(
    includeHoymiles: Boolean = true,
    includeHyxi: Boolean = true,
    targetMonthIso: String? = null,
    targetYearIso: String? = null,
  ) {
    isSyncingHistoryFlow.value = true
    try {
      val outcome =
        repository.syncHistoricalPeriods(
          includeHoymiles = includeHoymiles,
          includeHyxi = includeHyxi,
          targetMonthIso = targetMonthIso,
          targetYearIso = targetYearIso,
        )
      historySyncDiagnosticFlow.value = outcome.diagnosticDetails
      historySyncMessageFlow.value = outcome.statusMessage
    } finally {
      isSyncingHistoryFlow.value = false
    }
  }

  fun saveCredentials(credentials: SolarCredentials) {
    repository.saveCredentials(credentials)
    if (credentials.hasAnyConfigured) {
      refresh()
    }
  }

  fun loadFromBuildConfigSecrets() {
    val loaded = repository.loadFromBuildConfigSecrets()
    if (loaded.hasAnyConfigured) {
      refresh()
    }
  }

  fun saveInsightsDateRange(range: InsightsDateRange) {
    repository.saveInsightsDateRange(range)
  }

  fun clearHistory() {
    viewModelScope.launch {
      repository.clearHistory()
      sessionAutoSyncedPeriodKeys.clear()
      historySyncMessageFlow.value = null
      historySyncDiagnosticFlow.value = null
    }
  }

  private fun buildUiState(
    live: LiveBundle,
    periods: PeriodBundle,
  ): SolarDashboardUiState {
    val readings = live.readings
    val credentials = live.credentials
    val isRefreshing = live.isRefreshing
    val hoymilesOutcome = live.hoymilesOutcome
    val hyxiOutcome = live.hyxiOutcome

    val latest = readings.firstOrNull()

    val hoymilesSuccess = hoymilesOutcome as? PlantFetchOutcome.Success
    val hoymilesError = hoymilesOutcome as? PlantFetchOutcome.Error
    val hyxiSuccess = hyxiOutcome as? PlantFetchOutcome.Success
    val hyxiError = hyxiOutcome as? PlantFetchOutcome.Error

    val hPower = hoymilesSuccess?.powerW ?: latest?.hoymilesPowerW ?: 0.0
    val hEnergy = hoymilesSuccess?.energyTodayKwh ?: latest?.hoymilesEnergyTodayKwh ?: 0.0
    val xPower = hyxiSuccess?.powerW ?: latest?.hyxiPowerW ?: 0.0
    val xEnergy = hyxiSuccess?.energyTodayKwh ?: latest?.hyxiEnergyTodayKwh ?: 0.0

    val hoymilesSnapshot =
      PlantSnapshot(
        powerW = hPower,
        energyTodayKwh = hEnergy,
        isConfigured = credentials.isHoymilesConfigured,
        isAvailable = hoymilesSuccess != null || (latest?.hoymilesSuccess == true),
        statusLabel = hoymilesSuccess?.plantLabel ?: hoymilesSuccess?.sourceTimestamp,
        errorMessage = hoymilesError?.message,
      )

    val hyxiSnapshot =
      PlantSnapshot(
        powerW = xPower,
        energyTodayKwh = xEnergy,
        isConfigured = credentials.isHyxiConfigured,
        isAvailable = hyxiSuccess != null || (latest?.hyxiSuccess == true),
        statusLabel =
          hyxiSuccess?.plantLabel
            ?: if (credentials.isHyxiConfigured) "Portal Web HYXI" else null,
        errorMessage = hyxiError?.message,
      )

    val totalPower = latest?.totalPowerW ?: (hPower + xPower)
    val totalEnergy = latest?.totalEnergyTodayKwh ?: (hEnergy + xEnergy)

    val errors = listOfNotNull(hoymilesError?.message, hyxiError?.message)
    val diagnostics =
      listOfNotNull(hoymilesError?.diagnosticDetails, hyxiError?.diagnosticDetails)
        .joinToString("\n\n")
        .takeIf { it.isNotBlank() }
    val syncStatus =
      when {
        isRefreshing -> SyncStatus.Loading
        !credentials.hasAnyConfigured && latest == null -> SyncStatus.NotConfigured
        errors.isNotEmpty() ->
          SyncStatus.PartialOrOfflineError(
            message = errors.joinToString(" · "),
            hasCachedData = latest != null,
            diagnosticDetails = diagnostics,
          )
        latest != null -> SyncStatus.Online(latest.timestampMillis)
        !credentials.hasAnyConfigured -> SyncStatus.NotConfigured
        else -> SyncStatus.Idle
      }

    val effectiveDailyPeriods =
      if (periods.dailyHistory.isNotEmpty()) {
        periods.dailyHistory.map { day ->
          EnergyPeriodEntity(
            periodKey = EnergyPeriodEntity.buildKey(PeriodGranularity.DAY, day.date),
            granularity = PeriodGranularity.DAY.storageKey,
            dateIso = day.date,
            hoymilesKwh = day.hoymilesKwh,
            hyxiKwh = day.hyxiKwh,
            totalKwh = day.totalKwh,
            hoymilesAvailable = day.hoymilesKwh > 0.0,
            hyxiAvailable = day.hyxiKwh > 0.0,
            updatedAtMillis = day.updatedAt,
          )
        }
      } else {
        periods.daily
      }

    return SolarDashboardUiState(
      isRefreshing = isRefreshing,
      syncStatus = syncStatus,
      credentials = credentials,
      hasBuildConfigSecrets = repository.hasBuildConfigSecrets(),
      totalPowerW = totalPower,
      totalEnergyTodayKwh = totalEnergy,
      hoymiles = hoymilesSnapshot,
      hyxi = hyxiSnapshot,
      latestReading = latest,
      history = readings,
      intradayPower = live.intradayPower,
      selectedPeriodGranularity = periods.granularity,
      selectedMonthIso = periods.selectedMonthIso,
      selectedYearIso = periods.selectedYearIso,
      canSelectPreviousMonth = periods.selectedMonthIso > MIN_MONTH_ISO,
      canSelectNextMonth = periods.selectedMonthIso < currentMonthIso(),
      canSelectPreviousYear =
        (periods.selectedYearIso.toIntOrNull() ?: SolarRepository.INITIAL_BACKFILL_START_YEAR) >
          SolarRepository.INITIAL_BACKFILL_START_YEAR,
      canSelectNextYear = periods.selectedYearIso < currentYearIso(),
      dailyHistory = periods.dailyHistory,
      dailyPeriods = effectiveDailyPeriods,
      monthlyPeriods = periods.monthly,
      yearlyPeriods = periods.yearly,
      isSyncingHistory = periods.isSyncing,
      historySyncMessage = periods.syncMessage,
      historySyncDiagnostic = periods.syncDiagnostic,
      lastHistoryBackfillMillis = repository.getLastHistoryBackfillMillis(),
      isInitialBackfillCompleted = repository.isInitialBackfill2022Completed(),
      insightsDateRange = live.insightsDateRange,
    )
  }

  companion object {
    private const val MIN_MONTH_ISO = "2022-01"

    fun provideFactory(repository: SolarRepository): ViewModelProvider.Factory {
      return object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          return SolarViewModel(repository) as T
        }
      }
    }
  }
}
