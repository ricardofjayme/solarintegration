package com.example.data.remote

import com.example.data.local.PeriodGranularity
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.annotations.SerializedName

data class HoymilesLoginRequest(
  @SerializedName("u") val username: String,
  @SerializedName("ch") val challenge: String,
  @SerializedName("n") val nonce: String,
)

data class HoymilesPreInspRequest(
  @SerializedName("u") val username: String,
)

data class HoymilesPreInspResponse(
  @SerializedName("status") val status: String? = null,
  @SerializedName("message") val message: String? = null,
  @SerializedName("data") val data: JsonElement? = null,
) {
  fun extractData(gson: Gson = defaultGson): HoymilesPreInspData? {
    val el = data ?: return null
    if (!el.isJsonObject) return null
    return gson.fromJson(el, HoymilesPreInspData::class.java)
  }

  companion object {
    private val defaultGson = Gson()
  }
}

data class HoymilesPreInspData(
  @SerializedName("n") val nonce: String? = null,
  @SerializedName("a") val salt: String? = null,
  @SerializedName("v") val version: Int? = null,
  @SerializedName("dc") val dataCenter: Int? = null,
  @SerializedName("f") val failCount: Int? = null,
  @SerializedName("t") val ttlSeconds: Int? = null,
)

data class HoymilesLoginResponse(
  @SerializedName("status") val status: String? = null,
  @SerializedName("message") val message: String? = null,
  @SerializedName("data") val data: JsonElement? = null,
) {
  fun extractToken(gson: Gson = defaultGson): String? {
    val el = data ?: return null
    return when {
      el.isJsonObject -> {
        val parsed = gson.fromJson(el, HoymilesLoginData::class.java)
        parsed?.token?.takeIf { it.isNotBlank() }
      }
      el.isJsonPrimitive && status == "0" -> el.asString.trim().takeIf { it.isNotEmpty() }
      else -> null
    }
  }

  fun errorSummary(): String {
    val extra =
      data?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
    val parts =
      listOfNotNull(
        message?.takeIf { it.isNotBlank() },
        extra?.takeIf { it != message },
        status?.let { "status=$it" },
      )
    return if (parts.isNotEmpty()) parts.joinToString(" · ") else "Erro desconhecido"
  }

  companion object {
    private val defaultGson = Gson()
  }
}

data class HoymilesLoginData(@SerializedName("token") val token: String? = null)

data class HoymilesRealDataRequest(@SerializedName("sid") val sid: Long)

data class HoymilesEqHistoryRequest(
  @SerializedName("sid") val sid: Long,
  @SerializedName("mode") val mode: Int,
  @SerializedName("start_date") val startDate: String,
  @SerializedName("end_date") val endDate: String,
)

data class HoymilesDateDataRequest(
  @SerializedName("sid") val sid: Long,
  @SerializedName("start_date") val startDate: String,
  @SerializedName("end_date") val endDate: String,
  @SerializedName("type") val type: Int = 1,
)

data class HoymilesRealDataResponse(
  @SerializedName("status") val status: String? = null,
  @SerializedName("message") val message: String? = null,
  @SerializedName("data") val data: JsonElement? = null,
) {
  fun extractRealData(gson: Gson = defaultGson): HoymilesRealData? {
    val el = data ?: return null
    if (!el.isJsonObject) return null
    return gson.fromJson(el, HoymilesRealData::class.java)
  }

  fun errorSummary(): String {
    val extra =
      data?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.takeIf { it.isNotEmpty() }
    val parts =
      listOfNotNull(
        message?.takeIf { it.isNotBlank() },
        extra?.takeIf { it != message },
        status?.let { "status=$it" },
      )
    return if (parts.isNotEmpty()) parts.joinToString(" · ") else "Erro desconhecido"
  }

  companion object {
    private val defaultGson = Gson()
  }
}

data class HoymilesRealData(
  @SerializedName("today_eq") val todayEqWh: String? = null,
  @SerializedName("month_eq") val monthEqWh: String? = null,
  @SerializedName("year_eq") val yearEqWh: String? = null,
  @SerializedName("real_power") val realPowerW: String? = null,
  @SerializedName("total_eq") val totalEqWh: String? = null,
  @SerializedName("data_time") val dataTime: String? = null,
)

object HoymilesJsonHistoryParser {
  /**
   * Parses JSON payloads from Hoymiles station energy history endpoints. Safely returns emptyMap()
   * if the server returns non-JSON (e.g., binary protobuf) or an error status.
   */
  fun parseHistoryResponse(
    rawBody: String?,
    granularity: PeriodGranularity,
    fallbackYearMonth: String? = null,
    fallbackYear: String? = null,
  ): Map<String, Double> {
    val trimmed = rawBody?.trim().orEmpty()
    if (!trimmed.startsWith("{")) return emptyMap()

    return runCatching {
        val root = JsonParser.parseString(trimmed)
        if (!root.isJsonObject) return@runCatching emptyMap()
        val obj = root.asJsonObject
        val status = obj.get("status")?.asString
        if (status != "0") return@runCatching emptyMap()
        val dataEl = obj.get("data") ?: return@runCatching emptyMap()
        extractSeries(
          dataEl = dataEl,
          granularity = granularity,
          fallbackYearMonth = fallbackYearMonth,
          fallbackYear = fallbackYear,
        )
      }
      .getOrDefault(emptyMap())
  }

  fun extractSeries(
    dataEl: JsonElement,
    granularity: PeriodGranularity,
    fallbackYearMonth: String? = null,
    fallbackYear: String? = null,
    depth: Int = 0,
  ): Map<String, Double> {
    if (dataEl.isJsonNull || depth > 2) return emptyMap()
    val result = LinkedHashMap<String, Double>()

    if (dataEl.isJsonArray) {
      parseItemArray(
        arr = dataEl.asJsonArray,
        granularity = granularity,
        defaultUnitWh = true,
        fallbackYearMonth = fallbackYearMonth,
        fallbackYear = fallbackYear,
        out = result,
      )
      return result
    }

    if (dataEl.isJsonObject) {
      val obj = dataEl.asJsonObject
      val unitHint =
        (obj.get("unit") ?: obj.get("eq_unit"))
          ?.takeIf { it.isJsonPrimitive }
          ?.asString
          ?.trim()
          ?.lowercase()
      val defaultWh = unitHint != "kwh"

      val listKeys = listOf("list", "records", "data", "eq_list", "items", "data_list", "date_list", "eq_data")
      for (key in listKeys) {
        val candidate = obj.get(key)
        if (candidate != null && candidate.isJsonArray && candidate.asJsonArray.any { it.isJsonObject }) {
          parseItemArray(
            arr = candidate.asJsonArray,
            granularity = granularity,
            defaultUnitWh = defaultWh,
            fallbackYearMonth = fallbackYearMonth,
            fallbackYear = fallbackYear,
            out = result,
          )
          if (result.isNotEmpty()) return result
        }
      }

      // Fallback: inspect any JsonArray of JsonObjects under other keys
      for (entry in obj.entrySet()) {
        val candidate = entry.value
        if (candidate.isJsonArray && candidate.asJsonArray.any { it.isJsonObject }) {
          parseItemArray(
            arr = candidate.asJsonArray,
            granularity = granularity,
            defaultUnitWh = defaultWh,
            fallbackYearMonth = fallbackYearMonth,
            fallbackYear = fallbackYear,
            out = result,
          )
          if (result.isNotEmpty()) return result
        }
      }

      // Check parallel xAxis / yAxis arrays (note: "data" or "eq" may be a primitive array)
      val xKeyEntry =
        listOf("xAxis", "xaxis", "dates", "date", "time", "times", "date_list", "dateList", "x", "labels")
          .firstNotNullOfOrNull { k ->
            obj.get(k)?.takeIf { it.isJsonArray && it.asJsonArray.any { el -> el.isJsonPrimitive } }?.let { k to it.asJsonArray }
          }
      val xArr = xKeyEntry?.second
      val yArr =
        listOf("yAxis", "yaxis", "values", "eq", "eq_list", "eqList", "data_list", "dataList", "data", "pv", "pv_eq", "y")
          .firstNotNullOfOrNull { k ->
            obj.get(k)?.takeIf { it.isJsonArray && it.asJsonArray.any { el -> el.isJsonPrimitive } }?.asJsonArray
          }
          ?: obj.entrySet().firstOrNull { (k, v) ->
            k != xKeyEntry?.first &&
              v.isJsonArray &&
              v.asJsonArray.any { el -> el.isJsonPrimitive && (el.asJsonPrimitive.isNumber || el.asString.trim().toDoubleOrNull() != null) }
          }?.value?.asJsonArray

      if (xArr != null && yArr != null) {
        val count = minOf(xArr.size(), yArr.size())
        for (i in 0 until count) {
          val rawDate = xArr[i].takeIf { it.isJsonPrimitive }?.asString ?: continue
          val yPrim = yArr[i].takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: continue
          val rawVal = if (yPrim.isNumber) yPrim.asDouble else yPrim.asString.trim().toDoubleOrNull() ?: continue
          val normDate = normalizeDateIso(rawDate, granularity, fallbackYearMonth, fallbackYear) ?: continue
          result[normDate] =
            when (unitHint) {
              "kwh" -> rawVal
              "mwh" -> rawVal * 1000.0
              else -> if (defaultWh) rawVal / 1000.0 else rawVal
            }
        }
        if (result.isNotEmpty()) return result
      }

      for (entry in obj.entrySet()) {
        val child = entry.value
        if (child.isJsonObject) {
          val nested = extractSeries(child, granularity, fallbackYearMonth, fallbackYear, depth + 1)
          if (nested.isNotEmpty()) return nested
        }
      }
    }

    return result
  }

  fun extractStatus(rawBody: String?): String? {
    val trimmed = rawBody?.trim().orEmpty()
    if (!trimmed.startsWith("{")) return null
    return runCatching {
        val root = JsonParser.parseString(trimmed)
        if (root.isJsonObject) root.asJsonObject.get("status")?.asString else null
      }
      .getOrNull()
  }

  fun summarizeRawForDiagnostic(rawBody: String?, maxChars: Int = 180): String {
    val trimmed = rawBody?.trim() ?: return "null"
    if (trimmed.isEmpty()) return "empty"
    if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
      return trimmed.replace("\n", " ").take(maxChars)
    }
    val hexPrefix =
      trimmed.toByteArray(Charsets.ISO_8859_1).take(16).joinToString("") { "%02x".format(it) }
    return "non-json(len=${trimmed.length}, hex=$hexPrefix)"
  }

  private fun parseItemArray(
    arr: com.google.gson.JsonArray,
    granularity: PeriodGranularity,
    defaultUnitWh: Boolean,
    fallbackYearMonth: String?,
    fallbackYear: String?,
    out: MutableMap<String, Double>,
  ) {
    for (el in arr) {
      if (!el.isJsonObject) continue
      val item = el.asJsonObject
      val rawDate =
        firstString(item, "date", "time", "d", "data_time", "stat_date", "stat_time", "key", "x", "day", "month") ?: continue
      val rawVal =
        firstDouble(item, "eq", "pv_eq", "day_eq", "month_eq", "year_eq", "v", "value", "today_eq", "energy", "val", "generation", "y", "total_eq", "total")
          ?: continue
      val itemUnit = firstString(item, "unit", "eq_unit")?.lowercase()
      val kwh =
        when (itemUnit) {
          "kwh" -> rawVal
          "mwh" -> rawVal * 1000.0
          "wh" -> rawVal / 1000.0
          else -> if (defaultUnitWh) rawVal / 1000.0 else rawVal
        }
      val normDate = normalizeDateIso(rawDate, granularity, fallbackYearMonth, fallbackYear) ?: continue
      out[normDate] = kwh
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
    granularity: PeriodGranularity,
    fallbackYearMonth: String? = null,
    fallbackYear: String? = null,
  ): String? {
    val clean = raw.trim().replace("/", "-").substringBefore("T").substringBefore(" ")
    return when (granularity) {
      PeriodGranularity.DAY -> {
        Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""").find(clean)?.let { match ->
          val (y, m, d) = match.destructured
          return "$y-${m.padStart(2, '0')}-${d.padStart(2, '0')}"
        }
        Regex("""^(\d{4})(\d{2})(\d{2})$""").find(clean)?.let { match ->
          val (y, m, d) = match.destructured
          return "$y-$m-$d"
        }
        val yearFromFallback = fallbackYear ?: fallbackYearMonth?.take(4)
        if (!yearFromFallback.isNullOrBlank() && yearFromFallback.length == 4) {
          Regex("""^(\d{1,2})-(\d{1,2})$""").find(clean)?.let { match ->
            val (m, d) = match.destructured
            return "$yearFromFallback-${m.padStart(2, '0')}-${d.padStart(2, '0')}"
          }
        }
        if (!fallbackYearMonth.isNullOrBlank() && fallbackYearMonth.length == 7) {
          Regex("""^(\d{1,2})$""").find(clean)?.let { match ->
            val d = match.groupValues[1]
            return "$fallbackYearMonth-${d.padStart(2, '0')}"
          }
        }
        null
      }
      PeriodGranularity.MONTH -> {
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
        null
      }
      PeriodGranularity.YEAR -> {
        val match = Regex("""^(\d{4})(?:-\d{1,2}(?:-\d{1,2})?)?$""").find(clean) ?: return null
        match.groupValues[1]
      }
    }
  }

  private fun firstString(obj: JsonObject, vararg keys: String): String? {
    for (key in keys) {
      val el = obj.get(key)
      if (el != null && el.isJsonPrimitive) {
        val s = el.asString.trim()
        if (s.isNotEmpty() && s != "null") return s
      }
    }
    return null
  }

  private fun firstDouble(obj: JsonObject, vararg keys: String): Double? {
    for (key in keys) {
      val el = obj.get(key)
      if (el != null && el.isJsonPrimitive) {
        val prim = el.asJsonPrimitive
        val parsed = if (prim.isNumber) prim.asDouble else prim.asString.trim().toDoubleOrNull()
        if (parsed != null) return parsed
      }
    }
    return null
  }
}

data class HoymilesProtobufHistoryRequest(
  @SerializedName("sid") val sid: Long,
  @SerializedName("date") val date: String,
  @SerializedName("pb_ver") val pbVer: Int = 1,
)

data class HoymilesPowerByDayRequest(
  @SerializedName("sid") val sid: Long,
  @SerializedName("date") val date: String,
  @SerializedName("pb_ver") val pbVer: Int = 1,
  @SerializedName("tpp") val tpp: Int = 1,
)

object HoymilesProtobufParser {
  private val PV_EQ_BYTES = byteArrayOf(0x70, 0x76, 0x5F, 0x65, 0x71)
  private val EQ_BYTES = byteArrayOf(0x5F, 0x65, 0x71)
  private val GRID_POWER_BYTES = "grid_power".toByteArray(Charsets.US_ASCII)

  fun parseMonthlyProtobuf(bytes: ByteArray, yearMonth: String): Map<String, Double> {
    return parseProtobufSeries(bytes, yearMonth, PeriodGranularity.DAY)
  }

  fun parseAnnualProtobuf(bytes: ByteArray, yearStr: String): Map<String, Double> {
    return parseProtobufSeries(bytes, yearStr, PeriodGranularity.MONTH)
  }

  /**
   * Parses protobuf payload from `count_power_by_day` (`HH:mm` labels + `grid_power` packed doubles in W).
   */
  fun parsePowerByDayProtobuf(bytes: ByteArray): Map<String, Double> {
    val result = LinkedHashMap<String, Double>()
    if (bytes.isEmpty()) return result

    val seriesIndex = findBytes(bytes, GRID_POWER_BYTES)
    if (seriesIndex == -1) return result

    val timeLabels = mutableListOf<String>()
    var i = 0
    while (i < seriesIndex) {
      val tag = bytes[i].toInt() and 0xFF
      if (tag == 0x0A) {
        i++
        if (i < seriesIndex) {
          val (len, strStart) = readVarint(bytes, i)
          i = strStart
          if (i + len <= seriesIndex && len in 4..8) {
            val raw = String(bytes, i, len, Charsets.UTF_8).trim()
            val normalizedTime = normalizeHourMinute(raw)
            if (normalizedTime != null) {
              timeLabels.add(normalizedTime)
            }
            i += len
            continue
          }
        }
      }
      i++
    }

    val valuesList = mutableListOf<Double>()
    var searchStart = seriesIndex + GRID_POWER_BYTES.size
    while (searchStart < bytes.size) {
      val tag = bytes[searchStart].toInt() and 0xFF
      if (tag == 0x1A) break
      if (tag == 0x11) {
        searchStart++
        if (searchStart + 8 <= bytes.size) {
          val buffer =
            java.nio.ByteBuffer.wrap(bytes, searchStart, 8)
              .order(java.nio.ByteOrder.LITTLE_ENDIAN)
          val v = buffer.double
          valuesList.add(if (!v.isNaN() && !v.isInfinite()) v.coerceAtLeast(0.0) else 0.0)
          searchStart += 8
        } else {
          break
        }
      } else if (tag == 0x12 && searchStart + 1 < bytes.size) {
        searchStart++
        val (packedLen, dataStart) = readVarint(bytes, searchStart)
        if (packedLen > 0 && packedLen % 8 == 0 && dataStart + packedLen <= bytes.size) {
          searchStart = dataStart
          val endOffset = searchStart + packedLen
          var offset = searchStart
          while (offset + 8 <= endOffset) {
            val buffer =
              java.nio.ByteBuffer.wrap(bytes, offset, 8)
                .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            val v = buffer.double
            valuesList.add(if (!v.isNaN() && !v.isInfinite()) v.coerceAtLeast(0.0) else 0.0)
            offset += 8
          }
          searchStart = endOffset
          break
        } else {
          searchStart++
        }
      } else {
        searchStart++
      }
    }

    val count = minOf(timeLabels.size, valuesList.size)
    for (idx in 0 until count) {
      result[timeLabels[idx]] = valuesList[idx]
    }
    return result
  }

  private fun normalizeHourMinute(raw: String): String? {
    val match = Regex("""^(\d{1,2}):(\d{2})(?::\d{2})?$""").find(raw) ?: return null
    val h = match.groupValues[1].toIntOrNull() ?: return null
    val m = match.groupValues[2].toIntOrNull() ?: return null
    if (h !in 0..23 || m !in 0..59) return null
    return "${h.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}"
  }

  fun readVarint(bytes: ByteArray, startOffset: Int): Pair<Int, Int> {
    var result = 0
    var shift = 0
    var curr = startOffset
    while (curr < bytes.size) {
      val b = bytes[curr].toInt() and 0xFF
      curr++
      result = result or ((b and 0x7F) shl shift)
      if ((b and 0x80) == 0) break
      shift += 7
      if (shift >= 35) break
    }
    return Pair(result, curr)
  }

  private fun parseProtobufSeries(
    bytes: ByteArray,
    prefixKey: String,
    granularity: PeriodGranularity,
  ): Map<String, Double> {
    val result = LinkedHashMap<String, Double>()
    if (bytes.isEmpty()) return result

    var pvIndex = findBytes(bytes, PV_EQ_BYTES)
    var matchLen = PV_EQ_BYTES.size
    if (pvIndex == -1) {
      pvIndex = findBytes(bytes, EQ_BYTES)
      matchLen = EQ_BYTES.size
    }
    if (pvIndex == -1) return result

    val daysList = mutableListOf<String>()
    var i = 0
    while (i < pvIndex) {
      val tag = bytes[i].toInt() and 0xFF
      if (tag == 0x0A) {
        i++
        if (i < pvIndex) {
          val (len, strStart) = readVarint(bytes, i)
          i = strStart
          if (i + len <= pvIndex && len in 1..10) {
            val str = String(bytes, i, len, Charsets.UTF_8).trim()
            val numStr = str.filter { it.isDigit() }
            if (numStr.isNotEmpty()) {
              daysList.add(numStr)
            }
            i += len
            continue
          }
        }
      }
      i++
    }

    val valuesList = mutableListOf<Double>()
    var searchStart = pvIndex + matchLen
    while (searchStart < bytes.size) {
      val tag = bytes[searchStart].toInt() and 0xFF
      val wireType = tag and 0x07
      if (tag == 0x11 || wireType == 1) {
        searchStart++
        if (searchStart + 8 <= bytes.size) {
          val buffer =
            java.nio.ByteBuffer.wrap(bytes, searchStart, 8)
              .order(java.nio.ByteOrder.LITTLE_ENDIAN)
          val v = buffer.double
          valuesList.add(if (!v.isNaN() && !v.isInfinite()) v else 0.0)
          searchStart += 8
        } else {
          break
        }
      } else if (tag == 0x12 || (wireType == 2 && searchStart + 1 < bytes.size)) {
        searchStart++
        if (searchStart < bytes.size) {
          val (packedLen, dataStart) = readVarint(bytes, searchStart)
          if (packedLen > 0 && packedLen % 8 == 0) {
            searchStart = dataStart
            val endOffset = (searchStart + packedLen).coerceAtMost(bytes.size)
            var offset = searchStart
            while (offset + 8 <= endOffset) {
              val buffer =
                java.nio.ByteBuffer.wrap(bytes, offset, 8)
                  .order(java.nio.ByteOrder.LITTLE_ENDIAN)
              val v = buffer.double
              valuesList.add(if (!v.isNaN() && !v.isInfinite()) v else 0.0)
              offset += 8
            }
            searchStart = endOffset
          } else {
            searchStart++
          }
        } else {
          break
        }
      } else {
        searchStart++
      }
    }

    val count =
      if (daysList.isNotEmpty()) {
        minOf(daysList.size, valuesList.size)
      } else {
        valuesList.size
      }

    for (idx in 0 until count) {
      val keyRaw = daysList.getOrNull(idx) ?: (idx + 1).toString()
      val valWh = valuesList[idx]
      val valKwh = valWh / 1000.0
      val normKey =
        when (granularity) {
          PeriodGranularity.DAY -> {
            val dayPad = keyRaw.padStart(2, '0')
            "$prefixKey-$dayPad"
          }
          PeriodGranularity.MONTH -> {
            val mNum = keyRaw.toIntOrNull() ?: (idx + 1)
            val monthPad = mNum.toString().padStart(2, '0')
            "$prefixKey-$monthPad"
          }
          PeriodGranularity.YEAR -> prefixKey
        }
      if (valKwh >= 0.0) {
        result[normKey] = valKwh
      }
    }

    return result
  }

  private fun findBytes(source: ByteArray, target: ByteArray): Int {
    if (target.isEmpty() || source.size < target.size) return -1
    outer@ for (i in 0..(source.size - target.size)) {
      for (j in target.indices) {
        if (source[i + j] != target[j]) continue@outer
      }
      return i
    }
    return -1
  }
}
