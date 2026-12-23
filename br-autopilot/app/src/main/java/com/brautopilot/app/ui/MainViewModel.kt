package com.brautopilot.app.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.brautopilot.app.BRAutopilotApp
import com.brautopilot.app.core.model.ActionLogEntry
import com.brautopilot.app.core.model.BridgeConnectionState
import com.brautopilot.app.core.model.PendingConfirmation
import com.brautopilot.app.core.model.SystemStatusSnapshot
import com.brautopilot.app.core.rules.GameRule
import com.brautopilot.app.core.rules.RuleCategory
import com.brautopilot.app.core.rules.VerifiedAnchor
import com.brautopilot.app.service.accessibility.AutopilotAccessibilityService
import com.brautopilot.app.service.capture.MediaProjectionCaptureService
import com.brautopilot.app.util.DeviceCompatInfo
import com.brautopilot.app.util.DeviceCompatibility
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

data class AutopilotUiState(
    val status: SystemStatusSnapshot? = null,
    val logs: List<ActionLogEntry> = emptyList(),
    val rules: List<GameRule> = emptyList(),
    val pendingConfirmation: PendingConfirmation? = null,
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
    val lastError: String? = null,
    val diagnosticSummary: String? = null,
    val deviceCompat: DeviceCompatInfo? = null,
    val uiMessage: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as BRAutopilotApp

    private val _uiState = MutableStateFlow(AutopilotUiState())
    val uiState: StateFlow<AutopilotUiState> = _uiState.asStateFlow()

    init {
        refreshStaticState()
        observeStreams()
    }

    private fun refreshStaticState() {
        app.refreshDisplayMetrics()
        val compat = DeviceCompatibility.inspect(app)
        val notifGranted = isNotificationPermissionGranted()
        val accEnabled = AutopilotAccessibilityService.isEnabledInSettings(app)
        _uiState.value = _uiState.value.copy(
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
        _uiState.value = _uiState.value.copy(
            lastError = message,
            uiMessage = message
        )
    }

    fun logCaptureInfo(message: String) {
        app.logger.info("MediaProjection", message)
    }

    fun toggleLocalServer() {
        viewModelScope.launch {
            val running = app.networkBridge.localServer.isRunning
            if (running) {
                withContext(Dispatchers.IO) {
                    app.networkBridge.stopLocalServer()
                }
                _uiState.value = _uiState.value.copy(
                    localServerRunning = false,
                    diagnosticSummary = "Локальный API остановлен."
                )
                setMessage("Локальный API остановлен.")
            } else {
                val res = withContext(Dispatchers.IO) {
                    app.networkBridge.startLocalServer()
                }
                val isNowRunning = app.networkBridge.localServer.isRunning
                val err = res.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" }
                _uiState.value = _uiState.value.copy(
                    localServerRunning = isNowRunning,
                    lastError = if (res.isFailure) "Ошибка локального API: $err" else null,
                    diagnosticSummary = if (res.isSuccess) "Локальный API работает на http://127.0.0.1:8765" else null
                )
                setMessage(
                    if (res.isSuccess) "Локальный API запущен на 127.0.0.1:8765."
                    else "Ошибка запуска API: $err"
                )
            }
        }
    }

    fun runDiagnostics() {
        refreshDeviceCompat()
        val s = app.loopController.buildStatusSnapshot()
        val notifOk = isNotificationPermissionGranted()
        val accEnabled = AutopilotAccessibilityService.isEnabledInSettings(app)
        val lines = buildList {
            add("Экран: ${s.screenWidth}×${s.screenHeight}, поворот ${s.rotationDegrees}°, кадр #${s.lastFrameId}")
            add("MediaProjection: ${if (s.captureActive) "АКТИВЕН" else "ВЫКЛ"}")
            add(
                "Accessibility: " + when {
                    s.accessibilityConnected -> "АКТИВЕН"
                    accEnabled -> "ВКЛ в настройках, но НЕ подключён системой"
                    else -> "ВЫКЛ"
                }
            )
            add("Локальный API: ${if (s.localServerRunning) "АКТИВЕН (127.0.0.1:8765)" else "ВЫКЛ"}")
            add("Уведомления: ${if (notifOk) "РАЗРЕШЕНЫ" else "НЕТ РАЗРЕШЕНИЯ"}")
            add("Оптимизация батареи отключена: ${if (_uiState.value.deviceCompat?.isIgnoringBatteryOptimizations == true) "ДА" else "НЕТ"}")
            val err = app.frameBuffer.lastError.value
            if (!err.isNullOrBlank()) add("Последняя ошибка захвата: $err")
        }
        val report = lines.joinToString("\n")
        app.logger.info("Diagnostics", report.replace("\n", " | "))
        _uiState.value = _uiState.value.copy(
            diagnosticSummary = report,
            uiMessage = "Диагностика подсистем выполнена."
        )
    }

    fun testBackGesture() {
        viewModelScope.launch {
            if (!app.gestureExecutor.isConnected()) {
                val enabled = AutopilotAccessibilityService.isEnabledInSettings(app)
                val msg = if (enabled) {
                    "Сервис включён в настройках, но Android/HiOS ещё не подключил его. Отключите и снова включите BR Autopilot Gestures."
                } else {
                    "AccessibilityService выключен. Нажмите «Жесты (Настр.)» и включите BR Autopilot Gestures."
                }
                app.logger.warn("GestureTest", msg)
                _uiState.value = _uiState.value.copy(lastError = msg, uiMessage = msg)
                return@launch
            }
            val result = app.gestureExecutor.pressBack()
            if (result.isSuccess) {
                val msg = "Тест кнопки «Назад» выполнен успешно."
                app.logger.info("GestureTest", msg)
                _uiState.value = _uiState.value.copy(diagnosticSummary = msg, lastError = null, uiMessage = msg)
            } else {
                val msg = "Ошибка теста «Назад»: ${result.exceptionOrNull()?.message}"
                app.logger.error("GestureTest", msg)
                _uiState.value = _uiState.value.copy(lastError = msg, uiMessage = msg)
            }
        }
    }

    fun dismissBanner() {
        app.frameBuffer.setError(null)
        _uiState.value = _uiState.value.copy(lastError = null, diagnosticSummary = null)
    }

    fun connectRelay(url: String, token: String) {
        val res = app.networkBridge.connectRelay(url, token)
        _uiState.value = _uiState.value.copy(
            relayUrl = url.trim(),
            relayToken = token.trim()
        )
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
    }

    fun resetEmergencyStop() {
        app.loopController.resetEmergencyStop()
        setMessage("Блокировка снята. Система готова к работе.")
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
                    requiresUserConfirmation = requiresConfirm
                )
            )
        }
        if (result.isSuccess) {
            app.logger.info("Rules", "Добавлено проверенное правило: $name (${category.name})")
            setMessage("Правило сохранено.")
        } else {
            setMessage(result.exceptionOrNull()?.message ?: "Ошибка сохранения правила.")
        }
    }

    fun deleteRule(id: String) {
        app.ruleRepository.deleteRule(id)
        setMessage("Правило удалено.")
    }

    fun clearLogs() {
        app.logger.clear()
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(uiMessage = null)
    }

    fun maskedToken(): String = app.tokenManager.maskToken(_uiState.value.apiToken)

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
