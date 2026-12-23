package com.brautopilot.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.model.ActionLogEntry
import com.brautopilot.app.core.model.LogLevel
import com.brautopilot.app.ui.theme.AccentBlue
import com.brautopilot.app.ui.theme.BgSurface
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
    val formatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Журнал событий (${logs.size})", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(onClick = onClearLogs) {
                Text("Очистить")
            }
        }

        if (logs.isEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = BgSurface), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "Записей пока нет.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            logs.take(120).forEach { entry ->
                val color = when (entry.level) {
                    LogLevel.ERROR -> DangerRed
                    LogLevel.WARN -> WarningAmber
                    LogLevel.COMMAND -> AccentBlue
                    LogLevel.INFO -> TextSecondary
                }
                Card(colors = CardDefaults.cardColors(containerColor = BgSurface), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${formatter.format(Date(entry.timestampMs))} • ${entry.source} • ${entry.level.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = color,
                            fontFamily = FontFamily.Monospace
                        )
                        Text(entry.message, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
