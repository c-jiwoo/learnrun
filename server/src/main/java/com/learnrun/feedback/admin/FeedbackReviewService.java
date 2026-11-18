package com.learnrun.feedback.admin;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.application.FeedbackResultWriter;
import com.learnrun.feedback.application.FeedbackStatus;
import com.learnrun.feedback.weekly.application.WeeklyReportHider;
import com.learnrun.shared.error.ApiException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 표본을 복사하고 판정한다. 원 요청의 민감 정보 정리와 추출은 요청 행 잠금으로 직렬화한다. 018부터 종류({@link Kind})별로 뽑는다. 러닝 리포트는 {@code
 * feedback_requests}에서, 주간 리포트는 {@code weekly_report_requests}에서 고르고, 원 요청과의 대응은 각각 {@code
 * feedback_review_links}·{@code weekly_report_review_links}에 둔다.
 */
@Service
@RequiredArgsConstructor
public class FeedbackReviewService {
  private final JdbcTemplate jdbc;
  private final ObjectMapper json;
  private final Clock clock;
  private final FeedbackProperties properties;
  private final FeedbackResultWriter results;
  private final WeeklyReportHider weeklyReports;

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
    Kind kind = input.kind() == null ? Kind.RUN_REPORT : input.kind();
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
            (kind == Kind.RUN_REPORT ? RUN_SNAPSHOTS : WEEKLY_SNAPSHOTS)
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
                    rs.getString("sentences"),
                    rs.getString("sections"),
                    rs.getString("recommendation_reason"),
                    rs.getString("recommendation_basis")),
            args.toArray());
    List<ReviewItem> items = new ArrayList<>();
    for (Snapshot row : selected) {
      UUID itemId = UUID.randomUUID();
      // 세 칸 러닝 리포트는 sections, 주간 리포트는 weekly_sections에 추출 당시 AI 글을 복사한다.
      jdbc.update(
          """
          INSERT INTO feedback_review_items(id, sample_id, kind, sentences, sections, weekly_sections,
              input_summary, prompt_version, validator_version, status, latency_ms, failure_reason,
              coach_rules_version, recommendation_reason, recommendation_basis)
          VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb), CAST(? AS jsonb),
              ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
          """,
          itemId,
          sampleId,
          kind.name(),
          row.sentences(),
          kind == Kind.RUN_REPORT ? row.sections() : null,
          kind == Kind.WEEKLY_REPORT ? row.sections() : null,
          row.summary(),
          row.prompt(),
          row.validator(),
          row.status(),
          row.latency(),
          row.failure(),
          row.coach(),
          row.reason(),
          row.basis());
      jdbc.update(
          kind == Kind.RUN_REPORT
              ? "INSERT INTO feedback_review_links(review_item_id, request_id) VALUES (?, ?)"
              : "INSERT INTO weekly_report_review_links(review_item_id, request_id) VALUES (?, ?)",
          itemId,
          row.requestId());
      items.add(item(itemId, false));
    }
    return new ReviewSample(sampleId, now, List.copyOf(items));
  }

  // 러닝 리포트 후보. 상태는 사용자에게 보이는 결과 행 기준이다.
  private static final String RUN_SNAPSHOTS =
      """
      SELECT r.id AS request_id, r.input_summary, r.latency_ms, r.failure_reason, r.prompt_version,
          r.validator_version, r.coach_rules_version, result.status, result.sentences, result.sections,
          result.recommendation_reason, result.recommendation_basis
      FROM feedback_requests r JOIN feedback_results result ON result.run_id = r.run_id
      WHERE r.created_at >= ? AND r.created_at < ? AND r.created_at >= ?
        AND r.purged_at IS NULL AND r.input_summary IS NOT NULL AND result.status IN (
      """;

  // 주간 리포트 후보. 다시 만든 리포트는 지금 보이는 AI 글을 만든 마지막 요청만 고른다. 주간 표본은 문장 목록이 없다.
  private static final String WEEKLY_SNAPSHOTS =
      """
      SELECT r.id AS request_id, r.input_summary, r.latency_ms, r.failure_reason, r.prompt_version,
          r.validator_version, r.coach_rules_version, w.ai_status AS status, '[]' AS sentences,
          w.ai_sections AS sections, NULL AS recommendation_reason, NULL AS recommendation_basis
      FROM weekly_report_requests r
      JOIN weekly_reports w ON w.user_id = r.user_id AND w.week_start = r.week_start
      WHERE r.created_at >= ? AND r.created_at < ? AND r.created_at >= ?
        AND r.purged_at IS NULL AND r.input_summary IS NOT NULL
        AND r.generation = (SELECT max(x.generation) FROM weekly_report_requests x
                            WHERE x.user_id = r.user_id AND x.week_start = r.week_start)
        AND w.ai_status IN (
      """;

  @Transactional
  public ReviewItem judge(UUID itemId, ReviewJudgement input, String actorHash) {
    if (input.verdict() == null
        || input.hide() == null
        || (input.hide() && input.verdict() != Verdict.UNSUITABLE)
        || (input.note() != null && input.note().codePointCount(0, input.note().length()) > 500))
      throw invalid();
    Kind kind = kind(itemId);
    if (input.target() == Target.RECOMMENDATION_REASON && kind != Kind.RUN_REPORT) throw invalid();
    if (input.hide()) lockLinkedAccount(itemId, kind);
    item(itemId, true);
    if (input.hide()) {
      // 보관 정리와 잠금 대기가 겹쳤다면 대응표가 사라졌을 수 있다. 감춤 성공으로 응답하지 않는다.
      Instant now = clock.instant();
      if (kind == Kind.RUN_REPORT) {
        List<Link> links = links(itemId);
        if (links.isEmpty()) throw expiredLink();
        for (Link link : links) {
          if (input.target() == Target.RECOMMENDATION_REASON) {
            // 018 US7 FR-042: 추천 이유만 감추고 세 칸은 남긴다.
            results.hideRecommendationReason(link.runId(), link.userId(), now);
          } else {
            results.hide(link.runId(), link.userId(), now);
          }
        }
      } else {
        List<WeeklyLink> links = weeklyLinks(itemId);
        if (links.isEmpty()) throw expiredLink();
        for (WeeklyLink link : links) weeklyReports.hide(link.userId(), link.weekStart(), now);
      }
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

  private void lockLinkedAccount(UUID itemId, Kind kind) {
    List<UUID> users =
        kind == Kind.RUN_REPORT
            ? links(itemId).stream().map(Link::userId).toList()
            : weeklyLinks(itemId).stream().map(WeeklyLink::userId).toList();
    if (users.isEmpty()) {
      item(itemId, false);
      throw expiredLink();
    }
    // 001 계정 삭제·결과 변경과 같은 순서로 users를 먼저 잠근다. 표본 항목을 먼저 잠그면 삭제 cascade와 교착될 수 있다.
    for (UUID userId : users) {
      if (jdbc.queryForList("SELECT id FROM users WHERE id = ? FOR UPDATE", UUID.class, userId)
          .isEmpty()) {
        throw new ApiException(HttpStatus.NOT_FOUND, "REVIEW_ITEM_NOT_FOUND", "표본 항목을 찾을 수 없어요.");
      }
    }
  }

  private Kind kind(UUID itemId) {
    List<String> kinds =
        jdbc.queryForList(
            "SELECT kind FROM feedback_review_items WHERE id = ?", String.class, itemId);
    if (kinds.isEmpty())
      throw new ApiException(HttpStatus.NOT_FOUND, "REVIEW_ITEM_NOT_FOUND", "표본 항목을 찾을 수 없어요.");
    return Kind.valueOf(kinds.get(0));
  }

  private List<WeeklyLink> weeklyLinks(UUID itemId) {
    return jdbc.query(
        """
        SELECT r.user_id, r.week_start FROM weekly_report_review_links l
        JOIN weekly_report_requests r ON r.id = l.request_id WHERE l.review_item_id = ? ORDER BY r.user_id
        """,
        (rs, index) ->
            new WeeklyLink(
                rs.getObject("user_id", UUID.class), rs.getObject("week_start", LocalDate.class)),
        itemId);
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
        Kind.valueOf(row.getString("kind")),
        FeedbackStatus.valueOf(row.getString("status")),
        tree(row.getString("sentences")),
        tree(row.getString("sections")),
        tree(row.getString("weekly_sections")),
        tree(row.getString("input_summary")),
        row.getObject("latency_ms", Long.class),
        row.getString("failure_reason"),
        row.getString("prompt_version"),
        row.getString("validator_version"),
        row.getString("coach_rules_version"),
        row.getString("verdict"),
        row.getString("reason"),
        row.getString("recommendation_reason"),
        tree(row.getString("recommendation_basis")));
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

  private record WeeklyLink(UUID userId, LocalDate weekStart) {}

  private record Snapshot(
      UUID requestId,
      String summary,
      @Nullable Long latency,
      @Nullable String failure,
      String prompt,
      String validator,
      String coach,
      String status,
      String sentences,
      @Nullable String sections,
      @Nullable String reason,
      @Nullable String basis) {}

  public record SampleRequest(
      @Nullable Instant from,
      @Nullable Instant to,
      @Nullable Integer size,
      @Nullable Set<FeedbackStatus> statuses,
      @Nullable Kind kind) {}

  /** 표본 종류(018). 보내지 않으면 러닝 리포트다. */
  public enum Kind {
    RUN_REPORT,
    WEEKLY_REPORT
  }

  public enum Verdict {
    SUITABLE,
    UNSUITABLE
  }

  public enum Reason {
    FORBIDDEN_EXPRESSION,
    FACT_MISMATCH,
    ACTION_MISMATCH,
    NUMBER_MISMATCH,
    TONE,
    OTHER
  }

  /**
   * @param target 감출 대상(018 US7). 없으면 리포트 전체, {@code RECOMMENDATION_REASON}이면 러닝 리포트의 추천 이유만
   */
  public record ReviewJudgement(
      @Nullable Verdict verdict,
      @Nullable Reason reason,
      @Nullable String note,
      @Nullable Boolean hide,
      @Nullable Target target) {
    public ReviewJudgement(
        @Nullable Verdict verdict,
        @Nullable Reason reason,
        @Nullable String note,
        @Nullable Boolean hide) {
      this(verdict, reason, note, hide, null);
    }
  }

  /** 판정 PUT의 감춤 대상(018 research R22). */
  public enum Target {
    REPORT,
    RECOMMENDATION_REASON
  }

  public record ReviewSample(UUID sampleId, Instant drawnAt, List<ReviewItem> items) {}

  /**
   * 표본 항목. 계정 식별자·runId·weekStart·날짜를 담지 않는다.
   *
   * @param sentences 문장형 러닝 리포트의 문장. 세 칸 러닝 리포트와 주간 리포트는 빈 배열이다
   * @param sections 세 칸 러닝 리포트의 칸 복사본
   * @param weeklySections 주간 리포트 AI 글 복사본
   * @param inputSummary 추출 시점 입력 복사본. 주간 리포트는 서버 수치 요약({@code summary})이 들어 있다
   */
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record ReviewItem(
      UUID reviewItemId,
      Kind kind,
      FeedbackStatus status,
      JsonNode sentences,
      @Nullable JsonNode sections,
      @Nullable JsonNode weeklySections,
      @Nullable JsonNode inputSummary,
      @Nullable Long latencyMs,
      @Nullable String failureReason,
      String promptVersion,
      String validatorVersion,
      String coachRulesVersion,
      @Nullable String verdict,
      @Nullable String reason,
      @Nullable String recommendationReason,
      @Nullable JsonNode recommendationBasis) {}
}
