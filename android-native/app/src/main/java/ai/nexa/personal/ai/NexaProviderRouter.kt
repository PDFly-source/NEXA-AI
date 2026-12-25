package ai.nexa.personal.ai

import ai.nexa.personal.core.NexaPrefs

enum class ProviderPriorityTier {
    LOCAL_GGUF,
    LOCAL_OLLAMA,
    OWNER_EXTERNAL_API,
    OFFLINE_FALLBACK
}

data class ProviderStatusSnapshot(
    val activeTier: ProviderPriorityTier,
    val providerName: String,
    val modelInstalled: Boolean,
    val offlineReady: Boolean,
    val statusDetail: String
)

/**
 * Zero-cost, local-first AI provider router:
 * 1) Local GGUF model (llama.cpp)
 * 2) Local free Ollama endpoint (when explicitly enabled)
 * 3) Owner-configured external provider (Gemini / NVIDIA / OpenRouter, never silent)
 * 4) Graceful offline fallback with clear import/download guidance
 */
object NexaProviderRouter {
    fun resolveActiveProvider(
        localModelInstalled: Boolean,
        localModelEnabled: Boolean = NexaPrefs.localModelEnabled,
        ollamaEnabled: Boolean = NexaPrefs.ollamaEnabled,
        ollamaUrl: String = NexaPrefs.ollamaBaseUrl,
        geminiKey: String = NexaPrefs.geminiKey,
        ollamaReachable: Boolean = true
    ): ProviderStatusSnapshot {
        if (localModelEnabled && localModelInstalled) {
            return ProviderStatusSnapshot(
                activeTier = ProviderPriorityTier.LOCAL_GGUF,
                providerName = "On-Device llama.cpp (GGUF)",
                modelInstalled = true,
                offlineReady = true,
                statusDetail = "Active offline on-device GGUF brain."
            )
        }
        if (ollamaEnabled && ollamaUrl.isNotBlank() && ollamaReachable) {
            return ProviderStatusSnapshot(
                activeTier = ProviderPriorityTier.LOCAL_OLLAMA,
                providerName = "Local Ollama",
                modelInstalled = true,
                offlineReady = true,
                statusDetail = "Using owner-configured local Ollama server."
            )
        }
        if (geminiKey.isNotBlank()) {
            return ProviderStatusSnapshot(
                activeTier = ProviderPriorityTier.OWNER_EXTERNAL_API,
                providerName = "Owner-Configured External API",
                modelInstalled = false,
                offlineReady = false,
                statusDetail = "Using explicitly configured owner API key."
            )
        }
        return ProviderStatusSnapshot(
            activeTier = ProviderPriorityTier.OFFLINE_FALLBACK,
            providerName = "Offline Deterministic Core",
            modelInstalled = localModelInstalled,
            offlineReady = true,
            statusDetail = if (localModelInstalled) {
                "Local GGUF model is installed; enable Local Brain in Settings to use it."
            } else {
                "No local GGUF model installed. Import or download a GGUF model in Local Brain settings."
            }
        )
    }
}
