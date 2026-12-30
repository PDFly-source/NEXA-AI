package ai.nexa.personal.ui

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaCapabilityId
import ai.nexa.personal.core.NexaCapabilityRegistry
import ai.nexa.personal.core.NexaMessage
import ai.nexa.personal.core.NexaPrefs
import ai.nexa.personal.core.NexaState
import ai.nexa.personal.service.NexaAlarmStore
import ai.nexa.personal.service.NexaReminderStatus
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private object NexaSpecColors {
    val bgTop = Color(0xFF03102A)
    val bgMid = Color(0xFF070B38)
    val bgBottom = Color(0xFF12063A)
    val cyan = Color(0xFF35D6FF)
    val blue = Color(0xFF3D7BFF)
    val purple = Color(0xFF8B4DFF)
    val textPrimary = Color(0xFFF2F5FF)
    val textSecondary = Color(0xFF7FA8E8)
    val glassFill = Color(0xFF14285A).copy(alpha = 0.40f)
    val glassBorder = Color(0xFF7FB4FF).copy(alpha = 0.35f)
    val green = Color(0xFF2EF2B0)
    val red = Color(0xFFFF5A79)
}

data class NexaDeviceTelemetry(
    val batteryPercent: Int,
    val isCharging: Boolean,
    val brainLabel: String,
    val brainReadyRatio: Float,
    val isOnline: Boolean,
    val memoryReady: Boolean,
    val visionReady: Boolean,
    val voiceReady: Boolean,
    val systemReady: Boolean
)

data class NexaProactiveInsight(
    val title: String,
    val subtitle: String,
    val hasReminder: Boolean
)

object NexaHomeTelemetry {

    fun isReducedMotion(context: Context): Boolean {
        if (NexaPrefs.reducedMotionEnabled) return true
        return runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }

    fun greetingForHour(hour24: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): String = when (hour24) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..20 -> "Good evening"
        else -> "Good night"
    }

    fun readTelemetry(context: Context, batteryIntent: Intent? = null): NexaDeviceTelemetry {
        val battery = ai.nexa.personal.core.NexaBatteryTelemetry.read(context, batteryIntent)
        val batteryPct = battery.percent
        val charging = battery.charging

        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val netCaps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val online = netCaps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

        val localModelReady = NexaPrefs.localModelEnabled && NexaPrefs.localModelPath.isNotBlank()
        val hasGemini = NexaPrefs.geminiKey.isNotBlank()
        val hasOllama = NexaPrefs.ollamaEnabled && NexaPrefs.ollamaBaseUrl.isNotBlank()
        val brainLabel = when {
            localModelReady && online -> "HYBRID"
            localModelReady -> "LOCAL"
            hasGemini && online -> "LIVE"
            hasOllama && online -> "OLLAMA"
            online -> "CORE"
            else -> "OFFLINE"
        }
        val voiceReady = NexaCapabilityRegistry.isGranted(context, NexaCapabilityId.MICROPHONE)
        val visionReady = NexaCapabilityRegistry.isGranted(context, NexaCapabilityId.CAMERA)
        val memoryReady = NexaPrefs.secureStorageAvailable
        val systemReady = NexaCapabilityRegistry.isGranted(context, NexaCapabilityId.NOTIFICATIONS)
        val readyCount = listOf(localModelReady || hasGemini || hasOllama, voiceReady, visionReady, memoryReady, systemReady).count { it }
        val ratio = (readyCount / 5f).coerceIn(0.2f, 1f)

        return NexaDeviceTelemetry(
            batteryPercent = batteryPct,
            isCharging = charging,
            brainLabel = brainLabel,
            brainReadyRatio = ratio,
            isOnline = online,
            memoryReady = memoryReady,
            visionReady = visionReady,
            voiceReady = voiceReady,
            systemReady = systemReady
        )
    }

    fun buildProactiveInsight(telemetry: NexaDeviceTelemetry): NexaProactiveInsight {
        val now = System.currentTimeMillis()
        val next = NexaAlarmStore.listAll()
            .filter { it.enabled && it.status == NexaReminderStatus.ACTIVE && it.triggerAtMillis > now }
            .minByOrNull { it.triggerAtMillis }

        val batteryNote = when {
            telemetry.isCharging -> "Charging · ${telemetry.batteryPercent}%"
            telemetry.batteryPercent <= 15 -> "Low battery (${telemetry.batteryPercent}%) · Plug in soon"
            telemetry.batteryPercent >= 50 -> "Battery is enough for tonight (${telemetry.batteryPercent}%)"
            else -> "Battery at ${telemetry.batteryPercent}%"
        }

        return if (next != null) {
            val calNext = Calendar.getInstance().apply { timeInMillis = next.triggerAtMillis }
            val calToday = Calendar.getInstance()
            val dayPrefix = when {
                calNext.get(Calendar.YEAR) == calToday.get(Calendar.YEAR) &&
                    calNext.get(Calendar.DAY_OF_YEAR) == calToday.get(Calendar.DAY_OF_YEAR) -> "Today"
                calNext.get(Calendar.YEAR) == calToday.get(Calendar.YEAR) &&
                    calNext.get(Calendar.DAY_OF_YEAR) == calToday.get(Calendar.DAY_OF_YEAR) + 1 -> "Tomorrow"
                else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(next.triggerAtMillis))
            }
            val timeStr = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(next.triggerAtMillis))
            NexaProactiveInsight(
                title = "$dayPrefix, $timeStr — ${next.title}",
                subtitle = batteryNote,
                hasReminder = true
            )
        } else {
            NexaProactiveInsight(
                title = "No upcoming reminders",
                subtitle = "$batteryNote · Tap to schedule",
                hasReminder = false
            )
        }
    }

    private val suggestions = listOf(
        "Try \"Set alarm for 7 AM\"",
        "Try \"Remember where I kept my keys\"",
        "Try \"Translate this into Assamese\"",
        "Try \"Summarise my notifications\"",
        "Try \"Open Camera and describe what you see\"",
        "Try \"Start my morning routine\""
    )

    fun dailySuggestion(rotationOffset: Int = 0): String {
        val cal = Calendar.getInstance()
        val idx = (cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.DAY_OF_YEAR) + rotationOffset) % suggestions.size
        return suggestions[idx.coerceIn(0, suggestions.lastIndex)]
    }
}

/**
 * Exact 393 x 869 scaled Home Screen canvas matching the NEXA Living Core specification.
 */
@Composable
fun NexaLivingCoreHomeScreen(
    context: Context,
    state: NexaState,
    amplitude: Float,
    accent: Color,
    secondaryAccent: Color,
    live: Boolean,
    muted: Boolean,
    executing: Boolean,
    micGranted: Boolean,
    wakeRunning: Boolean,
    recognizedSpeech: String,
    messages: List<NexaMessage>,
    reactionEmoji: String,
    reactionNote: String,
    showReactionTray: Boolean,
    onSelectReaction: (emoji: String, note: String) -> Unit,
    onHistory: () -> Unit,
    onType: () -> Unit,
    onSettings: () -> Unit,
    onProfile: () -> Unit,
    onOrbTap: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenRoutines: () -> Unit,
    onOpenTranslate: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenPlugins: () -> Unit,
    onSuggestionTap: (String) -> Unit,
    onMicClick: () -> Unit,
    onMuteClick: () -> Unit,
    onHangUpClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var telemetry by remember { mutableStateOf(NexaHomeTelemetry.readTelemetry(context)) }
    DisposableEffect(context) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                telemetry = NexaHomeTelemetry.readTelemetry(context)
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        runCatching { context.registerReceiver(receiver, filter) }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }
    LaunchedEffect(state, executing) {
        telemetry = NexaHomeTelemetry.readTelemetry(context)
    }

    val reducedMotion = remember(context) { NexaHomeTelemetry.isReducedMotion(context) }
    val livingState = remember(state, executing, telemetry.isOnline) {
        mapNexaStateToLivingState(
            state = state,
            executing = executing,
            isOffline = !telemetry.isOnline
        )
    }
    val insight = remember(telemetry) { NexaHomeTelemetry.buildProactiveInsight(telemetry) }
    var suggestionRotation by remember { mutableStateOf(0) }
    val suggestion = remember(suggestionRotation) { NexaHomeTelemetry.dailySuggestion(suggestionRotation) }
    var showRadialMenu by remember { mutableStateOf(false) }

    var booted by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { booted = true }
    val bootProgress by animateFloatAsState(
        targetValue = if (booted) 1f else 0f,
        animationSpec = tween(if (reducedMotion) 0 else 750, easing = FastOutSlowInEasing),
        label = "coreBoot"
    )

    val transition = rememberInfiniteTransition(label = "livingCoreSpec")
    val ringSlow by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(
                durationMillis = if (reducedMotion) 1 else if (livingState == NexaOrbLivingState.THINKING) 14000 else 48000,
                easing = LinearEasing
            ),
            RepeatMode.Restart
        ),
        label = "ringSlow"
    )
    val ringCounter by transition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            tween(
                durationMillis = if (reducedMotion) 1 else if (livingState == NexaOrbLivingState.THINKING) 18000 else 60000,
                easing = LinearEasing
            ),
            RepeatMode.Restart
        ),
        label = "ringCounter"
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (reducedMotion) 1 else 2800, easing = FastOutSlowInEasing),
            RepeatMode.Reverse
        ),
        label = "pulse"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(NexaSpecColors.bgTop, NexaSpecColors.bgMid, NexaSpecColors.bgBottom)
                )
            )
    ) {
        // Full-bleed nebula backdrop & sparse particles
        SpecBackdropCanvas(state = state, reducedMotion = reducedMotion, pulse = pulse)

        // Safe-area scaled 393 x 869 stage
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            val s = min(maxWidth.value / 393f, maxHeight.value / 869f).coerceAtLeast(0.5f)
            fun Float.sx() = (this * s).dp
            fun Int.sx() = (this * s).dp
            fun Float.spx() = (this * s).sp

            Box(
                modifier = Modifier
                    .size(width = 393f.sx(), height = 869f.sx())
            ) {
                // 1. TOP HEADER (y = 34)
                SpecHeaderButton(cx = 32f, cy = 34f, s = s, kind = SpecIconKind.MENU, onClick = onHistory)
                SpecHeaderButton(cx = 76f, cy = 34f, s = s, kind = SpecIconKind.KEYBOARD, onClick = onType)
                SpecHeaderButton(
                    cx = 317f,
                    cy = 34f,
                    s = s,
                    kind = SpecIconKind.DOTS,
                    badgeColor = if (wakeRunning) NexaSpecColors.cyan else null,
                    onClick = onSettings
                )
                SpecHeaderButton(cx = 360f, cy = 34f, s = s, kind = SpecIconKind.PROFILE, onClick = onProfile)

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = (34f - 11f).sx()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "NEXA",
                        color = NexaSpecColors.textPrimary,
                        fontSize = 17f.spx(),
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (10f * s).sp
                    )
                }

                // 4dp cyan dot at (197, 52) with 60dp fading horizontal line
                Canvas(
                    modifier = Modifier
                        .offset(x = (197f - 30f).sx(), y = (52f - 4f).sx())
                        .size(width = 60f.sx(), height = 8f.sx())
                ) {
                    val cy = size.height / 2f
                    val cx = size.width / 2f
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(Color.Transparent, NexaSpecColors.cyan.copy(alpha = 0.75f), Color.Transparent)
                        ),
                        start = Offset(0f, cy),
                        end = Offset(size.width, cy),
                        strokeWidth = 1f * s * density
                    )
                    drawCircle(
                        color = NexaSpecColors.cyan,
                        radius = 2f * s * density,
                        center = Offset(cx, cy)
                    )
                }

                // 2. GREETING (y = 88) & HALO DISC (y = 117) & NEXA CORE ACTIVE (y = 154)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = (88f - 13f).sx()),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = NexaHomeTelemetry.greetingForHour(),
                        color = NexaSpecColors.textPrimary,
                        fontSize = 19f.spx(),
                        fontWeight = FontWeight.Normal
                    )
                }

                // Halo disc centered at (197, 117), width 340dp, height 34dp
                Canvas(
                    modifier = Modifier
                        .offset(x = (197f - 170f).sx(), y = (117f - 17f).sx())
                        .size(width = 340f.sx(), height = 34f.sx())
                ) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    // 340dp fading horizontal light streak
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(Color.Transparent, NexaSpecColors.cyan.copy(alpha = 0.45f), Color.Transparent)
                        ),
                        start = Offset(0f, cy),
                        end = Offset(size.width, cy),
                        strokeWidth = 1.2f * s * density
                    )
                    // Concentric ellipses: 150x30, 106x20, 64x12
                    val ellipses = listOf(150f to 30f, 106f to 20f, 64f to 12f)
                    ellipses.forEachIndexed { idx, (ew, eh) ->
                        val w = ew * s * density
                        val h = eh * s * density
                        drawOval(
                            color = (if (idx == 1) NexaSpecColors.purple else NexaSpecColors.cyan)
                                .copy(alpha = 0.35f + idx * 0.14f),
                            topLeft = Offset(cx - w / 2f, cy - h / 2f),
                            size = Size(w, h),
                            style = Stroke(width = (0.9f + idx * 0.2f) * s * density)
                        )
                    }
                    // Glowing 8dp white-cyan core
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color.White, NexaSpecColors.cyan.copy(alpha = 0.7f), Color.Transparent),
                            center = Offset(cx, cy),
                            radius = 12f * s * density
                        ),
                        radius = 12f * s * density,
                        center = Offset(cx, cy)
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 4f * s * density,
                        center = Offset(cx, cy)
                    )
                }

                // NEXA CORE ACTIVE at y = 154
                val coreStatusText = when {
                    livingState == NexaOrbLivingState.OFFLINE -> "NEXA OFFLINE MODE"
                    livingState == NexaOrbLivingState.ERROR -> "NEXA ATTENTION"
                    bootProgress > 0.6f -> "NEXA CORE ACTIVE"
                    else -> "INITIALIZING CORE"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = (154f - 7f).sx()),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .width(42f.sx())
                            .height(1f.sx())
                            .background(Brush.horizontalGradient(listOf(Color.Transparent, NexaSpecColors.cyan.copy(alpha = 0.55f))))
                    )
                    Spacer(Modifier.width(8f.sx()))
                    Text(
                        text = coreStatusText,
                        color = NexaSpecColors.cyan.copy(alpha = 0.92f),
                        fontSize = 9f.spx(),
                        fontWeight = FontWeight.Medium,
                        letterSpacing = (2.7f * s).sp
                    )
                    Spacer(Modifier.width(8f.sx()))
                    Box(
                        modifier = Modifier
                            .width(42f.sx())
                            .height(1f.sx())
                            .background(Brush.horizontalGradient(listOf(NexaSpecColors.cyan.copy(alpha = 0.55f), Color.Transparent)))
                    )
                }

                // 3. CORE ORB + RINGS + ORBIT NODES + ROTATED LABELS (center = (197, 345))
                val stageSizeDp = 360f
                val stageLeft = 197f - stageSizeDp / 2f
                val stageTop = 345f - stageSizeDp / 2f

                Canvas(
                    modifier = Modifier
                        .offset(x = stageLeft.sx(), y = stageTop.sx())
                        .size(stageSizeDp.sx())
                ) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val pxScale = s * density
                    val ampBoost = 1f + amplitude * 0.03f
                    val ringRadii = listOf(101f, 117f, 133f, 146f, 155f)
                    ringRadii.forEachIndexed { idx, r ->
                        val rad = r * pxScale * bootProgress * ampBoost
                        val col = when (idx) {
                            1, 3 -> NexaSpecColors.purple
                            2 -> NexaSpecColors.blue
                            else -> NexaSpecColors.cyan
                        }
                        drawCircle(
                            color = col.copy(alpha = if (idx == 2) 0.48f else 0.26f),
                            radius = rad,
                            center = c,
                            style = Stroke(width = (if (idx == 2) 1.0f else 0.65f) * pxScale)
                        )
                    }

                    // Tick marks on r = 133 and r = 155
                    val rot1 = if (reducedMotion) 0f else ringSlow
                    rotate(rot1, pivot = c) {
                        val r133 = 133f * pxScale * bootProgress
                        for (i in 0 until 72) {
                            val a = (i / 72f) * (2f * PI.toFloat())
                            val major = i % 6 == 0
                            val inner = r133 - (if (major) 6f else 3f) * pxScale
                            drawLine(
                                color = NexaSpecColors.cyan.copy(alpha = if (major) 0.62f else 0.28f),
                                start = Offset(c.x + cos(a) * inner, c.y + sin(a) * inner),
                                end = Offset(c.x + cos(a) * r133, c.y + sin(a) * r133),
                                strokeWidth = (if (major) 1.2f else 0.7f) * pxScale
                            )
                        }
                    }

                    val rot2 = if (reducedMotion) 0f else ringCounter
                    rotate(rot2, pivot = c) {
                        val r155 = 155f * pxScale * bootProgress
                        for (i in 0 until 96) {
                            val a = (i / 96f) * (2f * PI.toFloat())
                            val major = i % 8 == 0
                            val inner = r155 - (if (major) 5f else 2.5f) * pxScale
                            drawLine(
                                color = NexaSpecColors.purple.copy(alpha = if (major) 0.55f else 0.24f),
                                start = Offset(c.x + cos(a) * inner, c.y + sin(a) * inner),
                                end = Offset(c.x + cos(a) * r155, c.y + sin(a) * r155),
                                strokeWidth = 0.8f * pxScale
                            )
                        }
                        // Dotted ring at r = 171
                        val r171 = 171f * pxScale * bootProgress
                        for (i in 0 until 72) {
                            val a = (i / 72f) * (2f * PI.toFloat())
                            drawCircle(
                                color = (if (i % 2 == 0) NexaSpecColors.cyan else NexaSpecColors.purple)
                                    .copy(alpha = 0.42f),
                                radius = 1.1f * pxScale,
                                center = Offset(c.x + cos(a) * r171, c.y + sin(a) * r171)
                            )
                        }
                    }

                    // Orbit nodes at exact spec coordinates (relative to stageLeft, stageTop)
                    fun nodeOffset(x: Float, y: Float) = Offset((x - stageLeft) * pxScale, (y - stageTop) * pxScale)

                    // Memory (106, 229) cyan 7dp glow
                    val memPos = nodeOffset(106f, 229f)
                    drawCircle(
                        color = NexaSpecColors.cyan.copy(alpha = if (telemetry.memoryReady) 0.35f else 0.16f),
                        radius = 7f * pxScale,
                        center = memPos
                    )
                    drawCircle(color = NexaSpecColors.cyan, radius = 3.2f * pxScale, center = memPos)

                    // Vision (290, 247) white 5dp
                    val visPos = nodeOffset(290f, 247f)
                    drawCircle(
                        color = Color.White.copy(alpha = if (telemetry.visionReady) 0.9f else 0.45f),
                        radius = 2.5f * pxScale,
                        center = visPos
                    )

                    // Extra (326, 308) purple 8dp glow
                    val extPos = nodeOffset(326f, 308f)
                    drawCircle(color = NexaSpecColors.purple.copy(alpha = 0.35f), radius = 8f * pxScale, center = extPos)
                    drawCircle(color = NexaSpecColors.purple, radius = 3.5f * pxScale, center = extPos)

                    // System (297, 435) cyan 11dp glow with arc trail
                    val sysPos = nodeOffset(297f, 435f)
                    drawCircle(
                        color = NexaSpecColors.cyan.copy(alpha = if (telemetry.systemReady) 0.32f else 0.16f),
                        radius = 11f * pxScale,
                        center = sysPos
                    )
                    drawCircle(color = NexaSpecColors.cyan, radius = 4.2f * pxScale, center = sysPos)
                    drawArc(
                        color = NexaSpecColors.cyan.copy(alpha = 0.45f),
                        startAngle = 22f,
                        sweepAngle = 28f,
                        useCenter = false,
                        topLeft = Offset(c.x - 134f * pxScale, c.y - 134f * pxScale),
                        size = Size(268f * pxScale, 268f * pxScale),
                        style = Stroke(width = 1.4f * pxScale, cap = StrokeCap.Round)
                    )
                }

                // Rotated ring labels: MEMORY (129, 222), VISION (271, 227), VOICE (107, 437), SYSTEM (269, 450)
                SpecRingLabel("MEMORY", cx = 129f, cy = 222f, angle = -36f, s = s, active = telemetry.memoryReady)
                SpecRingLabel("VISION", cx = 271f, cy = 227f, angle = 36f, s = s, active = telemetry.visionReady)
                SpecRingLabel("VOICE", cx = 107f, cy = 437f, angle = 40f, s = s, active = telemetry.voiceReady)
                SpecRingLabel("SYSTEM", cx = 269f, cy = 450f, angle = -36f, s = s, active = telemetry.systemReady)

                // Central 172dp Orb at (197, 345)
                NexaOrb(
                    state = state,
                    amplitude = amplitude,
                    accent = accent,
                    secondaryAccent = secondaryAccent,
                    muted = muted,
                    onTap = onOrbTap,
                    modifier = Modifier
                        .offset(x = (197f - 86f).sx(), y = (345f - 86f).sx())
                        .size(172f.sx())
                )

                // 4. SIDE GAUGES: Left Brain (x = 30), Right Battery (x = 365)
                SpecSideGauge(
                    cx = 32f,
                    s = s,
                    isBattery = false,
                    label = "BRAIN",
                    value = telemetry.brainLabel,
                    ratio = telemetry.brainReadyRatio,
                    isCharging = false
                )
                SpecSideGauge(
                    cx = 361f,
                    s = s,
                    isBattery = true,
                    label = if (telemetry.isCharging) "CHARGING" else "BATTERY",
                    value = "${telemetry.batteryPercent}%",
                    ratio = telemetry.batteryPercent / 100f,
                    isCharging = telemetry.isCharging
                )

                // Curved side arcs at y = 325..435 around (197, 345)
                Canvas(
                    modifier = Modifier
                        .offset(x = stageLeft.sx(), y = stageTop.sx())
                        .size(stageSizeDp.sx())
                ) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val pxScale = s * density
                    val arcR = 174f * pxScale

                    // Left: segmented cyan ticks (148° to 212°)
                    val segments = 12
                    val litSegments = (telemetry.brainReadyRatio * segments).toInt().coerceIn(1, segments)
                    for (i in 0 until segments) {
                        val frac = i / (segments - 1f)
                        val deg = 212f - frac * 64f
                        val rad = deg * (PI.toFloat() / 180f)
                        val lit = i < litSegments
                        val p1 = Offset(c.x + cos(rad) * (arcR - 4f * pxScale), c.y + sin(rad) * (arcR - 4f * pxScale))
                        val p2 = Offset(c.x + cos(rad) * (arcR + 4f * pxScale), c.y + sin(rad) * (arcR + 4f * pxScale))
                        drawLine(
                            color = if (lit) NexaSpecColors.cyan else NexaSpecColors.cyan.copy(alpha = 0.22f),
                            start = p1,
                            end = p2,
                            strokeWidth = 2.2f * pxScale,
                            cap = StrokeCap.Round
                        )
                    }

                    // Right: solid cyan-to-purple gradient arc (-32° to +32°)
                    val topLeft = Offset(c.x - arcR, c.y - arcR)
                    val arcSize = Size(arcR * 2f, arcR * 2f)
                    drawArc(
                        color = Color.White.copy(alpha = 0.14f),
                        startAngle = -32f,
                        sweepAngle = 64f,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 3.2f * pxScale, cap = StrokeCap.Round)
                    )
                    val sweep = (64f * (telemetry.batteryPercent / 100f)).coerceAtLeast(4f)
                    drawArc(
                        brush = Brush.verticalGradient(listOf(NexaSpecColors.cyan, NexaSpecColors.purple)),
                        startAngle = 32f - sweep,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = 3.4f * pxScale, cap = StrokeCap.Round)
                    )
                }

                // Live transcript / radial menu / reaction overlays (floating cleanly without shifting layout)
                if (recognizedSpeech.isNotBlank() || showRadialMenu || showReactionTray || reactionNote.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .offset(x = 32f.sx(), y = 468f.sx())
                            .width(329f.sx()),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (recognizedSpeech.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10f.sx()))
                                    .background(Color(0xFF0A1432).copy(alpha = 0.88f))
                                    .border(1f.sx(), NexaSpecColors.cyan.copy(alpha = 0.4f), RoundedCornerShape(10f.sx()))
                                    .padding(horizontal = 10f.sx(), vertical = 5f.sx())
                            ) {
                                Text(
                                    text = recognizedSpeech,
                                    color = NexaSpecColors.textPrimary,
                                    fontSize = 10.5f.spx(),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center
                                )
                            }
                        } else if (reactionNote.isNotBlank()) {
                            Text(
                                text = "$reactionEmoji  NEXA · $reactionNote",
                                color = NexaSpecColors.textPrimary,
                                fontSize = 11f.spx(),
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFF0A1432).copy(alpha = 0.88f))
                                    .border(1f.sx(), NexaSpecColors.cyan.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 12f.sx(), vertical = 4f.sx())
                            )
                        } else if (showReactionTray) {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(Color(0xFF0A1432).copy(alpha = 0.90f))
                                    .border(1f.sx(), NexaSpecColors.glassBorder, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 8f.sx(), vertical = 4f.sx()),
                                horizontalArrangement = Arrangement.spacedBy(6f.sx())
                            ) {
                                listOf("❤️" to "Sending you warmth.", "🤗" to "A big virtual hug.", "👍" to "Approved!", "🙏" to "Always here.", "🎉" to "Let's celebrate!").forEach { (em, note) ->
                                    Text(
                                        text = em,
                                        fontSize = 13f.spx(),
                                        modifier = Modifier
                                            .clickable { onSelectReaction(em, note) }
                                            .padding(horizontal = 4f.sx())
                                    )
                                }
                            }
                        }
                        AnimatedVisibility(visible = showRadialMenu) {
                            Row(
                                modifier = Modifier
                                    .padding(top = 4f.sx())
                                    .clip(RoundedCornerShape(12f.sx()))
                                    .background(Color(0xFF0B1432).copy(alpha = 0.92f))
                                    .border(1f.sx(), NexaSpecColors.glassBorder, RoundedCornerShape(12f.sx()))
                                    .padding(horizontal = 8f.sx(), vertical = 5f.sx()),
                                horizontalArrangement = Arrangement.spacedBy(8f.sx())
                            ) {
                                RadialQuickChip("Vision", s) { showRadialMenu = false; onOpenCamera() }
                                RadialQuickChip("Memory", s) { showRadialMenu = false; onOpenMemory() }
                                RadialQuickChip("Reminders", s) { showRadialMenu = false; onOpenReminders() }
                                RadialQuickChip("Plugins", s) { showRadialMenu = false; onOpenPlugins() }
                            }
                        }
                    }
                }

                // 5. PROACTIVE INSIGHT CARD (x = 32, y = 521, 329 x 63, radius = 12)
                Box(
                    modifier = Modifier
                        .offset(x = 32f.sx(), y = 521f.sx())
                        .size(width = 329f.sx(), height = 63f.sx())
                        .clip(RoundedCornerShape(12f.sx()))
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    NexaSpecColors.glassFill,
                                    Color(0xFF1E3775).copy(alpha = 0.44f),
                                    NexaSpecColors.glassFill
                                )
                            )
                        )
                        .border(1f.sx(), NexaSpecColors.glassBorder, RoundedCornerShape(12f.sx()))
                        .clickable { onOpenReminders() }
                        .padding(horizontal = 12f.sx(), vertical = 8f.sx())
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left 37dp ringed circle with 4-point sparkle
                        Box(
                            modifier = Modifier
                                .size(37f.sx())
                                .clip(CircleShape)
                                .background(NexaSpecColors.cyan.copy(alpha = 0.14f))
                                .border(1f.sx(), NexaSpecColors.cyan.copy(alpha = 0.55f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.size(16f.sx())) {
                                val cx = size.width / 2f
                                val cy = size.height / 2f
                                val r = size.minDimension * 0.46f
                                val ir = r * 0.28f
                                val path = Path().apply {
                                    moveTo(cx, cy - r)
                                    lineTo(cx + ir, cy - ir)
                                    lineTo(cx + r, cy)
                                    lineTo(cx + ir, cy + ir)
                                    lineTo(cx, cy + r)
                                    lineTo(cx - ir, cy + ir)
                                    lineTo(cx - r, cy)
                                    lineTo(cx - ir, cy - ir)
                                    close()
                                }
                                drawPath(path, color = NexaSpecColors.cyan)
                            }
                        }

                        Spacer(Modifier.width(10f.sx()))

                        Column(modifier = Modifier.weight(1f)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .border(0.8f.sx(), NexaSpecColors.cyan.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 6f.sx(), vertical = 1.5f.sx())
                            ) {
                                Text(
                                    text = "PROACTIVE INSIGHT",
                                    color = NexaSpecColors.cyan,
                                    fontSize = 7.5f.spx(),
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = (0.8f * s).sp
                                )
                            }
                            Spacer(Modifier.height(2f.sx()))
                            Text(
                                text = insight.title,
                                color = NexaSpecColors.textPrimary,
                                fontSize = 13f.spx(),
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = insight.subtitle,
                                color = NexaSpecColors.textSecondary,
                                fontSize = 9f.spx(),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Text(
                            text = "›",
                            color = NexaSpecColors.textSecondary,
                            fontSize = 18f.spx(),
                            fontWeight = FontWeight.Light,
                            modifier = Modifier.align(Alignment.Bottom)
                        )
                    }
                }

                // 6. ACTION TILES (y = 599, 73 x 54, x = 32, 117, 202, 287, radius = 12)
                SpecActionTile(x = 32f, y = 599f, s = s, label = "Camera", kind = SpecTileKind.CAMERA, tint = NexaSpecColors.cyan, onClick = onOpenCamera)
                SpecActionTile(x = 117f, y = 599f, s = s, label = "Memory", kind = SpecTileKind.MEMORY, tint = NexaSpecColors.purple, onClick = onOpenMemory)
                SpecActionTile(x = 202f, y = 599f, s = s, label = "Routines", kind = SpecTileKind.ROUTINES, tint = NexaSpecColors.cyan, onClick = onOpenRoutines)
                SpecActionTile(x = 287f, y = 599f, s = s, label = "Translate", kind = SpecTileKind.TRANSLATE, tint = NexaSpecColors.purple, onClick = onOpenTranslate)

                // 7. SUGGESTION CHIP (x = 105, y = 670, 182 x 28)
                Row(
                    modifier = Modifier
                        .offset(x = 105f.sx(), y = 670f.sx())
                        .size(width = 182f.sx(), height = 28f.sx())
                        .clip(RoundedCornerShape(999.dp))
                        .background(NexaSpecColors.glassFill)
                        .border(1f.sx(), NexaSpecColors.glassBorder, RoundedCornerShape(999.dp))
                        .clickable {
                            suggestionRotation++
                            onSuggestionTap(suggestion)
                        }
                        .padding(start = 2f.sx(), end = 10f.sx()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(24f.sx())
                            .clip(CircleShape)
                            .background(NexaSpecColors.cyan.copy(alpha = 0.20f))
                            .border(0.8f.sx(), NexaSpecColors.cyan.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        SpecMicGlyph(color = NexaSpecColors.cyan, sizeDp = 12f.sx())
                    }
                    Spacer(Modifier.width(6f.sx()))
                    Text(
                        text = suggestion,
                        color = NexaSpecColors.textPrimary.copy(alpha = 0.92f),
                        fontSize = 11f.spx(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // 8. WAVEFORM (x = 70, y = 711, 253 x 18, ~60 bars)
                SpecWaveformPill(
                    x = 70f,
                    y = 711f,
                    s = s,
                    amplitude = amplitude,
                    state = state,
                    reducedMotion = reducedMotion
                )

                // 9. MIC BUTTON (center = (197, 783), 66dp core, 94dp halos)
                val micCenterX = 197f
                val micCenterY = 783f
                val haloSize = 94f
                val micSize = 66f
                val isListening = state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S
                val micRingAlpha = if (muted) 0.14f else if (isListening) 0.45f else 0.28f

                // Soft halo rings up to 94dp
                Canvas(
                    modifier = Modifier
                        .offset(x = (micCenterX - haloSize / 2f).sx(), y = (micCenterY - haloSize / 2f).sx())
                        .size(haloSize.sx())
                ) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val pxScale = s * density
                    val rOuter = (46f + if (isListening && !reducedMotion) pulse * 3f else 0f) * pxScale
                    val rInner = 39f * pxScale
                    val ringColor = if (muted) Color(0xFF64748B) else NexaSpecColors.cyan
                    drawCircle(
                        color = ringColor.copy(alpha = micRingAlpha * 0.45f),
                        radius = rOuter,
                        center = c,
                        style = Stroke(width = 1f * pxScale)
                    )
                    drawCircle(
                        color = (if (muted) Color(0xFF64748B) else NexaSpecColors.purple).copy(alpha = micRingAlpha),
                        radius = rInner,
                        center = c,
                        style = Stroke(width = 1.2f * pxScale)
                    )
                }

                // 66dp Mic button
                Box(
                    modifier = Modifier
                        .offset(x = (micCenterX - micSize / 2f).sx(), y = (micCenterY - micSize / 2f).sx())
                        .size(micSize.sx())
                        .clip(CircleShape)
                        .background(
                            if (muted) {
                                Brush.verticalGradient(listOf(Color(0xFF475569), Color(0xFF1E293B)))
                            } else {
                                Brush.verticalGradient(listOf(NexaSpecColors.cyan, NexaSpecColors.purple))
                            }
                        )
                        .border(
                            1.2f.sx(),
                            if (muted) Color(0xFF94A3B8).copy(alpha = 0.45f) else Color.White.copy(alpha = 0.45f),
                            CircleShape
                        )
                        .clickable { onMicClick() },
                    contentAlignment = Alignment.Center
                ) {
                    SpecMicGlyph(
                        color = if (muted) Color(0xFFCBD5E1) else Color(0xFF050A18),
                        sizeDp = 24f.sx(),
                        muted = muted
                    )
                }

                // Secondary Mute & Live Hang-Up controls flanking the main mic when live or muted
                if (live || muted) {
                    Box(
                        modifier = Modifier
                            .offset(x = (micCenterX - 92f).sx(), y = (micCenterY - 19f).sx())
                            .size(38f.sx())
                            .clip(CircleShape)
                            .background(if (muted) Color(0xFF334155).copy(alpha = 0.85f) else NexaSpecColors.glassFill)
                            .border(1f.sx(), NexaSpecColors.glassBorder, CircleShape)
                            .clickable { onMuteClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (muted) "UNMUTE" else "MUTE",
                            color = NexaSpecColors.textPrimary,
                            fontSize = 7f.spx(),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (live) {
                    Box(
                        modifier = Modifier
                            .offset(x = (micCenterX + 54f).sx(), y = (micCenterY - 19f).sx())
                            .size(38f.sx())
                            .clip(CircleShape)
                            .background(Color(0xFFEF4444).copy(alpha = 0.92f))
                            .border(1f.sx(), Color.White.copy(alpha = 0.35f), CircleShape)
                            .clickable { onHangUpClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "END",
                            color = Color.White,
                            fontSize = 8f.spx(),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // 10. STATUS PILL (y = 831, width >= 115dp, height 27dp)
                val statusLabel = when {
                    !micGranted -> "Mic permission needed"
                    wakeRunning -> "Hey NEXA · ON"
                    NexaPrefs.heyNexa && !NexaPrefs.wakeModelReady -> "Hey NEXA · Pack missing"
                    NexaPrefs.heyNexa -> "Hey NEXA · Starting"
                    else -> "Hey NEXA · OFF"
                }
                val dotColor = when {
                    !micGranted -> NexaSpecColors.red
                    wakeRunning -> NexaSpecColors.green
                    else -> NexaSpecColors.textSecondary
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = 831f.sx()),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        modifier = Modifier
                            .widthIn(min = 115f.sx())
                            .height(27f.sx())
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0xFF0A1228).copy(alpha = 0.85f))
                            .border(
                                1f.sx(),
                                if (wakeRunning && micGranted) NexaSpecColors.green.copy(alpha = 0.45f) else NexaSpecColors.glassBorder,
                                RoundedCornerShape(999.dp)
                            )
                            .padding(horizontal = 12f.sx()),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.5f.sx())
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Spacer(Modifier.width(6f.sx()))
                        Text(
                            text = statusLabel,
                            color = if (wakeRunning && micGranted) NexaSpecColors.textPrimary else NexaSpecColors.textSecondary,
                            fontSize = 10.5f.spx(),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpecBackdropCanvas(state: NexaState, reducedMotion: Boolean, pulse: Float) {
    val stars = remember {
        List(28) { i ->
            val fx = ((i * 73 + 19) % 100) / 100f
            val fy = ((i * 41 + 11) % 100) / 100f
            val r = if (i % 4 == 0) 2.0f else 1.1f
            Triple(fx, fy, r)
        }
    }
    val boost = if (state == NexaState.ACTIVE_LISTENING || state == NexaState.SPEAKING_WITH_BARGE_IN) 1.2f else 1f
    val drift = if (reducedMotion) 0f else (pulse - 0.5f) * 0.03f
    Canvas(modifier = Modifier.fillMaxSize()) {
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(NexaSpecColors.cyan.copy(alpha = 0.16f * boost), Color.Transparent),
                center = Offset(size.width * (0.5f + drift), size.height * 0.28f),
                radius = size.minDimension * 0.85f
            )
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(NexaSpecColors.purple.copy(alpha = 0.18f * boost), Color.Transparent),
                center = Offset(size.width * (0.5f - drift), size.height * 0.72f),
                radius = size.minDimension * 0.90f
            )
        )
        stars.forEachIndexed { idx, (fx, fy, r) ->
            drawCircle(
                color = (if (idx % 2 == 0) Color(0xFFBAE6FD) else Color(0xFFC4B5FD)).copy(alpha = 0.18f + (idx % 3) * 0.08f),
                radius = r,
                center = Offset(size.width * fx, size.height * fy)
            )
        }
    }
}

private enum class SpecIconKind { MENU, KEYBOARD, DOTS, PROFILE }

@Composable
private fun SpecHeaderButton(
    cx: Float,
    cy: Float,
    s: Float,
    kind: SpecIconKind,
    badgeColor: Color? = null,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .offset(x = ((cx - 24f) * s).dp, y = ((cy - 24f) * s).dp)
            .size((48f * s).dp)
            .clip(CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size((34f * s).dp)
                .clip(CircleShape)
                .background(NexaSpecColors.glassFill)
                .border((1f * s).dp, NexaSpecColors.glassBorder, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size((18f * s).dp)) {
                val w = size.width
                val h = size.height
                val stroke = 1.6f * s * density
                when (kind) {
                    SpecIconKind.MENU -> {
                        listOf(0.28f, 0.5f, 0.72f).forEach { fy ->
                            drawLine(
                                color = NexaSpecColors.textPrimary,
                                start = Offset(w * 0.18f, h * fy),
                                end = Offset(w * 0.82f, h * fy),
                                strokeWidth = stroke,
                                cap = StrokeCap.Round
                            )
                        }
                    }
                    SpecIconKind.KEYBOARD -> {
                        drawRoundRect(
                            color = NexaSpecColors.textPrimary,
                            topLeft = Offset(w * 0.10f, h * 0.24f),
                            size = Size(w * 0.80f, h * 0.52f),
                            cornerRadius = CornerRadius(2.5f * s * density),
                            style = Stroke(width = stroke)
                        )
                        drawLine(
                            color = NexaSpecColors.textPrimary,
                            start = Offset(w * 0.28f, h * 0.62f),
                            end = Offset(w * 0.72f, h * 0.62f),
                            strokeWidth = stroke,
                            cap = StrokeCap.Round
                        )
                    }
                    SpecIconKind.DOTS -> {
                        listOf(0.26f, 0.50f, 0.74f).forEach { fy ->
                            drawCircle(
                                color = NexaSpecColors.textPrimary,
                                radius = 1.5f * s * density,
                                center = Offset(w * 0.50f, h * fy)
                            )
                        }
                    }
                    SpecIconKind.PROFILE -> {
                        drawCircle(
                            color = NexaSpecColors.textPrimary,
                            radius = w * 0.17f,
                            center = Offset(w * 0.50f, h * 0.34f),
                            style = Stroke(width = stroke)
                        )
                        drawArc(
                            color = NexaSpecColors.textPrimary,
                            startAngle = 195f,
                            sweepAngle = 150f,
                            useCenter = false,
                            topLeft = Offset(w * 0.20f, h * 0.54f),
                            size = Size(w * 0.60f, h * 0.42f),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                }
            }
            if (badgeColor != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding((5f * s).dp)
                        .size((5f * s).dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                )
            }
        }
    }
}

@Composable
private fun SpecRingLabel(text: String, cx: Float, cy: Float, angle: Float, s: Float, active: Boolean) {
    Box(
        modifier = Modifier
            .offset(x = ((cx - 32f) * s).dp, y = ((cy - 8f) * s).dp)
            .size(width = (64f * s).dp, height = (16f * s).dp)
            .graphicsLayer { rotationZ = angle },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = if (active) NexaSpecColors.textPrimary else NexaSpecColors.textSecondary.copy(alpha = 0.7f),
            fontSize = (7f * s).sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = (1.4f * s).sp
        )
    }
}

@Composable
private fun SpecSideGauge(
    cx: Float,
    s: Float,
    isBattery: Boolean,
    label: String,
    value: String,
    ratio: Float,
    isCharging: Boolean
) {
    Column(
        modifier = Modifier
            .offset(x = ((cx - 30f) * s).dp, y = (281f * s).dp)
            .width((60f * s).dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Canvas(modifier = Modifier.size((16f * s).dp)) {
            val w = size.width
            val h = size.height
            val px = s * density
            if (!isBattery) {
                drawCircle(
                    color = NexaSpecColors.cyan,
                    radius = w * 0.34f,
                    center = Offset(w * 0.5f, h * 0.5f),
                    style = Stroke(width = 1.4f * px)
                )
                drawCircle(color = NexaSpecColors.cyan, radius = 2.2f * px, center = Offset(w * 0.5f, h * 0.5f))
            } else {
                drawRoundRect(
                    color = if (isCharging) NexaSpecColors.green else NexaSpecColors.cyan,
                    topLeft = Offset(w * 0.12f, h * 0.25f),
                    size = Size(w * 0.70f, h * 0.50f),
                    cornerRadius = CornerRadius(2f * px),
                    style = Stroke(width = 1.4f * px)
                )
                drawRect(
                    color = if (isCharging) NexaSpecColors.green else NexaSpecColors.cyan,
                    topLeft = Offset(w * 0.20f, h * 0.33f),
                    size = Size(w * 0.54f * ratio.coerceIn(0.1f, 1f), h * 0.34f)
                )
                drawRect(
                    color = NexaSpecColors.cyan,
                    topLeft = Offset(w * 0.84f, h * 0.38f),
                    size = Size(w * 0.08f, h * 0.24f)
                )
            }
        }
        Spacer(Modifier.height((2f * s).dp))
        Text(
            text = label,
            color = NexaSpecColors.textSecondary,
            fontSize = (8f * s).sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = (0.6f * s).sp
        )
        Text(
            text = value,
            color = NexaSpecColors.textPrimary,
            fontSize = (12.5f * s).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

private enum class SpecTileKind { CAMERA, MEMORY, ROUTINES, TRANSLATE }

@Composable
private fun SpecActionTile(
    x: Float,
    y: Float,
    s: Float,
    label: String,
    kind: SpecTileKind,
    tint: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .offset(x = (x * s).dp, y = (y * s).dp)
            .size(width = (73f * s).dp, height = (54f * s).dp)
            .clip(RoundedCornerShape((12f * s).dp))
            .background(NexaSpecColors.glassFill)
            .border((1f * s).dp, NexaSpecColors.glassBorder, RoundedCornerShape((12f * s).dp))
            .clickable { onClick() },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(modifier = Modifier.size((18f * s).dp)) {
            val w = size.width
            val h = size.height
            val stroke = 1.6f * s * density
            when (kind) {
                SpecTileKind.CAMERA -> {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(w * 0.12f, h * 0.26f),
                        size = Size(w * 0.76f, h * 0.56f),
                        cornerRadius = CornerRadius(3f * s * density),
                        style = Stroke(width = stroke)
                    )
                    drawCircle(color = tint, radius = w * 0.16f, center = Offset(w * 0.5f, h * 0.54f), style = Stroke(width = stroke))
                }
                SpecTileKind.MEMORY -> {
                    drawCircle(color = tint, radius = w * 0.32f, center = Offset(w * 0.5f, h * 0.5f), style = Stroke(width = stroke))
                    drawCircle(color = tint, radius = w * 0.11f, center = Offset(w * 0.5f, h * 0.5f))
                }
                SpecTileKind.ROUTINES -> {
                    drawLine(color = tint, start = Offset(w * 0.20f, h * 0.36f), end = Offset(w * 0.80f, h * 0.36f), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(color = tint, start = Offset(w * 0.64f, h * 0.22f), end = Offset(w * 0.80f, h * 0.36f), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(color = tint, start = Offset(w * 0.80f, h * 0.66f), end = Offset(w * 0.20f, h * 0.66f), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(color = tint, start = Offset(w * 0.36f, h * 0.80f), end = Offset(w * 0.20f, h * 0.66f), strokeWidth = stroke, cap = StrokeCap.Round)
                }
                SpecTileKind.TRANSLATE -> {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(w * 0.14f, h * 0.18f),
                        size = Size(w * 0.72f, h * 0.64f),
                        cornerRadius = CornerRadius(3f * s * density),
                        style = Stroke(width = stroke)
                    )
                    drawLine(color = tint, start = Offset(w * 0.30f, h * 0.42f), end = Offset(w * 0.70f, h * 0.42f), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(color = tint, start = Offset(w * 0.50f, h * 0.32f), end = Offset(w * 0.50f, h * 0.68f), strokeWidth = stroke, cap = StrokeCap.Round)
                }
            }
        }
        Spacer(Modifier.height((4f * s).dp))
        Text(
            text = label,
            color = NexaSpecColors.textPrimary,
            fontSize = (9.5f * s).sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun SpecWaveformPill(
    x: Float,
    y: Float,
    s: Float,
    amplitude: Float,
    state: NexaState,
    reducedMotion: Boolean
) {
    val active = state == NexaState.ACTIVE_LISTENING || state == NexaState.SPEAKING_WITH_BARGE_IN || state == NexaState.FOLLOWUP_4S
    val transition = rememberInfiniteTransition(label = "specWave")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(if (reducedMotion) 1 else 1400, easing = LinearEasing), RepeatMode.Restart),
        label = "wavePhase"
    )
    Box(
        modifier = Modifier
            .offset(x = (x * s).dp, y = (y * s).dp)
            .size(width = (253f * s).dp, height = (18f * s).dp)
            .clip(RoundedCornerShape(999.dp))
            .background(NexaSpecColors.glassFill)
            .border((0.8f * s).dp, NexaSpecColors.glassBorder, RoundedCornerShape(999.dp))
            .padding(horizontal = (10f * s).dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bars = 60
            val spacing = size.width / bars
            val cy = size.height / 2f
            val px = s * density
            for (i in 0 until bars) {
                val norm = i / (bars - 1f)
                val env = sin(norm * PI).toFloat()
                val mod = if (active && !reducedMotion) {
                    (0.45f + 0.55f * amplitude.coerceIn(0.1f, 1f)) * (0.55f + 0.45f * sin(phase + i * 0.42f))
                } else {
                    0.28f + 0.45f * sin(i * 0.65f) * 0.5f + 0.22f
                }
                val h = (size.height * 0.78f * env * mod).coerceAtLeast(2f * px)
                val barColor = if (norm < 0.5f) {
                    NexaSpecColors.cyan.copy(alpha = 0.85f)
                } else {
                    NexaSpecColors.purple.copy(alpha = 0.85f)
                }
                drawLine(
                    color = barColor,
                    start = Offset(i * spacing + spacing / 2f, cy - h / 2f),
                    end = Offset(i * spacing + spacing / 2f, cy + h / 2f),
                    strokeWidth = 1.5f * px,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun SpecMicGlyph(color: Color, sizeDp: androidx.compose.ui.unit.Dp, muted: Boolean = false) {
    Canvas(modifier = Modifier.size(sizeDp)) {
        val w = size.width
        val h = size.height
        val stroke = w * 0.10f
        drawRoundRect(
            color = color,
            topLeft = Offset(w * 0.34f, h * 0.12f),
            size = Size(w * 0.32f, h * 0.48f),
            cornerRadius = CornerRadius(w * 0.16f)
        )
        drawArc(
            color = color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.22f, h * 0.32f),
            size = Size(w * 0.56f, h * 0.42f),
            style = Stroke(width = stroke, cap = StrokeCap.Round)
        )
        drawLine(color = color, start = Offset(w * 0.50f, h * 0.74f), end = Offset(w * 0.50f, h * 0.90f), strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color = color, start = Offset(w * 0.34f, h * 0.90f), end = Offset(w * 0.66f, h * 0.90f), strokeWidth = stroke, cap = StrokeCap.Round)
        if (muted) {
            drawLine(color = Color(0xFFFF5A79), start = Offset(w * 0.16f, h * 0.16f), end = Offset(w * 0.84f, h * 0.84f), strokeWidth = stroke * 1.1f, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun RadialQuickChip(label: String, s: Float, onClick: () -> Unit) {
    Text(
        text = label,
        color = NexaSpecColors.textPrimary,
        fontSize = (9.5f * s).sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(NexaSpecColors.cyan.copy(alpha = 0.18f))
            .border((0.8f * s).dp, NexaSpecColors.cyan.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
            .clickable { onClick() }
            .padding(horizontal = (8f * s).dp, vertical = (4f * s).dp)
    )
}

/**
 * P5: Compact real-device Battery Glass Indicator using lifecycle-aware BroadcastReceiver
 * and Android BatteryManager telemetry, styled with the active Appearance theme.
 */
@Composable
fun NexaBatteryGlassBadge(
    context: Context,
    accent: Color,
    secondaryAccent: Color,
    modifier: Modifier = Modifier
) {
    var telemetry by remember { mutableStateOf(NexaHomeTelemetry.readTelemetry(context)) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(context, lifecycleOwner) {
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                telemetry = NexaHomeTelemetry.readTelemetry(context, intent)
                ai.nexa.personal.core.NexaBatteryIntelligence.evaluateAndAlertIfNeeded(
                    context = context,
                    batteryIntent = intent,
                    isMuted = ai.nexa.personal.core.NexaBus.muted.value
                )
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = runCatching { context.registerReceiver(receiver, filter) }.getOrNull()
        if (sticky != null) {
            telemetry = NexaHomeTelemetry.readTelemetry(context, sticky)
        }
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                telemetry = NexaHomeTelemetry.readTelemetry(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    val badgeColor = if (telemetry.isCharging) Color(0xFF34D399) else accent
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.14f),
                        secondaryAccent.copy(alpha = 0.08f),
                        Color(0xCC0A0E1C)
                    )
                )
            )
            .border(1.dp, badgeColor.copy(alpha = 0.42f), RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Canvas(modifier = Modifier.size(14.dp, 10.dp)) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = badgeColor,
                topLeft = Offset(0f, h * 0.10f),
                size = Size(w * 0.84f, h * 0.80f),
                cornerRadius = CornerRadius(2.dp.toPx()),
                style = Stroke(width = 1.2.dp.toPx())
            )
            val fillRatio = (telemetry.batteryPercent / 100f).coerceIn(0.08f, 1f)
            drawRect(
                color = badgeColor,
                topLeft = Offset(1.8.dp.toPx(), h * 0.24f),
                size = Size((w * 0.84f - 3.6.dp.toPx()) * fillRatio, h * 0.52f)
            )
            drawRect(
                color = badgeColor,
                topLeft = Offset(w * 0.87f, h * 0.30f),
                size = Size(w * 0.11f, h * 0.40f)
            )
        }
        Text(
            text = if (telemetry.isCharging) "⚡ ${telemetry.batteryPercent}%" else "${telemetry.batteryPercent}%",
            color = NexaText,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * P4: Compact Upcoming Reminder / Alarm Glass Panel placed immediately above the microphone waveform.
 * Observes NexaAlarmStore.revision so it updates automatically on create/edit/dismiss/snooze/cancel.
 */
@Composable
fun NexaUpcomingReminderGlassPanel(
    accent: Color,
    secondaryAccent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val alarmRevision by NexaAlarmStore.revision.collectAsState()
    val next = remember(alarmRevision) { NexaAlarmStore.nextUpcoming() }

    val timeLabel = remember(next?.id, next?.triggerAtMillis) {
        next?.let { item ->
            val calNext = Calendar.getInstance().apply { timeInMillis = item.triggerAtMillis }
            val calToday = Calendar.getInstance()
            val dayStr = when {
                calNext.get(Calendar.YEAR) == calToday.get(Calendar.YEAR) &&
                    calNext.get(Calendar.DAY_OF_YEAR) == calToday.get(Calendar.DAY_OF_YEAR) -> "Today"
                calNext.get(Calendar.YEAR) == calToday.get(Calendar.YEAR) &&
                    calNext.get(Calendar.DAY_OF_YEAR) == calToday.get(Calendar.DAY_OF_YEAR) + 1 -> "Tomorrow"
                else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(item.triggerAtMillis))
            }
            val timeStr = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.triggerAtMillis))
            val repeatSuffix = if (item.recurrence != ai.nexa.personal.service.NexaRecurrence.NONE) {
                " · ${item.recurrence.name.lowercase().replaceFirstChar { it.uppercase() }}"
            } else {
                ""
            }
            "$dayStr · $timeStr$repeatSuffix"
        } ?: "Tap to schedule"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        accent.copy(alpha = 0.14f),
                        secondaryAccent.copy(alpha = 0.08f),
                        Color(0xCC0B1020)
                    )
                )
            )
            .border(1.dp, accent.copy(alpha = 0.34f), RoundedCornerShape(18.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(accent.copy(alpha = 0.16f))
                .border(1.dp, accent.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(15.dp)) {
                val r = size.minDimension * 0.38f
                val c = Offset(size.width / 2f, size.height * 0.54f)
                drawCircle(color = accent, radius = r, center = c, style = Stroke(width = 1.5.dp.toPx()))
                drawLine(color = accent, start = c, end = Offset(c.x, c.y - r * 0.55f), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
                drawLine(color = accent, start = c, end = Offset(c.x + r * 0.45f, c.y), strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = next?.title ?: "No upcoming reminders",
                color = NexaText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = timeLabel,
                color = if (next != null) accent.copy(alpha = 0.92f) else NexaMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = "›",
            color = NexaMuted,
            fontSize = 18.sp,
            fontWeight = FontWeight.Light
        )
    }
}

