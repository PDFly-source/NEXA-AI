package ai.nexa.personal.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaWakeMatchPolicyTest {
    @Test fun normalModeRequiresFullHeyNexaPhrase() {
        assertTrue(NexaWakeMatchPolicy.matches("hey nexa", "", "normal"))
        assertTrue(NexaWakeMatchPolicy.matches("", "hey nexa please", "normal"))
        assertFalse(NexaWakeMatchPolicy.matches("nexa", "", "normal"))
        assertFalse(NexaWakeMatchPolicy.matches("hello there", "", "normal"))
        assertFalse(NexaWakeMatchPolicy.matches("hey nexabyte", "", "normal"))
        assertFalse(NexaWakeMatchPolicy.matches("annexation", "", "normal"))
    }

    @Test fun highModeAcceptsShortNexaMatch() {
        assertTrue(NexaWakeMatchPolicy.matches("nexa", "", "high"))
        assertTrue(NexaWakeMatchPolicy.matches("", "hello nexa", "high"))
        assertFalse(NexaWakeMatchPolicy.matches("hello assistant", "", "high"))
        assertFalse(NexaWakeMatchPolicy.matches("nexabyte", "", "high"))
        assertFalse(NexaWakeMatchPolicy.matches("annexation", "", "high"))
    }

    @Test fun normalizesCaseAndWhitespace() {
        assertTrue(NexaWakeMatchPolicy.matches("HEY   NEXA", "", "normal"))
        assertTrue(NexaWakeMatchPolicy.matches("", "  Hey   Nexa  ", "normal"))
    }
}
