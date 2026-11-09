package com.learnrun.core.domain.records

import androidx.paging.PagingData
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import kotlinx.coroutines.flow.Flow
import java.time.YearMonth

/** Room의 저장 값과 담당 spec의 결과를 읽는다. 조회로 판정·승급·보상을 다시 계산하지 않는다. */
interface RecordsReadRepository {
    fun pagedList(): Flow<PagingData<RecordListItem>>

    fun observeDetail(runId: Id): Flow<RecordDetail?>

    fun observeWeeklySummary(): Flow<WeeklySummary>

    /**
     * [axis]는 성장세 축(`DURATION` 시간 고정, `RECORD` 거리 고정, `DISTANCE` 이전 달리는 거리)이다. null이면 지금 여정의 축이다.
     * [targetDistanceMeters]는 거리 고정의 목표 거리, [fixedDurationMs]는 시간 고정 늘리기 계열의 고정 시간이다(1.6.0).
     */
    fun observeGrowth(
        axis: Axis?,
        targetDistanceMeters: Double?,
        fixedDurationMs: Long? = null,
    ): Flow<GrowthView>

    fun observeAlbumMonths(): Flow<List<YearMonth>>

    fun observeAlbumPage(
        month: YearMonth,
        page: Int,
    ): Flow<AlbumPage>

    fun observeWeightTrend(): Flow<WeightTrend>
}
