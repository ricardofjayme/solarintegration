package com.example.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
import com.example.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CachedHyxiSession(
  val accessToken: String,
  val expiresAtMillis: Long,
  val rsaPublicKey: String,
  val signKey: String,
  val tokenType: String = "Bearer",
)

interface CredentialsStore {
  val credentialsFlow: StateFlow<SolarCredentials>

  fun getCredentials(): SolarCredentials

  fun saveCredentials(credentials: SolarCredentials)

  fun hasBuildConfigSecrets(): Boolean

  fun resetToBuildConfigSecrets(): SolarCredentials

  fun getLastHistoryBackfillMillis(): Long

  fun setLastHistoryBackfillMillis(millis: Long)

  fun isInitialBackfill2022Completed(): Boolean

  fun setInitialBackfill2022Completed(completed: Boolean)

  fun getCachedHyxiSession(
    username: String,
    nodeCode: String,
    baseUrl: String,
    nowMillis: Long,
  ): CachedHyxiSession?

  fun saveCachedHyxiSession(
    username: String,
    nodeCode: String,
    baseUrl: String,
    session: CachedHyxiSession,
  )

  fun clearCachedHyxiToken()

  fun getHyxiCooldownUntilMillis(): Long

  fun setHyxiCooldownUntilMillis(untilMillis: Long)

  val insightsDateRangeFlow: StateFlow<InsightsDateRange>

  fun getInsightsDateRange(): InsightsDateRange

  fun saveInsightsDateRange(range: InsightsDateRange)
}

class EncryptedCredentialsStorage(context: Context) : CredentialsStore {
  private val sharedPreferences: SharedPreferences = createEncryptedPrefs(context.applicationContext)

  private val _credentialsFlow = MutableStateFlow(readFromPrefsWithSecretFallback())
  override val credentialsFlow: StateFlow<SolarCredentials> = _credentialsFlow.asStateFlow()

  private val _insightsDateRangeFlow = MutableStateFlow(readInsightsDateRangeFromPrefs())
  override val insightsDateRangeFlow: StateFlow<InsightsDateRange> = _insightsDateRangeFlow.asStateFlow()

  override fun getCredentials(): SolarCredentials = _credentialsFlow.value

  override fun getInsightsDateRange(): InsightsDateRange = _insightsDateRangeFlow.value

  override fun saveInsightsDateRange(range: InsightsDateRange) {
    val startClean = sanitizeIsoDate(range.startDateIso)
    val endClean = sanitizeIsoDate(range.endDateIso)
    val sanitized =
      InsightsDateRange(
        startDateIso = startClean,
        endDateIso = if (range.useTodayAsEnd) null else endClean,
        useTodayAsEnd = range.useTodayAsEnd || endClean == null,
      )
    sharedPreferences
      .edit()
      .putString(KEY_INSIGHTS_START_DATE, sanitized.startDateIso ?: "")
      .putString(KEY_INSIGHTS_END_DATE, sanitized.endDateIso ?: "")
      .putBoolean(KEY_INSIGHTS_USE_TODAY_END, sanitized.useTodayAsEnd)
      .apply()
    _insightsDateRangeFlow.value = sanitized
  }

  override fun saveCredentials(credentials: SolarCredentials) {
    val sanitized =
      credentials.copy(
        hyxiBaseUrl = normalizeBaseUrl(credentials.hyxiBaseUrl),
        hyxiUsername = credentials.hyxiUsername.trim(),
        hyxiPassword = credentials.hyxiPassword,
        hyxiNodeCode = normalizeNodeCode(credentials.hyxiNodeCode),
        hoymilesUsername = credentials.hoymilesUsername.trim(),
        hoymilesPassword = credentials.hoymilesPassword,
        hoymilesStationId = credentials.hoymilesStationId.trim(),
      )
    sharedPreferences
      .edit()
      .putString(KEY_HYXI_BASE_URL, sanitized.hyxiBaseUrl)
      .putString(KEY_HYXI_USERNAME, sanitized.hyxiUsername)
      .putString(KEY_HYXI_PASSWORD, sanitized.hyxiPassword)
      .putString(KEY_HYXI_NODE_CODE, sanitized.hyxiNodeCode)
      .putString(KEY_HOYMILES_USER, sanitized.hoymilesUsername)
      .putString(KEY_HOYMILES_PASS, sanitized.hoymilesPassword)
      .putString(KEY_HOYMILES_SID, sanitized.hoymilesStationId)
      .apply()
    _credentialsFlow.value = sanitized
  }

  override fun hasBuildConfigSecrets(): Boolean {
    return listOf(
        BuildConfig.HOYMILES_USER,
        BuildConfig.HOYMILES_PASS,
        BuildConfig.HOYMILES_SID,
        BuildConfig.HYXI_USERNAME,
        BuildConfig.HYXI_PASSWORD,
      )
      .any { validSecretOrEmpty(it).isNotEmpty() }
  }

  override fun resetToBuildConfigSecrets(): SolarCredentials {
    val fromSecrets = readBuildConfigSecrets()
    saveCredentials(fromSecrets)
    return fromSecrets
  }

  override fun getLastHistoryBackfillMillis(): Long {
    return sharedPreferences.getLong(KEY_LAST_HISTORY_BACKFILL_MILLIS, 0L)
  }

  override fun setLastHistoryBackfillMillis(millis: Long) {
    sharedPreferences.edit().putLong(KEY_LAST_HISTORY_BACKFILL_MILLIS, millis).apply()
  }

  override fun isInitialBackfill2022Completed(): Boolean {
    return sharedPreferences.getBoolean(KEY_INITIAL_BACKFILL_2022_COMPLETED, false)
  }

  override fun setInitialBackfill2022Completed(completed: Boolean) {
    sharedPreferences.edit().putBoolean(KEY_INITIAL_BACKFILL_2022_COMPLETED, completed).apply()
  }

  override fun getCachedHyxiSession(
    username: String,
    nodeCode: String,
    baseUrl: String,
    nowMillis: Long,
  ): CachedHyxiSession? {
    val cacheIdentity = buildTokenCacheIdentity(username, nodeCode, baseUrl)
    val storedIdentity = sharedPreferences.getString(KEY_HYXI_CACHED_TOKEN_IDENTITY, "").orEmpty()
    val cachedToken = sharedPreferences.getString(KEY_HYXI_ACCESS_TOKEN, "").orEmpty()
    val expiresAt = sharedPreferences.getLong(KEY_HYXI_TOKEN_EXPIRES_AT, 0L)
    val rsaPublicKey = sharedPreferences.getString(KEY_HYXI_RSA_PUBLIC_KEY, "").orEmpty()
    val signKey = sharedPreferences.getString(KEY_HYXI_SIGN_KEY, "").orEmpty()
    val tokenType = sharedPreferences.getString(KEY_HYXI_TOKEN_TYPE, null) ?: "Bearer"
    if (
      storedIdentity.isBlank() ||
        storedIdentity != cacheIdentity ||
        cachedToken.isBlank() ||
        rsaPublicKey.isBlank() ||
        signKey.isBlank()
    ) {
      return null
    }
    if (nowMillis >= expiresAt) return null
    return CachedHyxiSession(
      accessToken = cachedToken,
      expiresAtMillis = expiresAt,
      rsaPublicKey = rsaPublicKey,
      signKey = signKey,
      tokenType = tokenType,
    )
  }

  override fun saveCachedHyxiSession(
    username: String,
    nodeCode: String,
    baseUrl: String,
    session: CachedHyxiSession,
  ) {
    val cacheIdentity = buildTokenCacheIdentity(username, nodeCode, baseUrl)
    sharedPreferences
      .edit()
      .putString(KEY_HYXI_CACHED_TOKEN_IDENTITY, cacheIdentity)
      .putString(KEY_HYXI_ACCESS_TOKEN, session.accessToken)
      .putLong(KEY_HYXI_TOKEN_EXPIRES_AT, session.expiresAtMillis)
      .putString(KEY_HYXI_RSA_PUBLIC_KEY, session.rsaPublicKey)
      .putString(KEY_HYXI_SIGN_KEY, session.signKey)
      .putString(KEY_HYXI_TOKEN_TYPE, session.tokenType)
      .apply()
  }

  override fun clearCachedHyxiToken() {
    sharedPreferences
      .edit()
      .remove(KEY_HYXI_CACHED_TOKEN_IDENTITY)
      .remove(KEY_HYXI_ACCESS_TOKEN)
      .remove(KEY_HYXI_TOKEN_EXPIRES_AT)
      .remove(KEY_HYXI_RSA_PUBLIC_KEY)
      .remove(KEY_HYXI_SIGN_KEY)
      .remove(KEY_HYXI_TOKEN_TYPE)
      .apply()
  }

  override fun getHyxiCooldownUntilMillis(): Long {
    return sharedPreferences.getLong(KEY_HYXI_COOLDOWN_UNTIL, 0L)
  }

  override fun setHyxiCooldownUntilMillis(untilMillis: Long) {
    sharedPreferences.edit().putLong(KEY_HYXI_COOLDOWN_UNTIL, untilMillis).apply()
  }

  private fun readFromPrefsWithSecretFallback(): SolarCredentials {
    val secrets = readBuildConfigSecrets()
    val storedBaseUrl = sharedPreferences.getString(KEY_HYXI_BASE_URL, "").orEmpty()
    val storedUsername = sharedPreferences.getString(KEY_HYXI_USERNAME, "").orEmpty()
    val storedPassword = sharedPreferences.getString(KEY_HYXI_PASSWORD, "").orEmpty()
    val storedNodeCode = sharedPreferences.getString(KEY_HYXI_NODE_CODE, "").orEmpty()
    val storedHoyUser = sharedPreferences.getString(KEY_HOYMILES_USER, "").orEmpty()
    val storedHoyPass = sharedPreferences.getString(KEY_HOYMILES_PASS, "").orEmpty()
    val storedHoySid = sharedPreferences.getString(KEY_HOYMILES_SID, "").orEmpty()

    return SolarCredentials(
      hyxiBaseUrl = normalizeBaseUrl(storedBaseUrl.ifBlank { secrets.hyxiBaseUrl }),
      hyxiUsername = storedUsername.ifBlank { secrets.hyxiUsername },
      hyxiPassword = storedPassword.ifEmpty { secrets.hyxiPassword },
      hyxiNodeCode = normalizeNodeCode(storedNodeCode.ifBlank { secrets.hyxiNodeCode }),
      hoymilesUsername = storedHoyUser.ifBlank { secrets.hoymilesUsername },
      hoymilesPassword = storedHoyPass.ifEmpty { secrets.hoymilesPassword },
      hoymilesStationId = storedHoySid.ifBlank { secrets.hoymilesStationId },
    )
  }

  private fun readBuildConfigSecrets(): SolarCredentials {
    return SolarCredentials(
      hyxiBaseUrl = normalizeBaseUrl(validSecretOrEmpty(BuildConfig.HYXI_BASE_URL)),
      hyxiUsername = validSecretOrEmpty(BuildConfig.HYXI_USERNAME).trim(),
      hyxiPassword = validSecretOrEmpty(BuildConfig.HYXI_PASSWORD),
      hyxiNodeCode = normalizeNodeCode(validSecretOrEmpty(BuildConfig.HYXI_NODE_CODE)),
      hoymilesUsername = validSecretOrEmpty(BuildConfig.HOYMILES_USER).trim(),
      hoymilesPassword = validSecretOrEmpty(BuildConfig.HOYMILES_PASS),
      hoymilesStationId = validSecretOrEmpty(BuildConfig.HOYMILES_SID).trim(),
    )
  }

  private fun readInsightsDateRangeFromPrefs(): InsightsDateRange {
    val startIso = sanitizeIsoDate(sharedPreferences.getString(KEY_INSIGHTS_START_DATE, ""))
    val endIso = sanitizeIsoDate(sharedPreferences.getString(KEY_INSIGHTS_END_DATE, ""))
    val useTodayAsEnd = sharedPreferences.getBoolean(KEY_INSIGHTS_USE_TODAY_END, true)
    return InsightsDateRange(
      startDateIso = startIso,
      endDateIso = if (useTodayAsEnd) null else endIso,
      useTodayAsEnd = useTodayAsEnd || endIso == null,
    )
  }

  companion object {
    private const val PREFS_FILE_NAME = "solar_sync_encrypted_prefs"
    private const val KEY_HYXI_BASE_URL = "hyxi_web_base_url"
    private const val KEY_HYXI_USERNAME = "hyxi_web_username"
    private const val KEY_HYXI_PASSWORD = "hyxi_web_password"
    private const val KEY_HYXI_NODE_CODE = "hyxi_web_node_code"
    private const val KEY_HOYMILES_USER = "hoymiles_username"
    private const val KEY_HOYMILES_PASS = "hoymiles_password"
    private const val KEY_HOYMILES_SID = "hoymiles_station_id"
    private const val KEY_LAST_HISTORY_BACKFILL_MILLIS = "last_history_backfill_millis"
    private const val KEY_INITIAL_BACKFILL_2022_COMPLETED = "initial_backfill_2022_completed"
    private const val KEY_HYXI_ACCESS_TOKEN = "hyxi_access_token"
    private const val KEY_HYXI_TOKEN_EXPIRES_AT = "hyxi_token_expires_at"
    private const val KEY_HYXI_RSA_PUBLIC_KEY = "hyxi_rsa_public_key"
    private const val KEY_HYXI_SIGN_KEY = "hyxi_sign_key"
    private const val KEY_HYXI_TOKEN_TYPE = "hyxi_token_type"
    private const val KEY_HYXI_CACHED_TOKEN_IDENTITY = "hyxi_web_cached_token_identity"
    private const val KEY_HYXI_COOLDOWN_UNTIL = "hyxi_cooldown_until"
    private const val KEY_INSIGHTS_START_DATE = "insights_start_date_iso"
    private const val KEY_INSIGHTS_END_DATE = "insights_end_date_iso"
    private const val KEY_INSIGHTS_USE_TODAY_END = "insights_use_today_end"

    private val ISO_DATE_REGEX = Regex("""^\d{4}-\d{2}-\d{2}$""")

    private fun sanitizeIsoDate(raw: String?): String? {
      val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
      return trimmed.takeIf { ISO_DATE_REGEX.matches(it) }
    }

    private fun buildTokenCacheIdentity(
      username: String,
      nodeCode: String,
      baseUrl: String,
    ): String {
      return "${username.trim()}|${normalizeNodeCode(nodeCode)}|${normalizeBaseUrl(baseUrl)}"
    }

    private fun validSecretOrEmpty(raw: String?): String {
      val value = raw.orEmpty()
      if (value.isBlank() || value == "null" || value.startsWith("MY_")) return ""
      return value
    }

    fun normalizeBaseUrl(raw: String): String {
      val trimmed = raw.trim().ifEmpty { return SolarCredentials.DEFAULT_HYXI_BASE_URL }
      val withScheme =
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) trimmed
        else "https://$trimmed"
      val withoutTrailingSlash = withScheme.trimEnd('/')
      val canonicalHost =
        withoutTrailingSlash.replaceFirst(
          Regex("^https?://hyxicloud\\.com(?=/|$)", RegexOption.IGNORE_CASE),
          "https://www.hyxicloud.com",
        )
      return if (canonicalHost.endsWith("/gfnbqgateway", ignoreCase = true)) {
        canonicalHost.dropLast("gfnbqgateway".length) + "gfnbqgateway/"
      } else {
        "$canonicalHost/gfnbqgateway/"
      }
    }

    fun normalizeNodeCode(raw: String): String {
      return raw.trim().ifEmpty { SolarCredentials.DEFAULT_HYXI_NODE_CODE }
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
      val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
      return EncryptedSharedPreferences.create(
        PREFS_FILE_NAME,
        masterKeyAlias,
        context,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
      )
    }
  }
}
