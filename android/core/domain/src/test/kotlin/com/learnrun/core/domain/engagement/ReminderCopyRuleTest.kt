package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.coach.CoachRulesParser
import com.learnrun.core.domain.coach.checkRegisteredPhrases
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

// T049: 알림 제목·돌아보기 문장이 001 코치 규칙(이름·높임말·길이·금지 표현)을 통과한다(FR-019).
class ReminderCopyRuleTest {
    private val rules =
        CoachRulesParser.parse(
            generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
                .map { File(it, "shared/coach/coach-rules.json") }
                .first { it.isFile }
                .readText(),
        )

    @Test
    fun `종류별 제목과 돌아보기 문장은 코치 규칙 오류가 없다`() {
        val report = checkRegisteredPhrases(rules, sources = listOf(ReminderPhrases))

        assertEquals(ReminderPhrases.NOTIFICATION.size, report.phraseCount)
        assertEquals(emptyList<Any>(), report.errors)
    }

    @Test
    fun `공통 검사 대상에 등록돼 있다`() {
        assertEquals(
            true,
            com.learnrun.core.domain.coach.CoachPhraseSources.ALL
                .contains(ReminderPhrases),
        )
    }

    @Test
    fun `종류마다 제목이 하나씩 있다`() {
        assertEquals("오늘은 기록 유지 달리기 날이에요", ReminderPhrases.title(com.learnrun.core.domain.stage.RunKindOfDay.MAINTENANCE))
        assertEquals("오늘은 기록 도전 달리기 날이에요", ReminderPhrases.title(com.learnrun.core.domain.stage.RunKindOfDay.CHALLENGE))
        assertEquals("오늘은 인터벌 달리기 날이에요", ReminderPhrases.title(com.learnrun.core.domain.stage.RunKindOfDay.INTERVAL))
    }
}
