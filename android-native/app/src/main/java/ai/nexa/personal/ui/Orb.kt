package ai.nexa.personal.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class NexaOrbLivingState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    EXECUTING,
    SUCCESS,
    ERROR,
    OFFLINE
}

fun mapNexaStateToLivingState(
    state: NexaState,
    executing: Boolean = false,
    isOffline: Boolean = false,
    isError: Boolean = false,
    isSuccess: Boolean = false
): NexaOrbLivingState = when {
    isError -> NexaOrbLivingState.ERROR
    isSuccess -> NexaOrbLivingState.SUCCESS
    executing -> NexaOrbLivingState.EXECUTING
    state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S || state == NexaState.WAKE_DETECTED -> NexaOrbLivingState.LISTENING
    state == NexaState.THINKING_OR_EXECUTING || state == NexaState.HANDOFF_150MS -> NexaOrbLivingState.THINKING
    state == NexaState.SPEAKING_WITH_BARGE_IN -> NexaOrbLivingState.SPEAKING
    isOffline -> NexaOrbLivingState.OFFLINE
    else -> NexaOrbLivingState.IDLE
}

private data class NeuralNodeSpec(
    val baseX: Float,
    val baseY: Float,
    val depth: Float,
    val phaseOffset: Float,
    val radiusFactor: Float
)

/**
 * NEXA Living Neural Core Orb:
 * Layered lit plasma sphere with an animated internal 3D-parallax neural network (interconnected
 * nodes, dynamic filaments, travelling energy particles) driven by real runtime states, audio
 * amplitude, and the active Appearance theme.
 */
@Composable
fun NexaOrb(
    state: NexaState,
    amplitude: Float,
    accent: Color,
    muted: Boolean,
    modifier: Modifier = Modifier,
    secondaryAccent: Color = LocalNexaTheme.current.secondaryColor,
    livingState: NexaOrbLivingState = mapNexaStateToLivingState(state),
    reducedMotion: Boolean = false,
    batterySaver: Boolean = false,
    onTap: () -> Unit = {}
) {
    val calmMotion = reducedMotion || batterySaver
    val transition = rememberInfiniteTransition(label = "orb")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(
                durationMillis = when {
                    reducedMotion -> 1
                    livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> 4200
                    batterySaver -> 18000
                    else -> 9500
                },
                easing = LinearEasing
            ),
            RepeatMode.Restart
        ),
        label = "spin"
    )
    val swirl by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(if (reducedMotion) 1 else if (batterySaver) 9000 else 5200, easing = LinearEasing),
            RepeatMode.Reverse
        ),
        label = "swirl"
    )
    val neuralPhase by transition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            tween(
                durationMillis = when {
                    reducedMotion -> 1
                    livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> 3200
                    livingState == NexaOrbLivingState.LISTENING || livingState == NexaOrbLivingState.SPEAKING -> 4600
                    batterySaver -> 12000
                    else -> 7600
                },
                easing = LinearEasing
            ),
            RepeatMode.Restart
        ),
        label = "neuralPhase"
    )
    val breathe by transition.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.015f,
        animationSpec = infiniteRepeatable(
            tween(if (reducedMotion) 1 else 2600, easing = LinearEasing),
            RepeatMode.Reverse
        ),
        label = "breathe"
    )

    val nodes = remember {
        listOf(
            // Core hub
            NeuralNodeSpec(0.00f, 0.00f, 1.00f, 0.0f, 1.25f),
            // Inner ring (~0.32..0.40)
            NeuralNodeSpec(-0.34f, -0.22f, 0.95f, 0.5f, 1.05f),
            NeuralNodeSpec(0.32f, -0.24f, 0.95f, 1.1f, 1.05f),
            NeuralNodeSpec(-0.32f, 0.28f, 0.92f, 2.0f, 1.00f),
            NeuralNodeSpec(0.34f, 0.26f, 0.92f, 2.7f, 1.00f),
            NeuralNodeSpec(0.02f, -0.38f, 0.90f, 3.4f, 0.98f),
            NeuralNodeSpec(-0.02f, 0.38f, 0.90f, 4.1f, 0.98f),
            // Mid shell (~0.58..0.72)
            NeuralNodeSpec(-0.62f, -0.34f, 0.80f, 0.9f, 0.92f),
            NeuralNodeSpec(0.60f, -0.36f, 0.82f, 1.6f, 0.92f),
            NeuralNodeSpec(-0.66f, 0.14f, 0.78f, 2.3f, 0.88f),
            NeuralNodeSpec(0.66f, 0.16f, 0.78f, 3.0f, 0.88f),
            NeuralNodeSpec(-0.46f, 0.56f, 0.80f, 3.8f, 0.90f),
            NeuralNodeSpec(0.48f, 0.54f, 0.82f, 4.5f, 0.90f),
            NeuralNodeSpec(-0.24f, -0.64f, 0.76f, 5.1f, 0.86f),
            NeuralNodeSpec(0.28f, -0.62f, 0.76f, 5.7f, 0.86f),
            NeuralNodeSpec(0.00f, 0.68f, 0.78f, 1.4f, 0.88f),
            // Outer rim (~0.82..0.94) filling the entire circle
            NeuralNodeSpec(-0.88f, -0.14f, 0.62f, 0.3f, 0.78f),
            NeuralNodeSpec(0.88f, -0.10f, 0.62f, 1.9f, 0.78f),
            NeuralNodeSpec(-0.80f, 0.42f, 0.60f, 2.6f, 0.76f),
            NeuralNodeSpec(0.82f, 0.40f, 0.60f, 3.3f, 0.76f),
            NeuralNodeSpec(-0.56f, -0.74f, 0.58f, 4.0f, 0.74f),
            NeuralNodeSpec(0.58f, -0.72f, 0.58f, 4.7f, 0.74f),
            NeuralNodeSpec(-0.30f, 0.86f, 0.60f, 5.3f, 0.76f),
            NeuralNodeSpec(0.32f, 0.86f, 0.60f, 5.9f, 0.76f),
            NeuralNodeSpec(0.00f, -0.90f, 0.56f, 0.8f, 0.74f),
            NeuralNodeSpec(-0.86f, -0.46f, 0.55f, 2.2f, 0.72f),
            NeuralNodeSpec(0.84f, -0.48f, 0.55f, 3.6f, 0.72f),
            NeuralNodeSpec(0.00f, 0.92f, 0.56f, 4.9f, 0.74f)
        )
    }

    val edges = remember(nodes) {
        val list = mutableListOf<Pair<Int, Int>>()
        for (i in nodes.indices) {
            for (j in i + 1 until nodes.size) {
                val dx = nodes[i].baseX - nodes[j].baseX
                val dy = nodes[i].baseY - nodes[j].baseY
                val distSq = dx * dx + dy * dy
                if (distSq < 0.34f) {
                    list.add(i to j)
                }
            }
        }
        list
    }

    val primaryCol = when {
        livingState == NexaOrbLivingState.ERROR -> Color(0xFFEF4444)
        muted -> Color(0xFF64748B)
        else -> accent
    }
    val secondaryCol = when {
        livingState == NexaOrbLivingState.ERROR -> Color(0xFFF97316)
        muted -> Color(0xFF475569)
        else -> secondaryAccent
    }
    val ringColor = when {
        livingState == NexaOrbLivingState.ERROR -> Color(0xFFEF4444)
        muted -> Color(0xFF94A3B8)
        livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> secondaryCol
        else -> primaryCol
    }

    val activeListening = !muted && livingState == NexaOrbLivingState.LISTENING
    val scale = when {
        reducedMotion || muted -> 1f
        activeListening -> 1f + amplitude * 0.10f
        livingState == NexaOrbLivingState.SPEAKING -> 1f + amplitude * 0.08f
        livingState == NexaOrbLivingState.SUCCESS -> 1.045f
        livingState == NexaOrbLivingState.ERROR -> 0.98f
        else -> breathe
    }

    Canvas(modifier = modifier.clickable(onClick = onTap)) {
        val radius = min(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val core = radius * 0.70f * scale
        val effPhase = if (reducedMotion || muted) 0f else neuralPhase
        val effSwirl = if (reducedMotion || muted) 0.5f else swirl

        // 1. Volumetric outer bloom following the active theme / state
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryCol.copy(alpha = (if (muted) 0.14f else 0.40f) + amplitude * 0.22f),
                    secondaryCol.copy(alpha = if (muted) 0.08f else 0.18f),
                    Color.Transparent
                ),
                center = center,
                radius = radius * 1.08f
            ),
            radius = radius,
            center = center
        )

        // 2. Lit plasma sphere base (deep core so neural plexus & filaments read clearly)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF0B132B).copy(alpha = if (muted) 0.92f else 0.88f),
                    primaryCol.copy(alpha = if (muted) 0.35f else 0.78f),
                    secondaryCol.copy(alpha = if (muted) 0.25f else 0.82f),
                    Color(0xFF070B18)
                ),
                center = Offset(center.x - core * 0.14f, center.y - core * 0.18f),
                radius = core * 1.15f
            ),
            radius = core,
            center = center
        )

        // 3. Drifting plasma swirls clipped inside the sphere
        val spherePath = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(center.x - core, center.y - core, center.x + core, center.y + core))
        }
        clipPath(spherePath) {
            val swirlCenter = Offset(
                center.x + core * (0.22f - effSwirl * 0.30f),
                center.y + core * (0.18f - effSwirl * 0.26f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondaryCol.copy(alpha = if (muted) 0.25f else 0.55f), Color.Transparent),
                    center = swirlCenter,
                    radius = core * 0.72f
                ),
                radius = core * 0.72f,
                center = swirlCenter
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryCol.copy(alpha = if (muted) 0.18f else 0.38f), Color.Transparent),
                    center = Offset(center.x + core * 0.30f, center.y + core * 0.34f),
                    radius = core * 0.60f
                ),
                radius = core * 0.60f,
                center = Offset(center.x + core * 0.30f, center.y + core * 0.34f)
            )

            // 4. Sweeping Plasma / Energy Filaments filling the entire sphere
            val filamentCount = if (muted) 2 else if (livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING) 6 else 4
            val filamentSpeed = when {
                reducedMotion || muted -> 0f
                livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> 1.9f
                livingState == NexaOrbLivingState.SPEAKING || livingState == NexaOrbLivingState.LISTENING -> 1.35f
                else -> 0.75f
            }
            for (f in 0 until filamentCount) {
                val angle = effPhase * filamentSpeed + f * (PI.toFloat() / filamentCount) * 2f
                val waveAmp = core * (0.28f + 0.20f * sin(effPhase * 0.9f + f) + amplitude * 0.16f)
                val pStart = Offset(
                    center.x + cos(angle) * core * 0.96f,
                    center.y + sin(angle) * core * 0.96f
                )
                val pEnd = Offset(
                    center.x - cos(angle + 0.35f) * core * 0.96f,
                    center.y - sin(angle + 0.35f) * core * 0.96f
                )
                val ctrl = Offset(
                    center.x + cos(angle + 1.57f) * waveAmp,
                    center.y + sin(angle + 1.57f) * waveAmp
                )
                val fPath = Path().apply {
                    moveTo(pStart.x, pStart.y)
                    quadraticTo(ctrl.x, ctrl.y, pEnd.x, pEnd.y)
                }
                val filCol = if (livingState == NexaOrbLivingState.ERROR) Color(0xFFFCA5A5)
                else if (f % 2 == 0) primaryCol else secondaryCol
                drawPath(
                    path = fPath,
                    color = filCol.copy(alpha = if (muted) 0.16f else (0.34f + amplitude * 0.24f)),
                    style = Stroke(width = core * (0.045f + amplitude * 0.025f), cap = StrokeCap.Round)
                )
                drawPath(
                    path = fPath,
                    color = Color.White.copy(alpha = if (muted) 0.08f else 0.22f),
                    style = Stroke(width = core * 0.012f, cap = StrokeCap.Round)
                )
            }

            // Audio-reactive concentric ripples when LISTENING
            if (!muted && livingState == NexaOrbLivingState.LISTENING) {
                for (w in 0 until 3) {
                    val rippleR = core * ((0.35f + w * 0.26f + (effPhase / (2f * PI.toFloat())) * 0.25f) % 0.96f)
                    drawCircle(
                        color = primaryCol.copy(alpha = (0.28f + amplitude * 0.32f) * (1f - rippleR / core)),
                        radius = rippleR,
                        center = center,
                        style = Stroke(width = core * 0.018f)
                    )
                }
            }

            // 5. Full-Circle Internal Neural Network / Plexus & travelling energy particles
            val driftScale = when {
                reducedMotion || muted -> 0f
                calmMotion -> 0.03f
                livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> 0.085f
                livingState == NexaOrbLivingState.SPEAKING -> 0.055f + amplitude * 0.04f
                else -> 0.045f
            }
            val rotAngle = if (reducedMotion || muted) 0f else effPhase * (if (livingState == NexaOrbLivingState.THINKING) 0.24f else 0.10f)
            val cosR = cos(rotAngle)
            val sinR = sin(rotAngle)
            val projected = nodes.map { n ->
                val rx = n.baseX * cosR - n.baseY * sinR
                val ry = n.baseX * sinR + n.baseY * cosR
                val dx = cos(effPhase + n.phaseOffset) * driftScale * n.depth
                val dy = sin(effPhase * 0.85f + n.phaseOffset) * driftScale * n.depth
                Offset(
                    x = center.x + (rx + dx) * core * 0.94f,
                    y = center.y + (ry + dy) * core * 0.94f
                )
            }

            val energyBoost = when {
                muted -> 0.26f
                livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> 0.98f
                livingState == NexaOrbLivingState.LISTENING || livingState == NexaOrbLivingState.SPEAKING -> (0.68f + amplitude * 0.32f).coerceAtMost(1f)
                livingState == NexaOrbLivingState.SUCCESS -> 1.0f
                livingState == NexaOrbLivingState.ERROR -> 0.92f
                else -> 0.68f
            }

            edges.forEachIndexed { idx, (a, b) ->
                val p1 = projected[a]
                val p2 = projected[b]
                val pulseEdge = 0.45f + 0.55f * abs(sin(effPhase * 0.8f + idx * 0.29f))
                val lineColor = if (livingState == NexaOrbLivingState.ERROR) {
                    Color(0xFFFCA5A5)
                } else if (idx % 2 == 0) {
                    Color.White
                } else {
                    primaryCol
                }
                drawLine(
                    color = lineColor.copy(alpha = (0.18f + 0.38f * pulseEdge) * energyBoost),
                    start = p1,
                    end = p2,
                    strokeWidth = core * (0.010f + 0.008f * energyBoost),
                    cap = StrokeCap.Round
                )

                // Travelling energy particle along active connections
                if (!reducedMotion && !muted && (!calmMotion || idx % 3 == 0)) {
                    val speedMul = if (livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING) 2.2f else 1.15f
                    val t = ((effPhase / (2f * PI.toFloat())) * speedMul + idx * 0.13f) % 1f
                    val px = p1.x + (p2.x - p1.x) * t
                    val py = p1.y + (p2.y - p1.y) * t
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f * energyBoost),
                        radius = core * 0.016f,
                        center = Offset(px, py)
                    )
                }
            }

            // Neural nodes with soft volumetric glow
            projected.forEachIndexed { idx, pos ->
                val n = nodes[idx]
                val nodePulse = 0.85f + 0.28f * abs(sin(effPhase + n.phaseOffset))
                val nodeRad = core * 0.022f * n.radiusFactor * nodePulse
                drawCircle(
                    color = primaryCol.copy(alpha = 0.45f * energyBoost),
                    radius = nodeRad * 2.3f,
                    center = pos
                )
                drawCircle(
                    color = Color.White.copy(alpha = (if (muted) 0.40f else 0.92f) * n.depth),
                    radius = nodeRad,
                    center = pos
                )
            }
        }

        // 5. Specular highlight, top-left and small, so it reads as a lit 3D sphere
        val spec = Offset(center.x - core * 0.34f, center.y - core * 0.40f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = if (muted) 0.35f else 0.85f), Color.White.copy(alpha = 0.08f), Color.Transparent),
                center = spec,
                radius = core * 0.34f
            ),
            radius = core * 0.34f,
            center = spec
        )

        // 6. Rim light & state-specific outer energy rings
        drawCircle(
            color = Color.White.copy(alpha = if (muted) 0.10f else 0.22f),
            radius = core,
            center = center,
            style = Stroke(width = radius * 0.010f)
        )
        drawCircle(
            color = ringColor.copy(alpha = if (muted) 0.45f else 0.78f),
            radius = core * 1.02f,
            center = center,
            style = Stroke(width = radius * 0.015f)
        )

        if (!muted && (livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING)) {
            rotate(if (reducedMotion) 0f else spin, center) {
                drawArc(
                    color = ringColor,
                    startAngle = 0f,
                    sweepAngle = 105f,
                    useCenter = false,
                    topLeft = Offset(center.x - core * 1.02f, center.y - core * 1.02f),
                    size = Size(core * 2.04f, core * 2.04f),
                    style = Stroke(width = radius * 0.032f, cap = StrokeCap.Round)
                )
            }
        }

        if (activeListening) {
            drawCircle(
                color = ringColor.copy(alpha = 0.25f + amplitude * 0.50f),
                radius = core * (1.08f + amplitude * 0.18f),
                center = center,
                style = Stroke(width = radius * 0.012f)
            )
        }

        if (!muted && livingState == NexaOrbLivingState.SUCCESS) {
            drawCircle(
                color = primaryCol.copy(alpha = 0.55f),
                radius = core * 1.16f,
                center = center,
                style = Stroke(width = radius * 0.020f)
            )
        }

        if (livingState == NexaOrbLivingState.ERROR) {
            drawCircle(
                color = Color(0xFFEF4444).copy(alpha = 0.70f),
                radius = core * 1.12f,
                center = center,
                style = Stroke(width = radius * 0.022f)
            )
        }

        if (!muted && livingState == NexaOrbLivingState.SPEAKING) {
            val bars = 5
            val barWidth = radius * 0.026f
            val gap = radius * 0.11f
            val startX = center.x - gap * (bars - 1) / 2f
            for (i in 0 until bars) {
                val envelope = 0.45f + 0.55f * cos((i - 2) / 2f * 1.2f)
                val half = radius * 0.10f * (0.25f + amplitude * envelope)
                drawLine(
                    color = Color.White.copy(alpha = 0.92f),
                    start = Offset(startX + i * gap, center.y - half),
                    end = Offset(startX + i * gap, center.y + half),
                    strokeWidth = barWidth,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/**
 * Orb 2.0 HUD Stage: wraps [NexaOrb] with a clean, label-free holographic precision ring
 * (sweeping luminous arcs, 72 fine radial ticks, counter-rotating constellation dots, and 4 glowing nodes).
 */
@Composable
fun NexaOrb2HudStage(
    state: NexaState,
    amplitude: Float,
    accent: Color,
    secondaryAccent: Color,
    muted: Boolean,
    livingState: NexaOrbLivingState,
    reducedMotion: Boolean = false,
    batterySaver: Boolean = false,
    orbSizeDp: Float = 228f,
    hudSizeDp: Float = 286f,
    modifier: Modifier = Modifier,
    onTap: () -> Unit
) {
    val calmMotion = reducedMotion || batterySaver
    val inf = rememberInfiniteTransition(label = "orb2_hud")
    val hudRot by inf.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = when {
                    reducedMotion -> 1
                    livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> 16000
                    calmMotion -> 120000
                    else -> 32000
                },
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "hud_rot"
    )
    val effectiveRot = if (reducedMotion || muted) 0f else hudRot
    val hudAccent = when {
        livingState == NexaOrbLivingState.ERROR -> Color(0xFFEF4444)
        livingState == NexaOrbLivingState.SUCCESS -> Color(0xFF34D399)
        muted -> Color(0xFF64748B)
        else -> accent
    }
    val hudSecondary = when {
        livingState == NexaOrbLivingState.ERROR -> Color(0xFFF97316)
        muted -> Color(0xFF475569)
        else -> secondaryAccent
    }
    val hudAlpha = when {
        muted -> 0.35f
        livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> 0.95f
        livingState == NexaOrbLivingState.LISTENING || livingState == NexaOrbLivingState.SPEAKING -> (0.72f + amplitude * 0.28f).coerceAtMost(1f)
        else -> 0.72f
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(hudSizeDp.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val outerR = min(size.width, size.height) * 0.485f
                val midR = min(size.width, size.height) * 0.448f
                val innerR = min(size.width, size.height) * 0.408f

                // 1. Soft outer holographic bezel ring
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            hudAccent.copy(alpha = 0.45f * hudAlpha),
                            hudSecondary.copy(alpha = 0.20f * hudAlpha),
                            Color.White.copy(alpha = 0.32f * hudAlpha),
                            hudAccent.copy(alpha = 0.45f * hudAlpha)
                        ),
                        center = c
                    ),
                    radius = outerR,
                    center = c,
                    style = Stroke(width = 1.6f)
                )

                // 2. Three sweeping luminous energy arc segments
                val arcSize = Size(midR * 2f, midR * 2f)
                val arcTopLeft = Offset(c.x - midR, c.y - midR)
                for (a in 0 until 3) {
                    val startAngle = effectiveRot * (if (a % 2 == 0) 1f else -0.7f) + a * 120f
                    drawArc(
                        color = (if (a % 2 == 0) hudAccent else hudSecondary).copy(alpha = 0.75f * hudAlpha),
                        startAngle = startAngle,
                        sweepAngle = 44f + amplitude * 18f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 2.6f, cap = StrokeCap.Round)
                    )
                }

                // 3. 72 precision radial ticks (12 luminous major ticks)
                for (i in 0 until 72) {
                    val deg = i * 5f + effectiveRot * 0.22f
                    val rad = deg * (PI.toFloat() / 180f)
                    val major = i % 6 == 0
                    val r0 = if (major) outerR - 9f else outerR - 4.5f
                    drawLine(
                        color = hudAccent.copy(alpha = (if (major) 0.72f else 0.24f) * hudAlpha),
                        start = Offset(c.x + cos(rad) * r0, c.y + sin(rad) * r0),
                        end = Offset(c.x + cos(rad) * outerR, c.y + sin(rad) * outerR),
                        strokeWidth = if (major) 2.2f else 1.0f,
                        cap = StrokeCap.Round
                    )
                }

                // 4. Counter-rotating constellation dots & 4 sleek glowing orbital nodes (no text)
                for (i in 0 until 48) {
                    val deg = i * 7.5f - effectiveRot * 0.42f
                    val rad = deg * (PI.toFloat() / 180f)
                    val isCardinal = i % 12 == 0
                    val pos = Offset(c.x + cos(rad) * innerR, c.y + sin(rad) * innerR)
                    if (isCardinal) {
                        drawCircle(
                            color = hudAccent.copy(alpha = 0.36f * hudAlpha),
                            radius = 7.5f,
                            center = pos
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.92f * hudAlpha),
                            radius = 3.2f,
                            center = pos
                        )
                    } else {
                        drawCircle(
                            color = hudSecondary.copy(alpha = (if (i % 4 == 0) 0.58f else 0.22f) * hudAlpha),
                            radius = if (i % 4 == 0) 2.1f else 1.2f,
                            center = pos
                        )
                    }
                }
            }

            NexaOrb(
                state = state,
                amplitude = amplitude,
                accent = accent,
                secondaryAccent = secondaryAccent,
                muted = muted,
                livingState = livingState,
                reducedMotion = reducedMotion,
                batterySaver = batterySaver,
                modifier = Modifier.size(orbSizeDp.dp),
                onTap = onTap
            )
        }
    }
}

