package com.learnrun.feedback.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.run.RunSamples;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.support.TestObjectMapper;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * T039: 길이·언어·코치 규칙·통증 원인 검사(FR-009·FR-010·FR-013, research R6 3~6단계). 숫자 일치보다 먼저 보고, 탈락하면 다시 생성하지
 * 않는다.
 */
class RuleValidatorTest {
  private static final CoachRules COACH_RULES =
      new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH);

  private final FeedbackOutputValidator validator =
      FeedbackOutputValidator.standard(TestObjectMapper.instance, COACH_RULES);
  private final FeedbackInput input =
      new FeedbackInputAssembler()
          .assemble(
              RunSamples.start(),
              RunSamples.tracking(),
              RunSamples.report(),
              new FeedbackInputAssembler.Extras(12, "CURRENT"));

  @Test
  void 육십_자는_통과하고_육십_일_자는_TOO_LONG이다() {
    String sixty = "오늘".repeat(29) + "요.";
    assertEquals(60, sixty.codePointCount(0, sixty.length()));

    assertPassed(sixty);
    assertRejected("오" + sixty, "TOO_LONG");
  }

  @Test
  void 길이는_NFC로_정규화한_글자_수로_센다() {
    // 자모를 풀어 쓴 "요"(ㅇ+ㅛ)는 NFD로 2자지만 NFC로 1자다.
    String decomposed = "오늘".repeat(29) + "요.";

    assertPassed(decomposed);
  }

  @Test
  void 빈_응답과_한국어가_아닌_응답은_탈락한다() {
    assertRejected(validator.validate("", null, input), "EMPTY");
    assertRejected(validator.validate("   ", null, input), "EMPTY");
    assertRejected("Great job!", "NOT_KOREAN");
    assertRejected("Nice pace, keep going요.", "NOT_KOREAN");
  }

  @Test
  void km_bpm_GAP은_한국어_비율에서_빼고_본다() {
    assertPassed("5km를 GAP 기준으로 고르게 달렸어요.");
    assertPassed("심박은 bpm 기준으로 안정적이었어요.");
  }

  @Test
  void 질환명_원인_단정_해요체_위반_다른_이름은_COACH_RULE이다() {
    assertRejected("탈수가 와서 느려졌어요.", "COACH_RULE");
    assertRejected("오늘 잘 달렸다.", "COACH_RULE");
    assertRejected("저는 러닝코치예요.", "COACH_RULE");
  }

  @Test
  void 통증_부위와_원인_표현이_함께_나오면_탈락한다() {
    String reason = rejectedReason("무릎 염증 때문에 느려졌어요.");
    assertTrue(Set.of("COACH_RULE", "PAIN_CAUSE").contains(reason), reason);
    assertRejected("발목 탓에 후반이 힘들었어요.", "PAIN_CAUSE");
    // 부위만 말하거나 원인 표현이 부위와 상관없으면 통과한다.
    assertPassed("무릎이 불편했다고 남겨 주셨어요.");
  }

  @Test
  void 길이_검사가_숫자_검사보다_먼저다() {
    assertRejected("오늘 7km를 " + "정말".repeat(30) + " 달렸어요.", "TOO_LONG");
  }

  private void assertPassed(String sentence) {
    ValidationOutcome outcome =
        validator.validate(new ProviderOutput.Sentences(List.of(sentence), null), input);
    assertInstanceOf(ValidationOutcome.Passed.class, outcome, outcome.toString());
  }

  private void assertRejected(String sentence, String reason) {
    assertEquals(reason, rejectedReason(sentence));
  }

  private static void assertRejected(ValidationOutcome outcome, String reason) {
    assertEquals(reason, assertInstanceOf(ValidationOutcome.Rejected.class, outcome).reason());
  }

  private String rejectedReason(String sentence) {
    ValidationOutcome outcome =
        validator.validate(new ProviderOutput.Sentences(List.of(sentence), null), input);
    return assertInstanceOf(ValidationOutcome.Rejected.class, outcome, outcome.toString()).reason();
  }
}
