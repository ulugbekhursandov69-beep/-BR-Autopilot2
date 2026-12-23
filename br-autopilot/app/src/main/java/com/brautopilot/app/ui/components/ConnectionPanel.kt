package com.brautopilot.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.model.BridgeConnectionState
import com.brautopilot.app.ui.AutopilotUiState
import com.brautopilot.app.ui.theme.AccentGreen
import com.brautopilot.app.ui.theme.BgSurface
import com.brautopilot.app.ui.theme.TextSecondary
import com.brautopilot.app.ui.theme.WarningAmber

@Composable
fun ConnectionTab(
    state: AutopilotUiState,
    maskedToken: String,
    onToggleTokenVisibility: () -> Unit,
    onRotateToken: () -> Unit,
    onConnectRelay: (String, String) -> Unit,
    onDisconnectRelay: () -> Unit
) {
    val context = LocalContext.current
    var relayUrlInput by remember(state.relayUrl) { mutableStateOf(state.relayUrl) }
    var relayTokenInput by remember(state.relayToken) { mutableStateOf(state.relayToken) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Статус подключения к ChatGPT",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Это приложение не подключено напрямую к текущему чату ChatGPT и не подменяет ИИ локальной моделью. " +
                        "Для работы через интернет подключите внешний HTTPS/WSS relay-сервер (инструкция в docs/CHATGPT_INTEGRATION.md).",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarningAmber
                )
                Text(
                    text = "Состояние relay: ${state.relayState.name}",
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.relayState == BridgeConnectionState.CONNECTED_RELAY) AccentGreen else TextSecondary
                )
            }
        }

        // Local API Token Card (Android Keystore encrypted)
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Локальный API-токен (Android Keystore)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (state.showTokenPlaintext) state.apiToken else maskedToken,
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "HTTP: http://127.0.0.1:8765/v1/*  •  WS: ws://127.0.0.1:8765/v1/ws",
                    style = MaterialTheme.typography.bodySmall,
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
            }
        }

        // External WSS Relay Card
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Исходящее подключение (WSS Relay)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Телефон не открывает публичный порт в интернет — он сам подключается к вашему WSS-серверу по TLS.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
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
                    Button(
                        onClick = { onConnectRelay(relayUrlInput, relayTokenInput) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Подключить")
                    }
                    OutlinedButton(
                        onClick = onDisconnectRelay,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Отключить")
                    }
                }
            }
        }
    }
}
