package com.learnrun.core.data.records

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.records.DailyWeightSelector
import com.learnrun.core.domain.records.WeeklyWeightComparison
import com.learnrun.core.domain.records.WeightComparisonState
import com.learnrun.core.domain.records.WeightPaceNoticeRepository
import com.learnrun.core.domain.records.WeightPaceNoticeRule
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

class WeightPaceNoticeRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
    ) : WeightPaceNoticeRepository {
        override suspend fun consumeNotice(): DomainResult<WeeklyWeightComparison?> =
            databases.write { db, userId ->
                val opened = databases.current.value ?: return@write DomainResult.Failure(DomainError.Unauthenticated)
                if (opened.database !== db || opened.userId != userId) return@write DomainResult.Failure(DomainError.Unauthenticated)
                databases.withOpened(opened) {
                    db.withTransaction {
                        val now = clock.now()
                        val week = now.atZone(clock.zoneId()).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        val points = DailyWeightSelector.select(db.weightRecordDao().listAll(userId.toString()).map { it.toDomain() })
                        val comparison = WeightPaceNoticeRule().compare(points, week)
                        val inserted =
                            comparison.state == WeightComparisonState.TOO_FAST && db.weightPaceNoticeDao().insert(
                                WeightPaceNoticeEntity(userId.toString(), week, now, checkNotNull(comparison.lossKg)),
                            ) != -1L
                        DomainResult.Success(comparison.takeIf { inserted })
                    }
                } ?: DomainResult.Failure(DomainError.Unauthenticated)
            }
    }
