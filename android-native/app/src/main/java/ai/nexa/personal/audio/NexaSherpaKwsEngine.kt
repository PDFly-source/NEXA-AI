package ai.nexa.personal.audio

import ai.nexa.personal.service.NexaKwsEngine
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import java.io.File
import kotlin.math.sqrt

/**
 * Pure-offline Sherpa-ONNX Zipformer keyword spotter for "Hey NEXA".
 *
 * Does not own or open a microphone: NexaWakeService feeds 16 kHz mono PCM16 frames from
 * NexaAudio into acceptPcmFrame(). Includes RMS floor gating and cooldown debouncing to
 * prevent false triggers on background noise or trailing syllables.
 */
class NexaSherpaKwsEngine(
    private val modelDir: File,
    private val sensitivity: String = "normal",
    private val manifest: NexaKwsManifest = NexaKwsManifest(),
    private val onTrace: ((String) -> Unit)? = null,
    private val onStats: ((frames: Long, decodes: Long, lastKeyword: String) -> Unit)? = null
) : NexaKwsEngine {

    private var spotter: KeywordSpotter? = null
    private var stream: OnlineStream? = null
    private var onWakeCallback: (() -> Unit)? = null
    private var onFailureCallback: ((Throwable) -> Unit)? = null
    @Volatile private var running = false
    @Volatile private var lastTriggerMs = 0L
    @Volatile private var lastSpeechAtMs = 0L
    @Volatile private var tracedFirstPcm = false
    @Volatile private var tracedFirstDecode = false
    @Volatile private var framesCount = 0L
    @Volatile private var decodesCount = 0L
    @Volatile private var lastKeyword = ""

    @Synchronized
    override fun start(onWake: () -> Unit, onFailure: (Throwable) -> Unit) {
        if (running) return
        onWakeCallback = onWake
        onFailureCallback = onFailure

        val encoder = File(modelDir, manifest.encoderFile)
        val decoder = File(modelDir, manifest.decoderFile)
        val joiner = File(modelDir, manifest.joinerFile)
        val tokens = File(modelDir, manifest.tokensFile)
        val keywords = File(modelDir, NexaKwsModelStore.KEYWORDS_FILE)

        require(encoder.isFile && decoder.isFile && joiner.isFile && tokens.isFile && keywords.isFile) {
            "Verified Hey NEXA KWS model files are missing"
        }
        val validTokens = NexaKwsModelStore.parseTokensFile(tokens)
        val kwCheck = NexaKwsModelStore.validateKeywordsContent(keywords.readText(Charsets.UTF_8), validTokens)
        require(kwCheck.valid) {
            "Incompatible Hey NEXA keywords.txt: ${kwCheck.reason}"
        }

        val (score, threshold) = sensitivityParams(sensitivity)
        val transducer = OnlineTransducerModelConfig(
            encoder = encoder.absolutePath,
            decoder = decoder.absolutePath,
            joiner = joiner.absolutePath
        )
        val modelConfig = OnlineModelConfig(
            transducer = transducer,
            tokens = tokens.absolutePath,
            numThreads = 1,
            debug = false,
            provider = "cpu",
            modelType = "zipformer2"
        )
        val config = KeywordSpotterConfig(
            featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = FEATURE_DIM),
            modelConfig = modelConfig,
            maxActivePaths = 4,
            keywordsFile = keywords.absolutePath,
            keywordsScore = score,
            keywordsThreshold = threshold,
            numTrailingBlanks = 1
        )
        onTrace?.invoke("CREATING_SPOTTER")
        val instance = KeywordSpotter(assetManager = null, config = config)
        val createdStream = instance.createStream()
        spotter = instance
        stream = createdStream
        framesCount = 0L
        decodesCount = 0L
        lastKeyword = ""
        running = true
        onTrace?.invoke("SPOTTER_READY")
    }

    /** Feed 16 kHz mono PCM16 frames from NexaAudio. */
    @Synchronized
    fun acceptPcmFrame(pcm: ShortArray, read: Int) {
        if (!running || read <= 0) return
        val activeSpotter = spotter ?: return
        val activeStream = stream ?: return
        try {
            if (!tracedFirstPcm) {
                tracedFirstPcm = true
                onTrace?.invoke("FIRST_PCM_ACCEPT")
            }
            framesCount++
            val samples = FloatArray(read) { i -> pcm[i] / 32768.0f }
            val now = System.currentTimeMillis()
            val rms = rmsOf(samples)
            if (rms >= MIN_SPEECH_RMS) {
                lastSpeechAtMs = now
            }
            activeStream.acceptWaveform(samples, sampleRate = SAMPLE_RATE)
            while (activeSpotter.isReady(activeStream)) {
                if (!tracedFirstDecode) {
                    tracedFirstDecode = true
                    onTrace?.invoke("FIRST_DECODE")
                }
                decodesCount++
                activeSpotter.decode(activeStream)
                val result = activeSpotter.getResult(activeStream)
                val detected = result.keyword.trim()
                if (detected.isNotEmpty()) {
                    lastKeyword = detected
                    onTrace?.invoke("WAKE_RESET")
                    onStats?.invoke(framesCount, decodesCount, lastKeyword)
                    activeSpotter.reset(activeStream)
                    if (shouldTrigger(rms, now, lastTriggerMs, lastSpeechAtMs)) {
                        lastTriggerMs = now
                        onWakeCallback?.invoke()
                        break
                    }
                }
            }
            if (framesCount % 5L == 0L) {
                onStats?.invoke(framesCount, decodesCount, lastKeyword)
            }
        } catch (t: Throwable) {
            onFailureCallback?.invoke(t)
        }
    }

    @Synchronized
    override fun stop() {
        running = false
        stream?.release()
        stream = null
        spotter?.release()
        spotter = null
    }

    override fun close() = stop()

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FEATURE_DIM = 80
        const val COOLDOWN_MS = 1_800L
        const val MIN_SPEECH_RMS = 0.0025f
        const val RECENT_SPEECH_WINDOW_MS = 1_500L

        internal fun sensitivityParams(sensitivity: String): Pair<Float, Float> = when (sensitivity) {
            "high" -> 2.6f to 0.03f
            "low" -> 1.6f to 0.18f
            else -> 2.2f to 0.08f
        }

        internal fun shouldTrigger(
            rms: Float,
            nowMs: Long,
            lastTriggerMs: Long,
            lastSpeechAtMs: Long = 0L
        ): Boolean {
            val hadRecentSpeech = rms >= MIN_SPEECH_RMS || (nowMs - lastSpeechAtMs) in 0L..RECENT_SPEECH_WINDOW_MS
            return hadRecentSpeech && (nowMs - lastTriggerMs) >= COOLDOWN_MS
        }

        internal fun rmsOf(samples: FloatArray): Float {
            if (samples.isEmpty()) return 0f
            var sum = 0.0
            for (s in samples) sum += s * s
            return sqrt(sum / samples.size).toFloat()
        }
    }
}
