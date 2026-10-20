package com.learnrun.feature.interval

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.DefaultCoachPhraseRuleChecker
import com.learnrun.core.domain.coach.RuleViolationType
import com.learnrun.core.domain.coach.checkRegisteredPhrases
import com.learnrun.core.domain.interval.IntervalPhrases
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// T006: 007 음성 문구 전체가 코치 규칙(해요체·한 문장·금지 표현)을 지키고, 원인·질환을 말하지 않는다(FR-028).
class IntervalPhraseRuleTest {
    private val rules = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())
    private val checker = DefaultCoachPhraseRuleChecker()

    @Test
    fun `인터벌 문구는 코치 규칙 오류가 없다`() {
        val report = checkRegisteredPhrases(rules, sources = listOf(IntervalPhrases))

        assertEquals(IntervalPhrases.VOICE.size, report.phraseCount)
        assertEquals(emptyList<Any>(), report.errors)
        // 경고가 나도 TTS 실측 길이 경고뿐이다.
        assertTrue(report.warnings.all { it.violation.type == RuleViolationType.TEXT_TOO_LONG })
    }

    @Test
    fun `조정 문구는 원인이나 질환을 말하지 않는다`() {
        val adjustKeys = listOf(IntervalPhrases.ADJUST_EASIER, IntervalPhrases.SWITCH_RECOVERY, IntervalPhrases.SUGGEST_FINISH)
        val causeWords = listOf("피로", "과강도", "심박", "통증", "부상", "질환", "위험", "때문")

        adjustKeys.forEach { key ->
            val text = IntervalPhrases.text(key)
            val violations = checker.check(text, CoachChannel.VOICE, rules)
            assertTrue(violations.none { it.type == RuleViolationType.FORBIDDEN_EXPRESSION }, key)
            assertTrue(causeWords.none { it in text }, "$key: $text")
        }
    }

    @Test
    fun `회복 구간 문구는 한 문장이다`() {
        val text = IntervalPhrases.text(IntervalPhrases.RECOVERY)

        assertEquals("천천히 2분, 걸어도 괜찮아요", text)
        assertTrue(checker.check(text, CoachChannel.VOICE, rules).none { it.type == RuleViolationType.TOO_MANY_SENTENCES })
    }
}
