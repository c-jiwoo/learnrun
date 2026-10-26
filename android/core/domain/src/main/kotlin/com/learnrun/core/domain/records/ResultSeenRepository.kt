package com.learnrun.core.domain.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.Flow

interface ResultSeenRepository {
    /** 최초 열람만 저장한다. 복원된 기록은 RESTORE로 표시한다. */
    suspend fun markSeen(
        runId: Id,
        origin: ViewOrigin,
    ): DomainResult<Unit>

    fun observeNewResultIds(): Flow<Set<Id>>
}
