package com.learnrun.stage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.shared.time.ContractInstants;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;

/** 기반 상태 표 JDBC 접근. 모든 조회·쓰기는 user_id로 계정 범위를 건다. */
@Repository
@RequiredArgsConstructor
public class FoundationRepository {
  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  @Nullable
  public Instant userCreatedAt(UUID userId) {
    List<Instant> rows =
        jdbc.query(
            "SELECT created_at FROM users WHERE id = ?",
            (rs, rowNum) -> instant(rs, "created_at"),
            userId);
    return rows.isEmpty() ? null : rows.get(0);
  }

  public FoundationSnapshot load(UUID userId) {
    return new FoundationSnapshot(
        loadStage(userId),
        byId(
            jdbc.query(
                "SELECT * FROM goal_change_reservations WHERE user_id = ? ORDER BY changed_at, id",
                (rs, rowNum) -> goalChange(rs),
                userId),
            GoalChange::id),
        byId(
            jdbc.query(
                "SELECT * FROM measurement_results WHERE user_id = ? ORDER BY measured_at, id",
                (rs, rowNum) -> measurement(rs),
                userId),
            MeasurementResult::id),
        byId(
            jdbc.query(
                """
                SELECT r.* FROM ladder_reservations r
                JOIN measurement_results m ON m.id = r.measurement_id
                WHERE r.user_id = ?
                ORDER BY m.measured_at, r.id\
                """,
                (rs, rowNum) -> reservation(rs),
                userId),
            LadderReservation::id),
        byId(
            jdbc.query(
                "SELECT * FROM ladder_replacement_history WHERE user_id = ? ORDER BY applied_at,"
                    + " id",
                (rs, rowNum) -> history(rs),
                userId),
            LadderHistory::id),
        byId(
            jdbc.query(
                "SELECT * FROM journeys WHERE user_id = ? ORDER BY started_at, id",
                (rs, rowNum) -> journey(rs),
                userId),
            Journey::id));
  }

  public FoundationReferences references(UUID userId) {
    return new FoundationReferences() {
      @Override
      @Nullable
      public RunKind runKind(UUID runId) {
        List<RunKind> rows =
            jdbc.query(
                "SELECT kind FROM runs WHERE id = ? AND user_id = ?",
                (rs, rowNum) -> RunKind.valueOf(rs.getString("kind")),
                runId,
                userId);
        return rows.isEmpty() ? null : rows.get(0);
      }

      @Override
      public boolean isForeignId(FoundationTable table, UUID id) {
        String name =
            switch (table) {
              case GOAL_CHANGES -> "goal_change_reservations";
              case MEASUREMENTS -> "measurement_results";
              case LADDER_RESERVATIONS -> "ladder_reservations";
              case LADDER_HISTORY -> "ladder_replacement_history";
              case JOURNEYS -> "journeys";
            };
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM " + name + " WHERE id = ? AND user_id <> ?)",
                Boolean.class,
                id,
                userId));
      }

      @Override
      public boolean hasPromotedChallenge(int stageNumber) {
        return Boolean.TRUE.equals(
            jdbc.queryForObject(
                """
                SELECT EXISTS (
                    SELECT 1 FROM runs
                    WHERE user_id = ?
                      AND kind = 'CHALLENGE'
                      AND judgement_status = 'PASSED'
                      AND (judgement ->> 'promotionApplied') = 'true'
                      AND (start_snapshot ->> 'challengeStageNumber') = ?
                )\
                """,
                Boolean.class,
                userId,
                Integer.toString(stageNumber)));
      }
    };
  }

  public void insertMeasurement(UUID userId, MeasurementResult m, long revision, Instant at) {
    jdbc.update(
        """
        INSERT INTO measurement_results (
            id, user_id, run_id, type, configuration, sustained_ms, distance_meters, comfortable_pace_sec_per_km,
            end_reason, perceived_exertion, valid, invalid_reason, measured_at, axis, goal, estimated_target_time_ms,
            revision, updated_at, stage_rule_version
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?)\
        """,
        m.id(),
        userId,
        m.runId(),
        m.type().name(),
        m.configuration().name(),
        m.sustainedMs(),
        m.distanceMeters(),
        m.comfortablePaceSecPerKm(),
        m.endReason().name(),
        m.perceivedExertion(),
        m.valid(),
        m.invalidReason(),
        utc(m.measuredAt()),
        m.axis().name(),
        json(m.goal()),
        m.estimatedTargetTimeMs(),
        revision,
        utc(at),
        m.stageRuleVersion());
  }

  public void insertGoalChange(UUID userId, GoalChange c, long revision, Instant at) {
    jdbc.update(
        """
        INSERT INTO goal_change_reservations (
            id, user_id, field, previous_value, new_value, changed_at, effective_on, zone_id, status,
            applied_at, cancelled_at, revision, updated_at
        ) VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?)\
        """,
        c.id(),
        userId,
        c.field().name(),
        json(c.previousValue()),
        json(c.newValue()),
        utc(c.changedAt()),
        c.effectiveOn(),
        c.zoneId(),
        c.status().name(),
        utc(c.appliedAt()),
        utc(c.cancelledAt()),
        revision,
        utc(at));
  }

  public void updateGoalChangeStatus(UUID userId, GoalChange c, long revision, Instant at) {
    jdbc.update(
        """
        UPDATE goal_change_reservations
        SET status = ?, applied_at = ?, cancelled_at = ?, revision = ?, updated_at = ?
        WHERE id = ? AND user_id = ?\
        """,
        c.status().name(),
        utc(c.appliedAt()),
        utc(c.cancelledAt()),
        revision,
        utc(at),
        c.id(),
        userId);
  }

  public void upsertReservation(UUID userId, LadderReservation r, long revision, Instant at) {
    jdbc.update(
        """
        INSERT INTO ladder_reservations (
            id, user_id, measurement_id, axis, goal, recommended_first_goal, reason, recommended_pace, choice,
            selected_first_goal, selected_at, boundary, status, applied_ladder_id, start_stage_number, applied_at,
            applied_week, revision, updated_at, applied_journey_id, journey_kind
        ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, CAST(? AS jsonb), ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (id) DO UPDATE SET
            applied_journey_id = EXCLUDED.applied_journey_id,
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
        WHERE ladder_reservations.user_id = EXCLUDED.user_id\
        """,
        r.id(),
        userId,
        r.measurementId(),
        r.axis().name(),
        json(r.goal()),
        json(r.recommendedFirstGoal()),
        r.reason(),
        json(r.recommendedPace()),
        r.choice() != null ? r.choice().name() : null,
        json(r.selectedFirstGoal()),
        utc(r.selectedAt()),
        r.boundary().name(),
        r.status().name(),
        r.appliedLadderId(),
        r.startStageNumber(),
        utc(r.appliedAt()),
        r.appliedWeek(),
        revision,
        utc(at),
        r.appliedJourneyId(),
        name(r.journeyKind()));
  }

  /** 여정 저장. 새 행은 넣고, 진행 중이던 행은 끝낸 값(endedAt·endReason)으로 바꾼다. */
  public void upsertJourney(UUID userId, Journey j, long revision, Instant at) {
    jdbc.update(
        """
        INSERT INTO journeys (
            id, user_id, kind, axis, fixed_goal, final_goal, ladder_id, stage_count, start_basis, start_basis_id,
            started_at, ended_at, end_reason, revision, updated_at
        ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (id) DO UPDATE SET
            ended_at = EXCLUDED.ended_at,
            end_reason = EXCLUDED.end_reason,
            revision = EXCLUDED.revision,
            updated_at = EXCLUDED.updated_at
        WHERE journeys.user_id = EXCLUDED.user_id\
        """,
        j.id(),
        userId,
        j.kind().name(),
        j.axis().name(),
        json(j.fixedGoal()),
        json(j.finalGoal()),
        j.ladderId(),
        j.stageCount(),
        j.startBasis().name(),
        j.startBasisId(),
        utc(j.startedAt()),
        utc(j.endedAt()),
        name(j.endReason()),
        revision,
        utc(at));
  }

  public void upsertStage(UUID userId, StageState s, long revision, Instant at) {
    jdbc.update(
        """
        INSERT INTO stage_states (
            user_id, current_stage_number, reached_at, axis, maintenance_goal, challenge_goal, target_pace, ladder_id,
            first_stage_number, first_stage_goal, assessment_id, weekly_completed_runs, belonging_week, revision, updated_at,
            journey_id, journey_kind
        ) VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (user_id) DO UPDATE SET
            journey_id = EXCLUDED.journey_id,
            journey_kind = EXCLUDED.journey_kind,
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
            updated_at = EXCLUDED.updated_at\
        """,
        userId,
        s.currentStageNumber(),
        utc(s.reachedAt()),
        s.axis().name(),
        json(s.maintenanceGoal()),
        json(s.challengeGoal()),
        json(s.targetPace()),
        s.ladderId(),
        s.firstStageNumber(),
        json(s.firstStageGoal()),
        s.assessmentId(),
        s.weeklyCompletedRuns(),
        s.belongingWeek(),
        revision,
        utc(at),
        s.journeyId(),
        name(s.journeyKind()));
  }

  public void insertHistory(UUID userId, LadderHistory h, long revision, Instant at) {
    jdbc.update(
        """
        INSERT INTO ladder_replacement_history (
            id, user_id, previous_ladder_id, new_ladder_id, reason, reference_run_id, goal_change_reservation_id,
            selected_at, applied_at, applied_week, previous_last_stage_number, new_start_stage_number, new_axis, new_goal,
            revision, updated_at, profile_change_id, previous_journey_id, new_journey_id, new_journey_kind,
            reference_measurement_id
        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?)\
        """,
        h.id(),
        userId,
        h.previousLadderId(),
        h.newLadderId(),
        h.reason().name(),
        h.referenceRunId(),
        h.goalChangeReservationId(),
        utc(h.selectedAt()),
        utc(h.appliedAt()),
        h.appliedWeek(),
        h.previousLastStageNumber(),
        h.newStartStageNumber(),
        h.newAxis().name(),
        json(h.newGoal()),
        revision,
        utc(at),
        h.profileChangeId(),
        h.previousJourneyId(),
        h.newJourneyId(),
        name(h.newJourneyKind()),
        h.referenceMeasurementId());
  }

  /**
   * 적용된 목표 변경을 profile에 반영하고 새 profile revision을 돌려준다. profile이 없으면 null. 목표(GOAL) 적용은 RECORD 축이면
   * 목표 거리도 함께 바꾼다(data-model 3절).
   */
  @Nullable
  @SneakyThrows
  public Long applyGoalChangeToProfile(UUID userId, GoalChange change, Instant at) {
    String column;
    List<Object> args = new ArrayList<>();
    switch (change.field()) {
      case AXIS -> {
        column = "axis = ?";
        args.add(change.newValue().asText());
      }
      case WEEKLY_FREQUENCY -> {
        column = "weekly_frequency = ?";
        args.add(change.newValue().asInt());
      }
      case GOAL -> {
        Goal goal = objectMapper.treeToValue(change.newValue(), Goal.class);
        Double distance = goal.axis() == Axis.RECORD ? goal.distanceMeters() : null;
        column =
            "goal = CAST(? AS jsonb), target_distance_meters = COALESCE(?, target_distance_meters)";
        args.add(json(change.newValue()));
        args.add(distance);
      }
      default -> throw new IllegalStateException(change.field().name());
    }
    args.add(utc(at));
    args.add(userId);
    List<Long> rows =
        jdbc.query(
            "UPDATE user_profiles SET "
                + column
                + ", revision = revision + 1, updated_at = ? WHERE user_id = ? RETURNING revision",
            (rs, rowNum) -> rs.getLong("revision"),
            args.toArray());
    return rows.isEmpty() ? null : rows.get(0);
  }

  @Nullable
  private StageState loadStage(UUID userId) {
    List<StageState> rows =
        jdbc.query(
            "SELECT * FROM stage_states WHERE user_id = ?",
            (rs, rowNum) ->
                new StageState(
                    rs.getInt("current_stage_number"),
                    Objects.requireNonNull(instant(rs, "reached_at")),
                    Axis.valueOf(rs.getString("axis")),
                    Objects.requireNonNull(json(rs, "maintenance_goal", Goal.class)),
                    json(rs, "challenge_goal", Goal.class),
                    Objects.requireNonNull(json(rs, "target_pace", PaceRange.class)),
                    Objects.requireNonNull(uuid(rs, "ladder_id")),
                    rs.getInt("first_stage_number"),
                    Objects.requireNonNull(json(rs, "first_stage_goal", Goal.class)),
                    Objects.requireNonNull(uuid(rs, "assessment_id")),
                    rs.getInt("weekly_completed_runs"),
                    rs.getObject("belonging_week", LocalDate.class),
                    uuid(rs, "journey_id"),
                    enumOrNull(rs, "journey_kind", JourneyKind.class)),
            userId);
    return rows.isEmpty() ? null : rows.get(0);
  }

  private GoalChange goalChange(ResultSet rs) throws SQLException {
    return new GoalChange(
        Objects.requireNonNull(uuid(rs, "id")),
        GoalChangeField.valueOf(rs.getString("field")),
        Objects.requireNonNull(json(rs, "previous_value", JsonNode.class)),
        Objects.requireNonNull(json(rs, "new_value", JsonNode.class)),
        Objects.requireNonNull(instant(rs, "changed_at")),
        rs.getObject("effective_on", LocalDate.class),
        rs.getString("zone_id"),
        GoalChangeStatus.valueOf(rs.getString("status")),
        instant(rs, "applied_at"),
        instant(rs, "cancelled_at"));
  }

  private MeasurementResult measurement(ResultSet rs) throws SQLException {
    return new MeasurementResult(
        Objects.requireNonNull(uuid(rs, "id")),
        Objects.requireNonNull(uuid(rs, "run_id")),
        MeasurementType.valueOf(rs.getString("type")),
        MeasurementConfiguration.valueOf(rs.getString("configuration")),
        rs.getLong("sustained_ms"),
        rs.getDouble("distance_meters"),
        nullableDouble(rs, "comfortable_pace_sec_per_km"),
        MeasurementEndReason.valueOf(rs.getString("end_reason")),
        nullableInt(rs, "perceived_exertion"),
        rs.getBoolean("valid"),
        rs.getString("invalid_reason"),
        Objects.requireNonNull(instant(rs, "measured_at")),
        Axis.valueOf(rs.getString("axis")),
        json(rs, "goal", Goal.class),
        nullableLong(rs, "estimated_target_time_ms"),
        rs.getString("stage_rule_version"));
  }

  private LadderReservation reservation(ResultSet rs) throws SQLException {
    String choice = rs.getString("choice");
    return new LadderReservation(
        Objects.requireNonNull(uuid(rs, "id")),
        Objects.requireNonNull(uuid(rs, "measurement_id")),
        Axis.valueOf(rs.getString("axis")),
        json(rs, "goal", Goal.class),
        Objects.requireNonNull(json(rs, "recommended_first_goal", Goal.class)),
        rs.getString("reason"),
        Objects.requireNonNull(json(rs, "recommended_pace", PaceRange.class)),
        choice != null ? LadderChoice.valueOf(choice) : null,
        json(rs, "selected_first_goal", Goal.class),
        instant(rs, "selected_at"),
        LadderBoundary.valueOf(rs.getString("boundary")),
        LadderReservationStatus.valueOf(rs.getString("status")),
        uuid(rs, "applied_ladder_id"),
        nullableInt(rs, "start_stage_number"),
        instant(rs, "applied_at"),
        rs.getObject("applied_week", LocalDate.class),
        uuid(rs, "applied_journey_id"),
        enumOrNull(rs, "journey_kind", JourneyKind.class));
  }

  private Journey journey(ResultSet rs) throws SQLException {
    return new Journey(
        Objects.requireNonNull(uuid(rs, "id")),
        JourneyKind.valueOf(rs.getString("kind")),
        Axis.valueOf(rs.getString("axis")),
        Objects.requireNonNull(json(rs, "fixed_goal", Goal.class)),
        Objects.requireNonNull(json(rs, "final_goal", Goal.class)),
        Objects.requireNonNull(uuid(rs, "ladder_id")),
        rs.getInt("stage_count"),
        JourneyStartBasis.valueOf(rs.getString("start_basis")),
        uuid(rs, "start_basis_id"),
        Objects.requireNonNull(instant(rs, "started_at")),
        instant(rs, "ended_at"),
        enumOrNull(rs, "end_reason", JourneyEndReason.class));
  }

  private LadderHistory history(ResultSet rs) throws SQLException {
    return new LadderHistory(
        Objects.requireNonNull(uuid(rs, "id")),
        Objects.requireNonNull(uuid(rs, "previous_ladder_id")),
        Objects.requireNonNull(uuid(rs, "new_ladder_id")),
        LadderReplacementReason.valueOf(rs.getString("reason")),
        uuid(rs, "reference_run_id"),
        uuid(rs, "goal_change_reservation_id"),
        Objects.requireNonNull(instant(rs, "selected_at")),
        Objects.requireNonNull(instant(rs, "applied_at")),
        rs.getObject("applied_week", LocalDate.class),
        rs.getInt("previous_last_stage_number"),
        rs.getInt("new_start_stage_number"),
        Axis.valueOf(rs.getString("new_axis")),
        Objects.requireNonNull(json(rs, "new_goal", Goal.class)),
        uuid(rs, "profile_change_id"),
        uuid(rs, "previous_journey_id"),
        uuid(rs, "new_journey_id"),
        enumOrNull(rs, "new_journey_kind", JourneyKind.class),
        uuid(rs, "reference_measurement_id"));
  }

  @Nullable
  private static <E extends Enum<E>> E enumOrNull(ResultSet rs, String column, Class<E> type)
      throws SQLException {
    String value = rs.getString(column);
    return value == null ? null : Enum.valueOf(type, value);
  }

  @Nullable
  private static String name(@Nullable Enum<?> value) {
    return value == null ? null : value.name();
  }

  private static <T> Map<UUID, T> byId(List<T> rows, Function<T, UUID> id) {
    Map<UUID, T> map = new LinkedHashMap<>();
    rows.forEach(it -> map.put(id.apply(it), it));
    return map;
  }

  @Nullable
  @SneakyThrows
  private String json(@Nullable Object value) {
    return value == null ? null : objectMapper.writeValueAsString(value);
  }

  @Nullable
  @SneakyThrows
  private <T> T json(ResultSet rs, String column, Class<T> type) {
    String value = rs.getString(column);
    return value == null ? null : objectMapper.readValue(value, type);
  }

  @Nullable
  private static Instant instant(ResultSet rs, String column) throws SQLException {
    return ContractInstants.read(rs, column);
  }

  @Nullable
  private static UUID uuid(ResultSet rs, String column) throws SQLException {
    return rs.getObject(column, UUID.class);
  }

  @Nullable
  private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
    int value = rs.getInt(column);
    return rs.wasNull() ? null : value;
  }

  @Nullable
  private static Long nullableLong(ResultSet rs, String column) throws SQLException {
    long value = rs.getLong(column);
    return rs.wasNull() ? null : value;
  }

  @Nullable
  private static Double nullableDouble(ResultSet rs, String column) throws SQLException {
    double value = rs.getDouble(column);
    return rs.wasNull() ? null : value;
  }

  @Nullable
  private static OffsetDateTime utc(@Nullable Instant value) {
    return value == null ? null : value.atOffset(ZoneOffset.UTC);
  }
}
