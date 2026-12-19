package com.example.data.remote

import java.nio.charset.StandardCharsets
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

class TuyaAuthContext {
  @Volatile var clientId: String = ""
  @Volatile var clientSecret: String = ""
  @Volatile var accessToken: String = ""
  @Volatile var tokenExpiresAtMillis: Long = 0L

  fun updateCredentials(clientId: String, clientSecret: String) {
    val cleanId = clientId.trim()
    val cleanSecret = clientSecret.trim()
    if (cleanId != this.clientId || cleanSecret != this.clientSecret) {
      this.clientId = cleanId
      this.clientSecret = cleanSecret
      this.accessToken = ""
      this.tokenExpiresAtMillis = 0L
    }
  }

  fun hasValidToken(nowMillis: Long = System.currentTimeMillis()): Boolean {
    return accessToken.isNotBlank() && nowMillis < (tokenExpiresAtMillis - 60_000L)
  }

  fun clearToken() {
    accessToken = ""
    tokenExpiresAtMillis = 0L
  }
}

class TuyaSignInterceptor(
  private val authContext: TuyaAuthContext,
  private val timestampProvider: () -> String = { System.currentTimeMillis().toString() },
  private val nonceProvider: () -> String = { UUID.randomUUID().toString() },
) : Interceptor {

  override fun intercept(chain: Interceptor.Chain): Response {
    val original = chain.request()
    val clientId = authContext.clientId
    val clientSecret = authContext.clientSecret
    val isTokenRequest = original.url.encodedPath.endsWith("/token")
    val token = if (isTokenRequest) "" else authContext.accessToken

    val t = timestampProvider()
    val nonce = nonceProvider()
    val sortedRelativeUrl = buildSortedRelativeUrl(original.url)
    val stringToSign =
      buildStringToSign(
        method = original.method.uppercase(),
        sortedRelativeUrl = sortedRelativeUrl,
      )
    val sign =
      computeSignature(
        clientId = clientId,
        accessToken = token,
        timestamp = t,
        nonce = nonce,
        stringToSign = stringToSign,
        clientSecret = clientSecret,
      )

    val builder =
      original.newBuilder()
        .header("client_id", clientId)
        .header("sign", sign)
        .header("t", t)
        .header("sign_method", "HMAC-SHA256")
        .header("nonce", nonce)

    if (!isTokenRequest && token.isNotBlank()) {
      builder.header("access_token", token)
    }

    return chain.proceed(builder.build())
  }

  companion object {
    const val EMPTY_BODY_SHA256 =
      "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"

    fun buildSortedRelativeUrl(url: HttpUrl): String {
      val path = url.encodedPath
      val paramNames = url.queryParameterNames.toList().sorted()
      if (paramNames.isEmpty()) return path
      val sortedQuery =
        paramNames.flatMap { name ->
          val values = url.queryParameterValues(name)
          if (values.isEmpty()) listOf(name)
          else values.map { v -> if (v != null) "$name=$v" else name }
        }.joinToString("&")
      return "$path?$sortedQuery"
    }

    fun buildStringToSign(method: String, sortedRelativeUrl: String): String {
      return "$method\n$EMPTY_BODY_SHA256\n\n$sortedRelativeUrl"
    }

    fun computeSignature(
      clientId: String,
      accessToken: String,
      timestamp: String,
      nonce: String,
      stringToSign: String,
      clientSecret: String,
    ): String {
      val payload = "$clientId$accessToken$timestamp$nonce$stringToSign"
      val mac = Mac.getInstance("HmacSHA256")
      val keySpec = SecretKeySpec(clientSecret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256")
      mac.init(keySpec)
      val digest = mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
      return CryptoUtils.bytesToHexLower(digest).uppercase()
    }
  }
}
