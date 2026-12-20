package ai.nexa.personal.audio

import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Opt-in offline utterance pipeline over PCM supplied by NEXA's existing microphone owner.
 *
 * This class deliberately does not create AudioRecord/NexaAudio. NexaWakeService remains the
 * sole microphone/session owner and must forward its 16 kHz mono PCM frames here. Wake and
 * command routing are still not wired; this adapter only prevents a competing mic capture path.
 */
class NexaWhisperOfflineSession(
    private val modelFile: File,
    private val language: String = "auto",
    private val onTranscript: (String) -> Unit,
    private val onError: (Throwable) -> Unit = {}
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val buffer = NexaPcmUtteranceBuffer()
    private val inference: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "nexa-whisper-inference").apply { isDaemon = true }
    }
    private val runtime = NexaWhisperRuntime()
    @Volatile private var started = false

    init {
        require(language in SUPPORTED_LANGUAGES) { "Unsupported Whisper language code" }
    }

    /** Loads the one model. Microphone permission/capture belongs to NexaWakeService. */
    @Synchronized
    fun start(): Boolean {
        check(!closed.get()) { "Whisper session is already closed" }
        if (started) return true
        return try {
            runtime.load(modelFile)
            started = true
            true
        } catch (error: Throwable) {
            runtime.close()
            throw error
        }
    }

    /**
     * Feed frames from the already-running NexaAudio callback (16 kHz mono PCM16).
     * Call this from the single microphone owner; it never opens or takes ownership of a mic.
     */
    @Synchronized
    fun acceptPcmFrame(frame: ShortArray, read: Int) {
        if (!started || closed.get()) return
        val utterance = try {
            buffer.accept(frame, read)
        } catch (error: Throwable) {
            reportError(error)
            null
        } ?: return

        try {
            inference.execute {
                if (closed.get()) return@execute
                try {
                    val transcript = runtime.transcribe(utterance, language)
                    if (transcript.isNotBlank() && !closed.get()) onTranscript(transcript)
                } catch (error: Throwable) {
                    reportError(error)
                }
            }
        } catch (_: RejectedExecutionException) {
            // Session teardown won the race; discard this completed utterance safely.
        }
    }

    private fun reportError(error: Throwable) {
        if (!closed.get()) {
            try {
                onError(error)
            } catch (_: Throwable) {
                // Client callbacks must not terminate the audio capture thread.
            }
        }
    }

    @Synchronized
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        started = false
        buffer.reset()
        // Queue native destruction after any inference already accepted by the executor.
        // This avoids freeing the Whisper context while a transcription is in progress.
        try {
            inference.execute { runtime.close() }
        } catch (_: RejectedExecutionException) {
            runtime.close()
        } finally {
            inference.shutdown()
        }
    }

    companion object {
        private val SUPPORTED_LANGUAGES = setOf("auto", "en", "hi", "as")
    }
}
