package ai.nexa.personal

import ai.nexa.personal.audio.NexaKwsDownloadManager
import ai.nexa.personal.audio.NexaMainVoice
import ai.nexa.personal.core.NexaBatteryIntelligence
import ai.nexa.personal.service.CallShieldVerdict
import ai.nexa.personal.service.NexaCallScreeningService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaPhase8Test {

    @Test
    fun heyNexaActivationRequiresModelMicAndNotificationPermissions() {
        assertFalse(NexaKwsDownloadManager.activationAllowed(modelReady = false, micGranted = true, notifGranted = true))
        assertFalse(NexaKwsDownloadManager.activationAllowed(modelReady = true, micGranted = false, notifGranted = true))
        assertFalse(NexaKwsDownloadManager.activationAllowed(modelReady = true, micGranted = true, notifGranted = false))
        assertTrue(NexaKwsDownloadManager.activationAllowed(modelReady = true, micGranted = true, notifGranted = true))
    }

    @Test
    fun callShieldNeverBlocksEmergencyOrBlankNumbersAndNormalizes() {
        assertEquals(CallShieldVerdict.ALLOW, NexaCallScreeningService.evaluateCall("112"))
        assertEquals(CallShieldVerdict.ALLOW, NexaCallScreeningService.evaluateCall("911"))
        assertEquals(CallShieldVerdict.ALLOW, NexaCallScreeningService.evaluateCall("   "))
        assertEquals("+919876543210", NexaCallScreeningService.normalizeNumber("+91 98765-43210"))
    }

    @Test
    fun mainVoiceSignatureIsDeterministicAcrossSurfaces() {
        val sig = NexaMainVoice.currentVoiceSignature("hi-IN", "female", "female_sweet")
        assertEquals("hi-IN:female:female_sweet", sig)
        assertEquals(
            NexaMainVoice.currentVoiceSignature("as-IN", "male", "male_calm"),
            NexaMainVoice.currentVoiceSignature("as-IN", "male", "male_calm")
        )
    }

    @Test
    fun batteryIntelligenceLowBatteryAlertRespectsThresholdHysteresisChargingMuteAndCooldown() {
        val now = 2_000_000L
        val thirtyOneMinAgo = now - (31 * 60_000L)
        val fiveMinAgo = now - (5 * 60_000L)

        // Triggers when dropping below 20% while discharging, enabled, unmuted, outside cooldown
        assertTrue(
            NexaBatteryIntelligence.shouldTriggerLowBatteryAlert(
                percent = 19,
                charging = false,
                threshold = 20,
                enabled = true,
                muted = false,
                wasBelow = false,
                lastAlertMs = 0L,
                nowMs = now
            )
        )

        // Cooldown active while already below threshold -> do not repeat
        assertFalse(
            NexaBatteryIntelligence.shouldTriggerLowBatteryAlert(
                percent = 18,
                charging = false,
                threshold = 20,
                enabled = true,
                muted = false,
                wasBelow = true,
                lastAlertMs = fiveMinAgo,
                nowMs = now
            )
        )

        // Cooldown elapsed -> allowed again
        assertTrue(
            NexaBatteryIntelligence.shouldTriggerLowBatteryAlert(
                percent = 18,
                charging = false,
                threshold = 20,
                enabled = true,
                muted = false,
                wasBelow = true,
                lastAlertMs = thirtyOneMinAgo,
                nowMs = now
            )
        )

        // Charging, muted, or disabled -> never alert
        assertFalse(
            NexaBatteryIntelligence.shouldTriggerLowBatteryAlert(15, true, 20, true, false, false, 0L, now)
        )
        assertFalse(
            NexaBatteryIntelligence.shouldTriggerLowBatteryAlert(15, false, 20, true, true, false, 0L, now)
        )
        assertFalse(
            NexaBatteryIntelligence.shouldTriggerLowBatteryAlert(15, false, 20, false, false, false, 0L, now)
        )
    }

    @Test
    fun batteryIntelligenceFormatsMultilingualLowBatteryWarnings() {
        val en = NexaBatteryIntelligence.formatLowBatteryAnnouncement(18, 20, "en-IN")
        val hi = NexaBatteryIntelligence.formatLowBatteryAnnouncement(18, 20, "hi-IN")
        val asMsg = NexaBatteryIntelligence.formatLowBatteryAnnouncement(18, 20, "as-IN")

        assertTrue(en.contains("18 percent"))
        assertTrue(hi.contains("18"))
        assertTrue(asMsg.contains("18 percent"))
    }
}
