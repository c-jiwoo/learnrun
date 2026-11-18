package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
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

/** 004 T108: 첫 측정 "시작" 확정이 `JourneyRules`의 첫 여정(stage-2.0.0)과 001 Journey를 만든다. */
class CreateInitialLadderTest {
    private val engine = StageRuleEngineImpl()
    private val calculator = LadderCalculator()
    private val now = Instant.parse("2026-10-18T14:59:59Z")
    private val zone = ZoneId.of("Asia/Seoul")

    @Test
    fun `늘리기 예약은 첫 여정 1단계 3_97km와 2단계 도전 목표를 만든다`() {
        val reservation = extendReservation(finalDistance = 5_000.0)

        val initial = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock())
        val ladder = initial.ladder

        assertEquals(StageRuleConfig.RULE_VERSION, ladder.ruleVersion)
        assertEquals(LadderSource.FIRST_ASSESSMENT, ladder.source)
        assertEquals(1, ladder.journeyIndex)
        assertNull(ladder.previousLadderId)
        assertEquals(JourneyKind.EXTEND, ladder.kind)
        assertEquals(1_800_000L, ladder.fixedDurationMs)
        assertEquals(5_000.0, ladder.finalTargetDistanceMeters)
        assertEquals(false, ladder.intermediateGoal)
        assertEquals(19, ladder.maxStageNumber)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0), ladder.journeyGoal)
        assertEquals(reservation.measurementId, ladder.basisMeasurementId)
        // 서버 profileMatches와 같이 시간 고정 30분과 최종 목표 5km를 함께 남긴다.
        assertEquals(
            AppliedProfileGoal(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0), null),
            ladder.appliedProfileGoal,
        )
        assertTrue(ladder.validate() is DomainResult.Success)

        assertEquals(1, initial.firstStageNumber)
        assertEquals(reservation.recommendedFirstGoal, initial.firstStageGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_040.0), initial.challengeGoal)
        assertEquals(reservation.recommendedPace, initial.targetPace)
        assertEquals(ladder.id, initial.ladderId)
    }

    @Test
    fun `첫 여정과 짝인 001 Journey를 함께 만든다`() {
        val reservation = extendReservation(finalDistance = 5_000.0)

        val initial = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock())
        val journey = requireNotNull(initial.journey)

        assertEquals(initial.ladder.journeyId, journey.id)
        assertEquals(initial.ladder.id, journey.ladderId)
        assertEquals(reservation.userId, journey.userId)
        assertEquals(JourneyKind.EXTEND, journey.kind)
        assertEquals(Axis.DURATION, journey.axis)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000), journey.fixedGoal)
        assertEquals(initial.ladder.journeyGoal, journey.finalGoal)
        assertEquals(initial.ladder.maxStageNumber, journey.stageCount)
        assertEquals(JourneyStartBasis.MEASUREMENT, journey.startBasis)
        assertEquals(reservation.measurementId, journey.startBasisId)
        assertEquals(now, journey.startedAt)
        assertNull(journey.endedAt)
        assertTrue(journey.validate() is DomainResult.Success)
    }

    @Test
    fun `줄이기 예약은 10km 75분 59초에서 2단계 73분 33초로 간다`() {
        val first = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 4_559_000)
        val reservation =
            reservation(
                axis = Axis.DISTANCE,
                goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0),
                first = first,
                pace = PaceRange(440.9, 470.9),
                kind = JourneyKind.REDUCE,
            )

        val initial = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock())

        assertEquals(JourneyKind.REDUCE, initial.ladder.kind)
        assertEquals(10_000.0, initial.ladder.targetDistanceMeters)
        assertEquals(first, initial.firstStageGoal)
        // 2026-11-09: 최종 목표가 비었으면 닿을 수 있는 가장 빠른 기록을 1분 올린 값까지 푼다. 첫 칸이 상한 1.0보다 조금 작아
        // 2단계가 열린 여정(73:31)보다 2초 느리다. 고른 여정 목표가 곧 최종 목표다.
        assertEquals(73L * 60_000 + 33_000, initial.challengeGoal?.targetTimeMs)
        assertEquals(30, initial.ladder.maxStageNumber)
        assertEquals(48L * 60_000, initial.ladder.journeyGoal?.targetTimeMs)
        assertEquals(48L * 60_000, initial.ladder.finalTargetRecordMs)
        assertEquals(false, initial.ladder.intermediateGoal)
    }

    @Test
    fun `버티기 예약은 9분에서 30분까지 가고 Journey 최종 목표는 고정값이다`() {
        val reservation =
            reservation(
                axis = Axis.DURATION,
                goal = Goal(Axis.DURATION, durationMs = 1_800_000),
                first = Goal(Axis.DURATION, durationMs = 540_000),
                pace = PaceRange(530.0, 560.0),
                kind = JourneyKind.HOLD,
            )

        val initial = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock())

        assertEquals(JourneyKind.HOLD, initial.ladder.kind)
        assertNull(initial.ladder.startVdot)
        assertEquals(30, initial.ladder.maxStageNumber)
        assertEquals(Goal(Axis.DURATION, durationMs = 577_000), initial.challengeGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000), requireNotNull(initial.journey).finalGoal)
        assertEquals(reservation.recommendedPace, initial.targetPace)
    }

    @Test
    fun `저장된 여정 사다리의 stepAt은 같은 여정 계산 값의 stepAt과 같다`() {
        val initial = engine.createInitialLadder(extendReservation(finalDistance = 5_000.0), LadderChoice.DEFAULT, 3, clock())
        val ladder = initial.ladder
        val plan =
            JourneyLadderPlan(
                kind = requireNotNull(ladder.kind),
                axis = ladder.axis,
                fixedDurationMs = ladder.fixedDurationMs,
                targetDistanceMeters = ladder.targetDistanceMeters,
                firstStageGoal = ladder.firstStageGoal,
                journeyGoal = requireNotNull(ladder.journeyGoal),
                startVdot = ladder.startVdot,
                firstGap = requireNotNull(ladder.firstGap),
                maxStageNumber = ladder.maxStageNumber,
                firstPaceRange = ladder.firstPaceRange,
                ruleVersion = ladder.ruleVersion,
            )

        for (n in 0..ladder.maxStageNumber + 1) {
            assertEquals(calculator.stepAt(plan, n), calculator.stepAt(ladder, n), "stage $n")
        }
        assertNull(requireNotNull(calculator.stepAt(ladder, ladder.maxStageNumber)).challengeGoal)
    }

    @Test
    fun `최종 목표가 없으면 닿을 수 있는 가장 먼 거리를 0_1km 내림한 값까지 30단계 여정을 만들고 최종 목표로 남긴다`() {
        val initial = engine.createInitialLadder(extendReservation(finalDistance = null), LadderChoice.DEFAULT, 3, clock())

        // 2026-11-09: 첫 칸 1.0으로 30단계를 쌓으면 6.26km다. 0.1km 내림한 6.2km가 여정 목표이자 최종 목표다.
        assertEquals(30, initial.ladder.maxStageNumber)
        assertTrue(requireNotNull(initial.ladder.firstGap) < 1.0)
        assertEquals(6_200.0, initial.ladder.finalTargetDistanceMeters)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 6_200.0), initial.ladder.journeyGoal)
        assertEquals(false, initial.ladder.intermediateGoal)
    }

    @Test
    fun `여정 종류가 없는 이전 예약은 1단계 모양으로 종류를 읽는다`() {
        // 고정 시간 20분 프로필에 18분 1단계만 남은 이전 예약은 버티기 18분 → 20분이다.
        val reservation =
            reservation(
                axis = Axis.DURATION,
                goal = Goal(Axis.DURATION, durationMs = 1_200_000),
                first = Goal(Axis.DURATION, durationMs = 1_080_000),
                pace = PaceRange(345.0, 375.0),
                kind = null,
            )

        val initial = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock())

        assertEquals(JourneyKind.HOLD, initial.ladder.kind)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_200_000), initial.ladder.journeyGoal)
    }

    @Test
    fun `첫 guide는 실제 빈도와 적용 시각의 주를 쓴다`() {
        for (frequency in listOf(1, 2, 5, 7)) {
            var reads = 0
            val advancingClock =
                object : Clock {
                    override fun now(): Instant = now.plusSeconds((reads++ * 2).toLong())

                    override fun zoneId(): ZoneId = zone
                }
            val initial = engine.createInitialLadder(extendReservation(5_000.0), LadderChoice.DEFAULT, frequency, advancingClock)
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
    fun `동일 예약은 사다리와 여정 UUID5를 재현하고 다른 예약은 구분한다`() {
        val reservation = extendReservation(5_000.0)
        val first = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 2, clock())
        val replay = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 5, clock(now.plusSeconds(60)))

        assertEquals(first.ladderId, replay.ladderId)
        assertEquals(first.journey?.id, replay.journey?.id)
        assertEquals(5, first.ladderId.value.version())
        assertEquals(5, requireNotNull(first.journey).id.value.version())
        assertNotEquals(first.ladderId, requireNotNull(first.journey).id)
        assertNotEquals(
            first.ladderId,
            engine.createInitialLadder(reservation.copy(id = id(4)), LadderChoice.DEFAULT, 2, clock()).ladderId,
        )
    }

    @Test
    fun `기본값이 아닌 선택은 Validation이다`() {
        for (choice in listOf(LadderChoice.EASIER, LadderChoice.KEEP)) {
            val error =
                assertThrows(JourneyValidationException::class.java) {
                    engine.createInitialLadder(extendReservation(5_000.0), choice, 2, clock())
                }
            assertEquals("choice", error.error.field)
        }
    }

    @Test
    fun `체감 강도와 추천 비율은 결과에 영향을 주지 않는다`() {
        val base = extendReservation(5_000.0)
        // 예약에는 체감 강도가 없고 이유 문구만 다르다. 같은 1단계·페이스면 같은 여정이다.
        val other = base.copy(reason = "EASED_BY_EXERTION")

        assertEquals(
            engine.createInitialLadder(base, LadderChoice.DEFAULT, 3, clock()).ladder,
            engine.createInitialLadder(other, LadderChoice.DEFAULT, 3, clock()).ladder,
        )
    }

    @Test
    fun `여정 축이 아니거나 고정값과 맞지 않는 1단계와 잘못된 빈도는 거절한다`() {
        val record =
            reservation(
                axis = Axis.RECORD,
                goal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_800_000),
                first = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_920_000),
                pace = PaceRange(369.0, 399.0),
                kind = null,
            )
        assertEquals(
            "axis",
            assertThrows(JourneyValidationException::class.java) {
                engine.createInitialLadder(record, LadderChoice.DEFAULT, 2, clock())
            }.error.field,
        )
        // 1단계 고정 시간이 프로필 고정값(30분)과 다르다.
        val mismatched =
            extendReservation(
                5_000.0,
            ).copy(recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 1_200_000, distanceMeters = 3_000.0))
        assertEquals(
            "firstStageGoal",
            assertThrows(JourneyValidationException::class.java) {
                engine.createInitialLadder(mismatched, LadderChoice.DEFAULT, 2, clock())
            }.error.field,
        )
        // 세계 기록 기준을 넘는 1단계는 범위 밖이다.
        val tooFast =
            extendReservation(
                null,
            ).copy(recommendedFirstGoal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 12_000.0))
        assertEquals(
            "firstStageGoal",
            assertThrows(JourneyValidationException::class.java) {
                engine.createInitialLadder(tooFast, LadderChoice.DEFAULT, 2, clock())
            }.error.field,
        )
        for (frequency in listOf(0, 8)) {
            assertThrows(IllegalArgumentException::class.java) {
                engine.createInitialLadder(extendReservation(5_000.0), LadderChoice.DEFAULT, frequency, clock())
            }
        }
    }

    @Test
    fun `버티기는 넘겨받은 중간 목표로 여정을 만들고 intermediateGoal을 남긴다`() {
        val initial =
            engine.createInitialLadder(
                walkRunReservation(),
                LadderChoice.DEFAULT,
                3,
                clock(),
                journeyGoal = minutes(10),
            )

        assertEquals(JourneyKind.HOLD, initial.ladder.kind)
        assertEquals(minutes(10), initial.ladder.journeyGoal)
        assertEquals(true, initial.ladder.intermediateGoal)
        assertEquals(30, initial.ladder.maxStageNumber)
        assertTrue(initial.ladder.validate() is DomainResult.Success)
        // 001 Journey의 버티기 최종 목표는 고정값 그대로다.
        assertEquals(minutes(30), requireNotNull(initial.journey).finalGoal)
        assertEquals(minutes(10), requireNotNull(calculator.stepAt(initial.ladder, 30)).maintenanceGoal)
    }

    @Test
    fun `범위 안이면 기본 선택이 아닌 후보나 단위에 맞는 직접 입력도 받는다`() {
        val five = engine.createInitialLadder(walkRunReservation(), LadderChoice.DEFAULT, 3, clock(), journeyGoal = minutes(5))
        val extend =
            engine.createInitialLadder(
                extendReservation(9_000.0),
                LadderChoice.DEFAULT,
                3,
                clock(),
                journeyGoal = extendGoal(6_100.0),
            )

        assertEquals(minutes(5), five.ladder.journeyGoal)
        assertEquals(true, five.ladder.intermediateGoal)
        // 늘리기는 고른 값이 곧 최종 목표라 중간 목표 사다리가 아니다(2026-11-09).
        assertEquals(extendGoal(6_100.0), extend.ladder.journeyGoal)
        assertEquals(false, extend.ladder.intermediateGoal)
        assertEquals(6_100.0, extend.ladder.finalTargetDistanceMeters)
    }

    @Test
    fun `여정 목표가 범위 밖이거나 단위에 맞지 않으면 Validation이다`() {
        val cases =
            listOf(
                // 2분 42초에서 30단계로 15분 18초까지만 닿는다.
                Triple(walkRunReservation(), minutes(20), "OUT_OF_RANGE"),
                Triple(walkRunReservation(), Goal(Axis.DURATION, durationMs = 120_000), "OUT_OF_RANGE"),
                // 후보가 아닌 직접 입력은 1분 단위여야 한다.
                Triple(walkRunReservation(), Goal(Axis.DURATION, durationMs = 450_000), "OUT_OF_RANGE"),
                Triple(extendReservation(9_000.0), extendGoal(6_300.0), "OUT_OF_RANGE"),
                // 후보가 아닌 직접 입력은 0.1km 단위여야 한다.
                Triple(extendReservation(9_000.0), extendGoal(6_150.0), "OUT_OF_RANGE"),
                Triple(extendReservation(9_000.0), extendGoal(3_900.0), "OUT_OF_RANGE"),
                Triple(extendReservation(9_000.0), Goal(Axis.DURATION, durationMs = 1_200_000, distanceMeters = 5_000.0), "MISMATCH"),
            )
        for ((reservation, goal, code) in cases) {
            val error =
                assertThrows(JourneyValidationException::class.java) {
                    engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock(), journeyGoal = goal)
                }
            assertEquals(code, error.error.code, "$goal")
            assertEquals("journeyGoal", error.error.field)
        }
    }

    @Test
    fun `30단계로 닿아도 늘리기는 범위 안 직접 입력을 받고 그 값이 최종 목표다`() {
        val reservation = extendReservation(5_000.0)

        val chosen = engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock(), journeyGoal = extendGoal(4_900.0)).ladder
        assertEquals(extendGoal(4_900.0), chosen.journeyGoal)
        assertEquals(4_900.0, chosen.finalTargetDistanceMeters)
        assertEquals(false, chosen.intermediateGoal)
        assertEquals(
            engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock()).ladder,
            engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock(), journeyGoal = extendGoal(5_000.0)).ladder,
        )
        assertEquals(false, engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock()).ladder.intermediateGoal)
    }

    @Test
    fun `30단계로 고정값에 닿는 버티기에 다른 여정 목표를 넘기면 Validation이다`() {
        val reservation =
            reservation(
                axis = Axis.DURATION,
                goal = Goal(Axis.DURATION, durationMs = 1_800_000),
                first = Goal(Axis.DURATION, durationMs = 540_000),
                pace = PaceRange(530.0, 560.0),
                kind = JourneyKind.HOLD,
            )

        val error =
            assertThrows(JourneyValidationException::class.java) {
                engine.createInitialLadder(reservation, LadderChoice.DEFAULT, 3, clock(), journeyGoal = minutes(20))
            }
        assertEquals("MISMATCH", error.error.code)
        assertEquals("journeyGoal", error.error.field)
    }

    /** 쉬지 않고 3분을 느리게 달린 측정, 30분 고정의 `firstJourney` 결과(버티기 2분 42초)를 담은 예약. */
    private fun walkRunReservation(): LadderReservation =
        reservation(
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = 1_800_000),
            first = Goal(Axis.DURATION, durationMs = 162_000),
            pace = PaceRange(385.0, 415.0),
            kind = JourneyKind.HOLD,
        )

    private fun minutes(n: Long): Goal = Goal(Axis.DURATION, durationMs = n * 60_000)

    private fun extendGoal(distance: Double): Goal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = distance)

    private fun clock(at: Instant = now): Clock =
        object : Clock {
            override fun now(): Instant = at

            override fun zoneId(): ZoneId = zone
        }

    /** 3km/20분 측정, 30분 고정의 `firstJourney` 결과를 담은 예약. */
    private fun extendReservation(finalDistance: Double?): LadderReservation =
        reservation(
            axis = Axis.DURATION,
            goal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = finalDistance),
            first = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 3_970.0),
            pace = PaceRange(1_800_000.0 / 3_970.0 - 15.0, 1_800_000.0 / 3_970.0 + 15.0),
            kind = JourneyKind.EXTEND,
        )

    private fun reservation(
        axis: Axis,
        goal: Goal?,
        first: Goal,
        pace: PaceRange,
        kind: JourneyKind?,
    ): LadderReservation =
        LadderReservation(
            id = id(1),
            userId = id(2),
            measurementId = id(3),
            axis = axis,
            goal = goal,
            recommendedFirstGoal = first,
            reason = "MEASURED",
            recommendedPace = pace,
            choice = null,
            selectedFirstGoal = null,
            selectedAt = null,
            boundary = ReservationBoundary.INITIAL_SELECTION,
            status = LadderReservationStatus.AWAITING_SELECTION,
            appliedLadderId = null,
            startStageNumber = null,
            appliedAt = null,
            appliedWeek = null,
            journeyKind = kind,
        )

    private fun id(n: Int): Id = Id(UUID(0, n.toLong()))
}
