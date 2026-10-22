package com.learnrun.core.domain.stage

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import java.time.LocalDate

/** 화면에 표시한 계획의 제안만 기록한다. 오래된 계획이나 이미 기록한 제안은 성공으로 무시한다. */
interface LowerStageSuggestionMarker {
    suspend fun markShown(
        ladderId: Id,
        currentStageNumber: Int,
        weekStart: LocalDate,
    ): DomainResult<Unit>
}
