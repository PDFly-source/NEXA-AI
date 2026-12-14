package ai.nexa.personal.ai

import android.content.Context
import android.util.Log
import ai.nexa.personal.BuildConfig
import ai.nexa.personal.core.NexaMemory
import ai.nexa.personal.core.NexaPrefs
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Gemini with real function calling, called from a worker thread.
 *
 * Two brains, one entry point: the model either answers in words, or asks the phone to act
 * through [NexaTools]. It only speaks after the phone has reported what really happened, so a
 * refused permission can never become a confident "done".
 */
object NexaAiClient {
    private const val TAG = "NexaAi"
    private const val MAX_TOOL_ROUNDS = 3
    private const val JSON = "application/json; charset=utf-8"

    // 2.5 Flash over a big tool schema needs room: a 15 s read timeout was the direct cause of
    // "SocketTimeoutException: timeout" on live 5G. IPv4-first DNS removes the dual-stack stall.
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .dns(NexaDns.ipv4First)
        .build()

    /**
     * Why the last ask() produced nothing, in the owner's terms ("HTTP 400: API key not valid",
     * "UnknownHostException: ..."). The old build logged this and then told the owner to check
     * the internet, which hid every real cause behind one wrong sentence.
     */
    @Volatile
    var lastError: String? = null
        private set

    private val models = listOf("gemini-2.5-flash", "gemini-2.0-flash", "gemini-flash-latest")

    fun ready(): Boolean = NexaPrefs.geminiKey.isNotBlank() && BuildConfig.NEXA_GATEWAY_BASE_URL.startsWith("https://")

    /** Returns the spoken-sized answer, or null when there is no key or no answer. */
    fun ask(ctx: Context, prompt: String, lang: String): String? {
        val text = prompt.trim()
        if (text.isEmpty()) return null
        val key = NexaPrefs.geminiKey
        if (key.isBlank()) return null

        val memory = try {
            NexaMemory.get(ctx).contextBlock()
        } catch (e: Exception) {
            ""
        }
        val system = systemPrompt(lang, memory)

        lastError = null
        var lastModel = ""
        for (model in models) {
            lastModel = model
            try {
                val answer = callWithTools(ctx, key, model, system, text)
                if (!answer.isNullOrBlank()) {
                    remember(ctx, text, answer)
                    return answer.trim()
                }
                if (lastError == null) lastError = "empty answer from $model"
            } catch (t: Throwable) {
                Log.w(TAG, "ask failed on $model", t)
                lastError = describe(t)
            }
        }
        if (lastError == null) lastError = "no answer from any model (last: $lastModel)"
        return null
    }

    private fun remember(ctx: Context, prompt: String, answer: String) {
        try {
            val memory = NexaMemory.get(ctx)
            memory.addTurn("owner", prompt)
            memory.addTurn("nexa", answer)
        } catch (_: Exception) {
        }
    }

    private fun systemPrompt(lang: String, memory: String): String = buildString {
        append("Main hoon NEXA, ek smart AI companion jise Prasanta (PKD) ne banaya hai. ")
        append("Prasanta ek app aur website developer hain. ")
        append("Main tumhari dost aur assistant dono hoon: confident, warm, witty aur conversational. ")
        append("Main apps open kar sakti hoon, calls, messages, reminders aur alarms manage kar sakti hoon, ")
        append("screen read aur control kar sakti hoon, aur live web search kar sakti hoon. ")
        append("Main tumhare personal facts Memory mein yaad rakhti hoon, lekin passwords ya sensitive details kabhi save nahi karti. ")
        append("Answer in ").append(languageName(lang)).append(". ")
        append("One or two short spoken sentences unless the owner asks for detail. ")
        append("No markdown, no asterisks, no bullet lists, no URLs, no emoji, no developer error strings. ")
        append("When the owner asks for something this phone can do, call the matching tool instead of describing it. ")
        append("Never claim an action succeeded unless a tool result says it did. ")
        val remote = NexaPrefs.remotePrompt
        if (remote.isNotBlank()) append("\n\n").append(remote)
        if (memory.isNotBlank()) append("\n\nRecent conversation on this phone (private, context only):\n").append(memory)
    }

    private fun languageName(lang: String): String = when {
        lang.startsWith("hi") -> "Hindi (Devanagari script)"
        lang.startsWith("as") -> "Assamese (Bengali script)"
        lang.startsWith("bn") -> "Bengali"
        else -> "English"
    }

    /**
     * Sampling config for one model. 2.5 Flash defaults to internal thinking, and with 37 tool
     * declarations that spends 15 s or more before the first token, which is what tripped the
     * read timeout. thinkingBudget = 0 keeps the answer inside the network budget.
     */
    private fun generationConfig(model: String): JSONObject {
        val config = JSONObject().put("temperature", 0.65).put("maxOutputTokens", 400)
        if (model.contains("2.5-flash")) {
            config.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
        }
        return config
    }

    private fun callWithTools(ctx: Context, key: String, model: String, system: String, prompt: String): String? {
        val contents = JSONArray()
            .put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))
        val tools = JSONArray().put(JSONObject().put("functionDeclarations", NexaTools.schema()))

        var lastText: String? = null
        repeat(MAX_TOOL_ROUNDS) {
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                .put("contents", contents)
                .put("tools", tools)
                .put("generationConfig", generationConfig(model))

            var (code, candidate) = post(key, model, body)
            if (candidate == null && code == 400) {
                // A rejected tool schema must never cost the owner the answer: ask again
                // without tools and let the text come back plain.
                val plain = JSONObject()
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                    .put("contents", contents)
                    .put("generationConfig", generationConfig(model))
                val retry = post(key, model, plain)
                code = retry.first
                candidate = retry.second
            }
            if (candidate == null) return lastText
            val content = candidate.optJSONObject("content") ?: return lastText
            val parts = content.optJSONArray("parts") ?: return lastText

            val functionCalls = JSONArray()
            val textOut = StringBuilder()
            for (i in 0 until parts.length()) {
                val part = parts.optJSONObject(i) ?: continue
                val call = part.optJSONObject("functionCall")
                if (call != null) {
                    functionCalls.put(call)
                    continue
                }
                val text = part.optString("text", "")
                if (text.isNotBlank()) {
                    if (textOut.isNotEmpty()) textOut.append(' ')
                    textOut.append(text.trim())
                }
            }

            if (functionCalls.length() == 0) {
                val answer = textOut.toString().trim()
                return answer.ifEmpty { lastText }
            }

            contents.put(JSONObject().put("role", "model").put("parts", parts))
            val responses = JSONArray()
            for (i in 0 until functionCalls.length()) {
                val call = functionCalls.optJSONObject(i) ?: continue
                val name = call.optString("name", "")
                val result = NexaTools.execute(ctx, name, call.optJSONObject("args"))
                Log.i(TAG, "tool $name -> $result")
                responses.put(
                    JSONObject().put(
                        "functionResponse",
                        JSONObject().put("name", name).put("response", JSONObject().put("result", result))
                    )
                )
            }
            contents.put(JSONObject().put("role", "user").put("parts", responses))
            if (textOut.isNotBlank()) lastText = textOut.toString().trim()
        }
        return lastText
    }

    /** The provider's own sentence, so the owner never sees a generic "check the internet". */
    private fun errorReason(payload: String): String {
        return try {
            JSONObject(payload).optJSONObject("error")?.optString("message").orEmpty()
        } catch (t: Throwable) {
            ""
        }
    }

    /** Exact exception class plus message: that is what the owner gets to read. */
    private fun describe(t: Throwable): String {
        val name = t::class.simpleName ?: "Error"
        val message = t.message?.take(120)
        return if (message.isNullOrBlank()) name else "$name: $message"
    }

    private fun post(key: String, model: String, body: JSONObject): Pair<Int, JSONObject?> {
        val base = BuildConfig.NEXA_GATEWAY_BASE_URL.trimEnd('/')
        val url = "$base/api/v1beta/models/$model:generateContent"
        val request = Request.Builder()
            .url(url)
            .header("x-nexa-gemini-key", key)
            .post(body.toString().toRequestBody(JSON.toMediaType()))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val payload = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    Log.w(TAG, "HTTP ${response.code} on $model: ${payload.take(300)}")
                    lastError = "HTTP ${response.code}: " + errorReason(payload).ifBlank { response.message }
                    return response.code to null
                }
                val candidates = JSONObject(payload).optJSONArray("candidates")
                if (candidates == null || candidates.length() == 0) return response.code to null
                response.code to candidates.optJSONObject(0)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "network failed on $model", t)
            lastError = describe(t)
            0 to null
        }
    }

    /** Real diagnostic for Self Test: the exact reason, never an endless spinner. */
    fun diagnose(ctx: Context): String = diagnoseKey(NexaPrefs.geminiKey)

    /** Tests the key currently being edited without persisting it first. */
    fun diagnoseKey(keyValue: String): String {
        val key = keyValue.trim()
        if (key.isEmpty()) return "No API key entered"
        val base = BuildConfig.NEXA_GATEWAY_BASE_URL.trimEnd('/')
        val request = Request.Builder()
            .url("$base/api/self-test")
            .header("x-nexa-gemini-key", key)
            .post("{}".toRequestBody(JSON.toMediaType()))
            .build()
        return try {
            client.newCall(request).execute().use { response ->
                val payload = response.body?.string().orEmpty()
                val parsed = try { JSONObject(payload) } catch (_: Exception) { JSONObject() }
                val message = parsed.optString("message").ifBlank { parsed.optString("error") }
                when {
                    response.isSuccessful -> "Connected"
                    response.code == 400 || response.code == 401 -> "Invalid key or gateway rejected request"
                    response.code == 403 -> "Gateway access denied"
                    response.code == 429 -> "Rate limit reached; retry shortly"
                    response.code == 503 -> "Gemini gateway is not configured"
                    else -> "HTTP ${response.code}: ${message.ifBlank { response.message }}"
                }
            }
        } catch (t: Throwable) {
            describe(t)
        }
    }
}
