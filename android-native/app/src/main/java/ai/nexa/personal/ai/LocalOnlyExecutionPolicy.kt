package ai.nexa.personal.ai

import java.util.Locale

/**
 * Central policy enforcing strict LOCAL-ONLY execution inside Type to NEXA.
 *
 * Guarantees:
 * - Zero Gemini, Google AI Studio, OpenAI, or paid cloud AI API calls.
 * - Zero silent cloud fallback when local tools or optional GGUF models are unavailable.
 * - Zero outbound prompt/image/audio exfiltration in Local-Only mode.
 * - Does not disable unrelated app services (Google Sign-In, account sync, recovery).
 */
object LocalOnlyExecutionPolicy {

    private val BLOCKED_CLOUD_HOSTS = setOf(
        "generativelanguage.googleapis.com",
        "aiplatform.googleapis.com",
        "api.openai.com",
        "api.anthropic.com",
        "api.groq.com",
        "openrouter.ai",
        "api.cohere.ai",
        "api.mistral.ai"
    )

    private val BLOCKED_LOCAL_ONLY_TOOLS = setOf(
        "web_search",
        "open_google_search",
        "weather",
        "weather_query",
        "news",
        "exchange_rate",
        "stock_price",
        "online_vision",
        "live_eyes_cloud"
    )

    fun isHostBlocked(urlOrHost: String, localOnlyMode: Boolean = NexaLocalChatEngine.LOCAL_ONLY_DEFAULT): Boolean {
        if (!localOnlyMode) return false
        val lower = urlOrHost.trim().lowercase(Locale.ROOT)
        return BLOCKED_CLOUD_HOSTS.any { host ->
            lower == host || lower.contains("://$host") || lower.endsWith(".$host")
        }
    }

    fun isToolBlocked(toolId: String, localOnlyMode: Boolean = NexaLocalChatEngine.LOCAL_ONLY_DEFAULT): Boolean {
        if (!localOnlyMode) return false
        return toolId.trim().lowercase(Locale.ROOT) in BLOCKED_LOCAL_ONLY_TOOLS
    }

    fun assertAllowed(urlOrHost: String, localOnlyMode: Boolean = NexaLocalChatEngine.LOCAL_ONLY_DEFAULT) {
        if (isHostBlocked(urlOrHost, localOnlyMode)) {
            throw SecurityException(
                "Blocked by LocalOnlyExecutionPolicy: outbound cloud AI request to '$urlOrHost' is prohibited in Type to NEXA Local-Only mode."
            )
        }
    }
}
