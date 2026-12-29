package ai.nexa.personal.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import ai.nexa.personal.core.NexaState
import kotlin.math.PI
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

/**
 * NEXA ONE v1.1.10 Living Neural Orb:
 * Luminous cyan-blue-violet plasma sphere with outer energy wisps, fine 32-node neural web,
 * touch-reactive attraction, long-press radial menu, and reduced-motion support.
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
    onTap: () -> Unit = {},
    onLongPress: () -> Unit = {}
) {
    val effectiveSpin: Float
    val effectivePhase: Float
    val breathe: Float
    if (reducedMotion) {
        effectiveSpin = 0f
        effectivePhase = 0f
        breathe = 1f
    } else {
        val transition = rememberInfiniteTransition(label = "living_orb")
        val spin by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                tween(
                    durationMillis = when (livingState) {
                        NexaOrbLivingState.THINKING, NexaOrbLivingState.EXECUTING -> 4200
                        NexaOrbLivingState.LISTENING, NexaOrbLivingState.SPEAKING -> 6500
                        else -> 12000
                    },
                    easing = LinearEasing
                ),
                RepeatMode.Restart
            ),
            label = "orbSpin"
        )
        val phase by transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(6400, easing = LinearEasing), RepeatMode.Restart),
            label = "orbPhase"
        )
        val animBreathe by transition.animateFloat(
            initialValue = 0.985f,
            targetValue = 1.02f,
            animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Reverse),
            label = "orbBreathe"
        )
        effectiveSpin = spin
        effectivePhase = phase
        breathe = animBreathe
    }

    var touchOffset by remember { mutableStateOf<Offset?>(null) }

    val cyanCore = when {
        muted -> NexaAmber
        livingState == NexaOrbLivingState.ERROR -> Color(0xFFFF5A79)
        livingState == NexaOrbLivingState.SUCCESS -> Color(0xFF38F2C6)
        livingState == NexaOrbLivingState.OFFLINE -> Color(0xFF64748B)
        else -> Color(0xFF38BDF8)
    }
    val violetBody = when {
        muted -> Color(0xFF78350F)
        livingState == NexaOrbLivingState.ERROR -> Color(0xFF9F1239)
        livingState == NexaOrbLivingState.OFFLINE -> Color(0xFF334155)
        else -> Color(0xFF6D28D9)
    }
    val electricBlue = if (livingState == NexaOrbLivingState.OFFLINE) Color(0xFF475569) else Color(0xFF3B82F6)

    val scale = when {
        reducedMotion -> 1f
        livingState == NexaOrbLivingState.LISTENING -> 1f + amplitude * 0.10f
        livingState == NexaOrbLivingState.SPEAKING -> 1f + amplitude * 0.08f
        livingState == NexaOrbLivingState.SUCCESS -> 1.05f
        else -> breathe
    }

    // Bounded 30 fine neural nodes inside the sphere (delicate web like target)
    val nodeAngles = remember {
        List(30) { i ->
            val a = (i * 137.508f) * (PI / 180.0)
            val r = 0.18f + 0.72f * ((i % 7) / 6f)
            a.toFloat() to r
        }
    }

    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onLongPress = { onLongPress() }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { pos -> touchOffset = pos },
                    onDrag = { change, _ -> touchOffset = change.position },
                    onDragEnd = { touchOffset = null },
                    onDragCancel = { touchOffset = null }
                )
            }
    ) {
        val radius = min(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val core = radius * 0.78f * scale

        // 1. Wide soft nebula bloom behind the orb
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    cyanCore.copy(alpha = 0.42f + amplitude * 0.18f),
                    violetBody.copy(alpha = 0.30f),
                    Color.Transparent
                ),
                center = center,
                radius = radius * 1.18f
            ),
            radius = radius * 1.15f,
            center = center
        )

        // 2. Soft plasma outer aura (no harsh dark rim)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    cyanCore.copy(alpha = 0.90f),
                    electricBlue.copy(alpha = 0.88f),
                    violetBody.copy(alpha = 0.82f),
                    violetBody.copy(alpha = 0.28f),
                    Color.Transparent
                ),
                center = Offset(center.x - core * 0.18f, center.y - core * 0.22f),
                radius = core * 1.22f
            ),
            radius = core * 1.06f,
            center = center
        )

        // 3. Swirling plasma clouds inside sphere
        val swirl1 = Offset(
            center.x + core * 0.22f * cos(effectivePhase),
            center.y + core * 0.20f * sin(effectivePhase)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFFA855F7).copy(alpha = 0.48f), Color.Transparent),
                center = swirl1,
                radius = core * 0.76f
            ),
            radius = core * 0.76f,
            center = swirl1
        )
        val swirl2 = Offset(
            center.x - core * 0.24f * sin(effectivePhase * 0.8f),
            center.y + core * 0.22f * cos(effectivePhase * 0.8f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(cyanCore.copy(alpha = 0.40f), Color.Transparent),
                center = swirl2,
                radius = core * 0.65f
            ),
            radius = core * 0.65f,
            center = swirl2
        )

        // 4. Delicate 30-node neural web (fine hairline filaments + tiny twinkling nodes)
        val points = nodeAngles.mapIndexed { idx, (baseAngle, baseDist) ->
            val driftAngle = baseAngle + effectivePhase * (if (idx % 2 == 0) 0.18f else -0.14f)
            val rMod = baseDist * (0.92f + 0.08f * sin(effectivePhase + idx))
            var pt = Offset(
                center.x + core * 0.90f * rMod * cos(driftAngle),
                center.y + core * 0.90f * rMod * sin(driftAngle)
            )
            touchOffset?.let { finger ->
                val dx = finger.x - pt.x
                val dy = finger.y - pt.y
                val distSq = dx * dx + dy * dy
                if (distSq < core * core * 1.4f && distSq > 1f) {
                    pt = Offset(pt.x + dx * 0.18f, pt.y + dy * 0.18f)
                }
            }
            pt
        }

        val edgeAlpha = when (livingState) {
            NexaOrbLivingState.THINKING, NexaOrbLivingState.EXECUTING -> 0.34f
            NexaOrbLivingState.LISTENING, NexaOrbLivingState.SPEAKING -> 0.28f
            else -> 0.18f
        }
        for (i in points.indices) {
            val next = (i + 1) % points.size
            val cross = (i + 7) % points.size
            drawLine(
                color = Color.White.copy(alpha = edgeAlpha),
                start = points[i],
                end = points[next],
                strokeWidth = 0.9f
            )
            if (i % 2 == 0) {
                drawLine(
                    color = Color(0xFFBAE6FD).copy(alpha = edgeAlpha * 0.9f),
                    start = points[i],
                    end = points[cross],
                    strokeWidth = 0.7f
                )
            }
        }
        points.forEachIndexed { idx, pt ->
            val nodeR = if (idx % 4 == 0) 2.2f else 1.3f
            drawCircle(
                color = Color.White.copy(alpha = if (idx % 4 == 0) 0.85f else 0.55f),
                radius = nodeR,
                center = pt
            )
        }

        // 5. Bright top-left cyan-white core bloom (matches target screenshot glow)
        val spec = Offset(center.x - core * 0.32f, center.y - core * 0.34f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.95f),
                    Color(0xFF7DD3FC).copy(alpha = 0.65f),
                    Color.Transparent
                ),
                center = spec,
                radius = core * 0.46f
            ),
            radius = core * 0.46f,
            center = spec
        )

        // 6. Soft outer plasma rim wisps
        drawCircle(
            color = Color(0xFF93C5FD).copy(alpha = 0.45f),
            radius = core * 0.98f,
            center = center,
            style = Stroke(width = 1.6f)
        )
        drawCircle(
            color = Color(0xFFC084FC).copy(alpha = 0.35f),
            radius = core * 1.03f,
            center = center,
            style = Stroke(width = 1.2f)
        )

        if (livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING) {
            rotate(effectiveSpin, center) {
                drawArc(
                    color = Color.White.copy(alpha = 0.88f),
                    startAngle = 0f,
                    sweepAngle = 80f,
                    useCenter = false,
                    topLeft = Offset(center.x - core * 1.06f, center.y - core * 1.06f),
                    size = Size(core * 2.12f, core * 2.12f),
                    style = Stroke(width = 2.5f, cap = StrokeCap.Round)
                )
            }
        }
        if (livingState == NexaOrbLivingState.LISTENING) {
            drawCircle(
                color = cyanCore.copy(alpha = 0.28f + amplitude * 0.45f),
                radius = core * (1.08f + amplitude * 0.16f),
                center = center,
                style = Stroke(width = 1.4f)
            )
        }
        if (livingState == NexaOrbLivingState.SPEAKING) {
            val bars = 5
            val barWidth = radius * 0.022f
            val gap = radius * 0.095f
            val startX = center.x - gap * (bars - 1) / 2f
            for (i in 0 until bars) {
                val envelope = 0.45f + 0.55f * cos((i - 2) / 2f * 1.2f)
                val half = radius * 0.085f * (0.28f + amplitude * envelope)
                drawLine(
                    color = Color.White.copy(alpha = 0.90f),
                    start = Offset(startX + i * gap, center.y - half),
                    end = Offset(startX + i * gap, center.y + half),
                    strokeWidth = barWidth,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}
