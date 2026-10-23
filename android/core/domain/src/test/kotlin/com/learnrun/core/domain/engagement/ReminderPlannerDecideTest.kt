package com.learnrun.core.domain.engagement

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

// T046: 알람이 울리면 research R10 순서로 처음 걸린 사유를 남기고, 모두 통과하면 보낸다(FR-013~FR-017).
class ReminderPlannerDecideTest {
    private val zone = ZoneId.of("Asia/Seoul")

    // 2026-10-21 수요일 07:00.
    private val wednesday = LocalDate.parse("2026-10-21")
    private val scheduled = LocalDateTime.of(wednesday, LocalTime.of(7, 0)).atZone(zone).toInstant()

    private val base =
        ReminderContext(
            active = true,
            days = setOf(1, 3, 5),
            scheduledFor = scheduled,
            firedAt = scheduled,
            zone = zone,
            permissionGranted = true,
            hasStage = true,
            lastSentOn = null,
            ranToday = false,
            weekCompleted = 1,
            weekFrequency = 3,
        )

    @Test
    fun `조건을 모두 채우면 보낸다`() {
        val decision = ReminderPlanner.decide(base)

        assertEquals(ReminderOutcome.SENT, decision.outcome)
        assertEquals(wednesday, decision.localDate)
    }

    @Test
    fun `순서대로 처음 걸린 사유를 돌려준다`() {
        val cases =
            listOf(
                base.copy(active = false, permissionGranted = false) to ReminderOutcome.SKIPPED_NOT_ACTIVE,
                base.copy(days = setOf(2, 4), permissionGranted = false) to ReminderOutcome.SKIPPED_NOT_SELECTED_DAY,
                base.copy(firedAt = scheduled.plus(Duration.ofMinutes(61)), permissionGranted = false) to ReminderOutcome.MISSED_LATE,
                base.copy(permissionGranted = false, hasStage = false) to ReminderOutcome.SKIPPED_NO_PERMISSION,
                base.copy(hasStage = false, lastSentOn = wednesday) to ReminderOutcome.SKIPPED_NO_STAGE,
                base.copy(lastSentOn = wednesday, ranToday = true) to ReminderOutcome.SKIPPED_ALREADY_SENT,
                base.copy(ranToday = true, weekCompleted = 3) to ReminderOutcome.SKIPPED_RAN_TODAY,
                base.copy(weekCompleted = 3) to ReminderOutcome.SKIPPED_WEEK_DONE,
            )

        cases.forEach { (context, expected) -> assertEquals(expected, ReminderPlanner.decide(context).outcome, expected.name) }
    }

    @Test
    fun `60분 안에 늦게 울리면 보내고 60분을 넘으면 보내지 않는다`() {
        assertEquals(ReminderOutcome.SENT, ReminderPlanner.decide(base.copy(firedAt = scheduled.plus(Duration.ofMinutes(60)))).outcome)
        assertEquals(
            ReminderOutcome.MISSED_LATE,
            ReminderPlanner.decide(base.copy(firedAt = scheduled.plus(Duration.ofMinutes(61)))).outcome,
        )
    }

    @Test
    fun `전날 보냈으면 오늘은 다시 보낸다`() {
        assertEquals(ReminderOutcome.SENT, ReminderPlanner.decide(base.copy(lastSentOn = wednesday.minusDays(1))).outcome)
    }

    @Test
    fun `빈도를 넘긴 완료 수도 목표 달성으로 본다`() {
        assertEquals(ReminderOutcome.SKIPPED_WEEK_DONE, ReminderPlanner.decide(base.copy(weekCompleted = 4)).outcome)
    }

    @Test
    fun `이번 주 안내가 없으면 목표 달성으로 보지 않는다`() {
        assertEquals(ReminderOutcome.SENT, ReminderPlanner.decide(base.copy(weekFrequency = null)).outcome)
    }
}
