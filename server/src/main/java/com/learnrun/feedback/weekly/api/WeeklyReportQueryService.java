package com.learnrun.feedback.weekly.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.weekly.application.WeeklyAiStatus;
import com.learnrun.feedback.weekly.schedule.WeeklyTargetQuery;
import com.learnrun.feedback.weekly.summary.WeeklyPick;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ValidationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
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
    // 행 전체를 한 번에 읽고, 다음 cursor도 이 쿼리가 읽은 change_seq로 만든다. 다시 읽는 사이 순번이 올라 cursor가 상한을 넘는 일이 없다.
    List<Row> rows =
        jdbc.query(
            SELECT_ROWS
                + " WHERE user_id = ? AND change_seq > ? AND change_seq <= ? ORDER BY change_seq LIMIT ?",
            this::row,
            userId,
            position.after(),
            upper,
            limit + 1);
    boolean hasMore = rows.size() > limit;
    List<Row> pageRows = rows.subList(0, Math.min(limit, rows.size()));
    long last = position.after();
    for (Row row : pageRows) {
      last = Math.max(last, row.changeSeq());
    }
    Cursor next = hasMore ? new Cursor(last, upper) : new Cursor(upper, null);
    return new WeeklyReportPage(views(userId, pageRows), encode(userId, next), hasMore);
  }

  /** 없으면 404 {@code WEEKLY_REPORT_NOT_FOUND}. 다른 계정의 리포트도 없는 것과 같다. */
  @Transactional(readOnly = true)
  public WeeklyReportView get(UUID userId, LocalDate weekStart) {
    List<Row> rows =
        jdbc.query(
            SELECT_ROWS + " WHERE user_id = ? AND week_start = ?", this::row, userId, weekStart);
    if (rows.isEmpty()) {
      throw notFound();
    }
    return views(userId, rows).get(0);
  }

  static ApiException notFound() {
    return new ApiException(HttpStatus.NOT_FOUND, NOT_FOUND, "주간 리포트가 없어요.");
  }

  // 응답에 필요한 열과 집계에 넣은 run을 한 번에 읽는다.
  private static final String SELECT_ROWS =
      """
      SELECT week_start, summary, picks, ai_status, ai_sections, aggregated_at, included_run_ids, read_at,
             revision, change_seq, updated_at
      FROM weekly_reports""";

  private Row row(ResultSet rs, int rowNum) throws SQLException {
    OffsetDateTime readAt = rs.getObject("read_at", OffsetDateTime.class);
    return new Row(
        rs.getObject("week_start", LocalDate.class),
        rs.getString("summary"),
        rs.getString("picks"),
        WeeklyAiStatus.valueOf(rs.getString("ai_status")),
        rs.getString("ai_sections"),
        rs.getObject("aggregated_at", OffsetDateTime.class).toInstant(),
        Set.of((UUID[]) rs.getArray("included_run_ids").getArray()),
        readAt == null ? null : readAt.toInstant(),
        rs.getLong("revision"),
        rs.getLong("change_seq"),
        rs.getObject("updated_at", OffsetDateTime.class).toInstant());
  }

  // hasLaterRuns는 이 행들의 주 범위 대상 run을 한 번에 모아 소속 주별로 비교한다(research R5).
  private List<WeeklyReportView> views(UUID userId, List<Row> rows) {
    if (rows.isEmpty()) {
      return List.of();
    }
    LocalDate from = rows.stream().map(Row::weekStart).min(LocalDate::compareTo).orElseThrow();
    LocalDate to = rows.stream().map(Row::weekStart).max(LocalDate::compareTo).orElseThrow();
    Map<LocalDate, Set<UUID>> targetsByWeek = targets.targetRunIdsByWeek(userId, from, to);
    List<WeeklyReportView> views = new ArrayList<>();
    for (Row row : rows) {
      boolean later =
          targetsByWeek.getOrDefault(row.weekStart(), Set.of()).stream()
              .anyMatch(id -> !row.includedRunIds().contains(id));
      views.add(view(row, later));
    }
    return views;
  }

  private WeeklyReportView view(Row row, boolean hasLaterRuns) {
    List<WeeklyPick> picks = read(row.picks(), new TypeReference<>() {});
    boolean generated = row.aiStatus() == WeeklyAiStatus.GENERATED;
    return new WeeklyReportView(
        row.weekStart(),
        tree(row.summary()),
        picks.stream().map(WeeklyReportView.Pick::of).toList(),
        row.aiStatus(),
        generated && row.aiSections() != null ? tree(row.aiSections()) : null,
        millis(row.aggregatedAt()),
        hasLaterRuns,
        row.readAt() == null ? null : millis(row.readAt()),
        row.revision(),
        millis(row.updatedAt()));
  }

  // 시각은 001 계약처럼 밀리초까지 내려 준다. 읽음 표시의 저장된 응답(mutation ledger)과 다시 조회한 값이 같아야 한다.
  private static Instant millis(Instant instant) {
    return instant.truncatedTo(ChronoUnit.MILLIS);
  }

  private record Row(
      LocalDate weekStart,
      String summary,
      String picks,
      WeeklyAiStatus aiStatus,
      @Nullable String aiSections,
      Instant aggregatedAt,
      Set<UUID> includedRunIds,
      @Nullable Instant readAt,
      long revision,
      long changeSeq,
      Instant updatedAt) {}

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
