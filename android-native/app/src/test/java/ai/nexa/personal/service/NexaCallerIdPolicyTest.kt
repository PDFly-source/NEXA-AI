package ai.nexa.personal.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaCallerIdPolicyTest {
    @Test
    fun callerNumberIsPublishedOnlyWhenFeatureAndSystemRoleAreEnabled() {
        assertTrue(NexaCallerIdPolicy.shouldPublish(enabled = true, roleHeld = true))
        assertFalse(NexaCallerIdPolicy.shouldPublish(enabled = true, roleHeld = false))
        assertFalse(NexaCallerIdPolicy.shouldPublish(enabled = false, roleHeld = true))
        assertFalse(NexaCallerIdPolicy.shouldPublish(enabled = false, roleHeld = false))
    }

    @Test
    fun unknownAndBlankNumbersNeverBecomeFakeCallerIds() {
        assertEquals("Incoming call · number unavailable", NexaCallerIdPolicy.status(null))
        assertEquals("Incoming call · number unavailable", NexaCallerIdPolicy.status(""))
        assertEquals("Incoming call · number unavailable", NexaCallerIdPolicy.status("   "))
    }

    @Test
    fun realNumberIsShownWithoutChangingIt() {
        assertEquals("Incoming caller: +919876543210", NexaCallerIdPolicy.status("+919876543210"))
    }

    @Test
    fun defaultDecisionAlwaysAllowsCallAndPreservesSystemLogAndNotification() {
        val decision = NexaCallerIdPolicy.decision()
        assertFalse(decision.disallowCall)
        assertFalse(decision.rejectCall)
        assertFalse(decision.skipCallLog)
        assertFalse(decision.skipNotification)
    }
}
