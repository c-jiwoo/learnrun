package com.learnrun.core.data.feedback

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.run.RunEntity
import java.time.Instant

/** 서버 `FeedbackStatus`(010 openapi). 결과 쪽에만 있는 [HIDDEN]까지 포함한다. */
enum class FeedbackStatusCode {
    PENDING,
    REQUESTING,
    GENERATED,
    FAILED,
    TIMED_OUT,
    REJECTED,
    NO_CONSENT,
    PAUSED,
    HIDDEN,
}

/**
 * 010 피드백 결과(data-model 2절). 서버 `GET /me/runs/{runId}/feedback`·증분 조회로 받은 값을 그대로 둔다. run 1:0..1이고 run 행이 지워지면
 * 같이 지워진다. HIDDEN이면 문장을 지운다.
 *
 * @property displayOnResult 서버 보조 지표(생성 지연 15초 이내). 결과 화면 표시 판단에는 쓰지 않는다.
 */
@Entity(
    tableName = "feedback_results",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class FeedbackEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    val status: FeedbackStatusCode,
    val sentences: List<String>,
    @ColumnInfo(name = "display_on_result") val displayOnResult: Boolean,
    @ColumnInfo(name = "requested_at") val requestedAt: Instant?,
    @ColumnInfo(name = "generated_at") val generatedAt: Instant?,
    val revision: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
)

/**
 * 010 반응(data-model 3절). 동의 상태 run의 AI 자리가 결과 화면에 처음 들어올 때 만든다. 각 시각은 처음 값만 남고 바꾸지 않는다. 서버로는 001
 * outbox로 보낸다.
 *
 * @property resultOpenedAt 결과 화면 15초 표시 한도와 SC-001의 시작점
 */
@Entity(
    tableName = "feedback_reactions",
    foreignKeys = [ForeignKey(RunEntity::class, ["id"], ["run_id"], onDelete = ForeignKey.CASCADE)],
)
data class FeedbackReactionEntity(
    @PrimaryKey @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "result_opened_at") val resultOpenedAt: Instant?,
    @ColumnInfo(name = "shown_on_result_at") val shownOnResultAt: Instant?,
    @ColumnInfo(name = "helpful_at") val helpfulAt: Instant?,
)
