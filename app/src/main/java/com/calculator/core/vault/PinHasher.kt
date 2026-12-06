package com.calculator.core.vault

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * PBKDF2 hashing for the vault PIN.
 *
 * The stored format is `pbkdf2$<iterations>$<salt>$<digest>`, all
 * Base64 for the last two fields, so the parameters travel with the
 * hash and can be raised later without breaking existing PINs.
 *
 * A numeric PIN has a tiny keyspace, so the work factor is what makes
 * an offline guess expensive: 120k HMAC-SHA256 iterations cost a
 * phone roughly a hundred milliseconds per attempt.
 */
object PinHasher {
    /** Serialized prefix identifying the algorithm. */
    const val ALGORITHM = "pbkdf2"

    /** PBKDF2 iteration count; a property so tests can reason about it. */
    const val ITERATIONS = 120_000

    private const val SALT_BYTES = 16
    private const val KEY_BITS = 256
    private const val SECRET_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val FIELD_COUNT = 4

    private val encoder: Base64.Encoder = Base64.getEncoder()
    private val decoder: Base64.Decoder = Base64.getDecoder()
    private val random = SecureRandom()

    /** Returns the encoded hash of [pin] with a fresh random salt. */
    fun hash(pin: String): String {
        val salt = ByteArray(SALT_BYTES).also(random::nextBytes)
        val digest = derive(pin, salt, ITERATIONS)
        return listOf(ALGORITHM, ITERATIONS.toString(), encoder.encodeToString(salt), encoder.encodeToString(digest))
            .joinToString("$")
    }

    /**
     * True when [pin] hashes to the digest inside [stored].
     *
     * Returns false (instead of throwing) for a malformed stored value
     * so a corrupted entry locks the vault rather than crashing the
     * calculator on every `=`.
     */
    fun matches(
        pin: String,
        stored: String,
    ): Boolean {
        val fields = stored.split("$")
        if (fields.size != FIELD_COUNT || fields[0] != ALGORITHM) return false
        val iterations = fields[1].toIntOrNull() ?: return false
        // Salt and digest travel as the Base64 fields 2 and 3; one malformed
        // byte anywhere makes the pair unusable, so decode them together.
        val (salt, expected) = runCatching { fields.drop(2).map { decoder.decode(it) } }.getOrNull() ?: return false
        val actual = derive(pin, salt, iterations)
        // MessageDigest.isEqual is constant-time; a zip/byte loop would
        // leak the matching prefix through timing.
        return MessageDigest.isEqual(expected, actual)
    }

    private fun derive(
        pin: String,
        salt: ByteArray,
        iterations: Int,
    ): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(SECRET_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
