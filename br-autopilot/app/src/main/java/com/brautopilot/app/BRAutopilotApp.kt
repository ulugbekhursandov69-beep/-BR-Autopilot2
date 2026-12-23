package com.brautopilot.app

import android.app.Application
import com.brautopilot.app.core.logging.ActionLogger
import com.brautopilot.app.core.rules.FileRuleStorage
import com.brautopilot.app.core.rules.GameRuleRepository
import com.brautopilot.app.core.security.KeystoreSecretStore
import com.brautopilot.app.core.security.SafetyGuard
import com.brautopilot.app.core.security.TokenManager
import com.brautopilot.app.service.accessibility.AndroidGestureExecutor
import com.brautopilot.app.service.capture.MediaProjectionCaptureService
import com.brautopilot.app.service.capture.ScreenFrameBuffer
import com.brautopilot.app.service.loop.AutonomousLoopController
import com.brautopilot.app.service.network.NetworkBridgeManager
import com.brautopilot.app.util.SystemTimeProvider
import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class BRAutopilotApp : Application() {
    val timeProvider: TimeProvider = SystemTimeProvider()
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var logger: ActionLogger
        private set
    lateinit var tokenManager: TokenManager
        private set
    lateinit var safetyGuard: SafetyGuard
        private set
    lateinit var ruleRepository: GameRuleRepository
        private set
    lateinit var frameBuffer: ScreenFrameBuffer
        private set
    lateinit var gestureExecutor: AndroidGestureExecutor
        private set
    lateinit var loopController: AutonomousLoopController
        private set
    lateinit var networkBridge: NetworkBridgeManager
        private set

    override fun onCreate() {
        super.onCreate()
        logger = ActionLogger(timeProvider)
        tokenManager = TokenManager(KeystoreSecretStore(this))
        tokenManager.getOrCreateApiToken()
        safetyGuard = SafetyGuard(timeProvider = timeProvider)
        ruleRepository = GameRuleRepository(
            storage = FileRuleStorage(File(filesDir, "verified_rules.json")),
            timeProvider = timeProvider
        )
        frameBuffer = ScreenFrameBuffer()
        gestureExecutor = AndroidGestureExecutor()
        loopController = AutonomousLoopController(
            gestureExecutor = gestureExecutor,
            captureProvider = frameBuffer,
            safetyGuard = safetyGuard,
            logger = logger,
            timeProvider = timeProvider
        )
        networkBridge = NetworkBridgeManager(
            scope = appScope,
            loopController = loopController,
            tokenManager = tokenManager,
            logger = logger,
            ruleRepository = ruleRepository,
            timeProvider = timeProvider
        )
        logger.info("App", "BR Autopilot инициализирован. Ожидание разрешений пользователя.")
    }

    fun triggerEmergencyStop(reason: String) {
        loopController.triggerEmergencyStop(reason)
        runCatching {
            stopService(MediaProjectionCaptureService.createStopIntent(this))
        }
        frameBuffer.setCaptureActive(false)
    }

    override fun onTerminate() {
        networkBridge.shutdownAll()
        super.onTerminate()
    }
}
