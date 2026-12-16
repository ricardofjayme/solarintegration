package com.example.data.remote

import android.os.Build
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class HyxiEnBodyRequest(
  @SerializedName("enBody") val enBody: String,
)

data class HyxiGetSaltPlainPayload(
  @SerializedName("saltType") val saltType: String = "2",
  @SerializedName("username") val username: String,
  @SerializedName("nodeCode") val nodeCode: String,
)

data class HyxiPwdLoginPlainPayload(
  @SerializedName("password") val password: String,
  @SerializedName("username") val username: String,
  @SerializedName("nodeCode") val nodeCode: String,
)

data class HyxiPublicKeyData(
  @SerializedName("rsaPublicKey") val rsaPublicKey: String? = null,
) {
  val resolvedPublicKey: String?
    get() = rsaPublicKey?.trim()?.takeIf { it.isNotBlank() }
}

data class HyxiGetPublicKeyResponse(
  @SerializedName("code") val code: String? = null,
  @SerializedName("success") val success: Boolean? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("message") val message: String? = null,
  @SerializedName("enBody") val enBody: String? = null,
  @SerializedName("data") val data: JsonElement? = null,
) {
  fun isSuccessful(): Boolean =
    success != false && (success == true || code == "200" || code == "0")

  fun extractPublicKey(gson: Gson = Gson()): String? {
    HyxiEnvelopeParser.unwrapEnBodyElement(enBody = enBody, data = data)?.let { inner ->
      runCatching { gson.fromJson(inner, HyxiPublicKeyData::class.java)?.resolvedPublicKey }
        .getOrNull()
        ?.let { return it }
      if (inner.isJsonObject) {
        val obj = inner.asJsonObject
        obj.get("data")?.takeIf { it.isJsonObject }?.let { nested ->
          runCatching { gson.fromJson(nested, HyxiPublicKeyData::class.java)?.resolvedPublicKey }
            .getOrNull()
            ?.let { return it }
        }
      }
    }
    val el = data ?: return null
    if (el.isJsonPrimitive && el.asJsonPrimitive.isString) {
      return el.asString.trim().takeIf { it.isNotBlank() }
    }
    if (!el.isJsonObject) return null
    return runCatching { gson.fromJson(el, HyxiPublicKeyData::class.java)?.resolvedPublicKey }
      .getOrNull()
  }

  fun errorMessage(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: message?.takeIf { it.isNotBlank() }
      ?: "Erro ao obter chave pública HYXI (code=$code)"
}

data class HyxiGetSaltData(
  @SerializedName("salt") val salt: String? = null,
  @SerializedName("random") val random: String? = null,
) {
  val resolvedSalt: String?
    get() = salt?.takeIf { it.isNotEmpty() }

  val resolvedRandom: String?
    get() = random?.takeIf { it.isNotEmpty() }
}

data class HyxiGetSaltResponse(
  @SerializedName("code") val code: String? = null,
  @SerializedName("success") val success: Boolean? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("message") val message: String? = null,
  @SerializedName("enBody") val enBody: String? = null,
  @SerializedName("data") val data: JsonElement? = null,
) {
  fun isSuccessful(): Boolean =
    success != false && (success == true || code == "200" || code == "0")

  fun extractSaltData(gson: Gson = Gson()): HyxiGetSaltData? {
    HyxiEnvelopeParser.unwrapEnBodyElement(enBody = enBody, data = data)?.let { inner ->
      if (inner.isJsonObject) {
        val obj = inner.asJsonObject
        val target = obj.get("data")?.takeIf { it.isJsonObject } ?: obj
        runCatching { gson.fromJson(target, HyxiGetSaltData::class.java) }
          .getOrNull()
          ?.takeIf { it.resolvedSalt != null && it.resolvedRandom != null }
          ?.let { return it }
      }
    }
    val el = data ?: return null
    if (!el.isJsonObject) return null
    return runCatching { gson.fromJson(el, HyxiGetSaltData::class.java) }.getOrNull()
  }

  fun errorMessage(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: message?.takeIf { it.isNotBlank() }
      ?: "Erro ao obter salt HYXI (code=$code)"
}

data class HyxiPwdLoginData(
  @SerializedName("accessToken") val accessToken: String? = null,
  @SerializedName("tokeType") val tokeType: String? = null,
  @SerializedName("validitySeconds") val validitySeconds: String? = null,
) {
  val resolvedAccessToken: String?
    get() = accessToken?.trim()?.takeIf { it.isNotBlank() }

  val resolvedTokenType: String
    get() = tokeType?.trim()?.takeIf { it.isNotBlank() } ?: "Bearer"

  val resolvedValiditySeconds: Long
    get() = validitySeconds?.trim()?.toLongOrNull()?.takeIf { it > 0L } ?: 28_800L
}

data class HyxiPwdLoginResponse(
  @SerializedName("code") val code: String? = null,
  @SerializedName("success") val success: Boolean? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("message") val message: String? = null,
  @SerializedName("enBody") val enBody: String? = null,
  @SerializedName("data") val data: JsonElement? = null,
) {
  fun isSuccessful(): Boolean =
    success != false && (success == true || code == "200" || code == "0")

  fun extractLoginData(gson: Gson = Gson()): HyxiPwdLoginData? {
    HyxiEnvelopeParser.unwrapEnBodyElement(enBody = enBody, data = data)?.let { inner ->
      if (inner.isJsonObject) {
        val obj = inner.asJsonObject
        val target = obj.get("data")?.takeIf { it.isJsonObject } ?: obj
        runCatching { gson.fromJson(target, HyxiPwdLoginData::class.java) }
          .getOrNull()
          ?.takeIf { it.resolvedAccessToken != null }
          ?.let { return it }
      }
    }
    val el = data ?: return null
    if (!el.isJsonObject) return null
    return runCatching { gson.fromJson(el, HyxiPwdLoginData::class.java) }.getOrNull()
  }

  fun extractLoginKeyNames(): List<String> {
    HyxiEnvelopeParser.unwrapEnBodyElement(enBody = enBody, data = data)?.let { inner ->
      if (inner.isJsonObject) {
        val obj = inner.asJsonObject
        val target = obj.get("data")?.takeIf { it.isJsonObject }?.asJsonObject ?: obj
        return target.keySet().sorted()
      }
    }
    val el = data ?: return emptyList()
    if (!el.isJsonObject) return emptyList()
    return el.asJsonObject.keySet().sorted()
  }

  fun errorMessage(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: message?.takeIf { it.isNotBlank() }
      ?: "Erro no login HYXI (code=$code)"
}

data class HyxiWebPlantItem(
  @SerializedName("plantId") val plantId: String? = null,
  @SerializedName("plantName") val plantName: String? = null,
  @SerializedName("todayYield") val todayYield: Double? = null,
  @SerializedName("totalYield") val totalYield: Double? = null,
  @SerializedName("realtimePower") val realtimePower: Double? = null,
)

data class HyxiWebPlantDataContainer(
  @SerializedName("plantList") val plantList: List<HyxiWebPlantItem>? = null,
)

data class HyxiWebQueryPlantData(
  @SerializedName("plantData") val plantData: HyxiWebPlantDataContainer? = null,
  @SerializedName("plantList") val plantList: List<HyxiWebPlantItem>? = null,
)

data class HyxiQueryPlantResponse(
  @SerializedName("code") val code: String? = null,
  @SerializedName("success") val success: Boolean? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("message") val message: String? = null,
  @SerializedName("enBody") val enBody: String? = null,
  @SerializedName("data") val data: JsonElement? = null,
) {
  fun isSuccessful(): Boolean =
    success != false && (success == true || code == "200" || code == "0")

  fun extractFirstPlant(gson: Gson = Gson()): HyxiWebPlantItem? {
    HyxiEnvelopeParser.unwrapEnBodyElement(enBody = enBody, data = data)?.let { inner ->
      if (inner.isJsonObject) {
        val obj = inner.asJsonObject
        val target = obj.get("data")?.takeIf { it.isJsonObject } ?: obj
        runCatching {
            val parsed = gson.fromJson(target, HyxiWebQueryPlantData::class.java)
            parsed?.plantData?.plantList?.firstOrNull() ?: parsed?.plantList?.firstOrNull()
          }
          .getOrNull()
          ?.let { return it }
      }
    }
    val el = data ?: return null
    if (!el.isJsonObject) return null
    return runCatching {
        val parsed = gson.fromJson(el, HyxiWebQueryPlantData::class.java)
        parsed?.plantData?.plantList?.firstOrNull() ?: parsed?.plantList?.firstOrNull()
      }
      .getOrNull()
  }

  fun errorMessage(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: message?.takeIf { it.isNotBlank() }
      ?: "Falha na consulta da usina HYXI (code=$code)"
}

data class HyxiStatDataPayload(
  @SerializedName("timePoint") val timePoint: List<Long?>? = null,
  @SerializedName("timeZone") val timeZone: String? = null,
  @SerializedName("yield") val yield: List<Double?>? = null,
)

data class HyxiPlantEnergyStatisticsResponse(
  @SerializedName("code") val code: String? = null,
  @SerializedName("success") val success: Boolean? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("message") val message: String? = null,
  @SerializedName("enBody") val enBody: String? = null,
  @SerializedName("data") val data: JsonElement? = null,
) {
  fun isSuccessful(): Boolean =
    success != false && (success == true || code == "200" || code == "0")

  fun extractDailyKwhMap(fallbackEndDate: String? = null): Map<String, Double> {
    return extractKwhMap(
      granularity = com.example.data.local.PeriodGranularity.DAY,
      fallbackYearMonth = fallbackEndDate?.takeIf { it.length >= 7 }?.substring(0, 7),
      fallbackYear = fallbackEndDate?.takeIf { it.length >= 4 }?.substring(0, 4),
    )
  }

  fun extractMonthlyKwhMap(fallbackYear: String? = null): Map<String, Double> {
    return extractKwhMap(
      granularity = com.example.data.local.PeriodGranularity.MONTH,
      fallbackYearMonth = null,
      fallbackYear = fallbackYear?.take(4),
    )
  }

  fun extractStatSeries(
    timeType: String,
    gson: Gson = Gson(),
  ): Map<String, Double> {
    val target = unwrapPayloadTarget() ?: return emptyMap()
    if (!target.isJsonObject) return emptyMap()
    val payload =
      runCatching { gson.fromJson(target, HyxiStatDataPayload::class.java) }.getOrNull()
        ?: return emptyMap()
    val timePoints = payload.timePoint ?: return emptyMap()
    val yields = payload.yield ?: return emptyMap()
    val count = minOf(timePoints.size, yields.size)
    if (count == 0) return emptyMap()

    val tzId = payload.timeZone?.trim()?.takeIf { it.isNotEmpty() } ?: "America/Sao_Paulo"
    val pattern = if (timeType == "3") "yyyy-MM" else "yyyy-MM-dd"
    val result = LinkedHashMap<String, Double>()
    for (i in 0 until count) {
      val ts = timePoints[i] ?: continue
      val valKwh = yields[i] ?: continue
      if (valKwh.isNaN() || valKwh.isInfinite()) continue
      val key = formatUnixTimestamp(ts, tzId, pattern) ?: continue
      result[key] = valKwh
    }
    return result.entries.sortedBy { it.key }.associateTo(LinkedHashMap()) { it.key to it.value }
  }

  fun extractHourlyPowerWMap(
    targetDateIso: String? = null,
    gson: Gson = Gson(),
  ): Map<String, Double> {
    val target = unwrapPayloadTarget() ?: return emptyMap()
    if (!target.isJsonObject) return emptyMap()
    val payload =
      runCatching { gson.fromJson(target, HyxiStatDataPayload::class.java) }.getOrNull()
        ?: return emptyMap()
    val timePoints = payload.timePoint ?: return emptyMap()
    val yields = payload.yield ?: return emptyMap()
    val count = minOf(timePoints.size, yields.size)
    if (count == 0) return emptyMap()

    val tzId = payload.timeZone?.trim()?.takeIf { it.isNotEmpty() } ?: "America/Sao_Paulo"
    val result = LinkedHashMap<String, Double>()
    for (i in 0 until count) {
      val ts = timePoints[i] ?: continue
      val powerW = yields[i] ?: continue
      if (powerW.isNaN() || powerW.isInfinite()) continue
      if (!targetDateIso.isNullOrBlank()) {
        val itemDate = formatUnixTimestamp(ts, tzId, "yyyy-MM-dd")
        if (itemDate != targetDateIso) continue
      }
      val hm = formatUnixTimestamp(ts, tzId, "HH:mm") ?: continue
      result[hm] = powerW.coerceAtLeast(0.0)
    }
    return result.entries.sortedBy { it.key }.associateTo(LinkedHashMap()) { it.key to it.value }
  }

  fun extractKwhMap(
    granularity: com.example.data.local.PeriodGranularity,
    fallbackYearMonth: String? = null,
    fallbackYear: String? = null,
  ): Map<String, Double> {
    val statTimeType =
      when (granularity) {
        com.example.data.local.PeriodGranularity.MONTH -> "3"
        else -> "2"
      }
    val statMap = extractStatSeries(timeType = statTimeType)
    if (statMap.isNotEmpty()) return statMap

    val target = unwrapPayloadTarget() ?: return emptyMap()
    val parsed = LinkedHashMap<String, Double>()
    HyxiEnergyStatsParser.extractInto(
      el = target,
      granularity = granularity,
      fallbackYearMonth = fallbackYearMonth,
      fallbackYear = fallbackYear,
      out = parsed,
    )
    if (parsed.isEmpty()) return emptyMap()
    return parsed.entries.sortedBy { it.key }.associateTo(LinkedHashMap()) { it.key to it.value }
  }

  fun diagnosticDataPreview(maxChars: Int = 220): String {
    val target = unwrapPayloadTarget() ?: data
    return target?.toString()?.take(maxChars) ?: "null"
  }

  private fun unwrapPayloadTarget(): JsonElement? {
    val rootElement =
      HyxiEnvelopeParser.unwrapEnBodyElement(enBody = enBody, data = data) ?: data ?: return null
    return if (rootElement.isJsonObject && rootElement.asJsonObject.has("data")) {
      val nested = rootElement.asJsonObject.get("data")
      if (nested != null && !nested.isJsonNull && (nested.isJsonArray || nested.isJsonObject)) {
        nested
      } else {
        rootElement
      }
    } else {
      rootElement
    }
  }

  fun errorMessage(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: message?.takeIf { it.isNotBlank() }
      ?: "Falha ao consultar histórico HYXI (code=$code)"

  private fun formatUnixTimestamp(
    rawTimestamp: Long,
    timeZoneId: String,
    pattern: String,
  ): String? {
    val epochSeconds = if (rawTimestamp > 99_999_999_999L) rawTimestamp / 1000L else rawTimestamp
    return runCatching {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val zone = runCatching { ZoneId.of(timeZoneId) }.getOrElse { ZoneId.of("America/Sao_Paulo") }
        Instant.ofEpochSecond(epochSeconds)
          .atZone(zone)
          .format(DateTimeFormatter.ofPattern(pattern, Locale.US))
      } else {
        val sdf = SimpleDateFormat(pattern, Locale.US)
        sdf.timeZone = TimeZone.getTimeZone(timeZoneId)
        sdf.format(Date(epochSeconds * 1000L))
      }
    }.getOrNull()
  }
}

data class HyxiStatRequest(
  @SerializedName("plantId") val plantId: String,
  @SerializedName("timeType") val timeType: String,
  @SerializedName("startTime") val startTime: String,
  @SerializedName("content") val content: Int = 2,
)

internal object HyxiEnergyStatsParser {
  private val dateKeys =
    listOf(
      "date",
      "time",
      "statisticsTime",
      "statTime",
      "dataTime",
      "timeStr",
      "day",
      "month",
      "x",
      "createTime",
      "key",
    )
  private val pvKeys =
    listOf(
      "pv",
      "pvYield",
      "pvEnergy",
      "photovoltaic",
      "pvGeneration",
      "pvValue",
      "pvPowerGeneration",
      "generation",
      "yield",
      "todayYield",
      "monthYield",
      "energy",
      "value",
      "val",
      "y",
      "total",
    )
  private val listKeys =
    listOf(
      "list",
      "records",
      "items",
      "dataList",
      "statisticsList",
      "energyList",
      "plantEnergyList",
      "plantEnergyStatisticsList",
      "chartList",
      "rows",
      "data",
    )
  private val xAxisKeys =
    listOf("xAxis", "xaxis", "timeList", "dateList", "times", "dates", "x", "categories", "labels", "timePoint", "abscissa", "time", "date")
  private val yAxisKeys =
    listOf("pv", "pvList", "pvYield", "pvEnergy", "photovoltaic", "pvGeneration", "yAxis", "yaxis", "values", "energyList", "dataList", "data", "yield", "y")

  fun extractInto(
    el: JsonElement,
    granularity: com.example.data.local.PeriodGranularity,
    fallbackYearMonth: String?,
    fallbackYear: String?,
    out: MutableMap<String, Double>,
    depth: Int = 0,
  ) {
    if (el.isJsonNull || depth > 2) return
    if (el.isJsonArray) {
      parseItemArray(el.asJsonArray, granularity, fallbackYearMonth, fallbackYear, defaultUnitFactor = 1.0, out = out)
      return
    }
    if (!el.isJsonObject) return
    val obj = el.asJsonObject
    val unitFactor = unitToKwhFactor(firstString(obj, "unit", "energyUnit"))

    for (key in listKeys) {
      val candidate = obj.get(key)
      if (candidate != null && candidate.isJsonArray && candidate.asJsonArray.any { it.isJsonObject }) {
        parseItemArray(candidate.asJsonArray, granularity, fallbackYearMonth, fallbackYear, unitFactor, out)
        if (out.isNotEmpty()) return
      }
    }

    // Fallback: inspect any JsonArray of JsonObjects under any key
    for (entry in obj.entrySet()) {
      val candidate = entry.value
      if (candidate.isJsonArray && candidate.asJsonArray.any { it.isJsonObject }) {
        parseItemArray(candidate.asJsonArray, granularity, fallbackYearMonth, fallbackYear, unitFactor, out)
        if (out.isNotEmpty()) return
      }
    }

    val xKeyEntry =
      xAxisKeys.firstNotNullOfOrNull { k ->
        obj.get(k)?.takeIf { it.isJsonArray && it.asJsonArray.any { item -> item.isJsonPrimitive } }?.let { k to it.asJsonArray }
      }
    val xArr = xKeyEntry?.second
    val yArr =
      yAxisKeys.firstNotNullOfOrNull { k ->
        obj.get(k)?.takeIf { it.isJsonArray && it.asJsonArray.any { item -> item.isJsonPrimitive } }?.asJsonArray
      }
        ?: findSeriesArray(obj)
        ?: obj.entrySet().firstOrNull { (k, v) ->
          k != xKeyEntry?.first &&
            v.isJsonArray &&
            v.asJsonArray.any { el -> primitiveDouble(el) != null }
        }?.value?.asJsonArray

    if (xArr != null && yArr != null) {
      val count = minOf(xArr.size(), yArr.size())
      for (i in 0 until count) {
        val rawDate = primitiveString(xArr[i]) ?: continue
        val rawVal = primitiveDouble(yArr[i]) ?: continue
        val iso = normalizeDateIso(rawDate, granularity, fallbackYearMonth, fallbackYear) ?: continue
        out[iso] = rawVal * unitFactor
      }
      if (out.isNotEmpty()) return
    }

    // Direct map of {"2026-12-14": 18.5, ...}
    for (entry in obj.entrySet()) {
      val iso = normalizeDateIso(entry.key, granularity, fallbackYearMonth, fallbackYear) ?: continue
      val rawVal = primitiveDouble(entry.value) ?: continue
      out[iso] = rawVal * unitFactor
    }
    if (out.isNotEmpty()) return

    // Nested JsonObject fallback (e.g. data.chartData.xAxis / data.statistics.list)
    for (entry in obj.entrySet()) {
      val child = entry.value
      if (child.isJsonObject) {
        extractInto(child, granularity, fallbackYearMonth, fallbackYear, out, depth + 1)
        if (out.isNotEmpty()) return
      }
    }
  }

  private fun findSeriesArray(obj: com.google.gson.JsonObject): com.google.gson.JsonArray? {
    val seriesEl = obj.get("series")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
    val objects = seriesEl.mapNotNull { it.takeIf { el -> el.isJsonObject }?.asJsonObject }
    val pvSeries =
      objects.firstOrNull { item ->
        val name = firstString(item, "name", "label", "type", "code")?.lowercase().orEmpty()
        name.contains("pv") ||
          name.contains("solar") ||
          name.contains("photovoltaic") ||
          name.contains("ger") ||
          name.contains("yield")
      } ?: objects.firstOrNull()
    return pvSeries?.let { item ->
      listOf("data", "values", "yAxis", "list")
        .firstNotNullOfOrNull { k -> item.get(k)?.takeIf { it.isJsonArray }?.asJsonArray }
    }
  }

  private fun parseItemArray(
    arr: com.google.gson.JsonArray,
    granularity: com.example.data.local.PeriodGranularity,
    fallbackYearMonth: String?,
    fallbackYear: String?,
    defaultUnitFactor: Double,
    out: MutableMap<String, Double>,
  ) {
    for (el in arr) {
      if (!el.isJsonObject) continue
      val item = el.asJsonObject
      val rawDate = firstString(item, *dateKeys.toTypedArray()) ?: continue
      val rawVal = firstDouble(item, *pvKeys.toTypedArray()) ?: continue
      val itemFactor =
        firstString(item, "unit", "energyUnit")?.let { unitToKwhFactor(it) } ?: defaultUnitFactor
      val iso = normalizeDateIso(rawDate, granularity, fallbackYearMonth, fallbackYear) ?: continue
      out[iso] = rawVal * itemFactor
    }
  }

  private val monthAliases =
    mapOf(
      "jan" to 1,
      "feb" to 2, "fev" to 2,
      "mar" to 3,
      "apr" to 4, "abr" to 4,
      "may" to 5, "mai" to 5,
      "jun" to 6,
      "jul" to 7,
      "aug" to 8, "ago" to 8,
      "sep" to 9, "set" to 9,
      "oct" to 10, "out" to 10,
      "nov" to 11,
      "dec" to 12, "dez" to 12,
    )

  fun normalizeDateIso(
    raw: String,
    granularity: com.example.data.local.PeriodGranularity = com.example.data.local.PeriodGranularity.DAY,
    fallbackYearMonth: String? = null,
    fallbackYear: String? = null,
  ): String? {
    val clean = raw.trim().replace("/", "-").substringBefore("T").substringBefore(" ")
    if (granularity == com.example.data.local.PeriodGranularity.MONTH) {
      Regex("""^(\d{4})-(\d{1,2})(?:-\d{1,2})?$""").find(clean)?.let { match ->
        val (y, m) = match.destructured
        return "$y-${m.padStart(2, '0')}"
      }
      Regex("""^(\d{4})(\d{2})(?:\d{2})?$""").find(clean)?.let { match ->
        val (y, m) = match.destructured
        return "$y-$m"
      }
      if (!fallbackYear.isNullOrBlank() && fallbackYear.length == 4) {
        Regex("""^(\d{1,2})月?$""").find(clean)?.let { match ->
          val m = match.groupValues[1].toIntOrNull()
          if (m != null && m in 1..12) {
            return "$fallbackYear-${m.toString().padStart(2, '0')}"
          }
        }
        val aliasMonth = monthAliases[clean.lowercase().take(3)]
        if (aliasMonth != null) {
          return "$fallbackYear-${aliasMonth.toString().padStart(2, '0')}"
        }
      }
      return null
    }

    Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""").find(clean)?.let { match ->
      val (y, m, d) = match.destructured
      return "$y-${m.padStart(2, '0')}-${d.padStart(2, '0')}"
    }
    Regex("""^(\d{4})(\d{2})(\d{2})$""").find(clean)?.let { match ->
      val (y, m, d) = match.destructured
      return "$y-$m-$d"
    }
    val yearRef = fallbackYear ?: fallbackYearMonth?.take(4)
    if (!yearRef.isNullOrBlank() && yearRef.length == 4) {
      Regex("""^(\d{1,2})-(\d{1,2})$""").find(clean)?.let { match ->
        val (m, d) = match.destructured
        return "$yearRef-${m.padStart(2, '0')}-${d.padStart(2, '0')}"
      }
    }
    if (!fallbackYearMonth.isNullOrBlank() && fallbackYearMonth.length == 7) {
      Regex("""^(\d{1,2})$""").find(clean)?.let { match ->
        val d = match.groupValues[1]
        return "$fallbackYearMonth-${d.padStart(2, '0')}"
      }
    }
    return null
  }

  private fun unitToKwhFactor(unit: String?): Double {
    return when (unit?.trim()?.lowercase()) {
      "wh" -> 0.001
      "mwh" -> 1000.0
      else -> 1.0 // HYXI plantEnergyStatistics reports energy in kWh
    }
  }

  private fun primitiveString(el: JsonElement): String? {
    if (!el.isJsonPrimitive) return null
    val s = el.asString.trim()
    return s.takeIf { it.isNotEmpty() && it != "null" }
  }

  private fun primitiveDouble(el: JsonElement): Double? {
    if (!el.isJsonPrimitive) return null
    val prim = el.asJsonPrimitive
    return if (prim.isNumber) prim.asDouble else prim.asString.trim().toDoubleOrNull()
  }

  private fun firstString(obj: com.google.gson.JsonObject, vararg keys: String): String? {
    for (key in keys) {
      val el = obj.get(key) ?: continue
      primitiveString(el)?.let { return it }
    }
    return null
  }

  private fun firstDouble(obj: com.google.gson.JsonObject, vararg keys: String): Double? {
    for (key in keys) {
      val el = obj.get(key) ?: continue
      primitiveDouble(el)?.let { return it }
    }
    return null
  }
}

internal object HyxiEnvelopeParser {
  fun unwrapEnBodyElement(enBody: String?, data: JsonElement?): JsonElement? {
    val cipherText =
      enBody?.trim()?.takeIf { it.isNotEmpty() }
        ?: run {
          if (data != null && data.isJsonObject) {
            data
              .asJsonObject
              .get("enBody")
              ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }
              ?.asString
              ?.trim()
              ?.takeIf { it.isNotEmpty() }
          } else {
            null
          }
        }
        ?: return null

    return runCatching {
        val decryptedJson = HyxiCrypto.aesDecrypt(cipherText)
        JsonParser.parseString(decryptedJson)
      }
      .getOrNull()
  }
}
