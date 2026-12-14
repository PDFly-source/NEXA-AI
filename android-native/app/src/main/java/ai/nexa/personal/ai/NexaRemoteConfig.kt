package ai.nexa.personal.ai

import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.BuildConfig
import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Optional Rox-style remote config. A JSON URL can carry `systemPrompt`, `liveModel` and
 * `restModel`. Anything unreachable, slow or malformed is ignored, so NEXA stays fully
 * standalone with zero server dependency.
 */
object NexaRemoteConfig {
    private const val TAG = "NexaRemote"

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    /** Loads non-secret model/voice configuration from the NEXA Worker. */
    fun refreshGateway(): String {
        val endpoint = BuildConfig.NEXA_GATEWAY_BASE_URL.trimEnd('/') + "/api/config"
        return refresh(endpoint)
    }

    /** Returns a short human result for the profile pill. */
    fun refresh(url: String): String {
        val clean = url.trim()
        if (clean.isEmpty()) {
            NexaPrefs.remotePrompt = ""
            return "No remote config; using built-in prompt"
        }
        return try {
            val request = Request.Builder().url(clean).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return "Remote config: HTTP ${response.code}"
                val json = JSONObject(response.body?.string().orEmpty())
                val prompt = json.optString("systemPrompt", "")
                NexaPrefs.remotePrompt = prompt
                val model = json.optString("liveModel", "")
                if (model.isNotBlank()) NexaPrefs.remoteLiveModel = model
                if (prompt.isBlank()) "Remote config loaded (no prompt)" else "Remote prompt loaded"
            }
        } catch (e: Exception) {
            Log.w(TAG, "remote config failed", e)
            "Remote config unreachable; built-in prompt kept"
        }
    }
}
