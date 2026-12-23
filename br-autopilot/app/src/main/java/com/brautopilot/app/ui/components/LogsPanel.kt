package com.brautopilot.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.model.ActionLogEntry
import com.brautopilot.app.core.model.CommandStatus
import com.brautopilot.app.core.model.LogLevel
import com.brautopilot.app.ui.theme.AccentCyan
import com.brautopilot.app.ui.theme.AccentEmerald
import com.brautopilot.app.ui.theme.BgSurface
import com.brautopilot.app.ui.theme.BorderSubtle
import com.brautopilot.app.ui.theme.DangerRed
import com.brautopilot.app.ui.theme.TextSecondary
import com.brautopilot.app.ui.theme.WarningAmber
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LogsTab(
    logs: List<ActionLogEntry>,
    onClearLogs: () -> Unit
) {
    val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault())

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Журнал действий (${logs.size})", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = onClearLogs) {
                Text("Очистить")
            }
        }

        if (logs.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgSurface),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Записей пока нет.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            logs.take(150).forEach { entry ->
                val color = when {
                    entry.level == LogLevel.ERROR || entry.resultStatus == CommandStatus.ERROR -> DangerRed
                    entry.level == LogLevel.WARN -> WarningAmber
                    entry.resultStatus == CommandStatus.OK -> AccentEmerald
                    entry.level == LogLevel.COMMAND -> AccentCyan
                    else -> TextSecondary
                }
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgSurface),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = buildString {
                                append(formatter.format(Date(entry.timestampMs)))
                                append(" • ${entry.source} • ${entry.level.name}")
                                entry.frameId?.let { append(" • кадр #$it") }
                                entry.resultStatus?.let { append(" • ${it.name}") }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = color,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                        entry.commandSummary?.takeIf { it.isNotBlank() }?.let {
                            Text("Команда: $it", style = MaterialTheme.typography.labelSmall, color = AccentCyan)
                        }
                        entry.aiDecision?.takeIf { it.isNotBlank() }?.let {
                            Text("ИИ: $it", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Text(entry.message, style = MaterialTheme.typography.bodySmall)
                        entry.errorDetail?.takeIf { it.isNotBlank() && it != entry.message }?.let {
                            Text("Ошибка: $it", style = MaterialTheme.typography.labelSmall, color = DangerRed)
                        }
                    }
                }
            }
        }
    }
}
