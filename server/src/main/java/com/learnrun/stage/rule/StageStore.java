package com.learnrun.stage.rule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.time.ContractInstants;
import com.learnrun.stage.ladder.*;
import com.learnrun.stage.weekly.*;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 004 표만 저장한다. 계정 잠금과 항목 트랜잭션은 호출자가 맡는다. */
@Repository
@RequiredArgsConstructor
public class StageStore {
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  public StageLadder ladder(UUID user, UUID id) {
    return ladders(user).stream().filter(l -> l.value().id().equals(id)).findFirst().orElse(null);
  }

  public List<StageLadder> ladders(UUID user) {
    return jdbc.query(
        "SELECT * FROM stage_ladders WHERE user_id = ? ORDER BY applied_at, id",
        (rs, n) -> {
          StageLadderCreate v =
              new StageLadderCreate(
                  rs.getObject("id", UUID.class),
                  uuid(rs, "journey_id"),
                  (Integer) rs.getObject("journey_index"),
                  com.learnrun.shared.model.Axis.valueOf(rs.getString("axis")),
                  journeyKind(rs.getString("kind")),
                  (Long) rs.getObject("fixed_duration_ms"),
                  (Double) rs.getObject("target_distance_meters"),
                  (Double) rs.getObject("final_target_distance_meters"),
                  (Long) rs.getObject("final_target_record_ms"),
                  read(rs.getString("journey_goal"), com.learnrun.shared.model.Goal.class),
                  // stage-1.x 행은 null로 저장돼 있고 계약상 false로 돌려준다.
                  Boolean.TRUE.equals(rs.getObject("intermediate_goal")),
                  StageLadderCreate.Source.valueOf(rs.getString("source")),
                  uuid(rs, "previous_ladder_id"),
                  uuid(rs, "ladder_reservation_id"),
                  uuid(rs, "goal_change_reservation_id"),
                  uuid(rs, "profile_change_id"),
                  read(
                      rs.getString("applied_profile_goal"),
                      StageLadderCreate.AppliedProfileGoal.class),
                  uuid(rs, "basis_run_id"),
                  uuid(rs, "basis_measurement_id"),
                  rs.getInt("first_stage_number"),
                  read(rs.getString("first_stage_goal"), com.learnrun.shared.model.Goal.class),
                  (Double) rs.getObject("start_vdot"),
                  (Double) rs.getObject("first_gap"),
                  read(rs.getString("first_pace_range"), com.learnrun.shared.model.PaceRange.class),
                  rs.getInt("max_stage_number"),
                  rs.getString("rule_version"),
                  instant(rs, "created_at"),
                  instant(rs, "applied_at"));
          return new StageLadder(v, user, rs.getLong("revision"), instant(rs, "updated_at"));
        },
        user);
  }

  public boolean foreignLadder(UUID user, UUID id) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM stage_ladders WHERE id = ? AND user_id <> ?)",
            Boolean.class,
            id,
            user));
  }

  public StageLadder insert(UUID user, StageLadderCreate v, Instant now) {
    jdbc.update(
        """
        INSERT INTO stage_ladders (id,user_id,axis,target_distance_meters,source,ladder_reservation_id,goal_change_reservation_id,
        profile_change_id,applied_profile_goal,basis_run_id,basis_measurement_id,first_stage_number,first_stage_goal,first_pace_range,
        max_stage_number,rule_version,created_at,applied_at,revision,updated_at,journey_id,journey_index,kind,
        fixed_duration_ms,final_target_distance_meters,final_target_record_ms,journey_goal,intermediate_goal,
        previous_ladder_id,start_vdot,first_gap)
        VALUES (?,?,?,?,?,?,?,?,CAST(? AS jsonb),?,?,?,CAST(? AS jsonb),CAST(? AS jsonb),?,?,?,?,1,?,?,?,?,?,?,?,
        CAST(? AS jsonb),?,?,?,?)
        """,
        v.id(),
        user,
        v.axis().name(),
        v.targetDistanceMeters(),
        v.source().name(),
        v.ladderReservationId(),
        v.goalChangeReservationId(),
        v.profileChangeId(),
        json(v.appliedProfileGoal()),
        v.basisRunId(),
        v.basisMeasurementId(),
        v.firstStageNumber(),
        json(v.firstStageGoal()),
        json(v.firstPaceRange()),
        v.maxStageNumber(),
        v.ruleVersion(),
        offset(v.createdAt()),
        offset(v.appliedAt()),
        offset(now),
        v.journeyId(),
        v.journeyIndex(),
        v.kind() == null ? null : v.kind().name(),
        v.fixedDurationMs(),
        v.finalTargetDistanceMeters(),
        v.finalTargetRecordMs(),
        json(v.journeyGoal()),
        // stage-1.x 행은 여정 열을 모두 비워 둔다(V46).
        v.journeyId() == null ? null : v.intermediateGoal(),
        v.previousLadderId(),
        v.startVdot(),
        v.firstGap());
    return new StageLadder(v, user, 1, now);
  }

  public List<WeeklyRunGuide> guides(UUID user, LocalDate from, LocalDate to) {
    return jdbc.query(
        "SELECT * FROM weekly_run_guides WHERE user_id = ? AND week_start BETWEEN ? AND ? ORDER BY"
            + " week_start",
        (rs, n) -> {
          var value =
              new WeeklyRunGuideUpsert(
                  rs.getObject("week_start", LocalDate.class),
                  rs.getString("zone_id"),
                  rs.getInt("weekly_frequency"),
                  com.learnrun.shared.model.Axis.valueOf(rs.getString("axis")),
                  Arrays.stream((String[]) rs.getArray("slot_kinds").getArray())
                      .map(com.learnrun.stage.RunKind::valueOf)
                      .toList(),
                  Arrays.asList((UUID[]) rs.getArray("recognized_run_ids").getArray()),
                  instant(rs, "lower_stage_suggested_at"));
          return new WeeklyRunGuide(
              value,
              rs.getInt("completed_runs"),
              instant(rs, "created_at"),
              rs.getLong("revision"),
              instant(rs, "updated_at"));
        },
        user,
        from,
        to);
  }

  public WeeklyRunGuide guide(UUID user, LocalDate week) {
    return guides(user, week, week).stream().findFirst().orElse(null);
  }

  public WeeklyRunGuide save(UUID user, WeeklyRunGuideUpsert v, WeeklyRunGuide old, Instant now) {
    var ids = new TreeSet<UUID>(v.recognizedRunIds());
    if (old != null) ids.addAll(old.value().recognizedRunIds());
    var fixed = old == null ? v : old.value();
    Instant suggested =
        fixed.lowerStageSuggestedAt() != null
            ? fixed.lowerStageSuggestedAt()
            : v.lowerStageSuggestedAt();
    var merged = fixed.withRecognizedRunIds(List.copyOf(ids)).withLowerStageSuggestedAt(suggested);
    if (old != null && old.value().equals(merged)) return old;
    long revision = old == null ? 1 : old.revision() + 1;
    Instant created = old == null ? now : old.createdAt();
    jdbc.update(
        """
        INSERT INTO weekly_run_guides (user_id,week_start,zone_id,weekly_frequency,axis,slot_kinds,recognized_run_ids,
        lower_stage_suggested_at,created_at,revision,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?)
        ON CONFLICT (user_id,week_start) DO UPDATE SET recognized_run_ids=EXCLUDED.recognized_run_ids,
        lower_stage_suggested_at=EXCLUDED.lower_stage_suggested_at,revision=EXCLUDED.revision,updated_at=EXCLUDED.updated_at
        """,
        ps -> {
          ps.setObject(1, user);
          ps.setObject(2, v.weekStart());
          ps.setString(3, merged.zoneId());
          ps.setInt(4, merged.weeklyFrequency());
          ps.setString(5, merged.axis().name());
          ps.setArray(
              6,
              ps.getConnection()
                  .createArrayOf(
                      "text", merged.slotKinds().stream().map(Enum::name).toArray(String[]::new)));
          ps.setArray(7, ps.getConnection().createArrayOf("uuid", ids.toArray(UUID[]::new)));
          ps.setObject(8, offset(suggested));
          ps.setObject(9, offset(created));
          ps.setLong(10, revision);
          ps.setObject(11, offset(now));
        });
    return new WeeklyRunGuide(merged, ids.size(), created, revision, now);
  }

  @SneakyThrows
  public <T> T read(String json, Class<T> type) {
    return json == null ? null : mapper.readValue(json, type);
  }

  @SneakyThrows
  public String json(Object value) {
    return value == null ? null : mapper.writeValueAsString(value);
  }

  private static com.learnrun.stage.JourneyKind journeyKind(String kind) {
    return kind == null ? null : com.learnrun.stage.JourneyKind.valueOf(kind);
  }

  private static UUID uuid(ResultSet rs, String column) throws SQLException {
    return rs.getObject(column, UUID.class);
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    return ContractInstants.read(rs, column);
  }

  private static OffsetDateTime offset(Instant value) {
    return value == null ? null : value.atOffset(ZoneOffset.UTC);
  }
}
