package ai.nexa.personal.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaCapabilityId
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaAlarmEngine
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaRecurrence
import ai.nexa.personal.service.NexaReminderScheduler
import ai.nexa.personal.service.NexaReminderStatus
import ai.nexa.personal.service.NexaReminderStyle
import ai.nexa.personal.service.NexaReminderTimeCalculator
import ai.nexa.personal.service.NexaScheduleKind
import ai.nexa.personal.service.NexaScheduledItem
import ai.nexa.personal.service.ScheduleResult
import java.util.Calendar
import java.util.UUID

private val MONTH_NAMES = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
private val WEEKDAY_OPTIONS = listOf(
    Calendar.MONDAY to "Mon",
    Calendar.TUESDAY to "Tue",
    Calendar.WEDNESDAY to "Wed",
    Calendar.THURSDAY to "Thu",
    Calendar.FRIDAY to "Fri",
    Calendar.SATURDAY to "Sat",
    Calendar.SUNDAY to "Sun"
)

private enum class ReminderFilter(val label: String) {
    ALL("All"),
    ACTIVE("Active"),
    PAUSED("Paused"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled"),
    UPCOMING("Upcoming"),
    PAST("Past")
}

@Composable
internal fun NexaReminderScreen(
    onBack: () -> Unit,
    onClose: () -> Unit,
    onOpenCalendar: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val accent = LocalNexaAccent.current
    val defaultTz = NexaReminderTimeCalculator.DEFAULT_TIMEZONE_ID
    val nowCal = remember { Calendar.getInstance(NexaReminderTimeCalculator.safeTimeZone(defaultTz)).apply { add(Calendar.HOUR_OF_DAY, 1) } }
    val (initH12, initPm) = remember { NexaReminderTimeCalculator.toHour12AndPm(nowCal.get(Calendar.HOUR_OF_DAY)) }

    var alarmItems by remember { mutableStateOf(NexaAlarmStore.listAll()) }
    var legacyReminders by remember { mutableStateOf(NexaPrefs.reminderList) }
    var speakAloud by remember { mutableStateOf(NexaPrefs.speakRemindersAloud) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(ReminderFilter.ALL) }
    var statusMsg by remember { mutableStateOf("") }
    var statusIsError by remember { mutableStateOf(false) }
    var missingPermAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var detailItem by remember { mutableStateOf<NexaScheduledItem?>(null) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var showForm by remember { mutableStateOf(true) }

    // Create / Edit Form state
    var name by remember { mutableStateOf("") }
    var selYear by remember { mutableIntStateOf(nowCal.get(Calendar.YEAR)) }
    var selMonth by remember { mutableIntStateOf(nowCal.get(Calendar.MONTH) + 1) }
    var selDay by remember { mutableIntStateOf(nowCal.get(Calendar.DAY_OF_MONTH)) }
    var selHour12 by remember { mutableIntStateOf(initH12) }
    var selMinute by remember { mutableIntStateOf(0) }
    var selIsPm by remember { mutableStateOf(initPm) }
    var selRecurrence by remember { mutableStateOf(NexaRecurrence.NONE) }
    var selWeekday by remember { mutableIntStateOf(nowCal.get(Calendar.DAY_OF_WEEK)) }
    var selStyle by remember { mutableStateOf(NexaReminderStyle.BANNER) }
    var selTimezone by remember { mutableStateOf(defaultTz) }
    var selLocation by remember { mutableStateOf("") }
    var selRemarks by remember { mutableStateOf("") }
    var selSound by remember { mutableStateOf(true) }
    var selVibrate by remember { mutableStateOf(true) }
    var showTzPicker by remember { mutableStateOf(false) }

    val maxDay = NexaReminderTimeCalculator.maxDayInMonth(selYear, selMonth)
    if (selDay > maxDay) selDay = maxDay
    val previewHour24 = NexaReminderTimeCalculator.toHour24(selHour12, selIsPm)
    val previewEpoch = NexaReminderTimeCalculator.toEpochMillis(selYear, selMonth, selDay, previewHour24, selMinute, selTimezone)
    val previewText = NexaReminderTimeCalculator.formatFullDateTime(previewEpoch, selTimezone)
    val previewTzLabel = NexaReminderTimeCalculator.formatZoneDisplay(selTimezone, previewEpoch)
    val notifGranted = NexaCapabilityRegistry.isGranted(context, NexaCapabilityId.NOTIFICATIONS)
    val exactGranted = NexaCapabilityRegistry.isGranted(context, NexaCapabilityId.EXACT_ALARM)

    fun refreshList() {
        alarmItems = NexaAlarmStore.listAll()
        legacyReminders = NexaPrefs.reminderList
    }

    fun loadForEdit(item: NexaScheduledItem) {
        editingId = item.id
        name = item.title
        val cal = Calendar.getInstance(NexaReminderTimeCalculator.safeTimeZone(item.timezoneId)).apply {
            timeInMillis = item.triggerAtMillis
        }
        selYear = cal.get(Calendar.YEAR)
        selMonth = cal.get(Calendar.MONTH) + 1
        selDay = cal.get(Calendar.DAY_OF_MONTH)
        val (h12, pm) = NexaReminderTimeCalculator.toHour12AndPm(item.hour)
        selHour12 = h12
        selMinute = item.minute
        selIsPm = pm
        selRecurrence = item.recurrence
        selWeekday = if (item.selectedWeekday in Calendar.SUNDAY..Calendar.SATURDAY) item.selectedWeekday else cal.get(Calendar.DAY_OF_WEEK)
        selStyle = item.style
        selTimezone = item.timezoneId.ifBlank { defaultTz }
        selLocation = item.location
        selRemarks = item.remarks
        selSound = item.soundEnabled
        selVibrate = item.vibrate
        showForm = true
        statusMsg = "Editing '${item.title}'."
        statusIsError = false
    }

    fun resetForm() {
        editingId = null
        name = ""
        selLocation = ""
        selRemarks = ""
        selRecurrence = NexaRecurrence.NONE
        selStyle = NexaReminderStyle.BANNER
        selSound = true
        selVibrate = true
    }

    val nowMs = System.currentTimeMillis()
    val filtered = alarmItems.filter { item ->
        val matchesQuery = searchQuery.isBlank() ||
            item.title.contains(searchQuery, ignoreCase = true) ||
            item.remarks.contains(searchQuery, ignoreCase = true) ||
            item.location.contains(searchQuery, ignoreCase = true)
        val matchesFilter = when (activeFilter) {
            ReminderFilter.ALL -> true
            ReminderFilter.ACTIVE -> item.status == NexaReminderStatus.ACTIVE
            ReminderFilter.PAUSED -> item.status == NexaReminderStatus.PAUSED
            ReminderFilter.COMPLETED -> item.status == NexaReminderStatus.COMPLETED
            ReminderFilter.CANCELLED -> item.status == NexaReminderStatus.CANCELLED
            ReminderFilter.UPCOMING -> item.status == NexaReminderStatus.ACTIVE && item.triggerAtMillis > nowMs
            ReminderFilter.PAST -> item.triggerAtMillis <= nowMs
        }
        matchesQuery && matchesFilter
    }

    val theme = LocalNexaTheme.current
    val lowEndDevice = remember(context) { isLowEndBlurDevice(context) }

    Box(Modifier.fillMaxSize()) {
        NexaBackdropGlow(
            primary = accent,
            secondary = theme.secondaryColor,
            lowEndDevice = lowEndDevice
        )
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .verticalScroll(rememberScrollState())
        ) {
        // Header
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Choice("← Back", false, onBack)
            Spacer(Modifier.weight(1f))
            Text("Reminders & Alarms", color = NexaText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            onOpenCalendar?.let { openCal ->
                Choice("Calendar", false, openCal)
                Spacer(Modifier.padding(horizontal = 3.dp))
            }
            Choice("×", false, onClose)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Native AlarmManager scheduling · Asia/Kolkata default · SQLCipher/Room persisted",
            color = NexaMuted,
            fontSize = 11.sp
        )

        Spacer(Modifier.height(12.dp))

        // Mandatory Immediate Test Reminder & Test Alarm Buttons (offline-capable, no future reminder created)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.horizontalGradient(listOf(accent.copy(alpha = 0.28f), Color(0xFF6366F1).copy(alpha = 0.28f))))
                    .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .clickable {
                        val res = NexaAlarmEngine.fireTestReminder(context)
                        statusMsg = res.message
                        statusIsError = !res.ok
                        missingPermAction = when {
                            res.openChannelSettings && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> ({
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            .putExtra(Settings.EXTRA_CHANNEL_ID, NexaAlarmEngine.CHANNEL_REMINDERS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            })
                            res.openNotificationSettings -> ({
                                NexaCapabilityRegistry.launchSettingsIntent(context, NexaCapabilityId.NOTIFICATIONS)
                            })
                            else -> null
                        }
                    }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("TEST REMINDER", color = Color(0xFFF8FAFC), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFFEC4899).copy(alpha = 0.30f), Color(0xFF8B5CF6).copy(alpha = 0.30f))))
                    .border(1.dp, Color(0xFFEC4899).copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                    .clickable {
                        val res = NexaAlarmEngine.fireTestAlarm(context, playSound = selSound, vibrate = selVibrate)
                        statusMsg = res.message
                        statusIsError = !res.ok
                        missingPermAction = when {
                            res.openChannelSettings && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> ({
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                            .putExtra(Settings.EXTRA_CHANNEL_ID, NexaAlarmEngine.CHANNEL_ALARMS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            })
                            res.openNotificationSettings -> ({
                                NexaCapabilityRegistry.launchSettingsIntent(context, NexaCapabilityId.NOTIFICATIONS)
                            })
                            else -> null
                        }
                    }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("TEST ALARM", color = Color(0xFFF8FAFC), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        if (statusMsg.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background((if (statusIsError) NexaRed else accent).copy(alpha = 0.14f))
                    .border(1.dp, (if (statusIsError) NexaRed else accent).copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    .padding(10.dp)
            ) {
                Text(statusMsg, color = if (statusIsError) Color(0xFFFCA5A5) else Color(0xFFE0F2FE), fontSize = 12.sp)
                missingPermAction?.let { openFn ->
                    Spacer(Modifier.height(6.dp))
                    Choice("Open Android Settings →", false) { openFn() }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Capability & Speak Aloud Glass Card
        GlassCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Speak reminders & alarms aloud", color = NexaText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Switch(checked = speakAloud, onCheckedChange = { speakAloud = it; NexaPrefs.speakRemindersAloud = it })
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill("Notifications: ${if (notifGranted) "ON" else "OFF"}", notifGranted) {
                    NexaCapabilityRegistry.launchSettingsIntent(context, NexaCapabilityId.NOTIFICATIONS)
                }
                StatusPill("Exact Alarm: ${if (exactGranted) "ON" else "OFF"}", exactGranted) {
                    NexaAlarmEngine.openExactAlarmSettings(context)
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Create / Edit Form Toggle
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (editingId != null) "Edit Reminder / Alarm" else "New Reminder / Alarm",
                color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (showForm) "Hide Form" else "+ Create New",
                color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable {
                    if (showForm) resetForm()
                    showForm = !showForm
                }.padding(6.dp)
            )
        }

        if (showForm) {
            Spacer(Modifier.height(6.dp))
            GlassCard {
                Text("1. Reminder Name *", color = NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                NexaField(
                    value = name,
                    onValueChange = { name = it.take(120) },
                    placeholder = "e.g. Morning study, Doctor appointment…",
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))
                Text("2. Month, Date & Year", color = NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MONTH_NAMES.forEachIndexed { idx, label ->
                        MiniChip(label, selMonth == idx + 1) { selMonth = idx + 1 }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StepperBox("Day", selDay, { selDay = if (selDay <= 1) maxDay else selDay - 1 }, { selDay = if (selDay >= maxDay) 1 else selDay + 1 }, Modifier.weight(1f))
                    StepperBox("Year", selYear, { selYear = (selYear - 1).coerceAtLeast(2026) }, { selYear = (selYear + 1).coerceAtMost(2100) }, Modifier.weight(1f))
                }

                Spacer(Modifier.height(10.dp))
                Text("3. Time (12-Hour AM / PM)", color = NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    StepperBox("Hr", selHour12, { selHour12 = if (selHour12 <= 1) 12 else selHour12 - 1 }, { selHour12 = if (selHour12 >= 12) 1 else selHour12 + 1 }, Modifier.weight(1f))
                    StepperBox("Min", selMinute, { selMinute = if (selMinute <= 0) 59 else selMinute - 1 }, { selMinute = if (selMinute >= 59) 0 else selMinute + 1 }, Modifier.weight(1f))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        MiniChip("AM", !selIsPm) { selIsPm = false }
                        MiniChip("PM", selIsPm) { selIsPm = true }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("4. Repeat", color = NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        NexaRecurrence.NONE to "Never",
                        NexaRecurrence.DAILY to "Every day",
                        NexaRecurrence.WEEKLY to "Every week",
                        NexaRecurrence.MONTHLY to "Every month",
                        NexaRecurrence.YEARLY to "Every year"
                    ).forEach { (rec, label) ->
                        MiniChip(label, selRecurrence == rec) { selRecurrence = rec }
                    }
                }
                if (selRecurrence == NexaRecurrence.WEEKLY) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WEEKDAY_OPTIONS.forEach { (calDay, label) ->
                            MiniChip(label, selWeekday == calDay) { selWeekday = calDay }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("5. Reminder Style", color = NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    NexaReminderStyle.entries.forEach { st ->
                        MiniChip(st.displayName, selStyle == st) { selStyle = st }
                    }
                }
                if (selStyle == NexaReminderStyle.ALARM) {
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Sound", color = NexaText, fontSize = 12.sp)
                        Switch(checked = selSound, onCheckedChange = { selSound = it })
                        Text("Vibrate", color = NexaText, fontSize = 12.sp)
                        Switch(checked = selVibrate, onCheckedChange = { selVibrate = it })
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("6. Time Zone (IANA)", color = NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                        .clickable { showTzPicker = !showTzPicker }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(selTimezone, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(previewTzLabel, color = NexaMuted, fontSize = 11.sp)
                    }
                    Text(if (showTzPicker) "▲" else "▼", color = accent, fontSize = 12.sp)
                }
                if (showTzPicker) {
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        NexaReminderTimeCalculator.COMMON_TIMEZONES.forEach { (id, label) ->
                            Text(
                                "$id · $label",
                                color = if (selTimezone == id) accent else NexaText,
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selTimezone == id) accent.copy(alpha = 0.15f) else Color.Transparent)
                                    .clickable { selTimezone = id; showTzPicker = false }
                                    .padding(8.dp)
                            )
                        }
                        Text(
                            "Changing a reminder's timezone preserves its wall-clock time in the new IANA zone and recalculates future occurrences.",
                            color = NexaMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text("7. Location (Optional label — geofence not enabled)", color = NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                NexaField(
                    value = selLocation,
                    onValueChange = { selLocation = it.take(120) },
                    placeholder = "Place or address note (text only)",
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(8.dp))
                Text("8. Remarks (Optional)", color = NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                NexaField(
                    value = selRemarks,
                    onValueChange = { selRemarks = it.take(300) },
                    placeholder = "Notes or checklist details…",
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.12f))
                        .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    Column {
                        Text("Scheduled Preview", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Text(previewText, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${selStyle.displayName} · ${NexaReminderTimeCalculator.repeatLabel(selRecurrence, selWeekday)} · $selTimezone",
                            color = NexaMuted, fontSize = 11.sp
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (editingId != null) {
                        Choice("Cancel Edit", false) { resetForm() }
                    }
                    Box(Modifier.weight(1f)) {
                        Choice(if (editingId != null) "Save Changes" else "＋ Schedule Reminder", true) {
                            val cleanName = name.replace(Regex("[\\r\\n\\t]+"), " ").trim().take(120)
                            when {
                                cleanName.isBlank() -> {
                                    statusMsg = "Please enter a reminder name."
                                    statusIsError = true
                                }
                                previewEpoch <= System.currentTimeMillis() -> {
                                    statusMsg = "Cannot schedule in the past. Pick a future date and time."
                                    statusIsError = true
                                }
                                else -> {
                                    val id = editingId ?: UUID.randomUUID().toString()
                                    val item = NexaScheduledItem(
                                        id = id,
                                        kind = if (selStyle == NexaReminderStyle.ALARM) NexaScheduleKind.ALARM else NexaScheduleKind.REMINDER,
                                        title = cleanName,
                                        hour = previewHour24,
                                        minute = selMinute,
                                        triggerAtMillis = previewEpoch,
                                        recurrence = selRecurrence,
                                        enabled = true,
                                        speakAloud = speakAloud,
                                        style = selStyle,
                                        timezoneId = selTimezone,
                                        location = selLocation.trim(),
                                        remarks = selRemarks.trim(),
                                        status = NexaReminderStatus.ACTIVE,
                                        anchorMonth = selMonth,
                                        anchorDay = selDay,
                                        selectedWeekday = if (selRecurrence == NexaRecurrence.WEEKLY) selWeekday else 0,
                                        soundEnabled = selSound,
                                        vibrate = selVibrate
                                    )
                                    when (val res = NexaAlarmEngine.schedule(context, item)) {
                                        is ScheduleResult.Scheduled -> {
                                            refreshList()
                                            resetForm()
                                            statusMsg = res.message
                                            statusIsError = false
                                            missingPermAction = null
                                        }
                                        is ScheduleResult.PermissionRequired -> {
                                            statusMsg = res.message
                                            statusIsError = true
                                            missingPermAction = { NexaAlarmEngine.openExactAlarmSettings(context) }
                                        }
                                        is ScheduleResult.Failed -> {
                                            statusMsg = res.message
                                            statusIsError = true
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Search & Filter Bar
        NexaField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "Search by name, remarks, or location…",
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ReminderFilter.entries.forEach { f ->
                MiniChip(f.label, activeFilter == f) { activeFilter = f }
            }
        }
        Spacer(Modifier.height(10.dp))

        if (filtered.isEmpty() && legacyReminders.isEmpty()) {
            GlassCard {
                Text(
                    if (alarmItems.isEmpty()) "No reminders or alarms yet. Create one above or say \"NEXA, remind me tomorrow at 8 AM to study\"."
                    else "No reminders match your current search/filter.",
                    color = NexaMuted, fontSize = 13.sp
                )
            }
        }

        filtered.forEach { item ->
            val dtStr = NexaReminderTimeCalculator.formatFullDateTime(item.triggerAtMillis, item.timezoneId)
            val repeatText = NexaReminderTimeCalculator.repeatLabel(item.recurrence, item.selectedWeekday)
            val statusColor = when (item.status) {
                NexaReminderStatus.ACTIVE -> accent
                NexaReminderStatus.PAUSED -> Color(0xFFF59E0B)
                NexaReminderStatus.COMPLETED -> Color(0xFF38BDF8)
                NexaReminderStatus.CANCELLED -> NexaRed
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                    .padding(14.dp)
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(item.title, color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(statusColor.copy(alpha = 0.18f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(item.status.displayName, color = statusColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(dtStr, color = Color(0xFFE2E8F0), fontSize = 12.sp)
                Text("${item.style.displayName} · $repeatText · ${item.timezoneId}", color = NexaMuted, fontSize = 11.sp)
                if (item.location.isNotBlank()) Text("Location: ${item.location}", color = NexaMuted, fontSize = 11.sp)
                if (item.remarks.isNotBlank()) Text("Remarks: ${item.remarks}", color = Color(0xFFCBD5E1), fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ActionLink("Edit", accent) { loadForEdit(item) }
                    ActionLink(if (item.status == NexaReminderStatus.ACTIVE) "Pause" else "Resume", accent) {
                        if (item.status == NexaReminderStatus.ACTIVE) {
                            NexaAlarmEngine.pause(context, item.id)
                            statusMsg = "Paused ${item.title}."
                        } else {
                            val r = NexaAlarmEngine.resume(context, item.id)
                            statusMsg = when (r) {
                                is ScheduleResult.Scheduled -> r.message
                                is ScheduleResult.PermissionRequired -> r.message
                                is ScheduleResult.Failed -> r.message
                            }
                        }
                        statusIsError = false
                        refreshList()
                    }
                    ActionLink("+5m", NexaMuted) {
                        NexaAlarmEngine.snooze(context, item.id, 5)
                        refreshList()
                        statusMsg = "Snoozed ${item.title} by 5 minutes."
                    }
                    ActionLink("+10m", NexaMuted) {
                        NexaAlarmEngine.snooze(context, item.id, 10)
                        refreshList()
                        statusMsg = "Snoozed ${item.title} by 10 minutes."
                    }
                    ActionLink("Snooze 15m", NexaMuted) {
                        NexaAlarmEngine.snooze(context, item.id, 15)
                        refreshList()
                        statusMsg = "Snoozed ${item.title} by 15 minutes."
                    }
                    ActionLink("Details", accent) { detailItem = item }
                    ActionLink("Cancel", Color(0xFFF59E0B)) {
                        NexaAlarmEngine.cancelKeepRecord(context, item.id)
                        refreshList()
                        statusMsg = "Cancelled ${item.title}."
                    }
                    ActionLink("Delete", NexaRed) {
                        NexaAlarmEngine.delete(context, item.id)
                        refreshList()
                        statusMsg = "Deleted ${item.title}."
                    }
                }
            }
        }

        legacyReminders.forEachIndexed { index, reminder ->
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.055f))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                    .padding(13.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(reminder, color = NexaText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text("Delete", color = NexaRed, fontSize = 11.sp, modifier = Modifier.clickable {
                    NexaReminderScheduler.cancel(context, reminder)
                    legacyReminders = legacyReminders.toMutableList().also { if (index in it.indices) it.removeAt(index) }
                    NexaPrefs.reminderList = legacyReminders
                    statusMsg = "Reminder deleted."
                }.padding(8.dp))
            }
        }

        detailItem?.let { d ->
            Spacer(Modifier.height(10.dp))
            GlassCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Reminder Details", color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("Close", color = NexaMuted, fontSize = 11.sp, modifier = Modifier.clickable { detailItem = null }.padding(4.dp))
                }
                Text("ID: ${d.id}", color = NexaMuted, fontSize = 10.sp)
                Text("Name: ${d.title}", color = NexaText, fontSize = 13.sp)
                Text("When: ${NexaReminderTimeCalculator.formatFullDateTime(d.triggerAtMillis, d.timezoneId)}", color = NexaText, fontSize = 12.sp)
                Text("Timezone: ${d.timezoneId} (${NexaReminderTimeCalculator.formatZoneDisplay(d.timezoneId, d.triggerAtMillis)})", color = NexaMuted, fontSize = 11.sp)
                Text("Repeat: ${NexaReminderTimeCalculator.repeatLabel(d.recurrence, d.selectedWeekday)}", color = NexaMuted, fontSize = 11.sp)
                Text("Style: ${d.style.displayName} (Sound=${d.soundEnabled}, Vibrate=${d.vibrate})", color = NexaMuted, fontSize = 11.sp)
                if (d.location.isNotBlank()) Text("Location (label): ${d.location}", color = NexaMuted, fontSize = 11.sp)
                if (d.remarks.isNotBlank()) Text("Remarks: ${d.remarks}", color = NexaMuted, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    }
}

@Composable
private fun GlassCard(content: @Composable () -> Unit) {
    val accent = LocalNexaAccent.current
    val secondary = LocalNexaTheme.current.secondaryColor
    Column(
        Modifier
            .fillMaxWidth()
            .nexaGlassPanel(accent = accent, secondary = secondary, radius = 20.dp)
            .padding(14.dp)
    ) {
        content()
    }
}

@Composable
private fun MiniChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val accent = LocalNexaAccent.current
    val secondary = LocalNexaTheme.current.secondaryColor
    Box(
        Modifier
            .nexaLiquidGlass(accent = accent, secondary = secondary, radius = 12.dp, selected = selected)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(label, color = if (selected) Color(0xFFF8FAFC) else NexaMuted, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun StepperBox(label: String, value: Int, onDec: () -> Unit, onInc: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(10.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text("−", color = NexaText, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onDec).padding(horizontal = 8.dp, vertical = 2.dp))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = NexaMuted, fontSize = 9.sp)
            Text(if (label == "Min") String.format("%02d", value) else value.toString(), color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
        Text("+", color = NexaText, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable(onClick = onInc).padding(horizontal = 8.dp, vertical = 2.dp))
    }
}

@Composable
private fun StatusPill(text: String, ok: Boolean, onClick: () -> Unit) {
    val c = if (ok) Color(0xFF38BDF8) else Color(0xFFF59E0B)
    Box(
        Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(c.copy(alpha = 0.14f))
            .border(1.dp, c.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, color = c, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ActionLink(label: String, color: Color, onClick: () -> Unit) {
    Text(
        label,
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(color.copy(alpha = 0.10f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
    )
}
