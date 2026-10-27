package com.learnrun.feedback.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.application.FeedbackResultWriter;
import com.learnrun.feedback.application.FeedbackStatus;
import com.learnrun.shared.error.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 표본을 복사하고 판정한다. 원 요청의 민감 정보 정리와 추출은 요청 행 잠금으로 직렬화한다. */
@Service
@RequiredArgsConstructor
public class FeedbackReviewService {
  private final JdbcTemplate jdbc;
  private final ObjectMapper json;
  private final Clock clock;
  private final FeedbackProperties properties;
  private final FeedbackResultWriter results;

  @Transactional
  public ReviewSample draw(SampleRequest input, String actorHash) {
    if (input.from() == null
        || input.to() == null
        || input.from().isAfter(input.to())
        || input.size() == null
        || input.size() < 1
        || input.size() > 200) throw invalid();
    Set<FeedbackStatus> statuses =
        input.statuses() == null ? Set.of(FeedbackStatus.GENERATED) : input.statuses();
    if (statuses.stream().anyMatch(Objects::isNull)) throw invalid();
    UUID sampleId = UUID.randomUUID();
    Instant now = clock.instant();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples(id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        sampleId,
        utc(now),
        actorHash,
        utc(input.from()),
        utc(input.to()),
        input.size());
    if (statuses.isEmpty()) return new ReviewSample(sampleId, now, List.of());
    List<Object> args =
        new ArrayList<>(
            List.of(
                utc(input.from()),
                utc(input.to()),
                utc(now.minus(properties.retention().period()))));
    statuses.forEach(status -> args.add(status.name()));
    args.add(input.size());
    String placeholders = String.join(",", Collections.nCopies(statuses.size(), "?"));
    List<Snapshot> selected =
        jdbc.query(
            """
        SELECT r.id AS request_id, r.input_summary, r.latency_ms, r.failure_reason, r.prompt_version,
            r.validator_version, r.coach_rules_version, result.status, result.sentences
        FROM feedback_requests r JOIN feedback_results result ON result.run_id = r.run_id
        WHERE r.created_at >= ? AND r.created_at < ? AND r.created_at >= ?
          AND r.purged_at IS NULL AND r.input_summary IS NOT NULL AND result.status IN (
        """
                + placeholders
                + ") ORDER BY random() LIMIT ? FOR UPDATE OF r SKIP LOCKED",
            (rs, index) ->
                new Snapshot(
                    rs.getObject("request_id", UUID.class),
                    rs.getString("input_summary"),
                    rs.getObject("latency_ms", Long.class),
                    rs.getString("failure_reason"),
                    rs.getString("prompt_version"),
                    rs.getString("validator_version"),
                    rs.getString("coach_rules_version"),
                    rs.getString("status"),
                    rs.getString("sentences")),
            args.toArray());
    List<ReviewItem> items = new ArrayList<>();
    for (Snapshot row : selected) {
      UUID itemId = UUID.randomUUID();
      jdbc.update(
          """
          INSERT INTO feedback_review_items(id, sample_id, sentences, input_summary, prompt_version,
              validator_version, status, latency_ms, failure_reason, coach_rules_version)
          VALUES (?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, ?, ?, ?, ?)
          """,
          itemId,
          sampleId,
          row.sentences(),
          row.summary(),
          row.prompt(),
          row.validator(),
          row.status(),
          row.latency(),
          row.failure(),
          row.coach());
      jdbc.update(
          "INSERT INTO feedback_review_links(review_item_id, request_id) VALUES (?, ?)",
          itemId,
          row.requestId());
      items.add(item(itemId, false));
    }
    return new ReviewSample(sampleId, now, List.copyOf(items));
  }

  @Transactional
  public ReviewItem judge(UUID itemId, ReviewJudgement input, String actorHash) {
    if (input.verdict() == null
        || input.hide() == null
        || (input.hide() && input.verdict() != Verdict.UNSUITABLE)
        || (input.note() != null && input.note().codePointCount(0, input.note().length()) > 500))
      throw invalid();
    if (input.hide()) lockLinkedAccount(itemId);
    item(itemId, true);
    if (input.hide()) {
      // 보관 정리와 잠금 대기가 겹쳤다면 대응표가 사라졌을 수 있다. 감춤 성공으로 응답하지 않는다.
      List<Link> links = links(itemId);
      if (links.isEmpty()) throw expiredLink();
      for (Link link : links) results.hide(link.runId(), link.userId(), clock.instant());
    }
    Instant judgedAt = clock.instant();
    jdbc.update(
        "UPDATE feedback_review_items SET verdict = ?, reason = ?, note = ?, judged_at = ? WHERE id = ?",
        input.verdict().name(),
        input.reason() == null ? null : input.reason().name(),
        input.note(),
        utc(judgedAt),
        itemId);
    // 이력 저장에 실패하면 판정과 감춤도 같은 트랜잭션에서 롤백한다.
    jdbc.update(
        """
        INSERT INTO feedback_review_history(id, review_item_id, actor_subject_hash, judged_at,
            verdict, reason, note, hide_requested) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
        """,
        UUID.randomUUID(),
        itemId,
        actorHash,
        utc(judgedAt),
        input.verdict().name(),
        input.reason() == null ? null : input.reason().name(),
        input.note(),
        input.hide());
    return item(itemId, false);
  }

  private void lockLinkedAccount(UUID itemId) {
    List<Link> links = links(itemId);
    if (links.isEmpty()) {
      item(itemId, false);
      throw expiredLink();
    }
    // 001 계정 삭제·결과 변경과 같은 순서로 users를 먼저 잠근다. 표본 항목을 먼저 잠그면 삭제 cascade와 교착될 수 있다.
    for (Link link : links) {
      if (jdbc.queryForList(
              "SELECT id FROM users WHERE id = ? FOR UPDATE", UUID.class, link.userId())
          .isEmpty()) {
        throw new ApiException(HttpStatus.NOT_FOUND, "REVIEW_ITEM_NOT_FOUND", "표본 항목을 찾을 수 없어요.");
      }
    }
  }

  private List<Link> links(UUID itemId) {
    return jdbc.query(
        """
        SELECT r.run_id, r.user_id FROM feedback_review_links l
        JOIN feedback_requests r ON r.id = l.request_id WHERE l.review_item_id = ? ORDER BY r.user_id
        """,
        (rs, index) ->
            new Link(rs.getObject("run_id", UUID.class), rs.getObject("user_id", UUID.class)),
        itemId);
  }

  private ReviewItem item(UUID id, boolean lock) {
    List<ReviewItem> rows =
        jdbc.query(
            "SELECT * FROM feedback_review_items WHERE id = ?" + (lock ? " FOR UPDATE" : ""),
            (rs, index) -> readItem(rs),
            id);
    if (rows.isEmpty())
      throw new ApiException(HttpStatus.NOT_FOUND, "REVIEW_ITEM_NOT_FOUND", "표본 항목을 찾을 수 없어요.");
    return rows.get(0);
  }

  private ReviewItem readItem(ResultSet row) throws SQLException {
    if (row.getString("status") == null || row.getString("coach_rules_version") == null) {
      throw new ApiException(HttpStatus.CONFLICT, "REVIEW_ITEM_INCOMPLETE", "이전 표본은 새로 추출해 주세요.");
    }
    return new ReviewItem(
        row.getObject("id", UUID.class),
        FeedbackStatus.valueOf(row.getString("status")),
        tree(row.getString("sentences")),
        tree(row.getString("input_summary")),
        row.getObject("latency_ms", Long.class),
        row.getString("failure_reason"),
        row.getString("prompt_version"),
        row.getString("validator_version"),
        row.getString("coach_rules_version"),
        row.getString("verdict"),
        row.getString("reason"));
  }

  @Nullable
  private JsonNode tree(@Nullable String value) {
    if (value == null) return null;
    try {
      return json.readTree(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("표본 JSON 형식이 올바르지 않다", e);
    }
  }

  private static OffsetDateTime utc(Instant at) {
    return at.atOffset(ZoneOffset.UTC);
  }

  private static ApiException invalid() {
    return new ApiException(
        HttpStatus.UNPROCESSABLE_ENTITY, "VALIDATION_FAILED", "표본 요청 값을 확인해 주세요.");
  }

  private static ApiException expiredLink() {
    return new ApiException(
        HttpStatus.CONFLICT, "REVIEW_LINK_EXPIRED", "보관 정리된 표본으로는 문장을 감출 수 없어요.");
  }

  private record Link(UUID runId, UUID userId) {}

  private record Snapshot(
      UUID requestId,
      String summary,
      @Nullable Long latency,
      @Nullable String failure,
      String prompt,
      String validator,
      String coach,
      String status,
      String sentences) {}

  public record SampleRequest(
      @Nullable Instant from,
      @Nullable Instant to,
      @Nullable Integer size,
      @Nullable Set<FeedbackStatus> statuses) {}

  public enum Verdict {
    SUITABLE,
    UNSUITABLE
  }

  public enum Reason {
    FORBIDDEN_EXPRESSION,
    FACT_MISMATCH,
    ACTION_MISMATCH,
    TONE,
    OTHER
  }

  public record ReviewJudgement(
      @Nullable Verdict verdict,
      @Nullable Reason reason,
      @Nullable String note,
      @Nullable Boolean hide) {}

  public record ReviewSample(UUID sampleId, Instant drawnAt, List<ReviewItem> items) {}

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record ReviewItem(
      UUID reviewItemId,
      FeedbackStatus status,
      JsonNode sentences,
      @Nullable JsonNode inputSummary,
      @Nullable Long latencyMs,
      @Nullable String failureReason,
      String promptVersion,
      String validatorVersion,
      String coachRulesVersion,
      @Nullable String verdict,
      @Nullable String reason) {}
}
