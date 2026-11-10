package com.learnrun.feedback.input;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.rule.StageRuleValidator;
import com.learnrun.stage.rule.Vdot;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 첫 측정 run의 배치 근거를 읽는다(018 US8, FR-044, research R25). 유효한 첫 측정(FIRST)을 근거로 만든 첫 여정 사다리(source
 * FIRST_ASSESSMENT, {@code basis_measurement_id})가 있을 때만 값을 낸다. 1단계 목표·범위·VDOT는 사다리에 저장된 값을 그대로 쓰고,
 * 갈 수 있는 거리·기록만 같은 VDOT로 {@link Vdot}에서 다시 구한다. 하나라도 못 구하면 null이고 그때는 일반 세 칸을 만든다.
 */
@Component
public class PlacementReader {
  private static final Logger log = LoggerFactory.getLogger(PlacementReader.class);

  /** 사다리를 찾는 조건. worker의 claim 대기 조건과 같아야 한다. */
  public static final String LADDER_JOIN =
      """
      FROM measurement_results m
      JOIN stage_ladders l ON l.basis_measurement_id = m.id AND l.user_id = m.user_id
                          AND l.source = 'FIRST_ASSESSMENT'
      WHERE m.run_id = ? AND m.type = 'FIRST' AND m.valid""";

  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  public PlacementReader(JdbcTemplate jdbc, ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
  }

  /** run이 첫 여정을 만든 유효한 첫 측정이 아니거나 근거를 못 읽으면 null. */
  @Nullable
  public FeedbackInput.Placement read(UUID runId) {
    List<Row> rows =
        jdbc.query(
            "SELECT m.sustained_ms, m.distance_meters, l.kind, l.axis, l.fixed_duration_ms,"
                + " l.target_distance_meters, l.first_stage_goal::text AS goal,"
                + " l.first_pace_range::text AS pace, l.start_vdot "
                + LADDER_JOIN
                + " ORDER BY l.applied_at DESC LIMIT 1",
            (rs, rowNum) ->
                new Row(
                    rs.getLong("sustained_ms"),
                    rs.getDouble("distance_meters"),
                    rs.getString("kind"),
                    rs.getString("axis"),
                    (Long) rs.getObject("fixed_duration_ms", Long.class),
                    (Double) rs.getObject("target_distance_meters", Double.class),
                    rs.getString("goal"),
                    rs.getString("pace"),
                    (Double) rs.getObject("start_vdot", Double.class)),
            runId);
    if (rows.isEmpty()) {
      return null;
    }
    try {
      return placement(rows.get(0));
    } catch (RuntimeException e) {
      // 저장된 사다리를 읽지 못하면 배치 요약 없이 기존 세 칸으로 만든다.
      log.warn("placement unreadable runId={}", runId, e);
      return null;
    }
  }

  @Nullable
  private FeedbackInput.Placement placement(Row row) throws RuntimeException {
    if (row.kind() == null || row.axis() == null || row.measuredSustainedMs() <= 0) {
      return null;
    }
    JourneyKind kind = JourneyKind.valueOf(row.kind());
    Axis axis = Axis.valueOf(row.axis());
    Goal goal = read(row.goal(), Goal.class);
    PaceRange pace = read(row.pace(), PaceRange.class);
    Long fixedMs = axis == Axis.DURATION ? row.fixedDurationMs() : null;
    Double fixedMeters = axis == Axis.DISTANCE ? row.targetDistanceMeters() : null;
    if (fixedMs == null && fixedMeters == null) {
      return null;
    }
    double vdot =
        row.startVdot() != null
            ? row.startVdot()
            : Vdot.of(row.measuredDistanceMeters(), row.measuredSustainedMs());
    Double reachableMeters = fixedMs == null ? null : Vdot.distanceFor(vdot, fixedMs);
    Long reachableMs = fixedMeters == null ? null : Math.round(Vdot.durationFor(vdot, fixedMeters));
    return new FeedbackInput.Placement(
        kind,
        axis,
        fixedMs,
        fixedMeters,
        row.measuredSustainedMs(),
        row.measuredDistanceMeters(),
        reachableMeters,
        reachableMs,
        StageRuleValidator.FIRST_STAGE_RATIO,
        goal.durationMs(),
        goal.distanceMeters(),
        goal.targetTimeMs(),
        pace.fastSecPerKm(),
        pace.slowSecPerKm(),
        kind == JourneyKind.HOLD ? StageRuleValidator.WALKING_PACE_SEC_PER_KM : null);
  }

  private <T> T read(String json, Class<T> type) {
    try {
      return objectMapper.readValue(json, type);
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  private record Row(
      long measuredSustainedMs,
      double measuredDistanceMeters,
      @Nullable String kind,
      @Nullable String axis,
      @Nullable Long fixedDurationMs,
      @Nullable Double targetDistanceMeters,
      String goal,
      String pace,
      @Nullable Double startVdot) {}
}
