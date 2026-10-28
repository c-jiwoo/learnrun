package com.learnrun.feedback.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.sync.ChangeLogService;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 앱에 보이는 {@code feedback_results} 행을 쓴다(data-model 2절). 바뀔 때마다 계정별 증분 순번({@code change_seq})을 새로
 * 받는다. 001과 같이 {@code users} 행을 잠근 채 다음 번호를 쓰므로 같은 계정의 변경은 커밋 순서대로 번호가 붙고 cursor가 커밋되지 않은 번호를 건너뛰지
 * 않는다.
 */
@Component
@RequiredArgsConstructor
public class FeedbackResultWriter {
  private final JdbcTemplate jdbc;
  private final ChangeLogService changeLog;
  private final ObjectMapper objectMapper;

  /** 운영자 감춤은 되돌리지 않는다. 반복 요청은 revision·증분 순번·처음 감춘 시각을 바꾸지 않는다. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void hide(UUID runId, UUID userId, Instant now) {
    changeLog.lockAccount(userId);
    Long next =
        jdbc.queryForObject(
            "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM feedback_results WHERE user_id = ?",
            Long.class,
            userId);
    int changed =
        jdbc.update(
            """
        UPDATE feedback_results SET status = 'HIDDEN', hidden_at = ?, display_on_result = false,
            revision = revision + 1, updated_at = ?, change_seq = ?
        WHERE run_id = ? AND user_id = ? AND status = 'GENERATED'
        """,
            utc(now),
            utc(now),
            next,
            runId,
            userId);
    if (changed == 0) {
      List<String> states =
          jdbc.queryForList(
              "SELECT status FROM feedback_results WHERE run_id = ? AND user_id = ?",
              String.class,
              runId,
              userId);
      if (!states.equals(List.of("HIDDEN"))) {
        throw new com.learnrun.shared.error.ApiException(
            org.springframework.http.HttpStatus.CONFLICT, "NOT_GENERATED", "생성된 문장만 감출 수 있어요.");
      }
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void write(
      UUID runId,
      UUID userId,
      FeedbackStatus status,
      List<String> sentences,
      boolean displayOnResult,
      @Nullable Instant requestedAt,
      @Nullable Instant generatedAt,
      Instant now) {
    changeLog.lockAccount(userId);
    long next =
        Objects.requireNonNull(
            jdbc.queryForObject(
                "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM feedback_results WHERE user_id = ?",
                Long.class,
                userId));
    jdbc.update(
        """
        INSERT INTO feedback_results (run_id, user_id, status, sentences, display_on_result,
            requested_at, generated_at, hidden_at, revision, updated_at, change_seq)
        VALUES (?, ?, ?, CAST(? AS jsonb), ?, ?, ?, NULL, 0, ?, ?)
        ON CONFLICT (run_id) DO UPDATE SET
            status = EXCLUDED.status,
            sentences = EXCLUDED.sentences,
            display_on_result = EXCLUDED.display_on_result,
            requested_at = EXCLUDED.requested_at,
            generated_at = EXCLUDED.generated_at,
            revision = feedback_results.revision + 1,
            updated_at = EXCLUDED.updated_at,
            change_seq = EXCLUDED.change_seq""",
        runId,
        userId,
        status.name(),
        json(sentences),
        displayOnResult,
        utc(requestedAt),
        utc(generatedAt),
        utc(now),
        next);
  }

  private String json(List<String> sentences) {
    try {
      return objectMapper.writeValueAsString(sentences);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  @Nullable
  private static OffsetDateTime utc(@Nullable Instant instant) {
    return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
  }
}
