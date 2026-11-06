package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.LadderStep
import com.learnrun.core.domain.stage.model.StageLadder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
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
import kotlin.math.pow

/**
 * 004 T010·T101: 공개 create·stepAt 계약과 FR-006·007·010·034를 고정한다.
 * stage-2.0.0 여정 계산은 [JourneyLadderInput]·[JourneyLadderPlan]으로, 저장된 stage-1.0.0 사다리는 그 버전의 고정 폭 규칙으로 읽는다.
 */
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
    fun `저장된 stage-1_0_0 사다리를 공유 golden case대로 고정 폭 규칙으로 읽는다`(): List<DynamicTest> =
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

                        assertEquals(StageRuleConfig.LEGACY_RULE_VERSION, ladder.ruleVersion)
                        assertEquals(goldenFile.ruleVersion, ladder.ruleVersion)
                        assertEquals(input.firstStageNumber, ladder.firstStageNumber)
                        assertEquals(requireNotNull(steps.first()).maintenanceGoal, ladder.firstStageGoal)
                        case.assertResult(ladder.maxStageNumber, steps)
                        assertLadderInvariants(ladder)
                    }
                }
            }

    @ParameterizedTest
    // 이전 규칙 create는 여정 전 출처 세 개만 받는다. NEXT_JOURNEY·LEGACY_RESET은 여정 사다리 경로가 맡는다.
    @EnumSource(LadderSource::class, names = ["FIRST_ASSESSMENT", "REASSESSMENT", "GOAL_CHANGE"])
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
    // 이전 규칙 create는 여정 전 출처 세 개만 받는다. NEXT_JOURNEY·LEGACY_RESET은 여정 사다리 경로가 맡는다.
    @EnumSource(LadderSource::class, names = ["FIRST_ASSESSMENT", "REASSESSMENT", "GOAL_CHANGE"])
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
    fun `기존 생성 경로는 stage-1_0_0을 저장하고 저장된 사다리를 같은 목표로 재현한다`() {
        val stored = storedLadder()
        val replay = requireNotNull(LadderCalculator(StageRuleConfig()).stepAt(stored, 2))

        assertEquals(StageRuleConfig.LEGACY_RULE_VERSION, create().ruleVersion)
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

    // ---- stage-2.0.0 여정(FR-007·010) ----

    @TestFactory
    fun `공유 golden 여정 케이스의 단계 수 첫 칸 목표 페이스가 일치한다`(): List<DynamicTest> =
        GoldenCases.loadSection("journeyLadderCases").map { case ->
            DynamicTest.dynamicTest("${case.id}: ${case.description}") {
                val create = case.inputEvents.first()
                require(create.text("type") == "createJourney") { "${case.id}: 첫 이벤트는 createJourney여야 한다" }
                val input = journeyInput(create)
                if (case.expected["rejected"] != null) {
                    assertEquals("INTERMEDIATE_GOAL_REQUIRED", case.expected.text("rejected"))
                    assertThrows(JourneyGoalUnreachableException::class.java) { calculator.create(input) }
                    return@dynamicTest
                }
                val plan = calculator.create(input)
                val expected = case.expected

                assertEquals(StageRuleConfig.RULE_VERSION, plan.ruleVersion)
                assertEquals(expected.getValue("maxStageNumber").jsonPrimitive.int, plan.maxStageNumber)
                assertEquals(expected.number("firstGap"), plan.firstGap, GOLDEN_TOLERANCE, "firstGap")
                val startVdot = expected.getValue("startVdot")
                if (startVdot == JsonNull) {
                    assertNull(plan.startVdot)
                } else {
                    assertEquals(startVdot.jsonPrimitive.double, requireNotNull(plan.startVdot), GOLDEN_TOLERANCE, "startVdot")
                }
                assertEquals(GoldenCases.parseGoal(expected.getValue("journeyGoal").jsonObject), plan.journeyGoal)

                val stages = case.inputEvents.drop(1).map { it.getValue("stageNumber").jsonPrimitive.int }
                val steps = expected.getValue("steps").jsonArray
                assertEquals(stages.size, steps.size, "${case.id}: stepAt과 steps 개수")
                stages.zip(steps).forEach { (stage, step) ->
                    val actual = calculator.stepAt(plan, stage)
                    if (step == JsonNull) {
                        assertNull(actual, "${case.id}: $stage 단계는 없어야 한다")
                    } else {
                        assertStep(step.jsonObject, requireNotNull(actual), "${case.id}[$stage]")
                    }
                }
                assertJourneyInvariants(plan)
            }
        }

    @Test
    fun `늘리기 30분 3_97km에서 5km는 마지막 칸 하한 때문에 19단계로 줄어든다`() {
        val plan = calculator.create(extend(firstDistance = 3_970.0, finalDistance = 5_000.0))
        val q = StageRuleConfig.DEFAULT.gapDecayRatio

        // research §13·spec US1은 17단계·첫 칸 약 0.53점으로 적었지만 같은 식(Σ x·q^k = 목표 차이, 마지막 칸 ≥ 0.3점)으로 풀면
        // 19단계·첫 칸 약 0.592점이다. 30단계에서 줄여 가며 마지막 칸이 0.3점 이상이 되는 가장 큰 단계 수를 고른다.
        assertEquals(19, plan.maxStageNumber)
        assertEquals(0.592, plan.firstGap, 0.001)
        assertTrue(plan.firstGap * q.pow(17) >= 0.3)
        val delta = Vdot.of(5_000.0, 1_800_000.0) - Vdot.of(3_970.0, 1_800_000.0)
        val gapAt20 = delta * (1 - q) / (1 - q.pow(19))
        assertTrue(gapAt20 * q.pow(18) < 0.3, "20단계면 마지막 칸이 0.3점보다 작다")
        assertEquals(22.95, requireNotNull(plan.startVdot), 0.005)
        assertEquals(extendGoal(5_000.0), requireNotNull(calculator.stepAt(plan, 19)).maintenanceGoal)
    }

    @Test
    fun `최종 목표가 없으면 첫 칸 1점으로 2단계 4_10km 3단계 4_22km를 만든다`() {
        val plan = calculator.create(extend(firstDistance = 3_970.0, finalDistance = null))

        assertEquals(1.0, plan.firstGap)
        assertEquals(30, plan.maxStageNumber)
        assertEquals(extendGoal(4_100.0), requireNotNull(calculator.stepAt(plan, 2)).maintenanceGoal)
        assertEquals(extendGoal(4_220.0), requireNotNull(calculator.stepAt(plan, 3)).maintenanceGoal)
        assertEquals(requireNotNull(calculator.stepAt(plan, 30)).maintenanceGoal, plan.journeyGoal)
    }

    @Test
    fun `줄이기 10km 75분 59초의 2단계는 73분 31초다`() {
        val plan = calculator.create(reduce(firstRecordMs = 4_559_000L, finalRecordMs = null))

        assertEquals(reduceGoal(4_411_000L), requireNotNull(calculator.stepAt(plan, 2)).maintenanceGoal)
    }

    @Test
    fun `버티기 9분에서 30분은 30단계 첫 칸 약 6_9퍼센트 2단계 9분 37초다`() {
        val plan = calculator.create(holdDuration(firstMs = 540_000L, goalMs = 1_800_000L))

        assertEquals(30, plan.maxStageNumber)
        assertEquals(0.069, plan.firstGap, 0.001)
        assertNull(plan.startVdot)
        assertEquals(Goal(Axis.DURATION, durationMs = 577_000L), requireNotNull(calculator.stepAt(plan, 2)).maintenanceGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000L), requireNotNull(calculator.stepAt(plan, 30)).maintenanceGoal)
    }

    @Test
    fun `버티기 2분 42초는 비율 칸이 15초보다 작아 15초 하한을 따른다`() {
        val plan = calculator.create(holdDuration(firstMs = 162_000L, goalMs = 600_000L))
        val durations = (1..4).map { requireNotNull(requireNotNull(calculator.stepAt(plan, it)).maintenanceGoal.durationMs) }

        assertTrue(162_000.0 * plan.firstGap < 15_000.0)
        assertEquals(listOf(162_000L, 177_000L, 192_000L, 207_000L), durations)
    }

    @Test
    fun `버티기 칸이 하한에 걸리면 단계 수를 줄여 다시 푼다`() {
        val plan = calculator.create(holdDuration(firstMs = 1_200_000L, goalMs = 1_320_000L))
        val q = StageRuleConfig.DEFAULT.gapDecayRatio

        assertEquals(8, plan.maxStageNumber)
        assertTrue(plan.firstGap * q.pow(plan.maxStageNumber - 2) >= 0.01)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_320_000L), requireNotNull(calculator.stepAt(plan, 8)).maintenanceGoal)
    }

    @Test
    fun `세계 기록 기준에 먼저 닿으면 그 단계에서 여정이 끝난다`() {
        val extend =
            calculator.create(
                extend(firstDistance = 40_000.0, finalDistance = null, fixedDurationMs = 7_200_000L, pace = PaceRange(165.0, 195.0)),
            )
        val reduce =
            calculator.create(
                JourneyLadderInput(
                    kind = JourneyKind.REDUCE,
                    axis = Axis.DISTANCE,
                    fixedDurationMs = null,
                    targetDistanceMeters = 5_000.0,
                    firstStageGoal = Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 810_000L),
                    journeyGoal = null,
                    firstPaceRange = PaceRange(147.0, 177.0),
                ),
            )
        val limit = WorldRecordLimit()

        assertEquals(7, extend.maxStageNumber)
        assertEquals(42_000.0, extend.journeyGoal.distanceMeters)
        assertTrue(limit.isDistanceInRange(7_200_000L, 42_000.0))
        assertEquals(9, reduce.maxStageNumber)
        assertEquals(756_000L, reduce.journeyGoal.targetTimeMs)
        assertTrue(limit.isRecordInRange(5_000.0, 756_000L))
        assertNull(requireNotNull(calculator.stepAt(reduce, 9)).challengeGoal)
    }

    @Test
    fun `30단계 첫 칸 상한으로 여정 목표에 닿지 않으면 중간 목표가 필요하다`() {
        assertThrows(JourneyGoalUnreachableException::class.java) {
            calculator.create(holdDuration(firstMs = 162_000L, goalMs = 1_800_000L))
        }
        assertThrows(JourneyGoalUnreachableException::class.java) {
            calculator.create(extend(firstDistance = 3_970.0, finalDistance = 9_000.0))
        }
    }

    @Test
    fun `늘리기는 10m 내림 줄이기는 1초 올림이고 마지막 단계는 여정 목표 그대로다`() {
        val extend = calculator.create(extend(firstDistance = 3_970.0, finalDistance = 5_000.0))
        val reduce = calculator.create(reduce(firstRecordMs = 4_559_000L, finalRecordMs = 4_102_500L))

        (2 until extend.maxStageNumber).forEach {
            val distance = requireNotNull(requireNotNull(calculator.stepAt(extend, it)).maintenanceGoal.distanceMeters)
            assertEquals(0.0, distance % 10.0, "늘리기 $it 단계")
        }
        (2 until reduce.maxStageNumber).forEach {
            val record = requireNotNull(requireNotNull(calculator.stepAt(reduce, it)).maintenanceGoal.targetTimeMs)
            assertEquals(0L, record % 1_000L, "줄이기 $it 단계")
        }
        assertEquals(reduceGoal(4_102_500L), requireNotNull(calculator.stepAt(reduce, reduce.maxStageNumber)).maintenanceGoal)
    }

    @Test
    fun `단계별 페이스 중심을 다시 잡고 폭은 1단계와 같게 둔다`() {
        val extend = calculator.create(extend(firstDistance = 3_970.0, finalDistance = null))
        val reduce = calculator.create(reduce(firstRecordMs = 4_559_000L, finalRecordMs = null))
        val hold = calculator.create(holdDuration(firstMs = 540_000L, goalMs = 1_800_000L))

        val extendStep = requireNotNull(calculator.stepAt(extend, 2))
        assertEquals(1_800.0 / 4.1 - 15.0, extendStep.paceRange.fastSecPerKm, 1e-9)
        assertEquals(1_800.0 / 4.1 + 15.0, extendStep.paceRange.slowSecPerKm, 1e-9)
        val reduceStep = requireNotNull(calculator.stepAt(reduce, 2))
        assertEquals(441.1 - 15.0, reduceStep.paceRange.fastSecPerKm, 1e-9)
        assertEquals(441.1 + 15.0, reduceStep.paceRange.slowSecPerKm, 1e-9)
        (1..hold.maxStageNumber).forEach {
            assertEquals(hold.firstPaceRange, requireNotNull(calculator.stepAt(hold, it)).paceRange)
        }
        assertEquals(extend.firstPaceRange, requireNotNull(calculator.stepAt(extend, 1)).paceRange)
    }

    @Test
    fun `stage-2 사다리는 stage-1 고정 폭 규칙으로 다시 계산하지 않는다`() {
        val plan = calculator.create(extend(firstDistance = 3_970.0, finalDistance = 5_000.0))

        assertThrows(IllegalArgumentException::class.java) {
            calculator.stepAt(plan.copy(ruleVersion = StageRuleConfig.LEGACY_RULE_VERSION), 2)
        }
        assertThrows(IllegalArgumentException::class.java) { calculator.stepAt(storedLadder().copy(ruleVersion = "stage-2.0.0"), 2) }
    }

    @Test
    fun `여정 입력의 종류와 축 고정값이 맞지 않으면 거절한다`() {
        val valid = extend(firstDistance = 3_970.0, finalDistance = 5_000.0)

        assertThrows(IllegalArgumentException::class.java) { calculator.create(valid.copy(axis = Axis.DISTANCE)) }
        assertThrows(IllegalArgumentException::class.java) { calculator.create(valid.copy(axis = Axis.RECORD)) }
        assertThrows(IllegalArgumentException::class.java) { calculator.create(valid.copy(fixedDurationMs = null)) }
        assertThrows(IllegalArgumentException::class.java) { calculator.create(valid.copy(journeyGoal = extendGoal(3_000.0))) }
        assertThrows(IllegalArgumentException::class.java) {
            calculator.create(holdDuration(firstMs = 540_000L, goalMs = 1_800_000L).copy(journeyGoal = null))
        }
    }

    private fun assertJourneyInvariants(plan: JourneyLadderPlan) {
        assertTrue(plan.maxStageNumber in 1..30)
        assertNull(calculator.stepAt(plan, 0))
        assertNull(calculator.stepAt(plan, plan.maxStageNumber + 1))
        assertEquals(plan.firstStageGoal, requireNotNull(calculator.stepAt(plan, 1)).maintenanceGoal)
        assertEquals(plan.journeyGoal, requireNotNull(calculator.stepAt(plan, plan.maxStageNumber)).maintenanceGoal)
        for (stage in 1..plan.maxStageNumber) {
            val step = requireNotNull(calculator.stepAt(plan, stage))
            val next = calculator.stepAt(plan, stage + 1)

            assertEquals(next?.maintenanceGoal, step.challengeGoal, "stage=$stage")
            assertEquals(stage == plan.maxStageNumber, step.isMaxStage)
            assertEquals(plan.axis, step.maintenanceGoal.axis)
            assertTrue(step.validate() is DomainResult.Success, "stage=$stage")
            if (next != null) assertNotEquals(step.maintenanceGoal, next.maintenanceGoal, "stage=$stage")
        }
    }

    private fun assertStep(
        expected: JsonObject,
        actual: LadderStep,
        path: String,
    ) {
        assertEquals(expected.getValue("stageNumber").jsonPrimitive.int, actual.stageNumber, path)
        assertEquals(GoldenCases.parseGoal(expected.getValue("maintenanceGoal").jsonObject), actual.maintenanceGoal, path)
        val challenge = expected.getValue("challengeGoal")
        assertEquals(if (challenge == JsonNull) null else GoldenCases.parseGoal(challenge.jsonObject), actual.challengeGoal, path)
        val pace = expected.getValue("paceRange").jsonObject
        assertEquals(pace.number("fastSecPerKm"), actual.paceRange.fastSecPerKm, GOLDEN_TOLERANCE, "$path.fast")
        assertEquals(pace.number("slowSecPerKm"), actual.paceRange.slowSecPerKm, GOLDEN_TOLERANCE, "$path.slow")
        assertEquals(expected.getValue("isMaxStage").jsonPrimitive.boolean, actual.isMaxStage, path)
    }

    private fun journeyInput(event: JsonObject): JourneyLadderInput =
        JourneyLadderInput(
            kind = JourneyKind.valueOf(event.text("kind")),
            axis = Axis.valueOf(event.text("axis")),
            fixedDurationMs = event.orNull("fixedDurationMs")?.jsonPrimitive?.long,
            targetDistanceMeters = event.orNull("targetDistanceMeters")?.jsonPrimitive?.double,
            firstStageGoal = GoldenCases.parseGoal(event.getValue("firstStageGoal").jsonObject),
            journeyGoal = event.orNull("journeyGoal")?.let { GoldenCases.parseGoal(it.jsonObject) },
            firstPaceRange = GoldenCases.parsePace(event.getValue("firstPaceRange").jsonObject),
        )

    private fun extend(
        firstDistance: Double,
        finalDistance: Double?,
        fixedDurationMs: Long = 1_800_000L,
        pace: PaceRange = PaceRange(438.0, 468.0),
    ): JourneyLadderInput =
        JourneyLadderInput(
            kind = JourneyKind.EXTEND,
            axis = Axis.DURATION,
            fixedDurationMs = fixedDurationMs,
            targetDistanceMeters = null,
            firstStageGoal = extendGoal(firstDistance, fixedDurationMs),
            journeyGoal = finalDistance?.let { extendGoal(it, fixedDurationMs) },
            firstPaceRange = pace,
        )

    private fun reduce(
        firstRecordMs: Long,
        finalRecordMs: Long?,
    ): JourneyLadderInput =
        JourneyLadderInput(
            kind = JourneyKind.REDUCE,
            axis = Axis.DISTANCE,
            fixedDurationMs = null,
            targetDistanceMeters = 10_000.0,
            firstStageGoal = reduceGoal(firstRecordMs),
            journeyGoal = finalRecordMs?.let { reduceGoal(it) },
            firstPaceRange = PaceRange(441.0, 471.0),
        )

    private fun holdDuration(
        firstMs: Long,
        goalMs: Long,
    ): JourneyLadderInput =
        JourneyLadderInput(
            kind = JourneyKind.HOLD,
            axis = Axis.DURATION,
            fixedDurationMs = 1_800_000L,
            targetDistanceMeters = null,
            firstStageGoal = Goal(Axis.DURATION, durationMs = firstMs),
            journeyGoal = Goal(Axis.DURATION, durationMs = goalMs),
            firstPaceRange = PaceRange(600.0, 630.0),
        )

    private fun extendGoal(
        distanceMeters: Double,
        fixedDurationMs: Long = 1_800_000L,
    ): Goal = Goal(Axis.DURATION, durationMs = fixedDurationMs, distanceMeters = distanceMeters)

    private fun reduceGoal(recordMs: Long): Goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = recordMs)

    private fun JsonObject.number(key: String): Double = getValue(key).jsonPrimitive.double

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun JsonObject.orNull(key: String): JsonElement? = getValue(key).takeUnless { it == JsonNull }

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

    private companion object {
        // golden 기대값은 Python 참조 구현으로 낸 값이다. 부동소수 값은 이 오차 안에서 비교한다.
        const val GOLDEN_TOLERANCE = 1e-6
    }
}
