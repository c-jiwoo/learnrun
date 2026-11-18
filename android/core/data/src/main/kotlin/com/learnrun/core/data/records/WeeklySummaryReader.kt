package com.learnrun.core.data.records

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.run.SplitKind
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.stage.ClockTicker
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.run.Split
import com.learnrun.core.domain.records.DailyDistance
import com.learnrun.core.domain.records.LocalDateRange
import com.learnrun.core.domain.records.RunCadenceSummary
import com.learnrun.core.domain.records.SevenDaySummaryCalculator
import com.learnrun.core.domain.records.WeeklySummary
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

/** 계정·달력 경계가 바뀌면 기존 조회를 취소하고 저장된 날짜로 다시 읽는다. */
@OptIn(ExperimentalCoroutinesApi::class)
class WeeklySummaryReader
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val guides: WeeklyRunGuideRepository,
        private val clock: Clock,
        private val ticker: ClockTicker,
    ) {
        fun observe(): Flow<WeeklySummary> =
            databases
                .observeAccount { db, userId ->
                    ticker.observeNow().map { it.atZone(clock.zoneId()).toLocalDate() }.distinctUntilChanged().flatMapLatest { today ->
                        val from = today.minusDays(6)
                        val week = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        val owner = userId.toString()
                        val recent =
                            db.recordsDao().observeSevenDayRuns(owner, from, today).map {
                                db.withTransaction {
                                    val projector = CadenceSummaryProjector(db)
                                    // Flow의 행은 트랜잭션 진입 전에 읽혔으므로 원본·revision·캐시를 같은 snapshot으로 다시 읽는다.
                                    val runs = db.recordsDao().getSevenDayRuns(owner, from, today)
                                    val cadences = projector.refreshBatch(owner, runs.map { it.run.id })
                                    SevenDaySummaryCalculator().calculate(
                                        runs.map { aggregate ->
                                            val cadence =
                                                cadences[aggregate.run.id]
                                                    ?.takeIf {
                                                        aggregate.run.tracking.cadenceValid != false
                                                    }?.let {
                                                        RunCadenceSummary(
                                                            aggregate.run.id.toId(),
                                                            it.avgSpm,
                                                            it.validMs,
                                                            it.trackingRevision,
                                                        )
                                                    }
                                            SevenDaySummaryCalculator.Entry(
                                                aggregate.run.tracking.distanceMeters,
                                                aggregate.run.tracking.movingMs,
                                                cadence,
                                                aggregate.splits.filter { it.kind == SplitKind.SPLIT }.map {
                                                    Split(it.index, it.distanceMeters, it.movingMs, it.paceSecPerKm)
                                                },
                                            )
                                        },
                                    )
                                }
                            }
                        combine(
                            recent,
                            db.recordsDao().observeWeeklyDistances(owner, week),
                            guides.observeWeeklyGuide(week),
                            db.stageDao().observeStage(owner),
                            db.recordsDao().observeWeeklyCalories(owner, week),
                        ) { summary, distances, guide, stage, calories ->
                            val ownedGuide = guide?.takeIf { it.userId == userId && it.weekStart == week && stage != null }
                            val byDate = distances.associate { it.date to it.meters }
                            WeeklySummary(
                                window = LocalDateRange(from, today),
                                runCount = summary.runCount,
                                avgDistanceMeters = summary.avgDistanceMeters,
                                avgMovingMs = summary.avgMovingMs,
                                aggregatePaceSecPerKm = summary.aggregatePaceSecPerKm,
                                weightedCadenceSpm = summary.weightedCadenceSpm,
                                cadenceValidMs = summary.cadenceValidMs,
                                splitPaces = summary.splitPaces,
                                weekStart = week,
                                dailyDistances =
                                    (0L..6L).map { offset ->
                                        week.plusDays(offset).let { DailyDistance(it, byDate[it] ?: 0.0) }
                                    },
                                weeklyCompleted = ownedGuide?.completedRuns,
                                weeklyTarget = ownedGuide?.weeklyFrequency,
                                weeklyCaloriesKcal = calories.kcal,
                                caloriesMissingCount = calories.missingCount,
                                defaultWeightUsed = calories.defaultWeightUsed,
                            )
                        }
                    }
                }.distinctUntilChanged()
    }
