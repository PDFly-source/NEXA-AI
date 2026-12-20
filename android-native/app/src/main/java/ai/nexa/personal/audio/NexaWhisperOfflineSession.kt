package ai.nexa.personal.audio

import android.media.MediaRecorder
import java.io.File
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Opt-in offline utterance pipeline: one 16 kHz mic -> bounded VAD buffer -> one Whisper
 * context. The owner must ensure microphone permission and exclusive microphone ownership.
 *
 * This class is intentionally not wired into NexaWakeService yet. A reviewed model manifest,
 * command-routing policy, wake handoff, and Android 16 device QA are prerequisites.
 */
class NexaWhisperOfflineSession(
    private val modelFile: File,
    private val language: String = "auto",
    private val onTranscript: (String) -> Unit,
    private val onError: (Throwable) -> Unit = {},
    private val onAmplitude: (Float) -> Unit = {}
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val buffer = NexaPcmUtteranceBuffer()
    private val inference: ExecutorService = Executors.newSingleThreadExecutor { task ->
        Thread(task, "nexa-whisper-inference").apply { isDaemon = true }
    }
    private val runtime = NexaWhisperRuntime()
    private val microphone = NexaAudio(
        onRms = onAmplitude,
        onPcm = ::onPcmFrame,
        source = MediaRecorder.AudioSource.VOICE_RECOGNITION,
        frameSamples = FRAME_SAMPLES
    )
    @Volatile private var started = false

    init {
        require(language in SUPPORTED_LANGUAGES) { "Unsupported Whisper language code" }
    }

    @Synchronized
    fun start(): Boolean {
        check(!closed.get()) { "Whisper session is already closed" }
        if (started) return true
        return try {
            runtime.load(modelFile)
            if (!microphone.start()) {
                runtime.close()
                false
            } else {
                started = true
                true
            }
        } catch (error: Throwable) {
            runtime.close()
            throw error
        }
    }

    private fun onPcmFrame(frame: ShortArray, read: Int) {
        if (closed.get()) return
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
            // Session teardown won the race; discard this final frame safely.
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
        microphone.stop()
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
        started = false
    }

    companion object {
        private const val FRAME_SAMPLES = 320 // 20 ms at 16 kHz
        private val SUPPORTED_LANGUAGES = setOf("auto", "en", "hi", "as")
    }
}
