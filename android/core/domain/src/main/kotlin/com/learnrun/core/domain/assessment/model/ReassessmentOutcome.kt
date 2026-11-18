package com.learnrun.core.domain.assessment.model

import com.learnrun.core.domain.model.Id

/**
 * 재측정 결과(data-model 5절, FR-019). 004 `ReassessmentLevelRule` 결과를 옮기기만 하고 수준을 다시 계산하지 않는다.
 */
sealed interface ReassessmentOutcome {
    /** "지금은 [stageNumber]단계 수준이에요" 안내만 한다. 스테이지 상태는 그대로다. */
    data class Level(
        val stageNumber: Int,
    ) : ReassessmentOutcome

    /** 측정값이 지금 여정 1단계보다 낮아 측정 기준 새 여정을 제안한다. 이유 한 줄을 붙인 값이다. */
    data class ProposeNewJourney(
        val recommendation: LadderRecommendation,
    ) : ReassessmentOutcome

    /**
     * 004 다음 목표 대기(지금 여정 마지막 단계) 중 재측정이다. 수준을 판단하지 않고 004 다음 목표 정하기에 [measurementId]를 넘긴다
     * (004 contracts §6). 004가 그 측정으로 다음 여정 1단계를 정한다.
     */
    data class AwaitingNextGoal(
        val measurementId: Id,
    ) : ReassessmentOutcome
}
