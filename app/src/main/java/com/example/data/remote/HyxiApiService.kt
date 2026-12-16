package com.example.data.remote

import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query
import retrofit2.http.Url

interface HyxiApiService {
  @POST
  suspend fun getPublicKey(
    @Url url: String = DEFAULT_PUBLIC_KEY_URL,
    @Body body: Map<String, String> = emptyMap(),
  ): Response<HyxiGetPublicKeyResponse>

  @POST("hyx-user/auth/v1/login/getSalt")
  suspend fun getSalt(@Body request: HyxiEnBodyRequest): Response<HyxiGetSaltResponse>

  @POST("hyx-user/auth/v1/pwdLogin")
  suspend fun pwdLogin(@Body request: HyxiEnBodyRequest): Response<HyxiPwdLoginResponse>

  @GET
  suspend fun queryPlant(
    @Url url: String = EU_QUERY_PLANT_URL,
    @Query("currentPage") currentPage: Int = 1,
    @Query("pageSize") pageSize: Int = 20,
    @Query("sortOrder") sortOrder: String = "DESC",
  ): Response<HyxiQueryPlantResponse>

  @GET
  suspend fun getPlantEnergyStatistics(
    @Url url: String = WWW_PLANT_ENERGY_STATS_URL,
    @Query("plantId") plantId: String,
    @Query("timeType") timeType: Int = 2,
    @Query("startDate") startDate: String,
    @Query("endDate") endDate: String,
  ): Response<HyxiPlantEnergyStatisticsResponse>

  companion object {
    const val BASE_URL = "https://www.hyxicloud.com/gfnbqgateway/"
    const val DEFAULT_PUBLIC_KEY_URL = "hyx-user/sign/v1/getPublicKey"
    const val FRA_PUBLIC_KEY_URL =
      "https://fra.hyxicloud.com/gfnbqgateway/hyx-user/sign/v1/getPublicKey"
    const val EU_QUERY_PLANT_URL =
      "https://fra.hyxicloud.com/gfnbqgateway/hyx-plant/plant/v6/queryPlant"
    const val WWW_QUERY_PLANT_URL =
      "https://www.hyxicloud.com/gfnbqgateway/hyx-plant/plant/v6/queryPlant"
    const val WWW_PLANT_ENERGY_STATS_URL =
      "https://www.hyxicloud.com/gfnbqgateway/hyx-plant/plant/v1/plantEnergyStatistics"
    const val EU_PLANT_ENERGY_STATS_URL =
      "https://fra.hyxicloud.com/gfnbqgateway/hyx-plant/plant/v1/plantEnergyStatistics"
    const val WWW_PLANT_STAT_URL =
      "https://www.hyxicloud.com/gfnbqgateway/hyx-plant/energy/v1/stat"
    const val EU_PLANT_STAT_URL =
      "https://fra.hyxicloud.com/gfnbqgateway/hyx-plant/energy/v1/stat"
  }

  @POST
  suspend fun postStat(
    @Url url: String = WWW_PLANT_STAT_URL,
    @Body body: RequestBody,
  ): Response<ResponseBody>
}
