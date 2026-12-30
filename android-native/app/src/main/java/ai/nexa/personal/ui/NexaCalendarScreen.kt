package ai.nexa.personal.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaCapabilityId
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.power.NexaCalendarActionResult
import ai.nexa.personal.power.NexaCalendarEngine
import ai.nexa.personal.power.NexaCalendarEvent
import ai.nexa.personal.power.NexaCalendarEventRequest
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

private enum class CalendarViewMode(val label: String) {
    MONTH("Month"),
    WEEK("Week"),
    DAY("Day"),
    AGENDA("Agenda")
}

@Composable
internal fun NexaCalendarScreen(onBack: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalNexaAccent.current
    val secondary = accent.copy(alpha = 0.78f)
    val tz = remember { NexaCalendarEngine.safeTimeZone() }

    var hasReadPerm by remember { mutableStateOf(NexaCalendarEngine.hasReadPermission(context)) }
    var hasWritePerm by remember { mutableStateOf(NexaCalendarEngine.hasWritePermission(context)) }
    var viewMode by remember { mutableStateOf(CalendarViewMode.MONTH) }
    var selectedDateMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var searchQuery by remember { mutableStateOf("") }
    var refreshTick by remember { mutableIntStateOf(0) }

    val rangeWindow = remember(selectedDateMillis, viewMode) {
        val c = Calendar.getInstance(tz).apply {
            timeInMillis = selectedDateMillis
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val start = Calendar.getInstance(tz).apply {
            timeInMillis = c.timeInMillis
            add(Calendar.DAY_OF_YEAR, -35)
        }.timeInMillis
        val end = Calendar.getInstance(tz).apply {
            timeInMillis = c.timeInMillis
            add(Calendar.DAY_OF_YEAR, 45)
        }.timeInMillis
        start to end
    }

    var events by remember(refreshTick, hasReadPerm, rangeWindow) {
        mutableStateOf(
            if (hasReadPerm) {
                NexaCalendarEngine.listEvents(context, rangeWindow.first, rangeWindow.second)
            } else {
                // Keep local NEXA reminders visible when Calendar Provider permission is denied
                NexaAlarmStore.listAll().mapIndexed { idx, it ->
                    NexaCalendarEvent(
                        eventId = -(idx + 1L),
                        calendarId = 0L,
                        calendarName = "NEXA Local",
                        accountName = "",
                        isGoogleCalendar = false,
                        title = it.title,
                        startMillis = it.triggerAtMillis,
                        endMillis = it.triggerAtMillis + 1_800_000L,
                        location = it.location,
                        notes = it.remarks,
                        linkedAlarmId = it.id,
                        asAlarm = true
                    )
                }
            }
        )
    }

    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showAddOrEditDialog by remember { mutableStateOf(false) }
    var editingEvent by remember { mutableStateOf<NexaCalendarEvent?>(null) }
    var detailEvent by remember { mutableStateOf<NexaCalendarEvent?>(null) }
    var pendingDeleteEvent by remember { mutableStateOf<NexaCalendarEvent?>(null) }
    var pendingConflictRequest by remember { mutableStateOf<NexaCalendarEventRequest?>(null) }
    var pendingConflictEventId by remember { mutableStateOf<Long?>(null) }
    var conflictMessage by remember { mutableStateOf<String?>(null) }

    fun reloadEvents() {
        hasReadPerm = NexaCalendarEngine.hasReadPermission(context)
        hasWritePerm = NexaCalendarEngine.hasWritePermission(context)
        refreshTick++
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { reloadEvents() }

    val selectedDayStartEnd = remember(selectedDateMillis) {
        val c = Calendar.getInstance(tz).apply {
            timeInMillis = selectedDateMillis
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val s = c.timeInMillis
        c.add(Calendar.DAY_OF_YEAR, 1)
        s to c.timeInMillis
    }

    val weekStartEnd = remember(selectedDateMillis) {
        val c = Calendar.getInstance(tz).apply {
            timeInMillis = selectedDateMillis
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
        }
        val s = c.timeInMillis
        c.add(Calendar.DAY_OF_YEAR, 7)
        s to c.timeInMillis
    }

    val filteredEvents = remember(events, viewMode, selectedDayStartEnd, weekStartEnd, searchQuery) {
        val q = searchQuery.trim().lowercase(Locale.US)
        val base = if (q.isNotBlank()) {
            events.filter {
                it.title.lowercase(Locale.US).contains(q) ||
                    it.location.lowercase(Locale.US).contains(q) ||
                    it.notes.lowercase(Locale.US).contains(q)
            }
        } else {
            when (viewMode) {
                CalendarViewMode.MONTH, CalendarViewMode.DAY ->
                    events.filter { it.startMillis < selectedDayStartEnd.second && it.endMillis > selectedDayStartEnd.first }
                CalendarViewMode.WEEK ->
                    events.filter { it.startMillis < weekStartEnd.second && it.endMillis > weekStartEnd.first }
                CalendarViewMode.AGENDA ->
                    events.filter { it.endMillis >= System.currentTimeMillis() - 86_400_000L }
            }
        }
        base.sortedBy { it.startMillis }
    }

    val monthHeader = remember(selectedDateMillis) {
        SimpleDateFormat("MMMM yyyy", Locale.ENGLISH).apply { timeZone = tz }.format(Date(selectedDateMillis))
    }
    val selectedDayLabel = remember(selectedDateMillis) {
        SimpleDateFormat("EEE, dd MMM yyyy", Locale.ENGLISH).apply { timeZone = tz }.format(Date(selectedDateMillis))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaGlassTokens.ScreenBg)
            .systemBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top Bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 16.dp)
                        .clickable { onBack() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) { Text("Back", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
                Text("NEXA Calendar", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 16.dp)
                        .clickable { onClose() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) { Text("Done", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
            }

            // Permission Recovery Card (never hides local NEXA schedule)
            if (!hasReadPerm || !hasWritePerm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nexaGlassPanel(accent = accent, secondary = secondary)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("External Calendar Sync Unavailable", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Local NEXA reminders are still shown below. Grant READ_CALENDAR & WRITE_CALENDAR to sync Google & device events.",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp, selected = true)
                                .clickable {
                                    permLauncher.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) { Text("Grant Permission", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp)
                                .clickable { NexaCapabilityRegistry.launchSettingsIntent(context, NexaCapabilityId.CALENDAR_READ) }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) { Text("Settings", color = Color.White, fontSize = 12.sp) }
                    }
                }
            }

            // View Mode Tabs (Month / Week / Day / Agenda)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CalendarViewMode.entries.forEach { mode ->
                    val sel = viewMode == mode
                    Box(
                        modifier = Modifier
                            .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 18.dp, selected = sel)
                            .clickable { viewMode = mode }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            mode.label,
                            color = if (sel) Color.White else Color.White.copy(alpha = 0.78f),
                            fontSize = 13.sp,
                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            // Prev / Month-Date / Today / Next Navigation
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .nexaGlassRow(accent = accent, selected = false)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp)
                        .clickable {
                            val c = Calendar.getInstance(tz).apply { timeInMillis = selectedDateMillis }
                            when (viewMode) {
                                CalendarViewMode.MONTH -> c.add(Calendar.MONTH, -1)
                                CalendarViewMode.WEEK -> c.add(Calendar.DAY_OF_YEAR, -7)
                                else -> c.add(Calendar.DAY_OF_YEAR, -1)
                            }
                            selectedDateMillis = c.timeInMillis
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) { Text("< Prev", color = Color.White, fontSize = 12.sp) }

                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(monthHeader, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(selectedDayLabel, color = accent, fontSize = 11.sp)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp, selected = true)
                            .clickable { selectedDateMillis = System.currentTimeMillis() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text("Today", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    Box(
                        modifier = Modifier
                            .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp)
                            .clickable {
                                val c = Calendar.getInstance(tz).apply { timeInMillis = selectedDateMillis }
                                when (viewMode) {
                                    CalendarViewMode.MONTH -> c.add(Calendar.MONTH, 1)
                                    CalendarViewMode.WEEK -> c.add(Calendar.DAY_OF_YEAR, 7)
                                    else -> c.add(Calendar.DAY_OF_YEAR, 1)
                                }
                                selectedDateMillis = c.timeInMillis
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) { Text("Next >", color = Color.White, fontSize = 12.sp) }
                }
            }

            // Month Grid, Week Strip, or Day Timeline
            if (viewMode == CalendarViewMode.MONTH) {
                MonthGridCard(
                    selectedDateMillis = selectedDateMillis,
                    events = events,
                    accent = accent,
                    secondary = secondary,
                    tz = tz,
                    onSelectDay = { selectedDateMillis = it }
                )
            } else if (viewMode == CalendarViewMode.WEEK) {
                WeekStripCard(
                    selectedDateMillis = selectedDateMillis,
                    events = events,
                    accent = accent,
                    secondary = secondary,
                    tz = tz,
                    onSelectDay = { selectedDateMillis = it }
                )
            } else if (viewMode == CalendarViewMode.DAY) {
                DayTimelineCard(
                    selectedDateMillis = selectedDateMillis,
                    events = filteredEvents,
                    accent = accent,
                    secondary = secondary,
                    tz = tz,
                    onSelectEvent = { detailEvent = it }
                )
            }

            // Event Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                label = { Text("Search events, location, notes...", color = Color.White.copy(alpha = 0.7f)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            statusBanner?.let { msg ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nexaGlassRow(accent = accent, selected = true)
                        .padding(12.dp)
                ) { Text(msg, color = Color.White, fontSize = 13.sp) }
            }

            val overlappingIds = remember(events) {
                NexaCalendarEngine.findOverlappingPairs(events)
                    .flatMap { listOf(it.first.eventId, it.second.eventId) }
                    .toSet()
            }

            // Events List Card (Glassmorphism)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nexaGlassPanel(accent = accent, secondary = secondary)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (searchQuery.isNotBlank()) "Search Results (${filteredEvents.size})"
                        else "${viewMode.label} Schedule (${filteredEvents.size})",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text("IST (Asia/Calcutta)", color = accent, fontSize = 11.sp)
                }

                if (filteredEvents.isEmpty()) {
                    Text(
                        "No events in this view. Tap + Add Event or ask NEXA by voice.",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.sp
                    )
                } else {
                    filteredEvents.forEach { ev ->
                        CalendarEventRow(
                            event = ev,
                            accent = accent,
                            isOverlapping = ev.eventId in overlappingIds,
                            onClick = { detailEvent = ev },
                            onDelete = { pendingDeleteEvent = ev }
                        )
                    }
                }
            }

            Spacer(Modifier.height(78.dp))
        }

        // Floating Liquid Glass Add Event Button
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 24.dp, selected = true)
                .clickable {
                    editingEvent = null
                    showAddOrEditDialog = true
                }
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Text("+ Add Event", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }

        // Event Details Modal
        detailEvent?.let { ev ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable(enabled = false, onClick = {}),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 24.dp, selected = true)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(ev.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(NexaCalendarEngine.formatDateTime(ev.startMillis), color = accent, fontSize = 13.sp)
                    if (ev.location.isNotBlank()) Text("Location: ${ev.location}", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    if (ev.notes.isNotBlank()) Text("Notes: ${ev.notes}", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    Text(
                        if (ev.isGoogleCalendar) "Source: Google Calendar (${ev.accountName})" else "Source: ${ev.calendarName}",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp)
                                .clickable { detailEvent = null }
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        ) { Text("Close", color = Color.White, fontSize = 13.sp) }
                        if (ev.eventId > 0L) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp, selected = true)
                                    .clickable {
                                        editingEvent = ev
                                        detailEvent = null
                                        showAddOrEditDialog = true
                                    }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) { Text("Edit", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }
        }

        // Delete Confirmation Modal
        pendingDeleteEvent?.let { ev ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable(enabled = false, onClick = {}),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.88f)
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 24.dp, selected = true)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Cancel Event?", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Delete \"${ev.title}\" from Calendar and cancel any linked reminder/alarm?",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 13.sp
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp)
                                .clickable { pendingDeleteEvent = null }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) { Text("Keep", color = Color.White, fontSize = 13.sp) }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .background(Color(0x55EF4444), RoundedCornerShape(14.dp))
                                .clickable {
                                    val res = NexaCalendarEngine.deleteEvent(context, ev.eventId)
                                    statusBanner = res.message
                                    pendingDeleteEvent = null
                                    reloadEvents()
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) { Text("Delete", color = Color(0xFFFCA5A5), fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }

        // Add / Edit Event Liquid Glass Modal
        if (showAddOrEditDialog) {
            AddOrEditCalendarEventModal(
                accent = accent,
                secondary = secondary,
                initialDateMillis = selectedDateMillis,
                editingEvent = editingEvent,
                onDismiss = { showAddOrEditDialog = false; editingEvent = null },
                onSave = { req, editId ->
                    if (!hasWritePerm && (editId == null || editId <= 0L)) {
                        val triggerAt = (req.startMillis - req.reminderMinutesBefore * 60_000L)
                            .coerceAtLeast(System.currentTimeMillis() + 5_000L)
                        val cal = Calendar.getInstance(tz).apply { timeInMillis = triggerAt }
                        val recurrence = when {
                            req.rrule?.contains("FREQ=DAILY", ignoreCase = true) == true -> NexaRecurrence.DAILY
                            req.rrule?.contains("FREQ=WEEKLY", ignoreCase = true) == true -> NexaRecurrence.WEEKLY
                            req.rrule?.contains("FREQ=MONTHLY", ignoreCase = true) == true -> NexaRecurrence.MONTHLY
                            else -> NexaRecurrence.NONE
                        }
                        val localItem = NexaScheduledItem(
                            id = "local_cal_${System.currentTimeMillis()}",
                            kind = if (req.asAlarm) NexaScheduleKind.ALARM else NexaScheduleKind.REMINDER,
                            title = req.title,
                            hour = cal.get(Calendar.HOUR_OF_DAY),
                            minute = cal.get(Calendar.MINUTE),
                            triggerAtMillis = triggerAt,
                            recurrence = recurrence,
                            enabled = true,
                            speakAloud = true,
                            style = if (req.asAlarm) NexaReminderStyle.ALARM else NexaReminderStyle.BANNER,
                            timezoneId = req.timezoneId,
                            location = req.location,
                            remarks = req.notes
                        )
                        val localRes = NexaAlarmEngine.schedule(context, localItem)
                        statusBanner = when (localRes) {
                            is ScheduleResult.Scheduled ->
                                "Saved locally in NEXA (${NexaCalendarEngine.formatDateTime(req.startMillis)}) — grant Calendar permission for system sync."
                            is ScheduleResult.PermissionRequired ->
                                "Calendar permission denied & exact alarm permission required: ${localRes.missingPermission}"
                            is ScheduleResult.Failed ->
                                "Local calendar save failed: ${localRes.reason}"
                        }
                        showAddOrEditDialog = false
                        editingEvent = null
                        reloadEvents()
                    } else {
                        val res: NexaCalendarActionResult = if (editId != null && editId > 0L) {
                            NexaCalendarEngine.updateEvent(context, editId, req)
                        } else {
                            NexaCalendarEngine.createEvent(context, req)
                        }
                        if (res.requiresConflictConfirmation) {
                            pendingConflictRequest = req
                            pendingConflictEventId = editId
                            conflictMessage = res.message
                            showAddOrEditDialog = false
                        } else {
                            statusBanner = res.message
                            showAddOrEditDialog = false
                            editingEvent = null
                            reloadEvents()
                        }
                    }
                }
            )
        }

        // Conflict Confirmation Modal
        if (pendingConflictRequest != null && conflictMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable(enabled = false, onClick = {}),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 24.dp, selected = true)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Schedule Conflict", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(conflictMessage.orEmpty(), color = Color.White.copy(alpha = 0.9f), fontSize = 13.sp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp)
                                .clickable {
                                    pendingConflictRequest = null
                                    pendingConflictEventId = null
                                    conflictMessage = null
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) { Text("Cancel", color = Color.White, fontSize = 13.sp) }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp, selected = true)
                                .clickable {
                                    val req = pendingConflictRequest!!
                                    val editId = pendingConflictEventId
                                    val res = if (editId != null && editId > 0L) {
                                        NexaCalendarEngine.updateEvent(context, editId, req, conflictConfirmed = true)
                                    } else {
                                        NexaCalendarEngine.createEvent(context, req, conflictConfirmed = true)
                                    }
                                    statusBanner = res.message
                                    pendingConflictRequest = null
                                    pendingConflictEventId = null
                                    conflictMessage = null
                                    editingEvent = null
                                    reloadEvents()
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) { Text("Save Anyway", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthGridCard(
    selectedDateMillis: Long,
    events: List<NexaCalendarEvent>,
    accent: Color,
    secondary: Color,
    tz: java.util.TimeZone,
    onSelectDay: (Long) -> Unit
) {
    val selCal = Calendar.getInstance(tz).apply { timeInMillis = selectedDateMillis }
    val todayCal = Calendar.getInstance(tz)
    val firstOfMonth = Calendar.getInstance(tz).apply {
        timeInMillis = selectedDateMillis
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val daysInMonth = firstOfMonth.getActualMaximum(Calendar.DAY_OF_MONTH)
    val startOffset = (firstOfMonth.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY).coerceAtLeast(0)
    val dayHeaders = listOf("S", "M", "T", "W", "T", "F", "S")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nexaGlassPanel(accent = accent, secondary = secondary)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            dayHeaders.forEach { d ->
                Text(
                    d,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        val totalCells = ((startOffset + daysInMonth + 6) / 7) * 7
        for (rowStart in 0 until totalCells step 7) {
            Row(modifier = Modifier.fillMaxWidth()) {
                for (col in 0 until 7) {
                    val dayNum = rowStart + col - startOffset + 1
                    if (dayNum < 1 || dayNum > daysInMonth) {
                        Spacer(Modifier.weight(1f).height(34.dp))
                    } else {
                        val cellCal = Calendar.getInstance(tz).apply {
                            timeInMillis = firstOfMonth.timeInMillis
                            set(Calendar.DAY_OF_MONTH, dayNum)
                        }
                        val cellStart = cellCal.timeInMillis
                        val cellEnd = cellStart + 86_400_000L
                        val hasEvent = events.any { it.startMillis < cellEnd && it.endMillis > cellStart }
                        val isSelected = selCal.get(Calendar.YEAR) == cellCal.get(Calendar.YEAR) &&
                            selCal.get(Calendar.DAY_OF_YEAR) == cellCal.get(Calendar.DAY_OF_YEAR)
                        val isToday = todayCal.get(Calendar.YEAR) == cellCal.get(Calendar.YEAR) &&
                            todayCal.get(Calendar.DAY_OF_YEAR) == cellCal.get(Calendar.DAY_OF_YEAR)

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    when {
                                        isSelected -> accent.copy(alpha = 0.34f)
                                        isToday -> Color.White.copy(alpha = 0.10f)
                                        else -> Color.Transparent
                                    }
                                )
                                .then(
                                    if (isToday && !isSelected) Modifier.border(1.dp, accent.copy(alpha = 0.7f), RoundedCornerShape(10.dp))
                                    else Modifier
                                )
                                .clickable { onSelectDay(cellStart) },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "$dayNum",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Normal
                                )
                                if (hasEvent) {
                                    Box(
                                        modifier = Modifier
                                            .size(4.dp)
                                            .clip(CircleShape)
                                            .background(accent)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekStripCard(
    selectedDateMillis: Long,
    events: List<NexaCalendarEvent>,
    accent: Color,
    secondary: Color,
    tz: java.util.TimeZone,
    onSelectDay: (Long) -> Unit
) {
    val selCal = Calendar.getInstance(tz).apply { timeInMillis = selectedDateMillis }
    val weekStart = Calendar.getInstance(tz).apply {
        timeInMillis = selectedDateMillis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek)
    }
    val fmtDay = remember { SimpleDateFormat("EEE", Locale.ENGLISH).apply { timeZone = tz } }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .nexaGlassPanel(accent = accent, secondary = secondary)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (i in 0 until 7) {
            val c = Calendar.getInstance(tz).apply {
                timeInMillis = weekStart.timeInMillis
                add(Calendar.DAY_OF_YEAR, i)
            }
            val start = c.timeInMillis
            val end = start + 86_400_000L
            val count = events.count { it.startMillis < end && it.endMillis > start }
            val isSel = selCal.get(Calendar.YEAR) == c.get(Calendar.YEAR) &&
                selCal.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (isSel) accent.copy(alpha = 0.34f) else Color.White.copy(alpha = 0.05f))
                    .clickable { onSelectDay(start) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(fmtDay.format(Date(start)), color = Color.White.copy(alpha = 0.72f), fontSize = 10.sp)
                Text("${c.get(Calendar.DAY_OF_MONTH)}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                if (count > 0) Text("$count", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DayTimelineCard(
    selectedDateMillis: Long,
    events: List<NexaCalendarEvent>,
    accent: Color,
    secondary: Color,
    tz: java.util.TimeZone,
    onSelectEvent: (NexaCalendarEvent) -> Unit
) {
    val dayCal = Calendar.getInstance(tz).apply {
        timeInMillis = selectedDateMillis
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    val nowCal = Calendar.getInstance(tz)
    val isToday = nowCal.get(Calendar.YEAR) == dayCal.get(Calendar.YEAR) &&
        nowCal.get(Calendar.DAY_OF_YEAR) == dayCal.get(Calendar.DAY_OF_YEAR)
    val currentHour = nowCal.get(Calendar.HOUR_OF_DAY)
    val currentMinute = nowCal.get(Calendar.MINUTE)
    val timeFmt = remember { SimpleDateFormat("h:mm a", Locale.US).apply { timeZone = tz } }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .nexaGlassPanel(accent = accent, secondary = secondary)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "Day Timeline (6 AM – 10 PM)",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
        for (hour in 6..22) {
            val slotStart = Calendar.getInstance(tz).apply {
                timeInMillis = dayCal.timeInMillis
                set(Calendar.HOUR_OF_DAY, hour)
            }.timeInMillis
            val slotEnd = slotStart + 3_600_000L
            val slotEvents = events.filter { !it.allDay && it.startMillis < slotEnd && it.endMillis > slotStart }
            val hourLabel = if (hour == 12) "12 PM" else if (hour > 12) "${hour - 12} PM" else "$hour AM"
            val isNowHour = isToday && currentHour == hour

            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (isNowHour) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFEF4444))
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(2.dp)
                                .background(Color(0xFFEF4444))
                        )
                        Text(
                            "Now ${String.format(Locale.US, "%d:%02d", if (currentHour % 12 == 0) 12 else currentHour % 12, currentMinute)}",
                            color = Color(0xFFFCA5A5),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = if (slotEvents.isNotEmpty()) 0.08f else 0.03f))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        hourLabel,
                        color = if (isNowHour) Color(0xFFFCA5A5) else Color.White.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.width(44.dp)
                    )
                    if (slotEvents.isEmpty()) {
                        Text("—", color = Color.White.copy(alpha = 0.25f), fontSize = 11.sp)
                    } else {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            slotEvents.forEach { ev ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(accent.copy(alpha = 0.24f))
                                        .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                                        .clickable { onSelectEvent(ev) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(ev.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(timeFmt.format(Date(ev.startMillis)), color = accent, fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarEventRow(
    event: NexaCalendarEvent,
    accent: Color,
    isOverlapping: Boolean = false,
    onClick: () -> Unit,
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .nexaGlassRow(accent = accent, selected = event.linkedAlarmId != null)
            .clickable { onClick() }
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(event.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (isOverlapping) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0x33F59E0B))
                            .border(1.dp, Color(0xFFF59E0B), RoundedCornerShape(6.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) { Text("Overlap", color = Color(0xFFFCD34D), fontSize = 10.sp, fontWeight = FontWeight.Bold) }
                }
            }
            Text(
                if (event.allDay) "All Day" else NexaCalendarEngine.formatDateTime(event.startMillis),
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 12.sp
            )
            val tags = buildList {
                if (event.isGoogleCalendar) add("Google Sync")
                if (event.location.isNotBlank()) add(event.location)
                if (event.linkedAlarmId != null) add(if (event.asAlarm) "Alarm Linked" else "Reminder Linked")
                if (event.rrule != null) add("Repeating")
            }.joinToString(" • ")
            if (tags.isNotBlank()) {
                Text(tags, color = accent, fontSize = 11.sp)
            }
        }
        if (event.eventId > 0L) {
            Box(
                modifier = Modifier
                    .background(Color(0x33EF4444), RoundedCornerShape(10.dp))
                    .clickable { onDelete() }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            ) { Text("Cancel", color = Color(0xFFFCA5A5), fontSize = 12.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
private fun AddOrEditCalendarEventModal(
    accent: Color,
    secondary: Color,
    initialDateMillis: Long,
    editingEvent: NexaCalendarEvent?,
    onDismiss: () -> Unit,
    onSave: (NexaCalendarEventRequest, Long?) -> Unit
) {
    val tz = remember { NexaCalendarEngine.safeTimeZone() }
    val initCal = remember(editingEvent, initialDateMillis) {
        Calendar.getInstance(tz).apply {
            timeInMillis = editingEvent?.startMillis ?: initialDateMillis
        }
    }
    var title by remember { mutableStateOf(editingEvent?.title ?: "") }
    var notes by remember { mutableStateOf(editingEvent?.notes ?: "") }
    var location by remember { mutableStateOf(editingEvent?.location ?: "") }
    var hour12 by remember {
        val h24 = initCal.get(Calendar.HOUR_OF_DAY)
        mutableIntStateOf(if (h24 % 12 == 0) 12 else h24 % 12)
    }
    var isPm by remember { mutableStateOf(initCal.get(Calendar.HOUR_OF_DAY) >= 12) }
    var durationHours by remember { mutableIntStateOf(1) }
    var allDay by remember { mutableStateOf(editingEvent?.allDay ?: false) }
    var asAlarm by remember { mutableStateOf(editingEvent?.asAlarm ?: true) }
    var repeatDaily by remember { mutableStateOf(editingEvent?.rrule?.contains("DAILY") == true) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable(enabled = false, onClick = {}),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 24.dp, selected = true)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                if (editingEvent != null) "Edit Calendar Event" else "New Calendar Event",
                color = Color.White,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title", color = Color.White.copy(alpha = 0.75f)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Description / Purpose", color = Color.White.copy(alpha = 0.75f)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = location,
                onValueChange = { location = it },
                label = { Text("Location (optional)", color = Color.White.copy(alpha = 0.75f)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp)
                        .clickable { hour12 = if (hour12 >= 12) 1 else hour12 + 1 }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("${hour12}:00", color = Color.White, fontSize = 12.sp) }
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp, selected = isPm)
                        .clickable { isPm = !isPm }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { Text(if (isPm) "PM" else "AM", color = Color.White, fontSize = 12.sp) }
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp)
                        .clickable { durationHours = if (durationHours >= 4) 1 else durationHours + 1 }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("${durationHours}h", color = Color.White, fontSize = 12.sp) }
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp, selected = allDay)
                        .clickable { allDay = !allDay }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("All Day", color = Color.White, fontSize = 12.sp) }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Trigger Alarm (10m before)", color = Color.White, fontSize = 13.sp)
                Switch(checked = asAlarm, onCheckedChange = { asAlarm = it })
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Repeat Daily", color = Color.White, fontSize = 13.sp)
                Switch(checked = repeatDaily, onCheckedChange = { repeatDaily = it })
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp)
                        .clickable { onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) { Text("Cancel", color = Color.White, fontSize = 13.sp) }
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp, selected = true)
                        .clickable {
                            val cal = Calendar.getInstance(tz).apply {
                                timeInMillis = initialDateMillis
                                val h24 = when {
                                    allDay -> 0
                                    isPm && hour12 < 12 -> hour12 + 12
                                    !isPm && hour12 == 12 -> 0
                                    else -> hour12
                                }
                                set(Calendar.HOUR_OF_DAY, h24)
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }
                            val durMs = if (allDay) 86_400_000L else durationHours * 3_600_000L
                            onSave(
                                NexaCalendarEventRequest(
                                    title = title.ifBlank { "Meeting" },
                                    startMillis = cal.timeInMillis,
                                    endMillis = cal.timeInMillis + durMs,
                                    location = location,
                                    notes = notes,
                                    rrule = if (repeatDaily) "FREQ=DAILY" else null,
                                    reminderMinutesBefore = 10,
                                    asAlarm = asAlarm
                                ),
                                editingEvent?.eventId
                            )
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) { Text("Save", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
