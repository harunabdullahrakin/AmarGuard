package com.example.data

import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom

object ParentEmergencyEmailSender {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
    private val secureRandom = SecureRandom()

    fun isValidEmail(email: String): Boolean {
        val trimmed = email.trim()
        return trimmed.length in 5..200 && EMAIL_REGEX.matches(trimmed)
    }

    fun maskEmail(email: String): String {
        val trimmed = email.trim()
        val atIdx = trimmed.indexOf('@')
        if (atIdx <= 0 || atIdx >= trimmed.lastIndex) return "Configured (Hidden)"
        val local = trimmed.substring(0, atIdx)
        val domain = trimmed.substring(atIdx + 1)
        val maskedLocal = if (local.length <= 2) "${local.first()}***" else "${local.first()}***${local.last()}"
        val dotIdx = domain.lastIndexOf('.')
        val maskedDomain = if (dotIdx > 1) {
            "${domain.first()}***${domain.substring(dotIdx)}"
        } else {
            domain
        }
        return "$maskedLocal@$maskedDomain"
    }

    fun generateOneTimeCode(): String {
        val number = secureRandom.nextInt(900_000) + 100_000
        return number.toString()
    }

    fun generateSaltHex(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun hashCode(salt: String, code: String): String {
        val normalized = "${salt.trim()}:${code.trim()}"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun verifyCode(salt: String, candidateCode: String, expectedHash: String): Boolean {
        if (salt.isBlank() || candidateCode.isBlank() || expectedHash.isBlank()) return false
        val actualHash = hashCode(salt, candidateCode)
        return MessageDigest.isEqual(
            actualHash.toByteArray(StandardCharsets.UTF_8),
            expectedHash.trim().lowercase().toByteArray(StandardCharsets.UTF_8)
        )
    }

    fun isEmailDeliveryConfigured(): Boolean {
        return resolveResendKey() != null || resolveWebhookUrl() != null
    }

    private fun resolveResendKey(): String? {
        val key = BuildConfig.AMARGUARD_RESEND_API_KEY.trim()
        if (key.isEmpty() || key.startsWith("YOUR_", ignoreCase = true)) return null
        return key
    }

    private fun resolveWebhookUrl(): String? {
        val url = BuildConfig.AMARGUARD_EMAIL_WEBHOOK_URL.trim()
        if (url.isEmpty() || url.startsWith("YOUR_", ignoreCase = true)) return null
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null
        return url
    }

    private fun resolveFromAddress(): String {
        val from = BuildConfig.AMARGUARD_EMAIL_FROM.trim()
        return if (from.isEmpty() || from.startsWith("YOUR_", ignoreCase = true)) {
            "AmarGuard <onboarding@resend.dev>"
        } else {
            from
        }
    }

    suspend fun sendEmergencyCodeEmail(
        parentEmail: String,
        code: String,
        deviceName: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isValidEmail(parentEmail)) {
            return@withContext Result.failure(IllegalArgumentException("Parent email address is invalid."))
        }

        val resendKey = resolveResendKey()
        val webhookUrl = resolveWebhookUrl()

        if (resendKey == null && webhookUrl == null) {
            return@withContext Result.failure(
                IllegalStateException(
                    "Email delivery is not configured yet. Add AMARGUARD_RESEND_API_KEY or AMARGUARD_EMAIL_WEBHOOK_URL in AI Studio Secrets and rebuild."
                )
            )
        }

        val safeDevice = deviceName.trim().ifBlank { "AmarGuard Device" }
        val subject = "AmarGuard Emergency Unlock Code: $code"
        val plainText = buildString {
            appendLine("AmarGuard Emergency Unlock Request")
            appendLine()
            appendLine("An emergency unlock was requested from: $safeDevice")
            appendLine("One-Time 6-Digit Unlock Code: $code")
            appendLine()
            appendLine("This code expires in 15 minutes and can only be used once.")
            appendLine("Only share this code if this is a genuine emergency.")
        }
        val htmlBody = """
            <div style="font-family:Inter,Arial,sans-serif;background:#0e1217;color:#eef2f7;padding:24px;border-radius:16px;max-width:480px;">
              <h2 style="margin:0 0 12px;color:#ff7a2f;">AmarGuard Emergency Unlock</h2>
              <p style="margin:0 0 16px;color:#b8c4d4;font-size:14px;">
                An emergency lockdown override was requested from <strong>${escapeHtml(safeDevice)}</strong>.
              </p>
              <div style="background:#171d26;border:1px solid #ff7a2f;border-radius:12px;padding:18px;text-align:center;margin:16px 0;">
                <div style="font-size:12px;letter-spacing:1px;color:#9aa8bc;text-transform:uppercase;">One-Time Code (Expires in 15 min)</div>
                <div style="font-size:34px;font-weight:800;letter-spacing:8px;color:#ffffff;margin-top:6px;">$code</div>
              </div>
              <p style="margin:0;color:#8c9ab0;font-size:12px;">
                Share this code only if this is a genuine emergency. Entering it will unlock active strict locks and lockdowns across synced devices.
              </p>
            </div>
        """.trimIndent()

        if (resendKey != null) {
            val resendResult = postJson(
                endpoint = "https://api.resend.com/emails",
                bearerToken = resendKey,
                body = JSONObject().apply {
                    put("from", resolveFromAddress())
                    put("to", JSONArray().put(parentEmail.trim()))
                    put("subject", subject)
                    put("text", plainText)
                    put("html", htmlBody)
                }
            )
            if (resendResult.isSuccess || webhookUrl == null) {
                return@withContext resendResult
            }
        }

        postJson(
            endpoint = webhookUrl!!,
            bearerToken = null,
            body = JSONObject().apply {
                put("to", parentEmail.trim())
                put("from", resolveFromAddress())
                put("subject", subject)
                put("text", plainText)
                put("html", htmlBody)
                put("code", code)
                put("deviceName", safeDevice)
                put("appName", "AmarGuard")
                put("expiresInMinutes", 15)
            }
        )
    }

    private fun postJson(
        endpoint: String,
        bearerToken: String?,
        body: JSONObject
    ): Result<Unit> {
        var connection: HttpURLConnection? = null
        return try {
            val url = URL(endpoint)
            connection = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 15_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Accept", "application/json")
                if (!bearerToken.isNullOrBlank()) {
                    setRequestProperty("Authorization", "Bearer $bearerToken")
                }
            }
            OutputStreamWriter(connection.outputStream, StandardCharsets.UTF_8).use { writer ->
                writer.write(body.toString())
                writer.flush()
            }
            val statusCode = connection.responseCode
            if (statusCode in 200..299) {
                Result.success(Unit)
            } else {
                val rawErr = runCatching {
                    connection.errorStream?.bufferedReader()?.use { it.readText() }
                }.getOrNull().orEmpty()
                val parsedMessage = runCatching {
                    JSONObject(rawErr).optString("message").takeIf { it.isNotBlank() }
                }.getOrNull() ?: rawErr.take(200)
                val friendly = when {
                    statusCode == 401 -> "Email provider rejected API key (401). Check AMARGUARD_RESEND_API_KEY in AI Studio Secrets."
                    statusCode == 403 && parsedMessage.contains("domain", ignoreCase = true) ->
                        "Resend free mode: $parsedMessage"
                    statusCode == 403 ->
                        if (parsedMessage.isNotBlank()) "Email provider returned 403: $parsedMessage"
                        else "Email provider rejected request (403). Check AMARGUARD_RESEND_API_KEY and sender settings."
                    statusCode == 422 ->
                        if (parsedMessage.isNotBlank()) "Email validation error (422): $parsedMessage"
                        else "Email provider rejected sender/recipient (422). Verify AMARGUARD_EMAIL_FROM and parent email."
                    else -> "Email server returned HTTP $statusCode${if (parsedMessage.isNotBlank()) ": $parsedMessage" else ""}"
                }
                Result.failure(IllegalStateException(friendly))
            }
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("Could not reach email service: ${e.localizedMessage ?: "Network error"}")
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun escapeHtml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
