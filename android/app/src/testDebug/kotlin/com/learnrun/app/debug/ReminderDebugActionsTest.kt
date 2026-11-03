package com.learnrun.app.debug

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.engagement.ReminderBlockedReason
import com.learnrun.core.domain.engagement.ReminderOutcome
import com.learnrun.core.domain.engagement.RescheduleReason
import com.learnrun.core.fixtures.stage.StageDebugClockActions
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

// T087: 알람이 울린 것처럼 시계를 예약 시각으로 옮겨 처리를 부르고, 시계를 옮기면 예약을 다시 계산한다.
class ReminderDebugActionsTest {
    private val real =
        object : Clock {
            override fun now(): Instant = Instant.parse("2026-11-03T02:00:00Z")

            override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
        }
    private val clock = StageDebugClockActions(real)
    private val wednesday7 = Instant.parse("2026-11-03T22:00:00Z")
    private var next: ReminderDebugActions.NextReminder? = ReminderDebugActions.NextReminder(wednesday7, true, null)
    private val fired = mutableListOf<Triple<Instant, Boolean, Instant>>()
    private val reasons = mutableListOf<RescheduleReason>()
    private val actions =
        ReminderDebugActions(
            clock = clock,
            schedule = { next },
            exact = { false },
            fire = { scheduledFor, exact ->
                fired += Triple(scheduledFor, exact, clock.now())
                if (clock.now() > scheduledFor.plus(Duration.ofMinutes(60))) ReminderOutcome.MISSED_LATE else ReminderOutcome.SENT
            },
            reschedule = { reasons += it },
        )

    @Test
    fun `다음 알람 즉시 실행은 시계를 예약 시각으로 옮긴 뒤 receiver 처리를 부른다`() =
        runTest {
            val result = actions.fireNext()

            assertEquals(ReminderDebugActions.FireResult.Fired(wednesday7, wednesday7, false, ReminderOutcome.SENT), result)
            assertEquals(listOf(Triple(wednesday7, false, wednesday7)), fired)
            assertEquals(wednesday7, clock.now())
        }

    @Test
    fun `61분 늦게 실행하면 예약 시각은 그대로 두고 울린 시각만 늦춘다`() =
        runTest {
            val result = actions.fireNext(ReminderDebugActions.LATE)

            val late = wednesday7.plus(Duration.ofMinutes(61))
            assertEquals(ReminderDebugActions.FireResult.Fired(wednesday7, late, false, ReminderOutcome.MISSED_LATE), result)
            assertEquals(late, clock.now())
        }

    @Test
    fun `예약이 없으면 처리를 부르지 않고 막힌 이유를 돌려준다`() =
        runTest {
            next = ReminderDebugActions.NextReminder(null, true, ReminderBlockedReason.NO_STAGE)

            assertEquals(ReminderDebugActions.FireResult.NotScheduled(ReminderBlockedReason.NO_STAGE), actions.fireNext())
            assertEquals(emptyList<Triple<Instant, Boolean, Instant>>(), fired)
        }

    @Test
    fun `시각 지정·앞당기기·실제 시각은 시계를 옮기고 예약을 다시 계산한다`() =
        runTest {
            actions.fixAt(LocalDateTime.of(2026, 11, 4, 6, 30))
            assertEquals(Instant.parse("2026-11-03T21:30:00Z"), clock.now())
            actions.advance(Duration.ofHours(1))
            assertEquals(Instant.parse("2026-11-03T22:30:00Z"), clock.now())
            actions.resetClock()
            assertEquals(real.now(), clock.now())
            assertEquals(List(3) { RescheduleReason.TIME_CHANGED }, reasons)
        }
}
