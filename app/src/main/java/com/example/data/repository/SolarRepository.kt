package com.example.data.repository

import com.example.data.local.DailyHistoryDao
import com.example.data.local.DailyHistoryEntity
import com.example.data.local.EnergyPeriodDao
import com.example.data.local.EnergyPeriodEntity
import com.example.data.local.PeriodGranularity
import com.example.data.local.SolarReadingDao
import com.example.data.local.SolarReadingEntity
import com.example.data.preferences.CachedHyxiSession
import com.example.data.preferences.CachedLivoltekSession
import com.example.data.preferences.CachedTuyaSession
import com.example.data.preferences.CredentialsStore
import com.example.data.preferences.EncryptedCredentialsStorage
import com.example.data.preferences.InsightsDateRange
import com.example.data.preferences.SolarCredentials
import com.example.data.remote.CryptoUtils
import com.example.data.remote.HoymilesDateDataRequest
import com.example.data.remote.HoymilesEqHistoryRequest
import com.example.data.remote.HoymilesJsonHistoryParser
import com.example.data.remote.HoymilesLoginRequest
import com.example.data.remote.HoymilesPowerByDayRequest
import com.example.data.remote.HoymilesPreInspRequest
import com.example.data.remote.HoymilesProtobufHistoryRequest
import com.example.data.remote.HoymilesProtobufParser
import com.example.data.remote.HoymilesRealDataRequest
import com.example.data.remote.HyxiApiService
import com.example.data.remote.HyxiCrypto
import com.example.data.remote.HyxiEnBodyRequest
import com.example.data.remote.HyxiGetPublicKeyResponse
import com.example.data.remote.HyxiGetSaltPlainPayload
import com.example.data.remote.HyxiGetSaltResponse
import com.example.data.remote.HyxiPlantEnergyStatisticsResponse
import com.example.data.remote.HyxiPwdLoginPlainPayload
import com.example.data.remote.HyxiPwdLoginResponse
import com.example.data.remote.HyxiQueryPlantResponse
import com.example.data.remote.HyxiStatRequest
import com.example.data.remote.LivoltekChargingSampleRequest
import com.example.data.remote.LivoltekChargingSampleResponse
import com.example.data.remote.LivoltekLoginRequest
import com.example.data.remote.LivoltekParsedSample
import com.example.data.remote.NetworkClients
import com.example.data.remote.TuyaDailyTotals
import com.example.data.remote.TuyaDataUtils
import com.example.data.remote.TuyaRealtimeMetrics
import com.example.ui.IntradayPowerPoint
import com.example.ui.IntradayPowerSeries
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException

sealed interface PlantFetchOutcome {
  data class Success(
    val powerW: Double,
    val energyTodayKwh: Double,
    val energyMonthKwh: Double? = null,
    val energyYearKwh: Double? = null,
    val energyTotalKwh: Double? = null,
    val plantId: String? = null,
    val plantLabel: String? = null,
    val sourceTimestamp: String? = null,
  ) : PlantFetchOutcome

  data class Error(
    val message: String,
    val diagnosticDetails: String? = null,
  ) : PlantFetchOutcome

  data object NotConfigured : PlantFetchOutcome
}

sealed interface LivoltekFetchOutcome {
  data class Success(
    val todayKwh: Double,
    val todayCharges: Int,
    val todayHours: Double,
    val monthKwh: Double,
    val monthCharges: Int,
    val monthHours: Double,
    val dailySamples: List<LivoltekParsedSample>,
    val ownerId: Long,
  ) : LivoltekFetchOutcome

  data class Error(
    val message: String,
    val diagnosticDetails: String? = null,
  ) : LivoltekFetchOutcome

  data object NotConfigured : LivoltekFetchOutcome
}

sealed interface TuyaFetchOutcome {
  data class Success(
    val realtime: TuyaRealtimeMetrics?,
    val dailyTotals: Map<String, TuyaDailyTotals>,
  ) : TuyaFetchOutcome

  data class Error(
    val message: String,
    val diagnosticDetails: String? = null,
  ) : TuyaFetchOutcome

  data object NotConfigured : TuyaFetchOutcome
}

data class HistoryBackfillProgress(
  val isRunning: Boolean = false,
  val progress: Float = 0f,
  val stepLabel: String = "",
  val resultMessage: String? = null,
  val isError: Boolean = false,
)

data class RefreshOutcome(
  val hoymiles: PlantFetchOutcome,
  val hyxi: PlantFetchOutcome,
  val livoltek: LivoltekFetchOutcome = LivoltekFetchOutcome.NotConfigured,
  val tuya: TuyaFetchOutcome = TuyaFetchOutcome.NotConfigured,
  val savedReading: SolarReadingEntity?,
)

data class HistorySyncOutcome(
  val hoymilesPointsSynced: Int,
  val hyxiPointsSynced: Int,
  val statusMessage: String,
  val diagnosticDetails: String? = null,
  val livoltekPointsSynced: Int = 0,
  val tuyaDaysSynced: Int = 0,
)

class SolarRepository(
  private val readingDao: SolarReadingDao,
  private val energyPeriodDao: EnergyPeriodDao,
  private val dailyHistoryDao: DailyHistoryDao,
  private val credentialsStore: CredentialsStore,
  private val networkClients: NetworkClients,
) {
  private val hoymilesMutex = Mutex()
  private val hyxiMutex = Mutex()
  private val livoltekMutex = Mutex()
  private val tuyaMutex = Mutex()
  private val periodSyncMutex = Mutex()

  private val _historyBackfillProgress = MutableStateFlow(HistoryBackfillProgress())
  val historyBackfillProgress: StateFlow<HistoryBackfillProgress> =
    _historyBackfillProgress.asStateFlow()

  @Volatile private var cachedHoymilesToken: String? = null
  @Volatile private var cachedHoymilesUser: String? = null

  val allReadings: Flow<List<SolarReadingEntity>> = readingDao.getAllReadings()
  val dailyHistory: Flow<List<DailyHistoryEntity>> = dailyHistoryDao.observeAll()
  val dailyPeriods: Flow<List<EnergyPeriodEntity>> =
    energyPeriodDao.observePeriodsByGranularity(PeriodGranularity.DAY.storageKey)
  val monthlyPeriods: Flow<List<EnergyPeriodEntity>> =
    energyPeriodDao.observePeriodsByGranularity(PeriodGranularity.MONTH.storageKey)
  val yearlyPeriods: Flow<List<EnergyPeriodEntity>> =
    energyPeriodDao.observePeriodsByGranularity(PeriodGranularity.YEAR.storageKey)
  private val _intradayPowerSeries = MutableStateFlow(IntradayPowerSeries())
  val intradayPowerSeries: StateFlow<IntradayPowerSeries> = _intradayPowerSeries.asStateFlow()
  val credentialsFlow = credentialsStore.credentialsFlow
  val insightsDateRangeFlow = credentialsStore.insightsDateRangeFlow

  fun getCredentials(): SolarCredentials = credentialsStore.getCredentials()

  fun getInsightsDateRange(): InsightsDateRange = credentialsStore.getInsightsDateRange()

  fun saveInsightsDateRange(range: InsightsDateRange) {
    credentialsStore.saveInsightsDateRange(range)
  }

  fun hasBuildConfigSecrets(): Boolean = credentialsStore.hasBuildConfigSecrets()

  fun getLastHistoryBackfillMillis(): Long = credentialsStore.getLastHistoryBackfillMillis()

  fun isInitialBackfill2022Completed(): Boolean = credentialsStore.isInitialBackfill2022Completed()

  fun loadFromBuildConfigSecrets(): SolarCredentials {
    val previous = credentialsStore.getCredentials()
    val loaded = credentialsStore.resetToBuildConfigSecrets()
    cachedHoymilesToken = null
    cachedHoymilesUser = loaded.hoymilesUsername
    credentialsStore.clearCachedHyxiToken()
    credentialsStore.clearCachedLivoltekSession()
    credentialsStore.clearCachedTuyaSession()
    if (loaded.hyxiUsername.trim() != previous.hyxiUsername) {
      credentialsStore.setHyxiCooldownUntilMillis(0L)
    }
    if (
      loaded.hoymilesStationId.trim() != previous.hoymilesStationId ||
        loaded.hyxiUsername.trim() != previous.hyxiUsername ||
        loaded.livoltekUsername.trim() != previous.livoltekUsername ||
        loaded.tuyaDeviceId.trim() != previous.tuyaDeviceId
    ) {
      credentialsStore.setInitialBackfill2022Completed(false)
      credentialsStore.setLastHistoryBackfillMillis(0L)
    }
    networkClients.hyxiAuthContext.updateCredentials(
      username = loaded.hyxiUsername,
      nodeCode = loaded.hyxiNodeCode,
      baseUrl = loaded.hyxiBaseUrl,
    )
    networkClients.tuyaAuthContext.updateCredentials(
      clientId = loaded.tuyaClientId,
      clientSecret = loaded.tuyaClientSecret,
    )
    return loaded
  }

  fun saveCredentials(credentials: SolarCredentials) {
    val previous = credentialsStore.getCredentials()
    if (credentials.hoymilesUsername != cachedHoymilesUser) {
      cachedHoymilesToken = null
      cachedHoymilesUser = credentials.hoymilesUsername
    }
    if (credentials.hyxiUsername.trim() != previous.hyxiUsername) {
      credentialsStore.setHyxiCooldownUntilMillis(0L)
    }
    if (
      credentials.hoymilesStationId.trim() != previous.hoymilesStationId ||
        credentials.hyxiUsername.trim() != previous.hyxiUsername ||
        credentials.livoltekUsername.trim() != previous.livoltekUsername
    ) {
      credentialsStore.setInitialBackfill2022Completed(false)
      credentialsStore.setLastHistoryBackfillMillis(0L)
    }
    if (
      credentials.hyxiUsername.trim() != previous.hyxiUsername ||
        credentials.hyxiPassword != previous.hyxiPassword ||
        EncryptedCredentialsStorage.normalizeNodeCode(credentials.hyxiNodeCode) != previous.hyxiNodeCode ||
        EncryptedCredentialsStorage.normalizeBaseUrl(credentials.hyxiBaseUrl) != previous.hyxiBaseUrl
    ) {
      credentialsStore.clearCachedHyxiToken()
    }
    if (
      credentials.livoltekUsername.trim() != previous.livoltekUsername ||
        credentials.livoltekPassword != previous.livoltekPassword
    ) {
      credentialsStore.clearCachedLivoltekSession()
    }
    if (
      credentials.tuyaClientId.trim() != previous.tuyaClientId ||
        credentials.tuyaClientSecret.trim() != previous.tuyaClientSecret ||
        EncryptedCredentialsStorage.normalizeTuyaBaseUrl(credentials.tuyaBaseUrl) !=
          previous.tuyaBaseUrl
    ) {
      credentialsStore.clearCachedTuyaSession()
    }
    networkClients.hyxiAuthContext.updateCredentials(
      username = credentials.hyxiUsername,
      nodeCode = credentials.hyxiNodeCode,
      baseUrl = credentials.hyxiBaseUrl,
    )
    networkClients.tuyaAuthContext.updateCredentials(
      clientId = credentials.tuyaClientId,
      clientSecret = credentials.tuyaClientSecret,
    )
    credentialsStore.saveCredentials(credentials)
  }

  suspend fun clearHistory() {
    readingDao.clearAll()
    energyPeriodDao.clearAll()
    dailyHistoryDao.clearAll()
    _intradayPowerSeries.value = IntradayPowerSeries()
    credentialsStore.setLastHistoryBackfillMillis(0L)
    credentialsStore.setInitialBackfill2022Completed(false)
  }

  suspend fun hasInitialPeriodHistory(): Boolean =
    credentialsStore.isInitialBackfill2022Completed() && dailyHistoryDao.countAll() > 0

  @Volatile private var lastAutoBackfillAttemptMillis: Long = 0L

  suspend fun shouldAutoBackfillDailyHistory(nowMillis: Long = System.currentTimeMillis()): Boolean {
    if ((nowMillis - lastAutoBackfillAttemptMillis) < AUTO_BACKFILL_SESSION_COOLDOWN_MS) {
      return false
    }
    if (!credentialsStore.isInitialBackfill2022Completed()) return true
    if (dailyHistoryDao.countAll() <= 1) return true
    val (yesterdayIso, todayIso) = incrementalDayPair(nowMillis)
    if (dailyHistoryDao.getByDate(todayIso) == null || dailyHistoryDao.getByDate(yesterdayIso) == null) {
      return true
    }
    val lastSync = credentialsStore.getLastHistoryBackfillMillis()
    if (lastSync <= 0L) return true
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    if (sdf.format(Date(lastSync)) != todayIso) return true
    return (nowMillis - lastSync) >= DAILY_HISTORY_AUTO_SYNC_INTERVAL_MS
  }

  fun markAutoBackfillAttempted(nowMillis: Long = System.currentTimeMillis()) {
    lastAutoBackfillAttemptMillis = nowMillis
  }

  suspend fun refreshAll(): RefreshOutcome = coroutineScope {
    val credentials = credentialsStore.getCredentials()
    val nowMillis = System.currentTimeMillis()
    val (yesterdayIso, todayIso) = incrementalDayPair(nowMillis)
    val quickPlan =
      HistorySyncPlan.IncrementalTodayAndYesterday(
        yesterdayIso = yesterdayIso,
        todayIso = todayIso,
      )

    val hoymilesDeferred = async {
      if (!credentials.isHoymilesConfigured) {
        PlantFetchOutcome.NotConfigured
      } else {
        fetchHoymiles(credentials)
      }
    }

    val hoymilesQuickDaysDeferred = async {
      if (!credentials.isHoymilesConfigured) {
        emptyMap()
      } else {
        fetchHoymilesQuickDays(credentials = credentials, yesterdayIso = yesterdayIso, todayIso = todayIso)
      }
    }

    val hyxiDeferred = async {
      if (!credentials.isHyxiConfigured) {
        PlantFetchOutcome.NotConfigured
      } else {
        fetchHyxi(credentials)
      }
    }

    val livoltekDeferred = async {
      if (!credentials.isLivoltekConfigured) {
        LivoltekFetchOutcome.NotConfigured
      } else {
        fetchLivoltekCurrentMonth(credentials = credentials, yesterdayIso = yesterdayIso)
      }
    }

    val tuyaDeferred = async {
      if (!credentials.isTuyaConfigured) {
        TuyaFetchOutcome.NotConfigured
      } else {
        fetchTuyaRealtimeAndRecentDays(credentials = credentials, daysCount = 2, nowMillis = nowMillis)
      }
    }

    val hoymilesResult = hoymilesDeferred.await()
    val hyxiResult = hyxiDeferred.await()
    val livoltekResult = livoltekDeferred.await()
    val tuyaResult = tuyaDeferred.await()
    val hoymilesQuickDays = hoymilesQuickDaysDeferred.await()

    val hoymilesOk = hoymilesResult as? PlantFetchOutcome.Success
    val hyxiOk = hyxiResult as? PlantFetchOutcome.Success
    val livoltekOk = livoltekResult as? LivoltekFetchOutcome.Success
    val tuyaOk = tuyaResult as? TuyaFetchOutcome.Success

    val hyxiQuickDays =
      if (hyxiOk != null && credentials.isHyxiConfigured) {
        fetchHyxiQuickDays(
          credentials = credentials,
          plantId = hyxiOk.plantId,
          yesterdayIso = yesterdayIso,
          todayIso = todayIso,
        )
      } else {
        emptyMap()
      }

    val savedReading =
      if (hoymilesOk != null || hyxiOk != null) {
        val hPower = hoymilesOk?.powerW ?: 0.0
        val hEnergy = hoymilesOk?.energyTodayKwh ?: 0.0
        val xPower = hyxiOk?.powerW ?: 0.0
        val xEnergy = hyxiOk?.energyTodayKwh ?: 0.0

        val entity =
          SolarReadingEntity(
            timestampMillis = nowMillis,
            hoymilesPowerW = hPower,
            hoymilesEnergyTodayKwh = hEnergy,
            hyxiPowerW = xPower,
            hyxiEnergyTodayKwh = xEnergy,
            totalPowerW = hPower + xPower,
            totalEnergyTodayKwh = hEnergy + xEnergy,
            hoymilesSuccess = hoymilesOk != null,
            hyxiSuccess = hyxiOk != null,
          )
        readingDao.insertReading(entity)
        upsertIncrementalPeriods(
          hoymilesOk = hoymilesOk,
          hyxiOk = hyxiOk,
          livoltekOk = livoltekOk,
          tuyaOk = tuyaOk,
          hoymilesQuickDays = hoymilesQuickDays,
          hyxiQuickDays = hyxiQuickDays,
          yesterdayIso = quickPlan.yesterdayIso,
          todayIso = quickPlan.todayIso,
          nowMillis = nowMillis,
        )
        refreshIntradayPowerSeries(
          credentials = credentials,
          fetchHoymiles = hoymilesOk != null,
          fetchHyxi = hyxiOk != null,
          nowMillis = nowMillis,
        )
        entity
      } else {
        if (livoltekOk != null || tuyaOk != null) {
          upsertIncrementalPeriods(
            hoymilesOk = null,
            hyxiOk = null,
            livoltekOk = livoltekOk,
            tuyaOk = tuyaOk,
            hoymilesQuickDays = hoymilesQuickDays,
            hyxiQuickDays = hyxiQuickDays,
            yesterdayIso = quickPlan.yesterdayIso,
            todayIso = quickPlan.todayIso,
            nowMillis = nowMillis,
          )
        }
        null
      }

    RefreshOutcome(
      hoymiles = hoymilesResult,
      hyxi = hyxiResult,
      livoltek = livoltekResult,
      tuya = tuyaResult,
      savedReading = savedReading,
    )
  }

  private suspend fun refreshIntradayPowerSeries(
    credentials: SolarCredentials,
    fetchHoymiles: Boolean,
    fetchHyxi: Boolean,
    nowMillis: Long,
  ) = coroutineScope {
    val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
    val hoymilesDeferred = async {
      if (fetchHoymiles && credentials.isHoymilesConfigured) {
        fetchHoymilesIntradayPower(credentials, todayIso)
      } else {
        null
      }
    }
    val hyxiDeferred = async {
      if (fetchHyxi && credentials.isHyxiConfigured) {
        fetchHyxiIntradayPower(credentials, todayIso)
      } else {
        null
      }
    }

    val hMap = hoymilesDeferred.await()
    val xMap = hyxiDeferred.await()
    if (hMap != null || xMap != null) {
      _intradayPowerSeries.value =
        mergeIntradayPowerSeries(
          dateIso = todayIso,
          hoymilesByTime = hMap.orEmpty(),
          hyxiByTime = xMap.orEmpty(),
          updatedAtMillis = nowMillis,
        )
    }
  }

  private suspend fun fetchHoymilesIntradayPower(
    credentials: SolarCredentials,
    dateIso: String,
  ): Map<String, Double>? {
    val stationId = credentials.hoymilesStationId.trim().toLongOrNull() ?: return null
    return try {
      var token = getOrLoginHoymilesToken(credentials, forceRefresh = false)
      var resp =
        networkClients.hoymilesApiService.countPowerByDay(
          token = token,
          request = HoymilesPowerByDayRequest(sid = stationId, date = dateIso, pbVer = 1, tpp = 1),
        )
      var bytes = if (resp.isSuccessful) resp.body()?.bytes() else null
      if (resp.code() == 401 || (bytes != null && bytes.isEmpty())) {
        token = getOrLoginHoymilesToken(credentials, forceRefresh = true)
        resp =
          networkClients.hoymilesApiService.countPowerByDay(
            token = token,
            request = HoymilesPowerByDayRequest(sid = stationId, date = dateIso, pbVer = 1, tpp = 1),
          )
        bytes = if (resp.isSuccessful) resp.body()?.bytes() else null
      }
      if (resp.isSuccessful && bytes != null) {
        HoymilesProtobufParser.parsePowerByDayProtobuf(bytes)
      } else {
        null
      }
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Exception) {
      null
    }
  }

  private suspend fun fetchHyxiIntradayPower(
    credentials: SolarCredentials,
    dateIso: String,
  ): Map<String, Double>? {
    return try {
      val service = networkClients.getHyxiApiService(credentials.hyxiBaseUrl)
      ensureHyxiToken(service = service, credentials = credentials, forceRefresh = false)
      val plantId =
        networkClients.hyxiAuthContext.lastPlantId?.trim()?.takeIf { it.isNotBlank() }
          ?: return null
      val (parsed, _) =
        executeHyxiStat(
          service = service,
          credentials = credentials,
          plantId = plantId,
          timeType = "1",
          startTime = dateIso,
          content = 1,
        )
      val body = parsed.body
      if (parsed.isHttpOk && body != null && body.isSuccessful()) {
        body.extractHourlyPowerWMap(targetDateIso = dateIso, gson = networkClients.apiGson)
      } else {
        null
      }
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Exception) {
      null
    }
  }

  private data class SourceSeriesResult(
    val series: Map<PeriodGranularity, Map<String, Double>> = emptyMap(),
    val diagnostic: String = "",
    val succeeded: Boolean = false,
  )

  private data class LivoltekHistoryResult(
    val dailySamples: Map<String, LivoltekParsedSample> = emptyMap(),
    val monthlySamples: Map<String, LivoltekParsedSample> = emptyMap(),
    val diagnostic: String = "",
    val succeeded: Boolean = false,
  )

  private sealed interface HistorySyncPlan {
    data class FullBackfillFromYear(val startYear: Int) : HistorySyncPlan

    data class IncrementalTodayAndYesterday(
      val yesterdayIso: String,
      val todayIso: String,
    ) : HistorySyncPlan

    data class SpecificPeriod(
      val monthIso: String?,
      val yearIso: String?,
    ) : HistorySyncPlan
  }

  /**
   * Synchronizes historical generation data across Hoymiles, HYXI, Livoltek Wallbox, and Tuya in parallel and merges into Room:
   * - On initial run (or when flag is false / forceFullBackfill=true): pulls all years and active months from 2022 to today (and last 7 days for Tuya).
   * - After initial backfill is flagged complete: pulls only today and today-1 (D e D-1) plus current month/year totals.
   */
  suspend fun syncHistoricalPeriods(
    includeHoymiles: Boolean = true,
    includeHyxi: Boolean = true,
    includeLivoltek: Boolean = true,
    includeTuya: Boolean = true,
    targetMonthIso: String? = null,
    targetYearIso: String? = null,
    forceFullBackfill: Boolean = false,
  ): HistorySyncOutcome = coroutineScope {
    val credentials = credentialsStore.getCredentials()
    if (!credentials.hasAnyConfigured) {
      return@coroutineScope HistorySyncOutcome(0, 0, "Configure ao menos uma integração para puxar histórico.")
    }

    val now = System.currentTimeMillis()
    val plan =
      when {
        forceFullBackfill || !credentialsStore.isInitialBackfill2022Completed() ->
          HistorySyncPlan.FullBackfillFromYear(INITIAL_BACKFILL_START_YEAR)
        targetMonthIso != null || targetYearIso != null ->
          HistorySyncPlan.SpecificPeriod(monthIso = targetMonthIso, yearIso = targetYearIso)
        else -> {
          val (yesterdayIso, todayIso) = incrementalDayPair(now)
          HistorySyncPlan.IncrementalTodayAndYesterday(
            yesterdayIso = yesterdayIso,
            todayIso = todayIso,
          )
        }
      }

    val runHoymiles = includeHoymiles && credentials.isHoymilesConfigured
    val runHyxi = includeHyxi && credentials.isHyxiConfigured
    val runLivoltek = includeLivoltek && credentials.isLivoltekConfigured
    val runTuya = includeTuya && credentials.isTuyaConfigured

    val hoymilesHistoryDeferred = async {
      if (runHoymiles) {
        fetchHoymilesHistoricalSeries(credentials = credentials, plan = plan)
      } else {
        SourceSeriesResult(succeeded = true)
      }
    }
    val hyxiHistoryDeferred = async {
      if (runHyxi) {
        fetchHyxiHistoricalSeries(credentials = credentials, plan = plan)
      } else {
        SourceSeriesResult(succeeded = true)
      }
    }
    val livoltekHistoryDeferred = async {
      if (runLivoltek) {
        fetchLivoltekHistoricalSeries(credentials = credentials, plan = plan)
      } else {
        LivoltekHistoryResult(succeeded = true)
      }
    }
    val tuyaDaysCount =
      if (plan is HistorySyncPlan.FullBackfillFromYear) TUYA_BACKFILL_DAYS else 2
    val tuyaHistoryDeferred = async {
      if (runTuya) {
        fetchTuyaRealtimeAndRecentDays(
          credentials = credentials,
          daysCount = tuyaDaysCount,
          nowMillis = now,
        )
      } else {
        TuyaFetchOutcome.NotConfigured
      }
    }

    val hoymilesResult = hoymilesHistoryDeferred.await()
    val hyxiResult = hyxiHistoryDeferred.await()
    val livoltekResult = livoltekHistoryDeferred.await()
    val tuyaResult = tuyaHistoryDeferred.await()
    val tuyaOk = tuyaResult as? TuyaFetchOutcome.Success
    val tuyaDailyMap = tuyaOk?.dailyTotals.orEmpty()
    val tuyaDiagnostic = (tuyaResult as? TuyaFetchOutcome.Error)?.diagnosticDetails.orEmpty()

    val hoymilesSeries = hoymilesResult.series
    val hyxiSeries = hyxiResult.series

    var hCount = 0
    var xCount = 0
    val lCount = livoltekResult.dailySamples.size + livoltekResult.monthlySamples.size
    val tCount = tuyaDailyMap.size

    persistHistoricalResults(
      hoymilesSeries = hoymilesSeries,
      hyxiSeries = hyxiSeries,
      livoltekResult = livoltekResult,
      tuyaDailyMap = tuyaDailyMap,
      nowMillis = now,
    )
    for (granularity in PeriodGranularity.entries) {
      hCount += hoymilesSeries[granularity]?.size ?: 0
      xCount += hyxiSeries[granularity]?.size ?: 0
    }

    credentialsStore.setLastHistoryBackfillMillis(now)

    val allConfiguredSucceeded =
      (runHoymiles || runHyxi || runLivoltek || runTuya) &&
        (!runHoymiles || hoymilesResult.succeeded) &&
        (!runHyxi || hyxiResult.succeeded) &&
        (!runLivoltek || livoltekResult.succeeded) &&
        (!runTuya || tuyaResult is TuyaFetchOutcome.Success)

    if (plan is HistorySyncPlan.FullBackfillFromYear && allConfiguredSucceeded) {
      credentialsStore.setInitialBackfill2022Completed(true)
    }

    val hDaysCount = hoymilesSeries[PeriodGranularity.DAY]?.size ?: 0
    val xDaysCount = hyxiSeries[PeriodGranularity.DAY]?.size ?: 0
    val hMonthsCount = hoymilesSeries[PeriodGranularity.MONTH]?.size ?: 0
    val xMonthsCount = hyxiSeries[PeriodGranularity.MONTH]?.size ?: 0
    val lDaysCount = livoltekResult.dailySamples.size
    val lMonthsCount = livoltekResult.monthlySamples.size
    val livoltekSuffix =
      if (runLivoltek) " · Livoltek ($lDaysCount dias, $lMonthsCount meses)" else ""
    val tuyaSuffix =
      if (runTuya) " · Tuya ($tCount dias)" else ""
    val message =
      when (plan) {
        is HistorySyncPlan.FullBackfillFromYear ->
          if (hDaysCount > 0 || xDaysCount > 0 || hMonthsCount > 0 || xMonthsCount > 0 || lCount > 0 || tCount > 0) {
            "Carga inicial (desde ${plan.startYear}): Hoymiles ($hDaysCount dias, $hMonthsCount meses) · HYXI ($xDaysCount dias, $xMonthsCount meses)$livoltekSuffix$tuyaSuffix"
          } else {
            "Sem séries retornadas na carga inicial."
          }
        is HistorySyncPlan.IncrementalTodayAndYesterday -> {
          val yLabel = "${plan.yesterdayIso.takeLast(2)}/${plan.yesterdayIso.substring(5, 7)}"
          val tLabel = "${plan.todayIso.takeLast(2)}/${plan.todayIso.substring(5, 7)}"
          if (hDaysCount > 0 || xDaysCount > 0 || hMonthsCount > 0 || xMonthsCount > 0 || lCount > 0 || tCount > 0) {
            "Atualização ($yLabel e $tLabel): Hoymiles ($hDaysCount dias) · HYXI ($xDaysCount dias)" +
              (if (runLivoltek) " · Livoltek ($lDaysCount dias)" else "") +
              (if (runTuya) " · Tuya ($tCount dias)" else "")
          } else {
            "Sem novos dados para $yLabel e $tLabel."
          }
        }
        is HistorySyncPlan.SpecificPeriod ->
          if (hDaysCount > 0 || xDaysCount > 0 || hMonthsCount > 0 || xMonthsCount > 0 || lCount > 0 || tCount > 0) {
            "Histórico: Hoymiles ($hDaysCount dias, $hMonthsCount meses) · HYXI ($xDaysCount dias, $xMonthsCount meses)$livoltekSuffix$tuyaSuffix"
          } else {
            "Sem séries retornadas pelas APIs."
          }
      }
    val combinedDiagnostic =
      listOf(hoymilesResult.diagnostic, hyxiResult.diagnostic, livoltekResult.diagnostic, tuyaDiagnostic)
        .filter { it.isNotBlank() }
        .joinToString("\n\n")
        .takeIf { it.isNotBlank() }

    HistorySyncOutcome(
      hoymilesPointsSynced = hCount,
      hyxiPointsSynced = xCount,
      statusMessage = message,
      diagnosticDetails = combinedDiagnostic,
      livoltekPointsSynced = lCount,
      tuyaDaysSynced = tCount,
    )
  }

  /**
   * Explicit sequential backfill triggered from Settings screen with real-time progress bar updates:
   * - Hoymiles: monthly & daily since Jan 2022
   * - HYXI: monthly & daily since Jan 2022
   * - Livoltek: monthly & daily since Jan 2022
   * - Tuya: last 7 days (D-6..D) via report-logs start/end windows
   */
  suspend fun runInitialHistoricalBackfill(): HistorySyncOutcome {
    val credentials = credentialsStore.getCredentials()
    if (!credentials.hasAnyConfigured) {
      _historyBackfillProgress.value =
        HistoryBackfillProgress(
          isRunning = false,
          progress = 0f,
          stepLabel = "",
          resultMessage = "Configure ao menos uma integração antes de iniciar a carga histórica.",
          isError = true,
        )
      return HistorySyncOutcome(0, 0, "Nenhuma integração configurada.")
    }

    val now = System.currentTimeMillis()
    val plan = HistorySyncPlan.FullBackfillFromYear(INITIAL_BACKFILL_START_YEAR)
    var hoymilesResult = SourceSeriesResult(succeeded = true)
    var hyxiResult = SourceSeriesResult(succeeded = true)
    var livoltekResult = LivoltekHistoryResult(succeeded = true)
    var tuyaDailyMap: Map<String, TuyaDailyTotals> = emptyMap()
    var tuyaSucceeded = true
    var tuyaErrorMsg: String? = null

    try {
      // 1. Hoymiles (2022 -> today)
      if (credentials.isHoymilesConfigured) {
        _historyBackfillProgress.value =
          HistoryBackfillProgress(
            isRunning = true,
            progress = 0.08f,
            stepLabel = "Baixando histórico Hoymiles (2022 até hoje)…",
          )
        hoymilesResult = fetchHoymilesHistoricalSeries(credentials = credentials, plan = plan)
      }
      _historyBackfillProgress.value =
        HistoryBackfillProgress(
          isRunning = true,
          progress = 0.35f,
          stepLabel = "Hoymiles concluído. Preparando HYXI…",
        )

      // 2. HYXI (2022 -> today)
      if (credentials.isHyxiConfigured) {
        _historyBackfillProgress.value =
          HistoryBackfillProgress(
            isRunning = true,
            progress = 0.40f,
            stepLabel = "Baixando histórico HYXI (2022 até hoje)…",
          )
        hyxiResult = fetchHyxiHistoricalSeries(credentials = credentials, plan = plan)
      }
      _historyBackfillProgress.value =
        HistoryBackfillProgress(
          isRunning = true,
          progress = 0.65f,
          stepLabel = "HYXI concluído. Preparando Livoltek…",
        )

      // 3. Livoltek (2022 -> today)
      if (credentials.isLivoltekConfigured) {
        _historyBackfillProgress.value =
          HistoryBackfillProgress(
            isRunning = true,
            progress = 0.70f,
            stepLabel = "Baixando histórico Wallbox Livoltek (2022 até hoje)…",
          )
        livoltekResult = fetchLivoltekHistoricalSeries(credentials = credentials, plan = plan)
      }
      _historyBackfillProgress.value =
        HistoryBackfillProgress(
          isRunning = true,
          progress = 0.85f,
          stepLabel = "Livoltek concluído. Calculando últimos 7 dias Tuya…",
        )

      // 4. Tuya (last 7 days via report-logs)
      if (credentials.isTuyaConfigured) {
        val tuyaOutcome =
          fetchTuyaRealtimeAndRecentDays(
            credentials = credentials,
            daysCount = TUYA_BACKFILL_DAYS,
            nowMillis = now,
            includeRealtime = true,
          )
        when (tuyaOutcome) {
          is TuyaFetchOutcome.Success -> {
            tuyaDailyMap = tuyaOutcome.dailyTotals
            tuyaSucceeded = true
          }
          is TuyaFetchOutcome.Error -> {
            tuyaSucceeded = false
            tuyaErrorMsg = tuyaOutcome.message
          }
          TuyaFetchOutcome.NotConfigured -> Unit
        }
      }

      // 5. Consolidate Room database
      _historyBackfillProgress.value =
        HistoryBackfillProgress(
          isRunning = true,
          progress = 0.94f,
          stepLabel = "Consolidando totais diários, mensais e anuais no banco local…",
        )
      persistHistoricalResults(
        hoymilesSeries = hoymilesResult.series,
        hyxiSeries = hyxiResult.series,
        livoltekResult = livoltekResult,
        tuyaDailyMap = tuyaDailyMap,
        nowMillis = now,
      )
      credentialsStore.setLastHistoryBackfillMillis(now)

      val allOk =
        (!credentials.isHoymilesConfigured || hoymilesResult.succeeded) &&
          (!credentials.isHyxiConfigured || hyxiResult.succeeded) &&
          (!credentials.isLivoltekConfigured || livoltekResult.succeeded) &&
          (!credentials.isTuyaConfigured || tuyaSucceeded)
      if (allOk) {
        credentialsStore.setInitialBackfill2022Completed(true)
      }

      val hDays = hoymilesResult.series[PeriodGranularity.DAY]?.size ?: 0
      val xDays = hyxiResult.series[PeriodGranularity.DAY]?.size ?: 0
      val lDays = livoltekResult.dailySamples.size
      val tDays = tuyaDailyMap.size
      val summaryParts = buildList {
        if (credentials.isHoymilesConfigured) add("Hoymiles: $hDays dias")
        if (credentials.isHyxiConfigured) add("HYXI: $xDays dias")
        if (credentials.isLivoltekConfigured) add("Livoltek: $lDays dias")
        if (credentials.isTuyaConfigured) {
          add(if (tuyaSucceeded) "Tuya: $tDays dias" else "Tuya: erro (${tuyaErrorMsg ?: "falha"})")
        }
      }
      val msg =
        if (allOk) {
          "Carga histórica concluída! ${summaryParts.joinToString(" · ")}"
        } else {
          "Carga parcial concluída. ${summaryParts.joinToString(" · ")}"
        }

      _historyBackfillProgress.value =
        HistoryBackfillProgress(
          isRunning = false,
          progress = 1f,
          stepLabel = "Concluído",
          resultMessage = msg,
          isError = !allOk,
        )

      return HistorySyncOutcome(
        hoymilesPointsSynced = hDays,
        hyxiPointsSynced = xDays,
        statusMessage = msg,
        livoltekPointsSynced = lDays,
        tuyaDaysSynced = tDays,
      )
    } catch (ce: CancellationException) {
      _historyBackfillProgress.value = HistoryBackfillProgress()
      throw ce
    } catch (e: Exception) {
      val msg = "Falha na carga histórica: ${e.message ?: e::class.java.simpleName}"
      _historyBackfillProgress.value =
        HistoryBackfillProgress(
          isRunning = false,
          progress = 0f,
          stepLabel = "",
          resultMessage = msg,
          isError = true,
        )
      return HistorySyncOutcome(0, 0, msg)
    }
  }

  private suspend fun persistHistoricalResults(
    hoymilesSeries: Map<PeriodGranularity, Map<String, Double>>,
    hyxiSeries: Map<PeriodGranularity, Map<String, Double>>,
    livoltekResult: LivoltekHistoryResult,
    tuyaDailyMap: Map<String, TuyaDailyTotals>,
    nowMillis: Long,
  ) {
    val todayIsoForFilter = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
    periodSyncMutex.withLock {
      val hoymilesDayMap = hoymilesSeries[PeriodGranularity.DAY].orEmpty().filterKeys { it <= todayIsoForFilter }
      val hyxiDayMap = hyxiSeries[PeriodGranularity.DAY].orEmpty().filterKeys { it <= todayIsoForFilter }
      val livoltekDayMap = livoltekResult.dailySamples.filterKeys { it <= todayIsoForFilter }
      val filteredTuyaDayMap = tuyaDailyMap.filterKeys { it <= todayIsoForFilter }
      val existingDailyMap = dailyHistoryDao.getAll().associateBy { it.date }
      val allDailyDates =
        (hoymilesDayMap.keys + hyxiDayMap.keys + livoltekDayMap.keys + filteredTuyaDayMap.keys)
          .toSortedSet()
      if (allDailyDates.isNotEmpty()) {
        val dailyEntities =
          allDailyDates.map { dateIso ->
            val existing = existingDailyMap[dateIso]
            val finalH = hoymilesDayMap[dateIso] ?: existing?.hoymilesKwh ?: 0.0
            val finalX = hyxiDayMap[dateIso] ?: existing?.hyxiKwh ?: 0.0
            val lSample = livoltekDayMap[dateIso]
            val finalL = lSample?.chargeEnergyKwh ?: existing?.livoltekKwh ?: 0.0
            val finalLCharges = lSample?.chargeNum ?: existing?.livoltekCharges ?: 0
            val tSample = filteredTuyaDayMap[dateIso]
            val finalTImp = tSample?.importKwh ?: existing?.tuyaImportKwh ?: 0.0
            val finalTExp = tSample?.exportKwh ?: existing?.tuyaExportKwh ?: 0.0
            DailyHistoryEntity(
              date = dateIso,
              hoymilesKwh = finalH,
              hyxiKwh = finalX,
              totalKwh = finalH + finalX,
              updatedAt = nowMillis,
              livoltekKwh = finalL,
              livoltekCharges = finalLCharges,
              tuyaImportKwh = finalTImp,
              tuyaExportKwh = finalTExp,
            )
          }
        dailyHistoryDao.upsertAll(dailyEntities)
      }

      for (granularity in PeriodGranularity.entries) {
        val hMap = hoymilesSeries[granularity].orEmpty()
        val xMap = hyxiSeries[granularity].orEmpty()
        val lMap =
          when (granularity) {
            PeriodGranularity.DAY -> livoltekResult.dailySamples
            PeriodGranularity.MONTH -> livoltekResult.monthlySamples
            PeriodGranularity.YEAR -> emptyMap()
          }
        val tMap =
          if (granularity == PeriodGranularity.DAY) filteredTuyaDayMap else emptyMap()

        val allDates =
          (hMap.keys + xMap.keys + lMap.keys + tMap.keys)
            .filter { granularity != PeriodGranularity.DAY || it <= todayIsoForFilter }
            .toSortedSet()
        for (dateIso in allDates) {
          val hVal = hMap[dateIso]
          val xVal = xMap[dateIso]
          val lSample = lMap[dateIso]
          val tSample = tMap[dateIso]
          mergeAndUpsertPeriod(
            granularity = granularity,
            dateIso = dateIso,
            hoymilesKwh = hVal,
            hyxiKwh = xVal,
            livoltekKwh = lSample?.chargeEnergyKwh,
            livoltekCharges = lSample?.chargeNum,
            tuyaImportKwh = tSample?.importKwh,
            tuyaExportKwh = tSample?.exportKwh,
            nowMillis = nowMillis,
          )
        }
      }

      // Roll up local daily -> monthly and monthly -> yearly (including Tuya monthly/yearly sums)
      rollupLocalPeriods(nowMillis)
    }
  }

  private suspend fun upsertIncrementalPeriods(
    hoymilesOk: PlantFetchOutcome.Success?,
    hyxiOk: PlantFetchOutcome.Success?,
    livoltekOk: LivoltekFetchOutcome.Success? = null,
    tuyaOk: TuyaFetchOutcome.Success? = null,
    hoymilesQuickDays: Map<String, Double> = emptyMap(),
    hyxiQuickDays: Map<String, Double> = emptyMap(),
    yesterdayIso: String,
    todayIso: String,
    nowMillis: Long,
  ) {
    periodSyncMutex.withLock {
      val nowDate = Date(nowMillis)
      val monthIso = todayIso.take(7)
      val yearIso = todayIso.take(4)
      val targetDates = linkedSetOf(yesterdayIso, todayIso)

      val livoltekByDate =
        livoltekOk?.dailySamples
          ?.filter { it.dateTime in targetDates }
          ?.let { LivoltekChargingSampleResponse.aggregateByDate(it) }
          .orEmpty()
      val tuyaByDate = tuyaOk?.dailyTotals.orEmpty()

      // Strictly update D and D-1 records across all 4 sources without clobbering unconfigured/failed sources
      for (dateIso in targetDates) {
        val existingDay = dailyHistoryDao.getByDate(dateIso)
        val hVal =
          if (dateIso == todayIso) hoymilesQuickDays[dateIso] ?: hoymilesOk?.energyTodayKwh
          else hoymilesQuickDays[dateIso]
        val xVal =
          if (dateIso == todayIso) hyxiQuickDays[dateIso] ?: hyxiOk?.energyTodayKwh
          else hyxiQuickDays[dateIso]
        val lSample = livoltekByDate[dateIso]
        val lEnergy = lSample?.chargeEnergyKwh ?: if (dateIso == todayIso) livoltekOk?.todayKwh else null
        val lCharges = lSample?.chargeNum ?: if (dateIso == todayIso) livoltekOk?.todayCharges else null
        val tSample = tuyaByDate[dateIso]

        if (hVal == null && xVal == null && lEnergy == null && tSample == null) continue

        val finalH = hVal ?: existingDay?.hoymilesKwh ?: 0.0
        val finalX = xVal ?: existingDay?.hyxiKwh ?: 0.0
        val finalL = lEnergy ?: existingDay?.livoltekKwh ?: 0.0
        val finalLCharges = lCharges ?: existingDay?.livoltekCharges ?: 0
        val finalTImp = tSample?.importKwh ?: existingDay?.tuyaImportKwh ?: 0.0
        val finalTExp = tSample?.exportKwh ?: existingDay?.tuyaExportKwh ?: 0.0

        dailyHistoryDao.upsert(
          DailyHistoryEntity(
            date = dateIso,
            hoymilesKwh = finalH,
            hyxiKwh = finalX,
            totalKwh = finalH + finalX,
            updatedAt = nowMillis,
            livoltekKwh = finalL,
            livoltekCharges = finalLCharges,
            tuyaImportKwh = finalTImp,
            tuyaExportKwh = finalTExp,
          )
        )
        mergeAndUpsertPeriod(
          granularity = PeriodGranularity.DAY,
          dateIso = dateIso,
          hoymilesKwh = hVal,
          hyxiKwh = xVal,
          livoltekKwh = lEnergy,
          livoltekCharges = lCharges,
          tuyaImportKwh = tSample?.importKwh,
          tuyaExportKwh = tSample?.exportKwh,
          nowMillis = nowMillis,
        )
      }

      // Recompute affected month(s) (includes previous month if D-1 crossed boundary)
      val affectedMonths = targetDates.map { it.take(7) }.distinct()
      for (mIso in affectedMonths) {
        val monthDays =
          energyPeriodDao.getByGranularityAndPrefix(PeriodGranularity.DAY.storageKey, mIso)
        val localHoymilesMonthSum =
          if (monthDays.any { it.hoymilesAvailable }) monthDays.sumOf { it.hoymilesKwh } else null
        val localHyxiMonthSum =
          if (monthDays.any { it.hyxiAvailable }) monthDays.sumOf { it.hyxiKwh } else null
        val localLivoltekMonthSum =
          if (monthDays.any { it.livoltekAvailable }) monthDays.sumOf { it.livoltekKwh } else null
        val localLivoltekMonthCharges =
          if (monthDays.any { it.livoltekAvailable }) monthDays.sumOf { it.livoltekCharges } else null
        val localTuyaImpMonthSum =
          if (monthDays.any { it.tuyaAvailable }) monthDays.sumOf { it.tuyaImportKwh } else null
        val localTuyaExpMonthSum =
          if (monthDays.any { it.tuyaAvailable }) monthDays.sumOf { it.tuyaExportKwh } else null

        val isCurrentMonth = mIso == monthIso
        val resolvedHoymilesMonth =
          combineBestTotal(if (isCurrentMonth) hoymilesOk?.energyMonthKwh else null, localHoymilesMonthSum)
        val resolvedHyxiMonth =
          combineBestTotal(if (isCurrentMonth) hyxiOk?.energyMonthKwh else null, localHyxiMonthSum)
        val resolvedLivoltekMonth =
          combineBestTotal(if (isCurrentMonth) livoltekOk?.monthKwh else null, localLivoltekMonthSum)
        val resolvedLivoltekMonthCharges =
          when {
            isCurrentMonth && livoltekOk != null && localLivoltekMonthCharges != null ->
              maxOf(livoltekOk.monthCharges, localLivoltekMonthCharges)
            isCurrentMonth && livoltekOk != null -> livoltekOk.monthCharges
            else -> localLivoltekMonthCharges
          }

        mergeAndUpsertPeriod(
          granularity = PeriodGranularity.MONTH,
          dateIso = mIso,
          hoymilesKwh = resolvedHoymilesMonth,
          hyxiKwh = resolvedHyxiMonth,
          livoltekKwh = resolvedLivoltekMonth,
          livoltekCharges = resolvedLivoltekMonthCharges,
          tuyaImportKwh = localTuyaImpMonthSum,
          tuyaExportKwh = localTuyaExpMonthSum,
          nowMillis = nowMillis,
        )
      }

      // Recompute affected year(s)
      val affectedYears = targetDates.map { it.take(4) }.distinct()
      for (yIso in affectedYears) {
        val yearMonths =
          energyPeriodDao.getByGranularityAndPrefix(PeriodGranularity.MONTH.storageKey, yIso)
        val localHoymilesYearSum =
          if (yearMonths.any { it.hoymilesAvailable }) yearMonths.sumOf { it.hoymilesKwh } else null
        val localHyxiYearSum =
          if (yearMonths.any { it.hyxiAvailable }) yearMonths.sumOf { it.hyxiKwh } else null
        val localLivoltekYearSum =
          if (yearMonths.any { it.livoltekAvailable }) yearMonths.sumOf { it.livoltekKwh } else null
        val localLivoltekYearCharges =
          if (yearMonths.any { it.livoltekAvailable }) yearMonths.sumOf { it.livoltekCharges } else null
        val localTuyaImpYearSum =
          if (yearMonths.any { it.tuyaAvailable }) yearMonths.sumOf { it.tuyaImportKwh } else null
        val localTuyaExpYearSum =
          if (yearMonths.any { it.tuyaAvailable }) yearMonths.sumOf { it.tuyaExportKwh } else null

        val isCurrentYear = yIso == yearIso
        val resolvedHoymilesYear =
          combineBestTotal(if (isCurrentYear) hoymilesOk?.energyYearKwh else null, localHoymilesYearSum)
        val resolvedHyxiYear =
          combineBestTotal(if (isCurrentYear) hyxiOk?.energyYearKwh else null, localHyxiYearSum)

        mergeAndUpsertPeriod(
          granularity = PeriodGranularity.YEAR,
          dateIso = yIso,
          hoymilesKwh = resolvedHoymilesYear,
          hyxiKwh = resolvedHyxiYear,
          livoltekKwh = localLivoltekYearSum,
          livoltekCharges = localLivoltekYearCharges,
          tuyaImportKwh = localTuyaImpYearSum,
          tuyaExportKwh = localTuyaExpYearSum,
          nowMillis = nowMillis,
        )
      }
      val _unused = nowDate
    }
  }

  private suspend fun rollupLocalPeriods(nowMillis: Long) {
    val allDays = energyPeriodDao.getByGranularityAndPrefix(PeriodGranularity.DAY.storageKey, "")
    val daysByMonth = allDays.groupBy { it.dateIso.take(7) }
    for ((monthIso, days) in daysByMonth) {
      if (monthIso.length != 7) continue
      val hSum = if (days.any { it.hoymilesAvailable }) days.sumOf { it.hoymilesKwh } else null
      val xSum = if (days.any { it.hyxiAvailable }) days.sumOf { it.hyxiKwh } else null
      val lSum = if (days.any { it.livoltekAvailable }) days.sumOf { it.livoltekKwh } else null
      val lChargesSum = if (days.any { it.livoltekAvailable }) days.sumOf { it.livoltekCharges } else null
      val tImpSum = if (days.any { it.tuyaAvailable }) days.sumOf { it.tuyaImportKwh } else null
      val tExpSum = if (days.any { it.tuyaAvailable }) days.sumOf { it.tuyaExportKwh } else null
      val existing =
        energyPeriodDao.getByKey(EnergyPeriodEntity.buildKey(PeriodGranularity.MONTH, monthIso))
      val bestH = combineBestTotal(existing?.takeIf { it.hoymilesAvailable }?.hoymilesKwh, hSum)
      val bestX = combineBestTotal(existing?.takeIf { it.hyxiAvailable }?.hyxiKwh, xSum)
      val bestL = combineBestTotal(existing?.takeIf { it.livoltekAvailable }?.livoltekKwh, lSum)
      val bestLCharges =
        when {
          existing?.livoltekAvailable == true && lChargesSum != null ->
            maxOf(existing.livoltekCharges, lChargesSum)
          existing?.livoltekAvailable == true -> existing.livoltekCharges
          else -> lChargesSum
        }
      mergeAndUpsertPeriod(
        granularity = PeriodGranularity.MONTH,
        dateIso = monthIso,
        hoymilesKwh = bestH,
        hyxiKwh = bestX,
        livoltekKwh = bestL,
        livoltekCharges = bestLCharges,
        tuyaImportKwh = tImpSum,
        tuyaExportKwh = tExpSum,
        nowMillis = nowMillis,
      )
    }

    val allMonths =
      energyPeriodDao.getByGranularityAndPrefix(PeriodGranularity.MONTH.storageKey, "")
    val monthsByYear = allMonths.groupBy { it.dateIso.take(4) }
    for ((yearIso, months) in monthsByYear) {
      if (yearIso.length != 4) continue
      val hSum = if (months.any { it.hoymilesAvailable }) months.sumOf { it.hoymilesKwh } else null
      val xSum = if (months.any { it.hyxiAvailable }) months.sumOf { it.hyxiKwh } else null
      val lSum = if (months.any { it.livoltekAvailable }) months.sumOf { it.livoltekKwh } else null
      val lChargesSum = if (months.any { it.livoltekAvailable }) months.sumOf { it.livoltekCharges } else null
      val tImpSum = if (months.any { it.tuyaAvailable }) months.sumOf { it.tuyaImportKwh } else null
      val tExpSum = if (months.any { it.tuyaAvailable }) months.sumOf { it.tuyaExportKwh } else null
      val existing =
        energyPeriodDao.getByKey(EnergyPeriodEntity.buildKey(PeriodGranularity.YEAR, yearIso))
      val bestH = combineBestTotal(existing?.takeIf { it.hoymilesAvailable }?.hoymilesKwh, hSum)
      val bestX = combineBestTotal(existing?.takeIf { it.hyxiAvailable }?.hyxiKwh, xSum)
      val bestL = combineBestTotal(existing?.takeIf { it.livoltekAvailable }?.livoltekKwh, lSum)
      val bestLCharges =
        when {
          existing?.livoltekAvailable == true && lChargesSum != null ->
            maxOf(existing.livoltekCharges, lChargesSum)
          existing?.livoltekAvailable == true -> existing.livoltekCharges
          else -> lChargesSum
        }
      mergeAndUpsertPeriod(
        granularity = PeriodGranularity.YEAR,
        dateIso = yearIso,
        hoymilesKwh = bestH,
        hyxiKwh = bestX,
        livoltekKwh = bestL,
        livoltekCharges = bestLCharges,
        tuyaImportKwh = tImpSum,
        tuyaExportKwh = tExpSum,
        nowMillis = nowMillis,
      )
    }
  }

  private suspend fun mergeAndUpsertPeriod(
    granularity: PeriodGranularity,
    dateIso: String,
    hoymilesKwh: Double?,
    hyxiKwh: Double?,
    livoltekKwh: Double? = null,
    livoltekCharges: Int? = null,
    tuyaImportKwh: Double? = null,
    tuyaExportKwh: Double? = null,
    nowMillis: Long,
  ) {
    if (
      hoymilesKwh == null &&
        hyxiKwh == null &&
        livoltekKwh == null &&
        tuyaImportKwh == null &&
        tuyaExportKwh == null
    ) return
    val key = EnergyPeriodEntity.buildKey(granularity, dateIso)
    val existing = energyPeriodDao.getByKey(key)

    val finalH = hoymilesKwh ?: existing?.hoymilesKwh ?: 0.0
    val finalX = hyxiKwh ?: existing?.hyxiKwh ?: 0.0
    val finalL = livoltekKwh ?: existing?.livoltekKwh ?: 0.0
    val finalLCharges = livoltekCharges ?: existing?.livoltekCharges ?: 0
    val finalTImp = tuyaImportKwh ?: existing?.tuyaImportKwh ?: 0.0
    val finalTExp = tuyaExportKwh ?: existing?.tuyaExportKwh ?: 0.0
    val hAvailable = (hoymilesKwh != null) || (existing?.hoymilesAvailable == true)
    val xAvailable = (hyxiKwh != null) || (existing?.hyxiAvailable == true)
    val lAvailable = (livoltekKwh != null) || (existing?.livoltekAvailable == true)
    val tAvailable =
      (tuyaImportKwh != null || tuyaExportKwh != null) || (existing?.tuyaAvailable == true)

    energyPeriodDao.upsert(
      EnergyPeriodEntity(
        periodKey = key,
        granularity = granularity.storageKey,
        dateIso = dateIso,
        hoymilesKwh = finalH,
        hyxiKwh = finalX,
        totalKwh = finalH + finalX,
        hoymilesAvailable = hAvailable,
        hyxiAvailable = xAvailable,
        updatedAtMillis = nowMillis,
        livoltekKwh = finalL,
        livoltekCharges = finalLCharges,
        livoltekAvailable = lAvailable,
        tuyaImportKwh = finalTImp,
        tuyaExportKwh = finalTExp,
        tuyaAvailable = tAvailable,
      )
    )
  }

  private fun combineBestTotal(apiValue: Double?, localSum: Double?): Double? {
    return when {
      apiValue != null && localSum != null -> maxOf(apiValue, localSum)
      apiValue != null -> apiValue
      else -> localSum
    }
  }

  private data class MonthDateRange(
    val yearMonth: String,
    val startDate: String,
    val endDate: String,
  )

  private fun buildMonthDateRange(yearMonth: String, todayCal: Calendar = Calendar.getInstance()): MonthDateRange {
    val parts = yearMonth.split("-")
    val y = parts.getOrNull(0)?.toIntOrNull() ?: todayCal.get(Calendar.YEAR)
    val m = (parts.getOrNull(1)?.toIntOrNull() ?: (todayCal.get(Calendar.MONTH) + 1)).coerceIn(1, 12)
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val cal =
      Calendar.getInstance().apply {
        set(Calendar.YEAR, y)
        set(Calendar.MONTH, m - 1)
        set(Calendar.DAY_OF_MONTH, 1)
      }
    val start = sdf.format(cal.time)
    val isCurrentOrFutureMonth =
      y > todayCal.get(Calendar.YEAR) ||
        (y == todayCal.get(Calendar.YEAR) && (m - 1) >= todayCal.get(Calendar.MONTH))
    val end =
      if (isCurrentOrFutureMonth && y == todayCal.get(Calendar.YEAR) && (m - 1) == todayCal.get(Calendar.MONTH)) {
        sdf.format(todayCal.time)
      } else {
        cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
        sdf.format(cal.time)
      }
    val normalizedYm = "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}"
    return MonthDateRange(yearMonth = normalizedYm, startDate = start, endDate = end)
  }

  private suspend fun fetchHoymilesHistoricalSeries(
    credentials: SolarCredentials,
    plan: HistorySyncPlan,
  ): SourceSeriesResult {
    val stationId = credentials.hoymilesStationId.trim().toLongOrNull()
      ?: return SourceSeriesResult(diagnostic = "[Hoymiles] Station ID inválido")
    val result = mutableMapOf<PeriodGranularity, MutableMap<String, Double>>()
    for (g in PeriodGranularity.entries) result[g] = LinkedHashMap()
    val diag = StringBuilder("[Hoymiles History sid=$stationId]\n")
    var anyHttpSuccess = false

    return try {
      var token = getOrLoginHoymilesToken(credentials, forceRefresh = false)
      val nowCal = Calendar.getInstance()
      val currentYear = nowCal.get(Calendar.YEAR)
      val currentMonthNum = nowCal.get(Calendar.MONTH) + 1

      val yearsToFetch: List<String> =
        when (plan) {
          is HistorySyncPlan.FullBackfillFromYear ->
            (plan.startYear..currentYear).map { it.toString().padStart(4, '0') }
          is HistorySyncPlan.IncrementalTodayAndYesterday ->
            listOf(plan.yesterdayIso.take(4), plan.todayIso.take(4)).distinct()
          is HistorySyncPlan.SpecificPeriod ->
            listOfNotNull(
              plan.yearIso?.take(4)?.filter { it.isDigit() }?.takeIf { it.length == 4 }
                ?: plan.monthIso?.take(4)?.takeIf { it.length == 4 }
                ?: SimpleDateFormat("yyyy", Locale.US).format(nowCal.time)
            )
        }

      val monthsNeedingDaily = linkedSetOf<String>()

      // 1. Fetch annual monthly breakdown(s) first
      for (yearReqDate in yearsToFetch) {
        var yearHttpCode = 0
        var yearBytes: ByteArray? = null
        try {
          val resp = networkClients.hoymilesApiService.countEqByMonthOfYear(
            token = token,
            request = HoymilesProtobufHistoryRequest(sid = stationId, date = yearReqDate, pbVer = 1)
          )
          yearHttpCode = resp.code()
          if (resp.isSuccessful) {
            yearBytes = resp.body()?.bytes()
          }
        } catch (e: Exception) {
          diag.appendLine("count_eq_by_month_of_year($yearReqDate) err=${e.message}")
        }

        if (yearHttpCode == 401 || (yearBytes != null && yearBytes.isEmpty())) {
          token = getOrLoginHoymilesToken(credentials, forceRefresh = true)
          try {
            val resp = networkClients.hoymilesApiService.countEqByMonthOfYear(
              token = token,
              request = HoymilesProtobufHistoryRequest(sid = stationId, date = yearReqDate, pbVer = 1)
            )
            yearHttpCode = resp.code()
            if (resp.isSuccessful) {
              yearBytes = resp.body()?.bytes()
            }
          } catch (e: Exception) {
            diag.appendLine("count_eq_by_month_of_year retry err=${e.message}")
          }
        }

        val annualHttpOk = yearHttpCode in 200..299
        if (annualHttpOk) anyHttpSuccess = true
        val monthlyMap = if (yearBytes != null && yearBytes.isNotEmpty()) {
          HoymilesProtobufParser.parseAnnualProtobuf(yearBytes, yearReqDate)
        } else {
          emptyMap()
        }
        diag.appendLine("count_eq_by_month_of_year($yearReqDate): http=$yearHttpCode bytes=${yearBytes?.size ?: 0} parsed=${monthlyMap.size}")
        if (monthlyMap.isNotEmpty()) {
          result[PeriodGranularity.MONTH]?.putAll(monthlyMap)
          result[PeriodGranularity.YEAR]?.put(yearReqDate, monthlyMap.values.sum())
        }

        if (plan is HistorySyncPlan.FullBackfillFromYear) {
          val yInt = yearReqDate.toIntOrNull() ?: currentYear
          val maxMonth = if (yInt == currentYear) currentMonthNum else 12
          val hasAnyNonZeroInPastYear = yInt < currentYear && monthlyMap.values.any { it > 0.001 }
          if (!annualHttpOk || yInt == currentYear || hasAnyNonZeroInPastYear) {
            for (m in 1..maxMonth) {
              val ym = "$yearReqDate-${m.toString().padStart(2, '0')}"
              if (!annualHttpOk || yInt == currentYear || (monthlyMap[ym] ?: 0.0) > 0.001) {
                monthsNeedingDaily.add(ym)
              }
            }
          }
        }
      }

      // 2. Determine target months for daily sync based on plan
      when (plan) {
        is HistorySyncPlan.FullBackfillFromYear -> Unit // already populated above
        is HistorySyncPlan.IncrementalTodayAndYesterday -> {
          monthsNeedingDaily.add(plan.yesterdayIso.take(7))
          monthsNeedingDaily.add(plan.todayIso.take(7))
        }
        is HistorySyncPlan.SpecificPeriod -> {
          if (!plan.monthIso.isNullOrBlank()) {
            monthsNeedingDaily.add(plan.monthIso)
          }
        }
      }

      val incrementalDayFilter: Set<String>? =
        if (plan is HistorySyncPlan.IncrementalTodayAndYesterday) {
          setOf(plan.yesterdayIso, plan.todayIso)
        } else {
          null
        }

      for (ym in monthsNeedingDaily) {
        val reqDate = "$ym-01"
        var httpCode = 0
        var bytes: ByteArray? = null
        try {
          val resp = networkClients.hoymilesApiService.countEqByDayOfMonth(
            token = token,
            request = HoymilesProtobufHistoryRequest(sid = stationId, date = reqDate, pbVer = 1)
          )
          httpCode = resp.code()
          if (resp.isSuccessful) {
            bytes = resp.body()?.bytes()
          }
        } catch (e: Exception) {
          diag.appendLine("count_eq_by_day_of_month($ym) err=${e.message}")
        }

        if (httpCode == 401 || (bytes != null && bytes.isEmpty())) {
          token = getOrLoginHoymilesToken(credentials, forceRefresh = true)
          try {
            val resp = networkClients.hoymilesApiService.countEqByDayOfMonth(
              token = token,
              request = HoymilesProtobufHistoryRequest(sid = stationId, date = reqDate, pbVer = 1)
            )
            httpCode = resp.code()
            if (resp.isSuccessful) {
              bytes = resp.body()?.bytes()
            }
          } catch (e: Exception) {
            diag.appendLine("count_eq_by_day_of_month retry err=${e.message}")
          }
        }

        if (httpCode in 200..299) anyHttpSuccess = true
        val parsedDailyMap = if (bytes != null && bytes.isNotEmpty()) {
          HoymilesProtobufParser.parseMonthlyProtobuf(bytes, ym)
        } else {
          emptyMap()
        }
        val dailyMap =
          if (incrementalDayFilter != null) {
            parsedDailyMap.filterKeys { it in incrementalDayFilter }
          } else {
            parsedDailyMap
          }
        diag.appendLine("count_eq_by_day_of_month($ym): http=$httpCode bytes=${bytes?.size ?: 0} parsed=${dailyMap.size}")
        if (dailyMap.isNotEmpty()) {
          result[PeriodGranularity.DAY]?.putAll(dailyMap)
        }
      }

      // 3. Seed current day / month / year from real data if available
      val realResp = runCatching {
        networkClients.hoymilesApiService.getStationRealData(
          token = token,
          request = HoymilesRealDataRequest(sid = stationId),
        )
      }.getOrNull()
      val realData = realResp?.takeIf { it.status == "0" }?.extractRealData()
      if (realData != null) {
        anyHttpSuccess = true
        val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(nowCal.time)
        val monthIso = SimpleDateFormat("yyyy-MM", Locale.US).format(nowCal.time)
        val yearIso = SimpleDateFormat("yyyy", Locale.US).format(nowCal.time)
        realData.todayEqWh?.trim()?.toDoubleOrNull()?.let {
          result[PeriodGranularity.DAY]?.putIfAbsent(todayIso, it / 1000.0)
        }
        realData.monthEqWh?.trim()?.toDoubleOrNull()?.let {
          result[PeriodGranularity.MONTH]?.putIfAbsent(monthIso, it / 1000.0)
        }
        realData.yearEqWh?.trim()?.toDoubleOrNull()?.let {
          result[PeriodGranularity.YEAR]?.putIfAbsent(yearIso, it / 1000.0)
        }
      }

      SourceSeriesResult(
        series = result,
        diagnostic = diag.toString().trim(),
        succeeded = anyHttpSuccess,
      )
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      diag.appendLine("Exception: ${e::class.java.simpleName} ${e.message}")
      SourceSeriesResult(series = result, diagnostic = diag.toString().trim(), succeeded = false)
    }
  }

  private suspend fun fetchHyxiHistoricalSeries(
    credentials: SolarCredentials,
    plan: HistorySyncPlan,
  ): SourceSeriesResult {
    val result = mutableMapOf<PeriodGranularity, MutableMap<String, Double>>()
    for (g in PeriodGranularity.entries) result[g] = LinkedHashMap()
    val diag = StringBuilder("[HYXI History]\n")
    var anyStatSuccess = false

    return try {
      val service = networkClients.getHyxiApiService(credentials.hyxiBaseUrl)
      ensureHyxiToken(service = service, credentials = credentials, forceRefresh = false)

      var plantId = networkClients.hyxiAuthContext.lastPlantId?.trim()?.takeIf { it.isNotBlank() }
      var todayYieldFromQuery: Double? = null
      if (plantId == null) {
        val outcome = fetchHyxi(credentials)
        if (outcome is PlantFetchOutcome.Success) {
          plantId = outcome.plantId?.trim()?.takeIf { it.isNotBlank() }
          todayYieldFromQuery = outcome.energyTodayKwh
        } else if (outcome is PlantFetchOutcome.Error) {
          diag.appendLine("queryPlant fallback err: ${outcome.message}")
        }
      }

      if (plantId == null) {
        diag.appendLine("plantId ausente")
        return SourceSeriesResult(series = result, diagnostic = diag.toString().trim(), succeeded = false)
      }

      val nowCal = Calendar.getInstance()
      val currentYear = nowCal.get(Calendar.YEAR)
      val currentMonthNum = nowCal.get(Calendar.MONTH) + 1

      val yearsToFetch: List<String> =
        when (plan) {
          is HistorySyncPlan.FullBackfillFromYear ->
            (plan.startYear..currentYear).map { it.toString().padStart(4, '0') }
          is HistorySyncPlan.IncrementalTodayAndYesterday ->
            listOf(plan.yesterdayIso.take(4), plan.todayIso.take(4)).distinct()
          is HistorySyncPlan.SpecificPeriod ->
            listOfNotNull(
              plan.yearIso?.take(4)?.filter { it.isDigit() }?.takeIf { it.length == 4 }
                ?: plan.monthIso?.take(4)?.takeIf { it.length == 4 }
                ?: SimpleDateFormat("yyyy", Locale.US).format(nowCal.time)
            )
        }

      val monthsNeedingDaily = linkedSetOf<String>()

      // 1. Annual monthly breakdown(s) using regional postStat (timeType = "3", startTime = "yyyy")
      for (resolvedYear in yearsToFetch) {
        val (annualParsed, annualHost) =
          executeHyxiStat(
            service = service,
            credentials = credentials,
            plantId = plantId,
            timeType = "3",
            startTime = resolvedYear,
          )
        val annualBody = annualParsed.body
        val annualOk = annualParsed.isHttpOk && annualBody != null && annualBody.isSuccessful()
        if (annualOk) anyStatSuccess = true
        val monthlyMap = if (annualOk && annualBody != null) {
          annualBody.extractStatSeries(timeType = "3", gson = networkClients.apiGson)
            .ifEmpty { annualBody.extractMonthlyKwhMap(resolvedYear) }
        } else {
          emptyMap()
        }
        val annualRawPreview = (annualParsed.rawBody ?: annualParsed.rawError)?.replace("\n", " ")?.take(300) ?: "null"
        diag.appendLine("stat($annualHost month $resolvedYear): http=${annualParsed.httpCode} code=${annualBody?.code} parsed=${monthlyMap.size} raw=$annualRawPreview")
        if (monthlyMap.isNotEmpty()) {
          result[PeriodGranularity.MONTH]?.putAll(monthlyMap)
          result[PeriodGranularity.YEAR]?.put(resolvedYear, monthlyMap.values.sum())
        }

        if (plan is HistorySyncPlan.FullBackfillFromYear) {
          val yInt = resolvedYear.toIntOrNull() ?: currentYear
          val maxMonth = if (yInt == currentYear) currentMonthNum else 12
          val hasAnyNonZeroInPastYear = yInt < currentYear && monthlyMap.values.any { it > 0.001 }
          if (!annualOk || yInt == currentYear || hasAnyNonZeroInPastYear) {
            for (m in 1..maxMonth) {
              val ym = "$resolvedYear-${m.toString().padStart(2, '0')}"
              if (!annualOk || yInt == currentYear || (monthlyMap[ym] ?: 0.0) > 0.001) {
                monthsNeedingDaily.add(ym)
              }
            }
          }
        }
      }

      // 2. Daily breakdown per required month using regional postStat (timeType = "2", startTime = "yyyy-MM")
      when (plan) {
        is HistorySyncPlan.FullBackfillFromYear -> Unit
        is HistorySyncPlan.IncrementalTodayAndYesterday -> {
          monthsNeedingDaily.add(plan.yesterdayIso.take(7))
          monthsNeedingDaily.add(plan.todayIso.take(7))
        }
        is HistorySyncPlan.SpecificPeriod -> {
          if (!plan.monthIso.isNullOrBlank()) {
            monthsNeedingDaily.add(plan.monthIso)
          }
        }
      }

      val incrementalDayFilter: Set<String>? =
        if (plan is HistorySyncPlan.IncrementalTodayAndYesterday) {
          setOf(plan.yesterdayIso, plan.todayIso)
        } else {
          null
        }

      for (ym in monthsNeedingDaily) {
        val range = buildMonthDateRange(ym, nowCal)
        val (parsed, hostUsed) =
          executeHyxiStat(
            service = service,
            credentials = credentials,
            plantId = plantId,
            timeType = "2",
            startTime = ym,
          )
        val body = parsed.body
        val monthOk = parsed.isHttpOk && body != null && body.isSuccessful()
        if (monthOk) anyStatSuccess = true
        val parsedDailyMap = if (monthOk && body != null) {
          body.extractStatSeries(timeType = "2", gson = networkClients.apiGson)
            .ifEmpty { body.extractDailyKwhMap(fallbackEndDate = range.endDate) }
        } else {
          emptyMap()
        }
        val dailyMap =
          if (incrementalDayFilter != null) {
            parsedDailyMap.filterKeys { it in incrementalDayFilter }
          } else {
            parsedDailyMap
          }
        val rawPreview = (parsed.rawBody ?: parsed.rawError)?.replace("\n", " ")?.take(300) ?: "null"
        diag.appendLine("stat($hostUsed day $ym): http=${parsed.httpCode} code=${body?.code} parsed=${dailyMap.size} raw=$rawPreview")
        if (dailyMap.isNotEmpty()) {
          result[PeriodGranularity.DAY]?.putAll(dailyMap)
        }
      }

      val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(nowCal.time)
      if (todayYieldFromQuery != null) {
        result[PeriodGranularity.DAY]?.putIfAbsent(todayIso, todayYieldFromQuery)
      }

      SourceSeriesResult(
        series = result,
        diagnostic = diag.toString().trim(),
        succeeded = anyStatSuccess,
      )
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      diag.appendLine("Exception: ${e::class.java.simpleName} ${e.message}")
      SourceSeriesResult(series = result, diagnostic = diag.toString().trim(), succeeded = false)
    }
  }

  private suspend fun executeHyxiStat(
    service: HyxiApiService,
    credentials: SolarCredentials,
    plantId: String,
    timeType: String,
    startTime: String,
    content: Int = 2,
  ): Pair<ParsedHyxiResponse<HyxiPlantEnergyStatisticsResponse>, String> {
    fun makeBody(): RequestBody {
      val rawJson = """{"plantId":"$plantId","timeType":"$timeType","startTime":"$startTime","content":$content}"""
      return rawJson.toRequestBody("application/json; charset=utf-8".toMediaType())
    }

    val authContext = networkClients.hyxiAuthContext
    val isEu =
      authContext.lastQueryPlantHost == "fra.hyxicloud.com" ||
        (authContext.lastQueryPlantHost == null &&
          credentials.hyxiNodeCode.trim().equals("EU", ignoreCase = true))

    val primaryUrl = if (isEu) HyxiApiService.EU_PLANT_STAT_URL else HyxiApiService.WWW_PLANT_STAT_URL
    val primaryHost = if (isEu) "fra.hyxicloud.com" else "www.hyxicloud.com"
    val primaryPubUrl = if (isEu) HyxiApiService.FRA_PUBLIC_KEY_URL else HyxiApiService.DEFAULT_PUBLIC_KEY_URL

    val fallbackUrl = if (isEu) HyxiApiService.WWW_PLANT_STAT_URL else HyxiApiService.EU_PLANT_STAT_URL
    val fallbackHost = if (isEu) "www.hyxicloud.com" else "fra.hyxicloud.com"
    val fallbackPubUrl = if (isEu) HyxiApiService.DEFAULT_PUBLIC_KEY_URL else HyxiApiService.FRA_PUBLIC_KEY_URL

    // 1. Reutiliza a chave pública já obtida pelo queryPlant ou busca apenas se ainda não houver para o host
    if (!authContext.hasValidPublicKey(primaryHost)) {
      fetchAndStorePublicKey(
        service = service,
        credentials = credentials,
        publicKeyUrl = primaryPubUrl,
        targetHost = primaryHost,
      )
    }

    var parsed = parseHyxiRawStatResponse(service.postStat(url = primaryUrl, body = makeBody()))
    var usedHost = primaryHost

    if (parsed.body?.code == HYXI_PUBLIC_KEY_EXPIRED_CODE || parsed.body?.code == "B000005") {
      authContext.clearPublicKey(primaryHost)
      fetchAndStorePublicKey(
        service = service,
        credentials = credentials,
        publicKeyUrl = primaryPubUrl,
        targetHost = primaryHost,
      )
      parsed = parseHyxiRawStatResponse(service.postStat(url = primaryUrl, body = makeBody()))
    }

    // Fallback para o outro host regional caso falhe com AUTH_NOT_LOGIN, B000005 ou erro HTTP
    if (parsed.body?.code == HYXI_AUTH_NOT_LOGIN_CODE || parsed.body?.code == "B000005" || !parsed.isHttpOk) {
      if (!authContext.hasValidPublicKey(fallbackHost)) {
        fetchAndStorePublicKey(
          service = service,
          credentials = credentials,
          publicKeyUrl = fallbackPubUrl,
          targetHost = fallbackHost,
        )
      }
      var fallbackParsed = parseHyxiRawStatResponse(service.postStat(url = fallbackUrl, body = makeBody()))
      if (fallbackParsed.body?.code == HYXI_PUBLIC_KEY_EXPIRED_CODE || fallbackParsed.body?.code == "B000005") {
        authContext.clearPublicKey(fallbackHost)
        fetchAndStorePublicKey(
          service = service,
          credentials = credentials,
          publicKeyUrl = fallbackPubUrl,
          targetHost = fallbackHost,
        )
        fallbackParsed = parseHyxiRawStatResponse(service.postStat(url = fallbackUrl, body = makeBody()))
      }
      if (fallbackParsed.isHttpOk && fallbackParsed.body?.isSuccessful() == true) {
        authContext.lastQueryPlantHost = fallbackHost
        return Pair(fallbackParsed, fallbackHost)
      }
    }

    // Só renova a sessão caso ambos os hosts falhem com sessão expirada / AUTH_NOT_LOGIN
    val code = parsed.body?.code
    if ((!parsed.isHttpOk || parsed.body?.isSuccessful() != true) &&
      isHyxiSessionExpiredError(httpCode = parsed.httpCode, code = code)
    ) {
      if (code == HYXI_PUBLIC_KEY_EXPIRED_CODE) {
        authContext.clearPublicKey()
      }
      authContext.clearToken()
      credentialsStore.clearCachedHyxiToken()
      ensureHyxiToken(service = service, credentials = credentials, forceRefresh = true)

      val targetUrl = if (authContext.lastQueryPlantHost == fallbackHost) fallbackUrl else primaryUrl
      val targetH = if (authContext.lastQueryPlantHost == fallbackHost) fallbackHost else primaryHost
      val targetPub = if (authContext.lastQueryPlantHost == fallbackHost) fallbackPubUrl else primaryPubUrl
      if (!authContext.hasValidPublicKey(targetH)) {
        fetchAndStorePublicKey(
          service = service,
          credentials = credentials,
          publicKeyUrl = targetPub,
          targetHost = targetH,
        )
      }
      parsed = parseHyxiRawStatResponse(service.postStat(url = targetUrl, body = makeBody()))
      usedHost = targetH
    }

    if (parsed.isHttpOk && parsed.body?.isSuccessful() == true) {
      authContext.lastQueryPlantHost = usedHost
    }

    return Pair(parsed, usedHost)
  }

  private class HoymilesApiException(
    override val message: String,
    val diagnostic: String,
  ) : IllegalStateException(message)

  private suspend fun fetchHoymiles(credentials: SolarCredentials): PlantFetchOutcome {
    val stationId =
      credentials.hoymilesStationId.trim().toLongOrNull()
        ?: return PlantFetchOutcome.Error("Station ID (sid) inválido para Hoymiles")

    return try {
      val token = getOrLoginHoymilesToken(credentials, forceRefresh = false)
      var response =
        networkClients.hoymilesApiService.getStationRealData(
          token = token,
          request = HoymilesRealDataRequest(sid = stationId),
        )

      if (response.status != "0") {
        // Retry once with a fresh login in case the cached token expired
        val freshToken = getOrLoginHoymilesToken(credentials, forceRefresh = true)
        response =
          networkClients.hoymilesApiService.getStationRealData(
            token = freshToken,
            request = HoymilesRealDataRequest(sid = stationId),
          )
      }

      if (response.status != "0") {
        return PlantFetchOutcome.Error(
          message = "Hoymiles: ${response.errorSummary()}",
          diagnosticDetails =
            "Endpoint: POST pvm-data/api/0/station/data/count_station_real_data\n" +
              "sid=$stationId | status=${response.status} | msg=${response.message}\n" +
              "data=${response.data}",
        )
      }

      val data =
        response.extractRealData()
          ?: return PlantFetchOutcome.Error(
            message = "Hoymiles: resposta sem dados da estação",
            diagnosticDetails = "status=${response.status} | data=${response.data}",
          )

      val todayWh = data.todayEqWh?.trim()?.toDoubleOrNull() ?: 0.0
      val monthWh = data.monthEqWh?.trim()?.toDoubleOrNull()
      val yearWh = data.yearEqWh?.trim()?.toDoubleOrNull()
      val totalWh = data.totalEqWh?.trim()?.toDoubleOrNull()
      val realPowerW = data.realPowerW?.trim()?.toDoubleOrNull() ?: 0.0

      PlantFetchOutcome.Success(
        powerW = realPowerW,
        energyTodayKwh = todayWh / 1000.0,
        energyMonthKwh = monthWh?.div(1000.0),
        energyYearKwh = yearWh?.div(1000.0),
        energyTotalKwh = totalWh?.div(1000.0),
        plantLabel = "Estação #$stationId",
        sourceTimestamp = data.dataTime,
      )
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: HoymilesApiException) {
      PlantFetchOutcome.Error(
        message = "Hoymiles: ${e.message}",
        diagnosticDetails = e.diagnostic,
      )
    } catch (e: Exception) {
      PlantFetchOutcome.Error(
        message = "Hoymiles: ${e.localizedMessage ?: "falha de conexão"}",
        diagnosticDetails = "Exception: ${e::class.java.simpleName} -> ${e.message}",
      )
    }
  }

  private suspend fun getOrLoginHoymilesToken(
    credentials: SolarCredentials,
    forceRefresh: Boolean,
  ): String =
    hoymilesMutex.withLock {
      val existing = cachedHoymilesToken
      if (!forceRefresh && !existing.isNullOrBlank() && cachedHoymilesUser == credentials.hoymilesUsername) {
        return@withLock existing
      }

      val preInspResp =
        runCatching {
          networkClients.hoymilesApiService.preInsp(
            HoymilesPreInspRequest(username = credentials.hoymilesUsername)
          )
        }.getOrNull()
      val preInspData = preInspResp?.extractData()
      val serverNonce =
        preInspData?.nonce?.takeIf { it.isNotBlank() } ?: CryptoUtils.generateHoymilesNonce()

      val ch = CryptoUtils.generateHoymilesCh(credentials.hoymilesPassword)
      val loginResponse =
        networkClients.hoymilesApiService.login(
          HoymilesLoginRequest(
            username = credentials.hoymilesUsername,
            challenge = ch,
            nonce = serverNonce,
          )
        )

      if (loginResponse.status != "0") {
        val maskedUser =
          credentials.hoymilesUsername.let { u ->
            if (u.length <= 4) "***" else "${u.take(3)}***${u.takeLast(3)} (len=${u.length})"
          }
        val diag =
          buildString {
            appendLine("Host: ${com.example.data.remote.HoymilesApiService.BASE_URL}")
            appendLine("User: $maskedUser | passLen=${credentials.hoymilesPassword.length}")
            appendLine(
              "pre-insp -> status=${preInspResp?.status}, v=${preInspData?.version}, dc=${preInspData?.dataCenter}, f=${preInspData?.failCount}, a=${preInspData?.salt}, nLen=${preInspData?.nonce?.length}"
            )
            appendLine("chLen=${ch.length}, endsWithEq=${ch.endsWith("=")}, usedServerNonce=${preInspData?.nonce != null}")
            append("v3 login -> status=${loginResponse.status}, msg=${loginResponse.message}, data=${loginResponse.data}")
          }

        throw HoymilesApiException(
          message = "Login Hoymiles recusado (${loginResponse.errorSummary()})",
          diagnostic = diag,
        )
      }

      val token =
        loginResponse.extractToken()
          ?: throw HoymilesApiException(
            message = "Token Hoymiles ausente na resposta",
            diagnostic = "status=${loginResponse.status}, data=${loginResponse.data}",
          )

      cachedHoymilesToken = token
      cachedHoymilesUser = credentials.hoymilesUsername
      token
    }

  private class HyxiApiException(
    override val message: String,
    val diagnostic: String,
  ) : IllegalStateException(message)

  private suspend fun fetchHyxi(credentials: SolarCredentials): PlantFetchOutcome {
    return try {
      val service = networkClients.getHyxiApiService(credentials.hyxiBaseUrl)
      ensureHyxiToken(service = service, credentials = credentials, forceRefresh = false)

      var attempt =
        executeQueryPlantWithRegionalFallback(service = service, credentials = credentials)
      var queryUrl = attempt.endpointUrl
      var queryParsed = attempt.response

      if (!queryParsed.isHttpOk || queryParsed.body?.isSuccessful() != true) {
        val code = queryParsed.body?.code
        val msg = queryParsed.body?.errorMessage()
        if (isHyxiTooManyLoginsError(code = code, msg = msg, rawError = queryParsed.rawError)) {
          recordHyxiLoginCooldown(credentials = credentials, endpoint = "GET $queryUrl", msg = msg)
        }
        if (isHyxiSessionExpiredError(httpCode = queryParsed.httpCode, code = code)) {
          if (code == HYXI_PUBLIC_KEY_EXPIRED_CODE) {
            networkClients.hyxiAuthContext.clearPublicKey()
          }
          networkClients.hyxiAuthContext.clearToken()
          credentialsStore.clearCachedHyxiToken()
          ensureHyxiToken(service = service, credentials = credentials, forceRefresh = true)
          attempt =
            executeQueryPlantWithRegionalFallback(service = service, credentials = credentials)
          queryUrl = attempt.endpointUrl
          queryParsed = attempt.response
        }
      }

      val response = queryParsed.body
      if (!queryParsed.isHttpOk || response == null || !response.isSuccessful()) {
        if (
          isHyxiTooManyLoginsError(
            code = response?.code,
            msg = response?.errorMessage(),
            rawError = queryParsed.rawError,
          )
        ) {
          recordHyxiLoginCooldown(
            credentials = credentials,
            endpoint = "GET $queryUrl",
            msg = response?.errorMessage(),
          )
        }
        val summary = response?.errorMessage() ?: "HTTP ${queryParsed.httpCode}"
        val detail =
          buildString {
            append("http=${queryParsed.httpCode} | msg=$summary")
            response?.data?.let { append(" | data=$it") }
            queryParsed.rawError?.let { append(" | raw=$it") }
          }
        return PlantFetchOutcome.Error(
          message = "HYXI: $summary",
          diagnosticDetails =
            buildHyxiDiagnostic(
              credentials = credentials,
              endpoint = "GET $queryUrl",
              code = response?.code ?: queryParsed.httpCode.toString(),
              extra = detail,
            ),
        )
      }

      val plant =
        response.extractFirstPlant(networkClients.apiGson)
          ?: return PlantFetchOutcome.Error(
            message = "HYXI: nenhuma usina encontrada na conta",
            diagnosticDetails =
              buildHyxiDiagnostic(
                credentials = credentials,
                endpoint = "GET $queryUrl",
                code = response.code,
                extra = "data=${response.data}",
              ),
          )

      val resolvedPlantId = plant.plantId?.trim()?.takeIf { it.isNotBlank() }
      if (resolvedPlantId != null) {
        networkClients.hyxiAuthContext.lastPlantId = resolvedPlantId
      }

      PlantFetchOutcome.Success(
        powerW = plant.realtimePower ?: 0.0,
        energyTodayKwh = plant.todayYield ?: 0.0,
        energyTotalKwh = plant.totalYield,
        plantId = resolvedPlantId,
        plantLabel =
          plant.plantName?.trim()?.takeIf { it.isNotBlank() }
            ?: resolvedPlantId?.let { "Usina $it" }
            ?: "Portal Web HYXI",
      )
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: HyxiApiException) {
      PlantFetchOutcome.Error(message = "HYXI: ${e.message}", diagnosticDetails = e.diagnostic)
    } catch (e: HttpException) {
      val errBody = runCatching { e.response()?.errorBody()?.string()?.take(240) }.getOrNull()
      PlantFetchOutcome.Error(
        message = "HYXI: HTTP ${e.code()}",
        diagnosticDetails =
          buildHyxiDiagnostic(
            credentials = credentials,
            endpoint = networkClients.hyxiAuthContext.lastPathCalled ?: "unknown",
            code = e.code().toString(),
            extra = errBody ?: e.message(),
          ),
      )
    } catch (e: Exception) {
      PlantFetchOutcome.Error(
        message = "HYXI: ${e.localizedMessage ?: "falha de conexão"}",
        diagnosticDetails =
          buildHyxiDiagnostic(
            credentials = credentials,
            endpoint = networkClients.hyxiAuthContext.lastPathCalled ?: "unknown",
            code = null,
            extra = "${e::class.java.simpleName}: ${e.message}",
          ),
      )
    }
  }

  private data class QueryPlantAttempt(
    val endpointUrl: String,
    val response: ParsedHyxiResponse<HyxiQueryPlantResponse>,
  )

  private suspend fun executeQueryPlantWithRegionalFallback(
    service: HyxiApiService,
    credentials: SolarCredentials,
  ): QueryPlantAttempt {
    val authContext = networkClients.hyxiAuthContext
    val wwwHost = extractHostFromUrl(HyxiApiService.WWW_QUERY_PLANT_URL) ?: "www.hyxicloud.com"
    if (!authContext.hasValidPublicKey(wwwHost)) {
      fetchAndStorePublicKey(
        service = service,
        credentials = credentials,
        publicKeyUrl = HyxiApiService.DEFAULT_PUBLIC_KEY_URL,
        targetHost = wwwHost,
      )
    }

    var wwwParsed =
      parseHyxiResponse(
        service.queryPlant(
          url = HyxiApiService.WWW_QUERY_PLANT_URL,
          currentPage = 1,
          pageSize = 20,
          sortOrder = "DESC",
        ),
        HyxiQueryPlantResponse::class.java,
      )

    if (wwwParsed.body?.code == HYXI_PUBLIC_KEY_EXPIRED_CODE) {
      fetchAndStorePublicKey(
        service = service,
        credentials = credentials,
        publicKeyUrl = HyxiApiService.DEFAULT_PUBLIC_KEY_URL,
        targetHost = wwwHost,
      )
      wwwParsed =
        parseHyxiResponse(
          service.queryPlant(
            url = HyxiApiService.WWW_QUERY_PLANT_URL,
            currentPage = 1,
            pageSize = 20,
            sortOrder = "DESC",
          ),
          HyxiQueryPlantResponse::class.java,
        )
    }

    if (wwwParsed.isHttpOk && wwwParsed.body?.isSuccessful() == true) {
      authContext.lastQueryPlantHost = wwwHost
      return QueryPlantAttempt(HyxiApiService.WWW_QUERY_PLANT_URL, wwwParsed)
    }

    if (wwwParsed.body?.code == HYXI_AUTH_NOT_LOGIN_CODE) {
      val fraHost = "fra.hyxicloud.com"
      if (!authContext.hasValidPublicKey(fraHost)) {
        fetchAndStorePublicKey(
          service = service,
          credentials = credentials,
          publicKeyUrl = HyxiApiService.FRA_PUBLIC_KEY_URL,
          targetHost = fraHost,
        )
      }

      var fraParsed =
        parseHyxiResponse(
          service.queryPlant(
            url = HyxiApiService.EU_QUERY_PLANT_URL,
            currentPage = 1,
            pageSize = 20,
            sortOrder = "DESC",
          ),
          HyxiQueryPlantResponse::class.java,
        )

      if (fraParsed.body?.code == HYXI_PUBLIC_KEY_EXPIRED_CODE) {
        fetchAndStorePublicKey(
          service = service,
          credentials = credentials,
          publicKeyUrl = HyxiApiService.FRA_PUBLIC_KEY_URL,
          targetHost = fraHost,
        )
        fraParsed =
          parseHyxiResponse(
            service.queryPlant(
              url = HyxiApiService.EU_QUERY_PLANT_URL,
              currentPage = 1,
              pageSize = 20,
              sortOrder = "DESC",
            ),
            HyxiQueryPlantResponse::class.java,
          )
      }

      if (fraParsed.isHttpOk && fraParsed.body?.isSuccessful() == true) {
        authContext.lastQueryPlantHost = fraHost
      }
      return QueryPlantAttempt(HyxiApiService.EU_QUERY_PLANT_URL, fraParsed)
    }

    return QueryPlantAttempt(HyxiApiService.WWW_QUERY_PLANT_URL, wwwParsed)
  }

  private fun extractHostFromUrl(rawUrl: String): String? {
    val trimmed = rawUrl.trim()
    if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) return null
    return runCatching { java.net.URI(trimmed).host?.lowercase() }.getOrNull()
  }

  private suspend fun ensureHyxiToken(
    service: HyxiApiService,
    credentials: SolarCredentials,
    forceRefresh: Boolean,
  ) {
    hyxiMutex.withLock {
      val username = credentials.hyxiUsername.trim()
      val plainPassword = credentials.hyxiPassword
      val nodeCode = EncryptedCredentialsStorage.normalizeNodeCode(credentials.hyxiNodeCode)
      val baseUrl = EncryptedCredentialsStorage.normalizeBaseUrl(credentials.hyxiBaseUrl)
      val nowMillis = System.currentTimeMillis()

      val authContext = networkClients.hyxiAuthContext
      authContext.updateCredentials(username = username, nodeCode = nodeCode, baseUrl = baseUrl)

      // 1. Check in-memory valid token + publicKey (skip getPublicKey, getSalt, pwdLogin completely)
      if (!forceRefresh && authContext.hasValidToken(nowMillis)) {
        return@withLock
      }

      // 2. Check persistent EncryptedSharedPreferences session (8h token + publicKey + signKey)
      if (!forceRefresh) {
        val cached =
          credentialsStore.getCachedHyxiSession(
            username = username,
            nodeCode = nodeCode,
            baseUrl = baseUrl,
            nowMillis = nowMillis,
          )
        if (cached != null) {
          val loginHost = extractHostFromUrl(baseUrl) ?: "www.hyxicloud.com"
          authContext.setHostKey(
            host = loginHost,
            rsaPublicKey = cached.rsaPublicKey,
            signKey = cached.signKey,
            isPrimaryLoginHost = true,
          )
          authContext.accessToken = cached.accessToken
          authContext.tokenExpiresAtMillis = cached.expiresAtMillis
          return@withLock
        }
      }

      // 3. Enforce 15-minute cooldown lock before touching getPublicKey / getSalt / pwdLogin
      val cooldownUntil = credentialsStore.getHyxiCooldownUntilMillis()
      if (nowMillis < cooldownUntil) {
        val remainingMinutes = ((cooldownUntil - nowMillis + 59_999L) / 60_000L).coerceAtLeast(1L)
        throw HyxiApiException(
          message = "Bloqueio de segurança HYXI (MP100011) — aguarde $remainingMinutes min",
          diagnostic =
            buildHyxiDiagnostic(
              credentials = credentials,
              endpoint = "COOLDOWN (local)",
              code = HYXI_TOO_MANY_LOGINS_CODE,
              extra = "Login bloqueado localmente por mais $remainingMinutes min para evitar MP100011.",
            ),
        )
      }

      authContext.clearToken()
      credentialsStore.clearCachedHyxiToken()

      val loginHost = extractHostFromUrl(baseUrl) ?: "www.hyxicloud.com"
      if (forceRefresh || !authContext.hasValidPublicKey(loginHost)) {
        fetchAndStorePublicKey(
          service = service,
          credentials = credentials,
          publicKeyUrl = HyxiApiService.DEFAULT_PUBLIC_KEY_URL,
          targetHost = loginHost,
          isPrimaryLoginHost = true,
        )
      }

      // Step 2: getSalt (renewing public key once only if B000009 occurs)
      var saltPair =
        fetchSaltAndRandom(
          service = service,
          credentials = credentials,
          username = username,
          nodeCode = nodeCode,
          allowPublicKeyRetry = true,
        )

      // Step 3: Single pwdLogin attempt with HmacSHA256 (no automatic double password retry)
      var loginParsed =
        executePwdLogin(
          service = service,
          username = username,
          plainPassword = plainPassword,
          nodeCode = nodeCode,
          salt = saltPair.first,
          random = saltPair.second,
          hmacAlgo = HYXI_PASSWORD_HMAC_ALGO,
        )

      if (loginParsed.body?.code == HYXI_PUBLIC_KEY_EXPIRED_CODE) {
        fetchAndStorePublicKey(service = service, credentials = credentials)
        saltPair =
          fetchSaltAndRandom(
            service = service,
            credentials = credentials,
            username = username,
            nodeCode = nodeCode,
            allowPublicKeyRetry = false,
          )
        loginParsed =
          executePwdLogin(
            service = service,
            username = username,
            plainPassword = plainPassword,
            nodeCode = nodeCode,
            salt = saltPair.first,
            random = saltPair.second,
            hmacAlgo = HYXI_PASSWORD_HMAC_ALGO,
          )
      }

      val loginResponse = loginParsed.body
      if (!loginParsed.isHttpOk || loginResponse == null || !loginResponse.isSuccessful()) {
        if (
          isHyxiTooManyLoginsError(
            code = loginResponse?.code,
            msg = loginResponse?.errorMessage(),
            rawError = loginParsed.rawError,
          )
        ) {
          recordHyxiLoginCooldown(
            credentials = credentials,
            endpoint = "POST hyx-user/auth/v1/pwdLogin",
            msg = loginResponse?.errorMessage(),
          )
        }
        val summary = loginResponse?.errorMessage() ?: "HTTP ${loginParsed.httpCode}"
        val detail =
          buildString {
            append("http=${loginParsed.httpCode} | algo=$HYXI_PASSWORD_HMAC_ALGO | msg=$summary")
            loginResponse?.data?.let { append(" | data=$it") }
            loginParsed.rawError?.let { append(" | raw=$it") }
          }
        throw HyxiApiException(
          message = summary,
          diagnostic =
            buildHyxiDiagnostic(
              credentials = credentials,
              endpoint = "POST hyx-user/auth/v1/pwdLogin",
              code = loginResponse?.code ?: loginParsed.httpCode.toString(),
              extra = detail,
            ),
        )
      }

      val loginData =
        loginResponse.extractLoginData(networkClients.apiGson)
          ?: throw HyxiApiException(
            message = "Dados de sessão HYXI ausentes",
            diagnostic =
              buildHyxiDiagnostic(
                credentials = credentials,
                endpoint = "POST hyx-user/auth/v1/pwdLogin",
                code = loginResponse.code,
                extra = "data=${loginResponse.data}",
              ),
          )

      val token =
        loginData.resolvedAccessToken
          ?: throw HyxiApiException(
            message = "accessToken HYXI ausente na resposta",
            diagnostic =
              buildHyxiDiagnostic(
                credentials = credentials,
                endpoint = "POST hyx-user/auth/v1/pwdLogin",
                code = loginResponse.code,
                extra = "data=${loginResponse.data}",
              ),
          )

      val validitySeconds = loginData.resolvedValiditySeconds
      val effectiveTtlSeconds = (validitySeconds - 300L).coerceAtLeast(60L)
      val expiresAtMillis = System.currentTimeMillis() + (effectiveTtlSeconds * 1000L)

      authContext.accessToken = token
      authContext.tokenExpiresAtMillis = expiresAtMillis
      authContext.lastLoginKeys = loginResponse.extractLoginKeyNames()
      authContext.lastRawTokenType = loginData.tokeType
      credentialsStore.setHyxiCooldownUntilMillis(0L)
      credentialsStore.saveCachedHyxiSession(
        username = username,
        nodeCode = nodeCode,
        baseUrl = baseUrl,
        session =
          CachedHyxiSession(
            accessToken = token,
            expiresAtMillis = expiresAtMillis,
            rsaPublicKey = authContext.rsaPublicKey,
            signKey = authContext.signKey,
          ),
      )
    }
  }

  private suspend fun fetchAndStorePublicKey(
    service: HyxiApiService,
    credentials: SolarCredentials,
    publicKeyUrl: String = HyxiApiService.DEFAULT_PUBLIC_KEY_URL,
    targetHost: String = extractHostFromUrl(credentials.hyxiBaseUrl) ?: "www.hyxicloud.com",
    isPrimaryLoginHost: Boolean = targetHost.equals(
      extractHostFromUrl(credentials.hyxiBaseUrl) ?: "www.hyxicloud.com",
      ignoreCase = true,
    ),
  ) {
    val authContext = networkClients.hyxiAuthContext
    authContext.clearPublicKey(targetHost)

    val parsed =
      parseHyxiResponse(
        service.getPublicKey(url = publicKeyUrl, body = emptyMap()),
        HyxiGetPublicKeyResponse::class.java,
      )
    val resp = parsed.body
    if (!parsed.isHttpOk || resp == null || !resp.isSuccessful()) {
      if (
        isHyxiTooManyLoginsError(
          code = resp?.code,
          msg = resp?.errorMessage(),
          rawError = parsed.rawError,
        )
      ) {
        recordHyxiLoginCooldown(
          credentials = credentials,
          endpoint = "POST $publicKeyUrl",
          msg = resp?.errorMessage(),
        )
      }
      val summary = resp?.errorMessage() ?: "HTTP ${parsed.httpCode}"
      throw HyxiApiException(
        message = summary,
        diagnostic =
          buildHyxiDiagnostic(
            credentials = credentials,
            endpoint = "POST $publicKeyUrl",
            code = resp?.code ?: parsed.httpCode.toString(),
            extra = "http=${parsed.httpCode} | msg=$summary | data=${resp?.data ?: parsed.rawError}",
          ),
      )
    }

    val rsaPublicKey =
      resp.extractPublicKey(networkClients.apiGson)
        ?: throw HyxiApiException(
          message = "rsaPublicKey HYXI ausente na resposta",
          diagnostic =
            buildHyxiDiagnostic(
              credentials = credentials,
              endpoint = "POST $publicKeyUrl",
              code = resp.code,
              extra = "http=${parsed.httpCode} | data=${resp.data}",
            ),
        )

    val signKey = HyxiCrypto.generateSignKey(rsaPublicKey)
    authContext.setHostKey(
      host = targetHost,
      rsaPublicKey = rsaPublicKey,
      signKey = signKey,
      isPrimaryLoginHost = isPrimaryLoginHost,
    )
  }

  private suspend fun fetchSaltAndRandom(
    service: HyxiApiService,
    credentials: SolarCredentials,
    username: String,
    nodeCode: String,
    allowPublicKeyRetry: Boolean,
  ): Pair<String, String> {
    val saltPlainJson =
      networkClients.apiGson.toJson(
        HyxiGetSaltPlainPayload(
          saltType = "2",
          username = username,
          nodeCode = nodeCode,
        )
      )
    val encryptedBody = HyxiCrypto.aesEncryptBase64(saltPlainJson)
    var parsed =
      parseHyxiResponse(
        service.getSalt(HyxiEnBodyRequest(enBody = encryptedBody)),
        HyxiGetSaltResponse::class.java,
      )

    if (allowPublicKeyRetry && parsed.body?.code == HYXI_PUBLIC_KEY_EXPIRED_CODE) {
      fetchAndStorePublicKey(service = service, credentials = credentials)
      parsed =
        parseHyxiResponse(
          service.getSalt(HyxiEnBodyRequest(enBody = encryptedBody)),
          HyxiGetSaltResponse::class.java,
        )
    }

    val saltResponse = parsed.body
    if (!parsed.isHttpOk || saltResponse == null || !saltResponse.isSuccessful()) {
      if (
        isHyxiTooManyLoginsError(
          code = saltResponse?.code,
          msg = saltResponse?.errorMessage(),
          rawError = parsed.rawError,
        )
      ) {
        recordHyxiLoginCooldown(
          credentials = credentials,
          endpoint = "POST hyx-user/auth/v1/login/getSalt",
          msg = saltResponse?.errorMessage(),
        )
      }
      val summary = saltResponse?.errorMessage() ?: "HTTP ${parsed.httpCode}"
      val detail =
        buildString {
          append("http=${parsed.httpCode} | msg=$summary")
          saltResponse?.data?.let { append(" | data=$it") }
          parsed.rawError?.let { append(" | raw=$it") }
        }
      throw HyxiApiException(
        message = summary,
        diagnostic =
          buildHyxiDiagnostic(
            credentials = credentials,
            endpoint = "POST hyx-user/auth/v1/login/getSalt",
            code = saltResponse?.code ?: parsed.httpCode.toString(),
            extra = detail,
          ),
      )
    }

    val saltData = saltResponse.extractSaltData(networkClients.apiGson)
    val salt = saltData?.resolvedSalt
    val random = saltData?.resolvedRandom
    if (salt == null || random == null) {
      throw HyxiApiException(
        message = "Salt ou random HYXI ausente na resposta",
        diagnostic =
          buildHyxiDiagnostic(
            credentials = credentials,
            endpoint = "POST hyx-user/auth/v1/login/getSalt",
            code = saltResponse.code,
            extra = "http=${parsed.httpCode} | data=${saltResponse.data}",
          ),
      )
    }

    return salt to random
  }

  private suspend fun executePwdLogin(
    service: HyxiApiService,
    username: String,
    plainPassword: String,
    nodeCode: String,
    salt: String,
    random: String,
    hmacAlgo: String,
  ): ParsedHyxiResponse<HyxiPwdLoginResponse> {
    val step1 = HyxiCrypto.hmacHex(plainPassword, salt, hmacAlgo)
    val hashedPwd = HyxiCrypto.hmacHex(step1, random, hmacAlgo)
    val loginPlainJson =
      networkClients.apiGson.toJson(
        HyxiPwdLoginPlainPayload(
          password = hashedPwd,
          username = username,
          nodeCode = nodeCode,
        )
      )
    val encryptedBody = HyxiCrypto.aesEncryptBase64(loginPlainJson)
    return parseHyxiResponse(
      service.pwdLogin(HyxiEnBodyRequest(enBody = encryptedBody)),
      HyxiPwdLoginResponse::class.java,
    )
  }

  private fun isHyxiSessionExpiredError(httpCode: Int, code: String?): Boolean {
    return httpCode == 401 ||
      code in setOf("AUTH_NOT_LOGIN", "50008", "401", "A000002", HYXI_PUBLIC_KEY_EXPIRED_CODE)
  }

  private fun isHyxiTooManyLoginsError(
    code: String?,
    msg: String?,
    rawError: String?,
  ): Boolean {
    return code == HYXI_TOO_MANY_LOGINS_CODE ||
      msg?.contains(HYXI_TOO_MANY_LOGINS_CODE) == true ||
      rawError?.contains(HYXI_TOO_MANY_LOGINS_CODE) == true
  }

  private fun recordHyxiLoginCooldown(
    credentials: SolarCredentials,
    endpoint: String,
    msg: String?,
  ): Nothing {
    val untilMillis = System.currentTimeMillis() + HYXI_LOGIN_COOLDOWN_MILLIS
    credentialsStore.setHyxiCooldownUntilMillis(untilMillis)
    networkClients.hyxiAuthContext.clearToken()
    credentialsStore.clearCachedHyxiToken()
    throw HyxiApiException(
      message = "Bloqueio de segurança HYXI (MP100011) — aguardando 15 min",
      diagnostic =
        buildHyxiDiagnostic(
          credentials = credentials,
          endpoint = endpoint,
          code = HYXI_TOO_MANY_LOGINS_CODE,
          extra = "Cooldown de 15 min ativado (${msg ?: HYXI_TOO_MANY_LOGINS_CODE}).",
        ),
    )
  }

  private data class ParsedHyxiResponse<T>(
    val httpCode: Int,
    val isHttpOk: Boolean,
    val body: T?,
    val rawError: String?,
    val rawBody: String? = null,
  )

  private fun parseHyxiRawStatResponse(
    resp: retrofit2.Response<okhttp3.ResponseBody>,
  ): ParsedHyxiResponse<HyxiPlantEnergyStatisticsResponse> {
    val rawText =
      if (resp.isSuccessful) {
        runCatching { resp.body()?.string() }.getOrNull()
      } else {
        runCatching { resp.errorBody()?.string() }.getOrNull()
      }
    val parsedBody =
      rawText?.let { raw ->
        runCatching {
          networkClients.apiGson.fromJson(raw, HyxiPlantEnergyStatisticsResponse::class.java)
        }.getOrNull()
      }
    return ParsedHyxiResponse(
      httpCode = resp.code(),
      isHttpOk = resp.isSuccessful,
      body = parsedBody,
      rawError = if (!resp.isSuccessful) rawText?.take(300) else null,
      rawBody = rawText,
    )
  }

  private fun <T> parseHyxiResponse(
    resp: retrofit2.Response<T>,
    clazz: Class<T>,
  ): ParsedHyxiResponse<T> {
    val rawError =
      if (!resp.isSuccessful) {
        runCatching { resp.errorBody()?.string()?.take(240) }.getOrNull()
      } else {
        null
      }
    val parsedBody =
      resp.body()
        ?: rawError?.let { raw ->
          runCatching { networkClients.apiGson.fromJson(raw, clazz) }.getOrNull()
        }
    return ParsedHyxiResponse(
      httpCode = resp.code(),
      isHttpOk = resp.isSuccessful,
      body = parsedBody,
      rawError = rawError,
    )
  }

  private fun buildHyxiDiagnostic(
    credentials: SolarCredentials,
    endpoint: String,
    code: String?,
    extra: String?,
  ): String {
    val auth = networkClients.hyxiAuthContext
    val maskedUser =
      credentials.hyxiUsername.trim().let { u ->
        if (u.length <= 4) "***" else "${u.take(3)}***${u.takeLast(3)} (len=${u.length})"
      }
    return buildString {
      appendLine("[HYXI] Host: ${EncryptedCredentialsStorage.normalizeBaseUrl(credentials.hyxiBaseUrl)} | $endpoint")
      appendLine("User: $maskedUser | passLen=${credentials.hyxiPassword.length} | nodeCode=${EncryptedCredentialsStorage.normalizeNodeCode(credentials.hyxiNodeCode)} | PubKey=${auth.hasValidPublicKey()} | TokenLen=${auth.accessToken.length}")
      if (auth.lastLoginKeys.isNotEmpty() || auth.lastCookieNames.isNotEmpty()) {
        appendLine("LoginKeys=${auth.lastLoginKeys} | Cookies=${auth.lastCookieNames}")
      }
      append("Result: code=$code | $extra")
    }
  }

  private suspend fun getOrLoginLivoltekSession(
    credentials: SolarCredentials,
    forceRefresh: Boolean,
  ): CachedLivoltekSession =
    livoltekMutex.withLock {
      val username = credentials.livoltekUsername.trim()
      val password = credentials.livoltekPassword
      val nowMillis = System.currentTimeMillis()
      if (!forceRefresh) {
        val cached = credentialsStore.getCachedLivoltekSession(username, nowMillis)
        if (cached != null) return@withLock cached
      }

      val request =
        LivoltekLoginRequest(
          loginAccount = username,
          password = CryptoUtils.md5HexLower(password),
          language = "en",
          deviceType = 0,
          imageCode = "",
          imageId = "",
        )
      val response = networkClients.livoltekApiService.login(request)
      val body = response.body()
      if (!response.isSuccessful || body == null || !body.isSuccessful()) {
        val errText =
          body?.errorSummary()
            ?: runCatching { response.errorBody()?.string()?.take(200) }.getOrNull()
            ?: "HTTP ${response.code()}"
        throw LivoltekApiException(
          message = errText,
          diagnostic = "[Livoltek] POST nbp/login/customer | http=${response.code()} | msgCode=${body?.msgCode} | msg=$errText",
        )
      }
      val data = body.data
      val accessToken = data?.accessToken?.takeIf { it.isNotBlank() }
      val ownerId = data?.owner?.id?.takeIf { it > 0L }
      val expiryMillis = data?.sessionExpiryTime ?: (nowMillis + 3_600_000L)
      if (accessToken == null || ownerId == null) {
        throw LivoltekApiException(
          message = "Token ou owner.id ausente na resposta Livoltek",
          diagnostic = "[Livoltek] POST nbp/login/customer | tokenPresent=${accessToken != null} | ownerId=$ownerId",
        )
      }
      val session =
        CachedLivoltekSession(
          accessToken = accessToken,
          ownerId = ownerId,
          sessionExpiryTimeMillis = expiryMillis,
        )
      credentialsStore.saveCachedLivoltekSession(username, session)
      session
    }

  private suspend fun executeLivoltekChargingSample(
    credentials: SolarCredentials,
    timeType: Int,
    startTime: String,
    endTime: String,
  ): Pair<List<LivoltekParsedSample>, Long> {
    var session = getOrLoginLivoltekSession(credentials, forceRefresh = false)
    val req =
      LivoltekChargingSampleRequest(
        id = session.ownerId,
        objectType = 4,
        timeType = timeType,
        full = 1,
        startTime = startTime,
        endTime = endTime,
      )
    var resp =
      networkClients.livoltekApiService.getChargingSample(
        authorization = "Bearer ${session.accessToken}",
        token = session.accessToken,
        request = req,
      )
    var body = resp.body()
    val needsRetry =
      resp.code() == 401 ||
        body?.msgCode?.contains("token", ignoreCase = true) == true ||
        body?.msgCode?.contains("auth", ignoreCase = true) == true ||
        body?.msgCode?.contains("login", ignoreCase = true) == true
    if (needsRetry) {
      credentialsStore.clearCachedLivoltekSession()
      session = getOrLoginLivoltekSession(credentials, forceRefresh = true)
      resp =
        networkClients.livoltekApiService.getChargingSample(
          authorization = "Bearer ${session.accessToken}",
          token = session.accessToken,
          request = req.copy(id = session.ownerId),
        )
      body = resp.body()
    }
    if (!resp.isSuccessful || body == null || !body.isSuccessful()) {
      val errText = body?.errorSummary() ?: "HTTP ${resp.code()}"
      throw LivoltekApiException(
        message = errText,
        diagnostic =
          "[Livoltek] getCharingSample(type=$timeType, $startTime..$endTime) | http=${resp.code()} | msgCode=${body?.msgCode} | msg=$errText",
      )
    }
    return body.extractParsedSamples() to session.ownerId
  }

  private suspend fun fetchHoymilesQuickDays(
    credentials: SolarCredentials,
    yesterdayIso: String,
    todayIso: String,
  ): Map<String, Double> {
    val stationId = credentials.hoymilesStationId.trim().toLongOrNull() ?: return emptyMap()
    val targetDates = setOf(yesterdayIso, todayIso)
    val targetMonths = listOf(yesterdayIso.take(7), todayIso.take(7)).distinct()
    val collected = LinkedHashMap<String, Double>()
    return try {
      var token = getOrLoginHoymilesToken(credentials, forceRefresh = false)
      for (ym in targetMonths) {
        val reqDate = "$ym-01"
        var resp =
          networkClients.hoymilesApiService.countEqByDayOfMonth(
            token = token,
            request = HoymilesProtobufHistoryRequest(sid = stationId, date = reqDate, pbVer = 1),
          )
        var bytes = if (resp.isSuccessful) resp.body()?.bytes() else null
        if (resp.code() == 401 || (bytes != null && bytes.isEmpty())) {
          token = getOrLoginHoymilesToken(credentials, forceRefresh = true)
          resp =
            networkClients.hoymilesApiService.countEqByDayOfMonth(
              token = token,
              request = HoymilesProtobufHistoryRequest(sid = stationId, date = reqDate, pbVer = 1),
            )
          bytes = if (resp.isSuccessful) resp.body()?.bytes() else null
        }
        if (bytes != null && bytes.isNotEmpty()) {
          val parsed = HoymilesProtobufParser.parseMonthlyProtobuf(bytes, ym)
          parsed.filterKeys { it in targetDates }.forEach { (k, v) -> collected[k] = v }
        }
      }
      collected
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Exception) {
      collected
    }
  }

  private suspend fun fetchHyxiQuickDays(
    credentials: SolarCredentials,
    plantId: String?,
    yesterdayIso: String,
    todayIso: String,
  ): Map<String, Double> {
    val resolvedPlantId =
      plantId?.trim()?.takeIf { it.isNotBlank() }
        ?: networkClients.hyxiAuthContext.lastPlantId?.trim()?.takeIf { it.isNotBlank() }
        ?: return emptyMap()
    val targetDates = setOf(yesterdayIso, todayIso)
    val targetMonths = listOf(yesterdayIso.take(7), todayIso.take(7)).distinct()
    val nowCal = Calendar.getInstance()
    val collected = LinkedHashMap<String, Double>()
    return try {
      val service = networkClients.getHyxiApiService(credentials.hyxiBaseUrl)
      ensureHyxiToken(service = service, credentials = credentials, forceRefresh = false)
      for (ym in targetMonths) {
        val range = buildMonthDateRange(ym, nowCal)
        val (parsed, _) =
          executeHyxiStat(
            service = service,
            credentials = credentials,
            plantId = resolvedPlantId,
            timeType = "2",
            startTime = ym,
          )
        val body = parsed.body
        if (parsed.isHttpOk && body != null && body.isSuccessful()) {
          val dayMap =
            body.extractStatSeries(timeType = "2", gson = networkClients.apiGson)
              .ifEmpty { body.extractDailyKwhMap(fallbackEndDate = range.endDate) }
          dayMap.filterKeys { it in targetDates }.forEach { (k, v) -> collected[k] = v }
        }
      }
      collected
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Exception) {
      collected
    }
  }

  private suspend fun fetchLivoltekCurrentMonth(
    credentials: SolarCredentials,
    yesterdayIso: String? = null,
  ): LivoltekFetchOutcome {
    return try {
      val nowCal = Calendar.getInstance()
      val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
      val todayIso = sdf.format(nowCal.time)
      val monthIso = todayIso.take(7)
      val (startTime, endTime) = buildLivoltekMonthBounds(monthIso)

      val (rawSamples, ownerId) =
        executeLivoltekChargingSample(
          credentials = credentials,
          timeType = 1,
          startTime = startTime,
          endTime = endTime,
        )
      val samples =
        LivoltekChargingSampleResponse.aggregateByDate(
            rawSamples.filter { it.dateTime <= todayIso }
          )
          .values
          .toMutableList()
      val todaySample = samples.firstOrNull { it.dateTime == todayIso }
      val monthKwh = samples.sumOf { it.chargeEnergyKwh }
      val monthCharges = samples.sumOf { it.chargeNum }
      val monthHours = samples.sumOf { it.chargeTimeHours }

      // If yesterday crossed the month boundary, fetch only yesterday's month to keep D-1 accurate
      val yesterdayMonthIso = yesterdayIso?.take(7)
      if (!yesterdayMonthIso.isNullOrBlank() && yesterdayMonthIso != monthIso) {
        runCatching {
          val (prevStart, prevEnd) = buildLivoltekMonthBounds(yesterdayMonthIso)
          val (prevRaw, _) =
            executeLivoltekChargingSample(
              credentials = credentials,
              timeType = 1,
              startTime = prevStart,
              endTime = prevEnd,
            )
          val prevSample =
            LivoltekChargingSampleResponse.aggregateByDate(
                prevRaw.filter { it.dateTime == yesterdayIso }
              )[yesterdayIso]
          if (prevSample != null) {
            samples.add(prevSample)
          }
        }
      }

      LivoltekFetchOutcome.Success(
        todayKwh = todaySample?.chargeEnergyKwh ?: 0.0,
        todayCharges = todaySample?.chargeNum ?: 0,
        todayHours = todaySample?.chargeTimeHours ?: 0.0,
        monthKwh = monthKwh,
        monthCharges = monthCharges,
        monthHours = monthHours,
        dailySamples = samples,
        ownerId = ownerId,
      )
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: LivoltekApiException) {
      LivoltekFetchOutcome.Error(message = "Livoltek: ${e.message}", diagnosticDetails = e.diagnostic)
    } catch (e: Exception) {
      LivoltekFetchOutcome.Error(
        message = "Livoltek: ${e.message ?: e::class.java.simpleName}",
        diagnosticDetails = "[Livoltek] Exception: ${e::class.java.simpleName} ${e.message}",
      )
    }
  }

  private suspend fun fetchLivoltekHistoricalSeries(
    credentials: SolarCredentials,
    plan: HistorySyncPlan,
  ): LivoltekHistoryResult {
    val dailyMap = LinkedHashMap<String, LivoltekParsedSample>()
    val monthlyMap = LinkedHashMap<String, LivoltekParsedSample>()
    val diag = StringBuilder("[Livoltek History]\n")
    var anySuccess = false

    return try {
      val nowCal = Calendar.getInstance()
      val currentYear = nowCal.get(Calendar.YEAR)
      val currentMonthIso = SimpleDateFormat("yyyy-MM", Locale.US).format(nowCal.time)
      val prevMonthCal = (nowCal.clone() as Calendar).apply { add(Calendar.MONTH, -1) }
      val prevMonthIso = SimpleDateFormat("yyyy-MM", Locale.US).format(prevMonthCal.time)

      val yearsToFetch: List<String> =
        when (plan) {
          is HistorySyncPlan.FullBackfillFromYear ->
            (plan.startYear..currentYear).map { it.toString().padStart(4, '0') }
          is HistorySyncPlan.IncrementalTodayAndYesterday ->
            listOf(plan.yesterdayIso.take(4), plan.todayIso.take(4)).distinct()
          is HistorySyncPlan.SpecificPeriod ->
            listOfNotNull(
              plan.yearIso?.take(4)?.filter { it.isDigit() }?.takeIf { it.length == 4 }
                ?: plan.monthIso?.take(4)?.takeIf { it.length == 4 }
                ?: currentYear.toString().padStart(4, '0')
            )
        }

      val monthsToFetch = linkedSetOf<String>()

      // 1. Annual monthly breakdown (timeType = 2)
      for (yearStr in yearsToFetch) {
        try {
          val (samples, _) =
            executeLivoltekChargingSample(
              credentials = credentials,
              timeType = 2,
              startTime = "$yearStr-01-01 00:00:00",
              endTime = "$yearStr-12-01 00:00:00",
            )
          anySuccess = true
          samples.forEach { sample ->
            if (sample.dateTime.length == 7) {
              monthlyMap[sample.dateTime] = sample
              if (plan is HistorySyncPlan.FullBackfillFromYear && sample.chargeEnergyKwh > 0.001) {
                monthsToFetch.add(sample.dateTime)
              }
            }
          }
          diag.appendLine("type=2($yearStr): parsed=${samples.size}")
        } catch (e: Exception) {
          diag.appendLine("type=2($yearStr) err=${e.message}")
        }
      }

      // 2. Daily breakdown (timeType = 1): always current + previous month for incremental/full
      when (plan) {
        is HistorySyncPlan.FullBackfillFromYear -> {
          monthsToFetch.add(prevMonthIso)
          monthsToFetch.add(currentMonthIso)
        }
        is HistorySyncPlan.IncrementalTodayAndYesterday -> {
          monthsToFetch.add(prevMonthIso)
          monthsToFetch.add(currentMonthIso)
        }
        is HistorySyncPlan.SpecificPeriod -> {
          if (!plan.monthIso.isNullOrBlank()) {
            monthsToFetch.add(plan.monthIso)
          }
        }
      }

      val todayIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(nowCal.time)
      for (ym in monthsToFetch) {
        val (startTime, endTime) = buildLivoltekMonthBounds(ym)
        try {
          val (samples, _) =
            executeLivoltekChargingSample(
              credentials = credentials,
              timeType = 1,
              startTime = startTime,
              endTime = endTime,
            )
          anySuccess = true
          val aggregatedDaily =
            LivoltekChargingSampleResponse.aggregateByDate(
              samples.filter { it.dateTime.length == 10 && it.dateTime <= todayIso }
            )
          aggregatedDaily.forEach { (dateKey, sample) ->
            dailyMap[dateKey] = sample
          }
          diag.appendLine("type=1($ym): parsed=${aggregatedDaily.size}")
        } catch (e: Exception) {
          diag.appendLine("type=1($ym) err=${e.message}")
        }
      }

      LivoltekHistoryResult(
        dailySamples = dailyMap,
        monthlySamples = monthlyMap,
        diagnostic = diag.toString().trim(),
        succeeded = anySuccess,
      )
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      diag.appendLine("Exception: ${e::class.java.simpleName} ${e.message}")
      LivoltekHistoryResult(
        dailySamples = dailyMap,
        monthlySamples = monthlyMap,
        diagnostic = diag.toString().trim(),
        succeeded = false,
      )
    }
  }

  private class LivoltekApiException(
    override val message: String,
    val diagnostic: String,
  ) : Exception(message)

  private class TuyaApiException(
    override val message: String,
    val diagnostic: String,
  ) : Exception(message)

  private suspend fun getOrLoginTuyaToken(
    credentials: SolarCredentials,
    forceRefresh: Boolean,
  ): String =
    tuyaMutex.withLock {
      val clientId = credentials.tuyaClientId.trim()
      val clientSecret = credentials.tuyaClientSecret.trim()
      val baseUrl = EncryptedCredentialsStorage.normalizeTuyaBaseUrl(credentials.tuyaBaseUrl)
      val nowMillis = System.currentTimeMillis()
      val authContext = networkClients.tuyaAuthContext
      authContext.updateCredentials(clientId = clientId, clientSecret = clientSecret)

      if (!forceRefresh && authContext.hasValidToken(nowMillis)) {
        return@withLock authContext.accessToken
      }
      if (!forceRefresh) {
        val cached =
          credentialsStore.getCachedTuyaSession(
            clientId = clientId,
            baseUrl = baseUrl,
            nowMillis = nowMillis,
          )
        if (cached != null) {
          authContext.accessToken = cached.accessToken
          authContext.tokenExpiresAtMillis = cached.expiresAtMillis
          return@withLock cached.accessToken
        }
      }

      authContext.clearToken()
      credentialsStore.clearCachedTuyaSession()

      val service = networkClients.getTuyaApiService(baseUrl)
      val response = service.getToken(grantType = 1)
      val body = response.body()
      if (!response.isSuccessful || body == null || !body.isSuccessful()) {
        val errText = body?.errorSummary() ?: "HTTP ${response.code()}"
        throw TuyaApiException(
          message = errText,
          diagnostic = "[Tuya] GET v1.0/token | http=${response.code()} | code=${body?.code} | msg=$errText",
        )
      }
      val token = body.result?.accessToken?.takeIf { it.isNotBlank() }
        ?: throw TuyaApiException(
          message = "access_token Tuya ausente",
          diagnostic = "[Tuya] GET v1.0/token | token ausente",
        )
      val expireSeconds = (body.result.expireTime ?: 7200L).coerceAtLeast(120L)
      val expiresAtMillis = nowMillis + (expireSeconds * 1000L)
      authContext.accessToken = token
      authContext.tokenExpiresAtMillis = expiresAtMillis
      credentialsStore.saveCachedTuyaSession(
        clientId = clientId,
        baseUrl = baseUrl,
        session = CachedTuyaSession(accessToken = token, expiresAtMillis = expiresAtMillis),
      )
      token
    }

  private fun isTuyaTokenExpired(httpCode: Int, tuyaCode: Int?): Boolean {
    return httpCode == 401 || tuyaCode == 1010 || tuyaCode == 1011
  }

  private suspend fun fetchTuyaRealtime(
    credentials: SolarCredentials,
    nowMillis: Long,
  ): TuyaRealtimeMetrics? {
    val baseUrl = EncryptedCredentialsStorage.normalizeTuyaBaseUrl(credentials.tuyaBaseUrl)
    val deviceId = credentials.tuyaDeviceId.trim()
    val service = networkClients.getTuyaApiService(baseUrl)
    getOrLoginTuyaToken(credentials, forceRefresh = false)
    var resp = service.getShadowProperties(deviceId = deviceId)
    var body = resp.body()
    if (isTuyaTokenExpired(resp.code(), body?.code)) {
      getOrLoginTuyaToken(credentials, forceRefresh = true)
      resp = service.getShadowProperties(deviceId = deviceId)
      body = resp.body()
    }
    if (!resp.isSuccessful || body == null || !body.isSuccessful()) {
      val errText = body?.errorSummary() ?: "HTTP ${resp.code()}"
      throw TuyaApiException(
        message = errText,
        diagnostic = "[Tuya] shadow/properties | http=${resp.code()} | code=${body?.code} | msg=$errText",
      )
    }
    return body.extractRealtimeMetrics(updatedAtMillis = nowMillis)
  }

  suspend fun fetchTuyaRealtimeSnapshot(): Result<TuyaRealtimeMetrics?> {
    val credentials = credentialsStore.getCredentials()
    if (!credentials.isTuyaConfigured) return Result.success(null)
    return try {
      Result.success(fetchTuyaRealtime(credentials, System.currentTimeMillis()))
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  private suspend fun fetchTuyaDayTotals(
    credentials: SolarCredentials,
    dateIso: String,
    nowMillis: Long,
    todayRealtime: TuyaRealtimeMetrics? = null,
  ): TuyaDailyTotals? {
    val baseUrl = EncryptedCredentialsStorage.normalizeTuyaBaseUrl(credentials.tuyaBaseUrl)
    val deviceId = credentials.tuyaDeviceId.trim()
    val service = networkClients.getTuyaApiService(baseUrl)
    val windows = TuyaDataUtils.buildDayWindows(dateIso = dateIso, nowMillis = nowMillis)

    suspend fun queryWindowForCode(
      code: String,
      startMs: Long,
      endMs: Long,
    ): com.example.data.remote.TuyaReportLogsResponse? {
      getOrLoginTuyaToken(credentials, forceRefresh = false)
      var resp =
        service.getReportLogs(
          deviceId = deviceId,
          codes = code,
          startTime = startMs,
          endTime = endMs,
          size = TuyaDataUtils.REPORT_LOGS_PAGE_SIZE,
        )
      var body = resp.body()
      if (isTuyaTokenExpired(resp.code(), body?.code)) {
        getOrLoginTuyaToken(credentials, forceRefresh = true)
        resp =
          service.getReportLogs(
            deviceId = deviceId,
            codes = code,
            startTime = startMs,
            endTime = endMs,
            size = TuyaDataUtils.REPORT_LOGS_PAGE_SIZE,
          )
        body = resp.body()
      }
      if (!resp.isSuccessful || body == null || !body.isSuccessful()) {
        return null
      }
      return body
    }

    suspend fun queryStartWindowWithFallback(
      code: String,
    ): com.example.data.remote.TuyaReportLogsResponse? {
      val initial = queryWindowForCode(code, windows.startWindowFromMs, windows.startWindowToMs)
      if (
        initial != null && initial.extractNumericValuesByCode(code).isNotEmpty()
      ) {
        return initial
      }
      if (windows.fallbackStartWindowToMs > windows.startWindowToMs) {
        return queryWindowForCode(code, windows.startWindowFromMs, windows.fallbackStartWindowToMs)
      }
      return initial
    }

    val startForwardLogs = queryStartWindowWithFallback(TuyaDataUtils.CODE_FORWARD_ENERGY)
    val endForwardLogs =
      queryWindowForCode(
        code = TuyaDataUtils.CODE_FORWARD_ENERGY,
        startMs = windows.endWindowFromMs,
        endMs = windows.endWindowToMs,
      )
    val startReverseLogs = queryStartWindowWithFallback(TuyaDataUtils.CODE_REVERSE_ENERGY)
    val endReverseLogs =
      queryWindowForCode(
        code = TuyaDataUtils.CODE_REVERSE_ENERGY,
        startMs = windows.endWindowFromMs,
        endMs = windows.endWindowToMs,
      )

    val todayIso =
      SimpleDateFormat("yyyy-MM-dd", Locale.US)
        .apply { timeZone = java.util.TimeZone.getTimeZone(TuyaDataUtils.SAO_PAULO_TZ_ID) }
        .format(Date(nowMillis))
    val isToday = dateIso == todayIso
    val fallbackEndForwardRaw =
      if (isToday) todayRealtime?.forwardEnergyTotalKwh?.takeIf { it > 0.0 }?.times(100.0)
      else null
    val fallbackEndReverseRaw =
      if (isToday) todayRealtime?.reverseEnergyTotalKwh?.takeIf { it > 0.0 }?.times(100.0)
      else null

    return TuyaDataUtils.computeDailyTotalsFromSeparateLogs(
      dateIso = dateIso,
      startForwardLogs = startForwardLogs,
      endForwardLogs = endForwardLogs,
      startReverseLogs = startReverseLogs,
      endReverseLogs = endReverseLogs,
      fallbackEndForwardRaw = fallbackEndForwardRaw,
      fallbackEndReverseRaw = fallbackEndReverseRaw,
    )
  }

  private suspend fun fetchTuyaRealtimeAndRecentDays(
    credentials: SolarCredentials,
    daysCount: Int,
    nowMillis: Long,
    includeRealtime: Boolean = true,
  ): TuyaFetchOutcome {
    return try {
      val realtime = if (includeRealtime) fetchTuyaRealtime(credentials, nowMillis) else null
      val dates = TuyaDataUtils.recentDateList(daysCount = daysCount, nowMillis = nowMillis)
      val totalsMap = LinkedHashMap<String, TuyaDailyTotals>()
      for (dateIso in dates) {
        val dayTotals =
          runCatching {
              fetchTuyaDayTotals(
                credentials = credentials,
                dateIso = dateIso,
                nowMillis = nowMillis,
                todayRealtime = realtime,
              )
            }
            .getOrNull()
        if (dayTotals != null) {
          totalsMap[dateIso] = dayTotals
        }
      }
      TuyaFetchOutcome.Success(
        realtime = realtime,
        dailyTotals = totalsMap,
      )
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: TuyaApiException) {
      TuyaFetchOutcome.Error(message = "Tuya: ${e.message}", diagnosticDetails = e.diagnostic)
    } catch (e: Exception) {
      TuyaFetchOutcome.Error(
        message = "Tuya: ${e.message ?: e::class.java.simpleName}",
        diagnosticDetails = "[Tuya] Exception: ${e::class.java.simpleName} ${e.message}",
      )
    }
  }

  companion object {
    fun buildLivoltekMonthBounds(yearMonth: String): Pair<String, String> {
      val parts = yearMonth.split("-")
      val cal = Calendar.getInstance()
      val y = parts.getOrNull(0)?.toIntOrNull() ?: cal.get(Calendar.YEAR)
      val m = (parts.getOrNull(1)?.toIntOrNull() ?: (cal.get(Calendar.MONTH) + 1)).coerceIn(1, 12)
      cal.clear()
      cal.set(y, m - 1, 1)
      val lastDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
      val ymPadded = "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}"
      val lastDayPadded = lastDay.toString().padStart(2, '0')
      return "$ymPadded-01 00:00:00" to "$ymPadded-$lastDayPadded 00:00:00"
    }
    const val INITIAL_BACKFILL_START_YEAR = 2022
    const val TUYA_BACKFILL_DAYS = 7
    private const val HYXI_PUBLIC_KEY_EXPIRED_CODE = "B000009"
    private const val HYXI_AUTH_NOT_LOGIN_CODE = "AUTH_NOT_LOGIN"
    private const val HYXI_TOO_MANY_LOGINS_CODE = "MP100011"
    private const val HYXI_LOGIN_COOLDOWN_MILLIS = 15 * 60 * 1000L
    private const val HYXI_PASSWORD_HMAC_ALGO = "HmacMD5"
    private const val DAILY_HISTORY_AUTO_SYNC_INTERVAL_MS = 10 * 60 * 1000L
    private const val AUTO_BACKFILL_SESSION_COOLDOWN_MS = 60 * 1000L

    fun incrementalDayPair(nowMillis: Long): Pair<String, String> {
      val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
      val todayCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
      val todayIso = sdf.format(todayCal.time)
      val yesterdayCal = (todayCal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
      val yesterdayIso = sdf.format(yesterdayCal.time)
      return yesterdayIso to todayIso
    }

    fun mergeIntradayPowerSeries(
      dateIso: String,
      hoymilesByTime: Map<String, Double>,
      hyxiByTime: Map<String, Double>,
      updatedAtMillis: Long = System.currentTimeMillis(),
    ): IntradayPowerSeries {
      fun parseBucket(hhmm: String): Int? {
        val parts = hhmm.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        val totalMin = h * 60 + m
        return (totalMin / 15) * 15
      }

      fun formatBucket(minuteOfDay: Int): String {
        val h = minuteOfDay / 60
        val m = minuteOfDay % 60
        return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
      }

      val hAccumulator = mutableMapOf<Int, MutableList<Double>>()
      for ((timeStr, powerW) in hoymilesByTime) {
        val bucket = parseBucket(timeStr) ?: continue
        hAccumulator.getOrPut(bucket) { mutableListOf() }.add(powerW.coerceAtLeast(0.0))
      }

      val xAccumulator = mutableMapOf<Int, MutableList<Double>>()
      for ((timeStr, powerW) in hyxiByTime) {
        val bucket = parseBucket(timeStr) ?: continue
        xAccumulator.getOrPut(bucket) { mutableListOf() }.add(powerW.coerceAtLeast(0.0))
      }

      val allSlots = (hAccumulator.keys + xAccumulator.keys).toSortedSet()
      val points =
        allSlots.map { slot ->
          val hAvg = hAccumulator[slot]?.let { list -> list.sum() / list.size } ?: 0.0
          val xAvg = xAccumulator[slot]?.let { list -> list.sum() / list.size } ?: 0.0
          IntradayPowerPoint(
            timeLabel = formatBucket(slot),
            minuteOfDay = slot,
            hoymilesPowerW = hAvg,
            hyxiPowerW = xAvg,
          )
        }
      return IntradayPowerSeries(
        dateIso = dateIso,
        points = points,
        updatedAtMillis = updatedAtMillis,
      )
    }
  }
}
