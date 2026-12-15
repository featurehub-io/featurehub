package io.featurehub.db.api.tokens

import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.CRC32

/**
 * The kinds of token that carry a prefix, so the prefix alone says where to look a token up. A bearer token without
 * one of these prefixes is an interactive session.
 */
enum class AccessTokenKind(val prefix: String) {
  PERSONAL("fhp"),
  MCP("fhm"),
  MCP_REFRESH("fhmr"),
  SCIM("fhs");

  companion object {
    /** the kind a token's prefix names, or null when it has none of ours */
    @JvmStatic
    fun of(token: String): AccessTokenKind? {
      val prefix = token.substringBefore('_', "")
      return entries.firstOrNull { it.prefix == prefix }
    }
  }
}

/**
 * The format shared by every kind of token: `<prefix>_<random>_<checksum>`.
 *
 * - random: 32 bytes from SecureRandom, base62 (43 characters, 256 bits).
 * - checksum: CRC32 of the random part, base62 (6 characters), so a mistyped or made up token is rejected without a
 *   database lookup, and a secret scanner can check a candidate offline.
 *
 * Only [hash] of a token is stored. The token has 256 bits of randomness, so a plain SHA-256 is enough: there is
 * nothing to gain from a salt or a slow hash.
 */
object AccessTokenFormat {
  private const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"
  private const val RANDOM_BYTES = 32
  const val RANDOM_LENGTH = 43 // 62^43 > 2^256
  const val CHECKSUM_LENGTH = 6 // 62^6 > 2^32
  private const val HINT_TAIL = 4

  private val random = SecureRandom()

  /** a new token of this kind. Hand it to the caller once, store only its [hash]. */
  fun generate(kind: AccessTokenKind): String {
    val bytes = ByteArray(RANDOM_BYTES)
    random.nextBytes(bytes)
    val body = base62(BigInteger(1, bytes), RANDOM_LENGTH)
    return "${kind.prefix}_${body}_${checksum(body)}"
  }

  /**
   * Whether [token] is well formed for [kind] and its checksum matches. This needs no database, so it runs before any
   * lookup.
   */
  fun isWellFormed(token: String, kind: AccessTokenKind): Boolean {
    val parts = token.split('_')
    if (parts.size != 3 || parts[0] != kind.prefix) return false

    val body = parts[1]
    val check = parts[2]
    if (body.length != RANDOM_LENGTH || check.length != CHECKSUM_LENGTH) return false
    if (!body.all { ALPHABET.indexOf(it) >= 0 } || !check.all { ALPHABET.indexOf(it) >= 0 }) return false

    return MessageDigest.isEqual(
      checksum(body).toByteArray(StandardCharsets.US_ASCII),
      check.toByteArray(StandardCharsets.US_ASCII)
    )
  }

  /** SHA-256 of the whole token, as 64 lower case hex characters. This is what is stored and looked up. */
  fun hash(token: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(token.toByteArray(StandardCharsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
  }

  /** what a person may see of a token, to tell tokens apart: its prefix and last few characters, e.g. `fhp_…a1b2` */
  fun hint(token: String): String {
    val prefix = token.substringBefore('_', "")
    val tail = token.takeLast(HINT_TAIL)
    return if (prefix.isEmpty()) "…$tail" else "${prefix}_…$tail"
  }

  private fun checksum(body: String): String {
    val crc = CRC32()
    crc.update(body.toByteArray(StandardCharsets.US_ASCII))
    return base62(BigInteger.valueOf(crc.value), CHECKSUM_LENGTH)
  }

  private fun base62(value: BigInteger, length: Int): String {
    val base = BigInteger.valueOf(ALPHABET.length.toLong())
    val chars = CharArray(length) { '0' }
    var remaining = value
    var pos = length - 1
    while (remaining.signum() > 0 && pos >= 0) {
      val (quotient, digit) = remaining.divideAndRemainder(base)
      chars[pos--] = ALPHABET[digit.toInt()]
      remaining = quotient
    }
    return String(chars)
  }
}
