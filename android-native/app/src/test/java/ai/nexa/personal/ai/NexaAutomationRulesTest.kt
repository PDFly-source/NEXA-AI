package ai.nexa.personal.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaAutomationRulesTest {
    @Test fun parsesLegacyBatteryBelowRule() {
        val rule = NexaAutomationRules.parse("Battery saver|battery_below|30|Mute media")
        assertEquals(30, rule?.threshold)
        assertTrue(NexaAutomationRules.matches(rule!!, NexaRuleSnapshot(19, false)))
        assertFalse(NexaAutomationRules.matches(rule, NexaRuleSnapshot(30, false)))
    }

    @Test fun supportsBatteryAboveAndChargingTriggers() {
        val above = NexaAutomationRules.parse("Charge complete|battery_above|85|Unmute media")!!
        assertTrue(NexaAutomationRules.matches(above, NexaRuleSnapshot(90, true)))
        val charging = NexaAutomationRules.parse("Plugged in|charging|-|Volume 20 percent")!!
        assertTrue(NexaAutomationRules.matches(charging, NexaRuleSnapshot(40, true)))
        assertFalse(NexaAutomationRules.matches(charging, NexaRuleSnapshot(40, false)))
        val unplugged = NexaAutomationRules.parse("Unplugged|unplugged|-|Mute media")!!
        assertTrue(NexaAutomationRules.matches(unplugged, NexaRuleSnapshot(40, false, false)))
        // A fully charged device can be plugged in without actively charging.
        assertFalse(NexaAutomationRules.matches(unplugged, NexaRuleSnapshot(100, false, true)))
    }

    @Test fun distinguishesActionFailureFromSuccess() {
        assertTrue(NexaAutomationRules.isFailureResult(null))
        assertTrue(NexaAutomationRules.isFailureResult(""))
        assertTrue(NexaAutomationRules.isFailureResult("Permission or hardware is unavailable."))
        assertTrue(NexaAutomationRules.isFailureResult("Action failed: error"))
        assertFalse(NexaAutomationRules.isFailureResult("Media volume updated."))
        assertFalse(NexaAutomationRules.isFailureResult("Flashlight on."))
    }

    @Test fun failureClassifierRejectsUnavailableAndErrorResponses() {
        assertTrue(NexaAutomationRules.isFailureResult(null))
        assertTrue(NexaAutomationRules.isFailureResult(""))
        assertTrue(NexaAutomationRules.isFailureResult("Permission or hardware is unavailable."))
        assertTrue(NexaAutomationRules.isFailureResult("Action failed with error"))
        assertFalse(NexaAutomationRules.isFailureResult("Media volume updated."))
        assertFalse(NexaAutomationRules.isFailureResult("Flashlight on."))
    }

    @Test fun rejectsInvalidRulesAndEncodesNonBatteryTriggers() {
        assertNull(NexaAutomationRules.parse("bad|battery_below|200|Mute media"))
        assertNull(NexaAutomationRules.parse("bad|unknown|-|Mute media"))
        assertEquals("Charging|charging|-|Mute media",
            NexaAutomationRules.encode("Charging", NexaAutomationRules.CHARGING, null, "Mute media"))
    }
}
