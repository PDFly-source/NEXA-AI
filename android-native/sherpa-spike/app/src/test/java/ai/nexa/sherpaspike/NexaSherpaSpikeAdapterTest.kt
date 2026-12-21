package ai.nexa.sherpaspike

import org.junit.Assert.assertEquals
import org.junit.Test

class NexaSherpaSpikeAdapterTest {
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
