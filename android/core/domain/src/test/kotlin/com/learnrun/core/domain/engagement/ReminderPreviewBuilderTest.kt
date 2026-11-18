package com.learnrun.core.domain.engagement

import com.learnrun.core.domain.stage.RunKindOfDay
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// T060: 설정 화면 "이렇게 와요" 미리보기는 다음 예정일에 실제로 보낼 문구다(FR-021, research R18).
class ReminderPreviewBuilderTest {
    private val zone = ZoneId.of("Asia/Seoul")
    private val tuesday = LocalDate.parse("2026-10-20")
    private val fireAt = ZonedDateTime.of(tuesday, LocalTime.of(19, 0), zone)

    @Test
    fun `다음 예정일의 004 기본 종류로 제목을 만들고 돌아보기가 있으면 본문에 넣는다`() {
        val asked = mutableListOf<LocalDate>()
        val lookback = LookbackItem(tuesday.minusMonths(1), emptyList(), 2_100.0, 900_000, "한 달 전 오늘은 2.1km를 15분 달렸어요")

        val preview =
            ReminderPreviewBuilder.build(
                ReminderPlan(fireAt, null),
                kindOn = {
                    asked += it
                    RunKindOfDay.CHALLENGE
                },
                lookbackOn = { lookback },
            )!!

        assertEquals(listOf(tuesday), asked)
        assertEquals(tuesday, preview.fireDate)
        assertEquals(LocalTime.of(19, 0), preview.fireTime)
        assertEquals("오늘은 기록 도전 러닝 날이에요", preview.title)
        assertEquals("한 달 전 오늘은 2.1km를 15분 달렸어요", preview.body)
    }

    @Test
    fun `돌아보기가 없으면 본문은 null이다`() {
        val preview = ReminderPreviewBuilder.build(ReminderPlan(fireAt, null), { RunKindOfDay.MAINTENANCE }, { null })!!

        assertEquals("오늘은 기록 유지 러닝 날이에요", preview.title)
        assertNull(preview.body)
    }

    @Test
    fun `이번 주 목표를 채웠으면 다음 주 예정일로 보인다`() {
        val nextWeek = fireAt.plusWeeks(1)

        val preview =
            ReminderPreviewBuilder.build(
                ReminderPlan(nextWeek, ReminderBlockedReason.WEEK_DONE),
                { RunKindOfDay.CHALLENGE },
                { null },
            )!!

        assertEquals(nextWeek.toLocalDate(), preview.fireDate)
    }

    @Test
    fun `그날 종류를 모르면 알람과 같이 기록 유지 문구로 보인다`() {
        // S15P31E104-425: 이번 주 목표를 채워 다음 주가 예정이면 그 주 004 안내가 없어 종류가 null이다.
        val nextWeek = fireAt.plusWeeks(1)

        val preview = ReminderPreviewBuilder.build(ReminderPlan(nextWeek, ReminderBlockedReason.WEEK_DONE), { null }, { null })!!

        assertEquals(nextWeek.toLocalDate(), preview.fireDate)
        assertEquals("오늘은 기록 유지 러닝 날이에요", preview.title)
    }

    @Test
    fun `꺼짐 권한 없음 다음 예정 없음이면 그리지 않는다`() {
        listOf(
            ReminderPlan(null, ReminderBlockedReason.DISABLED),
            ReminderPlan(null, ReminderBlockedReason.NO_PERMISSION),
            ReminderPlan(null, ReminderBlockedReason.NO_DAYS),
            ReminderPlan(null, null),
        ).forEach { plan ->
            assertNull(ReminderPreviewBuilder.build(plan, { RunKindOfDay.MAINTENANCE }, { null }), plan.toString())
        }
    }
}
