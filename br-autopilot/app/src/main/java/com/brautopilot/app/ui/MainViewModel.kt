package com.brautopilot.app.ui

import android.Manifest
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.brautopilot.app.BRAutopilotApp
import com.brautopilot.app.core.ai.DailyBudgetUsage
import com.brautopilot.app.core.diagnostics.DiagStatus
import com.brautopilot.app.core.diagnostics.DiagnosticItem
import com.brautopilot.app.core.diagnostics.DiagnosticsEvaluator
import com.brautopilot.app.core.diagnostics.DiagnosticsInput
import com.brautopilot.app.core.diagnostics.GestureTestRecord
import com.brautopilot.app.core.localai.LocalModelProfile
import com.brautopilot.app.core.localai.ModelDownloadStatus
import com.brautopilot.app.core.model.ActionLogEntry
import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.BridgeConnectionState
import com.brautopilot.app.core.model.CommandStatus
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.PendingConfirmation
import com.brautopilot.app.core.model.SystemStatusSnapshot
import com.brautopilot.app.core.rules.GameRule
import com.brautopilot.app.core.rules.RuleCategory
import com.brautopilot.app.core.rules.VerifiedAnchor
import com.brautopilot.app.core.settings.AppSettings
import com.brautopilot.app.service.accessibility.AutopilotAccessibilityService
import com.brautopilot.app.service.capture.MediaProjectionCaptureService
import com.brautopilot.app.service.loop.LocalAgentStatus
import com.brautopilot.app.util.DeviceCompatInfo
import com.brautopilot.app.util.DeviceCompatibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class GestureLabState(
    val tap: GestureTestRecord = GestureTestRecord(),
    val swipe: GestureTestRecord = GestureTestRecord(),
    val hold: GestureTestRecord = GestureTestRecord(),
    val drag: GestureTestRecord = GestureTestRecord(),
    val back: GestureTestRecord = GestureTestRecord(),
    val wait: GestureTestRecord = GestureTestRecord(),
    val sequence: GestureTestRecord = GestureTestRecord(),
    val running: String? = null
)

data class AutopilotUiState(
    val status: SystemStatusSnapshot? = null,
    val logs: List<ActionLogEntry> = emptyList(),
    val rules: List<GameRule> = emptyList(),
    val pendingConfirmation: PendingConfirmation? = null,
    val settings: AppSettings = AppSettings(),
    val backendToken: String = "",
    val budgetUsage: DailyBudgetUsage = DailyBudgetUsage(dayUtc = ""),
    val backendReachable: Boolean? = null,
    val backendOpenaiConfigured: Boolean? = null,
    val backendLatencyMs: Long = 0L,
    val backendError: String? = null,
    val apiToken: String = "",
    val relayUrl: String = "",
    val relayToken: String = "",
    val showTokenPlaintext: Boolean = false,
    val relayState: BridgeConnectionState = BridgeConnectionState.STOPPED,
    val localServerRunning: Boolean = false,
    val captureActive: Boolean = false,
    val accessibilityConnected: Boolean = false,
    val accessibilityEnabledInSettings: Boolean = false,
    val notificationsGranted: Boolean = true,
    val autonomousRunning: Boolean = false,
    val autonomousGoal: String = "",
    val autonomousStep: Int = 0,
    val lastError: String? = null,
    val diagnosticSummary: String? = null,
    val diagnostics: List<DiagnosticItem> = emptyList(),
    val diagnosticsRunning: Boolean = false,
    val gestureLab: GestureLabState = GestureLabState(),
    val deviceCompat: DeviceCompatInfo? = null,
    val uiMessage: String? = null,
    val localModelStatus: ModelDownloadStatus = ModelDownloadStatus(),
    val localModelReady: Boolean = false,
    val localAgentStatus: LocalAgentStatus = LocalAgentStatus()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BRAutopilotApp

    private val _uiState = MutableStateFlow(AutopilotUiState())
    val uiState: StateFlow<AutopilotUiState> = _uiState.asStateFlow()

    init {
        refreshStaticState()
        observeStreams()
        rebuildDiagnostics()
    }

    private fun refreshStaticState() {
        app.refreshDisplayMetrics()
        val compat = DeviceCompatibility.inspect(app)
        val notifGranted = isNotificationPermissionGranted()
        val accEnabled = AutopilotAccessibilityService.isEnabledInSettings(app)
        val curSettings = app.settingsRepository.current()
        _uiState.value = _uiState.value.copy(
            settings = curSettings,
            backendToken = app.settingsRepository.getBackendToken(),
            budgetUsage = app.budgetTracker.currentUsage(),
            apiToken = runCatching { app.tokenManager.getOrCreateApiToken() }.getOrDefault(""),
            relayUrl = runCatching { app.tokenManager.getRelayUrl() }.getOrDefault(""),
            relayToken = runCatching { app.tokenManager.getRelayToken() }.getOrDefault(""),
            deviceCompat = compat,
            notificationsGranted = notifGranted,
            accessibilityEnabledInSettings = accEnabled,
            status = app.loopController.buildStatusSnapshot()
        )
    }

    fun refreshDeviceCompat() {
        app.refreshDisplayMetrics()
        _uiState.value = _uiState.value.copy(
            deviceCompat = DeviceCompatibility.inspect(app),
            notificationsGranted = isNotificationPermissionGranted(),
            accessibilityEnabledInSettings = AutopilotAccessibilityService.isEnabledInSettings(app),
            status = app.loopController.buildStatusSnapshot()
        )
        rebuildDiagnostics()
    }

    private fun observeStreams() {
        viewModelScope.launch {
            app.logger.entries.collect { entries ->
                _uiState.value = _uiState.value.copy(logs = entries)
            }
        }
        viewModelScope.launch {
            app.ruleRepository.rules.collect { rules ->
                _uiState.value = _uiState.value.copy(rules = rules)
            }
        }
        viewModelScope.launch {
            app.settingsRepository.settings.collect { cfg ->
                app.loopController.setAiBackendConfigured(cfg.backendUrl.isNotBlank())
                _uiState.value = _uiState.value.copy(settings = cfg)
            }
        }
        viewModelScope.launch {
            app.budgetTracker.usage.collect { u ->
                _uiState.value = _uiState.value.copy(budgetUsage = u)
            }
        }
        viewModelScope.launch {
            app.loopController.metrics.collect { m ->
                val local = app.localAgent.status.value
                _uiState.value = _uiState.value.copy(
                    autonomousRunning = local.running || m.autonomousRunning,
                    autonomousGoal = if (local.running) local.goal else m.autonomousGoal,
                    autonomousStep = if (local.running) local.step else m.autonomousStep,
                    status = app.loopController.buildStatusSnapshot()
                )
            }
        }
        viewModelScope.launch {
            app.localModelManager.status.collect { status ->
                _uiState.value = _uiState.value.copy(localModelStatus = status)
            }
        }
        viewModelScope.launch {
            app.localAgent.status.collect { status ->
                _uiState.value = _uiState.value.copy(
                    localAgentStatus = status,
                    autonomousRunning = status.running,
                    autonomousGoal = status.goal,
                    autonomousStep = status.step
                )
            }
        }
        viewModelScope.launch {
            app.loopController.pendingConfirmation.collect { pending ->
                _uiState.value = _uiState.value.copy(pendingConfirmation = pending)
            }
        }
        viewModelScope.launch {
            app.frameBuffer.isCaptureActive.collect { active ->
                _uiState.value = _uiState.value.copy(
                    captureActive = active,
                    status = app.loopController.buildStatusSnapshot()
                )
                rebuildDiagnostics()
            }
        }
        viewModelScope.launch {
            app.frameBuffer.latestFrame.collect {
                _uiState.value = _uiState.value.copy(
                    status = app.loopController.buildStatusSnapshot()
                )
            }
        }
        viewModelScope.launch {
            app.localScreenVision.latest.collect { rebuildDiagnostics() }
        }
        viewModelScope.launch {
            app.frameBuffer.lastError.collect { err ->
                if (!err.isNullOrBlank()) {
                    _uiState.value = _uiState.value.copy(lastError = err)
                }
            }
        }
        viewModelScope.launch {
            AutopilotAccessibilityService.connected.collect { connected ->
                _uiState.value = _uiState.value.copy(
                    accessibilityConnected = connected,
                    accessibilityEnabledInSettings = AutopilotAccessibilityService.isEnabledInSettings(app),
                    status = app.loopController.buildStatusSnapshot()
                )
                rebuildDiagnostics()
            }
        }
        viewModelScope.launch {
            app.networkBridge.relayClient.state.collect { state ->
                _uiState.value = _uiState.value.copy(relayState = state)
            }
        }
        viewModelScope.launch {
            while (true) {
                _uiState.value = _uiState.value.copy(
                    status = app.loopController.buildStatusSnapshot(),
                    localServerRunning = app.networkBridge.localServer.isRunning,
                    accessibilityEnabledInSettings = AutopilotAccessibilityService.isEnabledInSettings(app)
                )
                delay(1000L)
            }
        }
    }

    fun onMediaProjectionGranted(resultCode: Int, data: Intent) {
        _uiState.value = _uiState.value.copy(lastError = null)
        app.logger.info("MediaProjection", "Разрешение получено, запуск foreground service...")
        runCatching {
            val intent = MediaProjectionCaptureService.createStartIntent(app, resultCode, data)
            ContextCompat.startForegroundService(app, intent)
        }.onSuccess {
            setMessage("Разрешение получено. Запуск захвата экрана...")
        }.onFailure { ex ->
            reportCaptureError("Не удалось запустить сервис захвата: ${ex.javaClass.simpleName}: ${ex.message}")
        }
    }

    fun stopCapture() {
        runCatching {
            app.startService(MediaProjectionCaptureService.createStopIntent(app))
        }.onFailure { ex ->
            app.logger.warn("MediaProjection", "Остановка сервиса: ${ex.message}")
        }
        app.frameBuffer.setCaptureActive(false)
        setMessage("Захват экрана остановлен.")
    }

    fun reportCaptureError(message: String) {
        app.frameBuffer.setError(message)
        app.logger.error("MediaProjection", message)
        _uiState.value = _uiState.value.copy(lastError = message, uiMessage = message)
        rebuildDiagnostics()
    }

    fun logCaptureInfo(message: String) {
        app.logger.info("MediaProjection", message)
    }

    fun selectLocalModel(profile: LocalModelProfile) {
        viewModelScope.launch {
            app.localAgent.stop("Переключение модели")
            if (app.localVisionEngine.isReady()) {
                runCatching { app.localVisionEngine.close() }
            }
            val selected = app.localModelManager.selectProfile(profile)
            if (selected.isSuccess) {
                _uiState.value = _uiState.value.copy(localModelReady = false)
                setMessage("Выбрана модель: ${profile.title}. Нажми «Скачать и запустить».")
            } else {
                setMessage(selected.exceptionOrNull()?.message ?: "Не удалось выбрать модель.")
            }
        }
    }

    fun downloadAndInitializeLocalModel() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(lastError = null)
            try {
                var profile = app.localModelManager.currentProfile()
                var beforeDownload = app.deviceLoadMonitor.snapshot()
                val qwenMinimumRamBytes = 4_500L * 1024L * 1024L
                if (profile == LocalModelProfile.QWEN2_VL_2B &&
                    (beforeDownload.availableRamBytes < qwenMinimumRamBytes || beforeDownload.lowMemory)
                ) {
                    app.localModelManager.selectProfile(LocalModelProfile.SMOLVLM2_500M).getOrThrow()
                    profile = LocalModelProfile.SMOLVLM2_500M
                    beforeDownload = app.deviceLoadMonitor.snapshot()
                    setMessage("Свободной RAM недостаточно для Qwen 2B. Автоматически выбрана компактная SmolVLM2-500M.")
                }
                val minimumRamBytes = when (profile) {
                    LocalModelProfile.QWEN2_VL_2B -> qwenMinimumRamBytes
                    LocalModelProfile.SMOLVLM2_500M -> 1_500L * 1024L * 1024L
                }
                if (beforeDownload.availableRamBytes < minimumRamBytes || beforeDownload.lowMemory) {
                    throw IllegalStateException(
                        "Недостаточно свободной RAM для ${profile.title}: доступно ${beforeDownload.availableRamBytes / 1_048_576} МБ, требуется ориентировочно ${minimumRamBytes / 1_048_576} МБ."
                    )
                }
                setMessage("Подготовка ${profile.title}. Первый запуск скачает ${profile.sizeBytes / 1_048_576} МБ.")
                var modelFile = app.localModelManager.ensureModel()
                var beforeInference = app.deviceLoadMonitor.snapshot()
                if (profile == LocalModelProfile.QWEN2_VL_2B &&
                    (beforeInference.availableRamBytes < qwenMinimumRamBytes || beforeInference.lowMemory)
                ) {
                    app.localModelManager.selectProfile(LocalModelProfile.SMOLVLM2_500M).getOrThrow()
                    profile = LocalModelProfile.SMOLVLM2_500M
                    setMessage("После загрузки Qwen осталось мало RAM. Переключаюсь на SmolVLM2-500M.")
                    modelFile = app.localModelManager.ensureModel()
                    beforeInference = app.deviceLoadMonitor.snapshot()
                }
                val activeMinimumRamBytes = if (profile == LocalModelProfile.QWEN2_VL_2B) {
                    qwenMinimumRamBytes
                } else {
                    1_500L * 1024L * 1024L
                }
                if (beforeInference.availableRamBytes < activeMinimumRamBytes || beforeInference.lowMemory) {
                    throw IllegalStateException(
                        "Запуск отложен: свободной RAM осталось ${beforeInference.availableRamBytes / 1_048_576} МБ; для ${profile.title} требуется ориентировочно ${activeMinimumRamBytes / 1_048_576} МБ."
                    )
                }
                app.localVisionEngine.initialize(modelFile)
                _uiState.value = _uiState.value.copy(localModelReady = true)
                app.logger.info("LocalAI", "${profile.title}: SHA-256 проверен, LiteRT-LM engine инициализирован (CPU).")
                setMessage("Локальный ИИ готов. Интернет для дальнейшего анализа не требуется.")
            } catch (error: Throwable) {
                val message = error.message ?: error.javaClass.simpleName
                _uiState.value = _uiState.value.copy(localModelReady = false, lastError = message)
                app.logger.error("LocalAI", "Не удалось подготовить локальную модель: $message")
                setMessage("Ошибка локальной модели: $message")
            }
        }
    }

    fun startLocalAgent(goal: String) {
        val result = app.localAgent.start(app.appScope, goal)
        if (result.isSuccess) {
            _uiState.value = _uiState.value.copy(lastError = null)
            app.logger.info("LocalAI", "Запущен локальный автономный агент. Цель: $goal")
            setMessage("Локальный автономный агент запущен.")
        } else {
            val message = result.exceptionOrNull()?.message ?: "Не удалось запустить локального агента."
            _uiState.value = _uiState.value.copy(lastError = message)
            setMessage(message)
        }
    }

    fun stopLocalAgent() {
        app.localAgent.stop("Остановлено пользователем")
        setMessage("Локальный агент остановлен.")
    }

    fun startAutonomousMode(goal: String) = startLocalAgent(goal)

    fun stopAutonomousMode() {
        stopLocalAgent()
        app.loopController.stopAutonomousLoop("Остановлено пользователем с пульта")
    }

    fun toggleLocalServer() {
        viewModelScope.launch {
            val running = app.networkBridge.localServer.isRunning
            if (running) {
                withContext(Dispatchers.IO) { app.networkBridge.stopLocalServer() }
                _uiState.value = _uiState.value.copy(localServerRunning = false)
                setMessage("Локальный API остановлен.")
            } else {
                val res = withContext(Dispatchers.IO) { app.networkBridge.startLocalServer() }
                val isNowRunning = app.networkBridge.localServer.isRunning
                val err = res.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
                _uiState.value = _uiState.value.copy(
                    localServerRunning = isNowRunning,
                    lastError = if (res.isFailure) "Ошибка локального API: $err" else null
                )
                setMessage(
                    if (res.isSuccess) "Локальный API запущен на 127.0.0.1:8765."
                    else "Ошибка запуска API: $err"
                )
            }
        }
    }

    fun runFullDiagnostics() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(diagnosticsRunning = true)
            refreshDeviceCompat()

            val cfg = app.settingsRepository.current()
            val token = app.settingsRepository.getBackendToken()
            var reachable: Boolean? = null
            var openaiOk: Boolean? = null
            var latency = 0L
            var backendErr: String? = null

            if (cfg.backendUrl.isNotBlank()) {
                val health = app.backendAiClient.checkHealth(cfg.backendUrl, token)
                reachable = health.reachable
                openaiOk = health.openaiConfigured
                latency = health.latencyMs
                backendErr = health.error
            }

            val (storageOk, storageErr) = withContext(Dispatchers.IO) { checkStorageProbe() }
            _uiState.value = _uiState.value.copy(
                backendReachable = reachable,
                backendOpenaiConfigured = openaiOk,
                backendLatencyMs = latency,
                backendError = backendErr,
                diagnosticsRunning = false
            )
            val items = evaluateDiagnostics(storageOk, storageErr)
            _uiState.value = _uiState.value.copy(
                diagnostics = items,
                diagnosticSummary = items.joinToString("\n") { "• ${it.title}: ${it.status.labelRu}" },
                uiMessage = "Полная диагностика (13 пунктов) завершена."
            )
            app.logger.info(
                "Diagnostics",
                "OK=${items.count { it.status == DiagStatus.WORKING }}/${items.size}, " +
                    "Ошибок=${items.count { it.status == DiagStatus.ERROR }}"
            )
        }
    }

    fun runDiagnostics() = runFullDiagnostics()

    fun runGestureTest(kind: CommandType) {
        viewModelScope.launch {
            val lab = _uiState.value.gestureLab
            if (kind != CommandType.WAIT && !app.gestureExecutor.isConnected()) {
                val enabled = AutopilotAccessibilityService.isEnabledInSettings(app)
                val msg = if (enabled) {
                    "Сервис включён в настройках, но система ещё не связала его. Выключите и снова включите BR Autopilot Gestures."
                } else {
                    "AccessibilityService выключен. Включите BR Autopilot Gestures в настройках."
                }
                val failRecord = GestureTestRecord(DiagStatus.NEEDS_PERMISSION, msg)
                _uiState.value = _uiState.value.copy(
                    gestureLab = updateLabRecord(lab, kind, failRecord),
                    lastError = msg,
                    uiMessage = msg
                )
                rebuildDiagnostics()
                return@launch
            }

            _uiState.value = _uiState.value.copy(gestureLab = lab.copy(running = kind.name))
            val testCmd = when (kind) {
                CommandType.TAP -> AgentCommand(type = CommandType.TAP, x = 0.5, y = 0.5, durationMs = 60L, note = "Test Lab TAP")
                CommandType.SWIPE -> AgentCommand(type = CommandType.SWIPE, x1 = 0.5, y1 = 0.65, x2 = 0.5, y2 = 0.35, durationMs = 350L, note = "Test Lab SWIPE")
                CommandType.HOLD -> AgentCommand(type = CommandType.HOLD, x = 0.5, y = 0.5, durationMs = 650L, note = "Test Lab HOLD")
                CommandType.DRAG -> AgentCommand(type = CommandType.DRAG, x1 = 0.35, y1 = 0.55, x2 = 0.65, y2 = 0.55, holdBeforeDragMs = 280L, durationMs = 500L, note = "Test Lab DRAG")
                CommandType.BACK -> AgentCommand(type = CommandType.BACK, note = "Test Lab BACK")
                CommandType.WAIT -> AgentCommand(type = CommandType.WAIT, durationMs = 400L, note = "Test Lab WAIT")
                CommandType.SEQUENCE -> AgentCommand(
                    type = CommandType.SEQUENCE,
                    steps = listOf(
                        AgentCommand(type = CommandType.WAIT, durationMs = 150L),
                        AgentCommand(type = CommandType.TAP, x = 0.5, y = 0.5, durationMs = 50L),
                        AgentCommand(type = CommandType.WAIT, durationMs = 150L),
                        AgentCommand(type = CommandType.SWIPE, x1 = 0.45, y1 = 0.55, x2 = 0.55, y2 = 0.55, durationMs = 250L)
                    ),
                    note = "Test Lab SEQUENCE"
                )
                else -> return@launch
            }

            val result = app.loopController.executeCommand(testCmd)
            val record = if (result.status == CommandStatus.OK) {
                val verif = when (result.screenChanged) {
                    true -> "callback OK, кадр изменился (${result.durationMs} мс)"
                    false -> "callback OK, кадр без изменений (${result.durationMs} мс)"
                    null -> "callback OK, проверка кадра недоступна (${result.durationMs} мс)"
                }
                GestureTestRecord(DiagStatus.WORKING, verif)
            } else {
                GestureTestRecord(DiagStatus.ERROR, result.message)
            }

            _uiState.value = _uiState.value.copy(
                gestureLab = updateLabRecord(_uiState.value.gestureLab, kind, record).copy(running = null),
                lastError = if (result.status == CommandStatus.OK) null else result.message,
                uiMessage = "Тест ${kind.name}: ${record.status.labelRu}"
            )
            rebuildDiagnostics()
        }
    }

    fun testBackGesture() = runGestureTest(CommandType.BACK)

    fun saveSettings(next: AppSettings, backendToken: String) {
        val clean = next.sanitized()
        app.settingsRepository.update(clean)
        app.settingsRepository.setBackendToken(backendToken)
        app.safetyGuard.updateConfig(
            maxConsecutiveUnchangedActions = clean.stuckThreshold,
            requireConfirmationForDangerous = clean.requireDangerousConfirm
        )
        app.loopController.setAiBackendConfigured(clean.backendUrl.isNotBlank())
        _uiState.value = _uiState.value.copy(
            settings = clean,
            backendToken = backendToken.trim(),
            backendReachable = null,
            backendOpenaiConfigured = null
        )
        app.logger.info("Settings", "Настройки сохранены (модель=${clean.modelName}, лимит=${clean.maxDailyRequests} запр./${'$'}${clean.maxDailyCostUsd}).")
        setMessage("Настройки сохранены.")
        rebuildDiagnostics()
    }

    fun resetBudgetToday() {
        app.budgetTracker.resetToday()
        setMessage("Дневной счётчик API сброшен.")
    }

    fun dismissBanner() {
        app.frameBuffer.setError(null)
        _uiState.value = _uiState.value.copy(lastError = null, diagnosticSummary = null)
    }

    fun connectRelay(url: String, token: String) {
        val res = app.networkBridge.connectRelay(url, token)
        _uiState.value = _uiState.value.copy(relayUrl = url.trim(), relayToken = token.trim())
        setMessage(
            if (res.isSuccess) "Подключение к WSS relay запущено."
            else res.exceptionOrNull()?.message ?: "Не удалось подключиться к relay."
        )
    }

    fun disconnectRelay() {
        app.networkBridge.disconnectRelay()
        setMessage("Relay отключён.")
    }

    fun rotateApiToken() {
        val rotated = runCatching { app.tokenManager.rotateApiToken() }.getOrElse { ex ->
            setMessage("Ошибка перевыпуска токена: ${ex.message}")
            return
        }
        _uiState.value = _uiState.value.copy(apiToken = rotated)
        app.logger.info("Security", "API-токен перевыпущен и сохранён в Android Keystore.")
        setMessage("Новый API-токен создан.")
    }

    fun toggleTokenVisibility() {
        _uiState.value = _uiState.value.copy(showTokenPlaintext = !_uiState.value.showTokenPlaintext)
    }

    fun triggerEmergencyStop() {
        app.triggerEmergencyStop("Ручная кнопка аварийной остановки")
        setMessage("Аварийная остановка активирована.")
        rebuildDiagnostics()
    }

    fun resetEmergencyStop() {
        app.loopController.resetEmergencyStop()
        setMessage("Блокировка снята. Система готова к работе.")
        rebuildDiagnostics()
    }

    fun approvePendingCommand() {
        viewModelScope.launch {
            val result = app.loopController.approvePendingConfirmation()
            setMessage(result?.message ?: "Нет ожидающей команды.")
        }
    }

    fun rejectPendingCommand() {
        app.loopController.rejectPendingConfirmation()
        setMessage("Команда отклонена.")
    }

    fun addVerifiedRule(
        category: RuleCategory,
        name: String,
        description: String,
        anchorLabel: String,
        normXText: String,
        normYText: String,
        requiresConfirm: Boolean
    ) {
        val nx = normXText.replace(",", ".").toDoubleOrNull()
        val ny = normYText.replace(",", ".").toDoubleOrNull()
        if (name.isBlank()) {
            setMessage("Введите название правила.")
            return
        }
        val anchors = if (nx != null && ny != null) {
            listOf(VerifiedAnchor(anchorLabel.ifBlank { "point" }, nx, ny))
        } else {
            emptyList()
        }
        val result = runCatching {
            app.ruleRepository.upsertRule(
                GameRule(
                    id = UUID.randomUUID().toString(),
                    category = category,
                    name = name.trim(),
                    description = description.trim(),
                    anchors = anchors,
                    verified = true,
                    requiresUserConfirmation = requiresConfirm,
                    confidence = 0.65,
                    attempts = 1,
                    successes = 1,
                    lastVerifiedAtMs = System.currentTimeMillis()
                )
            )
        }
        if (result.isSuccess) {
            app.logger.info("Rules", "Добавлено правило: $name (${category.labelRu})")
            setMessage("Правило сохранено.")
        } else {
            setMessage(result.exceptionOrNull()?.message ?: "Ошибка сохранения правила.")
        }
    }

    fun deleteRule(id: String) {
        app.ruleRepository.deleteRule(id)
        setMessage("Правило удалено.")
    }

    fun clearLogs() = app.logger.clear()

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(uiMessage = null)
    }

    fun maskedToken(): String = app.tokenManager.maskToken(_uiState.value.apiToken)

    private fun updateLabRecord(lab: GestureLabState, kind: CommandType, rec: GestureTestRecord): GestureLabState =
        when (kind) {
            CommandType.TAP -> lab.copy(tap = rec)
            CommandType.SWIPE -> lab.copy(swipe = rec)
            CommandType.HOLD -> lab.copy(hold = rec)
            CommandType.DRAG -> lab.copy(drag = rec)
            CommandType.BACK -> lab.copy(back = rec)
            CommandType.WAIT -> lab.copy(wait = rec)
            CommandType.SEQUENCE -> lab.copy(sequence = rec)
            else -> lab
        }

    private fun rebuildDiagnostics() {
        val items = evaluateDiagnostics(storageOk = true, storageErr = null)
        _uiState.value = _uiState.value.copy(diagnostics = items)
    }

    private fun evaluateDiagnostics(storageOk: Boolean, storageErr: String?): List<DiagnosticItem> {
        val s = app.loopController.buildStatusSnapshot()
        val u = _uiState.value
        val base = DiagnosticsEvaluator.evaluate(
            DiagnosticsInput(
                captureActive = s.captureActive,
                lastFrameId = s.lastFrameId,
                captureError = app.frameBuffer.lastError.value,
                accessibilityConnected = s.accessibilityConnected,
                accessibilityEnabledInSettings = AutopilotAccessibilityService.isEnabledInSettings(app),
                tapTest = u.gestureLab.tap,
                swipeTest = u.gestureLab.swipe,
                holdTest = u.gestureLab.hold,
                dragTest = u.gestureLab.drag,
                backTest = u.gestureLab.back,
                backendUrlConfigured = app.settingsRepository.current().backendUrl.isNotBlank(),
                backendReachable = u.backendReachable,
                backendError = u.backendError,
                backendLatencyMs = u.backendLatencyMs,
                openaiConfiguredOnBackend = u.backendOpenaiConfigured,
                internetAvailable = isInternetAvailable(),
                autonomousControllerReady = true,
                emergencyStopped = s.emergencyStopped,
                storageOk = storageOk,
                storageError = storageErr
            )
        )
        val modelStatus = app.localModelManager.status.value
        val visionReady = app.localVisionEngine.isReady()
        val modelItem = DiagnosticItem(
            id = "local_model_runtime",
            title = "Локальная VLM / LiteRT-LM",
            status = when {
                visionReady -> DiagStatus.WORKING
                modelStatus.state == com.brautopilot.app.core.localai.ModelState.FAILED -> DiagStatus.ERROR
                else -> DiagStatus.NOT_CONFIGURED
            },
            detail = when {
                visionReady -> "${modelStatus.profile.title}: runtime инициализирован на CPU."
                else -> modelStatus.message
            }
        )
        val ocrStatus = app.localScreenVision.latest.value
        val ocrItem = DiagnosticItem(
            id = "local_ocr",
            title = "Локальный OCR",
            status = when {
                ocrStatus == null -> DiagStatus.NOT_CHECKED
                ocrStatus.error != null -> DiagStatus.ERROR
                else -> DiagStatus.WORKING
            },
            detail = when {
                ocrStatus == null -> "Bundled ML Kit ожидает первый кадр от локального агента."
                ocrStatus.error != null -> "Кадр #${ocrStatus.frameId}: ${ocrStatus.error}"
                else -> "Кадр #${ocrStatus.frameId}: ${ocrStatus.blockCount} блоков; ML Kit Latin + Tesseract Russian: ${if (ocrStatus.russianOcrReady) "готов" else ocrStatus.warning ?: "ожидание"}."
            }
        )
        val agentStatus = app.localAgent.status.value
        val agentItem = DiagnosticItem(
            id = "local_agent",
            title = "Локальный автономный агент",
            status = when {
                agentStatus.running -> DiagStatus.WORKING
                !agentStatus.error.isNullOrBlank() -> DiagStatus.ERROR
                else -> DiagStatus.NOT_CONFIGURED
            },
            detail = if (agentStatus.running) {
                "Фаза: ${agentStatus.phase}; шаг ${agentStatus.step}; последний inference ${agentStatus.lastInferenceMs} мс."
            } else {
                agentStatus.error ?: "Агент не запущен. Backend для локального режима не требуется."
            }
        )
        return base + listOf(modelItem, ocrItem, agentItem)
    }

    private fun checkStorageProbe(): Pair<Boolean, String?> = runCatching {
        val probe = File(app.filesDir, ".diag_probe")
        probe.writeText("ok")
        val content = probe.readText()
        probe.delete()
        if (content != "ok") error("Несовпадение тестовой записи")
        true to null
    }.getOrElse { ex -> false to (ex.message ?: ex.javaClass.simpleName) }

    private fun isInternetAvailable(): Boolean = runCatching {
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(false)

    private fun isNotificationPermissionGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun setMessage(message: String) {
        _uiState.value = _uiState.value.copy(uiMessage = message)
    }
}
