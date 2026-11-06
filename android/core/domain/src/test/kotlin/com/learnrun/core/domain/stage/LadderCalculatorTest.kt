package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import kotlinx.serialization.json.JsonPrimitive
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/** 004 T010: T011 구현 전에 공개 create·stepAt 계약과 FR-006·007·010·026·034를 고정한다. */
class LadderCalculatorTest {
    private val calculator = LadderCalculator()
    private val goldenFile = GoldenCases.load()
    private val now = Instant.parse("2026-10-19T00:00:00Z")
    private val clock = fixedClock(now)
    private val userId = id(1)
    private val reservationId = id(2)
    private val measurementId = id(3)
    private val firstPace = PaceRange(345.0, 375.0)

    @TestFactory
    fun `공유 golden case의 목표 페이스 최고 단계와 범위 밖 조회가 일치한다`(): List<DynamicTest> =
        goldenFile.cases
            .filter { it.inputEvents.first() is GoldenInputEvent.CreateLadder }
            .map { case ->
                DynamicTest.dynamicTest("${case.id}: ${case.description}") {
                    val input = case.inputEvents.first() as GoldenInputEvent.CreateLadder
                    if (case.expected["rejected"] == JsonPrimitive(true)) {
                        assertThrows(IllegalArgumentException::class.java) { create(input) }
                    } else {
                        val ladder = create(input)
                        val steps =
                            case.inputEvents.filterIsInstance<GoldenInputEvent.StepAt>().map {
                                calculator.stepAt(
                                    ladder,
                                    it.stageNumber,
                                )
                            }

                        assertEquals("stage-1.0.0", ladder.ruleVersion)
                        assertEquals(goldenFile.ruleVersion, ladder.ruleVersion)
                        assertEquals(input.firstStageNumber, ladder.firstStageNumber)
                        assertEquals(requireNotNull(steps.first()).maintenanceGoal, ladder.firstStageGoal)
                        case.assertResult(ladder.maxStageNumber, steps)
                        assertLadderInvariants(ladder)
                    }
                }
            }

    @ParameterizedTest
    @EnumSource(LadderSource::class)
    fun `같은 소유자와 근거는 시각과 계산기 인스턴스가 달라도 같은 UUIDv5다`(source: LadderSource) {
        val basis = basis(source)
        val first = create(source = source, basis = basis)
        val replay =
            create(
                calculator = LadderCalculator(),
                source = source,
                basis = basis,
                clock = fixedClock(now.plusSeconds(86_400)),
            )

        assertEquals(first.id, replay.id)
        assertEquals(5, first.id.value.version())
        assertEquals(2, first.id.value.variant())
        assertEquals(userId, first.userId)
        assertEquals(basis, first.basis)
        assertEquals(source, first.source)
        assertEquals(now, first.createdAt)
        assertEquals(now, first.appliedAt)
    }

    @ParameterizedTest
    @EnumSource(LadderSource::class)
    fun `사다리 식별자는 소유자나 근거 예약이 다르면 달라진다`(source: LadderSource) {
        val basis = basis(source)
        val original = create(source = source, basis = basis)
        val otherOwner = create(source = source, basis = basis.copy(userId = id(4)))
        val otherBasis =
            if (source == LadderSource.GOAL_CHANGE) {
                basis.copy(goalChangeReservationId = id(5))
            } else {
                basis.copy(ladderReservationId = id(5))
            }

        assertNotEquals(original.id, otherOwner.id)
        assertNotEquals(original.id, create(source = source, basis = otherBasis).id)
    }

    @Test
    fun `생성 때 현재 규칙 버전을 저장하고 저장된 사다리를 같은 목표로 재현한다`() {
        val stored = storedLadder()
        val replay = requireNotNull(LadderCalculator(StageRuleConfig()).stepAt(stored, 2))

        assertEquals("stage-1.0.0", create().ruleVersion)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_320_000L), replay.maintenanceGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_440_000L), replay.challengeGoal)
        assertEquals(firstPace, replay.paceRange)
        assertLadderInvariants(stored)
    }

    @Test
    fun `알 수 없는 저장 규칙 버전을 현재 기본값으로 계산하지 않는다`() {
        val stored = storedLadder().copy(ruleVersion = "stage-unknown")

        assertThrows(IllegalArgumentException::class.java) { calculator.stepAt(stored, 2) }
    }

    @TestFactory
    fun `같은 규칙 버전으로 수치를 바꿔 저장된 사다리를 재해석할 수 없다`(): List<DynamicTest> {
        val canonical = StageRuleConfig()
        val changedConfigs =
            listOf(
                "durationStepMs" to canonical.copy(durationStepMs = 180_000L),
                "distanceStepMeters" to canonical.copy(distanceStepMeters = 500L),
                "recordStepMs" to canonical.copy(recordStepMs = 120_000L),
                "minDurationMs" to canonical.copy(minDurationMs = 120_000L),
                "maxDurationMs" to canonical.copy(maxDurationMs = 3_600_000L),
                "minDistanceMeters" to canonical.copy(minDistanceMeters = 200.0),
                "maxDistanceMeters" to canonical.copy(maxDistanceMeters = 40_000.0),
                "minRecordMs" to canonical.copy(minRecordMs = 2_000L),
                "maxStagesPerLadder" to canonical.copy(maxStagesPerLadder = 20),
                "recordPaceFloorSecPerKm" to canonical.copy(recordPaceFloorSecPerKm = 2.0),
            )

        return changedConfigs.map { (field, changed) ->
            DynamicTest.dynamicTest("stage-1.0.0: $field 변경 거절") {
                val stored = storedLadder()

                assertEquals(StageRuleConfig.DEFAULT.ruleVersion, changed.ruleVersion)
                assertThrows(IllegalArgumentException::class.java) {
                    LadderCalculator(changed).stepAt(stored, 2)
                }
            }
        }
    }

    private fun assertLadderInvariants(ladder: StageLadder) {
        assertTrue(ladder.maxStageNumber - ladder.firstStageNumber + 1 in 1..30)
        assertNull(calculator.stepAt(ladder, ladder.firstStageNumber - 1))
        assertNull(calculator.stepAt(ladder, ladder.maxStageNumber + 1))
        val original = ladder.copy()

        for (stage in ladder.firstStageNumber..ladder.maxStageNumber) {
            val step = requireNotNull(calculator.stepAt(ladder, stage))
            val next = calculator.stepAt(ladder, stage + 1)

            assertEquals(stage, step.stageNumber)
            assertEquals(next?.maintenanceGoal, step.challengeGoal, "stage=$stage")
            assertEquals(stage == ladder.maxStageNumber, step.isMaxStage)
            assertEquals(ladder.axis, step.maintenanceGoal.axis)
            assertTrue(step.paceRange.fastSecPerKm > 0.0)
            assertTrue(step.paceRange.fastSecPerKm <= step.paceRange.slowSecPerKm)
            if (ladder.axis == Axis.RECORD) {
                assertEquals(ladder.targetDistanceMeters, step.maintenanceGoal.distanceMeters)
            } else {
                assertEquals(ladder.firstPaceRange, step.paceRange)
            }
            if (next != null) {
                assertNotEquals(step.maintenanceGoal, next.maintenanceGoal, "stage=$stage: 같은 목표의 단계를 늘리면 안 된다")
            } else {
                assertNull(step.challengeGoal)
            }
        }

        assertEquals(original, ladder, "조회로 저장된 사다리가 바뀌면 안 된다")
    }

    private fun create(input: GoldenInputEvent.CreateLadder): StageLadder =
        create(
            goal = input.firstGoal,
            axis = input.axis,
            pace = input.firstPace,
            firstStageNumber = input.firstStageNumber,
            source = if (input.firstStageNumber == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
            targetDistanceMeters = input.targetDistanceMeters,
        )

    private fun create(
        calculator: LadderCalculator = this.calculator,
        goal: Goal = Goal(Axis.DURATION, durationMs = 1_200_000L),
        axis: Axis = goal.axis,
        pace: PaceRange = firstPace,
        firstStageNumber: Int = 1,
        source: LadderSource = LadderSource.FIRST_ASSESSMENT,
        basis: LadderBasis = basis(source),
        targetDistanceMeters: Double? = if (goal.axis == Axis.RECORD) goal.distanceMeters else null,
        clock: Clock = this.clock,
    ): StageLadder =
        calculator.create(
            source = source,
            axis = axis,
            targetDistanceMeters = targetDistanceMeters,
            firstGoal = goal,
            firstPace = pace,
            firstStageNumber = firstStageNumber,
            basis = basis,
            clock = clock,
        )

    private fun basis(source: LadderSource): LadderBasis =
        if (source == LadderSource.GOAL_CHANGE) {
            LadderBasis(userId = userId, goalChangeReservationId = reservationId, basisRunId = id(6))
        } else {
            LadderBasis(userId = userId, ladderReservationId = reservationId, basisMeasurementId = measurementId)
        }

    private fun storedLadder(): StageLadder =
        StageLadder(
            id = Id(UUID.fromString("00000000-0000-5000-8000-000000000007")),
            userId = userId,
            axis = Axis.DURATION,
            targetDistanceMeters = null,
            source = LadderSource.FIRST_ASSESSMENT,
            ladderReservationId = reservationId,
            goalChangeReservationId = null,
            basisRunId = null,
            basisMeasurementId = measurementId,
            firstStageNumber = 1,
            firstStageGoal = Goal(Axis.DURATION, durationMs = 1_200_000L),
            firstPaceRange = firstPace,
            maxStageNumber = 30,
            ruleVersion = "stage-1.0.0",
            createdAt = now,
            appliedAt = now,
            revision = 0L,
            updatedAt = now,
        )

    private fun fixedClock(at: Instant): Clock =
        object : Clock {
            override fun now(): Instant = at

            override fun zoneId(): ZoneId = ZoneId.of("Asia/Seoul")
        }

    private fun id(number: Int): Id = Id(UUID.fromString("00000000-0000-4000-8000-${number.toString().padStart(12, '0')}"))
}
