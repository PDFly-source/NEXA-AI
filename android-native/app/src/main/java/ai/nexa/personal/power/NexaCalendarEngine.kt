package ai.nexa.personal.power

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaRecurrence
import ai.nexa.personal.service.NexaReminderStyle
import ai.nexa.personal.service.NexaScheduleKind
import ai.nexa.personal.service.NexaScheduledItem
import ai.nexa.personal.service.ScheduleResult
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class NexaCalendarAccount(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val accountType: String,
    val isPrimary: Boolean,
    val isGoogleCalendar: Boolean,
    val isWritable: Boolean
)

data class NexaCalendarEvent(
    val eventId: Long,
    val calendarId: Long,
    val calendarName: String,
    val accountName: String,
    val isGoogleCalendar: Boolean,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val allDay: Boolean = false,
    val location: String = "",
    val notes: String = "",
    val rrule: String? = null,
    val isPrivate: Boolean = false,
    val linkedAlarmId: String? = null,
    val reminderMinutesBefore: Int = 10,
    val asAlarm: Boolean = false
)

data class NexaCalendarEventRequest(
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val location: String = "",
    val notes: String = "",
    val rrule: String? = null,
    val attendees: List<String> = emptyList(),
    val isPrivate: Boolean = false,
    val reminderMinutesBefore: Int = 10,
    val asAlarm: Boolean = false,
    val timezoneId: String = NexaCalendarEngine.DEFAULT_TIMEZONE_ID
)

data class NexaCalendarActionResult(
    val ok: Boolean,
    val verified: Boolean = false,
    val message: String,
    val events: List<NexaCalendarEvent> = emptyList(),
    val event: NexaCalendarEvent? = null,
    val conflictingEvents: List<NexaCalendarEvent> = emptyList(),
    val requiresConflictConfirmation: Boolean = false,
    val requiresAttendeeConfirmation: Boolean = false,
    val needsTimeClarification: Boolean = false,
    val missingPermission: String? = null
)

enum class CalendarVoiceAction {
    CREATE,
    LIST_TODAY,
    LIST_TOMORROW,
    LIST_WEEK,
    LIST_UPCOMING,
    NEXT_EVENT,
    NEXT_REMINDER,
    CHECK_FREE_BUSY,
    CHECK_OVERLAPS,
    SEARCH_EVENTS,
    UPDATE,
    DELETE,
    OPEN_CALENDAR
}

data class ParsedCalendarVoiceCommand(
    val action: CalendarVoiceAction,
    val title: String = "",
    val startMillis: Long = 0L,
    val endMillis: Long = 0L,
    val durationMinutes: Int = 60,
    val location: String = "",
    val notes: String = "",
    val rrule: String? = null,
    val asAlarm: Boolean = false,
    val reminderMinutesBefore: Int = 10,
    val needsTimeClarification: Boolean = false,
    val clarificationPrompt: String? = null,
    val timezoneId: String = NexaCalendarEngine.DEFAULT_TIMEZONE_ID
)

enum class PendingCalendarKind {
    AM_PM_CLARIFICATION,
    CONFLICT_CONFIRMATION,
    ATTENDEE_CONFIRMATION
}

data class PendingCalendarAction(
    val kind: PendingCalendarKind,
    val rawText: String,
    val request: NexaCalendarEventRequest? = null,
    val eventIdForUpdate: Long? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class PendingFollowUpResolution(
    val cancelled: Boolean = false,
    val message: String? = null,
    val parsedCommand: ParsedCalendarVoiceCommand? = null,
    val confirmedRequest: NexaCalendarEventRequest? = null,
    val conflictConfirmed: Boolean = false,
    val attendeeConfirmed: Boolean = false,
    val eventIdForUpdate: Long? = null
)

object NexaCalendarEngine {

    const val PENDING_TIMEOUT_MS = 120_000L

    @Volatile
    var pendingAction: PendingCalendarAction? = null
        private set

    fun clearPendingAction() {
        pendingAction = null
    }

    fun hasActivePendingAction(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val p = pendingAction ?: return false
        if (nowMillis - p.createdAtMs > PENDING_TIMEOUT_MS) {
            pendingAction = null
            return false
        }
        return true
    }

    fun isPendingFollowUpReply(text: String, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!hasActivePendingAction(nowMillis)) return false
        val lower = text.trim().lowercase(Locale.US)
        val tokens = setOf(
            "am", "pm", "puwa", "subah", "morning", "sokal", "bikal", "rati", "shaam", "raat",
            "evening", "afternoon", "hoi", "yes", "haan", "ha", "ok", "okay", "confirm",
            "add kora", "hoi add kora", "karo", "kora", "save", "proceed",
            "no", "nohoi", "nahi", "cancel", "batil", "nakora", "mat karo", "thak"
        )
        return lower in tokens ||
            Regex("""^(am|pm|puwa|bikal|rati|subah|shaam|hoi|yes|no|nohoi|cancel)\b""").containsMatchIn(lower)
    }

    fun setPendingActionForTest(action: PendingCalendarAction?) {
        pendingAction = action
    }

    fun resolvePendingFollowUp(
        replyText: String,
        nowMillis: Long = System.currentTimeMillis()
    ): PendingFollowUpResolution? {
        val pending = pendingAction ?: return null
        if (nowMillis - pending.createdAtMs > PENDING_TIMEOUT_MS) {
            pendingAction = null
            return null
        }
        val lower = replyText.trim().lowercase(Locale.US).trimEnd('.', '!', '?')
        val cancelWords = setOf("no", "nohoi", "nahi", "cancel", "batil", "nakora", "mat karo", "thak")
        if (cancelWords.any { lower == it || lower.startsWith("$it ") }) {
            pendingAction = null
            return PendingFollowUpResolution(
                cancelled = true,
                message = "Thik ase, pending calendar event cancel kori dilu."
            )
        }
        return when (pending.kind) {
            PendingCalendarKind.AM_PM_CLARIFICATION -> {
                val amPmTokens = listOf("am", "pm", "puwa", "subah", "morning", "sokal", "bikal", "rati", "shaam", "raat", "evening", "afternoon", "duporiya")
                if (amPmTokens.none { lower == it || lower.contains(it) }) return null
                val combined = "${pending.rawText} $lower"
                val reparsed = parseCalendarVoiceCommand(combined, nowMillis = nowMillis)
                if (reparsed.needsTimeClarification) return null
                pendingAction = null
                PendingFollowUpResolution(
                    parsedCommand = reparsed,
                    eventIdForUpdate = pending.eventIdForUpdate
                )
            }
            PendingCalendarKind.CONFLICT_CONFIRMATION, PendingCalendarKind.ATTENDEE_CONFIRMATION -> {
                val confirmWords = setOf("yes", "hoi", "haan", "ha", "ok", "okay", "confirm", "add kora", "hoi add kora", "karo", "kora", "save", "proceed")
                if (confirmWords.none { lower == it || lower.contains(it) }) return null
                pendingAction = null
                PendingFollowUpResolution(
                    confirmedRequest = pending.request,
                    conflictConfirmed = (pending.kind == PendingCalendarKind.CONFLICT_CONFIRMATION),
                    attendeeConfirmed = (pending.kind == PendingCalendarKind.ATTENDEE_CONFIRMATION),
                    eventIdForUpdate = pending.eventIdForUpdate
                )
            }
        }
    }

    const val DEFAULT_TIMEZONE_ID = "Asia/Calcutta"
    private const val PREFS_CAL_LINKS = "nexa_calendar_links"

    fun safeTimeZone(timezoneId: String = DEFAULT_TIMEZONE_ID): TimeZone {
        val id = timezoneId.trim().ifBlank { DEFAULT_TIMEZONE_ID }
        return TimeZone.getTimeZone(id)
    }

    fun hasReadPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun hasWritePermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun formatDateTime(millis: Long, timezoneId: String = DEFAULT_TIMEZONE_ID): String {
        val fmt = SimpleDateFormat("EEE, dd MMM • hh:mm a", Locale.ENGLISH).apply {
            timeZone = safeTimeZone(timezoneId)
        }
        return fmt.format(Date(millis))
    }

    fun formatTimeOnly(millis: Long, timezoneId: String = DEFAULT_TIMEZONE_ID): String {
        val fmt = SimpleDateFormat("hh:mm a", Locale.ENGLISH).apply {
            timeZone = safeTimeZone(timezoneId)
        }
        return fmt.format(Date(millis))
    }

    /** Pure-JVM overlap check for unit tests and runtime conflict detection. */
    fun detectOverlaps(
        candidateStart: Long,
        candidateEnd: Long,
        existingEvents: List<NexaCalendarEvent>,
        excludeEventId: Long? = null
    ): List<NexaCalendarEvent> {
        val safeEnd = if (candidateEnd > candidateStart) candidateEnd else candidateStart + 3_600_000L
        return existingEvents.filter { ev ->
            if (excludeEventId != null && ev.eventId == excludeEventId) return@filter false
            if (ev.allDay) return@filter false
            ev.startMillis < safeEnd && ev.endMillis > candidateStart
        }
    }

    /** Pure-JVM free/busy check for Calendar Intelligence ("Am I free at 3 PM?"). */
    fun isSlotFree(
        slotStart: Long,
        slotEnd: Long,
        existingEvents: List<NexaCalendarEvent>
    ): Boolean = detectOverlaps(slotStart, slotEnd, existingEvents).isEmpty()

    /** Pure-JVM overlap scanner ("Do I have any events that overlap?"). */
    fun findOverlappingPairs(events: List<NexaCalendarEvent>): List<Pair<NexaCalendarEvent, NexaCalendarEvent>> {
        val sorted = events.filter { !it.allDay }.sortedBy { it.startMillis }
        val pairs = mutableListOf<Pair<NexaCalendarEvent, NexaCalendarEvent>>()
        for (i in 0 until sorted.size) {
            for (j in i + 1 until sorted.size) {
                val a = sorted[i]
                val b = sorted[j]
                if (b.startMillis < a.endMillis) {
                    pairs.add(a to b)
                } else {
                    break
                }
            }
        }
        return pairs
    }

    /** Privacy guard: never leak private event details externally. */
    fun formatEventSummaryForShare(event: NexaCalendarEvent, includePrivateDetails: Boolean = false): String {
        val time = formatDateTime(event.startMillis)
        return if (event.isPrivate && !includePrivateDetails) {
            "Busy ($time)"
        } else {
            val loc = if (event.location.isNotBlank()) " @ ${event.location}" else ""
            "${event.title} ($time$loc)"
        }
    }

    fun listCalendars(context: Context): List<NexaCalendarAccount> {
        if (!hasReadPermission(context)) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.IS_PRIMARY,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL
        )
        val accounts = mutableListOf<NexaCalendarAccount>()
        runCatching {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                "${CalendarContract.Calendars.VISIBLE} = 1",
                null,
                null
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val display = cursor.getString(1) ?: "Calendar"
                    val accName = cursor.getString(2) ?: ""
                    val accType = cursor.getString(3) ?: ""
                    val primary = cursor.getInt(4) == 1
                    val access = cursor.getInt(5)
                    val writable = access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
                    accounts.add(
                        NexaCalendarAccount(
                            id = id,
                            displayName = display,
                            accountName = accName,
                            accountType = accType,
                            isPrimary = primary,
                            isGoogleCalendar = accType.equals("com.google", ignoreCase = true),
                            isWritable = writable
                        )
                    )
                }
            }
        }
        return accounts.sortedWith(
            compareByDescending<NexaCalendarAccount> { it.isWritable }
                .thenByDescending { it.isGoogleCalendar }
                .thenByDescending { it.isPrimary }
        )
    }

    fun listEvents(context: Context, startMillis: Long, endMillis: Long): List<NexaCalendarEvent> {
        if (!hasReadPermission(context)) return emptyList()
        val calMap = listCalendars(context).associateBy { it.id }
        val builder = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(builder, startMillis)
        ContentUris.appendId(builder, endMillis)
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.CALENDAR_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.DESCRIPTION,
            CalendarContract.Instances.RRULE,
            CalendarContract.Instances.ACCESS_LEVEL
        )
        val events = mutableListOf<NexaCalendarEvent>()
        runCatching {
            context.contentResolver.query(
                builder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    val eventId = cursor.getLong(0)
                    val calId = cursor.getLong(1)
                    val cal = calMap[calId]
                    val linkedAlarmId = getLinkedAlarmId(context, eventId)
                    val linkedAlarm = linkedAlarmId?.let { id -> NexaAlarmStore.listAll().firstOrNull { it.id == id } }
                    val accessLevel = cursor.getInt(9)
                    events.add(
                        NexaCalendarEvent(
                            eventId = eventId,
                            calendarId = calId,
                            calendarName = cal?.displayName ?: "Calendar",
                            accountName = cal?.accountName ?: "",
                            isGoogleCalendar = cal?.isGoogleCalendar == true,
                            title = cursor.getString(2)?.ifBlank { "Untitled Event" } ?: "Untitled Event",
                            startMillis = cursor.getLong(3),
                            endMillis = cursor.getLong(4),
                            allDay = cursor.getInt(5) == 1,
                            location = cursor.getString(6) ?: "",
                            notes = cursor.getString(7) ?: "",
                            rrule = cursor.getString(8),
                            isPrivate = accessLevel == CalendarContract.Events.ACCESS_PRIVATE ||
                                accessLevel == CalendarContract.Events.ACCESS_CONFIDENTIAL,
                            linkedAlarmId = linkedAlarmId,
                            asAlarm = linkedAlarm?.kind == NexaScheduleKind.ALARM
                        )
                    )
                }
            }
        }
        return events
    }

    fun listTodayEvents(context: Context, timezoneId: String = DEFAULT_TIMEZONE_ID): NexaCalendarActionResult {
        if (!hasReadPermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar permission (READ_CALENDAR) lage. Settings-t Calendar permission allow kori diba.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        val tz = safeTimeZone(timezoneId)
        val startCal = Calendar.getInstance(tz).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val endCal = Calendar.getInstance(tz).apply {
            timeInMillis = startCal.timeInMillis
            add(Calendar.DAY_OF_YEAR, 1)
        }
        val events = listEvents(context, startCal.timeInMillis, endCal.timeInMillis)
        val msg = if (events.isEmpty()) {
            "Aaji calendar-t kunu event nai."
        } else {
            val summary = events.take(5).joinToString("; ") { ev ->
                val syncTag = if (ev.isGoogleCalendar) " [Google]" else ""
                "${ev.title} (${formatTimeOnly(ev.startMillis, timezoneId)}$syncTag)"
            }
            "Aaji ${events.size} ta event ase: $summary."
        }
        return NexaCalendarActionResult(ok = true, verified = true, message = msg, events = events)
    }

    fun listUpcomingEvents(context: Context, daysAhead: Int = 14): NexaCalendarActionResult {
        if (!hasReadPermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar permission (READ_CALENDAR) lage.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        val now = System.currentTimeMillis()
        val end = now + daysAhead.toLong() * 86_400_000L
        val events = listEvents(context, now, end)
        val msg = if (events.isEmpty()) {
            "Ahonte $daysAhead din-t kunu event nai."
        } else {
            val summary = events.take(5).joinToString("; ") { "${it.title} (${formatDateTime(it.startMillis)})" }
            "Upcoming ${events.size} events: $summary."
        }
        return NexaCalendarActionResult(ok = true, verified = true, message = msg, events = events)
    }

    fun getNextEvent(context: Context): NexaCalendarActionResult {
        if (!hasReadPermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar permission (READ_CALENDAR) lage.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        val now = System.currentTimeMillis()
        val events = listEvents(context, now, now + 30L * 86_400_000L)
        val next = events.firstOrNull { it.endMillis >= now }
            ?: return NexaCalendarActionResult(ok = true, verified = true, message = "Ahonte kunu upcoming event nai.")
        val syncTag = if (next.isGoogleCalendar) " (Google Calendar)" else ""
        return NexaCalendarActionResult(
            ok = true,
            verified = true,
            message = "Next event: ${next.title} — ${formatDateTime(next.startMillis)}$syncTag.",
            events = listOf(next),
            event = next
        )
    }

    fun listTomorrowEvents(context: Context, timezoneId: String = DEFAULT_TIMEZONE_ID): NexaCalendarActionResult {
        if (!hasReadPermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar permission (READ_CALENDAR) lage.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        val tz = safeTimeZone(timezoneId)
        val startCal = Calendar.getInstance(tz).apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val endCal = Calendar.getInstance(tz).apply {
            timeInMillis = startCal.timeInMillis
            add(Calendar.DAY_OF_YEAR, 1)
        }
        val events = listEvents(context, startCal.timeInMillis, endCal.timeInMillis)
        val msg = if (events.isEmpty()) {
            "Kalile calendar-t kunu event nai."
        } else {
            val summary = events.take(5).joinToString("; ") { "${it.title} (${formatTimeOnly(it.startMillis, timezoneId)})" }
            "Kalile ${events.size} ta event ase: $summary."
        }
        return NexaCalendarActionResult(ok = true, verified = true, message = msg, events = events)
    }

    fun listWeekEvents(context: Context, timezoneId: String = DEFAULT_TIMEZONE_ID): NexaCalendarActionResult {
        if (!hasReadPermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar permission (READ_CALENDAR) lage.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        val now = System.currentTimeMillis()
        val end = now + 7L * 86_400_000L
        val events = listEvents(context, now, end)
        val msg = if (events.isEmpty()) {
            "Ei soptahot calendar-t kunu event nai."
        } else {
            val summary = events.take(6).joinToString("; ") { "${it.title} (${formatDateTime(it.startMillis, timezoneId)})" }
            "This week (${events.size} events): $summary."
        }
        return NexaCalendarActionResult(ok = true, verified = true, message = msg, events = events)
    }

    fun checkFreeAt(context: Context, slotStart: Long, slotEnd: Long, timezoneId: String = DEFAULT_TIMEZONE_ID): NexaCalendarActionResult {
        if (!hasReadPermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar permission (READ_CALENDAR) lage. Free/busy check koribo nuwaru.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        val nearby = listEvents(context, slotStart - 12 * 3_600_000L, slotEnd + 12 * 3_600_000L)
        val busy = detectOverlaps(slotStart, slotEnd, nearby)
        val timeLabel = formatDateTime(slotStart, timezoneId)
        val msg = if (busy.isEmpty()) {
            "Hoi, $timeLabel-t tumi free asa (no conflicting events)."
        } else {
            val conflictStr = busy.joinToString(", ") { "${it.title} (${formatTimeOnly(it.startMillis, timezoneId)})" }
            "Nohoi, $timeLabel-t $conflictStr scheduled ase."
        }
        return NexaCalendarActionResult(ok = true, verified = true, message = msg, events = busy)
    }

    fun checkOverlaps(context: Context): NexaCalendarActionResult {
        if (!hasReadPermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar permission (READ_CALENDAR) lage.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        val now = System.currentTimeMillis()
        val upcoming = listEvents(context, now, now + 14L * 86_400_000L)
        val pairs = findOverlappingPairs(upcoming)
        val msg = if (pairs.isEmpty()) {
            "Ahonte 14 din-t kunu overlapping event nai."
        } else {
            val desc = pairs.take(3).joinToString("; ") { (a, b) ->
                "${a.title} & ${b.title} (${formatDateTime(b.startMillis)})"
            }
            "${pairs.size} overlapping event(s) found: $desc."
        }
        return NexaCalendarActionResult(ok = true, verified = true, message = msg, events = pairs.flatMap { listOf(it.first, it.second) }.distinctBy { it.eventId })
    }

    fun searchEvents(context: Context, query: String): NexaCalendarActionResult {
        if (!hasReadPermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar permission (READ_CALENDAR) lage.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        val now = System.currentTimeMillis()
        val all = listEvents(context, now - 30L * 86_400_000L, now + 90L * 86_400_000L)
        val q = query.trim().lowercase(Locale.US)
        val hits = all.filter {
            it.title.lowercase(Locale.US).contains(q) ||
                it.location.lowercase(Locale.US).contains(q) ||
                it.notes.lowercase(Locale.US).contains(q)
        }
        val msg = if (hits.isEmpty()) {
            "\"$query\"-r kunu calendar event pua najai."
        } else {
            val summary = hits.take(5).joinToString("; ") { "${it.title} (${formatDateTime(it.startMillis)})" }
            "Found ${hits.size} event(s): $summary."
        }
        return NexaCalendarActionResult(ok = true, verified = true, message = msg, events = hits)
    }

    fun getNextReminderSummary(): NexaCalendarActionResult {
        val next = NexaAlarmStore.nextUpcoming()
            ?: return NexaCalendarActionResult(ok = true, verified = true, message = "No upcoming reminder or alarm scheduled.")
        return NexaCalendarActionResult(
            ok = true,
            verified = true,
            message = "Next reminder: ${next.title} — ${formatDateTime(next.triggerAtMillis, next.timezoneId)}."
        )
    }

    fun createEvent(
        context: Context,
        request: NexaCalendarEventRequest,
        conflictConfirmed: Boolean = false,
        attendeeConfirmed: Boolean = false
    ): NexaCalendarActionResult {
        if (!hasReadPermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar permission (READ_CALENDAR) nai. Permission allow kori diba.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        if (!hasWritePermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar write permission (WRITE_CALENDAR) nai. Settings-t allow korilehe event save koribo parim.",
                missingPermission = Manifest.permission.WRITE_CALENDAR
            )
        }
        if (request.attendees.isNotEmpty() && !attendeeConfirmed) {
            return NexaCalendarActionResult(
                ok = false,
                requiresAttendeeConfirmation = true,
                message = "Attendee invite pathabo lagibo (${request.attendees.joinToString(", ")}). Confirm korile patham."
            )
        }

        val safeEnd = if (request.endMillis > request.startMillis) request.endMillis else request.startMillis + 3_600_000L
        val existingNearby = listEvents(context, request.startMillis - 12 * 3_600_000L, safeEnd + 12 * 3_600_000L)
        val conflicts = detectOverlaps(request.startMillis, safeEnd, existingNearby)
        if (conflicts.isNotEmpty() && !conflictConfirmed) {
            val conflictDesc = conflicts.joinToString(", ") { "${it.title} (${formatTimeOnly(it.startMillis)})" }
            return NexaCalendarActionResult(
                ok = false,
                conflictingEvents = conflicts,
                requiresConflictConfirmation = true,
                message = "Conflict alert: Ekei time-t $conflictDesc ase. Confirm korile add kori dim."
            )
        }

        val targetCal = listCalendars(context).firstOrNull { it.isWritable }
            ?: return NexaCalendarActionResult(
                ok = false,
                message = "Phone-t writable Calendar account pua najai. Google Calendar sync check koriba."
            )

        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, targetCal.id)
            put(CalendarContract.Events.TITLE, request.title.trim())
            put(CalendarContract.Events.DESCRIPTION, request.notes.trim())
            put(CalendarContract.Events.EVENT_LOCATION, request.location.trim())
            put(CalendarContract.Events.DTSTART, request.startMillis)
            put(CalendarContract.Events.DTEND, safeEnd)
            put(CalendarContract.Events.EVENT_TIMEZONE, request.timezoneId)
            put(
                CalendarContract.Events.ACCESS_LEVEL,
                if (request.isPrivate) CalendarContract.Events.ACCESS_PRIVATE else CalendarContract.Events.ACCESS_DEFAULT
            )
            if (!request.rrule.isNullOrBlank()) {
                put(CalendarContract.Events.RRULE, request.rrule)
            }
        }

        val insertedUri = runCatching {
            context.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values)
        }.getOrNull() ?: return NexaCalendarActionResult(
            ok = false,
            message = "Calendar Provider-t event save koribo nuwarilu."
        )

        val eventId = ContentUris.parseId(insertedUri)
        if (eventId <= 0L) {
            return NexaCalendarActionResult(ok = false, message = "Event ID verify nohol.")
        }

        // Add native Calendar reminder row
        runCatching {
            val remValues = ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, eventId)
                put(CalendarContract.Reminders.MINUTES, request.reminderMinutesBefore.coerceAtLeast(0))
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_ALERT)
            }
            context.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, remValues)
        }

        // Add attendees only after explicit confirmation
        if (request.attendees.isNotEmpty() && attendeeConfirmed) {
            request.attendees.forEach { email ->
                runCatching {
                    val att = ContentValues().apply {
                        put(CalendarContract.Attendees.EVENT_ID, eventId)
                        put(CalendarContract.Attendees.ATTENDEE_EMAIL, email.trim())
                        put(CalendarContract.Attendees.ATTENDEE_RELATIONSHIP, CalendarContract.Attendees.RELATIONSHIP_ATTENDEE)
                        put(CalendarContract.Attendees.ATTENDEE_TYPE, CalendarContract.Attendees.TYPE_REQUIRED)
                        put(CalendarContract.Attendees.ATTENDEE_STATUS, CalendarContract.Attendees.ATTENDEE_STATUS_INVITED)
                    }
                    context.contentResolver.insert(CalendarContract.Attendees.CONTENT_URI, att)
                }
            }
        }

        // Readback verification from Calendar Provider
        val verifiedEvent = readBackEventById(context, eventId, targetCal)
            ?: return NexaCalendarActionResult(
                ok = false,
                message = "Event insert korilu kintu readback verify nohol."
            )

        // Schedule linked NEXA Reminder / Alarm
        val linkedAlarmId = syncLinkedReminder(context, verifiedEvent, request)
        val finalEvent = verifiedEvent.copy(
            linkedAlarmId = linkedAlarmId,
            reminderMinutesBefore = request.reminderMinutesBefore,
            asAlarm = request.asAlarm
        )
        val remText = if (linkedAlarmId != null) {
            val mode = if (request.asAlarm) "alarm" else "reminder"
            " (${request.reminderMinutesBefore} min agote $mode set hol)"
        } else ""
        val calTag = if (targetCal.isGoogleCalendar) "Google Calendar (${targetCal.accountName})" else targetCal.displayName

        return NexaCalendarActionResult(
            ok = true,
            verified = true,
            event = finalEvent,
            events = listOf(finalEvent),
            message = "Calendar-t save hol: \"${finalEvent.title}\" — ${formatDateTime(finalEvent.startMillis, request.timezoneId)} [$calTag]$remText."
        )
    }

    fun updateEvent(
        context: Context,
        eventId: Long,
        request: NexaCalendarEventRequest,
        conflictConfirmed: Boolean = false
    ): NexaCalendarActionResult {
        if (!hasReadPermission(context) || !hasWritePermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar READ/WRITE permission lage.",
                missingPermission = Manifest.permission.WRITE_CALENDAR
            )
        }
        val safeEnd = if (request.endMillis > request.startMillis) request.endMillis else request.startMillis + 3_600_000L
        val existingNearby = listEvents(context, request.startMillis - 12 * 3_600_000L, safeEnd + 12 * 3_600_000L)
        val conflicts = detectOverlaps(request.startMillis, safeEnd, existingNearby, excludeEventId = eventId)
        if (conflicts.isNotEmpty() && !conflictConfirmed) {
            val conflictDesc = conflicts.joinToString(", ") { "${it.title} (${formatTimeOnly(it.startMillis)})" }
            return NexaCalendarActionResult(
                ok = false,
                conflictingEvents = conflicts,
                requiresConflictConfirmation = true,
                message = "Conflict alert: $conflictDesc ekei time-t ase. Confirm korile update korim."
            )
        }

        val values = ContentValues().apply {
            if (request.title.isNotBlank()) put(CalendarContract.Events.TITLE, request.title.trim())
            put(CalendarContract.Events.DTSTART, request.startMillis)
            put(CalendarContract.Events.DTEND, safeEnd)
            put(CalendarContract.Events.EVENT_TIMEZONE, request.timezoneId)
            if (request.location.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, request.location.trim())
            if (request.notes.isNotBlank()) put(CalendarContract.Events.DESCRIPTION, request.notes.trim())
            if (!request.rrule.isNullOrBlank()) put(CalendarContract.Events.RRULE, request.rrule)
        }
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val rows = runCatching { context.contentResolver.update(uri, values, null, null) }.getOrDefault(0)
        if (rows <= 0) {
            return NexaCalendarActionResult(ok = false, message = "Event #$eventId update koribo nuwarilu.")
        }

        // Cancel old linked reminder/alarm and reschedule with new time
        cancelLinkedReminder(context, eventId)
        val updated = readBackEventById(context, eventId, null)
            ?: return NexaCalendarActionResult(ok = false, message = "Event update readback verify nohol.")
        val linkedAlarmId = syncLinkedReminder(context, updated, request)
        val finalEvent = updated.copy(linkedAlarmId = linkedAlarmId, asAlarm = request.asAlarm)
        return NexaCalendarActionResult(
            ok = true,
            verified = true,
            event = finalEvent,
            events = listOf(finalEvent),
            message = "Event aru linked reminder update hol: \"${finalEvent.title}\" — ${formatDateTime(finalEvent.startMillis, request.timezoneId)}."
        )
    }

    fun deleteEvent(context: Context, eventId: Long): NexaCalendarActionResult {
        if (!hasWritePermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar WRITE_CALENDAR permission nai.",
                missingPermission = Manifest.permission.WRITE_CALENDAR
            )
        }
        val existing = readBackEventById(context, eventId, null)
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        val rows = runCatching { context.contentResolver.delete(uri, null, null) }.getOrDefault(0)
        cancelLinkedReminder(context, eventId)
        if (rows <= 0) {
            return NexaCalendarActionResult(ok = false, message = "Event delete koribo nuwarilu.")
        }
        val title = existing?.title ?: "Event #$eventId"
        return NexaCalendarActionResult(
            ok = true,
            verified = true,
            message = "Calendar event \"$title\" aru tar linked reminder/alarm cancel kori dilu."
        )
    }

    fun cancelEventByQuery(context: Context, query: String): NexaCalendarActionResult {
        if (!hasReadPermission(context) || !hasWritePermission(context)) {
            return NexaCalendarActionResult(
                ok = false,
                message = "Calendar READ/WRITE permission lage.",
                missingPermission = Manifest.permission.READ_CALENDAR
            )
        }
        val now = System.currentTimeMillis()
        val upcoming = listEvents(context, now - 3_600_000L, now + 30L * 86_400_000L)
        val q = query.trim().lowercase(Locale.US)
        val match = upcoming.firstOrNull { it.title.lowercase(Locale.US).contains(q) }
            ?: return NexaCalendarActionResult(ok = false, message = "\"$query\" naam-or kunu upcoming calendar event pua najai.")
        return deleteEvent(context, match.eventId)
    }

    private fun readBackEventById(
        context: Context,
        eventId: Long,
        knownCal: NexaCalendarAccount?
    ): NexaCalendarEvent? {
        if (!hasReadPermission(context)) return null
        val projection = arrayOf(
            CalendarContract.Events._ID,
            CalendarContract.Events.CALENDAR_ID,
            CalendarContract.Events.TITLE,
            CalendarContract.Events.DTSTART,
            CalendarContract.Events.DTEND,
            CalendarContract.Events.ALL_DAY,
            CalendarContract.Events.EVENT_LOCATION,
            CalendarContract.Events.DESCRIPTION,
            CalendarContract.Events.RRULE,
            CalendarContract.Events.ACCESS_LEVEL
        )
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
        return runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val calId = c.getLong(1)
                    NexaCalendarEvent(
                        eventId = c.getLong(0),
                        calendarId = calId,
                        calendarName = knownCal?.displayName ?: "Calendar",
                        accountName = knownCal?.accountName ?: "",
                        isGoogleCalendar = knownCal?.isGoogleCalendar == true,
                        title = c.getString(2) ?: "Event",
                        startMillis = c.getLong(3),
                        endMillis = c.getLong(4),
                        allDay = c.getInt(5) == 1,
                        location = c.getString(6) ?: "",
                        notes = c.getString(7) ?: "",
                        rrule = c.getString(8),
                        isPrivate = c.getInt(9) == CalendarContract.Events.ACCESS_PRIVATE
                    )
                } else null
            }
        }.getOrNull()
    }

    private fun syncLinkedReminder(
        context: Context,
        event: NexaCalendarEvent,
        request: NexaCalendarEventRequest
    ): String? {
        val leadMs = request.reminderMinutesBefore.coerceAtLeast(0) * 60_000L
        val triggerAt = (event.startMillis - leadMs).coerceAtLeast(System.currentTimeMillis() + 5_000L)
        val cal = Calendar.getInstance(safeTimeZone(request.timezoneId)).apply { timeInMillis = triggerAt }
        val alarmId = "cal_${event.eventId}"
        val recurrence = when {
            request.rrule?.contains("FREQ=DAILY", ignoreCase = true) == true -> NexaRecurrence.DAILY
            request.rrule?.contains("FREQ=WEEKLY", ignoreCase = true) == true -> NexaRecurrence.WEEKLY
            request.rrule?.contains("FREQ=MONTHLY", ignoreCase = true) == true -> NexaRecurrence.MONTHLY
            else -> NexaRecurrence.NONE
        }
        val item = NexaScheduledItem(
            id = alarmId,
            kind = if (request.asAlarm) NexaScheduleKind.ALARM else NexaScheduleKind.REMINDER,
            title = "Calendar: ${event.title}",
            hour = cal.get(Calendar.HOUR_OF_DAY),
            minute = cal.get(Calendar.MINUTE),
            triggerAtMillis = triggerAt,
            recurrence = recurrence,
            enabled = true,
            speakAloud = true,
            style = if (request.asAlarm) NexaReminderStyle.ALARM else NexaReminderStyle.BANNER,
            timezoneId = request.timezoneId,
            location = event.location,
            remarks = event.notes
        )
        val res = NexaAlarmEngine.schedule(context, item)
        if (res is ScheduleResult.Scheduled) {
            saveLinkedAlarmId(context, event.eventId, alarmId)
            return alarmId
        }
        return null
    }

    private fun cancelLinkedReminder(context: Context, eventId: Long) {
        val alarmId = getLinkedAlarmId(context, eventId) ?: "cal_$eventId"
        NexaAlarmEngine.cancel(context, alarmId)
        context.getSharedPreferences(PREFS_CAL_LINKS, Context.MODE_PRIVATE)
            .edit()
            .remove("ev_$eventId")
            .apply()
    }

    private fun saveLinkedAlarmId(context: Context, eventId: Long, alarmId: String) {
        context.getSharedPreferences(PREFS_CAL_LINKS, Context.MODE_PRIVATE)
            .edit()
            .putString("ev_$eventId", alarmId)
            .apply()
    }

    private fun getLinkedAlarmId(context: Context, eventId: Long): String? {
        return context.getSharedPreferences(PREFS_CAL_LINKS, Context.MODE_PRIVATE)
            .getString("ev_$eventId", null)
    }

    /**
     * Pure-JVM voice parser for Assamese / Hindi / English calendar commands.
     * Defaults to Asia/Calcutta timezone and asks AM/PM clarification when ambiguous.
     */
    fun parseCalendarVoiceCommand(
        rawText: String,
        nowMillis: Long = System.currentTimeMillis(),
        timezoneId: String = DEFAULT_TIMEZONE_ID
    ): ParsedCalendarVoiceCommand {
        val lower = rawText.trim().lowercase(Locale.US)
        val tz = safeTimeZone(timezoneId)

        if (lower.contains("next reminder") || lower.contains("agla reminder") || lower.contains("poroborti reminder")) {
            return ParsedCalendarVoiceCommand(action = CalendarVoiceAction.NEXT_REMINDER, timezoneId = timezoneId)
        }

        if (lower.contains("overlap")) {
            return ParsedCalendarVoiceCommand(action = CalendarVoiceAction.CHECK_OVERLAPS, timezoneId = timezoneId)
        }

        if (lower.contains("this week") || lower.contains("soptahot") || lower.contains("hafte") || lower.contains("week schedule")) {
            return ParsedCalendarVoiceCommand(action = CalendarVoiceAction.LIST_WEEK, timezoneId = timezoneId)
        }

        if (lower.contains("tomorrow") && (lower.contains("event") || lower.contains("schedule") || lower.contains("what do i have")) ||
            lower.contains("kalile ki ki event") || lower.contains("kal kya") && lower.contains("event")
        ) {
            return ParsedCalendarVoiceCommand(action = CalendarVoiceAction.LIST_TOMORROW, timezoneId = timezoneId)
        }

        if (lower.contains("free") && (lower.contains("am i") || lower.contains("asu") || lower.contains("hoon") || lower.contains("at "))) {
            val tm = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""").find(lower)
            val h = tm?.groupValues?.get(1)?.toIntOrNull() ?: 15
            val min = tm?.groupValues?.get(2)?.toIntOrNull() ?: 0
            val ap = tm?.groupValues?.get(3)?.lowercase(Locale.US)
            val h24 = when {
                ap == "pm" && h < 12 -> h + 12
                ap == "am" && h == 12 -> 0
                else -> h
            }
            val cal = Calendar.getInstance(tz).apply {
                timeInMillis = nowMillis
                if (lower.contains("tomorrow") || lower.contains("kalile")) add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, h24.coerceIn(0, 23))
                set(Calendar.MINUTE, min.coerceIn(0, 59))
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            return ParsedCalendarVoiceCommand(
                action = CalendarVoiceAction.CHECK_FREE_BUSY,
                startMillis = cal.timeInMillis,
                endMillis = cal.timeInMillis + 3_600_000L,
                timezoneId = timezoneId
            )
        }

        if (lower.contains("next event") || lower.contains("agla event") || lower.contains("poroborti event") ||
            (lower.contains("next") && (lower.contains("meeting") || lower.contains("schedule")))
        ) {
            return ParsedCalendarVoiceCommand(action = CalendarVoiceAction.NEXT_EVENT, timezoneId = timezoneId)
        }

        if (lower.contains("aaji ki ki event") || lower.contains("aaj kya") || lower.contains("today's event") ||
            lower.contains("today event") || lower.contains("events today") || lower.contains("aaji ki ase") ||
            lower.contains("what do i have today") || (lower.contains("aaji") && lower.contains("event"))
        ) {
            return ParsedCalendarVoiceCommand(action = CalendarVoiceAction.LIST_TODAY, timezoneId = timezoneId)
        }

        if (lower.contains("open calendar") || lower.contains("show calendar") || lower.contains("calendar khul") ||
            lower.contains("calendar dekhuwa") || lower.contains("calendar dikhao")
        ) {
            return ParsedCalendarVoiceCommand(action = CalendarVoiceAction.OPEN_CALENDAR, timezoneId = timezoneId)
        }

        if (lower.contains("cancel") || lower.contains("delete") || lower.contains("hatao") || lower.contains("batil")) {
            val targetTitle = lower
                .replace(Regex("""\b(calendar|event|cancel|delete|kora|karo|hatao|batil|kori|diba|my|the|please)\b"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .ifBlank { "meeting" }
            return ParsedCalendarVoiceCommand(
                action = CalendarVoiceAction.DELETE,
                title = targetTitle,
                timezoneId = timezoneId
            )
        }

        val isUpdate = lower.contains("reschedule") || lower.contains("shift") || lower.contains("update") || lower.contains("change")
        val timeMatch = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\b""").find(lower)
        val rawHour = timeMatch?.groupValues?.get(1)?.toIntOrNull()
        val rawMinute = timeMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
        val explicitAmPm = timeMatch?.groupValues?.get(3)?.lowercase(Locale.US)?.ifBlank { null }

        val hasMorning = explicitAmPm == "am" ||
            Regex("""\bam\b""").containsMatchIn(lower) ||
            listOf("puwa", "subah", "morning", "sokal").any { lower.contains(it) }
        val hasEvening = explicitAmPm == "pm" ||
            Regex("""\bpm\b""").containsMatchIn(lower) ||
            listOf("bikal", "godhuli", "rati", "shaam", "raat", "evening", "night", "afternoon", "duporiya").any { lower.contains(it) }

        if (rawHour != null && rawHour in 1..12 && !hasMorning && !hasEvening) {
            return ParsedCalendarVoiceCommand(
                action = if (isUpdate) CalendarVoiceAction.UPDATE else CalendarVoiceAction.CREATE,
                needsTimeClarification = true,
                clarificationPrompt = "${rawHour}:${String.format(Locale.US, "%02d", rawMinute)} AM ne PM? Clear kori koba.",
                timezoneId = timezoneId
            )
        }

        val hour24 = when {
            rawHour == null -> 10
            rawHour > 12 -> rawHour.coerceIn(0, 23)
            hasEvening && rawHour < 12 -> rawHour + 12
            hasMorning && rawHour == 12 -> 0
            else -> rawHour
        }

        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = nowMillis
            if (lower.contains("kalile") || lower.contains("kali") || lower.contains("kal ") || lower.contains("tomorrow")) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
            set(Calendar.HOUR_OF_DAY, hour24)
            set(Calendar.MINUTE, rawMinute.coerceIn(0, 59))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= nowMillis && !lower.contains("aaji") && !lower.contains("today")) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        val rrule = when {
            lower.contains("daily") || lower.contains("every day") || lower.contains("protidine") || lower.contains("roz") -> "FREQ=DAILY"
            lower.contains("weekly") || lower.contains("every week") -> "FREQ=WEEKLY"
            lower.contains("monthly") || lower.contains("every month") -> "FREQ=MONTHLY"
            else -> null
        }

        val asAlarm = lower.contains("alarm")
        val title = lower
            .replace(Regex("""\bcalendar[-']?(?:t|me|mein|par|to|in)?\b"""), " ")
            .replace(Regex("""\b(\d{1,2})(?::\d{2})?\s*(am|pm)?\b"""), " ")
            .replace(
                Regex(
                    """\b(kalile|kali|kal|tomorrow|aaji|aaj|today|puwa|subah|morning|bikal|rati|shaam|raat|evening|night|tat|bajat|baje|tar|add|kora|karo|diba|create|schedule|set|shift|reschedule|update|change|to|at|on|in|for|with|alarm|reminder|daily|weekly|monthly|repeat|every|day|protidine|roz|please|nexa)\b"""
                ),
                " "
            )
            .replace(Regex("""\s+"""), " ")
            .trim()
            .replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
            .ifBlank { "Meeting" }

        val durationMin = Regex("""(\d+)\s*(?:min|minute|minutes)""").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 60

        return ParsedCalendarVoiceCommand(
            action = if (isUpdate) CalendarVoiceAction.UPDATE else CalendarVoiceAction.CREATE,
            title = title,
            startMillis = cal.timeInMillis,
            endMillis = cal.timeInMillis + durationMin * 60_000L,
            durationMinutes = durationMin,
            rrule = rrule,
            asAlarm = asAlarm,
            reminderMinutesBefore = 10,
            timezoneId = timezoneId
        )
    }

    fun handleVoiceCommand(
        context: Context,
        rawText: String,
        confirmed: Boolean = false
    ): NexaCalendarActionResult {
        val nowMs = System.currentTimeMillis()
        resolvePendingFollowUp(rawText, nowMs)?.let { res ->
            if (res.cancelled) {
                return NexaCalendarActionResult(ok = true, verified = true, message = res.message ?: "Cancelled.")
            }
            res.confirmedRequest?.let { req ->
                return if (res.eventIdForUpdate != null) {
                    updateEvent(context, res.eventIdForUpdate, req, conflictConfirmed = res.conflictConfirmed)
                } else {
                    createEvent(
                        context = context,
                        request = req,
                        conflictConfirmed = res.conflictConfirmed,
                        attendeeConfirmed = res.attendeeConfirmed
                    )
                }
            }
            res.parsedCommand?.let { parsed ->
                return executeParsedVoiceCommand(context, rawText, parsed, confirmed = confirmed, nowMs = nowMs)
            }
        }

        val parsed = parseCalendarVoiceCommand(rawText, nowMillis = nowMs)
        if (parsed.needsTimeClarification) {
            pendingAction = PendingCalendarAction(
                kind = PendingCalendarKind.AM_PM_CLARIFICATION,
                rawText = rawText,
                createdAtMs = nowMs
            )
            return NexaCalendarActionResult(
                ok = false,
                needsTimeClarification = true,
                message = parsed.clarificationPrompt ?: "AM ne PM clear kori koba."
            )
        }
        return executeParsedVoiceCommand(context, rawText, parsed, confirmed = confirmed, nowMs = nowMs)
    }

    private fun executeParsedVoiceCommand(
        context: Context,
        rawText: String,
        parsed: ParsedCalendarVoiceCommand,
        confirmed: Boolean,
        nowMs: Long
    ): NexaCalendarActionResult {
        return when (parsed.action) {
            CalendarVoiceAction.LIST_TODAY -> listTodayEvents(context)
            CalendarVoiceAction.LIST_TOMORROW -> listTomorrowEvents(context, parsed.timezoneId)
            CalendarVoiceAction.LIST_WEEK -> listWeekEvents(context, parsed.timezoneId)
            CalendarVoiceAction.LIST_UPCOMING -> listUpcomingEvents(context)
            CalendarVoiceAction.NEXT_EVENT -> getNextEvent(context)
            CalendarVoiceAction.NEXT_REMINDER -> getNextReminderSummary()
            CalendarVoiceAction.CHECK_FREE_BUSY -> checkFreeAt(context, parsed.startMillis, parsed.endMillis, parsed.timezoneId)
            CalendarVoiceAction.CHECK_OVERLAPS -> checkOverlaps(context)
            CalendarVoiceAction.SEARCH_EVENTS -> searchEvents(context, parsed.title)
            CalendarVoiceAction.DELETE -> cancelEventByQuery(context, parsed.title)
            CalendarVoiceAction.OPEN_CALENDAR -> listTodayEvents(context)
            CalendarVoiceAction.UPDATE -> {
                val existing = listEvents(context, nowMs - 3_600_000L, nowMs + 30L * 86_400_000L)
                    .firstOrNull { it.title.lowercase(Locale.US).contains(parsed.title.lowercase(Locale.US)) }
                    ?: return NexaCalendarActionResult(ok = false, message = "\"${parsed.title}\" event pua najai.")
                val req = NexaCalendarEventRequest(
                    title = existing.title,
                    startMillis = parsed.startMillis,
                    endMillis = parsed.endMillis,
                    location = existing.location,
                    notes = existing.notes,
                    rrule = parsed.rrule ?: existing.rrule,
                    asAlarm = parsed.asAlarm,
                    reminderMinutesBefore = parsed.reminderMinutesBefore,
                    timezoneId = parsed.timezoneId
                )
                val outcome = updateEvent(context, existing.eventId, req, conflictConfirmed = confirmed)
                if (outcome.requiresConflictConfirmation) {
                    pendingAction = PendingCalendarAction(
                        kind = PendingCalendarKind.CONFLICT_CONFIRMATION,
                        rawText = rawText,
                        request = req,
                        eventIdForUpdate = existing.eventId,
                        createdAtMs = nowMs
                    )
                }
                outcome
            }
            CalendarVoiceAction.CREATE -> {
                val req = NexaCalendarEventRequest(
                    title = parsed.title,
                    startMillis = parsed.startMillis,
                    endMillis = parsed.endMillis,
                    rrule = parsed.rrule,
                    asAlarm = parsed.asAlarm,
                    reminderMinutesBefore = parsed.reminderMinutesBefore,
                    timezoneId = parsed.timezoneId
                )
                val outcome = createEvent(context, req, conflictConfirmed = confirmed)
                when {
                    outcome.requiresConflictConfirmation -> {
                        pendingAction = PendingCalendarAction(
                            kind = PendingCalendarKind.CONFLICT_CONFIRMATION,
                            rawText = rawText,
                            request = req,
                            createdAtMs = nowMs
                        )
                    }
                    outcome.requiresAttendeeConfirmation -> {
                        pendingAction = PendingCalendarAction(
                            kind = PendingCalendarKind.ATTENDEE_CONFIRMATION,
                            rawText = rawText,
                            request = req,
                            createdAtMs = nowMs
                        )
                    }
                }
                outcome
            }
        }
    }
}
