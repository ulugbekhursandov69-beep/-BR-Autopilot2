package com.brautopilot.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.model.PendingConfirmation
import com.brautopilot.app.ui.AutopilotUiState
import com.brautopilot.app.ui.theme.AccentGreen
import com.brautopilot.app.ui.theme.BgSurface
import com.brautopilot.app.ui.theme.DangerRed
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
    onRunDiagnostics: () -> Unit,
    onTestBackGesture: () -> Unit,
    onDismissBanner: () -> Unit,
    onEmergencyStop: () -> Unit,
    onResetEmergencyStop: () -> Unit,
    onApprovePending: () -> Unit,
    onRejectPending: () -> Unit
) {
    val status = state.status
    val isEmergency = status?.emergencyStopped == true

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Persistent Error Banner (never missed like a brief Snackbar)
        state.lastError?.let { errorText ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF3F1D1D)),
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

        // Diagnostic Summary Banner
        state.diagnosticSummary?.let { summary ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF172554)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Результат диагностики",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(text = summary, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = onDismissBanner) {
                        Text("Закрыть")
                    }
                }
            }
        }

        // Emergency Stop Control Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = if (isEmergency) "АВАРИЙНАЯ ОСТАНОВКА АКТИВНА" else "Защита и экстренная остановка",
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isEmergency) DangerRed else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (isEmergency) {
                        "Все команды управления заблокированы до ручного сброса."
                    } else {
                        "Цикл: Скриншот → Внешний ИИ → Команда → Выполнение → Проверка"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))
                if (isEmergency) {
                    Button(
                        onClick = onResetEmergencyStop,
                        colors = ButtonDefaults.buttonColors(containerColor = WarningAmber),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Сбросить аварийную остановку", fontWeight = FontWeight.Bold)
                    }
                } else {
                    Button(
                        onClick = onEmergencyStop,
                        colors = ButtonDefaults.buttonColors(containerColor = DangerRed),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("ЭКСТРЕННЫЙ СТОП", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Pending Dangerous Action Confirmation
        state.pendingConfirmation?.let { pending ->
            PendingConfirmationCard(pending, onApprovePending, onRejectPending)
        }

        // Core Services Status
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Состояние подсистем", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)

                StatusRow("Захват экрана (MediaProjection)", state.captureActive)
                StatusLabelRow(
                    label = "Жесты (AccessibilityService)",
                    value = when {
                        state.accessibilityConnected -> "АКТИВЕН"
                        state.accessibilityEnabledInSettings -> "ВКЛ В НАСТР. (ПЕРЕЗАПУСТИТЕ)"
                        else -> "ВЫКЛ"
                    },
                    color = when {
                        state.accessibilityConnected -> AccentGreen
                        state.accessibilityEnabledInSettings -> WarningAmber
                        else -> DangerRed
                    }
                )
                StatusRow("Локальный API (127.0.0.1:8765)", state.localServerRunning)
                StatusRow("Уведомления (Android 13–15)", state.notificationsGranted)
                Text(
                    text = "Экран: ${status?.screenWidth ?: 0}×${status?.screenHeight ?: 0} • Поворот: ${status?.rotationDegrees ?: 0}° • Кадр #${status?.lastFrameId ?: 0}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    text = "Выполнено: ${status?.totalCommandsExecuted ?: 0} • Ошибок: ${status?.totalErrors ?: 0} • Фаза: ${status?.loopPhase?.name ?: "IDLE"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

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
                    OutlinedButton(onClick = onRunDiagnostics, modifier = Modifier.weight(1f)) {
                        Text("Диагностика")
                    }
                    OutlinedButton(onClick = onTestBackGesture, modifier = Modifier.weight(1f)) {
                        Text("Тест Назад")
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
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Устройство: ${compat.manufacturer} ${compat.model}",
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
    }
}

@Composable
private fun PendingConfirmationCard(
    pending: PendingConfirmation,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = BgSurface),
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
        color = if (active) AccentGreen else DangerRed
    )
}

@Composable
private fun StatusLabelRow(label: String, value: String, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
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
