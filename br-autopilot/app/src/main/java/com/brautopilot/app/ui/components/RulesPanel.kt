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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.rules.GameRule
import com.brautopilot.app.core.rules.RuleCategory
import com.brautopilot.app.ui.theme.AccentCyan
import com.brautopilot.app.ui.theme.AccentEmerald
import com.brautopilot.app.ui.theme.BgSurface
import com.brautopilot.app.ui.theme.BorderSubtle
import com.brautopilot.app.ui.theme.TextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesTab(
    rules: List<GameRule>,
    onAddRule: (RuleCategory, String, String, String, String, String, Boolean) -> Unit,
    onDeleteRule: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    var selectedCategory by remember { mutableStateOf(RuleCategory.INTERFACE) }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var anchorLabel by remember { mutableStateOf("") }
    var normX by remember { mutableStateOf("") }
    var normY by remember { mutableStateOf("") }
    var requiresConfirm by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = BgSurface),
            border = BorderStroke(1.dp, BorderSubtle),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("База знаний Black Russia", style = MaterialTheme.typography.titleMedium)
                Text(
                    "В приложение не вшиты выдуманные координаты или механики. Добавляйте только проверенные элементы — уверенность обновляется автоматически по реальным результатам.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                    OutlinedTextField(
                        value = selectedCategory.labelRu,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Категория") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
                        modifier = Modifier
                            .menuAnchor(MenuAnchorType.PrimaryNotEditable, enabled = true)
                            .fillMaxWidth()
                    )
                    ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                        RuleCategory.entries.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat.labelRu) },
                                onClick = {
                                    selectedCategory = cat
                                    expanded = false
                                }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Название элемента / правила") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Описание / условие срабатывания") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = anchorLabel,
                        onValueChange = { anchorLabel = it },
                        label = { Text("Метка") },
                        singleLine = true,
                        modifier = Modifier.weight(1.2f)
                    )
                    OutlinedTextField(
                        value = normX,
                        onValueChange = { normX = it },
                        label = { Text("x [0..1]") },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                    OutlinedTextField(
                        value = normY,
                        onValueChange = { normY = it },
                        label = { Text("y [0..1]") },
                        singleLine = true,
                        modifier = Modifier.weight(0.9f)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = requiresConfirm, onCheckedChange = { requiresConfirm = it })
                    Text("Требовать ручное подтверждение", style = MaterialTheme.typography.bodySmall)
                }
                Button(
                    onClick = {
                        onAddRule(selectedCategory, name, description, anchorLabel, normX, normY, requiresConfirm)
                        name = ""
                        description = ""
                        anchorLabel = ""
                        normX = ""
                        normY = ""
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Сохранить в базу знаний")
                }
            }
        }

        if (rules.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = BgSurface),
                border = BorderStroke(1.dp, BorderSubtle),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "База знаний пока пуста. Записи добавляются только на основе реальных проверенных действий.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            rules.forEach { rule ->
                val confPct = (rule.confidence * 100).toInt()
                Card(
                    colors = CardDefaults.cardColors(containerColor = BgSurface),
                    border = BorderStroke(1.dp, BorderSubtle),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("${rule.category.labelRu} • ${rule.name}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            Text(
                                "Увер.: $confPct%",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (confPct >= 65) AccentEmerald else AccentCyan,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (rule.description.isNotBlank()) {
                            Text(rule.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        Text(
                            "Попыток: ${rule.attempts} • Успешно: ${rule.successes}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        rule.anchors.forEach { a ->
                            Text("Якорь '${a.label}': (${a.normX}, ${a.normY})", style = MaterialTheme.typography.bodySmall, color = AccentCyan)
                        }
                        OutlinedButton(onClick = { onDeleteRule(rule.id) }) {
                            Text("Удалить")
                        }
                    }
                }
            }
        }
    }
}
