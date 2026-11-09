package com.learnrun.core.data.stage.room

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.learnrun.core.data.db.entity.GoalColumns
import com.learnrun.core.data.db.entity.PaceRangeColumns
import com.learnrun.core.data.db.entity.toColumns
import com.learnrun.core.data.db.mapper.toId
import com.learnrun.core.domain.model.Axis
import com.learnrun.core.domain.model.stage.JourneyKind
import com.learnrun.core.domain.stage.model.AppliedProfileGoal
import com.learnrun.core.domain.stage.model.LadderSource
import com.learnrun.core.domain.stage.model.StageLadder
import java.time.Instant

/** 004 data-model §1. 생성 후 불변인 사다리 머리 정보만 저장한다. */
@Entity(
    tableName = "stage_ladders",
    indices = [Index(value = ["user_id", "applied_at"])],
)
data class StageLadderEntity(
    @PrimaryKey @ColumnInfo(name = "id") val id: String,
    @ColumnInfo(name = "user_id") val userId: String,
    @ColumnInfo(name = "axis") val axis: Axis,
    @ColumnInfo(name = "target_distance_meters") val targetDistanceMeters: Double?,
    @ColumnInfo(name = "source") val source: LadderSource,
    @ColumnInfo(name = "ladder_reservation_id") val ladderReservationId: String?,
    @ColumnInfo(name = "goal_change_reservation_id") val goalChangeReservationId: String?,
    @ColumnInfo(name = "basis_run_id") val basisRunId: String?,
    @ColumnInfo(name = "basis_measurement_id") val basisMeasurementId: String?,
    @ColumnInfo(name = "first_stage_number") val firstStageNumber: Int,
    @Embedded(prefix = "first_stage_goal_") val firstStageGoal: GoalColumns,
    @Embedded(prefix = "first_pace_range_") val firstPaceRange: PaceRangeColumns,
    @ColumnInfo(name = "max_stage_number") val maxStageNumber: Int,
    @ColumnInfo(name = "rule_version") val ruleVersion: String,
    @ColumnInfo(name = "created_at") val createdAt: Instant,
    @ColumnInfo(name = "applied_at") val appliedAt: Instant,
    @ColumnInfo(name = "revision") val revision: Long,
    @ColumnInfo(name = "updated_at") val updatedAt: Instant,
    @ColumnInfo(name = "profile_change_id") val profileChangeId: String? = null,
    @Embedded(prefix = "applied_profile_") val appliedProfileGoal: AppliedProfileGoalColumns? = null,
    // stage-2.0.0 여정 열. 001이 공통 23→24 migration에서 만들었고 stage-1.x 행은 모두 null이다.
    @ColumnInfo(name = "journey_id") val journeyId: String? = null,
    @ColumnInfo(name = "journey_index") val journeyIndex: Int? = null,
    @ColumnInfo(name = "kind") val kind: JourneyKind? = null,
    @ColumnInfo(name = "fixed_duration_ms") val fixedDurationMs: Long? = null,
    @ColumnInfo(name = "final_target_distance_meters") val finalTargetDistanceMeters: Double? = null,
    @ColumnInfo(name = "final_target_record_ms") val finalTargetRecordMs: Long? = null,
    @Embedded(prefix = "journey_goal_") val journeyGoal: GoalColumns? = null,
    @ColumnInfo(name = "intermediate_goal") val intermediateGoal: Boolean? = null,
    @ColumnInfo(name = "previous_ladder_id") val previousLadderId: String? = null,
    @ColumnInfo(name = "start_vdot") val startVdot: Double? = null,
    @ColumnInfo(name = "first_gap") val firstGap: Double? = null,
) {
    fun toDomain(): StageLadder =
        StageLadder(
            id = id.toId(),
            userId = userId.toId(),
            axis = axis,
            targetDistanceMeters = targetDistanceMeters,
            source = source,
            ladderReservationId = ladderReservationId?.toId(),
            goalChangeReservationId = goalChangeReservationId?.toId(),
            basisRunId = basisRunId?.toId(),
            basisMeasurementId = basisMeasurementId?.toId(),
            firstStageNumber = firstStageNumber,
            firstStageGoal = firstStageGoal.toDomain(),
            firstPaceRange = firstPaceRange.toDomain(),
            maxStageNumber = maxStageNumber,
            ruleVersion = ruleVersion,
            createdAt = createdAt,
            appliedAt = appliedAt,
            revision = revision,
            updatedAt = updatedAt,
            profileChangeId = profileChangeId?.toId(),
            appliedProfileGoal = appliedProfileGoal?.toDomain(),
            journeyId = journeyId?.toId(),
            journeyIndex = journeyIndex,
            kind = kind,
            fixedDurationMs = fixedDurationMs,
            finalTargetDistanceMeters = finalTargetDistanceMeters,
            finalTargetRecordMs = finalTargetRecordMs,
            journeyGoal = journeyGoal?.toDomain(),
            intermediateGoal = intermediateGoal,
            previousLadderId = previousLadderId?.toId(),
            startVdot = startVdot,
            firstGap = firstGap,
        )
}

fun StageLadder.toEntity(): StageLadderEntity =
    StageLadderEntity(
        id = id.toString(),
        userId = userId.toString(),
        axis = axis,
        targetDistanceMeters = targetDistanceMeters,
        source = source,
        ladderReservationId = ladderReservationId?.toString(),
        goalChangeReservationId = goalChangeReservationId?.toString(),
        basisRunId = basisRunId?.toString(),
        basisMeasurementId = basisMeasurementId?.toString(),
        firstStageNumber = firstStageNumber,
        firstStageGoal = firstStageGoal.toColumns(),
        firstPaceRange = firstPaceRange.toColumns(),
        maxStageNumber = maxStageNumber,
        ruleVersion = ruleVersion,
        createdAt = createdAt,
        appliedAt = appliedAt,
        revision = revision,
        updatedAt = updatedAt,
        profileChangeId = profileChangeId?.toString(),
        appliedProfileGoal = appliedProfileGoal?.let { AppliedProfileGoalColumns(it.axis, it.goal?.toColumns(), it.targetDistanceMeters) },
        journeyId = journeyId?.toString(),
        journeyIndex = journeyIndex,
        kind = kind,
        fixedDurationMs = fixedDurationMs,
        finalTargetDistanceMeters = finalTargetDistanceMeters,
        finalTargetRecordMs = finalTargetRecordMs,
        journeyGoal = journeyGoal?.toColumns(),
        intermediateGoal = intermediateGoal,
        previousLadderId = previousLadderId?.toString(),
        startVdot = startVdot,
        firstGap = firstGap,
    )

/** axis가 남아 있으므로 목표가 없는 프로필도 미확인 레거시 행과 구분된다. */
data class AppliedProfileGoalColumns(
    @ColumnInfo(name = "axis") val axis: Axis,
    @Embedded(prefix = "goal_") val goal: GoalColumns?,
    @ColumnInfo(name = "target_distance_meters") val targetDistanceMeters: Double?,
) {
    fun toDomain(): AppliedProfileGoal = AppliedProfileGoal(axis, goal?.toDomain(), targetDistanceMeters)
}
