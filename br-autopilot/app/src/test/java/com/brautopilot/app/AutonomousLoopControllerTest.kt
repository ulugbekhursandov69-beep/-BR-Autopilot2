package com.brautopilot.app

import com.brautopilot.app.core.geometry.ScreenBounds
import com.brautopilot.app.core.logging.ActionLogger
import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.CommandStatus
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.RiskLevel
import com.brautopilot.app.core.model.ScreenFrame
import com.brautopilot.app.core.security.SafetyConfig
import com.brautopilot.app.core.security.SafetyGuard
import com.brautopilot.app.service.accessibility.GestureExecutor
import com.brautopilot.app.service.capture.ScreenFrameBuffer
import com.brautopilot.app.service.loop.AutonomousLoopController
import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class TestClock(private var now: Long = 1000L) : TimeProvider {
    override fun nowMs(): Long = now++
}

private class FakeGestureExecutor : GestureExecutor {
    var connected = true
    var failFirstTap = false
    var hangNextGesture = false
    var tapCalls = 0
    var lastTapX = 0f
    var lastTapY = 0f
    var backCalls = 0
    var holdCalls = 0
    var swipeCalls = 0
    var dragCalls = 0

    override fun isConnected(): Boolean = connected
    override fun getScreenBounds(): ScreenBounds = ScreenBounds(1080, 2400)

    override suspend fun tap(x: Float, y: Float, durationMs: Long): Result<Unit> {
        tapCalls++
        lastTapX = x
        lastTapY = y
        if (hangNextGesture) {
            delay(5_000L)
        }
        if (failFirstTap && tapCalls == 1) {
            return Result.failure(IllegalStateException("Transient gesture error"))
        }
        return Result.success(Unit)
    }

    override suspend fun multiTap(x: Float, y: Float, count: Int, intervalMs: Long): Result<Unit> {
        tapCalls += count
        return Result.success(Unit)
    }

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Result<Unit> {
        swipeCalls++
        return Result.success(Unit)
    }

    override suspend fun drag(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        holdBeforeDragMs: Long,
        moveDurationMs: Long
    ): Result<Unit> {
        dragCalls++
        return Result.success(Unit)
    }

    override suspend fun hold(x: Float, y: Float, durationMs: Long): Result<Unit> {
        holdCalls++
        return Result.success(Unit)
    }

    override suspend fun pressBack(): Result<Unit> {
        backCalls++
        return Result.success(Unit)
    }
}

class AutonomousLoopControllerTest {

    private fun frame(id: Long, hash: String) = ScreenFrame(
        frameId = id,
        width = 720,
        height = 1280,
        rotationDegrees = 0,
        capturedAtMs = 1_000L + id,
        jpegBytes = byteArrayOf(1, 2, 3),
        sha256 = hash
    )

    @Test
    fun executesTapRetriesOnceOnTransientFailureAndReturnsPixels() = runTest {
        val clock = TestClock()
        val logger = ActionLogger(clock)
        val executor = FakeGestureExecutor().apply { failFirstTap = true }
        val buffer = ScreenFrameBuffer().apply {
            setCaptureActive(true)
            publishFrame(frame(1L, "hash-a"))
        }
        val controller = AutonomousLoopController(
            gestureExecutor = executor,
            captureProvider = buffer,
            safetyGuard = SafetyGuard(timeProvider = clock),
            logger = logger,
            timeProvider = clock,
            verifyWaitMs = 0L
        )

        val result = controller.executeCommand(AgentCommand(type = CommandType.TAP, x = 0.5, y = 0.5))
        assertEquals(CommandStatus.OK, result.status)
        assertEquals(2, executor.tapCalls)
        assertEquals(540f, executor.lastTapX, 0.5f)
        assertEquals(1200f, executor.lastTapY, 0.5f)
    }

    @Test
    fun returnsTimeoutWhenGestureExceedsLimit() = runTest {
        val clock = TestClock()
        val executor = FakeGestureExecutor().apply { hangNextGesture = true }
        val controller = AutonomousLoopController(
            gestureExecutor = executor,
            captureProvider = ScreenFrameBuffer(),
            safetyGuard = SafetyGuard(SafetyConfig(maxStepExecutionTimeoutMs = 100L), clock),
            logger = ActionLogger(clock),
            timeProvider = clock,
            verifyWaitMs = 0L
        )

        val result = controller.executeCommand(AgentCommand(type = CommandType.TAP, x = 0.2, y = 0.3))
        assertEquals(CommandStatus.TIMEOUT, result.status)
    }

    @Test
    fun pausesDangerousCommandUntilUserApproves() = runTest {
        val clock = TestClock()
        val executor = FakeGestureExecutor()
        val controller = AutonomousLoopController(
            gestureExecutor = executor,
            captureProvider = ScreenFrameBuffer(),
            safetyGuard = SafetyGuard(timeProvider = clock),
            logger = ActionLogger(clock),
            timeProvider = clock,
            verifyWaitMs = 0L
        )

        val res = controller.executeCommand(
            AgentCommand(
                type = CommandType.TAP,
                x = 0.5,
                y = 0.8,
                riskLevel = RiskLevel.DANGEROUS,
                note = "Покупка предмета"
            )
        )
        assertEquals(CommandStatus.NEEDS_CONFIRMATION, res.status)
        assertNotNull(controller.pendingConfirmation.value)
        assertEquals(0, executor.tapCalls)

        val approved = controller.approvePendingConfirmation()
        assertEquals(CommandStatus.OK, approved?.status)
        assertEquals(1, executor.tapCalls)
    }

    @Test
    fun returnsScreenshotViaGetScreenCommand() = runTest {
        val clock = TestClock()
        val buffer = ScreenFrameBuffer().apply {
            setCaptureActive(true)
            publishFrame(frame(42L, "sha-42"))
        }
        val controller = AutonomousLoopController(
            gestureExecutor = FakeGestureExecutor(),
            captureProvider = buffer,
            safetyGuard = SafetyGuard(timeProvider = clock),
            logger = ActionLogger(clock),
            timeProvider = clock,
            verifyWaitMs = 0L
        )

        val result = controller.executeCommand(AgentCommand(type = CommandType.GET_SCREEN))
        assertEquals(CommandStatus.OK, result.status)
        assertNotNull(result.screen)
        assertEquals(42L, result.screen?.frameId)
        assertTrue(result.screen?.imageBase64?.isNotBlank() == true)
    }

    @Test
    fun executesDragAndSequenceCommands() = runTest {
        val clock = TestClock()
        val executor = FakeGestureExecutor()
        val controller = AutonomousLoopController(
            gestureExecutor = executor,
            captureProvider = ScreenFrameBuffer(),
            safetyGuard = SafetyGuard(timeProvider = clock),
            logger = ActionLogger(clock),
            timeProvider = clock,
            verifyWaitMs = 0L
        )

        val dragRes = controller.executeCommand(
            AgentCommand(type = CommandType.DRAG, x1 = 0.2, y1 = 0.5, x2 = 0.8, y2 = 0.5, holdBeforeDragMs = 200L, durationMs = 400L)
        )
        assertEquals(CommandStatus.OK, dragRes.status)
        assertEquals(1, executor.dragCalls)

        val seqRes = controller.executeCommand(
            AgentCommand(
                type = CommandType.SEQUENCE,
                steps = listOf(
                    AgentCommand(type = CommandType.TAP, x = 0.3, y = 0.3),
                    AgentCommand(type = CommandType.WAIT, durationMs = 10L),
                    AgentCommand(type = CommandType.SWIPE, x1 = 0.4, y1 = 0.6, x2 = 0.4, y2 = 0.2)
                )
            )
        )
        assertEquals(CommandStatus.OK, seqRes.status)
        assertEquals(1, executor.tapCalls)
        assertEquals(1, executor.swipeCalls)
    }
}
