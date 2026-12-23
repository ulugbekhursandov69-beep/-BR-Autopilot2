package com.brautopilot.app.ui.components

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.diagnostics.DiagStatus
import com.brautopilot.app.core.diagnostics.DiagnosticItem
import com.brautopilot.app.ui.theme.AccentCyan
import com.brautopilot.app.ui.theme.AccentEmerald
import com.brautopilot.app.ui.theme.BgSurface
import com.brautopilot.app.ui.theme.BorderSubtle
import com.brautopilot.app.ui.theme.DangerRed
import com.brautopilot.app.ui.theme.TextSecondary
import com.brautopilot.app.ui.theme.WarningAmber

@Composable
fun DiagnosticsTab(
    items: List<DiagnosticItem>,
    running: Boolean,
    onRunFullDiagnostics: () -> Unit
) {
    val okCount = items.count { it.status == DiagStatus.WORKING }
    val errCount = items.count { it.status == DiagStatus.ERROR }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Диагностика (13 подсистем)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Работает: $okCount/${items.size}  •  Ошибок: $errCount",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (errCount > 0) DangerRed else AccentEmerald
                )
                Button(
                    onClick = onRunFullDiagnostics,
                    enabled = !running,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (running) "Выполняется проверка..." else "Повторить полную проверку")
                }
            }
        }

        items.forEach { item ->
            val color = when (item.status) {
                DiagStatus.WORKING -> AccentEmerald
                DiagStatus.ERROR -> DangerRed
                DiagStatus.NEEDS_PERMISSION -> WarningAmber
                DiagStatus.NOT_CONFIGURED -> AccentCyan
                DiagStatus.NOT_CHECKED -> TextSecondary
            }
            Card(
                colors = CardDefaults.cardColors(containerColor = BgSurface),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(item.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                        Text(item.status.labelRu, style = MaterialTheme.typography.labelMedium, color = color, fontWeight = FontWeight.Bold)
                    }
                    Text(item.detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            }
        }
    }
}
