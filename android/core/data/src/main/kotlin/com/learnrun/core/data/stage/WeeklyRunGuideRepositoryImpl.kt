package com.learnrun.core.data.stage

import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.repository.write
import com.learnrun.core.data.stage.remote.StageOutbox
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.ValidationCodes
import com.learnrun.core.domain.common.flatMap
import com.learnrun.core.domain.common.validationFailure
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.WeeklyRunGuideRepository
import com.learnrun.core.domain.stage.model.WeeklyRunGuide
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters
import javax.inject.Inject

/** 로컬 안내만 다룬다. outbox·서버 동기화는 호출 측에서 연결한다. */
class WeeklyRunGuideRepositoryImpl
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val stageOutbox: StageOutbox? = null,
    ) : WeeklyRunGuideRepository {
        override fun observe(weekStart: LocalDate): Flow<WeeklyRunGuide?> =
            databases
                .observeAccount(locked = flowOf(null)) { db, userId ->
                    db.weeklyRunGuideDao().observe(userId.toString(), weekStart.monday()).map { it?.toDomain() }
                }.distinctUntilChanged()

        override fun observeWeeklyGuide(week: LocalDate): Flow<WeeklyRunGuide?> = observe(week)

        override fun observeRange(
            from: LocalDate,
            to: LocalDate,
        ): Flow<List<WeeklyRunGuide>> {
            require(from <= to) { "조회 시작일은 종료일보다 늦을 수 없다." }
            return databases
                .observeAccount(locked = flowOf(emptyList())) { db, userId ->
                    db.weeklyRunGuideDao().observeRange(userId.toString(), from.monday(), to.monday()).map { rows ->
                        rows.map { it.toDomain() }
                    }
                }.distinctUntilChanged()
        }

        override suspend fun merge(guide: WeeklyRunGuide): DomainResult<WeeklyRunGuide> =
            databases.write { db, userId ->
                if (guide.userId != userId) {
                    return@write validationFailure(ValidationCodes.MISMATCH, "userId")
                }
                guide.validate().flatMap { valid ->
                    db.transact {
                        val dao = db.weeklyRunGuideDao()
                        dao.merge(valid.toEntity())
                        stageOutbox?.guide(db, userId, valid.weekStart)
                        DomainResult.Success(checkNotNull(dao.get(userId.toString(), valid.weekStart)).toDomain())
                    }
                }
            }

        override suspend fun addRecognizedRuns(
            weekStart: LocalDate,
            runIds: Set<Id>,
        ): DomainResult<WeeklyRunGuide> =
            databases.write { db, userId ->
                db.transact {
                    val dao = db.weeklyRunGuideDao()
                    val week = weekStart.monday()
                    if (dao.get(userId.toString(), week) == null) {
                        return@transact DomainResult.Failure(DomainError.Conflict(GUIDE_NOT_FOUND))
                    }
                    dao.addRecognizedRuns(userId.toString(), week, runIds.map { it.toString() }.toSet())
                    stageOutbox?.guide(db, userId, week)
                    DomainResult.Success(checkNotNull(dao.get(userId.toString(), week)).toDomain())
                }
            }

        companion object {
            const val GUIDE_NOT_FOUND = "WEEKLY_RUN_GUIDE_NOT_FOUND"
        }
    }

private fun LocalDate.monday(): LocalDate = with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
