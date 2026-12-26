package ai.nexa.personal.service

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/**
 * Pure-JVM, API-24+-compatible date/time/recurrence/timezone calculator for NEXA ONE v1.1.5.
 * Uses IANA TimeZone IDs (default "Asia/Kolkata") so DST and timezone shifts remain exact.
 */
object NexaReminderTimeCalculator {
    const val DEFAULT_TIMEZONE_ID = "Asia/Kolkata"
    const val DEFAULT_TIMEZONE_LABEL = "GMT +05:30 — India Standard Time"

    val COMMON_TIMEZONES: List<Pair<String, String>> = listOf(
        "Asia/Kolkata" to "GMT +05:30 — India Standard Time",
        "UTC" to "GMT +00:00 — Coordinated Universal Time",
        "Asia/Dubai" to "GMT +04:00 — Gulf Standard Time",
        "Asia/Singapore" to "GMT +08:00 — Singapore Time",
        "Asia/Tokyo" to "GMT +09:00 — Japan Standard Time",
        "Europe/London" to "London (GMT/BST)",
        "Europe/Berlin" to "Berlin (CET/CEST)",
        "America/New_York" to "New York (EST/EDT)",
        "America/Chicago" to "Chicago (CST/CDT)",
        "America/Los_Angeles" to "Los Angeles (PST/PDT)",
        "Australia/Sydney" to "Sydney (AEST/AEDT)"
    )

    fun safeTimeZone(zoneId: String?): TimeZone {
        val cleaned = zoneId?.trim().orEmpty().ifBlank { DEFAULT_TIMEZONE_ID }
        val tz = TimeZone.getTimeZone(cleaned)
        // TimeZone.getTimeZone silently returns GMT for unknown IDs; fall back cleanly.
        return if (cleaned.equals("GMT", ignoreCase = true) || cleaned.equals("UTC", ignoreCase = true) || tz.id != "GMT") {
            tz
        } else {
            TimeZone.getTimeZone(DEFAULT_TIMEZONE_ID)
        }
    }

    fun isValidZoneId(zoneId: String): Boolean {
        val cleaned = zoneId.trim()
        if (cleaned.isBlank()) return false
        return cleaned.equals("GMT", ignoreCase = true) || TimeZone.getAvailableIDs().contains(cleaned)
    }

    fun formatZoneDisplay(zoneId: String?, atMillis: Long = System.currentTimeMillis()): String {
        val tz = safeTimeZone(zoneId)
        val offsetMs = tz.getOffset(atMillis)
        val sign = if (offsetMs >= 0) "+" else "-"
        val absMinutes = abs(offsetMs) / 60_000
        val hrs = absMinutes / 60
        val mins = absMinutes % 60
        val name = if (tz.id == "Asia/Kolkata") {
            "India Standard Time"
        } else {
            tz.getDisplayName(tz.inDaylightTime(Date(atMillis)), TimeZone.LONG, Locale.US)
        }
        return String.format(Locale.US, "GMT %s%02d:%02d — %s", sign, hrs, mins, name)
    }

    fun maxDayInMonth(year: Int, month1Based: Int): Int {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, (month1Based - 1).coerceIn(0, 11))
            set(Calendar.DAY_OF_MONTH, 1)
        }
        return cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    fun toHour24(hour12: Int, isPm: Boolean): Int {
        val h = hour12.coerceIn(1, 12)
        return when {
            h == 12 && !isPm -> 0
            h == 12 && isPm -> 12
            isPm -> h + 12
            else -> h
        }
    }

    fun toHour12AndPm(hour24: Int): Pair<Int, Boolean> {
        val h = hour24.coerceIn(0, 23)
        val isPm = h >= 12
        val h12 = when {
            h == 0 -> 12
            h > 12 -> h - 12
            else -> h
        }
        return h12 to isPm
    }

    fun toEpochMillis(
        year: Int,
        month1Based: Int,
        dayOfMonth: Int,
        hour24: Int,
        minute: Int,
        zoneId: String = DEFAULT_TIMEZONE_ID
    ): Long {
        val safeMonth = month1Based.coerceIn(1, 12)
        val safeDay = dayOfMonth.coerceIn(1, maxDayInMonth(year, safeMonth))
        val cal = Calendar.getInstance(safeTimeZone(zoneId)).apply {
            clear()
            isLenient = false
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, safeMonth - 1)
            set(Calendar.DAY_OF_MONTH, safeDay)
            set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    /**
     * Computes the next future occurrence for a recurring schedule, preserving wall-clock
     * hour/minute in its stored IANA timezone and clamping month-end / leap-year dates safely.
     */
    fun computeNextOccurrence(
        baseTriggerMillis: Long,
        hour24: Int,
        minute: Int,
        recurrence: NexaRecurrence,
        zoneId: String = DEFAULT_TIMEZONE_ID,
        anchorDayOfMonth: Int = 0,
        anchorMonth1Based: Int = 0,
        selectedWeekdayCalendar: Int = 0, // Calendar.MONDAY..Calendar.SUNDAY
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        if (recurrence == NexaRecurrence.NONE) return null
        val tz = safeTimeZone(zoneId)
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = baseTriggerMillis
            set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
            set(Calendar.MINUTE, minute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val origDay = if (anchorDayOfMonth in 1..31) anchorDayOfMonth else cal.get(Calendar.DAY_OF_MONTH)
        val origMonth0 = if (anchorMonth1Based in 1..12) anchorMonth1Based - 1 else cal.get(Calendar.MONTH)

        var guard = 0
        while (cal.timeInMillis <= nowMillis && guard < 4000) {
            guard++
            when (recurrence) {
                NexaRecurrence.DAILY -> {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                    cal.set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
                    cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                }
                NexaRecurrence.WEEKDAYS -> {
                    cal.add(Calendar.DAY_OF_YEAR, 1)
                    while (cal.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY ||
                        cal.get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY
                    ) {
                        cal.add(Calendar.DAY_OF_YEAR, 1)
                    }
                    cal.set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
                    cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                }
                NexaRecurrence.WEEKLY -> {
                    if (selectedWeekdayCalendar in Calendar.SUNDAY..Calendar.SATURDAY) {
                        cal.add(Calendar.DAY_OF_YEAR, 1)
                        while (cal.get(Calendar.DAY_OF_WEEK) != selectedWeekdayCalendar) {
                            cal.add(Calendar.DAY_OF_YEAR, 1)
                        }
                    } else {
                        cal.add(Calendar.DAY_OF_YEAR, 7)
                    }
                    cal.set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
                    cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                }
                NexaRecurrence.MONTHLY -> {
                    val year = cal.get(Calendar.YEAR)
                    val month0 = cal.get(Calendar.MONTH)
                    val nextYear = year + (month0 + 1) / 12
                    val nextMonth0 = (month0 + 1) % 12
                    val clampedDay = origDay.coerceAtMost(maxDayInMonth(nextYear, nextMonth0 + 1))
                    cal.clear()
                    cal.set(Calendar.YEAR, nextYear)
                    cal.set(Calendar.MONTH, nextMonth0)
                    cal.set(Calendar.DAY_OF_MONTH, clampedDay)
                    cal.set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
                    cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                }
                NexaRecurrence.YEARLY -> {
                    val nextYear = cal.get(Calendar.YEAR) + 1
                    val clampedDay = origDay.coerceAtMost(maxDayInMonth(nextYear, origMonth0 + 1))
                    cal.clear()
                    cal.set(Calendar.YEAR, nextYear)
                    cal.set(Calendar.MONTH, origMonth0)
                    cal.set(Calendar.DAY_OF_MONTH, clampedDay)
                    cal.set(Calendar.HOUR_OF_DAY, hour24.coerceIn(0, 23))
                    cal.set(Calendar.MINUTE, minute.coerceIn(0, 59))
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                }
                NexaRecurrence.NONE -> return null
            }
        }
        return if (cal.timeInMillis > nowMillis) cal.timeInMillis else null
    }

    fun format12Hour(hour24: Int, minute: Int): String {
        val (h12, isPm) = toHour12AndPm(hour24)
        return String.format(Locale.US, "%d:%02d %s", h12, minute.coerceIn(0, 59), if (isPm) "PM" else "AM")
    }

    fun formatFullDateTime(epochMillis: Long, zoneId: String = DEFAULT_TIMEZONE_ID): String {
        val fmt = SimpleDateFormat("EEE, MMM d, yyyy · h:mm a", Locale.US)
        fmt.timeZone = safeTimeZone(zoneId)
        return fmt.format(Date(epochMillis))
    }

    fun formatDateOnly(epochMillis: Long, zoneId: String = DEFAULT_TIMEZONE_ID): String {
        val fmt = SimpleDateFormat("MMM d, yyyy", Locale.US)
        fmt.timeZone = safeTimeZone(zoneId)
        return fmt.format(Date(epochMillis))
    }

    fun repeatLabel(recurrence: NexaRecurrence, selectedWeekdayCalendar: Int = 0): String = when (recurrence) {
        NexaRecurrence.NONE -> "Never"
        NexaRecurrence.DAILY -> "Every day"
        NexaRecurrence.WEEKDAYS -> "Weekdays"
        NexaRecurrence.WEEKLY -> {
            val dayName = when (selectedWeekdayCalendar) {
                Calendar.MONDAY -> "Mon"
                Calendar.TUESDAY -> "Tue"
                Calendar.WEDNESDAY -> "Wed"
                Calendar.THURSDAY -> "Thu"
                Calendar.FRIDAY -> "Fri"
                Calendar.SATURDAY -> "Sat"
                Calendar.SUNDAY -> "Sun"
                else -> ""
            }
            if (dayName.isNotBlank()) "Every week ($dayName)" else "Every week"
        }
        NexaRecurrence.MONTHLY -> "Every month"
        NexaRecurrence.YEARLY -> "Every year"
    }
}
