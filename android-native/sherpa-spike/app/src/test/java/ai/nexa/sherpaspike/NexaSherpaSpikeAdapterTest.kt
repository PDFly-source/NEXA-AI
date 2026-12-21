package ai.nexa.sherpaspike

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class NexaSherpaSpikeAdapterTest {
    @Test
    fun omnilingualConfigUsesModelAndTokensPathsWithCpuGreedyDecode() {
        val config = NexaSherpaSpikeAdapter.buildOmnilingualConfig(
            modelPath = "/data/voice-pack/model.int8.onnx",
            tokensPath = "/data/voice-pack/tokens.txt",
        )

        assertEquals(16_000, config.featConfig.sampleRate)
        assertEquals(80, config.featConfig.featureDim)
        assertEquals("/data/voice-pack/model.int8.onnx", config.modelConfig.omnilingual.model)
        assertEquals("/data/voice-pack/tokens.txt", config.modelConfig.tokens)
        assertEquals(2, config.modelConfig.numThreads)
        assertEquals("cpu", config.modelConfig.provider)
        assertEquals("greedy_search", config.decodingMethod)
    }

    @Test
    fun omnilingualConfigRejectsMissingPathsAndUnsafeThreadCounts() {
        assertThrows(IllegalArgumentException::class.java) {
            NexaSherpaSpikeAdapter.buildOmnilingualConfig("", "/data/tokens.txt")
        }
        assertThrows(IllegalArgumentException::class.java) {
            NexaSherpaSpikeAdapter.buildOmnilingualConfig("/data/model.onnx", " ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            NexaSherpaSpikeAdapter.buildOmnilingualConfig(
                "/data/model.onnx", "/data/tokens.txt", numThreads = 0
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            NexaSherpaSpikeAdapter.buildOmnilingualConfig(
                "/data/model.onnx", "/data/tokens.txt", numThreads = 5
            )
        }
    }

    @Test
    fun pcm16NormalizationPreservesSilenceAndPolarity() {
        val normalized = NexaSherpaSpikeAdapter.normalizePcm16(
            shortArrayOf(0, Short.MAX_VALUE, Short.MIN_VALUE)
        )

        assertEquals(0.0f, normalized[0], 0.0f)
        assertEquals(Short.MAX_VALUE / 32768.0f, normalized[1], 0.0f)
        assertEquals(-1.0f, normalized[2], 0.0f)
    }

    @Test
    fun pcm16NormalizationKeepsFrameCountAndBounds() {
        val input = shortArrayOf(-16384, -1, 1, 16384)
        val normalized = NexaSherpaSpikeAdapter.normalizePcm16(input)

        assertEquals(input.size, normalized.size)
        normalized.forEach { sample ->
            assertEquals(true, sample >= -1.0f && sample < 1.0f)
        }
    }

    @Test
    fun emptyPcmProducesEmptyFloatBuffer() {
        assertEquals(0, NexaSherpaSpikeAdapter.normalizePcm16(shortArrayOf()).size)
    }
}
