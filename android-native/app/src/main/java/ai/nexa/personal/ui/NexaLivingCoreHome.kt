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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import kotlin.math.min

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

    fun readTelemetry(context: Context): NexaDeviceTelemetry {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pctFromIntent = if (level >= 0 && scale > 0) (level * 100 / scale) else -1
        val pctFromProp = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        val batteryPct = (if (pctFromIntent in 0..100) pctFromIntent else pctFromProp).coerceIn(0, 100)
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL ||
            (bm?.isCharging == true)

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
                title = "$dayPrefix $timeStr • ${next.title}",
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

@Composable
fun NexaLivingCoreCenterpiece(
    context: Context,
    state: NexaState,
    amplitude: Float,
    accent: Color,
    secondaryAccent: Color,
    muted: Boolean,
    executing: Boolean,
    recognizedSpeech: String,
    messages: List<NexaMessage>,
    onOrbTap: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenRoutines: () -> Unit,
    onOpenTranslate: () -> Unit,
    onOpenReminders: () -> Unit,
    onOpenPlugins: () -> Unit,
    onSuggestionTap: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var telemetry by remember { mutableStateOf(NexaHomeTelemetry.readTelemetry(context)) }
    androidx.compose.runtime.DisposableEffect(context) {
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

    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier = modifier.fillMaxWidth()
    ) {
        val orbStageSize = (maxWidth * 0.62f).coerceIn(196.dp, 248.dp)
        val orbSize = orbStageSize * 0.72f

        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Time-based greeting + holographic ellipse with glowing central point + Core status
            Text(
                text = NexaHomeTelemetry.greetingForHour(),
                color = NexaText,
                fontSize = 24.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = 0.6.sp
            )
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier.width(210.dp).height(18.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    drawOval(
                        brush = Brush.horizontalGradient(
                            listOf(Color.Transparent, accent.copy(alpha = 0.55f), secondaryAccent.copy(alpha = 0.65f), Color.Transparent)
                        ),
                        topLeft = Offset(size.width * 0.08f, cy - 5.dp.toPx()),
                        size = Size(size.width * 0.84f, 10.dp.toPx()),
                        style = Stroke(width = 1.2f)
                    )
                    drawLine(
                        brush = Brush.horizontalGradient(
                            listOf(Color.Transparent, accent.copy(alpha = 0.85f), secondaryAccent.copy(alpha = 0.85f), Color.Transparent)
                        ),
                        start = Offset(0f, cy),
                        end = Offset(size.width, cy),
                        strokeWidth = 1.5f
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(Color.White, accent, Color.Transparent),
                            center = Offset(cx, cy),
                            radius = 7.dp.toPx()
                        ),
                        radius = 7.dp.toPx(),
                        center = Offset(cx, cy)
                    )
                }
            }
            Text(
                text = when {
                    !booted -> "INITIALIZING CORE…"
                    !telemetry.isOnline -> "OFFLINE CORE ACTIVE"
                    else -> "NEXA CORE ACTIVE"
                },
                color = Color(0xFFBAE6FD).copy(alpha = 0.90f),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 3.2.sp
            )

            Spacer(Modifier.height(6.dp))

            // Centerpiece: Left BRAIN gauge + Living Orb + 72-tick/96-dot HUD + Right BATTERY gauge
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    SideArcGauge(
                        label = "BRAIN",
                        valueText = telemetry.brainLabel,
                        progress = telemetry.brainReadyRatio * bootProgress,
                        color = accent,
                        isLeft = true
                    )

                    Box(
                        modifier = Modifier.size(orbStageSize),
                        contentAlignment = Alignment.Center
                    ) {
                        HolographicHudRings(
                            accent = accent,
                            secondaryAccent = secondaryAccent,
                            bootProgress = bootProgress,
                            telemetry = telemetry,
                            reducedMotion = reducedMotion,
                            modifier = Modifier.size(orbStageSize)
                        )
                        NexaOrb(
                            state = state,
                            amplitude = amplitude,
                            accent = accent,
                            secondaryAccent = secondaryAccent,
                            muted = muted,
                            livingState = livingState,
                            reducedMotion = reducedMotion,
                            modifier = Modifier.size(orbSize),
                            onTap = onOrbTap,
                            onLongPress = { showRadialMenu = !showRadialMenu }
                        )
                    }

                    SideArcGauge(
                        label = if (telemetry.isCharging) "CHARGING" else "BATTERY",
                        valueText = "${telemetry.batteryPercent}%",
                        progress = (telemetry.batteryPercent / 100f) * bootProgress,
                        color = if (telemetry.batteryPercent <= 15) Color(0xFFFF5A79) else secondaryAccent,
                        isLeft = false
                    )
                }

                this@Column.AnimatedVisibility(visible = showRadialMenu) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                            .nexaGlassRow(accent, selected = true, radius = 20.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        RadialActionChip("Camera", accent) { showRadialMenu = false; onOpenCamera() }
                        RadialActionChip("Memory", accent) { showRadialMenu = false; onOpenMemory() }
                        RadialActionChip("Remind", accent) { showRadialMenu = false; onOpenReminders() }
                        RadialActionChip("30 Power", secondaryAccent) { showRadialMenu = false; onOpenPlugins() }
                    }
                }
            }

            // Holographic live transcript (user + latest NEXA response, no duplicates)
            val latestReply = remember(messages) {
                messages.lastOrNull { it.from.equals("NEXA", ignoreCase = true) }?.text.orEmpty()
            }
            if (recognizedSpeech.isNotBlank() || latestReply.isNotBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 6.dp)
                        .nexaGlassRow(accent, selected = false, radius = 14.dp)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (recognizedSpeech.isNotBlank()) {
                        Text(
                            text = "You: $recognizedSpeech",
                            color = Color(0xFF93E5FF),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (latestReply.isNotBlank()) {
                        Text(
                            text = "NEXA: $latestReply",
                            color = NexaText,
                            fontSize = 11.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Proactive Insight Card
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .nexaGlassRow(accent, selected = insight.hasReminder, radius = 18.dp)
                    .clickable { onOpenReminders() }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(accent.copy(alpha = 0.55f), secondaryAccent.copy(alpha = 0.25f))
                            )
                        )
                        .border(1.dp, accent.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✦", color = Color.White, fontSize = 14.sp)
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "PROACTIVE INSIGHT",
                        color = accent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.4.sp
                    )
                    Text(
                        text = insight.title,
                        color = NexaText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = insight.subtitle,
                        color = NexaMuted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text("›", color = NexaMuted, fontSize = 18.sp, modifier = Modifier.padding(start = 6.dp))
            }

            Spacer(Modifier.height(8.dp))

            // 4 Smart Action Shortcuts: Camera, Memory, Routines, Translate
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SmartShortcutCard("Camera", "◎", accent, Modifier.weight(1f), onOpenCamera)
                SmartShortcutCard("Memory", "▤", accent, Modifier.weight(1f), onOpenMemory)
                SmartShortcutCard("Routines", "⟳", accent, Modifier.weight(1f), onOpenRoutines)
                SmartShortcutCard("Translate", "文A", secondaryAccent, Modifier.weight(1f), onOpenTranslate)
            }

            Spacer(Modifier.height(8.dp))

            // Daily rotating command suggestion pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(Color(0xFF0D142B).copy(alpha = 0.85f))
                    .border(1.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(999.dp))
                    .clickable {
                        suggestionRotation++
                        onSuggestionTap(suggestion.removePrefix("Try \"").removeSuffix("\""))
                    }
                    .padding(horizontal = 14.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("🎙", fontSize = 11.sp)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = suggestion,
                    color = NexaText.copy(alpha = 0.92f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SideArcGauge(
    label: String,
    valueText: String,
    progress: Float,
    color: Color,
    isLeft: Boolean
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.width(62.dp)
    ) {
        Text(
            text = label,
            color = NexaMuted,
            fontSize = 8.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
            maxLines = 1
        )
        Text(
            text = valueText,
            color = NexaText,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Spacer(Modifier.height(4.dp))
        Canvas(modifier = Modifier.size(width = 48.dp, height = 74.dp)) {
            val stroke = 4.dp.toPx()
            val arcRect = Size(size.width * 1.4f, size.height * 0.95f)
            val topLeft = if (isLeft) Offset(4f, 2f) else Offset(-size.width * 0.44f, 2f)
            val startAngle = if (isLeft) 135f else -45f
            val sweepMax = 90f
            drawArc(
                color = color.copy(alpha = 0.18f),
                startAngle = startAngle,
                sweepAngle = sweepMax,
                useCenter = false,
                topLeft = topLeft,
                size = arcRect,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
            drawArc(
                color = color.copy(alpha = 0.92f),
                startAngle = startAngle,
                sweepAngle = sweepMax * progress.coerceIn(0f, 1f),
                useCenter = false,
                topLeft = topLeft,
                size = arcRect,
                style = Stroke(width = stroke, cap = StrokeCap.Round)
            )
        }
    }
}

@Composable
private fun HolographicHudRings(
    accent: Color,
    secondaryAccent: Color,
    bootProgress: Float,
    telemetry: NexaDeviceTelemetry,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier
) {
    val spinDeg: Float
    val counterDeg: Float
    if (reducedMotion) {
        spinDeg = 0f
        counterDeg = 0f
    } else {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "hud_rings")
        val s by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                tween(28000, easing = androidx.compose.animation.core.LinearEasing),
                androidx.compose.animation.core.RepeatMode.Restart
            ),
            label = "hudSpin"
        )
        val c by transition.animateFloat(
            initialValue = 360f,
            targetValue = 0f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                tween(42000, easing = androidx.compose.animation.core.LinearEasing),
                androidx.compose.animation.core.RepeatMode.Restart
            ),
            label = "hudCounter"
        )
        spinDeg = s
        counterDeg = c
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val c = Offset(size.width / 2f, size.height / 2f)
            val r = min(size.width, size.height) / 2f * bootProgress
            drawCircle(
                color = accent.copy(alpha = 0.34f),
                radius = r * 0.90f,
                center = c,
                style = Stroke(width = 1.4f)
            )
            drawCircle(
                color = secondaryAccent.copy(alpha = 0.28f),
                radius = r * 0.80f,
                center = c,
                style = Stroke(width = 1.1f)
            )
            // 72 circular tick marks
            val tickCount = 72
            val tickRadOffset = Math.toRadians(spinDeg.toDouble())
            for (i in 0 until tickCount) {
                val a = (i.toDouble() / tickCount) * 2.0 * Math.PI + tickRadOffset
                val isMajor = i % 6 == 0
                val inner = r * (if (isMajor) 0.82f else 0.855f)
                val outer = r * 0.89f
                drawLine(
                    color = accent.copy(alpha = if (isMajor) 0.72f else 0.28f),
                    start = Offset(c.x + kotlin.math.cos(a).toFloat() * inner, c.y + kotlin.math.sin(a).toFloat() * inner),
                    end = Offset(c.x + kotlin.math.cos(a).toFloat() * outer, c.y + kotlin.math.sin(a).toFloat() * outer),
                    strokeWidth = if (isMajor) 1.6f else 1.0f,
                    cap = StrokeCap.Round
                )
            }
            // 96 dotted outer orbit
            val dotCount = 96
            val dotRadOffset = Math.toRadians(counterDeg.toDouble())
            val dotR = r * 0.965f
            for (i in 0 until dotCount) {
                val a = (i.toDouble() / dotCount) * 2.0 * Math.PI + dotRadOffset
                val alpha = 0.16f + 0.50f * kotlin.math.abs(kotlin.math.sin((i.toFloat() / dotCount) * 3f * Math.PI.toFloat()))
                drawCircle(
                    color = secondaryAccent.copy(alpha = alpha),
                    radius = 1.3f,
                    center = Offset(c.x + kotlin.math.cos(a).toFloat() * dotR, c.y + kotlin.math.sin(a).toFloat() * dotR)
                )
            }
            // 4 glowing node indicators aligned to MEMORY / VISION / VOICE / SYSTEM
            val nodeAngles = listOf(-135.0 to telemetry.memoryReady, -45.0 to telemetry.visionReady, 135.0 to telemetry.voiceReady, 45.0 to telemetry.systemReady)
            for ((deg, active) in nodeAngles) {
                val a = Math.toRadians(deg)
                val pt = Offset(c.x + kotlin.math.cos(a).toFloat() * (r * 0.90f), c.y + kotlin.math.sin(a).toFloat() * (r * 0.90f))
                val nodeColor = if (active) accent else NexaMuted
                drawCircle(color = nodeColor.copy(alpha = 0.35f), radius = 6.dp.toPx(), center = pt)
                drawCircle(color = if (active) Color.White else NexaMuted, radius = 2.6.dp.toPx(), center = pt)
            }
        }
        // 4 quadrant HUD labels tied to real module status
        HudLabel("MEMORY", telemetry.memoryReady, accent, Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 8.dp))
        HudLabel("VISION", telemetry.visionReady, accent, Modifier.align(Alignment.TopEnd).padding(end = 6.dp, top = 8.dp))
        HudLabel("VOICE", telemetry.voiceReady, accent, Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 8.dp))
        HudLabel("SYSTEM", telemetry.systemReady, secondaryAccent, Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 8.dp))
    }
}

@Composable
private fun HudLabel(text: String, active: Boolean, color: Color, modifier: Modifier) {
    Text(
        text = text,
        color = if (active) color.copy(alpha = 0.90f) else NexaMuted.copy(alpha = 0.50f),
        fontSize = 8.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.2.sp,
        modifier = modifier
    )
}

@Composable
private fun SmartShortcutCard(
    title: String,
    glyph: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Column(
        modifier = modifier
            .nexaGlassRow(accent, selected = false, radius = 16.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(glyph, color = accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(3.dp))
        Text(title, color = NexaText, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun RadialActionChip(label: String, accent: Color, onClick: () -> Unit) {
    Text(
        text = label,
        color = NexaText,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.16f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
