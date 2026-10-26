package com.learnrun.core.domain.records

import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.Flow

interface DistanceMilestoneRepository {
    fun observeForRun(runId: Id): Flow<List<MilestoneForRun>>

    /** celebratedAt은 null에서 값으로 한 번만 바꾼다. */
    suspend fun markCelebrated(
        runId: Id,
        targetKey: String,
    ): DomainResult<Unit>

    fun observeCumulative(): Flow<CumulativeDistanceCard>

    /** 최대 두 문구. 누적 0이면 빈 목록이며, 후보가 여럿이면 직전 첫 대상을 첫 자리에서 뺀다. */
    fun phrasesFor(
        totalMeters: Double,
        previousFirstKey: String?,
    ): List<ComparisonPhrase>
}
