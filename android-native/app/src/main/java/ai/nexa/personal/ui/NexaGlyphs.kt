package ai.nexa.personal.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The bar and sheet icons, drawn with Canvas instead of an icon font.
 *
 * Compose material icons are a separate artifact this app does not depend on, and a missing
 * icon set is a build break. Ten vector primitives are cheaper than that dependency.
 */
enum class NexaGlyphKind { MENU, KEYBOARD, DOTS, PROFILE, CLOSE, MIC, MIC_OFF, CALL, CAMERA, SEND }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NexaGlassButton(
    kind: NexaGlyphKind,
    tint: Color,
    size: Dp = 40.dp,
    badge: Color? = null,
    contentDescription: String? = null,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
) {
    val accent = LocalNexaAccent.current
    val secondary = LocalNexaTheme.current.secondaryColor
    val haptic = LocalHapticFeedback.current
    Box(
        modifier = Modifier
            .size(size)
            .semantics {
                if (!contentDescription.isNullOrBlank()) {
                    this.contentDescription = contentDescription
                }
            }
            .nexaLiquidGlass(accent = accent, secondary = secondary, radius = size / 2f)
            .combinedClickable(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
                onLongClick = onLongClick?.let { cb ->
                    {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        cb()
                    }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        NexaGlyph(kind = kind, tint = tint, size = size * 0.46f)
        if (badge != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(badge)
            )
        }
    }
}

@Composable
fun NexaGlyph(kind: NexaGlyphKind, tint: Color, size: Dp = 20.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = w * 0.09f
        when (kind) {
            NexaGlyphKind.MENU -> {
                for (i in 0..2) {
                    val y = h * (0.28f + i * 0.22f)
                    drawLine(tint, Offset(w * 0.18f, y), Offset(w * 0.82f, y), stroke, StrokeCap.Round)
                }
            }
            NexaGlyphKind.KEYBOARD -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.10f, h * 0.30f),
                    size = Size(w * 0.80f, h * 0.40f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.10f),
                    style = Stroke(stroke)
                )
                for (i in 0..2) {
                    drawCircle(tint, w * 0.045f, Offset(w * (0.30f + i * 0.20f), h * 0.44f))
                }
                drawLine(tint, Offset(w * 0.30f, h * 0.60f), Offset(w * 0.70f, h * 0.60f), stroke, StrokeCap.Round)
            }
            NexaGlyphKind.DOTS -> {
                for (i in 0..2) {
                    drawCircle(tint, w * 0.075f, Offset(w * 0.5f, h * (0.28f + i * 0.22f)))
                }
            }
            NexaGlyphKind.PROFILE -> {
                drawCircle(tint, w * 0.17f, Offset(w * 0.5f, h * 0.36f), style = Stroke(stroke))
                drawArc(
                    color = tint,
                    startAngle = 200f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.50f),
                    size = Size(w * 0.64f, h * 0.52f),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
            NexaGlyphKind.CLOSE -> {
                drawLine(tint, Offset(w * 0.25f, h * 0.25f), Offset(w * 0.75f, h * 0.75f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.75f, h * 0.25f), Offset(w * 0.25f, h * 0.75f), stroke, StrokeCap.Round)
            }
            NexaGlyphKind.MIC -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.36f, h * 0.16f),
                    size = Size(w * 0.28f, h * 0.44f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.14f)
                )
                drawArc(
                    color = tint,
                    startAngle = 0f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.24f, h * 0.40f),
                    size = Size(w * 0.52f, h * 0.34f),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
                drawLine(tint, Offset(w * 0.5f, h * 0.74f), Offset(w * 0.5f, h * 0.88f), stroke, StrokeCap.Round)
            }
            NexaGlyphKind.MIC_OFF -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.36f, h * 0.16f),
                    size = Size(w * 0.28f, h * 0.44f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.14f),
                    style = Stroke(stroke)
                )
                drawLine(tint, Offset(w * 0.20f, h * 0.80f), Offset(w * 0.80f, h * 0.20f), stroke, StrokeCap.Round)
            }
            NexaGlyphKind.CALL -> {
                drawArc(
                    color = tint,
                    startAngle = 130f,
                    sweepAngle = 100f,
                    useCenter = false,
                    topLeft = Offset(w * 0.12f, h * 0.20f),
                    size = Size(w * 0.76f, h * 0.76f),
                    style = Stroke(w * 0.20f, cap = StrokeCap.Round)
                )
            }
            NexaGlyphKind.CAMERA -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.32f),
                    size = Size(w * 0.72f, h * 0.42f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.10f),
                    style = Stroke(stroke)
                )
                drawCircle(tint, w * 0.13f, Offset(w * 0.5f, h * 0.53f), style = Stroke(stroke))
            }
            NexaGlyphKind.SEND -> {
                drawLine(tint, Offset(w * 0.20f, h * 0.78f), Offset(w * 0.82f, h * 0.50f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.20f, h * 0.22f), Offset(w * 0.82f, h * 0.50f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.20f, h * 0.22f), Offset(w * 0.20f, h * 0.78f), stroke, StrokeCap.Round)
            }
        }
    }
}
