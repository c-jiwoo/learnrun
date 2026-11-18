package com.learnrun.feedback.weekly.summary;

import com.learnrun.run.JudgementStatus;
import com.learnrun.stage.RunKind;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 짚어보기 카드 하나(FR-017·FR-018, data-model 2절 {@code picks}). 카드 값은 모두 서버 값이고 AI가 실패해도 남는다.
 *
 * @param ordinal 그 주 안 순번(시작 시각 순, 1부터). AI 입력은 run을 이 값으로만 가리킨다
 * @param localDate 카드에 보일 날짜. AI 입력에는 넣지 않는다
 * @param verdict {@code PASSED}·{@code FAILED}
 */
public record WeeklyPick(
    Role role,
    UUID runId,
    int ordinal,
    LocalDate localDate,
    RunKind kind,
    double distanceMeters,
    JudgementStatus verdict) {

  /** {@code ONLY}는 후보가 하나라 "지난주 러닝"으로 보이는 카드다. */
  public enum Role {
    BEST,
    WORST,
    ONLY
  }
}
