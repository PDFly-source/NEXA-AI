package ai.nexa.personal.ai

import ai.nexa.personal.core.NexaPrefs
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

    /** Returns a short human result for the profile pill. */
    fun refresh(url: String): String {
        val clean = url.trim()
        if (clean.isEmpty()) {
            NexaPrefs.remotePrompt = ""
            return "No remote config; using built-in prompt"
        }
        if (!clean.startsWith("https://")) {
            return "Remote config URL must use HTTPS"
        }
        return try {
            val request = Request.Builder().url(clean).get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return "Remote config: HTTP ${response.code}"
                val raw = response.body?.string().orEmpty()
                val json = JSONObject(raw)
                // Strict backend-only Admin Prompt policy: never persist raw backend prompts on device.
                NexaPrefs.remotePrompt = ""
                if (json.has("modules")) {
                    NexaPromptManager.parseAndApplyModularPayload(raw, 10110)
                }
                val model = json.optString("liveModel", "")
                if (model.isNotBlank()) NexaPrefs.remoteLiveModel = model
                "Remote config synced (backend-managed prompts)"
            }
        } catch (e: Exception) {
            Log.w(TAG, "remote config failed", e)
            "Remote config unreachable; built-in defaults kept"
        }
    }
}
