package com.example.util

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Cryptographic PIN hashing helper for the Hidden & Locked Messages Vault.
 * Uses PBKDF2WithHmacSHA256 with 310,000 iterations, a unique 16-byte random salt,
 * constant-time comparison, and escalating lockout durations after repeated failures.
 *
 * Legacy 10,000-iteration hashes remain verifiable and are flagged for automatic upgrade.
 */
object VaultSecurity {
    private const val PRIMARY_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val FALLBACK_ALGORITHM = "PBKDF2WithHmacSHA1"
    private const val V2_SHA256_PREFIX = "v2"
    private const val V2_SHA1_PREFIX = "v2s1"

    const val CURRENT_ITERATIONS = 310_000
    const val LEGACY_ITERATIONS = 10_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    const val MAX_FAILED_ATTEMPTS = 5
    const val BASE_LOCKOUT_DURATION_MS = 30_000L
    const val MAX_LOCKOUT_DURATION_MS = 30 * 60_000L // 30 minutes

    data class VerifyResult(
        val matched: Boolean,
        val needsUpgrade: Boolean
    )

    /**
     * Computes an escalating lockout duration in milliseconds based on total
     * consecutive failed attempts since the last successful unlock.
     */
    fun lockoutDurationForAttempts(failedAttempts: Int): Long = when {
        failedAttempts < MAX_FAILED_ATTEMPTS -> 0L
        failedAttempts == MAX_FAILED_ATTEMPTS -> 30_000L          // 30 seconds
        failedAttempts == MAX_FAILED_ATTEMPTS + 1 -> 60_000L      // 1 minute
        failedAttempts == MAX_FAILED_ATTEMPTS + 2 -> 5 * 60_000L  // 5 minutes
        failedAttempts == MAX_FAILED_ATTEMPTS + 3 -> 15 * 60_000L // 15 minutes
        else -> MAX_LOCKOUT_DURATION_MS                           // 30 minutes
    }

    fun formatLockoutDuration(remainingMs: Long): String {
        val totalSeconds = ((remainingMs + 999L) / 1000L).coerceAtLeast(0L)
        return when {
            totalSeconds >= 60L -> {
                val mins = totalSeconds / 60L
                val secs = totalSeconds % 60L
                if (secs == 0L) "${mins}m" else "${mins}m ${secs}s"
            }
            else -> "${totalSeconds}s"
        }
    }

    fun hashPin(pin: String, iterations: Int = CURRENT_ITERATIONS): Pair<String, String> {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val (prefix, hash) = try {
            V2_SHA256_PREFIX to deriveKey(pin, salt, PRIMARY_ALGORITHM, iterations)
        } catch (_: Exception) {
            V2_SHA1_PREFIX to deriveKey(pin, salt, FALLBACK_ALGORITHM, iterations)
        }
        val hashB64 = Base64.encodeToString(hash, Base64.NO_WRAP)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        return "$prefix:$iterations:$hashB64" to saltB64
    }

    fun verifyPin(pin: String, storedHash: String, storedSaltB64: String): Boolean =
        verifyPinDetailed(pin, storedHash, storedSaltB64).matched

    fun verifyPinDetailed(
        pin: String,
        storedHash: String,
        storedSaltB64: String
    ): VerifyResult {
        return try {
            val salt = Base64.decode(storedSaltB64, Base64.NO_WRAP)
            val parsed = parseStoredHash(storedHash)
            val expectedHash = Base64.decode(parsed.hashB64, Base64.NO_WRAP)
            val matched = if (parsed.algorithm != null) {
                try {
                    MessageDigest.isEqual(
                        deriveKey(pin, salt, parsed.algorithm, parsed.iterations),
                        expectedHash
                    )
                } catch (_: Exception) {
                    false
                }
            } else {
                // Legacy unprefixed hash: check SHA-256 then SHA-1 at 10,000 iterations
                val primaryMatch = try {
                    MessageDigest.isEqual(
                        deriveKey(pin, salt, PRIMARY_ALGORITHM, parsed.iterations),
                        expectedHash
                    )
                } catch (_: Exception) {
                    false
                }
                primaryMatch || try {
                    MessageDigest.isEqual(
                        deriveKey(pin, salt, FALLBACK_ALGORITHM, parsed.iterations),
                        expectedHash
                    )
                } catch (_: Exception) {
                    false
                }
            }
            val needsUpgrade = matched && (
                parsed.algorithm != PRIMARY_ALGORITHM ||
                    parsed.iterations < CURRENT_ITERATIONS
                )
            VerifyResult(matched = matched, needsUpgrade = needsUpgrade)
        } catch (_: Exception) {
            VerifyResult(matched = false, needsUpgrade = false)
        }
    }

    private data class ParsedHash(
        val algorithm: String?,
        val iterations: Int,
        val hashB64: String
    )

    private fun parseStoredHash(storedHash: String): ParsedHash {
        val parts = storedHash.split(":", limit = 3)
        if (parts.size == 3) {
            val iter = parts[1].toIntOrNull()
            if (iter != null && iter > 0) {
                when (parts[0]) {
                    V2_SHA256_PREFIX -> return ParsedHash(PRIMARY_ALGORITHM, iter, parts[2])
                    V2_SHA1_PREFIX -> return ParsedHash(FALLBACK_ALGORITHM, iter, parts[2])
                }
            }
        }
        return ParsedHash(algorithm = null, iterations = LEGACY_ITERATIONS, hashB64 = storedHash)
    }

    private fun deriveKey(
        pin: String,
        salt: ByteArray,
        algorithm: String,
        iterations: Int
    ): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
