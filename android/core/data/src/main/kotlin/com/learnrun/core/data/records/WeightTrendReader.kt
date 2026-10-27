package com.learnrun.core.data.records

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.records.DailyWeightSelector
import com.learnrun.core.domain.records.WeightPaceNoticeRule
import com.learnrun.core.domain.records.WeightTrend
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
class WeightTrendReader
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
        private val ticker: ClockTicker,
    ) {
        fun observe(): Flow<WeightTrend> =
            databases
                .observeAccount(flowOf(empty())) { db, userId ->
                    ticker
                        .observeNow()
                        .map { it.atZone(clock.zoneId()).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
                        .distinctUntilChanged()
                        .flatMapLatest { week ->
                            combine(
                                db.weightRecordDao().observeAll(userId.toString()),
                                db.weightPaceNoticeDao().observeShown(userId.toString(), week),
                            ) { rows, shown ->
                                val points = DailyWeightSelector.select(rows.map { it.toDomain() })
                                WeightTrend(points, WeightPaceNoticeRule().compare(points, week), shown, points.isEmpty())
                            }
                        }
                }.distinctUntilChanged()

        private fun empty() = WeightTrend(emptyList(), WeightPaceNoticeRule().compare(emptyList(), java.time.LocalDate.EPOCH), false, true)
    }
