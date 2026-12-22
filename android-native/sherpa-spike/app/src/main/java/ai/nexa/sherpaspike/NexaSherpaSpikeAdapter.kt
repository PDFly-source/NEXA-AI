package ai.nexa.sherpaspike

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineOmnilingualAsrCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig

/**
 * Compile-only proof for the pinned sherpa-onnx AAR's offline Omnilingual CTC API.
 *
 * PCM is supplied by NEXA's existing microphone owner. This adapter never opens a
 * microphone and remains isolated from the production app module.
 */
internal object NexaSherpaSpikeAdapter {
    internal fun buildOmnilingualConfig(
        modelPath: String,
        tokensPath: String,
        numThreads: Int = 2,
    ): OfflineRecognizerConfig {
        require(modelPath.isNotBlank()) { "Omnilingual model path is required" }
        require(tokensPath.isNotBlank()) { "Omnilingual tokens path is required" }
        require(numThreads in 1..4) { "CPU thread count must be between 1 and 4" }

        return OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
            modelConfig = OfflineModelConfig(
                omnilingual = OfflineOmnilingualAsrCtcModelConfig(model = modelPath),
                tokens = tokensPath,
                numThreads = numThreads,
                provider = "cpu",
            ),
            decodingMethod = "greedy_search",
        )
    }

    fun createOmnilingualRecognizer(
        modelPath: String,
        tokensPath: String,
        numThreads: Int = 2,
    ): OfflineRecognizer = OfflineRecognizer(
        assetManager = null,
        config = buildOmnilingualConfig(modelPath, tokensPath, numThreads),
    )

    internal fun normalizePcm16(pcm16: ShortArray): FloatArray = FloatArray(pcm16.size) { index ->
        pcm16[index] / 32768.0f
    }

    fun transcribePcm16(
        recognizer: OfflineRecognizer,
        pcm16: ShortArray,
    ): String {
        require(pcm16.isNotEmpty()) { "PCM utterance must not be empty" }
        val stream = recognizer.createStream()
        try {
            stream.acceptWaveform(normalizePcm16(pcm16), sampleRate = 16_000)
            recognizer.decode(stream)
            return recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
    }
}
