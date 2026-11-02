package com.learnrun.feedback.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnrun.feedback.application.FeedbackResultEntity;
import com.learnrun.feedback.application.FeedbackStatus;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * 010 openapi {@code FeedbackView}. 상태와 문장만 담고 입력 요약은 담지 않는다. GENERATED가 아니면 문장은 빈 목록이다.
 *
 * @param displayOnResult 서버 생성 지연 15초 이내 여부(보조 지표). 결과 화면 표시는 앱이 결과 화면 진입 시각으로 판단한다
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record FeedbackView(
    UUID runId,
    FeedbackStatus status,
    List<String> sentences,
    boolean displayOnResult,
    @Nullable Instant requestedAt,
    @Nullable Instant generatedAt,
    long revision,
    Instant updatedAt) {

  static FeedbackView of(FeedbackResultEntity result) {
    boolean generated = result.getStatus() == FeedbackStatus.GENERATED;
    return new FeedbackView(
        result.getRunId(),
        result.getStatus(),
        generated ? result.getSentences() : List.of(),
        generated && result.isDisplayOnResult(),
        result.getRequestedAt(),
        result.getGeneratedAt(),
        result.getRevision(),
        result.getUpdatedAt());
  }
}
