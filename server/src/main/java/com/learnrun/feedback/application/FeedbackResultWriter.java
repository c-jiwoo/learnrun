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

  /**
   * 운영자 감춤은 되돌리지 않는다. 반복 요청은 revision·증분 순번·처음 감춘 시각을 바꾸지 않는다. 세 칸은 GENERATED에만 둘 수 있어 함께 비운다(018
   * data-model 1절).
   */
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
            sections = NULL, recommendation_reason = NULL,
            recommendation_reason_status = CASE WHEN recommendation_reason_status IS NULL THEN NULL
                                                ELSE 'HIDDEN' END,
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

  /**
   * 추천 이유만 감춘다(018 US7, FR-042). 세 칸은 그대로 둔다. 이유가 없으면 바꾸지 않는다.
   *
   * @return 감췄으면 true
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public boolean hideRecommendationReason(UUID runId, UUID userId, Instant now) {
    changeLog.lockAccount(userId);
    Long next =
        jdbc.queryForObject(
            "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM feedback_results WHERE user_id = ?",
            Long.class,
            userId);
    return jdbc.update(
            """
        UPDATE feedback_results SET recommendation_reason = NULL,
            recommendation_reason_status = 'HIDDEN',
            revision = revision + 1, updated_at = ?, change_seq = ?
        WHERE run_id = ? AND user_id = ? AND recommendation_reason_status = 'GENERATED'
        """,
            utc(now),
            next,
            runId,
            userId)
        > 0;
  }

  /** 문장형(SENTENCES_V1) 결과를 쓴다. */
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
    write(
        runId,
        userId,
        status,
        FeedbackFormatVersion.SENTENCES_V1,
        sentences,
        null,
        displayOnResult,
        requestedAt,
        generatedAt,
        now);
  }

  /** 추천 이유 없이 형식 버전까지 정해 결과를 쓴다. */
  @Transactional(propagation = Propagation.MANDATORY)
  public void write(
      UUID runId,
      UUID userId,
      FeedbackStatus status,
      FeedbackFormatVersion formatVersion,
      List<String> sentences,
      @Nullable ReportSections sections,
      boolean displayOnResult,
      @Nullable Instant requestedAt,
      @Nullable Instant generatedAt,
      Instant now) {
    write(
        runId,
        userId,
        status,
        formatVersion,
        sentences,
        sections,
        null,
        displayOnResult,
        requestedAt,
        generatedAt,
        now);
  }

  /**
   * 형식 버전까지 정해 결과를 쓴다. 세 칸이면 {@code sentences}는 비우고 {@code sections}만 채운다. 형식 버전은 매번 덮어써서 문장형 대기 행이
   * 세 칸 결과로 바뀔 수 있다. 추천 이유(018 US7)는 GENERATED 결과에서만 남긴다.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void write(
      UUID runId,
      UUID userId,
      FeedbackStatus status,
      FeedbackFormatVersion formatVersion,
      List<String> sentences,
      @Nullable ReportSections sections,
      @Nullable RecommendationReasonResult reason,
      boolean displayOnResult,
      @Nullable Instant requestedAt,
      @Nullable Instant generatedAt,
      Instant now) {
    RecommendationReasonResult kept = status == FeedbackStatus.GENERATED ? reason : null;
    changeLog.lockAccount(userId);
    long next =
        Objects.requireNonNull(
            jdbc.queryForObject(
                "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM feedback_results WHERE user_id = ?",
                Long.class,
                userId));
    jdbc.update(
        """
        INSERT INTO feedback_results (run_id, user_id, status, format_version, sentences, sections,
            recommendation_reason, recommendation_reason_status, recommendation_basis,
            display_on_result, requested_at, generated_at, hidden_at, revision, updated_at, change_seq)
        VALUES (?, ?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, CAST(? AS jsonb),
            ?, ?, ?, NULL, 0, ?, ?)
        ON CONFLICT (run_id) DO UPDATE SET
            status = EXCLUDED.status,
            format_version = EXCLUDED.format_version,
            sentences = EXCLUDED.sentences,
            sections = EXCLUDED.sections,
            recommendation_reason = EXCLUDED.recommendation_reason,
            recommendation_reason_status = EXCLUDED.recommendation_reason_status,
            recommendation_basis = EXCLUDED.recommendation_basis,
            display_on_result = EXCLUDED.display_on_result,
            requested_at = EXCLUDED.requested_at,
            generated_at = EXCLUDED.generated_at,
            revision = feedback_results.revision + 1,
            updated_at = EXCLUDED.updated_at,
            change_seq = EXCLUDED.change_seq""",
        runId,
        userId,
        status.name(),
        formatVersion.name(),
        json(sentences),
        sections == null ? null : json(sections),
        kept == null ? null : kept.text(),
        kept == null ? null : kept.status().name(),
        kept == null ? null : json(kept.basis()),
        displayOnResult,
        utc(requestedAt),
        utc(generatedAt),
        utc(now),
        next);
  }

  private String json(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  @Nullable
  private static OffsetDateTime utc(@Nullable Instant instant) {
    return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
  }
}
