package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.RuleViolationType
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
        // 긴 안내의 실측 필요 경고는 유지하고, 말투·금지 표현 오류와 구분한다.
        assertEquals(
            listOf(FatiguePhrases.CADENCE, FatiguePhrases.OVERLOAD, FatiguePhrases.WALK),
            report.warnings.map { it.phrase.phraseKey },
        )
        assertTrue(report.warnings.all { it.violation.type == RuleViolationType.TEXT_TOO_LONG })
        assertTrue(FatiguePhrases in CoachPhraseSources.ALL)
    }
}
