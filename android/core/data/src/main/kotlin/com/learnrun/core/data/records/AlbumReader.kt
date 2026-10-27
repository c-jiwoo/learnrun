package com.learnrun.core.data.records

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumPage
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.RecordCardRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import java.time.YearMonth
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumReader
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val cards: RecordCardRepository,
        private val clock: Clock,
        private val ticker: ClockTicker,
    ) {
        fun months(): Flow<List<YearMonth>> =
            databases
                .observeAccount(flowOf(emptyList())) { db, owner ->
                    db
                        .recordsDao()
                        .observeAlbumMonths(owner.toString())
                        .map { months -> months.map(YearMonth::parse) }
                        .onStart { emit(emptyList()) }
                }.distinctUntilChanged()

        fun page(
            month: YearMonth,
            page: Int,
        ): Flow<AlbumPage> {
            require(page >= 0)
            val empty = AlbumPage(month, page, emptyList(), 0, 0)
            return databases
                .observeAccount(flowOf(empty)) { db, owner ->
                    val from = month.atDay(1)
                    val until = month.plusMonths(1).atDay(1)
                    val dao = db.recordsDao()
                    dao
                        .observeAlbumRuns(owner.toString(), from, until, page * 16)
                        .map {
                            db.withTransaction {
                                dao.getAlbumRuns(owner.toString(), from, until, page * 16) to
                                    dao.countAlbumDays(owner.toString(), from, until)
                            }
                        }.distinctUntilChanged()
                        .flatMapLatest { (runs, count) ->
                            val cardFlows =
                                runs.map { row ->
                                    cards.observe(row.id.toId()).map { values ->
                                        values.filter {
                                            it.userId == owner &&
                                                it.runId == row.id.toId()
                                        }
                                    }
                                }
                            val kinds: Flow<Map<String, List<CardKind>>> =
                                if (cardFlows.isEmpty()) {
                                    flowOf(emptyMap())
                                } else {
                                    combine(cardFlows) { values ->
                                        runs.indices.associate { index -> runs[index].id to values[index].map { it.kind } }
                                    }
                                }
                            combine(
                                kinds,
                                ticker.observeNow().map { it.atZone(clock.zoneId()).toLocalDate() }.distinctUntilChanged(),
                            ) { byRun, today ->
                                AlbumPage(
                                    month,
                                    page,
                                    runs.groupBy { it.localDate }.map { (date, entries) ->
                                        val dayKinds = entries.flatMap { byRun[it.id].orEmpty() }
                                        AlbumDayCell(
                                            month,
                                            page,
                                            date,
                                            entries.map { it.id.toId() },
                                            when {
                                                CardKind.PHOTO in dayKinds -> AlbumCardKind.PHOTO
                                                CardKind.AUTO in dayKinds -> AlbumCardKind.AUTO
                                                else -> AlbumCardKind.NONE
                                            },
                                            date == today,
                                        )
                                    },
                                    count,
                                    (count + 15) / 16,
                                )
                            }
                        }.onStart { emit(empty) }
                }.distinctUntilChanged()
        }
    }
