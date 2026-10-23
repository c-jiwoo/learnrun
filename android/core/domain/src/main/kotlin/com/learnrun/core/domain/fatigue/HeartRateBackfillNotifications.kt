package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.flow.Flow

/** 013이 심박 보충 저장을 커밋한 뒤 알린다. 008 단일 소비자가 종료 요약의 심박 항목을 다시 계산한다. */
interface HeartRateBackfillNotifications {
    val events: Flow<RunId>

    suspend fun notifyStored(runId: RunId)
}
