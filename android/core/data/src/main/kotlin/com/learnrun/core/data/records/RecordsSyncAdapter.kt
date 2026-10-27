package com.learnrun.core.data.records

import android.util.Log
import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.sync.SyncBackoff
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.data.sync.SyncStep
import com.learnrun.core.data.sync.retryAfterOf
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import java.time.Duration
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/** 001 run 전송·수신 뒤 실행한다. 체중·이정표 실패는 각각 처리한다. */
class RecordsSyncAdapter
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val api: MilestoneApi,
        private val clock: Clock,
        private val scheduler: SyncScheduler,
        private val weights: WeightRecordsSync? = null,
    ) : SyncStep {
        override suspend fun run(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            val opened = databases.current.value ?: return
            if (opened.database !== db || opened.userId != userId) return

            weights?.run(db, userId)
            if (databases.current.value !== opened) return

            fun active() = databases.current.value === opened
            try {
                val rows = db.outboxDao().listAll().filter { it.kind == OutboxKind.MILESTONE && it.userId == userId.toString() }
                for (row in rows) {
                    if (!active()) return
                    if (row.state == SyncState.CONFLICT) continue
                    if (row.nextAttemptAt?.isAfter(clock.now()) == true) {
                        scheduler.enqueue(userId, Duration.between(clock.now(), row.nextAttemptAt))
                        return
                    }
                    val mutation = NetworkJson.json.decodeFromString(MilestoneMutationDto.serializer(), row.payload)
                    val response = api.sync(MilestoneBatchDto(listOf(mutation)))
                    if (!active()) return
                    val result = response.body()?.results?.singleOrNull { it.mutationId == mutation.mutationId }
                    if (response.isSuccessful && result?.status in setOf("APPLIED", "DUPLICATE")) {
                        db.withTransaction {
                            db.outboxDao().delete(row.mutationId)
                            // BatchResult에는 canonical 본문이 없다. 이전 cursor보다 오래된 first-wins 행도 다시 받는다.
                            db.syncCursorDao().delete(userId.toString(), STREAM)
                        }
                    } else {
                        val code =
                            result?.error?.error?.code ?: response.errorBody()?.string()?.let { text ->
                                runCatching {
                                    NetworkJson.json
                                        .decodeFromString(ErrorDto.serializer(), text)
                                        .error.code
                                }.getOrNull()
                            } ?: "HTTP_${response.code()}"
                        val retryable =
                            when {
                                code == "RUN_NOT_SYNCED" -> true
                                !response.isSuccessful -> response.code() in setOf(401, 403, 429) || response.code() >= 500
                                else -> result?.status !in setOf("REJECTED", "CONFLICT")
                            }
                        retry(db, userId, row, code, retryAfterOf(response.headers()["Retry-After"], clock.now()), retryable)
                        return
                    }
                }
                var cursor = db.syncCursorDao().get(userId.toString(), STREAM)?.cursor
                repeat(100) {
                    if (!active()) return
                    val response = api.list(cursor)
                    if (!active()) return
                    if (response.code() == 410) {
                        db.syncCursorDao().delete(userId.toString(), STREAM)
                        cursor = null
                        return@repeat
                    }
                    val page = response.body()
                    if (!response.isSuccessful || page == null) {
                        scheduler.enqueue(userId, Duration.ofMinutes(1))
                        return
                    }
                    db.withTransaction {
                        val pending =
                            db
                                .outboxDao()
                                .listAll()
                                .filter { it.kind == OutboxKind.MILESTONE && it.userId == userId.toString() }
                                .map { NetworkJson.json.decodeFromString(MilestoneMutationDto.serializer(), it.payload) }
                        for (dto in page.items) {
                            val run = db.runDao().getRun(dto.runId.toString())
                            check(run?.userId == userId.toString()) { "milestone run not available" }
                            val dao = db.distanceMilestoneDao()
                            val local = dao.get(userId.toString(), dto.targetKey)
                            val unsent = pending.any { (it.targetKey ?: it.create?.targetKey) == dto.targetKey }
                            val celebration = dto.celebratedAt ?: local?.celebratedAt.takeIf { unsent }
                            val row =
                                DistanceMilestoneEntity(
                                    dto.id.toString(),
                                    userId.toString(),
                                    dto.targetKey,
                                    dto.catalogVersion,
                                    dto.runId.toString(),
                                    dto.cumulativeBeforeMeters,
                                    dto.cumulativeAfterMeters,
                                    dto.reachedAt,
                                    celebration,
                                    dto.revision,
                                    dto.updatedAt,
                                    null,
                                    if (unsent) SyncState.PENDING else SyncState.SYNCED,
                                )
                            if (local != null && local.id != row.id) dao.delete(local.id)
                            if (local?.id == row.id) dao.update(row) else dao.insert(row)
                        }
                        db.syncCursorDao().upsert(SyncCursorEntity(userId.toString(), STREAM, page.nextCursor, null))
                    }
                    cursor = page.nextCursor
                    if (!page.hasMore) {
                        // 새 행은 run 전송부터 다시 시작한다. 실행 중인 immediate KEEP과 다른
                        // retry 작업으로 예약해야 현재 worker가 끝나도 요청이 남는다.
                        val pending =
                            db.outboxDao().listAll().any {
                                it.kind == OutboxKind.MILESTONE && it.userId == userId.toString() && it.state != SyncState.CONFLICT
                            }
                        if (pending) {
                            scheduler.enqueue(userId, Duration.ofSeconds(1))
                        }
                        return
                    }
                }
                scheduler.enqueue(userId, Duration.ofMinutes(1))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("RecordsSync", "milestone sync unavailable: ${e.javaClass.simpleName}")
                if (active()) scheduler.enqueue(userId, Duration.ofMinutes(1))
            }
        }

        private suspend fun retry(
            db: LearnRunDatabase,
            userId: Id,
            row: OutboxEntity,
            code: String,
            retryAfter: Duration?,
            retryable: Boolean,
        ) {
            val delay = SyncBackoff().delayFor(row.attempts + 1, retryAfter)
            db.outboxDao().updateState(
                row.mutationId,
                if (retryable) SyncState.RETRY else SyncState.CONFLICT,
                row.attempts + 1,
                if (retryable) clock.now().plus(delay) else null,
                code,
            )
            if (retryable) scheduler.enqueue(userId, delay)
        }

        companion object {
            const val STREAM = "distance_milestones"
        }
    }
