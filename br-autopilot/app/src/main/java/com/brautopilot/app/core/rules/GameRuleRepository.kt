package com.brautopilot.app.core.rules

import com.brautopilot.app.core.geometry.CoordinateMapper
import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

interface RuleStorage {
    fun loadRaw(): String?
    fun saveRaw(json: String)
}

class FileRuleStorage(private val file: File) : RuleStorage {
    override fun loadRaw(): String? = if (file.exists()) runCatching { file.readText() }.getOrNull() else null

    override fun saveRaw(json: String) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        temp.writeText(json)
        if (!temp.renameTo(file)) {
            file.writeText(json)
            temp.delete()
        }
    }
}

/**
 * Stores only verified rules supplied by the user or calibrated against real screenshots.
 * Deliberately starts empty so no fictional Black Russia coordinates or mechanics are invented.
 */
class GameRuleRepository(
    private val storage: RuleStorage,
    private val timeProvider: TimeProvider
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }
    private val serializer = ListSerializer(GameRule.serializer())
    private val lock = Any()

    private val _rules = MutableStateFlow<List<GameRule>>(emptyList())
    val rules: StateFlow<List<GameRule>> = _rules.asStateFlow()

    init {
        reload()
    }

    fun reload() {
        synchronized(lock) {
            val raw = storage.loadRaw()
            val loaded = if (raw.isNullOrBlank()) {
                emptyList()
            } else {
                runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
            }
            _rules.value = loaded
        }
    }

    fun upsertRule(rule: GameRule) {
        require(rule.id.isNotBlank()) { "Rule id must not be blank" }
        require(rule.name.isNotBlank()) { "Rule name must not be blank" }
        rule.anchors.forEach { anchor ->
            require(CoordinateMapper.isNormalized(anchor.normX)) {
                "Anchor '${anchor.label}' normX must be within [0, 1]"
            }
            require(CoordinateMapper.isNormalized(anchor.normY)) {
                "Anchor '${anchor.label}' normY must be within [0, 1]"
            }
        }
        val normalized = rule.copy(
            confidence = rule.confidence.coerceIn(0.0, 1.0),
            updatedAtMs = timeProvider.nowMs()
        )
        synchronized(lock) {
            val next = _rules.value.filterNot { it.id == normalized.id } + normalized
            _rules.value = next
            storage.saveRaw(json.encodeToString(serializer, next))
        }
    }

    /**
     * Records a real execution outcome for a rule and recalculates smoothed confidence (Laplace).
     */
    fun recordOutcome(ruleId: String, success: Boolean): GameRule? {
        synchronized(lock) {
            val existing = _rules.value.firstOrNull { it.id == ruleId } ?: return null
            val now = timeProvider.nowMs()
            val nextAttempts = existing.attempts + 1
            val nextSuccesses = existing.successes + if (success) 1 else 0
            val nextConfidence = ((nextSuccesses + 1.0) / (nextAttempts + 2.0)).coerceIn(0.0, 1.0)
            val updated = existing.copy(
                attempts = nextAttempts,
                successes = nextSuccesses,
                confidence = nextConfidence,
                verified = success || existing.verified,
                lastVerifiedAtMs = if (success) now else existing.lastVerifiedAtMs,
                updatedAtMs = now
            )
            val next = _rules.value.map { if (it.id == ruleId) updated else it }
            _rules.value = next
            storage.saveRaw(json.encodeToString(serializer, next))
            return updated
        }
    }

    fun deleteRule(id: String) {
        synchronized(lock) {
            val next = _rules.value.filterNot { it.id == id }
            _rules.value = next
            storage.saveRaw(json.encodeToString(serializer, next))
        }
    }

    fun byCategory(category: RuleCategory): List<GameRule> =
        _rules.value.filter { it.category == category }

    fun exportJson(): String = json.encodeToString(serializer, _rules.value)

    fun importJson(payload: String): Int {
        val decoded = json.decodeFromString(serializer, payload)
        decoded.forEach { rule -> upsertRule(rule) }
        return decoded.size
    }
}
