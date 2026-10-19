package com.learnrun.stage

import com.learnrun.shared.error.BusinessRuleException
import com.learnrun.shared.error.ErrorCodes
import com.learnrun.shared.model.Axis
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import java.util.UUID

/** 한 계정의 기반 상태 행 묶음. id 기준 map이다. */
data class FoundationSnapshot(
    val stage: StageState?,
    val goalChanges: Map<UUID, GoalChange>,
    val measurements: Map<UUID, MeasurementResult>,
    val ladderReservations: Map<UUID, LadderReservation>,
    val ladderHistory: Map<UUID, LadderHistory>,
) {
    companion object {
        val EMPTY = FoundationSnapshot(null, emptyMap(), emptyMap(), emptyMap(), emptyMap())
    }
}

enum class RunKind {
    ASSESSMENT,
    MAINTENANCE,
    CHALLENGE,
    INTERVAL,
}

/** 검증에 필요한 다른 표 조회. 모두 현재 계정 범위다. */
interface FoundationReferences {
    /** 이 계정의 run kind. 없거나 다른 계정 run이면 null. */
    fun runKind(runId: UUID): RunKind?

    /** 다른 계정이 이미 쓰는 id인지(같은 표 기준). */
    fun isForeignId(
        table: FoundationTable,
        id: UUID,
    ): Boolean

    /** 판정 PASSED·승급 반영된 도전 run 중 도전 단계가 [stageNumber]인 것이 있는지. */
    fun hasPromotedChallenge(stageNumber: Int): Boolean
}

enum class FoundationTable {
    GOAL_CHANGES,
    MEASUREMENTS,
    LADDER_RESERVATIONS,
    LADDER_HISTORY,
}

/** 저장할 변경. inserts·updates는 id 기준이고 [appliedGoalChanges]는 profile에 반영할 예약이다. */
data class FoundationPlan(
    val after: FoundationSnapshot,
    val stageChanged: Boolean,
    val goalChangeInserts: List<GoalChange>,
    val goalChangeUpdates: List<GoalChange>,
    val measurementInserts: List<MeasurementResult>,
    val reservationInserts: List<LadderReservation>,
    val reservationUpdates: List<LadderReservation>,
    val historyInserts: List<LadderHistory>,
    val appliedGoalChanges: List<GoalChange>,
) {
    val hasChanges: Boolean
        get() =
            stageChanged ||
                listOf(
                    goalChangeInserts,
                    goalChangeUpdates,
                    measurementInserts,
                    reservationInserts,
                    reservationUpdates,
                    historyInserts,
                ).any { it.isNotEmpty() }
}

/**
 * `POST /me/foundation:sync`의 상태 전이 검증(data-model 3·4·9~11절). DB 없이 도는 순수 규칙이다.
 * 위반은 422 INVALID_TRANSITION. 004 승급 규칙 같은 후속 규칙은 [FoundationSyncHook]으로 붙인다.
 */
object FoundationTransitions {
    /** 변경 당시 시간대의 다음 주 월요일. 오늘이 월요일이어도 다음 월요일이다(data-model 3절). */
    fun effectiveOn(
        changedAt: Instant,
        zoneId: ZoneId,
    ): LocalDate = changedAt.atZone(zoneId).toLocalDate().with(TemporalAdjusters.next(DayOfWeek.MONDAY))

    fun plan(
        before: FoundationSnapshot,
        mutation: FoundationMutation,
        refs: FoundationReferences,
    ): FoundationPlan {
        checkForeignIds(mutation, refs)
        val measurements = planMeasurements(before, mutation, refs)
        val goalChanges = planGoalChanges(before, mutation)
        val afterMeasurements = before.measurements + measurements.associateBy { it.id }
        val afterGoalChanges = before.goalChanges + (goalChanges.inserts + goalChanges.updates).associateBy { it.id }
        val reservations = planReservations(before, mutation, afterMeasurements)
        val afterReservations = before.ladderReservations + (reservations.inserts + reservations.updates).associateBy { it.id }
        val historyInserts = planHistory(before, mutation, afterGoalChanges, refs)
        val afterStage = mutation.stage ?: before.stage
        val after =
            FoundationSnapshot(
                stage = afterStage,
                goalChanges = afterGoalChanges,
                measurements = afterMeasurements,
                ladderReservations = afterReservations,
                ladderHistory = before.ladderHistory + historyInserts.associateBy { it.id },
            )
        val stageChanged = afterStage != before.stage
        checkStage(before, after, stageChanged, reservations, historyInserts, refs)
        return FoundationPlan(
            after = after,
            stageChanged = stageChanged,
            goalChangeInserts = goalChanges.inserts,
            goalChangeUpdates = goalChanges.updates,
            measurementInserts = measurements,
            reservationInserts = reservations.inserts,
            reservationUpdates = reservations.updates,
            historyInserts = historyInserts,
            appliedGoalChanges = goalChanges.newlyApplied.sortedBy { it.appliedAt },
        )
    }

    private fun checkForeignIds(
        mutation: FoundationMutation,
        refs: FoundationReferences,
    ) {
        val ids =
            mutation.goalChanges.map { FoundationTable.GOAL_CHANGES to it.id } +
                mutation.measurements.map { FoundationTable.MEASUREMENTS to it.id } +
                mutation.ladderReservations.map { FoundationTable.LADDER_RESERVATIONS to it.id } +
                mutation.ladderHistory.map { FoundationTable.LADDER_HISTORY to it.id }
        ids.firstOrNull { (table, id) -> refs.isForeignId(table, id) }?.let { (_, id) ->
            reject(id, "ID_UNAVAILABLE", "이미 쓰인 id예요.")
        }
    }

    // 측정 결과는 003이 한 번 만들고 바꾸지 않는다.
    private fun planMeasurements(
        before: FoundationSnapshot,
        mutation: FoundationMutation,
        refs: FoundationReferences,
    ): List<MeasurementResult> {
        val inserts = mutableListOf<MeasurementResult>()
        val usedRunIds =
            before.measurements.values
                .associateBy { it.runId }
                .toMutableMap()
        for (m in mutation.measurements) {
            val existing = before.measurements[m.id]
            if (existing != null) {
                if (existing != m) reject(m.id, "MEASUREMENT_IMMUTABLE", "측정 결과는 바꿀 수 없어요.")
                continue
            }
            if (refs.runKind(m.runId) != RunKind.ASSESSMENT) {
                reject(m.id, "RUN_NOT_FOUND", "측정 결과의 측정 달리기를 먼저 동기화해야 해요.")
            }
            if (usedRunIds.containsKey(m.runId)) reject(m.id, "RUN_ALREADY_MEASURED", "한 측정 달리기에는 결과가 하나예요.")
            if (m.valid && (m.perceivedExertion == null || m.invalidReason != null)) {
                reject(m.id, "MEASUREMENT_VALIDITY", "유효한 측정은 체감이 있고 무효 사유가 없어야 해요.")
            }
            if (!m.valid && (m.perceivedExertion != null || m.invalidReason == null)) {
                reject(m.id, "MEASUREMENT_VALIDITY", "무효 측정은 체감이 없고 무효 사유가 있어야 해요.")
            }
            if (m.goal != null && m.goal.axis != m.axis) reject(m.id, "AXIS_MISMATCH", "측정 목표의 축이 측정 축과 달라요.")
            if (m.estimatedTargetTimeMs != null && (m.axis != Axis.RECORD || !m.valid)) {
                reject(m.id, "ESTIMATE_NOT_ALLOWED", "예상 기록은 기록 줄이기 축의 유효 측정에만 있어요.")
            }
            usedRunIds[m.runId] = m
            inserts += m
        }
        return inserts
    }

    private class GoalChangePlan(
        val inserts: List<GoalChange>,
        val updates: List<GoalChange>,
        val newlyApplied: List<GoalChange>,
    )

    private fun planGoalChanges(
        before: FoundationSnapshot,
        mutation: FoundationMutation,
    ): GoalChangePlan {
        val inserts = mutableListOf<GoalChange>()
        val updates = mutableListOf<GoalChange>()
        val applied = mutableListOf<GoalChange>()
        for (c in mutation.goalChanges) {
            checkGoalChangeShape(c)
            val existing = before.goalChanges[c.id]
            if (existing == null) {
                inserts += c
                if (c.status == GoalChangeStatus.APPLIED) applied += c
                continue
            }
            val sameRequest =
                existing.copy(status = c.status, appliedAt = c.appliedAt, cancelledAt = c.cancelledAt) == c
            if (!sameRequest) reject(c.id, "GOAL_CHANGE_IMMUTABLE", "예약 내용은 바꿀 수 없어요. 새 예약을 만들어 주세요.")
            if (existing == c) continue
            // PENDING → APPLIED/CANCELLED만 허용한다. 적용·취소된 예약은 바꾸지 않는다.
            if (existing.status != GoalChangeStatus.PENDING) {
                reject(c.id, "GOAL_CHANGE_FINAL", "적용되거나 취소된 예약은 바꿀 수 없어요.")
            }
            updates += c
            if (c.status == GoalChangeStatus.APPLIED) applied += c
        }
        val after = before.goalChanges + (inserts + updates).associateBy { it.id }
        after.values
            .filter { it.status == GoalChangeStatus.PENDING }
            .groupBy { it.field }
            .values
            .firstOrNull { it.size > 1 }
            ?.let { reject(it.last().id, "DUPLICATE_PENDING", "같은 항목의 대기 중 예약은 하나만 둘 수 있어요. 이전 예약을 취소해 주세요.") }
        return GoalChangePlan(inserts, updates, applied)
    }

    private fun checkGoalChangeShape(c: GoalChange) {
        val zone = ZoneId.of(c.zoneId)
        if (c.effectiveOn != effectiveOn(c.changedAt, zone)) {
            reject(c.id, "EFFECTIVE_ON_MISMATCH", "적용일은 변경한 날의 다음 주 월요일이어야 해요.")
        }
        val consistent =
            when (c.status) {
                GoalChangeStatus.PENDING -> c.appliedAt == null && c.cancelledAt == null
                GoalChangeStatus.APPLIED -> c.appliedAt != null && c.cancelledAt == null
                GoalChangeStatus.CANCELLED -> c.cancelledAt != null && c.appliedAt == null
            }
        if (!consistent) reject(c.id, "STATUS_TIMESTAMPS", "예약 상태와 적용·취소 시각이 맞지 않아요.")
        c.appliedAt?.let {
            if (it.isBefore(c.effectiveOn.atStartOfDay(zone).toInstant())) {
                reject(c.id, "APPLIED_TOO_EARLY", "적용일 전에는 예약을 적용할 수 없어요.")
            }
        }
        c.cancelledAt?.let { if (it.isBefore(c.changedAt)) reject(c.id, "CANCELLED_BEFORE_CHANGE", "취소 시각이 변경 시각보다 빨라요.") }
    }

    private class ReservationPlan(
        val inserts: List<LadderReservation>,
        val updates: List<LadderReservation>,
        val newlyApplied: List<LadderReservation>,
    )

    private val reachable: Map<LadderBoundary, Map<LadderReservationStatus, Set<LadderReservationStatus>>> =
        mapOf(
            // 첫 측정: 선택 확정 때 바로 APPLIED(초기 stage 생성)
            LadderBoundary.INITIAL_SELECTION to
                mapOf(
                    LadderReservationStatus.AWAITING_SELECTION to
                        setOf(LadderReservationStatus.APPLIED, LadderReservationStatus.CANCELLED),
                ),
            // 재측정: AWAITING → RESERVED → APPLIED, KEEP은 AWAITING → KEPT
            LadderBoundary.NEXT_STAGE_RUN to
                mapOf(
                    LadderReservationStatus.AWAITING_SELECTION to
                        setOf(
                            LadderReservationStatus.RESERVED,
                            LadderReservationStatus.KEPT,
                            LadderReservationStatus.CANCELLED,
                        ),
                    LadderReservationStatus.RESERVED to setOf(LadderReservationStatus.APPLIED, LadderReservationStatus.CANCELLED),
                ),
        )

    private fun canReach(
        boundary: LadderBoundary,
        from: LadderReservationStatus,
        to: LadderReservationStatus,
    ): Boolean {
        if (from == to) return true
        val edges = reachable.getValue(boundary)
        val seen = mutableSetOf(from)
        val queue = ArrayDeque(listOf(from))
        while (queue.isNotEmpty()) {
            val next = edges[queue.removeFirst()].orEmpty()
            if (to in next) return true
            next.filter { seen.add(it) }.forEach { queue.addLast(it) }
        }
        return false
    }

    private fun planReservations(
        before: FoundationSnapshot,
        mutation: FoundationMutation,
        measurements: Map<UUID, MeasurementResult>,
    ): ReservationPlan {
        val inserts = mutableListOf<LadderReservation>()
        val updates = mutableListOf<LadderReservation>()
        val applied = mutableListOf<LadderReservation>()
        for (r in mutation.ladderReservations) {
            checkReservationShape(r, measurements)
            val existing = before.ladderReservations[r.id]
            if (existing == null) {
                if (!canReach(r.boundary, LadderReservationStatus.AWAITING_SELECTION, r.status)) {
                    reject(r.id, "RESERVATION_TRANSITION", "이 사다리 예약 상태로 바꿀 수 없어요.")
                }
                inserts += r
                if (r.status == LadderReservationStatus.APPLIED) applied += r
                continue
            }
            if (existing == r) continue
            val fixed =
                existing.copy(
                    choice = r.choice,
                    selectedFirstGoal = r.selectedFirstGoal,
                    selectedAt = r.selectedAt,
                    status = r.status,
                    appliedLadderId = r.appliedLadderId,
                    startStageNumber = r.startStageNumber,
                    appliedAt = r.appliedAt,
                    appliedWeek = r.appliedWeek,
                ) == r
            if (!fixed) reject(r.id, "RESERVATION_IMMUTABLE", "사다리 추천 내용은 바꿀 수 없어요.")
            if (existing.choice != null &&
                (existing.choice != r.choice || existing.selectedFirstGoal != r.selectedFirstGoal || existing.selectedAt != r.selectedAt)
            ) {
                reject(r.id, "SELECTION_FINAL", "이미 고른 사다리는 바꿀 수 없어요.")
            }
            if (existing.status == LadderReservationStatus.APPLIED && existing != r) {
                reject(r.id, "RESERVATION_FINAL", "적용된 사다리 예약은 바꿀 수 없어요.")
            }
            if (!canReach(r.boundary, existing.status, r.status)) {
                reject(r.id, "RESERVATION_TRANSITION", "이 사다리 예약 상태로 바꿀 수 없어요.")
            }
            updates += r
            if (r.status == LadderReservationStatus.APPLIED) applied += r
        }
        return ReservationPlan(inserts, updates, applied)
    }

    private fun checkReservationShape(
        r: LadderReservation,
        measurements: Map<UUID, MeasurementResult>,
    ) {
        val measurement = measurements[r.measurementId] ?: reject(r.id, "MEASUREMENT_NOT_FOUND", "예약의 측정 결과가 없어요.")
        if (!measurement.valid) reject(r.id, "INVALID_MEASUREMENT", "무효 측정으로는 사다리를 만들 수 없어요.")
        val expectedType =
            when (r.boundary) {
                LadderBoundary.INITIAL_SELECTION -> MeasurementType.FIRST
                LadderBoundary.NEXT_STAGE_RUN -> MeasurementType.REASSESSMENT
            }
        if (measurement.type != expectedType) reject(r.id, "BOUNDARY_MISMATCH", "측정 종류와 예약 적용 시점이 맞지 않아요.")
        val selected = r.choice != null && r.selectedFirstGoal != null && r.selectedAt != null
        val shapeOk =
            when (r.status) {
                LadderReservationStatus.AWAITING_SELECTION -> {
                    r.choice == null && r.selectedFirstGoal == null && r.selectedAt == null
                }

                LadderReservationStatus.RESERVED -> {
                    selected
                }

                LadderReservationStatus.KEPT -> {
                    selected && r.choice == LadderChoice.KEEP
                }

                LadderReservationStatus.APPLIED -> {
                    selected && r.appliedLadderId != null && r.startStageNumber != null && r.appliedAt != null && r.appliedWeek != null
                }

                LadderReservationStatus.CANCELLED -> {
                    true
                }
            }
        val appliedFieldsEmpty = r.appliedLadderId == null && r.startStageNumber == null && r.appliedAt == null && r.appliedWeek == null
        if (r.status != LadderReservationStatus.APPLIED && !appliedFieldsEmpty) {
            reject(r.id, "RESERVATION_FIELDS", "적용 전 예약에는 적용 값이 없어야 해요.")
        }
        if (!shapeOk) reject(r.id, "RESERVATION_FIELDS", "사다리 예약 상태에 필요한 값이 없거나 남아 있어요.")
        if (r.choice == LadderChoice.KEEP && r.boundary != LadderBoundary.NEXT_STAGE_RUN) {
            reject(r.id, "KEEP_NOT_ALLOWED", "현재 사다리 유지는 재측정에서만 고를 수 있어요.")
        }
        if (r.status == LadderReservationStatus.APPLIED && r.choice == LadderChoice.KEEP) {
            reject(r.id, "KEEP_NOT_ALLOWED", "유지를 고른 예약은 적용하지 않아요.")
        }
    }

    // 교체 이력은 append-only다(data-model 11절).
    private fun planHistory(
        before: FoundationSnapshot,
        mutation: FoundationMutation,
        goalChanges: Map<UUID, GoalChange>,
        refs: FoundationReferences,
    ): List<LadderHistory> {
        val inserts = mutableListOf<LadderHistory>()
        for (h in mutation.ladderHistory) {
            val existing = before.ladderHistory[h.id]
            if (existing != null) {
                if (existing != h) reject(h.id, "HISTORY_APPEND_ONLY", "사다리 교체 이력은 바꿀 수 없어요.")
                continue
            }
            if (h.newStartStageNumber != h.previousLastStageNumber + 1) {
                reject(h.id, "HISTORY_START_STAGE", "새 사다리는 이전 마지막 단계 다음 번호에서 시작해요.")
            }
            when (h.reason) {
                LadderReplacementReason.REASSESSMENT -> {
                    if (h.referenceRunId == null || refs.runKind(h.referenceRunId) == null) {
                        reject(h.id, "HISTORY_REFERENCE", "재측정 교체에는 이 계정의 기준 달리기가 있어야 해요.")
                    }
                }

                LadderReplacementReason.GOAL_CHANGE -> {
                    val change = h.goalChangeReservationId?.let { goalChanges[it] }
                    if (change?.status != GoalChangeStatus.APPLIED) {
                        reject(h.id, "HISTORY_REFERENCE", "목표 변경 교체에는 적용된 목표 변경 예약이 있어야 해요.")
                    }
                }
            }
            inserts += h
        }
        if (inserts.size > 1) reject(inserts[1].id, "HISTORY_ONE_PER_SYNC", "사다리 교체는 한 번에 하나씩 보내 주세요.")
        return inserts
    }

    private fun checkStage(
        before: FoundationSnapshot,
        after: FoundationSnapshot,
        stageChanged: Boolean,
        reservations: ReservationPlan,
        historyInserts: List<LadderHistory>,
        refs: FoundationReferences,
    ) {
        val stage = after.stage
        val initialApplied = reservations.newlyApplied.filter { it.boundary == LadderBoundary.INITIAL_SELECTION }
        val nextApplied = reservations.newlyApplied.filter { it.boundary == LadderBoundary.NEXT_STAGE_RUN }
        val anyId = stage?.ladderId ?: UUID(0, 0)

        // 첫 사다리 선택: 예약 APPLIED와 첫 StageState가 같은 mutation으로 와야 한다(selectLadder).
        initialApplied.forEach { r ->
            if (before.stage != null) reject(r.id, "STAGE_EXISTS", "첫 사다리는 스테이지가 없을 때만 적용해요.")
            if (stage == null ||
                stage.ladderId != r.appliedLadderId ||
                r.startStageNumber != 1 ||
                stage.firstStageNumber != 1 ||
                stage.currentStageNumber != 1 ||
                stage.firstStageGoal != r.selectedFirstGoal ||
                stage.assessmentId != r.measurementId
            ) {
                reject(r.id, "INITIAL_STAGE_MISMATCH", "첫 사다리 적용과 첫 스테이지가 함께 와야 하고 값이 맞아야 해요.")
            }
        }
        if (initialApplied.size > 1) reject(initialApplied[1].id, "INITIAL_STAGE_MISMATCH", "첫 사다리는 하나만 적용해요.")

        // 재측정 사다리 적용: 교체 이력과 스테이지 교체가 함께 와야 한다.
        nextApplied.forEach { r ->
            val history = historyInserts.firstOrNull { it.newLadderId == r.appliedLadderId }
            if (stage == null || stage.ladderId != r.appliedLadderId || history?.reason != LadderReplacementReason.REASSESSMENT) {
                reject(r.id, "REPLACEMENT_MISMATCH", "재측정 사다리 적용에는 교체 이력과 새 스테이지가 함께 있어야 해요.")
            }
        }

        if (!stageChanged) {
            historyInserts.firstOrNull()?.let { reject(it.id, "REPLACEMENT_MISMATCH", "교체 이력에 맞는 스테이지 변경이 없어요.") }
            return
        }
        checkNotNull(stage)
        if (stage.assessmentId !in after.measurements) reject(anyId, "MEASUREMENT_NOT_FOUND", "스테이지의 측정 결과가 없어요.")
        val previous = before.stage
        if (previous == null) {
            if (initialApplied.isEmpty()) reject(anyId, "STAGE_CREATE", "스테이지는 첫 사다리 선택으로만 만들어요.")
            return
        }
        if (stage.ladderId != previous.ladderId) {
            val history =
                historyInserts.singleOrNull()
                    ?: reject(anyId, "REPLACEMENT_MISMATCH", "사다리를 바꾸려면 교체 이력이 함께 있어야 해요.")
            val matches =
                history.previousLadderId == previous.ladderId &&
                    history.newLadderId == stage.ladderId &&
                    history.previousLastStageNumber == previous.currentStageNumber &&
                    history.newStartStageNumber == stage.firstStageNumber &&
                    stage.currentStageNumber == stage.firstStageNumber &&
                    history.newAxis == stage.axis
            if (!matches) reject(history.id, "REPLACEMENT_MISMATCH", "교체 이력과 새 스테이지 값이 맞지 않아요.")
            return
        }
        historyInserts.firstOrNull()?.let { reject(it.id, "REPLACEMENT_MISMATCH", "교체 이력에 맞는 사다리 변경이 없어요.") }
        if (stage.firstStageNumber != previous.firstStageNumber ||
            stage.firstStageGoal != previous.firstStageGoal ||
            stage.assessmentId != previous.assessmentId
        ) {
            reject(anyId, "STAGE_LADDER_FIXED", "사다리를 바꾸지 않으면 첫 단계와 측정은 그대로예요.")
        }
        when (stage.currentStageNumber - previous.currentStageNumber) {
            0 -> {
                if (stage.reachedAt != previous.reachedAt) reject(anyId, "STAGE_REACHED_AT", "단계가 그대로면 도달 시각도 그대로예요.")
            }

            1 -> {
                // 임의 승급 거절: 판정 통과·승급 반영된 도전 run이 있어야 한다.
                if (!refs.hasPromotedChallenge(stage.currentStageNumber)) {
                    reject(anyId, "PROMOTION_NOT_JUDGED", "판정으로 확정된 승급이 없어요.")
                }
                if (!stage.reachedAt.isAfter(previous.reachedAt)) reject(anyId, "STAGE_REACHED_AT", "승급 도달 시각이 이전보다 늦어야 해요.")
            }

            else -> {
                reject(anyId, "STAGE_NUMBER", "스테이지는 한 단계씩만 오르고 내려가지 않아요.")
            }
        }
    }

    private fun reject(
        id: UUID,
        reason: String,
        message: String,
    ): Nothing =
        throw BusinessRuleException(
            ErrorCodes.INVALID_TRANSITION,
            message,
            mapOf("id" to id.toString(), "reason" to reason),
        )
}
