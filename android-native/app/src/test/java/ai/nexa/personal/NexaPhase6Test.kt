package ai.nexa.personal

import ai.nexa.personal.ai.NexaRouter
import ai.nexa.personal.ai.NexaTools
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.power.CalendarVoiceAction
import ai.nexa.personal.power.NexaCalendarEngine
import ai.nexa.personal.power.NexaCalendarEvent
import ai.nexa.personal.power.NexaUniversalAppAgent
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaRecurrence
import ai.nexa.personal.service.NexaReminderAnnouncementCoordinator
import ai.nexa.personal.service.NexaScheduleKind
import ai.nexa.personal.service.NexaScheduledItem
import ai.nexa.personal.service.NexaSchedulingState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class NexaPhase6Test {

    private fun istCal(year: Int, month0: Int, day: Int, hour24: Int, minute: Int, sec: Int = 0): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply {
            set(year, month0, day, hour24, minute, sec)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    // --- P0: Exact 1:32 PM Reminder Timing & Multilingual Announcements ---

    @Test
    fun exact132PmPreservesMinuteWithoutOneMinuteRoundingOrBuffer() {
        val now = istCal(2026, Calendar.DECEMBER, 30, 13, 10, 42) // 1:10:42 PM
        val trigger = NexaAlarmEngine.computeNextTriggerMillis(
            hour = 13,
            minute = 32,
            tomorrow = false,
            nowMillis = now,
            timezoneId = "Asia/Kolkata"
        )
        val out = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply { timeInMillis = trigger }
        assertEquals(30, out.get(Calendar.DAY_OF_MONTH))
        assertEquals(13, out.get(Calendar.HOUR_OF_DAY))
        assertEquals(32, out.get(Calendar.MINUTE))
        assertEquals(0, out.get(Calendar.SECOND))
        assertEquals(0, out.get(Calendar.MILLISECOND))
    }

    @Test
    fun passedTimeMovesToNextDayWithExactMinute() {
        val now = istCal(2026, Calendar.DECEMBER, 30, 13, 35, 0) // 1:35 PM
        val trigger = NexaAlarmEngine.computeNextTriggerMillis(
            hour = 13,
            minute = 32,
            tomorrow = false,
            nowMillis = now,
            timezoneId = "Asia/Kolkata"
        )
        val out = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata")).apply { timeInMillis = trigger }
        assertEquals(31, out.get(Calendar.DAY_OF_MONTH))
        assertEquals(13, out.get(Calendar.HOUR_OF_DAY))
        assertEquals(32, out.get(Calendar.MINUTE))
    }

    @Test
    fun schedulingStatesIncludeAllRequiredStates() {
        val names = NexaSchedulingState.entries.map { it.name }.toSet()
        assertTrue(names.containsAll(setOf("SAVED", "SCHEDULED_EXACT", "SCHEDULED_INEXACT", "PERMISSION_REQUIRED", "FAILED", "DELIVERED")))
    }

    @Test
    fun multilingualAnnouncementsSpeakTitleScheduledTimeAndPurpose() {
        val trigger = istCal(2026, Calendar.DECEMBER, 30, 13, 32, 0)
        val item = NexaScheduledItem(
            id = "rem-132",
            kind = NexaScheduleKind.REMINDER,
            title = "Meeting",
            hour = 13,
            minute = 32,
            triggerAtMillis = trigger,
            recurrence = NexaRecurrence.NONE,
            timezoneId = "Asia/Kolkata",
            remarks = "Team discussion"
        )
        val en = NexaReminderAnnouncementCoordinator.formatAnnouncement(item, "en-IN")
        assertTrue(en.contains("Meeting"))
        assertTrue(en.contains("1:32 PM"))
        assertTrue(en.contains("Team discussion"))

        val hi = NexaReminderAnnouncementCoordinator.formatAnnouncement(item, "hi-IN")
        assertTrue(hi.contains("Meeting"))
        assertTrue(hi.contains("1:32 PM"))
        assertTrue(hi.contains("Team discussion"))
        assertTrue(hi.contains("रिमाइंडर"))

        val asText = NexaReminderAnnouncementCoordinator.formatAnnouncement(item, "as-IN")
        assertTrue(asText.contains("Meeting"))
        assertTrue(asText.contains("1:32 PM"))
        assertTrue(asText.contains("Team discussion"))
        assertTrue(asText.contains("ৰিমাইণ্ডাৰ"))
    }

    // --- P1: Google Search Hindi Routing & Gemini Live Parity ---

    @Test
    fun exactHindiGoogleSearchPhraseRoutesDeterministicallyToNews() {
        val phrase = "aj ka news kya kya google pe search kar do"
        assertTrue(NexaRouter.isGoogleSearchCommand(phrase))
        val parsed = NexaUniversalAppAgent.extractGoogleSearchQuery(phrase)
        assertEquals("today news", parsed.query)
        assertTrue(parsed.isNews)
        assertTrue(parsed.searchUrl.contains("tbm=nws"))
        assertTrue(parsed.searchUrl.contains("today+news"))
    }

    @Test
    fun devanagariAndAssameseGoogleSearchPhrasesSupported() {
        val hi = "आज की खबरें Google पर खोजो"
        assertTrue(NexaRouter.isGoogleSearchCommand(hi))
        val hiParsed = NexaUniversalAppAgent.extractGoogleSearchQuery(hi)
        assertTrue(hiParsed.isNews)
        assertTrue(hiParsed.searchUrl.contains("tbm=nws"))

        val as1 = "Google ত আজিৰ খবৰ search কৰা"
        assertTrue(NexaRouter.isGoogleSearchCommand(as1))
        val asParsed = NexaUniversalAppAgent.extractGoogleSearchQuery(as1)
        assertTrue(asParsed.isNews)
        assertTrue(asParsed.searchUrl.contains("tbm=nws"))
    }

    @Test
    fun geminiLiveSchemaIncludesGoogleSearchAndCalendarTools() {
        val names = NexaTools.names()
        assertTrue(names.contains(NexaTools.OPEN_GOOGLE_SEARCH))
        assertTrue(names.contains(NexaTools.CALENDAR_QUERY))
    }

    @Test
    fun pendingGoogleSearchCardStateWorksForBlockedLaunchFallback() {
        NexaBus.setPendingGoogleSearch(
            NexaBus.PendingGoogleSearchCard("today news", "https://www.google.com/search?q=today+news&tbm=nws", "blocked")
        )
        assertNotNull(NexaBus.pendingGoogleSearch.value)
        assertEquals("today news", NexaBus.pendingGoogleSearch.value?.query)
        NexaBus.clearPendingGoogleSearch()
        assertNull(NexaBus.pendingGoogleSearch.value)
    }

    // --- P2: Full Calendar Intelligence ---

    @Test
    fun calendarIntelligenceParsesTodayTomorrowWeekFreeBusyOverlapsAndNextReminder() {
        val now = istCal(2026, Calendar.DECEMBER, 30, 9, 0, 0)
        assertEquals(CalendarVoiceAction.LIST_TODAY, NexaCalendarEngine.parseCalendarVoiceCommand("What do I have today?", now).action)
        assertEquals(CalendarVoiceAction.LIST_TOMORROW, NexaCalendarEngine.parseCalendarVoiceCommand("Show my events tomorrow", now).action)
        assertEquals(CalendarVoiceAction.LIST_WEEK, NexaCalendarEngine.parseCalendarVoiceCommand("What is scheduled this week?", now).action)
        assertEquals(CalendarVoiceAction.CHECK_OVERLAPS, NexaCalendarEngine.parseCalendarVoiceCommand("Do I have any events that overlap?", now).action)
        assertEquals(CalendarVoiceAction.NEXT_REMINDER, NexaCalendarEngine.parseCalendarVoiceCommand("When is my next reminder?", now).action)

        val free = NexaCalendarEngine.parseCalendarVoiceCommand("Am I free at 3 PM?", now)
        assertEquals(CalendarVoiceAction.CHECK_FREE_BUSY, free.action)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply { timeInMillis = free.startMillis }
        assertEquals(15, cal.get(Calendar.HOUR_OF_DAY))

        assertTrue(NexaRouter.isCalendarCommand("Am I free at 3 PM?"))
        assertTrue(NexaRouter.isCalendarCommand("Do I have any events that overlap?"))
    }

    @Test
    fun freeBusyAndOverlapScannerDetectConflictsAccurately() {
        val ev1 = NexaCalendarEvent(1L, 1L, "Google", "u@g.com", true, "Sync", istCal(2026, Calendar.DECEMBER, 30, 15, 0), istCal(2026, Calendar.DECEMBER, 30, 16, 0))
        val ev2 = NexaCalendarEvent(2L, 1L, "Google", "u@g.com", true, "Design", istCal(2026, Calendar.DECEMBER, 30, 15, 30), istCal(2026, Calendar.DECEMBER, 30, 16, 30))
        assertFalse(NexaCalendarEngine.isSlotFree(istCal(2026, Calendar.DECEMBER, 30, 15, 0), istCal(2026, Calendar.DECEMBER, 30, 16, 0), listOf(ev1)))
        assertTrue(NexaCalendarEngine.isSlotFree(istCal(2026, Calendar.DECEMBER, 30, 17, 0), istCal(2026, Calendar.DECEMBER, 30, 18, 0), listOf(ev1)))
        assertEquals(1, NexaCalendarEngine.findOverlappingPairs(listOf(ev1, ev2)).size)
    }
}
