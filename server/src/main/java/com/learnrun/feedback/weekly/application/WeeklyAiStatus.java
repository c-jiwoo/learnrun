package com.learnrun.feedback.weekly.application;

/**
 * 주간 리포트 AI 글 상태(data-model 2절, openapi {@code WeeklyAiStatus}). {@code GENERATED}일 때만 {@code
 * ai_sections}가 있고, 그 밖의 상태는 앱이 AI 글 자리를 오류 문구 없이 숨긴다(FR-025). 요청 행은 {@link #HIDDEN}을 쓰지 않는다.
 */
public enum WeeklyAiStatus {
  PENDING,
  REQUESTING,
  GENERATED,
  FAILED,
  TIMED_OUT,
  REJECTED,
  NO_CONSENT,
  PAUSED,
  HIDDEN;

  /** worker가 더 처리하지 않는 상태. */
  public boolean isFinal() {
    return this != PENDING && this != REQUESTING;
  }
}
