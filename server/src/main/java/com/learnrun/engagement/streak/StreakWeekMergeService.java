package com.learnrun.engagement.streak;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 앱이 계산한 주 결과의 단조 병합(012 research R3, T040). 같은 주는 success OR, completedCount max, state max로 합치고
 * FINAL 주는 바꾸지 않는다. 성공 주는 서버에 동기화된 그 주 인정 run이 빈도 이상일 때만 받는다. 최고 연속 기록은 max로만 바꾼다(FR-008).
 */
@Service
public class StreakWeekMergeService {
  private static final List<String> STATE_ORDER = List.of("OPEN", "EVALUATED", "FINAL");

  private final StreakWeekRepository weeks;
  private final StreakBestRepository best;
  private final JdbcTemplate jdbc;
  private final Clock clock;

  public StreakWeekMergeService(
      StreakWeekRepository weeks, StreakBestRepository best, JdbcTemplate jdbc, Clock clock) {
    this.weeks = weeks;
    this.best = best;
    this.jdbc = jdbc;
    this.clock = clock;
  }

  /** 앱이 보낸 주 결과. */
  public record WeekInput(
      LocalDate weekStart,
      int weeklyFrequency,
      int completedCount,
      @Nullable Boolean success,
      String state,
      String zoneId,
      Instant closesAt,
      @Nullable Instant evaluatedAt) {}

  public enum Outcome {
    MERGED,
    UNCHANGED,
    FINAL_LOCKED,
    FREQUENCY_MISMATCH,
    RUNS_NOT_SYNCED
  }

  public record WeekResult(
      LocalDate weekStart, Outcome outcome, @Nullable StreakWeekEntity stored) {}

  public record BatchResult(List<WeekResult> results, int bestStreak) {}

  @Transactional
  public BatchResult merge(UUID userId, List<WeekInput> inputs, int bestStreak) {
    Instant now = clock.instant();
    List<WeekResult> results = new ArrayList<>();
    for (WeekInput input : inputs) {
      results.add(mergeWeek(userId, input, now));
    }
    StreakBestEntity row =
        best.findById(userId).orElseGet(() -> new StreakBestEntity(userId, 0, now));
    if (bestStreak > row.getBestStreak() || row.getUpdatedAt().equals(now)) {
      row.setBestStreak(Math.max(row.getBestStreak(), bestStreak));
      row.setUpdatedAt(now);
      best.save(row);
    }
    return new BatchResult(results, row.getBestStreak());
  }

  public int bestOf(UUID userId) {
    return best.findById(userId).map(StreakBestEntity::getBestStreak).orElse(0);
  }

  private WeekResult mergeWeek(UUID userId, WeekInput input, Instant now) {
    StreakWeekEntity stored =
        weeks.findById(new StreakWeekEntity.Key(userId, input.weekStart())).orElse(null);
    if (stored != null && "FINAL".equals(stored.getState())) {
      return new WeekResult(input.weekStart(), Outcome.FINAL_LOCKED, stored);
    }
    Integer expectedFrequency =
        stored != null
            ? Integer.valueOf(stored.getWeeklyFrequency())
            : guideFrequency(userId, input.weekStart());
    if (expectedFrequency != null && expectedFrequency != input.weeklyFrequency()) {
      return new WeekResult(input.weekStart(), Outcome.FREQUENCY_MISMATCH, stored);
    }
    if (Boolean.TRUE.equals(input.success())
        && !(stored != null && Boolean.TRUE.equals(stored.getSuccess()))
        && recognizedRuns(userId, input.weekStart())
            < requiredRuns(input.weekStart(), input.weeklyFrequency())) {
      return new WeekResult(input.weekStart(), Outcome.RUNS_NOT_SYNCED, stored);
    }

    StreakWeekEntity row =
        stored != null ? stored : new StreakWeekEntity(userId, input.weekStart());
    boolean created = stored == null;
    Boolean before = row.getSuccess();
    int beforeCount = row.getCompletedCount();
    String beforeState = row.getState();
    Instant beforeEvaluated = row.getEvaluatedAt();
    if (created) {
      row.setWeeklyFrequency(input.weeklyFrequency());
      row.setZoneId(input.zoneId());
      row.setClosesAt(input.closesAt());
    }
    row.setCompletedCount(Math.max(created ? 0 : beforeCount, input.completedCount()));
    row.setState(maxState(created ? input.state() : beforeState, input.state()));
    row.setSuccess(mergeSuccess(created ? null : before, input.success(), row.getState()));
    row.setEvaluatedAt(beforeEvaluated != null ? beforeEvaluated : input.evaluatedAt());

    boolean changed =
        created
            || !Objects.equals(before, row.getSuccess())
            || beforeCount != row.getCompletedCount()
            || !Objects.equals(beforeState, row.getState())
            || !Objects.equals(beforeEvaluated, row.getEvaluatedAt());
    if (!changed) return new WeekResult(input.weekStart(), Outcome.UNCHANGED, stored);
    if (!created) row.setRevision(row.getRevision() + 1);
    row.setUpdatedAt(now);
    row.setChangeSeq(weeks.nextChangeSeq());
    return new WeekResult(input.weekStart(), Outcome.MERGED, weeks.save(row));
  }

  // 끝난 주는 success가 비면 안 된다(V26 CHECK). 앞서 성공이면 성공이 남는다.
  @Nullable
  private static Boolean mergeSuccess(
      @Nullable Boolean before, @Nullable Boolean incoming, String state) {
    if (Boolean.TRUE.equals(before) || Boolean.TRUE.equals(incoming)) return true;
    if (Boolean.FALSE.equals(before) || Boolean.FALSE.equals(incoming)) return false;
    return "OPEN".equals(state) ? null : false;
  }

  private static String maxState(String a, String b) {
    return STATE_ORDER.indexOf(a) >= STATE_ORDER.indexOf(b) ? a : b;
  }

  @Nullable
  private Integer guideFrequency(UUID userId, LocalDate week) {
    List<Integer> rows =
        jdbc.queryForList(
            "SELECT weekly_frequency FROM weekly_run_guides WHERE user_id = ? AND week_start = ?",
            Integer.class,
            userId,
            week);
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** 이 주부터 인정 run 1개면 성공 주다(012 FR-006, 2026-11-11). 앱 StreakCalculator.ONE_RUN_FROM과 같은 날이다. */
  static final LocalDate ONE_RUN_FROM = LocalDate.of(2026, 11, 9);

  /** 성공 주로 받으려면 서버에 있어야 하는 인정 run 수. 그 전 주는 그 주 빈도를 그대로 쓴다. */
  static int requiredRuns(LocalDate week, int weeklyFrequency) {
    return week.isBefore(ONE_RUN_FROM) ? weeklyFrequency : 1;
  }

  // 서버에 동기화된 그 주 인정 run 수. 004가 판정 영역에 남긴 인정 여부를 그대로 센다.
  private int recognizedRuns(UUID userId, LocalDate week) {
    Integer count =
        jdbc.queryForObject(
            """
            SELECT count(*) FROM runs
            WHERE user_id = ? AND belonging_week = ?
              AND coalesce((judgement ->> 'stageRunRecognized')::boolean, false)""",
            Integer.class,
            userId,
            week);
    return count == null ? 0 : count;
  }
}
