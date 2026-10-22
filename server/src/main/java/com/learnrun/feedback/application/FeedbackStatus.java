package com.learnrun.feedback.application;

import java.util.Set;

/** 피드백 요청·결과 상태(data-model "상태 enum"). {@link #HIDDEN}은 결과에만 있다. 최종 상태에서는 대기·요청 중으로 돌아가지 않는다. */
public enum FeedbackStatus {
  PENDING,
  REQUESTING,
  GENERATED,
  FAILED,
  TIMED_OUT,
  REJECTED,
  NO_CONSENT,
  PAUSED,
  HIDDEN;

  private static final Set<FeedbackStatus> IN_PROGRESS = Set.of(PENDING, REQUESTING);

  /** 대기·요청 중이 아닌 상태. 요청 행에서는 completedAt이 있어야 한다. */
  public boolean isFinal() {
    return !IN_PROGRESS.contains(this);
  }
}
