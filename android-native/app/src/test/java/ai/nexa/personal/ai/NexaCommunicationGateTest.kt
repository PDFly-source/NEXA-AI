package ai.nexa.personal.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class NexaCommunicationGateTest {
    @Test fun explicitYesConsumesExactPendingAction() {
        val pending = NexaCommunicationGate.request("whatsapp", "Asha", "+919876543210", "Reached safely?", 1_000L)
        assertEquals(NexaCommunicationGate.Decision.CONFIRMED,
            NexaCommunicationGate.decide("Yes send", 2_000L).first)
        assertEquals("Asha", pending.contact)
        assertNull(NexaCommunicationGate.peek(2_001L))
    }

    @Test fun explicitCallConfirmationIsAccepted() {
        NexaCommunicationGate.request("call", "Home", "+911234567890", "", 1_000L)
        assertEquals(NexaCommunicationGate.Decision.CONFIRMED,
            NexaCommunicationGate.decide("Yes call", 2_000L).first)
    }

    @Test fun noCancelsAndConsumesPendingAction() {
        NexaCommunicationGate.request("whatsapp", "Asha", "1234567890", "Hello", 1_000L)
        assertEquals(NexaCommunicationGate.Decision.CANCELLED,
            NexaCommunicationGate.decide("No cancel", 2_000L).first)
        assertNull(NexaCommunicationGate.peek(2_001L))
    }

    @Test fun ambiguousSpeechNeverConfirms() {
        NexaCommunicationGate.request("call", "Home", "1234567890", "", 1_000L)
        assertEquals(NexaCommunicationGate.Decision.REJECTED,
            NexaCommunicationGate.decide("maybe later", 2_000L).first)
        assertNull(NexaCommunicationGate.peek(2_001L))
    }

    @Test fun expiredConfirmationNeverExecutes() {
        NexaCommunicationGate.request("call", "Home", "1234567890", "", 1_000L)
        assertEquals(NexaCommunicationGate.Decision.EXPIRED,
            NexaCommunicationGate.decide("yes call", 30_000L).first)
    }

    @Test fun newRequestReplacesOldPendingAction() {
        NexaCommunicationGate.request("call", "Old", "1111111111", "", 1_000L)
        NexaCommunicationGate.request("whatsapp", "New", "2222222222", "Exact text", 2_000L)
        val pending = NexaCommunicationGate.peek(2_001L)
        assertNotNull(pending)
        assertEquals("New", pending!!.contact)
        assertEquals("Exact text", pending.message)
    }

    @Test fun editedOrWrongPhraseDoesNotAuthorize() {
        NexaCommunicationGate.request("whatsapp", "Asha", "1234567890", "Old message", 1_000L)
        assertEquals(NexaCommunicationGate.Decision.REJECTED,
            NexaCommunicationGate.decide("send the other message", 2_000L).first)
    }
}
