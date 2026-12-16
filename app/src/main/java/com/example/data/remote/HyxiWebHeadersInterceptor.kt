package com.example.data.remote

import java.util.concurrent.ConcurrentHashMap
import okhttp3.Interceptor
import okhttp3.Response

class HyxiWebAuthContext {
  @Volatile var credentialIdentity: String = ""
  @Volatile var rsaPublicKey: String = ""
  @Volatile var signKey: String = ""
  @Volatile var accessToken: String = ""
  @Volatile var tokenExpiresAtMillis: Long = 0L
  @Volatile var lastPathCalled: String? = null
  @Volatile var lastLoginKeys: List<String> = emptyList()
  @Volatile var lastRawTokenType: String? = null
  @Volatile var lastCookieNames: List<String> = emptyList()
  @Volatile var lastPlantId: String? = null
  @Volatile var lastQueryPlantHost: String? = null

  private val hostKeys = ConcurrentHashMap<String, Pair<String, String>>()

  fun setHostKey(host: String, rsaPublicKey: String, signKey: String, isPrimaryLoginHost: Boolean = false) {
    val cleanHost = host.trim().lowercase()
    if (cleanHost.isNotBlank() && rsaPublicKey.isNotBlank() && signKey.isNotBlank()) {
      hostKeys[cleanHost] = rsaPublicKey to signKey
    }
    if (isPrimaryLoginHost || cleanHost == "www.hyxicloud.com") {
      this.rsaPublicKey = rsaPublicKey
      this.signKey = signKey
    }
  }

  fun getHostKey(host: String): Pair<String, String>? {
    val cleanHost = host.trim().lowercase()
    val specific = hostKeys[cleanHost]
    if (specific != null) return specific
    if (cleanHost.isEmpty() || cleanHost == "www.hyxicloud.com") {
      if (rsaPublicKey.isNotBlank() && signKey.isNotBlank()) {
        return rsaPublicKey to signKey
      }
    }
    return null
  }

  fun hasValidPublicKey(host: String? = null): Boolean {
    return if (host != null) {
      val cleanHost = host.trim().lowercase()
      hostKeys[cleanHost] != null || (cleanHost == "www.hyxicloud.com" && rsaPublicKey.isNotBlank() && signKey.isNotBlank())
    } else {
      rsaPublicKey.isNotBlank() && signKey.isNotBlank()
    }
  }

  fun hasValidToken(nowMillis: Long = System.currentTimeMillis()): Boolean {
    return accessToken.isNotBlank() && hasValidPublicKey() && nowMillis < tokenExpiresAtMillis
  }

  fun updateCredentials(username: String, nodeCode: String, baseUrl: String) {
    val identity = "${username.trim()}|${nodeCode.trim()}|${baseUrl.trim()}"
    if (this.credentialIdentity != identity) {
      this.credentialIdentity = identity
      this.lastPlantId = null
      clearToken()
    }
  }

  fun clearPublicKey(host: String? = null) {
    if (host == null) {
      hostKeys.clear()
      rsaPublicKey = ""
      signKey = ""
    } else {
      val cleanHost = host.trim().lowercase()
      hostKeys.remove(cleanHost)
      if (cleanHost == "www.hyxicloud.com") {
        rsaPublicKey = ""
        signKey = ""
      }
    }
  }

  fun clearToken() {
    accessToken = ""
    tokenExpiresAtMillis = 0L
  }
}

class HyxiWebHeadersInterceptor(private val authContext: HyxiWebAuthContext) : Interceptor {
  override fun intercept(chain: Interceptor.Chain): Response {
    val originalRequest = chain.request()
    val url = originalRequest.url
    val host = url.host
    val path = url.encodedPath
    authContext.lastPathCalled = "${url.host}$path"

    val defaultPort = if (url.isHttps) 443 else 80
    val origin =
      if (host.endsWith("hyxicloud.com", ignoreCase = true)) {
        "https://www.hyxicloud.com"
      } else if (url.port == defaultPort) {
        "${url.scheme}://${url.host}"
      } else {
        "${url.scheme}://${url.host}:${url.port}"
      }

    val isPublicKeyEndpoint = path.endsWith(GET_PUBLIC_KEY_PATH)
    val isUnauthenticatedAuthEndpoint =
      isPublicKeyEndpoint || path.endsWith(GET_SALT_PATH) || path.endsWith(PWD_LOGIN_PATH)

    val hostKeyPair = authContext.getHostKey(host)

    val builder =
      originalRequest
        .newBuilder()
        .header("Content-Type", "application/json;charset=UTF-8")
        .header("Accept", "application/json, text/plain, */*")
        .header("clientType", "3")
        .header("dealerclient", "1")
        .header("Language", "pt")
        .header("Origin", origin)
        .header("Referer", "$origin/")
        .header(
          "User-Agent",
          "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
        )

    if (isUnauthenticatedAuthEndpoint) {
      builder.header("not_authorization", "true")
      if (!isPublicKeyEndpoint && hostKeyPair != null) {
        builder.header("Access-Key", hostKeyPair.first)
        builder.header("Sign-Key", hostKeyPair.second)
      }
    } else {
      val rawToken =
        authContext.accessToken
          .trim()
          .removePrefix("Bearer ")
          .removePrefix("bearer ")
          .trim()
      if (rawToken.isNotBlank()) {
        builder.header("Authorization", rawToken)
      }
      builder
        .header("dealer", "HYX00001")
        .header("accountType", "0")

      if (hostKeyPair != null) {
        val rsaKey = hostKeyPair.first
        val signKey = hostKeyPair.second
        val timestamp = System.currentTimeMillis().toString()
        val nonce = HyxiCrypto.generateNonce(16)
        val signPath =
          path.removePrefix("/gfnbqgateway").let { trimmed ->
            if (trimmed.startsWith("/")) trimmed else "/$trimmed"
          }
        val sign =
          HyxiCrypto.buildQueryPlantSign(
            rsaPublicKey = rsaKey,
            timestamp = timestamp,
            nonce = nonce,
            path = signPath,
            method = originalRequest.method.uppercase(),
          )
        builder
          .header("Access-Key", rsaKey)
          .header("Sign-Key", signKey)
          .header("Timestamp", timestamp)
          .header("Nonce", nonce)
          .header("Sign-Headers", "")
          .header("Sign", sign)
      }
    }

    return chain.proceed(builder.build())
  }

  companion object {
    const val GET_PUBLIC_KEY_PATH = "hyx-user/sign/v1/getPublicKey"
    const val GET_SALT_PATH = "hyx-user/auth/v1/login/getSalt"
    const val PWD_LOGIN_PATH = "hyx-user/auth/v1/pwdLogin"
  }
}
