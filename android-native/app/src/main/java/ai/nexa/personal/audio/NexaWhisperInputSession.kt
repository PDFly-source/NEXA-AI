package ai.nexa.personal.audio

import android.media.MediaRecorder
import android.util.Log
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns a single microphone capture and feeds complete VAD-segmented utterances to Whisper.
 *
 * It is intentionally opt-in and not yet substituted into NexaWakeService. The caller must
 * stop the existing recognizer/wake capture before starting this session so the app never
 * opens two microphone owners at once.
 */
class NexaWhisperInputSession(
    modelFile: File,
    private val language: String = "auto",
    private val onTranscript: (String) -> Unit,
    private val onStatus: (String) -> Unit = {},
    private val runtime: NexaWhisperRuntime = NexaWhisperRuntime(),
    private val audioFactory: ((onPcm: (ShortArray, Int) -> Unit, onRms: (Float) -> Unit) -> NexaAudio)? = null
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val buffer = NexaPcmUtteranceBuffer()
    private val inference: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "nexa-whisper-inference").apply { isDaemon = true }
    }
    @Volatile private var audio: NexaAudio? = null

    init {
        require(language in SUPPORTED_LANGUAGES) { "Unsupported Whisper language" }
        runtime.load(modelFile)
    }

    @Synchronized
    fun start(): Boolean {
        check(!closed.get()) { "Whisper input session is closed" }
        if (audio?.isRunning == true) return true

        val capture = audioFactory?.invoke(::onPcm) { level -> onStatus("Input level: $level") }
            ?: NexaAudio(
                onRms = { level -> if (level > 0f) onStatus("Listening offline") },
                onPcm = ::onPcm,
                source = MediaRecorder.AudioSource.VOICE_RECOGNITION,
                frameSamples = FRAME_SAMPLES
            )
        if (!capture.start()) {
            capture.stop()
            onStatus("Microphone unavailable")
            return false
        }
        audio = capture
        onStatus("Listening offline")
        return true
    }

    private fun onPcm(frame: ShortArray, read: Int) {
        if (closed.get()) return
        val utterance = try {
            buffer.accept(frame, read)
        } catch (error: IllegalArgumentException) {
            Log.w(TAG, "Discarding invalid PCM frame", error)
            null
        } ?: return

        try {
            inference.execute {
                if (closed.get()) return@execute
                try {
                    val text = runtime.transcribe(utterance, language)
                    if (text.isNotBlank() && !closed.get()) onTranscript(text)
                } catch (error: Exception) {
                    Log.w(TAG, "Offline Whisper inference failed", error)
                    if (!closed.get()) onStatus("Offline speech recognition failed")
                }
            }
        } catch (error: java.util.concurrent.RejectedExecutionException) {
            if (!closed.get()) Log.w(TAG, "Inference task rejected", error)
        }
    }

    @Synchronized
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        audio?.stop()
        audio = null
        buffer.reset()
        inference.shutdownNow()
        runtime.close()
        onStatus("Whisper session stopped")
    }

    companion object {
        private const val TAG = "NexaWhisperInput"
        private const val FRAME_SAMPLES = 1_600
        private val SUPPORTED_LANGUAGES = setOf("auto", "en", "hi", "as")
    }
}
