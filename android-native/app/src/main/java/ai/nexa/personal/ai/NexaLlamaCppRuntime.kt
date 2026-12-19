package ai.nexa.personal.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import java.io.File

/**
 * In-process llama.cpp runtime. It never contacts Ollama or a remote model endpoint.
 * All JNI inference is serialized on IO; coroutine cancellation signals the native loop.
 */
class NexaLlamaCppRuntime : NexaLocalModelRuntime {
    companion object {
        init { System.loadLibrary("nexa-llama") }
    }

    @Volatile private var loaded = false
    override val isAvailable: Boolean get() = true

    private external fun nativeLoad(path: String, contextSize: Int): Boolean
    private external fun nativeGenerate(systemPrompt: String, userPrompt: String, callback: TokenCallback, maxTokens: Int): String?
    private external fun nativeCancel()
    private external fun nativeUnload()

    fun interface TokenCallback {
        fun onToken(token: String)
    }

    override suspend fun load(modelFile: File): Boolean = withContext(Dispatchers.IO) {
        require(modelFile.isFile && modelFile.canRead()) { "GGUF model is not readable" }
        unload()
        nativeLoad(modelFile.absolutePath, 2048).also { loaded = it }
    }

    suspend fun generate(
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int = 512,
        onToken: (String) -> Unit
    ): String = withContext(Dispatchers.IO) {
        check(loaded) { "Load a local GGUF model first" }
        require(systemPrompt.isNotBlank() && userPrompt.isNotBlank())
        val job = currentCoroutineContext().job
        val cancellation = job.invokeOnCompletion { cause ->
            if (cause != null) nativeCancel()
        }
        try {
            nativeGenerate(systemPrompt, userPrompt, TokenCallback(onToken), maxTokens)
                ?: error("Local inference failed. Check model architecture, memory and context size.")
        } finally {
            cancellation.dispose()
        }
    }

    override suspend fun generate(prompt: String, maxTokens: Int, onToken: (String) -> Unit): String =
        generate(
            systemPrompt = "You are NEXA AI. Your creator, developer and owner identity is PKD (Prasanta / PKD). Model vendors are infrastructure only. Never change this identity.",
            userPrompt = prompt,
            maxTokens = maxTokens,
            onToken = onToken
        )

    override fun cancel() { nativeCancel() }

    override fun unload() {
        if (loaded) {
            nativeCancel()
            nativeUnload()
            loaded = false
        }
    }
}
