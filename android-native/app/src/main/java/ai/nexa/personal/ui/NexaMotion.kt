package ai.nexa.personal.ui

import android.content.Context
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.nexa.personal.core.NexaPrefs
import kotlinx.coroutines.delay

@Immutable
data class NexaMotionPolicy(
    val reducedMotion: Boolean,
    val batterySaver: Boolean
) {
    val disableMotion: Boolean get() = reducedMotion
    val normalDurationMs: Int get() = when {
        reducedMotion -> 0
        batterySaver -> 160
        else -> 300
    }
    val modalDurationMs: Int get() = when {
        reducedMotion -> 0
        batterySaver -> 180
        else -> 340
    }
}

@Composable
fun rememberNexaMotionPolicy(): NexaMotionPolicy {
    val context = LocalContext.current
    return remember(context, NexaPrefs.reducedMotionEnabled) {
        readMotionPolicy(context)
    }
}

fun readMotionPolicy(context: Context): NexaMotionPolicy {
    val sysReduced = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val batterySaver = pm?.isPowerSaveMode == true
    return NexaMotionPolicy(
        reducedMotion = NexaPrefs.reducedMotionEnabled || sysReduced,
        batterySaver = batterySaver
    )
}

object NexaMotionTransitions {
    fun orbToChatEnter(policy: NexaMotionPolicy): EnterTransition {
        val ms = policy.normalDurationMs
        if (ms == 0) return fadeIn(tween(0))
        return fadeIn(tween(ms, easing = FastOutSlowInEasing)) +
            scaleIn(tween(ms, easing = FastOutSlowInEasing), initialScale = 0.94f)
    }

    fun orbToChatExit(policy: NexaMotionPolicy): ExitTransition {
        val ms = policy.normalDurationMs
        if (ms == 0) return fadeOut(tween(0))
        return fadeOut(tween(ms, easing = FastOutSlowInEasing)) +
            scaleOut(tween(ms, easing = FastOutSlowInEasing), targetScale = 0.94f)
    }

    fun missionSheetEnter(policy: NexaMotionPolicy): EnterTransition {
        val ms = policy.modalDurationMs
        if (ms == 0) return fadeIn(tween(0))
        return fadeIn(tween(ms)) + slideInVertically(
            animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
            initialOffsetY = { it / 5 }
        )
    }

    fun missionSheetExit(policy: NexaMotionPolicy): ExitTransition {
        val ms = policy.normalDurationMs
        if (ms == 0) return fadeOut(tween(0))
        return fadeOut(tween(ms)) + slideOutVertically(tween(ms)) { it / 5 }
    }

    fun drillInEnter(policy: NexaMotionPolicy): EnterTransition {
        val ms = policy.normalDurationMs
        if (ms == 0) return fadeIn(tween(0))
        return fadeIn(tween(ms)) + slideInHorizontally(tween(ms, easing = FastOutSlowInEasing)) { it / 6 }
    }

    fun drillInExit(policy: NexaMotionPolicy): ExitTransition {
        val ms = policy.normalDurationMs
        if (ms == 0) return fadeOut(tween(0))
        return fadeOut(tween(ms)) + slideOutHorizontally(tween(ms, easing = FastOutSlowInEasing)) { it / 6 }
    }

    fun cameraFadeEnter(policy: NexaMotionPolicy): EnterTransition {
        val ms = policy.normalDurationMs.coerceAtMost(280)
        return fadeIn(tween(ms, easing = FastOutSlowInEasing))
    }

    fun cameraFadeExit(policy: NexaMotionPolicy): ExitTransition {
        val ms = policy.normalDurationMs.coerceAtMost(260)
        return fadeOut(tween(ms, easing = FastOutSlowInEasing))
    }

    fun cardExpandEnter(policy: NexaMotionPolicy): EnterTransition {
        val ms = policy.normalDurationMs
        if (ms == 0) return fadeIn(tween(0))
        return fadeIn(tween(ms)) + expandVertically(tween(ms, easing = FastOutSlowInEasing))
    }

    fun cardExpandExit(policy: NexaMotionPolicy): ExitTransition {
        val ms = policy.normalDurationMs
        if (ms == 0) return fadeOut(tween(0))
        return fadeOut(tween(ms)) + shrinkVertically(tween(ms, easing = FastOutSlowInEasing))
    }
}

/**
 * Press micro-interaction: subtle scale + glow + haptic feedback.
 */
fun Modifier.nexaInteractivePress(
    accent: Color,
    enabled: Boolean = true,
    pressedScale: Float = 0.95f,
    hapticOnTap: Boolean = true,
    onClick: () -> Unit
): Modifier = composed {
    val policy = rememberNexaMotionPolicy()
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !policy.disableMotion) pressedScale else 1f,
        animationSpec = tween(if (policy.disableMotion) 0 else 110),
        label = "nexaPressScale"
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .then(
            if (pressed && enabled && !policy.disableMotion) {
                Modifier.shadow(10.dp, RoundedCornerShape(16.dp), ambientColor = accent, spotColor = accent)
            } else {
                Modifier
            }
        )
        .clickable(
            enabled = enabled,
            interactionSource = interactionSource,
            indication = null
        ) {
            if (hapticOnTap) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
            onClick()
        }
}

/**
 * Liquid slide toggle respecting Appearance colour & Reduce Motion.
 */
@Composable
fun NexaLiquidToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    accent: Color = LocalNexaAccent.current,
    secondaryAccent: Color = LocalNexaTheme.current.secondaryColor,
    contentDescriptionLabel: String = "Toggle",
    modifier: Modifier = Modifier
) {
    val policy = rememberNexaMotionPolicy()
    val haptic = LocalHapticFeedback.current
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 22.dp else 2.dp,
        animationSpec = if (policy.disableMotion) tween(0) else spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
        label = "liquidToggleOffset"
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) accent.copy(alpha = 0.38f) else Color.White.copy(alpha = 0.10f),
        animationSpec = tween(if (policy.disableMotion) 0 else 220),
        label = "liquidToggleTrack"
    )
    Box(
        modifier = modifier
            .width(48.dp)
            .height(28.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(
                1.dp,
                if (checked) accent.copy(alpha = 0.75f) else Color.White.copy(alpha = 0.22f),
                CircleShape
            )
            .semantics {
                contentDescription = contentDescriptionLabel
                stateDescription = if (checked) "On" else "Off"
            }
            .clickable(role = Role.Switch) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .clip(CircleShape)
                .background(
                    if (checked) Brush.linearGradient(listOf(Color.White.copy(alpha = 0.92f), accent, secondaryAccent))
                    else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.72f), Color.White.copy(alpha = 0.45f)))
                )
                .border(0.8.dp, Color.White.copy(alpha = 0.65f), CircleShape)
        )
    }
}

/**
 * Staggered entrance wrapper for list items; respects Reduce Motion & Battery Saver.
 */
@Composable
fun NexaStaggeredItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val policy = rememberNexaMotionPolicy()
    var visible by remember(index) { mutableStateOf(policy.disableMotion || policy.batterySaver) }
    LaunchedEffect(index, policy.disableMotion) {
        if (!policy.disableMotion && !policy.batterySaver) {
            delay((index.coerceAtMost(8) * 28L))
            visible = true
        } else {
            visible = true
        }
    }
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(if (policy.disableMotion) 0 else 240, easing = FastOutSlowInEasing),
        label = "staggerAlpha"
    )
    val offsetY by animateFloatAsState(
        targetValue = if (visible) 0f else 14f,
        animationSpec = tween(if (policy.disableMotion) 0 else 240, easing = FastOutSlowInEasing),
        label = "staggerOffset"
    )
    Box(
        modifier = modifier.graphicsLayer {
            this.alpha = alpha
            translationY = offsetY
        }
    ) {
        content()
    }
}

/**
 * Restrained horizontal shake for error feedback.
 */
@Composable
fun NexaErrorShakeContainer(
    errorKey: Any?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val policy = rememberNexaMotionPolicy()
    val shakeX = remember { Animatable(0f) }
    LaunchedEffect(errorKey) {
        if (errorKey != null && !policy.disableMotion) {
            val offsets = listOf(-8f, 8f, -5f, 5f, -2f, 0f)
            offsets.forEach { target ->
                shakeX.animateTo(target, tween(42))
            }
        }
    }
    Box(modifier = modifier.graphicsLayer { translationX = shakeX.value }) {
        content()
    }
}
