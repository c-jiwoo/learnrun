package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.checkRegisteredPhrases
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

class FatiguePhraseRuleTest {
    @Test
    fun `모든 피로 음성과 섹션 문구가 실제 코치 규칙을 통과한다`() {
        val rules = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())
        val report = checkRegisteredPhrases(rules, listOf(FatiguePhrases))
        assertEquals(16, report.phraseCount)
        assertTrue(report.errors.isEmpty(), report.errors.toString())
        assertTrue(report.warnings.isEmpty(), "TTS 실측이 필요한 문구: ${report.warnings}")
        assertTrue(FatiguePhrases in CoachPhraseSources.ALL)
    }
}
