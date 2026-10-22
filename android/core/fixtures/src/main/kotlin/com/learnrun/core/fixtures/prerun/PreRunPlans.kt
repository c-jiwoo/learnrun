package com.learnrun.core.fixtures.prerun

import com.learnrun.core.domain.model.Experience
import com.learnrun.core.domain.stage.LadderCalculator
import com.learnrun.core.domain.stage.WeeklyPlanner
import com.learnrun.core.domain.stage.model.ChallengeAvailability
import com.learnrun.core.domain.stage.model.IntervalStyle
import com.learnrun.core.domain.stage.model.ResolvedRunTarget
import com.learnrun.core.domain.stage.model.RunSelection
import com.learnrun.core.domain.stage.model.RunSlotKind
import com.learnrun.core.domain.stage.model.StageLadder
import com.learnrun.core.domain.stage.model.StageReadiness
import com.learnrun.core.domain.stage.model.TodayRunPlan
import com.learnrun.core.fixtures.SampleBundle

/**
 * 004 샘플 묶음(예: `STAGE_WEEK_3X_FRESH`)으로 005 시작 화면이 받을 [TodayRunPlan]을 만든다.
 * 004 `ObserveTodayRunPlan`과 같은 규칙으로 조립해 `ResolveRunSelection`이 그대로 받아들인다.
 * 인터벌 선택은 004 Phase 7 전이라 다루지 않는다.
 */
object PreRunPlans {
    fun ready(
        bundle: SampleBundle,
        version: Long = 1,
    ): TodayRunPlan {
        val state = requireNotNull(bundle.stageState) { "${bundle.scenario}에는 스테이지 상태가 없다" }
        val ladder = bundle.stageLadders.single { it.id == state.ladderId }
        val guide = bundle.weeklyRunGuides.single()
        val current = state.currentStageNumber
        val maintenance = target(ladder, current, current)
        val planner = WeeklyPlanner()
        val next = calculator.stepAt(ladder, current + 1)
        val challenge =
            if (next == null) {
                ChallengeAvailability.MaxStageReached
            } else {
                ChallengeAvailability.Available(
                    targetStage = next.stageNumber,
                    goal = requireNotNull(state.challengeGoal),
                    paceRange = next.paceRange,
                )
            }
        val scheduled = planner.nextDefaultKind(guide.weeklyFrequency, guide.completedRuns)
        val defaultKind = if (scheduled == RunSlotKind.CHALLENGE && next == null) RunSlotKind.MAINTENANCE else scheduled
        return TodayRunPlan(
            version = version,
            readiness = StageReadiness.READY,
            axis = state.axis,
            currentStageNumber = current,
            ladderId = ladder.id,
            weekStart = guide.weekStart,
            weeklyFrequency = guide.weeklyFrequency,
            completedRuns = guide.completedRuns,
            nextSlotIndex = planner.nextSlotIndex(guide.completedRuns),
            defaultKind = defaultKind,
            defaultSelection = RunSelection(defaultKind),
            selectableStages = state.firstStageNumber..current,
            challenge = challenge,
            intervalStyle = if (bundle.profile.experience == Experience.NEW) IntervalStyle.WALK_RUN else IntervalStyle.STANDARD,
            maintenance = maintenance,
            lowerStageTargets = (state.firstStageNumber until current).associateWith { target(ladder, current, it) },
        )
    }

    /** READY가 아닌 화면 분기용 계획. 004처럼 단계·선택 필드를 비운다. */
    fun locked(readiness: StageReadiness): TodayRunPlan = TodayRunPlan(version = 0, readiness = readiness)

    private val calculator = LadderCalculator()

    private fun target(
        ladder: StageLadder,
        current: Int,
        selected: Int,
    ): ResolvedRunTarget {
        val step = requireNotNull(calculator.stepAt(ladder, selected)) { "사다리에 ${selected}단계가 없다" }
        return ResolvedRunTarget(
            kind = RunSlotKind.MAINTENANCE,
            axis = ladder.axis,
            targetDistanceMeters = ladder.targetDistanceMeters,
            ladderId = ladder.id,
            currentStageNumber = current,
            selectedStageNumber = selected,
            challengeStageNumber = null,
            challengeGoal = null,
            goal = step.maintenanceGoal,
            paceRange = step.paceRange,
            intervalStyle = null,
        )
    }
}
