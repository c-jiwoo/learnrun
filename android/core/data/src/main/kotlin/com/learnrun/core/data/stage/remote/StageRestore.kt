package com.learnrun.core.data.stage.remote

import android.util.Log
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.db.mapper.toDomain
import com.learnrun.core.data.db.mapper.toEntity
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.apiCall
import com.learnrun.core.data.network.dto.FoundationStateDto
import com.learnrun.core.data.network.dto.toDomain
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
                        // 여정 사다리와 짝인 로컬 Journey가 있으면 사다리 쪽 값(종류·고정값·여정 목표·단계 수)을 같이 맞춘다.
                        val journey = ladder.journeyId?.let { db.journeyDao().getJourney(it.toString()) }?.toDomain()
                        val aligned = journey?.takeIf { it.ladderId == ladder.id }?.alignedTo(ladder)
                        if (aligned != null && aligned != journey) db.journeyDao().upsertJourneys(listOf(aligned.toEntity()))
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
            journeys(db, userId).let { if (it is DomainResult.Failure) return it }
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

        /**
         * 사다리와 001 Journey를 함께 맞춘다. foundation 복원이 보내지 않은 로컬 변경 때문에 건너뛰었으면(KEEP_LOCAL) 서버 Journey가
         * 들어오지 않아 사다리만 남는다. 그때 로컬에 없는 서버 Journey를 넣되, 로컬 진행 중 여정이 있으면 진행 중 Journey는 넣지 않는다.
         * 서버 Journey의 사다리가 로컬에 없거나 그 사다리의 journeyId가 다르면(짝 없음) 다시 해도 결과가 같으므로 그 Journey만 건너뛰고
         * 복원은 계속한다. 다만 지금 stage(로컬 또는 서버 snapshot)가 가리키는 여정이 짝 없음이면 홈·다음 목표에서 여정이 비어 보이므로
         * 복원을 끝내지 않고 다음에 다시 한다. 건너뛴 Journey를 다시 넣는 다른 경로는 없다.
         */
        private suspend fun journeys(
            db: LearnRunDatabase,
            userId: Id,
        ): DomainResult<Unit> {
            val cursor =
                db.syncCursorDao().get(userId.toString(), StageSyncHandler.FOUNDATION_STATE)?.cursor
                    ?: return DomainResult.Success(Unit)
            val remote =
                runCatching { NetworkJson.json.decodeFromString(FoundationStateDto.serializer(), cursor) }.getOrNull()
                    ?: return DomainResult.Failure(DomainError.Unavailable())
            val snapshot =
                when (val decoded = remote.toDomain(userId)) {
                    is DomainResult.Failure -> return decoded
                    is DomainResult.Success -> decoded.value
                }
            val journeys = snapshot.journeys
            if (journeys.isEmpty()) return DomainResult.Success(Unit)
            if (!opened(db, userId)) return unauthenticated()
            return db.transact {
                if (!opened(db, userId)) return@transact unauthenticated()
                val local = db.journeyDao().listJourneys(userId.toString())
                val (paired, unpaired) =
                    journeys.partition { journey ->
                        db.stageLadderDao().get(journey.ladderId.toString())?.journeyId == journey.id.toString()
                    }
                if (unpaired.isNotEmpty()) {
                    val current =
                        setOfNotNull(
                            db.stageDao().getStage(userId.toString())?.journeyId,
                            snapshot.stage?.journeyId?.toString(),
                        )
                    if (unpaired.any { it.id.toString() in current }) {
                        Log.w(TAG, "restore waits: current journey has no matching ladder")
                        return@transact DomainResult.Failure(DomainError.Unavailable())
                    }
                    Log.w(TAG, "restore skipped ${unpaired.size} journey(s) without a matching ladder")
                }
                val active = local.any { it.endedAt == null }
                val missing =
                    paired.filter { journey ->
                        local.none { it.id == journey.id.toString() } && (journey.endedAt != null || !active)
                    }
                if (missing.isNotEmpty()) db.journeyDao().upsertJourneys(missing.map { it.toEntity() })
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
            private const val TAG = "StageRestore"
            private const val MAX_WEEKS = 53L
        }
    }
