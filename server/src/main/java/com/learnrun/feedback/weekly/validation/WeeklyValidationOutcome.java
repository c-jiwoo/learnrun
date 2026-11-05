package com.learnrun.feedback.weekly.validation;

import java.util.List;

/** 주간 리포트 AI 글 검사 결과(research R9). 탈락이면 처음 실패한 검사의 사유만 남긴다. */
public sealed interface WeeklyValidationOutcome {
  List<String> passedSteps();

  /**
   * @param sections 사용자에게 보일 AI 글
   * @param passedSteps 통과한 검사 이름. 요청 행 {@code validation}에 남긴다
   */
  record Passed(WeeklyAiSections sections, List<String> passedSteps)
      implements WeeklyValidationOutcome {
    public Passed {
      passedSteps = List.copyOf(passedSteps);
    }
  }

  /**
   * @param reason {@code FORMAT}, {@code EMPTY}, {@code SECTION_MISMATCH}, {@code TOO_LONG}, {@code
   *     TOO_LONG_TOTAL}, {@code NOT_KOREAN}, {@code COACH_RULE}, {@code PAIN_CAUSE}, {@code
   *     NUMBER_MISMATCH}, {@code COMPARISON_WITHOUT_BASE}, {@code HEART_RATE_WITHOUT_WATCH}, {@code
   *     PLAN_MISMATCH}
   * @param detail 걸린 숫자·표현. 운영 검토용이며 로그에 남기지 않는다
   */
  record Rejected(String reason, String detail, List<String> passedSteps)
      implements WeeklyValidationOutcome {
    public Rejected {
      passedSteps = List.copyOf(passedSteps);
    }
  }
}
