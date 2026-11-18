package com.learnrun.core.data.engagement

import android.util.Log
import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.engagement.room.StreakStateEntity
import com.learnrun.core.data.repository.observeAccount
import com.learnrun.core.data.repository.write
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.engagement.EvaluateReason
import com.learnrun.core.domain.engagement.StreakRepository
import com.learnrun.core.domain.engagement.StreakSummary
import com.learnrun.core.domain.engagement.StreakWeek
import com.learnrun.core.domain.engagement.StreakWeekState
import com.learnrun.core.domain.engagement.StreakWeekSyncState
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunCalendar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** 012 연속 기록 조회·판정(FR-006~FR-012, FR-025). 화면은 [observe]로 계산된 값만 읽는다. */
@Singleton
class DefaultStreakRepository
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val evaluator: StreakEvaluator,
        private val clock: Clock,
    ) : StreakRepository {
        override fun observe(): Flow<StreakSummary> =
            databases
                .observeAccount(flowOf(empty())) { db, userId ->
                    db.streakDao().observeState(userId.toString()).map { it?.toSummary() ?: empty() }
                }.distinctUntilChanged()

        override suspend fun evaluateNow(reason: EvaluateReason) {
            databases.write { db, userId ->
                evaluator.evaluate(db, userId)
                DomainResult.Success(Unit)
            }
        }

        override suspend fun markGoalCardShown(week: java.time.LocalDate) {
            databases.write { db, userId ->
                db.streakDao().state(userId.toString())?.let { db.streakDao().upsertState(it.copy(goalCardShownWeek = week)) }
                DomainResult.Success(Unit)
            }
        }

        private fun empty(): StreakSummary {
            val week = RunCalendar.belongingWeekOf(RunCalendar.localDateOf(clock.now(), clock.zoneId()))
            return StreakSummary(0, 0, 0, null, week, thisWeekSuccess = false, goalCardPending = false)
        }
    }

internal fun StreakStateEntity.toSummary(): StreakSummary {
    val success = thisWeekFrequency?.let { thisWeekCompleted >= it } ?: false
    return StreakSummary(
        currentStreak = currentStreak,
        bestStreak = bestStreak,
        thisWeekCompleted = thisWeekCompleted,
        thisWeekFrequency = thisWeekFrequency,
        thisWeekStart = thisWeekStart,
        thisWeekSuccess = success,
        goalCardPending = success && goalCardShownWeek != thisWeekStart,
    )
}

/**
 * 주 결과를 올리고 서버 결과를 받는다(research R3, T041). 012 동기화 두 번째 단계다.
 * - 보낼 주: PENDING·PENDING_SERVER. RUNS_NOT_SYNCED면 PENDING_SERVER로 두고 다음 run 동기화 뒤 다시 보낸다.
 * - 받은 주는 실패→성공, 완료 수 max, 상태 max로만 합친다. 최고 기록은 max다. 새 기기 복원도 이 경로다.
 * - 마지막에 판정을 다시 돌려 현재 연속 수를 맞춘다.
 */
class StreakSyncPart
    @Inject
    constructor(
        private val api: EngagementApi,
        private val evaluator: StreakEvaluator,
    ) : EngagementSyncPart {
        override val order = EngagementSyncOrder.STREAK_WEEKS

        override suspend fun sync(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            push(db, userId)
            pull(db, userId)
            evaluator.evaluate(db, userId)
        }

        private suspend fun push(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            val dao = db.streakDao()
            val uid = userId.toString()
            val pending = dao.unsyncedWeeks(uid).map { it.toDomain() }
            val state = dao.state(uid)
            if (pending.isEmpty() && state?.bestPending != true) return
            val response =
                api.syncStreakWeeks(
                    StreakWeekBatchDto(UUID.randomUUID(), pending.take(MAX_WEEKS).map { it.toDto() }, state?.bestStreak ?: 0),
                )
            val body = response.body()
            if (!response.isSuccessful || body == null) {
                Log.w(TAG, "streak-weeks:sync ${response.code()}")
                return
            }
            db.withTransaction {
                val local = dao.weeks(uid).associateBy { it.weekStart }
                body.results.forEach { result ->
                    val week = local[result.weekStart]?.toDomain() ?: return@forEach
                    val next =
                        when (result.outcome) {
                            RUNS_NOT_SYNCED -> week.copy(syncState = StreakWeekSyncState.PENDING_SERVER)
                            else -> result.stored?.let { merge(week, it) } ?: week.copy(syncState = StreakWeekSyncState.SYNCED)
                        }
                    dao.upsertWeeks(listOf(next.toEntity(uid)))
                }
                dao.state(uid)?.let { dao.upsertState(it.copy(bestStreak = maxOf(it.bestStreak, body.bestStreak), bestPending = false)) }
            }
        }

        private suspend fun pull(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            val dao = db.streakDao()
            val uid = userId.toString()
            val cursors = db.syncCursorDao()
            var cursor = cursors.get(uid, STREAM)?.cursor
            repeat(MAX_PAGES) {
                val response = api.listStreakWeeks(cursor)
                if (response.code() == GONE) {
                    cursors.delete(uid, STREAM)
                    cursor = null
                    return@repeat
                }
                val page = response.body()
                if (!response.isSuccessful || page == null) {
                    Log.w(TAG, "streak-weeks ${response.code()}")
                    return
                }
                db.withTransaction {
                    val local = dao.weeks(uid).associateBy { it.weekStart }
                    val merged =
                        page.items.map { stored ->
                            val mine = local[stored.weekStart]?.toDomain()
                            if (mine ==
                                null
                            ) {
                                stored.toDomain()
                            } else {
                                merge(mine, stored, keepPending = mine.syncState != StreakWeekSyncState.SYNCED)
                            }
                        }
                    if (merged.isNotEmpty()) dao.upsertWeeks(merged.map { it.toEntity(uid) })
                    val state = dao.state(uid)
                    if (state == null) {
                        dao.upsertState(newState(uid, page.bestStreak))
                    } else if (page.bestStreak > state.bestStreak) {
                        dao.upsertState(state.copy(bestStreak = page.bestStreak))
                    }
                    cursors.upsert(SyncCursorEntity(uid, STREAM, page.nextCursor, null))
                }
                cursor = page.nextCursor
                if (!page.hasMore) return
            }
        }

        private fun newState(
            uid: String,
            best: Int,
        ) = StreakStateEntity(uid, 0, best, null, null, java.time.LocalDate.EPOCH, 0, null, null, Instant.EPOCH, bestPending = false)

        // 실패→성공, 완료 수 max, 상태 max로만 합친다. 마감·시간대·빈도는 먼저 정한 값을 둔다.
        private fun merge(
            mine: StreakWeek,
            stored: StreakWeekStoredDto,
            keepPending: Boolean = false,
        ): StreakWeek {
            val serverState = StreakWeekState.valueOf(stored.state)
            val state = maxOf(mine.state, serverState)
            val success =
                when {
                    mine.success == true || stored.success == true -> true
                    state == StreakWeekState.OPEN -> null
                    else -> false
                }
            return mine.copy(
                completedCount = maxOf(mine.completedCount, stored.completedCount),
                success = success,
                state = state,
                evaluatedAt = mine.evaluatedAt ?: stored.evaluatedAt,
                syncState = if (keepPending) mine.syncState else StreakWeekSyncState.SYNCED,
            )
        }

        private fun StreakWeek.toDto() =
            StreakWeekDto(weekStart, weeklyFrequency, completedCount, success, state.name, zoneId.id, closesAt, evaluatedAt)

        private fun StreakWeekStoredDto.toDomain() =
            StreakWeek(
                weekStart = weekStart,
                weeklyFrequency = weeklyFrequency,
                completedCount = completedCount,
                success = success,
                state = StreakWeekState.valueOf(state),
                zoneId = ZoneId.of(zoneId),
                closesAt = closesAt,
                evaluatedAt = evaluatedAt,
                syncState = StreakWeekSyncState.SYNCED,
            )

        private companion object {
            const val TAG = "StreakSync"
            const val STREAM = "engagement_streak_weeks"
            const val RUNS_NOT_SYNCED = "RUNS_NOT_SYNCED"
            const val GONE = 410
            const val MAX_PAGES = 50
            const val MAX_WEEKS = 100
        }
    }
