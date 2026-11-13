package com.learnrun.core.data.records

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.records.AlbumCardKind
import com.learnrun.core.domain.records.AlbumDayCell
import com.learnrun.core.domain.records.AlbumMonth
import com.learnrun.core.domain.report.card.CardKind
import com.learnrun.core.domain.report.card.CardPhotoFiles
import com.learnrun.core.domain.report.card.RecordCard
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

/**
 * 러닝 앨범 조회(US5, DEC-011-16). 한 달의 완료 run을 날짜별 칸으로 묶어 그 달 전체를 한 번에 낸다.
 * 칸 종류·대표 사진은 009 기록 카드를 run마다 구독해 사진 카드가 나중에 생겨도 바로 바뀐다.
 */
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

        fun month(month: YearMonth): Flow<AlbumMonth> {
            val empty = AlbumMonth(month, emptyList())
            return databases
                .observeAccount(flowOf(empty)) { db, owner ->
                    db
                        .recordsDao()
                        .observeAlbumRuns(owner.toString(), month.atDay(1), month.plusMonths(1).atDay(1))
                        .distinctUntilChanged()
                        .flatMapLatest { runs ->
                            val cardFlows =
                                runs.map { row ->
                                    cards.observe(row.id.toId()).map { values ->
                                        values.filter { it.userId == owner && it.runId == row.id.toId() }
                                    }
                                }
                            val byRun: Flow<Map<String, List<RecordCard>>> =
                                if (cardFlows.isEmpty()) {
                                    flowOf(emptyMap())
                                } else {
                                    combine(cardFlows) { values -> runs.indices.associate { runs[it].id to values[it] } }
                                }
                            combine(
                                byRun,
                                ticker.observeNow().map { it.atZone(clock.zoneId()).toLocalDate() }.distinctUntilChanged(),
                            ) { saved, today ->
                                AlbumMonth(
                                    month,
                                    runs.groupBy { it.localDate }.map { (date, entries) ->
                                        // 사진 카드는 그날 먼저 시작한 run의 것을 대표로 쓴다.
                                        val dayCards = entries.flatMap { saved[it.id].orEmpty() }
                                        val photo = dayCards.firstOrNull { it.kind == CardKind.PHOTO }
                                        AlbumDayCell(
                                            month = month,
                                            localDate = date,
                                            runIds = entries.map { it.id.toId() },
                                            cardKind =
                                                when {
                                                    photo != null -> AlbumCardKind.PHOTO
                                                    dayCards.any { it.kind == CardKind.AUTO } -> AlbumCardKind.AUTO
                                                    else -> AlbumCardKind.NONE
                                                },
                                            isToday = date == today,
                                            photoPath = photo?.let { CardPhotoFiles.pathFor(it.id) },
                                            stageNumber = entries.first().selectedStage ?: 1,
                                            distanceMeters = entries.sumOf { it.distanceMeters },
                                        )
                                    },
                                    photoCards = saved.values.sumOf { list -> list.count { it.kind == CardKind.PHOTO } },
                                )
                            }
                        }.onStart { emit(empty) }
                }.distinctUntilChanged()
        }
    }
