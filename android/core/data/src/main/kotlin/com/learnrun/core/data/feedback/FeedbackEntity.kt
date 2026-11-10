package com.learnrun.core.data.feedback

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.run.RunEntity
import com.learnrun.core.domain.port.ReportSections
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

/** 서버 `FeedbackFormatVersion`(018 openapi). 010 결과와 필드가 없는 구 서버 응답은 [SENTENCES_V1]이다. */
enum class FeedbackFormatCode {
    SENTENCES_V1,
    SECTIONS_V1,
}

/**
 * 010 피드백 결과(data-model 2절). 서버 `GET /me/runs/{runId}/feedback`·증분 조회로 받은 값을 그대로 둔다. run 1:0..1이고 run 행이 지워지면
 * 같이 지워진다. HIDDEN이면 문장을 지운다.
 *
 * @property displayOnResult 서버 보조 지표(생성 지연 15초 이내). 결과 화면 표시 판단에는 쓰지 않는다.
 * @property formatVersion 018 출력 형식. DB version 21에서 추가했고 이전 행은 기본값 SENTENCES_V1이다.
 * @property sections 018 세 칸(JSON TEXT). SECTIONS_V1이고 GENERATED일 때만 있다.
 * @property recommendationReason 018 US7 추천 이유. DB version 25에서 추가했다. GENERATED일 때만 있다.
 * @property recommendationBasisKind 이유를 만들 때 본 추천 종류(MAINTENANCE | CHALLENGE)
 * @property recommendationBasisReasons 이유를 만들 때 본 억제 사유 코드를 쉼표로 이은 값. 기록 도전이면 빈 문자열
 * @property recommendationBasisLevelStage 결과 수준 안내 이유면 이유를 만들 때 본 안내 단계(018 T120, DB version 26). 추천 이유면 null
 * @property placement 첫 측정 배치 요약(018 T131, DB version 27). GENERATED일 때만 true가 될 수 있다.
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
    @ColumnInfo(name = "format_version", defaultValue = "SENTENCES_V1") val formatVersion: FeedbackFormatCode =
        FeedbackFormatCode.SENTENCES_V1,
    val sections: ReportSections? = null,
    @ColumnInfo(name = "recommendation_reason") val recommendationReason: String? = null,
    @ColumnInfo(name = "recommendation_basis_kind") val recommendationBasisKind: String? = null,
    @ColumnInfo(name = "recommendation_basis_reasons") val recommendationBasisReasons: String? = null,
    @ColumnInfo(name = "recommendation_basis_level_stage") val recommendationBasisLevelStage: Int? = null,
    @ColumnInfo(defaultValue = "0") val placement: Boolean = false,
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
