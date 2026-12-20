package ai.nexa.personal.ui

import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.offset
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaBus
import ai.nexa.personal.core.NexaPerms
import ai.nexa.personal.audio.NexaWakeModel
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaState
import ai.nexa.personal.service.NexaWakeService
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.sin

internal val NexaPalette = listOf(
    0xFFA855F7L, 0xFF22D3EEL, 0xFF2563EBL, 0xFFEC4899L, 0xFF10B981L, 0xFFF59E0BL,
    0xFFEF4444L, 0xFFFB7185L, 0xFF34D399L, 0xFF0EA5E9L, 0xFF6366F1L, 0xFFA3E635L,
    0xFF14B8A6L, 0xFF06B6D4L, 0xFF8B5CF6L, 0xFFD946EEL, 0xFFF97316L, 0xFFEAB308L,
    0xFF84CC16L, 0xFF22C55EL, 0xFF0D9488L, 0xFF3B82F6L, 0xFF4F46E5L, 0xFFBE123CL,
    0xFFFB923CL, 0xFF2DD4BFL, 0xFFC084FCL, 0xFFF0ABFCL, 0xFF93C5FDL, 0xFFFDA4AEL
)

@Composable
fun NexaApp() {
    val context = LocalContext.current
    val state by NexaBus.state.collectAsState()
    val amplitude by NexaBus.amplitude.collectAsState()
    val status by NexaBus.status.collectAsState()
    val recognizedSpeech by NexaBus.recognizedSpeech.collectAsState()
    val messages by NexaBus.messages.collectAsState()

    LaunchedEffect(recognizedSpeech, NexaPrefs.showWhatNexaHeard) {
        val shown = recognizedSpeech
        if (shown.isNotBlank() && NexaPrefs.showWhatNexaHeard) {
            delay(4_000L)
            if (NexaBus.recognizedSpeech.value == shown) NexaBus.clearRecognizedSpeech()
        }
    }
    val muted by NexaBus.muted.collectAsState()
    val wakeRunning by NexaBus.wakeRunning.collectAsState()
    val orbReaction by NexaBus.orbReaction.collectAsState()

    var accentValue by remember { mutableLongStateOf(NexaPrefs.orbColor) }
    var showSettings by remember { mutableStateOf(false) }
    var showType by remember { mutableStateOf(false) }
    var showProfile by remember { mutableStateOf(false) }
    var showSelfTest by remember { mutableStateOf(false) }
    var showPermissions by remember { mutableStateOf(false) }
    var showReport by remember { mutableStateOf(false) }
    var showProfileSettings by remember { mutableStateOf(false) }
    var showSavedMemoryDetail by remember { mutableStateOf(false) }
    var showReminderDetail by remember { mutableStateOf(false) }
    var showAutomations by remember { mutableStateOf(false) }
    var showHeyModal by remember { mutableStateOf(false) }
    var showCallModal by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var tick by remember { mutableIntStateOf(0) }
    var showReactionTray by remember { mutableStateOf(false) }
    var reactionNote by remember { mutableStateOf("") }

    // Keep Android system Back consistent with the visible in-app navigation.
    val hasOverlay = showSettings || showType || showProfile || showSelfTest ||
        showPermissions || showReport || showProfileSettings || showSavedMemoryDetail ||
        showReminderDetail || showAutomations || showHeyModal || showCallModal || showReactionTray
    BackHandler(enabled = hasOverlay) {
        when {
            showSavedMemoryDetail -> { showSavedMemoryDetail = false; showProfileSettings = true }
            showReminderDetail -> { showReminderDetail = false; showProfileSettings = true }
            showProfileSettings -> { showProfileSettings = false; showProfile = true }
            showSelfTest -> { showSelfTest = false; showProfile = true }
            showPermissions -> { showPermissions = false; showProfile = true }
            showReport -> { showReport = false; showProfile = true }
            showProfile -> showProfile = false
            showAutomations -> showAutomations = false
            // Hey NEXA is rendered above Settings, so dismiss it first.
            showCallModal -> showCallModal = false
            showHeyModal -> showHeyModal = false
            showSettings -> showSettings = false
            showType -> showType = false
            showReactionTray -> showReactionTray = false
        }
    }
    var reactionEmoji by remember { mutableStateOf("❤️") }

    val accent = Color(accentValue.toInt())
    val micGranted = NexaPerms.mic(context)
    val live = state != NexaState.PASSIVE_WAKE

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { tick++ }

    LaunchedEffect(Unit) {
        while (true) {
            if (NexaPrefs.orbAutoCycle) {
                val current = NexaPalette.indexOf(accentValue).let { if (it < 0) 0 else it }
                accentValue = NexaPalette[(current + 1) % NexaPalette.size]
                NexaPrefs.orbColor = accentValue
            }
            delay(2200)
        }
    }

    LaunchedEffect(orbReaction) {
        if (orbReaction.isNotBlank()) {
            val parts = orbReaction.split("|", limit = 2)
            val kind = parts.firstOrNull().orEmpty()
            reactionEmoji = when (kind) {
                "hug" -> "🤗"
                "kiss" -> "😘"
                "like" -> "👍"
                "thanks" -> "🙏"
                "celebrate" -> "🎉"
                "laugh" -> "😂"
                "comfort" -> "🫶"
                "cheer" -> "✨"
                "surprise" -> "😮"
                "thinking" -> "💭"
                "heart", "love" -> "❤️"
                else -> "💖"
            }
            reactionNote = parts.getOrNull(1).orEmpty().ifBlank { "I’m right here with you." }
            showReactionTray = false
            delay(5200)
            reactionNote = ""
            NexaBus.clearOrbReaction()
        }
    }
    LaunchedEffect(reactionNote) { if (reactionNote.isNotBlank()) { delay(5200); if (orbReaction.isBlank()) reactionNote = "" } }

    LaunchedEffect(showSettings, showProfile, showSelfTest, showPermissions, showReport, showHeyModal, showCallModal, showAutomations) {
        while (showSettings || showProfile || showSelfTest || showPermissions || showReport || showHeyModal || showCallModal || showAutomations) {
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
                Manifest.permission.CALL_PHONE,
                Manifest.permission.READ_CALL_LOG,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        )
    }

    CompositionLocalProvider(LocalNexaAccent provides accent) {
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(primary = accent, secondary = accent, tertiary = accent)) {
    Box(
        modifier = Modifier.fillMaxSize().background(
            Brush.radialGradient(
                colors = listOf(
                    accent.copy(alpha = 0.22f),
                    Color(0xFF10141A).copy(alpha = 0.94f),
                    NexaBackground
                ),
                radius = 1450f
            )
        )
    ) {
        AmbientGlow(accent = accent, state = state)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 18.dp)
        ) {
            NexaTopBar(
                accent = accent,
                wakeRunning = wakeRunning,
                onHistory = { showAutomations = true },
                onType = { showType = !showType },
                onSettings = { showSettings = !showSettings },
                onProfile = { showProfile = true }
            )

            Box(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Box(contentAlignment = Alignment.Center) {
                    OrbHalo(accent = accent, amplitude = amplitude, state = state)
                    NexaOrb(
                        state = state,
                        amplitude = amplitude,
                        accent = accent,
                        muted = muted,
                        modifier = Modifier.size(258.dp),
                        onTap = { showReactionTray = !showReactionTray }
                    )
                    if (showReactionTray || reactionNote.isNotBlank()) {
                        Column(
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (reactionNote.isNotBlank()) {
                                Text(
                                    "$reactionEmoji  NEXA · $reactionNote",
                                    color = NexaText,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clip(RoundedCornerShape(18.dp))
                                        .background(Color(0xDD171323))
                                        .border(1.dp, accent.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                            }
                            if (showReactionTray) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                                        .background(Color(0xDD171323))
                                        .border(1.dp, Color.White.copy(alpha = 0.13f), RoundedCornerShape(18.dp))
                                        .padding(7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)
                                ) {
                                    listOf("❤️ Love", "🤗 Hug", "👍 Like", "🙏 Thanks", "🎉 Yay").forEach { reaction ->
                                        Text(
                                            reaction,
                                            color = NexaText,
                                            fontSize = 10.sp,
                                            modifier = Modifier.clip(RoundedCornerShape(14.dp))
                                                .clickable {
                                                    reactionEmoji = reaction.substringBefore(" ")
                                                    reactionNote = when (reaction.substringAfter(" ", "")) { "Love" -> "Sending you warmth."; "Hug" -> "A big virtual hug for you."; "Like" -> "That gets my approval!"; "Thanks" -> "Always happy to help."; else -> "Let’s celebrate!" }
                                                    showReactionTray = false
                                                }
                                                .padding(horizontal = 5.dp, vertical = 9.dp)
                                        )
                                    }
                                }
                            } else {
                                Text(
                                    "Tap orb for reactions",
                                    color = NexaMuted,
                                    fontSize = 10.sp,
                                    modifier = Modifier.clickable { showReactionTray = true }
                                )
                            }
                        }
                    }
                }
            }

            if (NexaPrefs.showWhatNexaHeard && recognizedSpeech.isNotBlank()) {
                Text(
                    "Heard: $recognizedSpeech",
                    color = NexaText,
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.White.copy(alpha = 0.07f))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
                Spacer(Modifier.height(8.dp))
            }
            StatusRow(status = status, accent = accent, state = state)

            Spacer(Modifier.height(12.dp))

            WaveformPill(amplitude = amplitude, state = state, accent = accent)

            Spacer(Modifier.height(20.dp))

            BottomControls(
                live = live,
                muted = muted,
                accent = accent,
                onMic = {
                    if (!micGranted) {
                        askPermissions()
                        showSelfTest = true
                    } else {
                        NexaWakeService.talk(context)
                    }
                },
                onMute = { NexaWakeService.toggleMute(context) },
                onHangUp = { NexaWakeService.hangUp(context) },
                onCamera = { NexaWakeService.sendText(context, "open camera") }
            )

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = when {
                        !micGranted -> "Microphone permission needed"
                        wakeRunning -> "Hey NEXA is on"
                        NexaPrefs.heyNexa && !NexaWakeModel.ready(context) -> "Tap the mic to start"
                        NexaPrefs.heyNexa -> "Starting wake listener"
                        else -> "Hey NEXA is off"
                    },
                    color = if (wakeRunning) NexaGreen else NexaMuted,
                    fontSize = 12.sp
                )
            }
            if (NexaPrefs.heyNexa && !NexaWakeModel.ready(context)) {
                Spacer(Modifier.height(10.dp))
                Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 34.dp)) {
                    WakeModelDownload(context)
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        if (showType) {
            TypeModePanel(
                messages = messages,
                typed = typed,
                onTyped = { typed = it },
                hasKey = NexaPrefs.geminiKey.isNotBlank(),
                onOpenProfile = { showType = false; showProfile = true },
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

        if (showAutomations) {
            NexaAutomationsPanel(onClose = { showAutomations = false })
        }

        if (showSettings) {
            SettingsPopover(
                accent = accent,
                accentValue = accentValue,
                wakeRunning = wakeRunning,
                onAccent = {
                    accentValue = it
                    NexaPrefs.orbColor = it
                },
                onClose = { showSettings = false },
                onOpenProfile = { showSettings = false; showProfile = true },
                onHeyModal = { showHeyModal = true },
                onCallModal = { showCallModal = true },
                tick = tick
            )
        }

        if (showHeyModal) {
            HeyNexaModal(onClose = { showHeyModal = false }, tick = tick)
        }
        if (showCallModal) {
            CallAssistantModal(onClose = { showCallModal = false }, tick = tick, onRefresh = { tick++ })
        }

        if (showProfile) {
            ProfileScreen(
                onClose = { showProfile = false },
                onSelfTest = {
                    showProfile = false
                    showSelfTest = true
                },
                onPermissions = { showProfile = false; showPermissions = true },
                onReport = { showProfile = false; showReport = true },
                onSettings = { showProfile = false; showProfileSettings = true }
            )
        }

        if (showSelfTest) {
            SelfTestScreen(
                onBack = { showSelfTest = false; showProfile = true },
                onClose = { showSelfTest = false },
                onRequestMic = { askPermissions() },
                tick = tick
            )
        }

        if (showPermissions) {
            PermissionsScreen(
                onBack = { showPermissions = false; showProfile = true },
                onClose = { showPermissions = false },
                tick = tick,
                onRefresh = { tick++ }
            )
        }

        if (showReport) {
            ReportScreen(onBack = { showReport = false; showProfile = true }, onClose = { showReport = false })
        }
        if (showProfileSettings) {
            ProfileSettingsScreen(
                onBack = { showProfileSettings = false; showProfile = true },
                onClose = { showProfileSettings = false },
                onRunAgain = { showProfileSettings = false; showSelfTest = true; tick++ },
                onFeedback = { showProfileSettings = false; showReport = true },
                onSavedMemory = { showProfileSettings = false; showSavedMemoryDetail = true },
                onReminders = { showProfileSettings = false; showReminderDetail = true }
            )
        }
        if (showSavedMemoryDetail) {
            SavedByNexaScreen(
                onBack = { showSavedMemoryDetail = false; showProfileSettings = true },
                onClose = { showSavedMemoryDetail = false; showProfileSettings = false; showProfile = false }
            )
        }
        if (showReminderDetail) {
            RemindersDetailScreen(
                onBack = { showReminderDetail = false; showProfileSettings = true },
                onClose = { showReminderDetail = false; showProfileSettings = false; showProfile = false }
            )
        }
    }
    }
    }
}

/** The obsidian canvas with the accent bloom behind the orb, exactly where the orb sits. */
@Composable
private fun AmbientGlow(accent: Color, state: NexaState) {
    val transition = rememberInfiniteTransition(label = "ambient")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(7000, easing = LinearEasing), RepeatMode.Reverse),
        label = "drift"
    )
    val boost = if (state == NexaState.SPEAKING_WITH_BARGE_IN || state == NexaState.ACTIVE_LISTENING) 1.18f else 1f
    Canvas(modifier = Modifier.fillMaxSize()) {
        val center = Offset(size.width * (0.5f + (drift - 0.5f) * 0.06f), size.height * 0.44f)
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(
                    accent.copy(alpha = 0.30f * boost),
                    accent.copy(alpha = 0.10f * boost),
                    Color.Transparent
                ),
                center = center,
                radius = size.minDimension * 0.85f
            )
        )
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF0A0616).copy(alpha = 0.55f), Color.Transparent, Color(0xFF06060C))
            )
        )
    }
}

@Composable
private fun NexaTopBar(
    accent: Color,
    wakeRunning: Boolean,
    onHistory: () -> Unit,
    onType: () -> Unit,
    onSettings: () -> Unit,
    onProfile: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().height(58.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NexaGlassButton(NexaGlyphKind.MENU, NexaText, onClick = onHistory)
        Spacer(Modifier.width(10.dp))
        NexaGlassButton(NexaGlyphKind.KEYBOARD, NexaText, onClick = onType)
        Spacer(Modifier.weight(1f))
        Text(
            text = "N E X A",
            color = NexaText,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 4.sp
        )
        Spacer(Modifier.weight(1f))
        NexaGlassButton(
            kind = NexaGlyphKind.DOTS,
            tint = NexaText,
            badge = if (wakeRunning) NexaGreen else null,
            onClick = onSettings
        )
        Spacer(Modifier.width(10.dp))
        NexaGlassButton(NexaGlyphKind.PROFILE, NexaText, onClick = onProfile)
    }
}

/** Inner tick ring plus the outer cyan dotted ring, both driven by real amplitude. */
@Composable
private fun OrbHalo(accent: Color, amplitude: Float, state: NexaState) {
    val transition = rememberInfiniteTransition(label = "halo")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(24000, easing = LinearEasing), RepeatMode.Restart),
        label = "haloSpin"
    )
    val counter by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(38000, easing = LinearEasing), RepeatMode.Restart),
        label = "haloCounter"
    )
    val listening = state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S
    Canvas(modifier = Modifier.size(360.dp)) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val base = size.minDimension / 2f
        val ring = base * (0.86f + amplitude * 0.04f)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(accent.copy(alpha = 0.34f), accent.copy(alpha = 0.05f), Color.Transparent),
                center = c,
                radius = ring * 1.08f
            ),
            radius = ring * 1.08f,
            center = c
        )

        drawCircle(
            color = accent.copy(alpha = if (listening) 0.85f else 0.45f),
            radius = ring,
            center = c,
            style = Stroke(width = size.minDimension * 0.006f)
        )

        rotate(spin, pivot = c) {
            val ticks = 72
            for (i in 0 until ticks) {
                val angle = (i.toFloat() / ticks) * 2f * Math.PI.toFloat()
                val long = i % 6 == 0
                val inner = ring * (if (long) 0.90f else 0.93f)
                val outer = ring * 0.965f
                drawLine(
                    color = accent.copy(alpha = if (long) 0.75f else 0.30f),
                    start = Offset(c.x + cos(angle) * inner, c.y + sin(angle) * inner),
                    end = Offset(c.x + cos(angle) * outer, c.y + sin(angle) * outer),
                    strokeWidth = size.minDimension * (if (long) 0.0055f else 0.0035f),
                    cap = StrokeCap.Round
                )
            }
        }

        rotate(counter, pivot = c) {
            val dots = 96
            val r = base * 0.995f
            for (i in 0 until dots) {
                val angle = (i.toFloat() / dots) * 2f * Math.PI.toFloat()
                val alpha = 0.18f + 0.55f * abs(sin((i.toFloat() / dots) * 3f * PI.toFloat()))
                drawCircle(
                    color = Color(0xFF67E8F9).copy(alpha = alpha),
                    radius = size.minDimension * 0.006f,
                    center = Offset(c.x + cos(angle) * r, c.y + sin(angle) * r)
                )
            }
        }
    }
}

@Composable
private fun StatusRow(status: String, accent: Color, state: NexaState) {
    val dot = when (state) {
        NexaState.SPEAKING_WITH_BARGE_IN -> accent
        NexaState.THINKING_OR_EXECUTING -> NexaGreen
        NexaState.PASSIVE_WAKE -> NexaMuted
        else -> accent
    }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 30.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(9.dp))
        Text(
            text = status,
            color = NexaText,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun WaveformPill(amplitude: Float, state: NexaState, accent: Color) {
    val transition = rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2 * Math.PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "phase"
    )
    val bars = 32
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(26.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(40.dp)) {
            val gap = size.width / bars
            val active = state != NexaState.PASSIVE_WAKE
            val energy = if (active) 0.35f + amplitude * 0.9f else 0.18f
            for (i in 0 until bars) {
                val wave = abs(sin(phase + i * 0.55f)) * 0.6f + 0.25f
                val h = (size.height * wave * energy).coerceIn(3f, size.height)
                val x = gap * i + gap / 2f
                drawLine(
                    color = accent.copy(alpha = 0.35f + wave * 0.45f),
                    start = Offset(x, (size.height - h) / 2f),
                    end = Offset(x, (size.height + h) / 2f),
                    strokeWidth = gap * 0.42f,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun BottomControls(
    live: Boolean,
    muted: Boolean,
    accent: Color,
    onMic: () -> Unit,
    onMute: () -> Unit,
    onHangUp: () -> Unit,
    onCamera: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (live) {
            CircleAction(NexaGlyphKind.MIC_OFF, if (muted) NexaAmber else NexaText, 52.dp, onMute)
            Spacer(Modifier.width(16.dp))
        }
        Box(
            modifier = Modifier
                .size(78.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = if (live)
                            listOf(Color(0xFF34D399), Color(0xFF059669))
                        else
                            listOf(accent.copy(alpha = 0.95f), accent.copy(alpha = 0.55f))
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape)
                .clickable { if (live) onHangUp() else onMic() },
            contentAlignment = Alignment.Center
        ) {
            NexaGlyph(
                kind = when {
                    live -> NexaGlyphKind.CALL
                    muted -> NexaGlyphKind.MIC_OFF
                    else -> NexaGlyphKind.MIC
                },
                tint = Color.White,
                size = 30.dp
            )
        }
        if (live) {
            Spacer(Modifier.width(16.dp))
            CircleAction(NexaGlyphKind.CAMERA, NexaText, 52.dp, onCamera)
        }
    }
}

@Composable
private fun CircleAction(kind: NexaGlyphKind, tint: Color, size: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.07f))
            .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        NexaGlyph(kind = kind, tint = tint, size = size * 0.42f)
    }
}

@Composable
internal fun GlassCard(
    modifier: Modifier = Modifier,
    accent: Color = LocalNexaAccent.current,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(26.dp))
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xF21A1626), Color(0xF20C0A14))
                )
            )
            .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(26.dp))
            .padding(18.dp)
    ) {
        content()
    }
}
