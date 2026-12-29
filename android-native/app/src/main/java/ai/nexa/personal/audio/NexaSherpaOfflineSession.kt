package ai.nexa.personal.audio

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineStream
import java.io.File
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Offline IndicConformer/NeMo CTC session over PCM supplied by NEXA's existing microphone owner.
 *
 * This is ASR, not keyword spotting. It loads one language model lazily, only from a pack that
 * NexaSherpaModelPackStore has re-verified against its pinned manifest. It never opens a mic.
 */
class NexaSherpaOfflineSession(
    private val modelStore: NexaSherpaModelPackStore,
    private val manifest: NexaSherpaPackManifest,
    private val language: String,
    private val onTranscript: (String) -> Unit,
    private val onError: (Throwable) -> Unit = {},
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val buffer = NexaPcmUtteranceBuffer()
    private val dropped = AtomicLong(0)
    private val inference = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(1),
        ThreadFactory { task -> Thread(task, "nexa-sherpa-inference").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy()
    )
    @Volatile private var recognizer: OfflineRecognizer? = null
    @Volatile private var started = false

    init {
        require(language in SUPPORTED_LANGUAGES) { "Sherpa CTC language must be as, hi, or en" }
    }

    val droppedUtteranceCount: Long get() = dropped.get()

    @Synchronized
    fun start(): Boolean {
        check(!closed.get()) { "Sherpa session is already closed" }
        if (started) return true
        val pack = modelStore.verifiedPackDirectory(manifest)
            ?: throw IllegalStateException("A complete verified Sherpa model pack is not installed")
        val modelRelativePath = when (language) {
            "as" -> "as/model.int8.onnx"
            "hi" -> "hi/model.int8.onnx"
            else -> "en/model.int8.onnx"
        }
        val tokensRelativePath = if (language == "en") "en/tokens.txt" else "tokens.txt"
        val model = File(pack, modelRelativePath)
        val tokens = File(pack, tokensRelativePath)
        require(model.isFile && tokens.isFile) { "Verified language model or tokenizer is missing" }
        recognizer = createRecognizer(model, tokens)
        started = true
        return true
    }

    /** Feed the existing 16 kHz mono PCM16 NexaAudio frames; no second AudioRecord is created. */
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
                    val activeRecognizer = recognizer ?: return@execute
                    val stream: OfflineStream = activeRecognizer.createStream()
                    val transcript = try {
                        stream.acceptWaveform(normalizePcm16(utterance), sampleRate = SAMPLE_RATE)
                        activeRecognizer.decode(stream)
                        activeRecognizer.getResult(stream).text
                    } finally {
                        stream.release()
                    }
                    if (transcript.isNotBlank() && !closed.get()) onTranscript(transcript)
                } catch (error: Throwable) {
                    reportError(error)
                }
            }
        } catch (_: RejectedExecutionException) {
            dropped.incrementAndGet()
        }
    }

    private fun reportError(error: Throwable) {
        if (!closed.get()) try { onError(error) } catch (_: Throwable) { }
    }

    @Synchronized
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        started = false
        buffer.reset()
        inference.shutdown()
        Thread({
            var interrupted = false
            try {
                while (true) {
                    try {
                        if (inference.awaitTermination(1, TimeUnit.DAYS)) break
                    } catch (_: InterruptedException) {
                        interrupted = true
                    }
                }
            } finally {
                recognizer?.release()
                recognizer = null
                if (interrupted) Thread.currentThread().interrupt()
            }
        }, "nexa-sherpa-release").apply { isDaemon = true }.start()
    }

    private fun createRecognizer(modelFile: File, tokensFile: File): OfflineRecognizer {
        val model = OfflineModelConfig(
            nemo = OfflineNemoEncDecCtcModelConfig(model = modelFile.absolutePath),
            tokens = tokensFile.absolutePath,
            numThreads = 2,
            provider = "cpu",
        )
        return OfflineRecognizer(
            config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = FEATURE_DIM),
                modelConfig = model,
            ),
        )
    }

    private fun normalizePcm16(pcm16: ShortArray): FloatArray =
        FloatArray(pcm16.size) { index -> pcm16[index] / 32768.0f }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FEATURE_DIM = 80
        private val SUPPORTED_LANGUAGES = setOf("as", "hi", "en")
    }
}
