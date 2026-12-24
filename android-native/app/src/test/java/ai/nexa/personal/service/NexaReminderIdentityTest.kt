package ai.nexa.personal.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaReminderIdentityTest {
    @Test fun identityIsStableForSameReminderText() {
        assertEquals(
            NexaReminderIdentity.uri("Pay electricity bill"),
            NexaReminderIdentity.uri("Pay electricity bill")
        )
    }

    @Test fun differentReminderTextHasDifferentIdentity() {
        assertNotEquals(
            NexaReminderIdentity.uri("Pay electricity bill"),
            NexaReminderIdentity.uri("Pay water bill")
        )
    }

    @Test fun notificationIdIsStableAndTextSpecific() {
        assertEquals(
            NexaReminderIdentity.notificationId("Pay rent"),
            NexaReminderIdentity.notificationId("Pay rent")
        )
        assertNotEquals(
            NexaReminderIdentity.notificationId("Pay rent"),
            NexaReminderIdentity.notificationId("Pay bills")
        )
    }

    @Test fun identityIsSha256SizedAndNamespaced() {
        val identity = NexaReminderIdentity.uri("মোৰ reminder")
        assertTrue(identity.startsWith("nexa-reminder://schedule/"))
        assertEquals(64, identity.substringAfterLast('/').length)
    }
}
