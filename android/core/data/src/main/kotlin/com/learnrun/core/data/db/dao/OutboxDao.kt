package com.learnrun.core.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.learnrun.core.data.db.entity.OutboxEntity
import com.learnrun.core.data.db.entity.OutboxHeader
import com.learnrun.core.data.db.entity.OutboxKind
import com.learnrun.core.data.db.entity.SyncCursorEntity
import com.learnrun.core.domain.model.run.SyncState
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface OutboxDao {
    // 같은 mutationId는 새로 넣지 않는다. 재전송은 같은 행을 쓴다.
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: OutboxEntity)

    @Query("SELECT * FROM outbox WHERE mutation_id = :mutationId")
    suspend fun get(mutationId: String): OutboxEntity?

    @Query("SELECT * FROM outbox WHERE entity_id = :entityId ORDER BY rowid")
    suspend fun listByEntity(entityId: String): List<OutboxEntity>

    /**
     * 넣은 순서대로 전체. 본문까지 모두 읽으므로 테스트·소량 확인에만 쓴다.
     * 앱 코드는 [listHeaders]·[listByKinds]·[listBySection]으로 필요한 만큼만 읽는다(run 본문은 한 행이 수백 KB).
     */
    @Query("SELECT * FROM outbox ORDER BY rowid")
    suspend fun listAll(): List<OutboxEntity>

    /** 넣은 순서대로 전체를 본문 없이. 보낼지 말지는 SyncCoordinator가 상태·종류를 보고 정한다. */
    @Query(
        """
        SELECT mutation_id, user_id, entity_id, kind, section, base_revision, local_revision, state, attempts,
          next_attempt_at, last_error
        FROM outbox ORDER BY rowid
        """,
    )
    suspend fun listHeaders(): List<OutboxHeader>

    /** 넣은 순서대로 [kinds] 종류만 본문까지. */
    @Query("SELECT * FROM outbox WHERE kind IN (:kinds) ORDER BY rowid")
    suspend fun listByKinds(kinds: List<OutboxKind>): List<OutboxEntity>

    /** 넣은 순서대로 [section] 영역만 본문까지. */
    @Query("SELECT * FROM outbox WHERE section = :section ORDER BY rowid")
    suspend fun listBySection(section: String): List<OutboxEntity>

    /** [mutationIds] 행을 본문까지. 넣은 순서대로이고 없는 id는 빠진다. */
    @Query("SELECT * FROM outbox WHERE mutation_id IN (:mutationIds) ORDER BY rowid")
    suspend fun getAll(mutationIds: List<String>): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox")
    suspend fun count(): Int

    @Query("SELECT COUNT(*) FROM outbox WHERE kind = :kind")
    suspend fun countByKind(kind: OutboxKind): Int

    /** 아직 한 번도 보내지 않은 같은 영역 mutation. 새 snapshot으로 덮어써도 서버와 어긋나지 않는다. */
    @Query(
        """
        SELECT * FROM outbox
        WHERE entity_id = :entityId AND kind = :kind AND section = :section AND state = 'PENDING' AND attempts = 0
            AND NOT EXISTS (SELECT 1 FROM sync_cursors WHERE stream = 'stage-request:' || outbox.mutation_id AND user_id = outbox.user_id)
        ORDER BY rowid DESC LIMIT 1
        """,
    )
    suspend fun unsent(
        entityId: String,
        kind: OutboxKind,
        section: String,
    ): OutboxEntity?

    @Update
    suspend fun update(entity: OutboxEntity)

    /** 서버가 새 id를 준 엔티티(동의 기록)의 남은 mutation을 새 id로 옮긴다. */
    @Query("UPDATE outbox SET entity_id = :newId WHERE entity_id = :oldId")
    suspend fun reassignEntity(
        oldId: String,
        newId: String,
    )

    /** 지금 보낼 수 있는 항목. 종류별 순서는 SyncCoordinator가 정하고 여기서는 넣은 순서를 지킨다. */
    @Query(
        """
        SELECT * FROM outbox
        WHERE state IN ('PENDING', 'RETRY') AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
        ORDER BY rowid
        """,
    )
    suspend fun listReady(now: Instant): List<OutboxEntity>

    @Query("SELECT COUNT(*) FROM outbox")
    fun observeCount(): Flow<Int>

    /** 새 행이 생겼는지 보려고 쓴다([com.learnrun.core.data.sync.OutboxSyncTrigger]). Room이 커밋 뒤에만 다시 읽는다. */
    @Query("SELECT mutation_id FROM outbox")
    fun observeMutationIds(): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM outbox WHERE state = 'CONFLICT'")
    fun observeConflictCount(): Flow<Int>

    @Query(
        """
        UPDATE outbox SET state = :state, attempts = :attempts, next_attempt_at = :nextAttemptAt, last_error = :lastError
        WHERE mutation_id = :mutationId
        """,
    )
    suspend fun updateState(
        mutationId: String,
        state: SyncState,
        attempts: Int,
        nextAttemptAt: Instant?,
        lastError: String?,
    )

    /** 403 계정 차단 표시(lastError BLOCKED:)를 지운다. 다시 로그인했을 때 다시 보내 보려고 쓴다. */
    @Query("UPDATE outbox SET last_error = NULL WHERE last_error LIKE 'BLOCKED:%'")
    suspend fun clearBlocked(): Int

    /** 프로세스가 전송 중에 죽으면 SYNCING이 남는다. 시작할 때 PENDING으로 되돌린다(data-model 16절). */
    @Query("UPDATE outbox SET state = 'PENDING' WHERE state = 'SYNCING'")
    suspend fun recoverSyncing(): Int

    /** ack 반영과 같은 트랜잭션에서만 부른다. */
    @Query("DELETE FROM outbox WHERE mutation_id = :mutationId")
    suspend fun delete(mutationId: String)

    /**
     * data-model 16절 "outbox 삭제는 ack 반영과 같은 트랜잭션에서만"의 사용자 폐기 예외다. 009 짧은 기록 "버리기"
     * (UploadHoldRepositoryImpl.discard)만 부른다. 보내지 않은 PENDING 행만 지우고, 전송 중(SYNCING)·재시도(RETRY)·충돌 행은 남긴다.
     * 남은 행의 ack가 나중에 와도 SyncCoordinatorImpl이 run 행 없이 오류 없이 처리한다(009 research 15절).
     */
    @Query("DELETE FROM outbox WHERE entity_id = :runId AND kind = 'RUN' AND state = 'PENDING'")
    suspend fun deletePendingRunRows(runId: String): Int

    /** 사용자 '버리기'의 추가 예외. run 업로드를 기다려 한 번도 전송하지 않은 반응만 함께 지운다. */
    @Query(
        "DELETE FROM outbox WHERE entity_id = :entityId AND kind = 'REGISTERED' " +
            "AND section = :type AND state = 'PENDING' AND attempts = 0",
    )
    suspend fun deleteUnsentRegisteredRows(
        entityId: String,
        type: String,
    ): Int
}

@Dao
interface SyncCursorDao {
    @Query("SELECT * FROM sync_cursors WHERE user_id = :userId AND stream = :stream")
    suspend fun get(
        userId: String,
        stream: String,
    ): SyncCursorEntity?

    @Upsert
    suspend fun upsert(entity: SyncCursorEntity)

    @Query("DELETE FROM sync_cursors WHERE user_id = :userId AND stream = :stream")
    suspend fun delete(
        userId: String,
        stream: String,
    )
}
