package ai.nexa.personal.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaPcmUtteranceBufferTest {
    private fun voiced(size: Int = 160) = ShortArray(size) { 2_000 }
    private fun silence(size: Int = 160) = ShortArray(size)

    @Test
    fun emitsCompleteUtteranceAfterTrailingSilenceWithPreRoll() {
        val buffer = NexaPcmUtteranceBuffer(
            preRollMs = 20,
            trailingSilenceMs = 30,
            minimumSpeechMs = 10,
            maximumUtteranceMs = 500
        )
        assertNull(buffer.accept(silence(), 160))
        assertNull(buffer.accept(voiced(), 160)) // starts speech and captures pre-roll
        assertNull(buffer.accept(voiced(), 160))
        assertNull(buffer.accept(silence(), 160))
        assertNull(buffer.accept(silence(), 160))
        val result = buffer.accept(silence(), 160)
        assertTrue(result != null)
        // 20 ms pre-roll + 10 ms voiced continuation + 30 ms trailing silence.
        assertEquals(960, result!!.size)
    }

    @Test
    fun resetsWhenSpeechIsTooShort() {
        val buffer = NexaPcmUtteranceBuffer(
            preRollMs = 0,
            trailingSilenceMs = 20,
            minimumSpeechMs = 30,
            maximumUtteranceMs = 500
        )
        assertNull(buffer.accept(voiced(), 160))
        assertNull(buffer.accept(silence(), 160))
        assertNull(buffer.accept(silence(), 160))
        assertNull(buffer.accept(voiced(), 160))
    }

    @Test
    fun enforcesMaximumUtteranceDuration() {
        val buffer = NexaPcmUtteranceBuffer(
            preRollMs = 0,
            trailingSilenceMs = 400,
            minimumSpeechMs = 10,
            maximumUtteranceMs = 30
        )
        assertNull(buffer.accept(voiced(), 160))
        assertNull(buffer.accept(voiced(), 160))
        val result = buffer.accept(voiced(), 160)
        assertEquals(480, result!!.size)
    }

    @Test
    fun rejectsInvalidFrameLengths() {
        val buffer = NexaPcmUtteranceBuffer()
        try {
            buffer.accept(ShortArray(10), 0)
            throw AssertionError("Expected invalid frame length to fail")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
