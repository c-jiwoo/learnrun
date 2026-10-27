package com.learnrun.feedback.api;

import com.learnrun.feedback.application.FeedbackResultEntity;
import com.learnrun.feedback.application.FeedbackResultRepository;
import com.learnrun.shared.error.ValidationException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@code GET /me/feedback?cursor}(010 openapi {@code FeedbackPage}). 계정별 {@code change_seq} 순서로 바뀐
 * 결과를 돌려준다. cursor는 001 {@code GET /me/runs}와 같은 규칙의 opaque 문자열이고 (마지막으로 넘긴 순번, 조회 상한)을 담는다. 다른 계정의
 * cursor나 고친 cursor는 400이다.
 */
@Service
@RequiredArgsConstructor
public class FeedbackQueryService {
  static final int MAX_LIMIT = 100;
  private static final String CURSOR_VERSION = "f1";

  private final JdbcTemplate jdbc;
  private final FeedbackResultRepository results;

  @Transactional(readOnly = true)
  public FeedbackPage page(UUID userId, @Nullable String cursor, int limit) {
    if (limit < 1 || limit > MAX_LIMIT) {
      throw new ValidationException(
          "limit은 1부터 " + MAX_LIMIT + "까지예요.", Map.of("parameter", "limit"));
    }
    Cursor position = cursor != null ? decode(userId, cursor) : new Cursor(0, null);
    long upper = position.upper() != null ? position.upper() : latestSeq(userId);
    List<UUID> runIds =
        jdbc.queryForList(
            """
            SELECT run_id FROM feedback_results
            WHERE user_id = ? AND change_seq > ? AND change_seq <= ?
            ORDER BY change_seq
            LIMIT ?""",
            UUID.class,
            userId,
            position.after(),
            upper,
            limit + 1);
    boolean hasMore = runIds.size() > limit;
    List<UUID> pageIds = runIds.subList(0, Math.min(limit, runIds.size()));
    List<FeedbackView> items = new ArrayList<>();
    long last = position.after();
    for (UUID runId : pageIds) {
      FeedbackResultEntity result = results.findById(runId).orElse(null);
      if (result != null) {
        items.add(FeedbackView.of(result));
        last = Math.max(last, result.getChangeSeq());
      }
    }
    Cursor next = hasMore ? new Cursor(last, upper) : new Cursor(upper, null);
    return new FeedbackPage(items, encode(userId, next), hasMore);
  }

  private long latestSeq(UUID userId) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT COALESCE(MAX(change_seq), 0) FROM feedback_results WHERE user_id = ?",
            Long.class,
            userId));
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
              .digest(("feedback-cursor:" + userId).getBytes(StandardCharsets.UTF_8));
      StringBuilder tag = new StringBuilder();
      for (int i = 0; i < 8; i++) {
        tag.append(String.format("%02x", digest[i]));
      }
      return tag.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** 010 openapi {@code FeedbackPage}. */
  public record FeedbackPage(List<FeedbackView> items, String nextCursor, boolean hasMore) {}
}
