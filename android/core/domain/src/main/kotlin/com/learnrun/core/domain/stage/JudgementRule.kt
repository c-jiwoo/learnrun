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
        if (run.kind != RunKind.ASSESSMENT && run.tracking.completed == null &&
            (run.kind == RunKind.INTERVAL || run.tracking.intervals != null || run.tracking.intervalSummary != null)
        ) {
            // T063 전에는 옛 인터벌의 완료 여부를 알 수 없다. 확정하면 나중에 복원돼도 다시 처리하지 못한다.
            return unchanged
        }

        // 인터벌의 옛 기록은 T063 전까지 일반 달리기 목표로 대신 완료 처리하지 않는다.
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
            start.selectedStageNumber != startedStage || target.toLong() != startedStage.toLong() + 1 ||
            target <= state.currentStageNumber
        ) {
            return null
        }
        return try {
            calculator.stepAt(ladder, state.currentStageNumber) ?: return null
            val original = calculator.stepAt(ladder, startedStage) ?: return null
            val promoted = calculator.stepAt(ladder, target) ?: return null
            promoted.takeIf {
                original.challengeGoal == promoted.maintenanceGoal &&
                    start.challengeGoal == promoted.maintenanceGoal && run.goalSnapshot.goal == promoted.maintenanceGoal &&
                    start.targetPace == promoted.paceRange
            }
        } catch (_: IllegalArgumentException) {
            // 잘못 저장된 사다리나 지원하지 않는 버전으로 cached goal을 추정해 승급하지 않는다.
            null
        }
    }
}
