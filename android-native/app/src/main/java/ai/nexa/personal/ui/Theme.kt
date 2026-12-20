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

val NexaBackground = Color(0xFF04040A)
val NexaSurface = Color(0xFF0C0C14)
val NexaSurfaceHigh = Color(0xFF16161F)
val NexaText = Color(0xFFF4F4F8)
val NexaMuted = Color(0xFF9CA3AF)
val NexaGreen = Color(0xFF10B981)
val NexaRed = Color(0xFFEF4444)
val NexaAmber = Color(0xFFF59E0B)

/** Current orb colour shared by every native overlay and glass surface. */
val LocalNexaAccent = compositionLocalOf { Color(0xFFA855F7) }

private val scheme = darkColorScheme(
    primary = Color(0xFFA855F7),
    onPrimary = Color.White,
    secondary = Color(0xFF22D3EE),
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
