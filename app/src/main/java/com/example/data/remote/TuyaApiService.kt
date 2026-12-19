package com.example.data.remote

import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface TuyaApiService {
  @GET("v1.0/token")
  suspend fun getToken(
    @Query("grant_type") grantType: Int = 1,
  ): Response<TuyaTokenResponse>

  @GET("v2.0/cloud/thing/{deviceId}/shadow/properties")
  suspend fun getShadowProperties(
    @Path("deviceId") deviceId: String,
  ): Response<TuyaShadowPropertiesResponse>

  @GET("v2.0/cloud/thing/{deviceId}/report-logs")
  suspend fun getReportLogs(
    @Path("deviceId") deviceId: String,
    @Query("codes") codes: String = TuyaDataUtils.ENERGY_CODES,
    @Query("start_time") startTime: Long,
    @Query("end_time") endTime: Long,
    @Query("size") size: Int = 10,
  ): Response<TuyaReportLogsResponse>

  companion object {
    const val DEFAULT_BASE_URL = "https://openapi.tuyaus.com/"
    val REGIONAL_BASE_URLS =
      listOf(
        "https://openapi.tuyaus.com/" to "Américas (US)",
        "https://openapi.tuyaeu.com/" to "Europa (EU)",
        "https://openapi.tuyacn.com/" to "China (CN)",
        "https://openapi.tuyain.com/" to "Índia (IN)",
      )
  }
}
