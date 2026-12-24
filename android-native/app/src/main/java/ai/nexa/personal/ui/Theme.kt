package ai.nexa.personal.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val NexaBackground = Color(0xFF07070D)
val NexaSurface = Color(0xFF0C0C14)
val NexaSurfaceHigh = Color(0xFF16161F)
val NexaText = Color(0xFFF8FAFC)
val NexaMuted = Color(0xFFA1A1AA)
val NexaGreen = Color(0xFF10B981)
val NexaRed = Color(0xFFEF4444)
val NexaAmber = Color(0xFFF59E0B)

/** Current orb colour shared by every native overlay and glass surface. */
val LocalNexaAccent = compositionLocalOf { Color(0xFF22D3EE) }

private val scheme = darkColorScheme(
    primary = Color(0xFF22D3EE),
    onPrimary = Color(0xFF07070D),
    secondary = Color(0xFF8B5CF6),
    background = NexaBackground,
    onBackground = NexaText,
    surface = NexaSurface,
    onSurface = NexaText,
    surfaceVariant = NexaSurfaceHigh,
    onSurfaceVariant = NexaMuted,
    error = NexaRed
)

private val typography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun NexaTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = scheme,
        typography = typography,
        content = content
    )
}
