package ai.nexa.personal.ui


import android.content.Context
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ExperimentalGetImage
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat


import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.ai.NexaRemoteConfig
import ai.nexa.personal.ai.NexaOllamaClient
import ai.nexa.personal.ai.NexaLocalModelStore
import ai.nexa.personal.ai.NexaLocalModelRuntimeManager
import ai.nexa.personal.audio.NexaGeminiTtsPreview
import ai.nexa.personal.audio.geminiVoiceNameForPreset
import ai.nexa.personal.core.NexaMessage
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.service.NexaReminderScheduler
import ai.nexa.personal.service.NexaWakeService
import ai.nexa.personal.service.NexaCallControls
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    val accent = LocalNexaAccent.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(accent.copy(alpha = .22f), Color.Black.copy(alpha = .82f), Color.Black.copy(alpha = .94f))))
            .clickable { onClose() },
        contentAlignment = Alignment.Center
    ) {
        Box(modifier = Modifier.clickable(enabled = false) { }) { content() }
    }
}

@Composable
private fun NexaGlassColorWash(modifier: Modifier = Modifier) {
    val theme = LocalNexaTheme.current
    val primary = LocalNexaAccent.current
    val secondary = theme.secondaryColor
    val lowEnd = isLowEndBlurDevice(LocalContext.current)
    NexaBackdropGlow(primary = primary, secondary = secondary, lowEndDevice = lowEnd, modifier = modifier)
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
    accent: Color, themeId: String, wakeRunning: Boolean,
    onSelectTheme: (NexaColorTheme) -> Unit, onClose: () -> Unit, onOpenProfile: () -> Unit,
    onHeyModal: () -> Unit, onCallModal: () -> Unit, tick: Int
) {
    val context = LocalContext.current
    val secondary = LocalNexaTheme.current.secondaryColor
    val currentTheme = remember(themeId) { NexaColorThemes.byId(themeId) }
    var showColourPanel by remember { mutableStateOf(false) }
    var screenReading by remember(tick) { mutableStateOf(NexaPrefs.screenReading) }
    var screenControl by remember(tick) { mutableStateOf(NexaPrefs.screenControl) }
    var heyNexa by remember(tick) { mutableStateOf(NexaPrefs.heyNexa) }
    var bubble by remember(tick) { mutableStateOf(NexaPrefs.bubbleOnHey) }
    var callAssistant by remember(tick) { mutableStateOf(NexaPrefs.callAssistant) }
    var notifAccess by remember(tick) { mutableStateOf(NexaPerms.notificationAccess(context)) }
    var notificationReading by remember(tick) { mutableStateOf(NexaPrefs.notificationReading) }
    var autoCycle by remember(tick) { mutableStateOf(NexaPrefs.orbAutoCycle) }
    var showHeard by remember(tick) { mutableStateOf(NexaPrefs.showWhatNexaHeard) }
    var bubbleAutoClose by remember(tick) { mutableStateOf(NexaPrefs.bubbleAutoCloseMinutes) }
    val access = NexaPerms.accessibility(context)
    val controls = listOf(
        "Hey NEXA" to "Wake word",
        "Bubble" to "Floating control",
        "Show heard" to "Speech under orb",
        "Screen reading" to "Read visible screen",
        "Screen control" to "Tap and type",
        "Call assistant" to "Caller alerts by voice",
        "Notifications" to "Read & music"
    )

    SheetScrim(onClose = onClose) {
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val panelMaxHeight = maxHeight * 0.90f
            val colourListMaxHeight = maxHeight * 0.65f
            GlassCard(Modifier.fillMaxWidth(0.94f).heightIn(max = panelMaxHeight), accent = accent) {
                androidx.compose.animation.AnimatedContent(
                    targetState = showColourPanel,
                    transitionSpec = {
                        androidx.compose.animation.ContentTransform(
                            targetContentEnter = androidx.compose.animation.slideInHorizontally(
                                animationSpec = androidx.compose.animation.core.tween(220)
                            ) { if (targetState) it / 3 else -it / 3 } + androidx.compose.animation.fadeIn(
                                animationSpec = androidx.compose.animation.core.tween(220)
                            ),
                            initialContentExit = androidx.compose.animation.slideOutHorizontally(
                                animationSpec = androidx.compose.animation.core.tween(220)
                            ) { if (targetState) -it / 3 else it / 3 } + androidx.compose.animation.fadeOut(
                                animationSpec = androidx.compose.animation.core.tween(220)
                            )
                        )
                    },
                    label = "controlStudioPanel"
                ) { inColour ->
                    if (inColour) {
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { showColourPanel = false }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("‹", color = NexaText, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Colour", color = NexaText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Spacer(Modifier.weight(1f))
                                NexaGlassButton(NexaGlyphKind.CLOSE, accent, 34.dp, onClick = onClose)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .nexaGlassRow(accent, selected = autoCycle)
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Auto cycle", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                    Text("Switch theme every 8 seconds", color = NexaMuted, fontSize = 11.sp)
                                }
                                Switch(
                                    checked = autoCycle,
                                    onCheckedChange = {
                                        autoCycle = it
                                        NexaPrefs.orbAutoCycle = it
                                    },
                                    colors = androidx.compose.material3.SwitchDefaults.colors(
                                        checkedThumbColor = nexaOnAccentColor(accent),
                                        checkedTrackColor = accent,
                                        uncheckedThumbColor = NexaMuted,
                                        uncheckedTrackColor = Color.White.copy(alpha = 0.12f)
                                    )
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = colourListMaxHeight)
                                    .verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                NexaColorThemes.all.forEach { item ->
                                    val selected = item.id == themeId
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(56.dp)
                                            .nexaGlassRow(item.primaryColor, selected = selected)
                                            .clickable {
                                                onSelectTheme(item)
                                                if (autoCycle) {
                                                    autoCycle = false
                                                    NexaPrefs.orbAutoCycle = false
                                                }
                                            }
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            Modifier
                                                .size(16.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    Brush.linearGradient(
                                                        listOf(item.primaryColor, item.secondaryColor)
                                                    )
                                                )
                                                .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Text(
                                            item.name,
                                            color = NexaText,
                                            fontSize = 14.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (selected) {
                                            Text("✓", color = item.primaryColor, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(2.dp)) {
                            SheetHeader("NEXA Control Studio", accent, onClose)
                            Text("Your personal command centre", color = NexaMuted, fontSize = 11.sp)
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier.fillMaxWidth()
                                    .nexaGlassRow(accent, selected = true, radius = 20.dp)
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(44.dp).clip(CircleShape)
                                        .background(Brush.radialGradient(listOf(accent.copy(alpha = .55f), secondary.copy(alpha = .22f)))),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("N", color = NexaText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("NEXA is ready", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Appearance · Voice · Device controls", color = NexaMuted, fontSize = 10.sp)
                                }
                                Box(Modifier.size(9.dp).clip(CircleShape).background(accent))
                            }
                            Spacer(Modifier.height(12.dp))
                            // Top Appearance Colour entry per NEXA_Colour_Appearance.md
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .nexaGlassRow(accent, selected = false)
                                    .clickable { showColourPanel = true }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("🎨", fontSize = 16.sp)
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Colour", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        if (autoCycle) "${currentTheme.name} · Auto cycle" else currentTheme.name,
                                        color = NexaMuted,
                                        fontSize = 11.sp
                                    )
                                }
                                Box(
                                    Modifier
                                        .size(16.dp)
                                        .clip(CircleShape)
                                        .background(Brush.linearGradient(listOf(accent, secondary)))
                                        .border(1.dp, Color.White.copy(alpha = 0.45f), CircleShape)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("›", color = NexaMuted, fontSize = 22.sp)
                            }
                            Spacer(Modifier.height(10.dp))
                            Row(
                                Modifier.fillMaxWidth()
                                    .nexaGlassRow(accent, selected = false)
                                    .clickable { onOpenProfile() }
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(40.dp).clip(CircleShape).background(accent.copy(alpha = .25f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(NexaPrefs.firstName.firstOrNull()?.uppercase() ?: "N", color = NexaText, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(NexaPrefs.firstName.ifBlank { NexaPrefs.userName.ifBlank { "Your profile" } }, color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Profile & Memory", color = NexaMuted, fontSize = 11.sp)
                                }
                                Text("›", color = NexaMuted, fontSize = 23.sp)
                            }
                            Spacer(Modifier.height(14.dp))
                            Text("CONTROLS", color = NexaMuted, fontSize = 10.sp, letterSpacing = 1.4.sp)
                            Spacer(Modifier.height(8.dp))
                            controls.chunked(2).forEach { pair ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    pair.forEach { (name, sub) ->
                                        val enabled = when (name) {
                                            "Hey NEXA" -> heyNexa || wakeRunning
                                            "Bubble" -> bubble
                                            "Show heard" -> showHeard
                                            "Screen reading" -> screenReading && access
                                            "Screen control" -> screenControl && access
                                            "Call assistant" -> callAssistant && notifAccess
                                            else -> notificationReading && notifAccess
                                        }
                                        Column(
                                            Modifier.weight(1f)
                                                .nexaGlassRow(accent, selected = enabled)
                                                .clickable {
                                                    when (name) {
                                                        "Hey NEXA" -> {
                                                            if (heyNexa) {
                                                                heyNexa = false; NexaPrefs.heyNexa = false; NexaWakeService.stop(context)
                                                            } else {
                                                                onHeyModal()
                                                            }
                                                        }
                                                        "Bubble" -> {
                                                            bubble = !bubble; NexaPrefs.bubbleOnHey = bubble
                                                            if (bubble && !NexaPerms.overlay(context)) {
                                                                NexaBus.setStatus("Allow Display over other apps, then return to NEXA")
                                                                NexaPerms.openOverlay(context)
                                                            }
                                                        }
                                                        "Show heard" -> { showHeard = !showHeard; NexaPrefs.showWhatNexaHeard = showHeard }
                                                        "Screen reading" -> {
                                                            if (screenReading) { screenReading = false; NexaPrefs.screenReading = false }
                                                            else if (!access) { NexaPerms.openAccessibility(context) }
                                                            else { screenReading = true; NexaPrefs.screenReading = true }
                                                        }
                                                        "Screen control" -> {
                                                            if (screenControl) { screenControl = false; NexaPrefs.screenControl = false }
                                                            else if (!access) { NexaPerms.openAccessibility(context) }
                                                            else { screenControl = true; NexaPrefs.screenControl = true }
                                                        }
                                                        "Call assistant" -> { onCallModal() }
                                                        "Notifications" -> {
                                                            if (notificationReading) { notificationReading = false; NexaPrefs.notificationReading = false }
                                                            else if (!notifAccess) {
                                                                NexaPerms.openNotificationAccess(context)
                                                                NexaBus.setStatus("Enable Notification Access in Android Settings, then return to NEXA.")
                                                            } else {
                                                                notificationReading = true; NexaPrefs.notificationReading = true
                                                            }
                                                        }
                                                    }
                                                }
                                                .padding(11.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    when (name) { "Hey NEXA" -> "🎙"; "Bubble" -> "◉"; "Show heard" -> "▤"; "Screen reading" -> "◉"; "Screen control" -> "⌁"; "Call assistant" -> "☎"; else -> "♧" },
                                                    color = if (enabled) accent else NexaMuted, fontSize = 18.sp, modifier = Modifier.weight(1f)
                                                )
                                                Box(
                                                    Modifier.size(30.dp, 18.dp).clip(RoundedCornerShape(20.dp))
                                                        .background(if (enabled) accent else Color.White.copy(alpha = .15f)),
                                                    contentAlignment = if (enabled) Alignment.CenterEnd else Alignment.CenterStart
                                                ) {
                                                    Box(Modifier.padding(2.dp).size(14.dp).clip(CircleShape).background(if (enabled) nexaOnAccentColor(accent) else Color.White))
                                                }
                                            }
                                            Spacer(Modifier.height(7.dp))
                                            Text(name, color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                            Text(sub, color = NexaMuted, fontSize = 10.sp, maxLines = 1)
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            Column(
                                Modifier.fillMaxWidth()
                                    .nexaGlassRow(accent, selected = false)
                                    .padding(12.dp)
                            ) {
                                Text("Bubble auto-close", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Hide the floating bubble after inactivity. Voice session stays active.", color = NexaMuted, fontSize = 10.sp)
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(1, 3, 10, 0).forEach { m ->
                                        Choice(if (m == 0) "Never" else "$m min", bubbleAutoClose == m) {
                                            bubbleAutoClose = m; NexaPrefs.bubbleAutoCloseMinutes = m
                                        }
                                    }
                                }
                            }
                            Text("Accessibility help", color = NexaMuted, fontSize = 11.sp, modifier = Modifier.fillMaxWidth().clickable { NexaPerms.openAccessibility(context) }.padding(8.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun HeyNexaModal(onClose: () -> Unit, tick: Int) {
    val context = LocalContext.current
    val accent = LocalNexaAccent.current
    val scope = rememberCoroutineScope()
    val kwsStore = remember(context) { ai.nexa.personal.audio.NexaKwsModelStore(context) }
    var kwsStatus by remember(tick) { mutableStateOf(kwsStore.status()) }
    var heyEnabled by remember(tick) { mutableStateOf(NexaPrefs.heyNexa) }
    var sensitivity by remember { mutableStateOf(NexaPrefs.wakeSensitivity) }
    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableStateOf(0) }
    var wakeActionFeedback by remember { mutableStateOf("") }
    val wakeRunning by NexaBus.wakeRunning.collectAsState()
    val modelReady = kwsStatus.installed
    val mic = NexaPerms.mic(context)
    val notices = NexaPerms.notifications(context)
    val overlay = NexaPerms.overlay(context)
    val battery = NexaPerms.batteryExempt(context)

    GlassCard(modifier = Modifier.fillMaxWidth(.96f)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 760.dp).verticalScroll(rememberScrollState()).padding(2.dp)) {
            SheetHeader("Turn on Hey NEXA", accent, onClose)
            Text(
                if (heyEnabled && wakeRunning) "● Running: Hey NEXA is active offline"
                else "● Stopped: Hey NEXA switch is off or service is not running",
                color = if (heyEnabled && wakeRunning) NexaGreen else Color(0xFFF28B9A),
                fontSize = 12.sp
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "Hey NEXA uses an offline Sherpa-ONNX Zipformer wake-word model (${kwsStatus.license}, v${kwsStatus.version}) on this phone. Microphone audio is analysed locally; Android shows the microphone indicator while listening.",
                color = NexaMuted,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(12.dp))
            Column(
                Modifier.fillMaxWidth()
                    .nexaGlassRow(accent, selected = false)
                    .padding(12.dp)
            ) {
                Text("◴  Sensitivity", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("High: activates faster on the first match", color = NexaMuted, fontSize = 11.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("Normal", sensitivity == "normal") {
                        sensitivity = "normal"
                        NexaPrefs.wakeSensitivity = "normal"
                        if (wakeRunning) {
                            context.stopService(Intent(context, NexaWakeService::class.java))
                            NexaWakeService.start(context)
                        }
                    }
                    Choice("High", sensitivity == "high") {
                        sensitivity = "high"
                        NexaPrefs.wakeSensitivity = "high"
                        if (wakeRunning) {
                            context.stopService(Intent(context, NexaWakeService::class.java))
                            NexaWakeService.start(context)
                        }
                    }
                }
            }
            WakeSetupRow(
                "⏻",
                "Hey NEXA switch",
                if (heyEnabled) "Enabled; starts automatically with foreground service." else "Off; tap to enable offline wake listening.",
                heyEnabled,
                forceAction = true,
                actionLabel = if (heyEnabled) "Turn off" else "Turn on"
            ) {
                if (heyEnabled) {
                    heyEnabled = false
                    NexaPrefs.heyNexa = false
                    NexaWakeService.stop(context)
                    wakeActionFeedback = "Hey NEXA stopped."
                } else if (!modelReady) {
                    wakeActionFeedback = "Download and verify the wake-word model first."
                } else if (!mic) {
                    NexaPerms.fix(context, "mic")
                } else {
                    heyEnabled = true
                    NexaPrefs.heyNexa = true
                    NexaWakeService.start(context)
                    wakeActionFeedback = "Starting offline Hey NEXA listener…"
                }
            }
            WakeSetupRow(
                "∿",
                "Service running",
                if (wakeRunning) "Foreground microphone listener is active." else "Service is not currently listening passively.",
                wakeRunning,
                forceAction = true,
                actionLabel = if (wakeRunning) "Stop" else "Start"
            ) {
                if (wakeRunning) {
                    heyEnabled = false
                    NexaPrefs.heyNexa = false
                    NexaWakeService.stop(context)
                } else if (modelReady && mic) {
                    heyEnabled = true
                    NexaPrefs.heyNexa = true
                    NexaWakeService.start(context)
                } else {
                    wakeActionFeedback = if (!modelReady) "Install the wake model first." else "Grant Microphone permission first."
                }
            }
            WakeSetupRow(
                "↓",
                "Wake-word pack download",
                "${kwsStatus.modelId} · SHA-256 ${kwsStatus.sha256Prefix}…",
                modelReady,
                forceAction = true,
                actionLabel = when {
                    downloading -> "${downloadProgress}%"
                    modelReady -> "Re-verify"
                    else -> "Download"
                }
            ) {
                if (!downloading) {
                    downloading = true
                    downloadProgress = 5
                    wakeActionFeedback = "Downloading verified wake-word model…"
                    scope.launch {
                        val res = withContext(Dispatchers.IO) {
                            kwsStore.downloadAndInstall { pct, msg ->
                                scope.launch(Dispatchers.Main) {
                                    downloadProgress = pct
                                    wakeActionFeedback = msg
                                }
                            }
                        }
                        downloading = false
                        kwsStatus = kwsStore.status()
                        wakeActionFeedback = res.fold(
                            onSuccess = { "Verified wake model installed (v${kwsStatus.version})." },
                            onFailure = { "Download failed: ${it.message ?: "network/checksum error"}. Tap Download to retry." }
                        )
                    }
                }
            }
            if (downloading) {
                LinearProgressIndicator(
                    progress = { (downloadProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    color = accent
                )
            }
            WakeSetupRow(
                "⇩",
                "Wake model status",
                if (modelReady) "Installed & SHA-256 verified (v${kwsStatus.version}, ${kwsStatus.license})" else "Not installed yet",
                modelReady,
                forceAction = modelReady,
                actionLabel = if (modelReady) "Remove" else "Missing"
            ) {
                if (modelReady) {
                    heyEnabled = false
                    NexaPrefs.heyNexa = false
                    NexaWakeService.stop(context)
                    kwsStore.uninstall()
                    kwsStatus = kwsStore.status()
                    wakeActionFeedback = "Wake model removed."
                }
            }
            WakeSetupRow("♩", "Microphone", "Required to hear 'Hey NEXA' on your phone", mic) { NexaPerms.fix(context, "mic") }
            WakeSetupRow("▱", "Display over other apps", "Lets NEXA pop up automatically when you say 'Hey NEXA'", overlay) { NexaPerms.openOverlay(context) }
            WakeSetupRow("♧", "Notifications", "Lets NEXA keep listening reliably and notify you when needed", notices) { NexaPerms.fix(context, "notifications") }
            WakeSetupRow("ϟ", "Battery unrestricted", "Prevents Android from pausing Hey NEXA in background", battery) { NexaPerms.openBattery(context) }
            if (wakeActionFeedback.isNotBlank()) {
                Text(wakeActionFeedback, color = accent, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp))
            }
            Column(Modifier.fillMaxWidth().nexaGlassRow(accent, selected = false).padding(12.dp)) {
                Text("Infinix / Tecno background steps", color = NexaText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text("• Enable Auto-start / Background running for NEXA in Phone Master → App management.\n\n• Set Battery optimization to Don't optimize for NEXA.", color = NexaMuted, fontSize = 11.sp)
            }
            Text("Open Infinix / Tecno background settings", color = NexaText, fontSize = 12.sp, modifier = Modifier.clickable { NexaPerms.openAppInfo(context) }.padding(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Open battery & auto-start settings", color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f).clickable { NexaPerms.openBattery(context) }.padding(8.dp))
                Text("Open App info", color = NexaText, fontSize = 12.sp, modifier = Modifier.clickable { NexaPerms.openAppInfo(context) }.padding(8.dp))
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                Text("Cancel", color = NexaText, modifier = Modifier.clickable { onClose() }.padding(12.dp))
                Text(
                    "Turn on Hey NEXA",
                    color = if (modelReady && mic && notices) accent else NexaMuted,
                    modifier = Modifier.clickable(enabled = modelReady && mic && notices) {
                        heyEnabled = true
                        NexaPrefs.heyNexa = true
                        NexaWakeService.start(context)
                        onClose()
                    }.padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun WakeSetupRow(icon:String,title:String,detail:String,ready:Boolean,forceAction:Boolean=false,actionLabel:String="Fix",onFix:()->Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical=8.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(icon,color=NexaMuted,fontSize=18.sp,modifier=Modifier.width(34.dp))
        Column(Modifier.weight(1f)){Text(title,color=NexaText,fontSize=13.sp,fontWeight=FontWeight.Medium);Text(detail,color=NexaMuted,fontSize=10.sp)}
        if (ready && !forceAction) {
            Text("✓ Allowed", color = NexaGreen, fontSize = 11.sp)
        } else {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = .14f))
                    .border(1.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(12.dp))
                    .clickable(onClick = onFix)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(if (forceAction) actionLabel else "Fix", color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun CallAssistantModal(onClose:()->Unit,tick:Int,onRefresh:()->Unit) {
    val context=LocalContext.current
    val accent=LocalNexaAccent.current
    var callPhone by remember(tick){mutableStateOf(NexaPerms.phone(context))}
    var contacts by remember(tick){mutableStateOf(NexaPerms.contacts(context))}
    var callLogs by remember(tick){mutableStateOf(NexaPerms.allowed(context,"calllog"))}
    var answerCalls by remember(tick){mutableStateOf(NexaCallControls.canAnswerOrEnd(context))}
    var postNotifications by remember(tick){mutableStateOf(NexaPerms.notifications(context))}
    var overlay by remember(tick){mutableStateOf(NexaPerms.overlay(context))}
    var notifications by remember(tick){mutableStateOf(NexaPerms.notificationAccess(context))}
    var fullScreen by remember(tick){mutableStateOf(NexaPerms.fullScreenIntent(context))}
    var callRole by remember(tick){mutableStateOf(NexaPerms.callScreeningRole(context))}
    val roleLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        callRole=NexaPerms.callScreeningRole(context)
        onRefresh()
    }
    val fullScreenLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        fullScreen=NexaPerms.fullScreenIntent(context)
        onRefresh()
    }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        callPhone=NexaPerms.phone(context)
        contacts=NexaPerms.contacts(context)
        callLogs=NexaPerms.allowed(context,"calllog")
        answerCalls=NexaCallControls.canAnswerOrEnd(context)
        postNotifications=NexaPerms.notifications(context)
        onRefresh()
    }
    GlassCard(modifier=Modifier.fillMaxWidth(.96f)){
        Column(Modifier.fillMaxWidth().heightIn(max=760.dp).verticalScroll(rememberScrollState()).padding(2.dp)){
            SheetHeader("Turn on Call assistant",accent,onClose)
            Text("Caller ID receives the incoming number directly from Android Call Screening when NEXA is selected as your default Caller ID & spam app. This caller-ID workflow never reads call logs. The separate optional Call Logs permission is only for recent-call context. Full-screen alerts use Android 14+ special access and appear over the lock screen when Android permits. NEXA lets every call ring normally; Answer/Reject buttons act only after your tap and only when Android Telecom permits.",color=NexaMuted,fontSize=12.sp)
            Spacer(Modifier.height(12.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Color.White.copy(alpha=.045f)).padding(12.dp)){
                CallPermissionLine("Phone (place calls)",callPhone,"Needed for direct call commands when supported"){launcher.launch(arrayOf(android.Manifest.permission.CALL_PHONE))}
                   CallPermissionLine("Contacts (announce caller name)",contacts,"Optional caller-name lookup"){launcher.launch(arrayOf(android.Manifest.permission.READ_CONTACTS))}
                CallPermissionLine("Call logs (recent caller context)",callLogs,"Optional recent caller history"){launcher.launch(arrayOf(android.Manifest.permission.READ_CALL_LOG))}
                CallPermissionLine("Answer / reject calls",answerCalls,"Uses Android Telecom only when the OS permits; no default Phone app role requested"){launcher.launch(arrayOf(android.Manifest.permission.ANSWER_PHONE_CALLS))}
                CallPermissionLine("Notifications permission",postNotifications,"Allows NEXA to show caller action alerts"){launcher.launch(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS))}
                CallPermissionLine("Notification access (caller announcement)",notifications,"Reads caller details from Android call notifications only"){NexaPerms.openNotificationAccess(context)}
                Text("Allow call permissions",color=NexaText,modifier=Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(accent).clickable{launcher.launch(arrayOf(android.Manifest.permission.CALL_PHONE,android.Manifest.permission.READ_CONTACTS,android.Manifest.permission.ANSWER_PHONE_CALLS,android.Manifest.permission.POST_NOTIFICATIONS))}.padding(13.dp),textAlign=androidx.compose.ui.text.style.TextAlign.Center)
            }
            CallPermissionLine("Display over other apps",overlay){NexaPerms.openOverlay(context)}
            CallPermissionLine("Call screening (Caller ID)",callRole,"Set NEXA as your default Caller ID & spam app. Incoming number is provided by Android; no call-log access is used."){ 
                if(android.os.Build.VERSION.SDK_INT>=29) {
                    val rm=context.getSystemService(android.content.Context.ROLE_SERVICE) as? android.app.role.RoleManager
                    if(rm!=null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_CALL_SCREENING))
                        roleLauncher.launch(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_CALL_SCREENING))
                }
            }
            CallPermissionLine("Full-screen call alerts",fullScreen,"Android 14+: allow NEXA to show incoming caller alerts over the lock screen. Android may still apply full-screen intent policy."){ 
                if(android.os.Build.VERSION.SDK_INT>=34)
                    fullScreenLauncher.launch(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,android.net.Uri.parse("package:"+context.packageName)))
                else NexaPerms.openFullScreenIntentSettings(context)
            }
            Text("NEXA does not replace your Phone app. Android supplies the caller number through CallScreeningService only while the Call Screening role is granted; this service never queries call logs. The separate optional Call Logs row is user-controlled. Full-screen alert access is checked directly from Android settings; if denied, NEXA falls back to a normal notification.",color=NexaMuted,fontSize=10.sp)
            Row(horizontalArrangement=Arrangement.End,modifier=Modifier.fillMaxWidth()){
                Text("Cancel",color=NexaText,modifier=Modifier.clickable{onClose()}.padding(12.dp))
                Text("Turn on Call assistant",color=if((callRole||notifications)&&postNotifications)accent else NexaMuted,
                    modifier=Modifier.clickable(enabled=(callRole||notifications)&&postNotifications){NexaPrefs.callAssistant=true;NexaBus.setStatus("Call Assistant enabled: caller announcements and available Telecom actions are ready.");onRefresh();onClose()}.padding(12.dp))
            }
        }
    }
}

@Composable
private fun CallPermissionLine(title:String,ready:Boolean,detail:String?=null,onFix:(()->Unit)?=null){
    Row(Modifier.fillMaxWidth().padding(vertical=7.dp),verticalAlignment=Alignment.CenterVertically){
        Text("◯",color=if(ready)NexaGreen else NexaMuted,fontSize=16.sp,modifier=Modifier.width(28.dp))
        Column(Modifier.weight(1f)){Text(title,color=NexaText,fontSize=12.sp);if(detail!=null)Text(detail,color=NexaMuted,fontSize=10.sp)}
        if(ready)Text("Allowed",color=NexaGreen,fontSize=11.sp)
        else if(onFix!=null)Text("Allow",color=NexaText,modifier=Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha=.10f)).clickable{onFix()}.padding(horizontal=15.dp,vertical=9.dp))
        else Text("Needed",color=NexaMuted,fontSize=11.sp)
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
internal fun ProfileScreen(onClose: () -> Unit, onSelfTest: () -> Unit, onPermissions: () -> Unit, onReport: () -> Unit, onSettings: () -> Unit, onSignOut: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val roomMemory = remember(context) { ai.nexa.personal.memory.room.RoomBackedNexaMemory(context) }
    var firstName by remember { mutableStateOf(NexaPrefs.firstName.ifBlank {
        NexaPrefs.userName.substringBefore(" ").takeIf { NexaPrefs.userName.isNotBlank() }.orEmpty()
    }) }
    var lastName by remember { mutableStateOf(NexaPrefs.lastName.ifBlank {
        NexaPrefs.userName.substringAfter(" ", "").trim()
    }) }
    var voice by remember { mutableStateOf(NexaPrefs.voiceGender) }
    var voicePreset by remember { mutableStateOf(NexaPrefs.voicePreset) }
    var headsetAutoRoute by remember { mutableStateOf(NexaPrefs.headsetAutoRoute) }
    var offlineSpeechOnly by remember { mutableStateOf(NexaPrefs.offlineSpeechOnly) }
    var voicePreviewStatus by remember { mutableStateOf("") }
    var voicePreviewRunning by remember { mutableStateOf(false) }
    var profilePhotoUri by remember { mutableStateOf(NexaPrefs.profilePhotoUri) }
    var profilePhoto by remember { mutableStateOf<ImageBitmap?>(null) }
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            profilePhotoUri = uri.toString()
            NexaPrefs.profilePhotoUri = profilePhotoUri
        }
    }
    LaunchedEffect(profilePhotoUri) {
        profilePhoto = withContext(Dispatchers.IO) {
            if (profilePhotoUri.isBlank()) null else runCatching {
                val uri = Uri.parse(profilePhotoUri)
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                val sample = maxOf(1, maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1) / 512)
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options)?.asImageBitmap() }
            }.getOrNull()
        }
    }
    DisposableEffect(Unit) { onDispose { NexaGeminiTtsPreview.stop() } }
    var key by remember { mutableStateOf(NexaPrefs.geminiKey.ifBlank { NexaPrefs.sessionKey }) }
    var showKey by remember { mutableStateOf(false) }
    var rememberKey by remember { mutableStateOf(true) }
    var keyPill by remember { mutableStateOf("") }
    var ollamaEnabled by remember { mutableStateOf(NexaPrefs.ollamaEnabled) }
    var ollamaUrl by remember { mutableStateOf(NexaPrefs.ollamaBaseUrl) }
    var ollamaModel by remember { mutableStateOf(NexaPrefs.ollamaModel) }
    var ollamaPill by remember { mutableStateOf("") }
    var memory by remember { mutableStateOf(NexaPrefs.memoryText) }
    var savedFacts by remember { mutableStateOf("") }
    var learnedPreferences by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var memoryStatus by remember { mutableStateOf("") }
    LaunchedEffect(roomMemory) {
        try {
            val snapshot = withContext(Dispatchers.IO) { roomMemory.factsList() to roomMemory.learnedPreferences() }
            savedFacts = snapshot.first.joinToString("\\n") { (key, value) -> "$key: $value" }
            learnedPreferences = snapshot.second
        } catch (error: Exception) {
            memoryStatus = "Encrypted memory unavailable: ${error.message ?: "unknown error"}"
        }
    }
    var continuousLearning by remember { mutableStateOf(NexaPrefs.continuousLearningEnabled) }
    var remoteUrl by remember { mutableStateOf(NexaPrefs.remoteConfigUrl) }
    var remotePill by remember { mutableStateOf("") }
    var reminders by remember { mutableStateOf(NexaPrefs.reminderList) }
    var routines by remember { mutableStateOf(NexaPrefs.routineList) }
    var newReminder by remember { mutableStateOf("") }
    var newRoutine by remember { mutableStateOf("") }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaBackground)
            .systemBarsPadding()
            .padding(18.dp)
    ) {
        NexaGlassColorWash(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            SheetHeader("Profile & Memory", LocalNexaAccent.current, onClose)
            Spacer(Modifier.height(12.dp))

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(88.dp).clip(CircleShape)
                        .background(Color(0xFF26383A))
                        .border(1.dp, Color(0xFF36C9B0).copy(alpha = 0.55f), CircleShape)
                        .clickable { photoPicker.launch(arrayOf("image/*")) },
                    contentAlignment = Alignment.Center
                ) {
                    if (profilePhoto != null) {
                        Image(
                            bitmap = profilePhoto!!,
                            contentDescription = "Profile photo",
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop
                        )
                    } else {
                        Text("＋", color = NexaText, fontSize = 30.sp)
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text("Profile photo", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Tap to choose or replace a photo. Stored locally on this device.", color = NexaMuted, fontSize = 11.sp)
                    if (profilePhotoUri.isNotBlank()) {
                        Text("Remove photo", color = NexaRed, fontSize = 11.sp,
                            modifier = Modifier.clickable {
                                profilePhotoUri = ""
                                profilePhoto = null
                                NexaPrefs.profilePhotoUri = ""
                            }.padding(top = 5.dp))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Label("Your name")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NexaField(
                    value = firstName,
                    onValueChange = {
                        firstName = it
                        NexaPrefs.firstName = it
                        NexaPrefs.userName = listOf(it.trim(), lastName.trim()).filter { part -> part.isNotBlank() }.joinToString(" ")
                        if (NexaPrefs.userName.isNotBlank()) runCatching { scope.launch { withContext(Dispatchers.IO) { roomMemory.rememberFact("preferred_name", NexaPrefs.userName) } } }.onFailure { memoryStatus = "Name memory save failed: ${it.message ?: "unknown error"}" }
                    },
                    placeholder = "First Name",
                    modifier = Modifier.weight(1f)
                )
                NexaField(
                    value = lastName,
                    onValueChange = {
                        lastName = it
                        NexaPrefs.lastName = it
                        NexaPrefs.userName = listOf(firstName.trim(), it.trim()).filter { part -> part.isNotBlank() }.joinToString(" ")
                        if (NexaPrefs.userName.isNotBlank()) runCatching { scope.launch { withContext(Dispatchers.IO) { roomMemory.rememberFact("preferred_name", NexaPrefs.userName) } } }.onFailure { memoryStatus = "Name memory save failed: ${it.message ?: "unknown error"}" }
                    },
                    placeholder = "Last Name",
                    modifier = Modifier.weight(1f)
                )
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
                    Triple("Playful", "female", "female_playful"),
                    Triple("Bold", "female", "female_bold")
                )
            )
            voiceGroups.forEach { (groupTitle, options) ->
                Text(groupTitle, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                options.chunked(2).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { option ->
                            val accent = LocalNexaAccent.current
                            val selected = voicePreset == option.third
                            Column(
                                Modifier.weight(1f)
                                    .nexaGlassRow(accent = accent, selected = selected, radius = 14.dp)
                                    .clickable {
                                        voice = option.second
                                        voicePreset = option.third
                                        NexaPrefs.voiceGender = option.second
                                        NexaPrefs.voicePreset = option.third
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(option.first, color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                Text(if (selected) "✓ Selected" else "Tap to select", color = if (selected) accent else NexaMuted, fontSize = 8.sp)
                                Text(
                                    if (voicePreviewRunning && voicePreset == option.third) "Playing…" else "▶ Preview",
                                    color = accent, fontSize = 10.sp,
                                    modifier = Modifier.clickable(enabled = !voicePreviewRunning) {
                                        voice = option.second
                                        voicePreset = option.third
                                        NexaPrefs.voiceGender = option.second
                                        NexaPrefs.voicePreset = option.third
                                        voicePreviewStatus = "Playing ${option.second} (${option.first}) preview…"
                                        scope.launch {
                                            voicePreviewRunning = true
                                            val apiKey = key.trim().ifBlank { NexaPrefs.geminiKey.ifBlank { NexaPrefs.sessionKey } }
                                            voicePreviewStatus = if (apiKey.isNotBlank() && !NexaPrefs.offlineSpeechOnly) {
                                                withContext(Dispatchers.IO) {
                                                    NexaGeminiTtsPreview.speak(
                                                        apiKey,
                                                        "Hello! I am NEXA, your personal AI companion.",
                                                        geminiVoiceNameForPreset(option.third, option.second)
                                                    )
                                                }
                                            } else {
                                                val localTts = ai.nexa.personal.audio.NexaTts(context)
                                                localTts.speak(
                                                    "Hello! I am NEXA, your personal AI companion.",
                                                    NexaPrefs.language,
                                                    option.second
                                                ) {
                                                    scope.launch(Dispatchers.Main) {
                                                        val notice = localTts.lastVoiceNotice()
                                                        voicePreviewStatus = notice.ifBlank { "Played ${option.second} (${option.first}) preview." }
                                                        voicePreviewRunning = false
                                                        localTts.shutdown()
                                                    }
                                                }
                                                delay(3_200L)
                                                if (voicePreviewRunning) {
                                                    localTts.shutdown()
                                                }
                                                localTts.lastVoiceNotice().ifBlank { "Played ${option.second} (${option.first}) preview." }
                                            }
                                            voicePreviewRunning = false
                                        }
                                    }.padding(top = 3.dp)
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (voicePreviewStatus.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(voicePreviewStatus, color = NexaMuted, fontSize = 11.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.fillMaxWidth()
                    .nexaGlassRow(accent = LocalNexaAccent.current, selected = headsetAutoRoute, radius = 16.dp)
                    .padding(12.dp),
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

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth()
                    .nexaGlassRow(accent = LocalNexaAccent.current, selected = offlineSpeechOnly, radius = 16.dp)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Offline speech only", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("Never use Android's network-capable speech service. Requires a verified offline voice model; unavailable until a pack is installed.", color = NexaMuted, fontSize = 11.sp)
                }
                Switch(
                    checked = offlineSpeechOnly,
                    onCheckedChange = {
                        offlineSpeechOnly = it
                        NexaPrefs.offlineSpeechOnly = it
                    }
                )
            }

            Spacer(Modifier.height(10.dp))
            var enabledLangs by remember { mutableStateOf(NexaPrefs.enabledLanguages) }
            var silenceMs by remember { mutableStateOf(NexaPrefs.silenceTimeoutMs) }
            Column(
                Modifier.fillMaxWidth()
                    .nexaGlassRow(accent = LocalNexaAccent.current, selected = false, radius = 16.dp)
                    .padding(12.dp)
            ) {
                Text("Allowed speech languages", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("Only enabled languages are accepted; unrelated scripts (CJK, Cyrillic, Arabic, Spanish) are rejected.", color = NexaMuted, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("en-IN" to "English", "hi-IN" to "Hindi", "as-IN" to "Assamese").forEach { (code, label) ->
                        val on = code in enabledLangs
                        Choice(label, on) {
                            val next = if (on && enabledLangs.size > 1) enabledLangs - code else enabledLangs + code
                            enabledLangs = next
                            NexaPrefs.enabledLanguages = next
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("Speech pause timeout", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Prevents short pauses or background noise from cutting off your sentence.", color = NexaMuted, fontSize = 10.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(2500L to "2.5s", 3500L to "3.5s", 5000L to "5s", 8000L to "8s").forEach { (ms, label) ->
                        Choice(label, silenceMs == ms) {
                            silenceMs = ms
                            NexaPrefs.silenceTimeoutMs = ms
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Label("Account & Authentication")
            run {
                val authAccent = LocalNexaAccent.current
                val fbReady = remember(context) { ai.nexa.personal.auth.NexaAuthManager.ensureInitialized(context) }
                val authState by ai.nexa.personal.auth.NexaAuthManager.authState.collectAsState()
                val signedIn = authState.isSignedIn
                var authCardStatus by remember { mutableStateOf("") }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .nexaGlassPanel(authAccent, radius = 18.dp)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val providerLabel = when (authState.provider) {
                        ai.nexa.personal.auth.AuthProviderKind.GOOGLE -> "Account (Google)"
                        ai.nexa.personal.auth.AuthProviderKind.EMAIL -> "Account (Email)"
                        ai.nexa.personal.auth.AuthProviderKind.LOCAL -> "Local account"
                    }
                    Text(
                        when {
                            !fbReady -> "Firebase not configured • Local account"
                            signedIn -> "$providerLabel: ${authState.email.ifBlank { authState.displayName.ifBlank { "Account" } }}"
                            else -> "Local account (Not signed in)"
                        },
                        color = NexaText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (signedIn) {
                        Text(
                            if (authState.lastSyncedAtMs > 0L) {
                                "Backup: Synced at ${ai.nexa.personal.auth.NexaAuthManager.formatSyncTime(authState.lastSyncedAtMs)}"
                            } else {
                                "Backup: Not synced yet"
                            },
                            color = NexaMuted,
                            fontSize = 11.sp
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (authState.emailVerified) "Email verified" else "Email not verified",
                                color = if (authState.emailVerified) Color(0xFF4ADE80) else Color(0xFFFBBF24),
                                fontSize = 11.sp
                            )
                            if (!authState.emailVerified) {
                                Text(
                                    "Resend verification",
                                    color = authAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable {
                                        scope.launch {
                                            val res = ai.nexa.personal.auth.NexaAuthManager.resendVerificationEmail(context)
                                            authCardStatus = when (res) {
                                                is ai.nexa.personal.auth.AuthResult.Notice -> res.message
                                                is ai.nexa.personal.auth.AuthResult.Error -> res.message
                                                is ai.nexa.personal.auth.AuthResult.Success -> "Verification email sent."
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                    if (signedIn) {
                        var syncEnabled by remember { mutableStateOf(NexaPrefs.cloudSyncEnabled) }
                        var syncBusy by remember { mutableStateOf(false) }
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (syncEnabled) "Cloud Sync: On (settings only)" else "Cloud Sync: Off (local-only)",
                                color = NexaText,
                                fontSize = 11.sp
                            )
                            Text(
                                if (syncEnabled) "Turn Off" else "Enable",
                                color = authAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable(enabled = !syncBusy) {
                                    syncEnabled = !syncEnabled
                                    NexaPrefs.cloudSyncEnabled = syncEnabled
                                    if (!syncEnabled) {
                                        authCardStatus = "Cloud sync disabled. Private memory remains local."
                                    }
                                }
                            )
                        }
                        if (syncEnabled) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .nexaGlassRow(authAccent, selected = true, radius = 12.dp)
                                    .clickable(enabled = !syncBusy) {
                                        syncBusy = true
                                        authCardStatus = "Syncing settings to Cloud Firestore…"
                                        scope.launch {
                                            val res = ai.nexa.personal.auth.NexaFirestoreSync.syncNow(context)
                                            authCardStatus = when (res) {
                                                is ai.nexa.personal.auth.SyncResult.Success -> res.message
                                                is ai.nexa.personal.auth.SyncResult.OfflineOrDisabled -> res.message
                                                is ai.nexa.personal.auth.SyncResult.Error -> "Sync failed (retry): ${res.message}"
                                            }
                                            syncBusy = false
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (syncBusy) "Syncing…" else "Sync Settings Now",
                                    color = NexaText,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                    if (authCardStatus.isNotBlank()) {
                        Text(authCardStatus, color = NexaMuted, fontSize = 11.sp)
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nexaGlassRow(authAccent, selected = false, radius = 14.dp)
                            .clickable { onSignOut() }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (signedIn) "Sign out" else "Sign in / Switch account",
                            color = NexaText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Label("Back up key to my account")
            Text(
                "Account backup is not connected yet. Your API key stays in encrypted app storage on this device; no account upload or cloud backup is performed.",
                color = NexaMuted, fontSize = 11.sp
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Account backup unavailable", color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Switch(checked = false, onCheckedChange = {}, enabled = false)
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
                Choice("Refresh", false) {
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { roomMemory.factsList() } }
                            .onSuccess { savedFacts = it.joinToString("\\n") { (key, value) -> "$key: $value" }; memoryStatus = "" }
                            .onFailure { memoryStatus = "Memory refresh failed: ${it.message ?: "unknown error"}" }
                    }
                }
                Choice("Clear memory", false) {
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { roomMemory.clearAll() } }
                            .onSuccess { savedFacts = ""; learnedPreferences = emptyList(); memoryStatus = "Encrypted memory cleared." }
                            .onFailure { memoryStatus = "Memory clear failed: ${it.message ?: "unknown error"}" }
                    }
                }
            }

            if (memoryStatus.isNotBlank()) Text(memoryStatus, color = if (memoryStatus.contains("failed", true) || memoryStatus.contains("unavailable", true)) NexaRed else NexaGreen, fontSize = 11.sp)
            Spacer(Modifier.height(14.dp))
            Label("Memory & learning")
            Text("NEXA learns only explicit preference statements. Learning is stored on this device and can be paused or cleared here.", color = NexaMuted, fontSize = 11.sp)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Continuous preference learning", color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                Switch(checked = continuousLearning, onCheckedChange = {
                    continuousLearning = it
                    NexaPrefs.continuousLearningEnabled = it
                })
            }
            if (learnedPreferences.isEmpty()) {
                Text("No learned preferences yet.", color = NexaMuted, fontSize = 12.sp)
            } else {
                learnedPreferences.forEach { (preferenceKey, preferenceValue) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(preferenceValue, color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                        Text("Forget", color = NexaRed, fontSize = 11.sp, modifier = Modifier.clickable {
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        roomMemory.deleteLearnedPreference(preferenceKey)
                                        roomMemory.learnedPreferences()
                                    }
                                }.onSuccess { learnedPreferences = it }
                                 .onFailure { memoryStatus = "Preference delete failed: ${it.message ?: "unknown error"}" }
                            }
                        })
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Choice("Refresh learned", false) {
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { roomMemory.learnedPreferences() } }
                            .onSuccess { learnedPreferences = it }
                            .onFailure { memoryStatus = "Preference refresh failed: ${it.message ?: "unknown error"}" }
                    }
                }
                Choice("Clear learned", false) {
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                roomMemory.learnedPreferences().forEach { (key, _) -> roomMemory.deleteLearnedPreference(key) }
                                roomMemory.learnedPreferences()
                            }
                        }.onSuccess { learnedPreferences = it }
                         .onFailure { memoryStatus = "Preference clear failed: ${it.message ?: "unknown error"}" }
                    }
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
                "Created by PKD • NEXA Developer",
                color = NexaMuted,
                fontSize = 11.sp,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Brush.horizontalGradient(listOf(Color(0xFF7C3AED), LocalNexaAccent.current)))
                    .clickable { onSelfTest() }
                    .padding(vertical = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Self Test", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Permissions", false) { onPermissions() }
                Choice("Report", false) { onReport() }
                Choice("Settings", false) { onSettings() }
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
internal fun SelfTestScreen(onBack: () -> Unit, onClose: () -> Unit, onRequestMic: () -> Unit, tick: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var keyState by remember { mutableStateOf("Not checked") }
    var keyOk by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var refresh by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) refresh++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { refresh++ }

    LaunchedEffect(refresh, tick) {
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
        } catch (t: Throwable) {
            keyOk = false
            val name = if (t is kotlinx.coroutines.TimeoutCancellationException) "Timeout" else (t::class.simpleName ?: "Error")
            keyState = name + ": " + (t.message ?: "no detail")
        } finally {
            checking = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(NexaBackground)
            .systemBarsPadding()
            .padding(18.dp)
    ) {
        NexaGlassColorWash(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            ProfileSubHeader("Self Test", onBack, onClose)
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
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .065f), Color.White.copy(alpha = .025f))))
                        .border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 11.dp, vertical = 10.dp),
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
                            Text("Fix", color = LocalNexaAccent.current, fontSize = 11.sp)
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
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .075f), Color(0xFF10272B).copy(alpha = .55f))))
            .border(1.dp, (if (ok) NexaGreen else NexaAmber).copy(alpha = .24f), RoundedCornerShape(15.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (ok) NexaGreen else NexaAmber))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(value, color = NexaMuted, fontSize = 11.sp)
        }
        Text(if (ok) "READY" else "CHECK", color = if (ok) NexaGreen else NexaAmber, fontSize = 9.sp, fontWeight = FontWeight.Bold)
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

@OptIn(ExperimentalGetImage::class)
@Composable
private fun NexaNativeCamera(onClose: () -> Unit) {
    val context = LocalContext.current
    val accent = LocalNexaAccent.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    val visionStore = remember(context) { ai.nexa.personal.vision.NexaVisionModelStore(context) }
    var visionMode by remember { mutableStateOf("yolo") } // "yolo" | "ocr" | "auto"
    var yoloReady by remember { mutableStateOf(visionStore.isObjectDetectorReady()) }
    var ocrReady by remember { mutableStateOf(visionStore.isOcrReady()) }
    var downloadProgress by remember { mutableStateOf(0) }
    var liveBoxes by remember { mutableStateOf<List<ai.nexa.personal.vision.DetectedObjectBox>>(emptyList()) }
    var visionStatus by remember { mutableStateOf("Preparing on-device EfficientDet-Lite0 MediaPipe vision…") }
    var capturedPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var photoBoxes by remember { mutableStateOf<List<ai.nexa.personal.vision.DetectedObjectBox>>(emptyList()) }
    var ocrResult by remember { mutableStateOf<ai.nexa.personal.vision.OcrResult?>(null) }
    var photoQuestion by remember { mutableStateOf("") }
    var photoAnswer by remember { mutableStateOf("") }
    var photoBusy by remember { mutableStateOf(false) }
    val photoScope = rememberCoroutineScope()
    val photoCapture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bitmap ->
        capturedPhoto = bitmap
        photoAnswer = ""
        photoBoxes = emptyList()
        ocrResult = null
        visionStatus = if (bitmap == null) "No photo captured." else "Photo ready for EfficientDet-Lite0 / PaddleOCR or NEXA Q&A."
    }
    val galleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()?.let { bmp ->
                capturedPhoto = bmp
                photoAnswer = ""
                photoBoxes = emptyList()
                ocrResult = null
                visionStatus = "Image loaded from gallery."
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted = androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) { if (!granted) permission.launch(android.Manifest.permission.CAMERA) }
    Column(
        Modifier.fillMaxWidth()
            .nexaGlassPanel(accent = accent, secondary = LocalNexaTheme.current.secondaryColor, radius = 22.dp)
            .padding(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("NEXA VISION & OCR", color = accent, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text("✕", color = NexaText, modifier = Modifier.clickable(onClick = onClose).padding(6.dp))
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Choice("Objects (EfficientDet)", visionMode == "yolo") { visionMode = "yolo" }
            Choice("Receipt / OCR", visionMode == "ocr") { visionMode = "ocr" }
            Choice("Auto", visionMode == "auto") { visionMode = "auto" }
        }
        Spacer(Modifier.height(8.dp))
        if (!yoloReady || !ocrReady) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!yoloReady) {
                    Text(
                        "Get EfficientDet-Lite0 (4.4MB)",
                        color = accent, fontSize = 11.sp,
                        modifier = Modifier.nexaGlassRow(accent, radius = 12.dp)
                            .clickable(enabled = !photoBusy) {
                                photoBusy = true
                                downloadProgress = 5
                                photoScope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        visionStore.ensureObjectDetector { pct, msg ->
                                            photoScope.launch(Dispatchers.Main) {
                                                downloadProgress = pct
                                                visionStatus = msg
                                            }
                                        }
                                    }
                                    yoloReady = visionStore.isObjectDetectorReady()
                                    visionStatus = res.fold(
                                        { "EfficientDet-Lite0 INT8 verified (Apache-2.0)." },
                                        { "EfficientDet-Lite0 download failed: ${it.message}" }
                                    )
                                    photoBusy = false
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                if (!ocrReady) {
                    Text(
                        "Get PaddleOCRv4 (15MB)",
                        color = accent, fontSize = 11.sp,
                        modifier = Modifier.nexaGlassRow(accent, radius = 12.dp)
                            .clickable(enabled = !photoBusy) {
                                photoBusy = true
                                downloadProgress = 5
                                photoScope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        visionStore.ensureOcr { pct, msg ->
                                            photoScope.launch(Dispatchers.Main) {
                                                downloadProgress = pct
                                                visionStatus = msg
                                            }
                                        }
                                    }
                                    ocrReady = visionStore.isOcrReady()
                                    visionStatus = res.fold(
                                        { "PaddleOCRv4 verified (Apache-2.0)." },
                                        { "PaddleOCR download failed: ${it.message}" }
                                    )
                                    photoBusy = false
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            if (photoBusy && downloadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { downloadProgress / 100f },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    color = accent
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        if (granted) {
            val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
            var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
            val cameraDisposed = remember { AtomicBoolean(false) }
            val mlkitDetector = remember {
                ObjectDetection.getClient(
                    ObjectDetectorOptions.Builder()
                        .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
                        .enableMultipleObjects()
                        .enableClassification()
                        .build()
                )
            }
            val yoloDetector = remember(yoloReady) {
                if (yoloReady) {
                    visionStore.verifiedFile(ai.nexa.personal.vision.NexaVisionModelStore.EFFICIENTDET_LITE0_INT8)
                        ?.let { runCatching { ai.nexa.personal.vision.EfficientDetMediaPipeDetector(it, context) }.getOrNull() }
                } else null
            }
            DisposableEffect(yoloDetector) {
                onDispose { yoloDetector?.close() }
            }
            DisposableEffect(Unit) {
                cameraDisposed.set(false)
                onDispose {
                    cameraDisposed.set(true)
                    cameraProvider?.unbindAll()
                    mlkitDetector.close()
                    analysisExecutor.shutdown()
                }
            }
            Box(Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(14.dp))) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        }
                        val providerFuture = ProcessCameraProvider.getInstance(ctx)
                        providerFuture.addListener({
                            runCatching {
                                val provider = providerFuture.get()
                                if (cameraDisposed.get()) {
                                    provider.unbindAll()
                                    return@runCatching
                                }
                                cameraProvider = provider
                                val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
                                val analysis = ImageAnalysis.Builder()
                                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                    .build()
                                analysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                    if (cameraDisposed.get()) {
                                        imageProxy.close()
                                        return@setAnalyzer
                                    }
                                    val activeDetector = yoloDetector
                                    if (activeDetector != null && (visionMode == "yolo" || visionMode == "auto")) {
                                        try {
                                            val rawBmp = imageProxy.toBitmap()
                                            val rot = imageProxy.imageInfo.rotationDegrees
                                            val bmp = if (rot != 0) {
                                                val m = android.graphics.Matrix().apply { postRotate(rot.toFloat()) }
                                                Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, m, true).also {
                                                    if (it !== rawBmp && !rawBmp.isRecycled) rawBmp.recycle()
                                                }
                                            } else rawBmp
                                            val boxes = activeDetector.detect(bmp)
                                            if (!bmp.isRecycled) bmp.recycle()
                                            if (!cameraDisposed.get()) {
                                                liveBoxes = boxes
                                                visionStatus = if (boxes.isEmpty()) "EfficientDet-Lite0 (${activeDetector.backendName}): scanning…" else boxes.joinToString(" · ") { "${it.label} ${(it.confidence * 100).toInt()}%" }.take(110)
                                            }
                                        } catch (e: Exception) {
                                            if (!cameraDisposed.get()) visionStatus = "EfficientDet error: ${e.localizedMessage}"
                                        } finally {
                                            imageProxy.close()
                                        }
                                    } else {
                                        val mediaImage = imageProxy.image
                                        if (mediaImage == null) {
                                            imageProxy.close()
                                        } else {
                                            try {
                                                val w = imageProxy.width.toFloat().coerceAtLeast(1f)
                                                val h = imageProxy.height.toFloat().coerceAtLeast(1f)
                                                val input = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                                mlkitDetector.process(input)
                                                    .addOnSuccessListener { detected ->
                                                        if (!cameraDisposed.get()) {
                                                            liveBoxes = detected.map { obj ->
                                                                val lbl = obj.labels.firstOrNull()?.text ?: "Object"
                                                                val conf = obj.labels.firstOrNull()?.confidence ?: 0.5f
                                                                val b = obj.boundingBox
                                                                ai.nexa.personal.vision.DetectedObjectBox(
                                                                    lbl, conf,
                                                                    (b.left / w).coerceIn(0f, 1f),
                                                                    (b.top / h).coerceIn(0f, 1f),
                                                                    (b.right / w).coerceIn(0f, 1f),
                                                                    (b.bottom / h).coerceIn(0f, 1f)
                                                                )
                                                            }
                                                            visionStatus = if (detected.isEmpty()) "No object detected" else liveBoxes.joinToString(" · ") { "${it.label} ${(it.confidence * 100).toInt()}%" }.take(110)
                                                        }
                                                    }
                                                    .addOnFailureListener { error ->
                                                        if (!cameraDisposed.get()) visionStatus = "Vision analysis unavailable: ${error.localizedMessage ?: "unknown error"}"
                                                    }
                                                    .addOnCompleteListener { imageProxy.close() }
                                            } catch (error: Exception) {
                                                imageProxy.close()
                                                if (!cameraDisposed.get()) visionStatus = "Vision analysis unavailable: ${error.localizedMessage ?: "unknown error"}"
                                            }
                                        }
                                    }
                                }
                                provider.unbindAll()
                                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                            }.onFailure { error -> visionStatus = "Camera could not start: ${error.localizedMessage ?: "unknown error"}" }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    }
                )
                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                    liveBoxes.forEach { box ->
                        val l = box.left * size.width
                        val t = box.top * size.height
                        val r = box.right * size.width
                        val b = box.bottom * size.height
                        drawRect(
                            color = accent,
                            topLeft = androidx.compose.ui.geometry.Offset(l, t),
                            size = androidx.compose.ui.geometry.Size((r - l).coerceAtLeast(2f), (b - t).coerceAtLeast(2f)),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx())
                        )
                    }
                }
            }
            Text(visionStatus, color = NexaMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
            if (liveBoxes.isNotEmpty()) {
                Text(
                    "Explain detected objects with NEXA",
                    color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable {
                        val summary = liveBoxes.joinToString(", ") { "${it.label} (${(it.confidence * 100).toInt()}%)" }
                        NexaWakeService.sendText(context, "I am pointing my camera at: $summary. Briefly explain what these are.")
                    }.padding(vertical = 4.dp)
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Capture photo",
                    color = accent,
                    modifier = Modifier.nexaGlassRow(accent, radius = 12.dp)
                        .clickable(enabled = !photoBusy) { photoCapture.launch(null) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
                Text(
                    "Pick from gallery",
                    color = NexaText,
                    modifier = Modifier.nexaGlassRow(accent, radius = 12.dp)
                        .clickable(enabled = !photoBusy) { galleryPicker.launch("image/*") }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
            capturedPhoto?.let { bitmap ->
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(12.dp))) {
                    Image(bitmap.asImageBitmap(), contentDescription = "Captured photo preview", modifier = Modifier.fillMaxSize())
                    if (photoBoxes.isNotEmpty()) {
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                            photoBoxes.forEach { box ->
                                drawRect(
                                    color = accent,
                                    topLeft = androidx.compose.ui.geometry.Offset(box.left * size.width, box.top * size.height),
                                    size = androidx.compose.ui.geometry.Size(((box.right - box.left) * size.width).coerceAtLeast(2f), ((box.bottom - box.top) * size.height).coerceAtLeast(2f)),
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx())
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Detect Objects",
                        color = accent, fontSize = 11.sp,
                        modifier = Modifier.nexaGlassRow(accent, radius = 10.dp)
                            .clickable(enabled = !photoBusy) {
                                photoBusy = true
                                photoScope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val model = visionStore.ensureObjectDetector { _, msg -> visionStatus = msg }.getOrThrow()
                                            ai.nexa.personal.vision.EfficientDetMediaPipeDetector(model, context).use { it.detect(bitmap) }
                                        }
                                    }
                                    yoloReady = visionStore.isObjectDetectorReady()
                                    res.fold(
                                        onSuccess = { boxes ->
                                            photoBoxes = boxes
                                            visionStatus = if (boxes.isEmpty()) "No objects detected in photo." else boxes.joinToString(" · ") { "${it.label} ${(it.confidence * 100).toInt()}%" }
                                        },
                                        onFailure = { err ->
                                            visionStatus = "Object detection failed: ${err.message ?: "unknown error"}"
                                        }
                                    )
                                    photoBusy = false
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                    Text(
                        "Read Text (PaddleOCR)",
                        color = accent, fontSize = 11.sp,
                        modifier = Modifier.nexaGlassRow(accent, radius = 10.dp)
                            .clickable(enabled = !photoBusy) {
                                photoBusy = true
                                photoScope.launch {
                                    val res = withContext(Dispatchers.IO) {
                                        runCatching {
                                            val (det, rec, keys) = visionStore.ensureOcr { _, msg -> visionStatus = msg }.getOrThrow()
                                            ai.nexa.personal.vision.PaddleOcrEngine(det, rec, keys).use { it.recognize(bitmap) }
                                        }
                                    }
                                    ocrReady = visionStore.isOcrReady()
                                    res.fold(
                                        onSuccess = { ocr ->
                                            ocrResult = ocr
                                            visionStatus = if (ocr.fullText.isBlank()) "No readable text found." else "OCR extracted ${ocr.blocks.size} line(s) (${(ocr.averageConfidence * 100).toInt()}% conf)."
                                        },
                                        onFailure = { err ->
                                            visionStatus = "OCR failed: ${err.message ?: "unknown error"}"
                                        }
                                    )
                                    photoBusy = false
                                }
                            }.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
                ocrResult?.takeIf { it.fullText.isNotBlank() }?.let { ocr ->
                    Spacer(Modifier.height(6.dp))
                    Column(Modifier.fillMaxWidth().nexaGlassRow(accent, selected = true, radius = 12.dp).padding(10.dp)) {
                        Text("Extracted Text (${(ocr.averageConfidence * 100).toInt()}% confidence)", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        Text(ocr.fullText, color = NexaText, fontSize = 12.sp, modifier = Modifier.padding(vertical = 4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Copy", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                clipboard.setText(androidx.compose.ui.text.AnnotatedString(ocr.fullText))
                                visionStatus = "Copied extracted text."
                            }.padding(4.dp))
                            Text("Share", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, ocr.fullText)
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(Intent.createChooser(share, "Share extracted text"))
                            }.padding(4.dp))
                            Text("Ask NEXA about text", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                                val q = photoQuestion.ifBlank { "Summarize this receipt or document and highlight key details:" }
                                NexaWakeService.sendText(context, "$q\n\n${ocr.fullText}")
                            }.padding(4.dp))
                        }
                    }
                }
                OutlinedTextField(
                    value = photoQuestion,
                    onValueChange = { photoQuestion = it.take(1200) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("What would you like to know?") },
                    placeholder = { Text("Describe this photo or ask about the receipt…") },
                    minLines = 2
                )
                Text(if (photoBusy) "Analysing photo…" else "Ask NEXA", color = if (photoBusy) NexaMuted else accent,
                    modifier = Modifier.clickable(enabled = !photoBusy) {
                        photoBusy = true
                        photoAnswer = ""
                        photoScope.launch {
                            val answer = withContext(Dispatchers.IO) {
                                val ratio = minOf(1f, 1280f / maxOf(bitmap.width, bitmap.height))
                                val scaled = if (ratio < 1f) Bitmap.createScaledBitmap(
                                    bitmap, (bitmap.width * ratio).toInt().coerceAtLeast(1),
                                    (bitmap.height * ratio).toInt().coerceAtLeast(1), true
                                ) else bitmap
                                val stream = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 82, stream)
                                if (scaled !== bitmap) scaled.recycle()
                                ai.nexa.personal.ai.NexaAiClient.askWithImage(
                                    context, photoQuestion, stream.toByteArray(), "en"
                                )
                            }
                            photoAnswer = answer ?: ai.nexa.personal.ai.NexaAiClient.lastError
                                ?: "Photo analysis failed. Please try again."
                            photoBusy = false
                        }
                    }.padding(12.dp))
                if (photoAnswer.isNotBlank()) {
                    Text(photoAnswer, color = NexaText, fontSize = 12.sp, modifier = Modifier.padding(8.dp))
                }
            }
        } else {
            Text("Camera permission is required for live vision.", color = NexaMuted, fontSize = 12.sp)
            Text("Grant camera permission", color = accent, modifier = Modifier.clickable { permission.launch(android.Manifest.permission.CAMERA) }.padding(8.dp))
        }
    }
}

/** NEXA automations: native offline controls plus explicitly-confirmed external actions. */
@Composable
internal fun NexaAutomationsPanel(onClose: () -> Unit) {
    val context = LocalContext.current
    val routineScope = rememberCoroutineScope()
    var routineName by remember { mutableStateOf("") }
    var routineSteps by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var routines by remember { mutableStateOf(NexaPrefs.routineList) }
    var routineJob by remember { mutableStateOf<Job?>(null) }
    var routineRunReport by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedTab by remember { mutableStateOf("Automations") }
    var smartRuleName by remember { mutableStateOf("") }
    var smartThreshold by remember { mutableStateOf("30") }
    var smartTrigger by remember { mutableStateOf(ai.nexa.personal.ai.NexaAutomationRules.BATTERY_BELOW) }
    var smartAction by remember { mutableStateOf("Mute media") }
    var smartRules by remember { mutableStateOf(NexaPrefs.smartRuleList) }
    var historyRevision by remember { mutableStateOf(0) }
    var showNativeCamera by remember { mutableStateOf(false) }
    SheetScrim(onClose = onClose) {
        GlassCard(modifier = Modifier.fillMaxWidth(0.94f), accent = LocalNexaAccent.current) {
            Column(Modifier.heightIn(max = 680.dp).verticalScroll(rememberScrollState())) {
                SheetHeader("NEXA Mission Studio", LocalNexaAccent.current, onClose)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(19.dp))
                    .background(Brush.linearGradient(listOf(LocalNexaAccent.current.copy(alpha = .18f), Color(0xFF112B30).copy(alpha = .88f), Color.White.copy(alpha = .025f))))
                    .border(1.dp, LocalNexaAccent.current.copy(alpha = .24f), RoundedCornerShape(19.dp)).padding(14.dp)) {
                    Text("AUTOMATE YOUR DAY", color = LocalNexaAccent.current, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(5.dp))
                    Text("One command. Multiple actions.", color = NexaText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text("Use voice commands, build routines and manage your local AI tools.", color = NexaMuted, fontSize = 11.sp)
                }
                Spacer(Modifier.height(10.dp))
                Text("Say “Hey NEXA” and give a command. English, Hindi and Hinglish are supported by the offline command router.", color = NexaMuted, fontSize = 12.sp)
                Spacer(Modifier.height(14.dp))
                Text("Settings, automations and tools", color = NexaMuted, fontSize = 11.sp)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Control Center", "Automations", "Tools", "Routines", "Local Brain").forEach { tab ->
                        Box(Modifier.clip(RoundedCornerShape(22.dp))
                            .background(if (selectedTab == tab) Brush.linearGradient(listOf(LocalNexaAccent.current, Color(0xFF0E9FAF))) else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.075f), Color.White.copy(alpha = 0.035f))))
                            .border(1.dp, if (selectedTab == tab) LocalNexaAccent.current else Color.White.copy(alpha = 0.10f), RoundedCornerShape(22.dp))
                            .clickable { selectedTab = tab }.padding(horizontal = 12.dp, vertical = 9.dp)) {
                            Text(tab, color = if (selectedTab == tab) Color(0xFF071317) else NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                if (selectedTab == "Control Center") {
                    val controlAccent = LocalNexaAccent.current
                    Text("DEVICE CONTROL CENTER", color = controlAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Text("Quick access to your phone's system controls", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text("NEXA opens the relevant Android settings page. System-level changes remain under your control and are confirmed on your device.", color = NexaMuted, fontSize = 11.sp)
                    val controlShortcuts = listOf(
                        "Wi-Fi" to Intent(android.provider.Settings.ACTION_WIFI_SETTINGS),
                        "Bluetooth" to Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS),
                        "Display" to Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS),
                        "Sound" to Intent(android.provider.Settings.ACTION_SOUND_SETTINGS),
                        "Battery" to Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS),
                        "Privacy" to Intent(android.provider.Settings.ACTION_PRIVACY_SETTINGS),
                        "Location" to Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS),
                        "Notifications" to Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
                        "App permissions" to Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + context.packageName)),
                        "Accessibility" to Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),
                        "Storage" to Intent(android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
                        "Network" to Intent(android.provider.Settings.ACTION_WIRELESS_SETTINGS)
                    )
                    controlShortcuts.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (label, intent) ->
                                Column(
                                    Modifier.weight(1f).padding(vertical = 4.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Brush.linearGradient(listOf(controlAccent.copy(alpha = .13f), Color.White.copy(alpha = .045f))))
                                        .border(1.dp, controlAccent.copy(alpha = .22f), RoundedCornerShape(14.dp))
                                        .clickable { status = launchNexaTool(context, intent) }
                                        .padding(12.dp)
                                ) {
                                    Text(label, color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Open system settings", color = NexaMuted, fontSize = 10.sp)
                                }
                            }
                            if (pair.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("NEXA ACCESS", color = controlAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    Text("Screen reading and screen control require Android Accessibility access. Review or enable them in system settings.", color = NexaMuted, fontSize = 11.sp)
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp))
                        .background(controlAccent.copy(alpha = .14f))
                        .border(1.dp, controlAccent.copy(alpha = .28f), RoundedCornerShape(13.dp))
                        .clickable { NexaPerms.openAccessibility(context) }.padding(12.dp),
                        contentAlignment = Alignment.Center) {
                        Text("Manage accessibility access", color = NexaText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                    }
                }
                if (selectedTab == "Automations") {
                LaunchedEffect(smartRules) { ai.nexa.personal.service.NexaSmartRuleScheduler.sync(context) }
                val ruleAccent = LocalNexaAccent.current
                Text("SMART AUTOMATION ENGINE", color = ruleAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text("Build event-based phone automations", color = NexaText, fontWeight = FontWeight.SemiBold)
                Text("Choose a device event, set a condition where needed, and select a local action. Rules run on this phone; Android may defer background checks, and only safe audio actions execute automatically.", color = NexaMuted, fontSize = 11.sp)
                OutlinedTextField(value = smartRuleName, onValueChange = { smartRuleName = it.take(40) }, label = { Text("Automation name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("WHEN THIS HAPPENS", color = ruleAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                val triggerOptions = listOf(
                    ai.nexa.personal.ai.NexaAutomationRules.BATTERY_BELOW to "Battery below",
                    ai.nexa.personal.ai.NexaAutomationRules.BATTERY_ABOVE to "Battery above",
                    ai.nexa.personal.ai.NexaAutomationRules.CHARGING to "Starts charging",
                    ai.nexa.personal.ai.NexaAutomationRules.UNPLUGGED to "Unplugged"
                )
                triggerOptions.chunked(2).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { (value, label) ->
                            val selected = smartTrigger == value
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .background(if (selected) ruleAccent.copy(alpha = .18f) else Color.White.copy(alpha = .04f))
                                .border(1.dp, if (selected) ruleAccent.copy(alpha = .52f) else Color.White.copy(alpha = .08f), RoundedCornerShape(12.dp))
                                .clickable { smartTrigger = value }.padding(10.dp), contentAlignment = Alignment.Center) {
                                Text(label, color = if (selected) ruleAccent else NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                if (smartTrigger == ai.nexa.personal.ai.NexaAutomationRules.BATTERY_BELOW ||
                    smartTrigger == ai.nexa.personal.ai.NexaAutomationRules.BATTERY_ABOVE) {
                    OutlinedTextField(value = smartThreshold, onValueChange = { smartThreshold = it.filter(Char::isDigit).take(3) },
                        label = { Text(if (smartTrigger == ai.nexa.personal.ai.NexaAutomationRules.BATTERY_BELOW) "Battery threshold below (%)" else "Battery threshold above (%)") },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                Text("THEN DO THIS", color = ruleAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
                ai.nexa.personal.ai.NexaAutomationRules.actions.chunked(2).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { action ->
                            val selected = smartAction == action
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                .background(if (selected) ruleAccent.copy(alpha = .18f) else Color.White.copy(alpha = .04f))
                                .border(1.dp, if (selected) ruleAccent.copy(alpha = .52f) else Color.White.copy(alpha = .08f), RoundedCornerShape(12.dp))
                                .clickable { smartAction = action }.padding(10.dp), contentAlignment = Alignment.Center) {
                                Text(action, color = if (selected) ruleAccent else NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().padding(top = 10.dp).clip(RoundedCornerShape(13.dp))
                    .background(ruleAccent.copy(alpha = .16f))
                    .border(1.dp, ruleAccent.copy(alpha = .34f), RoundedCornerShape(13.dp))
                    .clickable {
                        val threshold = smartThreshold.toIntOrNull()
                        val needsThreshold = smartTrigger == ai.nexa.personal.ai.NexaAutomationRules.BATTERY_BELOW ||
                            smartTrigger == ai.nexa.personal.ai.NexaAutomationRules.BATTERY_ABOVE
                        val encoded = ai.nexa.personal.ai.NexaAutomationRules.encode(smartRuleName, smartTrigger,
                            if (needsThreshold) threshold else null, smartAction)
                        when {
                            smartRuleName.isBlank() -> status = "Enter an automation name."
                            needsThreshold && (threshold == null || threshold !in 1..99) -> status = "Enter a battery threshold from 1 to 99."
                            smartRules.any { ai.nexa.personal.ai.NexaAutomationRules.parse(it)?.name?.equals(smartRuleName.trim(), true) == true } -> status = "An automation with this name already exists."
                            encoded == null -> status = "This automation configuration is invalid."
                            else -> {
                                smartRules = (smartRules + encoded).takeLast(30)
                                NexaPrefs.smartRuleList = smartRules
                                ai.nexa.personal.service.NexaSmartRuleScheduler.sync(context)
                                smartRuleName = ""
                                status = "Automation saved on this device."
                            }
                        }
                    }.padding(12.dp), contentAlignment = Alignment.Center) {
                    Text("Save automation", color = NexaText, fontWeight = FontWeight.SemiBold)
                }
                val executionHistory = remember(historyRevision) { NexaPrefs.smartRuleHistory.reversed() }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("RECENT EXECUTION HISTORY", color = ruleAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f))
                    Text("Refresh", color = ruleAccent, fontSize = 10.sp, modifier = Modifier.clickable {
                        historyRevision++
                    }.padding(6.dp))
                }
                if (executionHistory.isEmpty()) {
                    Text("No automation runs recorded yet.", color = NexaMuted, fontSize = 11.sp)
                } else {
                    executionHistory.take(8).forEach { record ->
                        val parts = record.split("|", limit = 4)
                        if (parts.size == 4) {
                            val timeLabel = runCatching {
                                java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT)
                                    .format(java.util.Date(parts[0].toLong()))
                            }.getOrDefault("Recent")
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(parts[1], color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                    Text("$timeLabel · ${parts[3]}", color = NexaMuted, fontSize = 9.sp, maxLines = 2)
                                }
                                Text(parts[2].uppercase(), color = if (parts[2] == "success") Color(0xFF63D9A0) else NexaAmber,
                                    fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Text("Clear history", color = NexaMuted, fontSize = 10.sp, modifier = Modifier.clickable {
                        NexaPrefs.smartRuleHistory = emptyList()
                        historyRevision++
                        status = "Automation history cleared."
                    }.padding(vertical = 6.dp))
                }
                if (smartRules.isNotEmpty()) {
                    Text("SAVED AUTOMATIONS · BACKGROUND EVALUATION", color = ruleAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 12.dp))
                    smartRules.forEach { encoded ->
                        val rule = ai.nexa.personal.ai.NexaAutomationRules.parse(encoded)
                        if (rule != null) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(13.dp)).background(Color.White.copy(alpha = .045f))
                                .border(1.dp, ruleAccent.copy(alpha = .14f), RoundedCornerShape(13.dp))
                                .padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(rule.name, color = NexaText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                    Text("IF ${rule.conditionLabel()} THEN ${rule.action}", color = NexaMuted, fontSize = 10.sp)
                                }
                                Text("Check", color = ruleAccent, fontSize = 10.sp, modifier = Modifier.clickable {
                                    val battery = context.getSystemService(android.content.Context.BATTERY_SERVICE) as android.os.BatteryManager
                                    val level = battery.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                                    val sticky = runCatching { context.registerReceiver(null, android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
                                    val state = sticky?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) ?: -1
                                    val charging = state == android.os.BatteryManager.BATTERY_STATUS_CHARGING || state == android.os.BatteryManager.BATTERY_STATUS_FULL
                                    val pluggedFlags = sticky?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, -1) ?: -1
                                    val plugged = pluggedFlags > 0
                                    val matches = ai.nexa.personal.ai.NexaAutomationRules.matches(rule,
                                        ai.nexa.personal.ai.NexaRuleSnapshot(level, charging, plugged))
                                    if (!matches) status = "Condition not met. Battery: $level%; charging: $charging; plugged in: $plugged."
                                    else {
                                        val result = runCatching { ai.nexa.personal.ai.NexaAutomation.route(context, rule.action) }.getOrNull()
                                        status = result ?: "Condition matched, but the action is unsupported."
                                    }
                                }.padding(horizontal = 6.dp, vertical = 8.dp))
                                Text("×", color = NexaAmber, modifier = Modifier.clickable {
                                    smartRules = smartRules.filterNot { it == encoded }
                                    NexaPrefs.smartRuleList = smartRules
                                    NexaPrefs.smartRuleFiredList = NexaPrefs.smartRuleFiredList.filterNot { it == encoded }
                                    ai.nexa.personal.service.NexaSmartRuleScheduler.sync(context)
                                }.padding(6.dp))
                            }
                        }
                    }
                }
                if (status.isNotBlank()) Text(status, color = ruleAccent, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
                Text("On this phone · Local", color = LocalNexaAccent.current, fontWeight = FontWeight.SemiBold)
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
                }
                if (showNativeCamera) NexaNativeCamera { showNativeCamera = false }
                if (selectedTab == "Tools") {
                Text("TOOLS", color = LocalNexaAccent.current, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(15.dp))
                    .background(LocalNexaAccent.current.copy(alpha = .10f))
                    .border(1.dp, LocalNexaAccent.current.copy(alpha = .28f), RoundedCornerShape(15.dp))
                    .clickable { showNativeCamera = true }.padding(12.dp)) {
                    Text("NEXA LIVE CAMERA", color = LocalNexaAccent.current, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Text("Open native in-app camera preview", color = NexaMuted, fontSize = 10.sp)
                }
                NexaQuickTools(context) { status = it }
                Spacer(Modifier.height(14.dp))
                }
                if (selectedTab == "Routines") {
                Text("AUTOMATIONS", color = LocalNexaAccent.current, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text("Smart routine templates", color = NexaText, fontWeight = FontWeight.SemiBold)
                Text("Add a ready-made routine, then review its steps before running. Actions stay on-device and unsupported steps are reported.", color = NexaMuted, fontSize = 11.sp)
                val smartTemplates = listOf(
                    "Good Morning" to listOf("What time is it?", "What is today's date?", "How much battery is left?", "Open Calendar"),
                    "Focus Time" to listOf("Mute media", "Volume 20 percent", "Open Calendar"),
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
                        Modifier.fillMaxWidth().padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .075f), Color(0xFF10272B).copy(alpha = .55f))))
                            .border(1.dp, LocalNexaAccent.current.copy(alpha = .18f), RoundedCornerShape(16.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(templateName, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(steps.joinToString(" · "), color = NexaMuted, fontSize = 10.sp, maxLines = 2)
                        }
                        Text("Add", color = LocalNexaAccent.current, modifier = Modifier.clickable {
                            val encoded = steps.joinToString(";;")
                            NexaPrefs.routineList = (NexaPrefs.routineList.filterNot { it.substringBefore('|').equals(templateName, true) } + "$templateName|$encoded").takeLast(30)
                            routines = NexaPrefs.routineList
                            status = "$templateName template added. Review steps before running."
                        }.padding(8.dp))
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("ROUTINES", color = LocalNexaAccent.current, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text("Routines", color = NexaText, fontWeight = FontWeight.SemiBold)
                Text("Create a routine with a name and simple phone actions. Say “run good night” to execute it.", color = NexaMuted, fontSize = 12.sp)
                OutlinedTextField(value = routineName, onValueChange = { routineName = it }, label = { Text("Routine name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(value = routineSteps, onValueChange = { routineSteps = it }, label = { Text("Steps, separated by commas") }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(LocalNexaAccent.current.copy(alpha = 0.15f)).clickable {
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
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .065f), Color.White.copy(alpha = .025f))))
                            .border(1.dp, LocalNexaAccent.current.copy(alpha = .16f), RoundedCornerShape(15.dp))
                            .padding(horizontal = 11.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(name, color = NexaText, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(if (routineJob?.isActive == true) "Running…" else "Run", color = LocalNexaAccent.current,
                                modifier = Modifier.clickable(enabled = routineJob?.isActive != true) {
                                    val steps = saved.substringAfter('|', "").split(";;").map { it.trim() }.filter { it.isNotBlank() }
                                    if (steps.isEmpty()) {
                                        routineRunReport = listOf("Failed · Routine has no steps.")
                                        status = "Routine could not start."
                                    } else {
                                        routineRunReport = emptyList()
                                        status = "Running $name…"
                                        routineJob = routineScope.launch {
                                            val report = mutableListOf<String>()
                                            try {
                                                steps.forEachIndexed { index, step ->
                                                    val result = runCatching {
                                                        ai.nexa.personal.ai.NexaAutomation.route(context, step)
                                                    }.getOrElse { error ->
                                                        report += "${index + 1}. Failed · $step — ${error.message ?: "Action error"}"
                                                        return@forEachIndexed
                                                    }
                                                    if (result == null) {
                                                        report += "${index + 1}. Unsupported · $step"
                                                    } else {
                                                        val lower = result.lowercase()
                                                        val failed = listOf("could not", "couldn't", "not available", "not installed", "permission or hardware", "valid alarm").any(lower::contains)
                                                        report += "${index + 1}. ${if (failed) "Failed" else "Completed"} · $step — $result"
                                                    }
                                                    routineRunReport = report.toList()
                                                    delay(250)
                                                }
                                                val completed = report.count { it.contains(". Completed ·") }
                                                val failed = report.count { it.contains(". Failed ·") }
                                                val unsupported = report.count { it.contains(". Unsupported ·") }
                                                status = "Routine finished · $completed completed · $failed failed · $unsupported unsupported."
                                            } finally {
                                                routineJob = null
                                            }
                                        }
                                    }
                                })
                            if (routineJob?.isActive == true) {
                                Spacer(Modifier.width(8.dp))
                                Text("Stop", color = NexaAmber, modifier = Modifier.clickable {
                                    routineJob?.cancel()
                                    routineJob = null
                                    status = "Routine stopped. Completed steps were not rolled back."
                                })
                            }
                            Spacer(Modifier.width(14.dp))
                            Text("Delete", color = NexaAmber, modifier = Modifier.clickable {
                                NexaPrefs.routineList = NexaPrefs.routineList.filterNot { it == saved }
                                routines = NexaPrefs.routineList
                                status = "Routine deleted."
                            })
                        }
                    }
                    if (routineRunReport.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        routineRunReport.forEach { line ->
                            Text(line, color = when {
                                line.contains(". Failed ·") -> NexaRed
                                line.contains(". Unsupported ·") -> NexaAmber
                                else -> NexaGreen
                            }, fontSize = 10.sp, modifier = Modifier.padding(vertical = 2.dp))
                        }
                    }
                }
                }
                Spacer(Modifier.height(12.dp))
                Spacer(Modifier.height(16.dp))
                if (selectedTab == "Local Brain") {
                Text("LOCAL BRAIN", color = LocalNexaAccent.current, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text("Local Brain · On this phone", color = LocalNexaAccent.current, fontWeight = FontWeight.SemiBold)
                Text("Import a GGUF model. NEXA stores it privately and runs it with embedded llama.cpp; no Ollama server is required.", color = NexaMuted, fontSize = 12.sp)
                NexaLocalModelManagerPanel()
                Spacer(Modifier.height(12.dp))
                }
                if (selectedTab == "Automations") {
                    Text("Tasks with your OK", color = NexaText, fontWeight = FontWeight.SemiBold)
                    Text("WhatsApp messages open a draft; calls open the dialler; ticket searches open a browser. NEXA never sends, calls or pays without your confirmation.", color = NexaMuted, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    Text("With Gemini / online AI", color = NexaText, fontWeight = FontWeight.SemiBold)
                    Text("Songs, screen questions, research and reminders can use connected services. Internet and configured provider access may be required.", color = NexaMuted, fontSize = 12.sp)
                }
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
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LocalNexaAccent.current.copy(alpha = 0.15f)).clickable(enabled = !importing) {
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
                    Text(if (selected == model.file.absolutePath) "Selected" else "Use", color = LocalNexaAccent.current, modifier = Modifier.clickable {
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


/* ------------------------------------------------------------------ permissions: real Android permission state */
@Composable
internal fun PermissionsScreen(onBack: () -> Unit, onClose: () -> Unit, tick: Int, onRefresh: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) onRefresh() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onRefresh() }
    Box(Modifier.fillMaxSize().background(NexaBackground)) {
        NexaGlassColorWash(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(18.dp).verticalScroll(rememberScrollState())) {
        ProfileSubHeader("Permissions", onBack, onClose)
        Spacer(Modifier.height(8.dp))
        val profilePermissionIds = setOf("overlay", "mic", "notifications", "battery", "accessibility", "notif_access", "phone", "contacts", "exact")
        val items = NexaPerms.items().filter { it.id in profilePermissionIds }
        val allowed = items.count { NexaPerms.allowed(context, it.id) }
        Text("Permission checkup · $allowed/${items.size} allowed", color = NexaMuted, fontSize = 12.sp)
        Spacer(Modifier.height(12.dp))
        items.forEach { item ->
            val granted = NexaPerms.allowed(context, item.id)
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(Brush.linearGradient(listOf(Color.White.copy(alpha = .075f), Color(0xFF10272B).copy(alpha = .55f))))
                .border(1.dp, LocalNexaAccent.current.copy(alpha = .18f), RoundedCornerShape(15.dp))
                .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.label, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (granted) "Granted by Android" else "Not granted · Android controls this permission", color = NexaMuted, fontSize = 10.sp)
                }
                Text(if (granted) "Allowed ✓" else "Fix", color = if (granted) NexaGreen else LocalNexaAccent.current,
                    modifier = Modifier.clickable(enabled = !granted) {
                        val runtime = item.runtime
                        if (runtime != null) launcher.launch(arrayOf(runtime)) else NexaPerms.fix(context, item.id)
                    }.padding(8.dp), fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        Choice("Refresh status", false) { onRefresh() }
        Text("Special access may open Android Settings. NEXA does not mark a permission as granted until Android confirms it.",
            color = NexaMuted, fontSize = 10.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

/* ------------------------------------------------------------------ report: local draft only until a reporting service is configured */
@Composable
internal fun ReportScreen(onBack: () -> Unit, onClose: () -> Unit) {
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().background(NexaBackground)) {
        NexaGlassColorWash(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(18.dp).verticalScroll(rememberScrollState())) {
        ProfileSubHeader("Report", onBack, onClose)
        Spacer(Modifier.height(12.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Brush.linearGradient(listOf(LocalNexaAccent.current.copy(alpha = .16f), Color.White.copy(alpha = .035f))))
            .border(1.dp, LocalNexaAccent.current.copy(alpha = .20f), RoundedCornerShape(18.dp)).padding(14.dp)) {
            Text("HELP IMPROVE NEXA", color = LocalNexaAccent.current, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(5.dp))
            Text("Tell us what happened.", color = NexaText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text("Your report stays a local draft until a reporting service is configured.", color = NexaMuted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(12.dp))
        Label("Title · 3 to 100 characters")
        OutlinedTextField(value = title, onValueChange = { if (it.length <= 100) { title = it; status = "" } },
            modifier = Modifier.fillMaxWidth(), placeholder = { Text("Where is the problem?") }, singleLine = true)
        Text("${title.length}/100", color = NexaMuted, fontSize = 10.sp)
        Spacer(Modifier.height(12.dp))
        Label("Description · 10 to 2000 characters")
        OutlinedTextField(value = description, onValueChange = { if (it.length <= 2000) { description = it; status = "" } },
            modifier = Modifier.fillMaxWidth().heightIn(min = 130.dp), placeholder = { Text("Describe in detail how the problem happened") })
        Text("${description.length}/2000", color = NexaMuted, fontSize = 10.sp)
        Spacer(Modifier.height(12.dp))
        Choice("Save report draft", false) {
            status = when {
                title.trim().length !in 3..100 -> "Title must contain 3–100 characters."
                description.trim().length !in 10..2000 -> "Description must contain 10–2000 characters."
                else -> "Draft validated. No report server is configured, so nothing has been sent."
            }
        }
        if (status.isNotBlank()) Text(status, color = NexaAmber, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun ProfileSubHeader(title: String, onBack: () -> Unit, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.07f)).border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape).clickable { onBack() }, contentAlignment = Alignment.Center) { Text("←", color = NexaText, fontSize = 22.sp) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(title, color = NexaText, fontSize = 20.sp, fontWeight = FontWeight.SemiBold); Text("Profile & Memory", color = NexaMuted, fontSize = 11.sp) }
        Box(Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.07f)).border(1.dp, Color.White.copy(alpha = 0.10f), CircleShape).clickable { onClose() }, contentAlignment = Alignment.Center) { Text("×", color = NexaText, fontSize = 25.sp) }
    }
}

@Composable
internal fun ProfileSettingsScreen(
    onBack: () -> Unit,
    onClose: () -> Unit,
    onRunAgain: () -> Unit,
    onFeedback: () -> Unit,
    onSavedMemory: () -> Unit,
    onReminders: () -> Unit,
    onSignIn: () -> Unit = {},
    onReplayOnboarding: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val roomMemory = remember(context) { ai.nexa.personal.memory.room.RoomBackedNexaMemory(context) }
    val authState by ai.nexa.personal.auth.NexaAuthManager.authState.collectAsState()
    var savedCount by remember { mutableStateOf(0) }
    var memoryStatus by remember { mutableStateOf("") }
    var accountStatus by remember { mutableStateOf("") }
    var accountBusy by remember { mutableStateOf(false) }
    var showDeleteDialog by remember { mutableStateOf(false) }
    var deleteLocalToo by remember { mutableStateOf(false) }
    var deleteReauthPassword by remember { mutableStateOf("") }
    var needsPasswordReauth by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        ai.nexa.personal.auth.NexaAuthManager.ensureInitialized(context)
    }
    LaunchedEffect(roomMemory, authState.uid) {
        try {
            savedCount = withContext(Dispatchers.IO) {
                roomMemory.factsList().size + roomMemory.learnedPreferences().size
            }
        } catch (error: Exception) {
            memoryStatus = "Encrypted memory unavailable: ${error.message ?: "unknown error"}"
        }
    }
    var showHeard by remember { mutableStateOf(NexaPrefs.showWhatNexaHeard) }
    var bubbleMinutes by remember { mutableStateOf(NexaPrefs.bubbleAutoCloseMinutes) }
    val apiKeySaved = NexaPrefs.geminiKey.isNotBlank() || NexaPrefs.sessionKey.isNotBlank()
    val memory = NexaPrefs.memoryText.trim()
    val memoryPreview = if (memory.isBlank()) "None" else memory.take(40)
    val reminders = NexaPrefs.reminderList
    Box(Modifier.fillMaxSize().background(NexaBackground)) {
        NexaGlassColorWash(Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 18.dp, vertical = 14.dp).verticalScroll(rememberScrollState())) {
        ProfileSubHeader("Settings", onBack, onClose)
        Text("Account, keys, memory and permissions", color = NexaMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp, bottom = 14.dp))
        SettingsInfoCard {
            if (authState.isSignedIn) {
                val providerLabel = if (authState.provider == ai.nexa.personal.auth.AuthProviderKind.GOOGLE) "Google" else "Email"
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Account", color = NexaText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(providerLabel, color = NexaMuted, fontSize = 12.sp)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    authState.email.ifBlank { authState.displayName.ifBlank { "Signed-in user" } },
                    color = NexaText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        if (authState.lastSyncedAtMs > 0L) {
                            "Backup: Synced at ${ai.nexa.personal.auth.NexaAuthManager.formatSyncTime(authState.lastSyncedAtMs)}"
                        } else {
                            "Backup: Not synced yet"
                        },
                        color = NexaMuted,
                        fontSize = 12.sp
                    )
                    Text(
                        if (accountBusy) "Syncing…" else "Sync now",
                        color = LocalNexaAccent.current,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable(enabled = !accountBusy) {
                            accountBusy = true
                            accountStatus = ""
                            NexaPrefs.cloudSyncEnabled = true
                            scope.launch {
                                val res = ai.nexa.personal.auth.NexaFirestoreSync.syncNow(context)
                                accountStatus = when (res) {
                                    is ai.nexa.personal.auth.SyncResult.Success -> ""
                                    is ai.nexa.personal.auth.SyncResult.OfflineOrDisabled -> res.message
                                    is ai.nexa.personal.auth.SyncResult.Error -> res.message
                                }
                                accountBusy = false
                            }
                        }
                    )
                }
                if (accountStatus.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text(accountStatus, color = NexaMuted, fontSize = 11.sp)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                            .clickable(enabled = !accountBusy) {
                                ai.nexa.personal.auth.NexaAuthManager.signOut(context)
                                accountStatus = "Signed out. Local encrypted memory preserved."
                            }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("↪ Sign out", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                    Text(
                        "Delete account",
                        color = NexaRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier
                            .clickable(enabled = !accountBusy) {
                                deleteLocalToo = false
                                deleteReauthPassword = ""
                                needsPasswordReauth = false
                                showDeleteDialog = true
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    )
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SettingsStatusIcon("◉")
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Local account", color = NexaText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(NexaPrefs.userName.ifBlank { "Profile stored on this device" }, color = NexaMuted, fontSize = 12.sp)
                        Text("Not signed in to a cloud account.", color = NexaMuted, fontSize = 10.sp)
                    }
                    Text(
                        "Sign in",
                        color = LocalNexaAccent.current,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(LocalNexaAccent.current.copy(alpha = 0.16f))
                            .clickable { onSignIn() }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
        if (showDeleteDialog) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { if (!accountBusy) showDeleteDialog = false },
                title = { Text("Delete cloud account?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "This permanently deletes your Firebase account (${authState.email}) and cloud backup metadata.",
                            fontSize = 13.sp
                        )
                        Row(
                            Modifier.fillMaxWidth().clickable { deleteLocalToo = !deleteLocalToo },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            androidx.compose.material3.Checkbox(checked = deleteLocalToo, onCheckedChange = { deleteLocalToo = it })
                            Spacer(Modifier.width(6.dp))
                            Text("Also delete local encrypted memory & profile", fontSize = 12.sp)
                        }
                        if (needsPasswordReauth && authState.provider == ai.nexa.personal.auth.AuthProviderKind.EMAIL) {
                            androidx.compose.material3.OutlinedTextField(
                                value = deleteReauthPassword,
                                onValueChange = { deleteReauthPassword = it },
                                label = { Text("Confirm password") },
                                singleLine = true,
                                visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (accountStatus.isNotBlank()) {
                            Text(accountStatus, color = NexaRed, fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        enabled = !accountBusy,
                        onClick = {
                            accountBusy = true
                            accountStatus = ""
                            scope.launch {
                                when (val res = ai.nexa.personal.auth.NexaAuthManager.deleteAccount(
                                    activityContext = context,
                                    reauthPassword = deleteReauthPassword.takeIf { it.isNotBlank() },
                                    deleteLocalMemory = deleteLocalToo
                                )) {
                                    is ai.nexa.personal.auth.AuthResult.Notice -> {
                                        showDeleteDialog = false
                                        accountStatus = res.message
                                    }
                                    is ai.nexa.personal.auth.AuthResult.Success -> {
                                        showDeleteDialog = false
                                        accountStatus = "Account deleted."
                                    }
                                    is ai.nexa.personal.auth.AuthResult.Error -> {
                                        if (res.requiresRecentLogin) needsPasswordReauth = true
                                        accountStatus = res.message
                                    }
                                }
                                accountBusy = false
                            }
                        }
                    ) { Text(if (accountBusy) "Deleting…" else "Delete", color = NexaRed) }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(
                        enabled = !accountBusy,
                        onClick = { showDeleteDialog = false }
                    ) { Text("Cancel") }
                }
            )
        }
        SettingsInfoCard { Row(verticalAlignment = Alignment.CenterVertically) { SettingsStatusIcon("✓"); Spacer(Modifier.width(12.dp)); Column { Text("API Key", color = NexaText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(if (apiKeySaved) "API key saved" else "No API key saved", color = NexaMuted, fontSize = 13.sp) } } }
        SettingsInfoCard {
            Row(verticalAlignment = Alignment.CenterVertically) { SettingsStatusIcon("✓"); Spacer(Modifier.width(12.dp)); Text("Memory & Profile", color = NexaText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f)); Text("Saved in storage", color = NexaMuted, fontSize = 11.sp) }
            Spacer(Modifier.height(12.dp))
            Text("Saved first name: ${NexaPrefs.firstName.ifBlank { NexaPrefs.userName.substringBefore(' ').ifBlank { "None" } }}", color = NexaText, fontSize = 14.sp)
            Text("Memory (first 40 chars): “$memoryPreview”", color = NexaMuted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Text("✓ Added to system instruction for voice session", color = NexaGreen, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
        }
        if (memoryStatus.isNotBlank()) Text(memoryStatus, color = NexaRed, fontSize = 11.sp)
        SettingsActionCard("🧠", "Saved by NEXA", "Things NEXA remembers for you", savedCount, onSavedMemory)
        SettingsActionCard("🔔", "Reminders", "Your upcoming reminders", reminders.size, onReminders)
        SettingsInfoCard { Row(verticalAlignment = Alignment.CenterVertically) { Text("🎙", fontSize = 22.sp); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text("Show what NEXA heard", color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Text("Show recognized speech briefly under orb (RAM only)", color = NexaMuted, fontSize = 11.sp) }; Switch(checked = showHeard, onCheckedChange = { showHeard = it; NexaPrefs.showWhatNexaHeard = it }) } }
        SettingsInfoCard {
            Row(verticalAlignment = Alignment.CenterVertically) { Text("🕒", fontSize = 22.sp); Spacer(Modifier.width(12.dp)); Column(Modifier.weight(1f)) { Text("Bubble auto-close", color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Text("Close Hey NEXA bubble after idle time", color = NexaMuted, fontSize = 11.sp) } }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(1, 3, 10, 0).forEach { minutes ->
                    val label = when (minutes) { 1 -> "1 minute"; 3 -> "3 minutes"; 10 -> "10 minutes"; else -> "Never" }
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(if (bubbleMinutes == minutes) LocalNexaAccent.current.copy(alpha = 0.82f) else Color.White.copy(alpha = 0.06f)).border(1.dp, if (bubbleMinutes == minutes) LocalNexaAccent.current else Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp)).clickable { bubbleMinutes = minutes; NexaPrefs.bubbleAutoCloseMinutes = minutes }.padding(vertical = 13.dp, horizontal = 3.dp), contentAlignment = Alignment.Center) { Text(label, color = if (bubbleMinutes == minutes) Color.White else NexaText, fontSize = 10.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f)).clickable { onClose() }.padding(vertical = 14.dp), contentAlignment = Alignment.Center) { Text("Back to Home", color = NexaText, fontSize = 13.sp) }
            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(LocalNexaAccent.current).clickable { onRunAgain() }.padding(vertical = 14.dp), contentAlignment = Alignment.Center) { Text("↻ Run again", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
        }
        Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 24.dp), horizontalArrangement = Arrangement.SpaceEvenly) { Text("Replay welcome", color = NexaMuted, fontSize = 12.sp, modifier = Modifier.clickable { onReplayOnboarding() }); Text("Send feedback", color = NexaMuted, fontSize = 12.sp, modifier = Modifier.clickable { onFeedback() }) }
        }
    }
}

@Composable
private fun SettingsInfoCard(content: @Composable () -> Unit) { val accent = LocalNexaAccent.current; Column(Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(Color.White.copy(alpha = .075f), accent.copy(alpha = .12f), Color(0xFF0B1018).copy(alpha = .62f)))).border(1.dp, accent.copy(alpha = .24f), RoundedCornerShape(22.dp)).padding(16.dp)) { content() } }
@Composable
private fun SettingsStatusIcon(value: String) { Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0xFF27C99A).copy(alpha = 0.10f)).border(1.dp, Color(0xFF27C99A).copy(alpha = 0.7f), CircleShape), contentAlignment = Alignment.Center) { Text(value, color = NexaGreen, fontSize = 22.sp) } }
@Composable
private fun SettingsActionCard(icon: String, title: String, subtitle: String, count: Int, onClick: () -> Unit) {
    val accent = LocalNexaAccent.current
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp).clip(RoundedCornerShape(22.dp)).background(Brush.linearGradient(listOf(accent.copy(alpha = 0.20f), Color(0xFF101720).copy(alpha = 0.82f)))).border(1.dp, accent.copy(alpha = 0.25f), RoundedCornerShape(22.dp)).clickable { onClick() }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(icon, fontSize = 25.sp); Spacer(Modifier.width(14.dp)); Column(Modifier.weight(1f)) { Text(title, color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold); Text(subtitle, color = NexaMuted, fontSize = 11.sp) }; Text(count.toString(), color = NexaText, fontSize = 13.sp); Spacer(Modifier.width(8.dp)); Text("›", color = NexaMuted, fontSize = 20.sp)
    }
}

@Composable
internal fun SavedByNexaScreen(onBack: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val memory = remember(context) { ai.nexa.personal.memory.room.RoomBackedNexaMemory(context) }
    val scope = rememberCoroutineScope()
    var facts by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var learned by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var factDrafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var drafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var editing by remember { mutableStateOf(false) }
    var newFactKey by remember { mutableStateOf("") }
    var newFactValue by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Loading encrypted memory…") }
    var loading by remember { mutableStateOf(true) }

    fun refreshMemory() {
        scope.launch {
            loading = true
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    if (memory.fact("app_feature_preferences").isBlank()) {
                        memory.rememberFact("app_feature_preferences", "User likes app features: rich text, images, drawing, voice notes, categories/tags, search, passkey, local backup, markdown, custom layouts, export, and more.")
                    }
                    memory.factsList() to memory.learnedPreferences()
                }
                facts = snapshot.first
                learned = snapshot.second
                factDrafts = facts.associate { it.first to it.second }
                drafts = learned.associate { it.first to it.second }
                status = ""
            } catch (error: Exception) {
                status = "Encrypted memory could not be opened: ${error.message ?: "unknown error"}"
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(memory) { refreshMemory() }

    Column(Modifier.fillMaxSize().background(Color(0xF20A0812))
            .background(Brush.radialGradient(listOf(LocalNexaAccent.current.copy(alpha = 0.32f), LocalNexaAccent.current.copy(alpha = 0.12f), Color(0xFF0D1214)), radius = 1250f)).systemBarsPadding()
        .padding(horizontal = 18.dp, vertical = 14.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Choice("← Back", false, onBack); Spacer(Modifier.weight(1f))
            Text("Saved by NEXA", color = NexaText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f)); Choice("×", false, onClose)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Things NEXA remembers for you", color = NexaMuted, fontSize = 12.sp)
                Text("${learned.size + facts.size} saved items", color = NexaGreen, fontSize = 11.sp)
            }
            Choice(if (editing) "Save" else "✎ Edit", editing) {
                if (editing) {
                    if (drafts.values.any { it.isBlank() } || factDrafts.values.any { it.isBlank() }) status = "Saved items cannot be empty."
                    else scope.launch {
                        loading = true
                        try {
                            val saved = withContext(Dispatchers.IO) {
                                var ok = true
                                drafts.forEach { (key, value) ->
                                    val old = learned.firstOrNull { it.first == key }?.second
                                    if (old != value) ok = memory.updateLearnedPreference(key, value) && ok
                                }
                                factDrafts.forEach { (key, value) ->
                                    val old = facts.firstOrNull { it.first == key }?.second
                                    if (old != value) ok = memory.updateFact(key, value) && ok
                                }
                                ok
                            }
                            if (saved) { refreshMemory(); editing = false; status = "Memory updates saved." }
                            else { status = "Some changes could not be saved. Try again."; loading = false }
                        } catch (error: Exception) { status = "Save failed: ${error.message ?: "unknown error"}"; loading = false }
                    }
                } else {
                    factDrafts = facts.associate { it.first to it.second }
                    drafts = learned.associate { it.first to it.second }
                    status = ""
                    editing = true
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingsInfoCard {
            Text("ADD A MEMORY", color = NexaMuted, fontSize = 10.sp, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(7.dp))
            NexaField(value = newFactKey, onValueChange = { newFactKey = it }, placeholder = "Memory title", modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            NexaField(value = newFactValue, onValueChange = { newFactValue = it }, placeholder = "What should NEXA remember?", modifier = Modifier.fillMaxWidth(), singleLine = false)
            Spacer(Modifier.height(8.dp))
            Choice("＋ Add memory", false) {
                val key = newFactKey.trim().lowercase().replace(Regex("[^a-z0-9_ -]"), "").replace(Regex("[ -]+"), "_").take(60)
                val value = newFactValue.trim()
                when {
                    key.isBlank() || value.isBlank() -> status = "Enter both a title and memory."
                    value.length > 1000 -> status = "Memory text must be 1,000 characters or fewer."
                    facts.any { it.first == key } -> status = "A memory with that title already exists."
                    facts.size >= 100 -> status = "Memory limit reached. Delete an item first."
                    else -> scope.launch {
                        try { withContext(Dispatchers.IO) { memory.rememberFact(key, value) }; newFactKey = ""; newFactValue = ""; refreshMemory(); status = "Memory added." }
                        catch (error: Exception) { status = "Memory could not be saved: ${error.message ?: "unknown error"}" }
                    }
                }
            }
        }
        if (loading) Text("Loading encrypted memory…", color = NexaMuted, fontSize = 12.sp)
        if (facts.isEmpty() && learned.isEmpty() && !loading) SettingsInfoCard { Text("Nothing saved yet. Add a memory above or tell NEXA what to remember.", color = NexaMuted, fontSize = 13.sp) }
        if (facts.isNotEmpty()) {
            Text("SAVED FACTS", color = NexaMuted, fontSize = 10.sp, letterSpacing = 1.4.sp)
            for ((key, value) in facts) SettingsInfoCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(key.replace('_', ' '), color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Choice("Delete", false) { scope.launch {
                        try { val deleted = withContext(Dispatchers.IO) { memory.deleteFact(key) }; refreshMemory(); status = if (deleted) "Memory deleted." else "Could not delete memory." }
                        catch (error: Exception) { status = "Delete failed: ${error.message ?: "unknown error"}" }
                    } }
                }
                if (editing) { Spacer(Modifier.height(6.dp)); NexaField(value = factDrafts[key].orEmpty(), onValueChange = { factDrafts = factDrafts + (key to it) }, placeholder = "Edit saved fact", modifier = Modifier.fillMaxWidth(), singleLine = false) }
                else Text(value, color = NexaMuted, fontSize = 12.sp)
            }
        }
        if (learned.isNotEmpty()) {
            Text("LEARNED PREFERENCES", color = NexaMuted, fontSize = 10.sp, letterSpacing = 1.4.sp)
            for ((key, value) in learned) SettingsInfoCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(key.replace('_', ' '), color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Choice("Delete", false) { scope.launch {
                        try { val deleted = withContext(Dispatchers.IO) { memory.deleteLearnedPreference(key) }; refreshMemory(); status = if (deleted) "Learned preference deleted." else "Preference was not found." }
                        catch (error: Exception) { status = "Delete failed: ${error.message ?: "unknown error"}" }
                    } }
                }
                if (editing) { Spacer(Modifier.height(6.dp)); NexaField(value = drafts[key].orEmpty(), onValueChange = { drafts = drafts + (key to it) }, placeholder = "Edit saved preference", modifier = Modifier.fillMaxWidth(), singleLine = false) }
                else Text(value, color = NexaMuted, fontSize = 12.sp)
            }
        }
        if (status.isNotBlank()) Text(status, color = if (status.contains("failed", true) || status.contains("could not", true)) NexaRed else NexaGreen, fontSize = 12.sp)
        Choice("↻ Refresh", false) { refreshMemory() }
    }
}

@Composable
internal fun RemindersDetailScreen(onBack: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var reminders by remember { mutableStateOf(NexaPrefs.reminderList) }
    var newReminder by remember { mutableStateOf("") }
    var reminderTime by remember { mutableStateOf("09:00") }
    var status by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().background(NexaBackground.copy(alpha=.97f)).systemBarsPadding()
        .padding(horizontal=18.dp,vertical=14.dp).verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Choice("← Back",false,onBack); Spacer(Modifier.weight(1f))
            Text("Reminders",color=NexaText,fontSize=18.sp,fontWeight=FontWeight.SemiBold)
            Spacer(Modifier.weight(1f)); Choice("×",false,onClose)
        }
        Text("Scheduled local reminders · NEXA will notify you at the selected time.",color=NexaMuted,fontSize=12.sp,modifier=Modifier.padding(top=5.dp,bottom=14.dp))
        if(reminders.isEmpty()) SettingsInfoCard { Text("No reminders yet.",color=NexaMuted,fontSize=13.sp) }
        reminders.forEachIndexed { index, reminder ->
            Row(Modifier.fillMaxWidth().padding(bottom=8.dp).clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha=.055f)).border(1.dp,Color.White.copy(alpha=.10f),RoundedCornerShape(16.dp)).padding(13.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Text(reminder,color=NexaText,fontSize=13.sp,modifier=Modifier.weight(1f))
                Text("Delete",color=NexaRed,fontSize=11.sp,modifier=Modifier.clickable {
                    NexaReminderScheduler.cancel(context, reminder)
                    reminders=reminders.toMutableList().also { if(index in it.indices) it.removeAt(index) }
                    NexaPrefs.reminderList=reminders; status="Reminder deleted."
                }.padding(8.dp))
            }
        }
        NexaField(value=newReminder,onValueChange={newReminder=it},placeholder="What should NEXA remind you?",modifier=Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        NexaField(value=reminderTime,onValueChange={reminderTime=it.filter { ch -> ch.isDigit() || ch==':' }.take(5)},placeholder="Time (24-hour HH:mm)",modifier=Modifier.fillMaxWidth())
        Text("Uses your phone's local time. If the time has passed today, it schedules for tomorrow.",color=NexaMuted,fontSize=11.sp,modifier=Modifier.padding(top=5.dp))
        Spacer(Modifier.height(8.dp))
        Choice("＋ Schedule reminder",false) {
            val cleanReminder = newReminder.replace(Regex("[\\r\\n\\t]+"), " ").trim().take(160)
            val match = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(reminderTime.trim())
            val hour = match?.groupValues?.get(1)?.toIntOrNull()
            val minute = match?.groupValues?.get(2)?.toIntOrNull()
            when {
                cleanReminder.isBlank() -> status="Enter a reminder first."
                match == null || hour == null || hour !in 0..23 || minute == null || minute !in 0..59 -> status="Enter a valid time, for example 09:30."
                reminders.any { it.equals(cleanReminder, ignoreCase=true) } -> status="That reminder is already saved."
                reminders.size >= 100 -> status="You can save up to 100 reminders. Delete one before adding another."
                else -> {
                    val calendar = java.util.Calendar.getInstance().apply {
                        set(java.util.Calendar.HOUR_OF_DAY, hour!!)
                        set(java.util.Calendar.MINUTE, minute!!)
                        set(java.util.Calendar.SECOND, 0)
                        set(java.util.Calendar.MILLISECOND, 0)
                        if(timeInMillis <= System.currentTimeMillis()) add(java.util.Calendar.DAY_OF_YEAR, 1)
                    }
                    if(NexaReminderScheduler.schedule(context, cleanReminder, calendar.timeInMillis)) {
                        reminders=reminders+cleanReminder
                        NexaPrefs.reminderList=reminders
                        newReminder=""; status="Reminder scheduled for $reminderTime."
                    } else {
                        status="Allow exact alarms for NEXA in Android settings, then try again."
                        runCatching {
                            context.startActivity(Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }
                    }
                }
            }
        }
        if(status.isNotBlank()) Text(status,color=NexaGreen,fontSize=12.sp,modifier=Modifier.padding(top=10.dp))
    }
}
