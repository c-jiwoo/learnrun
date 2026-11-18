package com.learnrun.feedback.validation;

import java.util.List;
import org.springframework.lang.Nullable;

/** 출력 검사 결과(research R6). 탈락이면 처음 실패한 검사의 사유 코드만 남긴다. */
public sealed interface ValidationOutcome {
  /**
   * @param sentences 사용자에게 보일 문장 1~2개(공백만 있는 문장은 빼고 앞 두 개)
   * @param passedSteps 통과한 검사 이름. 요청 행 {@code validation}에 남긴다
   */
  record Passed(List<String> sentences, @Nullable String nextAction, List<String> passedSteps)
      implements ValidationOutcome {
    public Passed {
      sentences = List.copyOf(sentences);
      passedSteps = List.copyOf(passedSteps);
    }
  }

  /**
   * 018 세 칸 러닝 리포트가 검사를 모두 통과했다. 칸은 NFC·strip으로 정규화한 값이다.
   *
   * @param passedSteps 통과한 검사 이름. 요청 행 {@code validation}에 남긴다
   */
  record SectionsPassed(
      String good,
      String shortfall,
      String next,
      @Nullable String nextAction,
      List<String> passedSteps)
      implements ValidationOutcome {
    public SectionsPassed {
      passedSteps = List.copyOf(passedSteps);
    }
  }

  /**
   * @param reason {@code FORMAT}, {@code EMPTY}, {@code TOO_MANY}, {@code NUMBER_MISMATCH}, {@code
   *     ACTION_MISMATCH}, 세 칸의 {@code EMPTY_SECTION}·{@code MULTI_SENTENCE}·{@code
   *     SHORTFALL_MISMATCH}·{@code FACT_MISMATCH} 등
   * @param detail 걸린 숫자·표현. 운영 검토용이며 로그에 남기지 않는다
   */
  record Rejected(String reason, String detail, List<String> passedSteps)
      implements ValidationOutcome {
    public Rejected {
      passedSteps = List.copyOf(passedSteps);
    }
  }
}
