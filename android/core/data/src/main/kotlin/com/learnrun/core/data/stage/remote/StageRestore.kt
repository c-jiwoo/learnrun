package com.learnrun.core.data.stage.remote

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.repository.transact
import com.learnrun.core.data.stage.room.toEntity
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainError
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.stage.WeekCalendar
import java.time.LocalDate
import java.time.ZoneOffset
import javax.inject.Inject

/** 로그인 복원 전용 연결. 전송과 별개로 사다리 → foundation·run → 주간 안내 순서를 지킨다. */
class StageRestore
    @Inject
    constructor(
        private val api: StageApi,
        private val databases: UserDatabaseProvider,
        private val clock: Clock,
    ) {
        suspend fun ladders(
            db: LearnRunDatabase,
            userId: Id,
        ): DomainResult<Unit> {
            if (!opened(db, userId)) return unauthenticated()
            db
                .transact {
                    if (!opened(db, userId)) return@transact unauthenticated()
                    db.syncCursorDao().delete(userId.toString(), STREAM_RESTORED)
                    DomainResult.Success(Unit)
                }.let { if (it is DomainResult.Failure) return it }
            val page =
                when (val response = apiCall { api.listLadders() }) {
                    is DomainResult.Failure -> return response
                    is DomainResult.Success -> response.value
                }
            val decoded =
                page.items.map {
                    when (val result = it.toDomain(userId)) {
                        is DomainResult.Failure -> return result
                        is DomainResult.Success -> result.value
                    }
                }
            if (!opened(db, userId)) return unauthenticated()
            return db.transact {
                if (!opened(db, userId)) return@transact unauthenticated()
                // KEEP_LOCAL: 로컬 예약·단계 변경을 서버의 이전 응답으로 덮지 않는다.
                val pending = db.outboxDao().countByKind(OutboxKind.FOUNDATION) > 0
                for (ladder in decoded) {
                    val local = db.stageLadderDao().get(ladder.id.toString())
                    if (local == null || (!pending && local.revision > 0 && local.revision <= ladder.revision)) {
                        db.stageLadderDao().restore(ladder.toEntity())
                    }
                }
                DomainResult.Success(Unit)
            }
        }

        suspend fun guides(
            db: LearnRunDatabase,
            userId: Id,
        ): DomainResult<Unit> {
            if (!opened(db, userId)) return unauthenticated()
            val ladders = db.stageLadderDao().list(userId.toString())
            val state = db.stageDao().getStage(userId.toString())
            if (state != null && ladders.none { it.id == state.ladderId }) {
                return DomainResult.Failure(DomainError.Unavailable())
            }
            // 첫 사다리 적용 주 이전에는 스테이지 완료 수가 없다. 저장된 적용 주를 우선한다.
            val initialWeek =
                db
                    .stageDao()
                    .listReservations(userId.toString())
                    .filter { it.boundary.name == "INITIAL_SELECTION" }
                    .mapNotNull { it.appliedWeek }
                    .minOrNull()
            val first =
                initialWeek ?: ladders.minOfOrNull {
                    // 사다리 wire에는 생성 당시 시간대가 없다. UTC 양쪽 주까지 포함한다.
                    WeekCalendar.weekOf(it.appliedAt, ZoneOffset.UTC).minusWeeks(1)
                }
            val last = WeekCalendar.weekOf(clock.now(), clock.zoneId()).plusWeeks(1)
            if (first != null) {
                var from: LocalDate = first
                while (from <= last) {
                    val to = minOf(from.plusWeeks(MAX_WEEKS - 1), last)
                    restoreRange(db, userId, from, to).let { if (it is DomainResult.Failure) return it }
                    from = to.plusWeeks(1)
                }
            }
            if (!opened(db, userId)) return unauthenticated()
            return db.transact {
                if (!opened(db, userId)) return@transact unauthenticated()
                db.syncCursorDao().upsert(SyncCursorEntity(userId.toString(), STREAM_RESTORED, null, null))
                DomainResult.Success(Unit)
            }
        }

        private suspend fun restoreRange(
            db: LearnRunDatabase,
            userId: Id,
            from: LocalDate,
            to: LocalDate,
        ): DomainResult<Unit> {
            if (!opened(db, userId)) return unauthenticated()
            val page =
                when (val result = apiCall { api.listWeeklyGuides(from, to) }) {
                    is DomainResult.Failure -> return result
                    is DomainResult.Success -> result.value
                }
            val decoded =
                page.items.map {
                    if (it.weekStart !in from..to) return DomainResult.Failure(DomainError.Validation("STAGE_RESTORE_RANGE"))
                    when (val result = it.toDomain(userId)) {
                        is DomainResult.Failure -> return result
                        is DomainResult.Success -> result.value
                    }
                }
            if (!opened(db, userId)) return unauthenticated()
            return db.transact {
                if (!opened(db, userId)) return@transact unauthenticated()
                decoded.forEach { db.weeklyRunGuideDao().restore(it.toEntity()) }
                DomainResult.Success(Unit)
            }
        }

        private fun opened(
            db: LearnRunDatabase,
            userId: Id,
        ): Boolean = databases.current.value?.let { it.database === db && it.userId == userId } == true

        private fun unauthenticated() = DomainResult.Failure(DomainError.Unauthenticated)

        companion object {
            const val STREAM_RESTORED = "stage_restored"
            private const val MAX_WEEKS = 53L
        }
    }
