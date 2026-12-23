package com.brautopilot.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.brautopilot.app.core.localai.LocalModelProfile
import com.brautopilot.app.core.localai.ModelState
import com.brautopilot.app.ui.AutopilotUiState

@Composable
fun LocalAiTab(
    state: AutopilotUiState,
    onPrepareModel: () -> Unit,
    onSelectModel: (LocalModelProfile) -> Unit,
    onStart: (String) -> Unit,
    onStop: () -> Unit
) {
    var goal by rememberSaveable { mutableStateOf("Осмотреть текущий экран и определить безопасную следующую игровую задачу") }
    val model = state.localModelStatus
    val agent = state.localAgentStatus
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Локальный интеллект · без API и сервера")
                Text(model.profile.title)
                Text("LiteRT-LM · Apache 2.0 · полностью локальный inference")
                Text(model.profile.description)
                Text("Загрузка: ${model.profile.sizeBytes / 1_048_576} МБ. Интернет нужен для первой загрузки VLM и русской OCR-модели; затем обе работают локально.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { onSelectModel(LocalModelProfile.QWEN2_VL_2B) },
                        enabled = model.state != ModelState.DOWNLOADING && model.state != ModelState.VERIFYING
                    ) { Text("Qwen 2B") }
                    OutlinedButton(
                        onClick = { onSelectModel(LocalModelProfile.SMOLVLM2_500M) },
                        enabled = model.state != ModelState.DOWNLOADING && model.state != ModelState.VERIFYING
                    ) { Text("Smol 500M") }
                }
                Text(model.message)
                if (model.state == ModelState.DOWNLOADING || model.state == ModelState.VERIFYING) {
                    LinearProgressIndicator(progress = model.progress, modifier = Modifier.fillMaxWidth())
                    Text("${(model.progress * 100).toInt()}% · ${model.downloadedBytes / 1_048_576} / ${model.totalBytes / 1_048_576} МБ")
                }
                Button(
                    onClick = onPrepareModel,
                    enabled = model.state != ModelState.DOWNLOADING && model.state != ModelState.VERIFYING && !state.localModelReady,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (state.localModelReady) "Модель готова" else "Скачать и запустить локальную модель")
                }
                Text(if (state.localModelReady) "Runtime загружен в память. Режим CPU; GPU не заявляется." else "Пока модель не загружена, автономный режим недоступен.")
            }
        }
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Цель автономного агента")
                OutlinedTextField(
                    value = goal,
                    onValueChange = { goal = it },
                    label = { Text("Игровая цель") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { onStart(goal) },
                        enabled = state.localModelReady && !agent.running
                    ) { Text("Запустить ИИ") }
                    OutlinedButton(onClick = onStop, enabled = agent.running) { Text("Остановить") }
                }
                Text("Состояние: ${agent.phase}")
                Text("Шаг: ${agent.step} · задача: ${agent.currentTask.ifBlank { "не определена" }}")
                Text("Наблюдение: ${agent.observation.ifBlank { "ожидание анализа" }}")
                Text("Последнее действие: ${agent.lastAction.ifBlank { "—" }}")
                Text("Результат: ${agent.lastResult.ifBlank { "—" }}")
                Text("Последний анализ: ${agent.lastInferenceMs} мс · среднее: ${agent.averageInferenceMs} мс")
                Text("RAM: процесс ${agent.processRamMb} МБ · свободно ${agent.availableRamMb} МБ")
                Text("CPU процесса: ${agent.cpuUsagePercent.toInt()}% · thermal status: ${agent.thermalStatus} (без градусов)")
                Text("Опыт: ${agent.successfulExperiences}/${agent.experiences} успешных")
                agent.error?.let { Text("Ошибка: $it") }
            }
        }
        Text("Важно: SmolVLM2-500M — компактная модель зрения, а не уровень облачных моделей. Агент работает осторожно: при низкой уверенности не нажимает, опасные действия требуют подтверждения, повторяющиеся безрезультатные действия останавливаются.")
    }
}
