package com.learnrun.feedback.weekly.input;

import com.learnrun.feedback.weekly.summary.WeeklyRun;
import com.learnrun.stage.RunKind;
import java.sql.Array;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 주간 입력 조립에 필요한 DB 값을 읽는다(FR-020·FR-022). 004·009·012가 저장한 값을 읽기만 하고 다시 계산하지 않는다.
 *
 * <ul>
 *   <li>계획: 현재 {@code stage_states}·사다리 최고 단계, 리포트가 나온 주의 {@code weekly_run_guides} 빈도·{@code
 *       slot_kinds}(행이 없으면 프로필 빈도와 빈 배치), 지난주 마지막 판정 run의 009 추천.
 *   <li>짚어보기 run의 스테이지 달리기 순번(010 입력과 같은 계산)과 러닝 경험.
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class WeeklyPlanReader {
  private final JdbcTemplate jdbc;

  /**
   * @param planWeek 리포트가 나온 주(대상 주 다음 주) 월요일
   * @param runs 대상 주 리포트 대상 run(시작 시각 순)
   */
  public WeeklyReportInput.Plan plan(UUID userId, LocalDate planWeek, List<WeeklyRun> runs) {
    List<Stage> stages =
        jdbc.query(
            """
            SELECT s.current_stage_number, l.max_stage_number FROM stage_states s
            LEFT JOIN stage_ladders l ON l.id = s.ladder_id
            WHERE s.user_id = ?""",
            (rs, rowNum) ->
                new Stage(
                    rs.getInt("current_stage_number"), (Integer) rs.getObject("max_stage_number")),
            userId);
    Stage stage = stages.isEmpty() ? null : stages.get(0);
    List<Guide> guides =
        jdbc.query(
            "SELECT weekly_frequency, slot_kinds FROM weekly_run_guides WHERE user_id = ? AND week_start = ?",
            (rs, rowNum) ->
                new Guide(rs.getInt("weekly_frequency"), kinds(rs.getArray("slot_kinds"))),
            userId,
            planWeek);
    Integer frequency;
    List<RunKind> slots;
    if (guides.isEmpty()) {
      List<Integer> profile =
          jdbc.queryForList(
              "SELECT weekly_frequency FROM user_profiles WHERE user_id = ?",
              Integer.class,
              userId);
      frequency = profile.isEmpty() ? null : profile.get(0);
      slots = List.of();
    } else {
      frequency = guides.get(0).frequency();
      slots = guides.get(0).slots();
    }
    return new WeeklyReportInput.Plan(
        stage == null ? null : stage.current(),
        stage == null || stage.max() == null ? null : stage.current() >= stage.max(),
        frequency,
        slots,
        WeeklyReportInputAssembler.lastRecommendation(runs));
  }

  /** 같은 계정의 스테이지 달리기(유지·도전·인터벌) 중 몇 번째인지. 측정이면 null. 010 worker와 같은 계산이다. */
  @Nullable
  public Integer stageRunOrdinal(UUID userId, WeeklyRun run) {
    if (run.assessment()) {
      return null;
    }
    return jdbc.queryForObject(
        """
        SELECT count(*) FROM runs
        WHERE user_id = ? AND kind IN ('MAINTENANCE', 'CHALLENGE', 'INTERVAL') AND started_at <= ?""",
        Integer.class,
        userId,
        run.startedAt().atOffset(ZoneOffset.UTC));
  }

  @Nullable
  public String experience(UUID userId) {
    List<String> values =
        jdbc.queryForList(
            "SELECT experience FROM user_profiles WHERE user_id = ?", String.class, userId);
    return values.isEmpty() ? null : values.get(0);
  }

  private static List<RunKind> kinds(Array array) throws SQLException {
    return Arrays.stream((String[]) array.getArray()).map(RunKind::valueOf).toList();
  }

  private record Stage(int current, @Nullable Integer max) {}

  private record Guide(int frequency, List<RunKind> slots) {}
}
