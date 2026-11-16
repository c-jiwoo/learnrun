package com.learnrun.feature.report

import com.learnrun.core.domain.coach.CoachChannel
import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.DefaultCoachPhraseRuleChecker
import com.learnrun.core.domain.coach.RuleSeverity
import com.learnrun.core.domain.coach.RuleViolationType
import com.learnrun.core.domain.coach.checkRegisteredPhrases
import com.learnrun.core.domain.report.coaching.ReportPhrases
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

// T076: 결과 화면 문구 전체(strings.xml의 report 문구와 core:domain ReportPhrases)를 001 CoachPhraseRuleChecker로 검사한다.
// 문장(해요체로 끝나거나 마침표·물음표·느낌표로 끝나는 문구)은 모든 규칙을, "통과"·"거리" 같은 라벨은 금지 표현·이름 규칙만 본다.
// 라벨은 문장이 아니라 해요체 규칙을 걸 수 없다.
class ReportPhraseRuleTest {
    private val rules = CoachRulesParser.parse(File("../../../shared/coach/coach-rules.json").readText())
    private val checker = DefaultCoachPhraseRuleChecker()
    private val strings: Map<String, String> = reportStrings()

    @Test
    fun `strings xml의 결과 화면 문구는 코치 규칙 오류가 없다`() {
        val failures =
            strings.flatMap { (name, raw) ->
                val text = withSampleArguments(raw)
                checker
                    .check(text, CoachChannel.SCREEN, rules)
                    .filter { it.severity == RuleSeverity.ERROR }
                    .filter { isSentence(text) || it.type != RuleViolationType.SPEECH_LEVEL_MISMATCH }
                    .map { "$name \"$raw\": ${it.type} ${it.detail}" }
            }

        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `ReportPhrases 고칠 점과 추천 문구는 코치 규칙 오류가 없다`() {
        val report = checkRegisteredPhrases(rules, sources = listOf(ReportPhrases))

        assertEquals(ReportPhrases.SCREEN.size, report.phraseCount)
        assertEquals(emptyList<Any>(), report.errors)
    }

    @Test
    fun `검사 대상에 판정 카드·페이스 흐름·짧은 기록·측정 안 됨·설명 창·카드 문구가 모두 들어 있다`() {
        // 판정 카드(FR-003·FR-008·FR-036, 2026-11-16 목표 거리·목표 시간·후반 페이스 줄)
        listOf(
            "report_verdict_passed",
            "report_verdict_failed",
            "report_verdict_pending",
            "report_ratio_line",
            "report_record_calculating",
            "report_pace_collapse_label",
            "report_fail_reason",
            "report_check_goal_distance",
            "report_check_goal_time",
            "report_check_completed",
            "report_check_distance_short",
            "report_check_duration_short",
            "report_check_unmeasured_distance",
            "report_check_unmeasured_duration",
            "report_ratio_line_failed",
            "report_check_time_within",
            "report_check_time_over",
            "report_check_distance_at_least",
            "report_check_distance_lack",
            "report_check_late_kept",
            "report_check_late_slowed",
        ).forEach { assertTrue(it in strings, it) }
        // 페이스 흐름 한 줄과 피로도 카드
        listOf(
            "report_flow_kept",
            "report_flow_late",
            "report_flow_distance_short",
            "report_flow_time_over",
            "report_fatigue_watch_needed",
        ).forEach { assertTrue(it in strings, it) }
        // i 버튼 설명 창
        assertTrue(strings.keys.count { it.startsWith("report_info_") } >= 17)
        // 카드(FR-029~FR-032)
        assertTrue(strings.keys.count { it.startsWith("report_card_") } >= 10)

        assertEquals("판정 중", strings["report_verdict_pending"])
        // 측정되지 않은 값은 "-"로 쓴다(2026-11-16 UI 검수).
        assertEquals("-", strings["report_summary_not_measured"])
        assertEquals("이 러닝을 저장할까요?", strings["report_short_question"])
        assertTrue(strings.getValue("report_short_kept").contains("판정 없이 보관"))
        // 고칠 점·추천은 strings.xml이 아니라 ReportPhrases에 있다.
        assertTrue(ReportPhrases.SCREEN.keys.containsAll(listOf(ReportPhrases.FIX_VARIATION, ReportPhrases.RECOMMEND_CHALLENGE)))
    }

    @Test
    fun `해요체가 아닌 문장이나 금지 표현을 넣으면 검사가 잡는다`() {
        val sentence = checker.check("기록을 저장했다.", CoachChannel.SCREEN, rules)
        val forbidden = checker.check("통증은 진단", CoachChannel.SCREEN, rules)

        assertTrue(sentence.any { it.type == RuleViolationType.SPEECH_LEVEL_MISMATCH })
        assertTrue(forbidden.any { it.type == RuleViolationType.FORBIDDEN_EXPRESSION })
    }

    // 끝 문장부호를 떼고 '요'·'죠'로 끝나거나, 문장부호로 끝나면 문장으로 본다.
    private fun isSentence(text: String): Boolean {
        val trimmed = text.trim()
        val core = trimmed.trimEnd { !it.isLetterOrDigit() }
        return trimmed.lastOrNull() in SENTENCE_END || core.endsWith("요") || core.endsWith("죠")
    }

    // %1$d·%2$s·%1$,d 자리에 예시 값을 넣고 %%를 %로 바꾼다.
    private fun withSampleArguments(raw: String): String =
        raw
            .replace(FORMAT_ARGUMENT, "1")
            .replace("%%", "%")
            .replace("\\'", "'")

    private fun reportStrings(): Map<String, String> {
        val file = File("src/main/res/values/strings.xml")
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = document.getElementsByTagName("string")
        return (0 until nodes.length)
            .map { nodes.item(it) as Element }
            .associate { it.getAttribute("name") to it.textContent }
            .filterKeys { it.startsWith("report_") }
    }

    private companion object {
        val FORMAT_ARGUMENT = Regex("%\\d+\\$,?[ds]")
        val SENTENCE_END = setOf('.', '?', '!')
    }
}
