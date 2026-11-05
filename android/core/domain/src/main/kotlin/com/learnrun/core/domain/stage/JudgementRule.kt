package com.learnrun.core.domain.stage

import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Judgement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.RunRecord
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.port.StageDecision
import com.learnrun.core.domain.stage.model.JudgementContext
import com.learnrun.core.domain.stage.model.LadderStep
import com.learnrun.core.domain.stage.model.StageLadder

/** 004 research §4·data-model §5. 판정 영역과 저장할 변경분만 돌려주는 순수 규칙이다. */
class JudgementRule(
    private val completion: CompletionRule = CompletionRule(),
    private val calculator: LadderCalculator = LadderCalculator(),
) {
    fun apply(
        state: StageState?,
        run: RunRecord,
        context: JudgementContext,
    ): StageDecision {
        val unchanged = StageDecision(run.judgement, stageState = null)
        if (run.endedAt == null || run.judgement.status != JudgementStatus.PENDING) return unchanged
        if (run.kind == RunKind.CHALLENGE && run.report == null) return unchanged
        if (run.kind != RunKind.ASSESSMENT && run.tracking.completed == null && run.tracking.intervalSummary?.completed == null &&
            (run.kind == RunKind.INTERVAL || run.tracking.intervals != null || run.tracking.intervalSummary != null)
        ) {
            // 두 완료값이 모두 없으면 미완료로 확정하지 않고 007 결과 복원을 기다린다.
            return unchanged
        }

        val completed =
            run.kind != RunKind.ASSESSMENT &&
                completion.isCompleted(
                    run.goalSnapshot,
                    run.tracking,
                    if (run.kind == RunKind.INTERVAL) run.tracking.intervals.orEmpty() else run.tracking.intervals,
                )
        val status =
            when {
                run.kind != RunKind.CHALLENGE -> JudgementStatus.NOT_APPLICABLE
                completed && run.report?.passed == true -> JudgementStatus.PASSED
                else -> JudgementStatus.FAILED
            }
        val promotedStep =
            if (status == JudgementStatus.PASSED && state != null && context.ladder != null) {
                promotionStep(state, run, context.ladder)
            } else {
                null
            }
        var updatedState =
            if (promotedStep != null) {
                state?.copy(
                    currentStageNumber = promotedStep.stageNumber,
                    reachedAt = context.now,
                    maintenanceGoal = promotedStep.maintenanceGoal,
                    challengeGoal = promotedStep.challengeGoal,
                    targetPace = promotedStep.paceRange,
                )
            } else {
                state
            }

        // 교체 전 기록도 완료는 인정한다. 사다리나 현재 시간대로 소속 주를 다시 계산하지 않는다.
        val guide =
            context.guide?.takeIf {
                completed && it.userId == run.userId && it.weekStart == run.start.belongingWeek
            }
        val updatedGuide =
            guide?.takeIf { run.id !in it.recognizedRunIds }?.let {
                it.copy(recognizedRunIds = it.recognizedRunIds + run.id, updatedAt = context.now)
            }
        val countedGuide = updatedGuide ?: guide
        if (updatedState != null && countedGuide != null &&
            updatedState.userId == countedGuide.userId && updatedState.belongingWeek == countedGuide.weekStart
        ) {
            updatedState = updatedState.copy(weeklyCompletedRuns = countedGuide.completedRuns)
        }
        return StageDecision(
            judgement =
                Judgement(
                    status = status,
                    finalizedAt = context.now,
                    promotionApplied = promotedStep != null,
                    stageRunRecognized = completed,
                ),
            stageState = updatedState?.takeIf { it != state },
            weeklyGuide = updatedGuide,
        )
    }

    /**
     * 도전 대상은 출발 당시 현재보다 높은 아무 단계일 수 있다(FR-019, 2026-11-05).
     * 판정 시점의 현재보다 높을 때만 그 대상까지 올리고, 출발 당시 현재와 지금 현재가 달라도 된다(FR-031).
     * 시작 조건의 도전 목표·페이스는 대상 단계의 유지 목표·페이스와 같아야 한다(FR-006).
     */
    private fun promotionStep(
        state: StageState,
        run: RunRecord,
        ladder: StageLadder,
    ): LadderStep? {
        val start = run.start
        val target = start.challengeStageNumber ?: return null
        val startedStage = start.currentStageNumber ?: return null
        if (
            state.userId != run.userId || ladder.userId != run.userId || start.runId != run.id ||
            state.ladderId != ladder.id || start.ladderId != ladder.id || run.goalSnapshot.ladderId != ladder.id ||
            state.axis != ladder.axis || start.axis != ladder.axis ||
            state.firstStageNumber != ladder.firstStageNumber || state.firstStageGoal != ladder.firstStageGoal ||
            start.targetDistanceMeters != ladder.targetDistanceMeters ||
            run.goalSnapshot.kind != GoalSnapshotKind.STAGE || run.goalSnapshot.stageNumber != target ||
            start.selectedStageNumber != startedStage || target <= startedStage ||
            target <= state.currentStageNumber
        ) {
            return null
        }
        return try {
            calculator.stepAt(ladder, state.currentStageNumber) ?: return null
            calculator.stepAt(ladder, startedStage) ?: return null
            // 사다리 최고 단계를 넘는 대상은 stepAt이 null이라 승급하지 않는다.
            val promoted = calculator.stepAt(ladder, target) ?: return null
            promoted.takeIf {
                start.challengeGoal == promoted.maintenanceGoal && run.goalSnapshot.goal == promoted.maintenanceGoal &&
                    start.targetPace == promoted.paceRange
            }
        } catch (_: IllegalArgumentException) {
            // 잘못 저장된 사다리나 지원하지 않는 버전으로 cached goal을 추정해 승급하지 않는다.
            null
        }
    }
}
