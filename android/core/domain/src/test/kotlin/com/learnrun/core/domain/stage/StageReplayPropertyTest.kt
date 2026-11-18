package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.UserProfile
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
import com.learnrun.core.domain.model.stage.Journey
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.JourneyEnding
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderBasis
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageRuleCursor
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import com.learnrun.core.fixtures.fake.FixedClock
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID
import kotlin.random.Random

/**
 * T085 → T145: FR-026·SC-005. stage-2.0.0 여정(늘리기·줄이기·버티기)에서 저장할 변경분을 적용한 뒤 같은 이벤트와 최종 판정을 재생한다.
 * 이벤트 열에는 여정 마지막 단계 도달(다음 목표 대기), 프로필 목표 변경으로 바뀐 새 여정, 바뀌기 전 여정 run의 늦은 판정이 들어간다.
 */
class StageReplayPropertyTest {
    private val engine = StageRuleEngineImpl()
    private val epoch = Instant.parse("2026-10-19T00:00:00Z")
    private val zone = ZoneId.of("Asia/Seoul")

    @Test
    fun `고정 seed의 여정 이벤트 열 600개는 재현되고 중복 판정으로 진도가 늘지 않는다`() {
        val statuses = mutableSetOf<JudgementStatus>()
        val firstKinds = mutableSetOf<JourneyKind>()
        val coverage = Coverage()
        var promotions = 0
        repeat(SEQUENCES) { sequence ->
            val seed = 145_000 + sequence
            val random = Random(seed)
            val start = firstJourney(sequence, random)
            firstKinds += requireNotNull(start.ladder.kind)
            // 같은 입력·같은 규칙 버전이면 다른 계산기 인스턴스로 만들어도 사다리와 모든 단계 목표가 같다.
            assertSameStageGoals(start.ladder, firstJourney(sequence, Random(seed)).ladder, "seed=$seed")

            val generated = Replay(engine, start, coverage)
            val events = mutableListOf<Event>()

            fun append(event: Event) {
                events += event
                generated.accept(event)
            }

            val waiting = mutableListOf<Pair<Id, Report>>()
            var now = epoch
            var profile = start.profile
            var frequencyWeek = WeekCalendar.weekOf(epoch, zone)
            val count = random.nextInt(18, 37)
            val goalChangeAt = if (sequence % 4 != 3) random.nextInt(count / 3, count * 2 / 3) else -1
            repeat(count) { index ->
                now = now.plusSeconds(random.nextLong(1, 4) * 86_400)
                val week = WeekCalendar.weekOf(now, zone)
                if (week != frequencyWeek) {
                    profile = profile.copy(weeklyFrequency = random.nextInt(2, 6))
                    frequencyWeek = week
                }
                val switching = index == goalChangeAt
                if (switching) profile = changedGoal(profile, generated.ladder, random)
                val journeyBefore = generated.state.journeyId
                append(Event.Prepare(now, profile))
                if (switching) {
                    assertNotEquals(journeyBefore, generated.state.journeyId, "seed=$seed: 목표 변경 여정")
                    // 바뀌기 전 여정 run의 report가 전환 뒤에 도착한다.
                    if (waiting.isNotEmpty()) {
                        val (runId, report) = waiting.removeAt(0)
                        append(Event.ReportArrived(now, runId, report))
                    }
                } else if (waiting.isNotEmpty() && random.nextBoolean()) {
                    // report가 늦게 도착해도 출발 때 고정한 대상과 소속 주로 판정한다.
                    val (runId, report) = waiting.removeAt(random.nextInt(waiting.size))
                    append(Event.ReportArrived(now, runId, report))
                }
                val ladder = generated.ladder
                val state = generated.state
                // 다음 목표 대기면 도전 대상이 없어 도전 차례도 기록 유지로 달린다(FR-039, FR-044).
                val canChallenge = state.challengeGoal != null
                val forceDelayed = canChallenge && index == goalChangeAt - 1
                val challenge = canChallenge && (forceDelayed || (index > 0 && random.nextBoolean()))
                val completed = forceDelayed || random.nextInt(4) != 0
                val passed = completed && (forceDelayed || random.nextBoolean())
                // 도전 대상은 현재 + 1에 묶이지 않는다(2026-11-05). 여정 마지막 단계로 바로 도전하는 경우도 넣는다.
                val target =
                    when {
                        !challenge -> state.currentStageNumber
                        random.nextInt(4) == 0 -> ladder.maxStageNumber
                        else -> minOf(state.currentStageNumber + random.nextInt(1, 4), ladder.maxStageNumber)
                    }
                val run = run(ladder, state, id(sequence, index + 100L), now, challenge, target, completed, passed)
                val delayed = challenge && (forceDelayed || random.nextInt(3) == 0)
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
            // 다른 엔진·계산기 인스턴스로 재생해도 같은 규칙 버전이면 결과가 같아야 한다.
            val replay = Replay(StageRuleEngineImpl(calculator = LadderCalculator()), start, Coverage())
            val duplicated = Replay(engine, start, Coverage())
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
                assertEquals(replay.snapshot(), duplicated.snapshot(), "seed=$seed, event=$index")
            }
            // 이후 승급·주 전환·여정 전환 뒤에도 오래된 최종 판정을 다시 적용하지 않는다.
            duplicated.runs.values
                .filter { it.judgement.status != JudgementStatus.PENDING }
                .forEach {
                    duplicated.duplicate(it.id, now.plusSeconds(60))
                }
            assertEquals(expected, replay.snapshot(), "seed=$seed: 동일 재생")
            assertEquals(expected, duplicated.snapshot(), "seed=$seed: 중복 삽입")
            expected.ladders.values.forEach { assertSameStageGoals(it, it, "seed=$seed") }
            statuses += replay.runs.values.map { it.judgement.status }
            promotions += replay.runs.values.count { it.judgement.promotionApplied }
        }
        assertEquals(JudgementStatus.entries.toSet(), statuses, "통과·실패·유지·판정 대기 경로를 모두 생성해야 한다")
        assertEquals(JourneyKind.entries.toSet(), firstKinds, "늘리기·줄이기·버티기 첫 여정을 모두 생성해야 한다")
        assertEquals(JourneyKind.entries.toSet(), coverage.goalChangeKinds, "목표 변경 여정도 세 종류가 모두 나와야 한다")
        assertTrue(promotions > 0, "아무 판정도 적용하지 않는 구현은 재현성 검사를 통과할 수 없다")
        assertTrue(coverage.awaiting > 0, "여정 마지막 단계(다음 목표 대기)에 닿는 열이 있어야 한다")
        assertTrue(coverage.goalChanges > 0, "목표 변경 여정 전환이 있어야 한다")
        assertTrue(coverage.lateOldJourney > 0, "전환 뒤 이전 여정 run의 늦은 판정이 있어야 한다")
        assertTrue(coverage.lateOldJourneyPassed > 0, "통과한 이전 여정 도전도 새 여정을 승급시키지 않아야 한다")
    }

    private class Coverage {
        var awaiting = 0
        var goalChanges = 0
        var lateOldJourney = 0
        var lateOldJourneyPassed = 0
        val goalChangeKinds = mutableSetOf<JourneyKind>()
    }

    private sealed interface Event {
        val at: Instant

        /** 조회·출발 준비. [profile]의 축·고정값·최종 목표가 지금 여정과 다르면 목표 변경 여정으로 바뀐다(FR-042). */
        data class Prepare(
            override val at: Instant,
            val profile: UserProfile,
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

    /** 첫 측정 "시작" 확정으로 만든 1번째 여정과 그 입력. */
    private data class Start(
        val profile: UserProfile,
        val measurement: MeasurementResult,
        val ladder: StageLadder,
        val state: StageState,
    )

    private data class Snapshot(
        val state: StageState,
        val guides: Map<LocalDate, WeeklyRunGuide>,
        val cursor: StageRuleCursor?,
        val runs: Map<Id, RunRecord>,
        val ladders: Map<Id, StageLadder>,
        val journeys: Map<Id, Journey>,
        val ended: List<JourneyEnding>,
    )

    private inner class Replay(
        private val engine: StageRuleEngineImpl,
        private val start: Start,
        private val coverage: Coverage,
    ) {
        var state: StageState = start.state
        private val guides = mutableMapOf<LocalDate, WeeklyRunGuide>()
        private var cursor: StageRuleCursor? = null
        private val ladders = mutableMapOf(start.ladder.id to start.ladder)
        private val journeys = mutableMapOf<Id, Journey>()
        private val ended = mutableListOf<JourneyEnding>()
        val runs = mutableMapOf<Id, RunRecord>()
        private val calculator = LadderCalculator()
        private val selection = SelectionPolicy(calculator)
        private val nextJourney = NextJourneyRule(calculator)

        val ladder: StageLadder get() = ladders.getValue(state.ladderId)

        fun snapshot() = Snapshot(state, guides.toMap(), cursor, runs.toMap(), ladders.toMap(), journeys.toMap(), ended.toList())

        fun accept(event: Event) {
            when (event) {
                is Event.Prepare -> {
                    prepare(event)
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

        private fun prepare(event: Event.Prepare) {
            val week = WeekCalendar.weekOf(event.at, zone)
            val before = state
            val previous = this.ladder
            val decision =
                engine.prepare(
                    state,
                    emptyList(),
                    FixedClock(event.at, zone),
                    WeeklyPreparationContext(
                        requireNotNull(event.profile.weeklyFrequency),
                        guides[week],
                        cursor,
                        ReplacementPreparationContext(
                            profile = event.profile,
                            ladder = previous,
                            goalChanges = emptyList(),
                            runs = runs.values.toList(),
                            measurements = listOf(start.measurement),
                        ),
                    ),
                )
            assertNull(decision.replacementFailure, "여정 전환 실패: ${decision.replacementFailure}")
            state = requireNotNull(decision.stageState)
            decision.weeklyGuide?.let { guides[it.weekStart] = it }
            cursor = decision.cursor ?: cursor
            val next = decision.newLadder
            if (next == null) {
                assertNull(decision.newJourney)
                assertNull(decision.endedJourney)
                assertEquals(before.currentStageNumber, state.currentStageNumber)
                assertEquals(before.journeyId, state.journeyId)
            } else {
                // 지금 여정을 끝내고 새 여정 1단계로 시작한다. 단계 번호는 1부터 다시 쓴다(FR-034, FR-042).
                val journey = requireNotNull(decision.newJourney)
                val ending = requireNotNull(decision.endedJourney)
                assertEquals(StageRuleConfig.RULE_VERSION, next.ruleVersion)
                assertEquals(LadderSource.GOAL_CHANGE, next.source)
                assertEquals(previous.id, next.previousLadderId)
                assertEquals(requireNotNull(previous.journeyIndex) + 1, next.journeyIndex)
                assertEquals(previous.journeyId, ending.journeyId)
                assertEquals(JourneyEndReason.GOAL_CHANGE, ending.reason)
                assertEquals(next.journeyId, journey.id)
                assertEquals(1, state.currentStageNumber)
                assertEquals(next.id, state.ladderId)
                assertEquals(journey.id, state.journeyId)
                assertEquals(next.kind, state.journeyKind)
                assertEquals(requireNotNull(calculator.stepAt(next, 1)).maintenanceGoal, state.maintenanceGoal)
                check(next.id !in ladders)
                ladders[next.id] = next
                journeys[journey.id] = journey
                ended += ending
                coverage.goalChanges++
                coverage.goalChangeKinds += journey.kind
            }
            assertEquals(WeeklyPlanner().slotKinds(guides.getValue(week).weeklyFrequency), guides.getValue(week).slotKinds)
            assertAwaitingWhenLast(event.profile)
        }

        private fun judge(
            runId: Id,
            now: Instant,
        ) {
            val run = runs.getValue(runId)
            val before = state
            val ladder = this.ladder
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
            assertEquals(before.journeyId, state.journeyId)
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
            // 이전 여정 run은 늦게 판정돼도 완료만 인정하고 새 여정을 승급시키지 않는다(FR-034, FR-042).
            if (run.start.journeyId != before.journeyId && decision.judgement.status != JudgementStatus.PENDING) {
                assertFalse(decision.judgement.promotionApplied)
                assertEquals(before.copy(weeklyCompletedRuns = state.weeklyCompletedRuns), state)
                coverage.lateOldJourney++
                if (decision.judgement.status == JudgementStatus.PASSED) {
                    coverage.lateOldJourneyPassed++
                }
            }
            if (decision.judgement.promotionApplied && state.currentStageNumber == ladder.maxStageNumber) {
                coverage.awaiting++
            }
            assertAwaitingWhenLast(start.profile)
        }

        /** 여정 마지막 단계면 다음 목표 대기다. 도전 목표가 없고 도전 선택은 막히며 기록 유지는 여정 목표로 달린다(FR-039, FR-044). */
        private fun assertAwaitingWhenLast(profile: UserProfile) {
            val ladder = this.ladder
            val awaiting = nextJourney.awaiting(state, ladder)
            assertEquals(state.currentStageNumber == ladder.maxStageNumber, awaiting)
            if (!awaiting) {
                assertTrue(state.challengeGoal != null)
                return
            }
            assertNull(state.challengeGoal)
            assertEquals(ladder.journeyGoal, state.maintenanceGoal)
            val owner = profile.copy(userId = state.userId)
            val challenge = selection.resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE), owner)
            assertEquals(DomainResult.Failure(DomainError.Validation("CHALLENGE_UNAVAILABLE")), challenge)
            val maintenance = selection.resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE), owner)
            assertEquals(ladder.journeyGoal, (maintenance as DomainResult.Success).value.goal)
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

    /** 같은 규칙 버전·같은 저장 값이면 새 계산기로 다시 풀어도 모든 단계 목표·페이스가 같다. */
    private fun assertSameStageGoals(
        expected: StageLadder,
        actual: StageLadder,
        message: String,
    ) {
        assertEquals(expected, actual, message)
        assertEquals(StageRuleConfig.RULE_VERSION, actual.ruleVersion, message)
        val first = LadderCalculator()
        val second = LadderCalculator()
        (1..expected.maxStageNumber).forEach {
            assertEquals(first.stepAt(expected, it), second.stepAt(actual, it), "$message, stage=$it")
        }
        assertNull(second.stepAt(actual, actual.maxStageNumber + 1), message)
    }

    /** sequence % 3: 0 = 늘리기(시간 고정), 1 = 줄이기(거리 고정), 2 = 걷기 기준보다 느린 측정의 버티기(시간·거리 고정). */
    private fun firstJourney(
        sequence: Int,
        random: Random,
    ): Start {
        val owner = id(sequence, 0)
        val kind = JourneyKind.entries[sequence % 3]
        val axis =
            when (kind) {
                JourneyKind.EXTEND -> Axis.DURATION
                JourneyKind.REDUCE -> Axis.DISTANCE
                JourneyKind.HOLD -> if (random.nextBoolean()) Axis.DURATION else Axis.DISTANCE
            }
        val goal = if (axis == Axis.DURATION) durationGoal(random) else distanceGoal(random)
        val (distance, sustained) =
            when (kind) {
                JourneyKind.HOLD -> random.nextInt(90, 116) * 10.0 to 600_000L
                else -> random.nextInt(320, 401) * 10.0 to 1_200_000L
            }
        val measurement =
            MeasurementResult(
                id(sequence, 3),
                owner,
                id(sequence, 4),
                MeasurementType.FIRST,
                AssessmentConfiguration.COMFORTABLE,
                sustained,
                distance,
                sustained / distance,
                MeasurementEndReason.USER,
                3,
                true,
                null,
                epoch.minusSeconds(86_400),
                axis,
                null,
                null,
            )
        val profile = UserProfile.initial(owner).copy(axis = axis, goal = goal, weeklyFrequency = random.nextInt(2, 6))
        val target = requireNotNull(ProfileStageTarget.of(profile))
        val preview = DefaultJourneyRules().firstJourney(measurement, target)
        assertEquals(kind, preview.kind, "seed sequence=$sequence 첫 여정 종류")
        val ladder =
            LadderCalculator().createJourney(
                plan = preview.plan,
                source = LadderSource.FIRST_ASSESSMENT,
                previous = null,
                finalTarget = preview.finalTarget,
                intermediateGoal = preview.intermediateGoal,
                basis = LadderBasis(owner, ladderReservationId = id(sequence, 2), basisMeasurementId = measurement.id),
                clock = FixedClock(epoch, zone),
                appliedProfileGoal = AppliedProfileGoal.forJourney(target),
            )
        val first = requireNotNull(LadderCalculator().stepAt(ladder, 1))
        val state =
            StageState(
                userId = owner,
                currentStageNumber = 1,
                reachedAt = epoch,
                axis = ladder.axis,
                maintenanceGoal = first.maintenanceGoal,
                challengeGoal = first.challengeGoal,
                targetPace = first.paceRange,
                ladderId = ladder.id,
                firstStageNumber = 1,
                firstStageGoal = ladder.firstStageGoal,
                assessmentId = measurement.id,
                weeklyCompletedRuns = 0,
                belongingWeek = WeekCalendar.weekOf(epoch, zone),
                journeyId = ladder.journeyId,
                journeyKind = ladder.kind,
            )
        return Start(profile, measurement, ladder, state)
    }

    /** 시간 고정 20·30·40분, 최종 목표 거리는 없거나 고정 시간 안 거리다. */
    private fun durationGoal(random: Random): Goal {
        val minutes = listOf(20L, 30L, 40L)[random.nextInt(3)]
        val final = if (random.nextBoolean()) null else minutes * random.nextInt(18, 24) * 10.0
        return Goal(Axis.DURATION, durationMs = minutes * 60_000, distanceMeters = final)
    }

    /** 거리 고정 3·5km, 최종 목표 기록은 없거나 1km당 4분 30초~5분 30초다. */
    private fun distanceGoal(random: Random): Goal {
        val meters = listOf(3_000.0, 5_000.0)[random.nextInt(2)]
        val final = if (random.nextBoolean()) null else (meters * random.nextInt(270, 331)).toLong()
        return Goal(Axis.DISTANCE, distanceMeters = meters, targetTimeMs = final)
    }

    /** 지금 여정과 축이 다른 프로필 목표. 축이 바뀌므로 다음 준비에서 반드시 목표 변경 여정이 된다. */
    private fun changedGoal(
        profile: UserProfile,
        ladder: StageLadder,
        random: Random,
    ): UserProfile =
        if (ladder.axis == Axis.DURATION) {
            profile.copy(axis = Axis.DISTANCE, goal = distanceGoal(random))
        } else {
            profile.copy(axis = Axis.DURATION, goal = durationGoal(random))
        }

    /**
     * 여정 종류별 기록. 늘리기는 고정 시간 안 거리(`fixedTimeDistanceMeasurement`), 줄이기는 목표 거리 실측 기록,
     * 거리 버티기는 최대 연속 이동 거리, 시간 버티기는 최대 연속 이동 시간으로 완료를 남긴다. 페이스는 그 단계 범위 중심이다.
     */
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
        val kind = requireNotNull(ladder.kind)
        val step = requireNotNull(LadderCalculator().stepAt(ladder, target))
        val goal = step.maintenanceGoal
        val pace = (step.paceRange.fastSecPerKm + step.paceRange.slowSecPerKm) / 2
        val fullDistance = goal.distanceMeters ?: (requireNotNull(goal.durationMs) / pace)
        val fullTime = goal.durationMs ?: goal.targetTimeMs ?: (fullDistance * pace).toLong()
        val ratio = if (completed) 1.0 else 0.5
        val movingMs = (fullTime * ratio).toLong()
        val distance = fullDistance * ratio
        val endedAt = startedAt.plusMillis(movingMs)
        val holdDistance = kind == JourneyKind.HOLD && ladder.axis == Axis.DISTANCE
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
                    belongingWeek = WeekCalendar.weekOf(startedAt, zone),
                    weightKg = 65.0,
                    weightSource = WeightSource.DEFAULT,
                    aiConsentId = null,
                    trainingConsentId = null,
                    journeyId = ladder.journeyId,
                    journeyKind = kind,
                    stageRuleVersion = ladder.ruleVersion,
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
                    maxContinuousDistanceMeters = if (holdDistance) distance else null,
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
                        if (kind == JourneyKind.REDUCE && completed) {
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
                    fixedTimeDistanceMeasurement =
                        if (kind == JourneyKind.EXTEND && completed) {
                            FixedTimeDistanceMeasurement(
                                runId,
                                requireNotNull(goal.durationMs),
                                distance,
                                endedAt,
                                endedAt,
                                "report-1.0.0",
                            )
                        } else {
                            null
                        },
                ),
            judgement = Judgement.initial(),
            syncState = SyncState.PENDING,
        )
    }

    private fun id(
        sequence: Int,
        number: Long,
    ) = Id(UUID(sequence.toLong(), number))

    private companion object {
        // 1000개에서 줄였다. 여정 전환·다음 목표 대기 검사가 더해져 이벤트당 계산이 늘었다.
        const val SEQUENCES = 600
    }
}
