package ai.nexa.personal.ui

import android.Manifest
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaState
import ai.nexa.personal.service.NexaWakeService
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.sin

private val palette = listOf(
    0xFFA855F7L, 0xFF22D3EEL, 0xFF2563EBL, 0xFFEC4899L, 0xFF10B981L, 0xFFF59E0BL,
    0xFFEF4444L, 0xFFFB7185L, 0xFF34D399L, 0xFF0EA5E9L, 0xFF6366F1L, 0xFFA3E635L
)

@Composable
fun NexaApp() {
    val context = LocalContext.current
    val state by NexaBus.state.collectAsState()
    val amplitude by NexaBus.amplitude.collectAsState()
    val status by NexaBus.status.collectAsState()
    val messages by NexaBus.messages.collectAsState()
    val muted by NexaBus.muted.collectAsState()
    val wakeRunning by NexaBus.wakeRunning.collectAsState()

    var accentValue by remember { mutableLongStateOf(NexaPrefs.orbColor) }
    var showSettings by remember { mutableStateOf(false) }
    var showType by remember { mutableStateOf(false) }
    var showSetup by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }

    val accent = Color(accentValue.toInt())
    val micGranted = NexaPerms.mic(context)

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { tick++ }

    LaunchedEffect(showSetup, showSettings) {
        while (showSetup || showSettings) {
            tick++
            delay(900)
        }
    }

    fun askPermissions() {
        permissionLauncher.launch(
            arrayOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.CALL_PHONE
            )
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaBackground)
            .systemBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TopBar(
                onHistory = { showType = true },
                onType = { showType = !showType },
                onSettings = { showSettings = !showSettings },
                onProfile = { showSetup = true },
                accent = accent
            )

            Spacer(Modifier.height(8.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                NexaOrb(
                    state = state,
                    amplitude = amplitude,
                    accent = accent,
                    muted = muted,
                    modifier = Modifier.size(280.dp)
                )
            }

            Text(
                text = status,
                color = NexaText,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .heightIn(min = 44.dp)
            )

            Spacer(Modifier.height(10.dp))

            WaveformPill(amplitude = amplitude, state = state, accent = accent)

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (NexaBus.sessionActive) {
                    PillButton(label = if (muted) "Unmute" else "Mute", tint = NexaAmber) {
                        NexaWakeService.toggleMute(context)
                    }
                    Spacer(Modifier.width(10.dp))
                    PillButton(label = "Hang up", tint = NexaRed) {
                        NexaWakeService.hangUp(context)
                    }
                    Spacer(Modifier.width(10.dp))
                }
                MicButton(
                    active = NexaBus.sessionActive,
                    accent = accent,
                    onClick = {
                        if (!micGranted) {
                            askPermissions()
                            showSetup = true
                        } else {
                            NexaWakeService.talk(context)
                        }
                    }
                )
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = when {
                        !micGranted -> "Microphone permission needed"
                        wakeRunning -> "Hey NEXA is on"
                        NexaPrefs.heyNexa -> "Starting wake listener"
                        else -> "Hey NEXA is off"
                    },
                    color = if (wakeRunning) NexaGreen else NexaMuted,
                    fontSize = 12.sp
                )
            }
            Spacer(Modifier.height(12.dp))
        }

        if (showType) {
            TypeModePanel(
                messages = messages,
                typed = typed,
                onTyped = { typed = it },
                onSend = {
                    val text = typed.trim()
                    if (text.isNotEmpty()) {
                        NexaWakeService.sendText(context, text)
                        typed = ""
                    }
                },
                onClose = { showType = false }
            )
        }

        if (showSettings) {
            SettingsPanel(
                accent = accent,
                accentValue = accentValue,
                onAccent = {
                    accentValue = it
                    NexaPrefs.orbColor = it
                },
                onClose = { showSettings = false },
                tick = tick
            )
        }

        if (showSetup) {
            SetupPanel(
                onClose = { showSetup = false },
                onRequestMic = { askPermissions() },
                tick = tick
            )
        }
    }
}

@Composable
private fun TopBar(
    onHistory: () -> Unit,
    onType: () -> Unit,
    onSettings: () -> Unit,
    onProfile: () -> Unit,
    accent: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("History", color = NexaMuted, fontSize = 13.sp, modifier = Modifier.clickable { onHistory() })
        Spacer(Modifier.width(14.dp))
        Text("Type", color = NexaMuted, fontSize = 13.sp, modifier = Modifier.clickable { onType() })
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(NexaSurfaceHigh)
                .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(50))
                .padding(horizontal = 16.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Spacer(Modifier.width(8.dp))
            Text("NEXA", color = NexaText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
        Spacer(Modifier.weight(1f))
        Text("Settings", color = NexaMuted, fontSize = 13.sp, modifier = Modifier.clickable { onSettings() })
        Spacer(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(NexaSurfaceHigh)
                .border(1.dp, accent.copy(alpha = 0.6f), CircleShape)
                .clickable { onProfile() },
            contentAlignment = Alignment.Center
        ) {
            Text("N", color = accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun WaveformPill(amplitude: Float, state: NexaState, accent: Color) {
    val live = state == NexaState.ACTIVE_LISTENING ||
        state == NexaState.FOLLOWUP_4S ||
        state == NexaState.SPEAKING_WITH_BARGE_IN
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(23.dp))
            .background(NexaSurface)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val bars = 26
        for (i in 0 until bars) {
            val envelope = 0.35f + 0.65f * abs(sin((i / bars.toFloat()) * Math.PI)).toFloat()
            val level = if (live) (0.12f + amplitude * envelope).coerceIn(0.08f, 1f) else 0.10f
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height((34 * level).dp)
                    .clip(RoundedCornerShape(50))
                    .background(if (live) accent.copy(alpha = 0.85f) else NexaMuted.copy(alpha = 0.35f))
            )
        }
    }
}

@Composable
private fun MicButton(active: Boolean, accent: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(74.dp)
            .clip(CircleShape)
            .background(if (active) accent else NexaSurfaceHigh)
            .border(2.dp, accent.copy(alpha = 0.7f), CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = if (active) "Live" else "Mic",
            color = if (active) Color.White else accent,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp
        )
    }
}

@Composable
private fun PillButton(label: String, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(tint.copy(alpha = 0.18f))
            .border(1.dp, tint.copy(alpha = 0.6f), RoundedCornerShape(50))
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Text(label, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun TypeModePanel(
    messages: List<ai.nexa.personal.core.NexaMessage>,
    typed: String,
    onTyped: (String) -> Unit,
    onSend: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaBackground.copy(alpha = 0.97f))
            .padding(top = 24.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Type Mode", color = NexaText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("Close", color = NexaMuted, fontSize = 13.sp, modifier = Modifier.clickable { onClose() })
        }
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            if (messages.isEmpty()) {
                Text(
                    "Type any command: \"set alarm 6:30\", \"WhatsApp Rahul I'm coming\", \"torch on\".",
                    color = NexaMuted,
                    fontSize = 13.sp
                )
            }
            messages.forEach { message ->
                val owner = message.from == "owner"
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentAlignment = if (owner) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    Text(
                        text = message.text,
                        color = if (owner) Color.White else NexaText,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (owner) NexaSurfaceHigh else NexaSurface)
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = typed,
                onValueChange = onTyped,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask NEXA", color = NexaMuted, fontSize = 14.sp) },
                singleLine = true
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(NexaSurfaceHigh)
                    .clickable { onSend() }
                    .padding(horizontal = 18.dp, vertical = 14.dp)
            ) {
                Text("Send", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun SettingsPanel(
    accent: Color,
    accentValue: Long,
    onAccent: (Long) -> Unit,
    onClose: () -> Unit,
    tick: Int
) {
    val context = LocalContext.current
    var heyNexa by remember { mutableStateOf(NexaPrefs.heyNexa) }
    var bubble by remember { mutableStateOf(NexaPrefs.bubbleOnHey) }
    var screenReading by remember { mutableStateOf(NexaPrefs.screenReading) }
    var screenControl by remember { mutableStateOf(NexaPrefs.screenControl) }
    var callAssistant by remember { mutableStateOf(NexaPrefs.callAssistant) }
    var gender by remember { mutableStateOf(NexaPrefs.voiceGender) }
    var silent by remember { mutableStateOf(NexaPrefs.silentTypeMode) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaBackground.copy(alpha = 0.97f))
            .padding(top = 24.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", color = NexaText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("Close", color = NexaMuted, fontSize = 13.sp, modifier = Modifier.clickable { onClose() })
        }
        Spacer(Modifier.height(14.dp))

        Text("Orb colour", color = NexaMuted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            palette.take(6).forEach { value ->
                ColourDot(value, value == accentValue) { onAccent(value) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            palette.drop(6).forEach { value ->
                ColourDot(value, value == accentValue) { onAccent(value) }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text("Voice", color = NexaMuted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Male", if (gender == "male") accent else NexaMuted) {
                gender = "male"
                NexaPrefs.voiceGender = "male"
            }
            PillButton("Female", if (gender == "female") accent else NexaMuted) {
                gender = "female"
                NexaPrefs.voiceGender = "female"
            }
        }

        Spacer(Modifier.height(18.dp))
        ToggleRow(
            title = "Hey NEXA",
            subtitle = if (NexaBus.wakeRunning.value) "Hey NEXA is on" else "Offline wake word",
            checked = heyNexa,
            accent = accent
        ) { on ->
            heyNexa = on
            NexaPrefs.heyNexa = on
            if (on) {
                if (NexaPerms.mic(context)) NexaWakeService.start(context)
            } else {
                NexaWakeService.stop(context)
            }
        }
        ToggleRow("Bubble on Hey NEXA", "Floating controller over other apps", bubble, accent) { on ->
            bubble = on
            NexaPrefs.bubbleOnHey = on
        }
        ToggleRow("Screen reading", "Read the screen when asked", screenReading, accent) { on ->
            screenReading = on
            NexaPrefs.screenReading = on
            if (on && !NexaPerms.accessibility(context)) NexaPerms.openAccessibility(context)
        }
        ToggleRow("Screen control", "Tap and type for you", screenControl, accent) { on ->
            screenControl = on
            NexaPrefs.screenControl = on
            if (on && !NexaPerms.accessibility(context)) NexaPerms.openAccessibility(context)
        }
        ToggleRow("Call assistant", "Answer calls with NEXA", callAssistant, accent) { on ->
            callAssistant = on
            NexaPrefs.callAssistant = on
        }
        ToggleRow("Silent type mode", "Type mode answers without speaking", silent, accent) { on ->
            silent = on
            NexaPrefs.silentTypeMode = on
        }

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (NexaPerms.notificationAccess(context)) "Notification access: on" else "Notification access: off",
                color = if (NexaPerms.notificationAccess(context)) NexaGreen else NexaMuted,
                fontSize = 12.sp,
                modifier = Modifier.weight(1f)
            )
            Text(
                "Open",
                color = accent,
                fontSize = 12.sp,
                modifier = Modifier.clickable { NexaPerms.openNotificationAccess(context) }
            )
        }
        Spacer(Modifier.height(28.dp))
    }
}

@Composable
private fun ColourDot(value: Long, selected: Boolean, onClick: (Long) -> Unit) {
    val color = Color(value.toInt())
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(color)
            .border(if (selected) 3.dp else 1.dp, if (selected) Color.White else NexaSurfaceHigh, CircleShape)
            .clickable { onClick(value) }
    )
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = NexaMuted, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SetupPanel(onClose: () -> Unit, onRequestMic: () -> Unit, tick: Int) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaBackground.copy(alpha = 0.97f))
            .padding(top = 24.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Setup", color = NexaText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Text("Close", color = NexaMuted, fontSize = 13.sp, modifier = Modifier.clickable { onClose() })
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "Every row is a real check. Green means the phone has granted it; the button opens exactly the screen that is still missing.",
            color = NexaMuted,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(14.dp))
        PermissionRow("Microphone", NexaPerms.mic(context), tick) { onRequestMic() }
        PermissionRow("Overlay (floating bubble)", NexaPerms.overlay(context), tick) { NexaPerms.openOverlay(context) }
        PermissionRow("Accessibility (screen + automation)", NexaPerms.accessibility(context), tick) { NexaPerms.openAccessibility(context) }
        PermissionRow("Notification access", NexaPerms.notificationAccess(context), tick) { NexaPerms.openNotificationAccess(context) }
        PermissionRow("Battery exemption", NexaPerms.batteryExempt(context), tick) { NexaPerms.openBattery(context) }
        PermissionRow("Contacts", NexaPerms.contacts(context), tick) { onRequestMic() }
        PermissionRow("Phone calls", NexaPerms.phone(context), tick) { onRequestMic() }
        Spacer(Modifier.height(18.dp))
        Text(
            "AI key: " + if (NexaPrefs.geminiKey.isBlank()) "not set" else "saved on this phone",
            color = if (NexaPrefs.geminiKey.isBlank()) NexaAmber else NexaGreen,
            fontSize = 12.sp
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun PermissionRow(title: String, granted: Boolean, tick: Int, onFix: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(9.dp)
                .clip(CircleShape)
                .background(if (granted) NexaGreen else NexaRed)
        )
        Spacer(Modifier.width(10.dp))
        Text(title, color = NexaText, fontSize = 13.sp, modifier = Modifier.weight(1f))
        if (!granted) {
            Text("Fix", color = NexaAmber, fontSize = 12.sp, modifier = Modifier.clickable { onFix() })
        } else {
            Text("On", color = NexaGreen, fontSize = 12.sp)
        }
    }
}
