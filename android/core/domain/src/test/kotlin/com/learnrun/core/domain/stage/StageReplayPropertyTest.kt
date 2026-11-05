package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.PaceRange
import com.learnrun.core.domain.model.RunMode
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
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.random.Random

/** T085: FR-026·SC-005. 저장할 변경분을 적용한 뒤 같은 이벤트와 최종 판정을 재생한다. */
class StageReplayPropertyTest {
    private val calculator = LadderCalculator()
    private val engine = StageRuleEngineImpl()
    private val epoch = Instant.parse("2026-10-19T00:00:00Z")
    private val zone = ZoneId.of("Asia/Seoul")

    @Test
    fun `고정 seed의 유효 이벤트 열 1000개는 재현되고 중복 판정으로 진도가 늘지 않는다`() {
        val statuses = mutableSetOf<JudgementStatus>()
        var promotions = 0
        repeat(1_000) { sequence ->
            val random = Random(85_000 + sequence)
            val ladder = ladder(sequence, random)
            val first = requireNotNull(calculator.stepAt(ladder, 1))
            val initial =
                StageState(
                    userId = ladder.userId,
                    currentStageNumber = 1,
                    reachedAt = epoch,
                    axis = ladder.axis,
                    maintenanceGoal = first.maintenanceGoal,
                    challengeGoal = first.challengeGoal,
                    targetPace = first.paceRange,
                    ladderId = ladder.id,
                    firstStageNumber = 1,
                    firstStageGoal = ladder.firstStageGoal,
                    assessmentId = id(sequence, 3),
                    weeklyCompletedRuns = 0,
                    belongingWeek = WeekCalendar.weekOf(epoch, zone),
                )
            val generated = Replay(ladder, initial)
            val events = mutableListOf<Event>()

            fun append(event: Event) {
                events += event
                generated.accept(event)
            }

            val waiting = mutableListOf<Pair<Id, Report>>()
            var now = epoch
            var frequency = random.nextInt(2, 6)
            var frequencyWeek = initial.belongingWeek
            repeat(random.nextInt(16, 37)) { index ->
                now = now.plusSeconds(random.nextLong(1, 4) * 86_400)
                val week = WeekCalendar.weekOf(now, zone)
                if (week != frequencyWeek) {
                    frequency = random.nextInt(2, 6)
                    frequencyWeek = week
                }
                append(Event.Prepare(now, frequency))
                // report가 늦게 도착해도 출발 때 고정한 대상과 소속 주로 판정한다.
                if (waiting.isNotEmpty() && random.nextBoolean()) {
                    val (runId, report) = waiting.removeAt(random.nextInt(waiting.size))
                    append(Event.ReportArrived(now, runId, report))
                }
                val challenge = index > 0 && generated.state.challengeGoal != null && random.nextBoolean()
                val completed = random.nextInt(4) != 0
                val passed = completed && random.nextBoolean()
                // 2026-11-05: 도전 대상은 현재 + 1에 묶이지 않는다. 최고 단계를 넘지 않는 선에서 1~3단계 위를 고른다.
                val target =
                    if (challenge) {
                        minOf(generated.state.currentStageNumber + random.nextInt(1, 4), ladder.maxStageNumber)
                    } else {
                        generated.state.currentStageNumber
                    }
                val run = run(ladder, generated.state, id(sequence, index + 100L), now, challenge, target, completed, passed)
                val delayed = challenge && random.nextInt(3) == 0
                if (delayed) waiting += run.id to requireNotNull(run.report)
                append(Event.Finished(requireNotNull(run.endedAt).plusSeconds(1), if (delayed) run.copy(report = null) else run))
                now = requireNotNull(run.endedAt).plusSeconds(2)
            }
            // 일부 report는 끝까지 미도착으로 남겨 PENDING도 재현 대상에 둔다.
            waiting.dropLast(1).forEach { (runId, report) ->
                now = now.plusSeconds(60)
                append(Event.ReportArrived(now, runId, report))
            }

            val expected = generated.snapshot()
            val replay = Replay(ladder, initial)
            val duplicated = Replay(ladder, initial)
            events.forEachIndexed { index, event ->
                replay.accept(event)
                duplicated.accept(event)
                val runId =
                    when (event) {
                        is Event.Prepare -> null
                        is Event.Finished -> event.run.id
                        is Event.ReportArrived -> event.runId
                    }
                val savedRun = runId?.let { duplicated.runs.getValue(it) }
                if (runId != null && savedRun?.judgement?.status != JudgementStatus.PENDING) {
                    repeat(1 + index % 3) { duplicated.duplicate(runId, event.at) }
                }
                assertEquals(replay.snapshot(), duplicated.snapshot(), "seed=${85_000 + sequence}, event=$index")
            }
            // 이후 승급·주 전환 뒤에도 오래된 최종 판정을 다시 적용하지 않는다.
            duplicated.runs.values
                .filter { it.judgement.status != JudgementStatus.PENDING }
                .forEach {
                    duplicated.duplicate(it.id, now.plusSeconds(60))
                }
            assertEquals(expected, replay.snapshot(), "seed=${85_000 + sequence}: 동일 재생")
            assertEquals(expected, duplicated.snapshot(), "seed=${85_000 + sequence}: 중복 삽입")
            statuses += replay.runs.values.map { it.judgement.status }
            promotions += replay.runs.values.count { it.judgement.promotionApplied }
        }
        assertEquals(JudgementStatus.entries.toSet(), statuses, "통과·실패·유지·판정 대기 경로를 모두 생성해야 한다")
        assertTrue(promotions > 0, "아무 판정도 적용하지 않는 구현은 재현성 검사를 통과할 수 없다")
    }

    private sealed interface Event {
        val at: Instant

        data class Prepare(
            override val at: Instant,
            val frequency: Int,
        ) : Event

        data class Finished(
            override val at: Instant,
            val run: RunRecord,
        ) : Event

        data class ReportArrived(
            override val at: Instant,
            val runId: Id,
            val report: Report,
        ) : Event
    }

    private data class Snapshot(
        val state: StageState,
        val guides: Map<LocalDate, WeeklyRunGuide>,
        val cursor: StageRuleCursor?,
        val runs: Map<Id, RunRecord>,
    )

    private inner class Replay(
        val ladder: StageLadder,
        var state: StageState,
    ) {
        private val guides = mutableMapOf<LocalDate, WeeklyRunGuide>()
        private var cursor: StageRuleCursor? = null
        val runs = mutableMapOf<Id, RunRecord>()

        fun snapshot() = Snapshot(state, guides.toMap(), cursor, runs.toMap())

        fun accept(event: Event) {
            when (event) {
                is Event.Prepare -> {
                    val week = WeekCalendar.weekOf(event.at, zone)
                    val before = state
                    val decision =
                        engine.prepare(
                            state,
                            emptyList(),
                            FixedClock(event.at, zone),
                            WeeklyPreparationContext(event.frequency, guides[week], cursor),
                        )
                    state = requireNotNull(decision.stageState)
                    decision.weeklyGuide?.let { guides[it.weekStart] = it }
                    cursor = decision.cursor ?: cursor
                    assertEquals(before.currentStageNumber, state.currentStageNumber)
                    assertEquals(WeeklyPlanner().slotKinds(guides.getValue(week).weeklyFrequency), guides.getValue(week).slotKinds)
                }

                is Event.Finished -> {
                    check(event.run.id !in runs)
                    assertTrue(event.run.validate() is DomainResult.Success, "유효한 저장 기록: ${event.run.validate()}")
                    runs[event.run.id] = event.run
                    judge(event.run.id, event.at)
                }

                is Event.ReportArrived -> {
                    val saved = runs.getValue(event.runId)
                    check(saved.judgement.status == JudgementStatus.PENDING && saved.report == null)
                    runs[event.runId] = saved.copy(report = event.report)
                    judge(event.runId, event.at)
                }
            }
        }

        private fun judge(
            runId: Id,
            now: Instant,
        ) {
            val run = runs.getValue(runId)
            val before = state
            val guide = guides.getValue(run.start.belongingWeek)
            val context = JudgementContext(ladder, guide, now)
            val decision = engine.applyJudgement(state, run, context)
            assertEquals(JudgementRule().apply(state, run, context), decision)
            if (run.judgement.status != JudgementStatus.PENDING) {
                assertEquals(run.judgement, decision.judgement)
                assertNull(decision.stageState)
                assertNull(decision.weeklyGuide)
                return
            }
            state = decision.stageState ?: state
            decision.weeklyGuide?.let { guides[it.weekStart] = it }
            runs[runId] = run.copy(judgement = decision.judgement)
            assertTrue(state.currentStageNumber in before.currentStageNumber..ladder.maxStageNumber)
            assertEquals(run, runs.getValue(runId).copy(judgement = run.judgement), "시작 조건·tracking·report 보존")
            val savedGuide = guides.getValue(guide.weekStart)
            assertTrue(savedGuide.recognizedRunIds.containsAll(guide.recognizedRunIds))
            assertEquals(guide, savedGuide.copy(recognizedRunIds = guide.recognizedRunIds, updatedAt = guide.updatedAt))
            assertEquals(guides.getValue(state.belongingWeek).completedRuns, state.weeklyCompletedRuns)
            if (decision.judgement.status == JudgementStatus.PENDING) {
                assertEquals(before, state)
                assertEquals(guide, savedGuide)
            } else {
                assertEquals(run.tracking.completed, decision.judgement.stageRunRecognized)
                assertEquals(run.tracking.completed == true, runId in savedGuide.recognizedRunIds)
            }
            if (decision.judgement.promotionApplied) {
                assertEquals(run.start.challengeStageNumber, state.currentStageNumber)
                assertEquals(run.start.challengeGoal, state.maintenanceGoal)
            }
            if (run.kind == RunKind.MAINTENANCE || run.report?.passed != true) {
                assertEquals(before.currentStageNumber, state.currentStageNumber)
                assertFalse(decision.judgement.promotionApplied)
            }
        }

        fun duplicate(
            runId: Id,
            now: Instant,
        ) {
            val before = snapshot()
            judge(runId, now)
            assertEquals(before, snapshot(), "최종 판정 재전송: $runId")
        }
    }

    private fun ladder(
        sequence: Int,
        random: Random,
    ): StageLadder {
        val goal =
            when (sequence % 3) {
                0 -> Goal(Axis.DURATION, durationMs = (if (sequence % 12 == 0) 119 else random.nextLong(12, 31)) * 60_000)
                1 -> Goal(Axis.DISTANCE, distanceMeters = random.nextInt(10, 51) * 100.0)
                else -> Goal(Axis.RECORD, distanceMeters = 5_000.0, targetTimeMs = random.nextLong(32, 46) * 60_000)
            }
        return calculator.create(
            source = LadderSource.FIRST_ASSESSMENT,
            axis = goal.axis,
            targetDistanceMeters = if (goal.axis == Axis.RECORD) goal.distanceMeters else null,
            firstGoal = goal,
            firstPace =
                if (goal.axis == Axis.RECORD) {
                    val pace = requireNotNull(goal.targetTimeMs) / requireNotNull(goal.distanceMeters)
                    PaceRange(pace - 15, pace + 15)
                } else {
                    PaceRange(345.0, 375.0)
                },
            firstStageNumber = 1,
            basis = LadderBasis(id(sequence, 1), ladderReservationId = id(sequence, 2), basisMeasurementId = id(sequence, 3)),
            clock = FixedClock(epoch, zone),
        )
    }

    private fun run(
        ladder: StageLadder,
        state: StageState,
        runId: Id,
        startedAt: Instant,
        challenge: Boolean,
        target: Int,
        completed: Boolean,
        passed: Boolean,
    ): RunRecord {
        val step = requireNotNull(calculator.stepAt(ladder, target))
        val goal = step.maintenanceGoal
        val fullTime = goal.durationMs ?: goal.targetTimeMs ?: (requireNotNull(goal.distanceMeters) * 360).toLong()
        val movingMs = if (completed) fullTime else fullTime / 2
        val distance = (goal.distanceMeters ?: (fullTime / 360.0)) * if (completed) 1.0 else 0.5
        val endedAt = startedAt.plusMillis(movingMs)
        val week = WeekCalendar.weekOf(startedAt, zone)
        return RunRecord(
            id = runId,
            userId = ladder.userId,
            kind = if (challenge) RunKind.CHALLENGE else RunKind.MAINTENANCE,
            goalSnapshot = GoalSnapshot(GoalSnapshotKind.STAGE, goal, ladder.id, target, null, null),
            mode = RunMode.WATCH,
            startedAt = startedAt,
            start =
                RunStartSnapshot(
                    runId = runId,
                    axis = ladder.axis,
                    targetDistanceMeters = ladder.targetDistanceMeters,
                    ladderId = ladder.id,
                    currentStageNumber = state.currentStageNumber,
                    selectedStageNumber = state.currentStageNumber,
                    challengeStageNumber = if (challenge) target else null,
                    challengeGoal = if (challenge) goal else null,
                    targetPace = step.paceRange,
                    zoneId = zone,
                    localDate = startedAt.atZone(zone).toLocalDate(),
                    belongingWeek = week,
                    weightKg = 65.0,
                    weightSource = WeightSource.DEFAULT,
                    aiConsentId = null,
                    trainingConsentId = null,
                    autoPause = true,
                ),
            phonePosition = null,
            checkIn = null,
            tracking =
                Tracking.empty().copy(
                    endedAt = endedAt,
                    movingMs = movingMs,
                    elapsedMs = movingMs,
                    distanceMeters = distance,
                    averagePaceSecPerKm = movingMs / distance,
                    maxContinuousMovingMs = movingMs,
                    durationGoalAchieved = goal.durationMs?.let { movingMs >= it },
                    completed = completed,
                    goalCompletedAt = if (completed) endedAt else null,
                ),
            report =
                Report(
                    perceivedExertion = null,
                    inRangeTimeRatio = if (passed) 0.8 else 0.5,
                    splitPaceVariationSecPerKm = null,
                    splitPaceCv = null,
                    passed = passed,
                    calories = null,
                    targetDistanceMeasurement =
                        if (ladder.axis == Axis.RECORD && completed) {
                            TargetDistanceMeasurement(
                                runId,
                                requireNotNull(goal.distanceMeters),
                                movingMs,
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
                ),
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }

    private fun id(
        sequence: Int,
        number: Long,
    ) = Id(UUID(sequence.toLong(), number))
}
