package com.learnrun.core.data.feedback

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import java.time.Instant

@Dao
interface FeedbackDao {
    @Upsert
    suspend fun upsertResult(result: FeedbackEntity)

    /** 응답 역전을 막도록 revision 확인과 저장을 묶는다. 운영자 감춤은 해제하지 않는 계약이다. */
    @Transaction
    suspend fun upsertResultIfNewer(result: FeedbackEntity) {
        val current = getResult(result.runId)
        if (current != null) {
            if (result.revision <= current.revision) return
            if (current.status == FeedbackStatusCode.HIDDEN && result.status != FeedbackStatusCode.HIDDEN) return
        }
        upsertResult(result)
    }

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

    @Upsert
    suspend fun upsertReaction(reaction: FeedbackReactionEntity)

    @Query("UPDATE feedback_reactions SET result_opened_at = :at WHERE run_id = :runId AND result_opened_at IS NULL")
    suspend fun markResultOpened(
        runId: String,
        at: Instant,
    ): Int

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

    /** 기기에 있는 이 run의 시작 snapshot에 AI 피드백 동의 참조가 없는지. 없으면 서버도 요청을 만들지 않는다(research R2). run 행이 없으면 false. */
    @Query("SELECT EXISTS(SELECT 1 FROM runs WHERE id = :runId AND start_ai_consent_id IS NULL)")
    fun observeRunWithoutAiConsent(runId: String): Flow<Boolean>

    /** 측정 run인지. 측정 결과는 003 화면이 보여 주고 009 결과 화면에는 AI 자리가 없다. */
    @Query("SELECT EXISTS(SELECT 1 FROM runs WHERE id = :runId AND kind = 'ASSESSMENT')")
    suspend fun isAssessmentRun(runId: String): Boolean

    /** 기기에 저장된 이 run의 측정 결과가 무효인지. 무효 측정은 서버가 요청을 만들지 않는다(spec Edge Cases). */
    @Query("SELECT EXISTS(SELECT 1 FROM measurement_results WHERE run_id = :runId AND valid = 0)")
    fun observeInvalidMeasurement(runId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM measurement_results WHERE run_id = :runId AND valid = 0)")
    suspend fun isInvalidMeasurement(runId: String): Boolean

    /** 이 run의 보낼 영역이 모두 서버에 반영됐는지(001 sync ack). 결과 화면 polling은 이 값이 true가 된 뒤에 시작한다(research R9). */
    @Query("SELECT EXISTS(SELECT 1 FROM runs WHERE id = :runId AND sync_state = 'SYNCED')")
    fun observeRunSynced(runId: String): Flow<Boolean>

    @Query("SELECT EXISTS(SELECT 1 FROM runs WHERE id = :runId AND sync_state = 'SYNCED')")
    suspend fun isRunSynced(runId: String): Boolean
}
