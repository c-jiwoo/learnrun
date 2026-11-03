package com.learnrun.core.data.sync

import com.learnrun.core.data.db.LearnRunDatabase
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.data.network.dto.RunDto
import com.learnrun.core.data.network.dto.RunPageDto
import com.learnrun.core.data.network.dto.RunSection
import com.learnrun.core.data.network.dto.toDomain
import com.learnrun.core.data.repository.bump
import com.learnrun.core.data.repository.localRevision
import com.learnrun.core.data.repository.transact
import com.learnrun.core.domain.common.Clock
import com.learnrun.core.domain.common.DomainResult
import com.learnrun.core.domain.common.SystemClock
import com.learnrun.core.domain.common.getOrNull
import com.learnrun.core.domain.model.Id
import com.learnrun.core.domain.model.RunId
import com.learnrun.core.domain.model.run.SyncState
import java.time.Duration
import java.time.Instant
import java.util.logging.Logger
import com.learnrun.core.data.db.mapper.toDomain as toRecord

/** 다른 기기에서 완료된 run을 처음 저장했을 때 부른다. RunRepositoryImpl.notifyRestoredCompleted를 잇는다. */
fun interface RestoredRunListener {
    suspend fun onRestoredCompleted(runId: RunId)
}

/** GET /me/runs 한 페이지 결과. */
internal sealed interface RunPageResult {
    class Loaded(
        val page: RunPageDto,
    ) : RunPageResult

    data object CursorExpired : RunPageResult

    data object Failed : RunPageResult
}

/** 이번 pull 결과. [resent]면 병합한 영역을 새 mutation으로 넣었으니 run 전송을 한 번 더 한다. */
internal data class PullResult(
    val resent: Boolean,
    val failed: Boolean,
)

/**
 * 서버 run 변경분을 cursor로 받아 Room에 반영한다(T115, openapi GET /me/runs, data-model 16절).
 * - 페이지마다 반영과 cursor 갱신을 한 트랜잭션에 넣는다. 410 CURSOR_EXPIRED면 처음부터 다시 받되 로컬 기록은 지우지 않는다.
 * - 반영하지 못한 run(읽을 수 없는 서버 값, 병합 결과 검증 실패)이 있으면 그 페이지 cursor를 올리지 않는다.
 *   뒤 페이지는 계속 반영하고, 다음 pull은 그 페이지부터 다시 받는다. 이미 반영한 run은 같은 값이라 다시 써도 바뀌지 않는다.
 * - 안 보낸 outbox가 없으면 서버 값을 그대로 쓴다. 있으면 서버가 앞선 영역과 409를 받은 영역을 [ConflictMerger]로 합친다.
 *   합친 영역의 기존 행(409 원문 포함)은 지우고, 서버와 다른 값만 새 mutationId로 다시 넣는다(openapi Failure: 병합 뒤 새 mutationId).
 *   서버가 앞서지 않은 영역의 안 보낸 행은 그대로 둔다.
 * - 완료된 run을 처음 저장하면 커밋 뒤 [RestoredRunListener]를 한 번 부른다.
 * - 서버가 만료로 표시한 미종료 run(T179)은 [dropExpiredRun]으로 정리한다.
 */
internal class ChangePuller(
    private val outbox: OutboxWriter,
    private val clock: Clock = SystemClock,
    private val listener: RestoredRunListener,
) {
    suspend fun pull(
        db: LearnRunDatabase,
        userId: Id,
        fetch: suspend (cursor: String?) -> RunPageResult,
    ): PullResult {
        val cursors = db.syncCursorDao()
        var cursor = cursors.get(userId.toString(), SyncCursorEntity.STREAM_RUNS)?.cursor
        // 411: 서버 규칙 수정은 run revision을 올리지 않는다. 기존 cursor 뒤만 읽으면 거절됐던 기록을 영영 다시 병합하지 못한다.
        // 재거절된 새 mutation도 같은 기록이므로 복구 시각은 outbox 행이 아닌 run별로 보관한다.
        val recoveryStreams =
            db
                .outboxDao()
                .listHeaders()
                .filter {
                    it.kind == OutboxKind.RUN && it.section == OutboxSections.TRACKING &&
                        it.state == SyncState.CONFLICT && it.lastError == "CONFLICT:INVALID_TRANSITION"
                }.map { "tracking-recovery:${it.entityId}" }
                .distinct()
        val now = clock.now()
        val recoveryDue =
            recoveryStreams.any { stream ->
                val nextAttempt = cursors.get(userId.toString(), stream)?.cursor?.let(Instant::parse)
                nextAttempt == null || !now.isBefore(nextAttempt)
            }
        if (recoveryDue) {
            db.transact {
                // 전체 조회에 포함되는 현재 충돌 기록의 재조회 시각을 함께 남긴다.
                recoveryStreams.forEach { stream ->
                    cursors.upsert(SyncCursorEntity(userId.toString(), stream, now.plus(RECOVERY_COOLDOWN).toString(), null))
                }
                DomainResult.Success(Unit)
            }
            cursor = null
        }
        var restarted = false
        var resent = false
        // 반영하지 못한 run이 나온 뒤로는 cursor를 저장하지 않는다. 다음 pull이 그 페이지부터 다시 받는다.
        var held = false
        while (true) {
            when (val result = fetch(cursor)) {
                RunPageResult.Failed -> {
                    return PullResult(resent, failed = true)
                }

                RunPageResult.CursorExpired -> {
                    // 처음부터 받은 cursor도 만료라면 더 돌지 않는다.
                    if (restarted || cursor == null) return PullResult(resent, failed = true)
                    restarted = true
                    cursor = null
                }

                is RunPageResult.Loaded -> {
                    val page = result.page
                    // 다른 계정 응답(계정 전환 중 늦게 온 응답 등)은 이 계정 DB에 하나도 쓰지 않고 cursor도 남기지 않는다.
                    if (page.items.any { it.userId != userId.value }) {
                        // 출입구 검사(AuthInterceptor)가 막으므로 오면 안 되는 응답이다. 다음 pull은 이 계정 토큰으로 다시 받는다.
                        logger.warning("다른 계정 run이 섞인 변경분 페이지를 버린다: ${page.items.count { it.userId != userId.value }}건")
                        return PullResult(resent, failed = true)
                    }
                    val applied = mutableListOf<Applied>()
                    var skipped = false
                    db.transact {
                        page.items.forEach { dto ->
                            val outcome = apply(db, dto)
                            if (outcome == null) skipped = true else applied += outcome
                        }
                        when {
                            // 이 페이지를 요청한 cursor를 남긴다. 410 뒤 처음부터 받던 중이면 null이다.
                            !held && skipped -> cursors.upsert(SyncCursorEntity(userId.toString(), STREAM, cursor, null))

                            !held -> cursors.upsert(SyncCursorEntity(userId.toString(), STREAM, page.nextCursor, null))
                        }
                        DomainResult.Success(Unit)
                    }
                    if (skipped) held = true
                    if (applied.any { it.resent }) resent = true
                    applied.filter { it.firstCompleted }.forEach { listener.onRestoredCompleted(it.runId) }
                    if (!page.hasMore || page.items.isEmpty()) return PullResult(resent, failed = false)
                    cursor = page.nextCursor
                }
            }
        }
    }

    private suspend fun apply(
        db: LearnRunDatabase,
        dto: RunDto,
    ): Applied? {
        // 읽을 수 없는 서버 값(모르는 enum 등)은 계산하지 않고 로컬을 그대로 둔다(research 6절).
        val server = dto.toDomain().getOrNull() ?: return null
        // 서버가 만료로 표시한 미종료 run은 보낼 행·진행 중 세션이 없으면 로컬에서 지운다(T180). 남기면 아래 평소 병합을 따른다.
        if (db.dropExpiredRun(dto) == ExpiredRun.DROPPED) return Applied(server.id, firstCompleted = false, resent = false)
        val id = dto.id.toString()
        val stored = db.runDao().getAggregate(id)
        val rows = db.outboxDao().listByEntity(id).filter { it.kind == OutboxKind.RUN }
        val local = stored?.toRecord()
        if (stored == null || local == null) {
            val first = db.saveServerRun(server, dto.toSyncColumns(null), null)
            return Applied(server.id, first, resent = false)
        }
        // 서버가 아직 받지 못한 영역(null)은 로컬 값을 지킨다. 시작 때 넣은 날씨처럼 outbox 없이 Room에만 있는 값이 있다.
        val missing =
            buildSet {
                if (dto.tracking == null) add(RunSection.TRACKING)
                if (dto.report == null) add(RunSection.REPORT)
                if (dto.judgement == null) add(RunSection.JUDGEMENT)
            }
        val known = stored.run.sync
        if (rows.isEmpty()) {
            val record = ConflictMerger.merge(local, server, merge = emptySet(), keepLocal = missing).record
            val first = db.saveServerRun(record, dto.toSyncColumns(known), stored)
            return Applied(record.id, first, resent = false)
        }

        val bySection = rows.groupBy { requireNotNull(OutboxSections.runSection(it.section)) }
        val toMerge =
            bySection
                .filter { (section, sectionRows) ->
                    dto.sectionRevision(section) > known.serverRevision(section) || sectionRows.any { it.isRevisionConflict() }
                }.keys
        val keepLocal = (bySection.keys + missing) - toMerge
        val merged = ConflictMerger.merge(local, server, toMerge, keepLocal)
        // 합친 값이 규칙에 맞지 않으면 원문을 그대로 두고 사용자 확인을 기다린다.
        val record = merged.record.validate().getOrNull() ?: return null

        toMerge.flatMap { bySection.getValue(it) }.forEach { db.outboxDao().delete(it.mutationId) }
        val sync = merged.resend.fold(dto.toSyncColumns(known)) { acc, section -> acc.bump(section) }
        val left = keepLocal.flatMap { bySection[it].orEmpty() }
        val syncState =
            when {
                left.any { it.state == SyncState.CONFLICT } -> SyncState.CONFLICT
                left.isNotEmpty() || merged.resend.isNotEmpty() -> SyncState.PENDING
                else -> SyncState.SYNCED
            }
        val first = db.saveServerRun(record, sync, stored, syncState)
        merged.resend.forEach { outbox.run(db, record, it, sync.localRevision(it)) }
        return Applied(record.id, first, resent = merged.resend.isNotEmpty())
    }

    // 422 등 고쳐야 하는 거절도 CONFLICT 행이지만 다시 합쳐 보내도 같은 결과라 409만 병합한다.
    private fun OutboxEntity.isRevisionConflict(): Boolean = state == SyncState.CONFLICT && lastError?.startsWith(CONFLICT_PREFIX) == true

    private class Applied(
        val runId: RunId,
        val firstCompleted: Boolean,
        val resent: Boolean,
    )

    private companion object {
        // 전체 snapshot 재조회 비용을 제한하는 초기 운영값이다. 배포 후 복구 지연과 트래픽을 보고 조정한다.
        val RECOVERY_COOLDOWN: Duration = Duration.ofHours(1)
        const val CONFLICT_PREFIX = "CONFLICT:"
        const val STREAM = SyncCursorEntity.STREAM_RUNS
        val logger: Logger = Logger.getLogger(ChangePuller::class.java.name)
    }
}
