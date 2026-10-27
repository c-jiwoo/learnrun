package com.learnrun.core.data.records

import android.util.Log
import androidx.room.withTransaction
import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.UserDatabaseProvider
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.NetworkJson
import com.learnrun.core.data.network.dto.ErrorDto
import com.learnrun.core.data.sync.SyncBackoff
import com.learnrun.core.data.sync.SyncScheduler
import com.learnrun.core.data.sync.retryAfterOf
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.records.WeightRecordSource
import java.io.IOException
import java.time.Duration
import java.time.ZoneId
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

/** 체중 실패는 이정표 전송과 분리한다. 승인 원본을 받은 뒤에만 해당 outbox를 지운다. */
class WeightRecordsSync
    @Inject
    constructor(
        private val databases: UserDatabaseProvider,
        private val api: WeightApi,
        private val clock: Clock,
        private val scheduler: SyncScheduler,
        private val profile: WeightCurrentProfileUpdater,
    ) {
        suspend fun run(
            db: LearnRunDatabase,
            userId: Id,
        ) {
            val opened = databases.current.value ?: return
            if (opened.database !== db || opened.userId != userId) return

            fun active() = databases.current.value === opened
            val owner = userId.toString()
            val accountApi = (api as? AccountScopedWeightApi)?.forAccount(userId) ?: api
            val acknowledged = mutableMapOf<String, String>()
            try {
                val queued = db.outboxDao().listAll().filter { it.userId == owner && it.kind == OutboxKind.WEIGHT }
                for (row in queued) {
                    if (!active()) return
                    if (row.state == SyncState.CONFLICT) continue
                    val due = row.nextAttemptAt
                    if (due != null && due > clock.now()) {
                        scheduler.enqueue(userId, Duration.between(clock.now(), due))
                        continue
                    }
                    val mutation =
                        try {
                            NetworkJson.json.decodeFromString(WeightMutationDto.serializer(), row.payload)
                        } catch (_: Exception) {
                            // 로컬 원문 디코딩만 격리한다. 전송·응답 오류는 기존 재시도 경로로 보낸다.
                            databases.withOpened(opened) {
                                db.withTransaction {
                                    db.outboxDao().updateState(
                                        row.mutationId,
                                        SyncState.CONFLICT,
                                        row.attempts + 1,
                                        null,
                                        "INVALID_LOCAL_PAYLOAD",
                                    )
                                    db.weightRecordDao().get(owner, row.entityId)?.let {
                                        db.weightRecordDao().update(it.copy(syncState = SyncState.CONFLICT))
                                    }
                                    Unit
                                }
                            } ?: return
                            continue
                        }
                    val response =
                        try {
                            accountApi.sync(WeightBatchDto(listOf(mutation)))
                        } catch (e: IOException) {
                            if (!active()) return
                            val delay = SyncBackoff().delayFor(row.attempts + 1, null, offline = true)
                            databases.withOpened(opened) {
                                db.withTransaction {
                                    db.outboxDao().updateState(
                                        row.mutationId,
                                        SyncState.RETRY,
                                        row.attempts + 1,
                                        clock.now().plus(delay),
                                        "OFFLINE",
                                    )
                                    db
                                        .weightRecordDao()
                                        .get(
                                            owner,
                                            row.entityId,
                                        )?.let { db.weightRecordDao().update(it.copy(syncState = SyncState.RETRY)) }
                                    Unit
                                }
                            } ?: return
                            scheduler.enqueue(userId, delay)
                            return
                        }
                    if (!active()) return
                    val result = response.body()?.results?.singleOrNull { it.mutationId == mutation.mutationId }
                    if (response.isSuccessful && result?.status in setOf("APPLIED", "DUPLICATE")) {
                        acknowledged[row.mutationId] = checkNotNull(result).entityId.toString()
                        // HC 원본을 찾는 재스캔은 한 번만 시작하고, 중단 뒤에는 저장한 cursor부터 잇는다.
                        databases.withOpened(opened) {
                            db.withTransaction {
                                val cursors = db.syncCursorDao()
                                if (cursors.get(owner, RESCAN_STREAM) == null) {
                                    cursors.upsert(SyncCursorEntity(owner, RESCAN_STREAM, null, null))
                                    cursors.delete(owner, STREAM)
                                }
                            }
                        } ?: return
                    } else {
                        val code =
                            result?.error?.error?.code ?: response.errorBody()?.string()?.let {
                                runCatching {
                                    NetworkJson.json
                                        .decodeFromString(ErrorDto.serializer(), it)
                                        .error.code
                                }.getOrNull()
                            } ?: "HTTP_${response.code()}"
                        val retryable =
                            if (!response.isSuccessful) {
                                response.code() in setOf(401, 403, 429) || response.code() >= 500
                            } else {
                                result?.status !in setOf("REJECTED", "CONFLICT")
                            }
                        val delay = SyncBackoff().delayFor(row.attempts + 1, retryAfterOf(response.headers()["Retry-After"], clock.now()))
                        databases.withOpened(opened) {
                            db.withTransaction {
                                db.outboxDao().updateState(
                                    row.mutationId,
                                    if (retryable) SyncState.RETRY else SyncState.CONFLICT,
                                    row.attempts + 1,
                                    if (retryable) clock.now().plus(delay) else null,
                                    code,
                                )
                                db.weightRecordDao().get(owner, row.entityId)?.let {
                                    db.weightRecordDao().update(it.copy(syncState = if (retryable) SyncState.RETRY else SyncState.CONFLICT))
                                }
                                Unit
                            }
                        } ?: return
                        if (retryable) {
                            scheduler.enqueue(userId, delay)
                            return
                        }
                    }
                }
                var cursor = db.syncCursorDao().get(owner, STREAM)?.cursor
                repeat(100) {
                    if (!active()) return
                    val response = accountApi.list(cursor)
                    if (!active()) return
                    if (response.code() == 410) {
                        databases.withOpened(opened) { db.syncCursorDao().delete(owner, STREAM) } ?: return
                        cursor = null
                        return@repeat
                    }
                    val page = response.body()
                    if (!response.isSuccessful || page == null) {
                        scheduler.enqueue(userId, SyncBackoff().delayFor(1, retryAfterOf(response.headers()["Retry-After"], clock.now())))
                        return
                    }
                    databases.withOpened(opened) {
                        db.withTransaction {
                            val pending = db.outboxDao().listAll().filter { it.userId == owner && it.kind == OutboxKind.WEIGHT }
                            for (dto in page.items) {
                                check(dto.userId.toString() == owner) { "weight owner mismatch" }
                                val dao = db.weightRecordDao()
                                val sameId = dao.get(owner, dto.id.toString())
                                val sameExternal =
                                    if (dto.source == WeightRecordSource.HEALTH_CONNECT) {
                                        dao.healthConnectRecord(owner, checkNotNull(dto.externalRecordId))
                                    } else {
                                        null
                                    }
                                val local = sameId ?: sameExternal
                                val unsent = pending.filter { it.entityId == local?.id }
                                val accepted = unsent.filter { acknowledged[it.mutationId] == dto.id.toString() }
                                // 미전송·거절 원본은 보존한다. 승인된 HC 중복만 서버 원본으로 바꾼다.
                                if (unsent.any { it !in accepted }) continue
                                if (sameId != null && sameExternal != null && sameId.id != sameExternal.id) {
                                    error("weight identity collision")
                                }
                                val canonical =
                                    WeightRecordEntity(
                                        dto.id.toString(),
                                        owner,
                                        dto.measuredAt,
                                        ZoneId.of(dto.zoneId),
                                        dto.localDate,
                                        dto.weightKg,
                                        dto.source,
                                        dto.entryPoint,
                                        dto.externalRecordId,
                                        dto.createdAt,
                                        dto.revision,
                                        dto.updatedAt,
                                        null,
                                        SyncState.SYNCED,
                                    )
                                if (local != null && local.id != canonical.id) dao.delete(owner, local.id)
                                if (sameId == null) dao.insert(canonical) else dao.update(canonical)
                                accepted.forEach { db.outboxDao().delete(it.mutationId) }
                            }
                            profile.update(db, userId)
                            db.syncCursorDao().upsert(SyncCursorEntity(owner, STREAM, page.nextCursor, null))
                            if (!page.hasMore) db.syncCursorDao().delete(owner, RESCAN_STREAM)
                        }
                    } ?: return
                    cursor = page.nextCursor
                    if (!page.hasMore) {
                        val followup =
                            db.outboxDao().listAll().filter {
                                it.userId == owner && it.kind in setOf(OutboxKind.WEIGHT, OutboxKind.PROFILE) &&
                                    it.state != SyncState.CONFLICT
                            }
                        // 즉시 KEEP에 흡수되지 않되 기존 Retry-After보다 먼저 반복 실행하지 않는다.
                        val next = followup.minOfOrNull { it.nextAttemptAt ?: clock.now().plusSeconds(1) }
                        if (next != null && active()) {
                            scheduler.enqueue(userId, maxOf(Duration.ofSeconds(1), Duration.between(clock.now(), next)))
                        }
                        return
                    }
                }
                scheduler.enqueue(userId, Duration.ofMinutes(1))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("RecordsSync", "weight sync unavailable: ${e.javaClass.simpleName}")
                if (active()) scheduler.enqueue(userId, Duration.ofMinutes(1))
            }
        }

        companion object {
            const val STREAM = "weights"
            private const val RESCAN_STREAM = "weights_rescan"
        }
    }
