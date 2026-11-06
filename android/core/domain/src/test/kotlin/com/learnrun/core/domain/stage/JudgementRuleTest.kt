package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.FixedTimeDistanceMeasurement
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
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.port.StageRuleEngine
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** T037·T041·T116: 명시적 판정 컨텍스트로 규칙과 engine port의 결과를 함께 검사한다. stage-2.0.0 여정 판정은 journeyJudgementCases다. */
class JudgementRuleTest {
    private val goldenFile = GoldenCases.load()
    private val calculator = LadderCalculator()
    private val epoch = Instant.parse("2026-10-19T00:00:00Z")
    private val week = LocalDate.parse("2026-10-19")
    private val zone = ZoneId.of("Asia/Seoul")
    private val owner = id(1)

    @Test
    fun `여정 목표에 닿는 마지막 단계로 승급하면 도전 목표가 사라진다`() {
        // 늘리기 30분 3.97km → 5km는 19단계 여정이다. 마지막 단계 유지 목표는 여정 목표 그대로다.
        assertPromotionToJourneyEnd(extendJourney(finalDistance = 5_000.0), expectedStage = 19, expectedDistance = 5_000.0)
    }

    @Test
    fun `최종 목표가 없는 여정은 30번째 단계로 승급하면 도전 목표가 사라진다`() {
        assertPromotionToJourneyEnd(extendJourney(finalDistance = null), expectedStage = 30, expectedDistance = 6_260.0)
    }

    @Test
    fun `세계 기록 기준에 먼저 닿아 30단계 전에 끝난 여정도 마지막 단계 승급 뒤 도전 목표가 없다`() {
        val ladder = extendJourney(firstDistance = 11_000.0, finalDistance = null, pace = PaceRange(149.0, 179.0))
        assertPromotionToJourneyEnd(ladder, expectedStage = 6, expectedDistance = 11_410.0)
    }

    private fun assertPromotionToJourneyEnd(
        ladder: StageLadder,
        expectedStage: Int,
        expectedDistance: Double,
    ) {
        assertEquals(expectedStage, ladder.maxStageNumber)
        val before = state(ladder, expectedStage - 1)
        val challenge = run(ladder, buildJsonObject { put("startStage", expectedStage - 1) })
        val top = requireNotNull(calculator.stepAt(ladder, expectedStage))
        for (throughPort in listOf(false, true)) {
            val context = JudgementContext(ladder, guide(ladder), epoch.plusSeconds(7200))
            val result = apply(before, challenge, context, throughPort)
            val promoted = requireNotNull(result.stageState)
            assertEquals(JudgementStatus.PASSED, result.judgement.status)
            assertTrue(result.judgement.promotionApplied)
            assertEquals(expectedStage, promoted.currentStageNumber)
            assertEquals(1, promoted.firstStageNumber)
            assertEquals(ladder.journeyId, promoted.journeyId)
            assertEquals(ladder.kind, promoted.journeyKind)
            assertEquals(expectedDistance, promoted.maintenanceGoal.distanceMeters)
            assertEquals(ladder.journeyGoal, promoted.maintenanceGoal)
            assertEquals(top.paceRange, promoted.targetPace)
            assertNull(promoted.challengeGoal)
            assertNull(top.challengeGoal)
            assertNull(calculator.stepAt(ladder, expectedStage + 1))
            assertEquals(challenge.start.challengeGoal, promoted.maintenanceGoal)
            val replay = apply(promoted, challenge.copy(judgement = result.judgement), context, throughPort)
            assertNull(replay.stageState)
            assertNull(replay.weeklyGuide)
            assertEquals(result.judgement, replay.judgement)

            val maintenance =
                run(
                    ladder,
                    buildJsonObject {
                        put("runId", 102)
                        put("kind", "MAINTENANCE")
                        put("startStage", expectedStage)
                    },
                )
            val maintained = apply(promoted, maintenance, context.copy(guide = result.weeklyGuide), throughPort)
            assertEquals(JudgementStatus.NOT_APPLICABLE, maintained.judgement.status)
            assertEquals(true, maintained.judgement.stageRunRecognized)
            assertFalse(maintained.judgement.promotionApplied)
            assertEquals(expectedStage, (maintained.stageState ?: promoted).currentStageNumber)
            assertNull((maintained.stageState ?: promoted).challengeGoal)
        }
    }

    @Test
    fun `같은 여정이 아니면 사다리가 같아도 승급하지 않고 완료만 반영한다`() {
        val ladder = extendJourney(finalDistance = null)
        val state = state(ladder, 1)
        val run = run(ladder, buildJsonObject { put("startStage", 1) })
        val context = JudgementContext(ladder, guide(ladder), epoch.plusSeconds(7200))
        assertTrue(apply(state, run, context).judgement.promotionApplied, "기준 기록은 같은 여정이라 승급한다")

        val otherJourney = id(89)
        val mismatched =
            listOf(
                state to run.copy(start = run.start.copy(journeyId = otherJourney)),
                state to run.copy(start = run.start.copy(journeyId = null, journeyKind = null, stageRuleVersion = null)),
                state.copy(journeyId = otherJourney) to run,
                state.copy(journeyId = null, journeyKind = null) to run,
            )
        for ((current, input) in mismatched) {
            for (throughPort in listOf(false, true)) {
                val result = apply(current, input, context, throughPort)
                assertEquals(JudgementStatus.PASSED, result.judgement.status)
                assertEquals(true, result.judgement.stageRunRecognized)
                assertFalse(result.judgement.promotionApplied, "다른 여정: ${input.start.journeyId} / ${current.journeyId}")
                assertEquals(1, (result.stageState ?: current).currentStageNumber)
                assertEquals(current.challengeGoal, (result.stageState ?: current).challengeGoal)
            }
        }
    }

    @Test
    fun `여정 마지막 단계를 넘는 대상이나 현재 이하 대상으로는 승급하지 않는다`() {
        val ladder = extendJourney(finalDistance = 5_000.0)
        val state = state(ladder, 18)
        val run = run(ladder, buildJsonObject { put("startStage", 18) })
        val beyond = ladder.maxStageNumber + 1
        val inputs =
            listOf(
                run.copy(
                    start = run.start.copy(challengeStageNumber = beyond),
                    goalSnapshot = run.goalSnapshot.copy(stageNumber = beyond),
                ),
                run.copy(start = run.start.copy(challengeStageNumber = 18), goalSnapshot = run.goalSnapshot.copy(stageNumber = 18)),
            )
        for (input in inputs) {
            val result = apply(state, input, JudgementContext(ladder, guide(ladder), epoch.plusSeconds(7200)))
            assertFalse(result.judgement.promotionApplied, "대상 ${input.start.challengeStageNumber}")
            assertEquals(18, (result.stageState ?: state).currentStageNumber)
        }
    }

    @TestFactory
    fun `공유 판정 이벤트를 규칙과 engine port에 같은 순서로 적용한다`(): List<DynamicTest> {
        val cases = goldenFile.cases.filter { it.inputEvents.first() is GoldenInputEvent.JudgementState }
        assertTrue(cases.size >= 9, "T037의 판정 golden case가 빠졌다")
        return cases.flatMap { case ->
            listOf(false, true).map { throughPort ->
                DynamicTest.dynamicTest("${case.id}: ${if (throughPort) "engine" else "rule"}") {
                    replay(case, throughPort)
                }
            }
        }
    }

    @TestFactory
    fun `공유 여정 판정 이벤트를 규칙과 engine port에 같은 순서로 적용한다`(): List<DynamicTest> {
        val cases = GoldenCases.loadSection("journeyJudgementCases")
        assertTrue(cases.size >= 7, "T116의 여정 판정 golden case가 빠졌다")
        return cases.flatMap { case ->
            listOf(false, true).map { throughPort ->
                DynamicTest.dynamicTest("${case.id}: ${if (throughPort) "engine" else "rule"}") {
                    val initial = case.inputEvents.first()
                    require(initial.getValue("type").jsonPrimitive.content == "journeyJudgementState") {
                        "${case.id}: 첫 이벤트는 journeyJudgementState여야 한다"
                    }
                    val steps = case.inputEvents.drop(1)
                    require(steps.isNotEmpty() && steps.all { it.getValue("type").jsonPrimitive.content == "applyJudgement" }) {
                        "${case.id}: 초기 상태 뒤에는 applyJudgement가 필요하다"
                    }
                    require(
                        case.expected
                            .getValue("decisions")
                            .jsonArray.size == steps.size,
                    ) {
                        "${case.id}: applyJudgement 이벤트와 expected.decisions 개수가 다르다"
                    }
                    val ladder = journeyLadder(initial.getValue("journey").jsonObject)
                    assertEquals(StageRuleConfig.RULE_VERSION, ladder.ruleVersion)
                    replay(case.id, case.fr, ladder, initial, steps, case.expected, throughPort)
                }
            }
        }
    }

    private fun replay(
        case: GoldenCase,
        throughPort: Boolean,
    ) {
        val input = (case.inputEvents.first() as GoldenInputEvent.JudgementState).input
        val ladder = ladder(input)
        assertEquals(goldenFile.ruleVersion, ladder.ruleVersion)
        val steps = case.inputEvents.drop(1).map { (it as GoldenInputEvent.ApplyJudgement).input }
        replay(case.id, case.fr, ladder, input, steps, case.expected, throughPort)
    }

    private fun replay(
        caseId: String,
        fr: List<String>,
        ladder: StageLadder,
        input: JsonObject,
        steps: List<JsonObject>,
        expected: JsonObject,
        throughPort: Boolean,
    ) {
        var state = state(ladder, input.getValue("currentStage").jsonPrimitive.int)
        val recognized =
            input
                .getValue("recognizedRunIds")
                .jsonArray
                .map { id(it.jsonPrimitive.long) }
                .toSet()
        var guide = guide(ladder).copy(recognizedRunIds = recognized)
        state = state.copy(weeklyCompletedRuns = guide.completedRuns)
        val runs = mutableMapOf<Id, RunRecord>()
        val decisions =
            steps.map { step ->
                val runId = id(step.getValue("runId").jsonPrimitive.long)
                val run = runs[runId] ?: run(ladder, step)
                val savedRun = run.copy()
                val before = state
                val beforeGuide = guide
                val now = Instant.parse(step.getValue("now").jsonPrimitive.content)
                val context = JudgementContext(ladder = ladder, guide = guide, now = now)
                val result = apply(state, run, context, throughPort)
                state = result.stageState ?: state
                guide = result.weeklyGuide ?: guide
                runs[run.id] = run.copy(judgement = result.judgement)

                assertEquals(savedRun, run, "$caseId: 시작 조건·tracking·report는 불변이다")
                assertTrue(state.currentStageNumber >= before.currentStageNumber)
                assertTrue(guide.recognizedRunIds.containsAll(beforeGuide.recognizedRunIds))
                assertEquals(
                    beforeGuide,
                    guide.copy(recognizedRunIds = beforeGuide.recognizedRunIds, updatedAt = beforeGuide.updatedAt),
                    "$caseId: 빈도·배치·축·시간대와 기존 메타데이터는 고정이다",
                )
                if (state.currentStageNumber == before.currentStageNumber) {
                    assertEquals(before, state.copy(weeklyCompletedRuns = before.weeklyCompletedRuns))
                } else {
                    assertEquals(now, state.reachedAt)
                    assertEquals(run.start.challengeStageNumber, state.currentStageNumber)
                    val promoted = requireNotNull(calculator.stepAt(ladder, state.currentStageNumber))
                    assertEquals(promoted.maintenanceGoal, state.maintenanceGoal)
                    assertEquals(promoted.challengeGoal, state.challengeGoal)
                    assertEquals(promoted.paceRange, state.targetPace)
                    assertEquals(before.ladderId, state.ladderId)
                    assertEquals(before.firstStageGoal, state.firstStageGoal)
                    assertEquals(before.journeyId, state.journeyId)
                    assertEquals(before.journeyKind, state.journeyKind)
                }
                decisionJson(result, state, guide)
            }
        GoldenCases.assertExpected(
            expected,
            buildJsonObject { put("decisions", JsonArray(decisions)) },
            "$caseId (${fr.joinToString()})",
        )
    }

    @Test
    fun `진행 중인 달리기와 최종 판정은 상태 guide 시각을 다시 쓰지 않는다`() {
        val ladder = ladder()
        val state = state(ladder, 5)
        val guide = guide(ladder)
        val run = run(ladder)
        val finalJudgements =
            listOf(
                Judgement(JudgementStatus.PASSED, epoch, true, true),
                Judgement(JudgementStatus.FAILED, epoch, false, true),
                Judgement(JudgementStatus.NOT_APPLICABLE, epoch, false, true),
            )
        val inputs =
            finalJudgements.map { run.copy(judgement = it) } +
                run.copy(tracking = run.tracking.copy(endedAt = null))
        for (input in inputs) {
            val result = apply(state, input, JudgementContext(ladder, guide, epoch.plusSeconds(7200)))
            assertEquals(input.judgement, result.judgement)
            assertNull(result.stageState)
            assertNull(result.weeklyGuide)
        }
    }

    @Test
    fun `상태가 없는 복원 기록도 판정할 수 있지만 스테이지를 만들지 않는다`() {
        val ladder = ladder()
        val challenge = run(ladder)
        val result = apply(null, challenge, JudgementContext(null, null, epoch.plusSeconds(7200)))
        assertEquals(JudgementStatus.PASSED, result.judgement.status)
        assertTrue(result.judgement.stageRunRecognized == true)
        assertFalse(result.judgement.promotionApplied)
        assertNull(result.stageState)
        assertNull(result.weeklyGuide)

        val assessment =
            challenge.copy(
                kind = RunKind.ASSESSMENT,
                goalSnapshot = GoalSnapshot(GoalSnapshotKind.ASSESSMENT, null, null, null, AssessmentConfiguration.COMFORTABLE, 3_600_000),
                start =
                    challenge.start.copy(
                        ladderId = null,
                        currentStageNumber = null,
                        selectedStageNumber = null,
                        challengeStageNumber = null,
                        challengeGoal = null,
                        targetPace = null,
                    ),
                tracking = challenge.tracking.copy(completed = null),
                report = null,
            )
        val assessmentResult = apply(null, assessment, JudgementContext(null, null, epoch.plusSeconds(7200)))
        assertEquals(JudgementStatus.NOT_APPLICABLE, assessmentResult.judgement.status)
        assertEquals(false, assessmentResult.judgement.stageRunRecognized)
        assertNull(assessmentResult.stageState)
        assertNull(assessmentResult.weeklyGuide)
    }

    @Test
    fun `늦은 지난주 기록은 시작 때 고정된 guide만 갱신하고 이번주 완료 캐시는 유지한다`() {
        val ladder = ladder()
        val state = state(ladder, 5).copy(belongingWeek = week.plusWeeks(1), weeklyCompletedRuns = 2)
        val guide = guide(ladder)
        val run = run(ladder)
        val result = apply(state, run, JudgementContext(ladder, guide, epoch.plusSeconds(7L * 86_400)))
        assertEquals(setOf(run.id), requireNotNull(result.weeklyGuide).recognizedRunIds)
        assertEquals(week, requireNotNull(result.weeklyGuide).weekStart)
        assertEquals(2, requireNotNull(result.stageState).weeklyCompletedRuns)
        assertEquals(week.plusWeeks(1), requireNotNull(result.stageState).belongingWeek)

        val wrongWeek = guide.copy(weekStart = week.plusWeeks(1))
        val wrongGuideResult = apply(state, run, JudgementContext(ladder, wrongWeek, epoch.plusSeconds(7L * 86_400)))
        assertNull(wrongGuideResult.weeklyGuide, "지난주 run을 이번주 guide에 넣지 않는다")
    }

    @Test
    fun `소유자 축 사다리 목표와 대상 번호가 어긋난 입력으로 승급하지 않는다`() {
        val ladder = ladder()
        val state = state(ladder, 5)
        val run = run(ladder)
        val inconsistentRuns =
            listOf(
                run.copy(userId = id(99)),
                run.copy(start = run.start.copy(axis = Axis.DISTANCE)),
                run.copy(goalSnapshot = run.goalSnapshot.copy(ladderId = id(99))),
                run.copy(start = run.start.copy(challengeStageNumber = null)),
                run.copy(start = run.start.copy(challengeStageNumber = ladder.maxStageNumber + 1)),
                run.copy(start = run.start.copy(challengeStageNumber = 0)),
                run.copy(start = run.start.copy(challengeStageNumber = 7)),
                run.copy(start = run.start.copy(challengeGoal = Goal(Axis.DURATION, durationMs = 60_000))),
                run.copy(goalSnapshot = run.goalSnapshot.copy(goal = Goal(Axis.DURATION, durationMs = 60_000))),
            )
        for (input in inconsistentRuns) {
            val result = apply(state, input, JudgementContext(ladder, guide(ladder), epoch.plusSeconds(7200)))
            assertFalse(result.judgement.promotionApplied, "잘못된 시작 조건: ${input.start}")
            assertEquals(5, (result.stageState ?: state).currentStageNumber)
            assertEquals(state.reachedAt, (result.stageState ?: state).reachedAt)
        }
        for (invalidLadder in listOf(ladder.copy(userId = id(99)), ladder.copy(id = id(99)))) {
            val result = apply(state, run, JudgementContext(invalidLadder, guide(ladder), epoch.plusSeconds(7200)))
            assertFalse(result.judgement.promotionApplied)
            assertEquals(5, (result.stageState ?: state).currentStageNumber)
        }
        val missing = apply(state, run, JudgementContext(null, guide(ladder), epoch.plusSeconds(7200)))
        assertFalse(missing.judgement.promotionApplied, "불변 사다리 없이 cached goal로 승급하지 않는다")
        val foreignGuide = guide(ladder).copy(userId = id(99))
        assertNull(apply(state, run, JudgementContext(ladder, foreignGuide, epoch.plusSeconds(7200))).weeklyGuide)
    }

    @Test
    fun `높은 단계 도전은 대상 단계 유지 목표와 페이스로 출발했을 때만 그 단계까지 승급한다`() {
        // 2026-11-05: 대상은 현재 + 1에 묶이지 않는다. 시작 목표는 대상 단계의 유지 목표·페이스와 같아야 한다.
        val ladder =
            calculator.create(
                source = LadderSource.FIRST_ASSESSMENT,
                axis = Axis.RECORD,
                targetDistanceMeters = 5_000.0,
                firstGoal = Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = 2_160_000L),
                firstPace = PaceRange(417.0, 447.0),
                firstStageNumber = 1,
                basis = LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = id(3)),
                clock =
                    object : Clock {
                        override fun now() = epoch

                        override fun zoneId() = zone
                    },
            )
        val state = state(ladder, 5)
        val run = run(ladder, buildJsonObject { put("targetStage", 7) })
        val seventh = requireNotNull(calculator.stepAt(ladder, 7))
        assertEquals(seventh.maintenanceGoal, run.start.challengeGoal)
        assertEquals(seventh.paceRange, run.start.targetPace)

        val passed = apply(state, run, JudgementContext(ladder, guide(ladder), epoch.plusSeconds(7200)))
        assertTrue(passed.judgement.promotionApplied)
        val promoted = requireNotNull(passed.stageState)
        assertEquals(7, promoted.currentStageNumber)
        assertEquals(seventh.maintenanceGoal, promoted.maintenanceGoal)
        assertEquals(seventh.challengeGoal, promoted.challengeGoal)
        assertEquals(seventh.paceRange, promoted.targetPace)

        val sixth = requireNotNull(calculator.stepAt(ladder, 6))
        val mismatched =
            listOf(
                // 예전 규칙처럼 출발 단계의 도전 목표(6단계 유지 목표)로 7단계를 주장하는 기록
                run.copy(start = run.start.copy(challengeGoal = sixth.maintenanceGoal)),
                run.copy(goalSnapshot = run.goalSnapshot.copy(goal = sixth.maintenanceGoal)),
                run.copy(start = run.start.copy(targetPace = sixth.paceRange)),
                run.copy(goalSnapshot = run.goalSnapshot.copy(stageNumber = 6)),
                // 출발 단계 이하를 대상으로 적은 기록
                run.copy(start = run.start.copy(currentStageNumber = 7, selectedStageNumber = 7)),
            )
        for (input in mismatched) {
            val result = apply(state, input, JudgementContext(ladder, guide(ladder), epoch.plusSeconds(7200)))
            assertFalse(result.judgement.promotionApplied, "잘못된 시작 조건: ${input.start}")
            assertEquals(5, (result.stageState ?: state).currentStageNumber)
        }
    }

    @Test
    fun `컨텍스트 없는 기존 두 인자 호출은 기존 미반영 동작을 유지한다`() {
        val ladder = ladder()
        val run = run(ladder)
        val engine: StageRuleEngine = StageRuleEngineImpl()
        val result = engine.applyJudgement(state(ladder, 5), run)
        assertEquals(run.judgement, result.judgement)
        assertNull(result.stageState)
    }

    @Test
    fun `옛 시간 기록은 완료 규칙을 사용하고 누적 이동 시간만으로는 승급하지 않는다`() {
        val ladder = ladder()
        val state = state(ladder, 5)
        val context = JudgementContext(ladder, guide(ladder), epoch.plusSeconds(7200))
        val run = run(ladder)
        for (continuousGoalAchieved in listOf(true, false, null)) {
            val input =
                run.copy(tracking = run.tracking.copy(completed = null, durationGoalAchieved = continuousGoalAchieved))
            val result = apply(state, input, context)
            val completed = continuousGoalAchieved == true
            assertEquals(if (completed) JudgementStatus.PASSED else JudgementStatus.FAILED, result.judgement.status)
            assertEquals(completed, result.judgement.stageRunRecognized)
            assertEquals(completed, result.judgement.promotionApplied)
        }
    }

    @Test
    fun `이전 사다리의 더 높은 도전 대상도 새 사다리를 승급시키지 않고 완료만 반영한다`() {
        val ladder = ladder()
        val state = state(ladder, 6)
        val run = run(ladder, buildJsonObject { put("startStage", 6) })
        val old =
            run.copy(
                start = run.start.copy(ladderId = id(88)),
                goalSnapshot = run.goalSnapshot.copy(ladderId = id(88)),
            )
        val result = apply(state, old, JudgementContext(ladder, guide(ladder), epoch.plusSeconds(7200)))
        assertEquals(JudgementStatus.PASSED, result.judgement.status)
        assertEquals(true, result.judgement.stageRunRecognized)
        assertFalse(result.judgement.promotionApplied)
        assertEquals(state.copy(weeklyCompletedRuns = 1), result.stageState)
        assertEquals(setOf(old.id), result.weeklyGuide?.recognizedRunIds)
        assertEquals(run.tracking, old.tracking)
    }

    @Test
    fun `이미 인정된 유지 기록은 guide 메타데이터와 현재 도달 시각을 다시 쓰지 않는다`() {
        val ladder = ladder()
        val run = run(ladder, buildJsonObject { put("kind", "MAINTENANCE") }).copy(report = null)
        val guide = guide(ladder).copy(recognizedRunIds = setOf(run.id))
        val state = state(ladder, 5).copy(weeklyCompletedRuns = 1)
        val result = apply(state, run, JudgementContext(ladder, guide, epoch.plusSeconds(7200)))
        assertEquals(JudgementStatus.NOT_APPLICABLE, result.judgement.status)
        assertEquals(true, result.judgement.stageRunRecognized)
        assertNull(result.stageState)
        assertNull(result.weeklyGuide)
    }

    @Test
    fun `지원하지 않는 버전이나 잘못된 최고 단계로 승급하지 않는다`() {
        val ladder = ladder()
        val state = state(ladder, 5)
        val run = run(ladder)
        for (invalid in listOf(ladder.copy(ruleVersion = "unknown"), ladder.copy(maxStageNumber = 10))) {
            val result = apply(state, run, JudgementContext(invalid, guide(ladder), epoch.plusSeconds(7200)))
            assertFalse(result.judgement.promotionApplied)
            assertEquals(state.copy(weeklyCompletedRuns = 1), result.stageState)
        }
    }

    private fun apply(
        state: StageState?,
        run: RunRecord,
        context: JudgementContext,
        throughPort: Boolean = false,
    ): StageDecision =
        if (throughPort) {
            val engine: StageRuleEngine = StageRuleEngineImpl()
            engine.applyJudgement(requireNotNull(state), run, context)
        } else {
            JudgementRule().apply(state, run, context)
        }

    private fun ladder(input: JsonObject? = null): StageLadder {
        val goal = input?.get("firstGoal")?.jsonObject?.let(GoldenCases::parseGoal) ?: Goal(Axis.DURATION, durationMs = 720_000)
        val first = input?.get("firstStageNumber")?.jsonPrimitive?.int ?: 1
        val pace = input?.get("firstPace")?.jsonObject?.let(GoldenCases::parsePace) ?: PaceRange(345.0, 375.0)
        return calculator.create(
            source = if (first == 1) LadderSource.FIRST_ASSESSMENT else LadderSource.REASSESSMENT,
            axis = goal.axis,
            targetDistanceMeters = if (goal.axis == Axis.RECORD) goal.distanceMeters else null,
            firstGoal = goal,
            firstPace = pace,
            firstStageNumber = first,
            basis = LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = id(3)),
            clock =
                object : Clock {
                    override fun now() = epoch

                    override fun zoneId() = zone
                },
        )
    }

    private fun journeyLadder(journey: JsonObject): StageLadder {
        val journeyGoal = journey["journeyGoal"]?.takeUnless { it == JsonNull }?.jsonObject?.let(GoldenCases::parseGoal)
        val plan =
            calculator.create(
                JourneyLadderInput(
                    kind = JourneyKind.valueOf(journey.getValue("kind").jsonPrimitive.content),
                    axis = Axis.valueOf(journey.getValue("axis").jsonPrimitive.content),
                    fixedDurationMs = journey["fixedDurationMs"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.long,
                    targetDistanceMeters = journey["targetDistanceMeters"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.double,
                    firstStageGoal = GoldenCases.parseGoal(journey.getValue("firstStageGoal").jsonObject),
                    journeyGoal = journeyGoal,
                    firstPaceRange = GoldenCases.parsePace(journey.getValue("firstPaceRange").jsonObject),
                ),
            )
        return calculator.createJourney(
            plan = plan,
            source = LadderSource.FIRST_ASSESSMENT,
            previous = null,
            finalTarget = journeyGoal,
            intermediateGoal = false,
            basis = LadderBasis(owner, ladderReservationId = id(2), basisMeasurementId = id(3)),
            clock =
                object : Clock {
                    override fun now() = epoch

                    override fun zoneId() = zone
                },
        )
    }

    private fun extendJourney(
        firstDistance: Double = 3_970.0,
        finalDistance: Double?,
        pace: PaceRange = PaceRange(438.0, 468.0),
    ): StageLadder =
        journeyLadder(
            buildJsonObject {
                put("kind", "EXTEND")
                put("axis", "DURATION")
                put("fixedDurationMs", 1_800_000L)
                put("targetDistanceMeters", JsonNull)
                put("firstStageGoal", extendGoalJson(firstDistance))
                put("journeyGoal", finalDistance?.let(::extendGoalJson) ?: JsonNull)
                put(
                    "firstPaceRange",
                    buildJsonObject {
                        put("fastSecPerKm", pace.fastSecPerKm)
                        put("slowSecPerKm", pace.slowSecPerKm)
                    },
                )
            },
        )

    private fun extendGoalJson(distance: Double): JsonObject =
        buildJsonObject {
            put("axis", "DURATION")
            put("durationMs", 1_800_000L)
            put("distanceMeters", distance)
        }

    private fun state(
        ladder: StageLadder,
        current: Int,
    ): StageState {
        val step = requireNotNull(calculator.stepAt(ladder, current))
        return StageState(
            userId = owner,
            currentStageNumber = current,
            reachedAt = epoch,
            axis = ladder.axis,
            maintenanceGoal = step.maintenanceGoal,
            challengeGoal = step.challengeGoal,
            targetPace = step.paceRange,
            ladderId = ladder.id,
            firstStageNumber = ladder.firstStageNumber,
            firstStageGoal = ladder.firstStageGoal,
            assessmentId = id(3),
            weeklyCompletedRuns = 0,
            belongingWeek = week,
            journeyId = ladder.journeyId,
            journeyKind = ladder.kind,
        )
    }

    private fun guide(ladder: StageLadder): WeeklyRunGuide =
        WeeklyRunGuide(
            userId = owner,
            weekStart = week,
            zoneId = zone,
            weeklyFrequency = 3,
            axis = ladder.axis,
            slotKinds = WeeklyPlanner().slotKinds(3),
            recognizedRunIds = emptySet(),
            lowerStageSuggestedAt = epoch.plusSeconds(30),
            createdAt = epoch,
            revision = 7,
            updatedAt = epoch,
        )

    private fun run(
        ladder: StageLadder,
        input: JsonObject = buildJsonObject {},
    ): RunRecord {
        val runId = id(input["runId"]?.jsonPrimitive?.long ?: 101)
        val kind = input["kind"]?.jsonPrimitive?.content?.let(RunKind::valueOf) ?: RunKind.CHALLENGE
        val current = input["startStage"]?.jsonPrimitive?.int ?: 5
        val target = input["targetStage"]?.jsonPrimitive?.int ?: current + 1
        val goalStep = requireNotNull(calculator.stepAt(ladder, if (kind == RunKind.CHALLENGE) target else current))
        val goal = goalStep.maintenanceGoal
        val otherJourney = input["otherJourney"]?.jsonPrimitive?.boolean == true
        val runLadder = if (input["oldLadder"]?.jsonPrimitive?.boolean == true || otherJourney) id(88) else ladder.id
        // 여정 기록은 시작 당시 여정·종류·규칙 버전을 함께 고정한다. 다른 여정 기록은 이전 여정의 사다리·journeyId를 쓴다.
        val journeyId = if (otherJourney) id(89) else ladder.journeyId
        val start =
            RunStartSnapshot(
                runId = runId,
                axis = ladder.axis,
                targetDistanceMeters = ladder.targetDistanceMeters,
                ladderId = runLadder,
                currentStageNumber = current,
                selectedStageNumber = current,
                challengeStageNumber = if (kind == RunKind.CHALLENGE) target else null,
                challengeGoal = if (kind == RunKind.CHALLENGE) goal else null,
                targetPace = goalStep.paceRange,
                zoneId = zone,
                localDate = week,
                belongingWeek = week,
                weightKg = 65.0,
                weightSource = WeightSource.DEFAULT,
                aiConsentId = null,
                trainingConsentId = null,
                journeyId = journeyId,
                journeyKind = ladder.kind,
                stageRuleVersion = ladder.ruleVersion.takeIf { ladder.isJourney },
            )
        val movingMs = input["movingMs"]?.jsonPrimitive?.long ?: goal.durationMs ?: goal.targetTimeMs ?: 1_200_000L
        val startedAt = input["startedAt"]?.jsonPrimitive?.content?.let(Instant::parse) ?: epoch
        val endedAt = startedAt.plusMillis(movingMs)
        val continuous = input["maxContinuousDistanceMeters"]?.jsonPrimitive?.double
        return RunRecord(
            id = runId,
            userId = owner,
            kind = kind,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, goal, runLadder, goalStep.stageNumber, null, null),
            mode = RunMode.WATCH,
            startedAt = startedAt,
            start = start,
            phonePosition = null,
            checkIn = null,
            tracking =
                Tracking.empty().copy(
                    endedAt = endedAt,
                    // 키가 없으면 006이 완료로 저장한 기록이다. null이면 완료 값이 없는 기록으로 계산한다.
                    completed = input["completed"].let { if (it == JsonNull) null else it?.jsonPrimitive?.boolean ?: true },
                    movingMs = movingMs,
                    elapsedMs = movingMs,
                    durationGoalAchieved = input["durationGoalAchieved"]?.jsonPrimitive?.boolean,
                    maxContinuousDistanceMeters = continuous,
                    distanceMeters =
                        input["totalDistanceMeters"]?.jsonPrimitive?.double
                            ?: input["fixedTimeDistanceMeters"]?.jsonPrimitive?.double
                            ?: maxOf(goal.distanceMeters ?: 3_000.0, continuous ?: 0.0),
                ),
            report =
                if (input["reportPresent"]?.jsonPrimitive?.boolean == false) {
                    null
                } else {
                    report(runId, goal, ladder.kind, movingMs, endedAt, input)
                },
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }

    private fun report(
        runId: Id,
        goal: Goal,
        journeyKind: JourneyKind?,
        movingMs: Long,
        endedAt: Instant,
        input: JsonObject,
    ): Report =
        Report(
            perceivedExertion = null,
            inRangeTimeRatio = input["ratio"]?.jsonPrimitive?.double ?: 0.8,
            splitPaceVariationSecPerKm = null,
            splitPaceCv = null,
            passed = if (input["reportPassed"] == JsonNull) null else input["reportPassed"]?.jsonPrimitive?.boolean ?: true,
            calories = null,
            targetDistanceMeasurement =
                if (goal.axis == Axis.RECORD || journeyKind == JourneyKind.REDUCE) {
                    TargetDistanceMeasurement(
                        runId,
                        requireNotNull(goal.distanceMeters),
                        input["targetDistanceMovingMs"]?.jsonPrimitive?.long ?: movingMs,
                        endedAt,
                        endedAt,
                        "report-1.0.0",
                    )
                } else {
                    null
                },
            recommendation = null,
            ruleVersion = "report-1.0.0",
            improvement = null,
            gapSource = null,
            elevationProfile = null,
            fixedTimeDistanceMeasurement =
                if (journeyKind == JourneyKind.EXTEND) {
                    FixedTimeDistanceMeasurement(
                        runId,
                        requireNotNull(goal.durationMs),
                        input["fixedTimeDistanceMeters"]?.jsonPrimitive?.double ?: requireNotNull(goal.distanceMeters),
                        endedAt,
                        endedAt,
                        "report-1.0.0",
                    )
                } else {
                    null
                },
        )

    private fun decisionJson(
        decision: StageDecision,
        state: StageState,
        guide: WeeklyRunGuide,
    ): JsonObject =
        buildJsonObject {
            put("status", decision.judgement.status.name)
            put("recognized", decision.judgement.stageRunRecognized?.let(::JsonPrimitive) ?: JsonNull)
            put("promotionApplied", decision.judgement.promotionApplied)
            put("finalizedAt", decision.judgement.finalizedAt?.let { JsonPrimitive(it.toString()) } ?: JsonNull)
            put("currentStage", state.currentStageNumber)
            put("reachedAt", state.reachedAt.toString())
            put("maintenanceGoal", goalJson(state.maintenanceGoal))
            put("challengeGoal", state.challengeGoal?.let(::goalJson) ?: JsonNull)
            put(
                "paceRange",
                buildJsonObject {
                    put("fastSecPerKm", state.targetPace.fastSecPerKm)
                    put("slowSecPerKm", state.targetPace.slowSecPerKm)
                },
            )
            put("weeklyCompletedRuns", state.weeklyCompletedRuns)
            put(
                "recognizedRunIds",
                JsonArray(
                    guide.recognizedRunIds
                        .sortedBy {
                            it.value.leastSignificantBits
                        }.map { JsonPrimitive(it.value.leastSignificantBits) },
                ),
            )
            put("stateChanged", decision.stageState != null)
            put("guideChanged", decision.weeklyGuide != null)
        }

    private fun goalJson(goal: Goal): JsonObject =
        buildJsonObject {
            put("axis", goal.axis.name)
            put("durationMs", goal.durationMs?.let(::JsonPrimitive) ?: JsonNull)
            put("distanceMeters", goal.distanceMeters?.let(::JsonPrimitive) ?: JsonNull)
            put("targetTimeMs", goal.targetTimeMs?.let(::JsonPrimitive) ?: JsonNull)
        }

    private fun id(value: Long): Id = Id(UUID(0, value))
}
