package com.brautopilot.app.service.network

import com.brautopilot.app.core.logging.ActionLogger
import com.brautopilot.app.core.model.BridgeConnectionState
import com.brautopilot.app.core.rules.GameRuleRepository
import com.brautopilot.app.core.security.TokenManager
import com.brautopilot.app.service.loop.AutonomousLoopController
import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

class NetworkBridgeManager(
    scope: CoroutineScope,
    private val loopController: AutonomousLoopController,
    private val tokenManager: TokenManager,
    private val logger: ActionLogger,
    ruleRepository: GameRuleRepository,
    timeProvider: TimeProvider
) {
    val localServer = LocalControlServer(
        loopController = loopController,
        tokenManager = tokenManager,
        logger = logger,
        ruleRepository = ruleRepository,
        timeProvider = timeProvider
    )

    val relayClient = RelayWebSocketClient(
        scope = scope,
        loopController = loopController,
        logger = logger,
        timeProvider = timeProvider
    )

    init {
        relayClient.state
            .onEach { syncState() }
            .launchIn(scope)
    }

    fun startLocalServer(): Result<Unit> {
        val result = localServer.start()
        syncState()
        return result
    }

    fun stopLocalServer() {
        localServer.stop()
        syncState()
    }

    fun connectRelay(url: String, token: String): Result<Unit> {
        tokenManager.setRelayUrl(url)
        tokenManager.setRelayToken(token)
        val result = relayClient.connect(url, token)
        syncState()
        return result
    }

    fun disconnectRelay() {
        relayClient.disconnect()
        syncState()
    }

    fun shutdownAll() {
        relayClient.disconnect()
        localServer.stop()
        syncState()
    }

    private fun syncState() {
        val relayUrlSet = tokenManager.getRelayUrl().isNotBlank()
        val effectiveRelayState = relayClient.state.value
        val displayState = if (effectiveRelayState == BridgeConnectionState.STOPPED && localServer.isRunning) {
            BridgeConnectionState.LISTENING_LOCAL
        } else {
            effectiveRelayState
        }
        loopController.updateNetworkState(
            localRunning = localServer.isRunning,
            bindAddress = localServer.bindAddress,
            port = localServer.port,
            relayState = displayState,
            relayUrlConfigured = relayUrlSet
        )
    }
}
