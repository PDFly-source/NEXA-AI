package ai.nexa.personal.ui

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Authoritative 23-theme specification from NEXA_Colour_Appearance.md.
 * Default theme: Cosmic Cyan & Violet (#22D3EE / #8B5CF6).
 */
data class NexaColorTheme(
    val id: String,
    val name: String,
    val primaryHex: Long,
    val secondaryHex: Long
) {
    val primaryColor: Color get() = Color(primaryHex)
    val secondaryColor: Color get() = Color(secondaryHex)
}

object NexaColorThemes {
    const val AUTO_CYCLE_INTERVAL_MS = 8_000L

    val all: List<NexaColorTheme> = listOf(
        NexaColorTheme("cosmic", "Cosmic Cyan & Violet", 0xFF22D3EEL, 0xFF8B5CF6L),
        NexaColorTheme("cyber_neon", "Cyber Neon", 0xFF06B6D4L, 0xFF3B82F6L),
        NexaColorTheme("ultra_violet", "Ultra Violet", 0xFFA855F7L, 0xFF6366F1L),
        NexaColorTheme("crimson_fire", "Crimson Fire", 0xFFEF4444L, 0xFFF97316L),
        NexaColorTheme("emerald_pulse", "Emerald Pulse", 0xFF10B981L, 0xFF06B6D4L),
        NexaColorTheme("sunset_gold", "Sunset Gold", 0xFFF59E0BL, 0xFFEF4444L),
        NexaColorTheme("stealth_ice", "Stealth Ice", 0xFFCBD5E1L, 0xFF64748BL),
        NexaColorTheme("royal_sapphire", "Royal Sapphire", 0xFF2563EBL, 0xFF7C3AEDL),
        NexaColorTheme("midnight_indigo", "Midnight Indigo", 0xFF6366F1L, 0xFF1E3A8AL),
        NexaColorTheme("aurora_teal", "Aurora Teal", 0xFF14B8A6L, 0xFF84CC16L),
        NexaColorTheme("rose_quartz", "Rose Quartz", 0xFFF472B6L, 0xFFFDA4AFL),
        NexaColorTheme("magenta_nova", "Magenta Nova", 0xFFD946EFL, 0xFFEC4899L),
        NexaColorTheme("solar_flare", "Solar Flare", 0xFFF97316L, 0xFFFACC15L),
        NexaColorTheme("lime_volt", "Lime Volt", 0xFF84CC16L, 0xFF22C55EL),
        NexaColorTheme("arctic_sky", "Arctic Sky", 0xFF38BDF8L, 0xFFA5F3FCL),
        NexaColorTheme("ruby_velvet", "Ruby Velvet", 0xFFE11D48L, 0xFF881337L),
        NexaColorTheme("coral_blush", "Coral Blush", 0xFFFB7185L, 0xFFFDBA74L),
        NexaColorTheme("lavender_mist", "Lavender Mist", 0xFFC4B5FDL, 0xFFF0ABFCL),
        NexaColorTheme("mint_frost", "Mint Frost", 0xFF6EE7B7L, 0xFF99F6E4L),
        NexaColorTheme("champagne_luxe", "Champagne Luxe", 0xFFE7C88FL, 0xFFB8935AL),
        NexaColorTheme("copper_ember", "Copper Ember", 0xFFC2703DL, 0xFF7C2D12L),
        NexaColorTheme("platinum_white", "Platinum White", 0xFFF8FAFCL, 0xFF94A3B8L),
        NexaColorTheme("electric_blue", "Electric Blue", 0xFF3B82F6L, 0xFF22D3EEL)
    )

    val default: NexaColorTheme = all.first()

    fun byId(id: String?): NexaColorTheme =
        all.firstOrNull { it.id == id } ?: default

    fun nextAfter(id: String?): NexaColorTheme {
        val index = all.indexOfFirst { it.id == id }
        val nextIndex = if (index < 0) 0 else (index + 1) % all.size
        return all[nextIndex]
    }
}

val LocalNexaTheme = compositionLocalOf { NexaColorThemes.default }

object NexaGlassTokens {
    val ScreenBg = Color(0xFF07070D)
    val PrimaryText = Color(0xFFF8FAFC)
    val SecondaryText = Color(0xFFA1A1AA)
    val BorderWhite = Color.White.copy(alpha = 0.16f)
    val PanelRadius = 28.dp
    val RowRadius = 18.dp
}

/** Contrast-safe foreground colour when drawing text or icons on top of an accent fill. */
fun nexaOnAccentColor(accent: Color): Color =
    if (accent.luminance() > 0.52f) NexaGlassTokens.ScreenBg else NexaGlassTokens.PrimaryText

fun isLowEndBlurDevice(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    return am?.isLowRamDevice == true
}

fun Modifier.nexaGlassPanel(
    accent: Color,
    secondary: Color = accent,
    radius: Dp = NexaGlassTokens.PanelRadius
): Modifier = this
    .clip(RoundedCornerShape(radius))
    .background(
        Brush.linearGradient(
            listOf(
                accent.copy(alpha = 0.12f),
                secondary.copy(alpha = 0.08f),
                Color.White.copy(alpha = 0.06f)
            )
        )
    )
    .background(Color(0xD80A0A12))
    .border(1.dp, NexaGlassTokens.BorderWhite, RoundedCornerShape(radius))

fun Modifier.nexaGlassRow(
    accent: Color,
    selected: Boolean = false,
    radius: Dp = NexaGlassTokens.RowRadius
): Modifier = this
    .clip(RoundedCornerShape(radius))
    .background(
        if (selected) {
            Brush.linearGradient(listOf(accent.copy(alpha = 0.22f), Color.White.copy(alpha = 0.06f)))
        } else {
            Brush.linearGradient(listOf(accent.copy(alpha = 0.10f), Color.White.copy(alpha = 0.05f)))
        }
    )
    .border(
        1.dp,
        if (selected) accent.copy(alpha = 0.50f) else NexaGlassTokens.BorderWhite,
        RoundedCornerShape(radius)
    )

@Composable
fun NexaBackdropGlow(
    primary: Color,
    secondary: Color,
    lowEndDevice: Boolean,
    modifier: Modifier = Modifier
) {
    val blurModifier = if (lowEndDevice) Modifier else Modifier.blur(24.dp)
    Box(modifier = modifier.fillMaxSize().background(NexaGlassTokens.ScreenBg)) {
        Box(
            Modifier
                .offset(x = (-90).dp, y = (-100).dp)
                .size(340.dp)
                .clip(CircleShape)
                .then(blurModifier)
                .background(
                    Brush.radialGradient(
                        listOf(primary.copy(alpha = 0.25f), primary.copy(alpha = 0.08f), Color.Transparent)
                    )
                )
        )
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 100.dp, y = 90.dp)
                .size(320.dp)
                .clip(CircleShape)
                .then(blurModifier)
                .background(
                    Brush.radialGradient(
                        listOf(secondary.copy(alpha = 0.25f), secondary.copy(alpha = 0.07f), Color.Transparent)
                    )
                )
        )
    }
}

/**
 * Reusable Liquid Glass modifier for compact floating controls, pills, dialogs, and buttons:
 * translucent theme-tinted fill, edge-refraction gradient border, top inner specular highlight,
 * soft colored shadow, and graceful fallback when RenderEffect blur is unavailable.
 */
fun Modifier.nexaLiquidGlass(
    accent: Color,
    secondary: Color = accent,
    radius: Dp = 20.dp,
    selected: Boolean = false,
    elevated: Boolean = true
): Modifier {
    val shape = RoundedCornerShape(radius)
    val shadowed = if (elevated) {
        this.then(
            androidx.compose.ui.draw.shadow(
                elevation = if (selected) 12.dp else 7.dp,
                shape = shape,
                ambientColor = accent.copy(alpha = 0.45f),
                spotColor = secondary.copy(alpha = 0.45f)
            )
        )
    } else {
        this
    }
    return shadowed
        .clip(shape)
        .background(
            Brush.linearGradient(
                listOf(
                    accent.copy(alpha = if (selected) 0.28f else 0.16f),
                    secondary.copy(alpha = if (selected) 0.20f else 0.10f),
                    Color(0xD40A0E1C)
                )
            )
        )
        .border(
            width = if (selected) 1.3.dp else 1.0.dp,
            brush = Brush.linearGradient(
                listOf(
                    Color.White.copy(alpha = if (selected) 0.62f else 0.44f),
                    accent.copy(alpha = if (selected) 0.68f else 0.36f),
                    secondary.copy(alpha = if (selected) 0.48f else 0.24f),
                    Color.White.copy(alpha = 0.14f)
                )
            ),
            shape = shape
        )
        .then(
            androidx.compose.ui.draw.drawWithContent {
                drawContent()
                val strokePx = 1.2.dp.toPx()
                val inset = radius.toPx().coerceAtMost(size.width * 0.25f)
                drawLine(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = if (selected) 0.45f else 0.28f), Color.Transparent)
                    ),
                    start = androidx.compose.ui.geometry.Offset(inset, strokePx),
                    end = androidx.compose.ui.geometry.Offset(size.width - inset, strokePx),
                    strokeWidth = strokePx
                )
            }
        )
}

@Composable
fun Modifier.nexaLiquidPress(
    pressed: Boolean,
    reducedMotion: Boolean = false
): Modifier {
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.96f else 1f,
        animationSpec = androidx.compose.animation.core.tween(110),
        label = "liquidPress"
    )
    return this.then(
        androidx.compose.ui.graphics.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    )
}


