package com.brautopilot.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.model.BridgeConnectionState
import com.brautopilot.app.core.settings.AppSettings
import com.brautopilot.app.ui.AutopilotUiState
import com.brautopilot.app.ui.theme.AccentCyan
import com.brautopilot.app.ui.theme.AccentEmerald
import com.brautopilot.app.ui.theme.BgSurface
import com.brautopilot.app.ui.theme.BorderSubtle
import com.brautopilot.app.ui.theme.TextMuted
import com.brautopilot.app.ui.theme.TextSecondary
import com.brautopilot.app.ui.theme.WarningAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsTab(
    state: AutopilotUiState,
    maskedToken: String,
    onSaveSettings: (AppSettings, String) -> Unit,
    onResetBudget: () -> Unit,
    onToggleTokenVisibility: () -> Unit,
    onRotateToken: () -> Unit,
    onConnectRelay: (String, String) -> Unit,
    onDisconnectRelay: () -> Unit
) {
    val context = LocalContext.current
    var backendUrl by remember(state.settings.backendUrl) { mutableStateOf(state.settings.backendUrl) }
    var backendToken by remember(state.backendToken) { mutableStateOf(state.backendToken) }
    var modelName by remember(state.settings.modelName) { mutableStateOf(state.settings.modelName) }
    var modelMenuExpanded by remember { mutableStateOf(false) }

    var maxDailyRequests by remember(state.settings.maxDailyRequests) { mutableStateOf(state.settings.maxDailyRequests.toString()) }
    var maxDailyCost by remember(state.settings.maxDailyCostUsd) { mutableStateOf(state.settings.maxDailyCostUsd.toString()) }
    var captureEdge by remember(state.settings.captureMaxEdgePx) { mutableStateOf(state.settings.captureMaxEdgePx.toString()) }
    var captureQuality by remember(state.settings.captureJpegQuality) { mutableStateOf(state.settings.captureJpegQuality.toString()) }
    var captureInterval by remember(state.settings.captureIntervalMs) { mutableStateOf(state.settings.captureIntervalMs.toString()) }
    var maxSteps by remember(state.settings.maxLoopSteps) { mutableStateOf(state.settings.maxLoopSteps.toString()) }
    var maxDurationSec by remember(state.settings.maxLoopDurationSec) { mutableStateOf(state.settings.maxLoopDurationSec.toString()) }
    var maxErrors by remember(state.settings.maxConsecutiveErrors) { mutableStateOf(state.settings.maxConsecutiveErrors.toString()) }
    var stuckThreshold by remember(state.settings.stuckThreshold) { mutableStateOf(state.settings.stuckThreshold.toString()) }
    var requireConfirm by remember(state.settings.requireDangerousConfirm) { mutableStateOf(state.settings.requireDangerousConfirm) }

    var relayUrlInput by remember(state.relayUrl) { mutableStateOf(state.relayUrl) }
    var relayTokenInput by remember(state.relayToken) { mutableStateOf(state.relayToken) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // AI Backend Proxy Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Подключение к ИИ (Backend / OpenAI API)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Android → защищённый HTTPS Backend → OpenAI API → Android. Ключ OPENAI_API_KEY хранится ТОЛЬКО на сервере (в APK его нет).",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarningAmber
                )
                OutlinedTextField(
                    value = backendUrl,
                    onValueChange = { backendUrl = it },
                    label = { Text("HTTPS URL backend (напр. https://your-app.onrender.com)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = backendToken,
                    onValueChange = { backendToken = it },
                    label = { Text("Токен доступа к backend (Keystore)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )

                ExposedDropdownMenuBox(
                    expanded = modelMenuExpanded,
                    onExpandedChange = { modelMenuExpanded = !modelMenuExpanded }
                ) {
                    OutlinedTextField(
                        value = modelName,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Модель OpenAI") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = modelMenuExpanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(
                        expanded = modelMenuExpanded,
                        onDismissRequest = { modelMenuExpanded = false }
                    ) {
                        AppSettings.AVAILABLE_MODELS.forEach { m ->
                            DropdownMenuItem(
                                text = { Text(m) },
                                onClick = {
                                    modelName = m
                                    modelMenuExpanded = false
                                }
                            )
                        }
                    }
                }
            }
        }

        // API Limits & Budget Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Лимиты API и бюджет", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                val usedCostText = "%.4f".format(state.budgetUsage.estimatedCostUsd)
                Text(
                    "Сегодня использовано: ${state.budgetUsage.requestsUsed} запр. • ${'$'}$usedCostText",
                    style = MaterialTheme.typography.bodySmall,
                    color = AccentCyan
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = maxDailyRequests,
                        onValueChange = { maxDailyRequests = it },
                        label = { Text("Запросов/день") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxDailyCost,
                        onValueChange = { maxDailyCost = it },
                        label = { Text("Бюджет $/день") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedButton(onClick = onResetBudget, modifier = Modifier.fillMaxWidth()) {
                    Text("Сбросить счётчик за сегодня")
                }
            }
        }

        // Capture & Autonomous Loop Safety Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Захват экрана и защита цикла", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = captureEdge,
                        onValueChange = { captureEdge = it },
                        label = { Text("Макс. px") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = captureQuality,
                        onValueChange = { captureQuality = it },
                        label = { Text("JPEG %") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = captureInterval,
                        onValueChange = { captureInterval = it },
                        label = { Text("Интерв. мс") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = maxSteps,
                        onValueChange = { maxSteps = it },
                        label = { Text("Макс. шагов") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = maxDurationSec,
                        onValueChange = { maxDurationSec = it },
                        label = { Text("Макс. сек") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = maxErrors,
                        onValueChange = { maxErrors = it },
                        label = { Text("Ошибок подряд") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = stuckThreshold,
                        onValueChange = { stuckThreshold = it },
                        label = { Text("Порог завис.") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = requireConfirm, onCheckedChange = { requireConfirm = it })
                    Text("Подтверждать опасные действия вручную", style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = {
                        val next = AppSettings(
                            backendUrl = backendUrl,
                            modelName = modelName,
                            maxDailyRequests = maxDailyRequests.toIntOrNull() ?: state.settings.maxDailyRequests,
                            maxDailyCostUsd = maxDailyCost.replace(",", ".").toDoubleOrNull() ?: state.settings.maxDailyCostUsd,
                            captureMaxEdgePx = captureEdge.toIntOrNull() ?: state.settings.captureMaxEdgePx,
                            captureJpegQuality = captureQuality.toIntOrNull() ?: state.settings.captureJpegQuality,
                            captureIntervalMs = captureInterval.toLongOrNull() ?: state.settings.captureIntervalMs,
                            maxLoopSteps = maxSteps.toIntOrNull() ?: state.settings.maxLoopSteps,
                            maxLoopDurationSec = maxDurationSec.toIntOrNull() ?: state.settings.maxLoopDurationSec,
                            maxConsecutiveErrors = maxErrors.toIntOrNull() ?: state.settings.maxConsecutiveErrors,
                            stuckThreshold = stuckThreshold.toIntOrNull() ?: state.settings.stuckThreshold,
                            requireDangerousConfirm = requireConfirm
                        )
                        onSaveSettings(next, backendToken)
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Сохранить настройки", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Local API Token & WSS Relay (Keystore)
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Локальный API-токен (Android Keystore)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    text = if (state.showTokenPlaintext) state.apiToken else maskedToken,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "HTTP: http://127.0.0.1:8765/v1/*  •  WS: ws://127.0.0.1:8765/v1/ws",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onToggleTokenVisibility, modifier = Modifier.weight(1f)) {
                        Text(if (state.showTokenPlaintext) "Скрыть" else "Показать")
                    }
                    OutlinedButton(
                        onClick = {
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(ClipData.newPlainText("BR Autopilot Token", state.apiToken))
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Копировать")
                    }
                }
                OutlinedButton(onClick = onRotateToken, modifier = Modifier.fillMaxWidth()) {
                    Text("Перевыпустить токен")
                }
                Text(
                    text = "WSS Relay: ${state.relayState.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.relayState == BridgeConnectionState.CONNECTED_RELAY) AccentEmerald else TextSecondary
                )
                OutlinedTextField(
                    value = relayUrlInput,
                    onValueChange = { relayUrlInput = it },
                    label = { Text("WSS адрес (wss://...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = relayTokenInput,
                    onValueChange = { relayTokenInput = it },
                    label = { Text("Bearer-токен relay") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Button(onClick = { onConnectRelay(relayUrlInput, relayTokenInput) }, modifier = Modifier.weight(1f)) {
                        Text("Подключить")
                    }
                    OutlinedButton(onClick = onDisconnectRelay, modifier = Modifier.weight(1f)) {
                        Text("Отключить")
                    }
                }
            }
        }

        // About / Creator Signature Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("О приложении", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("BR AUTOPILOT ULTIMATE • v2.0.0", color = AccentEmerald, style = MaterialTheme.typography.bodyMedium)
                Text("Created by Улугбек Хурсандов", style = MaterialTheme.typography.bodySmall)
                Text("© 2026 SALAM_BRAT GAMES", style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
    }
}
