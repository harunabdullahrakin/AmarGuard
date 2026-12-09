package com.example.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object AppLockCrypto {

    private const val SALT_BYTES = 16
    private const val PBKDF2_ITERATIONS = 32_000
    private const val KEY_LENGTH_BITS = 256
    private const val PREFIX_SHA256 = "pbkdf2_sha256"
    private const val PREFIX_SHA1 = "pbkdf2_sha1"

    fun validateCredential(type: AppLockType, input: String): String? {
        return when (type) {
            AppLockType.NONE -> null
            AppLockType.PIN_4 -> {
                if (input.length != 4 || !input.all { it in '0'..'9' }) {
                    "Enter a 4-digit PIN (0-9)."
                } else {
                    null
                }
            }
            AppLockType.PASSWORD -> {
                if (input.length < 4) {
                    "Password must be at least 4 characters."
                } else {
                    null
                }
            }
        }
    }

    fun hashSecret(secret: String, saltOverride: ByteArray? = null): String {
        val salt = saltOverride ?: ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val (prefix, derived) = deriveKey(secret, salt, preferSha256 = true)
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        val hashB64 = Base64.getEncoder().encodeToString(derived)
        return "$prefix$$saltB64$$hashB64"
    }

    fun verifySecret(candidate: String, storedHash: String): Boolean {
        if (candidate.isEmpty() || storedHash.isBlank()) return false
        val parts = storedHash.split('$')
        if (parts.size != 3) return false
        val prefix = parts[0]
        val salt = runCatching { Base64.getDecoder().decode(parts[1]) }.getOrNull() ?: return false
        val expected = runCatching { Base64.getDecoder().decode(parts[2]) }.getOrNull() ?: return false

        val derived = when (prefix) {
            PREFIX_SHA256 -> deriveWithAlgorithm("PBKDF2WithHmacSHA256", candidate, salt) ?: return false
            PREFIX_SHA1 -> deriveWithAlgorithm("PBKDF2WithHmacSHA1", candidate, salt) ?: return false
            else -> return false
        }
        return MessageDigest.isEqual(expected, derived)
    }

    private fun deriveKey(secret: String, salt: ByteArray, preferSha256: Boolean): Pair<String, ByteArray> {
        if (preferSha256) {
            deriveWithAlgorithm("PBKDF2WithHmacSHA256", secret, salt)?.let {
                return PREFIX_SHA256 to it
            }
        }
        val sha1 = deriveWithAlgorithm("PBKDF2WithHmacSHA1", secret, salt)
            ?: error("PBKDF2 algorithms unavailable")
        return PREFIX_SHA1 to sha1
    }

    private fun deriveWithAlgorithm(algorithm: String, secret: String, salt: ByteArray): ByteArray? {
        return runCatching {
            val factory = SecretKeyFactory.getInstance(algorithm)
            val spec = PBEKeySpec(secret.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
            try {
                factory.generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }.getOrNull()
    }
}
