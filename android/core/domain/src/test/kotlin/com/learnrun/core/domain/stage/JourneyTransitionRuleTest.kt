package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.GoalChangeReservation
import com.learnrun.core.domain.model.GoalChangeStatus
import com.learnrun.core.domain.model.GoalChangeValue
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
import com.learnrun.core.domain.model.run.GoalSnapshot
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.Report
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.run.RunStartSnapshot
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.Patch
import com.learnrun.core.domain.port.ProfilePatch
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ReplacementDecision
import com.learnrun.core.domain.stage.model.ReplacementFailure
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.StageLadder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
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
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * T126 → T131 조회·출발 준비의 여정 전환(research §8·§9·§16, FR-003·034·035·042).
 * [JourneyTransitionRule.prepare]는 기존 교체 입력(`ReplacementPreparationContext`)을 그대로 받고, 새 여정을 만들면
 * `ladder`·`journey`·`endedJourney`·`replacement`·`stageState`를 함께 돌려준다. 재측정 교체 예약(RESERVED)은 적용하지 않고
 * CANCELLED로 정리하며 미리보기·재선택 안내는 만들지 않는다. 엔진·저장 연결은 T132·T133에서 검증한다.
 */
class JourneyTransitionRuleTest {
    private val rule = JourneyTransitionRule()
    private val journeyRules = DefaultJourneyRules()
    private val calculator = LadderCalculator()
    private val now = Instant.parse("2026-11-07T00:00:00Z")
    private val zone = ZoneId.of("Asia/Seoul")
    private val clock = fixedClock(now)
    private val owner = id(1)
    private val week = LocalDate.parse("2026-11-02")
    private val thirtyMinutes = Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0)
    private val durationProfile = profile(Axis.DURATION, thirtyMinutes)
    private val distanceProfile = profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0))

    @TestFactory
    fun `공유 입력으로 목표 변경 여정 전환을 실행해 1단계와 여정 번호를 비교한다`(): List<DynamicTest> {
        val cases = GoldenCases.loadSection("journeyTransitionCases")
        assertTrue(cases.size >= 8, "T126 여정 전환 golden 입력이 빠졌다")
        return cases.map { case ->
            DynamicTest.dynamicTest("${case.id}: ${case.description}") {
                require(case.inputEvents.size == 1) { "${case.id}: 이벤트는 하나다" }
                val event = case.inputEvents.single()
                val journeyInput = event.getValue("journey").jsonObject
                val saved =
                    journey(
                        measurementOf(journeyInput.getValue("measurement").jsonObject),
                        parseTarget(journeyInput.getValue("target").jsonObject),
                    )
                val before = state(saved, event.getValue("currentStage").jsonPrimitive.int)
                val effective = parseProfile(event.getValue("profile").jsonObject)
                val runs = event.getValue("runs").jsonArray.map { parseRun(saved, it.jsonObject) }
                val measurements =
                    event["appliedMeasurement"]
                        ?.takeUnless { it == JsonNull }
                        ?.jsonObject
                        ?.let { listOf(measurementOf(it)) }
                        .orEmpty()
                val result = prepare(before, saved, effective, runs = runs, measurements = measurements)
                val expected = case.expected
                expected["failure"]?.let {
                    assertEquals(ReplacementFailure.valueOf(it.jsonPrimitive.content), result.failure, case.id)
                    assertUnchanged(result)
                    return@dynamicTest
                }
                if (!expected.getValue("transition").jsonPrimitive.boolean) {
                    assertNull(result.failure, case.id)
                    assertUnchanged(result)
                    return@dynamicTest
                }
                val next = requireNotNull(result.ladder) { "${case.id}: 새 여정이 없다" }
                assertEquals(JourneyKind.valueOf(expected.text("kind")), next.kind, case.id)
                assertEquals(GoldenCases.parseGoal(expected.getValue("firstStageGoal").jsonObject), next.firstStageGoal, case.id)
                assertEquals(expected.getValue("maxStageNumber").jsonPrimitive.int, next.maxStageNumber, case.id)
                assertEquals(expected.getValue("journeyIndex").jsonPrimitive.int, next.journeyIndex, case.id)
                assertEquals(expected.getValue("firstStageNumber").jsonPrimitive.int, next.firstStageNumber, case.id)
                expected["journeyGoal"]?.let { assertEquals(GoldenCases.parseGoal(it.jsonObject), next.journeyGoal, case.id) }
                when (expected.text("basis")) {
                    "RUN" -> {
                        assertEquals(id(expected.getValue("basisRunId").jsonPrimitive.long), next.basisRunId, case.id)
                        assertNull(next.basisMeasurementId, case.id)
                    }

                    "MEASUREMENT" -> {
                        assertEquals(measurements.single().id, next.basisMeasurementId, case.id)
                        assertEquals(measurements.single().runId, next.basisRunId, case.id)
                    }

                    else -> {
                        error("${case.id}: basis는 RUN 또는 MEASUREMENT다")
                    }
                }
                assertTransition(before, saved, result)
            }
        }
    }

    @Test
    fun `시간 고정 30분 스테이지 6에서 거리 고정 5km로 바꾸면 줄이기 여정 1단계 38분 35초로 새로 시작한다`() {
        val saved = journey()
        val before = state(saved, 6)
        val passed = run(saved, id(101), distance = 4_350.0)
        val result = prepare(before, saved, distanceProfile, runs = listOf(passed))

        val next = requireNotNull(result.ladder)
        assertEquals(JourneyKind.REDUCE, next.kind)
        // spec US6-9: VDOT 예상 34분 44초 ÷ 0.9 → 38분 35초(1초 올림).
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 38L * 60_000 + 35_000), next.firstStageGoal)
        assertEquals(LadderSource.GOAL_CHANGE, next.source)
        assertEquals(passed.id, next.basisRunId)
        assertTransition(before, saved, result)
    }

    @Test
    fun `새 여정은 직전 번호 + 1이고 단계는 1부터이며 직전 여정을 끝내고 근거와 프로필 값을 남긴다`() {
        val saved = journey()
        val before = state(saved, 6)
        val passed = run(saved, id(101), distance = 4_350.0)
        val result = prepare(before, saved, distanceProfile, runs = listOf(passed))
        val next = requireNotNull(result.ladder)
        val journey = requireNotNull(result.journey)
        val target = ProfileStageTarget(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0), null)

        assertEquals(2, next.journeyIndex)
        assertEquals(1, next.firstStageNumber)
        assertEquals(saved.id, next.previousLadderId)
        assertEquals(LadderIds.profileChangeId(saved.id, target), next.profileChangeId)
        assertEquals(LadderIds.create(owner, requireNotNull(next.profileChangeId)), next.id)
        assertNull(next.goalChangeReservationId)
        assertEquals(AppliedProfileGoal.forJourney(target), next.appliedProfileGoal)
        assertEquals(next.journeyId, journey.id)
        assertEquals(JourneyStartBasis.GOAL_CHANGE, journey.startBasis)
        assertEquals(passed.id, journey.startBasisId)
        assertEquals(now, journey.startedAt)
        assertEquals(next.maxStageNumber, journey.stageCount)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0), journey.fixedGoal)
        assertEquals(saved.journeyId, result.endedJourney?.journeyId)
        assertEquals(now, result.endedJourney?.endedAt)
        assertEquals(JourneyEndReason.GOAL_CHANGE, result.endedJourney?.reason)
        val history = requireNotNull(result.replacement)
        assertEquals(LadderReplacementReason.GOAL_CHANGE, history.reason)
        assertEquals(passed.id, history.referenceRunId)
        assertEquals(saved.journeyId, history.previousJourneyId)
        assertEquals(journey.id, history.newJourneyId)
        assertEquals(JourneyKind.REDUCE, history.newJourneyKind)
        assertEquals(6, history.previousLastStageNumber)
        assertEquals(1, history.newStartStageNumber)
        assertTransition(before, saved, result)
    }

    @Test
    fun `새 고정값을 쉬지 않고 달려 본 기록이 있으면 0_9 없이 VDOT 환산값 그대로 쓴다`() {
        val saved = journey()
        val passed = run(saved, id(101), distance = 4_350.0)
        // 기록 유지로 5.2km를 36분에 쉬지 않고 달렸다. 근거는 여전히 가장 최근 통과한 도전이다.
        val longRun =
            run(saved, id(102), kind = RunKind.MAINTENANCE, movingMs = 2_160_000, distance = 5_200.0, ended = now.minusSeconds(7_200))
        val done = prepare(state(saved), saved, distanceProfile, runs = listOf(passed, longRun))
        val notDone = prepare(state(saved), saved, distanceProfile, runs = listOf(passed))

        // 4.35km/30분의 5km 예상 기록 34분 44초 그대로다.
        assertEquals(34L * 60_000 + 44_000, done.ladder?.firstStageGoal?.targetTimeMs)
        assertEquals(passed.id, done.ladder?.basisRunId)
        assertEquals(38L * 60_000 + 35_000, notDone.ladder?.firstStageGoal?.targetTimeMs)
    }

    @Test
    fun `연속 기록이 새 고정값보다 짧으면 전체 이동 거리가 길어도 해 본 고정값이 아니다`() {
        val saved = journey()
        val passed = run(saved, id(101), distance = 4_350.0)
        // 6km를 40분 이동했지만 가장 길게 이어 달린 구간은 20분·3km다.
        val broken =
            run(saved, id(102), kind = RunKind.MAINTENANCE, movingMs = 2_400_000, distance = 6_000.0).let {
                it.copy(tracking = it.tracking.copy(maxContinuousMovingMs = 1_200_000, maxContinuousDistanceMeters = 3_000.0))
            }
        val result = prepare(state(saved), saved, distanceProfile, runs = listOf(passed, broken))

        assertEquals(38L * 60_000 + 35_000, result.ladder?.firstStageGoal?.targetTimeMs)
    }

    @Test
    fun `통과한 기록 도전이 없으면 마지막 적용 측정으로 첫 여정 규칙을 쓴다`() {
        val saved = journey()
        val failed = run(saved, id(101), status = JudgementStatus.FAILED, distance = 4_350.0)
        val result = prepare(state(saved), saved, distanceProfile, runs = listOf(failed))
        val applied = appliedMeasurement()
        val expected = journeyRules.goalChangeJourney(JourneyBasis.Measurement(applied), false, target(distanceProfile))

        val next = requireNotNull(result.ladder)
        assertEquals(expected.firstStageGoal, next.firstStageGoal)
        assertEquals(applied.id, next.basisMeasurementId)
        assertEquals(applied.runId, next.basisRunId)
        assertEquals(applied.id, result.journey?.startBasisId)
        assertEquals(applied.runId, result.replacement?.referenceRunId)
        assertEquals(applied.id, result.replacement?.referenceMeasurementId)
        assertTransition(state(saved), saved, result)
    }

    @Test
    fun `근거는 판정이 늦게 도착한 순서가 아니라 기록이 끝난 순서로 고르고 이전 여정의 통과도 쓴다`() {
        val saved = journey()
        val older = run(saved, id(101), distance = 4_100.0, ended = now.minusSeconds(86_400), finalized = now.minusSeconds(60))
        val later = run(saved, id(102), distance = 4_350.0, ended = now.minusSeconds(3_600), finalized = now.minusSeconds(3_000))
        val previousJourney =
            run(saved, id(103), distance = 3_900.0, ended = now.minusSeconds(172_800)).let {
                it.copy(start = it.start.copy(ladderId = id(88), journeyId = id(89)))
            }
        val result = prepare(state(saved), saved, distanceProfile, runs = listOf(previousJourney, older, later))
        assertEquals(later.id, result.ladder?.basisRunId)

        val onlyOld = prepare(state(saved), saved, distanceProfile, runs = listOf(previousJourney))
        assertEquals(previousJourney.id, onlyOld.ladder?.basisRunId)
    }

    @Test
    fun `근거가 없거나 1단계를 계산할 수 없으면 전환 실패이고 만기 변경과 예약 정리도 일부만 내지 않는다`() {
        val saved = journey()
        val pending = reserved()
        val axis = change(301, GoalChangeValue.AxisValue(Axis.DURATION), GoalChangeValue.AxisValue(Axis.DISTANCE))
        val missing =
            prepare(
                state(saved),
                saved,
                distanceProfile,
                reservations = listOf(pending),
                changes = listOf(axis),
                runs = emptyList(),
                measurements = emptyList(),
            )
        assertEquals(ReplacementFailure.MISSING_APPLIED_MEASUREMENT, missing.failure)
        assertEquals(distanceProfile, missing.effectiveProfile)
        assertEquals(listOf(axis), missing.goalChanges)
        assertEquals(listOf(pending), missing.reservations)
        assertUnchanged(missing)

        // 측정이 있어도 더 오래된 측정으로 대신하지 않는다.
        val other = appliedMeasurement().copy(id = id(9), runId = id(209))
        assertEquals(
            ReplacementFailure.MISSING_APPLIED_MEASUREMENT,
            prepare(state(saved), saved, distanceProfile, runs = emptyList(), measurements = listOf(other)).failure,
        )
        // 통과 기록이 있어도 이동 거리가 0이면 근거 부족이다.
        val empty = run(saved, id(101), distance = 0.0)
        val insufficient = prepare(state(saved), saved, distanceProfile, runs = listOf(empty))
        assertEquals(ReplacementFailure.INSUFFICIENT_BASIS, insufficient.failure)
        assertUnchanged(insufficient)
    }

    @Test
    fun `새 고정값에서 1단계 페이스가 걷기 기준보다 느리면 버티기 여정이다`() {
        val saved = journey()
        // 30분 동안 3.3km(1km당 9분 5초). 5km 고정 1단계 페이스가 8분 30초보다 느리다.
        val slow = run(saved, id(101), distance = 3_300.0)
        val result = prepare(state(saved), saved, distanceProfile, runs = listOf(slow))

        val next = requireNotNull(result.ladder)
        assertEquals(JourneyKind.HOLD, next.kind)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 2_970.0), next.firstStageGoal)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0), next.journeyGoal)
        assertEquals(JourneyKind.HOLD, result.journey?.kind)
        assertEquals(result.journey?.fixedGoal, result.journey?.finalGoal)
        assertEquals(JourneyKind.HOLD, result.stageState?.journeyKind)
        assertTransition(state(saved), saved, result)
    }

    @Test
    fun `주간 빈도만 바뀌면 여정을 유지하고 적용한 빈도만 돌려준다`() {
        val saved = journey()
        val direct = prepare(state(saved), saved, durationProfile.copy(weeklyFrequency = 5))
        assertNull(direct.failure)
        assertUnchanged(direct)
        assertEquals(5, direct.effectiveProfile.weeklyFrequency)

        val reservation = change(301, GoalChangeValue.WeeklyFrequency(3), GoalChangeValue.WeeklyFrequency(4))
        val legacy = prepare(state(saved), saved, changes = listOf(reservation))
        assertUnchanged(legacy)
        assertEquals(4, legacy.effectiveProfile.weeklyFrequency)
        assertEquals(GoalChangeStatus.APPLIED, legacy.goalChanges.single().status)
    }

    @Test
    fun `체중 줄이기는 시간 고정 30분으로 보고 지금 여정이 30분이면 유지하며 다른 고정값이면 30분 여정을 만든다`() {
        val weight = profile(Axis.WEIGHT, Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8))
        val thirty = journey()
        assertUnchanged(prepare(state(thirty), thirty, weight))

        val sixty = journey(target = ProfileStageTarget(Axis.DURATION, Goal(Axis.DURATION, durationMs = 3_600_000), null))
        val passed = run(sixty, id(101), movingMs = 3_600_000, distance = 8_100.0)
        // 30분 기준 기록: 60분 통과 기록이 30분 이상 쉬지 않고 달린 기록이므로 VDOT 환산값 그대로다.
        val result = prepare(state(sixty), sixty, weight, runs = listOf(passed))
        val next = requireNotNull(result.ladder)
        assertEquals(1_800_000L, next.fixedDurationMs)
        // 2026-11-09: 최종 목표가 없으면 기본 여정 목표(닿을 수 있는 가장 먼 거리를 0.1km 내림)가 사다리 최종 목표다.
        assertEquals(next.journeyGoal?.distanceMeters, next.finalTargetDistanceMeters)
        assertEquals(false, next.intermediateGoal)
        assertEquals(JourneyKind.EXTEND, next.kind)
        assertEquals(AppliedProfileGoal.forJourney(ProfileStageTarget.of(Axis.WEIGHT, null, null)), next.appliedProfileGoal)
        assertTransition(state(sixty), sixty, result)
        // 저장한 뒤 다시 조회해도 30분 여정을 다시 만들지 않는다.
        assertUnchanged(prepare(requireNotNull(result.stageState), next, weight, runs = listOf(passed)))
    }

    @Test
    fun `최종 목표만 바꿔도 새 여정을 만들고 같은 고정값을 이미 해 봤으면 그 값 그대로 1단계다`() {
        val saved = journey()
        val passed = run(saved, id(101), distance = 4_350.0)
        val changed = profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 6_000.0))
        val result = prepare(state(saved), saved, changed, runs = listOf(passed))

        val next = requireNotNull(result.ladder)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_350.0), next.firstStageGoal)
        assertEquals(6_000.0, next.finalTargetDistanceMeters)
        // 최종 목표를 비워도 여정 값이 바뀐 것이다.
        val cleared =
            prepare(state(saved), saved, profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000)), runs = listOf(passed))
        assertEquals(cleared.ladder?.journeyGoal?.distanceMeters, cleared.ladder?.finalTargetDistanceMeters)
        assertNotEquals(next.id, cleared.ladder?.id)
    }

    @Test
    fun `기존 AXIS·GOAL 대기 예약은 effectiveOn 전에는 두고 effectiveOn에 적용해 예약 id로 여정을 만든다`() {
        val saved = journey()
        val passed = run(saved, id(101), distance = 4_350.0)
        val axis =
            change(
                301,
                GoalChangeValue.AxisValue(Axis.DURATION),
                GoalChangeValue.AxisValue(Axis.DISTANCE),
                changedAt = now.minusSeconds(86_400),
            )
        val goal =
            change(
                302,
                GoalChangeValue.GoalValue(thirtyMinutes),
                GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 5_000.0)),
                changedAt = now.minusSeconds(86_400),
            )
        val early =
            prepare(state(saved), saved, runs = listOf(passed), changes = listOf(axis, goal), at = Instant.parse("2026-11-08T14:00:00Z"))
        assertUnchanged(early)
        assertEquals(listOf(axis, goal), early.goalChanges)

        // 예약 당시 시간대(Asia/Seoul)의 월요일 0시부터 적용한다.
        val monday = Instant.parse("2026-11-08T15:00:00Z")
        val result = prepare(state(saved), saved, runs = listOf(passed), changes = listOf(axis, goal), at = monday)
        val next = requireNotNull(result.ladder)
        assertEquals(Axis.DISTANCE, result.effectiveProfile.axis)
        assertTrue(result.goalChanges.all { it.status == GoalChangeStatus.APPLIED && it.appliedAt == monday })
        assertEquals(goal.id, next.goalChangeReservationId)
        assertNull(next.profileChangeId)
        assertEquals(LadderIds.create(owner, goal.id), next.id)
        assertEquals(goal.id, result.replacement?.goalChangeReservationId)
        assertEquals(goal.changedAt, result.replacement?.selectedAt)
        assertEquals(JourneyKind.REDUCE, next.kind)
    }

    @Test
    fun `남아 있던 재측정 교체 예약은 적용하지 않고 취소로 정리하며 미리보기와 재선택 안내도 없다`() {
        val saved = journey()
        val pending = reserved()
        val applied = reserved().copy(id = id(21), status = LadderReservationStatus.CANCELLED)
        val foreign = reserved().copy(id = id(22), userId = id(999))
        val result = prepare(state(saved), saved, reservations = listOf(pending, applied, foreign))

        assertUnchanged(result)
        assertEquals(LadderReservationStatus.CANCELLED, result.reservations.single { it.id == pending.id }.status)
        assertEquals(applied, result.reservations.single { it.id == applied.id })
        assertEquals(foreign, result.reservations.single { it.id == foreign.id })
    }

    @Test
    fun `저장한 뒤 다시 평가하면 같은 여정을 반복해 만들지 않고 같은 입력 재시도는 같은 여정 id다`() {
        val saved = journey()
        val passed = run(saved, id(101), distance = 4_350.0)
        val first = prepare(state(saved), saved, distanceProfile, runs = listOf(passed))
        val retry = prepare(state(saved), saved, distanceProfile, runs = listOf(passed), at = now.plusSeconds(60))
        assertEquals(first.ladder?.id, retry.ladder?.id)
        assertEquals(first.replacement?.id, retry.replacement?.id)
        assertEquals(first.journey?.id, retry.journey?.id)

        val next = requireNotNull(first.ladder)
        assertUnchanged(prepare(requireNotNull(first.stageState), next, distanceProfile, runs = listOf(passed), at = now.plusSeconds(60)))
        // A→B→A로 돌아오면 이전 여정이 달라 새 id다.
        val back = prepare(requireNotNull(first.stageState), next, durationProfile, runs = listOf(passed), at = now.plusSeconds(120))
        assertEquals(3, back.ladder?.journeyIndex)
        assertNotEquals(saved.id, back.ladder?.id)
    }

    @Test
    fun `첫 측정 전과 이전 규칙 사다리에서는 여정을 만들지 않는다`() {
        val none =
            rule.prepare(
                null,
                emptyList(),
                clock,
                ReplacementPreparationContext(distanceProfile, null, emptyList(), emptyList(), emptyList()),
            )
        assertUnchanged(none)
        assertEquals(distanceProfile, none.effectiveProfile)

        // stage-1.x 사다리는 기존 계정 처리(FR-043)가 맡는다.
        val legacy =
            calculator.create(
                LadderSource.FIRST_ASSESSMENT,
                Axis.DURATION,
                null,
                Goal(Axis.DURATION, durationMs = 720_000),
                PaceRange(345.0, 375.0),
                1,
                LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = id(3)),
                fixedClock(now.minusSeconds(86_400)),
            )
        val step = requireNotNull(calculator.stepAt(legacy, 6))
        val legacyState =
            StageState(
                owner,
                6,
                now.minusSeconds(10_000),
                Axis.DURATION,
                step.maintenanceGoal,
                step.challengeGoal,
                step.paceRange,
                legacy.id,
                1,
                legacy.firstStageGoal,
                id(3),
                2,
                week,
            )
        val result = prepare(legacyState, legacy, distanceProfile, runs = listOf(run(journey(), id(101), distance = 4_350.0)))
        assertNull(result.failure)
        assertUnchanged(result)
    }

    @Test
    fun `다른 사용자와 아직 끝나지 않은 통과 기록은 근거로 쓰지 않는다`() {
        val saved = journey()
        val foreign = run(saved, id(101), distance = 4_350.0).copy(userId = id(999))
        val unfinished = run(saved, id(102), distance = 4_350.0).let { it.copy(tracking = it.tracking.copy(endedAt = null)) }
        val result = prepare(state(saved), saved, distanceProfile, runs = listOf(foreign, unfinished))
        assertEquals(appliedMeasurement().id, result.ladder?.basisMeasurementId)
    }

    @Test
    fun `T187 예전 늘리기 여정의 목표로 비어 있던 프로필 최종 목표를 채워도 여정을 바꾸지 않는다`() {
        val noFinal = profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000))
        // 2026-11-09 이전 규칙: 최종 목표 없이 여정 목표만 정한 사다리.
        val saved = journey(target = target(noFinal)).copy(finalTargetDistanceMeters = null, intermediateGoal = false)
        assertEquals(JourneyKind.EXTEND, saved.kind)
        val journeyGoal = requireNotNull(saved.journeyGoal?.distanceMeters)

        val patch = requireNotNull(JourneyGoalProfileSync.patchFor(noFinal, saved))
        val reconciled = noFinal.applied(patch)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = journeyGoal), reconciled.goal)
        assertUnchanged(prepare(state(saved), saved, reconciled))
        // 한 번 채우면 다시 맞추지 않는다.
        assertNull(JourneyGoalProfileSync.patchFor(reconciled, saved))
        // 사용자가 다른 최종 목표로 바꾸면 그대로 목표 변경이다.
        val changed = reconciled.copy(goal = reconciled.goal?.copy(distanceMeters = journeyGoal + 100.0))
        assertTransition(state(saved), saved, prepare(state(saved), saved, changed))
    }

    @Test
    fun `T187 프로필 목표가 비었거나 예전 기록 줄이기면 고정값까지 사다리 값으로 채우고 여정은 그대로다`() {
        val empty = profile(Axis.DURATION, null)
        val extend = journey(target = target(empty)).copy(finalTargetDistanceMeters = null, intermediateGoal = false)
        val filled = empty.applied(requireNotNull(JourneyGoalProfileSync.patchFor(empty, extend)))
        assertEquals(1_800_000L, filled.goal?.durationMs)
        assertEquals(extend.journeyGoal?.distanceMeters, filled.goal?.distanceMeters)
        assertUnchanged(prepare(state(extend), extend, filled))

        val record = profile(Axis.RECORD, Goal(Axis.RECORD, distanceMeters = 5_000.0), distance = 5_000.0)
        val reduce = journey(target = target(record)).copy(finalTargetRecordMs = null, intermediateGoal = false)
        assertEquals(JourneyKind.REDUCE, reduce.kind)
        val reduced = record.applied(requireNotNull(JourneyGoalProfileSync.patchFor(record, reduce)))
        assertEquals(Axis.DISTANCE, reduced.axis)
        assertNull(reduced.targetDistanceMeters)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = reduce.journeyGoal?.targetTimeMs), reduced.goal)
        assertUnchanged(prepare(state(reduce), reduce, reduced))
    }

    @Test
    fun `T187 최종 목표가 이미 있거나 중간 목표 여정이거나 고정값이 다르면 프로필을 맞추지 않는다`() {
        val noFinal = profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000))
        val saved = journey(target = target(noFinal)).copy(finalTargetDistanceMeters = null, intermediateGoal = false)
        assertNull(JourneyGoalProfileSync.patchFor(durationProfile, saved))
        assertNull(JourneyGoalProfileSync.patchFor(noFinal, saved.copy(intermediateGoal = true)))
        assertNull(JourneyGoalProfileSync.patchFor(profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 2_400_000)), saved))
        assertNull(JourneyGoalProfileSync.patchFor(distanceProfile, saved))
        assertNull(JourneyGoalProfileSync.patchFor(noFinal, null))
    }

    @Test
    fun `T187 줄이기 여정은 목표 기록이 비고 고정 거리가 같을 때만 한 번 채운다`() {
        // 리뷰 반영: 줄이기 분기(이미 채움, 고정 거리 다름, 중간 목표, 축 다름)를 따로 확인한다.
        val empty = profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0))
        val reduce = journey(target = target(empty)).copy(finalTargetRecordMs = null, intermediateGoal = false)
        assertEquals(JourneyKind.REDUCE, reduce.kind)
        val filled = empty.applied(requireNotNull(JourneyGoalProfileSync.patchFor(empty, reduce)))
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = reduce.journeyGoal?.targetTimeMs), filled.goal)
        assertUnchanged(prepare(state(reduce), reduce, filled))

        assertNull(JourneyGoalProfileSync.patchFor(filled, reduce))
        assertNull(JourneyGoalProfileSync.patchFor(profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 10_000.0)), reduce))
        assertNull(JourneyGoalProfileSync.patchFor(empty, reduce.copy(intermediateGoal = true)))
        assertNull(JourneyGoalProfileSync.patchFor(profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 1_800_000)), reduce))
    }

    private fun UserProfile.applied(patch: ProfilePatch): UserProfile =
        copy(
            axis = (patch.axis as Patch.Set).value,
            goal = (patch.goal as Patch.Set).value,
            targetDistanceMeters = (patch.targetDistanceMeters as Patch.Set).value,
        )

    private fun prepare(
        before: StageState,
        saved: StageLadder,
        effective: UserProfile = durationProfile,
        reservations: List<LadderReservation> = emptyList(),
        changes: List<GoalChangeReservation> = emptyList(),
        runs: List<RunRecord> = emptyList(),
        measurements: List<MeasurementResult> = listOf(appliedMeasurement()),
        at: Instant = now,
    ): ReplacementDecision {
        val context = ReplacementPreparationContext(effective, saved, changes, runs, measurements)
        val originalRuns = runs.map { it.copy() }
        val originalReservations = reservations.map { it.copy() }
        val result = rule.prepare(before, reservations, fixedClock(at), context)
        assertEquals(originalRuns, runs, "기존·진행 중 기록의 시작 조건과 결과를 덮어쓰지 않는다")
        assertEquals(originalReservations, reservations)
        return result
    }

    private fun assertUnchanged(result: ReplacementDecision) {
        assertNull(result.ladder)
        assertNull(result.journey)
        assertNull(result.endedJourney)
        assertNull(result.replacement)
        assertNull(result.stageState)
    }

    private fun assertTransition(
        before: StageState,
        saved: StageLadder,
        result: ReplacementDecision,
    ) {
        assertNull(result.failure)
        val next = requireNotNull(result.ladder)
        val journey = requireNotNull(result.journey)
        val after = requireNotNull(result.stageState)
        val history = requireNotNull(result.replacement)
        val first = requireNotNull(calculator.stepAt(next, 1))
        assertEquals(requireNotNull(saved.journeyIndex) + 1, next.journeyIndex)
        assertEquals(1, next.firstStageNumber)
        assertEquals(saved.id, next.previousLadderId)
        assertEquals(LadderSource.GOAL_CHANGE, next.source)
        assertEquals(StageRuleConfig.RULE_VERSION, next.ruleVersion)
        assertEquals(next.journeyId, journey.id)
        assertEquals(next.id, journey.ladderId)
        assertNull(journey.endedAt)
        assertEquals(saved.journeyId, result.endedJourney?.journeyId)
        assertEquals(1, after.currentStageNumber)
        assertEquals(1, after.firstStageNumber)
        assertEquals(next.id, after.ladderId)
        assertEquals(journey.id, after.journeyId)
        assertEquals(journey.kind, after.journeyKind)
        assertEquals(first.maintenanceGoal, after.maintenanceGoal)
        assertEquals(first.challengeGoal, after.challengeGoal)
        assertEquals(first.paceRange, after.targetPace)
        assertEquals(before.assessmentId, after.assessmentId)
        assertEquals(before.weeklyCompletedRuns, after.weeklyCompletedRuns)
        assertEquals(before.belongingWeek, after.belongingWeek)
        assertEquals(before.ladderId, history.previousLadderId)
        assertEquals(next.id, history.newLadderId)
        assertEquals(before.currentStageNumber, history.previousLastStageNumber)
        assertEquals(1, history.newStartStageNumber)
        assertEquals(next.firstStageGoal, history.newGoal)
        assertEquals(next.profileChangeId, history.profileChangeId)
        assertEquals(next.goalChangeReservationId, history.goalChangeReservationId)
        assertTrue(next.validate() is DomainResult.Success)
        assertTrue(journey.validate() is DomainResult.Success)
        assertTrue(history.validate() is DomainResult.Success)
        assertTrue(after.validate() is DomainResult.Success)
    }

    /** 첫 측정으로 만든 1번째 여정. 기본은 3km/20분 측정, 시간 고정 30분·최종 목표 5km(19단계)다. */
    private fun journey(
        measurement: MeasurementResult = appliedMeasurement(),
        target: ProfileStageTarget = target(durationProfile),
    ): StageLadder {
        val preview = journeyRules.firstJourney(measurement, target)
        return calculator.createJourney(
            plan = preview.plan,
            source = LadderSource.FIRST_ASSESSMENT,
            previous = null,
            finalTarget = preview.finalTarget,
            intermediateGoal = preview.intermediateGoal,
            basis = LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = measurement.id),
            clock = fixedClock(now.minusSeconds(30L * 86_400)),
            appliedProfileGoal = AppliedProfileGoal.forJourney(target),
        )
    }

    private fun state(
        saved: StageLadder,
        current: Int = 6,
    ): StageState {
        val step = requireNotNull(calculator.stepAt(saved, current))
        return StageState(
            owner,
            current,
            now.minusSeconds(10_000),
            saved.axis,
            step.maintenanceGoal,
            step.challengeGoal,
            step.paceRange,
            saved.id,
            1,
            saved.firstStageGoal,
            appliedMeasurement().id,
            2,
            week,
            saved.journeyId,
            saved.kind,
        )
    }

    private fun target(profile: UserProfile): ProfileStageTarget = requireNotNull(ProfileStageTarget.of(profile))

    private fun profile(
        axis: Axis,
        goal: Goal?,
        distance: Double? = null,
    ): UserProfile = UserProfile.initial(owner).copy(axis = axis, goal = goal, targetDistanceMeters = distance, weeklyFrequency = 3)

    private fun appliedMeasurement(
        distance: Double = 3_000.0,
        sustainedMs: Long = 1_200_000,
    ): MeasurementResult =
        MeasurementResult(
            id(3),
            owner,
            id(201),
            MeasurementType.FIRST,
            AssessmentConfiguration.COMFORTABLE,
            sustainedMs,
            distance,
            sustainedMs / distance,
            MeasurementEndReason.USER,
            3,
            true,
            null,
            now.minusSeconds(31L * 86_400),
            Axis.DURATION,
            null,
            null,
        )

    private fun reserved(): LadderReservation {
        val first = Goal(Axis.DURATION, durationMs = 1_050_000)
        return LadderReservation(
            id(20),
            owner,
            id(4),
            Axis.DURATION,
            null,
            first,
            "재측정 선택",
            PaceRange(345.0, 375.0),
            LadderChoice.DEFAULT,
            first,
            now.minusSeconds(100),
            ReservationBoundary.NEXT_STAGE_RUN,
            LadderReservationStatus.RESERVED,
            null,
            null,
            null,
            null,
        )
    }

    private fun change(
        number: Long,
        previous: GoalChangeValue,
        next: GoalChangeValue,
        changedAt: Instant = Instant.parse("2026-10-14T00:00:00Z"),
    ): GoalChangeReservation =
        GoalChangeReservation.create(id(number), owner, previous, next, changedAt, zone).also {
            assertTrue(it.validate() is DomainResult.Success, "목표 변경 예약 fixture가 유효하지 않다: $it")
        }

    /** 기록 도전 통과 기본값은 지금 여정 스테이지 7 도전, 30분 이동, 끝난 지 1시간이다. 연속 값은 전체 이동 값과 같다. */
    private fun run(
        saved: StageLadder,
        number: Id,
        status: JudgementStatus = JudgementStatus.PASSED,
        kind: RunKind = RunKind.CHALLENGE,
        movingMs: Long = 1_800_000,
        distance: Double,
        ended: Instant = now.minusSeconds(3_600),
        finalized: Instant = ended.plusSeconds(60),
    ): RunRecord {
        val challenge = kind == RunKind.CHALLENGE
        val step = requireNotNull(calculator.stepAt(saved, if (challenge) 7 else 6))
        val started = ended.minusMillis(movingMs)
        return RunRecord(
            number,
            owner,
            kind,
            GoalSnapshot(GoalSnapshotKind.STAGE, step.maintenanceGoal, saved.id, step.stageNumber, null, null),
            RunMode.WATCH,
            started,
            RunStartSnapshot(
                number,
                saved.axis,
                saved.targetDistanceMeters,
                saved.id,
                6,
                6,
                if (challenge) 7 else null,
                if (challenge) step.maintenanceGoal else null,
                step.paceRange,
                zone,
                started.atZone(zone).toLocalDate(),
                WeekCalendar.weekOf(started, zone),
                65.0,
                WeightSource.DEFAULT,
                null,
                null,
                journeyId = saved.journeyId,
                journeyKind = saved.kind,
            ),
            null,
            null,
            Tracking.empty().copy(
                endedAt = ended,
                elapsedMs = movingMs,
                movingMs = movingMs,
                maxContinuousMovingMs = movingMs,
                distanceMeters = distance,
                averagePaceSecPerKm = if (distance > 0.0) movingMs / distance else null,
                completed = true,
                trackingEndReason = TrackingEndReason.USER,
            ),
            Report(null, null, null, null, status == JudgementStatus.PASSED, null, null, null, "report-1.0.0", null, null, null),
            Judgement(
                status,
                if (status == JudgementStatus.PENDING) null else finalized,
                status == JudgementStatus.PASSED && challenge,
                true,
            ),
            SyncState.SYNCED,
        )
    }

    private fun parseProfile(input: JsonObject): UserProfile =
        profile(
            Axis.valueOf(input.text("axis")),
            input["goal"]?.takeUnless { it == JsonNull }?.jsonObject?.let(GoldenCases::parseGoal),
            input["targetDistanceMeters"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.double,
        ).let { profile -> input["weeklyFrequency"]?.let { profile.copy(weeklyFrequency = it.jsonPrimitive.int) } ?: profile }

    private fun parseTarget(input: JsonObject): ProfileStageTarget = target(parseProfile(input))

    private fun measurementOf(input: JsonObject): MeasurementResult =
        appliedMeasurement(input.getValue("distanceMeters").jsonPrimitive.double, input.getValue("sustainedMs").jsonPrimitive.long)

    private fun parseRun(
        saved: StageLadder,
        input: JsonObject,
    ): RunRecord {
        val run =
            run(
                saved,
                id(input.getValue("runId").jsonPrimitive.long),
                status = JudgementStatus.valueOf(input.text("status")),
                kind = RunKind.valueOf(input.text("kind")),
                movingMs = input.getValue("movingMs").jsonPrimitive.long,
                distance = input.getValue("distanceMeters").jsonPrimitive.double,
                ended = now.minusSeconds(input.getValue("endedMinutesAgo").jsonPrimitive.long * 60),
            )
        val continuousMs = input["maxContinuousMovingMs"]?.jsonPrimitive?.long
        val continuousDistance = input["maxContinuousDistanceMeters"]?.jsonPrimitive?.double
        return run.copy(
            tracking =
                run.tracking.copy(
                    maxContinuousMovingMs = continuousMs ?: run.tracking.maxContinuousMovingMs,
                    maxContinuousDistanceMeters = continuousDistance,
                ),
        )
    }

    private fun JsonObject.text(key: String): String = getValue(key).jsonPrimitive.content

    private fun fixedClock(at: Instant): Clock =
        object : Clock {
            override fun now(): Instant = at

            override fun zoneId(): ZoneId = zone
        }

    private fun id(value: Long): Id = Id(UUID(0, value))
}
