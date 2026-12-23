package com.brautopilot.app.core.ai

import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Serializable
data class DailyBudgetUsage(
    val dayUtc: String,
    val requestsUsed: Int = 0,
    val estimatedCostUsd: Double = 0.0
)

interface BudgetStorage {
    fun loadRaw(): String?
    fun saveRaw(json: String)
}

class FileBudgetStorage(private val file: File) : BudgetStorage {
    override fun loadRaw(): String? = if (file.exists()) runCatching { file.readText() }.getOrNull() else null

    override fun saveRaw(json: String) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json)
            if (!temp.renameTo(file)) {
                file.writeText(json)
                temp.delete()
            }
        }
    }
}

sealed class BudgetDecision {
    data object Allow : BudgetDecision()
    data class Blocked(val reason: String) : BudgetDecision()
}

/**
 * Tracks daily AI API request count and estimated USD spend, resetting automatically on a new UTC day.
 */
class ApiBudgetTracker(
    private val storage: BudgetStorage,
    private val timeProvider: TimeProvider
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private val _usage = MutableStateFlow(loadOrReset())
    val usage: StateFlow<DailyBudgetUsage> = _usage.asStateFlow()

    fun currentUsage(): DailyBudgetUsage = synchronized(lock) {
        val fresh = ensureCurrentDay(_usage.value)
        if (fresh != _usage.value) {
            _usage.value = fresh
            persist(fresh)
        }
        fresh
    }

    fun canSpend(maxDailyRequests: Int, maxDailyCostUsd: Double, nextEstimatedUsd: Double = 0.0): BudgetDecision {
        val u = currentUsage()
        if (u.requestsUsed >= maxDailyRequests) {
            return BudgetDecision.Blocked("Достигнут дневной лимит запросов к ИИ (${u.requestsUsed}/$maxDailyRequests).")
        }
        if (u.estimatedCostUsd + nextEstimatedUsd > maxDailyCostUsd) {
            val formattedUsed = "%.4f".format(u.estimatedCostUsd)
            val formattedCap = "%.2f".format(maxDailyCostUsd)
            return BudgetDecision.Blocked("Достигнут дневной лимит бюджета ИИ (${'$'}$formattedUsed / ${'$'}$formattedCap).")
        }
        return BudgetDecision.Allow
    }

    fun recordUsage(estimatedCostUsd: Double) {
        synchronized(lock) {
            val current = ensureCurrentDay(_usage.value)
            val updated = current.copy(
                requestsUsed = current.requestsUsed + 1,
                estimatedCostUsd = (current.estimatedCostUsd + estimatedCostUsd.coerceAtLeast(0.0))
            )
            _usage.value = updated
            persist(updated)
        }
    }

    fun resetToday() {
        synchronized(lock) {
            val reset = DailyBudgetUsage(dayUtc = currentDayKey())
            _usage.value = reset
            persist(reset)
        }
    }

    private fun loadOrReset(): DailyBudgetUsage {
        val raw = storage.loadRaw()
        val parsed = if (raw.isNullOrBlank()) null else {
            runCatching { json.decodeFromString(DailyBudgetUsage.serializer(), raw) }.getOrNull()
        }
        val today = currentDayKey()
        return if (parsed != null && parsed.dayUtc == today) parsed else DailyBudgetUsage(dayUtc = today)
    }

    private fun ensureCurrentDay(current: DailyBudgetUsage): DailyBudgetUsage {
        val today = currentDayKey()
        return if (current.dayUtc == today) current else DailyBudgetUsage(dayUtc = today)
    }

    private fun persist(value: DailyBudgetUsage) {
        storage.saveRaw(json.encodeToString(DailyBudgetUsage.serializer(), value))
    }

    private fun currentDayKey(): String =
        Instant.ofEpochMilli(timeProvider.nowMs())
            .atZone(ZoneOffset.UTC)
            .toLocalDate()
            .format(DateTimeFormatter.ISO_LOCAL_DATE)
}
