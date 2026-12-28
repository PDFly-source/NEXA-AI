package ai.nexa.personal.ai

import ai.nexa.personal.core.NexaPrefs
import android.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

sealed class GeminiVisionResult {
    data class Success(val text: String, val model: String, val latencyMs: Long) : GeminiVisionResult()
    data class FallbackOffline(val reason: String) : GeminiVisionResult()
}

/**
 * User-keyed Gemini Vision client for live camera frame understanding.
 *
 * SECURITY & ARCHITECTURE INVARIANTS:
 * - Uses ONLY the user's own encrypted Google AI Studio API key (never hardcoded).
 * - Does NOT download or bundle a 400–500 MB VLM.
 * - Explicitly blocked when [localOnlyMode] is true via [LocalOnlyExecutionPolicy].
 * - Throttles outbound frame analysis requests ([MIN_FRAME_INTERVAL_MS]).
 * - Gracefully returns [GeminiVisionResult.FallbackOffline] when offline, unkeyed, or timed out.
 */
object GeminiVisionClient {
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"
    const val MIN_FRAME_INTERVAL_MS = 1_500L
    const val MAX_JPEG_BYTES = 1_500_000

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    @Volatile
    private var lastRequestAtMs: Long = 0L

    fun analyzeFrame(
        jpegBytes: ByteArray,
        question: String,
        apiKey: String = runCatching { NexaPrefs.geminiKey }.getOrDefault(""),
        model: String = DEFAULT_MODEL,
        localOnlyMode: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): GeminiVisionResult {
        val url = runCatching { buildGenerateContentUrl(model) }.getOrElse { return GeminiVisionResult.FallbackOffline("Invalid Gemini Vision model configuration.") }
        if (localOnlyMode || LocalOnlyExecutionPolicy.isHostBlocked(url, localOnlyMode)) {
            return GeminiVisionResult.FallbackOffline("Strict Local-Only mode blocked cloud Gemini Vision request.")
        }
        if (apiKey.isBlank()) {
            return GeminiVisionResult.FallbackOffline("No Google AI Studio API key configured; using offline detection.")
        }
        if (jpegBytes.isEmpty()) {
            return GeminiVisionResult.FallbackOffline("No live camera frame is available.")
        }
        if (jpegBytes.size > MAX_JPEG_BYTES) {
            return GeminiVisionResult.FallbackOffline("Camera frame exceeds safe upload limit (${jpegBytes.size} bytes).")
        }
        val elapsed = nowMs - lastRequestAtMs
        if (lastRequestAtMs > 0L && elapsed in 0 until MIN_FRAME_INTERVAL_MS) {
            return GeminiVisionResult.FallbackOffline("Vision request throttled to protect bandwidth and battery.")
        }
        lastRequestAtMs = nowMs

        val startMs = System.currentTimeMillis()
        return runCatching {
            val safeQuestion = question.trim().ifBlank { "Describe concisely what is visible in this camera frame." }
            val bodyString = buildRequestPayloadString(jpegBytes, safeQuestion)
            val request = Request.Builder()
                .url(url)
                .addHeader("x-goog-api-key", apiKey)
                .post(bodyString.toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    MultimodalSessionManager.onGeminiStatusChanged(false)
                    val detail = formatHttpError(response.code, raw, model)
                    return GeminiVisionResult.FallbackOffline("$detail Offline detection remains available.")
                }
                val parsed = parseResponseText(raw)
                if (parsed.isBlank()) {
                    return GeminiVisionResult.FallbackOffline("Gemini Vision returned an empty response.")
                }
                MultimodalSessionManager.onGeminiStatusChanged(true)
                GeminiVisionResult.Success(
                    text = parsed,
                    model = model,
                    latencyMs = System.currentTimeMillis() - startMs
                )
            }
        }.getOrElse { err ->
            MultimodalSessionManager.onGeminiStatusChanged(false)
            GeminiVisionResult.FallbackOffline("Gemini Vision unavailable (${err.javaClass.simpleName}); using offline detection.")
        }
    }


    /** Build a canonical Gemini Developer API endpoint; model IDs must not include a path prefix. */
    internal fun buildGenerateContentUrl(model: String): String {
        val normalized = model.trim().removePrefix("models/")
        require(normalized.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}"))) {
            "Invalid Gemini model identifier"
        }
        return "https://generativelanguage.googleapis.com/v1beta/models/$normalized:generateContent"
    }

    /** Keep useful provider diagnostics without exposing request headers or API credentials. */
    internal fun formatHttpError(code: Int, rawBody: String, model: String): String {
        val providerMessage = runCatching {
            JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
        }.getOrDefault("").ifBlank {
            // android.jar JSON stubs can return empty values in local JVM unit tests.
            Regex("\\"message\\"\\s*:\\s*\\"((?:\\\\.|[^\\"\\\\])*)\\"")
                .find(rawBody)
                ?.groupValues
                ?.getOrNull(1)
                ?.replace("\\"", """)
                ?.replace("\\n", "\n")
                ?.replace("\\r", "\r")
                ?.replace("\\t", "\t")
                .orEmpty()
        }
        val safeMessage = providerMessage.replace(Regex("(?i)(key|token|authorization)\\s*[:=]\\s*[^,; ]+"), "[REDACTED]").take(240)
        val category = when (code) {
            400 -> "invalid request"
            401 -> "authentication failed"
            403 -> "API/model access denied"
            404 -> "model or endpoint not found"
            408 -> "request timed out"
            429 -> "rate limit or quota exceeded"
            in 500..599 -> "Google service unavailable"
            else -> "HTTP failure"
        }
        val detail = if (safeMessage.isBlank()) "" else " Provider: $safeMessage"
        return "Gemini Vision HTTP $code ($category), model=$model.$detail"
    }

    internal fun encodeBase64(bytes: ByteArray): String = try {
        java.util.Base64.getEncoder().encodeToString(bytes)
    } catch (_: Throwable) {
        Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    internal fun jsonEscape(value: String): String = buildString(value.length + 16) {
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    internal fun buildRequestPayloadString(jpegBytes: ByteArray, question: String): String {
        val b64 = encodeBase64(jpegBytes)
        val escapedQ = jsonEscape(question)
        return """{"contents":[{"role":"user","parts":[{"text":"$escapedQ"},{"inlineData":{"mimeType":"image/jpeg","data":"$b64"}}]}]}"""
    }

    internal fun parseResponseText(rawJson: String): String {
        val parsed = runCatching {
            JSONObject(rawJson)
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                .orEmpty()
                .trim()
        }.getOrNull()
        if (!parsed.isNullOrBlank()) return parsed
        // Pure-JVM fallback when android.jar stubs org.json.JSONObject in unit tests.
        val m = Regex(""""text"\s*:\s*"((?:\\.|[^"\\])*)"""").find(rawJson) ?: return ""
        return m.groupValues[1]
            .replace("\\\"", "\"")
            .replace("\\n", "\n")
            .replace("\\r", "\r")
            .replace("\\t", "\t")
            .replace("\\\\", "\\")
            .trim()
    }
}
