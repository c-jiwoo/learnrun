package com.learnrun.feedback.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.run.Improvement;
import com.learnrun.run.ImprovementKind;
import com.learnrun.run.Recommendation;
import com.learnrun.run.RecommendationKind;
import com.learnrun.run.Report;
import com.learnrun.run.RunSamples;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.stage.RunKind;
import com.learnrun.support.TestObjectMapper;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;

/** T020: 형식·개수·숫자 일치·행동 일치 검사(research R6). 처음 실패한 검사의 사유만 남긴다. */
class FactAndActionValidatorTest {
  private static final FeedbackInputAssembler.Extras EXTRAS =
      new FeedbackInputAssembler.Extras(12, "CURRENT");

  private final FeedbackOutputValidator validator =
      FeedbackOutputValidator.standard(
          TestObjectMapper.instance,
          new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH));
  private final FeedbackInputAssembler assembler = new FeedbackInputAssembler();

  @Test
  void 입력에_있는_숫자와_어긋나지_않는_행동은_통과한다() {
    FeedbackInput input = maintenance(ImprovementKind.VARIATION);

    ValidationOutcome outcome =
        validator.validate(
            output("오늘 목표 페이스 안에서 82% 달렸어요.", "5km를 고르게 이어 갔어요.", "MAINTENANCE"), input);

    ValidationOutcome.Passed passed = assertInstanceOf(ValidationOutcome.Passed.class, outcome);
    assertEquals(2, passed.sentences().size());
    assertEquals("MAINTENANCE", passed.nextAction());
  }

  @Test
  void 입력에_없는_숫자는_NUMBER_MISMATCH다() {
    assertRejected(
        validator.validate(output("오늘 7km를 잘 달렸어요.", null), maintenance(ImprovementKind.VARIATION)),
        "NUMBER_MISMATCH");
  }

  @Test
  void 고칠_점_변동_추천_유지에_도전_권유는_ACTION_MISMATCH다() {
    assertRejected(
        validator.validate(
            output("다음엔 한 단계 올려 도전해 봐요.", null), maintenance(ImprovementKind.VARIATION)),
        "ACTION_MISMATCH");
  }

  @Test
  void nextAction_충돌표에_걸리면_ACTION_MISMATCH다() {
    String sentence = "오늘도 끝까지 잘 달렸어요.";
    // 추천 MAINTENANCE에 CHALLENGE
    assertRejected(
        validator.validate(output(sentence, "CHALLENGE"), maintenance(ImprovementKind.NONE)),
        "ACTION_MISMATCH");
    // 추천 CHALLENGE에 REST
    assertRejected(
        validator.validate(
            output(sentence, "REST"),
            withReport(
                RunSamples.report()
                    .withRecommendation(
                        new Recommendation(RecommendationKind.CHALLENGE, null, null, null, null)))),
        "ACTION_MISMATCH");
    // 측정(추천 없음)에 CHALLENGE
    assertRejected(
        validator.validate(
            output(sentence, "CHALLENGE"),
            assembler.assemble(
                RunSamples.start(RunKind.ASSESSMENT), RunSamples.tracking(), null, EXTRAS)),
        "ACTION_MISMATCH");
    // 고칠 점 SLOW에 SLOW_DOWN
    assertRejected(
        validator.validate(output(sentence, "SLOW_DOWN"), maintenance(ImprovementKind.SLOW)),
        "ACTION_MISMATCH");
  }

  @Test
  void nextAction이_null이면_문장_표현만_본다() {
    FeedbackInput input = maintenance(ImprovementKind.NONE);

    assertInstanceOf(
        ValidationOutcome.Passed.class, validator.validate(output("오늘도 끝까지 잘 달렸어요.", null), input));
    assertRejected(validator.validate(output("다음 단계에 도전해 봐요.", null), input), "ACTION_MISMATCH");
  }

  @Test
  void 형식이_다르거나_nextAction이_enum_밖이면_FORMAT이다() {
    FeedbackInput input = maintenance(ImprovementKind.NONE);

    assertRejected(validator.validate(null, input), "FORMAT");
    assertRejected(validator.validate(output("오늘 잘 달렸어요.", "SPRINT"), input), "FORMAT");
  }

  @Test
  void 빈_문장만_있으면_EMPTY이고_빈_문장을_뺀_세_문장이면_TOO_MANY다() {
    FeedbackInput input = maintenance(ImprovementKind.NONE);

    assertRejected(
        validator.validate(new ProviderOutput.Sentences(List.of(" ", ""), null), input), "EMPTY");
    assertRejected(
        validator.validate(
            new ProviderOutput.Sentences(
                List.of("오늘 잘 달렸어요.", "  ", "후반에도 버텼어요.", "다음에도 이렇게 가요."), null),
            input),
        "TOO_MANY");
    ValidationOutcome.Passed passed =
        assertInstanceOf(
            ValidationOutcome.Passed.class,
            validator.validate(
                new ProviderOutput.Sentences(List.of("오늘 잘 달렸어요.", "  ", "후반에도 버텼어요."), null),
                input));
    assertEquals(List.of("오늘 잘 달렸어요.", "후반에도 버텼어요."), passed.sentences());
    assertNull(passed.nextAction());
  }

  @Test
  void 페이스_분초_구간_서수_시간_숫자는_입력에서_나온_값이면_통과한다() {
    FeedbackInput input = maintenance(ImprovementKind.NONE);

    assertInstanceOf(
        ValidationOutcome.Passed.class,
        validator.validate(
            output("1km를 6:00 페이스로 시작했어요.", "30분 동안 2번째 구간까지 고르게 갔어요.", null), input));
    assertRejected(validator.validate(output("5:12 페이스로 달렸어요.", null), input), "NUMBER_MISMATCH");
  }

  private FeedbackInput maintenance(ImprovementKind kind) {
    return withReport(
        RunSamples.report()
            .withImprovement(new Improvement(kind, "improvement." + kind, Map.of("cv", 0.04))));
  }

  private FeedbackInput withReport(Report report) {
    return assembler.assemble(RunSamples.start(), RunSamples.tracking(), report, EXTRAS);
  }

  private static ProviderOutput output(String... sentencesThenNextAction) {
    List<String> values = Arrays.asList(sentencesThenNextAction);
    return new ProviderOutput.Sentences(
        values.subList(0, values.size() - 1), values.get(values.size() - 1));
  }

  private static void assertRejected(ValidationOutcome outcome, String reason) {
    assertEquals(reason, assertInstanceOf(ValidationOutcome.Rejected.class, outcome).reason());
  }
}
