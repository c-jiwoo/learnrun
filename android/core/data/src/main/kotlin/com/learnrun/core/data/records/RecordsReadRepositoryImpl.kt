package com.learnrun.core.data.records

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.port.FeedbackRepository
import com.learnrun.core.domain.records.AlbumPage
import com.learnrun.core.domain.records.GrowthView
import com.learnrun.core.domain.records.RecordAssessment
import com.learnrun.core.domain.records.RecordDetail
import com.learnrun.core.domain.records.RecordListItem
import com.learnrun.core.domain.records.RecordXpReader
import com.learnrun.core.domain.records.RecordsReadRepository
import com.learnrun.core.domain.records.RunCadenceSummary
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.records.WeightTrend
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.util.Optional
import javax.inject.Inject

class RecordsReadRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val feedback: FeedbackRepository,
        private val xp: Optional<RecordXpReader>,
        private val summaries: WeeklySummaryReader? = null,
        private val albums: AlbumReader? = null,
        private val weights: WeightTrendReader? = null,
    ) : RecordsReadRepository {
        override fun pagedList(): Flow<PagingData<RecordListItem>> =
            databases.observeAccount(flowOf(PagingData.empty())) { db, userId ->
                Pager(PagingConfig(pageSize = PAGE_SIZE, initialLoadSize = PAGE_SIZE, enablePlaceholders = false)) {
                    db.recordsDao().pagedList(userId.toString())
                }.flow.map { data -> data.map { it.toDomain() } }
            }

        override fun observeDetail(runId: Id): Flow<RecordDetail?> =
            databases.observeAccount(flowOf(null)) { db, userId ->
                val owner = userId.toString()
                val id = runId.toString()
                val saved =
                    combine(
                        db.recordsDao().observeDetail(owner, id),
                        db.stageDao().observeMeasurements(owner),
                        db.stageDao().observeReservations(owner),
                    ) { _, _, _ ->
                        // 원본·측정 선택·최신 revision의 케이던스를 같은 snapshot으로 읽는다.
                        db.withTransaction {
                            val item = db.recordsDao().getItem(owner, id) ?: return@withTransaction null
                            val aggregate = db.runDao().getAggregate(id) ?: return@withTransaction null
                            val cadence =
                                CadenceSummaryProjector(db).refresh(owner, id)?.let {
                                    RunCadenceSummary(runId, it.avgSpm, it.validMs, it.trackingRevision)
                                }
                            DetailSnapshot(aggregate.toDomain(), cadence, item.assessment())
                        }
                    }
                combine(saved, observeFeedback(runId), xp.orElse(null)?.observeRunEntries(runId) ?: flowOf(null)) { stored, ai, entries ->
                    stored?.let { RecordDetailAssembler().assemble(it.run, it.cadence, it.assessment, ai, entries) }
                }.distinctUntilChanged()
            }

        // 상세를 열면 결과 화면 한도가 지나 생성된 문장을 한 번 다시 받아 온다(010 research R9). 조회가 끝나기를 기다리지 않고 Room을 그린다.
        private fun observeFeedback(runId: RunId) =
            channelFlow {
                launch { feedback.refreshPending(runId) }
                feedback.observe(runId).collect { send(it) }
            }

        override fun observeWeeklySummary(): Flow<WeeklySummary> =
            flow {
                emitAll(checkNotNull(summaries).observe())
            }

        override fun observeGrowth(
            axis: Axis?,
            targetDistanceMeters: Double?,
            fixedDurationMs: Long?,
        ): Flow<GrowthView> = GrowthReader(databases).observe(axis, targetDistanceMeters, fixedDurationMs)

        override fun observeAlbumMonths(): Flow<List<YearMonth>> = flow { emitAll(checkNotNull(albums).months()) }

        override fun observeAlbumPage(
            month: YearMonth,
            page: Int,
        ): Flow<AlbumPage> = flow { emitAll(checkNotNull(albums).page(month, page)) }

        override fun observeWeightTrend(): Flow<WeightTrend> = flow { emitAll(checkNotNull(weights).observe()) }

        private fun unavailable(): Nothing = throw UnsupportedOperationException("US1에서는 목록·상세 조회만 제공한다")

        private data class DetailSnapshot(
            val run: com.learnrun.core.domain.model.run.RunRecord,
            val cadence: RunCadenceSummary?,
            val assessment: RecordAssessment?,
        )

        companion object {
            const val PAGE_SIZE = 30
        }
    }
