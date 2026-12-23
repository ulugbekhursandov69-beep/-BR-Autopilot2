package com.brautopilot.app.core.localai

import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.RiskLevel
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.*

data class LocalDecision(
    val observation: String,
    val task: String,
    val confidence: Double,
    val goalComplete: Boolean,
    val command: AgentCommand?
)

class LocalDecisionEngine {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        encodeDefaults = true
    }

    fun buildPrompt(
        goal: String,
        previousFeedback: String?,
        recentExperience: List<String>,
        ocrText: String,
        step: Int,
        verifiedRules: List<String> = emptyList()
    ): String = """
Ты — локальный игровой помощник для Black Russia. Анализируй только видимые факты на изображении.
Не выдумывай координаты, кнопки, цены, задания, маршруты или состояние игры.
Если интерфейс неясен, не нажимай наугад: выбери wait на 700 мс либо верни command=null.
Сначала установи, какой экран открыт, что реально видно, какая цель достижима сейчас.
Цель игрока: $goal
Шаг: $step
Результат предыдущего действия: ${previousFeedback ?: "нет"}
Последний опыт: ${recentExperience.joinToString(" | ").ifBlank { "нет" }}
Проверенные игровые правила: ${verifiedRules.joinToString(" | ").ifBlank { "нет; не выдумывай механики" }}
OCR русский/английский (может содержать ошибки): ${ocrText.ifBlank { "текст не распознан" }}
Разрешены команды: tap, swipe, hold, drag, back, wait. Не используй покупки, донаты,
удаление имущества, азартные игры, чат, сделки, ввод паролей или подтверждение платежей.
Координаты нормализованы 0..1 относительно всего кадра.
Возвращай только один JSON-объект, без Markdown и пояснений:
{
  "observation":"кратко, что точно видно",
  "task":"текущая подзадача",
  "confidence":0.0,
  "goalComplete":false,
  "command":null
}
Если действие однозначно, укажи command объект с полями type, x/y или x1/y1/x2/y2,
durationMs, riskLevel:"normal", confirmedByUser:false, note.
Не делай sequence. Не выполняй действие, если уверенность ниже 0.70.
""".trimIndent()

    fun parse(raw: String, ocrText: String = ""): Result<LocalDecision> = runCatching {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        require(start >= 0 && end > start) { "Модель не вернула JSON." }
        val root = json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject
        val confidence = root["confidence"]?.jsonPrimitive?.doubleOrNull ?: 0.0
        val observation = root["observation"]?.jsonPrimitive?.contentOrNull.orEmpty().take(600)
        val task = root["task"]?.jsonPrimitive?.contentOrNull.orEmpty().take(300)
        val complete = root["goalComplete"]?.jsonPrimitive?.booleanOrNull ?: false
        require(!complete || confidence >= MIN_CONFIDENCE) { "Недостаточная уверенность для завершения цели." }
        val commandElement = root["command"]
        val command = if (commandElement == null || commandElement is kotlinx.serialization.json.JsonNull) {
            null
        } else {
            val decoded = json.decodeFromJsonElement<AgentCommand>(commandElement)
            require(decoded.type in ALLOWED_COMMANDS) { "Команда запрещена локальной политикой." }
            require(confidence >= MIN_CONFIDENCE) { "Низкая уверенность модели: $confidence." }
            val sensitiveScreen = RISK_TERMS.containsMatchIn(ocrText) ||
                RISK_TERMS.containsMatchIn(observation) || RISK_TERMS.containsMatchIn(task)
            decoded.copy(
                id = "",
                riskLevel = if (decoded.riskLevel == RiskLevel.DANGEROUS || sensitiveScreen) RiskLevel.DANGEROUS else RiskLevel.NORMAL,
                confirmedByUser = false,
                steps = emptyList(),
                reasoning = observation
            )
        }
        LocalDecision(observation, task, confidence, complete, command)
    }

    companion object {
        const val MIN_CONFIDENCE = 0.70
        private val RISK_TERMS = Regex("(?iu)купить|продать|передать|обмен|донат|плат[её]ж|пополнить|казино|ставк|подтвердить|удалить|сделк|торг|выйти из аккаунта|парол")
        private val ALLOWED_COMMANDS = setOf(
            CommandType.TAP, CommandType.SWIPE, CommandType.HOLD,
            CommandType.DRAG, CommandType.BACK, CommandType.WAIT
        )
    }
}
