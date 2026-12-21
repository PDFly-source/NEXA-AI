package ai.nexa.personal.audio

import java.io.File

/**
 * Serialized JNI owner for the single NEXA ONE multilingual Whisper model.
 *
 * This runtime is deliberately not wired into NexaWakeService yet. The model artifact,
 * wake/command routing, lifecycle policy, and device performance gates remain separate work.
 */
class NexaWhisperRuntime : NexaWhisperEngine {
    private var nativeHandle: Long = 0L

    val isLoaded: Boolean
        @Synchronized get() = nativeHandle != 0L

    @Synchronized
    override fun load(modelFile: File) {
        require(modelFile.isFile && modelFile.canRead()) { "Whisper model file is unavailable" }
        if (nativeHandle != 0L) return
        nativeHandle = nativeCreate(modelFile.absolutePath)
        check(nativeHandle != 0L) { "Whisper native runtime returned an invalid handle" }
    }

    /**
     * Transcribes one complete 16 kHz mono PCM utterance. Use "auto" for multilingual
     * detection or an explicit supported language code. Calls are serialized natively.
     */
    @Synchronized
    override fun transcribe(pcm16kMono: ShortArray, language: String): String {
        check(nativeHandle != 0L) { "Whisper model has not been loaded" }
        require(pcm16kMono.isNotEmpty()) { "Audio utterance is empty" }
        require(pcm16kMono.size <= MAX_SAMPLES) { "Audio utterance exceeds 30 seconds" }
        require(language in SUPPORTED_LANGUAGES) { "Unsupported language code" }
        return nativeTranscribe(nativeHandle, pcm16kMono, language).orEmpty().trim()
    }

    @Synchronized
    override fun close() {
        val handle = nativeHandle
        nativeHandle = 0L
        if (handle != 0L) nativeDestroy(handle)
    }

    private external fun nativeCreate(modelPath: String): Long
    private external fun nativeTranscribe(handle: Long, pcm: ShortArray, language: String): String?
    private external fun nativeDestroy(handle: Long)

    companion object {
        private const val MAX_SAMPLES = 30 * 16_000
        private val SUPPORTED_LANGUAGES = setOf("auto", "en", "hi", "as")

        init {
            System.loadLibrary("nexa-whisper")
        }
    }
}
