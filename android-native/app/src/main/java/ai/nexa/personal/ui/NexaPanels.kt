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
import androidx.compose.foundation.layout.imePadding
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
    onHeyModal: () -> Unit, onCallModal: () -> Unit, tick: Int,
    onOpenPlugins: () -> Unit = {}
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
                                            .then(
                                                if (selected) Modifier.nexaLiquidGlass(item.primaryColor, item.secondaryColor, radius = 18.dp, selected = true)
                                                else Modifier.nexaGlassRow(item.primaryColor, selected = false)
                                            )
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
                                Box(Modifier.size(9.dp).clip(CircleShape).background(Color(0xFF10B981)))
                            }
                            Spacer(Modifier.height(10.dp))
                            // Top primary Plugin Control Center entry (immediately discoverable without scrolling)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(
                                        Brush.horizontalGradient(
                                            listOf(Color(0xFF10B981).copy(alpha = 0.16f), accent.copy(alpha = 0.14f))
                                        )
                                    )
                                    .border(
                                        1.dp,
                                        Brush.horizontalGradient(
                                            listOf(Color(0xFF10B981).copy(alpha = 0.55f), accent.copy(alpha = 0.4f))
                                        ),
                                        RoundedCornerShape(18.dp)
                                    )
                                    .clickable { onOpenPlugins() }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFF10B981).copy(alpha = 0.2f))
                                        .border(1.dp, Color(0xFF10B981).copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("❖", color = Color(0xFF34D399), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Plugin Control Center", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text("56 plugins · Live status, permissions & test", color = Color(0xFFA7F3D0).copy(alpha = 0.85f), fontSize = 11.sp)
                                }
                                Text("›", color = Color(0xFF34D399), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(10.dp))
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
                                val menuSyncUi by ai.nexa.personal.auth.NexaCloudAccountSync.uiState.collectAsState()
                                NexaAvatarImage(
                                    avatarId = menuSyncUi.selectedAvatarId.ifBlank { NexaPrefs.selectedAvatarId },
                                    size = 42.dp,
                                    ringWidth = 1.5.dp,
                                    glassPresetId = menuSyncUi.avatarGlassPreset.ifBlank { NexaPrefs.avatarGlassPreset }
                                )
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
                            Spacer(Modifier.height(8.dp))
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
    val kwsStore = remember(context) { ai.nexa.personal.audio.NexaKwsModelStore(context) }
    val dlState by ai.nexa.personal.audio.NexaKwsDownloadManager.state.collectAsState()
    var kwsStatus by remember(tick, dlState.uiState) { mutableStateOf(kwsStore.status()) }
    var heyEnabled by remember(tick) { mutableStateOf(NexaPrefs.heyNexa) }
    var sensitivity by remember { mutableStateOf(NexaPrefs.wakeSensitivity) }
    var wakeActionFeedback by remember { mutableStateOf("") }
    val wakeRunning by NexaBus.wakeRunning.collectAsState()
    val modelReady = kwsStatus.installed
    val mic = NexaPerms.mic(context)
    val notices = NexaPerms.notifications(context)
    val overlay = NexaPerms.overlay(context)
    val battery = NexaPerms.batteryExempt(context)

    LaunchedEffect(tick, wakeRunning) {
        ai.nexa.personal.audio.NexaKwsDownloadManager.syncStatus(context)
    }

    val kwsDiag by NexaBus.kwsDiagnostics.collectAsState()
    val downloading = dlState.uiState == ai.nexa.personal.audio.NexaKwsUiState.DOWNLOADING ||
        dlState.uiState == ai.nexa.personal.audio.NexaKwsUiState.VERIFYING ||
        dlState.uiState == ai.nexa.personal.audio.NexaKwsUiState.INSTALLING
    val stateLabel = when {
        kwsDiag.lifecycleState == ai.nexa.personal.service.NexaKwsLifecycleState.LISTENING && wakeRunning && modelReady -> "Listening"
        kwsDiag.lifecycleState == ai.nexa.personal.service.NexaKwsLifecycleState.INITIALIZING -> "Initializing Native Engine"
        kwsDiag.lifecycleState == ai.nexa.personal.service.NexaKwsLifecycleState.VALIDATING -> "Verifying"
        kwsDiag.lifecycleState == ai.nexa.personal.service.NexaKwsLifecycleState.RECOVERING -> "Recovering"
        kwsDiag.lifecycleState == ai.nexa.personal.service.NexaKwsLifecycleState.ERROR -> "Error"
        dlState.uiState == ai.nexa.personal.audio.NexaKwsUiState.DOWNLOADING -> "Downloading (${dlState.progress}%)"
        dlState.uiState == ai.nexa.personal.audio.NexaKwsUiState.VERIFYING -> "Verifying"
        dlState.uiState == ai.nexa.personal.audio.NexaKwsUiState.INSTALLING -> "Verifying"
        dlState.uiState == ai.nexa.personal.audio.NexaKwsUiState.PAUSED -> "Model Not Downloaded"
        dlState.uiState == ai.nexa.personal.audio.NexaKwsUiState.FAILED ||
            dlState.uiState == ai.nexa.personal.audio.NexaKwsUiState.RETRY -> "Error"
        modelReady && (!mic || !notices) -> "Permission Required"
        modelReady -> "Model Ready"
        else -> "Model Not Downloaded"
    }

    var voiceTestStatus by remember { mutableStateOf("Tap Test to say \"Hey NEXA\" (English/Hindi/Assamese).") }
    var voiceTesting by remember { mutableStateOf(false) }

    GlassCard(modifier = Modifier.fillMaxWidth(.96f)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 760.dp).verticalScroll(rememberScrollState()).padding(2.dp)) {
            SheetHeader("Hey NEXA · Guided Setup", accent, onClose)
            Text(
                when {
                    kwsDiag.lifecycleState == ai.nexa.personal.service.NexaKwsLifecycleState.LISTENING && wakeRunning && modelReady ->
                        "● Listening: Offline wake active (microphone indicator on)"
                    kwsDiag.lifecycleState == ai.nexa.personal.service.NexaKwsLifecycleState.ERROR ->
                        "● Error (${kwsDiag.errorCategory.ifBlank { "KWS" }}): ${kwsDiag.errorDetail}"
                    else -> "● $stateLabel · ${dlState.message}"
                },
                color = if (kwsDiag.lifecycleState == ai.nexa.personal.service.NexaKwsLifecycleState.LISTENING && wakeRunning && modelReady) NexaGreen else Color(0xFFF28B9A),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (kwsDiag.lifecycleState == ai.nexa.personal.service.NexaKwsLifecycleState.ERROR) {
                Spacer(Modifier.height(6.dp))
                Column(Modifier.fillMaxWidth().nexaGlassRow(Color(0xFFF28B9A), selected = true).padding(10.dp)) {
                    Text("Last stage: ${kwsDiag.lastSuccessfulStage}", color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    Text("Isolated :kws process: ${if (kwsDiag.processIsolated) "Active (UI protected)" else "Off"}", color = NexaMuted, fontSize = 10.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Choice("Retry", false) {
                            heyEnabled = true
                            NexaPrefs.heyNexa = true
                            NexaWakeService.start(context)
                        }
                        val integrityFail = kwsDiag.errorCategory in setOf("MISSING_PACK", "MISSING_FILE", "SIZE_MISMATCH", "SHA256_MISMATCH", "INVALID_TOKENS", "INVALID_KEYWORDS", "CORRUPT_MANIFEST")
                        if (integrityFail) {
                            Choice("Re-download", false) {
                                ai.nexa.personal.audio.NexaKwsDownloadManager.remove(context)
                                ai.nexa.personal.audio.NexaKwsDownloadManager.startOrResume(context)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Model: ${kwsStatus.modelId} (~16.8 MB, ${kwsStatus.license}, v${kwsStatus.version}). Local-only analysis; no hidden recording or raw audio storage.",
                color = NexaMuted,
                fontSize = 11.sp
            )
            Spacer(Modifier.height(10.dp))

            // STEP 1 — Download & SHA-256 Verification
            WakeSetupRow(
                "1",
                "Step 1 · Download & Verify (~16.8 MB)",
                if (modelReady) "Ready & SHA-256 verified (${kwsStatus.sha256Prefix}…)" else dlState.message,
                modelReady,
                forceAction = true,
                actionLabel = when (dlState.uiState) {
                    ai.nexa.personal.audio.NexaKwsUiState.DOWNLOADING -> "Pause (${dlState.progress}%)"
                    ai.nexa.personal.audio.NexaKwsUiState.VERIFYING -> "Verifying"
                    ai.nexa.personal.audio.NexaKwsUiState.INSTALLING -> "Installing"
                    ai.nexa.personal.audio.NexaKwsUiState.PAUSED -> "Resume"
                    ai.nexa.personal.audio.NexaKwsUiState.FAILED,
                    ai.nexa.personal.audio.NexaKwsUiState.RETRY -> "Retry"
                    ai.nexa.personal.audio.NexaKwsUiState.READY,
                    ai.nexa.personal.audio.NexaKwsUiState.ACTIVE -> "Remove"
                    ai.nexa.personal.audio.NexaKwsUiState.NOT_DOWNLOADED -> "Download"
                }
            ) {
                when (dlState.uiState) {
                    ai.nexa.personal.audio.NexaKwsUiState.DOWNLOADING -> ai.nexa.personal.audio.NexaKwsDownloadManager.pause()
                    ai.nexa.personal.audio.NexaKwsUiState.VERIFYING,
                    ai.nexa.personal.audio.NexaKwsUiState.INSTALLING -> Unit
                    ai.nexa.personal.audio.NexaKwsUiState.READY,
                    ai.nexa.personal.audio.NexaKwsUiState.ACTIVE -> {
                        heyEnabled = false
                        NexaPrefs.heyNexa = false
                        ai.nexa.personal.audio.NexaKwsDownloadManager.remove(context)
                        wakeActionFeedback = "Wake model removed."
                    }
                    else -> ai.nexa.personal.audio.NexaKwsDownloadManager.startOrResume(context)
                }
            }
            if (downloading) {
                LinearProgressIndicator(
                    progress = { (dlState.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    color = accent
                )
            }

            // STEP 2 — Permissions & Infinix Background
            val permsReady = mic && notices
            WakeSetupRow("2", "Step 2a · Microphone (Required)", "Required to hear 'Hey NEXA' offline", mic) { NexaPerms.fix(context, "mic") }
            WakeSetupRow("2", "Step 2b · Notifications (Required)", "Required for Android 16 foreground mic service", notices) { NexaPerms.fix(context, "notifications") }
            WakeSetupRow("+", "Battery unrestricted (Recommended)", "Prevents Infinix XOS from killing wake listener", battery) { NexaPerms.openBattery(context) }
            WakeSetupRow("+", "Display over apps (Optional)", "Allows NEXA to pop up on wake", overlay) { NexaPerms.openOverlay(context) }

            // STEP 3 — Sensitivity (Low / Normal / High) + Single Start/Stop Control
            Spacer(Modifier.height(6.dp))
            Column(Modifier.fillMaxWidth().nexaGlassRow(accent, selected = false).padding(12.dp)) {
                Text("Step 3 · Sensitivity & Service", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text("Low reduces false wakes; High triggers faster.", color = NexaMuted, fontSize = 10.sp)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("low" to "Low", "normal" to "Normal", "high" to "High").forEach { (key, label) ->
                        Choice(label, sensitivity == key) {
                            sensitivity = key
                            NexaPrefs.wakeSensitivity = key
                            if (wakeRunning) {
                                NexaWakeService.restartPassive(context)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                var micSource by remember { mutableStateOf(NexaPrefs.wakeAudioSource) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Mic Source:", color = NexaMuted, fontSize = 11.sp)
                    listOf("mic" to "Primary Mic", "voice_recognition" to "Voice Recog").forEach { (srcKey, srcLabel) ->
                        Choice(srcLabel, micSource == srcKey) {
                            micSource = srcKey
                            NexaPrefs.wakeAudioSource = srcKey
                            if (wakeRunning) {
                                NexaWakeService.restartPassive(context)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                val canStart = ai.nexa.personal.audio.NexaKwsDownloadManager.activationAllowed(modelReady, mic, notices)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .nexaLiquidGlass(accent = accent, secondary = accent.copy(alpha = 0.7f), radius = 14.dp, selected = canStart && !wakeRunning)
                            .clickable(enabled = canStart) {
                                if (wakeRunning) {
                                    heyEnabled = false
                                    NexaPrefs.heyNexa = false
                                    NexaWakeService.stop(context)
                                    wakeActionFeedback = "Hey NEXA stopped."
                                } else {
                                    heyEnabled = true
                                    NexaPrefs.heyNexa = true
                                    NexaWakeService.start(context)
                                    wakeActionFeedback = "Hey NEXA service started."
                                }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (wakeRunning) "Stop Hey NEXA" else if (canStart) "Start Hey NEXA" else "Complete Steps 1–2 first",
                            color = if (canStart) NexaText else NexaMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // STEP 4 — Real Offline "Say Hey NEXA" Wake Test (uses active :kws engine, no mic conflict)
            Spacer(Modifier.height(8.dp))
            val kwsTestActive by NexaBus.kwsTestActive.collectAsState()
            val kwsTestDetectedAt by NexaBus.kwsTestDetectedAt.collectAsState()
            val kwsTel by NexaBus.kwsTelemetry.collectAsState()
            var testStartedAt by remember { mutableStateOf(0L) }
            LaunchedEffect(kwsTestDetectedAt, kwsTestActive) {
                if (testStartedAt > 0L && kwsTestDetectedAt >= testStartedAt) {
                    voiceTesting = false
                    voiceTestStatus = "Detected \"Hey NEXA\" offline ✓"
                }
            }
            LaunchedEffect(voiceTesting) {
                if (voiceTesting) {
                    kotlinx.coroutines.delay(10_000L)
                    if (voiceTesting) {
                        NexaBus.setKwsTestActive(false)
                        voiceTesting = false
                        voiceTestStatus = "No wake heard within 10s. Speak \"Hey NEXA\" clearly or try High sensitivity."
                    }
                }
            }
            Column(Modifier.fillMaxWidth().nexaGlassRow(accent, selected = voiceTesting).padding(12.dp)) {
                Text("Step 4 · Say \"Hey NEXA\" Voice Test", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(voiceTestStatus, color = if (voiceTestStatus.contains("Detected", true)) NexaGreen else NexaMuted, fontSize = 11.sp)
                Spacer(Modifier.height(4.dp))
                Text(
                    String.format(
                        java.util.Locale.US,
                        "Live Meter (%s) · Mic: %d | :kws: %d | Decodes: %d | RMS: %.4f (peak %.4f) | Match: %s",
                        kwsTel.audioSourceLabel,
                        kwsTel.micFrames,
                        kwsTel.remoteFrames,
                        kwsTel.decodeCount,
                        kwsTel.lastRms,
                        kwsTel.peakRms,
                        kwsTel.lastKeyword.ifBlank { "none" }
                    ),
                    color = accent,
                    fontSize = 10.sp
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = if (mic && wakeRunning && !voiceTesting) 0.24f else 0.10f))
                        .clickable(enabled = mic && !voiceTesting) {
                            if (!wakeRunning) {
                                voiceTestStatus = "Tap Start Hey NEXA in Step 3 first."
                            } else {
                                testStartedAt = System.currentTimeMillis()
                                voiceTesting = true
                                NexaBus.setKwsTestActive(true)
                                voiceTestStatus = "Listening via offline Hey NEXA… say \"Hey NEXA\" now"
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        if (voiceTesting || kwsTestActive) "Listening…" else "Test \"Hey NEXA\"",
                        color = NexaText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (wakeActionFeedback.isNotBlank()) {
                Text(wakeActionFeedback, color = accent, fontSize = 11.sp, modifier = Modifier.padding(vertical = 4.dp))
            }
            Spacer(Modifier.height(6.dp))
            Column(Modifier.fillMaxWidth().nexaGlassRow(accent, selected = false).padding(12.dp)) {
                Text("Infinix / XOS Background Reliability", color = NexaText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                Text("• Phone Master → App Management → Auto-start: ON for NEXA\n• Battery → Don't optimize for NEXA", color = NexaMuted, fontSize = 11.sp)
                Spacer(Modifier.height(4.dp))
                Text("Open App Info", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { NexaPerms.openAppInfo(context) })
            }
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                Text("Done", color = accent, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onClose() }.padding(12.dp))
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
    var batteryOk by remember(tick){mutableStateOf(NexaPerms.batteryExempt(context))}
    var callEnabled by remember(tick){mutableStateOf(NexaPrefs.callAssistant)}
    var lastEvent by remember(tick){mutableStateOf(ai.nexa.personal.service.NexaCallScreeningService.lastEventSummary)}

    fun recheckAll() {
        callPhone=NexaPerms.phone(context)
        contacts=NexaPerms.contacts(context)
        callLogs=NexaPerms.allowed(context,"calllog")
        answerCalls=NexaCallControls.canAnswerOrEnd(context)
        postNotifications=NexaPerms.notifications(context)
        overlay=NexaPerms.overlay(context)
        notifications=NexaPerms.notificationAccess(context)
        fullScreen=NexaPerms.fullScreenIntent(context)
        callRole=NexaPerms.callScreeningRole(context)
        batteryOk=NexaPerms.batteryExempt(context)
        if (callEnabled && !((callRole || notifications) && postNotifications)) {
            callEnabled = false
            NexaPrefs.callAssistant = false
        }
        onRefresh()
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) recheckAll()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val roleLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){ recheckAll() }
    val fullScreenLauncher=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){ recheckAll() }
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){ recheckAll() }

    val requiredReady = (callRole || notifications) && postNotifications
    val missingRequired = buildList {
        if (!postNotifications) add("Notifications")
        if (!callRole && !notifications) add("Call Screening role or Notification access")
    }

    GlassCard(modifier=Modifier.fillMaxWidth(.96f)){
        Column(Modifier.fillMaxWidth().heightIn(max=760.dp).verticalScroll(rememberScrollState()).padding(2.dp)){
            SheetHeader("Call Assistant · Guided Setup",accent,onClose)
            Text(
                if (callEnabled && requiredReady) "● Active: Caller ID & NexaMainVoice announcements ready"
                else if (NexaPrefs.callAssistant && !requiredReady) "● Revoked / Incomplete: Missing ${missingRequired.joinToString(", ")}"
                else if (missingRequired.isNotEmpty()) "● Setup required: ${missingRequired.joinToString(", ")}"
                else "● Ready to enable",
                color = if (callEnabled && requiredReady) NexaGreen else Color(0xFFF28B9A),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Text("Local-only processing: contacts, phone numbers, and call history are never uploaded. Emergency calls (100/101/102/108/112/911) are never blocked.",color=NexaMuted,fontSize=11.sp)
            Spacer(Modifier.height(10.dp))

            Text("STEP 1 · REQUIRED PERMISSIONS", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.fillMaxWidth().nexaGlassRow(accent, selected = requiredReady).padding(12.dp)){
                CallPermissionLine("Notifications permission (Required)",postNotifications,"Allows NEXA caller alerts & lock-screen fallback"){launcher.launch(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS))}
                CallPermissionLine("Call screening role (Recommended)",callRole,"Receives caller number from Android without reading call logs"){
                    var launched = false
                    if (android.os.Build.VERSION.SDK_INT >= 29) {
                        val rm = context.getSystemService(android.content.Context.ROLE_SERVICE) as? android.app.role.RoleManager
                        if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_CALL_SCREENING)) {
                            launched = runCatching { roleLauncher.launch(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_CALL_SCREENING)) }.isSuccess
                        }
                    }
                    if (!launched) {
                        runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                            .onFailure { NexaPerms.openAppInfo(context) }
                    }
                }
                CallPermissionLine("Notification access (Fallback)",notifications,"Reads caller details from call notifications if Call Screening is unavailable"){
                    runCatching { context.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { NexaPerms.openAppInfo(context) }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("STEP 2 · OPTIONAL CAPABILITIES", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Column(Modifier.fillMaxWidth().nexaGlassRow(accent, selected = false).padding(12.dp)){
                CallPermissionLine("Contacts (announce caller name)",contacts,"Matches caller number locally to contact name"){launcher.launch(arrayOf(android.Manifest.permission.READ_CONTACTS))}
                CallPermissionLine("Answer / reject calls",answerCalls,"Uses Android Telecom when OS permits; voice answer/reject always asks confirmation"){launcher.launch(arrayOf(android.Manifest.permission.ANSWER_PHONE_CALLS))}
                CallPermissionLine("Phone (place calls)",callPhone,"Needed for confirmed voice call placement"){launcher.launch(arrayOf(android.Manifest.permission.CALL_PHONE))}
                CallPermissionLine("Full-screen call alerts",fullScreen,"Android 14+: lock-screen caller overlay (falls back to notification if denied)"){
                    if(android.os.Build.VERSION.SDK_INT>=34)
                        fullScreenLauncher.launch(android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,android.net.Uri.parse("package:"+context.packageName)))
                    else NexaPerms.openFullScreenIntentSettings(context)
                }
                CallPermissionLine("Battery unrestricted (Infinix XOS)",batteryOk,"Prevents XOS from killing Call Assistant in background"){NexaPerms.openBattery(context)}
                CallPermissionLine("Display over other apps",overlay,"Optional visual caller banner"){NexaPerms.openOverlay(context)}
                CallPermissionLine("Call logs (optional context)",callLogs,"Optional recent caller context"){launcher.launch(arrayOf(android.Manifest.permission.READ_CALL_LOG))}
            }

            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().nexaGlassRow(accent, selected = false).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text("Last Event: $lastEvent", color = NexaText, fontSize = 11.sp)
                    Text("Infinix XOS: Enable Auto-start in Phone Master for background reliability.", color = NexaMuted, fontSize = 10.sp)
                }
                Text("Clear", color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable {
                    ai.nexa.personal.service.NexaCallScreeningService.lastEventSummary = "Cleared"
                    lastEvent = "Cleared"
                }.padding(6.dp))
            }

            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement=Arrangement.End,modifier=Modifier.fillMaxWidth()){
                Text("Cancel",color=NexaText,modifier=Modifier.clickable{onClose()}.padding(12.dp))
                if (callEnabled) {
                    Text("Turn off", color = Color(0xFFFCA5A5), modifier = Modifier.clickable {
                        callEnabled = false
                        NexaPrefs.callAssistant = false
                        NexaBus.setStatus("Call Assistant turned off.")
                        onRefresh(); onClose()
                    }.padding(12.dp))
                } else {
                    Text(
                        if (requiredReady) "Turn on Call assistant" else "Missing: ${missingRequired.firstOrNull() ?: "Permissions"}",
                        color = if(requiredReady) accent else NexaMuted,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable(enabled=requiredReady){
                            callEnabled = true
                            NexaPrefs.callAssistant=true
                            NexaBus.setStatus("Call Assistant enabled with NexaMainVoice.")
                            onRefresh();onClose()
                        }.padding(12.dp)
                    )
                }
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
internal fun ProfileScreen(onClose: () -> Unit, onSelfTest: () -> Unit, onPermissions: () -> Unit, onReport: () -> Unit, onSettings: () -> Unit, onSignOut: () -> Unit = {}, onOpenPlugins: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val roomMemory = remember(context) { ai.nexa.personal.memory.room.RoomBackedNexaMemory(context) }
    val syncUi by ai.nexa.personal.auth.NexaCloudAccountSync.uiState.collectAsState()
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
    var selectedAvatarId by remember(syncUi.selectedAvatarId, syncUi.restoreRevision) {
        mutableStateOf(
            ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(
                syncUi.selectedAvatarId.ifBlank { NexaPrefs.selectedAvatarId }
            ).id
        )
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
    LaunchedEffect(roomMemory, syncUi.restoreRevision) {
        if (syncUi.restoreRevision > 0) {
            firstName = NexaPrefs.firstName.ifBlank {
                NexaPrefs.userName.substringBefore(" ").takeIf { NexaPrefs.userName.isNotBlank() }.orEmpty()
            }
            lastName = NexaPrefs.lastName.ifBlank {
                NexaPrefs.userName.substringAfter(" ", "").trim()
            }
            voice = NexaPrefs.voiceGender
            voicePreset = NexaPrefs.voicePreset
            headsetAutoRoute = NexaPrefs.headsetAutoRoute
            offlineSpeechOnly = NexaPrefs.offlineSpeechOnly
            selectedAvatarId = ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(NexaPrefs.selectedAvatarId).id
            key = NexaPrefs.geminiKey.ifBlank { NexaPrefs.sessionKey }
            ollamaEnabled = NexaPrefs.ollamaEnabled
            ollamaUrl = NexaPrefs.ollamaBaseUrl
            ollamaModel = NexaPrefs.ollamaModel
            memory = NexaPrefs.memoryText
        }
        try {
            val snapshot = withContext(Dispatchers.IO) { roomMemory.factsList() to roomMemory.learnedPreferences() }
            savedFacts = snapshot.first.joinToString("\n") { (k, v) -> "$k: $v" }
            learnedPreferences = snapshot.second
        } catch (error: Exception) {
            memoryStatus = "Encrypted memory unavailable: ${error.message ?: "unknown error"}"
        }
    }
    var continuousLearning by remember(syncUi.restoreRevision) { mutableStateOf(NexaPrefs.continuousLearningEnabled) }
    var remoteUrl by remember(syncUi.restoreRevision) { mutableStateOf(NexaPrefs.remoteConfigUrl) }
    var remotePill by remember { mutableStateOf("") }
    var reminders by remember(syncUi.restoreRevision) { mutableStateOf(NexaPrefs.reminderList) }
    var routines by remember(syncUi.restoreRevision) { mutableStateOf(NexaPrefs.routineList) }
    var newReminder by remember { mutableStateOf("") }
    var newRoutine by remember { mutableStateOf("") }

    var activeGlassPreset by remember(syncUi.avatarGlassPreset, syncUi.restoreRevision) {
        mutableStateOf(
            ai.nexa.personal.core.NexaAvatarCatalog.resolveGlassPreset(
                syncUi.avatarGlassPreset.ifBlank { NexaPrefs.avatarGlassPreset }
            ).id
        )
    }
    var showAvatarStudio by remember { mutableStateOf(false) }
    val dpSyncState = syncUi.avatarSyncState.ifBlank { NexaPrefs.avatarSyncState }

    Box(modifier = Modifier.fillMaxSize()) {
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
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .border(1.dp, LocalNexaAccent.current.copy(alpha = 0.28f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(ai.nexa.personal.R.drawable.nexa_brand_logo),
                    contentDescription = "NEXA ONE",
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(9.dp))
                )
                Column(Modifier.weight(1f)) {
                    Text("NEXA ONE", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("Created & developed by Prasanta (PKD)", color = NexaMuted, fontSize = 11.sp)
                }
            }
            Spacer(Modifier.height(12.dp))

            val avatarSpec = ai.nexa.personal.core.NexaAvatarCatalog.resolveOrDefault(selectedAvatarId)
            val dpPillColor = when (dpSyncState) {
                "Synced to cloud" -> Color(0xFF34D399)
                "Sync failed" -> Color(0xFFF87171)
                "Sync pending", "Restore in progress" -> Color(0xFFFBBF24)
                else -> Color(0xFF93C5FD)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Color(avatarSpec.accent1Hex).copy(alpha = 0.34f), RoundedCornerShape(22.dp))
                    .clickable { showAvatarStudio = true }
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    NexaAvatarImage(
                        avatarId = avatarSpec.id,
                        size = 86.dp,
                        ringWidth = 2.dp,
                        glassPresetId = activeGlassPreset
                    )
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(avatarSpec.accent1Hex))
                            .border(2.dp, Color(0xFF0A1020), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("✎", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        "3D AVATAR STUDIO · #${avatarSpec.number.toString().padStart(2, '0')} / ${ai.nexa.personal.core.NexaAvatarCatalog.ALL_AVATARS.size}",
                        color = Color(avatarSpec.accent1Hex),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.2.sp
                    )
                    Text(avatarSpec.displayName, color = NexaText, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                    Text("${avatarSpec.vibe} · ${avatarSpec.gender}", color = NexaMuted, fontSize = 11.sp)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(dpPillColor.copy(alpha = 0.16f))
                                .border(1.dp, dpPillColor.copy(alpha = 0.45f), CircleShape)
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            Text(dpSyncState, color = dpPillColor, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                        }
                        Text("Tap DP to customize ›", color = LocalNexaAccent.current, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            val profileAccent = LocalNexaAccent.current
            val profileSecondary = LocalNexaTheme.current.secondaryColor
            val profileThemeLabel = LocalNexaTheme.current.name
            val deviceTelemetry = remember(context) { NexaHomeTelemetry.readTelemetry(context) }
            val fullName = listOf(firstName.trim(), lastName.trim()).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Local Profile" }
            val accountLabel = ai.nexa.personal.auth.NexaAuthManager.currentUser(context)?.email?.takeIf { it.isNotBlank() } ?: syncUi.overallStatus.ifBlank { "Local Encrypted Device" }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .nexaGlassRow(accent = profileAccent, selected = false, radius = 18.dp)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("NEXA IDENTITY · PKD", color = profileAccent, fontSize = 9.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                        Text(fullName, color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        Text("$accountLabel · ${deviceTelemetry.brainLabel}", color = NexaMuted, fontSize = 11.sp)
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(profileAccent.copy(alpha = 0.14f))
                            .border(1.dp, profileAccent.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(profileAccent, profileSecondary)))
                        )
                        Text(profileThemeLabel, color = NexaText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    listOf(
                        Triple("⚙️", "Settings", onSettings),
                        Triple("🛡️", "Privacy", onPermissions),
                        Triple("🧪", "Self-Test", onSelfTest),
                        Triple("🧩", "Plugins", onOpenPlugins)
                    ).forEach { (icon, label, action) ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.nexaInteractivePress(profileAccent) { action() }
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Brush.linearGradient(listOf(profileAccent.copy(alpha = 0.20f), profileSecondary.copy(alpha = 0.14f), Color(0xAA0A1128))))
                                    .border(1.dp, profileAccent.copy(alpha = 0.45f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(icon, fontSize = 17.sp)
                            }
                            Text(label, color = NexaMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Label("Your name")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NexaField(
                    value = firstName,
                    onValueChange = {
                        firstName = it
                        NexaPrefs.firstName = it
                        NexaPrefs.userName = listOf(it.trim(), lastName.trim()).filter { part -> part.isNotBlank() }.joinToString(" ")
                        runCatching {
                            scope.launch(Dispatchers.IO) {
                                if (NexaPrefs.userName.isNotBlank()) roomMemory.rememberFact("preferred_name", NexaPrefs.userName)
                                ai.nexa.personal.auth.NexaCloudAccountSync.markDirtyAndSaveVault(context)
                            }
                        }.onFailure { memoryStatus = "Name memory save failed: ${it.message ?: "unknown error"}" }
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
                        runCatching {
                            scope.launch(Dispatchers.IO) {
                                if (NexaPrefs.userName.isNotBlank()) roomMemory.rememberFact("preferred_name", NexaPrefs.userName)
                                ai.nexa.personal.auth.NexaCloudAccountSync.markDirtyAndSaveVault(context)
                            }
                        }.onFailure { memoryStatus = "Name memory save failed: ${it.message ?: "unknown error"}" }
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
                                                ai.nexa.personal.audio.NexaMainVoice.speak(
                                                    context = context,
                                                    text = "Hello! I am NEXA, your personal AI companion.",
                                                    language = NexaPrefs.language,
                                                    gender = option.second
                                                ) {
                                                    scope.launch(Dispatchers.Main) {
                                                        val notice = ai.nexa.personal.audio.NexaMainVoice.lastVoiceNotice()
                                                        voicePreviewStatus = notice.ifBlank { "Played ${option.second} (${option.first}) preview." }
                                                        voicePreviewRunning = false
                                                    }
                                                }
                                                delay(3_200L)
                                                ai.nexa.personal.audio.NexaMainVoice.lastVoiceNotice().ifBlank { "Played ${option.second} (${option.first}) preview." }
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
                                        authCardStatus = "Syncing settings to Cloudflare D1…"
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
            NexaAccountSyncPanel()

            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .nexaGlassRow(LocalNexaAccent.current, selected = true, radius = 16.dp)
                    .clickable { onOpenPlugins() }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Plugin Control Center", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Manage all 56 native plugins, permissions & test actions", color = NexaMuted, fontSize = 11.sp)
                }
                Text("›", color = LocalNexaAccent.current, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(14.dp))
            run {
                val batteryAccent = LocalNexaAccent.current
                var batReport by remember { mutableStateOf(ai.nexa.personal.core.NexaBatteryIntelligence.readReport(context)) }
                var batAlertEnabled by remember { mutableStateOf(batReport.alertEnabled) }
                var batThreshold by remember { mutableStateOf(batReport.thresholdPercent) }
                var batTestStatus by remember { mutableStateOf("") }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .nexaGlassPanel(accent = batteryAccent, secondary = batteryAccent.copy(alpha = 0.72f), radius = 18.dp)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Battery Intelligence", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${batReport.percent}% • ${if (batReport.charging) "Charging" else "Discharging"}",
                            color = if (batReport.percent <= batThreshold && !batReport.charging) Color(0xFFFBBF24) else batteryAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    val tempText = batReport.temperatureCelsius?.let { String.format(java.util.Locale.US, "%.1f°C", it) } ?: "N/A"
                    Text(
                        "Thermal: ${batReport.thermalStatusLabel} ($tempText) • Power Save: ${if (batReport.powerSaveMode) "ON" else "OFF"}",
                        color = NexaMuted,
                        fontSize = 11.sp
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Spoken Low-Battery Alert", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("Warn via NEXA voice when battery drops below $batThreshold%", color = NexaMuted, fontSize = 11.sp)
                        }
                        Switch(
                            checked = batAlertEnabled,
                            onCheckedChange = {
                                batAlertEnabled = it
                                ai.nexa.personal.core.NexaBatteryIntelligence.setAlertEnabled(context, it)
                                batReport = ai.nexa.personal.core.NexaBatteryIntelligence.readReport(context)
                            }
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 20, 25).forEach { pct ->
                            val sel = batThreshold == pct
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .nexaLiquidGlass(accent = batteryAccent, secondary = batteryAccent.copy(alpha = 0.72f), radius = 12.dp, selected = sel)
                                    .clickable {
                                        batThreshold = pct
                                        ai.nexa.personal.core.NexaBatteryIntelligence.setThreshold(context, pct)
                                        batReport = ai.nexa.personal.core.NexaBatteryIntelligence.readReport(context)
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("$pct%", color = if (sel) Color.White else NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .nexaLiquidGlass(accent = batteryAccent, secondary = batteryAccent.copy(alpha = 0.72f), radius = 14.dp, selected = true)
                            .clickable {
                                val spoken = ai.nexa.personal.core.NexaBatteryIntelligence.triggerTestAlert(context)
                                batTestStatus = "Spoken: $spoken"
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Test Low-Battery Alert", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (batTestStatus.isNotBlank()) {
                        Text(batTestStatus, color = batteryAccent, fontSize = 11.sp)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Label("Back up key to Cloudflare D1")
            Text(
                "When your recovery passphrase is unlocked above, your API key is encrypted client-side (PBKDF2-SHA256 → AES-256-GCM) and backed up in Cloudflare D1 — never plaintext, never in Firestore or R2.",
                color = NexaMuted, fontSize = 11.sp
            )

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
                                    scope.launch(Dispatchers.IO) {
                                        ai.nexa.personal.auth.NexaCloudAccountSync.markDirtyAndSaveVault(context, ai.nexa.personal.auth.SyncCategory.API_KEYS)
                                    }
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
                    scope.launch(Dispatchers.IO) {
                        ai.nexa.personal.auth.NexaCloudAccountSync.recordApiKeyCleared(context, "gemini")
                    }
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
            Spacer(Modifier.height(6.dp))
            var savingMemory by remember { mutableStateOf(false) }
            var memorySaveBanner by remember { mutableStateOf("") }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Choice(if (savingMemory) "Saving…" else "Save Memory", savingMemory) {
                    if (savingMemory) return@Choice
                    val clean = memory.trim().take(2000)
                    if (clean.isBlank()) {
                        memorySaveBanner = "Write something to save first."
                        return@Choice
                    }
                    savingMemory = true
                    memorySaveBanner = ""
                    scope.launch {
                        val existing = withContext(Dispatchers.IO) {
                            runCatching { roomMemory.factsList().any { it.second.equals(clean, ignoreCase = true) } }.getOrDefault(false)
                        }
                        if (existing && NexaPrefs.memoryText == clean) {
                            savingMemory = false
                            memorySaveBanner = "Memory already saved."
                            return@launch
                        }
                        NexaPrefs.memoryText = clean
                        val res: Result<List<Pair<String, String>>> = withContext(Dispatchers.IO) {
                            runCatching {
                                roomMemory.rememberFact("personal_memory", clean)
                                ai.nexa.personal.auth.NexaCloudAccountSync.markDirtyAndSaveVault(context, ai.nexa.personal.auth.SyncCategory.MEMORIES)
                                val facts = roomMemory.factsList()
                                if (NexaPrefs.cloudSyncEnabled) {
                                    ai.nexa.personal.auth.NexaFirestoreSync.syncNow(context)
                                }
                                facts
                            }
                        }
                        savingMemory = false
                        res.onSuccess { facts ->
                            savedFacts = facts.joinToString("\n") { (key, value) -> "$key: $value" }
                            memorySaveBanner = "✓ Memory saved (${facts.size} items)"
                        }.onFailure { err ->
                            memorySaveBanner = "Memory save failed: ${err.localizedMessage ?: "error"}"
                        }
                    }
                }
                if (memorySaveBanner.isNotBlank()) {
                    Text(
                        memorySaveBanner,
                        color = if (memorySaveBanner.contains("failed", true)) NexaRed else NexaGreen,
                        fontSize = 11.sp
                    )
                }
            }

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
    if (showAvatarStudio) {
        NexaAvatarStudioDialog(
            currentAvatarId = selectedAvatarId,
            currentGlassPreset = activeGlassPreset,
            syncStateLabel = dpSyncState,
            onDismiss = { showAvatarStudio = false },
            onConfirm = { chosen, preset ->
                selectedAvatarId = chosen.id
                activeGlassPreset = preset.id
                ai.nexa.personal.auth.NexaCloudAccountSync.selectAvatar(context, chosen.id, preset.id)
                showAvatarStudio = false
            }
        )
    }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, color = NexaMuted, fontSize = 11.sp)
    Spacer(Modifier.height(6.dp))
}

@Composable
internal fun Choice(text: String, selected: Boolean, onClick: () -> Unit) {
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

// NexaNativeCamera is now defined as internal fun in NexaVisionScreen.kt

/** NEXA automations: native offline controls plus explicitly-confirmed external actions. */
@Composable
internal fun NexaAutomationsPanel(onClose: () -> Unit) {
    val context = LocalContext.current
    val routineScope = rememberCoroutineScope()
    val accent = LocalNexaAccent.current
    val secondary = LocalNexaTheme.current.secondaryColor
    var routineName by remember { mutableStateOf("") }
    var routineSteps by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var routines by remember { mutableStateOf(NexaPrefs.routineList) }
    var routineJob by remember { mutableStateOf<Job?>(null) }
    var routineRunReport by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedTab by remember { mutableStateOf("Control Center") }
    var smartRuleName by remember { mutableStateOf("") }
    var smartThreshold by remember { mutableStateOf("30") }
    var smartTrigger by remember { mutableStateOf(ai.nexa.personal.ai.NexaAutomationRules.BATTERY_BELOW) }
    var smartAction by remember { mutableStateOf("Mute media") }
    var smartRules by remember { mutableStateOf(NexaPrefs.smartRuleList) }
    var disabledRules by remember { mutableStateOf<Set<String>>(emptySet()) }
    var builderStep by remember { mutableStateOf(1) }
    var builderTestResult by remember { mutableStateOf("") }
    var historyRevision by remember { mutableStateOf(0) }
    var showNativeCamera by remember { mutableStateOf(false) }
    var studioSearchQuery by remember { mutableStateOf("") }
    var selectedToolCategory by remember { mutableStateOf("All") }

    val tabList = remember { listOf("Control Center", "Automations", "Tools", "Routines", "Local Brain") }
    val scrollStates = remember { tabList.associateWith { androidx.compose.foundation.ScrollState(0) } }
    val activeScroll = scrollStates[selectedTab] ?: rememberScrollState()

    val studioRoutines = remember(historyRevision) { ai.nexa.personal.power.NexaRoutineEngine.listRoutines(context) }
    val activeRoutineCount = studioRoutines.count { it.enabled && !it.paused }
    val enabledToolCount = ai.nexa.personal.core.NexaUnifiedCapabilityRegistry.capabilities.size
    val wakeOn by NexaBus.wakeRunning.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF050814))
            .background(
                Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.22f), secondary.copy(alpha = 0.12f), Color(0xFF050814)),
                    radius = 1200f
                )
            )
            .systemBarsPadding()
            .imePadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Top drag handle
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 8.dp)
                    .width(40.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f))
            )

            // Header with Liquid Glass close button
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("NEXA Mission Studio", color = NexaText, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Unified device control, automations, tools & local AI", color = NexaMuted, fontSize = 11.sp)
                }
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.20f), Color.White.copy(alpha = 0.08f))))
                        .border(1.dp, accent.copy(alpha = 0.45f), CircleShape)
                        .nexaInteractivePress(accent) { onClose() },
                    contentAlignment = Alignment.Center
                ) {
                    Text("×", color = NexaText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(Modifier.height(8.dp))

            // Compact live status chips
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    if (wakeOn) "Hey NEXA ON" else "Hey NEXA OFF",
                    "$activeRoutineCount/${studioRoutines.size} routines",
                    "$enabledToolCount tools"
                ).forEachIndexed { i, chip ->
                    val chipColor = if (i == 0 && wakeOn) NexaGreen else accent
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(chipColor.copy(alpha = 0.14f))
                            .border(0.8.dp, chipColor.copy(alpha = 0.42f), CircleShape)
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(chip, color = NexaText, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Compact sticky search bar
            NexaField(
                value = studioSearchQuery,
                onValueChange = { studioSearchQuery = it },
                placeholder = "Search tools, routines, voice examples…",
                modifier = Modifier.fillMaxWidth()
            )
            if (studioSearchQuery.isNotBlank()) {
                val q = studioSearchQuery.trim().lowercase()
                val capHits = ai.nexa.personal.core.NexaUnifiedCapabilityRegistry.capabilities.filter {
                    it.displayName.lowercase().contains(q) ||
                        it.category.lowercase().contains(q) ||
                        it.voiceExamples.any { ex -> ex.lowercase().contains(q) }
                }.take(4)
                val routineHits = studioRoutines.filter {
                    it.name.lowercase().contains(q) || it.description.lowercase().contains(q)
                }.take(3)
                if (capHits.isNotEmpty() || routineHits.isNotEmpty()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .nexaGlassRow(accent = accent, selected = true, radius = 12.dp)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        capHits.forEach { cap ->
                            Text("Tool: ${cap.displayName} — \"${cap.voiceExamples.firstOrNull().orEmpty()}\"", color = accent, fontSize = 11.sp)
                        }
                        routineHits.forEach { r ->
                            Text("Routine: ${r.name} (${r.steps.size} steps)", color = NexaText, fontSize = 11.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Non-clipped Liquid Glass Tab Bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                tabList.forEach { tab ->
                    val selected = selectedTab == tab
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (selected) Brush.linearGradient(listOf(accent, secondary))
                                else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.08f), Color.White.copy(alpha = 0.03f)))
                            )
                            .border(
                                1.dp,
                                if (selected) Color.White.copy(alpha = 0.55f) else accent.copy(alpha = 0.25f),
                                CircleShape
                            )
                            .nexaInteractivePress(accent) { selectedTab = tab }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                    ) {
                        Text(
                            tab,
                            color = if (selected) Color(0xFF060916) else NexaText,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Scrollable workspace body (scroll position preserved per tab)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(activeScroll)
                    .padding(bottom = 24.dp)
            ) {
                if (selectedTab == "Control Center") {
                    Text("DEVICE CONTROL CENTER", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("Real hardware & privacy state on this device", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(10.dp))

                    val wifiOn = remember(selectedTab, historyRevision) {
                        runCatching {
                            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
                            wm?.isWifiEnabled == true
                        }.getOrDefault(false)
                    }
                    val btState = remember(selectedTab, historyRevision) {
                        val hasBtPerm = if (android.os.Build.VERSION.SDK_INT >= 31) {
                            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        } else true
                        if (!hasBtPerm) "Permission needed"
                        else runCatching {
                            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE) as? android.bluetooth.BluetoothManager
                            if (bm?.adapter?.isEnabled == true) "Active" else "Off"
                        }.getOrDefault("Unavailable")
                    }
                    val brightnessPct = remember(selectedTab, historyRevision) {
                        runCatching {
                            val raw = android.provider.Settings.System.getInt(context.contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS)
                            "${(raw * 100 / 255).coerceIn(1, 100)}%"
                        }.getOrDefault("Auto")
                    }
                    val soundState = remember(selectedTab, historyRevision) {
                        runCatching {
                            val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                            val vol = am?.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) ?: 0
                            val max = am?.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                            val mode = when (am?.ringerMode) {
                                android.media.AudioManager.RINGER_MODE_SILENT -> "Silent"
                                android.media.AudioManager.RINGER_MODE_VIBRATE -> "Vibrate"
                                else -> "Normal"
                            }
                            "$mode · ${(vol * 100 / max)}%"
                        }.getOrDefault("Normal")
                    }
                    val batterySnap = remember(selectedTab, historyRevision) {
                        ai.nexa.personal.core.NexaBatteryTelemetry.read(context)
                    }
                    val a11yActive = remember(selectedTab, historyRevision) {
                        NexaPerms.accessibility(context)
                    }

                    val controls = listOf(
                        Triple("Wi-Fi", if (wifiOn) "Active" else "Off", wifiOn) to Intent(android.provider.Settings.ACTION_WIFI_SETTINGS),
                        Triple("Bluetooth", btState, btState == "Active") to Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS),
                        Triple("Display", "Brightness $brightnessPct", true) to Intent(android.provider.Settings.ACTION_DISPLAY_SETTINGS),
                        Triple("Sound", soundState, !soundState.startsWith("Silent")) to Intent(android.provider.Settings.ACTION_SOUND_SETTINGS),
                        Triple("Battery", "${batterySnap.percent}%${if (batterySnap.charging) " · Charging" else ""}", batterySnap.charging || batterySnap.percent > 20) to Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS),
                        Triple("Privacy", if (a11yActive) "Accessibility ON" else "Accessibility OFF", a11yActive) to Intent(android.provider.Settings.ACTION_PRIVACY_SETTINGS)
                    )
                    controls.chunked(2).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEach { (meta, intent) ->
                                val (cName, cStatus, cActive) = meta
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .padding(vertical = 4.dp)
                                        .nexaGlassRow(accent = if (cActive) accent else NexaMuted, selected = cActive, radius = 14.dp)
                                        .nexaInteractivePress(accent) { status = launchNexaTool(context, intent) }
                                        .padding(12.dp)
                                ) {
                                    Text(cName, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(2.dp))
                                    Text(cStatus, color = if (cActive) accent else NexaAmber, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .nexaGlassRow(accent = accent, selected = a11yActive, radius = 13.dp)
                            .nexaInteractivePress(accent) { NexaPerms.openAccessibility(context) }
                            .padding(12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (a11yActive) "Accessibility Access Active · Manage" else "Enable Accessibility for Screen Control",
                            color = NexaText,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 12.sp
                        )
                    }
                }

                if (selectedTab == "Automations") {
                    LaunchedEffect(smartRules) { ai.nexa.personal.service.NexaSmartRuleScheduler.sync(context) }
                    Text("AUTOMATION BUILDER · STEP $builderStep OF 6", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("1.Trigger", "2.Condition", "3.Action", "4.Preview", "5.Test", "6.Save").forEachIndexed { idx, label ->
                            val step = idx + 1
                            Choice(label, builderStep == step) { builderStep = step }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .nexaGlassRow(accent = accent, selected = true, radius = 16.dp)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (builderStep) {
                            1 -> {
                                Text("1. Choose Trigger", color = NexaText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                val triggerOptions = listOf(
                                    ai.nexa.personal.ai.NexaAutomationRules.BATTERY_BELOW to "Battery below",
                                    ai.nexa.personal.ai.NexaAutomationRules.BATTERY_ABOVE to "Battery above",
                                    ai.nexa.personal.ai.NexaAutomationRules.CHARGING to "Starts charging",
                                    ai.nexa.personal.ai.NexaAutomationRules.UNPLUGGED to "Unplugged"
                                )
                                triggerOptions.chunked(2).forEach { group ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        group.forEach { (value, label) ->
                                            val sel = smartTrigger == value
                                            Box(
                                                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                                    .background(if (sel) accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.05f))
                                                    .border(1.dp, if (sel) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                                    .clickable { smartTrigger = value }.padding(10.dp),
                                                contentAlignment = Alignment.Center
                                            ) { Text(label, color = if (sel) accent else NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                        }
                                    }
                                }
                                Choice("Next: Condition →", true) { builderStep = 2 }
                            }
                            2 -> {
                                Text("2. Set Condition & Name", color = NexaText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                NexaField(value = smartRuleName, onValueChange = { smartRuleName = it.take(40) }, placeholder = "Automation name (e.g. Night Battery Saver)", modifier = Modifier.fillMaxWidth())
                                if (smartTrigger == ai.nexa.personal.ai.NexaAutomationRules.BATTERY_BELOW ||
                                    smartTrigger == ai.nexa.personal.ai.NexaAutomationRules.BATTERY_ABOVE) {
                                    NexaField(value = smartThreshold, onValueChange = { smartThreshold = it.filter(Char::isDigit).take(3) }, placeholder = "Battery threshold (%)", modifier = Modifier.fillMaxWidth())
                                } else {
                                    Text("No numeric threshold needed for $smartTrigger.", color = NexaMuted, fontSize = 11.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Choice("← Back", false) { builderStep = 1 }
                                    Choice("Next: Action →", true) { builderStep = 3 }
                                }
                            }
                            3 -> {
                                Text("3. Choose Action", color = NexaText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                ai.nexa.personal.ai.NexaAutomationRules.actions.chunked(2).forEach { group ->
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        group.forEach { action ->
                                            val sel = smartAction == action
                                            Box(
                                                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                                    .background(if (sel) accent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.05f))
                                                    .border(1.dp, if (sel) accent else Color.White.copy(alpha = 0.10f), RoundedCornerShape(12.dp))
                                                    .clickable { smartAction = action }.padding(10.dp),
                                                contentAlignment = Alignment.Center
                                            ) { Text(action, color = if (sel) accent else NexaMuted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                                        }
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Choice("← Back", false) { builderStep = 2 }
                                    Choice("Next: Preview →", true) { builderStep = 4 }
                                }
                            }
                            4 -> {
                                Text("4. Preview Rule", color = NexaText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text("Name: ${smartRuleName.ifBlank { "(unnamed)" }}", color = accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                Text("WHEN $smartTrigger (${smartThreshold}%) → THEN $smartAction", color = NexaText, fontSize = 12.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Choice("← Back", false) { builderStep = 3 }
                                    Choice("Next: Test →", true) { builderStep = 5 }
                                }
                            }
                            5 -> {
                                Text("5. Test Against Live Device State", color = NexaText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Choice("Run Live Test", true) {
                                    val snap = ai.nexa.personal.core.NexaBatteryTelemetry.read(context)
                                    val encoded = ai.nexa.personal.ai.NexaAutomationRules.encode(
                                        smartRuleName.ifBlank { "TestRule" },
                                        smartTrigger,
                                        smartThreshold.toIntOrNull(),
                                        smartAction
                                    )
                                    val parsed = encoded?.let { ai.nexa.personal.ai.NexaAutomationRules.parse(it) }
                                    if (parsed == null) {
                                        builderTestResult = "Invalid configuration."
                                    } else {
                                        val matched = ai.nexa.personal.ai.NexaAutomationRules.matches(
                                            parsed,
                                            ai.nexa.personal.ai.NexaRuleSnapshot(snap.percent, snap.charging, snap.charging)
                                        )
                                        builderTestResult = if (matched) {
                                            val exec = runCatching { ai.nexa.personal.ai.NexaAutomation.route(context, parsed.action) }.getOrNull()
                                            "Matched (Battery ${snap.percent}%) · Executed: ${exec ?: "OK"}"
                                        } else {
                                            "Condition not met right now (Battery ${snap.percent}%, charging=${snap.charging}). Rule syntax valid."
                                        }
                                    }
                                }
                                if (builderTestResult.isNotBlank()) {
                                    Text(builderTestResult, color = accent, fontSize = 11.5.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Choice("← Back", false) { builderStep = 4 }
                                    Choice("Next: Save →", true) { builderStep = 6 }
                                }
                            }
                            else -> {
                                Text("6. Save Automation", color = NexaText, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Choice("Save to Device", true) {
                                    val threshold = smartThreshold.toIntOrNull()
                                    val needsThreshold = smartTrigger == ai.nexa.personal.ai.NexaAutomationRules.BATTERY_BELOW ||
                                        smartTrigger == ai.nexa.personal.ai.NexaAutomationRules.BATTERY_ABOVE
                                    val encoded = ai.nexa.personal.ai.NexaAutomationRules.encode(
                                        smartRuleName, smartTrigger, if (needsThreshold) threshold else null, smartAction
                                    )
                                    when {
                                        smartRuleName.isBlank() -> status = "Enter an automation name in Step 2."
                                        needsThreshold && (threshold == null || threshold !in 1..99) -> status = "Enter a battery threshold from 1 to 99."
                                        smartRules.any { ai.nexa.personal.ai.NexaAutomationRules.parse(it)?.name?.equals(smartRuleName.trim(), true) == true } -> status = "An automation with this name already exists."
                                        encoded == null -> status = "This automation configuration is invalid."
                                        else -> {
                                            smartRules = (smartRules + encoded).takeLast(30)
                                            NexaPrefs.smartRuleList = smartRules
                                            ai.nexa.personal.service.NexaSmartRuleScheduler.sync(context)
                                            smartRuleName = ""
                                            builderStep = 1
                                            status = "Automation saved and scheduled."
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (smartRules.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("SAVED AUTOMATIONS (${smartRules.size})", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        smartRules.forEach { encoded ->
                            val rule = ai.nexa.personal.ai.NexaAutomationRules.parse(encoded)
                            if (rule != null) {
                                val enabled = encoded !in disabledRules
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                        .nexaGlassRow(accent = accent, selected = enabled, radius = 13.dp)
                                        .padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(rule.name, color = NexaText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                        Text("IF ${rule.conditionLabel()} THEN ${rule.action}", color = NexaMuted, fontSize = 10.sp)
                                    }
                                    NexaLiquidToggle(
                                        checked = enabled,
                                        onCheckedChange = { on ->
                                            disabledRules = if (on) disabledRules - encoded else disabledRules + encoded
                                        },
                                        accent = accent,
                                        secondaryAccent = secondary
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Test", color = accent, fontSize = 10.sp, modifier = Modifier.clickable {
                                        val snap = ai.nexa.personal.core.NexaBatteryTelemetry.read(context)
                                        val matches = ai.nexa.personal.ai.NexaAutomationRules.matches(
                                            rule, ai.nexa.personal.ai.NexaRuleSnapshot(snap.percent, snap.charging, snap.charging)
                                        )
                                        status = if (!matches) "Condition not met (Battery ${snap.percent}%)."
                                        else runCatching { ai.nexa.personal.ai.NexaAutomation.route(context, rule.action) }.getOrNull() ?: "Executed."
                                    }.padding(horizontal = 6.dp, vertical = 6.dp))
                                    Text("×", color = NexaAmber, modifier = Modifier.clickable {
                                        smartRules = smartRules.filterNot { it == encoded }
                                        NexaPrefs.smartRuleList = smartRules
                                        ai.nexa.personal.service.NexaSmartRuleScheduler.sync(context)
                                    }.padding(6.dp))
                                }
                            }
                        }
                    }

                    val executionHistory = remember(historyRevision) { NexaPrefs.smartRuleHistory.reversed() }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("RUN HISTORY", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("Refresh", color = accent, fontSize = 10.sp, modifier = Modifier.clickable { historyRevision++ }.padding(4.dp))
                    }
                    if (executionHistory.isEmpty()) {
                        Text("No automation runs recorded yet.", color = NexaMuted, fontSize = 11.sp)
                    } else {
                        executionHistory.take(6).forEach { record ->
                            val parts = record.split("|", limit = 4)
                            if (parts.size == 4) {
                                Text("• ${parts[1]} (${parts[2].uppercase()}): ${parts[3]}", color = NexaMuted, fontSize = 10.5.sp)
                            }
                        }
                    }
                }

                if (showNativeCamera) NexaNativeCamera { showNativeCamera = false }
                if (selectedTab == "Tools") {
                    Text("UNIFIED CAPABILITY TOOLS", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(6.dp))
                    val allCaps = ai.nexa.personal.core.NexaUnifiedCapabilityRegistry.capabilities
                    val categories = remember(allCaps) { listOf("All") + allCaps.map { it.category }.distinct() }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        categories.forEach { cat ->
                            Choice(cat, selectedToolCategory == cat) { selectedToolCategory = cat }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(
                        Modifier.fillMaxWidth()
                            .nexaGlassRow(accent = accent, selected = true, radius = 14.dp)
                            .nexaInteractivePress(accent) { showNativeCamera = true }
                            .padding(12.dp)
                    ) {
                        Text("NEXA LIVE CAMERA (CameraX)", color = accent, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        Text("Open native in-app CameraX preview + ML Kit vision", color = NexaMuted, fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(8.dp))
                    val filteredCaps = allCaps.filter { selectedToolCategory == "All" || it.category == selectedToolCategory }
                    filteredCaps.forEach { cap ->
                        val missingPerms = cap.requiredPermissions.filter { !ai.nexa.personal.core.NexaCapabilityRegistry.isGranted(context, it) }
                        val available = missingPerms.isEmpty()
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .nexaGlassRow(accent = if (available) accent else NexaAmber, selected = available, radius = 14.dp)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(cap.displayName, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${cap.category} · ${if (cap.offlineSupported) "Offline" else "Online"} · ${cap.riskLevel.name}",
                                        color = NexaMuted,
                                        fontSize = 10.sp
                                    )
                                }
                                Choice(if (available) "Run" else "Needs Perm", available) {
                                    val res = ai.nexa.personal.core.NexaUnifiedCapabilityRegistry.execute(
                                        context,
                                        ai.nexa.personal.core.CapabilityCommand(
                                            capabilityId = cap.id,
                                            rawText = cap.voiceExamples.firstOrNull().orEmpty(),
                                            source = ai.nexa.personal.core.NexaInvocationSource.PLUGIN_CENTER,
                                            confirmed = true
                                        )
                                    )
                                    status = res.message
                                }
                            }
                            if (missingPerms.isNotEmpty()) {
                                Text("Missing: ${missingPerms.joinToString { it.name }}", color = NexaAmber, fontSize = 10.sp)
                            }
                            cap.voiceExamples.firstOrNull()?.let { ex ->
                                Text("Try saying: \"$ex\"", color = accent, fontSize = 10.5.sp)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    NexaQuickTools(context) { status = it }
                }
                if (selectedTab == "Routines") {
                Text("AUTOMATIONS", color = LocalNexaAccent.current, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                var workflows by remember { mutableStateOf(ai.nexa.personal.ai.NexaAutomationEngine.listWorkflows()) }
                val wfHistory = remember(workflows, status) { ai.nexa.personal.ai.NexaAutomationEngine.listHistory() }
                workflows.forEach { wf ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .nexaGlassRow(LocalNexaAccent.current, selected = wf.enabled, radius = 14.dp)
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(wf.name, color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Trigger: ${wf.trigger.label}${wf.requiredPermission?.let { " · Needs $it" } ?: ""}",
                                color = NexaMuted, fontSize = 10.sp
                            )
                            Text(wf.steps.joinToString(" → "), color = LocalNexaAccent.current, fontSize = 10.sp)
                        }
                        Text("Run", color = LocalNexaAccent.current, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clickable {
                                val out = ai.nexa.personal.ai.NexaAutomationEngine.executeWorkflow(context, wf)
                                status = out.joinToString(" · ")
                            }.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                        Switch(checked = wf.enabled, onCheckedChange = {
                            ai.nexa.personal.ai.NexaAutomationEngine.setWorkflowEnabled(wf.id, it)
                            workflows = ai.nexa.personal.ai.NexaAutomationEngine.listWorkflows()
                        })
                    }
                }
                if (wfHistory.isNotEmpty()) {
                    Text("Recent runs: ${wfHistory.first().workflowName} (${wfHistory.first().status})", color = NexaMuted, fontSize = 10.sp, modifier = Modifier.padding(vertical = 4.dp))
                }
                Spacer(Modifier.height(6.dp))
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
                Text("18 ROUTINE PRESETS (REAL VERIFIED EXECUTION)", color = LocalNexaAccent.current, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                var presetRefresh by remember { mutableStateOf(0) }
                var showPresetHistory by remember { mutableStateOf(false) }
                val engineRoutines = remember(presetRefresh) { ai.nexa.personal.power.NexaRoutineEngine.listRoutines(context) }
                val runHistory = remember(presetRefresh, showPresetHistory) {
                    if (showPresetHistory) ai.nexa.personal.power.NexaRoutineEngine.listRunHistory(context) else emptyList()
                }
                var lastPresetReport by remember { mutableStateOf<String?>(null) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f))
                            .clickable { showPresetHistory = !showPresetHistory }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) { Text(if (showPresetHistory) "Hide History" else "Run History", color = LocalNexaAccent.current, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                }
                if (showPresetHistory) {
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.05f)).padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Recent Routine History (${runHistory.size})", color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        if (runHistory.isEmpty()) {
                            Text("No routine runs recorded yet.", color = NexaMuted, fontSize = 10.sp)
                        } else {
                            runHistory.take(8).forEach { (id, summary) ->
                                Text("• $id: $summary", color = NexaMuted, fontSize = 10.sp)
                            }
                        }
                    }
                }
                lastPresetReport?.let { rep ->
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LocalNexaAccent.current.copy(alpha = 0.14f)).padding(10.dp)) {
                        Text(rep, color = NexaText, fontSize = 11.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                }
                engineRoutines.forEach { er ->
                    Column(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .border(1.dp, LocalNexaAccent.current.copy(alpha = 0.20f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            val schedTag = if (er.linkedAlarmId != null) "Scheduled ${String.format("%02d:%02d", er.triggerHour, er.triggerMinute)}" else "Manual"
                            Text("${er.name} · ${if (er.paused) "Paused" else er.lastStatus} · $schedTag", color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text("${er.steps.size} steps · ${er.description}", color = NexaMuted, fontSize = 10.sp)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp)).background(LocalNexaAccent.current.copy(alpha = 0.20f))
                                    .clickable {
                                        val rec = ai.nexa.personal.power.NexaRoutineEngine.runRoutineNow(context, er.id, forceManual = true)
                                        lastPresetReport = rec.formatReport()
                                        presetRefresh++
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) { Text("Run", color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold) }
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        val rec = ai.nexa.personal.power.NexaRoutineEngine.retryRoutine(context, er.id)
                                        lastPresetReport = "Retry: ${rec.formatReport()}"
                                        presetRefresh++
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) { Text("Retry", color = NexaText, fontSize = 11.sp) }
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        val res = ai.nexa.personal.power.NexaRoutineEngine.scheduleRoutineTrigger(context, er)
                                        lastPresetReport = when (res) {
                                            is ai.nexa.personal.service.ScheduleResult.Scheduled ->
                                                "Scheduled ${er.name} for ${String.format("%02d:%02d", er.triggerHour, er.triggerMinute)}."
                                            is ai.nexa.personal.service.ScheduleResult.PermissionRequired ->
                                                "Permission required to schedule ${er.name}: ${res.message}"
                                            is ai.nexa.personal.service.ScheduleResult.Failed ->
                                                "Schedule failed for ${er.name}: ${res.message}"
                                        }
                                        presetRefresh++
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) { Text("Schedule", color = LocalNexaAccent.current, fontSize = 11.sp) }
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.08f))
                                    .clickable {
                                        ai.nexa.personal.power.NexaRoutineEngine.setPaused(context, er.id, !er.paused)
                                        presetRefresh++
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) { Text(if (er.paused) "Resume" else "Pause", color = NexaMuted, fontSize = 11.sp) }
                            Box(
                                Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x33EF4444))
                                    .clickable {
                                        ai.nexa.personal.power.NexaRoutineEngine.deleteRoutine(context, er.id)
                                        lastPresetReport = "Deleted routine ${er.name}."
                                        presetRefresh++
                                    }
                                    .padding(horizontal = 8.dp, vertical = 5.dp)
                            ) { Text("Delete", color = Color(0xFFFCA5A5), fontSize = 11.sp) }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text("ROUTINES", color = LocalNexaAccent.current, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                Text("Custom Routines", color = NexaText, fontWeight = FontWeight.SemiBold)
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
                    Text("LOCAL BRAIN", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("On-device GGUF runtime (llama.cpp) & encrypted memory", color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    val localModels = remember(historyRevision) { NexaLocalModelStore.list(context) }
                    val localTotalMb = remember(localModels) { localModels.sumOf { it.sizeBytes } / (1024L * 1024L) }
                    val localEnabled = NexaLocalModelRuntimeManager.isEnabled(context)
                    val freeMb = remember { context.filesDir.usableSpace / (1024L * 1024L) }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .nexaGlassRow(accent = accent, selected = localEnabled, radius = 14.dp)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Model Status: ${if (localEnabled && localModels.isNotEmpty()) "Active (${localModels.size} imported)" else if (localModels.isNotEmpty()) "Imported (disabled)" else "No GGUF model imported"}", color = NexaText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("Offline Capability: Local commands, OCR & SQLCipher work offline; GGUF required for offline LLM chat", color = NexaMuted, fontSize = 10.5.sp)
                        Text("Local Storage: ${localTotalMb} MB used by models · ${freeMb} MB free", color = accent, fontSize = 10.5.sp)
                        Text("Memory & Privacy: Encrypted SQLCipher · Zero silent cloud fallback", color = NexaGreen, fontSize = 10.5.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    NexaLocalModelManagerPanel()
                    Spacer(Modifier.height(12.dp))
                    var localCmdInput by remember { mutableStateOf("") }
                    var localCmdOutput by remember { mutableStateOf("") }
                    Text("LOCAL COMMAND TEST", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NexaField(
                            value = localCmdInput,
                            onValueChange = { localCmdInput = it },
                            placeholder = "Test local command (e.g. 25 * 4, Translate hello)",
                            modifier = Modifier.weight(1f)
                        )
                        Choice("Test", true) {
                            routineScope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    ai.nexa.personal.ai.NexaLocalChatEngine.processWithContext(
                                        context = context,
                                        rawInput = localCmdInput,
                                        localOnlyMode = true
                                    )
                                }
                                localCmdOutput = "[${res.sourceTag}] ${res.text}"
                            }
                        }
                    }
                    if (localCmdOutput.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            localCmdOutput,
                            color = NexaText,
                            fontSize = 11.5.sp,
                            modifier = Modifier.fillMaxWidth().nexaGlassRow(accent = accent, selected = false, radius = 12.dp).padding(10.dp)
                        )
                    }
                    Spacer(Modifier.height(12.dp))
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
        val capSummary = remember(tick) { ai.nexa.personal.core.NexaCapabilityRegistry.summaryText(context) }
        Text("Permission checkup · $allowed/${items.size} allowed ($capSummary)", color = NexaMuted, fontSize = 12.sp)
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
    onSignOutSuccess: () -> Unit = {},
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
                val settingsSyncUi by ai.nexa.personal.auth.NexaCloudAccountSync.uiState.collectAsState()
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NexaAvatarImage(
                        avatarId = settingsSyncUi.selectedAvatarId.ifBlank { NexaPrefs.selectedAvatarId },
                        size = 46.dp,
                        ringWidth = 1.5.dp,
                        glassPresetId = settingsSyncUi.avatarGlassPreset.ifBlank { NexaPrefs.avatarGlassPreset }
                    )
                    Column(Modifier.weight(1f)) {
                        Text("Account", color = NexaText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            authState.email.ifBlank { authState.displayName.ifBlank { "Signed-in user" } },
                            color = NexaText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(providerLabel, color = NexaMuted, fontSize = 12.sp)
                }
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
                                accountBusy = true
                                accountStatus = ""
                                scope.launch {
                                    when (val res = ai.nexa.personal.auth.NexaAuthManager.signOutAndClearSession(context)) {
                                        is ai.nexa.personal.auth.AuthResult.Success -> {
                                            accountBusy = false
                                            onSignOutSuccess()
                                        }
                                        is ai.nexa.personal.auth.AuthResult.Error -> {
                                            accountBusy = false
                                            accountStatus = res.message
                                        }
                                        is ai.nexa.personal.auth.AuthResult.Notice -> {
                                            accountBusy = false
                                            accountStatus = res.message
                                        }
                                    }
                                }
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
                val localSyncUi by ai.nexa.personal.auth.NexaCloudAccountSync.uiState.collectAsState()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    NexaAvatarImage(
                        avatarId = localSyncUi.selectedAvatarId.ifBlank { NexaPrefs.selectedAvatarId },
                        size = 46.dp,
                        ringWidth = 1.5.dp,
                        glassPresetId = localSyncUi.avatarGlassPreset.ifBlank { NexaPrefs.avatarGlassPreset }
                    )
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
        val promptDiag = remember { ai.nexa.personal.ai.NexaPromptManager.currentDiagnostics() }
        val routerDiag = remember {
            ai.nexa.personal.ai.NexaProviderRouter.resolveActiveProvider(
                localModelInstalled = NexaPrefs.localModelEnabled
            )
        }
        SettingsInfoCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingsStatusIcon("⚡")
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Local Brain & Prompt Engine", color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Prompt v${promptDiag.activeVersion} (${promptDiag.source}) · Active tier: ${routerDiag.activeTier.name}",
                        color = NexaMuted,
                        fontSize = 11.sp
                    )
                    Text(routerDiag.statusDetail, color = NexaGreen, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                }
            }
        }
        val qaState by ai.nexa.personal.core.NexaSelfQaEngine.state.collectAsState()
        val qaScope = rememberCoroutineScope()
        var qaHistory by remember { mutableStateOf(ai.nexa.personal.core.NexaQaReportStore.loadRunHistory(context)) }
        var qaFilter by remember { mutableStateOf<ai.nexa.personal.core.QaResultState?>(null) }
        var selectedTestId by remember { mutableStateOf<String?>(null) }
        var confirmClearQa by remember { mutableStateOf(false) }
        var qaStatus by remember { mutableStateOf("") }
        val activeRun = qaState.lastRun ?: qaHistory.firstOrNull()
        val displayedTests = if (qaState.running || qaState.results.isNotEmpty()) qaState.results else activeRun?.tests.orEmpty()
        val filteredTests = if (qaFilter == null) displayedTests else displayedTests.filter { it.status == qaFilter }

        SettingsInfoCard {
            val accent = LocalNexaAccent.current
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("NEXA Self QA Test", color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    activeRun?.summaryLine() ?: ai.nexa.personal.core.NexaQaReportStore.countsSummary(),
                    color = NexaMuted,
                    fontSize = 11.sp
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice(if (qaState.running) "Running QA…" else "RUN FULL QA TEST", qaState.running) {
                        if (!qaState.running) {
                            qaStatus = ""
                            qaScope.launch {
                                val res = ai.nexa.personal.core.NexaSelfQaEngine.runQa(context, ai.nexa.personal.core.QaCategoryFilter.ALL)
                                qaHistory = ai.nexa.personal.core.NexaQaReportStore.loadRunHistory(context)
                                if (res != null) qaStatus = "Completed: ${res.summaryLine()}"
                            }
                        }
                    }
                    if (qaState.running) {
                        Choice("Cancel", false) { ai.nexa.personal.core.NexaSelfQaEngine.cancel() }
                    }
                }
                if (qaState.running && qaState.totalCount > 0) {
                    LinearProgressIndicator(
                        progress = { qaState.completedCount.toFloat() / qaState.totalCount.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                        color = accent
                    )
                    Text(
                        "${qaState.completedCount}/${qaState.totalCount} · ${qaState.currentTestName} (${qaState.elapsedMs / 1000}s)",
                        color = accent,
                        fontSize = 11.sp
                    )
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        ai.nexa.personal.core.QaCategoryFilter.VISION,
                        ai.nexa.personal.core.QaCategoryFilter.ALARM,
                        ai.nexa.personal.core.QaCategoryFilter.VOICE,
                        ai.nexa.personal.core.QaCategoryFilter.PERMISSIONS,
                        ai.nexa.personal.core.QaCategoryFilter.STORAGE_DB,
                        ai.nexa.personal.core.QaCategoryFilter.NOTIFICATIONS_FCM,
                        ai.nexa.personal.core.QaCategoryFilter.BACKGROUND,
                        ai.nexa.personal.core.QaCategoryFilter.CLOUD_NETWORK
                    ).forEach { cat ->
                        Choice(cat.label, false) {
                            if (!qaState.running) {
                                qaScope.launch {
                                    ai.nexa.personal.core.NexaSelfQaEngine.runQa(context, cat)
                                    qaHistory = ai.nexa.personal.core.NexaQaReportStore.loadRunHistory(context)
                                }
                            }
                        }
                    }
                }
                if (displayedTests.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Choice("All (${displayedTests.size})", qaFilter == null) { qaFilter = null }
                        ai.nexa.personal.core.QaResultState.entries.forEach { st ->
                            val c = displayedTests.count { it.status == st }
                            Choice("${st.name} ($c)", qaFilter == st) { qaFilter = st }
                        }
                    }
                    filteredTests.forEach { t ->
                        val stColor = when (t.status) {
                            ai.nexa.personal.core.QaResultState.PASS -> NexaGreen
                            ai.nexa.personal.core.QaResultState.FAIL -> NexaRed
                            ai.nexa.personal.core.QaResultState.BLOCKED, ai.nexa.personal.core.QaResultState.PENDING -> accent
                            ai.nexa.personal.core.QaResultState.NOT_TESTED -> NexaMuted
                        }
                        val expanded = selectedTestId == t.id
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.04f))
                                .clickable { selectedTestId = if (expanded) null else t.id }
                                .padding(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("[${t.status.name}]", color = stColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(6.dp))
                                Text(t.name, color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            }
                            if (expanded) {
                                Text("Category: ${t.category}", color = NexaMuted, fontSize = 10.sp)
                                Text("Expected: ${t.expected}", color = NexaMuted, fontSize = 10.sp)
                                Text("Actual: ${t.actual}", color = NexaText, fontSize = 10.sp)
                                if (t.reason.isNotBlank()) Text("Reason: ${t.reason}", color = stColor, fontSize = 10.sp)
                                if (t.recommendedFix.isNotBlank()) Text("Fix: ${t.recommendedFix}", color = accent, fontSize = 10.sp)
                                if (t.manualActionRequired.isNotBlank()) Text("Manual Action: ${t.manualActionRequired}", color = accent, fontSize = 10.sp)
                            }
                        }
                    }
                }
                val qaVisionStore = remember(context) { ai.nexa.personal.vision.NexaVisionModelStore(context) }
                var qaYoloReady by remember { mutableStateOf(qaVisionStore.isObjectDetectorReady()) }
                var qaModelProgress by remember { mutableStateOf(0) }
                var qaModelDownloading by remember { mutableStateOf(false) }
                var qaWorkerUrl by remember { mutableStateOf(NexaPrefs.remoteConfigUrl) }

                if (!qaYoloReady) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Choice(if (qaModelDownloading) "Downloading EfficientDet (${qaModelProgress}%)…" else "Download EfficientDet-Lite0 (4.4 MB)", qaModelDownloading) {
                            if (!qaModelDownloading) {
                                qaModelDownloading = true
                                qaScope.launch {
                                    val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        qaVisionStore.ensureObjectDetector { pct, msg ->
                                            qaScope.launch(kotlinx.coroutines.Dispatchers.Main) {
                                                qaModelProgress = pct
                                                qaStatus = msg
                                            }
                                        }
                                    }
                                    qaYoloReady = qaVisionStore.isObjectDetectorReady()
                                    qaModelDownloading = false
                                    qaStatus = res.fold(
                                        { "EfficientDet-Lite0 verified & cached offline." },
                                        { "Download failed: ${it.localizedMessage}" }
                                    )
                                }
                            }
                        }
                        if (qaModelDownloading) {
                            Choice("Cancel Download", false) { qaVisionStore.cancelDownload() }
                        }
                    }
                }
                OutlinedTextField(
                    value = qaWorkerUrl,
                    onValueChange = { qaWorkerUrl = it.take(256) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Cloudflare Worker HTTPS URL") },
                    placeholder = { Text("https://nexa-push-reminder.sbn50088.workers.dev") },
                    singleLine = true
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("Save & Test Worker", false) {
                        val normalized = ai.nexa.personal.core.NexaCloudClient.normalizeBaseUrl(qaWorkerUrl)
                        if (normalized.isBlank()) {
                            qaStatus = "Invalid URL: must start with https://"
                        } else {
                            NexaPrefs.remoteConfigUrl = normalized
                            qaWorkerUrl = normalized
                            qaScope.launch {
                                ai.nexa.personal.core.NexaSelfQaEngine.runQa(context, ai.nexa.personal.core.QaCategoryFilter.CLOUD_NETWORK)
                                qaHistory = ai.nexa.personal.core.NexaQaReportStore.loadRunHistory(context)
                            }
                        }
                    }
                }
                if (qaHistory.size >= 2) {
                    val diff = ai.nexa.personal.core.NexaQaReportStore.compareRuns(qaHistory[0], qaHistory[1])
                    Text(
                        "History: ${qaHistory.size} saved runs · Newly failed: ${diff.newlyFailed.size} · Fixed: ${diff.newlyFixed.size}",
                        color = NexaMuted,
                        fontSize = 10.sp
                    )
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Choice("EXPORT QA REPORT (PDF)", false) {
                        runCatching {
                            val pdf = ai.nexa.personal.core.NexaQaReportStore.exportPdfFile(context)
                            ai.nexa.personal.core.NexaQaReportStore.shareFile(context, pdf, "application/pdf")
                            qaStatus = "PDF exported: ${pdf.name}"
                        }.onFailure { qaStatus = "PDF export failed: ${it.localizedMessage}" }
                    }
                    Choice("EXPORT QA REPORT (JSON)", false) {
                        runCatching {
                            val json = ai.nexa.personal.core.NexaQaReportStore.exportJsonFile(context)
                            ai.nexa.personal.core.NexaQaReportStore.shareFile(context, json, "application/json")
                            qaStatus = "JSON exported: ${json.name}"
                        }.onFailure { qaStatus = "JSON export failed: ${it.localizedMessage}" }
                    }
                    Choice("Clear QA History", false) { confirmClearQa = true }
                }
                if (confirmClearQa) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Confirm clear history?", color = NexaRed, fontSize = 11.sp)
                        Choice("Yes, Clear", false) {
                            ai.nexa.personal.core.NexaQaReportStore.clearHistory(context)
                            qaHistory = emptyList()
                            confirmClearQa = false
                            qaStatus = "QA history cleared."
                        }
                        Choice("Cancel", false) { confirmClearQa = false }
                    }
                }
                if (qaStatus.isNotBlank()) Text(qaStatus, color = NexaGreen, fontSize = 11.sp)
            }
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
        SettingsInfoCard {
            val accent = LocalNexaAccent.current
            val notifHistory by ai.nexa.personal.service.NexaNotificationCenter.history.collectAsState()
            val fcmDiag by ai.nexa.personal.service.NexaNotificationCenter.diagnostics.collectAsState()
            var catRefresh by remember { mutableStateOf(0) }
            var notifPermGranted by remember { mutableStateOf(ai.nexa.personal.service.NexaNotificationCenter.hasPostNotificationPermission(context)) }
            val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
                notifPermGranted = granted
            }
            LaunchedEffect(Unit) {
                ai.nexa.personal.service.NexaNotificationCenter.loadHistory()
                ai.nexa.personal.service.NexaNotificationCenter.refreshFcmToken()
            }
            Text("🔔 Push Notifications & Diagnostics", color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(
                if (notifPermGranted) "Permission: Granted · ${notifHistory.size} saved in history"
                else "Permission: POST_NOTIFICATIONS needed for Android 13+",
                color = if (notifPermGranted) NexaGreen else NexaRed,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 2.dp)
            )
            Text(
                if (fcmDiag.tokenRegistered) "FCM Token: Registered (${fcmDiag.maskedTokenSuffix})"
                else "FCM Token: Pending registration",
                color = NexaMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp)
            )
            Text("Status: ${fcmDiag.lastDeliveryStatus}", color = NexaMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
            if (fcmDiag.lastError.isNotBlank()) {
                Text("Error: ${fcmDiag.lastError}", color = NexaRed, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!notifPermGranted && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                    Choice("Grant Permission", false) {
                        notifPermLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                Choice("Refresh Token", false) {
                    ai.nexa.personal.service.NexaNotificationCenter.refreshFcmToken()
                }
                if (fcmDiag.tokenRegistered) {
                    Choice("Copy Token", false) {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("FCM Token", NexaPrefs.fcmToken))
                    }
                }
                Choice("Test Local", false) {
                    ai.nexa.personal.service.NexaNotificationCenter.recordAndDisplay(
                        context = context,
                        title = "NEXA Push Diagnostic",
                        body = "Notification channel & deep-link tap navigation ready.",
                        category = ai.nexa.personal.service.NexaNotificationCategory.NEXA_UPDATES,
                        deepLink = "nexa://ota"
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            ai.nexa.personal.service.NexaNotificationCategory.entries.forEach { cat ->
                val enabled = remember(catRefresh) { ai.nexa.personal.service.NexaNotificationCenter.isCategoryEnabled(cat) }
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(cat.displayName, color = NexaText, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = {
                        ai.nexa.personal.service.NexaNotificationCenter.setCategoryEnabled(cat, it)
                        catRefresh++
                    })
                }
            }
            if (notifHistory.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                notifHistory.take(3).forEach { n ->
                    Text("• [${n.category.displayName}] ${n.title}: ${n.body.take(60)}", color = NexaMuted, fontSize = 10.sp)
                }
                Text("Clear notification history", color = accent, fontSize = 11.sp, modifier = Modifier.clickable {
                    ai.nexa.personal.service.NexaNotificationCenter.clearHistory()
                }.padding(top = 4.dp))
            }
        }
        SettingsInfoCard {
            val accent = LocalNexaAccent.current
            val otaState by ai.nexa.personal.core.NexaOtaUpdater.state.collectAsState()
            val pkgInfo = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull() }
            val currentName = pkgInfo?.versionName ?: "1.1.3"
            val currentCode = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                (pkgInfo?.longVersionCode ?: 10103L).toInt()
            } else {
                @Suppress("DEPRECATION") (pkgInfo?.versionCode ?: 10103)
            }
            Text("⬆ NEXA ONE Software Update", color = NexaText, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("Current: v$currentName ($currentCode)", color = NexaMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
            if (otaState.message.isNotBlank()) {
                Text(otaState.message, color = accent, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
            }
            otaState.manifest?.let { m ->
                Text("Available: v${m.latestVersionName} (${m.apkSizeBytes / (1024 * 1024)} MB · ${m.releaseDate})", color = NexaText, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                if (m.changelog.isNotBlank()) Text(m.changelog, color = NexaMuted, fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
            }
            if (otaState.stage == ai.nexa.personal.core.OtaStage.DOWNLOADING || otaState.stage == ai.nexa.personal.core.OtaStage.VERIFYING) {
                LinearProgressIndicator(
                    progress = { (otaState.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    color = accent
                )
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Choice("Check Updates", otaState.stage == ai.nexa.personal.core.OtaStage.CHECKING) {
                    ai.nexa.personal.core.NexaOtaUpdater.checkForUpdate(context, currentCode)
                }
                val manifest = otaState.manifest
                if (otaState.stage == ai.nexa.personal.core.OtaStage.AVAILABLE && manifest != null) {
                    Choice("Download & Verify", false) {
                        ai.nexa.personal.core.NexaOtaUpdater.downloadAndVerifyUpdate(context, manifest, currentCode)
                    }
                    if (!manifest.mandatory) {
                        Choice("Later", false) {
                            ai.nexa.personal.core.NexaOtaUpdater.skipUpdate(manifest)
                        }
                    }
                }
                val apk = otaState.verifiedApk
                if (otaState.stage == ai.nexa.personal.core.OtaStage.READY_TO_INSTALL && apk != null) {
                    Choice("Install Update", true) {
                        ai.nexa.personal.core.NexaOtaUpdater.launchInstaller(context, apk)
                    }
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
    val accent = LocalNexaAccent.current
    val secondary = LocalNexaTheme.current.secondaryColor

    var facts by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var learned by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var factDrafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var drafts by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var editing by remember { mutableStateOf(false) }
    var newFactKey by remember { mutableStateOf("") }
    var newFactValue by remember { mutableStateOf("") }
    var newFactTag by remember { mutableStateOf("Personal") }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var detailItem by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) } // key, value, isFact
    var status by remember { mutableStateOf("Loading encrypted memory…") }
    var isErrorStatus by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }

    fun classifyTag(key: String, isFact: Boolean): String {
        val k = key.lowercase()
        return when {
            !isFact -> "Preferences"
            k.startsWith("work_") || k.contains("meeting") || k.contains("project") -> "Work"
            k.startsWith("note_") || k.contains("note") || k.contains("draft") -> "Notes"
            else -> "Personal"
        }
    }

    fun refreshMemory() {
        scope.launch {
            loading = true
            isErrorStatus = false
            try {
                val snapshot = withContext(Dispatchers.IO) {
                    memory.factsList() to memory.learnedPreferences()
                }
                facts = snapshot.first
                learned = snapshot.second
                factDrafts = facts.associate { it.first to it.second }
                drafts = learned.associate { it.first to it.second }
                status = ""
            } catch (error: Exception) {
                isErrorStatus = true
                status = "Encrypted memory could not be opened: ${error.message ?: "unknown error"}"
            } finally {
                loading = false
            }
        }
    }

    val exportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val jsonText = withContext(Dispatchers.IO) {
                        val root = org.json.JSONObject()
                        root.put("exportedAtMillis", System.currentTimeMillis())
                        root.put("appVersion", "1.1.10")
                        val factsObj = org.json.JSONObject()
                        facts.forEach { (k, v) -> factsObj.put(k, v) }
                        val prefsObj = org.json.JSONObject()
                        learned.forEach { (k, v) -> prefsObj.put(k, v) }
                        root.put("facts", factsObj)
                        root.put("learnedPreferences", prefsObj)
                        root.toString(2)
                    }
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(jsonText.toByteArray(Charsets.UTF_8))
                        }
                    }
                    isErrorStatus = false
                    status = "Exported ${facts.size + learned.size} encrypted memories to JSON."
                } catch (e: Exception) {
                    isErrorStatus = true
                    status = "Export failed: ${e.message ?: "unable to write file"}"
                }
            }
        }
    }

    LaunchedEffect(memory) { refreshMemory() }

    val q = searchQuery.trim().lowercase()
    val filteredFacts = remember(facts, q, selectedFilter) {
        facts.filter { (k, v) ->
            val tag = classifyTag(k, true)
            val tagMatch = selectedFilter == "All" || selectedFilter == "Facts" || selectedFilter == tag
            val queryMatch = q.isEmpty() || k.lowercase().contains(q) || v.lowercase().contains(q)
            tagMatch && queryMatch
        }
    }
    val filteredLearned = remember(learned, q, selectedFilter) {
        learned.filter { (k, v) ->
            val tagMatch = selectedFilter == "All" || selectedFilter == "Preferences"
            val queryMatch = q.isEmpty() || k.lowercase().contains(q) || v.lowercase().contains(q)
            tagMatch && queryMatch
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF060916))
            .background(
                Brush.radialGradient(
                    listOf(accent.copy(alpha = 0.24f), secondary.copy(alpha = 0.12f), Color(0xFF060916)),
                    radius = 1250f
                )
            )
            .systemBarsPadding()
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .verticalScroll(rememberScrollState())
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Choice("← Back", false, onBack)
            Spacer(Modifier.weight(1f))
            Text("Memory Vault", color = NexaText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Choice("×", false, onClose)
        }
        Spacer(Modifier.height(10.dp))

        // Status & Actions bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .nexaGlassRow(accent = accent, selected = true, radius = 16.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("SQLCipher Local Persistence", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                Text("${learned.size + facts.size} saved items", color = NexaText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Choice(if (editing) "Save" else "✎ Edit", editing) {
                if (editing) {
                    if (drafts.values.any { it.isBlank() } || factDrafts.values.any { it.isBlank() }) {
                        isErrorStatus = true
                        status = "Saved items cannot be empty."
                    } else scope.launch {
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
                            if (saved) {
                                refreshMemory()
                                editing = false
                                isErrorStatus = false
                                status = "Memory updates saved."
                            } else {
                                isErrorStatus = true
                                status = "Some changes could not be saved. Try again."
                                loading = false
                            }
                        } catch (error: Exception) {
                            isErrorStatus = true
                            status = "Save failed: ${error.message ?: "unknown error"}"
                            loading = false
                        }
                    }
                } else {
                    factDrafts = facts.associate { it.first to it.second }
                    drafts = learned.associate { it.first to it.second }
                    status = ""
                    editing = true
                }
            }
            Spacer(Modifier.width(6.dp))
            Choice("Export", false) {
                exportLauncher.launch("nexa_memory_backup.json")
            }
        }

        Spacer(Modifier.height(10.dp))
        NexaField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = "Search memories, tags, preferences…",
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf("All", "Facts", "Preferences", "Personal", "Work", "Notes").forEach { tag ->
                Choice(tag, selectedFilter == tag) { selectedFilter = tag }
            }
        }

        Spacer(Modifier.height(12.dp))
        SettingsInfoCard {
            Text("ADD A MEMORY", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(7.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Personal", "Work", "Notes").forEach { t ->
                    Choice(t, newFactTag == t) { newFactTag = t }
                }
            }
            Spacer(Modifier.height(6.dp))
            NexaField(value = newFactKey, onValueChange = { newFactKey = it }, placeholder = "Memory title", modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            NexaField(value = newFactValue, onValueChange = { newFactValue = it }, placeholder = "What should NEXA remember?", modifier = Modifier.fillMaxWidth(), singleLine = false)
            Spacer(Modifier.height(8.dp))
            Choice("＋ Save memory", false) {
                val baseKey = newFactKey.trim().lowercase().replace(Regex("[^a-z0-9_ -]"), "").replace(Regex("[ -]+"), "_").take(50)
                val prefix = when (newFactTag) {
                    "Work" -> if (baseKey.startsWith("work_")) "" else "work_"
                    "Notes" -> if (baseKey.startsWith("note_")) "" else "note_"
                    else -> ""
                }
                val key = (prefix + baseKey).take(60)
                val value = newFactValue.trim()
                when {
                    baseKey.isBlank() || value.isBlank() -> { isErrorStatus = true; status = "Enter both a title and memory." }
                    value.length > 1000 -> { isErrorStatus = true; status = "Memory text must be 1,000 characters or fewer." }
                    facts.any { it.first == key } -> { isErrorStatus = true; status = "A memory with that title already exists." }
                    facts.size >= 100 -> { isErrorStatus = true; status = "Memory limit reached. Delete an item first." }
                    else -> scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                memory.rememberFact(key, value)
                                ai.nexa.personal.auth.NexaCloudAccountSync.markDirtyAndSaveVault(context, ai.nexa.personal.auth.SyncCategory.MEMORIES)
                            }
                            newFactKey = ""
                            newFactValue = ""
                            refreshMemory()
                            isErrorStatus = false
                            status = "Memory saved locally."
                        } catch (error: Exception) {
                            isErrorStatus = true
                            status = "Memory could not be saved: ${error.message ?: "unknown error"}"
                        }
                    }
                }
            }
        }

        if (loading) Text("Loading encrypted memory…", color = NexaMuted, fontSize = 12.sp)
        if (filteredFacts.isEmpty() && filteredLearned.isEmpty() && !loading) {
            SettingsInfoCard {
                Text(
                    if (q.isNotEmpty() || selectedFilter != "All") "No memories match your filter."
                    else "Nothing saved yet. Add a memory above or tell NEXA what to remember.",
                    color = NexaMuted,
                    fontSize = 13.sp
                )
            }
        }

        if (filteredFacts.isNotEmpty()) {
            Text("SAVED MEMORIES (${filteredFacts.size})", color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(6.dp))
            filteredFacts.forEachIndexed { idx, (key, value) ->
                NexaStaggeredItem(index = idx) {
                    val tag = classifyTag(key, true)
                    SettingsInfoCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { detailItem = Triple(key, value, true) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(key.removePrefix("work_").removePrefix("note_").replace('_', ' '), color = NexaText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                Text(tag, color = accent, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Choice("Delete", false) {
                                scope.launch {
                                    try {
                                        val deleted = withContext(Dispatchers.IO) {
                                            val ok = memory.deleteFact(key)
                                            if (ok) ai.nexa.personal.auth.NexaCloudAccountSync.recordMemoryDeleted(context, key)
                                            ok
                                        }
                                        refreshMemory()
                                        isErrorStatus = !deleted
                                        status = if (deleted) "Memory deleted." else "Could not delete memory."
                                    } catch (error: Exception) {
                                        isErrorStatus = true
                                        status = "Delete failed: ${error.message ?: "unknown error"}"
                                    }
                                }
                            }
                        }
                        if (editing) {
                            Spacer(Modifier.height(6.dp))
                            NexaField(value = factDrafts[key].orEmpty(), onValueChange = { factDrafts = factDrafts + (key to it) }, placeholder = "Edit saved fact", modifier = Modifier.fillMaxWidth(), singleLine = false)
                        } else {
                            Spacer(Modifier.height(4.dp))
                            Text(value, color = NexaMuted, fontSize = 12.sp, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        if (filteredLearned.isNotEmpty()) {
            Text("LEARNED PREFERENCES (${filteredLearned.size})", color = secondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
            Spacer(Modifier.height(6.dp))
            filteredLearned.forEachIndexed { idx, (key, value) ->
                NexaStaggeredItem(index = idx) {
                    SettingsInfoCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { detailItem = Triple(key, value, false) },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(key.replace('_', ' '), color = NexaText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Choice("Delete", false) {
                                scope.launch {
                                    try {
                                        val deleted = withContext(Dispatchers.IO) { memory.deleteLearnedPreference(key) }
                                        refreshMemory()
                                        isErrorStatus = !deleted
                                        status = if (deleted) "Learned preference deleted." else "Preference was not found."
                                    } catch (error: Exception) {
                                        isErrorStatus = true
                                        status = "Delete failed: ${error.message ?: "unknown error"}"
                                    }
                                }
                            }
                        }
                        if (editing) {
                            Spacer(Modifier.height(6.dp))
                            NexaField(value = drafts[key].orEmpty(), onValueChange = { drafts = drafts + (key to it) }, placeholder = "Edit saved preference", modifier = Modifier.fillMaxWidth(), singleLine = false)
                        } else {
                            Spacer(Modifier.height(4.dp))
                            Text(value, color = NexaMuted, fontSize = 12.sp, maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        if (status.isNotBlank()) {
            NexaErrorShakeContainer(errorKey = if (isErrorStatus) status else null) {
                Text(status, color = if (isErrorStatus) NexaRed else NexaGreen, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(8.dp))
        Choice("↻ Refresh", false) { refreshMemory() }
    }

    detailItem?.let { item ->
        val (key, value, isFact) = item
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { detailItem = null },
            containerColor = Color(0xFF0E1324),
            title = {
                Column {
                    Text(classifyTag(key, isFact).uppercase(), color = accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(key.replace('_', ' '), color = NexaText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(value, color = NexaText, fontSize = 13.sp)
                    Text("${value.length} characters · Encrypted SQLCipher", color = NexaMuted, fontSize = 10.5.sp)
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    detailItem = null
                    editing = true
                }) { Text("Edit", color = accent) }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { detailItem = null }) { Text("Close", color = NexaMuted) }
            }
        )
    }
}

@Composable
internal fun RemindersDetailScreen(
    onBack: () -> Unit,
    onClose: () -> Unit,
    onOpenCalendar: (() -> Unit)? = null
) {
    NexaReminderScreen(onBack = onBack, onClose = onClose, onOpenCalendar = onOpenCalendar)
}
