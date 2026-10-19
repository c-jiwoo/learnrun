package com.learnrun.stage

import com.fasterxml.jackson.databind.JsonNode
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.shared.model.PaceRange
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

// openapi.yaml 1.1.0 FoundationState·FoundationMutation과 하위 schema. 필드 이름은 계약과 같다.

data class StageState(
    val currentStageNumber: Int,
    val reachedAt: Instant,
    val axis: Axis,
    val maintenanceGoal: Goal,
    // 1.1.0: 최고 단계면 null(004 FR-010)
    val challengeGoal: Goal?,
    val targetPace: PaceRange,
    val ladderId: UUID,
    val firstStageNumber: Int,
    val firstStageGoal: Goal,
    val assessmentId: UUID,
    val weeklyCompletedRuns: Int,
    val belongingWeek: LocalDate,
)

enum class GoalChangeField {
    AXIS,
    GOAL,
    WEEKLY_FREQUENCY,
}

enum class GoalChangeStatus {
    PENDING,
    APPLIED,
    CANCELLED,
}

data class GoalChange(
    val id: UUID,
    val field: GoalChangeField,
    // field에 맞는 Axis·Goal·Int. 검증 뒤 FoundationPayloadValidator가 정규화한 값이다.
    val previousValue: JsonNode,
    val newValue: JsonNode,
    val changedAt: Instant,
    val effectiveOn: LocalDate,
    val zoneId: String,
    val status: GoalChangeStatus,
    val appliedAt: Instant?,
    val cancelledAt: Instant?,
)

enum class MeasurementType {
    FIRST,
    REASSESSMENT,
}

enum class MeasurementConfiguration {
    WALK_RUN,
    COMFORTABLE,
}

enum class MeasurementEndReason {
    USER,
    STOP,
    GOAL,
    SAFETY_LIMIT,
    APP_EXIT,
    PERMISSION_REVOKED,
}

data class MeasurementResult(
    val id: UUID,
    val runId: UUID,
    val type: MeasurementType,
    val configuration: MeasurementConfiguration,
    val sustainedMs: Long,
    val distanceMeters: Double,
    val comfortablePaceSecPerKm: Double?,
    val endReason: MeasurementEndReason,
    val perceivedExertion: Int?,
    val valid: Boolean,
    val invalidReason: String?,
    val measuredAt: Instant,
    val axis: Axis,
    val goal: Goal?,
    // 1.1.0 선택 필드. 1.0.0 payload에는 없어 null로 읽는다.
    val estimatedTargetTimeMs: Long? = null,
)

enum class LadderChoice {
    DEFAULT,
    EASIER,
    KEEP,
}

enum class LadderBoundary {
    INITIAL_SELECTION,
    NEXT_STAGE_RUN,
}

enum class LadderReservationStatus {
    AWAITING_SELECTION,
    RESERVED,
    APPLIED,
    CANCELLED,
    KEPT,
}

data class LadderReservation(
    val id: UUID,
    val measurementId: UUID,
    val axis: Axis,
    val goal: Goal?,
    val recommendedFirstGoal: Goal,
    val reason: String,
    val recommendedPace: PaceRange,
    val choice: LadderChoice?,
    val selectedFirstGoal: Goal?,
    val selectedAt: Instant?,
    val boundary: LadderBoundary,
    val status: LadderReservationStatus,
    val appliedLadderId: UUID?,
    val startStageNumber: Int?,
    val appliedAt: Instant?,
    val appliedWeek: LocalDate?,
)

enum class LadderReplacementReason {
    REASSESSMENT,
    GOAL_CHANGE,
}

data class LadderHistory(
    val id: UUID,
    val previousLadderId: UUID,
    val newLadderId: UUID,
    val reason: LadderReplacementReason,
    val referenceRunId: UUID?,
    val goalChangeReservationId: UUID?,
    val selectedAt: Instant,
    val appliedAt: Instant,
    val appliedWeek: LocalDate,
    val previousLastStageNumber: Int,
    val newStartStageNumber: Int,
    val newAxis: Axis,
    val newGoal: Goal,
)

data class FoundationState(
    val revision: Long,
    val updatedAt: Instant,
    val stage: StageState?,
    val goalChanges: List<GoalChange>,
    val measurements: List<MeasurementResult>,
    val ladderReservations: List<LadderReservation>,
    val ladderHistory: List<LadderHistory>,
)

/** 목록은 id 기준 upsert이고 빠진 행은 지우지 않는다. stage=null은 유지다. */
data class FoundationMutation(
    val mutationId: UUID,
    val baseRevision: Long,
    val stage: StageState?,
    val goalChanges: List<GoalChange>,
    val measurements: List<MeasurementResult>,
    val ladderReservations: List<LadderReservation>,
    val ladderHistory: List<LadderHistory>,
)
