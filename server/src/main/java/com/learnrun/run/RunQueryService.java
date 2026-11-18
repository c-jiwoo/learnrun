package com.learnrun.run;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.error.ValidationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code GET /me/runs}(openapi RunPage). change_log의 RUN 변경을 changeSeq 순서로 읽는다. cursor는 계정에 묶인
 * opaque 문자열이고 (마지막으로 넘긴 changeSeq, 조회 상한)을 담는다. 상한은 cursor 없이 시작한 첫 페이지에서 정하고, 끝까지 받으면 nextCursor는
 * 그 상한 뒤부터 다음 증분 조회를 시작한다.
 */
@Service
@RequiredArgsConstructor
public class RunQueryService {
  public static final int MAX_LIMIT = 100;
  private static final String CURSOR_VERSION = "r1";

  private final RunEntityRepository runs;
  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;

  @Transactional(readOnly = true)
  public RunPage page(UUID userId, @Nullable String cursor, int limit) {
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new ValidationException(
          "limit은 1부터 " + MAX_LIMIT + "까지예요.", Map.of("parameter", "limit"));
    }
    RunCursor position = cursor != null ? decode(userId, cursor) : new RunCursor(0, null);
    long upper = position.upper() != null ? position.upper() : latestSeq(userId);
    // run마다 이 구간의 마지막 변경 순서로 한 번만 넣는다. 다음 페이지의 run은 모두 그보다 뒤에 바뀐 것이다.
    List<Row> rows =
        jdbc.query(
            """
            SELECT entity_id, MAX(change_seq) AS seq
            FROM change_log
            WHERE user_id = ? AND entity_type = 'RUN' AND change_seq > ? AND change_seq <= ?
            GROUP BY entity_id
            ORDER BY seq
            LIMIT ?
            """,
            (rs, rowNum) -> new Row(rs.getObject("entity_id", UUID.class), rs.getLong("seq")),
            userId,
            position.after(),
            upper,
            limit + 1);
    boolean hasMore = rows.size() > limit;
    List<Row> pageRows = rows.subList(0, Math.min(limit, rows.size()));
    Map<UUID, RunEntity> entities =
        runs.findByUserIdAndIdIn(userId, pageRows.stream().map(Row::id).toList()).stream()
            .collect(Collectors.toMap(RunEntity::getId, Function.identity(), (a, b) -> b));
    List<RunView> items = new ArrayList<>();
    for (Row row : pageRows) {
      RunEntity run = entities.get(row.id());
      if (run != null) items.add(view(run));
    }
    RunCursor next =
        hasMore
            ? new RunCursor(pageRows.get(pageRows.size() - 1).seq(), upper)
            : new RunCursor(upper, null);
    return new RunPage(items, encode(userId, next), hasMore);
  }

  public RunView view(RunEntity run) {
    return new RunView(
        run.getId(),
        run.getUserId(),
        run.getContractVersion(),
        read(run.getStartSnapshot(), RunStart.class),
        run.getTracking() != null ? read(run.getTracking(), Tracking.class) : null,
        run.getReport() != null ? read(run.getReport(), Report.class) : null,
        run.getJudgement() != null ? read(run.getJudgement(), Judgement.class) : null,
        new SectionRevisions(
            run.getStartRevision(),
            run.getTrackingRevision(),
            run.getReportRevision(),
            run.getJudgementRevision()),
        run.getRevision(),
        run.getUpdatedAt(),
        run.getExpiredAt());
  }

  @SneakyThrows
  private <T> T read(String json, Class<T> type) {
    return objectMapper.readValue(json, type);
  }

  private long latestSeq(UUID userId) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT COALESCE(MAX(change_seq), 0) FROM change_log WHERE user_id = ?",
            Long.class,
            userId));
  }

  private record Row(UUID id, long seq) {}

  private record RunCursor(long after, @Nullable Long upper) {}

  private String encode(UUID userId, RunCursor c) {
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

  // 다른 계정의 cursor나 고친 cursor는 400이다.
  private RunCursor decode(UUID userId, String cursor) {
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
    Long after = parseLong(parts[2]);
    if (after == null || after < 0) throw invalid;
    Long upper = null;
    if (!parts[3].isEmpty()) {
      upper = parseLong(parts[3]);
      if (upper == null || upper < after) throw invalid;
    }
    return new RunCursor(after, upper);
  }

  @Nullable
  private static Long parseLong(String value) {
    try {
      return Long.parseLong(value);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  @SneakyThrows
  private static String accountTag(UUID userId) {
    byte[] digest =
        MessageDigest.getInstance("SHA-256")
            .digest(("runs-cursor:" + userId).getBytes(StandardCharsets.UTF_8));
    StringBuilder tag = new StringBuilder();
    for (int i = 0; i < 8; i++) tag.append(String.format("%02x", digest[i]));
    return tag.toString();
  }
}
