package com.learnrun.feedback.weekly.schedule;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.weekly.summary.WeeklyRun;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.Report;
import com.learnrun.run.RunMode;
import com.learnrun.run.RunStart;
import com.learnrun.run.Tracking;
import com.learnrun.stage.RunKind;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 주간 리포트 생성 후보 사용자와 리포트 대상 run을 읽는다(research R4·R5).
 *
 * <p>리포트 대상 run은 그 주에 소속된 run 중 결과가 저장됐고({@code report IS NOT NULL}) 무효 측정이 아닌 run이다. 측정 run은 유효한
 * {@code measurement_results}가 있을 때만 넣고, 아직 결과가 없으면 이번에는 빼고 다음 확인 때 늦은 run으로 본다. 소속 주는 run에 저장된
 * {@code belonging_week}를 쓰고 다시 계산하지 않는다.
 */
@Component
@RequiredArgsConstructor
public class WeeklyTargetQuery {
  /** 후보 사용자를 찾을 때 거슬러 보는 소속 주 범위. 지난주와 늦은 run 창(7일)을 덮는다. */
  static final int CANDIDATE_DAYS = 14;

  // 리포트 대상 run 조건. 측정은 유효한 결과가 있을 때만 넣는다.
  private static final String TARGET_RUNS =
      """

      FROM runs r
      WHERE r.user_id = ? AND r.belonging_week = ?
        AND r.report IS NOT NULL AND r.tracking IS NOT NULL
        AND (r.kind <> 'ASSESSMENT'
             OR EXISTS (SELECT 1 FROM measurement_results m WHERE m.run_id = r.id AND m.valid))
      ORDER BY r.started_at, r.id""";

  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  /**
   * {@code today - 14일} 이후 소속 주에 run이 있는 활성 계정. 탈퇴 대기 계정은 만들지 않는다(spec Edge Cases).
   *
   * @param today 기준 날짜(UTC). 사용자 zone 날짜와 하루 차이가 나도 14일 범위가 덮는다.
   */
  public List<UUID> candidateUsers(LocalDate today) {
    return jdbc.queryForList(
        """
        SELECT DISTINCT r.user_id FROM runs r
        JOIN users u ON u.id = r.user_id
        WHERE r.belonging_week >= ? AND u.status = 'ACTIVE'
        ORDER BY r.user_id""",
        UUID.class,
        today.minusDays(CANDIDATE_DAYS));
  }

  /** 소속 주 {@code weekStart}의 리포트 대상 run을 시작 시각 순으로. */
  public List<WeeklyRun> targetRuns(UUID userId, LocalDate weekStart) {
    return jdbc.query(
        """
        SELECT r.id, r.kind, r.mode, r.started_at, r.local_date, r.judgement_status,
               r.start_snapshot, r.tracking, r.report"""
            + TARGET_RUNS,
        (rs, rowNum) -> run(rs),
        userId,
        weekStart);
  }

  /** 소속 주 {@code weekStart}의 리포트 대상 run id. 늦은 run 판정·{@code hasLaterRuns}에 쓴다. */
  public List<UUID> targetRunIds(UUID userId, LocalDate weekStart) {
    return jdbc.queryForList("SELECT r.id" + TARGET_RUNS, UUID.class, userId, weekStart);
  }

  /**
   * 소속 주 {@code from}~{@code to} 사이 리포트 대상 run id를 소속 주별로 한 번에 읽는다. 목록 조회의 {@code hasLaterRuns}를
   * 주마다 따로 묻지 않으려고 쓴다.
   */
  public Map<LocalDate, Set<UUID>> targetRunIdsByWeek(UUID userId, LocalDate from, LocalDate to) {
    Map<LocalDate, Set<UUID>> byWeek = new HashMap<>();
    jdbc.query(
        """
        SELECT r.id, r.belonging_week FROM runs r
        WHERE r.user_id = ? AND r.belonging_week BETWEEN ? AND ?
          AND r.report IS NOT NULL AND r.tracking IS NOT NULL
          AND (r.kind <> 'ASSESSMENT'
               OR EXISTS (SELECT 1 FROM measurement_results m WHERE m.run_id = r.id AND m.valid))""",
        rs -> {
          byWeek
              .computeIfAbsent(
                  rs.getObject("belonging_week", LocalDate.class), week -> new HashSet<>())
              .add(rs.getObject("id", UUID.class));
        },
        userId,
        from,
        to);
    return byWeek;
  }

  private WeeklyRun run(ResultSet rs) throws SQLException {
    return new WeeklyRun(
        rs.getObject("id", UUID.class),
        RunKind.valueOf(rs.getString("kind")),
        RunMode.valueOf(rs.getString("mode")),
        rs.getObject("started_at", OffsetDateTime.class).toInstant(),
        rs.getObject("local_date", LocalDate.class),
        JudgementStatus.valueOf(rs.getString("judgement_status")),
        read(rs.getString("start_snapshot"), RunStart.class),
        read(rs.getString("tracking"), Tracking.class),
        readNullable(rs.getString("report"), Report.class));
  }

  private <T> T read(String json, Class<T> type) {
    try {
      return objectMapper.readValue(json, type);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("run 기록을 읽지 못했다: " + type.getSimpleName(), e);
    }
  }

  @Nullable
  private <T> T readNullable(@Nullable String json, Class<T> type) {
    return json == null ? null : read(json, type);
  }
}
