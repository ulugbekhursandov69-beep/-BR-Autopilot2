package com.brautopilot.app

import com.brautopilot.app.core.ai.ApiBudgetTracker
import com.brautopilot.app.core.ai.BudgetDecision
import com.brautopilot.app.core.ai.BudgetStorage
import com.brautopilot.app.util.TimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryBudgetStorage : BudgetStorage {
    var raw: String? = null
    override fun loadRaw(): String? = raw
    override fun saveRaw(json: String) {
        raw = json
    }
}

private class MutableClock(var now: Long) : TimeProvider {
    override fun nowMs(): Long = now
}

class ApiBudgetTrackerTest {

    @Test
    fun blocksWhenDailyRequestOrCostCapReached() {
        val clock = MutableClock(1_735_689_600_000L) // 2025-01-01T00:00:00Z
        val tracker = ApiBudgetTracker(InMemoryBudgetStorage(), clock)

        assertTrue(tracker.canSpend(maxDailyRequests = 2, maxDailyCostUsd = 0.05) is BudgetDecision.Allow)
        tracker.recordUsage(0.03)
        assertTrue(tracker.canSpend(maxDailyRequests = 2, maxDailyCostUsd = 0.05, nextEstimatedUsd = 0.03) is BudgetDecision.Blocked)
        tracker.recordUsage(0.01)
        assertEquals(2, tracker.currentUsage().requestsUsed)
        assertTrue(tracker.canSpend(maxDailyRequests = 2, maxDailyCostUsd = 1.0) is BudgetDecision.Blocked)

        // Next UTC day resets automatically
        clock.now += 86_400_000L
        assertEquals(0, tracker.currentUsage().requestsUsed)
        assertTrue(tracker.canSpend(maxDailyRequests = 2, maxDailyCostUsd = 0.05) is BudgetDecision.Allow)
    }
}
