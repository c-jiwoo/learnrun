package com.learnrun.core.domain.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import java.time.LocalDate

data class WeightPaceNoticeCandidate(
    val userId: Id,
    val weekStart: LocalDate,
    val comparison: WeeklyWeightComparison,
)

interface WeightPaceNoticeRepository {
    /** 현재 계정·주의 안내를 준비한다. 표시 이력은 쓰지 않는다. */
    suspend fun prepareNotice(): DomainResult<WeightPaceNoticeCandidate?>

    /** 안내가 실제로 보인 뒤 후보의 계정·주에 한 번 기록한다. */
    suspend fun markShown(candidate: WeightPaceNoticeCandidate): DomainResult<Unit>
}
