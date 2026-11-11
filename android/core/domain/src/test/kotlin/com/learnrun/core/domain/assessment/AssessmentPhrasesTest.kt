package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.RuleViolationType
import com.learnrun.core.domain.coach.checkRegisteredPhrases
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// T027: 측정 음성 문구가 코치 규칙(해요체·한 문장·금지 표현)을 지키고 checkCoachPhrases 대상에 들어 있다.
class AssessmentPhrasesTest {
    private val rules = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())

    @Test
    fun `측정 문구는 코치 규칙 실패가 없다`() {
        val report = checkRegisteredPhrases(rules, sources = listOf(AssessmentPhrases))

        assertEquals(AssessmentPhrases.VOICE.size + AssessmentPhrases.SCREEN.size, report.phraseCount)
        assertEquals(emptyList<Any>(), report.errors)
        // 20자를 넘는 시작 문구만 TTS 실측 경고가 난다.
        assertEquals(listOf(AssessmentPhrases.START), report.warnings.map { it.phrase.phraseKey })
        assertTrue(report.warnings.all { it.violation.type == RuleViolationType.TEXT_TOO_LONG })
    }

    @Test
    fun `checkCoachPhrases가 측정 문구를 검사한다`() {
        assertTrue(AssessmentPhrases in CoachPhraseSources.ALL)
        val registry = CoachPhraseSources.registry()
        (AssessmentPhrases.VOICE.keys + AssessmentPhrases.SCREEN.keys).forEach { assertTrue(registry.find(it) != null, it) }
    }

    @Test
    fun `시작 문구는 spec FR-003과 같다`() {
        assertEquals("편하게 달리세요, 숨이 차면 속도를 줄이세요", AssessmentPhrases.VOICE[AssessmentPhrases.START])
    }
}
