package ai.nexa.personal.audio

import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Opt-in offline utterance pipeline over PCM supplied by NEXA's existing microphone owner.
 *
 * This class deliberately does not create AudioRecord/NexaAudio. NexaWakeService remains the
 * sole microphone/session owner and forwards its 16 kHz mono PCM frames here. Completed
 * transcripts are routed by the service into the existing command handler. Passive wake/KWS
 * remains a separate engine and is intentionally disabled until a verified model is available.
 */
interface NexaWhisperEngine : AutoCloseable {
    fun load(modelFile: File)
    fun transcribe(pcm16kMono: ShortArray, language: String): String
}

class NexaWhisperOfflineSession(
    private val modelFile: File,
    private val language: String = "auto",
    private val onTranscript: (String) -> Unit,
    private val onError: (Throwable) -> Unit = {},
    private val runtime: NexaWhisperEngine = NexaWhisperRuntime()
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val buffer = NexaPcmUtteranceBuffer()
    private val dropped = AtomicLong(0)
    private val inference = ThreadPoolExecutor(
        1,
        1,
        0L,
        TimeUnit.MILLISECONDS,
        ArrayBlockingQueue(1),
        ThreadFactory { task ->
            Thread(task, "nexa-whisper-inference").apply { isDaemon = true }
        },
        ThreadPoolExecutor.AbortPolicy()
    )
    @Volatile private var started = false

    /** Number of completed utterances dropped because inference could not keep up. */
    val droppedUtteranceCount: Long
        get() = dropped.get()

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
            // Keep microphone capture real-time: at most one utterance waits behind inference.
            // Drop excess work rather than allowing an unbounded PCM/model-inference queue.
            dropped.incrementAndGet()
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
        // Let accepted inference finish before freeing its native context. Do not block
        // the microphone/service teardown thread while a potentially long decode completes.
        inference.shutdown()
        Thread({
            var interrupted = false
            try {
                // Do not free the native context while a queued/running decode still uses it.
                while (true) {
                    try {
                        if (inference.awaitTermination(1, TimeUnit.DAYS)) break
                    } catch (_: InterruptedException) {
                        interrupted = true
                    }
                }
            } finally {
                runtime.close()
                if (interrupted) Thread.currentThread().interrupt()
            }
        }, "nexa-whisper-release").apply { isDaemon = true }.start()
    }

    companion object {
        private val SUPPORTED_LANGUAGES = setOf("auto", "en", "hi", "as")
    }
}
