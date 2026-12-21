package ai.nexa.sherpaspike

import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig

/**
 * Compile-only proof for the pinned sherpa-onnx AAR's offline CTC API.
 *
 * The Omnilingual CTC candidate is an offline model, so this deliberately uses
 * OfflineRecognizer rather than OnlineRecognizer. PCM is supplied by NEXA's
 * existing microphone owner; this adapter never opens a microphone and remains
 * isolated from the production app module.
 */
internal object NexaSherpaSpikeAdapter {
    fun createRecognizer(
        modelConfig: OfflineModelConfig,
    ): OfflineRecognizer = OfflineRecognizer(
        assetManager = null,
        config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
            modelConfig = modelConfig,
        ),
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
