package ai.nexa.personal.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.content.Intent
import android.net.Uri
import java.io.File
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.ai.NexaRemoteConfig
import ai.nexa.personal.ai.NexaOllamaClient
import ai.nexa.personal.ai.NexaLocalModelStore
import ai.nexa.personal.ai.NexaLocalModelRuntimeManager
import ai.nexa.personal.audio.NexaWakeModel
import ai.nexa.personal.audio.NexaTts
import ai.nexa.personal.audio.NexaGeminiTtsPreview
import ai.nexa.personal.core.NexaMemory
import ai.nexa.personal.core.NexaMessage
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaWakeService
import ai.nexa.personal.service.NexaBubble
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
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
    var autoCycle by remember(tick) { mutableStateOf(NexaPrefs.orbAutoCycle) }
    val accessibilityAllowed = NexaPerms.accessibility(context)

    SheetScrim(onClose = onClose) {
        GlassCard(
            modifier = Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.88f),
            accent = accent
        ) {
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(bottom = 12.dp)
            ) {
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
                    "Automatic mixed-colour cycle",
                    "Rotate through the expanded orb palette every few seconds",
                    autoCycle,
                    accent
                ) { enabled ->
                    autoCycle = enabled
                    NexaPrefs.orbAutoCycle = enabled
                }
                Spacer(Modifier.height(6.dp))

                Text(
                    "If Android says the setting is blocked, open NEXA App info, tap the three-dot menu and choose Allow restricted settings if Android offers it. Then return to Accessibility and enable NEXA. Android requires this user confirmation for some sideloaded apps; NEXA cannot bypass the security check.",
                    color = NexaMuted,
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(6.dp))
                Text("Accessibility & screen actions", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("After enabling NEXA Accessibility, you can ask it to read visible text, tap a named control, tap a coordinate, double-tap, long-press, type into a focused field, scroll, swipe, go Back/Home/Recents, or open notifications.", color = NexaMuted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                SwitchRow(
                    "Screen reading",
                    if (accessibilityAllowed) "NEXA can read visible screen text when you explicitly ask"
                    else "Requires NEXA Accessibility Service. Enable it in Android Accessibility settings, then return and switch this on.",
                    screenReading && accessibilityAllowed,
                    accent
                ) { on ->
                    if (on && !NexaPerms.accessibility(context)) {
                        screenReading = false
                        NexaPrefs.screenReading = false
                        NexaBus.setStatus("Enable NEXA in Android Accessibility settings, return here, then turn Screen reading on")
                        NexaPerms.openAccessibility(context)
                    } else {
                        screenReading = on
                        NexaPrefs.screenReading = on
                    }
                }
                SwitchRow(
                    "Screen control",
                    if (accessibilityAllowed) "NEXA can tap, type and scroll after your explicit instruction"
                    else "Requires NEXA Accessibility Service. Enable it in Android Accessibility settings, then return and switch this on.",
                    screenControl && accessibilityAllowed,
                    accent
                ) { on ->
                    if (on && !NexaPerms.accessibility(context)) {
                        screenControl = false
                        NexaPrefs.screenControl = false
                        NexaBus.setStatus("Enable NEXA in Android Accessibility settings, return here, then turn Screen control on")
                        NexaPerms.openAccessibility(context)
                    } else {
                        screenControl = on
                        NexaPrefs.screenControl = on
                    }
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
                    "Show the floating NEXA control during a wake session (requires Display over other apps)",
                    bubble,
                    accent
                ) { on ->
                    bubble = on
                    NexaPrefs.bubbleOnHey = on
                    if (on && !NexaPerms.overlay(context)) {
                        NexaBus.setStatus("Allow Display over other apps, then return to NEXA")
                        NexaPerms.openOverlay(context)
                    }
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
            WakeModelDownload(context)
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


/**
 * The one text field style in the app. Material's defaults are tuned for light surfaces, which
 * is why typed text was invisible on this obsidian background: every colour is set explicitly.
 */
@Composable
internal fun NexaField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    accent: Color = Color(0xFFA855F7),
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minHeight: Int = 0,
    visual: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    keyboard: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = if (minHeight > 0) modifier.heightIn(min = minHeight.dp) else modifier,
        placeholder = { Text(placeholder, color = Color(0xFF8A8A9E), fontSize = 13.sp) },
        singleLine = singleLine,
        shape = RoundedCornerShape(14.dp),
        visualTransformation = visual,
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = keyboard),
        colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
            focusedTextColor = Color.White,
            unfocusedTextColor = Color.White,
            disabledTextColor = Color.White,
            cursorColor = accent,
            focusedBorderColor = accent,
            unfocusedBorderColor = Color.White.copy(alpha = 0.16f),
            focusedContainerColor = Color.White.copy(alpha = 0.05f),
            unfocusedContainerColor = Color.White.copy(alpha = 0.04f),
            focusedPlaceholderColor = Color(0xFF8A8A9E),
            unfocusedPlaceholderColor = Color(0xFF8A8A9E)
        )
    )
}

/* ------------------------------------------------------------------ type mode */


@Composable
internal fun TypeModePanel(
    messages: List<NexaMessage>,
    typed: String,
    onTyped: (String) -> Unit,
    onSend: () -> Unit,
    onClose: () -> Unit,
    hasKey: Boolean,
    onOpenProfile: () -> Unit
) {
    /* One tap is one message: a second tap inside the window is swallowed. */
    var lastSend by remember { mutableStateOf(0L) }
    var sending by remember { mutableStateOf(false) }
    LaunchedEffect(messages.size, typed) { sending = false }
    val send = {
        val now = System.currentTimeMillis()
        if (now - lastSend > 1200L) {
            lastSend = now
            sending = true
            onSend()
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            /* Fully opaque: the orb and status text must never show through the chat. */
            .background(Color(0xFF06060C))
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
                if (!hasKey) {
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(14.dp)
                    ) {
                        Text(
                            "Add your Gemini API key in Profile & Settings and I will answer here.",
                            color = NexaText,
                            fontSize = 13.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        NexaGlassButton(NexaGlyphKind.PROFILE, Color(0xFFA855F7), 44.dp, onClick = onOpenProfile)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                NexaField(
                    value = typed,
                    onValueChange = onTyped,
                    placeholder = "Message NEXA",
                    modifier = Modifier.weight(1f),
                    singleLine = false
                )
                Spacer(Modifier.width(10.dp))
                NexaGlassButton(
                    NexaGlyphKind.SEND,
                    if (sending) NexaMuted else Color(0xFFA855F7),
                    46.dp,
                    onClick = { if (!sending) send() }
                )
            }
        }
    }
}

/* ------------------------------------------------------------------ profile */

@Composable
internal fun ProfileScreen(onClose: () -> Unit, onPermissions: () -> Unit, onSelfTest: () -> Unit, onSettings: () -> Unit, onMemoryLearning: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var firstName by remember { mutableStateOf(NexaPrefs.firstName.ifBlank { NexaPrefs.userName }) }
    var lastName by remember { mutableStateOf(NexaPrefs.lastName) }
    var backupKey by remember { mutableStateOf(NexaPrefs.backUpKeyToAccount) }
    var voice by remember { mutableStateOf(NexaPrefs.voiceGender) }
    var voicePreset by remember { mutableStateOf(NexaPrefs.voicePreset) }
    var headsetAutoRoute by remember { mutableStateOf(NexaPrefs.headsetAutoRoute) }
    var photoUri by remember { mutableStateOf(NexaPrefs.profilePhotoUri) }
    var previewStatus by remember { mutableStateOf("") }
    var previewBusy by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var reportTitle by remember { mutableStateOf("") }
    var reportDescription by remember { mutableStateOf("") }
    val voicePhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            photoUri = uri.toString()
            NexaPrefs.profilePhotoUri = photoUri
        }
    }
    DisposableEffect(Unit) { onDispose { NexaGeminiTtsPreview.stop() } }
    var key by remember { mutableStateOf(NexaPrefs.geminiKey) }
    var showKey by remember { mutableStateOf(false) }
    var rememberKey by remember { mutableStateOf(true) }
    var keyPill by remember { mutableStateOf("") }
    var ollamaEnabled by remember { mutableStateOf(NexaPrefs.ollamaEnabled) }
    var ollamaUrl by remember { mutableStateOf(NexaPrefs.ollamaBaseUrl) }
    var ollamaModel by remember { mutableStateOf(NexaPrefs.ollamaModel) }
    var ollamaPill by remember { mutableStateOf("") }
    var memory by remember { mutableStateOf(NexaPrefs.memoryText) }
    var savedFacts by remember { mutableStateOf(NexaMemory.get(context).factsBlock()) }
    var remoteUrl by remember { mutableStateOf(NexaPrefs.remoteConfigUrl) }
    var remotePill by remember { mutableStateOf("") }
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
            SheetHeader("Profile & Memory", Color(0xFFA855F7), onClose)
            Spacer(Modifier.height(12.dp))

            // Keep the three sibling sections visible directly below Profile & Memory.
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Permissions", "Report", "Settings").forEach { section ->
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(13.dp))
                            .background(Color(0xFF20272B))
                            .border(1.dp, Color(0xFF3B454B), RoundedCornerShape(13.dp))
                            .clickable {
                                when (section) {
                                    "Permissions" -> onPermissions()
                                    "Settings" -> onSettings()
                                    "Report" -> showReport = true
                                }
                            }
                            .padding(vertical = 12.dp, horizontal = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(section, color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(92.dp).clip(CircleShape).background(Color(0xFF28484B))
                        .border(1.dp, Color(0xFF5AC7C1).copy(alpha = 0.55f), CircleShape)
                        .clickable { voicePhotoPicker.launch(arrayOf("image/*")) },
                    contentAlignment = Alignment.Center
                ) {
                    val photo = remember(photoUri) {
                        if (photoUri.isBlank()) null else runCatching {
                            context.contentResolver.openInputStream(Uri.parse(photoUri))?.use { BitmapFactory.decodeStream(it) }
                        }.getOrNull()
                    }
                    if (photo != null) {
                        androidx.compose.foundation.Image(
                            bitmap = photo.asImageBitmap(), contentDescription = "Profile photo",
                            modifier = Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop
                        )
                    } else Text("＋", color = NexaText, fontSize = 30.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text("Tap to choose profile photo", color = NexaMuted, fontSize = 12.sp,
                    modifier = Modifier.clickable { voicePhotoPicker.launch(arrayOf("image/*")) })
            }
            Spacer(Modifier.height(12.dp))

            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF282033)).border(1.dp, Color(0xFFA855F7).copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                    .clickable { onMemoryLearning() }.padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Memory & Learning", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text("See what NEXA learned, correct or forget it, and manage research notes.", color = NexaMuted, fontSize = 11.sp)
                    }
                    Text("Open  ›", color = Color(0xFFC084FC), fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Label("First Name")
                    NexaField(firstName, { firstName = it; NexaPrefs.firstName = it; NexaPrefs.userName = it }, "First name", modifier = Modifier.fillMaxWidth())
                }
                Column(Modifier.weight(1f)) {
                    Label("Last Name")
                    NexaField(lastName, { lastName = it; NexaPrefs.lastName = it }, "Last name", modifier = Modifier.fillMaxWidth())
                }
            }

            Spacer(Modifier.height(14.dp))
            Label("Voice")
            Text("Choose and preview one of seven voices. Availability and sound depend on the speech engine and language installed on this phone.", color = NexaMuted, fontSize = 12.sp)
            val voiceGroups = listOf(
                "Male voice" to listOf(
                    Triple("Classic", "male", "male_classic"),
                    Triple("Deep", "male", "male_deep"),
                    Triple("Fun", "male", "male_fun")
                ),
                "Female voice" to listOf(
                    Triple("Classic", "female", "female_classic"),
                    Triple("Sweet", "female", "female_sweet"),
                    Triple("Fun", "female", "female_playful"),
                    Triple("Bold", "female", "female_bold")
                )
            )
            voiceGroups.forEach { (groupTitle, options) ->
                Text(groupTitle, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                options.chunked(3).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { option ->
                            val selected = voicePreset == option.third
                            Column(
                                Modifier.weight(1f).clip(RoundedCornerShape(13.dp))
                                    .background(if (selected) Color(0xFF0BBF91).copy(alpha = 0.18f) else Color(0xFF20272B))
                                    .border(1.dp, if (selected) Color(0xFF0BBF91) else Color(0xFF3B454B), RoundedCornerShape(13.dp))
                                    .padding(9.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(option.first, color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text(if (selected) "Selected" else "Select", color = NexaMuted, fontSize = 10.sp,
                                    modifier = Modifier.clickable {
                                        voice = option.second
                                        voicePreset = option.third
                                        NexaPrefs.voiceGender = option.second
                                        NexaPrefs.voicePreset = option.third
                                    }.padding(vertical = 5.dp))
                                Text("▶ Preview", color = Color(0xFF28D6AE), fontSize = 11.sp,
                                    modifier = Modifier.clickable {
                                        voice = option.second
                                        voicePreset = option.third
                                        NexaPrefs.voiceGender = option.second
                                        NexaPrefs.voicePreset = option.third
                                        if (key.isBlank()) {
                                            previewStatus = "Add and save your Google AI Studio API key to preview this voice."
                                        } else {
                                            previewBusy = true
                                            previewStatus = "Generating ${option.first} preview…"
                                            scope.launch {
                                                val geminiVoice = when (option.third) {
                                                    "male_classic" -> "Puck"
                                                    "male_deep" -> "Charon"
                                                    "male_fun" -> "Fenrir"
                                                    "female_classic" -> "Kore"
                                                    "female_sweet" -> "Aoede"
                                                    "female_playful" -> "Leda"
                                                    "female_bold" -> "Zephyr"
                                                    else -> "Kore"
                                                }
                                                previewStatus = withContext(Dispatchers.IO) {
                                                    NexaGeminiTtsPreview.speak(key.trim(), "Hello. I am NEXA, your personal assistant, created by PKD Developer.", geminiVoice)
                                                }
                                                previewBusy = false
                                            }
                                        }
                                    }.padding(top = 3.dp))
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (previewStatus.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(previewStatus, color = if (previewStatus.startsWith("Preview played")) NexaGreen else NexaMuted, fontSize = 11.sp)
            }
            if (previewBusy) {
                Spacer(Modifier.height(4.dp))
                Text("Please wait while the selected voice is generated…", color = NexaMuted, fontSize = 10.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFF20272B)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Headphones & audio", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Automatically route NEXA voice to connected Bluetooth, wired or USB headsets when Android allows it. Call audio remains controlled by Android.", color = NexaMuted, fontSize = 11.sp)
                }
                Switch(checked = headsetAutoRoute, onCheckedChange = {
                    headsetAutoRoute = it
                    NexaPrefs.headsetAutoRoute = it
                })
            }

            Spacer(Modifier.height(14.dp))
            Label("Google AI Studio API key")
            Spacer(Modifier.height(8.dp))
            Text("Used by NEXA for AI answers, research-assisted replies and real-time live voice. NEXA identity remains PKD; Google is only the API provider.", color = NexaMuted, fontSize = 12.sp)

            NexaField(
                value = key,
                onValueChange = { key = it; keyPill = "" },
                placeholder = "Paste your Google AI Studio API key",
                modifier = Modifier.fillMaxWidth(),
                visual = if (showKey) {
                    androidx.compose.ui.text.input.VisualTransformation.None
                } else {
                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                }
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Remember API key", color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Switch(checked = rememberKey, onCheckedChange = { rememberKey = it })
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Back up key to my account", color = NexaText, fontSize = 12.sp)
                    Text("Account backup is not connected yet. Keep this off to store the key only on this device.", color = NexaMuted, fontSize = 10.sp)
                }
                Switch(checked = backupKey, onCheckedChange = { backupKey = false; NexaPrefs.backUpKeyToAccount = false }, enabled = false)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                /* The save is explicit: trim, persist to the same store every AI path reads, confirm. */
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFFA855F7))
                        .clickable {
                            val clean = key.trim()
                            if (clean.isEmpty()) {
                                keyPill = "Enter a key first"
                            } else {
                                key = clean
                                if (rememberKey) {
                                    NexaPrefs.sessionKey = ""
                                    NexaPrefs.geminiKey = clean
                                } else {
                                    NexaPrefs.clearKey()
                                    NexaPrefs.sessionKey = clean
                                }
                                keyPill = "API key saved ✓ (${clean.take(4)}...${clean.takeLast(4)})"
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text("Save Key", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Choice(if (showKey) "Hide" else "Show", false) { showKey = !showKey }
                Choice("Clear key", false) {
                    key = ""
                    keyPill = ""
                    NexaPrefs.clearKey()
                }
            }
            if (keyPill.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                val okPill = keyPill.startsWith("API key saved")
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (okPill) NexaGreen.copy(alpha = 0.16f) else NexaAmber.copy(alpha = 0.16f))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text(
                        keyPill,
                        color = if (okPill) NexaGreen else NexaAmber,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Label("Local AI — Ollama")
            Text(
                "Connect NEXA to an Ollama server you control. This Android app is a client; Ollama must already be running on your computer or supported host. Use an HTTPS endpoint for remote hosts.",
                color = NexaMuted, fontSize = 12.sp
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Use Ollama for chat (no cloud fallback)", color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Switch(checked = ollamaEnabled, onCheckedChange = {
                    ollamaEnabled = it
                    NexaPrefs.ollamaEnabled = it
                    ollamaPill = if (it) "Ollama selected. Cloud fallback is disabled." else "Ollama disabled."
                })
            }
            Spacer(Modifier.height(8.dp))
            Label("Ollama server URL")
            NexaField(
                value = ollamaUrl,
                onValueChange = { ollamaUrl = it; ollamaPill = "" },
                placeholder = "https://your-private-ollama-host",
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Label("Model name")
            NexaField(
                value = ollamaModel,
                onValueChange = { ollamaModel = it; ollamaPill = "" },
                placeholder = "qwen2.5:3b",
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier.clip(RoundedCornerShape(14.dp))
                        .background(NexaGreen)
                        .clickable {
                            val url = ollamaUrl.trim().trimEnd('/')
                            val model = ollamaModel.trim()
                            if (url.isBlank() || model.isBlank()) {
                                ollamaPill = "Enter both server URL and model name."
                            } else if (!url.startsWith("https://") &&
                                !url.startsWith("http://127.0.0.1") &&
                                !url.startsWith("http://localhost")
                            ) {
                                ollamaPill = "Remote Ollama hosts must use HTTPS."
                            } else {
                                NexaPrefs.ollamaBaseUrl = url
                                NexaPrefs.ollamaModel = model
                                ollamaPill = "Ollama settings saved."
                            }
                        }.padding(horizontal = 16.dp, vertical = 10.dp)
                ) { Text("Save Ollama", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                Choice("Check models", false) {
                    scope.launch {
                        val models = withContext(Dispatchers.IO) { NexaOllamaClient.listModels() }
                        ollamaPill = if (models == null) "Could not reach Ollama. Check URL and server availability."
                        else if (models.isEmpty()) "Ollama is reachable, but no models are installed."
                        else "Available: " + models.joinToString { it.name }
                    }
                }
            }
            if (ollamaPill.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(ollamaPill, color = NexaMuted, fontSize = 12.sp)
            }

            Spacer(Modifier.height(14.dp))
            Label("Memory")
            Text("Always remembered", color = NexaMuted, fontSize = 11.sp)
            Text(
                "Write anything you want NEXA to always remember about you",
                color = NexaMuted,
                fontSize = 11.sp
            )
            NexaField(
                value = memory,
                onValueChange = { memory = it; NexaPrefs.memoryText = it },
                placeholder = "I live in Guwahati and I prefer Hindi replies",
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                minHeight = 90
            )
            Spacer(Modifier.height(6.dp))
            Text("Backed up to this device · Account backup is not connected", color = NexaMuted, fontSize = 10.sp)

            Spacer(Modifier.height(14.dp))
            Label("Remote config (optional)")
            NexaField(
                value = remoteUrl,
                onValueChange = { remoteUrl = it },
                placeholder = "https://.../nexa-config.json",
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Choice("Save & fetch", false) {
                    NexaPrefs.remoteConfigUrl = remoteUrl
                    remotePill = "Fetching..."
                    scope.launch {
                        remotePill = withContext(Dispatchers.IO) { NexaRemoteConfig.refresh(remoteUrl) }
                    }
                }
                if (remotePill.isNotBlank()) {
                    Text(remotePill, color = NexaMuted, fontSize = 11.sp)
                }
            }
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
            NexaField(
                value = newReminder,
                onValueChange = { newReminder = it },
                placeholder = "Add a reminder",
                modifier = Modifier.fillMaxWidth()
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
            NexaField(
                value = newRoutine,
                onValueChange = { newRoutine = it },
                placeholder = "e.g. open youtube and play music",
                modifier = Modifier.fillMaxWidth(),
                singleLine = false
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
                "Created by Prasanta • PKD Developer",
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
    if (showReport) {
        AlertDialog(
            onDismissRequest = { showReport = false },
            title = { Text("Report", color = NexaText) },
            text = {
                Column {
                    Text("Tell us what went wrong", color = NexaMuted, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Title", color = NexaText, modifier = Modifier.weight(1f))
                        Text("${reportTitle.length}/100", color = NexaMuted, fontSize = 11.sp)
                    }
                    NexaField(reportTitle, { reportTitle = it.take(100) }, "Where is the problem?", modifier = Modifier.fillMaxWidth())
                    Text("3 to 100 characters", color = NexaMuted, fontSize = 10.sp)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Description", color = NexaText, modifier = Modifier.weight(1f))
                        Text("${reportDescription.length}/2000", color = NexaMuted, fontSize = 11.sp)
                    }
                    NexaField(reportDescription, { reportDescription = it.take(2000) }, "Describe in detail how the problem happened", modifier = Modifier.fillMaxWidth(), singleLine = false, minHeight = 110)
                    Text("10 to 2000 characters", color = NexaMuted, fontSize = 10.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (reportTitle.trim().length < 3 || reportDescription.trim().length < 10) {
                        NexaBus.setStatus("Report title needs 3 characters and description needs 10 characters.")
                    } else {
                        val report = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "NEXA: " + reportTitle.trim())
                            putExtra(Intent.EXTRA_TEXT, "Title: ${reportTitle.trim()}\nDescription: ${reportDescription.trim()}\nApp: 1.0.10\nDevice: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
                        }
                        val chooser = Intent.createChooser(report, "Send NEXA report")
                        val launched = runCatching { context.startActivity(chooser) }
                        if (launched.isSuccess) {
                            reportTitle = ""; reportDescription = ""; showReport = false
                        } else {
                            NexaBus.setStatus("Could not open the report share sheet. Please try again.")
                        }
                    }
                }) { Text("Submit", color = Color(0xFF22D3EE)) }
            },
            dismissButton = { TextButton(onClick = { showReport = false }) { Text("Cancel", color = NexaText) } },
            containerColor = Color(0xFF151B20)
        )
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

/* ------------------------------------------------------------------ memory & learning */

@Composable
internal fun MemoryLearningScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val memory = remember(context) { NexaMemory.get(context) }
    var learningEnabled by remember { mutableStateOf(NexaPrefs.continuousLearningEnabled) }
    var preferences by remember { mutableStateOf(memory.learnedPreferences()) }
    var notes by remember { mutableStateOf(memory.researchNotes()) }
    var editingKey by remember { mutableStateOf<String?>(null) }
    var editingValue by remember { mutableStateOf("") }
    var researchTitle by remember { mutableStateOf("") }
    var researchBody by remember { mutableStateOf("") }
    var researchUrl by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var confirmClearLearned by remember { mutableStateOf(false) }

    fun refresh() {
        preferences = memory.learnedPreferences()
        notes = memory.researchNotes()
    }

    Box(
        Modifier.fillMaxSize().background(NexaBackground.copy(alpha = 0.98f))
            .systemBarsPadding().padding(18.dp)
    ) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SheetHeader("Memory & Learning", Color(0xFFA855F7), onClose)
            Spacer(Modifier.height(10.dp))
            Text("NEXA learns your durable preferences on this device. This does not retrain or update the APK.", color = NexaMuted, fontSize = 12.sp)
            SwitchRow(
                "Continuous preference learning",
                "Pause new preference extraction without deleting existing memory.",
                learningEnabled, Color(0xFF22D3EE)
            ) {
                learningEnabled = it
                NexaPrefs.continuousLearningEnabled = it
                message = if (it) "Learning resumed." else "Learning paused. Existing memory is kept."
            }
            if (message.isNotBlank()) Text(message, color = NexaGreen, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            Text("Learned preferences", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            if (preferences.isEmpty()) Text("No explicit preferences learned yet.", color = NexaMuted, fontSize = 12.sp)
            preferences.forEach { (key, value) ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Color(0xFF20272B)).padding(10.dp)) {
                    if (editingKey == key) {
                        NexaField(value = editingValue, onValueChange = { editingValue = it },
                            placeholder = "Correct this preference", modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Choice("Save correction", false) {
                                if (memory.updateLearnedPreference(key, editingValue)) message = "Preference corrected."
                                editingKey = null
                                refresh()
                            }
                            Choice("Cancel", false) { editingKey = null }
                        }
                    } else {
                        Text(value, color = NexaText, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Choice("Correct", false) { editingKey = key; editingValue = value }
                            Choice("Forget", false) {
                                memory.deleteLearnedPreference(key)
                                refresh()
                                message = "Preference forgotten."
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("Research knowledge (save only when you ask NEXA to remember it)", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            NexaField(value = researchTitle, onValueChange = { researchTitle = it }, placeholder = "Research title", modifier = Modifier.fillMaxWidth())
            NexaField(value = researchBody, onValueChange = { researchBody = it }, placeholder = "Short researched finding", modifier = Modifier.fillMaxWidth(), singleLine = false, minHeight = 72)
            NexaField(value = researchUrl, onValueChange = { researchUrl = it }, placeholder = "HTTPS source URL", modifier = Modifier.fillMaxWidth())
            Choice("Save source-attributed note", false) {
                val saved = memory.rememberResearch(researchTitle, researchBody, researchUrl)
                message = if (saved) "Research note saved locally." else "Could not save. Add a title, finding and HTTPS source."
                if (saved) { researchTitle = ""; researchBody = ""; researchUrl = ""; refresh() }
            }
            notes.forEach { (id, title, details) ->
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Color(0xFF20272B)).padding(10.dp)) {
                    Text(title, color = NexaText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    Text(details, color = NexaMuted, fontSize = 11.sp)
                    Choice("Forget note", false) { memory.deleteResearchNote(id); refresh() }
                }
            }
            Spacer(Modifier.height(14.dp))
            Choice("Export learned memory", false) {
                val exportText = buildString {
                    appendLine("NEXA Memory Export")
                    appendLine("Only learned preferences and owner-approved research notes are included.")
                    appendLine("Conversation transcripts, contacts, credentials and device activity are not included.")
                    appendLine()
                    appendLine("LEARNED PREFERENCES")
                    if (preferences.isEmpty()) appendLine("(none)")
                    preferences.forEach { (key, value) -> appendLine("- $key: $value") }
                    appendLine()
                    appendLine("OWNER-APPROVED RESEARCH NOTES")
                    if (notes.isEmpty()) appendLine("(none)")
                    notes.forEach { (_, title, details) ->
                        appendLine("- $title: $details")
                    }
                }
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "NEXA Memory Export")
                    putExtra(Intent.EXTRA_TEXT, exportText)
                }
                context.startActivity(Intent.createChooser(share, "Export NEXA memory"))
            }
            Choice("Clear learned memory", false) { confirmClearLearned = true }
            Choice("Refresh memory", false) { refresh() }
            Spacer(Modifier.height(24.dp))
        }
        if (confirmClearLearned) {
            AlertDialog(
                onDismissRequest = { confirmClearLearned = false },
                title = { Text("Clear learned memory?") },
                text = { Text("This permanently deletes learned preferences and saved research notes on this device. Chat history, saved facts and contact aliases are kept.") },
                confirmButton = {
                    TextButton(onClick = {
                        memory.clearLearnedMemory()
                        confirmClearLearned = false
                        refresh()
                        message = "Learned preferences and research notes cleared."
                    }) { Text("Clear learned memory") }
                },
                dismissButton = {
                    TextButton(onClick = { confirmClearLearned = false }) { Text("Cancel") }
                }
            )
        }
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

    LaunchedEffect(refresh) {
        if (checking) return@LaunchedEffect
        checking = true
        keyState = "Verifying live connection..."
        /* v1.0.7 hung here forever: the flag was set before a cancellable suspend call and never
           cleared when the effect restarted (tick changes while the sheet is open), so every
           later run returned early and the amber "Verifying..." line never resolved. The flag is
           now released in finally and the whole check is capped, so the row always reaches a
           terminal state. */
        try {
            val verdict = withTimeout(12_000L) {
                withContext(Dispatchers.IO) { ai.nexa.personal.ai.NexaAiClient.diagnose(context) }
            }
            keyOk = verdict.startsWith("Connected")
            keyState = if (keyOk) "Connected \u2713" else verdict
        } catch (t: kotlinx.coroutines.TimeoutCancellationException) {
            keyOk = false
            keyState = "Timeout: Gemini connection check took too long"
        } catch (t: kotlinx.coroutines.CancellationException) {
            throw t
        } catch (t: Exception) {
            keyOk = false
            keyState = (t::class.simpleName ?: "Error") + ": " + (t.message ?: "no detail")
        } finally {
            checking = false
        }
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
                val ok = NexaPerms.allowed(context, item.id)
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

/**
 * One real download button: shows 0..100 while the Vosk archive streams, then starts the wake
 * service itself. It is hidden once the model is on disk.
 */
@Composable
internal fun WakeModelDownload(context: Context) {
    var progress by remember { mutableStateOf(if (NexaWakeModel.ready(context)) 100 else -1) }
    var failed by remember { mutableStateOf(false) }
    if (progress >= 100) return
    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFFA855F7).copy(alpha = 0.18f))
                .border(1.dp, Color(0xFFA855F7).copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                .clickable(enabled = progress < 0) {
                    failed = false
                    progress = 0
                    NexaWakeModel.download(
                        context,
                        onProgress = { progress = it },
                        onDone = { ok ->
                            if (ok) {
                                progress = 100
                                NexaPrefs.wakeModelReady = true
                                NexaWakeService.start(context)
                            } else {
                                progress = -1
                                failed = true
                            }
                        }
                    )
                }
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = when {
                    failed -> "Download failed - tap to retry"
                    progress < 0 -> "Download Hey NEXA model"
                    progress >= 100 -> "Model ready"
                    else -> "Downloading $progress%"
                },
                color = NexaText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
        if (progress in 0..99) {
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = 0.12f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress / 100f)
                        .height(6.dp)
                        .background(Color(0xFFA855F7))
                )
            }
        }
    }
}


/** Launch only explicit, user-initiated Android intents. */
private data class NexaQuickTool(val title: String, val detail: String, val intent: () -> Intent)

private fun launchNexaTool(context: Context, intent: Intent): String {
    return try {
        if (intent.resolveActivity(context.packageManager) == null) "No compatible app is installed for this action."
        else {
            context.startActivity(Intent.createChooser(intent, "Continue with"))
            "Opened. Review and confirm in the selected app."
        }
    } catch (t: Throwable) {
        "Could not open this tool: " + (t.message ?: "device restriction")
    }
}

@Composable
private fun NexaQuickTools(context: Context, onStatus: (String) -> Unit) {
    val tools = listOf(
        NexaQuickTool("Email", "Compose an email in your mail app", { Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")) }),
        NexaQuickTool("Calendar", "Create an event in your calendar", { Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI) }),
        NexaQuickTool("Camera", "Open the device camera", { Intent(MediaStore.ACTION_IMAGE_CAPTURE) }),
        NexaQuickTool("Maps & Navigation", "Search a place or route", { Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")) }),
        NexaQuickTool("Web Search", "Search the web in your browser", { Intent(Intent.ACTION_WEB_SEARCH).putExtra("query", "") }),
        NexaQuickTool("SMS Draft", "Open a message draft; you send it", { Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")) }),
        NexaQuickTool("Phone Dialler", "Open dialler; you place the call", { Intent(Intent.ACTION_DIAL) }),
        NexaQuickTool("Set Alarm", "Create an alarm in the clock app", { Intent(AlarmClock.ACTION_SET_ALARM) }),
        NexaQuickTool("Timer", "Create a timer in the clock app", { Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, 60) }),
        NexaQuickTool("Device Settings", "Open Android system settings", { Intent(android.provider.Settings.ACTION_SETTINGS) }),
        NexaQuickTool("Share", "Choose an app to share text or a link", { Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Shared from NEXA") }),
        NexaQuickTool("Choose File", "Pick a document from device storage", { Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*") }),
        NexaQuickTool("Contacts", "Open contacts to find or review a person", { Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people/")) }),
        NexaQuickTool("Photo Gallery", "Choose a photo from your gallery", { Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI) }),
        NexaQuickTool("Voice Recorder", "Open a compatible audio recorder", { Intent(MediaStore.Audio.Media.RECORD_SOUND_ACTION) }),
        NexaQuickTool("Browser", "Open your default browser", { Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com")) }),
        NexaQuickTool("Location", "Open maps at your current location", { Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?z=16")) }),
        NexaQuickTool("Wi-Fi Settings", "Manage Wi-Fi in Android settings", { Intent(android.provider.Settings.ACTION_WIFI_SETTINGS) }),
        NexaQuickTool("Bluetooth Settings", "Manage Bluetooth in Android settings", { Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS) }),
        NexaQuickTool("App Settings", "Review NEXA permissions and storage", { Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)) }),
        NexaQuickTool("Display Settings", "Adjust display and brightness settings", { Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS) }),
        NexaQuickTool("Video Camera", "Record a video in your camera app", { Intent(MediaStore.ACTION_VIDEO_CAPTURE) }),
        NexaQuickTool("Calendar Agenda", "View your calendar events", { Intent(Intent.ACTION_VIEW).setData(CalendarContract.Events.CONTENT_URI) }),
        NexaQuickTool("Email Inbox", "Open an installed email app", { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL) }),
        NexaQuickTool("Music Player", "Open a music player app", { Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC) }),
        NexaQuickTool("Voice Assistant", "Open the device voice-assist surface", { Intent(Intent.ACTION_ASSIST) }),
        NexaQuickTool("Translate", "Open an online translation page", { Intent(Intent.ACTION_VIEW, Uri.parse("https://translate.google.com")) }),
        NexaQuickTool("Notification Settings", "Manage app notification access", { Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName) }),
        NexaQuickTool("Accessibility Settings", "Manage installed accessibility services", { Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS) }),
        NexaQuickTool("Battery Saver", "Open battery and power settings", { Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS) }),
        NexaQuickTool("Date & Time", "Manage date, time and time zone", { Intent(android.provider.Settings.ACTION_DATE_SETTINGS) }),
        NexaQuickTool("Sound Settings", "Adjust ringtone and audio settings", { Intent(android.provider.Settings.ACTION_SOUND_SETTINGS) }),
        NexaQuickTool("Create PDF", "Choose a location to create or save a PDF", { Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/pdf").putExtra(Intent.EXTRA_TITLE, "NEXA-document.pdf") }),
        NexaQuickTool("Pick Image", "Select an image for a supported action", { Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*") }),
        NexaQuickTool("Manage Apps", "Review installed apps and app permissions", { Intent(android.provider.Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS) }),
        NexaQuickTool("Airplane Mode", "Open wireless and network settings", { Intent(android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS) }),
        NexaQuickTool("Mobile Data", "Open mobile network and data settings", { Intent(android.provider.Settings.ACTION_DATA_ROAMING_SETTINGS) }),
        NexaQuickTool("Hotspot & Tethering", "Manage portable hotspot and tethering", { Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS) }),
        NexaQuickTool("Location Services", "Manage location access and accuracy", { Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS) }),
        NexaQuickTool("NFC Settings", "Manage NFC and contactless settings", { Intent(android.provider.Settings.ACTION_NFC_SETTINGS) }),
        NexaQuickTool("Storage Manager", "Review storage usage and free space", { Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS) }),
        NexaQuickTool("Privacy Dashboard", "Review recent permission access", { Intent(android.provider.Settings.ACTION_PRIVACY_SETTINGS) }),
        NexaQuickTool("Security Settings", "Review device security controls", { Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS) }),
        NexaQuickTool("Cast & Screen Share", "Open casting and connected display settings", { Intent(android.provider.Settings.ACTION_CAST_SETTINGS) }),
        NexaQuickTool("Keyboard & Input", "Manage keyboards and input methods", { Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS) }),
        NexaQuickTool("Language & Region", "Manage device language and regional settings", { Intent(android.provider.Settings.ACTION_LOCALE_SETTINGS) }),
        NexaQuickTool("Default Apps", "Choose default phone, browser and assistant apps", { Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS) }),
        NexaQuickTool("VPN Settings", "Manage VPN connections", { Intent(android.provider.Settings.ACTION_VPN_SETTINGS) }),
        NexaQuickTool("Print Services", "Manage print services and jobs", { Intent(android.provider.Settings.ACTION_PRINT_SETTINGS) })
    )
    Column {
        Text("Everyday tools", color = NexaText, fontWeight = FontWeight.SemiBold)
        Text("49 native Android actions · open in Android settings or installed apps; confirm changes on device.", color = NexaMuted, fontSize = 11.sp)
        Spacer(Modifier.height(8.dp))
        tools.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { tool ->
                    Column(
                        Modifier.weight(1f).padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.055f))
                            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(14.dp))
                            .clickable { onStatus(launchNexaTool(context, tool.intent())) }
                            .padding(11.dp)
                    ) {
                        Text(tool.title, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Text(tool.detail, color = NexaMuted, fontSize = 10.sp)
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** NEXA automations: native offline controls plus explicitly-confirmed external actions. */
@Composable
internal fun NexaAutomationsPanel(onClose: () -> Unit) {
    val context = LocalContext.current
    var routineName by remember { mutableStateOf("") }
    var routineSteps by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var routines by remember { mutableStateOf(NexaPrefs.routineList) }
    SheetScrim(onClose = onClose) {
        GlassCard(modifier = Modifier.fillMaxWidth(0.94f)) {
            Column(Modifier.heightIn(max = 680.dp).verticalScroll(rememberScrollState())) {
                SheetHeader("NEXA Automations", Color(0xFF22D3EE), onClose)
                Spacer(Modifier.height(8.dp))
                Text("Say “Hey NEXA” and give a command. English, Hindi and Hinglish are supported by the offline command router.", color = NexaMuted, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                Text("On this phone · Local", color = Color(0xFF22D3EE), fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                val localActions = listOf(
                    "Volume" to "“Volume 30 percent kar do” · “volume badhao” · “phone mute karo”",
                    "Flashlight" to "“Flashlight on karo” · “torch band karo”",
                    "Open apps" to "“YouTube kholo” · “open Calendar”",
                    "Time, date, battery" to "“Kitne baje hain?” · “aaj ki date” · “battery kitni hai”",
                    "Timers and alarms" to "“5 minute ka timer” · “subah 6:30 ka alarm”"
                )
                localActions.forEach { (title, description) ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
                        Text(title, color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        Text(description, color = NexaMuted, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Spacer(Modifier.height(12.dp))
                NexaQuickTools(context) { status = it }
                Spacer(Modifier.height(14.dp))
                Text("Smart routine templates", color = NexaText, fontWeight = FontWeight.SemiBold)
                Text("Add a ready-made routine, then review its steps before running. Actions stay on-device and unsupported steps are reported.", color = NexaMuted, fontSize = 11.sp)
                val smartTemplates = listOf(
                    "Good Morning" to listOf("What time is it?", "What is today's date?", "How much battery is left?", "Open Calendar"),
                    "Focus Time" to listOf("Mute phone", "Volume 20 percent", "Open Calendar"),
                    "Study Session" to listOf("Volume 30 percent", "Set a 25 minute timer", "Open YouTube"),
                    "Meeting Prep" to listOf("What time is it?", "Open Calendar", "Open Gmail"),
                    "Travel Prep" to listOf("How much battery is left?", "Open Maps", "Open Weather"),
                    "Quick Capture" to listOf("Open Camera", "Open Voice Recorder"),
                    "Wind Down" to listOf("Volume 10 percent", "Set a 10 minute timer"),
                    "Wake Up" to listOf("What time is it?", "Open Calendar", "Volume 40 percent"),
                    "Battery Check" to listOf("How much battery is left?", "Open Battery Settings"),
                    "Communication" to listOf("Open Gmail", "Open Messages", "Open Contacts"),
                    "Research Mode" to listOf("Open Browser", "Open Calendar", "Open Notes"),
                    "Document Mode" to listOf("Choose File", "Create PDF", "Open Gmail")
                )
                smartTemplates.forEach { (templateName, steps) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.045f))
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(templateName, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(steps.joinToString(" · "), color = NexaMuted, fontSize = 10.sp, maxLines = 2)
                        }
                        Text("Add", color = Color(0xFF22D3EE), modifier = Modifier.clickable {
                            val encoded = steps.joinToString(";;")
                            NexaPrefs.routineList = (NexaPrefs.routineList.filterNot { it.substringBefore('|').equals(templateName, true) } + "$templateName|$encoded").takeLast(30)
                            routines = NexaPrefs.routineList
                            status = "$templateName template added. Review steps before running."
                        }.padding(8.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Routines", color = NexaText, fontWeight = FontWeight.SemiBold)
                Text("Create a routine with a name and simple phone actions. Say “run good night” to execute it.", color = NexaMuted, fontSize = 12.sp)
                OutlinedTextField(value = routineName, onValueChange = { routineName = it }, label = { Text("Routine name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = routineSteps, onValueChange = { routineSteps = it }, label = { Text("Steps, separated by commas") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFF22D3EE).copy(alpha = 0.15f)).clickable {
                    val name = routineName.trim()
                    val steps = routineSteps.split(",").map { it.trim() }.filter { it.isNotBlank() }.take(10)
                    if (name.isBlank() || steps.isEmpty()) status = "Enter a routine name and at least one step."
                    else {
                        NexaPrefs.routineList = (NexaPrefs.routineList.filterNot { it.substringBefore('|').equals(name, true) } + "${name}|${steps.joinToString(";;")}").takeLast(30)
                        routines = NexaPrefs.routineList
                        routineName = ""; routineSteps = ""; status = "Routine saved."
                    }
                }.padding(12.dp), contentAlignment = Alignment.Center) {
                    Text("Save routine", color = NexaText, fontWeight = FontWeight.SemiBold)
                }
                if (routines.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    routines.forEach { saved ->
                        val name = saved.substringBefore('|')
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = NexaText, modifier = Modifier.weight(1f))
                            Text("Run", color = Color(0xFF22D3EE), modifier = Modifier.clickable {
                                val steps = saved.substringAfter('|', "").split(";;").filter { it.isNotBlank() }
                                status = steps.mapNotNull { ai.nexa.personal.ai.NexaAutomation.route(context, it) }.joinToString(". ").ifBlank { "No supported action in this routine." }
                            })
                            Spacer(Modifier.width(14.dp))
                            Text("Delete", color = NexaAmber, modifier = Modifier.clickable {
                                NexaPrefs.routineList = NexaPrefs.routineList.filterNot { it == saved }
                                routines = NexaPrefs.routineList
                                status = "Routine deleted."
                            })
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Spacer(Modifier.height(16.dp))
                Text("Local Brain · On this phone", color = Color(0xFF22D3EE), fontWeight = FontWeight.SemiBold)
                Text("Import a GGUF model. NEXA stores it privately and runs it with embedded llama.cpp; no Ollama server is required.", color = NexaMuted, fontSize = 12.sp)
                NexaLocalModelManagerPanel()
                Spacer(Modifier.height(12.dp))
                Text("Tasks with your OK", color = NexaText, fontWeight = FontWeight.SemiBold)
                Text("WhatsApp messages open a draft; calls open the dialler; ticket searches open a browser. NEXA never sends, calls or pays without your confirmation.", color = NexaMuted, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Text("With Gemini / online AI", color = NexaText, fontWeight = FontWeight.SemiBold)
                Text("Songs, screen questions, research and reminders can use connected services. Internet and configured provider access may be required.", color = NexaMuted, fontSize = 12.sp)
                if (status.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(status, color = NexaGreen, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun NexaLocalModelManagerPanel() {
    val context = LocalContext.current
    var models by remember { mutableStateOf(NexaLocalModelStore.list(context)) }
    var selected by remember { mutableStateOf(NexaLocalModelRuntimeManager.selectedPath(context)) }
    var enabled by remember { mutableStateOf(NexaLocalModelRuntimeManager.isEnabled(context)) }
    var status by remember { mutableStateOf("") }
    var importing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !importing) {
            importing = true
            status = "Importing model in background…"
            scope.launch {
                runCatching { withContext(Dispatchers.IO) { NexaLocalModelStore.import(context, uri) } }
                    .onSuccess { model ->
                        models = NexaLocalModelStore.list(context)
                        selected = model.file.absolutePath
                        NexaLocalModelRuntimeManager.setSelectedPath(context, selected)
                        NexaLocalModelRuntimeManager.setEnabled(context, false)
                        enabled = false
                        status = "Imported and SHA-256 checked: " + model.file.name
                    }
                    .onFailure { status = it.message ?: "Model import failed." }
                importing = false
            }
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF22D3EE).copy(alpha = 0.15f)).clickable(enabled = !importing) {
            picker.launch(arrayOf("application/octet-stream", "application/x-gguf", "*/*"))
        }.padding(12.dp), contentAlignment = Alignment.Center) {
            Text(if (importing) "Importing model…" else "Import GGUF model", color = NexaText, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        if (models.isEmpty()) Text("No local models imported yet.", color = NexaMuted, fontSize = 12.sp)
        models.forEach { model ->
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(model.file.name, color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text(if (selected == model.file.absolutePath) "Selected" else "Use", color = Color(0xFF22D3EE), modifier = Modifier.clickable {
                        selected = model.file.absolutePath
                        NexaLocalModelRuntimeManager.setSelectedPath(context, selected)
                        NexaLocalModelRuntimeManager.setEnabled(context, false)
                        enabled = false
                        status = "Model selected. Enable Local Brain to use it."
                    })
                    Spacer(Modifier.width(12.dp))
                    Text("Delete", color = NexaAmber, modifier = Modifier.clickable {
                        if (NexaLocalModelStore.delete(model, context)) {
                            models = NexaLocalModelStore.list(context)
                            selected = NexaLocalModelRuntimeManager.selectedPath(context)
                            enabled = NexaLocalModelRuntimeManager.isEnabled(context)
                            status = "Model deleted from NEXA storage."
                        } else status = "Could not delete model."
                    })
                }
                Text((model.sizeBytes / (1024L * 1024L)).toString() + " MB · SHA-256 " + model.sha256.take(16) + "…", color = NexaMuted, fontSize = 10.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Use embedded Local Brain", color = NexaText, fontSize = 13.sp)
                Text("No silent cloud fallback when enabled.", color = NexaMuted, fontSize = 10.sp)
            }
            Switch(checked = enabled, onCheckedChange = { value ->
                if (value && selected.isBlank()) {
                    status = "Import and select a GGUF model first."
                } else {
                    enabled = value
                    NexaLocalModelRuntimeManager.setEnabled(context, value)
                    status = if (value) "Local Brain selected. First response may take time." else "Local Brain disabled."
                }
            })
        }
        if (status.isNotBlank()) Text(status, color = NexaGreen, fontSize = 11.sp)
    }
}


/* HTML reference: dedicated Permissions screen */
@Composable
internal fun NexaPermissionsScreen(onClose: () -> Unit, onRefresh: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().background(Color(0xFF07070D)).systemBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
        SheetHeader("Permissions", Color(0xFF22D3EE), onClose)
        Spacer(Modifier.height(12.dp))
        Text("Allow what NEXA needs", color = NexaText, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
        Text("Permission checkup", color = NexaMuted, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        val items = NexaPerms.items()
        val allowed = items.count { NexaPerms.allowed(context, it.id) }
        Text("$allowed/${items.size} allowed", color = Color(0xFF22D3EE), fontSize = 12.sp)
        items.forEach { item ->
            val ok = NexaPerms.allowed(context, item.id)
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF171B22)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.label, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Text(if (ok) "Allowed by Android" else "Not enabled in Android settings", color = NexaMuted, fontSize = 10.sp)
                }
                if (ok) Text("✓", color = NexaGreen, fontSize = 14.sp)
                else Text("Allow", color = Color(0xFF22D3EE), fontSize = 12.sp, modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { NexaPerms.fix(context, item.id); onRefresh() }.padding(8.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        Text("Android controls these permissions. NEXA cannot grant them silently; return here after changing a setting to refresh its status.", color = NexaMuted, fontSize = 11.sp)
        Choice("Refresh checkup", false) { onRefresh() }
    }
}

/* HTML reference: dedicated Settings screen */
@Composable
internal fun NexaOwnerSettingsScreen(onClose: () -> Unit, onOpenProfile: () -> Unit, tick: Int) {
    val context = LocalContext.current
    var heard by remember(tick) { mutableStateOf(NexaPrefs.showWhatNexaHeard) }
    var autoClose by remember(tick) { mutableStateOf(NexaPrefs.bubbleAutoCloseMinutes) }
    val facts = remember(tick) { NexaMemory.get(context).factsBlock() }
    val reminders = remember(tick) { NexaPrefs.reminderList }
    val apiKeyPresent = NexaPrefs.geminiKey.isNotBlank()
    Column(Modifier.fillMaxSize().background(Color(0xFF07070D)).systemBarsPadding().verticalScroll(rememberScrollState()).padding(18.dp)) {
        SheetHeader("Settings", Color(0xFF22D3EE), onClose)
        Spacer(Modifier.height(12.dp))
        Text("Account, keys, memory and permissions", color = NexaMuted, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF171B22)).padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Account", color = NexaText, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text("Coming soon", color = NexaMuted, fontSize = 11.sp)
            }
            Spacer(Modifier.height(10.dp))
            Text("API Key", color = NexaText, fontWeight = FontWeight.SemiBold)
            Text(if (apiKeyPresent) "✓ Saved securely on this device" else "No API key saved", color = if (apiKeyPresent) NexaGreen else NexaAmber, fontSize = 11.sp)
            Spacer(Modifier.height(10.dp))
            Text("Memory & Profile", color = NexaText, fontWeight = FontWeight.SemiBold)
            Text("Saved in storage", color = NexaMuted, fontSize = 11.sp)
            Text("Saved first name: " + NexaPrefs.firstName, color = NexaMuted, fontSize = 11.sp)
            Text("Memory (first 40 chars): “" + NexaPrefs.memoryText.take(40) + "”", color = NexaMuted, fontSize = 11.sp)
            Text(if (NexaPrefs.memoryText.isBlank()) "Memory not added to system instruction yet" else "✓ Added to system instruction for voice session", color = if (NexaPrefs.memoryText.isBlank()) NexaAmber else NexaGreen, fontSize = 11.sp)
            Spacer(Modifier.height(8.dp))
            Choice("Open Profile & Memory", false) { onOpenProfile() }
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF171B22)).padding(14.dp)) {
            Text("🧠  Saved by NEXA", color = NexaText, fontWeight = FontWeight.SemiBold)
            Text(if (facts.isBlank()) "Nothing saved yet" else facts, color = NexaMuted, fontSize = 11.sp)
            Spacer(Modifier.height(10.dp))
            Text("🔔  Reminders", color = NexaText, fontWeight = FontWeight.SemiBold)
            Text(if (reminders.isEmpty()) "No reminders" else reminders.joinToString("\n"), color = NexaMuted, fontSize = 11.sp)
            Text("${reminders.size} upcoming reminder(s)", color = NexaMuted, fontSize = 10.sp)
        }
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF171B22)).padding(14.dp)) {
            SwitchRow("Show what NEXA heard", "Show recognized speech briefly under orb (RAM only)", heard, Color(0xFF22D3EE)) {
                heard = it
                NexaPrefs.showWhatNexaHeard = it
            }
            Spacer(Modifier.height(10.dp))
            Text("Bubble auto-close", color = NexaText, fontWeight = FontWeight.SemiBold)
            Text("Close Hey NEXA bubble after idle time", color = NexaMuted, fontSize = 11.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 1, 3, 10).forEach { minutes ->
                    Choice(if (minutes == 0) "Never" else "${minutes}m", autoClose == minutes) {
                        autoClose = minutes
                        NexaPrefs.bubbleAutoCloseMinutes = minutes
                        NexaBubble.refreshAutoClose()
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}


/* Compact owner-supplied Profile & Memory reference, reproduced with native Compose. */
@Composable
private fun loadNexaProfileBitmap(context: Context, photoUri: String): android.graphics.Bitmap? {
    if (photoUri.isBlank()) return null
    return runCatching {
        val uri = Uri.parse(photoUri)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
            var sample = 1
            while (bounds.outWidth / sample > 768 || bounds.outHeight / sample > 768) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        }
    }.getOrNull()
}

internal fun NexaReferenceProfileScreen(
    onClose: () -> Unit,
    onPermissions: () -> Unit,
    onSelfTest: () -> Unit,
    onSettings: () -> Unit,
    onMemoryLearning: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var first by remember { mutableStateOf(NexaPrefs.firstName.ifBlank { NexaPrefs.userName }) }
    var last by remember { mutableStateOf(NexaPrefs.lastName) }
    var photoUri by remember { mutableStateOf(NexaPrefs.profilePhotoUri) }
    var voice by remember { mutableStateOf(NexaPrefs.voicePreset.ifBlank { "female_classic" }) }
    var apiKey by remember { mutableStateOf(NexaPrefs.geminiKey) }
    var showKey by remember { mutableStateOf(false) }
    var memory by remember { mutableStateOf(NexaPrefs.memoryText) }
    var previewStatus by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var reportOpen by remember { mutableStateOf(false) }
    var reportTitle by remember { mutableStateOf("") }
    var reportDescription by remember { mutableStateOf("") }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val savedUri = withContext(Dispatchers.IO) {
                runCatching {
                    val target = File(context.filesDir, "nexa_profile_photo.jpg")
                    val temporary = File(context.filesDir, "nexa_profile_photo.tmp")
                    temporary.delete()
                    try {
                        val input = context.contentResolver.openInputStream(uri)
                            ?: error("The selected photo could not be opened")
                        input.use { source ->
                            temporary.outputStream().use { output ->
                                val buffer = ByteArray(16 * 1024)
                                var total = 0L
                                while (true) {
                                    val count = source.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    require(total <= 12L * 1024L * 1024L) { "Photo must be 12 MB or smaller" }
                                    output.write(buffer, 0, count)
                                }
                                output.flush()
                            }
                        }
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(temporary.absolutePath, bounds)
                        require(bounds.outWidth > 0 && bounds.outHeight > 0 && bounds.outMimeType?.startsWith("image/") == true) {
                            "The selected file is not a supported image"
                        }
                        // Replace an existing photo atomically so a second selection cannot
                        // fail on providers/filesystems where File.renameTo won't overwrite.
                        try {
                            java.nio.file.Files.move(
                                temporary.toPath(),
                                target.toPath(),
                                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING
                            )
                        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                            java.nio.file.Files.move(
                                temporary.toPath(),
                                target.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING
                            )
                        }
                        Uri.fromFile(target).toString()
                    } catch (error: Exception) {
                        temporary.delete()
                        throw error
                    }
                }.getOrNull()
            }
            if (savedUri != null) {
                photoUri = savedUri
                NexaPrefs.profilePhotoUri = savedUri
            } else {
                NexaBus.setStatus("Could not save that photo. Choose another image up to 12 MB.")
            }
        }
    }
    DisposableEffect(Unit) { onDispose { NexaGeminiTtsPreview.stop() } }
    var voiceGender by remember { mutableStateOf(if (voice.startsWith("male", true)) "Male" else "Female") }
    val voices = if (voiceGender == "Male") {
        listOf("Classic" to "male_classic", "Deep" to "male_deep", "Fun" to "male_fun")
    } else {
        listOf("Classic" to "female_classic", "Sweet" to "female_sweet", "Playful" to "female_playful", "Bold" to "female_bold")
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF04040A)).systemBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp)) {
        SheetHeader("Profile & Memory", Color(0xFF22D3EE), onClose)
        Spacer(Modifier.height(5.dp))
        Text("Saved securely on this device", color = NexaMuted, fontSize = 11.sp)
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(88.dp).clip(CircleShape).background(Color(0xFF182B36)).border(1.dp, Color(0xFF22D3EE).copy(alpha=.5f), CircleShape).clickable { photoPicker.launch(arrayOf("image/*")) }, contentAlignment = Alignment.Center) {
                val bitmap = remember(photoUri) { loadNexaProfileBitmap(context, photoUri) }
                if (bitmap != null) androidx.compose.foundation.Image(bitmap.asImageBitmap(), "Profile photo", Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
                else Text("＋", color = NexaText, fontSize = 28.sp)
            }
            Spacer(Modifier.height(7.dp))
            Text("Tap to choose profile photo", color = NexaMuted, fontSize = 11.sp, modifier = Modifier.clickable { photoPicker.launch(arrayOf("image/*")) })
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Column(Modifier.weight(1f)) { Label("First Name"); NexaField(first, { first=it.take(24) }, "First Name", modifier=Modifier.fillMaxWidth()) }
            Column(Modifier.weight(1f)) { Label("Last Name"); NexaField(last, { last=it.take(24) }, "Last Name", modifier=Modifier.fillMaxWidth()) }
        }
        Spacer(Modifier.height(14.dp))
        Label("Voice")
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.055f))
                .border(1.dp, Color.White.copy(alpha = 0.11f), RoundedCornerShape(16.dp))
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("Male", "Female").forEach { gender ->
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .background(if (voiceGender == gender) Color.White.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable {
                            voiceGender = gender
                            NexaPrefs.voiceGender = gender.lowercase()
                            val valid = if (gender == "Male") listOf("male_classic", "male_deep", "male_fun")
                                else listOf("female_classic", "female_sweet", "female_playful", "female_bold")
                            if (voice !in valid) {
                                voice = valid.first()
                                NexaPrefs.voicePreset = voice
                            }
                        }
                        .padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(gender, color = if (voiceGender == gender) NexaText else NexaMuted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            voices.forEach { (label, id) ->
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(13.dp))
                        .background(if (voice == id) Color(0xFF34D399).copy(alpha = 0.14f) else Color.White.copy(alpha = 0.055f))
                        .border(1.dp, if (voice == id) Color(0xFF34D399).copy(alpha = 0.55f) else Color.White.copy(alpha = 0.12f), RoundedCornerShape(13.dp))
                        .padding(vertical = 10.dp, horizontal = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(label, color = NexaText, fontSize = 11.sp, textAlign = TextAlign.Center)
                    Text(if (voice == id) "Selected" else "Select", color = if (voice == id) Color(0xFF6EE7B7) else NexaMuted, fontSize = 9.sp,
                        modifier = Modifier.clickable {
                            voice = id
                            NexaPrefs.voicePreset = id
                            NexaPrefs.voiceGender = voiceGender.lowercase()
                        }.padding(vertical = 4.dp))
                    Text("▶ Preview", color = Color(0xFF06B6D4), fontSize = 10.sp, modifier = Modifier.clickable {
                        voice = id
                        NexaPrefs.voicePreset = id
                        NexaPrefs.voiceGender = voiceGender.lowercase()
                        val selectedVoice = when(id) {
                            "male_classic" -> "Puck"; "male_deep" -> "Charon"; "male_fun" -> "Fenrir"
                            "female_classic" -> "Kore"; "female_sweet" -> "Aoede"; "female_playful" -> "Leda"; else -> "Zephyr"
                        }
                        if(apiKey.isBlank()) previewStatus = "API Key is required for voice preview."
                        else {
                            busy = true
                            previewStatus = "Generating $label preview…"
                            scope.launch {
                                previewStatus = withContext(Dispatchers.IO) {
                                    NexaGeminiTtsPreview.speak(apiKey.trim(), "Hello. I am NEXA, your personal assistant, created by PKD Developer.", selectedVoice)
                                }
                                busy = false
                            }
                        }
                    }.padding(top = 3.dp))
                }
            }
        }
        if(previewStatus.isNotBlank()) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(previewStatus, color=if(previewStatus.startsWith("Preview played")) NexaGreen else NexaMuted, fontSize=10.sp, modifier=Modifier.weight(1f))
                if (busy) Choice("Stop preview", false) {
                    NexaGeminiTtsPreview.stop()
                    busy = false
                    previewStatus = "Preview stopped."
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Label("API Key · Required")
        Row(verticalAlignment=Alignment.CenterVertically) {
            NexaField(apiKey, { apiKey=it }, "Paste Google AI Studio API key", modifier=Modifier.weight(1f), visual=if(showKey) androidx.compose.ui.text.input.VisualTransformation.None else androidx.compose.ui.text.input.PasswordVisualTransformation())
            Spacer(Modifier.width(6.dp))
            Choice(if(showKey) "Hide" else "Show", false) { showKey=!showKey }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Choice("Clear key", false) {
                apiKey = ""
                NexaPrefs.clearKey()
                NexaBus.setStatus("API key cleared from this device")
            }
        }
        Text("Get a free key at aistudio.google.com/apikey", color=Color(0xFF22D3EE), fontSize=11.sp, modifier=Modifier.clickable { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) } })
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Back up key to my account", color=NexaText, fontSize=12.sp)
                Text("Account backup is not connected yet. Your key stays on this device.", color=NexaMuted, fontSize=10.sp)
            }
            Text("Unavailable", color=NexaMuted, fontSize=10.sp)
        }
        Spacer(Modifier.height(12.dp))
        Label("Memory")
        Text("Always remembered", color=NexaMuted, fontSize=11.sp)
        NexaField(memory, { memory=it }, "Write anything you want NEXA to always remember", modifier=Modifier.fillMaxWidth(), singleLine=false, minHeight=95)
        Spacer(Modifier.height(6.dp))
        Text("Saved by NEXA", color=NexaText, fontSize=13.sp, fontWeight=FontWeight.SemiBold)
        var savedMemory by remember { mutableStateOf(NexaMemory.get(context).factsBlock()) }
        Text(if (savedMemory.isBlank()) "Nothing saved yet." else savedMemory, color=NexaMuted, fontSize=11.sp)
        Spacer(Modifier.height(8.dp))
        Text("Reminders", color=NexaText, fontSize=13.sp, fontWeight=FontWeight.SemiBold)
        var reminderItems by remember { mutableStateOf(NexaPrefs.reminderList) }
        Text(if (reminderItems.isEmpty()) "No upcoming reminders" else reminderItems.joinToString("\n"), color=NexaMuted, fontSize=11.sp)
        Choice("Refresh saved memory & reminders", false) {
            savedMemory = NexaMemory.get(context).factsBlock()
            reminderItems = NexaPrefs.reminderList
        }
        Spacer(Modifier.height(12.dp))
        Choice("Save", true) {
            NexaPrefs.firstName=first
            NexaPrefs.lastName=last
            NexaPrefs.userName=first
            NexaPrefs.voicePreset=voice
            NexaPrefs.voiceGender=if(voice.startsWith("male")) "male" else "female"
            NexaPrefs.memoryText=memory
            if(apiKey.isNotBlank()) NexaPrefs.geminiKey=apiKey.trim()
            NexaBus.setStatus("Profile & Memory saved on this device")
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(7.dp)) {
            Choice("Permissions", false, onPermissions)
            Choice("Self test", false, onSelfTest)
            Choice("Settings", false, onSettings)
            Choice("Report", false) { reportOpen=true }
        }
        Spacer(Modifier.height(10.dp))
        Text("Created by Prasanta • PKD Developer", color=NexaMuted, fontSize=10.sp, textAlign=TextAlign.Center, modifier=Modifier.fillMaxWidth())
        Spacer(Modifier.height(18.dp))
    }
    if(reportOpen) {
        AlertDialog(
            onDismissRequest={reportOpen=false},
            title={Text("Report", color=NexaText)},
            text={
                Column {
                    Text("Tell us what went wrong", color=NexaMuted, fontSize=12.sp)
                    Row(verticalAlignment=Alignment.CenterVertically) { Text("Title", color=NexaText, modifier=Modifier.weight(1f)); Text("${reportTitle.length}/100", color=NexaMuted, fontSize=10.sp) }
                    NexaField(reportTitle, { reportTitle=it.take(100) }, "Title (3 to 100 characters)", modifier=Modifier.fillMaxWidth())
                    Row(verticalAlignment=Alignment.CenterVertically) { Text("Description", color=NexaText, modifier=Modifier.weight(1f)); Text("${reportDescription.length}/2000", color=NexaMuted, fontSize=10.sp) }
                    NexaField(reportDescription, { reportDescription=it.take(2000) }, "Description (10 to 2000 characters)", modifier=Modifier.fillMaxWidth(), singleLine=false, minHeight=100)
                }
            },
            confirmButton={ TextButton(onClick={
                if(reportTitle.trim().length<3 || reportDescription.trim().length<10) {
                    NexaBus.setStatus("Enter a 3–100 character title and 10–2000 character description.")
                } else {
                    val send=Intent(Intent.ACTION_SEND).apply {
                        type="text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "NEXA: " + reportTitle.trim())
                        putExtra(Intent.EXTRA_TEXT, "Title: ${reportTitle.trim()}\n\nDescription:\n${reportDescription.trim()}")
                    }
                    val launched = runCatching {
                        context.startActivity(Intent.createChooser(send, "Send NEXA report"))
                    }
                    if (launched.isSuccess) {
                        reportOpen=false
                        reportTitle=""
                        reportDescription=""
                    } else {
                        NexaBus.setStatus("Could not open the report share sheet. Please try again.")
                    }
                }
            }) { Text("Submit", color=Color(0xFF22D3EE)) } },
            dismissButton={ TextButton(onClick={reportOpen=false}) { Text("Cancel", color=NexaText) } },
            containerColor=Color(0xFF151B20)
        )
    }
}
