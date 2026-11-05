package com.learnrun.feedback.weekly.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.weekly.application.WeeklyAiStatus;
import com.learnrun.feedback.weekly.application.WeeklyReportEntity;
import com.learnrun.feedback.weekly.application.WeeklyReportRepository;
import com.learnrun.feedback.weekly.schedule.WeeklyTargetQuery;
import com.learnrun.feedback.weekly.summary.WeeklyPick;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ValidationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code GET /me/weekly-reports?cursor}·{@code GET /me/weekly-reports/{weekStart}}(018 openapi).
 * 변경분은 010 {@code GET /me/feedback}과 같은 cursor 규칙(계정별 {@code change_seq} 순서, (마지막 순번, 조회 상한)을 담은
 * opaque 문자열)이다. 다른 계정의 cursor나 고친 cursor는 400이다. 조회는 생성을 일으키지 않는다.
 */
@Service
@RequiredArgsConstructor
public class WeeklyReportQueryService {
  static final int MAX_LIMIT = 100;
  static final String NOT_FOUND = "WEEKLY_REPORT_NOT_FOUND";
  private static final String CURSOR_VERSION = "w1";

  private final JdbcTemplate jdbc;
  private final WeeklyReportRepository reports;
  private final WeeklyTargetQuery targets;
  private final ObjectMapper objectMapper;

  @Transactional(readOnly = true)
  public WeeklyReportPage page(UUID userId, @Nullable String cursor, int limit) {
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new ValidationException(
          "limit은 1부터 " + MAX_LIMIT + "까지예요.", Map.of("parameter", "limit"));
    }
    Cursor position = cursor != null ? decode(userId, cursor) : new Cursor(0, null);
    long upper = position.upper() != null ? position.upper() : latestSeq(userId);
    List<LocalDate> weeks =
        jdbc.queryForList(
            """
            SELECT week_start FROM weekly_reports
            WHERE user_id = ? AND change_seq > ? AND change_seq <= ?
            ORDER BY change_seq
            LIMIT ?""",
            LocalDate.class,
            userId,
            position.after(),
            upper,
            limit + 1);
    boolean hasMore = weeks.size() > limit;
    List<WeeklyReportView> items = new ArrayList<>();
    long last = position.after();
    for (LocalDate week : weeks.subList(0, Math.min(limit, weeks.size()))) {
      WeeklyReportEntity report = reports.find(userId, week).orElse(null);
      if (report != null) {
        items.add(view(report));
        last = Math.max(last, report.getChangeSeq());
      }
    }
    Cursor next = hasMore ? new Cursor(last, upper) : new Cursor(upper, null);
    return new WeeklyReportPage(items, encode(userId, next), hasMore);
  }

  /** 없으면 404 {@code WEEKLY_REPORT_NOT_FOUND}. 다른 계정의 리포트도 없는 것과 같다. */
  @Transactional(readOnly = true)
  public WeeklyReportView get(UUID userId, LocalDate weekStart) {
    return reports
        .find(userId, weekStart)
        .map(this::view)
        .orElseThrow(WeeklyReportQueryService::notFound);
  }

  static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, NOT_FOUND, "주간 리포트가 없어요.");
  }

  WeeklyReportView view(WeeklyReportEntity report) {
    List<WeeklyPick> picks = read(report.getPicks(), new TypeReference<>() {});
    boolean generated = report.getAiStatus() == WeeklyAiStatus.GENERATED;
    return new WeeklyReportView(
        report.getWeekStart(),
        tree(report.getSummary()),
        picks.stream().map(WeeklyReportView.Pick::of).toList(),
        report.getAiStatus(),
        generated && report.getAiSections() != null ? tree(report.getAiSections()) : null,
        millis(report.getAggregatedAt()),
        hasLaterRuns(report.getUserId(), report.getWeekStart()),
        report.getReadAt() == null ? null : millis(report.getReadAt()),
        report.getRevision(),
        millis(report.getUpdatedAt()));
  }

  // 시각은 001 계약처럼 밀리초까지 내려 준다. 읽음 표시의 저장된 응답(mutation ledger)과 다시 조회한 값이 같아야 한다.
  private static Instant millis(Instant instant) {
    return instant.truncatedTo(ChronoUnit.MILLIS);
  }

  // 지금 대상 run 중 집계에 넣지 않은 run이 있는지(research R5).
  private boolean hasLaterRuns(UUID userId, LocalDate weekStart) {
    List<UUID> included =
        jdbc.queryForObject(
            "SELECT included_run_ids FROM weekly_reports WHERE user_id = ? AND week_start = ?",
            (rs, rowNum) -> Arrays.asList((UUID[]) rs.getArray(1).getArray()),
            userId,
            weekStart);
    Set<UUID> known = new HashSet<>(Objects.requireNonNull(included));
    return targets.targetRunIds(userId, weekStart).stream().anyMatch(id -> !known.contains(id));
  }

  private long latestSeq(UUID userId) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT COALESCE(MAX(change_seq), 0) FROM weekly_reports WHERE user_id = ?",
            Long.class,
            userId));
  }

  private JsonNode tree(String json) {
    return read(json, new TypeReference<>() {});
  }

  private <T> T read(String json, TypeReference<T> type) {
    try {
      return objectMapper.readValue(json, type);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("주간 리포트 행을 읽지 못했다", e);
    }
  }

  private record Cursor(long after, @Nullable Long upper) {}

  private static String encode(UUID userId, Cursor c) {
    String raw =
        String.join(
            ".",
            CURSOR_VERSION,
            accountTag(userId),
            Long.toString(c.after()),
            c.upper() != null ? c.upper().toString() : "");
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  private static Cursor decode(UUID userId, String cursor) {
    ValidationException invalid =
        new ValidationException("cursor 형식이 맞지 않아요.", Map.of("parameter", "cursor"));
    String raw;
    try {
      raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException e) {
      throw invalid;
    }
    String[] parts = raw.split("\\.", -1);
    if (parts.length != 4
        || !parts[0].equals(CURSOR_VERSION)
        || !parts[1].equals(accountTag(userId))) {
      throw invalid;
    }
    try {
      long after = Long.parseLong(parts[2]);
      Long upper = parts[3].isEmpty() ? null : Long.parseLong(parts[3]);
      if (after < 0 || (upper != null && upper < after)) {
        throw invalid;
      }
      return new Cursor(after, upper);
    } catch (NumberFormatException e) {
      throw invalid;
    }
  }

  private static String accountTag(UUID userId) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256")
              .digest(("weekly-report-cursor:" + userId).getBytes(StandardCharsets.UTF_8));
      StringBuilder tag = new StringBuilder();
      for (int i = 0; i < 8; i++) {
        tag.append(String.format("%02x", digest[i]));
      }
      return tag.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** 018 openapi {@code WeeklyReportPage}. */
  public record WeeklyReportPage(
      List<WeeklyReportView> items, String nextCursor, boolean hasMore) {}
}
