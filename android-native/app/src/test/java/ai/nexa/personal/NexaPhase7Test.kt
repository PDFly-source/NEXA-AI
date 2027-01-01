package ai.nexa.personal

import ai.nexa.personal.ai.LocalOnlyExecutionPolicy
import ai.nexa.personal.ai.NexaTools
import ai.nexa.personal.audio.NexaTts
import ai.nexa.personal.core.NexaBatteryTelemetry
import ai.nexa.personal.power.NexaRoutineEngine
import ai.nexa.personal.power.NexaRoutineRunRecord
import ai.nexa.personal.power.NexaStepRunResult
import ai.nexa.personal.power.NexaWeatherEngine
import ai.nexa.personal.power.NexaWeatherSnapshot
import ai.nexa.personal.power.RoutineStepState
import ai.nexa.personal.service.NexaReminderAnnouncementCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NexaPhase7Test {

    // --- P1: Multilingual Primary Voice Language Resolution ---

    @Test
    fun announcementLanguageResolvesHindiAssameseEnglishDeterministically() {
        assertEquals("hi-IN", NexaReminderAnnouncementCoordinator.resolveAnnouncementLanguage("hi-IN", emptySet()))
        assertEquals("hi-IN", NexaReminderAnnouncementCoordinator.resolveAnnouncementLanguage("hindi", emptySet()))
        assertEquals("hi-IN", NexaReminderAnnouncementCoordinator.resolveAnnouncementLanguage("", setOf("hi-IN")))
        assertEquals("as-IN", NexaReminderAnnouncementCoordinator.resolveAnnouncementLanguage("assamese", emptySet()))
        assertEquals("en-IN", NexaReminderAnnouncementCoordinator.resolveAnnouncementLanguage("en-IN", emptySet()))

        val hiLoc = NexaTts.localeOf("hi-IN")
        assertEquals("hi", hiLoc.language)
        assertEquals("IN", hiLoc.country)
    }

    // --- P2: Routine Engine (18 Presets + Voice Creation + Report) ---

    @Test
    fun routineEngineProvidesAll18PresetsAndVoiceParsing() {
        val presets = NexaRoutineEngine.build18Presets()
        assertEquals(18, presets.size)
        assertTrue(presets.any { it.name == "Morning Brief" })
        assertTrue(presets.any { it.name == "Weekly Review" })

        val hi = NexaRoutineEngine.parseRoutineVoiceCommand("Kal subah 7 baje Morning Routine bana do")
        assertNotNull(hi)
        assertEquals(7, hi!!.triggerHour)
        assertEquals(0, hi.triggerMinute)

        val asCmd = NexaRoutineEngine.parseRoutineVoiceCommand("কাইলৈ পুৱা ৭ বজাত Morning Routine বনাই দিয়া")
        assertNotNull(asCmd)
        assertEquals(7, asCmd!!.triggerHour)

        val mb = NexaRoutineEngine.parseRoutineVoiceCommand("Tomorrow morning, prepare my Morning Brief")
        assertNotNull(mb)
        assertEquals("Morning Brief", mb!!.name)
    }

    @Test
    fun routineRunReportFormatsPartialExecutionHonestly() {
        val rec = NexaRoutineRunRecord(
            runId = "r1",
            routineId = "preset_morning_brief",
            routineName = "Morning Brief",
            timestamp = 1000L,
            finalStatus = RoutineStepState.PARTIAL,
            stepResults = listOf(
                NexaStepRunResult("s1", "Weather", RoutineStepState.PASS, "25C Clear"),
                NexaStepRunResult("s2", "News", RoutineStepState.BLOCKED, "Offline", "internet unavailable")
            )
        )
        val txt = rec.formatReport()
        assertTrue(txt.contains("Morning Brief — PARTIAL"))
        assertTrue(txt.contains("Weather: PASS"))
        assertTrue(txt.contains("News: BLOCKED — internet unavailable"))
    }

    // --- P6: Strict Local-Only Boundary ---

    @Test
    fun localOnlyPolicyBlocksOnlineWeatherAndGoogleSearch() {
        assertTrue(LocalOnlyExecutionPolicy.isToolBlocked("open_google_search", localOnlyMode = true))
        assertTrue(LocalOnlyExecutionPolicy.isToolBlocked("weather_query", localOnlyMode = true))
        assertTrue(LocalOnlyExecutionPolicy.isToolBlocked("web_search", localOnlyMode = true))
        assertFalse(LocalOnlyExecutionPolicy.isToolBlocked("calendar_query", localOnlyMode = true))
        assertTrue(LocalOnlyExecutionPolicy.isHostBlocked("https://generativelanguage.googleapis.com", localOnlyMode = true))

        val hiBlocked = ai.nexa.personal.ai.NexaLocalChatEngine.processPureLocal("आज मौसम कैसा है?", localOnlyMode = true)
        assertTrue(hiBlocked.sourceTag.contains("Blocked", ignoreCase = true) || hiBlocked.text.contains("online", ignoreCase = true) || hiBlocked.text.contains("Local", ignoreCase = true))
    }

    // --- P7: Weather + Battery Mismatch Fix ---

    @Test
    fun multilingualWeatherQueriesDetectedAndFormatted() {
        assertTrue(NexaWeatherEngine.isWeatherQuery("आज मौसम कैसा है?"))
        assertTrue(NexaWeatherEngine.isWeatherQuery("आজি বতৰ কেনেকুৱা?"))
        assertTrue(NexaWeatherEngine.isWeatherQuery("আজি বতৰ কেনেকুৱা?"))
        assertTrue(NexaWeatherEngine.isTomorrowRainQuery("कल बारिश होगी क्या?"))
        assertTrue(NexaWeatherEngine.isTomorrowRainQuery("কাইলৈ বৰষুণ হ'ব নেকি?"))
        assertTrue(NexaWeatherEngine.isTomorrowRainQuery("Will it rain tomorrow?"))
        assertTrue(NexaTools.names().contains(NexaTools.WEATHER_QUERY))

        val snap = NexaWeatherSnapshot("Guwahati", 24.0, "Clear sky", 8.0, 62, 30, 1000L, isCached = true)
        val hiReply = NexaWeatherEngine.formatWeatherReply(snap, tomorrowRain = true, rawText = "कल बारिश होगी क्या?")
        assertTrue(hiReply.contains("Guwahati"))
        assertTrue(hiReply.contains("30%"))
        assertTrue(hiReply.contains("cached"))
    }

    @Test
    fun canonicalBatteryMatchesActionBatteryChangedAndHandlesEdgeCases() {
        // ACTION_BATTERY_CHANGED (SystemUI status bar source) takes priority over kernel propCapacity
        assertEquals(75, NexaBatteryTelemetry.computeCanonicalPercent(propCapacity = 76, intentLevel = 75, intentScale = 100))
        assertEquals(76, NexaBatteryTelemetry.computeCanonicalPercent(propCapacity = 75, intentLevel = 76, intentScale = 100))
        assertEquals(0, NexaBatteryTelemetry.computeCanonicalPercent(propCapacity = 50, intentLevel = 0, intentScale = 100))
        assertEquals(100, NexaBatteryTelemetry.computeCanonicalPercent(propCapacity = 99, intentLevel = 100, intentScale = 100))
        // Rounding with non-100 scale (e.g. 755/1000 -> 76%)
        assertEquals(76, NexaBatteryTelemetry.computeCanonicalPercent(propCapacity = 75, intentLevel = 755, intentScale = 1000))
        // Invalid scale falls back to propCapacity, or 0 if both invalid
        assertEquals(75, NexaBatteryTelemetry.computeCanonicalPercent(propCapacity = 75, intentLevel = 50, intentScale = 0))
        assertEquals(75, NexaBatteryTelemetry.computeCanonicalPercent(propCapacity = 75, intentLevel = 50, intentScale = -1))
        assertEquals(0, NexaBatteryTelemetry.computeCanonicalPercent(propCapacity = -1, intentLevel = -1, intentScale = 0))
    }

    @Test
    fun orb2LivingStatesMapAllRuntimeStatesDeterministically() {
        assertEquals(ai.nexa.personal.ui.NexaOrbLivingState.IDLE, ai.nexa.personal.ui.mapNexaStateToLivingState(ai.nexa.personal.core.NexaState.PASSIVE_WAKE))
        assertEquals(ai.nexa.personal.ui.NexaOrbLivingState.LISTENING, ai.nexa.personal.ui.mapNexaStateToLivingState(ai.nexa.personal.core.NexaState.ACTIVE_LISTENING))
        assertEquals(ai.nexa.personal.ui.NexaOrbLivingState.THINKING, ai.nexa.personal.ui.mapNexaStateToLivingState(ai.nexa.personal.core.NexaState.THINKING_OR_EXECUTING))
        assertEquals(ai.nexa.personal.ui.NexaOrbLivingState.SPEAKING, ai.nexa.personal.ui.mapNexaStateToLivingState(ai.nexa.personal.core.NexaState.SPEAKING_WITH_BARGE_IN))
        assertEquals(ai.nexa.personal.ui.NexaOrbLivingState.EXECUTING, ai.nexa.personal.ui.mapNexaStateToLivingState(ai.nexa.personal.core.NexaState.PASSIVE_WAKE, executing = true))
        assertEquals(ai.nexa.personal.ui.NexaOrbLivingState.SUCCESS, ai.nexa.personal.ui.mapNexaStateToLivingState(ai.nexa.personal.core.NexaState.PASSIVE_WAKE, isSuccess = true))
        assertEquals(ai.nexa.personal.ui.NexaOrbLivingState.ERROR, ai.nexa.personal.ui.mapNexaStateToLivingState(ai.nexa.personal.core.NexaState.PASSIVE_WAKE, isError = true))
        assertEquals(ai.nexa.personal.ui.NexaOrbLivingState.OFFLINE, ai.nexa.personal.ui.mapNexaStateToLivingState(ai.nexa.personal.core.NexaState.PASSIVE_WAKE, isOffline = true))
    }

    // --- Phase 7 Final Audit Regressions: Calendar Overlap & Routine Retry ---

    @Test
    fun calendarOverlapDetectionAndTimezoneAreDeterministic() {
        val tz = ai.nexa.personal.power.NexaCalendarEngine.safeTimeZone("Asia/Calcutta")
        assertEquals("Asia/Calcutta", tz.id)

        val base = 1_767_100_000_000L
        val ev1 = ai.nexa.personal.power.NexaCalendarEvent(
            eventId = 1L, calendarId = 1L, calendarName = "Main", accountName = "",
            isGoogleCalendar = true, title = "Standup",
            startMillis = base, endMillis = base + 3_600_000L
        )
        val ev2 = ai.nexa.personal.power.NexaCalendarEvent(
            eventId = 2L, calendarId = 1L, calendarName = "Main", accountName = "",
            isGoogleCalendar = true, title = "1:1 Sync",
            startMillis = base + 1_800_000L, endMillis = base + 5_400_000L
        )
        val ev3 = ai.nexa.personal.power.NexaCalendarEvent(
            eventId = 3L, calendarId = 1L, calendarName = "Main", accountName = "",
            isGoogleCalendar = false, title = "Evening Walk",
            startMillis = base + 7_200_000L, endMillis = base + 10_800_000L
        )
        val pairs = ai.nexa.personal.power.NexaCalendarEngine.findOverlappingPairs(listOf(ev1, ev2, ev3))
        assertEquals(1, pairs.size)
        assertEquals(1L, pairs.first().first.eventId)
        assertEquals(2L, pairs.first().second.eventId)
    }

    @Test
    fun routineEngineExposesAll18PresetsAndManualRetryMethod() {
        val presets = NexaRoutineEngine.build18Presets()
        assertEquals(18, presets.size)
        assertEquals(18, presets.map { it.id }.distinct().size)
        assertTrue(presets.all { it.steps.isNotEmpty() })

        val retryMethod = NexaRoutineEngine::class.java.methods.firstOrNull { it.name == "retryRoutine" }
        assertNotNull("NexaRoutineEngine.retryRoutine should exist", retryMethod)
    }
}

