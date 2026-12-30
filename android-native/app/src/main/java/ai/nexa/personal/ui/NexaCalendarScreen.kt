package ai.nexa.personal.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaCapabilityId
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.power.NexaCalendarActionResult
import ai.nexa.personal.power.NexaCalendarEngine
import ai.nexa.personal.power.NexaCalendarEvent
import ai.nexa.personal.power.NexaCalendarEventRequest
import java.util.Calendar

private enum class CalendarFilter(val label: String) {
    TODAY("Today"),
    UPCOMING("Upcoming"),
    GOOGLE_SYNC("Google Sync"),
    WITH_ALARM("With Alarm")
}

@Composable
internal fun NexaCalendarScreen(onBack: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalNexaAccent.current
    val secondary = accent.copy(alpha = 0.78f)

    var hasReadPerm by remember { mutableStateOf(NexaCalendarEngine.hasReadPermission(context)) }
    var hasWritePerm by remember { mutableStateOf(NexaCalendarEngine.hasWritePermission(context)) }
    var filter by remember { mutableStateOf(CalendarFilter.UPCOMING) }
    var events by remember {
        mutableStateOf(
            if (NexaCalendarEngine.hasReadPermission(context)) {
                NexaCalendarEngine.listUpcomingEvents(context, 30).events
            } else emptyList()
        )
    }
    var statusBanner by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var pendingConflictRequest by remember { mutableStateOf<NexaCalendarEventRequest?>(null) }
    var conflictMessage by remember { mutableStateOf<String?>(null) }

    fun reloadEvents() {
        hasReadPerm = NexaCalendarEngine.hasReadPermission(context)
        hasWritePerm = NexaCalendarEngine.hasWritePermission(context)
        if (hasReadPerm) {
            events = when (filter) {
                CalendarFilter.TODAY -> NexaCalendarEngine.listTodayEvents(context).events
                else -> NexaCalendarEngine.listUpcomingEvents(context, 30).events
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        reloadEvents()
    }

    val visibleEvents = remember(events, filter) {
        when (filter) {
            CalendarFilter.TODAY -> events
            CalendarFilter.UPCOMING -> events
            CalendarFilter.GOOGLE_SYNC -> events.filter { it.isGoogleCalendar }
            CalendarFilter.WITH_ALARM -> events.filter { it.linkedAlarmId != null }
        }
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top Header (Liquid Glass pills for Back/Close)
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
                ) {
                    Text("Back", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                Text(
                    "NEXA Calendar",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 16.dp)
                        .clickable { onClose() }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text("Done", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }

            // Permission Recovery Card (Glassmorphism large card)
            if (!hasReadPerm || !hasWritePerm) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nexaGlassPanel(accent = accent, secondary = secondary)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Calendar Permission Required",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Allow READ_CALENDAR and WRITE_CALENDAR so NEXA can read your synced Google Calendar events and link reminders/alarms.",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 13.sp
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp, selected = true)
                                .clickable {
                                    permLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.READ_CALENDAR,
                                            Manifest.permission.WRITE_CALENDAR
                                        )
                                    )
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text("Grant Permission", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp)
                                .clickable {
                                    NexaCapabilityRegistry.launchSettingsIntent(context, NexaCapabilityId.CALENDAR_READ)
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text("Open Settings", color = Color.White, fontSize = 13.sp)
                        }
                    }
                }
            }

            // Filter Pills (Liquid Glass)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CalendarFilter.entries.forEach { f ->
                    val selected = filter == f
                    Box(
                        modifier = Modifier
                            .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 18.dp, selected = selected)
                            .clickable {
                                filter = f
                                reloadEvents()
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            f.label,
                            color = if (selected) Color.White else Color.White.copy(alpha = 0.78f),
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }

            statusBanner?.let { msg ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nexaGlassRow(accent = accent, selected = true)
                        .padding(12.dp)
                ) {
                    Text(msg, color = Color.White, fontSize = 13.sp)
                }
            }

            // Event List (Glassmorphism large cards)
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
                        "${filter.label} Events (${visibleEvents.size})",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "IST (Asia/Calcutta)",
                        color = accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (visibleEvents.isEmpty()) {
                    Text(
                        "No calendar events found for this filter. Try voice: \"Kalile puwa 10 tat meeting calendar-t add kora\".",
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.sp
                    )
                } else {
                    visibleEvents.forEach { ev ->
                        CalendarEventRow(
                            event = ev,
                            accent = accent,
                            onDelete = {
                                val res = NexaCalendarEngine.deleteEvent(context, ev.eventId)
                                statusBanner = res.message
                                reloadEvents()
                            }
                        )
                    }
                }
            }

            Spacer(Modifier.height(76.dp))
        }

        // Floating Liquid Glass Add Event Button
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(20.dp)
                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 24.dp, selected = true)
                .clickable { showAddDialog = true }
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Text("+ Add Event", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }

        // Add Event Liquid Glass Modal
        if (showAddDialog) {
            AddCalendarEventModal(
                accent = accent,
                secondary = secondary,
                onDismiss = { showAddDialog = false },
                onSave = { req ->
                    val res: NexaCalendarActionResult = NexaCalendarEngine.createEvent(context, req)
                    if (res.requiresConflictConfirmation) {
                        pendingConflictRequest = req
                        conflictMessage = res.message
                        showAddDialog = false
                    } else {
                        statusBanner = res.message
                        showAddDialog = false
                        reloadEvents()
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp)
                                .clickable {
                                    pendingConflictRequest = null
                                    conflictMessage = null
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text("Cancel", color = Color.White, fontSize = 13.sp)
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 14.dp, selected = true)
                                .clickable {
                                    val req = pendingConflictRequest!!
                                    val res = NexaCalendarEngine.createEvent(context, req, conflictConfirmed = true)
                                    statusBanner = res.message
                                    pendingConflictRequest = null
                                    conflictMessage = null
                                    reloadEvents()
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text("Add Anyway", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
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
    onDelete: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .nexaGlassRow(accent = accent, selected = event.linkedAlarmId != null)
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(event.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(
                NexaCalendarEngine.formatDateTime(event.startMillis),
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 12.sp
            )
            val tags = buildList {
                if (event.isGoogleCalendar) add("Google Sync")
                if (event.location.isNotBlank()) add(event.location)
                if (event.linkedAlarmId != null) {
                    add(if (event.asAlarm) "Alarm Linked" else "Reminder Linked")
                }
                if (event.rrule != null) add("Repeating")
            }.joinToString(" • ")
            if (tags.isNotBlank()) {
                Text(tags, color = accent, fontSize = 11.sp)
            }
        }
        Box(
            modifier = Modifier
                .background(Color(0x33EF4444), RoundedCornerShape(10.dp))
                .clickable { onDelete() }
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Text("Cancel", color = Color(0xFFFCA5A5), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun AddCalendarEventModal(
    accent: Color,
    secondary: Color,
    onDismiss: () -> Unit,
    onSave: (NexaCalendarEventRequest) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var location by remember { mutableStateOf("") }
    var hour12 by remember { mutableIntStateOf(10) }
    var isPm by remember { mutableStateOf(false) }
    var isTomorrow by remember { mutableStateOf(true) }
    var asAlarm by remember { mutableStateOf(true) }
    var repeatDaily by remember { mutableStateOf(false) }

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
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("New Calendar Event", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title", color = Color.White.copy(alpha = 0.75f)) },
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
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp, selected = !isTomorrow)
                        .clickable { isTomorrow = false }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("Today", color = Color.White, fontSize = 12.sp) }
                Box(
                    modifier = Modifier
                        .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp, selected = isTomorrow)
                        .clickable { isTomorrow = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) { Text("Tomorrow", color = Color.White, fontSize = 12.sp) }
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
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
                            val cal = Calendar.getInstance(NexaCalendarEngine.safeTimeZone()).apply {
                                if (isTomorrow) add(Calendar.DAY_OF_YEAR, 1)
                                val h24 = when {
                                    isPm && hour12 < 12 -> hour12 + 12
                                    !isPm && hour12 == 12 -> 0
                                    else -> hour12
                                }
                                set(Calendar.HOUR_OF_DAY, h24)
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }
                            onSave(
                                NexaCalendarEventRequest(
                                    title = title.ifBlank { "Meeting" },
                                    startMillis = cal.timeInMillis,
                                    endMillis = cal.timeInMillis + 3_600_000L,
                                    location = location,
                                    rrule = if (repeatDaily) "FREQ=DAILY" else null,
                                    reminderMinutesBefore = 10,
                                    asAlarm = asAlarm
                                )
                            )
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) { Text("Save", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }
        }
    }
}
