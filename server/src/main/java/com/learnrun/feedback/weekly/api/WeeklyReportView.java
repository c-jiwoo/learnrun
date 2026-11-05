package com.learnrun.feedback.weekly.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.feedback.weekly.application.WeeklyAiStatus;
import com.learnrun.feedback.weekly.summary.WeeklyPick;
import com.learnrun.run.JudgementStatus;
import com.learnrun.stage.RunKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * 앱에 내려 주는 주간 리포트(018 openapi {@code WeeklyReportView}). 입력 요약·요청 운영 기록은 넣지 않는다. {@code aiStatus}가
 * {@code GENERATED}가 아니면 {@code aiSections}는 null이고 앱은 AI 글 자리를 오류 문구 없이 숨긴다(FR-025).
 *
 * @param summary 서버가 계산한 {@code WeeklySummary} 그대로
 * @param hasLaterRuns 집계 뒤 들어와 이 리포트에 없는 대상 run이 있는지(FR-013). 조회 때 계산한다
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record WeeklyReportView(
    LocalDate weekStart,
    JsonNode summary,
    List<Pick> picks,
    WeeklyAiStatus aiStatus,
    @Nullable JsonNode aiSections,
    Instant aggregatedAt,
    boolean hasLaterRuns,
    @Nullable Instant readAt,
    long revision,
    Instant updatedAt) {

  /** 짚어보기 카드(openapi {@code WeeklyPick}). 그 주 안 순번은 AI 입력에만 쓰고 내려 주지 않는다. */
  public record Pick(
      WeeklyPick.Role role,
      UUID runId,
      LocalDate localDate,
      RunKind kind,
      double distanceMeters,
      JudgementStatus verdict) {
    static Pick of(WeeklyPick pick) {
      return new Pick(
          pick.role(),
          pick.runId(),
          pick.localDate(),
          pick.kind(),
          pick.distanceMeters(),
          pick.verdict());
    }
  }
}
