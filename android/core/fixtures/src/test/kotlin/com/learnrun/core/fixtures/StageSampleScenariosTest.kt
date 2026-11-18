package com.learnrun.core.fixtures

import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.errorOrNull
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Goal
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.LevelGuidance
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.stage.JourneyEndReason
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.JourneyStartBasis
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.stage.DefaultJourneyRules
import com.learnrun.core.domain.stage.JudgementRule
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.ProfileStageTarget
import com.learnrun.core.domain.stage.ResultLevelKind
import com.learnrun.core.domain.stage.ResultLevelRule
import com.learnrun.core.domain.stage.SelectionPolicy
import com.learnrun.core.domain.stage.StageRuleEngineImpl
import com.learnrun.core.domain.stage.WeekCalendar
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.ReplacementPreparationContext
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageSelection
import com.learnrun.core.domain.stage.model.WeeklyPreparationContext
import com.learnrun.core.fixtures.fake.FixedClock
import com.learnrun.core.fixtures.fake.InMemoryRepositories
import com.learnrun.core.fixtures.fake.SeededIdGenerator
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

class StageSampleScenariosTest {
    private val clock = FixedClock(Instant.parse("2026-10-19T00:00:00Z"), ZoneId.of("Asia/Seoul"))
    private val owner = Id(UUID.fromString("6f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))

    private fun fresh(
        seed: Long = 42,
        userId: Id = owner,
    ): SampleBundle = SampleRunGenerator.generate(SampleScenario.STAGE_WEEK_3X_FRESH, seed, clock, userId)

    private fun sample(scenario: SampleScenario): SampleBundle = SampleRunGenerator.generate(scenario, 42, clock, owner)

    @Test
    fun `목표 변경 샘플은 30분 6단계 여정을 끝내고 거리 고정 5km 줄이기 여정 1단계 38분35초를 만들며 재조회해도 다시 만들지 않는다`() {
        val midweek = FixedClock(Instant.parse("2026-10-21T03:00:00Z"), clock.zoneId())
        val bundle = SampleRunGenerator.generate(SampleScenario.STAGE_GOAL_CHANGE_IMMEDIATE, 42, midweek, owner)
        assertTrue(bundle.validate() is DomainResult.Success, "${bundle.validate().errorOrNull()}")
        val state = requireNotNull(bundle.stageState)
        val old = bundle.stageLadders.single { it.source == LadderSource.FIRST_ASSESSMENT }
        val next = bundle.stageLadders.single { it.source == LadderSource.GOAL_CHANGE }
        val ended = bundle.journeys.single { it.endedAt != null }
        val active = bundle.journeys.single { it.endedAt == null }
        val history = bundle.ladderReplacements.single()
        val guide = bundle.weeklyRunGuides.single()
        val challenge = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val assessment = bundle.measurements.single()

        // 이전 여정: 시간 고정 30분 늘리기, 6단계 도전을 30분 4.35km로 통과했다.
        assertEquals(JourneyKind.EXTEND, old.kind)
        assertEquals(old.journeyId, ended.id)
        assertEquals(JourneyEndReason.GOAL_CHANGE, ended.endReason)
        assertEquals(midweek.now(), ended.endedAt)
        assertEquals(30L * 60_000, challenge.tracking.movingMs)
        assertEquals(4_350.0, challenge.tracking.distanceMeters)
        assertEquals(4_350.0, challenge.report?.fixedTimeDistanceMeasurement?.distanceMeters)
        assertEquals(JudgementStatus.PASSED, challenge.judgement.status)
        assertTrue(challenge.judgement.promotionApplied)
        assertEquals(6, challenge.goalSnapshot.stageNumber)
        assertEquals(old.id, challenge.start.ladderId)
        assertEquals(ended.id, challenge.start.journeyId)
        // 5km를 쉬지 않고 달린 기록이 없어야 1단계에 0.9를 적용한다.
        assertTrue(bundle.runs.all { it.tracking.distanceMeters < 5_000.0 })

        // 새 여정: 거리 고정 5km 줄이기, 1단계 38:35.
        assertEquals(Axis.DISTANCE, bundle.profile.axis)
        assertEquals(JourneyKind.REDUCE, next.kind)
        assertEquals(JourneyKind.REDUCE, active.kind)
        assertEquals(next.journeyId, active.id)
        assertEquals(JourneyStartBasis.GOAL_CHANGE, active.startBasis)
        assertEquals(challenge.id, active.startBasisId)
        assertEquals(5_000.0, next.targetDistanceMeters)
        assertEquals(Goal(Axis.DISTANCE, distanceMeters = 5_000.0, targetTimeMs = 38L * 60_000 + 35_000), next.firstStageGoal)
        assertEquals(1, state.currentStageNumber)
        assertEquals(next.id, state.ladderId)
        assertEquals(active.id, state.journeyId)
        assertEquals(next.firstStageGoal, state.maintenanceGoal)
        assertEquals(challenge.id, next.basisRunId)
        assertEquals(assessment.id, state.assessmentId)
        assertTrue(next.profileChangeId != null)
        assertNull(next.goalChangeReservationId)
        assertTrue(bundle.goalChangeReservations.isEmpty())

        assertEquals(LadderReplacementReason.GOAL_CHANGE, history.reason)
        assertEquals(old.id, history.previousLadderId)
        assertEquals(next.id, history.newLadderId)
        assertEquals(ended.id, history.previousJourneyId)
        assertEquals(active.id, history.newJourneyId)
        assertEquals(6, history.previousLastStageNumber)
        assertEquals(1, history.newStartStageNumber)
        assertEquals(challenge.id, history.referenceRunId)
        assertEquals(next.profileChangeId, history.profileChangeId)
        assertEquals(midweek.now(), history.appliedAt)
        assertEquals(guide.weekStart, history.appliedWeek)

        // 이번 주 안내의 빈도·축·완료 수는 그대로다.
        assertEquals(2, state.weeklyCompletedRuns)
        assertEquals(2, guide.completedRuns)
        assertEquals(Axis.DURATION, guide.axis)
        assertEquals(WeeklyPlanner().slotKinds(3), guide.slotKinds)

        val step = requireNotNull(LadderCalculator().stepAt(old, 6))
        val before =
            state.copy(
                axis = old.axis,
                ladderId = old.id,
                firstStageNumber = old.firstStageNumber,
                firstStageGoal = old.firstStageGoal,
                currentStageNumber = 6,
                reachedAt = requireNotNull(challenge.judgement.finalizedAt),
                maintenanceGoal = step.maintenanceGoal,
                challengeGoal = step.challengeGoal,
                targetPace = step.paceRange,
                journeyId = ended.id,
                journeyKind = ended.kind,
            )
        val context = ReplacementPreparationContext(bundle.profile, old, emptyList(), bundle.runs, bundle.measurements)
        val engine = StageRuleEngineImpl()
        val firstRead =
            engine.prepare(
                before,
                bundle.ladderReservations,
                midweek,
                WeeklyPreparationContext(3, guide, replacement = context),
            )
        assertNull(firstRead.replacementFailure)
        assertEquals(state, firstRead.stageState)
        assertEquals(next, firstRead.newLadder)
        assertEquals(active, firstRead.newJourney)
        assertEquals(history, firstRead.replacement)
        val repeated =
            engine.prepare(
                state,
                bundle.ladderReservations,
                midweek,
                WeeklyPreparationContext(3, guide, firstRead.cursor, context.copy(ladder = next)),
            )
        assertNull(repeated.replacementFailure)
        assertNull(repeated.newLadder)
        assertNull(repeated.newJourney)
        assertNull(repeated.replacement)
        assertEquals(state, repeated.stageState)
    }

    @Test
    fun `목표 변경 샘플을 저장하면 두 여정과 교체 이력과 원래 기록이 그대로 남는다`() =
        runTest {
            val bundle = sample(SampleScenario.STAGE_GOAL_CHANGE_IMMEDIATE)
            repeat(2) {
                val repos = InMemoryRepositories(owner, clock, SeededIdGenerator(7), bundle.consentVersions)
                assertTrue(
                    bundle
                        .seedInto(repos.asSampleRepositories())
                        .getOrNull()!!
                        .skipped
                        .isEmpty(),
                )
                assertEquals(bundle.stageState, repos.stage.observe().first())
                assertEquals(bundle.stageLadders, repos.stage.stageLadders.value)
                assertEquals(bundle.weeklyRunGuides, repos.stage.weeklyRunGuides.value)
                assertEquals(bundle.ladderReplacements, repos.stage.replacementHistory.value)
                assertEquals(bundle.ladderReservations, repos.stage.observeReservations().first())
                assertEquals(bundle.measurements, repos.stage.measurementResults.value)
                bundle.runs.forEach { assertEquals(it, repos.run.observe(it.id).first()) }
            }
        }

    @Test
    fun `낮은 단계 샘플은 현재 6단계와 기록의 5단계 목표를 구분하고 다음 선택은 현재 단계다`() {
        val bundle = sample(SampleScenario.STAGE_LOWER_SELECTION)
        assertTrue(bundle.validate() is DomainResult.Success, "${bundle.validate().errorOrNull()}")
        val state = requireNotNull(bundle.stageState)
        val ladder = bundle.stageLadders.single()
        val run = bundle.runs.single { it.kind == RunKind.MAINTENANCE }
        val guide = bundle.weeklyRunGuides.single { it.weekStart == run.start.belongingWeek }
        val calculator = LadderCalculator()
        val lower = requireNotNull(calculator.stepAt(ladder, 5))
        val current = requireNotNull(calculator.stepAt(ladder, 6))

        assertEquals(6, state.currentStageNumber)
        assertEquals(6, run.start.currentStageNumber)
        assertEquals(5, run.start.selectedStageNumber)
        assertEquals(5, run.goalSnapshot.stageNumber)
        assertEquals(ladder.id, run.start.ladderId)
        assertEquals(ladder.id, run.goalSnapshot.ladderId)
        assertEquals(lower.maintenanceGoal, run.goalSnapshot.goal)
        // 30분 늘리기 여정이라 고정 시간은 같고 5단계 목표 거리가 6단계보다 짧다.
        assertEquals(30L * 60_000, run.goalSnapshot.goal?.durationMs)
        assertTrue(run.goalSnapshot.goal!!.distanceMeters!! < state.maintenanceGoal.distanceMeters!!)
        assertEquals(lower.paceRange, run.start.targetPace)
        assertEquals(current.maintenanceGoal, state.maintenanceGoal)
        assertEquals(30L * 60_000, state.maintenanceGoal.durationMs)
        assertEquals(current.challengeGoal, state.challengeGoal)
        assertEquals(current.paceRange, state.targetPace)
        assertNull(run.start.challengeStageNumber)
        assertNull(run.start.challengeGoal)
        assertTrue(run.tracking.completed == true)
        assertTrue(run.tracking.durationGoalAchieved == true)
        assertTrue(run.tracking.maxContinuousMovingMs!! >= lower.maintenanceGoal.durationMs!!)
        assertEquals(JudgementStatus.NOT_APPLICABLE, run.judgement.status)
        assertTrue(run.judgement.stageRunRecognized == true)
        assertFalse(run.judgement.promotionApplied)
        assertEquals(setOf(run.id), guide.recognizedRunIds)
        assertEquals(1, guide.completedRuns)

        val initialState = state.copy(weeklyCompletedRuns = 0)
        val pending = run.copy(judgement = Judgement.initial())
        val originalStart = pending.start.copy()
        val originalGoal = pending.goalSnapshot.copy()
        val decision =
            JudgementRule().apply(
                initialState,
                pending,
                JudgementContext(ladder, guide.copy(recognizedRunIds = emptySet()), run.judgement.finalizedAt!!),
            )
        assertEquals(state, decision.stageState)
        assertEquals(guide, decision.weeklyGuide)
        assertEquals(run.judgement, decision.judgement)
        assertEquals(originalStart, pending.start)
        assertEquals(originalGoal, pending.goalSnapshot)
        assertEquals(6, initialState.currentStageNumber)

        val nextSelection = RunSelection(WeeklyPlanner().nextDefaultKind(guide.weeklyFrequency, guide.completedRuns))
        assertEquals(StageSelection.Current, nextSelection.stage)
        val next = SelectionPolicy().resolve(state, ladder, nextSelection, bundle.profile).getOrNull()!!
        assertEquals(6, next.currentStageNumber)
        assertEquals(6, next.selectedStageNumber)
        assertEquals(current.maintenanceGoal, next.goal)
        assertEquals(current.paceRange, next.paceRange)
    }

    @Test
    fun `낮은 단계 샘플은 seed와 소유자와 시계를 주입받고 시작한 주의 완료로 남는다`() {
        val scenario = SampleScenario.STAGE_LOWER_SELECTION
        val bundle = sample(scenario)
        assertEquals(bundle, sample(scenario))
        val changedSeed = SampleRunGenerator.generate(scenario, 43, clock, owner)
        assertTrue(bundle.generatedIds().intersect(changedSeed.generatedIds().toSet()).isEmpty())
        val otherOwner = Id(UUID.fromString("7f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
        val changedOwner = SampleRunGenerator.generate(scenario, 42, clock, otherOwner)
        assertTrue(bundle.generatedIds().intersect(changedOwner.generatedIds().toSet()).isEmpty())
        assertEquals(otherOwner, changedOwner.profile.userId)
        assertEquals(otherOwner, changedOwner.stageState?.userId)
        assertTrue(changedOwner.runs.all { it.userId == otherOwner })
        assertTrue(changedOwner.stageLadders.all { it.userId == otherOwner })
        assertTrue(changedOwner.weeklyRunGuides.all { it.userId == otherOwner })

        val nextWeekClock = FixedClock(clock.now().plusSeconds(7 * 86_400), clock.zoneId())
        val changedClock = SampleRunGenerator.generate(scenario, 42, nextWeekClock, owner)
        assertEquals(changedClock, SampleRunGenerator.generate(scenario, 42, nextWeekClock, owner))
        assertEquals(nextWeekClock.now(), changedClock.generatedAt)
        assertEquals(
            bundle.runs
                .single { it.kind == RunKind.MAINTENANCE }
                .startedAt
                .plusSeconds(7 * 86_400),
            changedClock.runs.single { it.kind == RunKind.MAINTENANCE }.startedAt,
        )
        assertEquals(
            bundle.weeklyRunGuides
                .single()
                .weekStart
                .plusWeeks(1),
            changedClock.weeklyRunGuides.single().weekStart,
        )
        for (changed in listOf(changedSeed, changedOwner, changedClock)) {
            assertTrue(changed.validate() is DomainResult.Success, "${changed.validate().errorOrNull()}")
            assertEquals(6, changed.stageState?.currentStageNumber)
            assertEquals(
                5,
                changed.runs
                    .single { it.kind == RunKind.MAINTENANCE }
                    .start.selectedStageNumber,
            )
        }
    }

    @Test
    fun `낮은 단계 샘플 주입은 저장된 시작 조건과 현재 단계와 완료 안내를 보존한다`() =
        runTest {
            val bundle = sample(SampleScenario.STAGE_LOWER_SELECTION)
            val repos = InMemoryRepositories(owner, clock, SeededIdGenerator(7), bundle.consentVersions)
            val result = bundle.seedInto(repos.asSampleRepositories()).getOrNull()!!
            assertTrue(result.skipped.isEmpty())
            assertEquals(bundle.stageState, repos.stage.observe().first())
            assertEquals(bundle.stageLadders, repos.stage.stageLadders.value)
            assertEquals(bundle.weeklyRunGuides, repos.stage.weeklyRunGuides.value)
            val run = bundle.runs.single { it.kind == RunKind.MAINTENANCE }
            assertEquals(run, repos.run.observe(run.id).first())
        }

    @Test
    fun `월요일 새벽과 다른 시간대에서도 완료 기록은 시작한 주에 남는다`() {
        val clocks =
            listOf(
                FixedClock(Instant.parse("2026-10-18T15:30:00Z"), ZoneId.of("Asia/Seoul")),
                FixedClock(Instant.parse("2026-03-08T18:00:00Z"), ZoneId.of("America/Los_Angeles")),
            )
        for (scenario in SampleScenario.entries.filter { it.name.startsWith("STAGE_") }) {
            for (sampleClock in clocks) {
                val bundle = SampleRunGenerator.generate(scenario, 42, sampleClock, owner)
                assertTrue(bundle.validate() is DomainResult.Success, "$scenario: ${bundle.validate().errorOrNull()}")
                bundle.runs.filter { it.judgement.stageRunRecognized == true }.forEach { run ->
                    assertTrue(run.id in bundle.weeklyRunGuides.single { it.weekStart == run.start.belongingWeek }.recognizedRunIds)
                }
                val state = requireNotNull(bundle.stageState)
                assertEquals(bundle.weeklyRunGuides.single { it.weekStart == state.belongingWeek }.completedRuns, state.weeklyCompletedRuns)
            }
        }
    }

    @Test
    fun `004 모든 샘플은 여러 seed와 소유자에서 유효하고 저장된 사다리와 안내가 일치한다`() {
        val scenarios = SampleScenario.entries.filter { it.name.startsWith("STAGE_") }
        val otherOwner = Id(UUID.fromString("7f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
        val seen = mutableSetOf<Id>()
        for (scenario in scenarios) {
            for (seed in listOf(0L, 42L, 43L)) {
                for (userId in listOf(owner, otherOwner)) {
                    val bundle = SampleRunGenerator.generate(scenario, seed, clock, userId)
                    assertEquals(bundle, SampleRunGenerator.generate(scenario, seed, clock, userId))
                    val validation = bundle.validate()
                    assertTrue(validation is DomainResult.Success, "$scenario/$seed/$userId: ${validation.errorOrNull()}")
                    assertTrue(bundle.generatedIds().all { seen.add(it) }, "$scenario/$seed/$userId")
                    val state = requireNotNull(bundle.stageState)
                    val calculator = LadderCalculator()
                    val ladder = bundle.stageLadders.single { it.id == state.ladderId }
                    val current = requireNotNull(calculator.stepAt(ladder, state.currentStageNumber))
                    assertEquals(current.maintenanceGoal, state.maintenanceGoal)
                    assertEquals(current.challengeGoal, state.challengeGoal)
                    assertEquals(current.paceRange, state.targetPace)
                    assertEquals(
                        bundle.weeklyRunGuides.single { it.weekStart == state.belongingWeek }.completedRuns,
                        state.weeklyCompletedRuns,
                    )
                    bundle.stageLadders.forEach { saved ->
                        if (saved.source == LadderSource.GOAL_CHANGE || saved.source == LadderSource.NEXT_JOURNEY) {
                            val history = bundle.ladderReplacements.single { it.newLadderId == saved.id }
                            assertEquals(saved.profileChangeId, history.profileChangeId)
                            assertTrue(bundle.runs.any { it.id == saved.basisRunId && it.judgement.status == JudgementStatus.PASSED })
                        } else {
                            val reservation = bundle.ladderReservations.single { it.id == saved.ladderReservationId }
                            assertEquals(saved.id, reservation.appliedLadderId)
                            assertEquals(saved.firstStageGoal, reservation.selectedFirstGoal)
                            assertEquals(saved.firstPaceRange, reservation.recommendedPace)
                        }
                    }
                    bundle.runs.filter { it.kind.isStageRun }.forEach { run ->
                        val saved = bundle.stageLadders.single { it.id == run.start.ladderId }
                        val target = requireNotNull(calculator.stepAt(saved, requireNotNull(run.goalSnapshot.stageNumber)))
                        assertEquals(saved.id, run.goalSnapshot.ladderId)
                        assertEquals(target.maintenanceGoal, run.goalSnapshot.goal)
                        assertEquals(target.paceRange, run.start.targetPace)
                        if (run.kind == RunKind.CHALLENGE) {
                            assertEquals(run.start.currentStageNumber!! + 1, run.start.challengeStageNumber)
                            assertEquals(run.start.challengeStageNumber, run.goalSnapshot.stageNumber)
                            assertEquals(target.maintenanceGoal, run.start.challengeGoal)
                        }
                        assertFalse(run.startedAt.isAfter(clock.now()))
                        assertFalse(requireNotNull(run.endedAt).isAfter(clock.now()))
                        assertFalse(run.judgement.finalizedAt?.isAfter(clock.now()) == true)
                        if (run.judgement.status == JudgementStatus.PASSED) {
                            assertTrue(run.report?.passed == true)
                            assertTrue(run.tracking.completed == true)
                            assertTrue(run.judgement.stageRunRecognized == true)
                            if (run.start.axis == Axis.DURATION) {
                                assertTrue(run.tracking.durationGoalAchieved == true)
                                assertTrue(run.tracking.maxContinuousMovingMs!! >= target.maintenanceGoal.durationMs!!)
                            }
                        }
                    }
                    bundle.weeklyRunGuides.forEach { guide ->
                        assertEquals(
                            bundle.runs
                                .filter { it.judgement.stageRunRecognized == true && it.start.belongingWeek == guide.weekStart }
                                .map { it.id }
                                .toSet(),
                            guide.recognizedRunIds,
                        )
                        assertEquals(WeeklyPlanner().slotKinds(guide.weeklyFrequency), guide.slotKinds)
                    }
                }
            }
        }
    }

    @Test
    fun `두 번째 도전 통과는 6단계와 2대3 안내를 남기고 다음 도전은 7단계다`() {
        val bundle = sample(SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS)
        val state = requireNotNull(bundle.stageState)
        val ladder = bundle.stageLadders.single()
        val guide = bundle.weeklyRunGuides.single()
        val challenge = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val maintenance = bundle.runs.single { it.kind == RunKind.MAINTENANCE }
        assertEquals(6, state.currentStageNumber)
        assertEquals(2, guide.completedRuns)
        assertEquals(3, guide.weeklyFrequency)
        assertEquals(RunSlotKind.CHALLENGE, WeeklyPlanner().nextDefaultKind(guide.weeklyFrequency, guide.completedRuns))
        assertEquals(JudgementStatus.NOT_APPLICABLE, maintenance.judgement.status)
        assertEquals(JudgementStatus.PASSED, challenge.judgement.status)
        assertTrue(challenge.judgement.promotionApplied)
        assertTrue(challenge.report?.passed == true)
        assertTrue(challenge.tracking.durationGoalAchieved == true)
        assertTrue(challenge.tracking.maxContinuousMovingMs!! >= challenge.goalSnapshot.goal!!.durationMs!!)
        assertEquals(LadderCalculator().stepAt(ladder, 6)!!.maintenanceGoal, challenge.start.challengeGoal)
        assertEquals(30L * 60_000, challenge.start.challengeGoal?.durationMs)
        val selection = SelectionPolicy().resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE), bundle.profile).getOrNull()!!
        assertEquals(7, selection.challengeStageNumber)
        assertEquals(LadderCalculator().stepAt(ladder, 7)!!.maintenanceGoal, selection.goal)
        assertEquals(
            state.maintenanceGoal,
            SelectionPolicy().resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE), bundle.profile).getOrNull()!!.goal,
        )

        val before = LadderCalculator().stepAt(ladder, 5)!!
        val replay =
            JudgementRule().apply(
                state.copy(
                    currentStageNumber = 5,
                    maintenanceGoal = before.maintenanceGoal,
                    challengeGoal = before.challengeGoal,
                    targetPace = before.paceRange,
                    weeklyCompletedRuns = 1,
                ),
                challenge.copy(judgement = Judgement.initial()),
                JudgementContext(ladder, guide.copy(recognizedRunIds = setOf(maintenance.id)), challenge.judgement.finalizedAt!!),
            )
        assertEquals(state, replay.stageState)
        assertEquals(guide, replay.weeklyGuide)
        assertEquals(challenge.judgement, replay.judgement)
    }

    @Test
    fun `단계 샘플은 seed와 소유자가 달라도 시나리오의 통과 실패 판정 대기를 보존한다`() {
        // 페이스 난수로 30분 거리가 4,330m 대신 4,312.2m가 되어 실패했던 계정을 포함한다.
        val owners = listOf(Id(UUID.fromString("d2db29f3-4e3f-4c70-ac31-dd15b28f4343")), owner)
        for (scenario in SampleScenario.entries.filter { it.name.startsWith("STAGE_") }) {
            val expectedChallenge =
                when (scenario) {
                    SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS,
                    SampleScenario.STAGE_RESULT_LEVEL_HIGHER,
                    SampleScenario.STAGE_JOURNEY_COMPLETE,
                    SampleScenario.STAGE_NEXT_JOURNEY,
                    SampleScenario.STAGE_NEXT_GOAL_LONG_BREAK,
                    SampleScenario.STAGE_GOAL_CHANGE_IMMEDIATE,
                    -> JudgementStatus.PASSED to true

                    SampleScenario.STAGE_LATE_OLD_JOURNEY_PASS,
                    SampleScenario.STAGE_STREAK_LADDER_REPLACED,
                    -> JudgementStatus.PASSED to false

                    SampleScenario.STAGE_EXTEND_COMPLETE_NOT_PASSED,
                    SampleScenario.STAGE_STREAK_5TH_WEEK_DONE,
                    -> JudgementStatus.FAILED to false

                    SampleScenario.STAGE_REDUCE_PENDING -> JudgementStatus.PENDING to false

                    else -> null
                }
            for (userId in owners) {
                for (seed in listOf(42L, 0L, 43L)) {
                    val bundle = SampleRunGenerator.generate(scenario, seed, clock, userId)
                    val context = "$scenario/$seed/$userId"
                    val runs = bundle.runs.filter { it.kind.isStageRun }
                    assertTrue(bundle.validate() is DomainResult.Success, context)
                    assertEquals(if (expectedChallenge == null) 0 else 1, runs.count { it.kind == RunKind.CHALLENGE }, context)
                    for (run in runs) {
                        val (status, promotion) =
                            if (run.kind == RunKind.MAINTENANCE) {
                                JudgementStatus.NOT_APPLICABLE to false
                            } else {
                                requireNotNull(expectedChallenge)
                            }
                        val completed = !(scenario == SampleScenario.STAGE_NEXT_GOAL_LONG_BREAK && run.kind == RunKind.MAINTENANCE)
                        val passed =
                            when {
                                status == JudgementStatus.PENDING -> null
                                status == JudgementStatus.FAILED || !completed -> false
                                else -> true
                            }
                        assertEquals(completed, run.tracking.completed, context)
                        assertEquals(status, run.judgement.status, context)
                        assertEquals(promotion, run.judgement.promotionApplied, context)
                        assertEquals(if (status == JudgementStatus.PENDING) null else completed, run.judgement.stageRunRecognized, context)
                        assertEquals(passed, run.report?.passed, context)
                        if (status == JudgementStatus.PENDING) assertNull(run.report, context)
                        if (passed == true && run.start.journeyKind == JourneyKind.EXTEND) {
                            val goal = requireNotNull(run.goalSnapshot.goal)
                            val measurement = requireNotNull(run.report?.fixedTimeDistanceMeasurement)
                            assertTrue(measurement.distanceMeters >= requireNotNull(goal.distanceMeters), context)
                        }
                    }
                    if (scenario == SampleScenario.STAGE_SECOND_RUN_CHALLENGE_PASS) {
                        assertEquals(6, bundle.stageState?.currentStageNumber, context)
                        assertEquals(2, bundle.weeklyRunGuides.single().completedRuns, context)
                    }
                }
            }
        }
    }

    @Test
    fun `줄이기 도전 판정 중 샘플은 종료와 완료만 있고 다음 선택을 막지 않는다`() {
        val bundle = sample(SampleScenario.STAGE_REDUCE_PENDING)
        val state = requireNotNull(bundle.stageState)
        val ladder = bundle.stageLadders.single()
        val run = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        assertEquals(Axis.DISTANCE, run.start.axis)
        assertEquals(JourneyKind.REDUCE, run.start.journeyKind)
        assertFalse(run.inProgress)
        assertTrue(run.tracking.completed == true)
        assertTrue(run.tracking.distanceMeters >= run.goalSnapshot.goal!!.distanceMeters!!)
        assertNull(run.report)
        assertEquals(Judgement.initial(), run.judgement)
        assertTrue(run.supplementedGroups.isEmpty())
        assertEquals(5, state.currentStageNumber)
        assertEquals(0, bundle.weeklyRunGuides.single().completedRuns)
        assertNull(JudgementRule().apply(state, run, JudgementContext(ladder, bundle.weeklyRunGuides.single(), clock.now())).stageState)
        for (kind in listOf(RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE)) {
            assertTrue(SelectionPolicy().resolve(state, ladder, RunSelection(kind), bundle.profile) is DomainResult.Success)
        }
    }

    @Test
    fun `재측정 새 여정 뒤 도착한 이전 여정의 통과는 완료로 세고 새 여정에 승급을 적용하지 않는다`() {
        val bundle = sample(SampleScenario.STAGE_LATE_OLD_JOURNEY_PASS)
        assertTrue(bundle.validate() is DomainResult.Success, "${bundle.validate().errorOrNull()}")
        val state = requireNotNull(bundle.stageState)
        val history = bundle.ladderReplacements.single()
        val ended = bundle.journeys.single { it.endedAt != null }
        val active = bundle.journeys.single { it.endedAt == null }
        val run = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val guide = bundle.weeklyRunGuides.single { it.weekStart == run.start.belongingWeek }
        val reassessment = bundle.measurements.single { it.type == MeasurementType.REASSESSMENT }
        assertEquals(LadderReplacementReason.REASSESSMENT, history.reason)
        assertEquals(JourneyEndReason.REASSESSMENT, ended.endReason)
        assertEquals(history.appliedAt, ended.endedAt)
        assertEquals(JourneyStartBasis.MEASUREMENT, active.startBasis)
        assertEquals(reassessment.id, active.startBasisId)
        assertEquals(reassessment.id, state.assessmentId)
        assertEquals(ended.id, history.previousJourneyId)
        assertEquals(active.id, history.newJourneyId)
        assertEquals(history.previousLadderId, run.start.ladderId)
        assertEquals(ended.id, run.start.journeyId)
        assertEquals(history.newLadderId, state.ladderId)
        assertEquals(active.id, state.journeyId)
        assertEquals(1, state.currentStageNumber)
        val replacement = bundle.stageLadders.single { it.id == history.newLadderId }
        assertEquals(LadderSource.REASSESSMENT, replacement.source)
        val reservation = bundle.ladderReservations.single { it.appliedLadderId == replacement.id }
        assertEquals(LadderReservationStatus.APPLIED, reservation.status)
        assertEquals(reassessment.id, reservation.measurementId)
        assertEquals(replacement.firstStageGoal, reservation.selectedFirstGoal)
        assertEquals(replacement.firstPaceRange, reservation.recommendedPace)
        assertEquals(replacement.appliedAt, history.appliedAt)
        assertEquals(history.appliedAt, bundle.runs.single { it.kind == RunKind.MAINTENANCE }.startedAt)
        assertTrue(run.judgement.finalizedAt!!.isAfter(history.appliedAt))
        assertTrue(run.startedAt.isBefore(history.appliedAt))
        assertEquals(JudgementStatus.PASSED, run.judgement.status)
        assertFalse(run.judgement.promotionApplied)
        assertTrue(run.judgement.stageRunRecognized == true)
        assertTrue(run.tracking.completed == true)
        assertTrue(run.id in guide.recognizedRunIds)
        val replay =
            JudgementRule().apply(
                state.copy(weeklyCompletedRuns = state.weeklyCompletedRuns - 1),
                run.copy(judgement = Judgement.initial()),
                JudgementContext(
                    bundle.stageLadders.single { it.id == state.ladderId },
                    guide.copy(recognizedRunIds = guide.recognizedRunIds - run.id),
                    run.judgement.finalizedAt!!,
                ),
            )
        assertEquals(state, replay.stageState)
        assertEquals(run.judgement, replay.judgement)
        assertEquals(guide, replay.weeklyGuide)
    }

    @Test
    fun `늘리기 도전 30분을 채웠지만 고정 시간 안 거리가 모자라면 완료로 세고 실패로 판정한다`() {
        val bundle = sample(SampleScenario.STAGE_EXTEND_COMPLETE_NOT_PASSED)
        val state = requireNotNull(bundle.stageState)
        val ladder = bundle.stageLadders.single()
        val run = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val guide = bundle.weeklyRunGuides.single()
        assertEquals(JourneyKind.EXTEND, ladder.kind)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 3_970.0), ladder.firstStageGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 4_090.0), run.goalSnapshot.goal)
        assertEquals(2, run.start.challengeStageNumber)
        assertTrue(run.tracking.completed == true)
        assertTrue(run.tracking.maxContinuousMovingMs!! >= 1_800_000)
        assertEquals(4_050.0, run.report?.fixedTimeDistanceMeasurement?.distanceMeters)
        assertEquals(0.75, run.report?.inRangeTimeRatio)
        assertFalse(run.report?.passed == true)
        assertEquals(JudgementStatus.FAILED, run.judgement.status)
        assertTrue(run.judgement.stageRunRecognized == true)
        assertFalse(run.judgement.promotionApplied)
        assertEquals(LevelGuidance(LevelGuidanceKind.TRY_AGAIN, null), run.report?.recommendation?.levelGuidance)
        assertEquals(1, state.currentStageNumber)
        assertEquals(1, state.weeklyCompletedRuns)
        assertEquals(setOf(run.id), guide.recognizedRunIds)
    }

    @Test
    fun `늘리기 도전을 4점25킬로미터로 통과하면 2단계가 되고 3단계 수준 안내를 남긴다`() {
        val bundle = sample(SampleScenario.STAGE_RESULT_LEVEL_HIGHER)
        val state = requireNotNull(bundle.stageState)
        val ladder = bundle.stageLadders.single()
        val run = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val calculator = LadderCalculator()
        assertEquals(4_090.0, calculator.stepAt(ladder, 2)!!.maintenanceGoal.distanceMeters)
        assertEquals(4_220.0, calculator.stepAt(ladder, 3)!!.maintenanceGoal.distanceMeters)
        assertEquals(4_250.0, run.report?.fixedTimeDistanceMeasurement?.distanceMeters)
        assertEquals(JudgementStatus.PASSED, run.judgement.status)
        assertTrue(run.judgement.promotionApplied)
        assertEquals(2, state.currentStageNumber)
        assertEquals(calculator.stepAt(ladder, 2)!!.maintenanceGoal, state.maintenanceGoal)
        assertEquals(LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 3), run.report?.recommendation?.levelGuidance)
        assertEquals(
            ResultLevelKind.CAN_CLEAR_HIGHER,
            ResultLevelRule().evaluate(ladder, state, run, paceCriteriaMet = true).kind,
        )
    }

    @Test
    fun `여정 마지막 단계를 통과하면 도전 목표가 없고 도전 차례는 기록 유지로 시작한다`() {
        val bundle = sample(SampleScenario.STAGE_JOURNEY_COMPLETE)
        val state = requireNotNull(bundle.stageState)
        val ladder = bundle.stageLadders.single()
        val journey = bundle.journeys.single()
        val challenge = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val guide = bundle.weeklyRunGuides.single()
        val calculator = LadderCalculator()
        assertEquals(ladder.maxStageNumber, journey.stageCount)
        assertEquals(ladder.maxStageNumber, state.currentStageNumber)
        assertEquals(ladder.maxStageNumber - 1, challenge.start.currentStageNumber)
        assertEquals(JudgementStatus.PASSED, challenge.judgement.status)
        assertTrue(challenge.judgement.promotionApplied)
        assertNull(journey.endedAt)
        assertNull(state.challengeGoal)
        assertNull(calculator.stepAt(ladder, state.currentStageNumber + 1))
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_000.0), state.maintenanceGoal)
        assertEquals(2, guide.completedRuns)
        assertEquals(RunSlotKind.CHALLENGE, WeeklyPlanner().nextDefaultKind(guide.weeklyFrequency, guide.completedRuns))
        assertEquals(
            DomainError.Validation("CHALLENGE_UNAVAILABLE"),
            SelectionPolicy().resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE), bundle.profile).errorOrNull(),
        )
        assertTrue(
            SelectionPolicy().resolve(state, ladder, RunSelection(RunSlotKind.MAINTENANCE), bundle.profile) is DomainResult.Success,
        )
    }

    @Test
    fun `다음 여정 샘플은 30분 여정 마지막 단계를 5점08킬로미터로 깨고 최종 6km 2번째 여정 1단계를 5점08킬로미터로 시작한다`() {
        val bundle = sample(SampleScenario.STAGE_NEXT_JOURNEY)
        assertTrue(bundle.validate() is DomainResult.Success, "${bundle.validate().errorOrNull()}")
        val state = requireNotNull(bundle.stageState)
        val first = bundle.stageLadders.single { it.source == LadderSource.FIRST_ASSESSMENT }
        val second = bundle.stageLadders.single { it.source == LadderSource.NEXT_JOURNEY }
        val ended = bundle.journeys.single { it.endedAt != null }
        val active = bundle.journeys.single { it.endedAt == null }
        val history = bundle.ladderReplacements.single()
        val cleared = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        assertEquals(first.maxStageNumber, cleared.goalSnapshot.stageNumber)
        assertEquals(5_000.0, cleared.goalSnapshot.goal?.distanceMeters)
        assertEquals(5_080.0, cleared.report?.fixedTimeDistanceMeasurement?.distanceMeters)
        assertEquals(JudgementStatus.PASSED, cleared.judgement.status)
        assertEquals(ended.id, cleared.start.journeyId)
        assertEquals(JourneyEndReason.NEXT_JOURNEY, ended.endReason)
        assertEquals(first.journeyId, ended.id)
        assertEquals(second.journeyId, active.id)
        assertEquals(JourneyStartBasis.PREVIOUS_JOURNEY, active.startBasis)
        assertEquals(ended.id, active.startBasisId)
        assertEquals(2, second.journeyIndex)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 5_080.0), second.firstStageGoal)
        assertEquals(6_000.0, second.finalTargetDistanceMeters)
        assertEquals(1, state.currentStageNumber)
        assertEquals(second.id, state.ladderId)
        assertEquals(active.id, state.journeyId)
        assertEquals(LadderReplacementReason.NEXT_JOURNEY, history.reason)
        assertEquals(first.maxStageNumber, history.previousLastStageNumber)
        assertEquals(1, history.newStartStageNumber)
        assertEquals(cleared.id, history.referenceRunId)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 6_000.0), bundle.profile.goal)
    }

    @Test
    fun `긴 휴식 샘플은 다음 목표 대기이고 중단한 러닝을 빼면 마지막 완료 러닝이 14일을 넘는다`() {
        val bundle = sample(SampleScenario.STAGE_NEXT_GOAL_LONG_BREAK)
        assertTrue(bundle.validate() is DomainResult.Success, "${bundle.validate().errorOrNull()}")
        val state = requireNotNull(bundle.stageState)
        val ladder = bundle.stageLadders.single()
        val cleared = bundle.runs.single { it.kind == RunKind.CHALLENGE }
        val stopped = bundle.runs.single { it.kind == RunKind.MAINTENANCE }
        assertEquals(ladder.maxStageNumber, state.currentStageNumber)
        assertNull(state.challengeGoal)
        assertTrue(cleared.judgement.promotionApplied)
        assertTrue(stopped.startedAt.isAfter(cleared.endedAt))
        assertFalse(stopped.tracking.completed == true)
        assertFalse(stopped.judgement.stageRunRecognized == true)
        val lastCompleted =
            bundle.runs
                .filter { run ->
                    if (run.kind == RunKind.ASSESSMENT) {
                        bundle.measurements.any { it.runId == run.id && it.valid }
                    } else {
                        run.tracking.completed == true
                    }
                }.maxOf { requireNotNull(it.endedAt) }
        assertEquals(cleared.endedAt, lastCompleted)
        assertTrue(Duration.between(lastCompleted, clock.now()) > Duration.ofDays(14))
        assertTrue(Duration.between(requireNotNull(stopped.endedAt), clock.now()) < Duration.ofDays(14))
        assertEquals(
            DomainError.Validation("CHALLENGE_UNAVAILABLE"),
            SelectionPolicy().resolve(state, ladder, RunSelection(RunSlotKind.CHALLENGE), bundle.profile).errorOrNull(),
        )
    }

    @Test
    fun `중간 목표 샘플은 쉬지 않고 3분 측정의 버티기 1단계 2분42초와 가장 큰 중간 목표를 담는다`() {
        val bundle = sample(SampleScenario.STAGE_FIRST_JOURNEY_INTERMEDIATE)
        assertTrue(bundle.validate() is DomainResult.Success, "${bundle.validate().errorOrNull()}")
        val ladder = bundle.stageLadders.single()
        val journey = bundle.journeys.single()
        val measurement = bundle.measurements.single()
        // 004 T169: 처음 달려요 최장 연속 구간 입력 없이 쉬지 않고 달린 3분(걷기 기준보다 느림)으로 만든다.
        assertEquals(300.0 to 180_000L, measurement.distanceMeters to measurement.sustainedMs)
        val preview = DefaultJourneyRules().firstJourney(measurement, requireNotNull(ProfileStageTarget.of(bundle.profile)))
        assertEquals(JourneyKind.HOLD, ladder.kind)
        assertEquals(Goal(Axis.DURATION, durationMs = 162_000), ladder.firstStageGoal)
        assertTrue(preview.intermediateOptions.isNotEmpty())
        assertEquals(preview.intermediateOptions.maxBy { it.durationMs!! }, preview.defaultIntermediate)
        assertEquals(preview.defaultIntermediate, ladder.journeyGoal)
        assertTrue(ladder.journeyGoal!!.durationMs!! < 30L * 60_000)
        // 001 Journey의 버티기 finalGoal은 고정값이고 중간 목표는 사다리에만 있다.
        assertEquals(Goal(Axis.DURATION, durationMs = 30L * 60_000), journey.finalGoal)
    }

    @Test
    fun `첫 여정 샘플은 늘리기 줄이기 버티기 1단계와 여정 목표를 spec 예시대로 담는다`() {
        val extend = sample(SampleScenario.STAGE_FIRST_JOURNEY_EXTEND)
        val reduce = sample(SampleScenario.STAGE_FIRST_JOURNEY_REDUCE)
        val hold = sample(SampleScenario.STAGE_FIRST_JOURNEY_HOLD)
        val calculator = LadderCalculator()
        for (bundle in listOf(extend, reduce, hold)) {
            assertTrue(bundle.validate() is DomainResult.Success, "${bundle.validate().errorOrNull()}")
            val state = requireNotNull(bundle.stageState)
            val ladder = bundle.stageLadders.single()
            val journey = bundle.journeys.single()
            assertEquals("stage-2.0.0", ladder.ruleVersion)
            assertEquals(1, ladder.journeyIndex)
            assertEquals(1, state.currentStageNumber)
            assertEquals(journey.id, ladder.journeyId)
            assertEquals(journey.id, state.journeyId)
            assertEquals(ladder.id, journey.ladderId)
            assertEquals(ladder.maxStageNumber, journey.stageCount)
            assertEquals(calculator.stepAt(ladder, 1)!!.challengeGoal, state.challengeGoal)
        }

        // research §13·stage-interfaces §8: 칸 규칙으로 풀면 19단계다.
        val extendLadder = extend.stageLadders.single()
        assertEquals(JourneyKind.EXTEND, extendLadder.kind)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000, distanceMeters = 3_970.0), extendLadder.firstStageGoal)
        assertEquals(19, extendLadder.maxStageNumber)

        val reduceLadder = reduce.stageLadders.single()
        assertEquals(JourneyKind.REDUCE, reduceLadder.kind)
        assertEquals(75L * 60_000 + 59_000, reduceLadder.firstStageGoal.targetTimeMs)
        assertEquals(73L * 60_000 + 33_000, calculator.stepAt(reduceLadder, 2)!!.maintenanceGoal.targetTimeMs)

        val holdLadder = hold.stageLadders.single()
        assertEquals(JourneyKind.HOLD, holdLadder.kind)
        assertEquals(Goal(Axis.DURATION, durationMs = 540_000), holdLadder.firstStageGoal)
        assertEquals(Goal(Axis.DURATION, durationMs = 1_800_000), holdLadder.journeyGoal)
        assertEquals(9L * 60_000 + 37_000, calculator.stepAt(holdLadder, 2)!!.maintenanceGoal.durationMs)
    }

    @Test
    fun `새 주 샘플은 실제 사다리의 5단계와 이번 주 0회 안내를 담는다`() {
        val bundle = fresh()
        assertTrue(bundle.validate() is DomainResult.Success)
        val state = requireNotNull(bundle.stageState)
        val ladder = bundle.stageLadders.single()
        val guide = bundle.weeklyRunGuides.single()
        val step = requireNotNull(LadderCalculator().stepAt(ladder, 5))

        assertEquals(5, state.currentStageNumber)
        assertEquals(ladder.id, state.ladderId)
        assertEquals(ladder.id, bundle.ladderReservations.single().appliedLadderId)
        assertEquals(step.maintenanceGoal, state.maintenanceGoal)
        assertEquals(step.challengeGoal, state.challengeGoal)
        assertEquals(step.paceRange, state.targetPace)
        assertEquals(3, bundle.profile.weeklyFrequency)
        assertEquals(WeekCalendar.weekOf(clock.now(), clock.zoneId()), guide.weekStart)
        assertEquals(guide.weekStart, state.belongingWeek)
        assertEquals(3, guide.weeklyFrequency)
        assertEquals(0, guide.completedRuns)
        assertEquals(0, state.weeklyCompletedRuns)
        assertEquals(listOf(RunSlotKind.MAINTENANCE, RunSlotKind.MAINTENANCE, RunSlotKind.CHALLENGE), guide.slotKinds)
        assertTrue(bundle.runs.all { it.kind == RunKind.ASSESSMENT })
        assertTrue(bundle.runs.none { it.judgement.stageRunRecognized == true })
        assertEquals(bundle.generatedIds().size, bundle.generatedIds().toSet().size)
        assertEquals(1, bundle.generatedIds().count { it == ladder.id })
    }

    @Test
    fun `새 시나리오도 seed와 소유자에 따라 결정적으로 생성된다`() {
        val bundle = fresh()
        assertEquals(bundle, fresh())
        assertTrue(bundle.generatedIds().intersect(fresh(seed = 43).generatedIds().toSet()).isEmpty())
        val otherOwner = Id(UUID.fromString("7f1c2a3b-4d5e-4f60-8a7b-9c0d1e2f3a4b"))
        val other = fresh(userId = otherOwner)
        assertNotEquals(bundle.stageLadders.single().id, other.stageLadders.single().id)
        assertEquals(otherOwner, other.stageLadders.single().userId)
        assertEquals(otherOwner, other.weeklyRunGuides.single().userId)
        assertTrue(other.validate() is DomainResult.Success)
    }

    @Test
    fun `추가한 사다리와 안내도 모델 소유자 참조와 중복 검증을 받는다`() {
        val bundle = fresh()
        val ladder = bundle.stageLadders.single()
        val guide = bundle.weeklyRunGuides.single()
        val invalid =
            listOf(
                bundle.copy(stageLadders = listOf(ladder.copy(userId = Id(UUID.randomUUID())))),
                bundle.copy(weeklyRunGuides = listOf(guide.copy(userId = Id(UUID.randomUUID())))),
                bundle.copy(stageLadders = listOf(ladder.copy(maxStageNumber = 0))),
                bundle.copy(stageLadders = listOf(ladder.copy(ladderReservationId = owner))),
                bundle.copy(weeklyRunGuides = listOf(guide.copy(weeklyFrequency = 0))),
                bundle.copy(weeklyRunGuides = listOf(guide.copy(recognizedRunIds = setOf(bundle.runs.single().id)))),
                bundle.copy(weeklyRunGuides = listOf(guide, guide)),
            )
        invalid.forEach { assertTrue(it.validate() is DomainResult.Failure, "$it") }
        val duplicate = bundle.copy(stageLadders = listOf(ladder, ladder)).validate().errorOrNull()
        assertEquals(DomainError.Validation(ValidationCodes.DUPLICATE, "generatedIds"), duplicate)
    }

    @Test
    fun `seedInto는 실제 사다리와 0대3 안내를 InMemory 저장소에 넣는다`() =
        runTest {
            val bundle = fresh()
            val repos = InMemoryRepositories(owner, clock, SeededIdGenerator(7), bundle.consentVersions)
            val result = bundle.seedInto(repos.asSampleRepositories()).getOrNull()!!
            assertTrue(result.skipped.isEmpty())
            assertEquals(bundle.stageState, repos.stage.observe().first())
            assertEquals(bundle.stageLadders, repos.stage.stageLadders.value)
            assertEquals(bundle.weeklyRunGuides, repos.stage.weeklyRunGuides.value)
        }

    @Test
    fun `기반 writer가 없으면 사다리와 안내를 건너뛴 항목으로 남긴다`() =
        runTest {
            val bundle = fresh()
            val repos = InMemoryRepositories(owner, clock, SeededIdGenerator(7), bundle.consentVersions)
            val result = bundle.seedInto(repos.asSampleRepositories().copy(foundation = null)).getOrNull()!!
            assertTrue("stageLadders" in result.skipped)
            assertTrue("weeklyRunGuides" in result.skipped)
            assertTrue(
                repos.stage.stageLadders.value
                    .isEmpty(),
            )
            assertTrue(
                repos.stage.weeklyRunGuides.value
                    .isEmpty(),
            )
        }

    // 2026-11-11 StageDebugSessionTest flaky: 표본 난수가 owner마다 달라 두 번째 도전 통과 표본이 6명에 1명꼴로 실패 판정이었다.
    // owner가 달라도 스테이지·판정 결과는 같아야 한다.
    @Test
    fun `owner가 달라도 표본의 현재 스테이지와 run 판정은 같다`() {
        val failures = mutableListOf<String>()
        for (scenario in SampleScenario.entries) {
            val expected = outcome(sample(scenario))
            for (index in 1..60) {
                val other = Id(UUID.nameUUIDFromBytes("owner-$index".toByteArray()))
                val actual = outcome(SampleRunGenerator.generate(scenario, 42, clock, other))
                if (actual != expected) failures += "$scenario owner-$index: $actual != $expected"
            }
        }
        assertEquals(emptyList<String>(), failures.take(5))
    }

    private fun outcome(bundle: SampleBundle): Pair<Int?, List<Pair<RunKind, JudgementStatus?>>> =
        bundle.stageState?.currentStageNumber to bundle.runs.sortedBy { it.startedAt }.map { it.kind to it.judgement?.status }
}
