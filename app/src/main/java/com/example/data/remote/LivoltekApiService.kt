package com.example.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.Headers
import retrofit2.http.POST

interface LivoltekApiService {
  @Headers(
    "Content-Type: application/json",
    "Accept: application/json",
  )
  @POST("nbp/login/customer")
  suspend fun login(
    @Body request: LivoltekLoginRequest,
  ): Response<LivoltekLoginResponse>

  @Headers(
    "Content-Type: application/json",
    "Accept: application/json",
  )
  @POST("ctrller-manager/sample/getCharingSample")
  suspend fun getChargingSample(
    @Header("Authorization") authorization: String,
    @Header("token") token: String,
    @Body request: LivoltekChargingSampleRequest,
  ): Response<LivoltekChargingSampleResponse>

  companion object {
    const val BASE_URL = "https://www.livoltek-portal.com/"
  }
}
