package ai.nexa.personal.ai

import android.util.Log
import ai.nexa.personal.core.NexaPrefs
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Client for an owner-managed Ollama server. This talks to Ollama's /api/chat endpoint;
 * it does not install or run the Ollama daemon on Android.
 *
 * The endpoint is explicitly configured by the owner. HTTPS is required for non-loopback
 * hosts so credentials and prompts are not silently sent over an untrusted cleartext network.
 */
object NexaOllamaClient {
    private const val TAG = "NexaOllama"
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(130, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    data class Model(val name: String, val sizeBytes: Long)

    fun configured(): Boolean = NexaPrefs.ollamaEnabled

    fun isReachable(): Boolean {
        val base = endpoint() ?: return false
        return try {
            val probeClient = client.newBuilder()
                .connectTimeout(1500, TimeUnit.MILLISECONDS)
                .readTimeout(1500, TimeUnit.MILLISECONDS)
                .callTimeout(2000, TimeUnit.MILLISECONDS)
                .build()
            val req = Request.Builder().url("$base/api/tags").get().build()
            probeClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    private fun endpoint(): String? {
        val raw = NexaPrefs.ollamaBaseUrl.trim().trimEnd('/')
        return try {
            val uri = URI(raw)
            val host = uri.host ?: return null
            val loopback = host.equals("localhost", true) ||
                host == "127.0.0.1" || host == "::1"
            if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
            if (uri.scheme != "https" && !(loopback && uri.scheme == "http")) return null
            if (uri.port !in listOf(-1, 80, 443, 11434)) return null
            raw
        } catch (_: Exception) {
            null
        }
    }

    /** Extract one text delta from Ollama's newline-delimited /api/chat stream. */
    internal fun parseStreamLine(line: String): String? {
        // A small JVM-safe JSON string extractor avoids Android's mocked org.json behavior in local tests.
        val raw = Regex("\"message\"\\s*:\\s*\\{[\\s\\S]*?\"content\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"")
            .find(line)?.groupValues?.getOrNull(1) ?: return null
        return decodeJsonString(raw).takeIf { it.isNotEmpty() }
    }

    private fun decodeJsonString(raw: String): String {
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i++]
            if (ch.code != 92 || i >= raw.length) {
                out.append(ch)
                continue
            }
            when (raw[i++]) {
                '"' -> out.append('"')
                '\\' -> out.append('\\')
                '/' -> out.append('/')
                'b' -> out.append(8.toChar())
                'f' -> out.append(12.toChar())
                'n' -> out.append(10.toChar())
                'r' -> out.append(13.toChar())
                't' -> out.append(9.toChar())
                'u' -> {
                    if (i + 4 <= raw.length) {
                        val code = raw.substring(i, i + 4).toIntOrNull(16)
                        if (code != null) {
                            out.append(code.toChar())
                            i += 4
                        } else out.append('u')
                    } else out.append('u')
                }
                else -> out.append(raw[i - 1])
            }
        }
        return out.toString()
    }

    fun chat(system: String, prompt: String, onToken: (String) -> Unit = {}): String? {
        val base = endpoint() ?: run {
            Log.w(TAG, "Ollama endpoint rejected; use HTTPS, or loopback HTTP for local testing")
            return null
        }
        val model = NexaPrefs.ollamaModel.trim()
        if (model.isBlank()) return null
        val messages = JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", prompt))
        val body = JSONObject()
            .put("model", model)
            .put("messages", messages)
            .put("stream", true)
            .put("keep_alive", "5m")
            .put("options", JSONObject()
                .put("temperature", 0.7)
                .put("top_p", 0.9)
                .put("repeat_penalty", 1.12)
                .put("num_ctx", 4096)
                .put("num_predict", 320))
        val request = Request.Builder()
            .url("$base/api/chat")
            .post(body.toString().toRequestBody(jsonType))
            .header("Accept", "application/json")
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Ollama HTTP ${response.code}")
                    return null
                }
                val answer = StringBuilder()
                response.body?.charStream()?.buffered()?.use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val delta = parseStreamLine(line) ?: continue
                        answer.append(delta)
                        onToken(delta)
                    }
                }
                answer.toString().trim().takeIf { it.isNotBlank() }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Ollama request failed", e)
            null
        }
    }

    fun listModels(): List<Model>? {
        val base = endpoint() ?: return null
        val request = Request.Builder().url("$base/api/tags").get().build()
        return try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val models = JSONObject(response.body?.string().orEmpty()).optJSONArray("models") ?: JSONArray()
                buildList {
                    for (index in 0 until models.length()) {
                        val item = models.optJSONObject(index) ?: continue
                        val name = item.optString("name").trim()
                        if (name.isNotBlank()) add(Model(name, item.optLong("size", 0L)))
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not list Ollama models", e)
            null
        }
    }
}