package com.brautopilot.app

import com.brautopilot.app.core.rules.GameRule
import com.brautopilot.app.core.rules.GameRuleRepository
import com.brautopilot.app.core.rules.RuleCategory
import com.brautopilot.app.core.rules.RuleStorage
import com.brautopilot.app.core.rules.VerifiedAnchor
import com.brautopilot.app.util.TimeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryRuleStorage : RuleStorage {
    var content: String? = null
    override fun loadRaw(): String? = content
    override fun saveRaw(json: String) {
        content = json
    }
}

class GameRuleRepositoryTest {

    @Test
    fun startsEmptyWithNoInventedRules() {
        val repo = GameRuleRepository(InMemoryRuleStorage(), object : TimeProvider {
            override fun nowMs(): Long = 1000L
        })
        assertTrue(repo.rules.value.isEmpty())
    }

    @Test
    fun persistsFiltersAndDeletesVerifiedRules() {
        val storage = InMemoryRuleStorage()
        val clock = object : TimeProvider {
            override fun nowMs(): Long = 5000L
        }
        val repo = GameRuleRepository(storage, clock)
        val rule = GameRule(
            id = "menu-1",
            category = RuleCategory.MENUS,
            name = "Verified Menu Anchor",
            description = "Saved after manual calibration",
            anchors = listOf(VerifiedAnchor("close", 0.9, 0.1)),
            verified = true
        )
        repo.upsertRule(rule)

        val reloaded = GameRuleRepository(storage, clock)
        assertEquals(1, reloaded.rules.value.size)
        assertEquals(1, reloaded.byCategory(RuleCategory.MENUS).size)
        assertEquals(0, reloaded.byCategory(RuleCategory.VEHICLE).size)

        reloaded.deleteRule("menu-1")
        assertTrue(reloaded.rules.value.isEmpty())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnnormalizedAnchorCoordinates() {
        val repo = GameRuleRepository(InMemoryRuleStorage(), object : TimeProvider {
            override fun nowMs(): Long = 1L
        })
        repo.upsertRule(
            GameRule(
                id = "bad-1",
                category = RuleCategory.GPS_MAP,
                name = "Invalid",
                description = "",
                anchors = listOf(VerifiedAnchor("oops", 1.5, 0.2))
            )
        )
    }
}
