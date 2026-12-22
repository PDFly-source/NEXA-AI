package ai.nexa.personal.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaBargeInGateTest {
    @Test fun rejectsAudioDuringGracePeriod() {
        val gate = NexaBargeInGate()
        repeat(30) { assertFalse(gate.accept(0.95f, 899L)) }
    }

    @Test fun rejectsShortSpeakerEchoAndRequiresSustainedSpeech() {
        val gate = NexaBargeInGate()
        repeat(11) { assertFalse(gate.accept(0.90f, 1_200L)) }
        assertTrue(gate.accept(0.90f, 1_220L))
    }

    @Test fun lowFrameResetsConsecutiveSpeechCount() {
        val gate = NexaBargeInGate()
        repeat(6) { assertFalse(gate.accept(0.90f, 1_200L)) }
        assertFalse(gate.accept(0.10f, 1_220L))
        repeat(11) { assertFalse(gate.accept(0.90f, 1_240L)) }
        assertTrue(gate.accept(0.90f, 1_460L))
    }

    @Test fun rejectsNonFiniteLevels() {
        val gate = NexaBargeInGate()
        assertFalse(gate.accept(Float.NaN, 1_200L))
        assertFalse(gate.accept(Float.POSITIVE_INFINITY, 1_200L))
    }

    @Test fun resetsAfterAcceptedInterruption() {
        val gate = NexaBargeInGate()
        repeat(12) { gate.accept(0.90f, 1_200L + it * 20L) }
        repeat(11) { assertFalse(gate.accept(0.90f, 1_500L + it * 20L)) }
        assertTrue(gate.accept(0.90f, 1_720L))
    }
}
