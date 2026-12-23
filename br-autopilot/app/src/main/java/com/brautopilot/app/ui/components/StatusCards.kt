package com.brautopilot.app.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.model.PendingConfirmation
import com.brautopilot.app.ui.AutopilotUiState
import com.brautopilot.app.ui.theme.AccentCyan
import com.brautopilot.app.ui.theme.AccentEmerald
import com.brautopilot.app.ui.theme.BgSurface
import com.brautopilot.app.ui.theme.BgSurfaceAlt
import com.brautopilot.app.ui.theme.BorderSubtle
import com.brautopilot.app.ui.theme.DangerRed
import com.brautopilot.app.ui.theme.TextMuted
import com.brautopilot.app.ui.theme.TextSecondary
import com.brautopilot.app.ui.theme.WarningAmber

@Composable
fun OverviewTab(
    state: AutopilotUiState,
    onRequestCapture: () -> Unit,
    onStopCapture: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenNotifications: () -> Unit,
    onToggleLocalServer: () -> Unit,
    onStartAutonomous: (String) -> Unit,
    onStopAutonomous: () -> Unit,
    onOpenDiagnosticsTab: () -> Unit,
    onOpenSettingsTab: () -> Unit,
    onOpenLogsTab: () -> Unit,
    onTestBackGesture: () -> Unit,
    onDismissBanner: () -> Unit,
    onEmergencyStop: () -> Unit,
    onResetEmergencyStop: () -> Unit,
    onApprovePending: () -> Unit,
    onRejectPending: () -> Unit
) {
    val status = state.status
    val isEmergency = status?.emergencyStopped == true
    val aiConfigured = state.settings.backendUrl.isNotBlank()
    var goalInput by remember(state.autonomousGoal) {
        mutableStateOf(state.autonomousGoal.ifBlank { "" })
    }
    val pulse by rememberInfiniteTransition(label = "liveDot").animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "dotAlpha"
    )

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Persistent Error Banner
        state.lastError?.let { errorText ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF351316)),
                border = BorderStroke(1.dp, DangerRed.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Ошибка подсистемы",
                        style = MaterialTheme.typography.titleSmall,
                        color = DangerRed,
                        fontWeight = FontWeight.Bold
                    )
                    Text(text = errorText, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onDismissBanner) {
                        Text("Скрыть")
                    }
                }
            }
        }

        // Pending Dangerous Action Confirmation
        state.pendingConfirmation?.let { pending ->
            PendingConfirmationCard(pending, onApprovePending, onRejectPending)
        }

        // Autonomous Control Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, if (state.autonomousRunning) AccentEmerald else BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .alpha(if (state.autonomousRunning) pulse else 1f)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isEmergency -> DangerRed
                                        state.autonomousRunning -> AccentEmerald
                                        else -> TextMuted
                                    }
                                )
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = when {
                                isEmergency -> "АВАРИЙНАЯ ОСТАНОВКА"
                                state.autonomousRunning -> "АВТОПИЛОТ АКТИВЕН (шаг ${state.autonomousStep})"
                                else -> "Автономное управление"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = when {
                                isEmergency -> DangerRed
                                state.autonomousRunning -> AccentEmerald
                                else -> MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }

                Text(
                    text = "Цикл: Экран → Анализ (Backend/OpenAI) → Решение → Проверка безопасности → Жест → Верификация",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                OutlinedTextField(
                    value = goalInput,
                    onValueChange = { goalInput = it },
                    label = { Text("Цель для автономного режима") },
                    placeholder = { Text("Например: открыть карту и проверить GPS") },
                    singleLine = true,
                    enabled = !state.autonomousRunning,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (state.autonomousRunning) {
                        Button(
                            onClick = onStopAutonomous,
                            colors = ButtonDefaults.buttonColors(containerColor = WarningAmber),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Стоп цикла", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = { onStartAutonomous(goalInput) },
                            colors = ButtonDefaults.buttonColors(containerColor = AccentEmerald),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Старт автопилота", fontWeight = FontWeight.Bold)
                        }
                    }

                    if (isEmergency) {
                        Button(
                            onClick = onResetEmergencyStop,
                            colors = ButtonDefaults.buttonColors(containerColor = WarningAmber),
                            modifier = Modifier.weight(0.9f)
                        ) {
                            Text("Сброс СТОП", fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Button(
                            onClick = onEmergencyStop,
                            colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                            modifier = Modifier.weight(0.9f)
                        ) {
                            Text("СТОП!", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Core Services Status
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Статус подсистем", style = MaterialTheme.typography.titleMedium)

                StatusLabelRow(
                    label = "ИИ / Backend (OpenAI proxy)",
                    value = when {
                        state.backendReachable == true && state.backendOpenaiConfigured == true -> "ПОДКЛЮЧЁН"
                        aiConfigured -> "НАСТРОЕН (ПРОВЕРЬТЕ)"
                        else -> "НЕ НАСТРОЕН"
                    },
                    color = when {
                        state.backendReachable == true && state.backendOpenaiConfigured == true -> AccentEmerald
                        aiConfigured -> WarningAmber
                        else -> TextSecondary
                    }
                )
                StatusRow("Захват экрана (MediaProjection)", state.captureActive)
                StatusLabelRow(
                    label = "Жесты (AccessibilityService)",
                    value = when {
                        state.accessibilityConnected -> "АКТИВЕН"
                        state.accessibilityEnabledInSettings -> "ПЕРЕЗАПУСТИТЕ В НАСТР."
                        else -> "ВЫКЛ"
                    },
                    color = when {
                        state.accessibilityConnected -> AccentEmerald
                        state.accessibilityEnabledInSettings -> WarningAmber
                        else -> DangerRed
                    }
                )
                StatusRow("Локальный API (127.0.0.1:8765)", state.localServerRunning)
                StatusRow("Уведомления (Android 13–15)", state.notificationsGranted)

                // Telemetry summary row
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgSurfaceAlt),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Экран: ${status?.screenWidth ?: 0}×${status?.screenHeight ?: 0} • ${status?.rotationDegrees ?: 0}° • Кадр #${status?.lastFrameId ?: 0}",
                            style = MaterialTheme.typography.bodySmall,
                            color = AccentCyan
                        )
                        Text(
                            text = "Команд: ${status?.totalCommandsExecuted ?: 0} • Ошибок: ${status?.totalErrors ?: 0} • Фаза: ${status?.loopPhase?.name ?: "IDLE"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        val usedCostText = "%.4f".format(state.budgetUsage.estimatedCostUsd)
                        val capCostText = "%.2f".format(state.settings.maxDailyCostUsd)
                        Text(
                            text = "API сегодня: ${state.budgetUsage.requestsUsed}/${state.settings.maxDailyRequests} • ${'$'}$usedCostText / ${'$'}$capCostText",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (state.captureActive) {
                        OutlinedButton(onClick = onStopCapture, modifier = Modifier.weight(1f)) {
                            Text("Стоп захвата")
                        }
                    } else {
                        Button(onClick = onRequestCapture, modifier = Modifier.weight(1f)) {
                            Text("Захват экрана")
                        }
                    }
                    OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.weight(1f)) {
                        Text("Жесты (Настр.)")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onOpenDiagnosticsTab, modifier = Modifier.weight(1f)) {
                        Text("Диагностика")
                    }
                    OutlinedButton(onClick = onTestBackGesture, modifier = Modifier.weight(1f)) {
                        Text("Тест Назад")
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onOpenSettingsTab, modifier = Modifier.weight(1f)) {
                        Text("Настройки")
                    }
                    OutlinedButton(onClick = onOpenLogsTab, modifier = Modifier.weight(1f)) {
                        Text("Журнал")
                    }
                }

                OutlinedButton(onClick = onToggleLocalServer, modifier = Modifier.fillMaxWidth()) {
                    Text(if (state.localServerRunning) "Остановить локальный API" else "Запустить локальный API")
                }
            }
        }

        // Device Compatibility (Android 15 / TECNO Spark 40 Pro)
        state.deviceCompat?.let { compat ->
            Card(
                colors = CardDefaults.cardColors(containerColor = BgSurface),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${compat.manufacturer} ${compat.model}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Android ${compat.androidRelease} (API ${compat.sdkInt})" +
                            if (compat.isTecnoOrTranssion) " • Профиль TECNO/HiOS" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    compat.recommendations.forEach { tip ->
                        Text("• $tip", style = MaterialTheme.typography.bodySmall, color = WarningAmber)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = onOpenBatterySettings, modifier = Modifier.weight(1f)) {
                            Text("Батарея")
                        }
                        OutlinedButton(onClick = onOpenNotifications, modifier = Modifier.weight(1f)) {
                            Text("Уведомления")
                        }
                    }
                }
            }
        }

        // Creator Brand Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BrandLogoCanvas(modifier = Modifier.size(44.dp), glowAlpha = 0.85f)
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text("BR AUTOPILOT ULTIMATE • v2.0.0", style = MaterialTheme.typography.titleSmall, color = AccentEmerald)
                    Text("Created by Улугбек Хурсандов", style = MaterialTheme.typography.bodySmall)
                    Text("© 2026 SALAM_BRAT GAMES", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                }
            }
        }
    }
}

@Composable
private fun PendingConfirmationCard(
    pending: PendingConfirmation,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF2B1F09)),
        border = BorderStroke(1.dp, WarningAmber.copy(alpha = 0.6f)),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Требуется подтверждение действия",
                style = MaterialTheme.typography.titleSmall,
                color = WarningAmber,
                fontWeight = FontWeight.Bold
            )
            Text(pending.reason, style = MaterialTheme.typography.bodySmall)
            Text(
                text = "Команда: ${pending.command.type.name.lowercase()} ${pending.command.note.orEmpty()}",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onApprove, modifier = Modifier.weight(1f)) {
                    Text("Разрешить")
                }
                OutlinedButton(onClick = onReject, modifier = Modifier.weight(1f)) {
                    Text("Отклонить")
                }
            }
        }
    }
}

@Composable
private fun StatusRow(label: String, active: Boolean) {
    StatusLabelRow(
        label = label,
        value = if (active) "АКТИВЕН" else "ВЫКЛ",
        color = if (active) AccentEmerald else DangerRed
    )
}

@Composable
private fun StatusLabelRow(label: String, value: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            fontWeight = FontWeight.Bold
        )
    }
}
