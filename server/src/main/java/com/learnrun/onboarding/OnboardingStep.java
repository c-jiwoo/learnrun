package com.learnrun.onboarding;

import com.fasterxml.jackson.annotation.JsonCreator;

/** 온보딩 단계(002 data-model 2절). 선언 순서가 화면 순서이고 lastSavedStep은 이 순서로만 늘어난다. */
public enum OnboardingStep {
  EXPERIENCE,
  GOAL,
  WEEKLY_FREQUENCY,
  REMINDER,
  COMPLETED;

  /** 지운 맞춤 질문 단계(S15P31E104-622). 계약에는 읽기용(deprecated)으로 남아 있다. */
  static final String RETIRED_RUN_ANSWER = "RUN_ANSWER";

  /** 구버전 앱이 보내는 RUN_ANSWER는 오류 없이 그 앞 단계인 EXPERIENCE로 받는다. */
  @JsonCreator
  public static OnboardingStep fromJson(String value) {
    return RETIRED_RUN_ANSWER.equals(value) ? EXPERIENCE : valueOf(value);
  }
}
