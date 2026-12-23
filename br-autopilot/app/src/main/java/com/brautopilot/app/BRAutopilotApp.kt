package com.brautopilot.app

import android.app.Application
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Surface
import android.view.WindowManager
import com.brautopilot.app.core.ai.ApiBudgetTracker
import com.brautopilot.app.core.ai.BackendAiClient
import com.brautopilot.app.core.ai.FileBudgetStorage
import com.brautopilot.app.core.logging.ActionLogger
import com.brautopilot.app.core.localai.DeviceLoadMonitor
import com.brautopilot.app.core.localai.LocalDecisionEngine
import com.brautopilot.app.core.localai.LocalExperienceStore
import com.brautopilot.app.core.localai.LocalModelManager
import com.brautopilot.app.core.vision.LocalOcrSnapshot
import com.brautopilot.app.core.vision.LocalScreenVision
import com.brautopilot.app.core.localai.LocalVisionEngine
import com.brautopilot.app.core.rules.FileRuleStorage
import com.brautopilot.app.core.rules.GameRuleRepository
import com.brautopilot.app.core.security.KeystoreSecretStore
import com.brautopilot.app.core.security.SafetyGuard
import com.brautopilot.app.core.security.TokenManager
import com.brautopilot.app.core.settings.SettingsRepository
import com.brautopilot.app.service.accessibility.AndroidGestureExecutor
import com.brautopilot.app.service.capture.MediaProjectionCaptureService
import com.brautopilot.app.service.capture.ScreenFrameBuffer
import com.brautopilot.app.service.loop.AutonomousLoopController
import com.brautopilot.app.service.loop.FileLoopProgressStorage
import com.brautopilot.app.service.loop.LocalAutonomousAgent
import com.brautopilot.app.service.network.NetworkBridgeManager
import com.brautopilot.app.util.SystemTimeProvider
import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File

class BRAutopilotApp : Application() {
    val timeProvider: TimeProvider = SystemTimeProvider()
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var logger: ActionLogger
        private set
    lateinit var secretStore: KeystoreSecretStore
        private set
    lateinit var tokenManager: TokenManager
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var budgetTracker: ApiBudgetTracker
        private set
    lateinit var backendAiClient: BackendAiClient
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
    lateinit var localModelManager: LocalModelManager
        private set
    lateinit var localVisionEngine: LocalVisionEngine
        private set
    lateinit var localAgent: LocalAutonomousAgent
        private set
    lateinit var localExperienceStore: LocalExperienceStore
        private set
    lateinit var localScreenVision: LocalScreenVision
        private set
    val latestLocalOcr = MutableStateFlow<LocalOcrSnapshot?>(null)
    lateinit var deviceLoadMonitor: DeviceLoadMonitor
        private set

    override fun onCreate() {
        super.onCreate()
        logger = ActionLogger(timeProvider)
        secretStore = KeystoreSecretStore(this)
        tokenManager = TokenManager(secretStore)
        runCatching { tokenManager.getOrCreateApiToken() }
            .onFailure { ex ->
                logger.error("Security", "Ошибка инициализации Android Keystore: ${ex.javaClass.simpleName}: ${ex.message}")
            }
        settingsRepository = SettingsRepository(this, secretStore)
        budgetTracker = ApiBudgetTracker(
            storage = FileBudgetStorage(File(filesDir, "ai_budget.json")),
            timeProvider = timeProvider
        )
        backendAiClient = BackendAiClient()
        safetyGuard = SafetyGuard(timeProvider = timeProvider).apply {
            val s = settingsRepository.current()
            updateConfig(
                maxConsecutiveUnchangedActions = s.stuckThreshold,
                requireConfirmationForDangerous = s.requireDangerousConfirm
            )
        }
        ruleRepository = GameRuleRepository(
            storage = FileRuleStorage(File(filesDir, "verified_rules.json")),
            timeProvider = timeProvider
        )
        frameBuffer = ScreenFrameBuffer()
        localScreenVision = LocalScreenVision()
        appScope.launch {
            var lastOcrAtMs = 0L
            frameBuffer.latestFrame.collect { frame ->
                if (frame != null && frame.capturedAtMs - lastOcrAtMs >= 1_500L) {
                    lastOcrAtMs = frame.capturedAtMs
                    runCatching { localScreenVision.recognize(frame) }
                        .onSuccess { latestLocalOcr.value = it }
                        .onFailure { error ->
                            latestLocalOcr.value = LocalOcrSnapshot(
                                frameId = frame.frameId,
                                processedAtMs = timeProvider.nowMs(),
                                error = error.message ?: error.javaClass.simpleName
                            )
                            logger.warn("LocalOCR", "Ошибка локального OCR: ${error.message}")
                        }
                }
            }
        }
        refreshDisplayMetrics()
        gestureExecutor = AndroidGestureExecutor()
        loopController = AutonomousLoopController(
            gestureExecutor = gestureExecutor,
            captureProvider = frameBuffer,
            safetyGuard = safetyGuard,
            logger = logger,
            timeProvider = timeProvider,
            progressStorage = FileLoopProgressStorage(File(filesDir, "loop_progress.json"))
        )
        loopController.setAiBackendConfigured(settingsRepository.current().backendUrl.isNotBlank())
        localModelManager = LocalModelManager(filesDir)
        localVisionEngine = LocalVisionEngine(this)
        localExperienceStore = LocalExperienceStore(this)
        deviceLoadMonitor = DeviceLoadMonitor(this)
        localAgent = LocalAutonomousAgent(
            capture = frameBuffer,
            gestures = gestureExecutor,
            loopController = loopController,
            safetyGuard = safetyGuard,
            vision = localVisionEngine,
            decisionEngine = LocalDecisionEngine(),
            memory = localExperienceStore,
            ocr = localScreenVision,
            loadMonitor = deviceLoadMonitor
        )
        networkBridge = NetworkBridgeManager(
            scope = appScope,
            loopController = loopController,
            tokenManager = tokenManager,
            logger = logger,
            ruleRepository = ruleRepository,
            timeProvider = timeProvider
        )
        logger.info("App", "BR AUTOPILOT ULTIMATE v3.0.0 (SALAM_BRAT GAMES) инициализирован.")
    }

    /**
     * Populates real device screen metrics immediately (even before MediaProjection starts)
     * so the UI does not show 0x0.
     */
    fun refreshDisplayMetrics() {
        runCatching {
            val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val (width, height) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = wm.maximumWindowMetrics.bounds
                bounds.width() to bounds.height()
            } else {
                val dm = resources.displayMetrics
                dm.widthPixels to dm.heightPixels
            }
            val displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
            val rotation = when (displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation) {
                Surface.ROTATION_90 -> 90
                Surface.ROTATION_180 -> 180
                Surface.ROTATION_270 -> 270
                else -> 0
            }
            frameBuffer.updateMetrics(width, height, rotation)
        }
    }

    fun triggerEmergencyStop(reason: String) {
        loopController.triggerEmergencyStop(reason)
        runCatching {
            stopService(MediaProjectionCaptureService.createStopIntent(this))
        }
        frameBuffer.setCaptureActive(false)
    }

    override fun onTerminate() {
        localAgent.stop("Завершение приложения")
        loopController.stopAutonomousLoop("Завершение приложения")
        runCatching { localScreenVision.close() }
        appScope.launch { runCatching { localVisionEngine.shutdown() } }
        networkBridge.shutdownAll()
        super.onTerminate()
    }
}
