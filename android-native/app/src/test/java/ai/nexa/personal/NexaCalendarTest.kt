package ai.nexa.personal

import ai.nexa.personal.ai.NexaRouter
import ai.nexa.personal.power.CalendarVoiceAction
import ai.nexa.personal.power.NexaCalendarEngine
import ai.nexa.personal.power.NexaCalendarEvent
import ai.nexa.personal.power.NexaCalendarEventRequest
import ai.nexa.personal.power.PendingCalendarAction
import ai.nexa.personal.power.PendingCalendarKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class NexaCalendarTest {

    // Fixed anchor: 2026-12-30 09:00:00 IST (Asia/Calcutta)
    private fun fixedNowIst(): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply {
            set(2026, Calendar.DECEMBER, 30, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun calendarRouterDetectsAssameseHindiEnglishCommands() {
        assertTrue(NexaRouter.isCalendarCommand("kalile 10 tat meeting calendar-t add kora"))
        assertTrue(NexaRouter.isCalendarCommand("aaji ki ki event ase"))
        assertTrue(NexaRouter.isCalendarCommand("next event ketia"))
        assertTrue(NexaRouter.isCalendarCommand("meeting cancel kora"))
        assertTrue(NexaRouter.isCalendarCommand("kal subah 10 baje meeting calendar me add karo"))
        assertTrue(NexaRouter.isCalendarCommand("reschedule dentist appointment to 5 PM"))
        assertFalse(NexaRouter.isCalendarCommand("Google-t aji ki ki news aisi search kori diba"))
    }

    @Test
    fun parseAssameseMorningCreateCommandWithAsiaCalcutta() {
        val parsed = NexaCalendarEngine.parseCalendarVoiceCommand(
            "kalile puwa 10 tat team meeting calendar-t add kora",
            nowMillis = fixedNowIst()
        )
        assertEquals(CalendarVoiceAction.CREATE, parsed.action)
        assertFalse(parsed.needsTimeClarification)
        assertEquals("Asia/Calcutta", parsed.timezoneId)
        assertTrue(parsed.title.contains("Team meeting", ignoreCase = true))

        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply {
            timeInMillis = parsed.startMillis
        }
        assertEquals(31, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(10, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test
    fun parseAmbiguousTimeAsksAmPmClarification() {
        val parsed = NexaCalendarEngine.parseCalendarVoiceCommand(
            "kalile 10 tat meeting calendar-t add kora",
            nowMillis = fixedNowIst()
        )
        assertEquals(CalendarVoiceAction.CREATE, parsed.action)
        assertTrue(parsed.needsTimeClarification)
        assertTrue(parsed.clarificationPrompt?.contains("AM ne PM") == true)
    }

    @Test
    fun parseHindiEveningCreateWithAlarmAndRepeat() {
        val parsed = NexaCalendarEngine.parseCalendarVoiceCommand(
            "kal shaam 6 baje gym daily repeat alarm calendar me add karo",
            nowMillis = fixedNowIst()
        )
        assertEquals(CalendarVoiceAction.CREATE, parsed.action)
        assertFalse(parsed.needsTimeClarification)
        assertTrue(parsed.asAlarm)
        assertEquals("FREQ=DAILY", parsed.rrule)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply {
            timeInMillis = parsed.startMillis
        }
        assertEquals(18, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun parseEnglishTodayEventsList() {
        val parsed = NexaCalendarEngine.parseCalendarVoiceCommand("aaji ki ki event ase", nowMillis = fixedNowIst())
        assertEquals(CalendarVoiceAction.LIST_TODAY, parsed.action)

        val parsedEn = NexaCalendarEngine.parseCalendarVoiceCommand("what are today's events", nowMillis = fixedNowIst())
        assertEquals(CalendarVoiceAction.LIST_TODAY, parsedEn.action)
    }

    @Test
    fun parseNextEventAssameseAndHindi() {
        assertEquals(
            CalendarVoiceAction.NEXT_EVENT,
            NexaCalendarEngine.parseCalendarVoiceCommand("next event ketia", nowMillis = fixedNowIst()).action
        )
        assertEquals(
            CalendarVoiceAction.NEXT_EVENT,
            NexaCalendarEngine.parseCalendarVoiceCommand("agla event kab hai", nowMillis = fixedNowIst()).action
        )
    }

    @Test
    fun parseDeleteAndUpdateCommands() {
        val del = NexaCalendarEngine.parseCalendarVoiceCommand("meeting cancel kora", nowMillis = fixedNowIst())
        assertEquals(CalendarVoiceAction.DELETE, del.action)
        assertEquals("meeting", del.title)

        val upd = NexaCalendarEngine.parseCalendarVoiceCommand("reschedule meeting to 5 PM", nowMillis = fixedNowIst())
        assertEquals(CalendarVoiceAction.UPDATE, upd.action)
        assertFalse(upd.needsTimeClarification)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply {
            timeInMillis = upd.startMillis
        }
        assertEquals(17, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun conflictDetectionCatchesOverlappingEvents() {
        val base = fixedNowIst()
        val existing = listOf(
            NexaCalendarEvent(
                eventId = 101L,
                calendarId = 1L,
                calendarName = "Google",
                accountName = "user@gmail.com",
                isGoogleCalendar = true,
                title = "Standup",
                startMillis = base + 3_600_000L,
                endMillis = base + 7_200_000L
            )
        )
        val overlap = NexaCalendarEngine.detectOverlaps(base + 5_400_000L, base + 9_000_000L, existing)
        assertEquals(1, overlap.size)
        assertEquals("Standup", overlap.first().title)

        val noOverlap = NexaCalendarEngine.detectOverlaps(base + 7_200_000L, base + 10_800_000L, existing)
        assertTrue(noOverlap.isEmpty())

        val excludedSelf = NexaCalendarEngine.detectOverlaps(base + 3_600_000L, base + 7_200_000L, existing, excludeEventId = 101L)
        assertTrue(excludedSelf.isEmpty())
    }

    @Test
    fun privateEventDetailsMaskedExternally() {
        val priv = NexaCalendarEvent(
            eventId = 202L,
            calendarId = 1L,
            calendarName = "Google",
            accountName = "user@gmail.com",
            isGoogleCalendar = true,
            title = "Doctor Confidential",
            startMillis = fixedNowIst(),
            endMillis = fixedNowIst() + 3_600_000L,
            location = "Secret Clinic",
            isPrivate = true
        )
        val shared = NexaCalendarEngine.formatEventSummaryForShare(priv, includePrivateDetails = false)
        assertTrue(shared.startsWith("Busy"))
        assertFalse(shared.contains("Doctor Confidential"))
        assertFalse(shared.contains("Secret Clinic"))
    }

    @Test
    fun defaultTimezoneIsAsiaCalcutta() {
        assertEquals("Asia/Calcutta", NexaCalendarEngine.DEFAULT_TIMEZONE_ID)
        assertEquals("Asia/Calcutta", NexaCalendarEngine.safeTimeZone("").id)
    }

    @Test
    fun pendingAmPmFollowUpResolvesWithShortReply() {
        val now = System.currentTimeMillis()
        NexaCalendarEngine.setPendingActionForTest(
            PendingCalendarAction(
                kind = PendingCalendarKind.AM_PM_CLARIFICATION,
                rawText = "kalile 10 tat meeting calendar-t add kora",
                createdAtMs = now
            )
        )
        assertTrue(NexaCalendarEngine.isPendingFollowUpReply("AM", now + 5_000L))
        assertTrue(NexaRouter.isCalendarCommand("AM"))
        val res = NexaCalendarEngine.resolvePendingFollowUp("AM", now + 5_000L)
        assertFalse(res == null)
        assertFalse(res!!.cancelled)
        assertEquals(CalendarVoiceAction.CREATE, res.parsedCommand?.action)
        assertTrue(res.parsedCommand?.title?.contains("Meeting", ignoreCase = true) == true)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Calcutta")).apply {
            timeInMillis = res.parsedCommand!!.startMillis
        }
        assertEquals(10, cal.get(Calendar.HOUR_OF_DAY))
        assertFalse(NexaCalendarEngine.hasActivePendingAction(now + 6_000L))
    }

    @Test
    fun pendingConflictConfirmWithHoiAddKora() {
        val now = fixedNowIst()
        val req = NexaCalendarEventRequest(
            title = "Team Sync",
            startMillis = now + 3_600_000L,
            endMillis = now + 7_200_000L
        )
        NexaCalendarEngine.setPendingActionForTest(
            PendingCalendarAction(
                kind = PendingCalendarKind.CONFLICT_CONFIRMATION,
                rawText = "kalile puwa 10 tat team sync",
                request = req,
                createdAtMs = now
            )
        )
        val res = NexaCalendarEngine.resolvePendingFollowUp("hoi add kora", now + 4_000L)
        assertTrue(res != null && res.conflictConfirmed && res.confirmedRequest == req)
        NexaCalendarEngine.clearPendingAction()
    }

    @Test
    fun pendingFollowUpCancelledWithNohoi() {
        val now = fixedNowIst()
        NexaCalendarEngine.setPendingActionForTest(
            PendingCalendarAction(
                kind = PendingCalendarKind.CONFLICT_CONFIRMATION,
                rawText = "kalile puwa 10 tat team sync",
                request = NexaCalendarEventRequest("Team Sync", now, now + 3_600_000L),
                createdAtMs = now
            )
        )
        val res = NexaCalendarEngine.resolvePendingFollowUp("nohoi", now + 2_000L)
        assertTrue(res != null && res.cancelled)
        assertFalse(NexaCalendarEngine.hasActivePendingAction(now + 3_000L))
    }

    @Test
    fun pendingActionExpiresAfterTimeout() {
        val now = fixedNowIst()
        NexaCalendarEngine.setPendingActionForTest(
            PendingCalendarAction(
                kind = PendingCalendarKind.AM_PM_CLARIFICATION,
                rawText = "kalile 10 tat meeting",
                createdAtMs = now
            )
        )
        val expiredTime = now + NexaCalendarEngine.PENDING_TIMEOUT_MS + 1_000L
        assertFalse(NexaCalendarEngine.hasActivePendingAction(expiredTime))
        assertEquals(null, NexaCalendarEngine.resolvePendingFollowUp("AM", expiredTime))
    }
}
