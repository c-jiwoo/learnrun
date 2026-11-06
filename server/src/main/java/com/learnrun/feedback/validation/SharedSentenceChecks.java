package com.learnrun.feedback.validation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.coach.CoachRules;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * 010 문장 검사 중 입력 요약과 관계없는 언어·코치 규칙·통증 원인 검사를 다른 형식(018 주간 리포트)이 같은 규칙으로 쓰게 묶는다(018 research R9
 * 3단계). 검사 내용은 010 {@link FeedbackOutputValidator}와 같은 class를 그대로 쓴다.
 */
public final class SharedSentenceChecks {
  private final List<SentenceCheck> checks;

  private SharedSentenceChecks(List<SentenceCheck> checks) {
    this.checks = List.copyOf(checks);
  }

  public static SharedSentenceChecks standard(ObjectMapper objectMapper, CoachRules coachRules) {
    return new SharedSentenceChecks(
        List.of(
            new LanguageCheck(),
            new CoachRuleCheck(coachRules.getCharacter()),
            PainCauseCheck.load(objectMapper)));
  }

  /** 검사 이름(언어·코치·통증 원인) 순서. 통과 단계 기록에 쓴다. */
  public List<String> names() {
    return checks.stream().map(SentenceCheck::name).toList();
  }

  /** 처음 걸린 검사. 모두 통과하면 null. 세 검사는 입력 요약을 보지 않는다. */
  @Nullable
  public Violation firstViolation(List<String> sentences) {
    for (SentenceCheck check : checks) {
      SentenceCheck.Failure failure = check.check(sentences, null, null);
      if (failure != null) {
        return new Violation(check.name(), failure.reason(), failure.detail());
      }
    }
    return null;
  }

  /**
   * @param step 걸린 검사 이름
   * @param reason 010과 같은 사유 코드({@code NOT_KOREAN}·{@code COACH_RULE}·{@code PAIN_CAUSE})
   * @param detail 걸린 표현. 운영 검토용이며 로그에 남기지 않는다
   */
  public record Violation(String step, String reason, String detail) {}
}
