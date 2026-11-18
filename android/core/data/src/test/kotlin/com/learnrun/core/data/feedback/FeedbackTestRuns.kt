package com.learnrun.core.data.feedback

import com.learnrun.core.data.repository.TestAccount
import com.learnrun.core.domain.port.SyncCoordinator
import com.learnrun.core.domain.port.SyncPhase
import com.learnrun.core.domain.port.SyncReason
import com.learnrun.core.domain.port.SyncStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response
import java.util.UUID

/** 피드백 저장소 테스트가 쓰는 run 행과 쓰지 않는 의존성. */
internal object FeedbackTestRuns {
    const val AI_CONSENT_ID = "cccccccc-cccc-4ccc-8ccc-000000000001"

    // feedback 표는 runs FK라 run 행이 먼저 있어야 한다(FeedbackDaoTest와 같은 최소 열). aiConsentId는 시작 snapshot의 AI 동의 참조다.
    fun insert(
        account: TestAccount,
        id: String,
        aiConsentId: String? = AI_CONSENT_ID,
        kind: String = "MAINTENANCE",
    ) {
        val consent = aiConsentId?.let { "'$it'" } ?: "NULL"
        account.db.openHelper.writableDatabase.execSQL(
            """
            INSERT INTO runs (id, user_id, kind, mode, started_at, sync_state, supplemented_groups, goal_snapshot_kind,
                goal_snapshot_ladder_id, goal_snapshot_stage_number, goal_snapshot_goal_axis, goal_snapshot_goal_duration_ms,
                start_axis, start_ladder_id, start_current_stage_number, start_selected_stage_number, start_zone_id,
                start_local_date, start_belonging_week, start_weight_kg, start_weight_source, start_ai_consent_id, ended_at,
                elapsed_ms, moving_ms, distance_meters, heart_rate_collected, completed, judgement_status,
                promotion_applied, contract_version, start_local_revision, tracking_local_revision, report_local_revision,
                judgement_local_revision)
            VALUES ('$id', '${account.userId}', '$kind', 'PHONE', 1792368000000, 'PENDING', '[]', 'STAGE',
                'ladder', 5, 'DURATION', 1200000, 'DURATION', 'ladder', 5, 5, 'Asia/Seoul',
                '2026-10-20', '2026-10-19', 65, 'DEFAULT', $consent, 1792369200000,
                1200000, 1200000, 3000, 0, 1, 'PENDING',
                0, '1.1.0', 1, 1, 0, 0)
            """.trimIndent(),
        )
    }

    /** 003 측정 결과 행(최소 열). 무효면 서버가 요청을 만들지 않는다. */
    fun insertMeasurement(
        account: TestAccount,
        runId: String,
        valid: Boolean,
        type: String = "FIRST",
        measuredAt: Long = 1792369200000,
    ) {
        account.db.openHelper.writableDatabase.execSQL(
            """
            INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters,
                end_reason, valid, invalid_reason, measured_at, axis)
            VALUES ('m-$runId', '${account.userId}', '$runId', '$type', 'COMFORTABLE', 600000, 1500,
                'USER', ${if (valid) 1 else 0}, ${if (valid) "NULL" else "'TOO_SHORT'"}, $measuredAt, 'DURATION')
            """.trimIndent(),
        )
    }

    /** 부르면 실패하는 API. 서버 조회 없이 Room만 보는 테스트에 쓴다. */
    object UnusedApi : FeedbackApi {
        override suspend fun getRunFeedback(runId: UUID): Response<FeedbackViewDto> = error("unused")

        override suspend fun ensureRunFeedback(runId: UUID): Response<FeedbackViewDto> = error("unused")

        override suspend fun putFeedbackReaction(
            runId: UUID,
            body: FeedbackReactionPutDto,
        ): Response<FeedbackReactionDto> = Response.error(409, "{}".toResponseBody())

        override suspend fun listFeedbackChanges(
            cursor: String?,
            limit: Int,
        ): Response<FeedbackPageDto> = error("unused")
    }

    class IdleSync : SyncCoordinator {
        val status = MutableStateFlow(SyncStatus(SyncPhase.IDLE, 0, null, null))

        override fun requestSync(reason: SyncReason) = Unit

        override fun observeStatus(): Flow<SyncStatus> = status
    }
}
