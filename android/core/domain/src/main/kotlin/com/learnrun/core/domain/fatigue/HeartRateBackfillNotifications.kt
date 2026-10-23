package com.learnrun.core.domain.fatigue

import com.learnrun.core.domain.model.RunId
import kotlinx.coroutines.flow.Flow

/** 013이 심박 보충 저장을 커밋한 뒤 알린다. 알림은 유실될 수 있는 힌트이며, 008은 앱 시작·주기적 DB 확인으로 종료 요약과 DRIFT를 복구한다. */
interface HeartRateBackfillNotifications {
    val events: Flow<RunId>

    suspend fun notifyStored(runId: RunId)
}
