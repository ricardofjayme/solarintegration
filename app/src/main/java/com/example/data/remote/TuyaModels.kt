package com.example.data.remote

import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class TuyaTokenResponse(
  @SerializedName("success") val success: Boolean? = null,
  @SerializedName("code") val code: Int? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("result") val result: TuyaTokenResult? = null,
) {
  fun isSuccessful(): Boolean = success == true && !result?.accessToken.isNullOrBlank()

  fun errorSummary(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: code?.let { "Código Tuya $it" }
      ?: "Falha na autenticação Tuya"
}

data class TuyaTokenResult(
  @SerializedName("access_token") val accessToken: String? = null,
  @SerializedName("expire_time") val expireTime: Long? = null,
  @SerializedName("refresh_token") val refreshToken: String? = null,
  @SerializedName("uid") val uid: String? = null,
)

data class TuyaShadowPropertiesResponse(
  @SerializedName("success") val success: Boolean? = null,
  @SerializedName("code") val code: Int? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("result") val result: TuyaShadowResult? = null,
) {
  fun isSuccessful(): Boolean = success == true

  fun errorSummary(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: code?.let { "Código Tuya $it" }
      ?: "Falha ao ler propriedades Tuya"

  fun extractRealtimeMetrics(updatedAtMillis: Long = System.currentTimeMillis()): TuyaRealtimeMetrics? {
    val props = result?.properties ?: return null
    if (props.isEmpty()) return null
    val valuesByCode =
      props.mapNotNull { item ->
        val code = item.code?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
        val value = item.value.asDoubleOrNull() ?: return@mapNotNull null
        code to value
      }.toMap()
    if (valuesByCode.isEmpty()) return null

    return TuyaRealtimeMetrics(
      totalPowerWatts = (valuesByCode["total_power"] ?: 0.0) / 10.0,
      phaseAPowerWatts = (valuesByCode["power_a"] ?: 0.0) / 10.0,
      phaseBPowerWatts = (valuesByCode["power_b"] ?: 0.0) / 10.0,
      voltageVolts = (valuesByCode["voltage_a"] ?: 0.0) / 10.0,
      phaseACurrentAmps = (valuesByCode["current_a"] ?: 0.0) / 1000.0,
      phaseBCurrentAmps = (valuesByCode["current_b"] ?: 0.0) / 1000.0,
      forwardEnergyTotalKwh = (valuesByCode["forward_energy_total"] ?: 0.0) / 100.0,
      reverseEnergyTotalKwh = (valuesByCode["reverse_energy_total"] ?: 0.0) / 100.0,
      updatedAtMillis = updatedAtMillis,
    )
  }
}

data class TuyaShadowResult(
  @SerializedName("properties") val properties: List<TuyaShadowProperty>? = null,
)

data class TuyaShadowProperty(
  @SerializedName("code") val code: String? = null,
  @SerializedName("value") val value: JsonElement? = null,
  @SerializedName("time") val time: Long? = null,
)

data class TuyaReportLogsResponse(
  @SerializedName("success") val success: Boolean? = null,
  @SerializedName("code") val code: Int? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("result") val result: TuyaReportLogsResult? = null,
) {
  fun isSuccessful(): Boolean = success == true

  fun errorSummary(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: code?.let { "Código Tuya $it" }
      ?: "Falha ao ler logs Tuya"

  fun extractNumericValuesByCode(targetCode: String): List<Double> {
    return result?.logs.orEmpty().mapNotNull { item ->
      if (item.code != targetCode) return@mapNotNull null
      item.value.asDoubleOrNull()
    }
  }
}

data class TuyaReportLogsResult(
  @SerializedName("device_id") val deviceId: String? = null,
  @SerializedName("has_more") val hasMore: Boolean? = null,
  @SerializedName("logs") val logs: List<TuyaReportLogItem>? = null,
)

data class TuyaReportLogItem(
  @SerializedName("code") val code: String? = null,
  @SerializedName("event_time") val eventTime: Long? = null,
  @SerializedName("value") val value: JsonElement? = null,
)

data class TuyaRealtimeMetrics(
  val totalPowerWatts: Double = 0.0,
  val phaseAPowerWatts: Double = 0.0,
  val phaseBPowerWatts: Double = 0.0,
  val voltageVolts: Double = 0.0,
  val phaseACurrentAmps: Double = 0.0,
  val phaseBCurrentAmps: Double = 0.0,
  val forwardEnergyTotalKwh: Double = 0.0,
  val reverseEnergyTotalKwh: Double = 0.0,
  val updatedAtMillis: Long = 0L,
)

data class TuyaDailyTotals(
  val dateIso: String,
  val importKwh: Double,
  val exportKwh: Double,
)

data class TuyaDayWindows(
  val dateIso: String,
  val startWindowFromMs: Long,
  val startWindowToMs: Long,
  val endWindowFromMs: Long,
  val endWindowToMs: Long,
  val fallbackStartWindowToMs: Long = startWindowToMs,
)

object TuyaDataUtils {
  const val SAO_PAULO_TZ_ID = "America/Sao_Paulo"
  const val ENERGY_CODES = "forward_energy_total,reverse_energy_total"
  const val CODE_FORWARD_ENERGY = "forward_energy_total"
  const val CODE_REVERSE_ENERGY = "reverse_energy_total"
  const val REPORT_LOGS_PAGE_SIZE = 20

  fun buildDayWindows(
    dateIso: String,
    nowMillis: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getTimeZone(SAO_PAULO_TZ_ID),
  ): TuyaDayWindows {
    val parts = dateIso.split("-")
    val cal = Calendar.getInstance(timeZone)
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
    val todayIso = sdf.format(Date(nowMillis))

    val year = parts.getOrNull(0)?.toIntOrNull() ?: cal.get(Calendar.YEAR)
    val month = (parts.getOrNull(1)?.toIntOrNull() ?: (cal.get(Calendar.MONTH) + 1)).coerceIn(1, 12)
    val day = (parts.getOrNull(2)?.toIntOrNull() ?: cal.get(Calendar.DAY_OF_MONTH)).coerceIn(1, 31)

    cal.clear()
    cal.timeZone = timeZone
    cal.set(year, month - 1, day, 0, 0, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val startOfDayMs = cal.timeInMillis

    cal.set(year, month - 1, day, 1, 0, 0)
    val startWindowEndMs = cal.timeInMillis

    cal.set(year, month - 1, day, 6, 0, 0)
    val fallbackStartRawMs = cal.timeInMillis

    val endWindowFromMs: Long
    val endWindowToMs: Long
    val fallbackStartWindowToMs: Long
    if (dateIso == todayIso) {
      endWindowToMs = nowMillis.coerceAtLeast(startOfDayMs)
      endWindowFromMs = (endWindowToMs - 3_600_000L).coerceAtLeast(startOfDayMs)
      fallbackStartWindowToMs = minOf(fallbackStartRawMs, endWindowToMs).coerceAtLeast(startWindowEndMs)
    } else {
      cal.set(year, month - 1, day, 22, 30, 0)
      cal.set(Calendar.MILLISECOND, 0)
      endWindowFromMs = cal.timeInMillis
      cal.set(year, month - 1, day, 23, 59, 59)
      cal.set(Calendar.MILLISECOND, 999)
      endWindowToMs = cal.timeInMillis
      fallbackStartWindowToMs = fallbackStartRawMs
    }

    return TuyaDayWindows(
      dateIso = dateIso,
      startWindowFromMs = startOfDayMs,
      startWindowToMs = startWindowEndMs,
      endWindowFromMs = endWindowFromMs,
      endWindowToMs = endWindowToMs,
      fallbackStartWindowToMs = fallbackStartWindowToMs,
    )
  }

  fun computeDailyTotals(
    dateIso: String,
    startLogs: TuyaReportLogsResponse?,
    endLogs: TuyaReportLogsResponse?,
  ): TuyaDailyTotals? {
    return computeDailyTotalsFromSeparateLogs(
      dateIso = dateIso,
      startForwardLogs = startLogs,
      endForwardLogs = endLogs,
      startReverseLogs = startLogs,
      endReverseLogs = endLogs,
    )
  }

  fun computeDailyTotalsFromSeparateLogs(
    dateIso: String,
    startForwardLogs: TuyaReportLogsResponse?,
    endForwardLogs: TuyaReportLogsResponse?,
    startReverseLogs: TuyaReportLogsResponse?,
    endReverseLogs: TuyaReportLogsResponse?,
    fallbackEndForwardRaw: Double? = null,
    fallbackEndReverseRaw: Double? = null,
  ): TuyaDailyTotals? {
    val importKwh =
      computeSingleCodeDeltaKwh(
        startLogs = startForwardLogs,
        endLogs = endForwardLogs,
        targetCode = CODE_FORWARD_ENERGY,
        fallbackEndRaw = fallbackEndForwardRaw,
      )
    val exportKwh =
      computeSingleCodeDeltaKwh(
        startLogs = startReverseLogs,
        endLogs = endReverseLogs,
        targetCode = CODE_REVERSE_ENERGY,
        fallbackEndRaw = fallbackEndReverseRaw,
      )
    if (importKwh == null && exportKwh == null) return null
    return TuyaDailyTotals(
      dateIso = dateIso,
      importKwh = importKwh ?: 0.0,
      exportKwh = exportKwh ?: 0.0,
    )
  }

  private fun computeSingleCodeDeltaKwh(
    startLogs: TuyaReportLogsResponse?,
    endLogs: TuyaReportLogsResponse?,
    targetCode: String,
    fallbackEndRaw: Double?,
  ): Double? {
    val startValues = startLogs?.extractNumericValuesByCode(targetCode).orEmpty()
    val endValues = endLogs?.extractNumericValuesByCode(targetCode).orEmpty()
    if (startValues.isEmpty() && endValues.isEmpty()) return null

    val minVal =
      if (startValues.isNotEmpty()) startValues.minOrNull()
      else endValues.minOrNull()

    val validFallback =
      fallbackEndRaw?.takeIf { it > 0.0 && (minVal == null || it >= minVal) }
    val endCandidates =
      buildList {
        addAll(endValues)
        if (validFallback != null) add(validFallback)
      }
    val maxVal =
      if (endCandidates.isNotEmpty()) endCandidates.maxOrNull()
      else startValues.maxOrNull()

    return if (minVal != null && maxVal != null) {
      ((maxVal - minVal) / 100.0).coerceAtLeast(0.0)
    } else {
      0.0
    }
  }

  fun recentDateList(
    daysCount: Int,
    nowMillis: Long = System.currentTimeMillis(),
    timeZone: TimeZone = TimeZone.getTimeZone(SAO_PAULO_TZ_ID),
  ): List<String> {
    val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { this.timeZone = timeZone }
    val cal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
    val dates = ArrayList<String>(daysCount.coerceAtLeast(0))
    for (offset in (daysCount - 1) downTo 0) {
      val c = (cal.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -offset) }
      dates.add(sdf.format(c.time))
    }
    return dates
  }
}

private fun JsonElement?.asDoubleOrNull(): Double? {
  if (this == null || this.isJsonNull) return null
  if (!this.isJsonPrimitive) return null
  val prim = this.asJsonPrimitive
  return when {
    prim.isNumber -> prim.asDouble
    prim.isString -> prim.asString.trim().replace(',', '.').toDoubleOrNull()
    else -> null
  }
}
