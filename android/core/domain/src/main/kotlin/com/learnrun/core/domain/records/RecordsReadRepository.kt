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

    fun observeGrowth(
        axis: Axis?,
        targetDistanceMeters: Double?,
    ): Flow<GrowthView>

    fun observeAlbumMonths(): Flow<List<YearMonth>>

    fun observeAlbumPage(
        month: YearMonth,
        page: Int,
    ): Flow<AlbumPage>

    fun observeWeightTrend(): Flow<WeightTrend>
}
