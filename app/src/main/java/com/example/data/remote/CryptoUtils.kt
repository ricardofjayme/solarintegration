package com.example.data.remote

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.UUID

object CryptoUtils {
  fun md5HexLower(input: String): String {
    val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(StandardCharsets.UTF_8))
    return bytesToHexLower(digest)
  }

  fun sha256Base64(input: String): String {
    val digest =
      MessageDigest.getInstance("SHA-256").digest(input.toByteArray(StandardCharsets.UTF_8))
    return encodeBase64NoWrap(digest)
  }

  /**
   * Generates the Hoymiles S-Miles Cloud v3 `ch` field:
   * `<md5_hex_lower>.<sha256_base64_no_wrap>`
   */
  fun generateHoymilesCh(password: String): String {
    return "${md5HexLower(password)}.${sha256Base64(password)}"
  }

  fun generateHoymilesNonce(): String {
    return UUID.randomUUID().toString().replace("-", "")
  }

  fun bytesToHexLower(bytes: ByteArray): String {
    val hexChars = CharArray(bytes.size * 2)
    val hexArray = "0123456789abcdef".toCharArray()
    for (i in bytes.indices) {
      val v = bytes[i].toInt() and 0xFF
      hexChars[i * 2] = hexArray[v ushr 4]
      hexChars[i * 2 + 1] = hexArray[v and 0x0F]
    }
    return String(hexChars)
  }

  /**
   * Pure Kotlin RFC 4648 Base64 encoder (no line breaks) so cryptographic helpers work identically
   * across minSdk 24+ and JVM unit tests without android.util.Base64 stubs.
   */
  fun encodeBase64NoWrap(input: ByteArray): String {
    if (input.isEmpty()) return ""
    val table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    val out = StringBuilder(((input.size + 2) / 3) * 4)
    var i = 0
    while (i < input.size) {
      val b0 = input[i].toInt() and 0xFF
      val hasB1 = i + 1 < input.size
      val hasB2 = i + 2 < input.size
      val b1 = if (hasB1) input[i + 1].toInt() and 0xFF else 0
      val b2 = if (hasB2) input[i + 2].toInt() and 0xFF else 0

      val triple = (b0 shl 16) or (b1 shl 8) or b2
      out.append(table[(triple ushr 18) and 0x3F])
      out.append(table[(triple ushr 12) and 0x3F])
      out.append(if (hasB1) table[(triple ushr 6) and 0x3F] else '=')
      out.append(if (hasB2) table[triple and 0x3F] else '=')
      i += 3
    }
    return out.toString()
  }

  fun decodeBase64(input: String): ByteArray {
    val clean = input.trim().filterNot { it.isWhitespace() }
    if (clean.isEmpty()) return ByteArray(0)
    val out = ArrayList<Byte>((clean.length * 3) / 4)
    var buffer = 0
    var bitsCollected = 0
    for (ch in clean) {
      if (ch == '=') break
      val value =
        when (ch) {
          in 'A'..'Z' -> ch.code - 'A'.code
          in 'a'..'z' -> ch.code - 'a'.code + 26
          in '0'..'9' -> ch.code - '0'.code + 52
          '+', '-' -> 62
          '/', '_' -> 63
          else -> throw IllegalArgumentException("Invalid Base64 character: $ch")
        }
      buffer = (buffer shl 6) or value
      bitsCollected += 6
      if (bitsCollected >= 8) {
        bitsCollected -= 8
        out.add(((buffer ushr bitsCollected) and 0xFF).toByte())
      }
    }
    return out.toByteArray()
  }
}
