package com.example.data.remote

import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

object HyxiCrypto {
  const val AES_KEY = "aKfILZY8ZN5fTy3dJpKbeE9LqzXYVNPJ"
  private const val AES_TRANSFORMATION = "AES/ECB/PKCS5Padding"
  private const val RSA_TRANSFORMATION = "RSA/ECB/PKCS1Padding"
  private const val NONCE_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
  private val secureRandom = SecureRandom()

  fun aesEncryptBase64(plainText: String): String {
    val cipher = Cipher.getInstance(AES_TRANSFORMATION)
    val keySpec = SecretKeySpec(AES_KEY.toByteArray(StandardCharsets.UTF_8), "AES")
    cipher.init(Cipher.ENCRYPT_MODE, keySpec)
    val encryptedBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
    return CryptoUtils.encodeBase64NoWrap(encryptedBytes)
  }

  fun aesDecrypt(base64Cipher: String): String {
    val cipher = Cipher.getInstance(AES_TRANSFORMATION)
    val keySpec = SecretKeySpec(AES_KEY.toByteArray(StandardCharsets.UTF_8), "AES")
    cipher.init(Cipher.DECRYPT_MODE, keySpec)
    val cipherBytes = CryptoUtils.decodeBase64(base64Cipher)
    val decryptedBytes = cipher.doFinal(cipherBytes)
    return String(decryptedBytes, StandardCharsets.UTF_8)
  }

  fun generateSignKey(rsaPublicKeyBase64: String): String {
    val normalizedKey =
      rsaPublicKeyBase64
        .replace("-----BEGIN PUBLIC KEY-----", "")
        .replace("-----END PUBLIC KEY-----", "")
        .filterNot { it.isWhitespace() }
    val keyBytes = CryptoUtils.decodeBase64(normalizedKey)
    val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(keyBytes))
    val cipher = Cipher.getInstance(RSA_TRANSFORMATION)
    cipher.init(Cipher.ENCRYPT_MODE, publicKey)
    val encryptedBytes = cipher.doFinal(AES_KEY.toByteArray(StandardCharsets.UTF_8))
    return CryptoUtils.encodeBase64NoWrap(encryptedBytes)
  }

  fun hmacHex(data: String, key: String, algo: String = "HmacSHA256"): String {
    val mac = Mac.getInstance(algo)
    val keySpec = SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), algo)
    mac.init(keySpec)
    val macBytes = mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
    return CryptoUtils.bytesToHexLower(macBytes)
  }

  fun hmacSha512Base64(data: String, key: String = AES_KEY): String {
    val mac = Mac.getInstance("HmacSHA512")
    val keySpec = SecretKeySpec(key.toByteArray(StandardCharsets.UTF_8), "HmacSHA512")
    mac.init(keySpec)
    val macBytes = mac.doFinal(data.toByteArray(StandardCharsets.UTF_8))
    return CryptoUtils.encodeBase64NoWrap(macBytes)
  }

  fun sha256Hex(data: String): String {
    val digest =
      MessageDigest.getInstance("SHA-256").digest(data.toByteArray(StandardCharsets.UTF_8))
    return CryptoUtils.bytesToHexLower(digest)
  }

  fun sha512Hex(data: String): String {
    val digest =
      MessageDigest.getInstance("SHA-512").digest(data.toByteArray(StandardCharsets.UTF_8))
    return CryptoUtils.bytesToHexLower(digest)
  }

  fun generateNonce(length: Int = 16): String {
    val out = CharArray(length)
    for (i in 0 until length) {
      out[i] = NONCE_CHARS[secureRandom.nextInt(NONCE_CHARS.length)]
    }
    return String(out)
  }

  fun buildQueryPlantSign(
    rsaPublicKey: String,
    timestamp: String,
    nonce: String,
    path: String = "/hyx-plant/plant/v6/queryPlant",
    method: String = "GET",
  ): String {
    val emptyBodyHash = sha512Hex("")
    val stringToSign = "$path\n${method.uppercase()}\n$emptyBodyHash\n"
    val rawSign = "$rsaPublicKey$timestamp$nonce$stringToSign"
    return hmacSha512Base64(rawSign, key = AES_KEY)
  }

  fun buildPostSign(
    rsaPublicKey: String,
    timestamp: String,
    nonce: String,
    path: String,
    jsonBody: String,
  ): String {
    val bodyHash = sha512Hex(jsonBody)
    val stringToSign = "$path\nPOST\n$bodyHash\n"
    val rawSign = "$rsaPublicKey$timestamp$nonce$stringToSign"
    return hmacSha512Base64(rawSign, key = AES_KEY)
  }
}
