package com.learnrun.core.domain.assessment

import com.learnrun.core.domain.assessment.model.MeasurementComputation
import com.learnrun.core.domain.assessment.model.ReassessmentOutcome
import com.learnrun.core.domain.model.stage.MeasurementResult
import com.learnrun.core.domain.model.stage.StageState
import com.learnrun.core.domain.stage.ReassessmentLevel
import com.learnrun.core.domain.stage.ReassessmentLevelRule
import com.learnrun.core.domain.stage.model.StageLadder

/**
 * 여정 중간 재측정 결과(FR-019, contracts/android-interfaces.md, 004 stage-interfaces §6).
 * 수준과 새 여정 미리보기는 004 [ReassessmentLevelRule]이 정하고, 003은 결과를 [ReassessmentOutcome]으로 옮기기만 한다.
 * 수준을 다시 계산하지 않고 체감 강도도 보지 않는다. 지금 스테이지·여정은 바꾸지 않는다.
 */
object ReassessmentEvaluator {
    /**
     * [computation]은 측정 run으로 다시 계산한 값이다. 지금 여정 1단계 이상이면 [ReassessmentOutcome.Level],
     * 1단계보다 낮으면 004 미리보기에 이유 한 줄을 붙인 [ReassessmentOutcome.ProposeNewJourney]다.
     * 입력이 004 규칙에 맞지 않으면 004가 던진 예외를 그대로 넘긴다.
     */
    fun evaluate(
        measurement: MeasurementResult,
        computation: MeasurementComputation,
        ladder: StageLadder,
        stage: StageState,
        rule: ReassessmentLevelRule,
    ): ReassessmentOutcome {
        require(measurement.valid) { "무효 측정으로는 수준을 판단하지 않는다" }
        return when (val level = rule.evaluate(ladder, stage, measurement, LadderRecommender.longestContinuous(computation))) {
            is ReassessmentLevel.AtStage -> {
                ReassessmentOutcome.Level(level.stageNumber)
            }

            is ReassessmentLevel.BelowFirstStage -> {
                ReassessmentOutcome.ProposeNewJourney(
                    LadderRecommender.wrap(level.proposal, measurement, computation),
                )
            }
        }
    }
}
