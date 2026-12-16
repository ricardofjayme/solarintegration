package com.example.data.remote

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST

interface HoymilesApiService {
  @POST("iam/pub/3/auth/pre-insp")
  suspend fun preInsp(@Body request: HoymilesPreInspRequest): HoymilesPreInspResponse

  @POST("iam/pub/3/auth/login")
  suspend fun login(@Body request: HoymilesLoginRequest): HoymilesLoginResponse

  @POST("pvm-data/api/0/station/data/count_station_real_data")
  suspend fun getStationRealData(
    @Header("Authorization") token: String,
    @Body request: HoymilesRealDataRequest,
  ): HoymilesRealDataResponse

  @POST("pvm-data/api/0/station/data/count_eq_by_day_of_month")
  suspend fun countEqByDayOfMonth(
    @Header("Authorization") token: String,
    @Body request: HoymilesProtobufHistoryRequest,
  ): Response<ResponseBody>

  @POST("pvm-data/api/0/station/data/count_eq_by_month_of_year")
  suspend fun countEqByMonthOfYear(
    @Header("Authorization") token: String,
    @Body request: HoymilesProtobufHistoryRequest,
  ): Response<ResponseBody>

  @POST("pvm-data/api/0/station/data/count_power_by_day")
  suspend fun countPowerByDay(
    @Header("Authorization") token: String,
    @Body request: HoymilesPowerByDayRequest,
  ): Response<ResponseBody>

  companion object {
    const val BASE_URL = "https://neapi.hoymiles.com/"
  }
}
