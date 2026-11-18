package com.learnrun.feature.stage.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.NextGoalInput
import com.learnrun.core.domain.stage.NextJourneyRepository
import javax.inject.Inject

/**
 * 다음 목표 정하기 "시작"(stage-interfaces §2, FR-039). 화면이 보여 준 [JourneyPreview]의 축·고정값·최종 목표와
 * 고른 여정 목표(중간 목표면 그 값)로 저장소가 같은 트랜잭션에서 다시 계산해 저장한다. 긴 휴식 뒤 다시 쟀으면 [measurementId]를 넘긴다.
 */
class StartNextJourney
    @Inject
    constructor(
        private val repository: NextJourneyRepository,
    ) {
        suspend operator fun invoke(
            preview: JourneyPreview,
            measurementId: Id? = null,
        ): DomainResult<Unit> =
            repository.startNextJourney(
                NextGoalInput(preview.axis, preview.fixedGoal, preview.finalTarget, measurementId),
                preview.journeyGoal,
            )
    }
