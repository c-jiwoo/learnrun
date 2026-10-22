package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.RunSlotKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

class CreateInitialLadderTest {
    private val rules = DefaultLadderRules()
    private val engine = StageRuleEngineImpl(rules)
    private val now = Instant.parse("2026-10-18T14:59:59Z")
    private val zone = ZoneId.of("Asia/Seoul")

    @Test
    fun `세 축의 선택 목표와 페이스를 보존하고 쉽게는 한 번만 적용한다`() {
        val goals =
            listOf(
                Goal(Axis.DURATION, durationMs = 1_200_000) to Goal(Axis.DURATION, durationMs = 1_080_000),
                Goal(Axis.DISTANCE, distanceMeters = 3000.0) to Goal(Axis.DISTANCE, distanceMeters = 2700.0),
                Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1_920_000) to
                    Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1_980_000),
            )
        for ((goal, easier) in goals) {
            for (choice in listOf(LadderChoice.DEFAULT, LadderChoice.EASIER)) {
                val reservation = reservation(goal)
                val initial = engine.createInitialLadder(reservation, choice, 2, clock())
                val expected =
                    if (choice == LadderChoice.EASIER) {
                        easier
                    } else {
                        goal
                    }
                assertEquals(expected, initial.firstStageGoal)
                assertEquals(reservation.recommendedPace, initial.targetPace)
                assertEquals(expected, initial.ladder.firstStageGoal)
                assertEquals(AppliedProfileGoal.from(reservation.axis, reservation.goal), initial.ladder.appliedProfileGoal)
                assertEquals(reservation.measurementId, initial.ladder.basisMeasurementId)
                assertEquals(LadderSource.FIRST_ASSESSMENT, initial.ladder.source)
                assertEquals(1, initial.firstStageNumber)
                assertEquals(initial.ladder.id, initial.ladderId)
                assertEquals(rules.nextStageGoal(goal.axis, expected, goal.distanceMeters), initial.challengeGoal)
                assertTrue(initial.ladder.validate() is DomainResult.Success)
            }
        }
    }

    @Test
    fun `프로필 목표와 추천 단계 목표를 구분하고 목표 미설정도 보관한다`() {
        val requested = Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1_800_000)
        val recommended = Goal(Axis.RECORD, distanceMeters = 3000.0, targetTimeMs = 1_200_000)
        val first =
            engine.createInitialLadder(
                reservation(recommended).copy(goal = requested),
                LadderChoice.DEFAULT,
                3,
                clock(),
            )
        assertEquals(recommended, first.ladder.firstStageGoal)
        assertEquals(AppliedProfileGoal.from(Axis.RECORD, requested), first.ladder.appliedProfileGoal)
        val unset = engine.createInitialLadder(reservation().copy(goal = null), LadderChoice.DEFAULT, 3, clock())
        assertEquals(AppliedProfileGoal.from(Axis.DURATION, null), unset.ladder.appliedProfileGoal)
    }

    @Test
    fun `첫 guide는 실제 N2 N5와 적용 시각의 주를 쓴다`() {
        for (frequency in listOf(2, 5)) {
            var reads = 0
            val advancingClock =
                object : Clock {
                    override fun now(): Instant = now.plusSeconds((reads++ * 2).toLong())

                    override fun zoneId(): ZoneId = zone
                }
            val initial = engine.createInitialLadder(reservation(), LadderChoice.DEFAULT, frequency, advancingClock)
            val guide = initial.firstGuide
            assertEquals(1, reads)
            assertEquals(now, initial.ladder.appliedAt)
            assertEquals(now, guide.createdAt)
            assertEquals(now, guide.updatedAt)
            assertEquals(LocalDate.of(2026, 10, 12), guide.weekStart)
            assertEquals(zone, guide.zoneId)
            assertEquals(initial.ladder.userId, guide.userId)
            assertEquals(frequency, guide.weeklyFrequency)
            assertEquals(List(frequency - 1) { RunSlotKind.MAINTENANCE } + RunSlotKind.CHALLENGE, guide.slotKinds)
            assertEquals(0, guide.completedRuns)
            assertNull(guide.lowerStageSuggestedAt)
            assertTrue(guide.validate() is DomainResult.Success)
        }
    }

    @Test
    fun `상한 목표는 도전이 없고 하한은 쉽게를 적용해도 범위 안이다`() {
        for (goal in listOf(
            Goal(Axis.DURATION, durationMs = 7_200_000),
            Goal(Axis.DISTANCE, distanceMeters = 42_195.0),
            Goal(Axis.RECORD, distanceMeters = 5000.0, targetTimeMs = 1_000),
        )) {
            val initial = engine.createInitialLadder(reservation(goal), LadderChoice.DEFAULT, 2, clock())
            assertNull(initial.challengeGoal)
            assertEquals(1, initial.ladder.maxStageNumber)
        }
        for (goal in listOf(
            Goal(Axis.DURATION, durationMs = 60_000),
            Goal(Axis.DISTANCE, distanceMeters = 100.0),
        )) {
            assertEquals(goal, engine.createInitialLadder(reservation(goal), LadderChoice.EASIER, 5, clock()).firstStageGoal)
        }
    }

    @Test
    fun `동일 예약은 UUID5를 재현하고 다른 예약은 구분한다`() {
        val reservation = reservation()
        val first = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 2, clock())
        val replay = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 5, clock(now.plusSeconds(60)))
        assertEquals(first.ladderId, replay.ladderId)
        assertEquals(5, first.ladderId.value.version())
        assertNotEquals(
            first.ladderId,
            engine.createInitialLadder(reservation.copy(id = id(4)), LadderChoice.DEFAULT, 2, clock()).ladderId,
        )
    }

    @Test
    fun `첫 선택 KEEP과 잘못된 빈도는 거절한다`() {
        assertThrows(IllegalArgumentException::class.java) {
            engine.createInitialLadder(reservation(), LadderChoice.KEEP, 2, clock())
        }
        for (frequency in listOf(1, 6)) {
            assertThrows(IllegalArgumentException::class.java) {
                engine.createInitialLadder(reservation(), LadderChoice.DEFAULT, frequency, clock())
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            engine.createInitialLadder(
                reservation(Goal(Axis.WEIGHT, targetWeightKg = 65.0)),
                LadderChoice.DEFAULT,
                2,
                clock(),
            )
        }
    }

    private fun clock(at: Instant = now): Clock =
        object : Clock {
            override fun now(): Instant = at

            override fun zoneId(): ZoneId = zone
        }

    private fun reservation(goal: Goal = Goal(Axis.DURATION, durationMs = 1_200_000)): LadderReservation =
        LadderReservation(
            id = id(1),
            userId = id(2),
            measurementId = id(3),
            axis = goal.axis,
            goal = goal,
            recommendedFirstGoal = goal,
            reason = "MEASURED",
            recommendedPace = PaceRange(345.0, 375.0),
            choice = null,
            selectedFirstGoal = null,
            selectedAt = null,
            boundary = ReservationBoundary.INITIAL_SELECTION,
            status = LadderReservationStatus.AWAITING_SELECTION,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
        )

    private fun id(n: Int): Id = Id(UUID(0, n.toLong()))
}
