package com.learnrun.feature.stage.usecase

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.stage.JourneyPreview
import com.learnrun.core.domain.stage.NextGoalInput
import com.learnrun.core.domain.stage.NextJourneyRepository
import javax.inject.Inject

/**
 * 다음 목표 정하기 미리보기(stage-interfaces §2, FR-039·040). 1단계·여정 목표·단계 수와 30단계로 못 닿을 때의 중간 목표 후보를 낸다.
 * 다음 목표 대기가 아니면 `Validation(NOT_AWAITING_NEXT_GOAL)`이다.
 */
class PreviewNextJourney
    @Inject
    constructor(
        private val repository: NextJourneyRepository,
    ) {
        /** 화면 첫 값. 지금 고정값·최종 목표(버티기를 끝냈으면 프로필 고정값의 늘리기·줄이기)다. */
        suspend fun defaultInput(): DomainResult<NextGoalInput> = repository.defaultNextGoal()

        suspend operator fun invoke(input: NextGoalInput): DomainResult<JourneyPreview> = repository.previewNextJourney(input)
    }
