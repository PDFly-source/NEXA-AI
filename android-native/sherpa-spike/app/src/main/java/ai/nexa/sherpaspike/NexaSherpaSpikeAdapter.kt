package ai.nexa.sherpaspike

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineNemoEncDecCtcModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineStream

/**
 * Compile-only proof for the OfflineRecognizer API used by the selected
 * IndicConformer/NeMo CTC candidates. It accepts caller-owned PCM and never
 * opens a microphone. This spike is not included in the production app module.
 */
internal object NexaSherpaSpikeAdapter {
    fun createNemoCtcRecognizer(modelPath: String, tokensPath: String): OfflineRecognizer {
        require(modelPath.isNotBlank()) { "Model path is required" }
        require(tokensPath.isNotBlank()) { "Tokens path is required" }
        val model = OfflineModelConfig(
            nemo = OfflineNemoEncDecCtcModelConfig(model = modelPath),
            tokens = tokensPath,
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

    internal fun normalizePcm16(pcm16: ShortArray): FloatArray = FloatArray(pcm16.size) { index ->
        pcm16[index] / 32768.0f
    }

    fun transcribe(
        recognizer: OfflineRecognizer,
        pcm16: ShortArray,
    ): String {
        require(pcm16.isNotEmpty()) { "PCM utterance must not be empty" }
        val stream: OfflineStream = recognizer.createStream()
        return try {
            stream.acceptWaveform(normalizePcm16(pcm16), sampleRate = SAMPLE_RATE)
            recognizer.decode(stream)
            recognizer.getResult(stream).text
        } finally {
            stream.release()
        }
    }

    const val SAMPLE_RATE = 16_000
    const val FEATURE_DIM = 80
}
