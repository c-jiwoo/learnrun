package com.learnrun.stage

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.learnrun.shared.model.Axis
import com.learnrun.shared.model.Goal
import com.learnrun.shared.model.PaceRange
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID

/** 기반 상태 표 JDBC 접근. 모든 조회·쓰기는 user_id로 계정 범위를 건다. */
@Repository
class FoundationRepository(
    private val jdbc: JdbcTemplate,
    private val objectMapper: ObjectMapper,
) {
    fun userCreatedAt(userId: UUID): Instant? =
        jdbc
            .query("SELECT created_at FROM users WHERE id = ?", { rs, _ -> rs.instant("created_at") }, userId)
            .firstOrNull()

    fun load(userId: UUID): FoundationSnapshot =
        FoundationSnapshot(
            stage = loadStage(userId),
            goalChanges =
                jdbc
                    .query(
                        "SELECT * FROM goal_change_reservations WHERE user_id = ? ORDER BY changed_at, id",
                        { rs, _ -> goalChange(rs) },
                        userId,
                    ).associateByTo(LinkedHashMap()) { it.id },
            measurements =
                jdbc
                    .query(
                        "SELECT * FROM measurement_results WHERE user_id = ? ORDER BY measured_at, id",
                        { rs, _ -> measurement(rs) },
                        userId,
                    ).associateByTo(LinkedHashMap()) { it.id },
            ladderReservations =
                jdbc
                    .query(
                        """
                        SELECT r.* FROM ladder_reservations r
                        JOIN measurement_results m ON m.id = r.measurement_id
                        WHERE r.user_id = ?
                        ORDER BY m.measured_at, r.id
                        """.trimIndent(),
                        { rs, _ -> reservation(rs) },
                        userId,
                    ).associateByTo(LinkedHashMap()) { it.id },
            ladderHistory =
                jdbc
                    .query(
                        "SELECT * FROM ladder_replacement_history WHERE user_id = ? ORDER BY applied_at, id",
                        { rs, _ -> history(rs) },
                        userId,
                    ).associateByTo(LinkedHashMap()) { it.id },
        )

    fun references(userId: UUID): FoundationReferences =
        object : FoundationReferences {
            override fun runKind(runId: UUID): RunKind? =
                jdbc
                    .query(
                        "SELECT kind FROM runs WHERE id = ? AND user_id = ?",
                        { rs, _ -> RunKind.valueOf(rs.getString("kind")) },
                        runId,
                        userId,
                    ).firstOrNull()

            override fun isForeignId(
                table: FoundationTable,
                id: UUID,
            ): Boolean {
                val name =
                    when (table) {
                        FoundationTable.GOAL_CHANGES -> "goal_change_reservations"
                        FoundationTable.MEASUREMENTS -> "measurement_results"
                        FoundationTable.LADDER_RESERVATIONS -> "ladder_reservations"
                        FoundationTable.LADDER_HISTORY -> "ladder_replacement_history"
                    }
                return jdbc.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM $name WHERE id = ? AND user_id <> ?)",
                    Boolean::class.java,
                    id,
                    userId,
                ) == true
            }

            override fun hasPromotedChallenge(stageNumber: Int): Boolean =
                jdbc.queryForObject(
                    """
                    SELECT EXISTS (
                        SELECT 1 FROM runs
                        WHERE user_id = ?
                          AND kind = 'CHALLENGE'
                          AND judgement_status = 'PASSED'
                          AND (judgement ->> 'promotionApplied') = 'true'
                          AND (start_snapshot ->> 'challengeStageNumber') = ?
                    )
                    """.trimIndent(),
                    Boolean::class.java,
                    userId,
                    stageNumber.toString(),
                ) == true
        }

    fun insertMeasurement(
        userId: UUID,
        m: MeasurementResult,
        revision: Long,
        at: Instant,
    ) {
        jdbc.update(
            """
            INSERT INTO measurement_results (
                id, user_id, run_id, type, configuration, sustained_ms, distance_meters, comfortable_pace_sec_per_km,
                end_reason, perceived_exertion, valid, invalid_reason, measured_at, axis, goal, estimated_target_time_ms,
                revision, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?)
            """.trimIndent(),
            m.id,
            userId,
            m.runId,
            m.type.name,
            m.configuration.name,
            m.sustainedMs,
            m.distanceMeters,
            m.comfortablePaceSecPerKm,
            m.endReason.name,
            m.perceivedExertion,
            m.valid,
            m.invalidReason,
            m.measuredAt.utc(),
            m.axis.name,
            json(m.goal),
            m.estimatedTargetTimeMs,
            revision,
            at.utc(),
        )
    }

    fun insertGoalChange(
        userId: UUID,
        c: GoalChange,
        revision: Long,
        at: Instant,
    ) {
        jdbc.update(
            """
            INSERT INTO goal_change_reservations (
                id, user_id, field, previous_value, new_value, changed_at, effective_on, zone_id, status,
                applied_at, cancelled_at, revision, updated_at
            ) VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            c.id,
            userId,
            c.field.name,
            json(c.previousValue),
            json(c.newValue),
            c.changedAt.utc(),
            c.effectiveOn,
            c.zoneId,
            c.status.name,
            c.appliedAt?.utc(),
            c.cancelledAt?.utc(),
            revision,
            at.utc(),
        )
    }

    fun updateGoalChangeStatus(
        userId: UUID,
        c: GoalChange,
        revision: Long,
        at: Instant,
    ) {
        jdbc.update(
            """
            UPDATE goal_change_reservations
            SET status = ?, applied_at = ?, cancelled_at = ?, revision = ?, updated_at = ?
            WHERE id = ? AND user_id = ?
            """.trimIndent(),
            c.status.name,
            c.appliedAt?.utc(),
            c.cancelledAt?.utc(),
            revision,
            at.utc(),
            c.id,
            userId,
        )
    }

    fun upsertReservation(
        userId: UUID,
        r: LadderReservation,
        revision: Long,
        at: Instant,
    ) {
        jdbc.update(
            """
            INSERT INTO ladder_reservations (
                id, user_id, measurement_id, axis, goal, recommended_first_goal, reason, recommended_pace, choice,
                selected_first_goal, selected_at, boundary, status, applied_ladder_id, start_stage_number, applied_at,
                applied_week, revision, updated_at
            ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, CAST(? AS jsonb), ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (id) DO UPDATE SET
                choice = EXCLUDED.choice,
                selected_first_goal = EXCLUDED.selected_first_goal,
                selected_at = EXCLUDED.selected_at,
                status = EXCLUDED.status,
                applied_ladder_id = EXCLUDED.applied_ladder_id,
                start_stage_number = EXCLUDED.start_stage_number,
                applied_at = EXCLUDED.applied_at,
                applied_week = EXCLUDED.applied_week,
                revision = EXCLUDED.revision,
                updated_at = EXCLUDED.updated_at
            WHERE ladder_reservations.user_id = EXCLUDED.user_id
            """.trimIndent(),
            r.id,
            userId,
            r.measurementId,
            r.axis.name,
            json(r.goal),
            json(r.recommendedFirstGoal),
            r.reason,
            json(r.recommendedPace),
            r.choice?.name,
            json(r.selectedFirstGoal),
            r.selectedAt?.utc(),
            r.boundary.name,
            r.status.name,
            r.appliedLadderId,
            r.startStageNumber,
            r.appliedAt?.utc(),
            r.appliedWeek,
            revision,
            at.utc(),
        )
    }

    fun upsertStage(
        userId: UUID,
        s: StageState,
        revision: Long,
        at: Instant,
    ) {
        jdbc.update(
            """
            INSERT INTO stage_states (
                user_id, current_stage_number, reached_at, axis, maintenance_goal, challenge_goal, target_pace, ladder_id,
                first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week, revision, updated_at
            ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?)
            ON CONFLICT (user_id) DO UPDATE SET
                current_stage_number = EXCLUDED.current_stage_number,
                reached_at = EXCLUDED.reached_at,
                axis = EXCLUDED.axis,
                maintenance_goal = EXCLUDED.maintenance_goal,
                challenge_goal = EXCLUDED.challenge_goal,
                target_pace = EXCLUDED.target_pace,
                ladder_id = EXCLUDED.ladder_id,
                first_stage_number = EXCLUDED.first_stage_number,
                first_stage_goal = EXCLUDED.first_stage_goal,
                assessment_id = EXCLUDED.assessment_id,
                weekly_completed_runs = EXCLUDED.weekly_completed_runs,
                belonging_week = EXCLUDED.belonging_week,
                revision = EXCLUDED.revision,
                updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            userId,
            s.currentStageNumber,
            s.reachedAt.utc(),
            s.axis.name,
            json(s.maintenanceGoal),
            json(s.challengeGoal),
            json(s.targetPace),
            s.ladderId,
            s.firstStageNumber,
            json(s.firstStageGoal),
            s.assessmentId,
            s.weeklyCompletedRuns,
            s.belongingWeek,
            revision,
            at.utc(),
        )
    }

    fun insertHistory(
        userId: UUID,
        h: LadderHistory,
        revision: Long,
        at: Instant,
    ) {
        jdbc.update(
            """
            INSERT INTO ladder_replacement_history (
                id, user_id, previous_ladder_id, new_ladder_id, reason, reference_run_id, goal_change_reservation_id,
                selected_at, applied_at, applied_week, previous_last_stage_number, new_start_stage_number, new_axis, new_goal,
                revision, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
            """.trimIndent(),
            h.id,
            userId,
            h.previousLadderId,
            h.newLadderId,
            h.reason.name,
            h.referenceRunId,
            h.goalChangeReservationId,
            h.selectedAt.utc(),
            h.appliedAt.utc(),
            h.appliedWeek,
            h.previousLastStageNumber,
            h.newStartStageNumber,
            h.newAxis.name,
            json(h.newGoal),
            revision,
            at.utc(),
        )
    }

    /**
     * 적용된 목표 변경을 profile에 반영하고 새 profile revision을 돌려준다. profile이 없으면 null.
     * 목표(GOAL) 적용은 RECORD 축이면 목표 거리도 함께 바꾼다(data-model 3절).
     */
    fun applyGoalChangeToProfile(
        userId: UUID,
        change: GoalChange,
        at: Instant,
    ): Long? {
        val (column, value) =
            when (change.field) {
                GoalChangeField.AXIS -> {
                    "axis = ?" to change.newValue.asText()
                }

                GoalChangeField.WEEKLY_FREQUENCY -> {
                    "weekly_frequency = ?" to change.newValue.asInt()
                }

                GoalChangeField.GOAL -> {
                    val goal = objectMapper.treeToValue(change.newValue, Goal::class.java)
                    val distance = if (goal.axis == Axis.RECORD) goal.distanceMeters else null
                    "goal = CAST(? AS jsonb), target_distance_meters = COALESCE(?, target_distance_meters)" to
                        listOf(json(change.newValue), distance)
                }
            }
        val args = (if (value is List<*>) value else listOf(value)) + listOf(at.utc(), userId)
        return jdbc
            .query(
                "UPDATE user_profiles SET $column, revision = revision + 1, updated_at = ? WHERE user_id = ? RETURNING revision",
                { rs, _ -> rs.getLong("revision") },
                *args.toTypedArray(),
            ).firstOrNull()
    }

    private fun loadStage(userId: UUID): StageState? =
        jdbc
            .query(
                "SELECT * FROM stage_states WHERE user_id = ?",
                { rs, _ ->
                    StageState(
                        currentStageNumber = rs.getInt("current_stage_number"),
                        reachedAt = rs.instant("reached_at")!!,
                        axis = Axis.valueOf(rs.getString("axis")),
                        maintenanceGoal = rs.json("maintenance_goal", Goal::class.java)!!,
                        challengeGoal = rs.json("challenge_goal", Goal::class.java),
                        targetPace = rs.json("target_pace", PaceRange::class.java)!!,
                        ladderId = rs.uuid("ladder_id")!!,
                        firstStageNumber = rs.getInt("first_stage_number"),
                        firstStageGoal = rs.json("first_stage_goal", Goal::class.java)!!,
                        assessmentId = rs.uuid("assessment_id")!!,
                        weeklyCompletedRuns = rs.getInt("weekly_completed_runs"),
                        belongingWeek = rs.getObject("belonging_week", LocalDate::class.java),
                    )
                },
                userId,
            ).firstOrNull()

    private fun goalChange(rs: ResultSet) =
        GoalChange(
            id = rs.uuid("id")!!,
            field = GoalChangeField.valueOf(rs.getString("field")),
            previousValue = rs.json("previous_value", JsonNode::class.java)!!,
            newValue = rs.json("new_value", JsonNode::class.java)!!,
            changedAt = rs.instant("changed_at")!!,
            effectiveOn = rs.getObject("effective_on", LocalDate::class.java),
            zoneId = rs.getString("zone_id"),
            status = GoalChangeStatus.valueOf(rs.getString("status")),
            appliedAt = rs.instant("applied_at"),
            cancelledAt = rs.instant("cancelled_at"),
        )

    private fun measurement(rs: ResultSet) =
        MeasurementResult(
            id = rs.uuid("id")!!,
            runId = rs.uuid("run_id")!!,
            type = MeasurementType.valueOf(rs.getString("type")),
            configuration = MeasurementConfiguration.valueOf(rs.getString("configuration")),
            sustainedMs = rs.getLong("sustained_ms"),
            distanceMeters = rs.getDouble("distance_meters"),
            comfortablePaceSecPerKm = rs.nullableDouble("comfortable_pace_sec_per_km"),
            endReason = MeasurementEndReason.valueOf(rs.getString("end_reason")),
            perceivedExertion = rs.nullableInt("perceived_exertion"),
            valid = rs.getBoolean("valid"),
            invalidReason = rs.getString("invalid_reason"),
            measuredAt = rs.instant("measured_at")!!,
            axis = Axis.valueOf(rs.getString("axis")),
            goal = rs.json("goal", Goal::class.java),
            estimatedTargetTimeMs = rs.nullableLong("estimated_target_time_ms"),
        )

    private fun reservation(rs: ResultSet) =
        LadderReservation(
            id = rs.uuid("id")!!,
            measurementId = rs.uuid("measurement_id")!!,
            axis = Axis.valueOf(rs.getString("axis")),
            goal = rs.json("goal", Goal::class.java),
            recommendedFirstGoal = rs.json("recommended_first_goal", Goal::class.java)!!,
            reason = rs.getString("reason"),
            recommendedPace = rs.json("recommended_pace", PaceRange::class.java)!!,
            choice = rs.getString("choice")?.let { LadderChoice.valueOf(it) },
            selectedFirstGoal = rs.json("selected_first_goal", Goal::class.java),
            selectedAt = rs.instant("selected_at"),
            boundary = LadderBoundary.valueOf(rs.getString("boundary")),
            status = LadderReservationStatus.valueOf(rs.getString("status")),
            appliedLadderId = rs.uuid("applied_ladder_id"),
            startStageNumber = rs.nullableInt("start_stage_number"),
            appliedAt = rs.instant("applied_at"),
            appliedWeek = rs.getObject("applied_week", LocalDate::class.java),
        )

    private fun history(rs: ResultSet) =
        LadderHistory(
            id = rs.uuid("id")!!,
            previousLadderId = rs.uuid("previous_ladder_id")!!,
            newLadderId = rs.uuid("new_ladder_id")!!,
            reason = LadderReplacementReason.valueOf(rs.getString("reason")),
            referenceRunId = rs.uuid("reference_run_id"),
            goalChangeReservationId = rs.uuid("goal_change_reservation_id"),
            selectedAt = rs.instant("selected_at")!!,
            appliedAt = rs.instant("applied_at")!!,
            appliedWeek = rs.getObject("applied_week", LocalDate::class.java),
            previousLastStageNumber = rs.getInt("previous_last_stage_number"),
            newStartStageNumber = rs.getInt("new_start_stage_number"),
            newAxis = Axis.valueOf(rs.getString("new_axis")),
            newGoal = rs.json("new_goal", Goal::class.java)!!,
        )

    private fun json(value: Any?): String? = value?.let { objectMapper.writeValueAsString(it) }

    private fun <T> ResultSet.json(
        column: String,
        type: Class<T>,
    ): T? = getString(column)?.let { objectMapper.readValue(it, type) }

    private fun ResultSet.instant(column: String): Instant? = getObject(column, OffsetDateTime::class.java)?.toInstant()

    private fun ResultSet.uuid(column: String): UUID? = getObject(column, UUID::class.java)

    private fun ResultSet.nullableInt(column: String): Int? = getInt(column).takeUnless { wasNull() }

    private fun ResultSet.nullableLong(column: String): Long? = getLong(column).takeUnless { wasNull() }

    private fun ResultSet.nullableDouble(column: String): Double? = getDouble(column).takeUnless { wasNull() }

    private fun Instant.utc(): OffsetDateTime = atOffset(ZoneOffset.UTC)
}
