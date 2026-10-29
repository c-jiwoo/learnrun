package com.learnrun.feedback.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.run.RunEntityRepository;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.sync.MutationLedger;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 반응의 필드별 첫 값을 보존한다. 001 mutation ledger의 계정 잠금 안에서 상태 확인·병합·응답 기록을 함께 한다. */
@Service
@RequiredArgsConstructor
public class FeedbackReactionService {
  private final JdbcTemplate jdbc;
  private final RunEntityRepository runs;
  private final MutationLedger ledger;
  private final Clock clock;

  @Transactional
  public ReactionView put(UUID userId, UUID runId, ReactionPut input) {
    if (input.mutationId() == null) throw new ValidationException("mutationId가 필요해요.");
    return ledger
        .execute(
            userId,
            input.mutationId(),
            "feedback/reaction/" + runId,
            input,
            ReactionView.class,
            () -> merge(userId, runId, input))
        .response();
  }

  private ReactionView merge(UUID userId, UUID runId, ReactionPut input) {
    if (runs.findByIdAndUserId(runId, userId) == null)
      throw new ApiException(HttpStatus.NOT_FOUND, "RUN_NOT_FOUND", "기록을 찾을 수 없어요.");
    List<String> states =
        jdbc.queryForList(
            """
        SELECT result.status FROM feedback_requests request
        LEFT JOIN feedback_results result ON result.run_id = request.run_id AND result.user_id = request.user_id
        WHERE request.run_id = ? AND request.user_id = ?
        """,
            String.class,
            runId,
            userId);
    if (states.isEmpty())
      throw new ApiException(HttpStatus.CONFLICT, "FEEDBACK_NOT_READY", "피드백 요청이 아직 준비되지 않았어요.");
    if ((input.shownOnResultAt() != null || input.helpfulAt() != null)
        && !"GENERATED".equals(states.getFirst()))
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_ENTITY, "NOT_GENERATED", "생성된 피드백에만 반응을 남길 수 있어요.");
    List<ReactionView> saved = read(userId, runId);
    Instant shown =
        saved.isEmpty()
            ? input.shownOnResultAt()
            : first(saved.getFirst().shownOnResultAt(), input.shownOnResultAt());
    if (input.helpfulAt() != null && shown == null)
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "NOT_SHOWN_ON_RESULT",
          "결과 화면에 보인 피드백에만 도움 반응을 남길 수 있어요.");
    jdbc.update(
        """
        INSERT INTO feedback_reactions(run_id, user_id, result_opened_at, shown_on_result_at, helpful_at, revision, updated_at)
        VALUES (?, ?, ?, ?, ?, 0, ?)
        ON CONFLICT (run_id) DO UPDATE SET
            result_opened_at = COALESCE(feedback_reactions.result_opened_at, EXCLUDED.result_opened_at),
            shown_on_result_at = COALESCE(feedback_reactions.shown_on_result_at, EXCLUDED.shown_on_result_at),
            helpful_at = COALESCE(feedback_reactions.helpful_at, EXCLUDED.helpful_at),
            revision = feedback_reactions.revision + 1, updated_at = EXCLUDED.updated_at
        """,
        runId,
        userId,
        utc(input.resultOpenedAt()),
        // PostgreSQL은 충돌 행을 갱신하기 전에도 INSERT 후보의 CHECK를 검사한다.
        // 도움 반응만 추가할 때는 기존 노출 시각을 후보에도 넣어 제약을 지킨다.
        utc(shown),
        utc(input.helpfulAt()),
        utc(clock.instant()));
    return read(userId, runId).getFirst();
  }

  private List<ReactionView> read(UUID userId, UUID runId) {
    return jdbc.query(
        "SELECT * FROM feedback_reactions WHERE run_id = ? AND user_id = ?",
        (row, index) ->
            new ReactionView(
                runId,
                instant(row.getObject("result_opened_at", OffsetDateTime.class)),
                instant(row.getObject("shown_on_result_at", OffsetDateTime.class)),
                instant(row.getObject("helpful_at", OffsetDateTime.class))),
        runId,
        userId);
  }

  @Nullable
  private static Instant first(@Nullable Instant saved, @Nullable Instant incoming) {
    return saved == null ? incoming : saved;
  }

  @Nullable
  private static OffsetDateTime utc(@Nullable Instant at) {
    return at == null ? null : at.atOffset(ZoneOffset.UTC);
  }

  @Nullable
  private static Instant instant(@Nullable OffsetDateTime at) {
    return at == null ? null : at.toInstant();
  }

  public record ReactionPut(
      @JsonProperty(required = true) UUID mutationId,
      @JsonProperty(required = true) @Nullable Instant resultOpenedAt,
      @JsonProperty(required = true) @Nullable Instant shownOnResultAt,
      @JsonProperty(required = true) @Nullable Instant helpfulAt) {}

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record ReactionView(
      UUID runId,
      @Nullable Instant resultOpenedAt,
      @Nullable Instant shownOnResultAt,
      @Nullable Instant helpfulAt) {}
}
