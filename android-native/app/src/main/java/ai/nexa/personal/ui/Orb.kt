package ai.nexa.personal.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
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

private fun mixColor(from: Color, to: Color, fraction: Float): Color {
    val t = fraction.coerceIn(0f, 1f)
    return Color(
        red = from.red + (to.red - from.red) * t,
        green = from.green + (to.green - from.green) * t,
        blue = from.blue + (to.blue - from.blue) * t,
        alpha = from.alpha + (to.alpha - from.alpha) * t
    )
}

/**
 * NEXA's own orb: a lit plasma sphere, not a black disc.
 *
 * Four layers build the depth: a wide accent bloom, a sphere whose own gradient runs bright
 * magenta core to violet rim, two drifting plasma swirls and a small hard specular highlight.
 * The colour comes from the owner's picker, the scale from real audio amplitude.
 */
@Composable
fun NexaOrb(
    state: NexaState,
    amplitude: Float,
    accent: Color,
    muted: Boolean,
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {}
) {
    val transition = rememberInfiniteTransition(label = "orb")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Restart),
        label = "spin"
    )
    val swirl by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(5200, easing = LinearEasing), RepeatMode.Reverse),
        label = "swirl"
    )
    val breathe by transition.animateFloat(
        initialValue = 0.985f,
        targetValue = 1.015f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Reverse),
        label = "breathe"
    )

    val ringColor = if (muted) NexaAmber else if (state == NexaState.THINKING_OR_EXECUTING) NexaGreen else accent
    val active = state == NexaState.ACTIVE_LISTENING || state == NexaState.FOLLOWUP_4S
    val scale = when {
        active -> 1f + amplitude * 0.10f
        state == NexaState.SPEAKING_WITH_BARGE_IN -> 1f + amplitude * 0.06f
        else -> breathe
    }

    Canvas(modifier = modifier.clickable(onClick = onTap)) {
        val radius = min(size.width, size.height) / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val core = radius * 0.70f * scale

        // 1. Wide bloom spilling past the sphere.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    accent.copy(alpha = 0.42f + amplitude * 0.22f),
                    accent.copy(alpha = 0.16f),
                    Color.Transparent
                ),
                center = center,
                radius = radius * 1.05f
            ),
            radius = radius,
            center = center
        )

        // 2. The sphere: bright core, violet body, deep rim.
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.92f),
                    mixColor(accent, Color.White, 0.18f),
                    accent,
                    mixColor(accent, Color.Black, 0.34f),
                    mixColor(accent, Color.Black, 0.68f)
                ),
                center = Offset(center.x - core * 0.18f, center.y - core * 0.22f),
                radius = core * 1.25f
            ),
            radius = core,
            center = center
        )

        // 3. Two drifting plasma swirls so the surface is never flat.
        val swirlCenter = Offset(
            center.x + core * (0.22f - swirl * 0.30f),
            center.y + core * (0.18f - swirl * 0.26f)
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mixColor(accent, Color.White, 0.58f).copy(alpha = 0.62f), Color.Transparent),
                center = swirlCenter,
                radius = core * 0.72f
            ),
            radius = core * 0.72f,
            center = swirlCenter
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(mixColor(accent, Color.White, 0.30f).copy(alpha = 0.34f), Color.Transparent),
                center = Offset(center.x + core * 0.30f, center.y + core * 0.34f),
                radius = core * 0.60f
            ),
            radius = core * 0.60f,
            center = Offset(center.x + core * 0.30f, center.y + core * 0.34f)
        )

        // 4. Specular highlight, top-left and small, so it reads as a lit sphere.
        val spec = Offset(center.x - core * 0.34f, center.y - core * 0.40f)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color.White.copy(alpha = 0.85f), Color.White.copy(alpha = 0.10f), Color.Transparent),
                center = spec,
                radius = core * 0.34f
            ),
            radius = core * 0.34f,
            center = spec
        )

        // 5. Rim light, live ring, thinking arc, listening halo, speaking bars.
        drawCircle(
            color = Color.White.copy(alpha = 0.18f),
            radius = core,
            center = center,
            style = Stroke(width = radius * 0.010f)
        )
        drawCircle(
            color = ringColor.copy(alpha = 0.75f),
            radius = core * 1.02f,
            center = center,
            style = Stroke(width = radius * 0.014f)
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
                    style = Stroke(width = radius * 0.030f)
                )
            }
        }
        if (active) {
            drawCircle(
                color = ringColor.copy(alpha = 0.22f + amplitude * 0.5f),
                radius = core * (1.08f + amplitude * 0.18f),
                center = center,
                style = Stroke(width = radius * 0.010f)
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
                    color = Color.White.copy(alpha = 0.92f),
                    start = Offset(startX + i * gap, center.y - half),
                    end = Offset(startX + i * gap, center.y + half),
                    strokeWidth = barWidth,
                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                )
            }
        }
    }
}
