package com.learnrun.core.domain.report.coaching

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.CoachPhraseSources
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.checkRegisteredPhrases
import com.learnrun.core.domain.model.run.ImprovementKind
import com.learnrun.core.domain.model.run.RecommendationKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

// T056: 고칠 점·추천 문구가 코치 규칙을 지키고 checkCoachPhrases 검사 대상에 들어간다.
class ReportPhrasesTest {
    private val rules = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())

    @Test
    fun `고칠 점과 추천 문구는 코치 규칙을 지킨다`() {
        val report = checkRegisteredPhrases(rules, sources = listOf(ReportPhrases))

        assertEquals(ReportPhrases.SCREEN.size, report.phraseCount)
        assertEquals(emptyList<Any>(), report.errors)
    }

    @Test
    fun `문구는 화면 문구로 등록되고 checkCoachPhrases 대상이다`() {
        assertTrue(ReportPhrases in CoachPhraseSources.ALL)

        val registry = CoachPhraseSources.registry(listOf(ReportPhrases))
        ReportPhrases.SCREEN.forEach { (key, text) ->
            assertEquals(text, registry.find(key)?.text, key)
            assertEquals(CoachChannel.SCREEN, registry.find(key)?.channel, key)
        }
    }

    @Test
    fun `research 9절 초안 문구를 쓴다`() {
        assertEquals("페이스를 고르게 가요", ReportPhrases.text("report.fix.variation"))
        assertEquals("처음엔 조금 천천히 가요", ReportPhrases.text("report.fix.fast"))
        assertEquals("목표 페이스에 조금 더 머물러 봐요", ReportPhrases.text("report.fix.slow"))
        assertEquals("지금처럼 달려요", ReportPhrases.text("report.fix.none"))
        assertEquals("다음 달리기에서 기록 도전해 볼까요?", ReportPhrases.text(ReportPhrases.RECOMMEND_CHALLENGE))
    }

    @Test
    fun `피로를 뺀 고칠 점 종류와 추천 종류마다 문구 키가 있다`() {
        ImprovementKind.entries.filter { it != ImprovementKind.FATIGUE }.forEach { kind ->
            assertTrue(ReportPhrases.improvementKey(kind)!! in ReportPhrases.SCREEN, "$kind")
        }
        // 피로 문구는 008 ImprovementHint.text를 그대로 쓴다.
        assertNull(ReportPhrases.improvementKey(ImprovementKind.FATIGUE))
        assertEquals(ReportPhrases.RECOMMEND_CHALLENGE, ReportPhrases.recommendationKey(RecommendationKind.CHALLENGE))
        assertEquals(ReportPhrases.RECOMMEND_MAINTENANCE, ReportPhrases.recommendationKey(RecommendationKind.MAINTENANCE))
        // 측정은 추천 대신 003 결과를 보여 준다(FR-020).
        assertNull(ReportPhrases.recommendationKey(RecommendationKind.NONE))
    }
}
