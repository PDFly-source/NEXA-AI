package ai.nexa.personal.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NexaNameExtractorTest {
    @Test fun capturesExplicitPreferredName() {
        assertEquals("PKD", NexaNameExtractor.extract("Call me PKD"))
        assertEquals("Prasanta", NexaNameExtractor.extract("My name is Prasanta"))
        assertEquals("PKD", NexaNameExtractor.extract("মোক PKD বুলি মাতিবা"))
    }

    @Test fun capturesClearGreetingVocative() {
        assertEquals("PKD", NexaNameExtractor.extract("Hi ki khbr PKD tmr ankee"))
    }

    @Test fun ignoresOrdinaryGreetingAndGenericVocatives() {
        assertNull(NexaNameExtractor.extract("Hi, how are you today?"))
        assertNull(NexaNameExtractor.extract("Hello bro your phone is nice"))
        assertNull(NexaNameExtractor.extract("Hey NEXA"))
    }
}
