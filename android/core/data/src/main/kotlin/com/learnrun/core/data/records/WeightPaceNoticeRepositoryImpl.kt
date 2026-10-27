package com.learnrun.core.data.records

import androidx.room.withTransaction
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.records.DailyWeightSelector
import com.learnrun.core.domain.records.WeightComparisonState
import com.learnrun.core.domain.records.WeightPaceNoticeCandidate
import com.learnrun.core.domain.records.WeightPaceNoticeRepository
import com.learnrun.core.domain.records.WeightPaceNoticeRule
import kotlinx.coroutines.flow.first
import java.time.DayOfWeek
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

class WeightPaceNoticeRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
    ) : WeightPaceNoticeRepository {
        override suspend fun prepareNotice(): DomainResult<WeightPaceNoticeCandidate?> =
            databases.write { db, userId ->
                val opened = databases.current.value ?: return@write DomainResult.Failure(DomainError.Unauthenticated)
                if (opened.database !== db || opened.userId != userId) return@write DomainResult.Failure(DomainError.Unauthenticated)
                databases.withOpened(opened) {
                    db.withTransaction {
                        val now = clock.now()
                        val week = now.atZone(clock.zoneId()).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        val points = DailyWeightSelector.select(db.weightRecordDao().listAll(userId.toString()).map { it.toDomain() })
                        val comparison = WeightPaceNoticeRule().compare(points, week)
                        val shown = db.weightPaceNoticeDao().observeShown(userId.toString(), week).first()
                        DomainResult.Success(
                            if (comparison.state == WeightComparisonState.TOO_FAST && !shown) {
                                WeightPaceNoticeCandidate(userId, week, comparison)
                            } else {
                                null
                            },
                        )
                    }
                } ?: DomainResult.Failure(DomainError.Unauthenticated)
            }

        override suspend fun markShown(candidate: WeightPaceNoticeCandidate): DomainResult<Unit> =
            databases.write { db, userId ->
                val opened = databases.current.value ?: return@write DomainResult.Failure(DomainError.Unauthenticated)
                if (opened.database !== db || opened.userId != userId || candidate.userId != userId) {
                    return@write DomainResult.Failure(DomainError.Unauthenticated)
                }
                databases.withOpened(opened) {
                    db.withTransaction {
                        val now = clock.now()
                        val week = now.atZone(clock.zoneId()).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        if (candidate.weekStart != week) {
                            return@withTransaction DomainResult.Failure(DomainError.Validation("OUT_OF_RANGE", "weekStart"))
                        }
                        db.weightPaceNoticeDao().insert(
                            WeightPaceNoticeEntity(userId.toString(), candidate.weekStart, now, checkNotNull(candidate.comparison.lossKg)),
                        )
                        DomainResult.Success(Unit)
                    }
                } ?: DomainResult.Failure(DomainError.Unauthenticated)
            }
    }
