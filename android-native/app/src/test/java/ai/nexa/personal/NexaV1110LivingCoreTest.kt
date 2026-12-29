package ai.nexa.personal

import ai.nexa.personal.ai.NexaTools
import ai.nexa.personal.core.NexaState
import ai.nexa.personal.core.NexaUnifiedCapabilityRegistry
import ai.nexa.personal.power.AssameseLanguageBridge
import ai.nexa.personal.power.MoneyGuardianEngine
import ai.nexa.personal.power.NexaDetectedLanguage
import ai.nexa.personal.power.NexaUniversalAppAgent
import ai.nexa.personal.service.NexaAlarmVoiceParser
import ai.nexa.personal.ui.NexaHomeTelemetry
import ai.nexa.personal.ui.NexaOrbLivingState
import ai.nexa.personal.ui.mapNexaStateToLivingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaV1110LivingCoreTest {

    @Test
    fun multilingualAlarmAndReminderNormalization_handlesAssameseHindiEnglish() {
        val en = NexaAlarmVoiceParser.parseClockTimeDetailed("Set alarm for 7 AM")
        assertNotNull(en)
        assertEquals(7, en!!.hour24)
        assertFalse(en.isAmbiguousAmPm)

        val hi = NexaAlarmVoiceParser.parseClockTimeDetailed("Kal subah 7 baje alarm lagao")
        assertNotNull(hi)
        assertEquals(7, hi!!.hour24)
        assertFalse(hi.isAmbiguousAmPm)

        val asRoman = NexaAlarmVoiceParser.parseClockTimeDetailed("Kali puwa 7 tat alarm logua")
        assertNotNull(asRoman)
        assertEquals(7, asRoman!!.hour24)
        assertFalse(asRoman.isAmbiguousAmPm)

        val asNight = NexaAlarmVoiceParser.parseClockTimeDetailed("আজি ৰাতি ৯ বজাত ফোন কৰিবলৈ মনত পেলাবা")
        assertNotNull(asNight)
        assertEquals(21, asNight!!.hour24)
        assertFalse(asNight.isAmbiguousAmPm)

        val asMorning = NexaAlarmVoiceParser.parseClockTimeDetailed("প্ৰতিদিনে পুৱা ৬ বজাত এলাৰ্ম দিবা")
        assertNotNull(asMorning)
        assertEquals(6, asMorning!!.hour24)
        assertFalse(asMorning.isAmbiguousAmPm)

        val asCancelNorm = NexaAlarmVoiceParser.normalizeMultilingual("৭ বজাৰ alarm cancel কৰা")
        assertTrue(asCancelNorm.contains("7"))
        assertTrue(asCancelNorm.contains("alarm"))
        assertTrue(asCancelNorm.contains("cancel"))

        val asRelHourNorm = NexaAlarmVoiceParser.normalizeMultilingual("এঘণ্টাৰ পিছত ঔষধ খাবলৈ মনত পেলাবা")
        assertTrue(asRelHourNorm.contains("1 hour"))
        assertTrue(asRelHourNorm.contains("after"))
        assertTrue(asRelHourNorm.contains("medicine"))

        val hiRelMinNorm = NexaAlarmVoiceParser.normalizeMultilingual("Ek minute baad mujhe test reminder dena")
        assertTrue(hiRelMinNorm.contains("1 minute after"))

        val repeatParsed = NexaAlarmVoiceParser.parseClockTimeDetailed("Repeat every day at 6 AM")
        assertNotNull(repeatParsed)
        assertEquals(6, repeatParsed!!.hour24)
        assertFalse(repeatParsed.isAmbiguousAmPm)
    }

    @Test
    fun clockParser_detectsAmPmAmbiguity_insteadOfGuessing() {
        val ambiguous = NexaAlarmVoiceParser.parseClockTimeDetailed("Set alarm for 7")
        assertNotNull(ambiguous)
        assertTrue(ambiguous!!.isAmbiguousAmPm)
    }

    @Test
    fun liveToolsSchema_includesReminderAndAlarmParity() {
        val names = NexaTools.names()
        assertTrue(names.contains(NexaTools.SET_ALARM))
        assertTrue(names.contains(NexaTools.CREATE_REMINDER))
        assertTrue(names.contains(NexaTools.LIST_REMINDERS))
        assertTrue(names.contains(NexaTools.CANCEL_ALARM))
        assertTrue(names.contains(NexaTools.SNOOZE_ALARM))
        assertTrue(names.contains(NexaTools.SET_TIMER))
        val cap = NexaUnifiedCapabilityRegistry.findByIdOrAlias("create_reminder")
        assertNotNull(cap)
        assertEquals("reminder_alarm_voice", cap!!.id)
    }

    @Test
    fun unifiedCapabilityRegistry_coversAll30PowersAndIdempotency() {
        val powers = NexaUnifiedCapabilityRegistry.capabilities.mapNotNull { it.powerNumber }.toSet()
        for (p in 1..30) {
            assertTrue("Missing Power $p", powers.contains(p))
        }

        val match = NexaUnifiedCapabilityRegistry.resolveIntent("Set alarm for 7 AM")
        assertEquals("reminder_alarm_voice", match.capability?.id)
        assertFalse(match.needsClarification)

        val lowConf = NexaUnifiedCapabilityRegistry.resolveIntent("   ")
        assertTrue(lowConf.needsClarification)

        NexaUnifiedCapabilityRegistry.clearDedupCacheForTest()
        assertFalse(NexaUnifiedCapabilityRegistry.isDuplicateCommand("cmd1:set_alarm:7am", 1000L))
        assertTrue(NexaUnifiedCapabilityRegistry.isDuplicateCommand("cmd1:set_alarm:7am", 2000L))
        assertFalse(NexaUnifiedCapabilityRegistry.isDuplicateCommand("cmd1:set_alarm:7am", 8000L))
    }

    @Test
    fun orbLivingStates_andGreetingMapping_areDeterministic() {
        assertEquals(NexaOrbLivingState.IDLE, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE))
        assertEquals(NexaOrbLivingState.LISTENING, mapNexaStateToLivingState(NexaState.ACTIVE_LISTENING))
        assertEquals(NexaOrbLivingState.THINKING, mapNexaStateToLivingState(NexaState.THINKING_OR_EXECUTING))
        assertEquals(NexaOrbLivingState.SPEAKING, mapNexaStateToLivingState(NexaState.SPEAKING_WITH_BARGE_IN))
        assertEquals(NexaOrbLivingState.EXECUTING, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, executing = true))
        assertEquals(NexaOrbLivingState.OFFLINE, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, isOffline = true))
        assertEquals(NexaOrbLivingState.ERROR, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, isError = true))
        assertEquals(NexaOrbLivingState.SUCCESS, mapNexaStateToLivingState(NexaState.PASSIVE_WAKE, isSuccess = true))

        assertEquals("Good morning", NexaHomeTelemetry.greetingForHour(8))
        assertEquals("Good afternoon", NexaHomeTelemetry.greetingForHour(14))
        assertEquals("Good evening", NexaHomeTelemetry.greetingForHour(19))
        assertEquals("Good night", NexaHomeTelemetry.greetingForHour(23))
    }

    @Test
    fun power30AssameseBridge_andSafetyGates_workCorrectly() {
        assertEquals(NexaDetectedLanguage.ASSAMESE_SCRIPT, AssameseLanguageBridge.detectLanguage("এঘণ্টাৰ পিছত ঔষধ খাবলৈ মনত পেলাবা"))
        assertEquals(NexaDetectedLanguage.ROMAN_ASSAMESE, AssameseLanguageBridge.detectLanguage("Kali puwa 7 tat alarm logua"))
        assertEquals(NexaDetectedLanguage.HINGLISH, AssameseLanguageBridge.detectLanguage("Kal subah 7 baje alarm lagao"))
        assertEquals(NexaDetectedLanguage.ENGLISH, AssameseLanguageBridge.detectLanguage("Set alarm for 7 AM"))

        assertTrue(MoneyGuardianEngine.isSuspiciousLinkOrScam("Urgent KYC update share OTP now"))
        assertFalse(MoneyGuardianEngine.isSuspiciousLinkOrScam("Bought groceries for 250"))

        assertTrue(NexaUniversalAppAgent.findAdapter("zomato")!!.requiresPaymentStopGate)
        assertTrue(NexaUniversalAppAgent.findAdapter("flipkart")!!.requiresPaymentStopGate)
        assertTrue(NexaUniversalAppAgent.findAdapter("amazon")!!.requiresPaymentStopGate)
        assertEquals(9, NexaUniversalAppAgent.adapters.size)
    }

    @Test
    fun phase4ReminderAnnouncement_includesTitleTimeAndLanguage_andDeduplicates() {
        val item = ai.nexa.personal.service.NexaScheduledItem(
            id = "rem-1",
            kind = ai.nexa.personal.service.NexaScheduleKind.REMINDER,
            title = "Take medicine",
            hour = 9,
            minute = 0,
            triggerAtMillis = 1767000000000L
        )
        val en = ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.formatAnnouncement(item, "en-IN")
        assertTrue(en.contains("Take medicine"))
        assertTrue(en.contains("Your reminder is due"))

        val asText = ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.formatAnnouncement(item, "as-IN")
        assertTrue(asText.contains("Take medicine"))
        assertTrue(asText.contains("তোমাৰ ৰিমাইণ্ডাৰটোৰ সময় হৈছে"))

        val hiText = ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.formatAnnouncement(item, "hi-IN")
        assertTrue(hiText.contains("Take medicine"))
        assertTrue(hiText.contains("आपका रिमाइंडर"))

        ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.clearDedupForTest()
        assertTrue(ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.shouldAnnounce("rem-1", 1000L, 5000L))
        assertFalse(ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.shouldAnnounce("rem-1", 1000L, 10000L))
        assertTrue(ai.nexa.personal.service.NexaReminderAnnouncementCoordinator.shouldAnnounce("rem-1", 1000L, 25000L))
    }

    @Test
    fun phase5_upcomingReminderSelection_excludesPastDisabledCompletedCancelled_andPicksNearest() {
        val now = 1_000_000L
        val items = listOf(
            ai.nexa.personal.service.NexaScheduledItem(
                id = "past",
                kind = ai.nexa.personal.service.NexaScheduleKind.REMINDER,
                title = "Past",
                hour = 7,
                minute = 0,
                triggerAtMillis = now - 5_000L,
                enabled = true,
                status = ai.nexa.personal.service.NexaReminderStatus.ACTIVE
            ),
            ai.nexa.personal.service.NexaScheduledItem(
                id = "cancelled",
                kind = ai.nexa.personal.service.NexaScheduleKind.REMINDER,
                title = "Cancelled",
                hour = 8,
                minute = 0,
                triggerAtMillis = now + 10_000L,
                enabled = true,
                status = ai.nexa.personal.service.NexaReminderStatus.CANCELLED
            ),
            ai.nexa.personal.service.NexaScheduledItem(
                id = "disabled",
                kind = ai.nexa.personal.service.NexaScheduleKind.ALARM,
                title = "Disabled",
                hour = 8,
                minute = 5,
                triggerAtMillis = now + 15_000L,
                enabled = false,
                status = ai.nexa.personal.service.NexaReminderStatus.PAUSED
            ),
            ai.nexa.personal.service.NexaScheduledItem(
                id = "later",
                kind = ai.nexa.personal.service.NexaScheduleKind.REMINDER,
                title = "Later",
                hour = 10,
                minute = 0,
                triggerAtMillis = now + 90_000L,
                enabled = true,
                status = ai.nexa.personal.service.NexaReminderStatus.ACTIVE
            ),
            ai.nexa.personal.service.NexaScheduledItem(
                id = "nearest",
                kind = ai.nexa.personal.service.NexaScheduleKind.ALARM,
                title = "Wake up",
                hour = 9,
                minute = 0,
                triggerAtMillis = now + 30_000L,
                enabled = true,
                status = ai.nexa.personal.service.NexaReminderStatus.ACTIVE
            )
        )
        val picked = ai.nexa.personal.service.NexaAlarmStore.selectNextUpcoming(items, now)
        assertNotNull(picked)
        assertEquals("nearest", picked!!.id)
        assertEquals("Wake up", picked.title)

        assertEquals(null, ai.nexa.personal.service.NexaAlarmStore.selectNextUpcoming(emptyList(), now))
    }

    @Test
    fun phase5_taskOutcomeAndThemesAndBubbleControls_areConsistent() {
        ai.nexa.personal.core.NexaBus.reportTaskOutcome(true)
        assertEquals(ai.nexa.personal.core.NexaBus.NexaTaskOutcome.SUCCESS, ai.nexa.personal.core.NexaBus.taskOutcome.value)
        ai.nexa.personal.core.NexaBus.reportTaskOutcome(false)
        assertEquals(ai.nexa.personal.core.NexaBus.NexaTaskOutcome.FAILED, ai.nexa.personal.core.NexaBus.taskOutcome.value)
        ai.nexa.personal.core.NexaBus.clearTaskOutcome()
        assertEquals(ai.nexa.personal.core.NexaBus.NexaTaskOutcome.NONE, ai.nexa.personal.core.NexaBus.taskOutcome.value)

        // All 6 requested Appearance color families exist in NexaColorThemes
        val ids = ai.nexa.personal.ui.NexaColorThemes.all.map { it.id }.toSet()
        assertTrue(ids.contains("cosmic"))
        assertTrue(ids.contains("emerald_pulse"))
        assertTrue(ids.contains("royal_sapphire"))
        assertTrue(ids.contains("solar_flare"))
        assertTrue(ids.contains("rose_quartz"))
        assertTrue(ids.contains("champagne_luxe"))

        // Bubble 4 controls have distinct action IDs
        val actions = setOf(
            ai.nexa.personal.service.NexaBubble.ACTION_PAUSE,
            ai.nexa.personal.service.NexaBubble.ACTION_MUTE,
            ai.nexa.personal.service.NexaBubble.ACTION_STOP,
            ai.nexa.personal.service.NexaBubble.ACTION_OPEN
        )
        assertEquals(4, actions.size)
    }
}
