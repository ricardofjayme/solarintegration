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
import com.example.data.remote.TuyaRealtimeMetrics
import com.example.data.repository.HistoryBackfillProgress
import com.example.data.repository.LivoltekFetchOutcome
import com.example.data.repository.PlantFetchOutcome
import com.example.data.repository.SolarRepository
import com.example.data.repository.TuyaFetchOutcome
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
  private val lastLivoltekOutcome = MutableStateFlow<LivoltekFetchOutcome?>(null)
  private val lastTuyaOutcome = MutableStateFlow<TuyaFetchOutcome?>(null)
  private val liveTuyaRealtimeFlow = MutableStateFlow<TuyaRealtimeMetrics?>(null)
  private val selectedPeriodGranularityFlow = MutableStateFlow(PeriodGranularity.DAY)
  private val selectedMonthIsoFlow = MutableStateFlow(currentMonthIso())
  private val selectedYearIsoFlow = MutableStateFlow(currentYearIso())
  private val isSyncingHistoryFlow = MutableStateFlow(false)
  private val historySyncMessageFlow = MutableStateFlow<String?>(null)
  private val historySyncDiagnosticFlow = MutableStateFlow<String?>(null)
  @Volatile private var isPollingTuyaRealtime = false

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
    val backfillProgress: HistoryBackfillProgress,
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
      repository.historyBackfillProgress,
    ) { syncing, msg, diag, backfill -> listOf<Any?>(syncing, msg, diag, backfill) }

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
        isSyncing = syncInfo[0] as Boolean,
        syncMessage = syncInfo[1] as String?,
        syncDiagnostic = syncInfo[2] as String?,
        backfillProgress = syncInfo[3] as HistoryBackfillProgress,
      )
    }

  private data class LiveBundle(
    val readings: List<SolarReadingEntity>,
    val credentials: SolarCredentials,
    val isRefreshing: Boolean,
    val hoymilesOutcome: PlantFetchOutcome?,
    val hyxiOutcome: PlantFetchOutcome?,
    val livoltekOutcome: LivoltekFetchOutcome?,
    val tuyaOutcome: TuyaFetchOutcome?,
    val tuyaRealtime: TuyaRealtimeMetrics?,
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
        listOf<Any?>(readings, credentials, intraday, insightsRange)
      },
      isRefreshingFlow,
      lastHoymilesOutcome,
      lastHyxiOutcome,
      combine(lastLivoltekOutcome, lastTuyaOutcome, liveTuyaRealtimeFlow) { l, t, rt ->
        Triple(l, t, rt)
      },
    ) { base, isRefreshing, hoymilesOutcome, hyxiOutcome, livoltekTuyaTriple ->
      @Suppress("UNCHECKED_CAST")
      LiveBundle(
        readings = base[0] as List<SolarReadingEntity>,
        credentials = base[1] as SolarCredentials,
        isRefreshing = isRefreshing,
        hoymilesOutcome = hoymilesOutcome,
        hyxiOutcome = hyxiOutcome,
        livoltekOutcome = livoltekTuyaTriple.first,
        tuyaOutcome = livoltekTuyaTriple.second,
        tuyaRealtime = livoltekTuyaTriple.third,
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
      lastLivoltekOutcome.value = LivoltekFetchOutcome.NotConfigured
      lastTuyaOutcome.value = TuyaFetchOutcome.NotConfigured
      return
    }

    viewModelScope.launch {
      isRefreshingFlow.value = true
      try {
        // Fast startup / pull-to-refresh routine: strictly real-time + Today (D) and Yesterday (D-1) across all 4 sources.
        // Heavy historical backfill since 2022 (+ 7 days Tuya) is triggered manually via Settings -> "Carga Histórica Inicial".
        val outcome = repository.refreshAll()
        lastHoymilesOutcome.value = outcome.hoymiles
        lastHyxiOutcome.value = outcome.hyxi
        lastLivoltekOutcome.value = outcome.livoltek
        lastTuyaOutcome.value = outcome.tuya
        (outcome.tuya as? TuyaFetchOutcome.Success)?.realtime?.let { liveTuyaRealtimeFlow.value = it }
      } finally {
        isRefreshingFlow.value = false
      }
    }
  }

  fun refreshTuyaRealtime() {
    if (isRefreshingFlow.value || isPollingTuyaRealtime) return
    val credentials = repository.getCredentials()
    if (!credentials.isTuyaConfigured) return

    viewModelScope.launch {
      isPollingTuyaRealtime = true
      try {
        repository.fetchTuyaRealtimeSnapshot().onSuccess { metrics ->
          if (metrics != null) {
            liveTuyaRealtimeFlow.value = metrics
          }
        }
      } finally {
        isPollingTuyaRealtime = false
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

  fun runInitialHistoricalBackfill() {
    if (repository.historyBackfillProgress.value.isRunning) return
    viewModelScope.launch {
      isSyncingHistoryFlow.value = true
      try {
        val outcome = repository.runInitialHistoricalBackfill()
        historySyncMessageFlow.value = outcome.statusMessage
        historySyncDiagnosticFlow.value = outcome.diagnosticDetails
      } finally {
        isSyncingHistoryFlow.value = false
      }
    }
  }

  private suspend fun launchHistorySync(
    includeHoymiles: Boolean = true,
    includeHyxi: Boolean = true,
    includeLivoltek: Boolean = true,
    targetMonthIso: String? = null,
    targetYearIso: String? = null,
  ) {
    isSyncingHistoryFlow.value = true
    try {
      val outcome =
        repository.syncHistoricalPeriods(
          includeHoymiles = includeHoymiles,
          includeHyxi = includeHyxi,
          includeLivoltek = includeLivoltek,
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
    val previous = repository.getCredentials()
    if (
      credentials.tuyaClientId.trim() != previous.tuyaClientId ||
        credentials.tuyaClientSecret.trim() != previous.tuyaClientSecret ||
        credentials.tuyaDeviceId.trim() != previous.tuyaDeviceId
    ) {
      liveTuyaRealtimeFlow.value = null
    }
    repository.saveCredentials(credentials)
    if (credentials.hasAnyConfigured) {
      refresh()
    }
  }

  fun loadFromBuildConfigSecrets() {
    liveTuyaRealtimeFlow.value = null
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
    val livoltekOutcome = live.livoltekOutcome
    val tuyaOutcome = live.tuyaOutcome

    val latest = readings.firstOrNull()

    val hoymilesSuccess = hoymilesOutcome as? PlantFetchOutcome.Success
    val hoymilesError = hoymilesOutcome as? PlantFetchOutcome.Error
    val hyxiSuccess = hyxiOutcome as? PlantFetchOutcome.Success
    val hyxiError = hyxiOutcome as? PlantFetchOutcome.Error
    val livoltekSuccess = livoltekOutcome as? LivoltekFetchOutcome.Success
    val livoltekError = livoltekOutcome as? LivoltekFetchOutcome.Error
    val tuyaSuccess = tuyaOutcome as? TuyaFetchOutcome.Success
    val tuyaError = tuyaOutcome as? TuyaFetchOutcome.Error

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

    val nowDayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    val nowMonthIso = nowDayIso.take(7)
    val cachedToday = periods.dailyHistory.firstOrNull { it.date == nowDayIso }
    val cachedCurrentMonthDays = periods.dailyHistory.filter { it.date.startsWith("$nowMonthIso-") }
    val cachedCurrentMonthPeriod = periods.monthly.firstOrNull { it.dateIso == nowMonthIso }

    val cachedEvTodayKwh = cachedToday?.livoltekKwh ?: 0.0
    val cachedEvTodayCharges = cachedToday?.livoltekCharges ?: 0
    val cachedEvMonthKwh =
      maxOf(
        cachedCurrentMonthPeriod?.livoltekKwh ?: 0.0,
        cachedCurrentMonthDays.sumOf { it.livoltekKwh },
      )
    val cachedEvMonthCharges =
      maxOf(
        cachedCurrentMonthPeriod?.livoltekCharges ?: 0,
        cachedCurrentMonthDays.sumOf { it.livoltekCharges },
      )

    val livoltekSnapshot =
      WallboxSnapshot(
        energyTodayKwh = livoltekSuccess?.todayKwh ?: cachedEvTodayKwh,
        chargesToday = livoltekSuccess?.todayCharges ?: cachedEvTodayCharges,
        hoursToday = livoltekSuccess?.todayHours ?: 0.0,
        energyMonthKwh = livoltekSuccess?.monthKwh ?: cachedEvMonthKwh,
        chargesMonth = livoltekSuccess?.monthCharges ?: cachedEvMonthCharges,
        hoursMonth = livoltekSuccess?.monthHours ?: 0.0,
        isConfigured = credentials.isLivoltekConfigured,
        isAvailable =
          livoltekSuccess != null || cachedEvMonthKwh > 0.0 || cachedCurrentMonthPeriod?.livoltekAvailable == true,
        errorMessage = livoltekError?.message,
      )

    val cachedTuyaImpToday = cachedToday?.tuyaImportKwh ?: 0.0
    val cachedTuyaExpToday = cachedToday?.tuyaExportKwh ?: 0.0
    val cachedTuyaImpMonth =
      maxOf(
        cachedCurrentMonthPeriod?.tuyaImportKwh ?: 0.0,
        cachedCurrentMonthDays.sumOf { it.tuyaImportKwh },
      )
    val cachedTuyaExpMonth =
      maxOf(
        cachedCurrentMonthPeriod?.tuyaExportKwh ?: 0.0,
        cachedCurrentMonthDays.sumOf { it.tuyaExportKwh },
      )
    val tuyaTodayTotals = tuyaSuccess?.dailyTotals?.get(nowDayIso)
    val tuyaRealtime = live.tuyaRealtime ?: tuyaSuccess?.realtime
    val tuyaSnapshot =
      TuyaMeterSnapshot(
        realtime = tuyaRealtime,
        importTodayKwh = tuyaTodayTotals?.importKwh ?: cachedTuyaImpToday,
        exportTodayKwh = tuyaTodayTotals?.exportKwh ?: cachedTuyaExpToday,
        importMonthKwh = cachedTuyaImpMonth,
        exportMonthKwh = cachedTuyaExpMonth,
        isConfigured = credentials.isTuyaConfigured,
        isAvailable =
          tuyaRealtime != null ||
            tuyaTodayTotals != null ||
            cachedTuyaImpMonth > 0.0 ||
            cachedTuyaExpMonth > 0.0 ||
            cachedCurrentMonthPeriod?.tuyaAvailable == true,
        errorMessage = tuyaError?.message,
      )

    val totalPower = latest?.totalPowerW ?: (hPower + xPower)
    val totalEnergy = latest?.totalEnergyTodayKwh ?: (hEnergy + xEnergy)
    val solarMonthTotalKwh =
      maxOf(
        cachedCurrentMonthPeriod?.totalKwh ?: 0.0,
        cachedCurrentMonthDays.sumOf { it.totalKwh },
      )

    val errors =
      listOfNotNull(
        hoymilesError?.message,
        hyxiError?.message,
        livoltekError?.message,
        tuyaError?.message,
      )
    val diagnostics =
      listOfNotNull(
          hoymilesError?.diagnosticDetails,
          hyxiError?.diagnosticDetails,
          livoltekError?.diagnosticDetails,
          tuyaError?.diagnosticDetails,
        )
        .joinToString("\n\n")
        .takeIf { it.isNotBlank() }
    val syncStatus =
      when {
        isRefreshing -> SyncStatus.Loading
        !credentials.hasAnyConfigured && latest == null -> SyncStatus.NotConfigured
        errors.isNotEmpty() ->
          SyncStatus.PartialOrOfflineError(
            message = errors.joinToString(" · "),
            hasCachedData = latest != null || cachedEvMonthKwh > 0.0 || cachedTuyaImpMonth > 0.0,
            diagnosticDetails = diagnostics,
          )
        latest != null || livoltekSuccess != null || tuyaSuccess != null ->
          SyncStatus.Online(latest?.timestampMillis ?: tuyaSuccess?.realtime?.updatedAtMillis ?: System.currentTimeMillis())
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
            livoltekKwh = day.livoltekKwh,
            livoltekCharges = day.livoltekCharges,
            livoltekAvailable = day.livoltekKwh > 0.0 || day.livoltekCharges > 0,
            tuyaImportKwh = day.tuyaImportKwh,
            tuyaExportKwh = day.tuyaExportKwh,
            tuyaAvailable = day.tuyaImportKwh > 0.0 || day.tuyaExportKwh > 0.0,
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
      livoltek = livoltekSnapshot,
      tuya = tuyaSnapshot,
      solarMonthTotalKwh = solarMonthTotalKwh,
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
      historyBackfillProgress = periods.backfillProgress,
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
