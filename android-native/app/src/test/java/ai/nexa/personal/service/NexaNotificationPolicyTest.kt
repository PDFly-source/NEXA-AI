package ai.nexa.personal.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaNotificationPolicyTest {
    @Test fun capturesOnlyWhenTheMatchingFeatureIsEnabled() {
        assertFalse(NexaNotificationPolicy.shouldCapture(false, false, false))
        assertFalse(NexaNotificationPolicy.shouldCapture(false, false, true))
        assertFalse(NexaNotificationPolicy.shouldCapture(false, true, false))
        assertTrue(NexaNotificationPolicy.shouldCapture(false, true, true))
        assertTrue(NexaNotificationPolicy.shouldCapture(true, false, false))
        assertTrue(NexaNotificationPolicy.shouldCapture(true, false, true))
    }

    @Test fun rejectsStaleFutureAndNonCallNotifications() {
        val now = 1_000_000L
        assertTrue(NexaNotificationPolicy.isFreshCall(true, now - 120_000L, now))
        assertTrue(NexaNotificationPolicy.isFreshCall(true, now, now))
        assertFalse(NexaNotificationPolicy.isFreshCall(true, now - 120_001L, now))
        assertFalse(NexaNotificationPolicy.isFreshCall(true, now + 1L, now))
        assertFalse(NexaNotificationPolicy.isFreshCall(false, now, now))
    }

    @Test fun supportsExplicitFreshnessWindow() {
        assertTrue(NexaNotificationPolicy.isFreshCall(true, 9_000L, 10_000L, 1_000L))
        assertFalse(NexaNotificationPolicy.isFreshCall(true, 8_999L, 10_000L, 1_000L))
    }
}
