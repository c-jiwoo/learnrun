package com.learnrun.core.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.stage.AssessmentConfiguration
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.model.stage.LadderChoice
import com.learnrun.core.domain.model.stage.LadderReplacementReason
import com.learnrun.core.domain.model.stage.LadderReservationStatus
import com.learnrun.core.domain.model.stage.MeasurementEndReason
import com.learnrun.core.domain.model.stage.MeasurementType
import com.learnrun.core.domain.model.stage.ReservationBoundary
import java.time.Instant
import java.time.LocalDate

/** data-model 4절. 첫 유효 측정 전에는 행이 없다. */
@Entity(tableName = "stage_states")
data class StageStateEntity(
    @PrimaryKey @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "current_stage_number") val currentStageNumber: Int,
    @ColumnInfo(name = "reached_at") val reachedAt: Instant,
    @ColumnInfo(name = "axis") val axis: Axis,
    @Embedded(prefix = "maintenance_goal_") val maintenanceGoal: GoalColumns,
    // 1.1.0부터 nullable. 최고 단계면 null(004 FR-010).
    @Embedded(prefix = "challenge_goal_") val challengeGoal: GoalColumns?,
    @Embedded(prefix = "target_pace_") val targetPace: PaceRangeColumns,
    @ColumnInfo(name = "ladder_id") val ladderId: String,
    @ColumnInfo(name = "first_stage_number") val firstStageNumber: Int,
    @Embedded(prefix = "first_stage_goal_") val firstStageGoal: GoalColumns,
    @ColumnInfo(name = "assessment_id") val assessmentId: String,
    @ColumnInfo(name = "weekly_completed_runs") val weeklyCompletedRuns: Int,
    @ColumnInfo(name = "belonging_week") val belongingWeek: LocalDate,
    @ColumnInfo(name = "journey_id") val journeyId: String? = null,
    @ColumnInfo(name = "journey_kind") val journeyKind: JourneyKind? = null,
)

/**
 * data-model 9절. runId는 unique다.
 * runs FK는 걸지 않는다. 전체 복원에서 기반 상태가 run 페이지보다 먼저 올 수 있다.
 */
@Entity(
    tableName = "measurement_results",
    indices = [Index(value = ["run_id"], unique = true), Index(value = ["user_id"])],
)
data class MeasurementResultEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "run_id") val runId: String,
    @ColumnInfo(name = "type") val type: MeasurementType,
    @ColumnInfo(name = "configuration") val configuration: AssessmentConfiguration,
    @ColumnInfo(name = "sustained_ms") val sustainedMs: Long,
    @ColumnInfo(name = "distance_meters") val distanceMeters: Double,
    @ColumnInfo(name = "comfortable_pace_sec_per_km") val comfortablePaceSecPerKm: Double?,
    @ColumnInfo(name = "end_reason") val endReason: MeasurementEndReason,
    @ColumnInfo(name = "perceived_exertion") val perceivedExertion: Int?,
    @ColumnInfo(name = "valid") val valid: Boolean,
    @ColumnInfo(name = "invalid_reason") val invalidReason: String?,
    @ColumnInfo(name = "measured_at") val measuredAt: Instant,
    @ColumnInfo(name = "axis") val axis: Axis,
    @Embedded(prefix = "goal_") val goal: GoalColumns?,
    // 1.1.0.
    @ColumnInfo(name = "estimated_target_time_ms") val estimatedTargetTimeMs: Long?,
    @ColumnInfo(name = "stage_rule_version") val stageRuleVersion: String? = null,
)

/** data-model 10절. 측정 결과와 같은 트랜잭션에 들어오므로 FK 검사는 커밋 시점으로 미룬다. */
@Entity(
    tableName = "ladder_reservations",
    foreignKeys = [
        ForeignKey(
            entity = MeasurementResultEntity::class,
            parentColumns = ["id"],
            childColumns = ["measurement_id"],
            onDelete = ForeignKey.CASCADE,
            deferred = true,
        ),
    ],
    indices = [Index(value = ["measurement_id"]), Index(value = ["user_id", "status"])],
)
data class LadderReservationEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "measurement_id") val measurementId: String,
    @ColumnInfo(name = "axis") val axis: Axis,
    @Embedded(prefix = "goal_") val goal: GoalColumns?,
    @Embedded(prefix = "recommended_first_goal_") val recommendedFirstGoal: GoalColumns,
    @ColumnInfo(name = "reason") val reason: String,
    @Embedded(prefix = "recommended_pace_") val recommendedPace: PaceRangeColumns,
    @ColumnInfo(name = "choice") val choice: LadderChoice?,
    @Embedded(prefix = "selected_first_goal_") val selectedFirstGoal: GoalColumns?,
    @ColumnInfo(name = "selected_at") val selectedAt: Instant?,
    @ColumnInfo(name = "boundary") val boundary: ReservationBoundary,
    @ColumnInfo(name = "status") val status: LadderReservationStatus,
    @ColumnInfo(name = "applied_ladder_id") val appliedLadderId: String?,
    @ColumnInfo(name = "start_stage_number") val startStageNumber: Int?,
    @ColumnInfo(name = "applied_at") val appliedAt: Instant?,
    @ColumnInfo(name = "applied_week") val appliedWeek: LocalDate?,
    @ColumnInfo(name = "applied_journey_id") val appliedJourneyId: String? = null,
    @ColumnInfo(name = "journey_kind") val journeyKind: JourneyKind? = null,
)

/** data-model 11절. append-only. */
@Entity(
    tableName = "ladder_replacement_history",
    indices = [Index(value = ["user_id", "applied_at"])],
)
data class LadderReplacementHistoryEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "previous_ladder_id") val previousLadderId: String,
    @ColumnInfo(name = "new_ladder_id") val newLadderId: String,
    @ColumnInfo(name = "reason") val reason: LadderReplacementReason,
    @ColumnInfo(name = "reference_run_id") val referenceRunId: String?,
    @ColumnInfo(name = "goal_change_reservation_id") val goalChangeReservationId: String?,
    @ColumnInfo(name = "selected_at") val selectedAt: Instant,
    @ColumnInfo(name = "applied_at") val appliedAt: Instant,
    @ColumnInfo(name = "applied_week") val appliedWeek: LocalDate,
    @ColumnInfo(name = "previous_last_stage_number") val previousLastStageNumber: Int,
    @ColumnInfo(name = "new_start_stage_number") val newStartStageNumber: Int,
    @ColumnInfo(name = "new_axis") val newAxis: Axis,
    @Embedded(prefix = "new_goal_") val newGoal: GoalColumns,
    @ColumnInfo(name = "profile_change_id") val profileChangeId: String? = null,
    @ColumnInfo(name = "previous_journey_id") val previousJourneyId: String? = null,
    @ColumnInfo(name = "new_journey_id") val newJourneyId: String? = null,
    @ColumnInfo(name = "new_journey_kind") val newJourneyKind: JourneyKind? = null,
    @ColumnInfo(name = "reference_measurement_id") val referenceMeasurementId: String? = null,
)
