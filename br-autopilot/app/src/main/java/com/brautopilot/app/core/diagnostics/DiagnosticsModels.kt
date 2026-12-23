package com.brautopilot.app.core.diagnostics

enum class DiagStatus(val labelRu: String) {
    WORKING("Работает"),
    ERROR("Ошибка"),
    NOT_CONFIGURED("Не настроено"),
    NEEDS_PERMISSION("Требует разрешения"),
    NOT_CHECKED("Не проверено")
}

data class DiagnosticItem(
    val id: String,
    val title: String,
    val status: DiagStatus,
    val detail: String
)

data class GestureTestRecord(
    val status: DiagStatus = DiagStatus.NOT_CHECKED,
    val detail: String = "Ещё не запускался в этой сессии"
)

data class DiagnosticsInput(
    val captureActive: Boolean,
    val lastFrameId: Long,
    val captureError: String?,
    val accessibilityConnected: Boolean,
    val accessibilityEnabledInSettings: Boolean,
    val tapTest: GestureTestRecord,
    val swipeTest: GestureTestRecord,
    val holdTest: GestureTestRecord,
    val dragTest: GestureTestRecord,
    val backTest: GestureTestRecord,
    val backendUrlConfigured: Boolean,
    val backendReachable: Boolean?,
    val backendError: String?,
    val backendLatencyMs: Long,
    val openaiConfiguredOnBackend: Boolean?,
    val internetAvailable: Boolean,
    val autonomousControllerReady: Boolean,
    val emergencyStopped: Boolean,
    val storageOk: Boolean,
    val storageError: String?
)

/**
 * Pure JVM evaluator producing the exact 13-point diagnostics report with honest statuses.
 */
object DiagnosticsEvaluator {
    fun evaluate(input: DiagnosticsInput): List<DiagnosticItem> {
        val captureItem = when {
            input.captureActive -> DiagnosticItem(
                "media_projection",
                "Захват экрана (MediaProjection)",
                DiagStatus.WORKING,
                "Сессия захвата активна."
            )
            !input.captureError.isNullOrBlank() -> DiagnosticItem(
                "media_projection",
                "Захват экрана (MediaProjection)",
                DiagStatus.ERROR,
                input.captureError
            )
            else -> DiagnosticItem(
                "media_projection",
                "Захват экрана (MediaProjection)",
                DiagStatus.NEEDS_PERMISSION,
                "Нажмите «Захват экрана» на пульте и подтвердите системный запрос."
            )
        }

        val frameItem = when {
            input.captureActive && input.lastFrameId > 0L -> DiagnosticItem(
                "frame_capture",
                "Получение кадров",
                DiagStatus.WORKING,
                "Последний кадр #${input.lastFrameId}."
            )
            input.captureActive && input.lastFrameId == 0L -> DiagnosticItem(
                "frame_capture",
                "Получение кадров",
                DiagStatus.ERROR,
                "Захват активен, но кадры ещё не поступают."
            )
            else -> DiagnosticItem(
                "frame_capture",
                "Получение кадров",
                DiagStatus.NOT_CHECKED,
                "Запустите MediaProjection для проверки потока кадров."
            )
        }

        val accItem = when {
            input.accessibilityConnected -> DiagnosticItem(
                "accessibility",
                "Служба жестов (AccessibilityService)",
                DiagStatus.WORKING,
                "Сервис подключён и готов к dispatchGesture."
            )
            input.accessibilityEnabledInSettings -> DiagnosticItem(
                "accessibility",
                "Служба жестов (AccessibilityService)",
                DiagStatus.ERROR,
                "Включена в настройках, но не связана системой (выключите и включите снова)."
            )
            else -> DiagnosticItem(
                "accessibility",
                "Служба жестов (AccessibilityService)",
                DiagStatus.NEEDS_PERMISSION,
                "Включите BR Autopilot Gestures в настройках спец. возможностей."
            )
        }

        val backendItem = when {
            !input.backendUrlConfigured -> DiagnosticItem(
                "backend",
                "Сервер Backend / Relay",
                DiagStatus.NOT_CONFIGURED,
                "Укажите HTTPS URL вашего backend в разделе «Настр.»."
            )
            input.backendReachable == true -> DiagnosticItem(
                "backend",
                "Сервер Backend / Relay",
                DiagStatus.WORKING,
                "Ответ /health OK (${input.backendLatencyMs} мс)."
            )
            input.backendReachable == false -> DiagnosticItem(
                "backend",
                "Сервер Backend / Relay",
                DiagStatus.ERROR,
                input.backendError ?: "Backend недоступен."
            )
            else -> DiagnosticItem(
                "backend",
                "Сервер Backend / Relay",
                DiagStatus.NOT_CHECKED,
                "Нажмите «Повторить проверку» для запроса /health."
            )
        }

        val openaiItem = when {
            !input.backendUrlConfigured -> DiagnosticItem(
                "openai",
                "OpenAI API (через backend)",
                DiagStatus.NOT_CONFIGURED,
                "Сначала настройте backend. Ключ OPENAI_API_KEY хранится только на сервере."
            )
            input.backendReachable != true -> DiagnosticItem(
                "openai",
                "OpenAI API (через backend)",
                DiagStatus.NOT_CHECKED,
                "Проверка невозможна, пока backend недоступен."
            )
            input.openaiConfiguredOnBackend == true -> DiagnosticItem(
                "openai",
                "OpenAI API (через backend)",
                DiagStatus.WORKING,
                "Сервер подтвердил наличие OPENAI_API_KEY."
            )
            else -> DiagnosticItem(
                "openai",
                "OpenAI API (через backend)",
                DiagStatus.NOT_CONFIGURED,
                "На сервере не задана переменная окружения OPENAI_API_KEY."
            )
        }

        val internetItem = if (input.internetAvailable) {
            DiagnosticItem("internet", "Интернет-соединение", DiagStatus.WORKING, "Активная сеть с выходом в интернет.")
        } else {
            DiagnosticItem("internet", "Интернет-соединение", DiagStatus.ERROR, "Нет активного подключения к интернету.")
        }

        val loopItem = when {
            input.emergencyStopped -> DiagnosticItem(
                "loop_controller",
                "Автономный цикл (LoopController)",
                DiagStatus.ERROR,
                "Заблокирован аварийной остановкой."
            )
            input.autonomousControllerReady -> DiagnosticItem(
                "loop_controller",
                "Автономный цикл (LoopController)",
                DiagStatus.WORKING,
                "Контроллер инициализирован и готов."
            )
            else -> DiagnosticItem(
                "loop_controller",
                "Автономный цикл (LoopController)",
                DiagStatus.ERROR,
                "Контроллер не готов."
            )
        }

        val storageItem = if (input.storageOk) {
            DiagnosticItem("storage", "Локальное хранилище и настройки", DiagStatus.WORKING, "Чтение/запись прошли успешно.")
        } else {
            DiagnosticItem(
                "storage",
                "Локальное хранилище и настройки",
                DiagStatus.ERROR,
                input.storageError ?: "Ошибка записи в filesDir."
            )
        }

        return listOf(
            captureItem,
            frameItem,
            accItem,
            DiagnosticItem("gesture_tap", "Тест жеста TAP", input.tapTest.status, input.tapTest.detail),
            DiagnosticItem("gesture_swipe", "Тест жеста SWIPE", input.swipeTest.status, input.swipeTest.detail),
            DiagnosticItem("gesture_hold", "Тест жеста HOLD", input.holdTest.status, input.holdTest.detail),
            DiagnosticItem("gesture_drag", "Тест жеста DRAG", input.dragTest.status, input.dragTest.detail),
            DiagnosticItem("gesture_back", "Тест кнопки BACK", input.backTest.status, input.backTest.detail),
            backendItem,
            openaiItem,
            internetItem,
            loopItem,
            storageItem
        )
    }
}
