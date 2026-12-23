package com.brautopilot.app.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.brautopilot.app.ui.theme.AccentCyan
import com.brautopilot.app.ui.theme.AccentEmerald
import com.brautopilot.app.ui.theme.BgPrimary
import com.brautopilot.app.ui.theme.TextMuted
import com.brautopilot.app.ui.theme.TextPrimary
import com.brautopilot.app.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(onFinished: () -> Unit) {
    var started by remember { mutableStateOf(false) }
    val alpha by animateFloatAsState(
        targetValue = if (started) 1f else 0f,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "splashAlpha"
    )
    val scale by animateFloatAsState(
        targetValue = if (started) 1f else 0.84f,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "splashScale"
    )
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0.7f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glowPulse"
    )

    LaunchedEffect(Unit) {
        started = true
        delay(1600L)
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF05080F), BgPrimary, Color(0xFF091426))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .alpha(alpha)
                .scale(scale)
        ) {
            BrandLogoCanvas(
                modifier = Modifier.size(120.dp),
                glowAlpha = pulse
            )
            Spacer(modifier = Modifier.height(22.dp))
            Text(
                text = "SALAM_BRAT GAMES",
                color = AccentCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 3.sp
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "BR AUTOPILOT",
                color = TextPrimary,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.5.sp
            )
            Text(
                text = "ULTIMATE  •  v2.0.0",
                color = AccentEmerald,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.5.sp
            )
            Spacer(modifier = Modifier.height(42.dp))
            Text(
                text = "Created by Улугбек Хурсандов",
                color = TextSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "© 2026 SALAM_BRAT GAMES",
                color = TextMuted,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun BrandLogoCanvas(modifier: Modifier = Modifier, glowAlpha: Float = 0.85f) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f

        // Outer ambient glow ring
        drawCircle(
            color = AccentEmerald.copy(alpha = 0.14f * glowAlpha),
            radius = minOf(w, h) * 0.48f,
            center = Offset(cx, cy)
        )

        // Hexagonal shield
        val r = minOf(w, h) * 0.40f
        val hex = Path().apply {
            moveTo(cx, cy - r)
            lineTo(cx + r * 0.87f, cy - r * 0.5f)
            lineTo(cx + r * 0.87f, cy + r * 0.5f)
            lineTo(cx, cy + r)
            lineTo(cx - r * 0.87f, cy + r * 0.5f)
            lineTo(cx - r * 0.87f, cy - r * 0.5f)
            close()
        }
        drawPath(path = hex, color = Color(0xFF0F172A))
        drawPath(path = hex, color = AccentEmerald, style = Stroke(width = w * 0.032f))

        // Inner radar arc
        drawCircle(
            color = AccentCyan.copy(alpha = 0.7f * glowAlpha),
            radius = r * 0.62f,
            center = Offset(cx, cy),
            style = Stroke(width = w * 0.018f, cap = StrokeCap.Round)
        )

        // Center autopilot chevron
        val chevron = Path().apply {
            moveTo(cx, cy - r * 0.50f)
            lineTo(cx + r * 0.40f, cy + r * 0.30f)
            lineTo(cx, cy + r * 0.08f)
            lineTo(cx - r * 0.40f, cy + r * 0.30f)
            close()
        }
        drawPath(path = chevron, color = AccentEmerald)

        // Inner highlight chevron
        val inner = Path().apply {
            moveTo(cx, cy - r * 0.22f)
            lineTo(cx + r * 0.16f, cy + r * 0.06f)
            lineTo(cx, cy - r * 0.02f)
            lineTo(cx - r * 0.16f, cy + r * 0.06f)
            close()
        }
        drawPath(path = inner, color = TextPrimary)

        // Lower cyan core node
        drawCircle(
            color = AccentCyan,
            radius = w * 0.045f,
            center = Offset(cx, cy + r * 0.46f)
        )
    }
}
