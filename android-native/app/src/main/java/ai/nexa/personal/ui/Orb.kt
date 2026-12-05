package ai.nexa.personal.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import ai.nexa.personal.core.NexaState
import kotlin.math.min

/**
 * NEXA's own orb: the one deliberate difference from Rox.
 *
 * The colour comes from the owner's picker, the ring and the inner glow follow the real state,
 * and the scale is driven by real audio amplitude, not a decorative timer.
 */
@Composable
fun NexaOrb(
    state: NexaState,
    amplitude: Float,
    accent: Color,
    muted: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "orb")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "spin"
    )
    val breathe by transition.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.015f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Reverse),
        label = "breathe"
    )

    val ringColor = when {
        muted -> NexaAmber
        state == NexaState.SPEAKING_WITH_BARGE_IN -> accent
        state == NexaState.THINKING_OR_EXECUTING -> NexaGreen
        state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S -> accent
        else -> Color(0xFF6366F1)
    }
    val active = state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S
    val scale = when {
        active -> 1f + amplitude * 0.10f
        state == NexaState.SPEAKING_WITH_BARGE_IN -> 1f + amplitude * 0.06f
        else -> breathe
    }

    Canvas(modifier = modifier) {
        val radius = min(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val core = radius * 0.72f * scale

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    accent.copy(alpha = 0.32f + amplitude * 0.25f),
                    accent.copy(alpha = 0.10f),
                    Color.Transparent
                ),
                center = center,
                radius = radius
            ),
            radius = radius,
            center = center
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF2B2B3D),
                    Color(0xFF12121C),
                    Color(0xFF07070D)
                ),
                center = Offset(center.x - core * 0.3f, center.y - core * 0.35f),
                radius = core * 1.7f
            ),
            radius = core,
            center = center
        )

        // Listening: a live ring that grows with the voice. Thinking: a rotating arc.
        drawCircle(
            color = ringColor.copy(alpha = 0.85f),
            radius = core,
            center = center,
            style = Stroke(width = radius * 0.016f)
        )
        if (state == NexaState.THINKING_OR_EXECUTING) {
            rotate(spin, center) {
                drawArc(
                    color = ringColor,
                    startAngle = 0f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(center.x - core, center.y - core),
                    size = Size(core * 2, core * 2),
                    style = Stroke(width = radius * 0.028f)
                )
            }
        }
        if (active) {
            drawCircle(
                color = ringColor.copy(alpha = 0.25f + amplitude * 0.5f),
                radius = core * (1.06f + amplitude * 0.18f),
                center = center,
                style = Stroke(width = radius * 0.01f)
            )
        }
        if (state == NexaState.SPEAKING_WITH_BARGE_IN) {
            val bars = 5
            val barWidth = radius * 0.026f
            val gap = radius * 0.11f
            val startX = center.x - gap * (bars - 1) / 2f
            for (i in 0 until bars) {
                val envelope = 0.45f + 0.55f * kotlin.math.cos((i - 2) / 2f * 1.2f)
                val half = radius * 0.10f * (0.25f + amplitude * envelope)
                drawLine(
                    color = Color.White.copy(alpha = 0.9f),
                    start = Offset(startX + i * gap, center.y - half),
                    end = Offset(startX + i * gap, center.y + half),
                    strokeWidth = barWidth,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
            }
        }
    }
}
