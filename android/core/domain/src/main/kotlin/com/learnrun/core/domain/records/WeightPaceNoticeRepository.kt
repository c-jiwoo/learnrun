package com.learnrun.core.domain.records

import com.learnrun.core.domain.common.DomainResult

interface WeightPaceNoticeRepository {
    /** 펼친 화면에서 호출한다. 현재 주에 처음 소비한 안내만 반환한다. */
    suspend fun consumeNotice(): DomainResult<WeeklyWeightComparison?>
}
