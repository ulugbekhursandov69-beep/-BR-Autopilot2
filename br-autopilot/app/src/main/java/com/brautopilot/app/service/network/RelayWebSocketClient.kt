package com.brautopilot.app.service.network

import com.brautopilot.app.core.logging.ActionLogger
import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.BridgeConnectionState
import com.brautopilot.app.core.model.RelayEnvelope
import com.brautopilot.app.service.loop.AutonomousLoopController
import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * Outbound encrypted WebSocket client (wss://) connecting the phone to a user-owned
 * HTTPS/WSS relay server that bridges commands from an external AI (ChatGPT).
 *
 * Security rules:
 * - Never opens an inbound internet port on the device.
 * - Requires TLS (wss://) for all non-loopback hosts.
 * - Sends Authorization: Bearer <relayToken>.
 * - Auto-reconnects with exponential backoff on transient drops.
 */
class RelayWebSocketClient(
    private val scope: CoroutineScope,
    private val loopController: AutonomousLoopController,
    private val logger: ActionLogger,
    private val timeProvider: TimeProvider
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val client = OkHttpClient.Builder()
        .pingInterval(20, TimeUnit.SECONDS)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val _state = MutableStateFlow(BridgeConnectionState.STOPPED)
    val state: StateFlow<BridgeConnectionState> = _state.asStateFlow()

    @Volatile
    private var shouldRun = false

    @Volatile
    private var activeSocket: WebSocket? = null

    private var reconnectJob: Job? = null
    private var currentUrl: String = ""
    private var currentToken: String = ""
    private var backoffMs: Long = INITIAL_BACKOFF_MS

    fun isSecureUrlAllowed(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (scheme == "wss") return true
        // Allow plaintext ws:// strictly for local loopback testing
        return scheme == "ws" && (host == "127.0.0.1" || host == "localhost")
    }

    fun connect(url: String, bearerToken: String): Result<Unit> {
        val trimmedUrl = url.trim()
        val trimmedToken = bearerToken.trim()
        if (!isSecureUrlAllowed(trimmedUrl)) {
            val err = "Разрешены только защищённые адреса wss:// (ws:// допустим только для localhost)."
            logger.error("Relay", err)
            _state.value = BridgeConnectionState.ERROR
            return Result.failure(IllegalArgumentException(err))
        }
        if (trimmedToken.isEmpty()) {
            val err = "Не задан Bearer-токен для подключения к relay-серверу."
            logger.error("Relay", err)
            _state.value = BridgeConnectionState.ERROR
            return Result.failure(IllegalArgumentException(err))
        }

        disconnect()
        currentUrl = trimmedUrl
        currentToken = trimmedToken
        shouldRun = true
        backoffMs = INITIAL_BACKOFF_MS
        openSocket()
        return Result.success(Unit)
    }

    fun disconnect() {
        shouldRun = false
        reconnectJob?.cancel()
        reconnectJob = null
        activeSocket?.close(1000, "Client disconnected")
        activeSocket = null
        _state.value = BridgeConnectionState.STOPPED
    }

    fun sendStatusNow() {
        val ws = activeSocket ?: return
        val envelope = RelayEnvelope(
            event = "status",
            status = loopController.buildStatusSnapshot(),
            timestampMs = timeProvider.nowMs()
        )
        ws.send(json.encodeToString(RelayEnvelope.serializer(), envelope))
    }

    private fun openSocket() {
        if (!shouldRun) return
        _state.value = BridgeConnectionState.CONNECTING_RELAY
        logger.info("Relay", "Подключение к relay-серверу...")

        val request = Request.Builder()
            .url(currentUrl)
            .header("Authorization", "Bearer $currentToken")
            .build()

        activeSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                backoffMs = INITIAL_BACKOFF_MS
                _state.value = BridgeConnectionState.CONNECTED_RELAY
                logger.info("Relay", "Подключено к защищённому relay-серверу.")
                sendStatusNow()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                scope.launch {
                    handleIncomingMessage(webSocket, text)
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                logger.warn("Relay", "Соединение закрыто ($code): $reason")
                activeSocket = null
                scheduleReconnectIfNeeded()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                logger.error("Relay", "Ошибка relay-соединения: ${t.message}")
                activeSocket = null
                _state.value = BridgeConnectionState.ERROR
                scheduleReconnectIfNeeded()
            }
        })
    }

    private suspend fun handleIncomingMessage(webSocket: WebSocket, text: String) {
        val command = runCatching {
            val env = json.decodeFromString(RelayEnvelope.serializer(), text)
            env.command
        }.getOrNull() ?: runCatching {
            json.decodeFromString(AgentCommand.serializer(), text)
        }.getOrNull()

        if (command == null) {
            logger.warn("Relay", "Получено неизвестное сообщение от relay-сервера.")
            return
        }

        val result = loopController.executeCommand(command)
        val response = RelayEnvelope(
            event = "result",
            result = result,
            status = result.statusSnapshot,
            timestampMs = timeProvider.nowMs()
        )
        webSocket.send(json.encodeToString(RelayEnvelope.serializer(), response))
    }

    private fun scheduleReconnectIfNeeded() {
        if (!shouldRun) {
            _state.value = BridgeConnectionState.STOPPED
            return
        }
        reconnectJob?.cancel()
        val waitMs = backoffMs
        backoffMs = (backoffMs * 2).coerceAtMost(MAX_BACKOFF_MS)
        _state.value = BridgeConnectionState.CONNECTING_RELAY
        reconnectJob = scope.launch {
            logger.info("Relay", "Повторное подключение к relay через ${waitMs / 1000} с.")
            delay(waitMs)
            openSocket()
        }
    }

    companion object {
        private const val INITIAL_BACKOFF_MS = 1_000L
        private const val MAX_BACKOFF_MS = 30_000L
    }
}
