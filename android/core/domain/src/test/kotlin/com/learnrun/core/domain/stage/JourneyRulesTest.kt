package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

class JourneyRulesTest {
    private val rules = DefaultJourneyRules()
    private val calculator = LadderCalculator()
    private val epoch = Instant.parse("2026-11-02T00:00:00Z")
    private val zone = ZoneId.of("Asia/Seoul")

    @TestFactory
    fun `공유 golden 여정 규칙 케이스가 일치한다`(): List<DynamicTest> =
        GoldenCases.loadSection("journeyRuleCases").map { case ->
            DynamicTest.dynamicTest("${case.id}: ${case.description}") {
                require(case.inputEvents.size == 1) { "${case.id}: 이벤트는 하나다" }
                val event = case.inputEvents.single()
                val rejected = case.expected["rejected"]
                if (rejected != null) {
                    val error = assertThrows(JourneyValidationException::class.java) { evaluate(event) }
                    assertEquals(rejected.jsonObject.text("code"), error.error.code, case.id)
                    assertEquals(rejected.jsonObject.text("field"), error.error.field, case.id)
                    return@dynamicTest
                }
                assertClose(case.expected.getValue("result"), evaluate(event), "${case.id}.result")
            }
        }

    @Test
    fun `3km 20분 측정과 30분 고정이면 늘리기 1단계는 3_97km이다`() {
        val preview = rules.firstJourney(measurement(3_000.0, 1_200_000), duration(30, finalDistance = 5_000.0))

        // 30분 예상 거리는 4414.97m다. research §13 예시는 4.41km다. × 0.9 → 3973.5m → 10m 내림 3970m.
        assertEquals(4_414.97, Vdot.distanceMeters(rules.vdot(3_000.0, 1_200_000), 1_800_000.0), 0.01)
        assertEquals(JourneyKind.EXTEND, preview.kind)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 3_970.0), preview.firstStageGoal)
        assertEquals(PaceRange(1_800_000.0 / 3_970.0 - 15.0, 1_800_000.0 / 3_970.0 + 15.0), preview.firstPaceRange)
        // research §13·spec US1: 같은 식으로 풀면 19단계·첫 칸 약 0.59점이다.
        assertEquals(19, preview.maxStageNumber)
        assertEquals(0.592, preview.firstGap, 0.001)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0), preview.journeyGoal)
        assertNull(preview.holdReason)
        // 2026-11-09: 30단계로 닿아도 늘리기는 넣은 최종 목표 하나를 후보로 둔다.
        assertEquals(listOf(preview.journeyGoal), preview.intermediateOptions)
        assertNull(preview.recommendedFinalTarget)
    }

    @Test
    fun `4km 26분 측정과 10km 고정이면 줄이기 1단계는 75분 59초이고 추천 목표 기록은 68분 23초다`() {
        val preview = rules.firstJourney(measurement(4_000.0, 1_560_000), distance(10_000.0))

        assertEquals(JourneyKind.REDUCE, preview.kind)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 75L * 60_000 + 59_000), preview.firstStageGoal)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 68L * 60_000 + 23_000), preview.recommendedFinalTarget)
        // 2026-11-09: 최종 목표가 비었으면 첫 칸 1.0으로 닿는 47:45를 1분 올린 48:00까지 푼다. 열린 여정(73:31)보다 2단계가 2초 느리다.
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 48L * 60_000), preview.journeyGoal)
        val second = requireNotNull(calculator.stepAt(preview.plan, 2))
        assertEquals(73L * 60_000 + 33_000, second.maintenanceGoal.targetTimeMs)
        assertEquals(30, preview.maxStageNumber)
        assertTrue(preview.firstGap < 1.0)
    }

    @Test
    fun `1단계 페이스가 8분 30초보다 느리면 버티기 9분에서 30분으로 시작한다`() {
        val preview = rules.firstJourney(measurement(1_100.0, 600_000), duration(30))

        // 늘리기로 풀면 1단계가 2.79km라 1km당 10분 45초다. 걷기 기준보다 느리므로 측정 10분 × 0.9 = 9분 버티기다.
        assertEquals(JourneyKind.HOLD, preview.kind)
        assertEquals(HoldReason.WALKING_PACE, preview.holdReason)
        assertEquals(Goal(Axis.DURATION, durationMs = 540_000), preview.firstStageGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000), preview.journeyGoal)
        assertEquals(30, preview.maxStageNumber)
        assertEquals(0.069, preview.firstGap, 0.001)
        assertNull(preview.startVdot)
        assertEquals(9L * 60_000 + 37_000, requireNotNull(calculator.stepAt(preview.plan, 2)).maintenanceGoal.durationMs)
        // 버티기 페이스 범위 중심은 측정 평균 페이스(10분 ÷ 1.1km)다.
        assertEquals(PaceRange(600_000.0 / 1_100.0 - 15.0, 600_000.0 / 1_100.0 + 15.0), preview.firstPaceRange)
    }

    @Test
    fun `쉬지 않고 3분을 느리게 달리면 버티기 2분 42초와 범위 안 이정표 중간 목표를 준다`() {
        val preview = rules.firstJourney(measurement(300.0, 180_000), duration(30))

        assertEquals(JourneyKind.HOLD, preview.kind)
        assertEquals(HoldReason.WALKING_PACE, preview.holdReason)
        assertEquals(Goal(Axis.DURATION, durationMs = 162_000), preview.firstStageGoal)
        // 첫 칸 10%로 30단계를 쌓아도 15분 18초까지라 30분에 닿지 않는다. 범위 안 이정표는 5분·10분이다.
        assertEquals(Goal(Axis.DURATION, durationMs = 918_000), preview.reachableGoal)
        assertEquals(listOf(minutes(5), minutes(10)), preview.intermediateOptions)
        assertEquals(minutes(10), preview.defaultIntermediate)
        assertEquals(minutes(10), preview.journeyGoal)
        assertTrue(preview.intermediateGoal)
        assertEquals(30, preview.maxStageNumber)
    }

    // T165: 2026-11-09 전 처음 달려요(WALK_RUN) 측정도 가장 긴 연속 구간 없이 같은 규칙으로 판단한다(FR-036).
    @Test
    fun `처음 달려요 측정도 같은 측정값이면 일반 측정과 같은 첫 여정이다`() {
        for ((distance, sustained) in listOf(1_100.0 to 600_000L, 3_000.0 to 1_200_000L, 300.0 to 180_000L)) {
            assertEquals(
                rules.firstJourney(measurement(distance, sustained), duration(30)),
                rules.firstJourney(measurement(distance, sustained, AssessmentConfiguration.WALK_RUN), duration(30)),
            )
        }
    }

    @Test
    fun `버티기가 30단계로 고정값에 닿으면 중간 목표 후보와 닿을 수 있는 최대값과 직접 입력 범위가 비어 있다`() {
        for (preview in listOf(
            rules.firstJourney(measurement(1_100.0, 600_000), duration(30)),
            rules.firstJourney(measurement(900.0, 600_000), distance(3_000.0)),
        )) {
            assertEquals(JourneyKind.HOLD, preview.kind)
            assertTrue(preview.intermediateOptions.isEmpty())
            assertTrue(!preview.showsGoalPicker)
            assertNull(preview.reachableGoal)
            assertNull(preview.defaultIntermediate)
            assertNull(preview.goalInputRange)
            assertTrue(!preview.intermediateGoal)
        }
    }

    @Test
    fun `늘리기가 30단계로 최종 목표에 못 닿으면 가장 먼 거리를 0_1km 내림한 값 하나를 후보이자 기본으로 둔다`() {
        val preview = rules.firstJourney(measurement(3_000.0, 1_200_000), duration(30, finalDistance = 9_000.0))

        // 첫 칸 1.0으로 30단계를 쌓으면 6.26km다(2026-11-09 전에는 6.18·6.22·6.26km 세 후보).
        val expected = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 6_200.0)
        assertEquals(listOf(expected), preview.intermediateOptions)
        assertEquals(expected, preview.reachableGoal)
        assertEquals(expected, preview.defaultIntermediate)
        assertEquals(expected, preview.journeyGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 9_000.0), preview.finalTarget)
        assertTrue(preview.intermediateGoal)
        assertEquals(30, preview.maxStageNumber)
    }

    @Test
    fun `체감 강도는 1단계 계산에 쓰지 않는다`() {
        val easy = rules.firstJourney(measurement(3_000.0, 1_200_000, exertion = 1), duration(30))
        val hard = rules.firstJourney(measurement(3_000.0, 1_200_000, exertion = 5), duration(30))

        assertEquals(easy, hard)
    }

    @Test
    fun `무효 측정으로는 여정을 만들지 않는다`() {
        val invalid = measurement(3_000.0, 1_200_000).copy(valid = false, perceivedExertion = null, invalidReason = "SHORT")

        val error = assertThrows(JourneyValidationException::class.java) { rules.firstJourney(invalid, duration(30)) }
        assertEquals("measurement.valid", error.error.field)
    }

    @Test
    fun `다음 여정은 같은 고정값이면 깬 실제 값을 0_9 없이 쓴다`() {
        val previous = ladder(JourneyKind.EXTEND, Axis.DURATION, fixedDurationMs = 1_800_000)
        val run = clearedRun(previous, distanceMeters = 5_080.0, durationMs = 1_800_000)

        val preview = rules.nextJourney(previous, run, duration(30, finalDistance = 6_000.0))

        assertEquals(JourneyKind.EXTEND, preview.kind)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_080.0), preview.firstStageGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 6_000.0), preview.journeyGoal)
        assertNull(preview.holdReason)
    }

    @Test
    fun `다음 여정은 다른 고정값이면 깬 기록의 VDOT로 환산하고 0_9를 쓰지 않는다`() {
        val previous = ladder(JourneyKind.EXTEND, Axis.DURATION, fixedDurationMs = 1_800_000)
        val run = clearedRun(previous, distanceMeters = 5_080.0, durationMs = 1_800_000)

        val preview = rules.nextJourney(previous, run, distance(5_000.0))

        val expected = Vdot.durationMs(rules.vdot(5_080.0, 1_800_000), 5_000.0)
        assertEquals(JourneyKind.REDUCE, preview.kind)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 1_771_000), preview.firstStageGoal)
        assertTrue(preview.firstStageGoal.targetTimeMs!! - expected in 0.0..1_000.0, "1초 올림만 한다")
    }

    @Test
    fun `버티기를 끝낸 다음 여정은 프로필 고정값의 늘리기나 줄이기다`() {
        val previous = ladder(JourneyKind.HOLD, Axis.DURATION, fixedDurationMs = 1_800_000)
        val run = clearedRun(previous, distanceMeters = 4_000.0, durationMs = 1_800_000)

        val extend = rules.nextJourney(previous, run, duration(30, finalDistance = 5_000.0))
        val reduce = rules.nextJourney(previous, run, distance(5_000.0))

        assertEquals(JourneyKind.EXTEND, extend.kind)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_000.0), extend.firstStageGoal)
        assertEquals(JourneyKind.REDUCE, reduce.kind)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 2_275_000), reduce.firstStageGoal)
    }

    // 019 R5: 이동 시간은 멈춘 시간을 뺀 값이다. 연속 거리 환산(거리 × 연속/이동)도 멈춘 시간을 빼야 실제로 달린 비율이 된다.
    @Test
    fun `연속 거리가 없는 기록은 멈춘 시간을 뺀 이동 시간 비율로 연속 거리를 환산한다`() {
        val previous = ladder(JourneyKind.EXTEND, Axis.DURATION, fixedDurationMs = 1_800_000)
        val base = clearedRun(previous, distanceMeters = 4_350.0, durationMs = 1_800_000)
        // 30분 움직이며 4.35km, 그중 쉬지 않고 이은 것은 15분이다. 신호 대기로 5분 멈췄다(경과 35분).
        val stoppedExcluded =
            base.copy(tracking = base.tracking.copy(elapsedMs = 2_100_000, movingMs = 1_800_000, maxContinuousMovingMs = 900_000))
        val stoppedIncluded = base.copy(tracking = stoppedExcluded.tracking.copy(movingMs = 2_100_000))
        val target = AppliedProfileGoal(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 2_150.0), null)
        val now = epoch.plusSeconds(3_600)

        // 4350 × 15/30 = 2175m라 2.15km를 이어 달린 것으로 본다. 멈춘 시간을 넣으면 4350 × 15/35 = 1864m로 모자란다.
        assertTrue(JourneyBasisRules.hasDoneFixedValue(listOf(stoppedExcluded), previous.userId, target, now))
        assertFalse(JourneyBasisRules.hasDoneFixedValue(listOf(stoppedIncluded), previous.userId, target, now))
    }

    @Test
    fun `목표 변경은 새 고정값을 해 봤으면 환산값 그대로, 아니면 첫 여정 규칙을 쓴다`() {
        val previous = ladder(JourneyKind.EXTEND, Axis.DURATION, fixedDurationMs = 1_800_000)
        val passed = clearedRun(previous, distanceMeters = 4_350.0, durationMs = 1_800_000)

        // 30분 4.35km를 쉬지 않고 달렸지만 5km는 아직 못 달렸다. 환산 34:43에 ÷ 0.9 → 38:35(STAGE_GOAL_CHANGE_IMMEDIATE).
        val notDone = rules.goalChangeJourney(JourneyBasis.Run(passed), hasDoneFixedValue = false, distance(5_000.0))
        val done = rules.goalChangeJourney(JourneyBasis.Run(passed), hasDoneFixedValue = true, distance(5_000.0))

        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 38L * 60_000 + 35_000), notDone.firstStageGoal)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 2_084_000), done.firstStageGoal)
    }

    @Test
    fun `최종 목표 추천값은 VDOT 예상 기록을 10m 내림이나 1초 올림한다`() {
        assertEquals(
            Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_410.0),
            rules.recommendedFinalTarget(rules.vdot(3_000.0, 1_200_000), duration(30)),
        )
        assertEquals(
            Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 4_103_000),
            rules.recommendedFinalTarget(rules.vdot(4_000.0, 1_560_000), distance(10_000.0)),
        )
    }

    @Test
    fun `clampToLimits는 세계 기록보다 빠른 값과 고정값 상한을 자른다`() {
        // 5km 세계 기록 12:35.36과 같거나 빠르면 범위 밖이라 1초 올림 12:36이다.
        assertEquals(
            Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 756_000),
            rules.clampToLimits(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 700_000)),
        )
        // 30분 한계 거리 11413.1m보다 짧은 10m 단위는 11410m다.
        assertEquals(
            Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 11_410.0),
            rules.clampToLimits(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 12_000.0)),
        )
        assertEquals(Goal(Axis.DURATION, durationMs = 14_400_000), rules.clampToLimits(Goal(Axis.DURATION, durationMs = 18_000_000)))
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 42_195.0), rules.clampToLimits(Goal(Axis.DISTANCE, distanceMeters = 50_000.0)))
        val inRange = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = 3_600_000)
        assertEquals(inRange, rules.clampToLimits(inRange))
        assertNull(rules.clampToLimits(Goal(Axis.WEIGHT, targetWeightKg = 60.0)))
    }

    // T177: 늘리기·줄이기는 30단계로 닿아도 후보 하나와 직접 입력 범위를 늘 둔다(004 FR-010, 2026-11-09).
    @Test
    fun `줄이기 최종 목표가 30단계로 닿으면 그 값 하나가 후보이고 단위를 맞추지 않는다`() {
        // 4km/26분 → 10km 1단계 75분 59초. 첫 칸 1.0으로 47분 45초까지 닿는다. 최종 목표 60분 30초는 닿는다.
        val final = record(60 * MINUTE + 30_000)
        val preview = rules.firstJourney(measurement(4_000.0, 1_560_000), distance(10_000.0, finalRecordMs = final.targetTimeMs))

        assertEquals(JourneyKind.REDUCE, preview.kind)
        assertTrue(preview.showsGoalPicker)
        assertEquals(listOf(final), preview.intermediateOptions)
        assertEquals(final, preview.defaultIntermediate)
        assertEquals(final, preview.journeyGoal)
        assertEquals(final, preview.finalTarget)
        assertTrue(!preview.intermediateGoal)
        // 닿을 수 있는 가장 빠른 기록 47분 45초를 1분 올린 48분이다.
        assertEquals(record(48 * MINUTE), preview.reachableGoal)
        assertEquals(JourneyGoalRange(record(75 * MINUTE), record(48 * MINUTE), JourneyGoalUnit.MINUTE), preview.goalInputRange)
    }

    @Test
    fun `줄이기 최종 목표가 30단계로 못 닿으면 가장 빠른 기록을 1분 올린 값 하나가 후보다`() {
        val preview = rules.firstJourney(measurement(4_000.0, 1_560_000), distance(10_000.0, finalRecordMs = 40 * MINUTE))

        assertEquals(listOf(record(48 * MINUTE)), preview.intermediateOptions)
        assertEquals(record(48 * MINUTE), preview.defaultIntermediate)
        assertEquals(record(48 * MINUTE), preview.journeyGoal)
        assertEquals(record(48 * MINUTE), preview.reachableGoal)
        // 고르기 전에는 넣은 최종 목표를 그대로 보여 주고 여정 목표와 다르다.
        assertEquals(record(40 * MINUTE), preview.finalTarget)
        assertTrue(preview.intermediateGoal)
        assertEquals(JourneyGoalRange(record(75 * MINUTE), record(48 * MINUTE), JourneyGoalUnit.MINUTE), preview.goalInputRange)
        assertEquals(30, preview.maxStageNumber)
    }

    @Test
    fun `줄이기 최종 목표가 비면 가장 빠른 기록을 1분 올린 값 하나가 후보이고 추천 최종 목표는 그대로다`() {
        val preview = rules.firstJourney(measurement(4_000.0, 1_560_000), distance(10_000.0))

        assertEquals(listOf(record(48 * MINUTE)), preview.intermediateOptions)
        assertEquals(record(48 * MINUTE), preview.journeyGoal)
        assertNull(preview.finalTarget)
        assertTrue(!preview.intermediateGoal)
        assertEquals(record(68 * MINUTE + 23_000), preview.recommendedFinalTarget)
        assertEquals(JourneyGoalRange(record(75 * MINUTE), record(48 * MINUTE), JourneyGoalUnit.MINUTE), preview.goalInputRange)
    }

    @Test
    fun `닿을 수 있는 기록은 쉬운 쪽으로 1분 올림하고 거리는 0_1km 내림한다`() {
        // 예: 28분 13초까지 닿으면 29분, 6.26km까지 닿으면 6.2km다. 이미 단위에 맞으면 그대로 둔다.
        var reduceCount = 0
        var extendCount = 0
        for (meters in listOf(2_000.0, 3_000.0, 4_000.0, 5_000.0, 8_000.0)) {
            for (sustained in listOf(1_200_000L, 1_500_000L, 1_800_000L, 2_400_000L)) {
                val measured = measurement(meters, sustained)
                for (target in listOf(distance(5_000.0), distance(10_000.0), distance(21_097.5))) {
                    val preview = rules.firstJourney(measured, target)
                    if (preview.kind != JourneyKind.REDUCE) continue
                    val raw = requireNotNull(calculator.reachableGoal(inputOf(preview)).targetTimeMs)
                    val rounded = requireNotNull(preview.reachableGoal?.targetTimeMs)
                    assertEquals(0L, rounded % MINUTE, "$meters/$sustained")
                    assertTrue(rounded - raw in 0 until MINUTE, "$raw → $rounded")
                    assertTrue(rounded < requireNotNull(preview.firstStageGoal.targetTimeMs))
                    assertEquals(preview.reachableGoal, preview.goalInputRange?.hardest)
                    reduceCount++
                }
                for (target in listOf(duration(20), duration(30), duration(60))) {
                    val preview = rules.firstJourney(measured, target)
                    if (preview.kind != JourneyKind.EXTEND) continue
                    val raw = requireNotNull(calculator.reachableGoal(inputOf(preview)).distanceMeters)
                    val rounded = requireNotNull(preview.reachableGoal?.distanceMeters)
                    assertEquals(0.0, rounded % 100.0, 1e-6, "$meters/$sustained")
                    assertTrue(raw - rounded in 0.0..99.999, "$raw → $rounded")
                    assertTrue(rounded > requireNotNull(preview.firstStageGoal.distanceMeters))
                    assertEquals(preview.reachableGoal, preview.goalInputRange?.hardest)
                    extendCount++
                }
            }
        }
        assertTrue(reduceCount > 10 && extendCount > 10)
    }

    @Test
    fun `늘리기 최종 목표가 못 닿거나 비면 가장 먼 거리를 0_1km 내림한 값 하나가 후보다`() {
        for (target in listOf(duration(30), duration(30, finalDistance = 9_000.0))) {
            val preview = rules.firstJourney(measurement(3_000.0, 1_200_000), target)

            // 1단계 3.97km에서 첫 칸 1.0으로 6.26km까지 닿는다.
            assertEquals(listOf(extend(6_200.0)), preview.intermediateOptions)
            assertEquals(extend(6_200.0), preview.journeyGoal)
            assertEquals(extend(6_200.0), preview.reachableGoal)
            assertEquals(JourneyGoalRange(extend(4_000.0), extend(6_200.0), JourneyGoalUnit.TENTH_KM), preview.goalInputRange)
        }
        // 닿는 최종 목표는 그대로 후보다.
        val reachable = rules.firstJourney(measurement(3_000.0, 1_200_000), duration(30, finalDistance = 5_000.0))
        assertEquals(listOf(extend(5_000.0)), reachable.intermediateOptions)
        assertEquals(extend(6_200.0), reachable.reachableGoal)
    }

    @Test
    fun `selectJourneyGoal은 범위 안이고 단위에 맞는 직접 입력을 받고 늘리기·줄이기는 그 값을 최종 목표로 둔다`() {
        val unreachable = rules.firstJourney(measurement(4_000.0, 1_560_000), distance(10_000.0, finalRecordMs = 40 * MINUTE))
        for (goal in listOf(record(75 * MINUTE), record(60 * MINUTE), record(48 * MINUTE))) {
            val chosen = rules.selectJourneyGoal(unreachable, goal)
            assertEquals(goal, chosen.journeyGoal)
            assertEquals(goal, chosen.finalTarget)
            assertTrue(!chosen.intermediateGoal)
            assertEquals(chosen.plan, calculator.create(inputOf(chosen).copy(journeyGoal = goal)))
        }
        // 비우면 기본 후보다.
        val byDefault = rules.selectJourneyGoal(unreachable, null)
        assertEquals(record(48 * MINUTE), byDefault.journeyGoal)
        assertEquals(record(48 * MINUTE), byDefault.finalTarget)

        val reachable = rules.firstJourney(measurement(3_000.0, 1_200_000), duration(30, finalDistance = 5_000.0))
        val chosen = rules.selectJourneyGoal(reachable, extend(5_800.0))
        assertEquals(extend(5_800.0), chosen.journeyGoal)
        assertEquals(extend(5_800.0), chosen.finalTarget)
        assertTrue(!chosen.intermediateGoal)
        // 후보는 단위에 맞지 않아도 받는다.
        val final = record(60 * MINUTE + 30_000)
        val unaligned = rules.firstJourney(measurement(4_000.0, 1_560_000), distance(10_000.0, finalRecordMs = final.targetTimeMs))
        assertEquals(final, rules.selectJourneyGoal(unaligned, final).journeyGoal)
    }

    @Test
    fun `selectJourneyGoal은 범위 밖이나 단위에 맞지 않는 직접 입력을 거절한다`() {
        val reduce = rules.firstJourney(measurement(4_000.0, 1_560_000), distance(10_000.0))
        val longer = rules.firstJourney(measurement(3_000.0, 1_200_000), duration(30))
        val cases =
            listOf(
                // 닿을 수 있는 48분보다 빠르다.
                Triple(reduce, record(47 * MINUTE), ValidationCodes.OUT_OF_RANGE),
                // 1단계 75분 59초보다 어렵지 않다.
                Triple(reduce, record(76 * MINUTE), ValidationCodes.OUT_OF_RANGE),
                // 기록은 분 단위만 받는다.
                Triple(reduce, record(60 * MINUTE + 30_000), ValidationCodes.OUT_OF_RANGE),
                Triple(reduce, Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 30 * MINUTE), ValidationCodes.MISMATCH),
                Triple(longer, extend(6_300.0), ValidationCodes.OUT_OF_RANGE),
                Triple(longer, extend(3_900.0), ValidationCodes.OUT_OF_RANGE),
                // 거리는 0.1km 단위만 받는다.
                Triple(longer, extend(5_050.0), ValidationCodes.OUT_OF_RANGE),
                Triple(longer, Goal(Axis.DURATION, durationMs = 1_200_000, distanceMeters = 5_000.0), ValidationCodes.MISMATCH),
            )
        for ((preview, goal, code) in cases) {
            val error = assertThrows(JourneyValidationException::class.java) { rules.selectJourneyGoal(preview, goal) }
            assertEquals(code, error.error.code, "$goal")
            assertEquals("journeyGoal", error.error.field)
        }
    }

    @Test
    fun `버티기는 이정표 후보를 그대로 두고 1분 단위 직접 입력 범위를 더한다`() {
        val preview = rules.firstJourney(measurement(300.0, 180_000), duration(30))

        assertEquals(listOf(minutes(5), minutes(10)), preview.intermediateOptions)
        assertEquals(minutes(10), preview.defaultIntermediate)
        assertEquals(Goal(Axis.DURATION, durationMs = 918_000), preview.reachableGoal)
        // 2분 42초보다 긴 첫 정분 3분부터 15분 18초를 내린 15분까지다.
        assertEquals(JourneyGoalRange(minutes(3), minutes(15), JourneyGoalUnit.MINUTE), preview.goalInputRange)

        val chosen = rules.selectJourneyGoal(preview, minutes(7))
        assertEquals(minutes(7), chosen.journeyGoal)
        assertTrue(chosen.intermediateGoal)
        // 버티기 중간 목표는 여정에만 두고 최종 목표는 바꾸지 않는다.
        assertEquals(preview.finalTarget, chosen.finalTarget)
        for (goal in listOf(minutes(16), minutes(2), Goal(Axis.DURATION, durationMs = 450_000))) {
            val error = assertThrows(JourneyValidationException::class.java) { rules.selectJourneyGoal(preview, goal) }
            assertEquals(ValidationCodes.OUT_OF_RANGE, error.error.code, "$goal")
        }
    }

    @Test
    fun `거리 버티기 직접 입력은 0_1km 단위다`() {
        // 10분 동안 1.1km를 달려 걷기 기준보다 느리다. 42.195km 고정에는 30단계로 못 닿는다.
        val preview = rules.firstJourney(measurement(1_100.0, 600_000), distance(42_195.0))

        assertEquals(JourneyKind.HOLD, preview.kind)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 990.0), preview.firstStageGoal)
        val range = requireNotNull(preview.goalInputRange)
        assertEquals(JourneyGoalUnit.TENTH_KM, range.unit)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 1_000.0), range.easiest)
        val hardest = requireNotNull(range.hardest.distanceMeters)
        assertEquals(0.0, hardest % 100.0, 1e-6)
        assertTrue(requireNotNull(preview.reachableGoal?.distanceMeters) - hardest in 0.0..99.999)
        val aligned = Goal(Axis.DISTANCE, distanceMeters = 1_500.0)
        assertEquals(aligned, rules.selectJourneyGoal(preview, aligned).journeyGoal)
        val error =
            assertThrows(JourneyValidationException::class.java) {
                rules.selectJourneyGoal(preview, Goal(Axis.DISTANCE, distanceMeters = 1_450.0))
            }
        assertEquals(ValidationCodes.OUT_OF_RANGE, error.error.code)
    }

    private fun record(ms: Long): Goal = Goal(Axis.DISTANCE, distanceMeters = 10_000.0, targetTimeMs = ms)

    private fun extend(meters: Double): Goal = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = meters)

    private fun inputOf(preview: JourneyPreview): JourneyLadderInput =
        JourneyLadderInput(
            kind = preview.kind,
            axis = preview.axis,
            fixedDurationMs = preview.fixedDurationMs,
            targetDistanceMeters = preview.targetDistanceMeters,
            firstStageGoal = preview.firstStageGoal,
            journeyGoal = null,
            firstPaceRange = preview.firstPaceRange,
        )

    private fun evaluate(event: JsonObject): JsonElement =
        when (val type = event.text("type")) {
            "firstJourney" -> {
                val input = event.getValue("measurement").jsonObject
                previewJson(
                    rules.firstJourney(
                        measurement(
                            input.getValue("distanceMeters").jsonPrimitive.double,
                            input.getValue("sustainedMs").jsonPrimitive.long,
                            AssessmentConfiguration.valueOf(input.text("configuration")),
                        ),
                        target(event.getValue("target").jsonObject),
                    ),
                )
            }

            "nextJourney" -> {
                val previous = event.getValue("previous").jsonObject
                val ladder =
                    ladder(
                        JourneyKind.valueOf(previous.text("kind")),
                        Axis.valueOf(previous.text("axis")),
                        fixedDurationMs = previous["fixedDurationMs"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.long,
                        fixedDistanceMeters = previous["targetDistanceMeters"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.double,
                    )
                val cleared = event.getValue("cleared").jsonObject
                val run =
                    clearedRun(
                        ladder,
                        cleared.getValue("distanceMeters").jsonPrimitive.double,
                        cleared.getValue("durationMs").jsonPrimitive.long,
                    )
                previewJson(rules.nextJourney(ladder, run, target(event.getValue("target").jsonObject)))
            }

            "goalChangeJourney" -> {
                val basis = event.getValue("basis").jsonObject
                val previous = ladder(JourneyKind.EXTEND, Axis.DURATION, fixedDurationMs = basis.getValue("durationMs").jsonPrimitive.long)
                val run =
                    clearedRun(
                        previous,
                        basis.getValue("distanceMeters").jsonPrimitive.double,
                        basis.getValue("durationMs").jsonPrimitive.long,
                    )
                previewJson(
                    rules.goalChangeJourney(
                        JourneyBasis.Run(run),
                        event.getValue("hasDoneFixedValue").jsonPrimitive.boolean,
                        target(event.getValue("target").jsonObject),
                    ),
                )
            }

            "recommendedFinalTarget" -> {
                goalJson(
                    rules.recommendedFinalTarget(event.getValue("vdot").jsonPrimitive.double, target(event.getValue("target").jsonObject)),
                )
            }

            "clampToLimits" -> {
                rules.clampToLimits(GoldenCases.parseGoal(event.getValue("goal").jsonObject))?.let(::goalJson) ?: JsonNull
            }

            else -> {
                error("지원하지 않는 여정 규칙 이벤트: $type")
            }
        }

    private fun previewJson(preview: JourneyPreview): JsonObject =
        buildJsonObject {
            put("kind", preview.kind.name)
            put("holdReason", preview.holdReason?.name?.let(::JsonPrimitive) ?: JsonNull)
            put("firstStageGoal", goalJson(preview.firstStageGoal))
            put(
                "firstPaceRange",
                buildJsonObject {
                    put("fastSecPerKm", preview.firstPaceRange.fastSecPerKm)
                    put("slowSecPerKm", preview.firstPaceRange.slowSecPerKm)
                },
            )
            put("journeyGoal", goalJson(preview.journeyGoal))
            put("maxStageNumber", preview.maxStageNumber)
            put("startVdot", preview.startVdot?.let(::JsonPrimitive) ?: JsonNull)
            put("firstGap", preview.firstGap)
            put("intermediateGoal", preview.intermediateGoal)
            put("reachableGoal", preview.reachableGoal?.let(::goalJson) ?: JsonNull)
            put("intermediateOptions", JsonArray(preview.intermediateOptions.map(::goalJson)))
            put("defaultIntermediate", preview.defaultIntermediate?.let(::goalJson) ?: JsonNull)
            put("recommendedFinalTarget", preview.recommendedFinalTarget?.let(::goalJson) ?: JsonNull)
        }

    private fun goalJson(goal: Goal): JsonObject =
        buildJsonObject {
            put("axis", goal.axis.name)
            goal.durationMs?.let { put("durationMs", it) }
            goal.distanceMeters?.let { put("distanceMeters", it) }
            goal.targetTimeMs?.let { put("targetTimeMs", it) }
        }

    /** 명시한 필드만 비교한다. 숫자는 상대 오차 1e-9 안이면 같다고 본다(VDOT·첫 칸·페이스는 부동소수 계산값이다). */
    private fun assertClose(
        expected: JsonElement,
        actual: JsonElement,
        path: String,
    ) {
        when (expected) {
            is JsonObject -> {
                assertTrue(actual is JsonObject, "$path: 객체여야 한다")
                assertEquals(expected.keys, actual.jsonObject.keys, "$path: 필드 목록")
                expected.forEach { (key, value) -> assertClose(value, actual.jsonObject.getValue(key), "$path.$key") }
            }

            is JsonArray -> {
                assertTrue(actual is JsonArray, "$path: 배열이어야 한다")
                assertEquals(expected.size, actual.jsonArray.size, "$path: 배열 길이")
                expected.forEachIndexed { index, value -> assertClose(value, actual.jsonArray[index], "$path[$index]") }
            }

            is JsonPrimitive -> {
                val number = expected.takeUnless { it.isString || it == JsonNull }?.content?.toDoubleOrNull()
                if (number == null) {
                    assertEquals(expected, actual, path)
                } else {
                    val actualNumber = (actual as? JsonPrimitive)?.takeUnless { it.isString || it == JsonNull }?.content?.toDoubleOrNull()
                    assertNotNull(actualNumber, "$path: 숫자여야 한다")
                    assertTrue(
                        abs(number - actualNumber!!) <= 1e-9 * maxOf(1.0, abs(number)),
                        "$path: expected=$number, actual=$actualNumber",
                    )
                }
            }
        }
    }

    private fun target(json: JsonObject): ProfileStageTarget =
        ProfileStageTarget.of(
            Axis.valueOf(json.text("axis")),
            json["goal"]?.takeUnless { it == JsonNull }?.jsonObject?.let(GoldenCases::parseGoal),
            json["targetDistanceMeters"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.double,
        )

    private fun duration(
        minutes: Long,
        finalDistance: Double? = null,
    ): ProfileStageTarget =
        ProfileStageTarget(Axis.DURATION, Goal(Axis.DURATION, durationMs = minutes * 60_000, distanceMeters = finalDistance), null)

    private fun distance(
        meters: Double,
        finalRecordMs: Long? = null,
    ): ProfileStageTarget =
        ProfileStageTarget(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = meters, targetTimeMs = finalRecordMs), null)

    private fun minutes(n: Long): Goal = Goal(Axis.DURATION, durationMs = n * 60_000)

    private fun measurement(
        distanceMeters: Double,
        sustainedMs: Long,
        configuration: AssessmentConfiguration = AssessmentConfiguration.COMFORTABLE,
        exertion: Int = 3,
    ): MeasurementResult =
        MeasurementResult(
            id = id(1),
            userId = id(2),
            runId = id(3),
            type = MeasurementType.FIRST,
            configuration = configuration,
            sustainedMs = sustainedMs,
            distanceMeters = distanceMeters,
            comfortablePaceSecPerKm = sustainedMs / distanceMeters,
            endReason = MeasurementEndReason.USER,
            perceivedExertion = exertion,
            valid = true,
            invalidReason = null,
            measuredAt = epoch,
            axis = Axis.DURATION,
            goal = null,
            estimatedTargetTimeMs = null,
        )

    /** 다음 여정 계산이 읽는 직전 여정 값만 채운다. 단계 계산 값은 이 테스트의 비교 대상이 아니다. */
    private fun ladder(
        kind: JourneyKind,
        axis: Axis,
        fixedDurationMs: Long? = null,
        fixedDistanceMeters: Double? = null,
    ): StageLadder {
        val goal =
            when (kind) {
                JourneyKind.EXTEND -> {
                    Goal(Axis.DURATION, durationMs = fixedDurationMs, distanceMeters = 5_000.0)
                }

                JourneyKind.REDUCE -> {
                    Goal(Axis.DISTANCE, distanceMeters = fixedDistanceMeters, targetTimeMs = 3_000_000)
                }

                JourneyKind.HOLD -> {
                    if (axis ==
                        Axis.DURATION
                    ) {
                        Goal(axis, durationMs = fixedDurationMs)
                    } else {
                        Goal(axis, distanceMeters = fixedDistanceMeters)
                    }
                }
            }
        return StageLadder(
            id = id(40),
            userId = id(2),
            axis = axis,
            targetDistanceMeters = fixedDistanceMeters,
            source = LadderSource.FIRST_ASSESSMENT,
            ladderReservationId = id(41),
            goalChangeReservationId = null,
            basisRunId = null,
            basisMeasurementId = id(1),
            firstStageNumber = 1,
            firstStageGoal = goal,
            firstPaceRange = PaceRange(400.0, 430.0),
            maxStageNumber = 1,
            ruleVersion = StageRuleConfig.RULE_VERSION,
            createdAt = epoch,
            appliedAt = epoch,
            revision = 0,
            updatedAt = epoch,
            journeyId = id(42),
            journeyIndex = 1,
            kind = kind,
            fixedDurationMs = fixedDurationMs,
            journeyGoal = goal,
            intermediateGoal = false,
            startVdot = if (kind == JourneyKind.HOLD) null else 30.0,
            firstGap = 0.0,
        )
    }

    /** [previous] 마지막 단계를 깬 run. 늘리기는 고정 시간 안 거리, 줄이기는 목표 거리 실측 기록, 버티기는 연속 이동 값을 담는다. */
    private fun clearedRun(
        previous: StageLadder,
        distanceMeters: Double,
        durationMs: Long,
    ): RunRecord {
        val runId = id(50)
        val goal = requireNotNull(previous.journeyGoal)
        val endedAt = epoch.plusMillis(durationMs)
        val week = LocalDate.of(2026, 11, 2)
        return RunRecord(
            id = runId,
            userId = previous.userId,
            kind = RunKind.CHALLENGE,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, goal, previous.id, previous.maxStageNumber, null, null),
            mode = RunMode.WATCH,
            startedAt = epoch,
            start =
                RunStartSnapshot(
                    runId = runId,
                    axis = previous.axis,
                    targetDistanceMeters = previous.targetDistanceMeters,
                    ladderId = previous.id,
                    currentStageNumber = previous.maxStageNumber,
                    selectedStageNumber = previous.maxStageNumber,
                    challengeStageNumber = previous.maxStageNumber,
                    challengeGoal = goal,
                    targetPace = previous.firstPaceRange,
                    zoneId = zone,
                    localDate = week,
                    belongingWeek = week,
                    weightKg = 65.0,
                    weightSource = WeightSource.DEFAULT,
                    aiConsentId = null,
                    trainingConsentId = null,
                    journeyId = previous.journeyId,
                    journeyKind = previous.kind,
                    stageRuleVersion = previous.ruleVersion,
                ),
            phonePosition = null,
            checkIn = null,
            tracking =
                Tracking.empty().copy(
                    endedAt = endedAt,
                    elapsedMs = durationMs,
                    movingMs = durationMs,
                    maxContinuousMovingMs = durationMs,
                    distanceMeters = distanceMeters,
                    completed = true,
                ),
            report =
                Report(
                    perceivedExertion = null,
                    inRangeTimeRatio = 0.8,
                    splitPaceVariationSecPerKm = null,
                    splitPaceCv = null,
                    passed = true,
                    calories = null,
                    targetDistanceMeasurement =
                        if (previous.kind == JourneyKind.REDUCE) {
                            TargetDistanceMeasurement(runId, distanceMeters, durationMs, endedAt, endedAt, "report-1.0.0")
                        } else {
                            null
                        },
                    recommendation = null,
                    ruleVersion = "report-1.0.0",
                    improvement = null,
                    gapSource = null,
                    elevationProfile = null,
                    fixedTimeDistanceMeasurement =
                        if (previous.kind == JourneyKind.EXTEND) {
                            FixedTimeDistanceMeasurement(runId, durationMs, distanceMeters, endedAt, endedAt, "report-1.0.0")
                        } else {
                            null
                        },
                ),
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun id(n: Int): Id = Id(UUID(0, n.toLong()))
}

private const val MINUTE = 60_000L
