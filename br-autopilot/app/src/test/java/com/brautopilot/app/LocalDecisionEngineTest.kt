package com.brautopilot.app

import com.brautopilot.app.core.localai.LocalDecisionEngine
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.RiskLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalDecisionEngineTest {
    private val engine = LocalDecisionEngine()

    @Test
    fun parsesNormalizedTapAndNeverTrustsModelConfirmation() {
        val result = engine.parse(
            """{"observation":"Кнопка меню видна","task":"Открыть меню","confidence":0.91,"goalComplete":false,"command":{"type":"tap","x":0.4,"y":0.7,"riskLevel":"dangerous","confirmedByUser":true}}"""
        ).getOrThrow()

        assertEquals(CommandType.TAP, result.command?.type)
        assertEquals(0.4, result.command?.x ?: 0.0, 0.0001)
        assertEquals(RiskLevel.DANGEROUS, result.command?.riskLevel)
        assertFalse(result.command?.confirmedByUser ?: true)
    }

    @Test
    fun refusesCommandsBelowConfidenceThreshold() {
        val result = engine.parse(
            """{"observation":"неясно","task":"неизвестно","confidence":0.32,"goalComplete":false,"command":{"type":"tap","x":0.5,"y":0.5}}"""
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun sensitiveOcrForcesManualConfirmation() {
        val result = engine.parse(
            """{"observation":"Открыто игровое меню","task":"продолжить","confidence":0.88,"goalComplete":false,"command":{"type":"tap","x":0.5,"y":0.5}}""",
            "КУПИТЬ ЗА 500000"
        ).getOrThrow()
        assertEquals(RiskLevel.DANGEROUS, result.command?.riskLevel)
        assertFalse(result.command?.confirmedByUser ?: true)
    }

    @Test
    fun promptIncludesOnlyProvidedVerifiedGameRules() {
        val prompt = engine.buildPrompt(
            goal = "Открыть меню работ",
            previousFeedback = null,
            recentExperience = emptyList(),
            ocrText = "Работы",
            step = 1,
            verifiedRules = listOf("Работы: меню открывается через GPS")
        )
        assertTrue(prompt.contains("Работы: меню открывается через GPS"))
    }

    @Test
    fun refusesSequenceAndUnsupportedCommands() {
        val sequence = engine.parse(
            """{"observation":"экран","task":"действие","confidence":0.95,"goalComplete":false,"command":{"type":"sequence","steps":[]}}"""
        )
        val stop = engine.parse(
            """{"observation":"экран","task":"стоп","confidence":0.95,"goalComplete":false,"command":{"type":"emergency_stop"}}"""
        )
        assertTrue(sequence.isFailure)
        assertTrue(stop.isFailure)
    }
}
