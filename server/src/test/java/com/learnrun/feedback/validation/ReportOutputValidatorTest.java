package com.learnrun.feedback.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.run.ImprovementKind;
import com.learnrun.run.RecommendationKind;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.RunKind;
import com.learnrun.support.TestObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.lang.Nullable;

/**
 * T016: 세 칸 러닝 리포트 검사 표본(018 research R2, quickstart R2~R6). 처음 실패한 검사의 사유만 남기고, 한 칸만 걸려도 세 칸 모두
 * 버린다.
 */
class ReportOutputValidatorTest {
  private static final Set<String> KEYS = Set.of("good", "shortfall", "next");
  private static final String GOOD = "끝까지 완주했어요.";
  private static final String SHORTFALL = "중간에 페이스가 조금 흔들렸어요.";
  private static final String NEXT = "다음에도 같은 페이스를 지켜 봐요.";

  private final ReportOutputValidator validator =
      ReportOutputValidator.standard(
          TestObjectMapper.instance,
          new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH));

  @Test
  void 정상_세_칸은_정규화한_칸과_nextAction을_돌려준다() {
    ValidationOutcome outcome =
        validate(sections("  " + GOOD, SHORTFALL + " ", NEXT, "MAINTENANCE"), base().build());

    ValidationOutcome.SectionsPassed passed =
        assertInstanceOf(ValidationOutcome.SectionsPassed.class, outcome, outcome.toString());
    assertEquals(GOOD, passed.good());
    assertEquals(SHORTFALL, passed.shortfall());
    assertEquals(NEXT, passed.next());
    assertEquals("MAINTENANCE", passed.nextAction());
    assertEquals(
        List.of(
            "shape",
            "length",
            "language",
            "coach",
            "painCause",
            "number",
            "action",
            "shortfall",
            "goodFact",
            "placement"),
        passed.passedSteps());
  }

  @Test
  void 키가_둘이거나_다른_키가_있으면_FORMAT이다() {
    FeedbackInput input = base().build();

    assertRejected(
        validate(
            new ProviderOutput.Sections(GOOD, null, NEXT, "MAINTENANCE", Set.of("good", "next")),
            input),
        "FORMAT");
    assertRejected(
        validate(
            new ProviderOutput.Sections(
                GOOD, SHORTFALL, NEXT, null, Set.of("good", "shortfall", "next", "tip")),
            input),
        "FORMAT");
    assertRejected(
        validate(
            new ProviderOutput.Sections(
                GOOD, null, NEXT, null, Set.of("good", "improvement", "next")),
            input),
        "FORMAT");
    // 문장형 응답이 오거나 응답을 읽지 못한 경우
    assertRejected(validate(new ProviderOutput.Sentences(List.of(GOOD), null), input), "FORMAT");
    assertRejected(validator.validate(ResponseFormat.JSON_SECTIONS, "{}", null, input), "FORMAT");
    assertRejected(validate(sections(GOOD, SHORTFALL, NEXT, "SPRINT"), input), "FORMAT");
  }

  @Test
  void 빈_응답은_EMPTY이고_빈_칸은_EMPTY_SECTION이다() {
    FeedbackInput input = base().build();

    assertRejected(validator.validate(ResponseFormat.JSON_SECTIONS, " ", null, input), "EMPTY");
    assertRejected(validate(sections(GOOD, "", NEXT, null), input), "EMPTY_SECTION");
    assertRejected(validate(sections(GOOD, SHORTFALL, "   ", null), input), "EMPTY_SECTION");
  }

  @Test
  void 한_칸에_두_문장이면_MULTI_SENTENCE이고_소수점은_한_문장이다() {
    FeedbackInput input = base().distanceMeters(12_400).goalDistanceMeters(12_000.0).build();

    assertRejected(
        validate(sections("끝까지 완주했어요. 체크인도 마쳤어요.", SHORTFALL, NEXT, null), input),
        "MULTI_SENTENCE");
    assertRejected(
        validate(sections(GOOD, SHORTFALL, "다음에도 지켜 봐요!\n천천히 가요.", null), input), "MULTI_SENTENCE");
    assertPassed(validate(sections("오늘 12.4km를 끝까지 완주했어요.", SHORTFALL, NEXT, null), input));
    assertPassed(validate(sections("끝까지 완주했어요!", SHORTFALL, NEXT, null), input));
  }

  @Test
  void 칸당_90자는_통과하고_91자는_TOO_LONG이다() {
    String ninety = "오늘".repeat(44) + "요.";
    assertEquals(90, ninety.codePointCount(0, ninety.length()));
    FeedbackInput input = base().build();

    assertPassed(validate(sections(ninety, SHORTFALL, NEXT, null), input));
    assertRejected(validate(sections("오" + ninety, SHORTFALL, NEXT, null), input), "TOO_LONG");
  }

  @Test
  void 고칠_점_VARIATION_추천_MAINTENANCE에_next_기록_도전은_ACTION_MISMATCH다() {
    FeedbackInput input = base().build();

    assertRejected(
        validate(sections(GOOD, SHORTFALL, "다음엔 기록 도전해 봐요.", null), input), "ACTION_MISMATCH");
    assertRejected(
        validate(sections(GOOD, SHORTFALL, NEXT, "CHALLENGE"), input), "ACTION_MISMATCH");
  }

  @Test
  void 행동_일치는_next_칸만_본다() {
    // "아쉬운 점"에서 도전을 말해도 next가 맞으면 행동 일치 검사는 통과한다.
    assertPassed(
        validate(sections(GOOD, "기록 도전을 하기엔 후반 페이스가 흔들렸어요.", NEXT, "MAINTENANCE"), base().build()));
  }

  @Test
  void 고칠_점_NONE이면_중립_아쉬운_점이_통과한다() {
    FeedbackInput input = base().improvement(ImprovementKind.NONE).build();

    assertPassed(validate(sections(GOOD, "이번엔 크게 아쉬운 점이 없었어요.", NEXT, "MAINTENANCE"), input));
  }

  @Test
  void 목표를_못_채운_실패_러닝은_고칠_점_NONE이어도_중립_아쉬운_점이_탈락한다() {
    // T122: 30분 도전을 24분에 멈춘 실패. 009 고칠 점은 페이스 계열만 있어 NONE이다.
    FeedbackInput failed =
        base().improvement(ImprovementKind.NONE).passed(false).movingMs(1_440_000L).build();
    String good = "목표 페이스 범위 안에서 달렸어요.";

    assertRejected(
        validate(sections(good, "이번엔 크게 아쉬운 점이 없었어요.", NEXT, "MAINTENANCE"), failed),
        "SHORTFALL_MISMATCH");
    assertRejected(
        validate(sections(good, "아쉬운 부분은 없었던 것 같아요!", NEXT, "MAINTENANCE"), failed),
        "SHORTFALL_MISMATCH");
    // 고칠 점이 비어 있어도(null) 같다.
    FeedbackInput noKind = base().improvement(null).passed(false).movingMs(1_440_000L).build();
    assertRejected(
        validate(sections(good, "이번엔 크게 아쉬운 점이 없었어요.", NEXT, "MAINTENANCE"), noKind),
        "SHORTFALL_MISMATCH");
    // 목표를 못 채운 사실은 통과한다.
    assertPassed(validate(sections(good, "목표 30분 중 24분에서 멈췄어요.", NEXT, "MAINTENANCE"), failed));
    // 판정이 없는 러닝은 전처럼 중립 문장을 받는다.
    FeedbackInput unjudged = base().improvement(ImprovementKind.NONE).passed(null).build();
    assertPassed(validate(sections(good, "이번엔 크게 아쉬운 점이 없었어요.", NEXT, "MAINTENANCE"), unjudged));
  }

  @Test
  void 고칠_점_VARIATION에_고르게_유지는_SHORTFALL_MISMATCH다() {
    FeedbackInput input = base().build();

    assertRejected(
        validate(sections(GOOD, "페이스를 끝까지 고르게 유지했어요.", NEXT, null), input), "SHORTFALL_MISMATCH");
    // 고칠 점이 있는데 아쉬운 점이 없었다고 말해도 반대 사실이다.
    assertRejected(
        validate(sections(GOOD, "이번엔 크게 아쉬운 점이 없었어요.", NEXT, null), input), "SHORTFALL_MISMATCH");
  }

  @Test
  void 중립_표현_뒤에_말이_이어지면_중립_문장이_아니다() {
    FeedbackInput input = base().build();

    assertPassed(validate(sections(GOOD, "초반엔 아쉬움이 없었지만 후반에 페이스가 흔들렸어요.", NEXT, null), input));
    assertRejected(
        validate(sections(GOOD, "이번엔 아쉬움이 없었네요.", NEXT, null), input), "SHORTFALL_MISMATCH");
    assertRejected(
        validate(sections(GOOD, "아쉬운 부분은 없었던 것 같아요!", NEXT, null), input), "SHORTFALL_MISMATCH");
  }

  @Test
  void 반대_표현_뒤에_부정이나_대조가_오면_반대_사실이_아니다() {
    FeedbackInput variation = base().build();
    FeedbackInput fatigue = base().improvement(ImprovementKind.FATIGUE).build();

    assertPassed(validate(sections(GOOD, "페이스를 고르게 유지하지 못했어요.", NEXT, null), variation));
    assertPassed(validate(sections(GOOD, "페이스를 고르게 유지하는 게 어려웠어요.", NEXT, null), variation));
    assertPassed(validate(sections(GOOD, "초반엔 힘들지 않았지만 후반에 지쳤어요.", NEXT, null), fatigue));
    // 진짜 반대 사실은 그대로 걸린다.
    assertRejected(
        validate(sections(GOOD, "페이스가 흔들리지 않았어요.", NEXT, null), variation), "SHORTFALL_MISMATCH");
    assertRejected(
        validate(sections(GOOD, "페이스를 고르게 유지했어요.", NEXT, null), variation), "SHORTFALL_MISMATCH");
    assertRejected(
        validate(sections(GOOD, "끝까지 지치지 않았어요.", NEXT, null), fatigue), "SHORTFALL_MISMATCH");
    assertRejected(
        validate(sections(GOOD, "후반에도 힘들지 않았어요.", NEXT, null), fatigue), "SHORTFALL_MISMATCH");
  }

  @Test
  void 실패_run에_통과했어요는_FACT_MISMATCH다() {
    FeedbackInput input = base().passed(false).build();

    assertRejected(
        validate(sections("오늘 목표를 통과했어요.", SHORTFALL, NEXT, null), input), "FACT_MISMATCH");
    // 실패했어도 목표 거리를 채웠으면 완주는 사실이다.
    assertPassed(validate(sections(GOOD, SHORTFALL, NEXT, null), input));
  }

  @Test
  void 목표를_못_채운_run에_완주는_FACT_MISMATCH다() {
    FeedbackInput input = base().passed(false).distanceMeters(3_200).build();

    assertRejected(validate(sections(GOOD, SHORTFALL, NEXT, null), input), "FACT_MISMATCH");
  }

  @Test
  void 체크인이_없는데_체크인을_마쳤어요는_FACT_MISMATCH다() {
    FeedbackInput withCheckIn = base().build();
    FeedbackInput withoutCheckIn = base().checkIn(null).build();
    String good = "달리기 전에 체크인을 마쳤어요.";

    assertPassed(validate(sections(good, SHORTFALL, NEXT, null), withCheckIn));
    assertRejected(
        validate(sections(good, SHORTFALL, NEXT, null), withoutCheckIn), "FACT_MISMATCH");
  }

  @Test
  void 입력에_없는_7km는_NUMBER_MISMATCH다() {
    assertRejected(
        validate(sections("오늘 7km를 끝까지 완주했어요.", SHORTFALL, NEXT, null), base().build()),
        "NUMBER_MISMATCH");
  }

  @Test
  void 한_칸만_걸려도_세_칸_모두_버린다() {
    FeedbackInput input = base().build();

    // good·next는 정상이고 shortfall만 영어다.
    ValidationOutcome outcome = validate(sections(GOOD, "Pace was uneven.", NEXT, null), input);

    ValidationOutcome.Rejected rejected =
        assertInstanceOf(ValidationOutcome.Rejected.class, outcome, outcome.toString());
    assertEquals("NOT_KOREAN", rejected.reason());
  }

  @Test
  void 문장형_형식은_010_검사를_그대로_쓴다() {
    FeedbackInput input = base().build();

    assertInstanceOf(
        ValidationOutcome.Passed.class,
        validator.validate(
            ResponseFormat.JSON_SENTENCES,
            "{}",
            new ProviderOutput.Sentences(List.of("오늘도 끝까지 잘 달렸어요."), null),
            input));
    // 60자 상한은 그대로다.
    String sixtyOne = "오" + "오늘".repeat(29) + "요.";
    assertRejected(
        validator.validate(
            ResponseFormat.JSON_SENTENCES,
            "{}",
            new ProviderOutput.Sentences(List.of(sixtyOne), null),
            input),
        "TOO_LONG");
    // 세 칸 응답을 문장형으로 받으면 FORMAT이다.
    assertRejected(
        validator.validate(
            ResponseFormat.JSON_SENTENCES, "{}", sections(GOOD, SHORTFALL, NEXT, null), input),
        "FORMAT");
  }

  private ValidationOutcome validate(ProviderOutput output, FeedbackInput input) {
    return validator.validate(ResponseFormat.JSON_SECTIONS, "{}", output, input);
  }

  private static ProviderOutput.Sections sections(
      String good, String shortfall, String next, @Nullable String nextAction) {
    return new ProviderOutput.Sections(good, shortfall, next, nextAction, KEYS);
  }

  private static void assertPassed(ValidationOutcome outcome) {
    assertInstanceOf(ValidationOutcome.SectionsPassed.class, outcome, outcome.toString());
  }

  private static void assertRejected(ValidationOutcome outcome, String reason) {
    assertEquals(
        reason,
        assertInstanceOf(ValidationOutcome.Rejected.class, outcome, outcome.toString()).reason());
  }

  /** 5km 기록 유지 통과(범위 안 82%, 체크인 있음), 고칠 점 VARIATION, 추천 MAINTENANCE. */
  @Test
  void 반올림한_초와_소수_한_자리_비율은_입력과_같은_숫자로_본다() {
    // 018 T030 실측: 187.745초를 "3분 8초"로, 0.6468을 "64.7%"로 쓴 정상 응답이 숫자 검사에서 떨어졌다.
    FeedbackInput input = base().movingMs(187_745L).inRangeTimeRatio(0.6468).build();

    assertPassed(validate(sections("달리기를 3분 8초 이어갔어요.", SHORTFALL, NEXT, null), input));
    assertPassed(validate(sections("달리기를 3분 7초 이어갔어요.", SHORTFALL, NEXT, null), input));
    assertPassed(validate(sections("목표 페이스 범위에서 달린 시간이 64.7%였어요.", SHORTFALL, NEXT, null), input));
    assertPassed(validate(sections("목표 페이스 범위에서 65%를 달렸어요.", SHORTFALL, NEXT, null), input));
    assertRejected(
        validate(sections("달리기를 3분 9초 이어갔어요.", SHORTFALL, NEXT, null), input), "NUMBER_MISMATCH");
    assertRejected(
        validate(sections("목표 페이스 범위에서 달린 시간이 64.9%였어요.", SHORTFALL, NEXT, null), input),
        "NUMBER_MISMATCH");
  }

  private static Builder base() {
    return new Builder();
  }

  private static final class Builder {
    private RunKind runKind = RunKind.MAINTENANCE;
    @Nullable private Double goalDistanceMeters = 5000.0;
    private double distanceMeters = 5000.0;
    @Nullable private Double inRangeTimeRatio = 0.82;
    @Nullable private Boolean passed = true;
    private long movingMs = 1_790_000L;

    @Nullable
    private FeedbackInput.CheckIn checkIn = new FeedbackInput.CheckIn(false, List.of(), 2);

    private ImprovementKind improvement = ImprovementKind.VARIATION;

    Builder runKind(RunKind value) {
      runKind = value;
      return this;
    }

    Builder goalDistanceMeters(@Nullable Double value) {
      goalDistanceMeters = value;
      return this;
    }

    Builder distanceMeters(double value) {
      distanceMeters = value;
      return this;
    }

    Builder inRangeTimeRatio(@Nullable Double value) {
      inRangeTimeRatio = value;
      return this;
    }

    Builder movingMs(long value) {
      movingMs = value;
      return this;
    }

    Builder passed(@Nullable Boolean value) {
      passed = value;
      return this;
    }

    Builder checkIn(@Nullable FeedbackInput.CheckIn value) {
      checkIn = value;
      return this;
    }

    Builder improvement(ImprovementKind value) {
      improvement = value;
      return this;
    }

    FeedbackInput build() {
      return new FeedbackInput(
          runKind,
          3,
          12,
          Axis.RECORD,
          null,
          goalDistanceMeters,
          1_800_000L,
          360.0,
          420.0,
          List.of(),
          null,
          null,
          null,
          distanceMeters,
          movingMs,
          inRangeTimeRatio,
          passed,
          null,
          checkIn,
          List.of(),
          null,
          null,
          improvement,
          improvement == ImprovementKind.NONE ? Map.of() : Map.of("cv", 0.04),
          RecommendationKind.MAINTENANCE,
          List.of(),
          95,
          FeedbackInput.Experience.CURRENT);
    }
  }
}
