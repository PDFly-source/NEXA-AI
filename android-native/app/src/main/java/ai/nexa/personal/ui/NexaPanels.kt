package ai.nexa.personal.ui

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaMemory
import ai.nexa.personal.core.NexaMessage
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaWakeService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private fun Context.openIntent(action: String) {
    try {
        val i = android.content.Intent(action).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(i)
    } catch (_: Exception) {
    }
}

@Composable
internal fun SheetScrim(onClose: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable { onClose() },
        contentAlignment = Alignment.Center
    ) {
        Box(modifier = Modifier.clickable(enabled = false) { }) { content() }
    }
}

@Composable
internal fun SheetHeader(title: String, accent: Color, onClose: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = NexaText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.weight(1f))
        NexaGlassButton(NexaGlyphKind.CLOSE, accent, 34.dp, onClick = onClose)
    }
}

@Composable
internal fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    onChecked: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = NexaMuted, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onChecked, colors = androidx.compose.material3.SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = accent,
            uncheckedThumbColor = NexaMuted,
            uncheckedTrackColor = Color.White.copy(alpha = 0.10f)
        ))
    }
}

/* ------------------------------------------------------------------ settings popover */

@Composable
internal fun SettingsPopover(
    accent: Color,
    accentValue: Long,
    wakeRunning: Boolean,
    onAccent: (Long) -> Unit,
    onClose: () -> Unit,
    onHeyModal: () -> Unit,
    tick: Int
) {
    val context = LocalContext.current
    var screenReading by remember(tick) { mutableStateOf(NexaPrefs.screenReading) }
    var screenControl by remember(tick) { mutableStateOf(NexaPrefs.screenControl) }
    var heyNexa by remember(tick) { mutableStateOf(NexaPrefs.heyNexa) }
    var bubble by remember(tick) { mutableStateOf(NexaPrefs.bubbleOnHey) }
    var callAssistant by remember(tick) { mutableStateOf(NexaPrefs.callAssistant) }
    var notifAccess by remember(tick) { mutableStateOf(NexaPerms.notificationAccess(context)) }

    SheetScrim(onClose = onClose) {
        GlassCard(modifier = Modifier.fillMaxWidth(0.92f), accent = accent) {
            Column {
                SheetHeader("Settings", accent, onClose)
                Spacer(Modifier.height(8.dp))

                Text("Colour", color = NexaMuted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexaPalette.take(6).forEach { value ->
                        val c = Color(value.toInt())
                        Box(
                            modifier = Modifier
                                .size(if (value == accentValue) 28.dp else 22.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (value == accentValue) 2.dp else 1.dp,
                                    color = if (value == accentValue) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                                .clickable { onAccent(value) }
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NexaPalette.drop(6).forEach { value ->
                        val c = Color(value.toInt())
                        Box(
                            modifier = Modifier
                                .size(if (value == accentValue) 28.dp else 22.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(
                                    width = if (value == accentValue) 2.dp else 1.dp,
                                    color = if (value == accentValue) Color.White else Color.White.copy(alpha = 0.25f),
                                    shape = CircleShape
                                )
                                .clickable { onAccent(value) }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                SwitchRow(
                    "Screen reading",
                    "NEXA can see what is on your screen",
                    screenReading,
                    accent
                ) { on ->
                    screenReading = on
                    NexaPrefs.screenReading = on
                    if (on && !NexaPerms.accessibility(context)) NexaPerms.openAccessibility(context)
                }
                SwitchRow(
                    "Screen control",
                    "NEXA can tap, type and scroll for you",
                    screenControl,
                    accent
                ) { on ->
                    screenControl = on
                    NexaPrefs.screenControl = on
                    if (on && !NexaPerms.accessibility(context)) NexaPerms.openAccessibility(context)
                }
                SwitchRow(
                    "Hey NEXA",
                    "Say 'Hey NEXA' to open NEXA from anywhere",
                    heyNexa || wakeRunning,
                    accent
                ) { on ->
                    heyNexa = on
                    NexaPrefs.heyNexa = on
                    if (on) {
                        NexaWakeService.start(context)
                        onHeyModal()
                    } else {
                        NexaWakeService.stop(context)
                    }
                }
                SwitchRow(
                    "Bubble on Hey NEXA",
                    "When you say Hey NEXA, NEXA listens in a small bubble and does not open this app",
                    bubble,
                    accent
                ) { on ->
                    bubble = on
                    NexaPrefs.bubbleOnHey = on
                }
                SwitchRow(
                    "Call assistant",
                    "NEXA tells you who is calling and can answer or end calls by voice",
                    callAssistant,
                    accent
                ) { on ->
                    callAssistant = on
                    NexaPrefs.callAssistant = on
                }
                SwitchRow(
                    "Notification access",
                    "NEXA can read your notifications and control music, only when you ask",
                    notifAccess,
                    accent
                ) { on ->
                    notifAccess = on
                    if (on && !NexaPerms.notificationAccess(context)) {
                        NexaPerms.openNotificationAccess(context)
                    }
                }
            }
        }
    }
}

@Composable
internal fun HeyNexaModal(onClose: () -> Unit, tick: Int) {
    val context = LocalContext.current
    GlassCard(modifier = Modifier.fillMaxWidth(0.9f)) {
        Column {
            SheetHeader("Turn on Hey NEXA", Color(0xFFA855F7), onClose)
            Spacer(Modifier.height(10.dp))
            val rows = listOf(
                "Voice model" to NexaPrefs.wakeModelReady,
                "Notifications" to NexaPerms.notifications(context),
                "Display over other apps" to NexaPerms.overlay(context),
                "Battery Unrestricted" to NexaPerms.batteryExempt(context)
            )
            rows.forEach { (label, ok) ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, color = NexaText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(
                        text = if (ok) "Allowed" else "Ready",
                        color = if (ok) NexaGreen else NexaAmber,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                    .clickable { NexaPerms.openBattery(context) }
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Open battery & auto-start settings", color = NexaText, fontSize = 13.sp)
            }
        }
    }
}

/* ------------------------------------------------------------------ type mode */

@Composable
internal fun TypeModePanel(
    messages: List<NexaMessage>,
    typed: String,
    onTyped: (String) -> Unit,
    onSend: () -> Unit,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaBackground.copy(alpha = 0.97f))
            .systemBarsPadding()
            .padding(18.dp)
    ) {
        Column(Modifier.fillMaxSize()) {
            SheetHeader("Type to NEXA", Color(0xFFA855F7), onClose)
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
            ) {
                if (messages.isEmpty()) {
                    Text("Ask anything or give a command.", color = NexaMuted, fontSize = 13.sp)
                }
                messages.forEach { m ->
                    val mine = m.from == "owner"
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(18.dp))
                                .background(if (mine) Color(0xFF2A2340) else Color.White.copy(alpha = 0.07f))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Text(m.text, color = NexaText, fontSize = 14.sp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = typed,
                    onValueChange = onTyped,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Message NEXA", color = NexaMuted, fontSize = 13.sp) },
                    shape = RoundedCornerShape(20.dp),
                    maxLines = 4
                )
                Spacer(Modifier.width(10.dp))
                NexaGlassButton(NexaGlyphKind.SEND, Color(0xFFA855F7), 46.dp, onClick = onSend)
            }
        }
    }
}

/* ------------------------------------------------------------------ profile */

@Composable
internal fun ProfileScreen(onClose: () -> Unit, onSelfTest: () -> Unit) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(NexaPrefs.userName) }
    var voice by remember { mutableStateOf(NexaPrefs.voiceGender) }
    var key by remember { mutableStateOf(NexaPrefs.geminiKey) }
    var showKey by remember { mutableStateOf(false) }
    var memory by remember { mutableStateOf(NexaPrefs.memoryText) }
    var savedFacts by remember { mutableStateOf(NexaMemory.get(context).factsBlock()) }
    var reminders by remember { mutableStateOf(NexaPrefs.reminderList) }
    var routines by remember { mutableStateOf(NexaPrefs.routineList) }
    var newReminder by remember { mutableStateOf("") }
    var newRoutine by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaBackground.copy(alpha = 0.98f))
            .systemBarsPadding()
            .padding(18.dp)
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SheetHeader("Profile & Settings", Color(0xFFA855F7), onClose)
            Spacer(Modifier.height(12.dp))

            Label("Your name")
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; NexaPrefs.userName = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            Spacer(Modifier.height(14.dp))
            Label("Voice")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Choice("Male (Puck / Fenrir)", voice == "male") {
                    voice = "male"
                    NexaPrefs.voiceGender = "male"
                }
                Choice("Female (Kore / Aoede)", voice == "female") {
                    voice = "female"
                    NexaPrefs.voiceGender = "female"
                }
            }

            Spacer(Modifier.height(14.dp))
            Label("Gemini API key")
            OutlinedTextField(
                value = if (showKey) key else key.replace(Regex("."), "•"),
                onValueChange = { if (showKey) { key = it; NexaPrefs.geminiKey = it } },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Choice(if (showKey) "Hide" else "Show", false) { showKey = !showKey }
                Choice("Clear key", false) {
                    key = ""
                    NexaPrefs.clearKey()
                }
            }

            Spacer(Modifier.height(14.dp))
            Label("Memory")
            Text(
                "Write anything you want NEXA to always remember about you",
                color = NexaMuted,
                fontSize = 11.sp
            )
            OutlinedTextField(
                value = memory,
                onValueChange = { memory = it; NexaPrefs.memoryText = it },
                modifier = Modifier.fillMaxWidth().heightIn(min = 90.dp),
                shape = RoundedCornerShape(14.dp)
            )

            Spacer(Modifier.height(14.dp))
            Label("Saved by NEXA")
            if (savedFacts.isBlank()) {
                Text("Nothing saved yet.", color = NexaMuted, fontSize = 12.sp)
            } else {
                Text(savedFacts, color = NexaText, fontSize = 12.sp)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Choice("Refresh", false) { savedFacts = NexaMemory.get(context).factsBlock() }
                Choice("Clear memory", false) {
                    NexaMemory.get(context).clearAll()
                    savedFacts = ""
                }
            }

            Spacer(Modifier.height(14.dp))
            Label("Reminders")
            reminders.forEach { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(r, color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text("Delete", color = NexaRed, fontSize = 11.sp, modifier = Modifier.clickable {
                        reminders = reminders - r
                        NexaPrefs.reminderList = reminders
                    })
                }
            }
            OutlinedTextField(
                value = newReminder,
                onValueChange = { newReminder = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Add a reminder", color = NexaMuted, fontSize = 12.sp) },
                shape = RoundedCornerShape(14.dp),
                singleLine = true
            )
            Choice("Add reminder", false) {
                if (newReminder.isNotBlank()) {
                    reminders = reminders + newReminder.trim()
                    NexaPrefs.reminderList = reminders
                    newReminder = ""
                }
            }

            Spacer(Modifier.height(14.dp))
            Label("Routines")
            routines.forEach { r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(r, color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text("Run", color = NexaGreen, fontSize = 11.sp, modifier = Modifier.clickable {
                        NexaWakeService.sendText(context, r)
                    })
                    Spacer(Modifier.width(12.dp))
                    Text("Delete", color = NexaRed, fontSize = 11.sp, modifier = Modifier.clickable {
                        routines = routines - r
                        NexaPrefs.routineList = routines
                    })
                }
            }
            OutlinedTextField(
                value = newRoutine,
                onValueChange = { newRoutine = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("e.g. open youtube and play music", color = NexaMuted, fontSize = 12.sp) },
                shape = RoundedCornerShape(14.dp)
            )
            Choice("Add routine", false) {
                if (newRoutine.isNotBlank()) {
                    routines = routines + newRoutine.trim()
                    NexaPrefs.routineList = routines
                    newRoutine = ""
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                "Created by Prasanta (PKD) • NEXA Developer",
                color = NexaMuted,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFF22D3EE))))
                    .clickable { onSelfTest() }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Self Test", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = NexaMuted, fontSize = 11.sp)
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) Color(0xFF7C3AED).copy(alpha = 0.35f) else Color.White.copy(alpha = 0.06f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 9.dp)
    ) {
        Text(text, color = NexaText, fontSize = 12.sp)
    }
}

/* ------------------------------------------------------------------ self test */

@Composable
internal fun SelfTestScreen(onClose: () -> Unit, onRequestMic: () -> Unit, tick: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var keyState by remember { mutableStateOf("Not checked") }
    var keyOk by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refresh++ }

    LaunchedEffect(refresh, tick) {
        if (checking) return@LaunchedEffect
        checking = true
        keyState = "Verifying live connection..."
        val result = withContext(Dispatchers.IO) { pingGemini(NexaPrefs.geminiKey) }
        keyOk = result
        keyState = when {
            NexaPrefs.geminiKey.isBlank() -> "No API key saved"
            result -> "Live connection verified"
            else -> "Key saved, connection failed"
        }
        checking = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaBackground.copy(alpha = 0.98f))
            .systemBarsPadding()
            .padding(18.dp)
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SheetHeader("Self Test", Color(0xFF22D3EE), onClose)
            Spacer(Modifier.height(12.dp))

            StatusLine("API key", keyState, keyOk)
            StatusLine(
                "Memory & profile",
                if (NexaPrefs.memoryText.isBlank()) "No memory written yet" else "Added to system instruction for voice session",
                NexaPrefs.memoryText.isNotBlank()
            )

            Spacer(Modifier.height(14.dp))
            val items = NexaPerms.items()
            val allowed = NexaPerms.allowedCount(context)
            Text(
                "Permission Checkup ($allowed/${items.size} allowed)",
                color = NexaText,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))

            items.forEach { item ->
                val ok = NexaPerms.granted(context, item.id)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (ok) NexaGreen else NexaRed)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(item.label, color = NexaText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    if (!ok) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White.copy(alpha = 0.08f))
                                .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                                .clickable {
                                    val runtime = item.runtime
                                    if (runtime != null) permLauncher.launch(arrayOf(runtime))
                                    else NexaPerms.fix(context, item.id)
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text("Fix", color = Color(0xFF22D3EE), fontSize = 11.sp)
                        }
                    } else {
                        Text("Allowed", color = NexaGreen, fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Choice("Run again", false) { refresh++ }
                Choice("Microphone", false) { onRequestMic() }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun StatusLine(title: String, value: String, ok: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(if (ok) NexaGreen else NexaAmber)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(value, color = NexaMuted, fontSize = 11.sp)
        }
    }
}

/** One real HTTPS call: a green tick means the saved key actually answers. */
private fun pingGemini(key: String): Boolean {
    if (key.isBlank()) return false
    return try {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models?key=$key")
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.requestMethod = "GET"
        val code = conn.responseCode
        conn.disconnect()
        code == 200
    } catch (_: Exception) {
        false
    }
}
