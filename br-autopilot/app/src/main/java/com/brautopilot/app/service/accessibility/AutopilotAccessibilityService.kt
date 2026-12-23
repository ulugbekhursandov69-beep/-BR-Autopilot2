package com.brautopilot.app.service.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import com.brautopilot.app.BRAutopilotApp
import com.brautopilot.app.core.geometry.ScreenBounds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * AccessibilityService providing real gesture execution (tap, multi-tap, swipe, drag, hold, back).
 * Completion is strictly tied to Android GestureResultCallback.onCompleted / onCancelled.
 */
class AutopilotAccessibilityService : AccessibilityService() {
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _connected.value = true
        (application as? BRAutopilotApp)?.logger?.info(
            "Accessibility",
            "AccessibilityService подключён и готов к выполнению жестов."
        )
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Deliberately minimal: visual perception comes from user-approved MediaProjection frames.
    }

    override fun onInterrupt() {
        (application as? BRAutopilotApp)?.logger?.warn(
            "Accessibility",
            "AccessibilityService прерван системой."
        )
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        _connected.value = false
        instance = null
        (application as? BRAutopilotApp)?.logger?.warn(
            "Accessibility",
            "AccessibilityService отключён."
        )
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        _connected.value = false
        instance = null
        super.onDestroy()
    }

    fun getCurrentScreenBounds(): ScreenBounds {
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            ScreenBounds(bounds.width(), bounds.height())
        } else {
            val dm = resources.displayMetrics
            ScreenBounds(dm.widthPixels, dm.heightPixels)
        }
    }

    suspend fun dispatchPathGesture(path: Path, durationMs: Long): Result<Unit> {
        val clampedDuration = durationMs.coerceIn(20L, 60_000L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, clampedDuration)
        return dispatchStroke(stroke)
    }

    /**
     * Performs a real hold-then-move drag gesture using continued strokes (Android 8+/API 26+).
     * Reports success ONLY after the second stroke finishes via onCompleted.
     */
    suspend fun dispatchDragGesture(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        holdBeforeDragMs: Long,
        moveDurationMs: Long
    ): Result<Unit> {
        val holdClamped = holdBeforeDragMs.coerceIn(20L, 2_000L)
        val moveClamped = moveDurationMs.coerceIn(20L, 5_000L)

        val holdPath = Path().apply { moveTo(x1, y1) }
        val holdStroke = GestureDescription.StrokeDescription(holdPath, 0L, holdClamped, true)
        val holdResult = dispatchStroke(holdStroke)
        if (holdResult.isFailure) return holdResult

        val movePath = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val moveStroke = holdStroke.continueStroke(movePath, 0L, moveClamped, false)
        return dispatchStroke(moveStroke)
    }

    private suspend fun dispatchStroke(stroke: GestureDescription.StrokeDescription): Result<Unit> {
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        return suspendCancellableCoroutine { continuation ->
            val dispatched = runCatching {
                dispatchGesture(
                    gesture,
                    object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            if (continuation.isActive) continuation.resume(Result.success(Unit))
                        }

                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            if (continuation.isActive) {
                                continuation.resume(Result.failure(IllegalStateException("Жест отменён системой")))
                            }
                        }
                    },
                    mainHandler
                )
            }.getOrElse { ex ->
                if (continuation.isActive) {
                    continuation.resume(Result.failure(ex))
                }
                return@suspendCancellableCoroutine
            }

            if (!dispatched && continuation.isActive) {
                continuation.resume(Result.failure(IllegalStateException("Не удалось отправить жест в AccessibilityService")))
            }
        }
    }

    companion object {
        @Volatile
        private var instance: AutopilotAccessibilityService? = null

        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected.asStateFlow()

        fun getInstance(): AutopilotAccessibilityService? = instance

        /**
         * Distinguishes "enabled in Android Settings" from "actually bound and running".
         * Helpful on TECNO / HiOS where battery optimization can delay or kill service binding.
         */
        fun isEnabledInSettings(context: Context): Boolean {
            val expectedComponent = ComponentName(context, AutopilotAccessibilityService::class.java)
            val enabledServices = runCatching {
                Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
                )
            }.getOrNull() ?: return false

            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                val component = ComponentName.unflattenFromString(splitter.next())
                if (component == expectedComponent) return true
            }
            return false
        }
    }
}

class AndroidGestureExecutor : GestureExecutor {
    override fun isConnected(): Boolean = AutopilotAccessibilityService.getInstance() != null

    override fun getScreenBounds(): ScreenBounds =
        AutopilotAccessibilityService.getInstance()?.getCurrentScreenBounds() ?: ScreenBounds(0, 0)

    override suspend fun tap(x: Float, y: Float, durationMs: Long): Result<Unit> {
        val service = AutopilotAccessibilityService.getInstance()
            ?: return Result.failure(IllegalStateException("AccessibilityService не включён"))
        val path = Path().apply { moveTo(x, y) }
        return service.dispatchPathGesture(path, durationMs.coerceIn(20L, 250L))
    }

    override suspend fun multiTap(x: Float, y: Float, count: Int, intervalMs: Long): Result<Unit> {
        val service = AutopilotAccessibilityService.getInstance()
            ?: return Result.failure(IllegalStateException("AccessibilityService не включён"))
        repeat(count) { index ->
            val path = Path().apply { moveTo(x, y) }
            val result = service.dispatchPathGesture(path, 50L)
            if (result.isFailure) return result
            if (index < count - 1) {
                delay(intervalMs)
            }
        }
        return Result.success(Unit)
    }

    override suspend fun swipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long
    ): Result<Unit> {
        val service = AutopilotAccessibilityService.getInstance()
            ?: return Result.failure(IllegalStateException("AccessibilityService не включён"))
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        return service.dispatchPathGesture(path, durationMs)
    }

    override suspend fun drag(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        holdBeforeDragMs: Long,
        moveDurationMs: Long
    ): Result<Unit> {
        val service = AutopilotAccessibilityService.getInstance()
            ?: return Result.failure(IllegalStateException("AccessibilityService не включён"))
        return service.dispatchDragGesture(x1, y1, x2, y2, holdBeforeDragMs, moveDurationMs)
    }

    override suspend fun hold(x: Float, y: Float, durationMs: Long): Result<Unit> {
        val service = AutopilotAccessibilityService.getInstance()
            ?: return Result.failure(IllegalStateException("AccessibilityService не включён"))
        val path = Path().apply { moveTo(x, y) }
        return service.dispatchPathGesture(path, durationMs)
    }

    override suspend fun pressBack(): Result<Unit> {
        val service = AutopilotAccessibilityService.getInstance()
            ?: return Result.failure(IllegalStateException("AccessibilityService не включён"))
        val ok = service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
        return if (ok) Result.success(Unit)
        else Result.failure(IllegalStateException("Не удалось выполнить GLOBAL_ACTION_BACK"))
    }
}
