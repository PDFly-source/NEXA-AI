package ai.nexa.sherpaspike

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream

/**
 * Compile-only proof that the pinned sherpa-onnx AAR exposes the Kotlin API
 * needed by NEXA. This adapter accepts PCM from a caller; it never opens a mic.
 * It is deliberately not included in the production Android app module.
 */
internal object NexaSherpaSpikeAdapter {
    fun createRecognizer(
        context: Context,
        modelConfig: OnlineModelConfig,
    ): OnlineRecognizer = OnlineRecognizer(
        assetManager = context.assets,
        config = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
            modelConfig = modelConfig,
            enableEndpoint = true,
        ),
    )

    internal fun normalizePcm16(pcm16: ShortArray): FloatArray = FloatArray(pcm16.size) { index ->
        pcm16[index] / 32768.0f
    }

    fun acceptPcm16(
        recognizer: OnlineRecognizer,
        stream: OnlineStream,
        pcm16: ShortArray,
    ): String {
        val normalized = normalizePcm16(pcm16)
        stream.acceptWaveform(normalized, sampleRate = 16_000)
        while (recognizer.isReady(stream)) {
            recognizer.decode(stream)
        }
        return recognizer.getResult(stream).text
    }
}
