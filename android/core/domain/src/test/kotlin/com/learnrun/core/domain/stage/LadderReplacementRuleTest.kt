package com.learnrun.core.domain.stage

import com.learnrun.core.domain.assessment.AssessmentPlanFactory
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
import com.learnrun.core.domain.model.run.TargetDistanceMeasurement
import com.learnrun.core.domain.model.run.Tracking
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservation
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.PendingReplacement
import com.learnrun.core.domain.stage.model.ReplacementDecision
import com.learnrun.core.domain.stage.model.ReplacementFailure
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.StageLadder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
 * T066 → T070의 순수 함수 계약. 기존 LadderReplacementRule fun interface는 유지한다.
 * DefaultLadderReplacementRule이 port를 구현하고 prepare(state, reservations, clock, context)를 제공한다.
 * context는 profile·ladder·goalChanges·runs·measurements·applyReassessment만 받는다.
 * 적용한 프로필은 ladder.appliedProfileGoal, 이전 저장값의 근거는 reservations에서 읽는다.
 * decision은 effectiveProfile·goalChanges·reservations와 선택적인 ladder·replacement·stageState,
 * pendingReplacement·reselectionRequired를 돌려준다. stageState=null은 변경 없음이다.
 * 주간 guide 저장·engine 연결·실패한 출발의 롤백은 T071·T072에서 검증한다.
 */
class LadderReplacementRuleTest {
    private val rule = DefaultLadderReplacementRule()
    private val calculator = LadderCalculator()
    private val now = Instant.parse("2026-10-22T00:00:00Z")
    private val zone = ZoneId.of("Asia/Seoul")
    private val clock = fixedClock(now)
    private val owner = id(1)
    private val week = LocalDate.parse("2026-10-19")
    private val pace = PaceRange(345.0, 375.0)
    private val durationProfile = profile(Axis.DURATION, Goal(Axis.DURATION, durationMs = 3_600_000))

    @TestFactory
    fun `공유 입력으로 교체 규칙을 실행해 새 목표 페이스와 연속 번호를 비교한다`(): List<DynamicTest> {
        val cases = GoldenCases.load().cases.filter { it.replacementInput != null }
        assertTrue(cases.size >= 7, "T066 교체 golden 입력이 빠졌다")
        return cases.map { case ->
            DynamicTest.dynamicTest(case.id) {
                val input = requireNotNull(case.replacementInput)
                val original = parseProfile(input.getValue("originalProfile").jsonObject)
                val saved = ladder(original)
                val before = state(saved, input.getValue("currentStage").jsonPrimitive.int)
                val effective = parseProfile(input.getValue("profile").jsonObject)
                val runs = input.getValue("runs").jsonArray.map { parseRun(saved, it.jsonObject) }
                val pending =
                    input["reservation"]?.jsonObject?.let { value ->
                        reservation(
                            effective,
                            GoldenCases.parseGoal(value.getValue("firstGoal").jsonObject),
                            GoldenCases.parsePace(value.getValue("pace").jsonObject),
                        )
                    }
                val result = prepare(before, saved, effective, listOfNotNull(pending), runs = runs, start = pending != null)
                val replacement = requireNotNull(result.ladder)
                val steps =
                    case.inputEvents.filterIsInstance<GoldenInputEvent.StepAt>().map {
                        calculator.stepAt(
                            replacement,
                            it.stageNumber,
                        )
                    }
                case.assertResult(replacement.maxStageNumber, steps)
                assertEquals(before.currentStageNumber + 1, replacement.firstStageNumber)
                assertEquals(canonical(effective), replacement.appliedProfileGoal)
                assertReplacement(before, result)
                assertEquals(before.weeklyCompletedRuns, requireNotNull(result.stageState).weeklyCompletedRuns)
                assertEquals(before.belongingWeek, requireNotNull(result.stageState).belongingWeek)
                assertTrue(replacement.maxStageNumber - replacement.firstStageNumber + 1 in 1..30)
            }
        }
    }

    @Test
    fun `checkReservation은 기존 port를 구현하며 prepare의 취소 판단과 같다`() {
        val saved = ladder()
        val before = state(saved)
        val pending = reservation(durationProfile)
        val port: LadderReplacementRule = rule
        val changed = profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0))
        for (effective in listOf(durationProfile, durationProfile.copy(weeklyFrequency = 4), changed)) {
            val check =
                port.checkReservation(
                    pending,
                    requireNotNull(effective.axis),
                    AssessmentPlanFactory.goalOf(effective),
                    effective.targetDistanceMeters,
                )
            val decision = prepare(before, saved, effective, listOf(pending))
            val cancelled = effective == changed
            assertEquals(if (cancelled) ReservationCheck.Cancel else ReservationCheck.Keep, check)
            assertEquals(
                if (cancelled) LadderReservationStatus.CANCELLED else LadderReservationStatus.RESERVED,
                decision.reservations.single().status,
            )
            assertEquals(cancelled, decision.reselectionRequired)
        }
    }

    @Test
    fun `조회는 유효 재측정 예약을 미리보기로 남기고 출발만 선택한 값을 그대로 적용한다`() {
        val saved = ladder()
        val before = state(saved, 8)
        val selectedGoal = Goal(Axis.DURATION, durationMs = 1_110_000)
        val selectedPace = PaceRange(401.0, 431.0)
        val pending = reservation(durationProfile, selectedGoal, selectedPace).copy(choice = LadderChoice.EASIER)
        val read = prepare(before, saved, reservations = listOf(pending))
        assertNoReplacement(read)
        assertEquals(listOf(pending), read.reservations)
        assertEquals(PendingReplacement(9, selectedGoal, selectedPace), read.pendingReplacement)
        assertFalse(read.reselectionRequired)

        val started = prepare(before, saved, reservations = listOf(pending), start = true)
        val next = requireNotNull(started.ladder)
        assertEquals(9, next.firstStageNumber)
        assertEquals(selectedGoal, next.firstStageGoal, "003 비율·쉽게 조정을 다시 적용하지 않는다")
        assertEquals(selectedPace, next.firstPaceRange)
        assertEquals(LadderSource.REASSESSMENT, next.source)
        assertEquals(pending.id, next.ladderReservationId)
        assertEquals(pending.measurementId, next.basisMeasurementId)
        assertEquals(pending.measurementId, requireNotNull(started.stageState).assessmentId)
        assertEquals(LadderReplacementReason.REASSESSMENT, started.replacement?.reason)
        assertEquals(id(202), started.replacement?.referenceRunId)
        val applied = started.reservations.single()
        assertEquals(LadderReservationStatus.APPLIED, applied.status)
        assertEquals(next.id, applied.appliedLadderId)
        assertEquals(9, applied.startStageNumber)
        assertEquals(now, applied.appliedAt)
        assertEquals(week, applied.appliedWeek)
        assertNull(started.pendingReplacement)
        assertReplacement(before, started)
    }

    @Test
    fun `목표가 이미 바뀌었어도 그 목표와 일치하는 재측정 예약이 자동 교체보다 우선한다`() {
        val saved = ladder()
        val changed = profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 8_000.0))
        val pending = reservation(changed, Goal(Axis.DISTANCE, distanceMeters = 2_700.0))
        val read = prepare(state(saved), saved, changed, listOf(pending))
        assertNoReplacement(read)
        assertEquals(PendingReplacement(7, requireNotNull(pending.selectedFirstGoal), pending.recommendedPace), read.pendingReplacement)
        val start = prepare(state(saved), saved, changed, listOf(pending), start = true)
        assertEquals(LadderSource.REASSESSMENT, start.ladder?.source)
        assertEquals(2_700.0, start.ladder?.firstStageGoal?.distanceMeters)
        assertNull(start.ladder?.profileChangeId)
    }

    @Test
    fun `불일치 예약은 취소하고 새 축 목표는 실제 기록으로 만든다`() {
        val saved = ladder()
        val pending = reservation(durationProfile)
        val changed = profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 9_000.0))
        val result = prepare(state(saved), saved, changed, listOf(pending))
        assertEquals(LadderReservationStatus.CANCELLED, result.reservations.single().status)
        assertTrue(result.reselectionRequired)
        assertNull(result.pendingReplacement)
        assertEquals(LadderSource.GOAL_CHANGE, result.ladder?.source)
        assertEquals(3_100.0, result.ladder?.firstStageGoal?.distanceMeters)
        assertEquals(PaceRange(405.0, 435.0), result.ladder?.firstPaceRange)
    }

    @Test
    fun `due legacy AXIS와 GOAL을 먼저 적용한 뒤 재측정 예약과 비교한다`() {
        val saved = ladder()
        val changed = profile(Axis.DISTANCE, Goal(Axis.DISTANCE, distanceMeters = 5_000.0))
        val changes =
            listOf(
                change(301, GoalChangeValue.AxisValue(Axis.DURATION), GoalChangeValue.AxisValue(Axis.DISTANCE)),
                change(
                    302,
                    GoalChangeValue.GoalValue(requireNotNull(durationProfile.goal)),
                    GoalChangeValue.GoalValue(requireNotNull(changed.goal)),
                ),
            )
        val pending = reservation(changed, Goal(Axis.DISTANCE, distanceMeters = 2_500.0))
        val read = prepare(state(saved), saved, reservations = listOf(pending), changes = changes)
        assertEquals(changed, read.effectiveProfile)
        assertEquals(changes.map { it.copy(status = GoalChangeStatus.APPLIED, appliedAt = now) }, read.goalChanges)
        assertEquals(listOf(pending), read.reservations)
        assertNoReplacement(read)
        assertFalse(read.reselectionRequired)
        val automatic = prepare(state(saved), saved, changes = changes)
        assertEquals(LadderSource.GOAL_CHANGE, automatic.ladder?.source)
        assertTrue(automatic.ladder?.goalChangeReservationId in changes.map { it.id })
        assertNull(automatic.ladder?.profileChangeId)
        assertEquals(3_100.0, automatic.ladder?.firstStageGoal?.distanceMeters)
        assertReplacement(state(saved), automatic)
    }

    @Test
    fun `미래 legacy 변경은 유지하고 빈도는 예약 당시 시간대의 월요일에만 적용한다`() {
        val saved = ladder()
        val frequency =
            change(
                303,
                GoalChangeValue.WeeklyFrequency(3),
                GoalChangeValue.WeeklyFrequency(4),
                changedAt = Instant.parse("2026-10-21T00:00:00Z"),
                changeZone = ZoneId.of("America/Los_Angeles"),
            )
        val futureAxis =
            change(
                304,
                GoalChangeValue.AxisValue(Axis.DURATION),
                GoalChangeValue.AxisValue(Axis.DISTANCE),
                changedAt = Instant.parse("2026-10-26T00:00:00Z"),
            )
        assertEquals(LocalDate.parse("2026-10-26"), frequency.effectiveOn)
        assertEquals(LocalDate.parse("2026-11-02"), futureAxis.effectiveOn)
        val changes = listOf(frequency, futureAxis)
        for ((at, due) in listOf("2026-10-26T06:59:59Z" to false, "2026-10-26T07:00:00Z" to true)) {
            val decision = prepare(state(saved), saved, changes = changes, at = Instant.parse(at))
            assertNoReplacement(decision)
            assertEquals(if (due) 4 else 3, decision.effectiveProfile.weeklyFrequency)
            assertEquals(if (due) GoalChangeStatus.APPLIED else GoalChangeStatus.PENDING, decision.goalChanges.first().status)
            assertEquals(futureAxis, decision.goalChanges.last())
        }
    }

    @Test
    fun `직접 프로필 빈도만 바뀌면 사다리와 재측정 예약은 그대로다`() {
        val saved = ladder()
        val pending = reservation(durationProfile)
        val result = prepare(state(saved), saved, durationProfile.copy(weeklyFrequency = 5), listOf(pending))
        assertNoReplacement(result)
        assertEquals(listOf(pending), result.reservations)
        assertFalse(result.reselectionRequired)
    }

    @Test
    fun `같은 축의 목표 변경은 단계 목표가 아닌 저장된 프로필 스냅샷과 비교한다`() {
        val saved = ladder()
        assertNotEquals(saved.firstStageGoal, saved.appliedProfileGoal?.goal)
        assertNoReplacement(prepare(state(saved), saved))
        val changed = durationProfile.copy(goal = Goal(Axis.DURATION, durationMs = 4_200_000))
        val result = prepare(state(saved), saved, changed)
        assertEquals(1_320_000L, result.ladder?.firstStageGoal?.durationMs)
        assertEquals(canonical(changed), result.ladder?.appliedProfileGoal)
        assertEquals(PaceRange(405.0, 435.0), result.ladder?.firstPaceRange)
        assertEquals(7, result.ladder?.firstStageNumber)
        assertNull(result.ladder?.goalChangeReservationId)
        assertEquals(LadderIds.profileChangeId(saved.id, canonical(changed)), result.ladder?.profileChangeId)
        assertReplacement(state(saved), result)
    }

    @Test
    fun `목표 시간이 있던 사용자가 체중 줄이기로 바꾸면 목표 없는 시간 사다리로 교체한다`() {
        val saved = ladder()
        val weight = profile(Axis.WEIGHT, Goal(Axis.WEIGHT, targetWeightKg = 63.0, periodWeeks = 8))
        val result = prepare(state(saved), saved, weight)
        val applied = AppliedProfileGoal(Axis.DURATION, null, null)
        assertEquals(Axis.DURATION, result.ladder?.axis)
        assertEquals(applied, result.ladder?.appliedProfileGoal)
        assertEquals(LadderIds.profileChangeId(saved.id, applied), result.ladder?.profileChangeId)
        assertEquals(LadderReplacementReason.GOAL_CHANGE, result.replacement?.reason)
        assertEquals(weight, result.effectiveProfile)
        assertReplacement(state(saved), result)
    }

    @Test
    fun `목표 없는 시간 사다리와 체중 줄이기 사이는 교체하지 않는다`() {
        val noGoal = profile(Axis.DURATION, null)
        val saved = ladder(noGoal)
        val weight = profile(Axis.WEIGHT, Goal(Axis.WEIGHT, targetWeightKg = 63.0))
        val pending = reservation(noGoal)
        val result = prepare(state(saved), saved, weight, listOf(pending))
        assertNoReplacement(result)
        assertEquals(listOf(pending), result.reservations)
        assertFalse(result.reselectionRequired)
        assertEquals(ReservationCheck.Keep, rule.checkReservation(pending, Axis.DURATION, null, null))
        assertEquals(ReservationCheck.Cancel, rule.checkReservation(pending, Axis.WEIGHT, null, null))
    }

    @Test
    fun `RECORD goal null은 거리 전용 canonical 목표와 같아서 교체나 취소가 없다`() {
        val raw = profile(Axis.RECORD, null, 5_000.0)
        val normalized = raw.copy(goal = Goal(Axis.RECORD, distanceMeters = 5_000.0))
        val saved = ladder(raw)
        val pending = reservation(raw, Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 1_800_000))
        val port: LadderReplacementRule = rule
        assertEquals(ReservationCheck.Keep, port.checkReservation(pending, Axis.RECORD, null, 5_000.0))
        for (effective in listOf(raw, normalized)) {
            assertNoReplacement(prepare(state(saved), saved, effective))
            val check = port.checkReservation(pending, Axis.RECORD, AssessmentPlanFactory.goalOf(effective), 5_000.0)
            assertEquals(ReservationCheck.Keep, check)
            val decision = prepare(state(saved), saved, effective, listOf(pending))
            assertNoReplacement(decision)
            assertEquals(listOf(pending), decision.reservations)
            assertFalse(decision.reselectionRequired)
        }
        // 이전 사다리는 예약 근거로 canonical 목표를 복원해야 한다.
        val legacy = saved.copy(appliedProfileGoal = null)
        val origin = originReservation(legacy, normalized)
        assertNoReplacement(prepare(state(legacy), legacy, raw, listOf(origin)))
        val legacyPending = prepare(state(legacy), legacy, raw, listOf(origin, pending))
        assertNoReplacement(legacyPending)
        assertFalse(legacyPending.reselectionRequired)
        val changed = raw.copy(targetDistanceMeters = 3_000.0)
        val decision = prepare(state(saved), saved, changed, listOf(pending))
        assertEquals(LadderReservationStatus.CANCELLED, decision.reservations.single().status)
        assertEquals(3_000.0, decision.ladder?.targetDistanceMeters)
    }

    @Test
    fun `알 수 없는 적용 스냅샷은 기존 예약에서 복원하고 합법적인 미설정 목표와 구분한다`() {
        val unset = durationProfile.copy(goal = null)
        val saved = ladder(unset)
        assertEquals(AppliedProfileGoal.from(Axis.DURATION, null), saved.appliedProfileGoal)
        assertNoReplacement(prepare(state(saved), saved, unset))
        val legacy = saved.copy(appliedProfileGoal = null)
        val origin = originReservation(legacy, unset)
        assertNoReplacement(prepare(state(legacy), legacy, unset, listOf(origin)))
        val result = prepare(state(legacy), legacy, durationProfile, listOf(origin))
        assertEquals(canonical(durationProfile), result.ladder?.appliedProfileGoal)
        assertEquals(1_320_000L, result.ladder?.firstStageGoal?.durationMs)
    }

    @Test
    fun `최근 통과 도전만 근거로 쓰고 없으면 마지막 적용 측정과 편한 페이스를 쓴다`() {
        val saved = ladder()
        val accepted = run(saved, id(101), now.minusSeconds(9_000), movingMs = 1_320_000, distance = 3_100.0)
        val failed = run(saved, id(102), now.minusSeconds(6_000), JudgementStatus.FAILED, distance = 9_000.0)
        val maintenance =
            run(saved, id(103), now.minusSeconds(3_000), JudgementStatus.NOT_APPLICABLE, RunKind.MAINTENANCE, distance = 8_000.0)
        val changed = profile(Axis.DISTANCE, null)
        // 역순 입력에서도 최신 실패·유지 기록을 고르지 않는다. 통과 기록의 사다리는 달라도 된다.
        val historical =
            accepted.copy(
                start = accepted.start.copy(ladderId = id(99)),
                goalSnapshot = accepted.goalSnapshot.copy(ladderId = id(99)),
            )
        val olderPassed = run(saved, id(104), now.minusSeconds(12_000), distance = 1_900.0)
        val result = prepare(state(saved), saved, changed, runs = listOf(maintenance, failed, historical, olderPassed))
        assertEquals(accepted.id, result.ladder?.basisRunId)
        assertEquals(3_100.0, result.ladder?.firstStageGoal?.distanceMeters)

        val applied = measurement(id(3), id(201), now.minusSeconds(100_000), distance = 2_200.0, comfortablePace = 450.0)
        val unselected = measurement(id(4), id(204), now.minusSeconds(2_000), distance = 7_000.0)
        val assessmentRun =
            run(saved, id(201), applied.measuredAt.minusSeconds(1_000), kind = RunKind.ASSESSMENT, distance = 2_200.0, averagePace = null)
        val fallback =
            prepare(
                state(saved),
                saved,
                changed,
                runs = listOf(failed, maintenance, assessmentRun),
                measurements = listOf(unselected, applied),
            )
        assertEquals(applied.id, fallback.ladder?.basisMeasurementId)
        assertEquals(applied.runId, fallback.ladder?.basisRunId)
        assertEquals(2_200.0, fallback.ladder?.firstStageGoal?.distanceMeters)
        assertEquals(PaceRange(435.0, 465.0), fallback.ladder?.firstPaceRange)
    }

    @Test
    fun `늦게 확정된 과거 통과보다 실제로 나중에 끝난 도전을 근거로 쓴다`() {
        val saved = ladder()
        val older =
            run(saved, id(102), now.minusSeconds(9_000), distance = 1_900.0).let {
                it.copy(judgement = it.judgement.copy(finalizedAt = now.minusSeconds(100)))
            }
        val recent = run(saved, id(101), now.minusSeconds(4_000), distance = 3_100.0)
        assertTrue(requireNotNull(older.judgement.finalizedAt).isAfter(requireNotNull(recent.judgement.finalizedAt)))
        for (runs in listOf(listOf(older, recent), listOf(recent, older))) {
            val result = prepare(state(saved), saved, profile(Axis.DISTANCE, null), runs = runs)
            assertReplacement(state(saved), result)
            assertEquals(recent.id, result.ladder?.basisRunId)
            assertEquals(3_100.0, result.ladder?.firstStageGoal?.distanceMeters)
        }
        // 종료 시각이 같으면 입력 순서 대신 안정적인 id 순서로 결정한다.
        val tied = run(saved, older.id, recent.startedAt, distance = 1_900.0)
        for (runs in listOf(listOf(tied, recent), listOf(recent, tied))) {
            val result = prepare(state(saved), saved, profile(Axis.DISTANCE, null), runs = runs)
            assertEquals(tied.id, result.ladder?.basisRunId)
        }
    }

    @Test
    fun `과거 적용 예약의 시각이 더 늦어도 현재 상태가 가리키는 측정을 근거로 쓴다`() {
        val olderLadder = ladder()
        val applied = measurement(id(4), id(202), now.minusSeconds(3_000), distance = 2_800.0)
        val saved =
            calculator.create(
                LadderSource.REASSESSMENT,
                Axis.DURATION,
                null,
                olderLadder.firstStageGoal,
                pace,
                7,
                LadderBasis(owner, ladderReservationId = id(21), basisMeasurementId = applied.id),
                fixedClock(now.minusSeconds(1_000)),
                canonical(durationProfile),
            )
        val historical = originReservation(olderLadder, durationProfile).copy(appliedAt = now.minusSeconds(500))
        assertTrue(historical.validate() is DomainResult.Success)
        val before = state(saved, 7).copy(assessmentId = applied.id)
        val olderMeasurement = measurement()
        val olderRun =
            run(
                olderLadder,
                olderMeasurement.runId,
                olderMeasurement.measuredAt.minusSeconds(2_000),
                kind = RunKind.ASSESSMENT,
                distance = 1_900.0,
            )
        val appliedRun = run(saved, applied.runId, now.minusSeconds(5_000), kind = RunKind.ASSESSMENT, distance = 2_800.0, current = 7)
        val changed = profile(Axis.DISTANCE, null)
        for (measurements in listOf(listOf(olderMeasurement, applied), listOf(applied, olderMeasurement))) {
            val result =
                prepare(before, saved, changed, listOf(historical), runs = listOf(olderRun, appliedRun), measurements = measurements)
            assertReplacement(before, result)
            assertEquals(applied.id, result.ladder?.basisMeasurementId)
            assertEquals(appliedRun.id, result.ladder?.basisRunId)
            assertEquals(2_800.0, result.ladder?.firstStageGoal?.distanceMeters)
            assertEquals(applied.id, result.stageState?.assessmentId)
        }
        for (invalid in listOf(
            applied.copy(valid = false, invalidReason = "유효하지 않은 측정", perceivedExertion = null),
            applied.copy(userId = id(999)),
        )) {
            val result =
                prepare(
                    before,
                    saved,
                    changed,
                    listOf(historical),
                    runs = listOf(olderRun, appliedRun),
                    measurements = listOf(olderMeasurement, invalid),
                )
            assertEquals(ReplacementFailure.MISSING_APPLIED_MEASUREMENT, result.failure)
            assertNull(result.ladder)
            assertNull(result.stageState)
        }
    }

    @Test
    fun `마지막 적용 측정의 데이터가 누락되면 이전 측정을 대신 쓰지 않고 복원 뒤 재시도한다`() {
        val olderLadder = ladder()
        val older = originReservation(olderLadder, durationProfile)
        val latestMeasurement = measurement(id(4), id(202), now.minusSeconds(2_000), distance = 2_800.0)
        val saved =
            calculator.create(
                LadderSource.REASSESSMENT,
                Axis.DURATION,
                null,
                olderLadder.firstStageGoal,
                pace,
                7,
                LadderBasis(owner, ladderReservationId = id(21), basisMeasurementId = latestMeasurement.id),
                fixedClock(now.minusSeconds(1_000)),
                canonical(durationProfile),
            )
        val latest =
            reservation(durationProfile, saved.firstStageGoal).copy(
                id = requireNotNull(saved.ladderReservationId),
                measurementId = latestMeasurement.id,
                status = LadderReservationStatus.APPLIED,
                selectedAt = now.minusSeconds(1_500),
                appliedLadderId = saved.id,
                startStageNumber = saved.firstStageNumber,
                appliedAt = saved.appliedAt,
                appliedWeek = week,
            )
        assertTrue(older.validate() is DomainResult.Success)
        assertTrue(latest.validate() is DomainResult.Success)
        val before = state(saved, 7).copy(assessmentId = latestMeasurement.id)
        val effective = profile(Axis.DISTANCE, null)
        val pending = reservation(durationProfile)
        val changes = listOf(change(303, GoalChangeValue.WeeklyFrequency(3), GoalChangeValue.WeeklyFrequency(4)))
        val olderMeasurement = measurement()
        val olderRun =
            run(olderLadder, olderMeasurement.runId, olderMeasurement.measuredAt.minusSeconds(2_000), kind = RunKind.ASSESSMENT)
        val latestRun =
            run(saved, latestMeasurement.runId, now.minusSeconds(4_000), kind = RunKind.ASSESSMENT, distance = 2_800.0, current = 7)
        for (reservations in listOf(listOf(older, latest, pending), listOf(pending, latest, older))) {
            for ((measurements, failure) in listOf(
                listOf(olderMeasurement) to ReplacementFailure.MISSING_APPLIED_MEASUREMENT,
                listOf(olderMeasurement, latestMeasurement) to ReplacementFailure.MISSING_BASIS_RUN,
            )) {
                val result = prepare(before, saved, effective, reservations, changes, listOf(olderRun), measurements)
                assertEquals(ReplacementDecision(effective, changes, reservations, failure = failure), result)
            }
            val restored =
                prepare(
                    before,
                    saved,
                    effective,
                    reservations,
                    changes,
                    listOf(olderRun, latestRun),
                    listOf(olderMeasurement, latestMeasurement),
                )
            assertReplacement(before, restored)
            assertEquals(latestMeasurement.id, restored.ladder?.basisMeasurementId)
            assertEquals(latestRun.id, restored.ladder?.basisRunId)
            assertEquals(2_800.0, restored.ladder?.firstStageGoal?.distanceMeters)
        }
    }

    @Test
    fun `입력 재시도는 같은 사다리와 이력이고 저장 후 재평가는 교체를 반복하지 않는다`() {
        val saved = ladder()
        val before = state(saved)
        val changed = profile(Axis.DISTANCE, null)
        val first = prepare(before, saved, changed)
        repeat(3) { assertEquals(first, prepare(before, saved, changed)) }
        val next = requireNotNull(first.ladder)
        val after = requireNotNull(first.stageState)
        assertNoReplacement(prepare(after, next, changed, at = now.plusSeconds(60)))
        val back = prepare(after, next, durationProfile)
        assertNotEquals(next.id, back.ladder?.id)
        assertEquals(8, back.ladder?.firstStageNumber)

        val pending = reservation(durationProfile)
        val applied = prepare(before, saved, reservations = listOf(pending), start = true)
        assertNoReplacement(
            prepare(requireNotNull(applied.stageState), requireNotNull(applied.ladder), reservations = applied.reservations, start = true),
        )
    }

    @Test
    fun `첫 측정 전에는 프로필 설정만 유지하고 임시 사다리를 만들지 않는다`() {
        val result =
            rule.prepare(
                null,
                emptyList(),
                clock,
                ReplacementPreparationContext(durationProfile, null, emptyList(), emptyList(), emptyList(), false),
            )
        assertNoReplacement(result)
        assertEquals(durationProfile, result.effectiveProfile)
        assertTrue(result.reservations.isEmpty())
    }

    @Test
    fun `근거 측정이나 run이 없으면 예약 취소와 만기 변경을 일부만 반환하지 않는다`() {
        val saved = ladder()
        val pending = reservation(durationProfile)
        val axis = change(301, GoalChangeValue.AxisValue(Axis.DURATION), GoalChangeValue.AxisValue(Axis.DISTANCE))
        val goal =
            change(
                302,
                GoalChangeValue.GoalValue(requireNotNull(durationProfile.goal)),
                GoalChangeValue.GoalValue(Goal(Axis.DISTANCE, distanceMeters = 5_000.0)),
            )
        val changes = listOf(axis, goal)
        for ((measurements, failure) in listOf(
            emptyList<MeasurementResult>() to ReplacementFailure.MISSING_APPLIED_MEASUREMENT,
            listOf(measurement()) to ReplacementFailure.MISSING_BASIS_RUN,
        )) {
            val result =
                prepare(
                    state(saved),
                    saved,
                    reservations = listOf(pending),
                    changes = changes,
                    runs = emptyList(),
                    measurements = measurements,
                )
            assertEquals(failure, result.failure)
            assertEquals(durationProfile, result.effectiveProfile)
            assertEquals(changes, result.goalChanges)
            assertEquals(listOf(pending), result.reservations)
            assertNull(result.ladder)
            assertNull(result.replacement)
            assertNull(result.stageState)
            assertFalse(result.reselectionRequired)
        }
    }

    @Test
    fun `통과 도전에 페이스가 없으면 무관한 측정 페이스로 대신하지 않는다`() {
        val saved = ladder()
        val result = prepare(state(saved), saved, profile(Axis.DISTANCE, null), runs = listOf(run(saved, averagePace = null)))
        assertEquals(ReplacementFailure.MISSING_BASIS_PACE, result.failure)
        assertNull(result.ladder)
    }

    @Test
    fun `다른 사용자와 진행 중 통과 기록은 제외하고 적용 측정의 run만 쓴다`() {
        val saved = ladder()
        val foreign = run(saved).copy(userId = id(999))
        val unfinished = run(saved, id(102)).let { it.copy(tracking = it.tracking.copy(endedAt = null)) }
        val applied = measurement()
        val assessmentRun = run(saved, applied.runId, kind = RunKind.ASSESSMENT, distance = 2_400.0, averagePace = null)
        val result = prepare(state(saved), saved, profile(Axis.DISTANCE, null), runs = listOf(foreign, unfinished, assessmentRun))
        assertNull(result.failure)
        assertEquals(applied.runId, result.ladder?.basisRunId)
        assertEquals(applied.id, result.ladder?.basisMeasurementId)
        assertEquals(2_400.0, result.ladder?.firstStageGoal?.distanceMeters)
        assertEquals(PaceRange(385.0, 415.0), result.ladder?.firstPaceRange)
    }

    @Test
    fun `최신 유효 선택만 적용하고 이전 예약을 다음 출발에 다시 적용하지 않는다`() {
        val saved = ladder()
        val older = reservation(durationProfile).copy(id = id(19), measurementId = id(3), selectedAt = now.minusSeconds(200))
        val latest = reservation(durationProfile, Goal(Axis.DURATION, durationMs = 1_110_000))
        val read = prepare(state(saved), saved, reservations = listOf(latest, older))
        assertNoReplacement(read)
        assertEquals(latest.selectedFirstGoal, read.pendingReplacement?.firstGoal)
        val start = prepare(state(saved), saved, reservations = listOf(latest, older), start = true)
        assertNull(start.failure)
        assertEquals(latest.id, start.ladder?.ladderReservationId)
        assertEquals(LadderReservationStatus.CANCELLED, start.reservations.single { it.id == older.id }.status)
        assertNoReplacement(
            prepare(requireNotNull(start.stageState), requireNotNull(start.ladder), reservations = start.reservations, start = true),
        )
    }

    @Test
    fun `교체 페이스의 빠른 경계는 양수로 자르고 다른 계정의 만기 예약은 무시한다`() {
        val saved = ladder()
        val result = prepare(state(saved), saved, profile(Axis.DISTANCE, null), runs = listOf(run(saved, averagePace = 5.0)))
        assertNull(result.failure)
        assertEquals(PaceRange(1.0, 20.0), result.ladder?.firstPaceRange)
        val foreign = change(301, GoalChangeValue.WeeklyFrequency(3), GoalChangeValue.WeeklyFrequency(4)).copy(userId = id(999))
        val unchanged = prepare(state(saved), saved, changes = listOf(foreign))
        assertNoReplacement(unchanged)
        assertEquals(durationProfile, unchanged.effectiveProfile)
        assertEquals(listOf(foreign), unchanged.goalChanges)
    }

    @Test
    fun `복원할 근거가 없는 예전 스냅샷을 미설정 목표로 추정하지 않는다`() {
        val saved = ladder().copy(appliedProfileGoal = null)
        val result = prepare(state(saved), saved)
        assertEquals(ReplacementFailure.MISSING_APPLIED_PROFILE_GOAL, result.failure)
        assertNull(result.ladder)
    }

    @Test
    fun `재측정 선택의 측정 결과가 누락되면 선택을 무시하고 자동 교체하지 않는다`() {
        val saved = ladder()
        val changed = profile(Axis.DISTANCE, null)
        val pending = reservation(changed, Goal(Axis.DISTANCE, distanceMeters = 2_500.0))
        val result = prepare(state(saved), saved, changed, listOf(pending), measurements = emptyList(), start = true)
        assertEquals(ReplacementFailure.MISSING_APPLIED_MEASUREMENT, result.failure)
        assertEquals(listOf(pending), result.reservations)
        assertNull(result.ladder)
        assertNull(result.stageState)
    }

    private fun prepare(
        before: StageState,
        saved: StageLadder,
        effective: UserProfile = durationProfile,
        reservations: List<LadderReservation> = emptyList(),
        changes: List<GoalChangeReservation> = emptyList(),
        runs: List<RunRecord> = listOf(run(saved)),
        measurements: List<MeasurementResult> = listOf(measurement(), measurement(id(4), id(202), now.minusSeconds(5_000))),
        start: Boolean = false,
        at: Instant = now,
    ): ReplacementDecision {
        val context =
            ReplacementPreparationContext(
                profile = effective,
                ladder = saved,
                goalChanges = changes,
                runs = runs,
                measurements = measurements,
                applyReassessment = start,
            )
        val originalRuns = runs.map { it.copy() }
        val originalReservations = reservations.map { it.copy() }
        val originalChanges = changes.map { it.copy() }
        val result = rule.prepare(before, reservations, fixedClock(at), context)
        assertEquals(originalRuns, runs, "기존·진행 중 기록의 시작 조건과 결과를 덮어쓰지 않는다")
        assertEquals(originalReservations, reservations)
        assertEquals(originalChanges, changes)
        return result
    }

    private fun assertNoReplacement(result: ReplacementDecision) {
        assertNull(result.failure)
        assertNull(result.ladder)
        assertNull(result.replacement)
        assertNull(result.stageState)
    }

    private fun assertReplacement(
        before: StageState,
        result: ReplacementDecision,
    ) {
        val next = requireNotNull(result.ladder)
        assertNull(result.failure)
        val after = requireNotNull(result.stageState)
        val history = requireNotNull(result.replacement)
        val first = requireNotNull(calculator.stepAt(next, next.firstStageNumber))
        assertEquals(before.currentStageNumber + 1, after.currentStageNumber)
        assertEquals(next.id, after.ladderId)
        assertEquals(first.maintenanceGoal, after.maintenanceGoal)
        assertEquals(first.challengeGoal, after.challengeGoal)
        assertEquals(first.paceRange, after.targetPace)
        assertEquals(now, after.reachedAt)
        assertEquals(before.weeklyCompletedRuns, after.weeklyCompletedRuns)
        assertEquals(before.belongingWeek, after.belongingWeek)
        assertEquals(before.ladderId, history.previousLadderId)
        assertEquals(next.id, history.newLadderId)
        assertEquals(before.currentStageNumber, history.previousLastStageNumber)
        assertEquals(next.firstStageNumber, history.newStartStageNumber)
        assertEquals(next.firstStageGoal, history.newGoal)
        assertEquals(next.axis, history.newAxis)
        assertEquals(now, history.appliedAt)
        assertEquals(week, history.appliedWeek)
        assertEquals(next.profileChangeId, history.profileChangeId)
        assertEquals(next.goalChangeReservationId, history.goalChangeReservationId)
        assertTrue(next.validate() is DomainResult.Success)
        assertTrue(history.validate() is DomainResult.Success)
    }

    private fun profile(
        axis: Axis,
        goal: Goal?,
        distance: Double? = null,
    ): UserProfile = UserProfile.initial(owner).copy(axis = axis, goal = goal, targetDistanceMeters = distance, weeklyFrequency = 3)

    private fun canonical(profile: UserProfile): AppliedProfileGoal =
        AppliedProfileGoal.from(requireNotNull(profile.axis), AssessmentPlanFactory.goalOf(profile), profile.targetDistanceMeters)

    private fun ladder(original: UserProfile = durationProfile): StageLadder {
        val goal =
            when (original.axis) {
                Axis.RECORD -> Goal(Axis.RECORD, distanceMeters = original.targetDistanceMeters, targetTimeMs = 2_400_000)
                Axis.DISTANCE -> Goal(Axis.DISTANCE, distanceMeters = 1_000.0)
                else -> Goal(Axis.DURATION, durationMs = 720_000)
            }
        return calculator.create(
            LadderSource.FIRST_ASSESSMENT,
            goal.axis,
            original.targetDistanceMeters,
            goal,
            pace,
            1,
            LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = id(3)),
            fixedClock(now.minusSeconds(86_400)),
            canonical(original),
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
            saved.firstStageNumber,
            saved.firstStageGoal,
            id(3),
            2,
            week,
        )
    }

    private fun reservation(
        effective: UserProfile,
        first: Goal = Goal(Axis.DURATION, durationMs = 1_050_000),
        range: PaceRange = pace,
    ): LadderReservation =
        LadderReservation(
            id(20),
            owner,
            id(4),
            requireNotNull(effective.axis),
            AssessmentPlanFactory.goalOf(effective),
            first,
            "재측정 선택",
            range,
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

    private fun originReservation(
        saved: StageLadder,
        original: UserProfile,
    ): LadderReservation =
        reservation(original, saved.firstStageGoal).copy(
            id = requireNotNull(saved.ladderReservationId),
            measurementId = id(3),
            boundary = ReservationBoundary.INITIAL_SELECTION,
            status = LadderReservationStatus.APPLIED,
            appliedLadderId = saved.id,
            startStageNumber = 1,
            selectedAt = saved.appliedAt,
            appliedAt = saved.appliedAt,
            appliedWeek = week,
        )

    private fun change(
        number: Long,
        previous: GoalChangeValue,
        next: GoalChangeValue,
        changedAt: Instant = Instant.parse("2026-10-14T00:00:00Z"),
        changeZone: ZoneId = zone,
    ): GoalChangeReservation =
        GoalChangeReservation.create(id(number), owner, previous, next, changedAt, changeZone).also {
            assertTrue(it.validate() is DomainResult.Success, "목표 변경 예약 fixture가 유효하지 않다: $it")
        }

    private fun measurement(
        number: Id = id(3),
        run: Id = id(201),
        measured: Instant = now.minusSeconds(90_000),
        distance: Double = 2_400.0,
        comfortablePace: Double = 400.0,
    ): MeasurementResult =
        MeasurementResult(
            number,
            owner,
            run,
            MeasurementType.REASSESSMENT,
            AssessmentConfiguration.COMFORTABLE,
            960_000,
            distance,
            comfortablePace,
            MeasurementEndReason.USER,
            3,
            true,
            null,
            measured,
            Axis.DURATION,
            durationProfile.goal,
            null,
        )

    private fun run(
        saved: StageLadder,
        number: Id = id(101),
        started: Instant = now.minusSeconds(4_000),
        status: JudgementStatus = JudgementStatus.PASSED,
        kind: RunKind = RunKind.CHALLENGE,
        movingMs: Long = 1_320_000,
        distance: Double = 3_100.0,
        averagePace: Double? = 420.0,
        actual: TargetDistanceMeasurement? = null,
        current: Int = maxOf(saved.firstStageNumber, 5),
    ): RunRecord {
        val assessment = kind == RunKind.ASSESSMENT
        val challenge = kind == RunKind.CHALLENGE
        val step = requireNotNull(calculator.stepAt(saved, if (challenge) current + 1 else current))
        val ended = started.plusMillis(movingMs)
        return RunRecord(
            number,
            owner,
            kind,
            GoalSnapshot(
                if (assessment) GoalSnapshotKind.ASSESSMENT else GoalSnapshotKind.STAGE,
                if (assessment) null else step.maintenanceGoal,
                if (assessment) null else saved.id,
                if (assessment) null else step.stageNumber,
                if (assessment) AssessmentConfiguration.COMFORTABLE else null,
                if (assessment) 5_400_000 else null,
            ),
            RunMode.WATCH,
            started,
            RunStartSnapshot(
                number,
                saved.axis,
                saved.targetDistanceMeters,
                if (assessment) null else saved.id,
                if (assessment) null else current,
                if (assessment) null else current,
                if (challenge) current + 1 else null,
                if (challenge) step.maintenanceGoal else null,
                step.paceRange,
                zone,
                started.atZone(zone).toLocalDate(),
                WeekCalendar.weekOf(started, zone),
                65.0,
                WeightSource.DEFAULT,
                null,
                null,
                true,
            ),
            null,
            null,
            Tracking.empty().copy(
                endedAt = ended,
                elapsedMs = movingMs,
                movingMs = movingMs,
                distanceMeters = distance,
                averagePaceSecPerKm = averagePace,
                completed = if (assessment) null else true,
                trackingEndReason = TrackingEndReason.USER,
            ),
            Report(null, null, null, null, status == JudgementStatus.PASSED, null, actual, null, "report-1.0.0", null, null, null),
            Judgement(
                status,
                if (status ==
                    JudgementStatus.PENDING
                ) {
                    null
                } else {
                    ended
                },
                status == JudgementStatus.PASSED && challenge,
                !assessment,
            ),
            SyncState.SYNCED,
        )
    }

    private fun parseProfile(input: JsonObject): UserProfile =
        profile(
            Axis.valueOf(input.getValue("axis").jsonPrimitive.content),
            input["goal"]?.takeUnless { it == JsonNull }?.jsonObject?.let(GoldenCases::parseGoal),
            input["targetDistanceMeters"]?.jsonPrimitive?.double,
        )

    private fun parseRun(
        saved: StageLadder,
        input: JsonObject,
    ): RunRecord {
        val number = id(input["runId"]?.jsonPrimitive?.long ?: 101)
        val actual =
            input["actual"]?.jsonObject?.let {
                TargetDistanceMeasurement(
                    number,
                    it.getValue("distanceMeters").jsonPrimitive.double,
                    it.getValue("movingMs").jsonPrimitive.long,
                    now.minusSeconds(2_000),
                    now.minusSeconds(1_000),
                    "report-1.0.0",
                )
            }
        return run(
            saved,
            number = number,
            started = now.minusMillis(input.getValue("movingMs").jsonPrimitive.long).minusSeconds(1_000),
            status = input["status"]?.jsonPrimitive?.content?.let(JudgementStatus::valueOf) ?: JudgementStatus.PASSED,
            movingMs = input.getValue("movingMs").jsonPrimitive.long,
            distance = input.getValue("distanceMeters").jsonPrimitive.double,
            averagePace = input.getValue("pace").jsonPrimitive.double,
            actual = actual,
            current =
                input["currentStage"]?.jsonPrimitive?.int ?: 5,
        )
    }

    private fun fixedClock(at: Instant): Clock =
        object : Clock {
            override fun now(): Instant = at

            override fun zoneId(): ZoneId = zone
        }

    private fun id(value: Long): Id = Id(UUID(0, value))
}
