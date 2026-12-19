package com.example

import com.example.data.local.PeriodGranularity
import com.example.data.preferences.EncryptedCredentialsStorage
import com.example.data.preferences.SolarCredentials
import com.example.data.remote.CryptoUtils
import com.example.data.remote.HoymilesDateDataRequest
import com.example.data.remote.HoymilesJsonHistoryParser
import com.example.data.remote.HoymilesLoginRequest
import com.example.data.remote.HoymilesLoginResponse
import com.example.data.remote.HoymilesPreInspResponse
import com.example.data.remote.HoymilesRealDataResponse
import com.example.data.remote.HyxiApiService
import com.example.data.remote.HyxiCrypto
import com.example.data.remote.HyxiGetPublicKeyResponse
import com.example.data.remote.HyxiGetSaltPlainPayload
import com.example.data.remote.HyxiGetSaltResponse
import com.example.data.remote.HyxiPlantEnergyStatisticsResponse
import com.example.data.remote.HyxiPwdLoginPlainPayload
import com.example.data.remote.HyxiPwdLoginResponse
import com.example.data.remote.HyxiQueryPlantResponse
import com.example.data.remote.HyxiWebAuthContext
import com.example.data.remote.HyxiWebHeadersInterceptor
import com.example.data.remote.NetworkClients
import com.example.ui.SolarDashboardUiState
import com.example.ui.components.SolarFormatters
import com.google.gson.Gson
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SolarCryptoAndParserTest {

  @Test
  fun hoymiles_password_encryption_matches_exact_spec_vector() {
    val ch = CryptoUtils.generateHoymilesCh("123456")
    assertEquals(
      "e10adc3949ba59abbe56e057f20f883e.jZae727K08KaOmKSgOaGzww/XVqGr/PKEgIMkjrcbJI=",
      ch,
    )
  }

  @Test
  fun hoymiles_nonce_has_32_chars_without_hyphens() {
    val nonce = CryptoUtils.generateHoymilesNonce()
    assertEquals(32, nonce.length)
    assertFalse(nonce.contains("-"))
  }

  @Test
  fun hyxi_crypto_aes_rsa_hmac_sha256_and_query_sign_match_exact_spec() {
    val apiGson = NetworkClients.createApiGson()
    val saltJson =
      apiGson.toJson(
        HyxiGetSaltPlainPayload(
          saltType = "2",
          username = "ricardofjayme@gmail.com",
          nodeCode = "EU",
        )
      )
    assertEquals(
      """{"saltType":"2","username":"ricardofjayme@gmail.com","nodeCode":"EU"}""",
      saltJson,
    )

    // AES-256-ECB/PKCS5Padding encrypt & decrypt round-trip
    val enBody = HyxiCrypto.aesEncryptBase64(saltJson)
    assertFalse(enBody.contains("\n"))
    assertFalse(enBody.contains("\r"))
    assertEquals(saltJson, HyxiCrypto.aesDecrypt(enBody))

    // RSA Sign-Key encrypts AES_KEY with RSA/ECB/PKCS1Padding
    val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
    val pubBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)
    val signKey = HyxiCrypto.generateSignKey(pubBase64)
    val rsaDecCipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
    rsaDecCipher.init(Cipher.DECRYPT_MODE, keyPair.private)
    val recoveredAesKey =
      String(rsaDecCipher.doFinal(Base64.getDecoder().decode(signKey)), StandardCharsets.UTF_8)
    assertEquals(HyxiCrypto.AES_KEY, recoveredAesKey)

    // Empty SHA-256 & SHA-512 vectors
    assertEquals(
      "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
      HyxiCrypto.sha256Hex(""),
    )
    assertEquals(
      "cf83e1357eefb8bdf1542850d66d8007d620e4050b5715dc83f4a921d36ce9ce47d0d13c5d85f2b0ff8318d2877eec2f63b931bd47417a81a538327af927da3e",
      HyxiCrypto.sha512Hex(""),
    )

    // HMAC-SHA256 & HMAC-MD5 password double hashing
    val step1Sha = HyxiCrypto.hmacHex("myPass", "SALT1", "HmacSHA256")
    val finalSha = HyxiCrypto.hmacHex(step1Sha, "RAND2", "HmacSHA256")
    assertEquals(64, finalSha.length)

    val step1Md5 = HyxiCrypto.hmacHex("myPass", "SALT1", "HmacMD5")
    val finalMd5 = HyxiCrypto.hmacHex(step1Md5, "RAND2", "HmacMD5")
    assertEquals(32, finalMd5.length)

    val loginJson =
      apiGson.toJson(
        HyxiPwdLoginPlainPayload(
          password = finalSha,
          username = "ricardofjayme@gmail.com",
          nodeCode = "EU",
        )
      )
    assertEquals(
      """{"password":"$finalSha","username":"ricardofjayme@gmail.com","nodeCode":"EU"}""",
      loginJson,
    )

    // QueryPlant sign verification (SHA-512 empty body + HmacSHA512 Base64)
    val nonce = HyxiCrypto.generateNonce(16)
    assertEquals(16, nonce.length)
    assertTrue(nonce.all { it in 'A'..'Z' || it in 'a'..'z' || it in '0'..'9' })

    val timestamp = "1797338228715"
    val sign = HyxiCrypto.buildQueryPlantSign(pubBase64, timestamp, nonce)
    val expectedStringToSign =
      "/hyx-plant/plant/v6/queryPlant\nGET\ncf83e1357eefb8bdf1542850d66d8007d620e4050b5715dc83f4a921d36ce9ce47d0d13c5d85f2b0ff8318d2877eec2f63b931bd47417a81a538327af927da3e\n"
    val mac = Mac.getInstance("HmacSHA512")
    mac.init(SecretKeySpec(HyxiCrypto.AES_KEY.toByteArray(StandardCharsets.UTF_8), "HmacSHA512"))
    val expectedSign =
      Base64.getEncoder()
        .encodeToString(
          mac.doFinal(
            "$pubBase64$timestamp$nonce$expectedStringToSign".toByteArray(StandardCharsets.UTF_8)
          )
        )
    assertEquals(expectedSign, sign)
  }

  @Test
  fun hoymiles_and_hyxi_error_responses_with_string_data_deserialize_safely() {
    val gson = Gson()

    val hoymilesErrorJson =
      """{"status":"1","message":"Account or password error","data":""}"""
    val hoymilesResp = gson.fromJson(hoymilesErrorJson, HoymilesLoginResponse::class.java)
    assertEquals("1", hoymilesResp.status)
    assertNull(hoymilesResp.extractToken(gson))
    assertTrue(hoymilesResp.errorSummary().contains("Account or password error"))

    val hoymilesRealErrorJson =
      """{"status":"100","message":"Station not found","data":"invalid sid"}"""
    val realResp = gson.fromJson(hoymilesRealErrorJson, HoymilesRealDataResponse::class.java)
    assertNull(realResp.extractRealData(gson))
    assertTrue(realResp.errorSummary().contains("Station not found"))

    val hyxiErrorJson = """{"code":"401","success":false,"msg":"Session expired","data":""}"""
    val hyxiSaltErr = gson.fromJson(hyxiErrorJson, HyxiGetSaltResponse::class.java)
    assertFalse(hyxiSaltErr.isSuccessful())
    assertNull(hyxiSaltErr.extractSaltData(gson))

    val hyxiLoginErr = gson.fromJson(hyxiErrorJson, HyxiPwdLoginResponse::class.java)
    assertFalse(hyxiLoginErr.isSuccessful())
    assertNull(hyxiLoginErr.extractLoginData(gson))

    val hyxiQueryErr = gson.fromJson(hyxiErrorJson, HyxiQueryPlantResponse::class.java)
    assertFalse(hyxiQueryErr.isSuccessful())
    assertNull(hyxiQueryErr.extractFirstPlant(gson))
  }

  @Test
  fun api_gson_does_not_escape_base64_equals_sign() {
    val apiGson = NetworkClients.createApiGson()
    val ch = CryptoUtils.generateHoymilesCh("123456")
    val json =
      apiGson.toJson(
        HoymilesLoginRequest(
          username = "user@example.com",
          challenge = ch,
          nonce = "0123456789abcdef0123456789abcdef",
        )
      )
    assertFalse(json.contains("\\u003d"))
    assertTrue(json.contains("=\""))
  }

  @Test
  fun hoymiles_pre_insp_parses_nonce_and_version() {
    val gson = NetworkClients.createApiGson()
    val preInspJson =
      """{"status":"0","message":"success","data":{"n":"21f93e94f7874d47f58eebb5669a0957","a":null,"v":2,"dc":0,"f":0,"t":159}}"""
    val parsed = gson.fromJson(preInspJson, HoymilesPreInspResponse::class.java)
    val data = parsed.extractData(gson)
    assertNotNull(data)
    assertEquals("21f93e94f7874d47f58eebb5669a0957", data?.nonce)
    assertEquals(2, data?.version)
    assertEquals(0, data?.failCount)
  }

  @Test
  fun hyxi_encrypted_and_plain_responses_decrypt_and_parse_correctly() {
    val gson = NetworkClients.createApiGson()

    val pubKeyJson =
      """{"code":"200","success":true,"data":{"rsaPublicKey":"MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQ=="}}"""
    val pubResp = gson.fromJson(pubKeyJson, HyxiGetPublicKeyResponse::class.java)
    assertTrue(pubResp.isSuccessful())
    assertEquals(
      "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQ==",
      pubResp.extractPublicKey(gson),
    )

    // Encrypted data.enBody on getSalt
    val encryptedSaltPayload = HyxiCrypto.aesEncryptBase64("""{"salt":"abcSalt","random":"xyzRandom"}""")
    val saltJson =
      """{"code":"200","success":true,"data":{"enBody":"$encryptedSaltPayload"}}"""
    val saltResp = gson.fromJson(saltJson, HyxiGetSaltResponse::class.java)
    assertTrue(saltResp.isSuccessful())
    val saltData = saltResp.extractSaltData(gson)
    assertNotNull(saltData)
    assertEquals("abcSalt", saltData?.resolvedSalt)
    assertEquals("xyzRandom", saltData?.resolvedRandom)

    // Encrypted top-level enBody on pwdLogin
    val encryptedLoginPayload =
      HyxiCrypto.aesEncryptBase64(
        """{"accessToken":"tok_web_12345","tokeType":"bearer","validitySeconds":"28800"}"""
      )
    val loginJson = """{"code":"200","success":true,"enBody":"$encryptedLoginPayload"}"""
    val loginResp = gson.fromJson(loginJson, HyxiPwdLoginResponse::class.java)
    assertTrue(loginResp.isSuccessful())
    val loginData = loginResp.extractLoginData(gson)
    assertNotNull(loginData)
    assertEquals("tok_web_12345", loginData?.resolvedAccessToken)
    assertEquals("bearer", loginData?.resolvedTokenType)
    assertEquals(28800L, loginData?.resolvedValiditySeconds)

    // Plain data.plantData.plantList on queryPlant
    val queryJson =
      """
      {
        "code": "200",
        "success": true,
        "data": {
          "plantData": {
            "plantList": [
              {
                "plantId": "Pl2110812496330960896",
                "plantName": "Usina Solar Ricardo Ferrareto",
                "todayYield": 4.63,
                "totalYield": 1078.15,
                "realtimePower": 2408.0
              }
            ]
          }
        }
      }
      """.trimIndent()
    val queryResp = gson.fromJson(queryJson, HyxiQueryPlantResponse::class.java)
    assertTrue(queryResp.isSuccessful())
    val plant = queryResp.extractFirstPlant(gson)
    assertNotNull(plant)
    assertEquals("Pl2110812496330960896", plant?.plantId)
    assertEquals("Usina Solar Ricardo Ferrareto", plant?.plantName)
    assertEquals(4.63, plant?.todayYield ?: 0.0, 0.001)
    assertEquals(1078.15, plant?.totalYield ?: 0.0, 0.001)
    assertEquals(2408.0, plant?.realtimePower ?: 0.0, 0.001)
  }

  @Test
  fun hyxi_web_interceptor_sets_dynamic_keys_and_query_plant_hmac_signature() {
    val authContext =
      HyxiWebAuthContext().apply {
        updateCredentials("user@example.com", "EU", "https://www.hyxicloud.com/gfnbqgateway/")
        rsaPublicKey = "TEST_RSA_PUBLIC_KEY"
        signKey = "TEST_RSA_SIGN_KEY"
        accessToken = "tok_raw_999"
      }
    val interceptor = HyxiWebHeadersInterceptor(authContext)

    var capturedHeaders: okhttp3.Headers? = null

    fun fakeChainFor(request: Request): Interceptor.Chain =
      object : Interceptor.Chain {
        override fun request(): Request = request

        override fun proceed(request: Request): Response {
          capturedHeaders = request.headers
          return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("{}".toResponseBody(null))
            .build()
        }

        override fun connection(): okhttp3.Connection? = null
        override fun call(): okhttp3.Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 1000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun readTimeoutMillis(): Int = 1000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun writeTimeoutMillis(): Int = 1000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
      }

    val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    // 1. getPublicKey: not_authorization=true, no Access-Key/Sign-Key/Authorization
    val pubKeyReq =
      Request.Builder()
        .url("https://www.hyxicloud.com/gfnbqgateway/hyx-user/sign/v1/getPublicKey")
        .post("{}".toRequestBody(jsonMediaType))
        .build()
    interceptor.intercept(fakeChainFor(pubKeyReq))
    assertEquals("3", capturedHeaders?.get("clientType"))
    assertEquals("1", capturedHeaders?.get("dealerclient"))
    assertEquals("pt", capturedHeaders?.get("Language"))
    assertEquals("true", capturedHeaders?.get("not_authorization"))
    assertNull(capturedHeaders?.get("Access-Key"))
    assertNull(capturedHeaders?.get("Sign-Key"))
    assertNull(capturedHeaders?.get("Authorization"))

    // 2. getSalt & pwdLogin (www): Access-Key, Sign-Key, not_authorization=true, no Authorization
    authContext.setHostKey("www.hyxicloud.com", "TEST_RSA_PUBLIC_KEY", "TEST_RSA_SIGN_KEY", isPrimaryLoginHost = true)
    authContext.setHostKey("fra.hyxicloud.com", "FRA_RSA_PUBLIC_KEY", "FRA_RSA_SIGN_KEY")
    for (authUrl in
      listOf(
        "https://www.hyxicloud.com/gfnbqgateway/hyx-user/auth/v1/login/getSalt",
        "https://www.hyxicloud.com/gfnbqgateway/hyx-user/auth/v1/pwdLogin",
      )) {
      val req =
        Request.Builder()
          .url(authUrl)
          .post("""{"enBody":"cipher=="}""".toRequestBody(jsonMediaType))
          .build()
      interceptor.intercept(fakeChainFor(req))
      assertEquals("true", capturedHeaders?.get("not_authorization"))
      assertEquals("TEST_RSA_PUBLIC_KEY", capturedHeaders?.get("Access-Key"))
      assertEquals("TEST_RSA_SIGN_KEY", capturedHeaders?.get("Sign-Key"))
      assertNull(capturedHeaders?.get("Authorization"))
    }

    // 3. queryPlant (www.hyxicloud.com): Bearer Authorization + www PublicKey + dealer + accountType + Sign (HmacSHA512)
    val queryReq =
      Request.Builder()
        .url(
          "https://www.hyxicloud.com/gfnbqgateway/hyx-plant/plant/v6/queryPlant?currentPage=1&pageSize=20&sortOrder=DESC"
        )
        .get()
        .build()
    interceptor.intercept(fakeChainFor(queryReq))
    assertNull(capturedHeaders?.get("not_authorization"))
    assertEquals("https://www.hyxicloud.com", capturedHeaders?.get("Origin"))
    assertEquals("https://www.hyxicloud.com/", capturedHeaders?.get("Referer"))
    assertEquals("tok_raw_999", capturedHeaders?.get("Authorization"))
    assertEquals("HYX00001", capturedHeaders?.get("dealer"))
    assertEquals("0", capturedHeaders?.get("accountType"))
    assertEquals("TEST_RSA_PUBLIC_KEY", capturedHeaders?.get("Access-Key"))
    assertEquals("TEST_RSA_SIGN_KEY", capturedHeaders?.get("Sign-Key"))
    assertEquals("", capturedHeaders?.get("Sign-Headers"))

    val ts = capturedHeaders?.get("Timestamp")!!
    val nonce = capturedHeaders?.get("Nonce")!!
    assertEquals(16, nonce.length)
    val expectedSign = HyxiCrypto.buildQueryPlantSign("TEST_RSA_PUBLIC_KEY", ts, nonce)
    assertEquals(expectedSign, capturedHeaders?.get("Sign"))

    // 4. Token validity check requires rsaPublicKey, signKey, accessToken, and unexpired timestamp
    authContext.tokenExpiresAtMillis = 2_000_000L
    assertTrue(authContext.hasValidToken(nowMillis = 1_999_999L))
    assertFalse(authContext.hasValidToken(nowMillis = 2_000_000L))
    authContext.clearPublicKey()
    assertFalse(authContext.hasValidToken(nowMillis = 1_000_000L))
  }

  @Test
  fun hoymiles_historical_parser_handles_month_and_binary_safely() {
    val hoymilesMonthlyJson =
      """
      {
        "status": "0",
        "message": "success",
        "data": {
          "xAxis": ["2026-10", "2026-11", "2026-12"],
          "yAxis": ["450000", "512000", "210500"]
        }
      }
      """.trimIndent()
    val hMonths =
      HoymilesJsonHistoryParser.parseHistoryResponse(
        hoymilesMonthlyJson,
        PeriodGranularity.MONTH,
      )
    assertEquals(3, hMonths.size)
    assertEquals(450.0, hMonths["2026-10"] ?: 0.0, 0.01)
    assertEquals(210.5, hMonths["2026-12"] ?: 0.0, 0.01)

    // Binary/protobuf garbled payload must return emptyMap safely without crashing
    val hBinary =
      HoymilesJsonHistoryParser.parseHistoryResponse(
        "\u0008\u0001\u0012\u0004binary",
        PeriodGranularity.DAY,
      )
    assertTrue(hBinary.isEmpty())

    assertEquals(
      "14/12/2026",
      SolarFormatters.formatPeriodLabel("2026-12-14", PeriodGranularity.DAY),
    )
    assertEquals(
      "Dez/2026",
      SolarFormatters.formatPeriodLabel("2026-12", PeriodGranularity.MONTH),
    )
    assertEquals(
      "2026",
      SolarFormatters.formatPeriodLabel("2026", PeriodGranularity.YEAR),
    )
  }

  @Test
  fun hyxi_base_url_always_normalizes_to_gfnbqgateway_suffix() {
    val expected = "https://www.hyxicloud.com/gfnbqgateway/"
    assertEquals(expected, HyxiApiService.BASE_URL)
    assertEquals(expected, SolarCredentials.DEFAULT_HYXI_BASE_URL)
    assertEquals(expected, EncryptedCredentialsStorage.normalizeBaseUrl(""))
    assertEquals(expected, EncryptedCredentialsStorage.normalizeBaseUrl("https://hyxicloud.com/"))
    assertEquals(expected, EncryptedCredentialsStorage.normalizeBaseUrl("https://hyxicloud.com"))
    assertEquals(expected, EncryptedCredentialsStorage.normalizeBaseUrl("https://www.hyxicloud.com/"))
    assertEquals(expected, EncryptedCredentialsStorage.normalizeBaseUrl("www.hyxicloud.com"))
    assertEquals(expected, EncryptedCredentialsStorage.normalizeBaseUrl("https://www.hyxicloud.com/gfnbqgateway"))
    assertEquals(expected, EncryptedCredentialsStorage.normalizeBaseUrl("https://www.hyxicloud.com/gfnbqgateway/"))
  }

  @Test
  fun hyxi_plant_energy_statistics_interceptor_and_parser_work_for_all_payload_shapes() {
    val authContext =
      HyxiWebAuthContext().apply {
        updateCredentials("user@example.com", "EU", "https://www.hyxicloud.com/gfnbqgateway/")
        setHostKey("www.hyxicloud.com", "WWW_PUB_KEY", "WWW_SIGN_KEY", isPrimaryLoginHost = true)
        setHostKey("fra.hyxicloud.com", "FRA_PUB_KEY", "FRA_SIGN_KEY")
        accessToken = "tok_stats_123"
      }
    val interceptor = HyxiWebHeadersInterceptor(authContext)
    var capturedHeaders: okhttp3.Headers? = null

    val chain =
      object : Interceptor.Chain {
        override fun request(): Request =
          Request.Builder()
            .url(
              "https://fra.hyxicloud.com/gfnbqgateway/hyx-plant/plant/v1/plantEnergyStatistics?plantId=Pl2110812496330960896&timeType=2&startDate=2026-11-16&endDate=2026-12-15"
            )
            .get()
            .build()

        override fun proceed(request: Request): Response {
          capturedHeaders = request.headers
          return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("{}".toResponseBody(null))
            .build()
        }

        override fun connection(): okhttp3.Connection? = null
        override fun call(): okhttp3.Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 1000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun readTimeoutMillis(): Int = 1000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun writeTimeoutMillis(): Int = 1000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
      }

    interceptor.intercept(chain)
    assertEquals("tok_stats_123", capturedHeaders?.get("Authorization"))
    assertEquals("FRA_PUB_KEY", capturedHeaders?.get("Access-Key"))
    assertEquals("FRA_SIGN_KEY", capturedHeaders?.get("Sign-Key"))
    val ts = capturedHeaders?.get("Timestamp")!!
    val nonce = capturedHeaders?.get("Nonce")!!
    val expectedSign =
      HyxiCrypto.buildQueryPlantSign(
        rsaPublicKey = "FRA_PUB_KEY",
        timestamp = ts,
        nonce = nonce,
        path = "/hyx-plant/plant/v1/plantEnergyStatistics",
      )
    assertEquals(expectedSign, capturedHeaders?.get("Sign"))

    val gson = NetworkClients.createApiGson()

    // 1. Array of daily items in data
    val listJson =
      """
      {
        "code": "200",
        "success": true,
        "data": [
          {"date": "2026-12-14", "pvYield": 14.25},
          {"date": "2026-12-15", "pv": "9.8"}
        ]
      }
      """.trimIndent()
    val listResp = gson.fromJson(listJson, HyxiPlantEnergyStatisticsResponse::class.java)
    assertTrue(listResp.isSuccessful())
    val listMap = listResp.extractDailyKwhMap("2026-12-15")
    assertEquals(2, listMap.size)
    assertEquals(14.25, listMap["2026-12-14"] ?: 0.0, 0.001)
    assertEquals(9.8, listMap["2026-12-15"] ?: 0.0, 0.001)

    // 2. Parallel xAxis / pv arrays inside encrypted enBody
    val encryptedAxisPayload =
      HyxiCrypto.aesEncryptBase64(
        """{"xAxis":["2026-12-13","2026-12-14"],"pv":[11.4,15.6]}"""
      )
    val encJson = """{"code":"200","success":true,"enBody":"$encryptedAxisPayload"}"""
    val encResp = gson.fromJson(encJson, HyxiPlantEnergyStatisticsResponse::class.java)
    val encMap = encResp.extractDailyKwhMap("2026-12-15")
    assertEquals(2, encMap.size)
    assertEquals(11.4, encMap["2026-12-13"] ?: 0.0, 0.001)
    assertEquals(15.6, encMap["2026-12-14"] ?: 0.0, 0.001)
  }

  @Test
  fun hyxi_post_stat_signature_and_headers_use_correct_fra_rsa_key_and_body_sha512() {
    val authContext =
      HyxiWebAuthContext().apply {
        updateCredentials("user@example.com", "EU", "https://www.hyxicloud.com/gfnbqgateway/")
        setHostKey("www.hyxicloud.com", "WWW_PUB_KEY", "WWW_SIGN_KEY", isPrimaryLoginHost = true)
        setHostKey("fra.hyxicloud.com", "FRA_PUB_KEY", "FRA_SIGN_KEY")
        accessToken = "tok_raw_test_999"
      }
    val interceptor = HyxiWebHeadersInterceptor(authContext)
    var capturedHeaders: okhttp3.Headers? = null

    val rawJson = """{"plantId":"Pl2110812496330960896","timeType":"2","startTime":"2026-12","content":2}"""
    val req =
      Request.Builder()
        .url("https://fra.hyxicloud.com/gfnbqgateway/hyx-plant/energy/v1/stat")
        .post(rawJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
        .build()

    val chain =
      object : Interceptor.Chain {
        override fun request(): Request = req

        override fun proceed(request: Request): Response {
          capturedHeaders = request.headers
          return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("{}".toResponseBody(null))
            .build()
        }

        override fun connection(): okhttp3.Connection? = null
        override fun call(): okhttp3.Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 1000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun readTimeoutMillis(): Int = 1000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun writeTimeoutMillis(): Int = 1000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
      }

    interceptor.intercept(chain)

    assertEquals("tok_raw_test_999", capturedHeaders?.get("Authorization"))
    assertEquals("HYX00001", capturedHeaders?.get("dealer"))
    assertEquals("0", capturedHeaders?.get("accountType"))
    assertEquals("FRA_PUB_KEY", capturedHeaders?.get("Access-Key"))
    assertEquals("FRA_SIGN_KEY", capturedHeaders?.get("Sign-Key"))

    val ts = capturedHeaders?.get("Timestamp")!!
    val nonce = capturedHeaders?.get("Nonce")!!
    assertEquals(16, nonce.length)

    val expectedSign =
      HyxiCrypto.buildQueryPlantSign(
        rsaPublicKey = "FRA_PUB_KEY",
        timestamp = ts,
        nonce = nonce,
        path = "/hyx-plant/energy/v1/stat",
        method = "POST",
      )
    assertEquals(expectedSign, capturedHeaders?.get("Sign"))
  }

  @Test
  fun hoymiles_count_station_date_data_request_and_parser_match_spec() {
    val gson = NetworkClients.createApiGson()
    val req =
      HoymilesDateDataRequest(
        sid = 123456L,
        startDate = "2026-11-16",
        endDate = "2026-12-15",
        type = 1,
      )
    assertEquals(
      """{"sid":123456,"start_date":"2026-11-16","end_date":"2026-12-15","type":1}""",
      gson.toJson(req),
    )

    val listResponseJson =
      """
      {
        "status": "0",
        "message": "success",
        "data": {
          "list": [
            {"date": "2026-12-14", "eq": "18450"},
            {"date": "2026-12-15", "eq": 6200}
          ]
        }
      }
      """.trimIndent()
    val dailyFromWh =
      HoymilesJsonHistoryParser.parseHistoryResponse(listResponseJson, PeriodGranularity.DAY)
    assertEquals(2, dailyFromWh.size)
    assertEquals(18.45, dailyFromWh["2026-12-14"] ?: 0.0, 0.001)
    assertEquals(6.2, dailyFromWh["2026-12-15"] ?: 0.0, 0.001)

    val kwhUnitJson =
      """
      {
        "status": "0",
        "message": "success",
        "data": {
          "unit": "kWh",
          "date": ["2026-12-14", "2026-12-15"],
          "eq": [18.45, 6.2]
        }
      }
      """.trimIndent()
    val dailyFromKwh =
      HoymilesJsonHistoryParser.parseHistoryResponse(kwhUnitJson, PeriodGranularity.DAY)
    assertEquals(2, dailyFromKwh.size)
    assertEquals(18.45, dailyFromKwh["2026-12-14"] ?: 0.0, 0.001)
    assertEquals(6.2, dailyFromKwh["2026-12-15"] ?: 0.0, 0.001)

    // Compact day index and month index parsing
    val compactMonthJson =
      """
      {
        "status": "0",
        "data": {
          "xAxis": ["1", "2", "12"],
          "data": ["320000", "410500", "203800"]
        }
      }
      """.trimIndent()
    val months2026 =
      HoymilesJsonHistoryParser.parseHistoryResponse(
        rawBody = compactMonthJson,
        granularity = PeriodGranularity.MONTH,
        fallbackYear = "2026",
      )
    assertEquals(3, months2026.size)
    assertEquals(320.0, months2026["2026-01"] ?: 0.0, 0.001)
    assertEquals(203.8, months2026["2026-12"] ?: 0.0, 0.001)
  }

  @Test
  fun ui_state_day_tab_shows_days_of_month_and_year_tab_shows_12_months_of_year() {
    val decDay15 =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = "DAY:2026-12-15",
        granularity = "DAY",
        dateIso = "2026-12-15",
        hoymilesKwh = 10.0,
        hyxiKwh = 5.0,
        totalKwh = 15.0,
        hoymilesAvailable = true,
        hyxiAvailable = true,
        updatedAtMillis = 1L,
      )
    val novDay30 =
      decDay15.copy(periodKey = "DAY:2026-11-30", dateIso = "2026-11-30", totalKwh = 22.0)
    val jan2026 =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = "MONTH:2026-01",
        granularity = "MONTH",
        dateIso = "2026-01",
        hoymilesKwh = 400.0,
        hyxiKwh = 100.0,
        totalKwh = 500.0,
        hoymilesAvailable = true,
        hyxiAvailable = true,
        updatedAtMillis = 1L,
      )

    val dayState =
      SolarDashboardUiState(
        selectedPeriodGranularity = PeriodGranularity.DAY,
        selectedMonthIso = "2026-12",
        selectedYearIso = "2026",
        dailyPeriods = listOf(decDay15, novDay30),
        monthlyPeriods = listOf(jan2026),
      )
    assertEquals(PeriodGranularity.DAY, dayState.activeItemsGranularity)
    assertEquals(1, dayState.activePeriods.size)
    assertEquals("2026-12-15", dayState.activePeriods.first().dateIso)

    val yearState = dayState.copy(selectedPeriodGranularity = PeriodGranularity.YEAR)
    assertEquals(PeriodGranularity.MONTH, yearState.activeItemsGranularity)
    assertEquals(12, yearState.activePeriods.size)
    assertEquals("2026-12", yearState.activePeriods.first().dateIso)
    assertEquals("2026-01", yearState.activePeriods.last().dateIso)
    assertEquals(500.0, yearState.activePeriods.last().totalKwh, 0.001)
  }

  @Test
  fun chart_x_axis_ticks_and_incremental_day_pair_behave_correctly() {
    val decDays =
      (1..31).map { d ->
        val dayStr = d.toString().padStart(2, '0')
        com.example.data.local.EnergyPeriodEntity(
          periodKey = "DAY:2026-12-$dayStr",
          granularity = "DAY",
          dateIso = "2026-12-$dayStr",
          hoymilesKwh = 10.0,
          hyxiKwh = 5.0,
          totalKwh = 15.0,
          hoymilesAvailable = true,
          hyxiAvailable = true,
          updatedAtMillis = 1L,
        )
      }
    val dayTicks =
      com.example.ui.components.buildXAxisTickLabels(decDays, PeriodGranularity.DAY)
    assertEquals(listOf("01/12", "11/12", "21/12", "31/12"), dayTicks)

    val yearMonths =
      (1..12).map { m ->
        val mStr = m.toString().padStart(2, '0')
        com.example.data.local.EnergyPeriodEntity(
          periodKey = "MONTH:2026-$mStr",
          granularity = "MONTH",
          dateIso = "2026-$mStr",
          hoymilesKwh = 100.0,
          hyxiKwh = 50.0,
          totalKwh = 150.0,
          hoymilesAvailable = true,
          hyxiAvailable = true,
          updatedAtMillis = 1L,
        )
      }
    val monthTicks =
      com.example.ui.components.buildXAxisTickLabels(yearMonths, PeriodGranularity.MONTH)
    assertEquals(listOf("Jan", "Abr", "Jul", "Out", "Dez"), monthTicks)

    val calJan1 =
      java.util.Calendar.getInstance().apply {
        set(2026, java.util.Calendar.JANUARY, 1, 12, 0, 0)
      }
    val (yesterdayNewYear, todayNewYear) =
      com.example.data.repository.SolarRepository.incrementalDayPair(calJan1.timeInMillis)
    assertEquals("2025-12-31", yesterdayNewYear)
    assertEquals("2026-01-01", todayNewYear)
  }

  @Test
  fun history_parsers_handle_aliases_arbitrary_array_keys_and_binary_diag() {
    val hoymilesCustomKeyJson =
      """
      {
        "status": "0",
        "data": {
          "unit": "kWh",
          "month_rows": [
            {"date": "Jan", "eq": 310.5},
            {"date": "Fev", "eq": 280.2},
            {"date": "12月", "eq": 203.8}
          ]
        }
      }
      """.trimIndent()
    val hMonths =
      HoymilesJsonHistoryParser.parseHistoryResponse(
        rawBody = hoymilesCustomKeyJson,
        granularity = PeriodGranularity.MONTH,
        fallbackYear = "2026",
      )
    assertEquals(3, hMonths.size)
    assertEquals(310.5, hMonths["2026-01"] ?: 0.0, 0.001)
    assertEquals(280.2, hMonths["2026-02"] ?: 0.0, 0.001)
    assertEquals(203.8, hMonths["2026-12"] ?: 0.0, 0.001)

    val hyxiCustomKeyJson =
      """
      {
        "code": "200",
        "success": true,
        "data": {
          "labels": ["Jan", "Ago", "Dez"],
          "genValues": [120.0, 410.5, 15.59]
        }
      }
      """.trimIndent()
    val hyxiResp =
      com.google.gson.Gson()
        .fromJson(
          hyxiCustomKeyJson,
          com.example.data.remote.HyxiPlantEnergyStatisticsResponse::class.java,
        )
    val xMonths = hyxiResp.extractMonthlyKwhMap(fallbackYear = "2026")
    assertEquals(3, xMonths.size)
    assertEquals(120.0, xMonths["2026-01"] ?: 0.0, 0.001)
    assertEquals(410.5, xMonths["2026-08"] ?: 0.0, 0.001)
    assertEquals(15.59, xMonths["2026-12"] ?: 0.0, 0.001)

    val binaryPreview = HoymilesJsonHistoryParser.summarizeRawForDiagnostic("\u0008\u0001\u0012\u0004test")
    assertTrue(binaryPreview.startsWith("non-json(len="))
  }

  @Test
  fun hoymiles_protobuf_parser_reads_multibyte_varints_for_full_months_and_annual() {
    // 1. Test readVarint directly
    val varint248 = byteArrayOf(0xF8.toByte(), 0x01)
    val (len248, offset248) = com.example.data.remote.HoymilesProtobufParser.readVarint(varint248, 0)
    assertEquals(248, len248)
    assertEquals(2, offset248)

    val varint240 = byteArrayOf(0xF0.toByte(), 0x01)
    val (len240, offset240) = com.example.data.remote.HoymilesProtobufParser.readVarint(varint240, 0)
    assertEquals(240, len240)
    assertEquals(2, offset240)

    // 2. Synthesize a 31-day monthly protobuf response (October: 31 days)
    // Days list: tag 0x0A, length, "1".."31"
    val stream = java.io.ByteArrayOutputStream()
    for (day in 1..31) {
      val dayBytes = day.toString().toByteArray(Charsets.UTF_8)
      stream.write(0x0A)
      stream.write(dayBytes.size)
      stream.write(dayBytes)
    }
    // "pv_eq" sequence
    stream.write(byteArrayOf(0x70, 0x76, 0x5F, 0x65, 0x71))
    // Tag 0x12 (packed repeated double) + varint 248 (0xF8 0x01)
    stream.write(0x12)
    stream.write(0xF8.toByte().toInt())
    stream.write(0x01)

    val buffer = java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    for (day in 1..31) {
      buffer.clear()
      buffer.putDouble(day * 1000.0) // day Wh -> day kWh
      stream.write(buffer.array())
    }

    val octBytes = stream.toByteArray()
    val octMap = com.example.data.remote.HoymilesProtobufParser.parseMonthlyProtobuf(octBytes, "2026-10")
    assertEquals(31, octMap.size)
    assertEquals(1.0, octMap["2026-10-01"] ?: 0.0, 0.001)
    assertEquals(15.0, octMap["2026-10-15"] ?: 0.0, 0.001)
    assertEquals(31.0, octMap["2026-10-31"] ?: 0.0, 0.001)

    // 3. Synthesize annual response without daysList (pv_eq with 12 months)
    val annualStream = java.io.ByteArrayOutputStream()
    annualStream.write(byteArrayOf(0x70, 0x76, 0x5F, 0x65, 0x71))
    annualStream.write(0x12)
    annualStream.write(96) // 12 * 8 = 96 bytes (< 128)
    for (m in 1..12) {
      buffer.clear()
      buffer.putDouble(m * 100_000.0) // m * 100 kWh
      annualStream.write(buffer.array())
    }

    val annualBytes = annualStream.toByteArray()
    val annualMap = com.example.data.remote.HoymilesProtobufParser.parseAnnualProtobuf(annualBytes, "2026")
    assertEquals(12, annualMap.size)
    assertEquals(100.0, annualMap["2026-01"] ?: 0.0, 0.001)
    assertEquals(600.0, annualMap["2026-06"] ?: 0.0, 0.001)
    assertEquals(1200.0, annualMap["2026-12"] ?: 0.0, 0.001)

    // 4. Synthesize response using repeated 0x11 (fixed64 individual doubles, partial months)
    val partialStream = java.io.ByteArrayOutputStream()
    for (m in 1..4) {
      val mBytes = m.toString().toByteArray(Charsets.UTF_8)
      partialStream.write(0x0A)
      partialStream.write(mBytes.size)
      partialStream.write(mBytes)
    }
    partialStream.write(byteArrayOf(0x70, 0x76, 0x5F, 0x65, 0x71))
    for (m in 1..4) {
      partialStream.write(0x11) // individual fixed64 tag
      buffer.clear()
      buffer.putDouble(m * 50_000.0) // 50, 100, 150, 200 kWh
      partialStream.write(buffer.array())
    }
    val partialBytes = partialStream.toByteArray()
    val partialMap = com.example.data.remote.HoymilesProtobufParser.parseAnnualProtobuf(partialBytes, "2026")
    assertEquals(4, partialMap.size)
    assertEquals(50.0, partialMap["2026-01"] ?: 0.0, 0.001)
    assertEquals(100.0, partialMap["2026-02"] ?: 0.0, 0.001)
    assertEquals(150.0, partialMap["2026-03"] ?: 0.0, 0.001)
    assertEquals(200.0, partialMap["2026-04"] ?: 0.0, 0.001)
  }

  @Test
  fun hyxi_post_stat_on_www_host_signs_and_sets_headers_correctly() {
    val authContext =
      HyxiWebAuthContext().apply {
        updateCredentials("user@example.com", "EU", "https://www.hyxicloud.com/gfnbqgateway/")
        setHostKey("www.hyxicloud.com", "WWW_PUB_KEY", "WWW_SIGN_KEY", isPrimaryLoginHost = true)
        accessToken = "tok_www_test_888"
      }
    val interceptor = HyxiWebHeadersInterceptor(authContext)
    var capturedHeaders: okhttp3.Headers? = null

    val rawJson = """{"plantId":"Pl2110812496330960896","timeType":"2","startTime":"2026-12","content":2}"""
    val req =
      Request.Builder()
        .url("https://www.hyxicloud.com/gfnbqgateway/hyx-plant/energy/v1/stat")
        .post(rawJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
        .build()

    val chain =
      object : Interceptor.Chain {
        override fun request(): Request = req

        override fun proceed(request: Request): Response {
          capturedHeaders = request.headers
          return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("{}".toResponseBody(null))
            .build()
        }

        override fun connection(): okhttp3.Connection? = null
        override fun call(): okhttp3.Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 1000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun readTimeoutMillis(): Int = 1000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun writeTimeoutMillis(): Int = 1000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
      }

    interceptor.intercept(chain)

    assertEquals("tok_www_test_888", capturedHeaders?.get("Authorization"))
    assertEquals("HYX00001", capturedHeaders?.get("dealer"))
    assertEquals("0", capturedHeaders?.get("accountType"))
    assertEquals("WWW_PUB_KEY", capturedHeaders?.get("Access-Key"))
    assertEquals("WWW_SIGN_KEY", capturedHeaders?.get("Sign-Key"))

    val ts = capturedHeaders?.get("Timestamp")!!
    val nonce = capturedHeaders?.get("Nonce")!!
    assertEquals(16, nonce.length)

    val expectedSign =
      HyxiCrypto.buildQueryPlantSign(
        rsaPublicKey = "WWW_PUB_KEY",
        timestamp = ts,
        nonce = nonce,
        path = "/hyx-plant/energy/v1/stat",
        method = "POST",
      )
    assertEquals(expectedSign, capturedHeaders?.get("Sign"))
  }

  @Test
  fun hyxi_stat_timePoint_timeZone_and_yield_parse_daily_and_annual_correctly() {
    val gson = NetworkClients.createApiGson()
    val saoPaulo = java.time.ZoneId.of("America/Sao_Paulo")
    val tsDec13 = java.time.LocalDate.of(2026, 12, 13).atStartOfDay(saoPaulo).toEpochSecond()
    val tsDec14 = java.time.LocalDate.of(2026, 12, 14).atStartOfDay(saoPaulo).toEpochSecond()
    val tsDec15 = java.time.LocalDate.of(2026, 12, 15).atStartOfDay(saoPaulo).toEpochSecond()

    val dailyJson =
      """
      {
        "code": "200",
        "success": true,
        "data": {
          "timePoint": [$tsDec13, $tsDec14, $tsDec15],
          "timeZone": "America/Sao_Paulo",
          "yield": [17.53, 17.15, 16.83]
        }
      }
      """.trimIndent()
    val dailyResp = gson.fromJson(dailyJson, HyxiPlantEnergyStatisticsResponse::class.java)
    val dailyMap = dailyResp.extractDailyKwhMap("2026-12-15")
    assertEquals(3, dailyMap.size)
    assertEquals(17.53, dailyMap["2026-12-13"] ?: 0.0, 0.001)
    assertEquals(17.15, dailyMap["2026-12-14"] ?: 0.0, 0.001)
    assertEquals(16.83, dailyMap["2026-12-15"] ?: 0.0, 0.001)

    val tsOct = java.time.LocalDate.of(2026, 10, 1).atStartOfDay(saoPaulo).toEpochSecond()
    val tsNov = java.time.LocalDate.of(2026, 11, 1).atStartOfDay(saoPaulo).toEpochSecond()
    val tsDec = java.time.LocalDate.of(2026, 12, 1).atStartOfDay(saoPaulo).toEpochSecond()

    val annualJson =
      """
      {
        "code": "200",
        "success": true,
        "data": {
          "timePoint": [$tsOct, $tsNov, $tsDec],
          "timeZone": "America/Sao_Paulo",
          "yield": [420.5, 480.2, 235.1]
        }
      }
      """.trimIndent()
    val annualResp = gson.fromJson(annualJson, HyxiPlantEnergyStatisticsResponse::class.java)
    val monthlyMap = annualResp.extractMonthlyKwhMap("2026")
    assertEquals(3, monthlyMap.size)
    assertEquals(420.5, monthlyMap["2026-10"] ?: 0.0, 0.001)
    assertEquals(480.2, monthlyMap["2026-11"] ?: 0.0, 0.001)
    assertEquals(235.1, monthlyMap["2026-12"] ?: 0.0, 0.001)
  }

  @Test
  fun hoymiles_parsePowerByDayProtobuf_extracts_hhmm_watts_from_real_payload() {
    val hex =
      "0a0530303a30300a0530313a30300a0530323a30300a0530333a30300a0530343a3030" +
        "0a0530353a30300a0530353a33300a0530353a34350a0530363a30300a0530363a3135" +
        "0a0530363a33300a0530363a34350a0530373a30300a0530373a31350a0530373a3330" +
        "0a0530373a34350a0530383a30300a0530383a31350a0530383a33300a0530383a3435" +
        "0a0530393a30300a0530393a31350a0530393a33300a0530393a34350a0531303a3030" +
        "0a0531303a31350a0531303a33300a0531303a34350a0531313a30300a0531313a3135" +
        "0a0531313a33300a0531313a34350a0531323a30300a0531323a31350a0531323a3330" +
        "0a0531323a34350a0531333a30300a0531333a31350a0531333a33300a0531333a3435" +
        "0a0531343a30300a0531343a31350a0531343a33300a0531343a34350a0531353a3030" +
        "0a0531353a31350a0531353a33300a0531353a34350a0531363a30300a0531363a3135" +
        "0a0531363a33300a0531363a34350a0531373a30300a0531373a31350a0531373a3330" +
        "12c7030a0a677269645f706f77657212b8030000000000000000000000000000000000" +
        "0000000000000000000000000000000000000000000000000000000000000000000000" +
        "008039400000004033334c400000006066e64c40000000a0999952400000000000c066" +
        "40000000a099e963400000006066865a400000000000306f4000000040336b73400000" +
        "004033f367400000004033935b400000000000f87240000000c0cc0470400000000000" +
        "f07a40000000a099a18540000000a09971894000000000008c824000000040337b7d40" +
        "000000c0cc2c894000000060668c90400000004033ab8f400000004033439740000000" +
        "a0991d8640000000c0cc11a04000000000001e9c400000000000bc97400000000000cc" +
        "8840000000606608a2400000006066d2ad400000006066389f4000000040334ea44000" +
        "00004033a5aa40000000a099839240000000403383a1400000000000e0654000000060" +
        "66e64e40000000c0cc4c5440000000c0cc6c6a4000000060669e86400000004033238e" +
        "400000006066367840000000606602834000000000000078400000006066928f400000" +
        "004033c3834000000000007c86400000006066fa804000000000006072400000000000" +
        "d06c401a0a323032362d31322d3136"
    val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    val parsed = com.example.data.remote.HoymilesProtobufParser.parsePowerByDayProtobuf(bytes)

    assertEquals(55, parsed.size)
    assertEquals(0.0, parsed["00:00"] ?: -1.0, 0.001)
    assertEquals(0.0, parsed["05:00"] ?: -1.0, 0.001)
    assertEquals(25.5, parsed["05:30"] ?: 0.0, 0.001)
    assertEquals(56.4, parsed["05:45"] ?: 0.0, 0.05)
    assertEquals(230.5, parsed["17:30"] ?: 0.0, 0.05)
    assertNull(parsed["2026-12-16"])
  }

  @Test
  fun hyxi_extractHourlyPowerWMap_parses_timePoint_and_yield_in_watts() {
    val gson = NetworkClients.createApiGson()
    val saoPaulo = java.time.ZoneId.of("America/Sao_Paulo")
    val ts0600 = java.time.LocalDateTime.of(2026, 12, 16, 6, 0).atZone(saoPaulo).toEpochSecond()
    val ts0605 = java.time.LocalDateTime.of(2026, 12, 16, 6, 5).atZone(saoPaulo).toEpochSecond()
    val ts1230 = java.time.LocalDateTime.of(2026, 12, 16, 12, 30).atZone(saoPaulo).toEpochSecond()
    val tsPrevDay = java.time.LocalDateTime.of(2026, 12, 15, 23, 55).atZone(saoPaulo).toEpochSecond()

    val json =
      """
      {
        "code": "200",
        "success": true,
        "data": {
          "statistics": null,
          "timePoint": [$tsPrevDay, $ts0600, $ts0605, $ts1230],
          "timeZone": "America/Sao_Paulo",
          "yield": [15.0, 120.5, 145.0, 2480.2]
        }
      }
      """.trimIndent()
    val resp = gson.fromJson(json, HyxiPlantEnergyStatisticsResponse::class.java)
    val hourly = resp.extractHourlyPowerWMap(targetDateIso = "2026-12-16", gson = gson)

    assertEquals(3, hourly.size)
    assertNull(hourly["23:55"])
    assertEquals(120.5, hourly["06:00"] ?: 0.0, 0.001)
    assertEquals(145.0, hourly["06:05"] ?: 0.0, 0.001)
    assertEquals(2480.2, hourly["12:30"] ?: 0.0, 0.001)
  }

  @Test
  fun mergeIntradayPowerSeries_aligns_buckets_and_sums_total_power() {
    val hoymiles = mapOf("06:00" to 200.0, "06:15" to 350.0, "07:00" to 900.0)
    val hyxi = mapOf("06:00" to 100.0, "06:05" to 140.0, "06:10" to 120.0, "06:30" to 400.0)

    val series =
      com.example.data.repository.SolarRepository.mergeIntradayPowerSeries(
        dateIso = "2026-12-16",
        hoymilesByTime = hoymiles,
        hyxiByTime = hyxi,
        updatedAtMillis = 123456L,
      )

    assertEquals("2026-12-16", series.dateIso)
    assertEquals(123456L, series.updatedAtMillis)
    assertEquals(listOf("06:00", "06:15", "06:30", "07:00"), series.points.map { it.timeLabel })

    val p0600 = series.points[0]
    assertEquals(200.0, p0600.hoymilesPowerW, 0.001)
    assertEquals(120.0, p0600.hyxiPowerW, 0.001) // avg(100, 140, 120)
    assertEquals(320.0, p0600.totalPowerW, 0.001)

    val p0630 = series.points[2]
    assertEquals(0.0, p0630.hoymilesPowerW, 0.001)
    assertEquals(400.0, p0630.hyxiPowerW, 0.001)
    assertEquals(400.0, p0630.totalPowerW, 0.001)

    val labels = com.example.ui.components.buildIntradayXAxisLabels(series.points)
    assertEquals(listOf("06:00", "06:15", "06:30", "07:00"), labels)
  }

  @Test
  fun computeSolarInsights_finds_best_and_worst_active_days_and_months() {
    fun day(date: String, h: Double, x: Double) =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = com.example.data.local.EnergyPeriodEntity.buildKey(PeriodGranularity.DAY, date),
        granularity = PeriodGranularity.DAY.storageKey,
        dateIso = date,
        hoymilesKwh = h,
        hyxiKwh = x,
        totalKwh = h + x,
        hoymilesAvailable = h > 0.0,
        hyxiAvailable = x > 0.0,
        updatedAtMillis = 1L,
      )

    fun month(ym: String, h: Double, x: Double) =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = com.example.data.local.EnergyPeriodEntity.buildKey(PeriodGranularity.MONTH, ym),
        granularity = PeriodGranularity.MONTH.storageKey,
        dateIso = ym,
        hoymilesKwh = h,
        hyxiKwh = x,
        totalKwh = h + x,
        hoymilesAvailable = h > 0.0,
        hyxiAvailable = x > 0.0,
        updatedAtMillis = 1L,
      )

    fun year(y: String, total: Double) =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = com.example.data.local.EnergyPeriodEntity.buildKey(PeriodGranularity.YEAR, y),
        granularity = PeriodGranularity.YEAR.storageKey,
        dateIso = y,
        hoymilesKwh = total * 0.6,
        hyxiKwh = total * 0.4,
        totalKwh = total,
        hoymilesAvailable = true,
        hyxiAvailable = true,
        updatedAtMillis = 1L,
      )

    val days =
      listOf(
        day("2025-01-01", 0.0, 0.0), // pre-start zero should be ignored
        day("2026-11-10", 5.0, 4.0), // 9.0 kWh (worst closed day)
        day("2026-11-20", 22.0, 15.0), // 37.0 kWh (best day)
        day("2026-12-16", 1.2, 0.8), // today incomplete: excluded from worst day
      )
    val months =
      listOf(
        month("2024-05", 0.0, 0.0), // zero ignored
        month("2026-06", 200.0, 150.0), // 350 kWh (worst closed month)
        month("2026-11", 500.0, 380.0), // 880 kWh (best month)
        month("2026-12", 120.0, 90.0), // current incomplete month: excluded from worst month
      )
    val years = listOf(year("2025", 5200.0), year("2026", 6100.0))

    val insights =
      com.example.ui.components.computeSolarInsights(
        dailyPeriods = days,
        monthlyPeriods = months,
        yearlyPeriods = years,
        todayIso = "2026-12-16",
        currentMonthIso = "2026-12",
      )

    assertNotNull(insights)
    assertEquals("2026-11-20", insights!!.bestDay?.dateIso)
    assertEquals("2026-11-10", insights.worstDay?.dateIso)
    assertEquals("2026-11", insights.bestMonth?.dateIso)
    assertEquals("2026-06", insights.worstMonth?.dateIso)
    assertEquals("2026", insights.bestYear?.dateIso)
    assertEquals(23.0, insights.recent30DaysAvgKwh ?: 0.0, 0.001) // avg(9.0, 37.0)
    assertEquals(11300.0, insights.lifetimeTotalKwh, 0.001)
  }

  @Test
  fun computeSolarInsights_excludes_commissioning_test_days_and_partial_first_month() {
    fun day(date: String, total: Double) =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = com.example.data.local.EnergyPeriodEntity.buildKey(PeriodGranularity.DAY, date),
        granularity = PeriodGranularity.DAY.storageKey,
        dateIso = date,
        hoymilesKwh = total * 0.6,
        hyxiKwh = total * 0.4,
        totalKwh = total,
        hoymilesAvailable = true,
        hyxiAvailable = true,
        updatedAtMillis = 1L,
      )

    fun month(ym: String, total: Double) =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = com.example.data.local.EnergyPeriodEntity.buildKey(PeriodGranularity.MONTH, ym),
        granularity = PeriodGranularity.MONTH.storageKey,
        dateIso = ym,
        hoymilesKwh = total * 0.6,
        hyxiKwh = total * 0.4,
        totalKwh = total,
        hoymilesAvailable = true,
        hyxiAvailable = true,
        updatedAtMillis = 1L,
      )

    // Case A: commissioning test burst (2023-01-03, 2023-01-04) + gap waiting for homologation + continuous ops
    val daysWithGap =
      listOf(
        day("2023-01-03", 0.4), // commissioning minutes test
        day("2023-01-04", 1.8), // brief follow-up test before zero gap
        day("2023-01-18", 22.0),
        day("2023-01-19", 24.5),
        day("2023-01-20", 25.0),
        day("2023-01-21", 23.0),
        day("2023-01-22", 4.9), // genuine cloudy operational day
        day("2023-01-23", 26.0),
        day("2023-01-24", 27.0),
      )
    val monthsWithPartialStart =
      listOf(
        month("2023-01", 150.0), // partial install month
        month("2023-02", 620.0),
        month("2023-06", 430.0), // lowest full month
        month("2023-11", 790.0),
      )

    val insightsGap =
      com.example.ui.components.computeSolarInsights(
        dailyPeriods = daysWithGap,
        monthlyPeriods = monthsWithPartialStart,
        yearlyPeriods = emptyList(),
        todayIso = "2026-12-16",
        currentMonthIso = "2026-12",
      )!!

    assertEquals("2023-01-22", insightsGap.worstDay?.dateIso)
    assertEquals("2023-06", insightsGap.worstMonth?.dateIso)

    // Case B: commissioning single partial day with NO zero gap afterward
    val daysContinuous =
      listOf(
        day("2023-01-03", 0.6), // partial install day
        day("2023-01-04", 21.0),
        day("2023-01-05", 24.0),
        day("2023-01-06", 25.0),
        day("2023-01-07", 5.2), // lowest real day
        day("2023-01-08", 26.0),
        day("2023-01-09", 23.5),
      )
    val insightsContinuous =
      com.example.ui.components.computeSolarInsights(
        dailyPeriods = daysContinuous,
        monthlyPeriods = monthsWithPartialStart,
        yearlyPeriods = emptyList(),
        todayIso = "2026-12-16",
        currentMonthIso = "2026-12",
      )!!

    assertEquals("2023-01-07", insightsContinuous.worstDay?.dateIso)
  }

  @Test
  fun computeSolarInsights_respects_custom_date_range_with_today_and_fixed_end() {
    fun day(date: String, total: Double) =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = com.example.data.local.EnergyPeriodEntity.buildKey(PeriodGranularity.DAY, date),
        granularity = PeriodGranularity.DAY.storageKey,
        dateIso = date,
        hoymilesKwh = total * 0.6,
        hyxiKwh = total * 0.4,
        totalKwh = total,
        hoymilesAvailable = true,
        hyxiAvailable = true,
        updatedAtMillis = 1L,
      )

    fun month(ym: String, total: Double) =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = com.example.data.local.EnergyPeriodEntity.buildKey(PeriodGranularity.MONTH, ym),
        granularity = PeriodGranularity.MONTH.storageKey,
        dateIso = ym,
        hoymilesKwh = total * 0.6,
        hyxiKwh = total * 0.4,
        totalKwh = total,
        hoymilesAvailable = true,
        hyxiAvailable = true,
        updatedAtMillis = 1L,
      )

    // Pre-expansion history (2025, Jan-May 2026) vs post-expansion (starting 2026-06-15)
    val days =
      listOf(
        day("2025-08-10", 12.0),
        day("2026-06-10", 10.0), // before expansion start -> must be excluded
        day("2026-06-15", 28.0), // clipped start month day 1
        day("2026-06-16", 30.0), // clipped start month day 2 -> June sum from 15th = 58.0
        day("2026-07-10", 25.0),
        day("2026-07-20", 35.0), // July sum = 60.0 (full month in daily data)
        day("2026-08-05", 18.0),
        day("2026-08-15", 26.0), // August sum = 44.0 (worst full month in range)
        day("2026-09-01", 32.0),
        day("2026-09-10", 16.0), // September up to 10th = 48.0 (clipped if end=2026-09-10)
        day("2026-12-16", 8.0), // today incomplete
      )
    val cloudMonths =
      listOf(
        month("2025-08", 300.0),
        month("2026-06", 350.0), // includes pre-expansion days! must NOT be used when start=2026-06-15
        month("2026-07", 60.0),
        month("2026-08", 44.0),
        month("2026-09", 520.0), // includes days after 2026-09-10
      )

    // 1. Custom startDateIso + useTodayAsEnd = true
    val openEndRange =
      com.example.data.preferences.InsightsDateRange(
        startDateIso = "2026-06-15",
        endDateIso = null,
        useTodayAsEnd = true,
      )
    val insightsToday =
      com.example.ui.components.computeSolarInsights(
        dailyPeriods = days,
        monthlyPeriods = cloudMonths,
        yearlyPeriods = emptyList(),
        dateRange = openEndRange,
        todayIso = "2026-12-16",
        currentMonthIso = "2026-12",
      )!!

    assertEquals("2026-07-20", insightsToday.bestDay?.dateIso)
    assertEquals("2026-09-10", insightsToday.worstDay?.dateIso) // excludes today 12-16 (8.0) and pre-06-15
    assertEquals("2026-07", insightsToday.bestMonth?.dateIso)
    assertEquals(60.0, insightsToday.bestMonth?.totalKwh ?: 0.0, 0.001)
    assertEquals("2026-08", insightsToday.worstMonth?.dateIso) // 2026-06 is clipped at start so excluded from worstMonth
    assertEquals(218.0, insightsToday.lifetimeTotalKwh, 0.001) // 58 + 60 + 44 + 48 + 8

    // 2. Fixed startDateIso + fixed endDateIso (useTodayAsEnd = false)
    val fixedRange =
      com.example.data.preferences.InsightsDateRange(
        startDateIso = "2026-06-15",
        endDateIso = "2026-09-10",
        useTodayAsEnd = false,
      )
    val insightsFixed =
      com.example.ui.components.computeSolarInsights(
        dailyPeriods = days,
        monthlyPeriods = cloudMonths,
        yearlyPeriods = emptyList(),
        dateRange = fixedRange,
        todayIso = "2026-12-16",
        currentMonthIso = "2026-12",
      )!!

    assertEquals("2026-07-20", insightsFixed.bestDay?.dateIso)
    assertEquals("2026-09-10", insightsFixed.worstDay?.dateIso) // end=2026-09-10 < today, so 09-10 IS included
    assertEquals("2026-08", insightsFixed.worstMonth?.dateIso) // 2026-06 & 2026-09 are both clipped boundary months
    assertEquals(210.0, insightsFixed.lifetimeTotalKwh, 0.001) // 58 + 60 + 44 + 48 (12-16 excluded)

    // 3. Summary formatting
    assertEquals(
      "Todo período → Hoje",
      com.example.ui.components.formatInsightsRangeSummary(
        com.example.data.preferences.InsightsDateRange(),
        todayIso = "2026-12-16",
      ),
    )
    assertEquals(
      "15/06/2026 → Hoje",
      com.example.ui.components.formatInsightsRangeSummary(openEndRange, todayIso = "2026-12-16"),
    )
    assertEquals(
      "15/06/2026 → 10/09/2026",
      com.example.ui.components.formatInsightsRangeSummary(fixedRange, todayIso = "2026-12-16"),
    )
  }

  @Test
  fun livoltek_login_request_md5_and_response_parsing() {
    val gson = NetworkClients.createApiGson()
    val md5Pass = com.example.data.remote.CryptoUtils.md5HexLower("SenhaTeste123")
    assertEquals(32, md5Pass.length)
    assertEquals(md5Pass.lowercase(), md5Pass)

    val req =
      com.example.data.remote.LivoltekLoginRequest(
        loginAccount = "ricardofjayme",
        password = md5Pass,
      )
    val reqJson = gson.toJson(req)
    assertTrue(reqJson.contains(""""login_account":"ricardofjayme""""))
    assertTrue(reqJson.contains(""""password":"$md5Pass""""))
    assertTrue(reqJson.contains(""""language":"en""""))
    assertTrue(reqJson.contains(""""device_type":0"""))

    val respJson =
      """
      {
        "msg_code": "operate.success",
        "msg": "ok",
        "data": {
          "access_token": "jwt.sample.token",
          "session_expiry_time": 1798000000000,
          "owner": {
            "id": 434847327739904
          }
        }
      }
      """.trimIndent()
    val resp = gson.fromJson(respJson, com.example.data.remote.LivoltekLoginResponse::class.java)
    assertTrue(resp.isSuccessful())
    assertEquals("jwt.sample.token", resp.data?.accessToken)
    assertEquals(1798000000000L, resp.data?.sessionExpiryTime)
    assertEquals(434847327739904L, resp.data?.owner?.id)
  }

  @Test
  fun livoltek_charging_sample_daily_and_monthly_parsing_is_resilient() {
    val gson = NetworkClients.createApiGson()
    val dailyJson =
      """
      {
        "msg_code": "operate.success",
        "data": [
          {"dateTime": "2026-12-15", "chargeEnergy": "24.24", "chargeNum": 2, "chargeTime": "4.38"},
          {"dateTime": "2026-12-16", "chargeEnergy": "12,50", "chargeNum": 1, "chargeTime": "2,10"},
          {"dateTime": " ", "chargeEnergy": "99.0", "chargeNum": 3, "chargeTime": "1.0"},
          {"dateTime": "2026-12-17", "chargeEnergy": null, "chargeNum": null, "chargeTime": null}
        ]
      }
      """.trimIndent()
    val dailyResp =
      gson.fromJson(dailyJson, com.example.data.remote.LivoltekChargingSampleResponse::class.java)
    assertTrue(dailyResp.isSuccessful())
    val parsedDaily = dailyResp.extractParsedSamples()
    assertEquals(3, parsedDaily.size)
    assertEquals("2026-12-15", parsedDaily[0].dateTime)
    assertEquals(24.24, parsedDaily[0].chargeEnergyKwh, 0.001)
    assertEquals(2, parsedDaily[0].chargeNum)
    assertEquals(4.38, parsedDaily[0].chargeTimeHours, 0.001)
    assertEquals(12.50, parsedDaily[1].chargeEnergyKwh, 0.001)
    assertEquals(2.10, parsedDaily[1].chargeTimeHours, 0.001)
    assertEquals(0.0, parsedDaily[2].chargeEnergyKwh, 0.001)
    assertEquals(0, parsedDaily[2].chargeNum)

    val monthlyJson =
      """
      {
        "msg_code": "operate.success",
        "data": [
          {"dateTime": "2026-10", "chargeEnergy": "662.55", "chargeNum": 24, "chargeTime": "110.2"}
        ]
      }
      """.trimIndent()
    val monthlyResp =
      gson.fromJson(monthlyJson, com.example.data.remote.LivoltekChargingSampleResponse::class.java)
    val parsedMonthly = monthlyResp.extractParsedSamples()
    assertEquals(1, parsedMonthly.size)
    assertEquals("2026-10", parsedMonthly[0].dateTime)
    assertEquals(662.55, parsedMonthly[0].chargeEnergyKwh, 0.001)
    assertEquals(24, parsedMonthly[0].chargeNum)
  }

  @Test
  fun livoltek_month_bounds_and_net_balance_calculations() {
    assertEquals(
      "2026-12-01 00:00:00" to "2026-12-31 00:00:00",
      com.example.data.repository.SolarRepository.buildLivoltekMonthBounds("2026-12"),
    )
    assertEquals(
      "2024-02-01 00:00:00" to "2024-02-29 00:00:00",
      com.example.data.repository.SolarRepository.buildLivoltekMonthBounds("2024-02"),
    )
    assertEquals(
      "2026-02-01 00:00:00" to "2026-02-28 00:00:00",
      com.example.data.repository.SolarRepository.buildLivoltekMonthBounds("2026-02"),
    )

    val period =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = com.example.data.local.EnergyPeriodEntity.buildKey(PeriodGranularity.DAY, "2026-12-15"),
        granularity = PeriodGranularity.DAY.storageKey,
        dateIso = "2026-12-15",
        hoymilesKwh = 20.0,
        hyxiKwh = 15.0,
        totalKwh = 35.0,
        hoymilesAvailable = true,
        hyxiAvailable = true,
        updatedAtMillis = 1L,
        livoltekKwh = 24.24,
        livoltekCharges = 2,
        livoltekAvailable = true,
      )
    assertEquals(10.76, period.netBalanceKwh, 0.001)

    val daily =
      com.example.data.local.DailyHistoryEntity(
        date = "2026-12-15",
        hoymilesKwh = 10.0,
        hyxiKwh = 8.0,
        totalKwh = 18.0,
        updatedAt = 1L,
        livoltekKwh = 24.0,
        livoltekCharges = 1,
      )
    assertEquals(-6.0, daily.netBalanceKwh, 0.001)

    val uiState =
      com.example.ui.SolarDashboardUiState(
        totalEnergyTodayKwh = 30.5,
        solarMonthTotalKwh = 600.0,
        livoltek =
          com.example.ui.WallboxSnapshot(
            energyTodayKwh = 12.0,
            energyMonthKwh = 662.55,
            isConfigured = true,
            isAvailable = true,
          ),
      )
    assertEquals(18.5, uiState.netBalanceTodayKwh, 0.001)
    assertEquals(-62.55, uiState.netBalanceMonthKwh, 0.001)
  }

  @Test
  fun activePeriods_excludes_future_dates_in_current_month() {
    val todayCal = java.util.Calendar.getInstance()
    val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
    val todayIso = sdf.format(todayCal.time)
    val monthIso = todayIso.take(7)
    val tomorrowCal = (todayCal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, 1) }
    val tomorrowIso = sdf.format(tomorrowCal.time)
    val nextMonthCal = (todayCal.clone() as java.util.Calendar).apply {
      set(java.util.Calendar.DAY_OF_MONTH, getActualMaximum(java.util.Calendar.DAY_OF_MONTH))
    }
    val endOfMonthIso = sdf.format(nextMonthCal.time)

    fun dayEntity(date: String) =
      com.example.data.local.EnergyPeriodEntity(
        periodKey = com.example.data.local.EnergyPeriodEntity.buildKey(PeriodGranularity.DAY, date),
        granularity = PeriodGranularity.DAY.storageKey,
        dateIso = date,
        hoymilesKwh = 10.0,
        hyxiKwh = 5.0,
        totalKwh = 15.0,
        hoymilesAvailable = true,
        hyxiAvailable = true,
        updatedAtMillis = 1L,
      )

    val state =
      com.example.ui.SolarDashboardUiState(
        selectedPeriodGranularity = PeriodGranularity.DAY,
        selectedMonthIso = monthIso,
        dailyPeriods =
          listOfNotNull(
            dayEntity("$monthIso-01"),
            dayEntity(todayIso),
            tomorrowIso.takeIf { it.startsWith("$monthIso-") && it > todayIso }?.let(::dayEntity),
            endOfMonthIso.takeIf { it > todayIso }?.let(::dayEntity),
          ).distinctBy { it.dateIso },
      )

    val visibleDates = state.activePeriods.map { it.dateIso }
    assertTrue(visibleDates.contains("$monthIso-01"))
    assertTrue(visibleDates.contains(todayIso))
    assertTrue(visibleDates.all { it <= todayIso })
  }

  @Test
  fun livoltek_aggregates_duplicate_dates_and_normalizes_timestamps() {
    val gson = NetworkClients.createApiGson()
    val json =
      """
      {
        "msg_code": "operate.success",
        "data": [
          {"dateTime": "2026-12-18 00:00:00", "chargeEnergy": "18.50", "chargeNum": 1, "chargeTime": "3.20"},
          {"dateTime": "2026-12-18", "chargeEnergy": "0.00", "chargeNum": 0, "chargeTime": "0.00"},
          {"dateTime": "2026-12-18", "chargeEnergy": "4.25", "chargeNum": 1, "chargeTime": "0.80"}
        ]
      }
      """.trimIndent()
    val resp = gson.fromJson(json, com.example.data.remote.LivoltekChargingSampleResponse::class.java)
    val aggregated =
      com.example.data.remote.LivoltekChargingSampleResponse.aggregateByDate(
        resp.extractParsedSamples()
      )
    assertEquals(1, aggregated.size)
    val dec18 = aggregated["2026-12-18"]!!
    assertEquals(22.75, dec18.chargeEnergyKwh, 0.001)
    assertEquals(2, dec18.chargeNum)
    assertEquals(4.00, dec18.chargeTimeHours, 0.001)
  }

  @Test
  fun tuya_sign_interceptor_sorts_query_params_and_uses_uppercase_hmac_sha256() {
    val unsortedUrl =
      "https://openapi.tuyaus.com/v2.0/cloud/thing/dev123/report-logs?size=10&start_time=100&codes=forward_energy_total&end_time=200"
        .toHttpUrl()
    val sortedRelative =
      com.example.data.remote.TuyaSignInterceptor.buildSortedRelativeUrl(unsortedUrl)
    assertEquals(
      "/v2.0/cloud/thing/dev123/report-logs?codes=forward_energy_total&end_time=200&size=10&start_time=100",
      sortedRelative,
    )

    val stringToSign =
      com.example.data.remote.TuyaSignInterceptor.buildStringToSign("GET", sortedRelative)
    assertEquals(
      "GET\ne3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855\n\n$sortedRelative",
      stringToSign,
    )

    val signature =
      com.example.data.remote.TuyaSignInterceptor.computeSignature(
        clientId = "cid_abc",
        accessToken = "tok_xyz",
        timestamp = "1700000000000",
        nonce = "nonce-1234",
        stringToSign = stringToSign,
        clientSecret = "secret_key",
      )
    assertEquals(64, signature.length)
    assertEquals(signature.uppercase(), signature)
    assertTrue(signature.all { it in '0'..'9' || it in 'A'..'F' })

    // Verify token request omits access_token header while API request includes it
    val authContext =
      com.example.data.remote.TuyaAuthContext().apply {
        clientId = "cid_abc"
        clientSecret = "secret_key"
        accessToken = "tok_xyz"
        tokenExpiresAtMillis = System.currentTimeMillis() + 600_000L
      }
    val interceptor =
      com.example.data.remote.TuyaSignInterceptor(
        authContext = authContext,
        timestampProvider = { "1700000000000" },
        nonceProvider = { "nonce-1234" },
      )

    var tokenHeaders: okhttp3.Headers? = null
    val tokenChain =
      object : Interceptor.Chain {
        override fun request(): Request =
          Request.Builder().url("https://openapi.tuyaus.com/v1.0/token?grant_type=1").get().build()

        override fun proceed(request: Request): Response {
          tokenHeaders = request.headers
          return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("{}".toResponseBody(null))
            .build()
        }

        override fun connection(): okhttp3.Connection? = null
        override fun call(): okhttp3.Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 1000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun readTimeoutMillis(): Int = 1000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun writeTimeoutMillis(): Int = 1000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
      }
    interceptor.intercept(tokenChain)
    assertNull(tokenHeaders?.get("access_token"))
    assertEquals("HMAC-SHA256", tokenHeaders?.get("sign_method"))
    assertEquals("cid_abc", tokenHeaders?.get("client_id"))

    var apiHeaders: okhttp3.Headers? = null
    val apiChain =
      object : Interceptor.Chain {
        override fun request(): Request = Request.Builder().url(unsortedUrl).get().build()

        override fun proceed(request: Request): Response {
          apiHeaders = request.headers
          return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body("{}".toResponseBody(null))
            .build()
        }

        override fun connection(): okhttp3.Connection? = null
        override fun call(): okhttp3.Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 1000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit) = this
        override fun readTimeoutMillis(): Int = 1000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit) = this
        override fun writeTimeoutMillis(): Int = 1000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit) = this
      }
    interceptor.intercept(apiChain)
    assertEquals("tok_xyz", apiHeaders?.get("access_token"))
    assertEquals(signature, apiHeaders?.get("sign"))
  }

  @Test
  fun tuya_shadow_properties_scales_realtime_metrics_correctly() {
    val gson = NetworkClients.createApiGson()
    val json =
      """
      {
        "success": true,
        "result": {
          "properties": [
            {"code": "total_power", "value": -12550},
            {"code": "power_a", "value": -6000},
            {"code": "power_b", "value": -6550},
            {"code": "voltage_a", "value": 2205},
            {"code": "current_a", "value": 2720},
            {"code": "current_b", "value": 2970},
            {"code": "forward_energy_total", "value": 123456},
            {"code": "reverse_energy_total", "value": 654321}
          ]
        }
      }
      """.trimIndent()
    val resp = gson.fromJson(json, com.example.data.remote.TuyaShadowPropertiesResponse::class.java)
    val metrics = resp.extractRealtimeMetrics(updatedAtMillis = 999L)!!
    assertEquals(-1255.0, metrics.totalPowerWatts, 0.001)
    assertEquals(-600.0, metrics.phaseAPowerWatts, 0.001)
    assertEquals(-655.0, metrics.phaseBPowerWatts, 0.001)
    assertEquals(220.5, metrics.voltageVolts, 0.001)
    assertEquals(2.72, metrics.phaseACurrentAmps, 0.001)
    assertEquals(2.97, metrics.phaseBCurrentAmps, 0.001)
    assertEquals(1234.56, metrics.forwardEnergyTotalKwh, 0.001)
    assertEquals(6543.21, metrics.reverseEnergyTotalKwh, 0.001)
    assertEquals(999L, metrics.updatedAtMillis)
  }

  @Test
  fun tuya_day_windows_and_daily_totals_compute_import_and_export_deltas() {
    val saoPaulo = java.time.ZoneId.of("America/Sao_Paulo")
    val nowMs = java.time.LocalDateTime.of(2026, 12, 19, 14, 30).atZone(saoPaulo).toInstant().toEpochMilli()

    val pastWindows =
      com.example.data.remote.TuyaDataUtils.buildDayWindows(
        dateIso = "2026-12-18",
        nowMillis = nowMs,
      )
    val expectedPastStart =
      java.time.LocalDateTime.of(2026, 12, 18, 0, 0, 0).atZone(saoPaulo).toInstant().toEpochMilli()
    val expectedPastStartEnd =
      java.time.LocalDateTime.of(2026, 12, 18, 1, 0, 0).atZone(saoPaulo).toInstant().toEpochMilli()
    val expectedPastEndFrom =
      java.time.LocalDateTime.of(2026, 12, 18, 22, 30, 0).atZone(saoPaulo).toInstant().toEpochMilli()
    assertEquals(expectedPastStart, pastWindows.startWindowFromMs)
    assertEquals(expectedPastStartEnd, pastWindows.startWindowToMs)
    assertEquals(expectedPastEndFrom, pastWindows.endWindowFromMs)
    assertTrue(pastWindows.endWindowToMs > expectedPastEndFrom)

    val todayWindows =
      com.example.data.remote.TuyaDataUtils.buildDayWindows(
        dateIso = "2026-12-19",
        nowMillis = nowMs,
      )
    assertEquals(nowMs, todayWindows.endWindowToMs)
    assertEquals(nowMs - 3_600_000L, todayWindows.endWindowFromMs)

    val gson = NetworkClients.createApiGson()
    val startJson =
      """
      {
        "success": true,
        "result": {
          "logs": [
            {"code": "forward_energy_total", "value": "10000"},
            {"code": "forward_energy_total", "value": 9950},
            {"code": "reverse_energy_total", "value": 50000}
          ]
        }
      }
      """.trimIndent()
    val endJson =
      """
      {
        "success": true,
        "result": {
          "logs": [
            {"code": "forward_energy_total", "value": 11250},
            {"code": "reverse_energy_total", "value": 52480}
          ]
        }
      }
      """.trimIndent()
    val startResp = gson.fromJson(startJson, com.example.data.remote.TuyaReportLogsResponse::class.java)
    val endResp = gson.fromJson(endJson, com.example.data.remote.TuyaReportLogsResponse::class.java)
    val totals =
      com.example.data.remote.TuyaDataUtils.computeDailyTotals(
        dateIso = "2026-12-18",
        startLogs = startResp,
        endLogs = endResp,
      )!!
    assertEquals(13.0, totals.importKwh, 0.001)
    assertEquals(24.8, totals.exportKwh, 0.001)
  }

  @Test
  fun dashboard_house_consumption_uses_cumulative_energy_balance_and_matching_days() {
    val todayIso =
      java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
    val state =
      com.example.ui.SolarDashboardUiState(
        totalEnergyTodayKwh = 20.0,
        solarMonthTotalKwh = 300.0,
        tuya =
          com.example.ui.TuyaMeterSnapshot(
            importTodayKwh = 5.0,
            exportTodayKwh = 8.0,
            importMonthKwh = 10.0,
            exportMonthKwh = 14.0,
          ),
        dailyPeriods =
          listOf(
            com.example.data.local.EnergyPeriodEntity(
              periodKey = "DAY:$todayIso",
              granularity = com.example.data.local.PeriodGranularity.DAY.storageKey,
              dateIso = todayIso,
              hoymilesKwh = 10.0,
              hyxiKwh = 10.0,
              totalKwh = 20.0,
              hoymilesAvailable = true,
              hyxiAvailable = true,
              updatedAtMillis = 1L,
              tuyaImportKwh = 5.0,
              tuyaExportKwh = 8.0,
              tuyaAvailable = true,
            ),
          ),
      )

    assertEquals(17.0, state.houseConsumptionTodayKwh, 0.001)
    assertEquals(60, state.selfConsumptionTodayPct)
    // Uses matched days only instead of mixing 300 kWh full-month solar with 1-day Tuya logs
    assertEquals(1, state.houseConsumptionMonthDayCount)
    assertEquals(17.0, state.houseConsumptionMonthKwh, 0.001)
    assertEquals(60, state.selfConsumptionMonthPct)
  }

  @Test
  fun tuya_separate_code_daily_totals_and_shadow_fallback() {
    val gson = NetworkClients.createApiGson()
    val startForward =
      gson.fromJson(
        """{"success":true,"result":{"logs":[{"code":"forward_energy_total","value":20000}]}}""",
        com.example.data.remote.TuyaReportLogsResponse::class.java,
      )
    val endForwardEmpty =
      gson.fromJson(
        """{"success":true,"result":{"logs":[]}}""",
        com.example.data.remote.TuyaReportLogsResponse::class.java,
      )
    val startReverse =
      gson.fromJson(
        """{"success":true,"result":{"logs":[{"code":"reverse_energy_total","value":80000}]}}""",
        com.example.data.remote.TuyaReportLogsResponse::class.java,
      )
    val endReverse =
      gson.fromJson(
        """{"success":true,"result":{"logs":[{"code":"reverse_energy_total","value":81550}]}}""",
        com.example.data.remote.TuyaReportLogsResponse::class.java,
      )

    val totals =
      com.example.data.remote.TuyaDataUtils.computeDailyTotalsFromSeparateLogs(
        dateIso = "2026-12-19",
        startForwardLogs = startForward,
        endForwardLogs = endForwardEmpty,
        startReverseLogs = startReverse,
        endReverseLogs = endReverse,
        fallbackEndForwardRaw = 20875.0,
        fallbackEndReverseRaw = 81600.0,
      )!!

    assertEquals(8.75, totals.importKwh, 0.001)
    assertEquals(16.0, totals.exportKwh, 0.001)

    val saoPaulo = java.time.ZoneId.of("America/Sao_Paulo")
    val nowMs =
      java.time.LocalDateTime.of(2026, 12, 19, 14, 0, 0).atZone(saoPaulo).toInstant().toEpochMilli()
    val windows =
      com.example.data.remote.TuyaDataUtils.buildDayWindows(
        dateIso = "2026-12-19",
        nowMillis = nowMs,
      )
    val expectedFallbackEnd =
      java.time.LocalDateTime.of(2026, 12, 19, 6, 0, 0).atZone(saoPaulo).toInstant().toEpochMilli()
    assertEquals(expectedFallbackEnd, windows.fallbackStartWindowToMs)
  }
}

