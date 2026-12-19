package com.example.data.remote

import com.google.gson.annotations.SerializedName

data class LivoltekLoginRequest(
  @SerializedName("login_account") val loginAccount: String,
  @SerializedName("password") val password: String,
  @SerializedName("language") val language: String = "en",
  @SerializedName("device_type") val deviceType: Int = 0,
  @SerializedName("image_code") val imageCode: String = "",
  @SerializedName("image_id") val imageId: String = "",
)

data class LivoltekLoginResponse(
  @SerializedName("msg_code") val msgCode: String? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("data") val data: LivoltekLoginData? = null,
) {
  fun isSuccessful(): Boolean = msgCode == SUCCESS_MSG_CODE

  fun errorSummary(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: msgCode?.takeIf { it.isNotBlank() }
      ?: "Falha no login Livoltek"

  companion object {
    const val SUCCESS_MSG_CODE = "operate.success"
  }
}

data class LivoltekLoginData(
  @SerializedName("access_token") val accessToken: String? = null,
  @SerializedName("session_expiry_time") val sessionExpiryTime: Long? = null,
  @SerializedName("owner") val owner: LivoltekOwner? = null,
)

data class LivoltekOwner(
  @SerializedName("id") val id: Long? = null,
)

data class LivoltekChargingSampleRequest(
  @SerializedName("id") val id: Long,
  @SerializedName("objectType") val objectType: Int = 4,
  @SerializedName("timeType") val timeType: Int,
  @SerializedName("full") val full: Int = 1,
  @SerializedName("startTime") val startTime: String,
  @SerializedName("endTime") val endTime: String,
)

data class LivoltekChargingSampleResponse(
  @SerializedName("msg_code") val msgCode: String? = null,
  @SerializedName("msg") val msg: String? = null,
  @SerializedName("data") val data: List<LivoltekChargingSampleItem>? = null,
) {
  fun isSuccessful(): Boolean = msgCode == LivoltekLoginResponse.SUCCESS_MSG_CODE

  fun errorSummary(): String =
    msg?.takeIf { it.isNotBlank() }
      ?: msgCode?.takeIf { it.isNotBlank() }
      ?: "Falha ao consultar Wallbox Livoltek"

  fun extractParsedSamples(): List<LivoltekParsedSample> {
    return data.orEmpty().mapNotNull { item ->
      val rawDate = item.dateTime?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
      val date = normalizeSampleDate(rawDate)
      val kwh = parseDecimalSafe(item.chargeEnergy)
      val charges = (item.chargeNum ?: 0).coerceAtLeast(0)
      val hours = parseDecimalSafe(item.chargeTime)
      LivoltekParsedSample(
        dateTime = date,
        chargeEnergyKwh = kwh,
        chargeNum = charges,
        chargeTimeHours = hours,
      )
    }
  }

  companion object {
    private val DATE_DAY_PREFIX_REGEX = Regex("""^(\d{4}-\d{2}-\d{2})""")
    private val DATE_MONTH_REGEX = Regex("""^(\d{4}-\d{2})$""")

    private fun normalizeSampleDate(raw: String): String {
      DATE_DAY_PREFIX_REGEX.find(raw)?.let { return it.groupValues[1] }
      DATE_MONTH_REGEX.find(raw)?.let { return it.groupValues[1] }
      return raw
    }

    private fun parseDecimalSafe(raw: String?): Double {
      val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return 0.0
      val normalized =
        if (cleaned.contains(',') && cleaned.contains('.')) {
          cleaned.replace(",", "")
        } else {
          cleaned.replace(',', '.')
        }
      return normalized.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    }

    fun aggregateByDate(samples: List<LivoltekParsedSample>): Map<String, LivoltekParsedSample> {
      if (samples.isEmpty()) return emptyMap()
      val grouped = LinkedHashMap<String, LivoltekParsedSample>()
      for (sample in samples) {
        val existing = grouped[sample.dateTime]
        grouped[sample.dateTime] =
          if (existing == null) {
            sample
          } else {
            LivoltekParsedSample(
              dateTime = sample.dateTime,
              chargeEnergyKwh = existing.chargeEnergyKwh + sample.chargeEnergyKwh,
              chargeNum = existing.chargeNum + sample.chargeNum,
              chargeTimeHours = existing.chargeTimeHours + sample.chargeTimeHours,
            )
          }
      }
      return grouped
    }
  }
}

data class LivoltekChargingSampleItem(
  @SerializedName("dateTime") val dateTime: String? = null,
  @SerializedName("chargeEnergy") val chargeEnergy: String? = null,
  @SerializedName("chargeNum") val chargeNum: Int? = null,
  @SerializedName("chargeTime") val chargeTime: String? = null,
)

data class LivoltekParsedSample(
  val dateTime: String,
  val chargeEnergyKwh: Double,
  val chargeNum: Int,
  val chargeTimeHours: Double,
)
