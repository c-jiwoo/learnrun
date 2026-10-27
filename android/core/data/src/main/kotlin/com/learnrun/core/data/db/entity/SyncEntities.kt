package com.learnrun.core.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.domain.model.run.SyncState
import java.time.Instant

/** 동기화 순서(동의 → profile·기반 상태 → run)를 정하는 mutation 종류. */
enum class OutboxKind {
    CONSENT,
    PROFILE,
    FOUNDATION,
    RUN,
    WEIGHT,
    MILESTONE,

    // 다른 spec이 등록한 종류(T152). section이 RegisteredMutation.type이다.
    REGISTERED,
}

/**
 * 보낼 mutation(data-model 16절). 엔티티 변경과 같은 트랜잭션에서 넣고 ack 반영과 같은 트랜잭션에서만 지운다.
 * section은 run이면 start/tracking/report/judgement, 그 밖에는 요청 종류(예: consent의 record/withdraw)다.
 * 넣은 순서는 SQLite rowid로 본다. SYNCED 행은 남기지 않으므로 state는 PENDING/SYNCING/RETRY/CONFLICT만 쓴다.
 */
@Entity(
    tableName = "outbox",
    indices = [Index(value = ["state", "next_attempt_at"]), Index(value = ["entity_id"])],
)
data class OutboxEntity(
    @PrimaryKey @ColumnInfo(name = "mutation_id") val mutationId: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "entity_id") val entityId: String,
    @ColumnInfo(name = "kind") val kind: OutboxKind,
    @ColumnInfo(name = "section") val section: String,
    @ColumnInfo(name = "base_revision") val baseRevision: Long,
    @ColumnInfo(name = "local_revision") val localRevision: Long,
    // openapi 요청 본문 JSON. 409 병합 전까지 원문을 그대로 둔다.
    @ColumnInfo(name = "payload") val payload: String,
    @ColumnInfo(name = "state") val state: SyncState,
    @ColumnInfo(name = "attempts") val attempts: Int,
    @ColumnInfo(name = "next_attempt_at") val nextAttemptAt: Instant?,
    // 오류 코드만 남긴다. 토큰·건강 수치·개인정보를 넣지 않는다.
    @ColumnInfo(name = "last_error") val lastError: String?,
)

/**
 * 계정·stream별 opaque cursor(data-model 16절). 응답 반영과 같은 트랜잭션에서 갱신한다.
 * 기반 상태(FoundationState)는 cursor 없이 revision만 있어 같은 표의 revision 열에 둔다.
 */
@Entity(
    tableName = "sync_cursors",
    primaryKeys = ["user_id", "stream"],
)
data class SyncCursorEntity(
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "stream") val stream: String,
    @ColumnInfo(name = "cursor") val cursor: String?,
    @ColumnInfo(name = "revision") val revision: Long?,
) {
    companion object {
        const val STREAM_RUNS = "runs"
        const val STREAM_FOUNDATION = "foundation"

        // 초기 run 복원을 마지막 쪽(hasMore=false)까지 받았다는 표시. cursor·revision은 비워 둔다(schema 1을 바꾸지 않으려고 행으로 둔다).
        const val STREAM_RUNS_RESTORED = "runs_restored"
    }
}
