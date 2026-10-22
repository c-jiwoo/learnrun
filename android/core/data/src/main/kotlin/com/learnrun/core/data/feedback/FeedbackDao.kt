package com.learnrun.core.data.feedback

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface FeedbackDao {
    @Upsert
    suspend fun upsertResult(result: FeedbackEntity)

    @Query("SELECT * FROM feedback_results WHERE run_id = :runId")
    suspend fun getResult(runId: String): FeedbackEntity?

    @Query("SELECT * FROM feedback_results WHERE run_id = :runId")
    fun observeResult(runId: String): Flow<FeedbackEntity?>

    @Query("SELECT * FROM feedback_reactions WHERE run_id = :runId")
    suspend fun getReaction(runId: String): FeedbackReactionEntity?

    @Query("SELECT * FROM feedback_reactions WHERE run_id = :runId")
    fun observeReaction(runId: String): Flow<FeedbackReactionEntity?>

    /** 처음 들어올 때만 행을 만든다. 이미 있으면 그대로 둔다. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertReactionIfAbsent(reaction: FeedbackReactionEntity): Long

    /** 결과 화면에서 문장이 처음 보인 시각만 남긴다. 바꾼 행 수를 돌려준다. */
    @Query(
        "UPDATE feedback_reactions SET shown_on_result_at = :at " +
            "WHERE run_id = :runId AND shown_on_result_at IS NULL",
    )
    suspend fun markShownOnResult(
        runId: String,
        at: Instant,
    ): Int

    /** "도움이 됐어요"는 결과 화면에서 문장을 본 뒤 한 번만 남는다. 바꾼 행 수를 돌려준다. */
    @Query(
        "UPDATE feedback_reactions SET helpful_at = :at " +
            "WHERE run_id = :runId AND helpful_at IS NULL AND shown_on_result_at IS NOT NULL",
    )
    suspend fun markHelpful(
        runId: String,
        at: Instant,
    ): Int

    @Query("SELECT EXISTS(SELECT 1 FROM runs WHERE id = :runId)")
    suspend fun runExists(runId: String): Boolean
}
