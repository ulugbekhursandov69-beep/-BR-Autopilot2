package com.brautopilot.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// SALAM_BRAT GAMES — BR AUTOPILOT ULTIMATE Obsidian Palette
val BgPrimary = Color(0xFF070B14)
val BgSurface = Color(0xFF0F172A)
val BgSurfaceAlt = Color(0xFF162033)
val BorderSubtle = Color(0xFF24324A)

val AccentEmerald = Color(0xFF10B981)
val AccentGreen = AccentEmerald
val AccentCyan = Color(0xFF06B6D4)
val AccentBlue = AccentCyan
val AccentGold = Color(0xFFF59E0B)
val WarningAmber = AccentGold
val DangerRed = Color(0xFFEF4444)

val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val TextMuted = Color(0xFF64748B)

private val DarkPalette = darkColorScheme(
    primary = AccentEmerald,
    onPrimary = Color(0xFF022C22),
    secondary = AccentCyan,
    onSecondary = Color(0xFF083344),
    tertiary = AccentGold,
    onTertiary = Color(0xFF451A03),
    error = DangerRed,
    onError = Color.White,
    background = BgPrimary,
    onBackground = TextPrimary,
    surface = BgSurface,
    onSurface = TextPrimary,
    surfaceVariant = BgSurfaceAlt,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle
)

private val AppTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 22.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 0.6.sp,
        color = TextPrimary
    ),
    titleMedium = TextStyle(
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.2.sp,
        color = TextPrimary
    ),
    titleSmall = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextPrimary
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = TextPrimary
    ),
    bodySmall = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        color = TextSecondary
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.3.sp
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun BRAutopilotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkPalette,
        typography = AppTypography,
        content = content
    )
}
