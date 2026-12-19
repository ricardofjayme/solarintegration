package com.example.data.remote

import com.example.data.preferences.EncryptedCredentialsStorage
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

class NetworkClients {
  private val loggingInterceptor =
    HttpLoggingInterceptor().apply { level = HttpLoggingInterceptor.Level.BASIC }

  val apiGson: Gson = GsonBuilder().disableHtmlEscaping().create()

  private val hoymilesClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .addInterceptor(loggingInterceptor)
      .build()

  val hoymilesApiService: HoymilesApiService =
    Retrofit.Builder()
      .baseUrl(HoymilesApiService.BASE_URL)
      .client(hoymilesClient)
      .addConverterFactory(GsonConverterFactory.create(apiGson))
      .build()
      .create(HoymilesApiService::class.java)

  val hyxiAuthContext = HyxiWebAuthContext()

  private val hyxiCookieStore = mutableListOf<okhttp3.Cookie>()

  private val hyxiCookieJar =
    object : okhttp3.CookieJar {
      override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
        if (cookies.isEmpty()) return
        synchronized(hyxiCookieStore) {
          for (cookie in cookies) {
            hyxiCookieStore.removeAll { it.name == cookie.name && it.domain == cookie.domain }
            if (cookie.expiresAt > System.currentTimeMillis()) {
              hyxiCookieStore.add(cookie)
            }
          }
          hyxiAuthContext.lastCookieNames = hyxiCookieStore.map { it.name }.distinct().sorted()
        }
      }

      override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
        val now = System.currentTimeMillis()
        synchronized(hyxiCookieStore) {
          hyxiCookieStore.removeAll { it.expiresAt <= now }
          return hyxiCookieStore.filter { it.matches(url) }
        }
      }
    }

  private val hyxiClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .cookieJar(hyxiCookieJar)
      .addInterceptor(HyxiWebHeadersInterceptor(hyxiAuthContext))
      .addInterceptor(loggingInterceptor)
      .build()

  @Volatile private var cachedHyxiBaseUrl: String? = null
  @Volatile private var cachedHyxiService: HyxiApiService? = null

  fun getHyxiApiService(baseUrl: String): HyxiApiService {
    val normalized = EncryptedCredentialsStorage.normalizeBaseUrl(baseUrl)
    val existing = cachedHyxiService
    if (existing != null && cachedHyxiBaseUrl == normalized) {
      return existing
    }
    return synchronized(this) {
      val current = cachedHyxiService
      if (current != null && cachedHyxiBaseUrl == normalized) {
        current
      } else {
        Retrofit.Builder()
          .baseUrl(normalized)
          .client(hyxiClient)
          .addConverterFactory(GsonConverterFactory.create(apiGson))
          .build()
          .create(HyxiApiService::class.java)
          .also {
            cachedHyxiBaseUrl = normalized
            cachedHyxiService = it
          }
      }
    }
  }

  private val livoltekClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .addInterceptor(loggingInterceptor)
      .build()

  val livoltekApiService: LivoltekApiService =
    Retrofit.Builder()
      .baseUrl(LivoltekApiService.BASE_URL)
      .client(livoltekClient)
      .addConverterFactory(GsonConverterFactory.create(apiGson))
      .build()
      .create(LivoltekApiService::class.java)

  val tuyaAuthContext = TuyaAuthContext()

  private val tuyaClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(15, TimeUnit.SECONDS)
      .readTimeout(20, TimeUnit.SECONDS)
      .writeTimeout(15, TimeUnit.SECONDS)
      .addInterceptor(TuyaSignInterceptor(tuyaAuthContext))
      .addInterceptor(loggingInterceptor)
      .build()

  @Volatile private var cachedTuyaBaseUrl: String? = null
  @Volatile private var cachedTuyaService: TuyaApiService? = null

  fun getTuyaApiService(baseUrl: String): TuyaApiService {
    val normalized = EncryptedCredentialsStorage.normalizeTuyaBaseUrl(baseUrl)
    val existing = cachedTuyaService
    if (existing != null && cachedTuyaBaseUrl == normalized) {
      return existing
    }
    return synchronized(this) {
      val current = cachedTuyaService
      if (current != null && cachedTuyaBaseUrl == normalized) {
        current
      } else {
        Retrofit.Builder()
          .baseUrl(normalized)
          .client(tuyaClient)
          .addConverterFactory(GsonConverterFactory.create(apiGson))
          .build()
          .create(TuyaApiService::class.java)
          .also {
            cachedTuyaBaseUrl = normalized
            cachedTuyaService = it
          }
      }
    }
  }

  companion object {
    fun createApiGson(): Gson = GsonBuilder().disableHtmlEscaping().create()
  }
}
