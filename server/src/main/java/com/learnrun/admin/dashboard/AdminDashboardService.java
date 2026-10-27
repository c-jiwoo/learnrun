package com.learnrun.admin.dashboard;

import com.learnrun.admin.dashboard.DashboardView.Metric;
import com.learnrun.admin.dashboard.DashboardView.Status;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

/**
 * 첫 화면 현황 지표(016 data-model 5절, spec FR-017~019). 날짜는 한국 시간이다. 지표마다 따로 실행해 하나가 실패해도 나머지는 보인다.
 * 트랜잭션으로 묶지 않는 이유도 같다(한 쿼리 오류가 트랜잭션 전체를 막는다). 012 지표 SQL은 무거워서 쿼리마다 타임아웃을 두고, 결과는 {@link
 * #CACHE_TTL} 동안 재사용해 새로고침이 몰려도 커넥션을 오래 잡지 않는다.
 */
@Slf4j
@Service
public class AdminDashboardService {
  public static final ZoneId ZONE = ZoneId.of("Asia/Seoul");
  // 012 지표 기간: 오늘 포함 최근 28일(research R7).
  static final int ENGAGEMENT_DAYS = 28;
  static final Duration CACHE_TTL = Duration.ofMinutes(1);
  static final int QUERY_TIMEOUT_SECONDS = 10;

  private final NamedParameterJdbcTemplate jdbc;
  private final Clock clock;
  private final Map<String, String> engagementQueries;
  private volatile Cached cached;

  private record Cached(DashboardView view, Instant expiresAt) {}

  public AdminDashboardService(DataSource dataSource, Clock clock) {
    // 공용 JdbcTemplate의 타임아웃을 바꾸지 않으려고 이 서비스 전용으로 만든다.
    JdbcTemplate template = new JdbcTemplate(dataSource);
    template.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
    this.jdbc = new NamedParameterJdbcTemplate(template);
    this.clock = clock;
    this.engagementQueries = MetricsSqlScript.load();
  }

  /** {@link #CACHE_TTL} 안에 다시 부르면 지난 결과를 돌려준다. 동시에 여러 번 불려도 한 번만 계산한다. */
  public synchronized DashboardView dashboard() {
    Cached current = cached;
    if (current != null && clock.instant().isBefore(current.expiresAt())) {
      return current.view();
    }
    DashboardView view = compute();
    cached = new Cached(view, clock.instant().plus(CACHE_TTL));
    return view;
  }

  /** 테스트가 지표마다 새로 계산하게 할 때 쓴다. */
  void clearCache() {
    cached = null;
  }

  private DashboardView compute() {
    Instant now = clock.instant();
    LocalDate today = LocalDate.ofInstant(now, ZONE);
    LocalDate weekFrom = today.minusDays(6);
    LocalDate engagementFrom = today.minusDays(ENGAGEMENT_DAYS - 1);
    List<Metric> metrics = new ArrayList<>();
    metrics.add(
        metric(
            "users.active",
            "가입자(정상)",
            "count",
            today,
            today,
            now,
            () -> count("SELECT count(*) FROM users WHERE status = 'ACTIVE'", today, today)));
    metrics.add(
        metric(
            "users.deletionPending",
            "탈퇴 대기",
            "count",
            today,
            today,
            now,
            () ->
                count(
                    "SELECT count(*) FROM users WHERE status = 'DELETION_PENDING'", today, today)));
    metrics.add(activeUsers("users.activeToday", "오늘 활성 유저", today, today, now));
    metrics.add(activeUsers("users.active7d", "7일 활성 유저", weekFrom, today, now));
    metrics.add(runs("runs.today", "오늘 달리기", today, today, now));
    metrics.add(runs("runs.7d", "7일 달리기", weekFrom, today, now));
    metrics.add(
        metric(
            "sc003.onTimePct",
            "알림 제시간 도착(SC-003)",
            "percent",
            engagementFrom,
            today,
            now,
            () ->
                engagement(
                    "SC-003-a",
                    engagementFrom,
                    today,
                    rows -> {
                      double sent = sum(rows, "sent");
                      return sent == 0 ? null : 100.0 * sum(rows, "on_time") / sent;
                    })));
    metrics.add(
        metric(
            "sc003.violations",
            "알림 위반 사례(SC-003, 0이어야 함)",
            "count",
            engagementFrom,
            today,
            now,
            () ->
                (double)
                    (engagementRows("SC-003-b", engagementFrom, today).size()
                        + engagementRows("SC-003-c", engagementFrom, today).size()
                        + engagementRows("SC-003-d", engagementFrom, today).size())));
    metrics.add(
        metric(
            "sc004.liftPct",
            "알림 받은 날 달리기 증가(SC-004, 20% 이상)",
            "percent",
            engagementFrom,
            today,
            now,
            () -> engagement("SC-004", engagementFrom, today, rows -> first(rows, "lift_pct"))));
    metrics.add(
        metric(
            "sc005.continuedPct",
            "4주 연속 뒤 이어 달림(SC-005, 70% 이상)",
            "percent",
            engagementFrom,
            today,
            now,
            () ->
                engagement("SC-005", engagementFrom, today, rows -> first(rows, "continued_pct"))));
    return new DashboardView(metrics);
  }

  private Metric activeUsers(String key, String label, LocalDate from, LocalDate to, Instant now) {
    return metric(
        key,
        label,
        "count",
        from,
        to,
        now,
        () ->
            count(
                """
                SELECT count(DISTINCT user_id) FROM runs
                WHERE (started_at AT TIME ZONE 'Asia/Seoul')::date BETWEEN :from AND :to
                """,
                from,
                to));
  }

  private Metric runs(String key, String label, LocalDate from, LocalDate to, Instant now) {
    return metric(
        key,
        label,
        "count",
        from,
        to,
        now,
        () ->
            count(
                """
                SELECT count(*) FROM runs
                WHERE (started_at AT TIME ZONE 'Asia/Seoul')::date BETWEEN :from AND :to
                """,
                from,
                to));
  }

  @FunctionalInterface
  private interface Value {
    @Nullable
    Double compute();
  }

  private Metric metric(
      String key,
      String label,
      String unit,
      LocalDate from,
      LocalDate to,
      Instant now,
      Value value) {
    try {
      return new Metric(key, label, unit, from, to, value.compute(), Status.OK, now);
    } catch (RuntimeException e) {
      log.warn("현황 지표 {}를 계산하지 못했어요", key, e);
      return new Metric(key, label, unit, from, to, null, Status.ERROR, now);
    }
  }

  private double count(String sql, LocalDate from, LocalDate to) {
    Long count = jdbc.queryForObject(sql, params(from, to), Long.class);
    return count == null ? 0 : count;
  }

  private List<Map<String, Object>> engagementRows(String name, LocalDate from, LocalDate to) {
    String sql = engagementQueries.get(name);
    if (sql == null) {
      throw new IllegalStateException(MetricsSqlScript.RESOURCE + "에 " + name + " 쿼리가 없어요");
    }
    return jdbc.queryForList(sql, params(from, to));
  }

  @Nullable
  private Double engagement(
      String name,
      LocalDate from,
      LocalDate to,
      Function<List<Map<String, Object>>, Double> reduce) {
    return reduce.apply(engagementRows(name, from, to));
  }

  private static MapSqlParameterSource params(LocalDate from, LocalDate to) {
    return new MapSqlParameterSource().addValue("from", from).addValue("to", to);
  }

  private static double sum(List<Map<String, Object>> rows, String column) {
    return rows.stream()
        .map(row -> row.get(column))
        .filter(Number.class::isInstance)
        .mapToDouble(value -> ((Number) value).doubleValue())
        .sum();
  }

  @Nullable
  private static Double first(List<Map<String, Object>> rows, String column) {
    if (rows.isEmpty() || !(rows.getFirst().get(column) instanceof Number value)) {
      return null;
    }
    return value.doubleValue();
  }
}
