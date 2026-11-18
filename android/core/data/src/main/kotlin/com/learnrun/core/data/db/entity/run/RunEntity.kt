package com.learnrun.core.data.db.entity.run

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.GoalColumns
import com.learnrun.core.data.db.entity.PaceRangeColumns
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.PhonePosition
import com.learnrun.core.domain.model.RunMode
import com.learnrun.core.domain.model.run.GapSource
import com.learnrun.core.domain.model.run.GoalSnapshotKind
import com.learnrun.core.domain.model.run.Improvement
import com.learnrun.core.domain.model.run.JudgementStatus
import com.learnrun.core.domain.model.run.LevelGuidanceKind
import com.learnrun.core.domain.model.run.RecommendationKind
import com.learnrun.core.domain.model.run.RunKind
import com.learnrun.core.domain.model.run.SyncState
import com.learnrun.core.domain.model.run.TrackingEndReason
import com.learnrun.core.domain.model.run.TrackingSupplementGroup
import com.learnrun.core.domain.model.run.WeightSource
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * run 본체(data-model 5·6절). 시작 snapshot·tracking 수치·report·판정은 typed 열로, 목록은 run_* 하위 표로 둔다.
 * report 행이 따로 없으므로 report_rule_version이 null이면 report가 없는 것이다.
 */
@Entity(
    tableName = "runs",
    indices = [Index(value = ["user_id", "started_at"]), Index(value = ["start_local_date"])],
)
data class RunEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "kind") val kind: RunKind,
    @ColumnInfo(name = "mode") val mode: RunMode,
    @ColumnInfo(name = "started_at") val startedAt: Instant,
    @ColumnInfo(name = "phone_position") val phonePosition: PhonePosition?,
    @Embedded(prefix = "goal_snapshot_") val goalSnapshot: GoalSnapshotColumns,
    @Embedded val start: RunStartColumns,
    @Embedded val tracking: RunTrackingColumns,
    @Embedded val report: RunReportColumns,
    @Embedded val judgement: JudgementColumns,
    @ColumnInfo(name = "sync_state") val syncState: SyncState,
    // 1.1.0 종료 뒤 보충 묶음 적용 여부(data-model 16절).
    @ColumnInfo(name = "supplemented_groups") val supplementedGroups: Set<TrackingSupplementGroup>,
    @Embedded val sync: RunSyncColumns,
)

data class GoalSnapshotColumns(
    @ColumnInfo(name = "kind") val kind: GoalSnapshotKind,
    // 1.1.0부터 측정처럼 목표가 없으면 null.
    @Embedded(prefix = "goal_") val goal: GoalColumns?,
    @ColumnInfo(name = "ladder_id") val ladderId: String?,
    @ColumnInfo(name = "stage_number") val stageNumber: Int?,
    @ColumnInfo(name = "assessment_configuration") val assessmentConfiguration: AssessmentConfiguration?,
    @ColumnInfo(name = "safety_limit_ms") val safetyLimitMs: Long?,
)

/** RunStartSnapshot(FR-025). 처음 저장한 뒤 바꾸지 않는다. */
data class RunStartColumns(
    @ColumnInfo(name = "start_axis") val axis: Axis,
    @ColumnInfo(name = "start_target_distance_meters") val targetDistanceMeters: Double?,
    @ColumnInfo(name = "start_ladder_id") val ladderId: String?,
    @ColumnInfo(name = "start_current_stage_number") val currentStageNumber: Int?,
    @ColumnInfo(name = "start_selected_stage_number") val selectedStageNumber: Int?,
    @ColumnInfo(name = "start_challenge_stage_number") val challengeStageNumber: Int?,
    @Embedded(prefix = "start_challenge_goal_") val challengeGoal: GoalColumns?,
    @Embedded(prefix = "start_target_pace_") val targetPace: PaceRangeColumns?,
    @ColumnInfo(name = "start_zone_id") val zoneId: ZoneId,
    @ColumnInfo(name = "start_local_date") val localDate: LocalDate,
    @ColumnInfo(name = "start_belonging_week") val belongingWeek: LocalDate,
    @ColumnInfo(name = "start_weight_kg") val weightKg: Double,
    @ColumnInfo(name = "start_weight_source") val weightSource: WeightSource,
    @ColumnInfo(name = "start_ai_consent_id") val aiConsentId: String?,
    @ColumnInfo(name = "start_training_consent_id") val trainingConsentId: String?,
    @ColumnInfo(name = "journey_id") val journeyId: String? = null,
    @ColumnInfo(name = "journey_kind") val journeyKind: JourneyKind? = null,
    @ColumnInfo(name = "stage_rule_version") val stageRuleVersion: String? = null,
)

/** tracking 수치. 표본 목록은 하위 표에 있다. */
data class RunTrackingColumns(
    @ColumnInfo(name = "ended_at") val endedAt: Instant?,
    @ColumnInfo(name = "elapsed_ms") val elapsedMs: Long,
    @ColumnInfo(name = "moving_ms") val movingMs: Long,
    @ColumnInfo(name = "max_continuous_moving_ms") val maxContinuousMovingMs: Long?,
    @ColumnInfo(name = "duration_goal_achieved") val durationGoalAchieved: Boolean?,
    @ColumnInfo(name = "distance_meters") val distanceMeters: Double,
    @ColumnInfo(name = "average_pace_sec_per_km") val averagePaceSecPerKm: Double?,
    @ColumnInfo(name = "step_count") val stepCount: Long?,
    @ColumnInfo(name = "tracking_end_reason") val trackingEndReason: TrackingEndReason?,
    // 하위 표가 비어 있을 때 미수집(null)과 빈 목록을 구분한다(data-model 5절 heartRateSamples).
    @ColumnInfo(name = "heart_rate_collected") val heartRateCollected: Boolean,
    // 이하 1.1.0.
    @ColumnInfo(name = "completed") val completed: Boolean?,
    @ColumnInfo(name = "goal_completed_at") val goalCompletedAt: Instant?,
    @ColumnInfo(name = "cadence_valid") val cadenceValid: Boolean?,
    @ColumnInfo(name = "tracking_rule_version") val trackingRuleVersion: String?,
    @ColumnInfo(name = "max_continuous_distance_meters") val maxContinuousDistanceMeters: Double? = null,
)

/** report 열. 칼로리·목표 거리 실측·고도 프로필은 run_* 표에 있다. */
data class RunReportColumns(
    @ColumnInfo(name = "report_rule_version") val ruleVersion: String?,
    @ColumnInfo(name = "perceived_exertion") val perceivedExertion: Int?,
    @ColumnInfo(name = "in_range_time_ratio") val inRangeTimeRatio: Double?,
    // 1.1.0부터 deprecated. 새 기록은 null이다.
    @ColumnInfo(name = "split_pace_variation_sec_per_km") val splitPaceVariationSecPerKm: Double?,
    @ColumnInfo(name = "passed") val passed: Boolean?,
    @Embedded(prefix = "recommendation_") val recommendation: RecommendationColumns?,
    // 이하 1.1.0.
    @ColumnInfo(name = "split_pace_cv") val splitPaceCv: Double?,
    @ColumnInfo(name = "improvement") val improvement: Improvement?,
    @ColumnInfo(name = "gap_source") val gapSource: GapSource?,
) {
    companion object {
        val NONE =
            RunReportColumns(
                ruleVersion = null,
                perceivedExertion = null,
                inRangeTimeRatio = null,
                splitPaceVariationSecPerKm = null,
                passed = null,
                recommendation = null,
                splitPaceCv = null,
                improvement = null,
                gapSource = null,
            )
    }
}

data class RecommendationColumns(
    @ColumnInfo(name = "kind") val kind: RecommendationKind,
    @ColumnInfo(name = "reason") val reason: String?,
    @ColumnInfo(name = "user_choice") val userChoice: String?,
    @ColumnInfo(name = "chosen_at") val chosenAt: Instant?,
    @Embedded(prefix = "level_guidance_") val levelGuidance: LevelGuidanceColumns? = null,
)

data class LevelGuidanceColumns(
    @ColumnInfo(name = "kind") val kind: LevelGuidanceKind,
    @ColumnInfo(name = "stage_number") val stageNumber: Int?,
)

data class JudgementColumns(
    @ColumnInfo(name = "judgement_status") val status: JudgementStatus,
    @ColumnInfo(name = "finalized_at") val finalizedAt: Instant?,
    @ColumnInfo(name = "promotion_applied") val promotionApplied: Boolean,
    @ColumnInfo(name = "stage_run_recognized") val stageRunRecognized: Boolean?,
)

/**
 * 동기화 메타데이터. 서버 값(revision·updated_at·영역별 revision)은 ack·복원으로만 바꾸며 받기 전에는 null이다.
 * 영역별 local revision이 ack한 값보다 앞서면 SYNCED가 아니다(data-model 16절).
 */
data class RunSyncColumns(
    @ColumnInfo(name = "contract_version") val contractVersion: String,
    @ColumnInfo(name = "revision") val revision: Long?,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant?,
    @ColumnInfo(name = "start_revision") val startRevision: Long?,
    @ColumnInfo(name = "tracking_revision") val trackingRevision: Long?,
    @ColumnInfo(name = "report_revision") val reportRevision: Long?,
    @ColumnInfo(name = "judgement_revision") val judgementRevision: Long?,
    @ColumnInfo(name = "start_local_revision") val startLocalRevision: Long,
    @ColumnInfo(name = "tracking_local_revision") val trackingLocalRevision: Long,
    @ColumnInfo(name = "report_local_revision") val reportLocalRevision: Long,
    @ColumnInfo(name = "judgement_local_revision") val judgementLocalRevision: Long,
) {
    companion object {
        /** 이 기기에서 처음 만든 run. 서버 값은 아직 없다. */
        val NEW =
            RunSyncColumns(
                contractVersion = CURRENT_CONTRACT_VERSION,
                revision = null,
                updatedAt = null,
                startRevision = null,
                trackingRevision = null,
                reportRevision = null,
                judgementRevision = null,
                startLocalRevision = 0,
                trackingLocalRevision = 0,
                reportLocalRevision = 0,
                judgementLocalRevision = 0,
            )

        const val CURRENT_CONTRACT_VERSION = "1.1.0"
    }
}
