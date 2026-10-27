package com.learnrun.core.domain.engagement

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// T047: 다음 예약 시각과 설정 화면 "다음 알림" 표시(FR-015·FR-021·FR-023, research R10).
class ReminderPlannerNextTest {
    private val zone = ZoneId.of("Asia/Seoul")

    // 2026-10-19 월요일.
    private val monday = LocalDate.parse("2026-10-19")

    private val base =
        ReminderPlanInput(
            enabled = true,
            time = LocalTime.of(19, 0),
            days = setOf(2, 4, 6),
            isNotificationDevice = true,
            permissionGranted = true,
            hasStage = true,
            weekCompleted = 0,
            weekFrequency = 3,
            now = at(monday, 8, 0),
            zone = zone,
        )

    @Test
    fun `화목토 19시면 월요일 아침의 다음 알림은 화요일 19시다`() {
        val plan = ReminderPlanner.next(base)

        assertEquals(zoned(monday.plusDays(1), 19, 0), plan.fireAt)
        assertNull(plan.blockedReason)
    }

    @Test
    fun `오늘 알림 시각이 지났으면 다음 선택 요일로 간다`() {
        val plan = ReminderPlanner.next(base.copy(now = at(monday.plusDays(1), 19, 0)))

        assertEquals(zoned(monday.plusDays(3), 19, 0), plan.fireAt)
    }

    @Test
    fun `이번 주 목표를 채우면 다음 주 첫 선택 요일을 보이고 목표 달성을 안내한다`() {
        val plan = ReminderPlanner.next(base.copy(weekCompleted = 3, now = at(monday.plusDays(2), 8, 0)))

        assertEquals(zoned(monday.plusWeeks(1).plusDays(1), 19, 0), plan.fireAt)
        assertEquals(ReminderBlockedReason.WEEK_DONE, plan.blockedReason)
    }

    @Test
    fun `목표를 채운 다음 주에는 다시 켜지 않아도 선택 요일에 온다`() {
        val nextWeek = monday.plusWeeks(1)
        // 새 주에는 004가 새 안내를 만들어 완료 수가 0이다.
        val plan = ReminderPlanner.next(base.copy(weekCompleted = 0, now = at(nextWeek, 8, 0)))

        assertEquals(zoned(nextWeek.plusDays(1), 19, 0), plan.fireAt)
        assertNull(plan.blockedReason)
    }

    @Test
    fun `매일이면 오늘 시각이 남아 있을 때 오늘이다`() {
        val plan = ReminderPlanner.next(base.copy(days = (1..7).toSet()))

        assertEquals(zoned(monday, 19, 0), plan.fireAt)
    }

    @Test
    fun `꺼짐 요일 없음 알림 기기 아님 권한 없음 스테이지 없음은 예약하지 않고 사유를 준다`() {
        assertEquals(ReminderBlockedReason.DISABLED, ReminderPlanner.next(base.copy(enabled = false)).blockedReason)
        assertEquals(ReminderBlockedReason.NO_DAYS, ReminderPlanner.next(base.copy(days = emptySet())).blockedReason)
        assertEquals(ReminderBlockedReason.NO_DAYS, ReminderPlanner.next(base.copy(time = null)).blockedReason)
        assertEquals(
            ReminderBlockedReason.NOT_NOTIFICATION_DEVICE,
            ReminderPlanner.next(base.copy(isNotificationDevice = false)).blockedReason,
        )
        assertEquals(ReminderBlockedReason.NO_PERMISSION, ReminderPlanner.next(base.copy(permissionGranted = false)).blockedReason)
        assertEquals(ReminderBlockedReason.NO_STAGE, ReminderPlanner.next(base.copy(hasStage = false)).blockedReason)
        assertNull(ReminderPlanner.next(base.copy(enabled = false)).fireAt)
    }

    @Test
    fun `시간대가 바뀌면 새 시간대의 같은 시각으로 계산한다`() {
        val newYork = ZoneId.of("America/New_York")
        val plan = ReminderPlanner.next(base.copy(zone = newYork, now = monday.atTime(8, 0).atZone(newYork).toInstant()))

        assertEquals(ZonedDateTime.of(monday.plusDays(1), LocalTime.of(19, 0), newYork), plan.fireAt)
    }

    private fun at(
        date: LocalDate,
        hour: Int,
        minute: Int,
    ) = LocalDateTime.of(date, LocalTime.of(hour, minute)).atZone(zone).toInstant()

    private fun zoned(
        date: LocalDate,
        hour: Int,
        minute: Int,
    ) = ZonedDateTime.of(date, LocalTime.of(hour, minute), zone)
}
