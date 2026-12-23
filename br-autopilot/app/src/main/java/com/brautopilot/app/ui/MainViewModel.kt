package com.brautopilot.app.ui

import android.app.Application
import android.content.Intent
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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
        val compat = DeviceCompatibility.inspect(app)
        _uiState.value = _uiState.value.copy(
            apiToken = app.tokenManager.getOrCreateApiToken(),
            relayUrl = app.tokenManager.getRelayUrl(),
            relayToken = app.tokenManager.getRelayToken(),
            deviceCompat = compat
        )
    }

    fun refreshDeviceCompat() {
        _uiState.value = _uiState.value.copy(deviceCompat = DeviceCompatibility.inspect(app))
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
                _uiState.value = _uiState.value.copy(captureActive = active)
            }
        }
        viewModelScope.launch {
            AutopilotAccessibilityService.connected.collect { connected ->
                _uiState.value = _uiState.value.copy(accessibilityConnected = connected)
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
                    localServerRunning = app.networkBridge.localServer.isRunning
                )
                delay(1000L)
            }
        }
    }

    fun onMediaProjectionGranted(resultCode: Int, data: Intent) {
        val intent = MediaProjectionCaptureService.createStartIntent(app, resultCode, data)
        app.startForegroundService(intent)
    }

    fun stopCapture() {
        app.startService(MediaProjectionCaptureService.createStopIntent(app))
    }

    fun toggleLocalServer() {
        if (app.networkBridge.localServer.isRunning) {
            app.networkBridge.stopLocalServer()
            setMessage("Локальный API остановлен.")
        } else {
            val res = app.networkBridge.startLocalServer()
            setMessage(
                if (res.isSuccess) "Локальный API запущен на 127.0.0.1:8765."
                else "Ошибка запуска API: ${res.exceptionOrNull()?.message}"
            )
        }
        _uiState.value = _uiState.value.copy(localServerRunning = app.networkBridge.localServer.isRunning)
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
        val rotated = app.tokenManager.rotateApiToken()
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

    private fun setMessage(message: String) {
        _uiState.value = _uiState.value.copy(uiMessage = message)
    }
}
