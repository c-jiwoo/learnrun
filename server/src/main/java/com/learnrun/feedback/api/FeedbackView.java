package com.learnrun.feedback.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnrun.feedback.application.FeedbackFormatVersion;
import com.learnrun.feedback.application.FeedbackResultEntity;
import com.learnrun.feedback.application.FeedbackStatus;
import com.learnrun.feedback.application.RecommendationReasonResult;
import com.learnrun.feedback.application.ReportSections;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * 010 openapi {@code FeedbackView}에 018 {@code formatVersion}·{@code sections}를 더한 것. 상태와 본문만 담고 입력
 * 요약은 담지 않는다. GENERATED가 아니면 문장은 빈 목록이고 칸은 null이다. 세 칸(SECTIONS_V1)이면 문장은 빈 목록이다.
 *
 * @param displayOnResult 서버 생성 지연 15초 이내 여부(보조 지표). 결과 화면 표시는 앱이 결과 화면 진입 시각으로 판단한다
 * @param recommendationReason 결과 화면 추천에 붙는 AI 이유(018 US7). 생성됐고 이유 검사를 통과했을 때만 값이 있다
 * @param placement 첫 측정 배치 요약(018 US8)이면 true. 생성됐을 때만 true다
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record FeedbackView(
    UUID runId,
    FeedbackStatus status,
    List<String> sentences,
    FeedbackFormatVersion formatVersion,
    @Nullable ReportSections sections,
    boolean displayOnResult,
    @Nullable Instant requestedAt,
    @Nullable Instant generatedAt,
    long revision,
    Instant updatedAt,
    @Nullable RecommendationReasonView recommendationReason,
    boolean placement) {

  /** 018 contracts/openapi.yaml {@code RecommendationReason}. */
  public record RecommendationReasonView(String text, RecommendationReasonResult.Basis basis) {}

  static FeedbackView of(FeedbackResultEntity result) {
    boolean generated = result.getStatus() == FeedbackStatus.GENERATED;
    return new FeedbackView(
        result.getRunId(),
        result.getStatus(),
        generated ? result.getSentences() : List.of(),
        result.getFormatVersion(),
        generated ? result.getSections() : null,
        generated && result.isDisplayOnResult(),
        result.getRequestedAt(),
        result.getGeneratedAt(),
        result.getRevision(),
        result.getUpdatedAt(),
        reason(result, generated),
        generated && result.isPlacement());
  }

  @Nullable
  private static RecommendationReasonView reason(FeedbackResultEntity result, boolean generated) {
    if (!generated
        || result.getRecommendationReason() == null
        || result.getRecommendationBasis() == null
        || !"GENERATED".equals(result.getRecommendationReasonStatus())) {
      return null;
    }
    return new RecommendationReasonView(
        result.getRecommendationReason(), result.getRecommendationBasis());
  }
}
