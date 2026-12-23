package com.brautopilot.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val BgPrimary = Color(0xFF0B1120)
val BgSurface = Color(0xFF111827)
val BgSurfaceAlt = Color(0xFF1E293B)
val AccentGreen = Color(0xFF22C55E)
val AccentBlue = Color(0xFF38BDF8)
val WarningAmber = Color(0xFFF59E0B)
val DangerRed = Color(0xFFEF4444)
val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)

private val DarkPalette = darkColorScheme(
    primary = AccentGreen,
    onPrimary = Color(0xFF052E16),
    secondary = AccentBlue,
    onSecondary = Color(0xFF082F49),
    error = DangerRed,
    onError = Color.White,
    background = BgPrimary,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgSurfaceAlt,
    onSurfaceVariant = TextSecondary
)

@Composable
fun BRAutopilotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        content = content
    )
}
