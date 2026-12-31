package ai.nexa.personal.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class NexaOrbLivingState {
    IDLE,
    LISTENING,
    THINKING,
    SPEAKING,
    EXECUTING,
    SUCCESS,
    ERROR,
    OFFLINE,
    ALERT,
    ONLINE
}

fun mapNexaStateToLivingState(
    state: NexaState,
    executing: Boolean = false,
    isOffline: Boolean = false,
    isError: Boolean = false,
    isSuccess: Boolean = false,
    isAlert: Boolean = false,
    isOnline: Boolean = false
): NexaOrbLivingState = when {
    isError -> NexaOrbLivingState.ERROR
    isAlert -> NexaOrbLivingState.ALERT
    isSuccess -> NexaOrbLivingState.SUCCESS
    executing -> NexaOrbLivingState.EXECUTING
    state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S || state == NexaState.WAKE_DETECTED -> NexaOrbLivingState.LISTENING
    state == NexaState.THINKING_OR_EXECUTING || state == NexaState.HANDOFF_150MS -> NexaOrbLivingState.THINKING
    state == NexaState.SPEAKING_WITH_BARGE_IN -> NexaOrbLivingState.SPEAKING
    isOffline -> NexaOrbLivingState.OFFLINE
    isOnline -> NexaOrbLivingState.ONLINE
    else -> NexaOrbLivingState.IDLE
}

private data class SphereNodeSpec(
    val x: Float,
    val y: Float,
    val z: Float,
    val phaseOffset: Float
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

    // 54-node Fibonacci sphere for uniform 3D geodesic distribution
    val nodes = remember {
        val count = 54
        val goldenAngle = (PI * (3.0 - sqrt(5.0))).toFloat()
        (0 until count).map { i ->
            val y = 1f - (i + 0.5f) / count * 2f
            val r = sqrt((1f - y * y).coerceAtLeast(0f))
            val theta = goldenAngle * i
            SphereNodeSpec(
                x = cos(theta) * r,
                y = y,
                z = sin(theta) * r,
                phaseOffset = (i * 0.43f) % (2f * PI.toFloat())
            )
        }
    }

    val edges = remember(nodes) {
        val list = mutableListOf<Pair<Int, Int>>()
        val maxDistSq = 0.46f // connects each node cleanly to ~5-6 geodesic neighbors
        for (i in nodes.indices) {
            for (j in i + 1 until nodes.size) {
                val dx = nodes[i].x - nodes[j].x
                val dy = nodes[i].y - nodes[j].y
                val dz = nodes[i].z - nodes[j].z
                if (dx * dx + dy * dy + dz * dz < maxDistSq) {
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
        val core = radius * 0.92f * scale
        val effPhase = if (reducedMotion || muted) 0f else neuralPhase
        val effSwirl = if (reducedMotion || muted) 0.5f else swirl

        // 1. Volumetric outer bloom following the active theme / state
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    primaryCol.copy(alpha = (if (muted) 0.14f else 0.44f) + amplitude * 0.24f),
                    secondaryCol.copy(alpha = if (muted) 0.08f else 0.22f),
                    Color.Transparent
                ),
                center = center,
                radius = radius * 1.12f
            ),
            radius = radius,
            center = center
        )

        // 2. Translucent dark glass sphere interior (cyan-left to violet-right rim glow)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF0A142E).copy(alpha = 0.88f),
                    Color(0xFF060B1A).copy(alpha = 0.94f),
                    Color(0xFF040712).copy(alpha = 0.97f)
                ),
                center = center,
                radius = core
            ),
            radius = core,
            center = center
        )

        val spherePath = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(center.x - core, center.y - core, center.x + core, center.y + core))
        }
        clipPath(spherePath) {
            // Subtle cyan-left / violet-right glass rim tint
            drawCircle(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        primaryCol.copy(alpha = if (muted) 0.14f else 0.30f),
                        Color.Transparent,
                        secondaryCol.copy(alpha = if (muted) 0.14f else 0.32f)
                    ),
                    startX = center.x - core,
                    endX = center.x + core
                ),
                radius = core,
                center = center
            )

            // 2b. Living Plasma / Energy Filaments reactive to state and audio amplitude
            if (!muted) {
                val filamentCount = 3
                val energyAmp = when (livingState) {
                    NexaOrbLivingState.LISTENING, NexaOrbLivingState.SPEAKING -> 0.20f + amplitude.coerceIn(0f, 1f) * 0.28f
                    NexaOrbLivingState.THINKING, NexaOrbLivingState.EXECUTING -> 0.26f
                    NexaOrbLivingState.OFFLINE -> 0.08f
                    else -> 0.14f
                }
                val filamentAlpha = when (livingState) {
                    NexaOrbLivingState.LISTENING, NexaOrbLivingState.SPEAKING -> (0.42f + amplitude * 0.45f).coerceAtMost(0.90f)
                    NexaOrbLivingState.THINKING, NexaOrbLivingState.EXECUTING -> 0.65f
                    NexaOrbLivingState.OFFLINE -> 0.25f
                    else -> 0.38f
                }
                for (f in 0 until filamentCount) {
                    val fPhase = effPhase * (1.2f + f * 0.35f) + f * 2.1f
                    val path = Path()
                    val steps = 20
                    for (s in 0..steps) {
                        val t = s.toFloat() / steps.toFloat()
                        val x = center.x - core + t * (core * 2f)
                        val env = sin(t * PI.toFloat())
                        val yOff = sin(t * 5.2f + fPhase) * core * energyAmp * env +
                            cos(t * 3.1f - fPhase * 0.8f) * core * (energyAmp * 0.45f) * env
                        val y = center.y + (f - 1) * core * 0.18f + yOff
                        if (s == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    val fColor = if (f % 2 == 0) primaryCol else secondaryCol
                    drawPath(
                        path = path,
                        color = fColor.copy(alpha = filamentAlpha),
                        style = Stroke(width = if (f == 1) 3.2f else 2.0f, cap = StrokeCap.Round)
                    )
                }
            }

            // Audio-reactive concentric ripples when LISTENING
            if (!muted && livingState == NexaOrbLivingState.LISTENING) {
                for (w in 0 until 3) {
                    val rippleR = core * ((0.30f + w * 0.26f + (effPhase / (2f * PI.toFloat())) * 0.25f) % 0.95f)
                    drawCircle(
                        color = primaryCol.copy(alpha = (0.30f + amplitude * 0.34f) * (1f - rippleR / core)),
                        radius = rippleR,
                        center = center,
                        style = Stroke(width = core * 0.018f)
                    )
                }
            }

            // 3. 3D Geodesic Sphere Lattice (rotated in 3D & sorted back-to-front)
            val yaw = if (reducedMotion || muted) 0.35f else effPhase * (if (livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING) 1.45f else 0.65f)
            val pitch = 0.30f + (if (reducedMotion || muted) 0f else sin(effPhase * 0.5f) * 0.08f)
            val cosY = cos(yaw); val sinY = sin(yaw)
            val cosP = cos(pitch); val sinP = sin(pitch)

            val latticeRadius = core * 0.87f
            val projected = nodes.map { n ->
                // Rotate around Y
                val x1 = n.x * cosY + n.z * sinY
                val z1 = -n.x * sinY + n.z * cosY
                // Rotate around X
                val y2 = n.y * cosP - z1 * sinP
                val z2 = n.y * sinP + z1 * cosP
                // Subtle perspective
                val persp = 1f + z2 * 0.10f
                val sx = center.x + x1 * latticeRadius * persp
                val sy = center.y + y2 * latticeRadius * persp
                Triple(Offset(sx, sy), z2, x1)
            }

            val energyBoost = when {
                muted -> 0.35f
                livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> 1.0f
                livingState == NexaOrbLivingState.LISTENING || livingState == NexaOrbLivingState.SPEAKING -> (0.82f + amplitude * 0.18f).coerceAtMost(1f)
                livingState == NexaOrbLivingState.SUCCESS -> 1.0f
                livingState == NexaOrbLivingState.ERROR -> 0.96f
                else -> 0.86f
            }

            // Back-to-front sorted geodesic struts
            val sortedEdges = edges.sortedBy { (a, b) -> (projected[a].second + projected[b].second) * 0.5f }
            sortedEdges.forEachIndexed { idx, (a, b) ->
                val (p1, z1, x1) = projected[a]
                val (p2, z2, x2) = projected[b]
                val midZ = (z1 + z2) * 0.5f
                val depth01 = ((midZ + 1f) * 0.5f).coerceIn(0f, 1f)
                val colorT = (((x1 + x2) * 0.5f + 1f) * 0.5f).coerceIn(0f, 1f)
                val edgeCol = if (livingState == NexaOrbLivingState.ERROR) Color(0xFFEF4444)
                else lerp(primaryCol, secondaryCol, colorT)

                val alpha = (0.14f + 0.58f * depth01 * depth01) * energyBoost
                val strokeW = core * (0.007f + 0.011f * depth01)
                // Soft colored strut aura
                drawLine(
                    color = edgeCol.copy(alpha = alpha * 0.55f),
                    start = p1,
                    end = p2,
                    strokeWidth = strokeW * 2.1f,
                    cap = StrokeCap.Round
                )
                // Crisp bright geodesic strut
                drawLine(
                    color = lerp(edgeCol, Color.White, 0.45f * depth01).copy(alpha = alpha),
                    start = p1,
                    end = p2,
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )

                // Travelling synaptic pulse on front edges during active states
                if (!reducedMotion && !muted && depth01 > 0.52f && (livingState != NexaOrbLivingState.IDLE || idx % 4 == 0)) {
                    val speedMul = if (livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING) 2.2f else 1.1f
                    val t = ((effPhase / (2f * PI.toFloat())) * speedMul + idx * 0.13f) % 1f
                    val px = p1.x + (p2.x - p1.x) * t
                    val py = p1.y + (p2.y - p1.y) * t
                    drawCircle(
                        color = Color.White.copy(alpha = 0.85f * depth01 * energyBoost),
                        radius = core * 0.012f,
                        center = Offset(px, py)
                    )
                }
            }

            // Back-hemisphere nodes (z < 0)
            val sortedNodes = nodes.indices.sortedBy { projected[it].second }
            sortedNodes.filter { projected[it].second < 0f }.forEach { idx ->
                val (pos, z, rx) = projected[idx]
                val depth01 = ((z + 1f) * 0.5f).coerceIn(0f, 1f)
                val colorT = ((rx + 1f) * 0.5f).coerceIn(0f, 1f)
                val nodeCol = if (livingState == NexaOrbLivingState.ERROR) Color(0xFFEF4444)
                else lerp(primaryCol, secondaryCol, colorT)
                val r = core * (0.022f + 0.014f * depth01)
                drawCircle(
                    color = nodeCol.copy(alpha = (0.28f + 0.30f * depth01) * energyBoost),
                    radius = r,
                    center = pos
                )
            }

            // 4. Central Luminous AI Core & inner spokes (drawn between back & front hemispheres)
            val coreBloom = core * (0.28f + amplitude * 0.06f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (muted) 0.35f else 0.85f),
                        primaryCol.copy(alpha = if (muted) 0.18f else 0.45f),
                        secondaryCol.copy(alpha = if (muted) 0.08f else 0.18f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = coreBloom
                ),
                radius = coreBloom,
                center = center
            )
            // Spokes from central core to 6 nearest front-inner nodes
            sortedNodes.filter { projected[it].second > 0.45f }.take(6).forEach { idx ->
                val (pos, z, rx) = projected[idx]
                val colorT = ((rx + 1f) * 0.5f).coerceIn(0f, 1f)
                val spokeCol = lerp(primaryCol, secondaryCol, colorT)
                drawLine(
                    color = Color.White.copy(alpha = 0.42f * z * energyBoost),
                    start = center,
                    end = pos,
                    strokeWidth = core * 0.010f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = spokeCol.copy(alpha = 0.30f * z * energyBoost),
                    start = center,
                    end = pos,
                    strokeWidth = core * 0.020f,
                    cap = StrokeCap.Round
                )
            }
            val coreBloomR = core * (0.34f + amplitude * 0.08f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (muted) 0.16f else 0.42f * energyBoost),
                        primaryCol.copy(alpha = if (muted) 0.10f else 0.34f * energyBoost),
                        secondaryCol.copy(alpha = if (muted) 0.04f else 0.16f * energyBoost),
                        Color.Transparent
                    ),
                    center = center,
                    radius = coreBloomR
                ),
                radius = coreBloomR,
                center = center
            )
            val coreSphereR = core * (0.125f + amplitude * 0.022f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White,
                        lerp(primaryCol, Color.White, 0.58f),
                        primaryCol.copy(alpha = 0.88f)
                    ),
                    center = Offset(center.x - coreSphereR * 0.25f, center.y - coreSphereR * 0.25f),
                    radius = coreSphereR * 1.35f
                ),
                radius = coreSphereR,
                center = center
            )

            // Front-hemisphere 3D shaded glassy sphere nodes (z >= 0)
            sortedNodes.filter { projected[it].second >= 0f }.forEach { idx ->
                val (pos, z, rx) = projected[idx]
                val depth01 = ((z + 1f) * 0.5f).coerceIn(0f, 1f)
                val colorT = ((rx + 1f) * 0.5f).coerceIn(0f, 1f)
                val nodeCol = if (livingState == NexaOrbLivingState.ERROR) Color(0xFFEF4444)
                else lerp(primaryCol, secondaryCol, colorT)
                val pulse = 0.94f + 0.08f * abs(sin(effPhase + nodes[idx].phaseOffset))
                val r = core * (0.030f + 0.018f * depth01) * pulse

                // Smooth radial volumetric glow (no hard ring edge)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            nodeCol.copy(alpha = 0.45f * depth01 * energyBoost),
                            Color.Transparent
                        ),
                        center = pos,
                        radius = r * 2.1f
                    ),
                    radius = r * 2.1f,
                    center = pos
                )
                // 3D shaded sphere body with smooth top-left specular highlight
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.96f * energyBoost),
                            lerp(nodeCol, Color.White, 0.38f).copy(alpha = 0.95f * energyBoost),
                            nodeCol.copy(alpha = 0.92f * energyBoost),
                            Color(0xFF0A1024).copy(alpha = 0.88f)
                        ),
                        center = Offset(pos.x - r * 0.30f, pos.y - r * 0.30f),
                        radius = r * 1.38f
                    ),
                    radius = r,
                    center = pos
                )
            }
        }

        // 5. Soft feathered glass rim (no harsh top-left white line)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.Transparent,
                    Color.Transparent,
                    primaryCol.copy(alpha = if (muted) 0.08f else 0.18f),
                    secondaryCol.copy(alpha = if (muted) 0.10f else 0.22f)
                ),
                center = center,
                radius = core
            ),
            radius = core,
            center = center
        )
        drawCircle(
            brush = Brush.horizontalGradient(
                colors = listOf(
                    primaryCol.copy(alpha = if (muted) 0.28f else 0.52f),
                    Color.White.copy(alpha = if (muted) 0.12f else 0.24f),
                    secondaryCol.copy(alpha = if (muted) 0.28f else 0.52f)
                ),
                startX = center.x - core,
                endX = center.x + core
            ),
            radius = core,
            center = center,
            style = Stroke(width = radius * 0.009f)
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
@OptIn(ExperimentalFoundationApi::class)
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
    taskProgress: Float? = null,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    onSwipeLeft: (() -> Unit)? = null,
    onSwipeRight: (() -> Unit)? = null,
    onTap: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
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
        livingState == NexaOrbLivingState.ALERT -> Color(0xFFF59E0B)
        livingState == NexaOrbLivingState.SUCCESS -> Color(0xFF34D399)
        muted -> Color(0xFF64748B)
        else -> accent
    }
    val hudSecondary = when {
        livingState == NexaOrbLivingState.ERROR -> Color(0xFFF97316)
        livingState == NexaOrbLivingState.ALERT -> Color(0xFFFBBF24)
        muted -> Color(0xFF475569)
        else -> secondaryAccent
    }
    val hudAlpha = when {
        muted -> 0.35f
        livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING -> 0.95f
        livingState == NexaOrbLivingState.ALERT -> 0.92f
        livingState == NexaOrbLivingState.ONLINE -> 0.88f
        livingState == NexaOrbLivingState.OFFLINE -> 0.56f
        livingState == NexaOrbLivingState.LISTENING || livingState == NexaOrbLivingState.SPEAKING -> (0.72f + amplitude * 0.28f).coerceAtMost(1f)
        else -> 0.72f
    }

    var dragAccum by remember { mutableFloatStateOf(0f) }
    val swipeModifier = if (onSwipeLeft != null || onSwipeRight != null) {
        Modifier.pointerInput(onSwipeLeft, onSwipeRight) {
            detectHorizontalDragGestures(
                onDragStart = { dragAccum = 0f },
                onHorizontalDrag = { _, dragAmount -> dragAccum += dragAmount },
                onDragEnd = {
                    if (dragAccum > 64f) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSwipeRight?.invoke()
                    } else if (dragAccum < -64f) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSwipeLeft?.invoke()
                    }
                    dragAccum = 0f
                }
            )
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .then(swipeModifier)
            .combinedClickable(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onTap()
                },
                onLongClick = {
                    if (onLongPress != null) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongPress()
                    }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier.size(hudSizeDp.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val c = Offset(size.width / 2f, size.height / 2f)
                val outerR = min(size.width, size.height) * 0.492f
                val midR = min(size.width, size.height) * 0.470f
                val innerR = min(size.width, size.height) * 0.448f

                // 1. Soft thin outer holographic bezel ring
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            hudAccent.copy(alpha = 0.42f * hudAlpha),
                            hudSecondary.copy(alpha = 0.18f * hudAlpha),
                            Color.White.copy(alpha = 0.28f * hudAlpha),
                            hudAccent.copy(alpha = 0.42f * hudAlpha)
                        ),
                        center = c
                    ),
                    radius = outerR,
                    center = c,
                    style = Stroke(width = 1.1f)
                )

                // 2. Three sweeping thin luminous energy arc segments
                val arcSize = Size(midR * 2f, midR * 2f)
                val arcTopLeft = Offset(c.x - midR, c.y - midR)
                for (a in 0 until 3) {
                    val startAngle = effectiveRot * (if (a % 2 == 0) 1f else -0.7f) + a * 120f
                    drawArc(
                        color = (if (a % 2 == 0) hudAccent else hudSecondary).copy(alpha = 0.72f * hudAlpha),
                        startAngle = startAngle,
                        sweepAngle = 44f + amplitude * 18f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 1.7f, cap = StrokeCap.Round)
                    )
                }

                // 2b. Real Mission / Task progress ring when a live multi-step task is running
                if (taskProgress != null) {
                    val clamped = taskProgress.coerceIn(0f, 1f)
                    val pSize = Size(innerR * 2f, innerR * 2f)
                    val pTopLeft = Offset(c.x - innerR, c.y - innerR)
                    drawArc(
                        color = hudAccent.copy(alpha = 0.22f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        topLeft = pTopLeft,
                        size = pSize,
                        style = Stroke(width = 4.0f, cap = StrokeCap.Round)
                    )
                    drawArc(
                        brush = Brush.sweepGradient(listOf(hudAccent, hudSecondary, hudAccent), center = c),
                        startAngle = -90f,
                        sweepAngle = 360f * clamped,
                        useCenter = false,
                        topLeft = pTopLeft,
                        size = pSize,
                        style = Stroke(width = 4.5f, cap = StrokeCap.Round)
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

