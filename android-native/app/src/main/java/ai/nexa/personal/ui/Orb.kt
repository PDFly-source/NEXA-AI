package ai.nexa.personal.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import ai.nexa.personal.R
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
 * NEXA ONE v1.1.10 Living Core Orb:
 * Renders the 700x700 transparent plasma neural sphere asset (nexa_core_orb.webp)
 * with state-driven breathing/amplitude scaling, touch-reactive particles, and long-press radial menu.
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
            animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing), RepeatMode.Restart),
            label = "orbPhase"
        )
        val animBreathe by transition.animateFloat(
            initialValue = 1.00f,
            targetValue = 1.02f,
            animationSpec = infiniteRepeatable(tween(4000, easing = LinearEasing), RepeatMode.Reverse),
            label = "orbBreathe"
        )
        effectiveSpin = spin
        effectivePhase = phase
        breathe = animBreathe
    }

    var touchOffset by remember { mutableStateOf<Offset?>(null) }

    val scale = when {
        reducedMotion -> 1f
        livingState == NexaOrbLivingState.LISTENING -> 1f + amplitude * 0.08f
        livingState == NexaOrbLivingState.SPEAKING -> 1f + amplitude * 0.06f
        livingState == NexaOrbLivingState.SUCCESS -> 1.04f
        else -> breathe
    }

    Box(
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
            },
        contentAlignment = Alignment.Center
    ) {
        // Soft outer state glow behind the sphere
        Canvas(modifier = Modifier.fillMaxSize()) {
            val glowColor = when {
                muted -> NexaAmber
                livingState == NexaOrbLivingState.ERROR -> Color(0xFFFF5A79)
                livingState == NexaOrbLivingState.SUCCESS -> Color(0xFF2EF2B0)
                else -> Color(0xFF35D6FF)
            }
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(
                        glowColor.copy(alpha = 0.28f + amplitude * 0.16f),
                        Color(0xFF8B4DFF).copy(alpha = 0.18f),
                        Color.Transparent
                    )
                ),
                radius = size.minDimension * 0.62f
            )
        }

        // High-res 700x700 transparent WebP plasma neural sphere asset
        Image(
            painter = painterResource(id = R.drawable.nexa_core_orb),
            contentDescription = "NEXA Core Orb",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    alpha = if (livingState == NexaOrbLivingState.OFFLINE) 0.72f else 1f
                }
        )

        // Interactive overlay: touch-reactive particles + thinking/listening/error state rings
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = min(size.width, size.height) / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            touchOffset?.let { finger ->
                for (i in 0 until 8) {
                    val a = effectivePhase + i * (PI.toFloat() / 4f)
                    val px = finger.x + cos(a) * (10f + i * 2f)
                    val py = finger.y + sin(a) * (10f + i * 2f)
                    drawCircle(
                        color = Color(0xFF35D6FF).copy(alpha = 0.70f),
                        radius = 2.2f,
                        center = Offset(px, py)
                    )
                }
            }

            if (livingState == NexaOrbLivingState.ERROR) {
                drawCircle(
                    color = Color(0xFFFF5A79).copy(alpha = 0.65f),
                    radius = radius * 0.92f,
                    center = center,
                    style = Stroke(width = 2.2f)
                )
            }
            if (livingState == NexaOrbLivingState.THINKING || livingState == NexaOrbLivingState.EXECUTING) {
                rotate(effectiveSpin, center) {
                    drawArc(
                        color = Color(0xFF35D6FF).copy(alpha = 0.85f),
                        startAngle = 0f,
                        sweepAngle = 75f,
                        useCenter = false,
                        topLeft = Offset(center.x - radius * 0.94f, center.y - radius * 0.94f),
                        size = Size(radius * 1.88f, radius * 1.88f),
                        style = Stroke(width = 2.2f, cap = StrokeCap.Round)
                    )
                }
            }
            if (livingState == NexaOrbLivingState.LISTENING) {
                drawCircle(
                    color = Color(0xFF35D6FF).copy(alpha = 0.30f + amplitude * 0.45f),
                    radius = radius * (0.94f + amplitude * 0.10f),
                    center = center,
                    style = Stroke(width = 1.6f)
                )
            }
        }
    }
}
