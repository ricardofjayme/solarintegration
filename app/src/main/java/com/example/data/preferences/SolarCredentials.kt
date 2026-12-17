package com.example.data.preferences

data class SolarCredentials(
  val hyxiBaseUrl: String = DEFAULT_HYXI_BASE_URL,
  val hyxiUsername: String = "",
  val hyxiPassword: String = "",
  val hyxiNodeCode: String = DEFAULT_HYXI_NODE_CODE,
  val hoymilesUsername: String = "",
  val hoymilesPassword: String = "",
  val hoymilesStationId: String = "",
) {
  val isHyxiConfigured: Boolean
    get() = hyxiUsername.isNotBlank() && hyxiPassword.isNotBlank()

  val isHoymilesConfigured: Boolean
    get() =
      hoymilesUsername.isNotBlank() &&
        hoymilesPassword.isNotBlank() &&
        hoymilesStationId.trim().toLongOrNull() != null

  val hasAnyConfigured: Boolean
    get() = isHyxiConfigured || isHoymilesConfigured

  companion object {
    const val DEFAULT_HYXI_BASE_URL = "https://www.hyxicloud.com/gfnbqgateway/"
    const val DEFAULT_HYXI_NODE_CODE = "EU"
  }
}

data class InsightsDateRange(
  val startDateIso: String? = null,
  val endDateIso: String? = null,
  val useTodayAsEnd: Boolean = true,
) {
  val isCustom: Boolean
    get() = !startDateIso.isNullOrBlank() || (!useTodayAsEnd && !endDateIso.isNullOrBlank())
}
