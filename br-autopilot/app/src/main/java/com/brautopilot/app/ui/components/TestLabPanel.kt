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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.diagnostics.DiagStatus
import com.brautopilot.app.core.diagnostics.GestureTestRecord
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.ui.GestureLabState
import com.brautopilot.app.ui.theme.AccentCyan
import com.brautopilot.app.ui.theme.AccentEmerald
import com.brautopilot.app.ui.theme.BgSurface
import com.brautopilot.app.ui.theme.BorderSubtle
import com.brautopilot.app.ui.theme.DangerRed
import com.brautopilot.app.ui.theme.TextSecondary
import com.brautopilot.app.ui.theme.WarningAmber

@Composable
fun TestLabTab(
    lab: GestureLabState,
    accessibilityConnected: Boolean,
    onRunTest: (CommandType) -> Unit,
    onOpenAccessibility: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Лаборатория жестов (Test Lab)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Каждый тест реально отправляет жест через AccessibilityService и считает успех ТОЛЬКО после подтверждения onCompleted от Android.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                if (!accessibilityConnected) {
                    Text(
                        "AccessibilityService выключен — сначала включите службу жестов.",
                        style = MaterialTheme.typography.bodySmall,
                        color = WarningAmber
                    )
                    OutlinedButton(onClick = onOpenAccessibility, modifier = Modifier.fillMaxWidth()) {
                        Text("Открыть настройки Accessibility")
                    }
                }
            }
        }

        GestureTestCard("TAP", "Короткое нажатие в центр экрана (0.5, 0.5)", lab.tap, lab.running == "TAP") {
            onRunTest(CommandType.TAP)
        }
        GestureTestCard("SWIPE", "Свайп снизу вверх (0.5, 0.65 → 0.5, 0.35)", lab.swipe, lab.running == "SWIPE") {
            onRunTest(CommandType.SWIPE)
        }
        GestureTestCard("HOLD", "Удержание в центре 650 мс", lab.hold, lab.running == "HOLD") {
            onRunTest(CommandType.HOLD)
        }
        GestureTestCard("DRAG", "Удержание 280 мс и перетаскивание вправо", lab.drag, lab.running == "DRAG") {
            onRunTest(CommandType.DRAG)
        }
        GestureTestCard("BACK", "Системная кнопка «Назад» (GLOBAL_ACTION_BACK)", lab.back, lab.running == "BACK") {
            onRunTest(CommandType.BACK)
        }
        GestureTestCard("WAIT", "Проверка паузы 400 мс (без Accessibility)", lab.wait, lab.running == "WAIT") {
            onRunTest(CommandType.WAIT)
        }
        GestureTestCard("SEQUENCE", "Цепочка: WAIT → TAP → WAIT → SWIPE", lab.sequence, lab.running == "SEQUENCE") {
            onRunTest(CommandType.SEQUENCE)
        }
    }
}

@Composable
private fun GestureTestCard(
    title: String,
    description: String,
    record: GestureTestRecord,
    running: Boolean,
    onRun: () -> Unit
) {
    val statusColor = when (record.status) {
        DiagStatus.WORKING -> AccentEmerald
        DiagStatus.ERROR -> DangerRed
        DiagStatus.NEEDS_PERMISSION -> WarningAmber
        DiagStatus.NOT_CONFIGURED -> AccentCyan
        DiagStatus.NOT_CHECKED -> TextSecondary
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = BgSurface),
        border = BorderStroke(1.dp, BorderSubtle),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = if (running) "Выполняется..." else record.status.labelRu,
                        style = MaterialTheme.typography.labelSmall,
                        color = statusColor,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text(record.detail, style = MaterialTheme.typography.labelSmall, color = statusColor)
            }
            Button(
                onClick = onRun,
                enabled = !running,
                modifier = Modifier.padding(start = 10.dp)
            ) {
                Text("Тест")
            }
        }
    }
}
