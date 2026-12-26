package ai.nexa.personal.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class NexaReminderTimeCalculatorTest {

    @Test
    fun defaultsToAsiaKolkata() {
        assertEquals("Asia/Kolkata", NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID)
        assertEquals("GMT +05:30 — India Standard Time", NexaReminderTimeCalculator.DEFAULT_TIMEZONE_LABEL)
        assertTrue(NexaReminderTimeCalculator.formatZoneDisplay("Asia/Kolkata").contains("GMT +05:30"))
        assertTrue(NexaReminderTimeCalculator.isValidZoneId("Asia/Kolkata"))
        assertFalse(NexaReminderTimeCalculator.isValidZoneId("Invalid/Zone_XYZ"))
    }

    @Test
    fun hour12And24ConversionIsExact() {
        assertEquals(0, NexaReminderTimeCalculator.toHour24(12, isPm = false))
        assertEquals(12, NexaReminderTimeCalculator.toHour24(12, isPm = true))
        assertEquals(1, NexaReminderTimeCalculator.toHour24(1, isPm = false))
        assertEquals(13, NexaReminderTimeCalculator.toHour24(1, isPm = true))
        assertEquals(23, NexaReminderTimeCalculator.toHour24(11, isPm = true))

        assertEquals(12 to false, NexaReminderTimeCalculator.toHour12AndPm(0))
        assertEquals(12 to true, NexaReminderTimeCalculator.toHour12AndPm(12))
        assertEquals(9 to true, NexaReminderTimeCalculator.toHour12AndPm(21))
        assertEquals(8 to false, NexaReminderTimeCalculator.toHour12AndPm(8))
        assertEquals("12:05 AM", NexaReminderTimeCalculator.format12Hour(0, 5))
        assertEquals("9:30 PM", NexaReminderTimeCalculator.format12Hour(21, 30))
    }

    @Test
    fun maxDayInMonthHandlesLeapYears() {
        assertEquals(29, NexaReminderTimeCalculator.maxDayInMonth(2028, 2))
        assertEquals(28, NexaReminderTimeCalculator.maxDayInMonth(2029, 2))
        assertEquals(28, NexaReminderTimeCalculator.maxDayInMonth(2100, 2))
        assertEquals(29, NexaReminderTimeCalculator.maxDayInMonth(2000, 2))
        assertEquals(30, NexaReminderTimeCalculator.maxDayInMonth(2026, 4))
        assertEquals(31, NexaReminderTimeCalculator.maxDayInMonth(2026, 12))
    }

    @Test
    fun noneRecurrenceReturnsNull() {
        val base = NexaReminderTimeCalculator.toEpochMillis(2026, 12, 26, 9, 0, "Asia/Kolkata")
        assertNull(
            NexaReminderTimeCalculator.computeNextOccurrence(
                baseTriggerMillis = base,
                hour24 = 9,
                minute = 0,
                recurrence = NexaRecurrence.NONE,
                nowMillis = base + 60_000L
            )
        )
    }

    @Test
    fun dailyRecurrenceAdvancesToNextDayInZone() {
        val base = NexaReminderTimeCalculator.toEpochMillis(2026, 12, 26, 8, 30, "Asia/Kolkata")
        val next = NexaReminderTimeCalculator.computeNextOccurrence(
            baseTriggerMillis = base,
            hour24 = 8,
            minute = 30,
            recurrence = NexaRecurrence.DAILY,
            zoneId = "Asia/Kolkata",
            nowMillis = base + 1000L
        )
        val expected = NexaReminderTimeCalculator.toEpochMillis(2026, 12, 27, 8, 30, "Asia/Kolkata")
        assertEquals(expected, next)
    }

    @Test
    fun weekdaysRecurrenceSkipsWeekend() {
        // 2026-12-25 is Friday
        val friday = NexaReminderTimeCalculator.toEpochMillis(2026, 12, 25, 9, 0, "Asia/Kolkata")
        val next = NexaReminderTimeCalculator.computeNextOccurrence(
            baseTriggerMillis = friday,
            hour24 = 9,
            minute = 0,
            recurrence = NexaRecurrence.WEEKDAYS,
            zoneId = "Asia/Kolkata",
            nowMillis = friday + 1000L
        )
        val monday = NexaReminderTimeCalculator.toEpochMillis(2026, 12, 28, 9, 0, "Asia/Kolkata")
        assertEquals(monday, next)
    }

    @Test
    fun weeklyRecurrenceHonorsSelectedWeekday() {
        // 2026-12-26 is Saturday; next Monday is 2026-12-28
        val sat = NexaReminderTimeCalculator.toEpochMillis(2026, 12, 26, 10, 0, "Asia/Kolkata")
        val next = NexaReminderTimeCalculator.computeNextOccurrence(
            baseTriggerMillis = sat,
            hour24 = 10,
            minute = 0,
            recurrence = NexaRecurrence.WEEKLY,
            zoneId = "Asia/Kolkata",
            selectedWeekdayCalendar = Calendar.MONDAY,
            nowMillis = sat + 1000L
        )
        val monday = NexaReminderTimeCalculator.toEpochMillis(2026, 12, 28, 10, 0, "Asia/Kolkata")
        assertEquals(monday, next)
        assertEquals("Every week (Mon)", NexaReminderTimeCalculator.repeatLabel(NexaRecurrence.WEEKLY, Calendar.MONDAY))
    }

    @Test
    fun monthlyRecurrenceClampsJan31ToFeb28AndFeb29AndRestores31() {
        // Non-leap year 2027: Jan 31 -> Feb 28 -> Mar 31
        val jan27 = NexaReminderTimeCalculator.toEpochMillis(2027, 1, 31, 9, 0, "Asia/Kolkata")
        val feb27 = NexaReminderTimeCalculator.computeNextOccurrence(
            baseTriggerMillis = jan27,
            hour24 = 9,
            minute = 0,
            recurrence = NexaRecurrence.MONTHLY,
            zoneId = "Asia/Kolkata",
            anchorDayOfMonth = 31,
            nowMillis = jan27 + 1000L
        )
        assertNotNull(feb27)
        assertEquals(NexaReminderTimeCalculator.toEpochMillis(2027, 2, 28, 9, 0, "Asia/Kolkata"), feb27)

        val mar27 = NexaReminderTimeCalculator.computeNextOccurrence(
            baseTriggerMillis = feb27!!,
            hour24 = 9,
            minute = 0,
            recurrence = NexaRecurrence.MONTHLY,
            zoneId = "Asia/Kolkata",
            anchorDayOfMonth = 31,
            nowMillis = feb27 + 1000L
        )
        assertEquals(NexaReminderTimeCalculator.toEpochMillis(2027, 3, 31, 9, 0, "Asia/Kolkata"), mar27)

        // Leap year 2028: Jan 31 -> Feb 29
        val jan28 = NexaReminderTimeCalculator.toEpochMillis(2028, 1, 31, 9, 0, "Asia/Kolkata")
        val feb28 = NexaReminderTimeCalculator.computeNextOccurrence(
            baseTriggerMillis = jan28,
            hour24 = 9,
            minute = 0,
            recurrence = NexaRecurrence.MONTHLY,
            zoneId = "Asia/Kolkata",
            anchorDayOfMonth = 31,
            nowMillis = jan28 + 1000L
        )
        assertEquals(NexaReminderTimeCalculator.toEpochMillis(2028, 2, 29, 9, 0, "Asia/Kolkata"), feb28)
    }

    @Test
    fun yearlyRecurrenceHandlesLeapDay() {
        val leap = NexaReminderTimeCalculator.toEpochMillis(2028, 2, 29, 7, 15, "Asia/Kolkata")
        val next = NexaReminderTimeCalculator.computeNextOccurrence(
            baseTriggerMillis = leap,
            hour24 = 7,
            minute = 15,
            recurrence = NexaRecurrence.YEARLY,
            zoneId = "Asia/Kolkata",
            anchorDayOfMonth = 29,
            anchorMonth1Based = 2,
            nowMillis = leap + 1000L
        )
        assertEquals(NexaReminderTimeCalculator.toEpochMillis(2029, 2, 28, 7, 15, "Asia/Kolkata"), next)
    }

    @Test
    fun dstTransitionPreservesWallClockTimeInNewYork() {
        // US DST starts Sunday 2027-03-14 at 02:00 -> 03:00 EDT
        val before = NexaReminderTimeCalculator.toEpochMillis(2027, 3, 13, 9, 0, "America/New_York")
        val after = NexaReminderTimeCalculator.computeNextOccurrence(
            baseTriggerMillis = before,
            hour24 = 9,
            minute = 0,
            recurrence = NexaRecurrence.DAILY,
            zoneId = "America/New_York",
            nowMillis = before + 1000L
        )
        assertNotNull(after)
        val cal = Calendar.getInstance(TimeZone.getTimeZone("America/New_York")).apply { timeInMillis = after!! }
        assertEquals(14, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
        // 23-hour day across spring-forward DST
        assertEquals(23L * 3600L * 1000L, after!! - before)
    }
}
