package com.learnrun.feedback.weekly.validation;

import static com.learnrun.feedback.weekly.summary.WeeklyRunSamples.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.feedback.weekly.input.WeeklyReportInput;
import com.learnrun.feedback.weekly.input.WeeklyReportInputAssembler;
import com.learnrun.feedback.weekly.summary.ReviewPicker;
import com.learnrun.feedback.weekly.summary.WeeklyGuide;
import com.learnrun.feedback.weekly.summary.WeeklyRun;
import com.learnrun.feedback.weekly.summary.WeeklySummaryCalculator;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.RecommendationKind;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.stage.RunKind;
import com.learnrun.support.TestObjectMapper;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.lang.Nullable;

/**
 * T035: 주간 리포트 AI 글 검사 표본(research R9, US2-1·2·4·5·8). 표본 주는 3회 · 12.4km · 1시간 18분, 주간 목표 3/3, 지지난주
 * 2회이고 기본 배치는 기록 유지 / 기록 유지 / 기록 도전, 마지막 추천은 기록 유지다.
 */
class WeeklyOutputValidatorTest {
  private static final List<String> SUMMARY =
      List.of("지난주 3회 12.4km를 1시간 18분 동안 달렸어요.", "지지난주보다 1회 더 달렸어요.");
  private static final List<String> BEST = List.of("1번째 러닝은 목표 범위 안에서 90% 달렸어요.");
  private static final List<String> WORST = List.of("2번째 러닝은 후반에 발걸음이 느려졌어요.");
  private static final List<String> TRENDS = List.of("페이스가 대체로 고르게 유지됐어요.", "피로 신호가 한 번 있었어요.");
  private static final List<String> PLAN =
      List.of("이번 주도 기록 유지 러닝으로 가볍게 시작해요.", "세 번째 러닝에서 기록 도전을 해 봐요.");

  private final WeeklyOutputValidator validator =
      new WeeklyOutputValidator(
          TestObjectMapper.instance,
          new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH),
          new Binder(new MapConfigurationPropertySource(Map.of()))
              .bindOrCreate("learnrun.feedback.weekly", WeeklyReportProperties.class));

  @Test
  void 서버_값과_같은_숫자와_배치에_맞는_계획은_통과한다() {
    WeeklyValidationOutcome outcome = validate(weekly(SUMMARY, BEST, WORST, TRENDS, PLAN), input());

    WeeklyValidationOutcome.Passed passed =
        assertInstanceOf(WeeklyValidationOutcome.Passed.class, outcome);
    assertEquals(SUMMARY, passed.sections().summary());
    assertEquals(BEST, passed.sections().picks().best());
    assertEquals(WORST, passed.sections().picks().worst());
    assertEquals(PLAN, passed.sections().plan());
  }

  @Test
  void 짚어보기가_하나면_best만_쓰고_없으면_picks가_없어야_통과한다() {
    WeeklyValidationOutcome only = validate(weekly(SUMMARY, BEST, null, TRENDS, PLAN), onlyInput());
    WeeklyValidationOutcome none =
        validate(weekly(List.of("지난주 1회 달렸어요."), null, null, TRENDS, PLAN), noPicksInput());

    assertNull(
        assertInstanceOf(WeeklyValidationOutcome.Passed.class, only).sections().picks().worst());
    assertNull(assertInstanceOf(WeeklyValidationOutcome.Passed.class, none).sections().picks());
  }

  @Test
  void 섹션_구성이_짚어보기와_다르면_SECTION_MISMATCH다() {
    assertRejected("SECTION_MISMATCH", weekly(SUMMARY, BEST, null, TRENDS, PLAN), input());
    assertRejected("SECTION_MISMATCH", weekly(SUMMARY, BEST, WORST, TRENDS, PLAN), onlyInput());
    assertRejected(
        "SECTION_MISMATCH",
        weekly(List.of("지난주 1회 달렸어요."), BEST, null, TRENDS, PLAN),
        noPicksInput());
  }

  @Test
  void 섹션별_문장_수가_범위_밖이면_FORMAT이다() {
    assertRejected("FORMAT", weekly(SUMMARY, BEST, WORST, TRENDS.subList(0, 1), PLAN), input());
    List<String> fourPlans = new ArrayList<>(PLAN);
    fourPlans.addAll(PLAN);
    assertRejected("FORMAT", weekly(SUMMARY, BEST, WORST, TRENDS, fourPlans), input());
    List<String> threeSummaries = new ArrayList<>(SUMMARY);
    threeSummaries.add("꾸준히 달렸어요.");
    assertRejected("FORMAT", weekly(threeSummaries, BEST, WORST, TRENDS, PLAN), input());
  }

  @Test
  void 형식이_다르거나_비었으면_탈락이다() {
    assertEquals(
        "FORMAT",
        ((WeeklyValidationOutcome.Rejected)
                validator.validate(
                    "{}", new ProviderOutput.Sentences(List.of("문장이에요."), null), input()))
            .reason());
    assertEquals(
        "EMPTY",
        ((WeeklyValidationOutcome.Rejected) validator.validate("", null, input())).reason());
    assertRejected("EMPTY", weekly(List.of(" "), BEST, WORST, TRENDS, PLAN), input());
  }

  @Test
  void 문장은_90자까지_통과하고_91자는_TOO_LONG이다() {
    String ninety = sentence(90);
    String ninetyOne = sentence(91);

    assertInstanceOf(
        WeeklyValidationOutcome.Passed.class,
        validate(weekly(List.of(ninety), BEST, WORST, TRENDS, PLAN), input()));
    assertRejected("TOO_LONG", weekly(List.of(ninetyOne), BEST, WORST, TRENDS, PLAN), input());
  }

  @Test
  void 전체가_701자면_TOO_LONG_TOTAL이다() {
    // 89자 7문장 + 78자 1문장 = 701자
    List<String> two = List.of(sentence(89), sentence(89));
    WeeklyProviderOutputs output =
        weekly(
            two,
            List.of(sentence(89)),
            List.of(sentence(89)),
            two,
            List.of(sentence(89), sentence(78)));

    assertRejected("TOO_LONG_TOTAL", output, input());
  }

  @Test
  void 서버_값과_다른_숫자는_NUMBER_MISMATCH다() {
    assertRejected(
        "NUMBER_MISMATCH", weekly(List.of("지난주 13km를 달렸어요."), BEST, WORST, TRENDS, PLAN), input());
    assertRejected(
        "NUMBER_MISMATCH",
        weekly(List.of("지난주 1시간 35분 달렸어요."), BEST, WORST, TRENDS, PLAN),
        input());
  }

  @Test
  void 지지난주_기록이_없는데_비교하면_COMPARISON_WITHOUT_BASE다() {
    assertRejected(
        "COMPARISON_WITHOUT_BASE",
        weekly(List.of("지난주보다 많이 달렸어요."), BEST, WORST, TRENDS, PLAN),
        noPreviousInput());
  }

  @Test
  void 워치를_찬_run이_없는데_심박을_말하면_HEART_RATE_WITHOUT_WATCH다() {
    assertRejected(
        "HEART_RATE_WITHOUT_WATCH",
        weekly(SUMMARY, BEST, WORST, List.of("심박이 안정적이었어요.", "몸이 가벼웠어요."), PLAN),
        input());
  }

  @Test
  void 빈도보다_많은_횟수를_정하면_PLAN_MISMATCH다() {
    // 대상 run이 4회라 숫자 4는 입력에 있지만 이번 주 빈도는 3이다.
    assertRejected(
        "PLAN_MISMATCH",
        weekly(
            List.of("지난주 4회 달렸어요."), null, null, TRENDS, List.of("이번 주는 4번 달려 봐요.", "가볍게 시작해요.")),
        fourRunsInput());
    assertRejected(
        "PLAN_MISMATCH",
        weekly(SUMMARY, BEST, WORST, TRENDS, List.of("이번 주는 네 번 달려 봐요.", "가볍게 시작해요.")),
        input());
  }

  @Test
  void 배치에_없는_종류를_정하면_PLAN_MISMATCH다() {
    assertRejected(
        "PLAN_MISMATCH",
        weekly(SUMMARY, BEST, WORST, TRENDS, List.of("이번 주는 기록 도전으로 시작해요.", "가볍게 달려요.")),
        input(
            baseRuns(),
            List.of(run().day(-5).build(), run().day(-3).build()),
            List.of(RunKind.MAINTENANCE, RunKind.MAINTENANCE, RunKind.MAINTENANCE)));
  }

  @Test
  void 추천이_기록_유지인데_첫_러닝부터_기록_도전을_권하면_PLAN_MISMATCH다() {
    assertRejected(
        "PLAN_MISMATCH",
        weekly(SUMMARY, BEST, WORST, TRENDS, List.of("첫 러닝부터 기록 도전을 해 봐요.", "가볍게 달려요.")),
        input());
  }

  @Test
  void 통증_원인을_말하면_코치_규칙으로_탈락한다() {
    WeeklyValidationOutcome outcome =
        validate(
            weekly(SUMMARY, BEST, WORST, List.of("무릎 염증이 생긴 것 같아요.", "몸이 가벼웠어요."), PLAN), input());

    WeeklyValidationOutcome.Rejected rejected =
        assertInstanceOf(WeeklyValidationOutcome.Rejected.class, outcome);
    assertTrue(Set.of("COACH_RULE", "PAIN_CAUSE").contains(rejected.reason()), rejected.reason());
  }

  // ---- 표본

  private static WeeklyReportInput input() {
    return input(baseRuns(), List.of(run().day(-5).build(), run().day(-3).build()));
  }

  private static WeeklyReportInput noPreviousInput() {
    return input(baseRuns(), List.of());
  }

  private static WeeklyReportInput onlyInput() {
    return input(
        List.of(
            run().day(0).distance(6200).moving(2_340_000).ratio(0.9).build(),
            run()
                .day(2)
                .status(JudgementStatus.NOT_APPLICABLE)
                .distance(6200)
                .moving(2_340_000)
                .build()),
        List.of(run().day(-5).build(), run().day(-3).build()));
  }

  private static WeeklyReportInput noPicksInput() {
    return input(
        List.of(run().status(JudgementStatus.NOT_APPLICABLE).build()),
        List.of(run().day(-5).build(), run().day(-3).build()));
  }

  private static WeeklyReportInput fourRunsInput() {
    List<WeeklyRun> runs = new ArrayList<>();
    for (int day = 0; day < 4; day++) {
      runs.add(run().day(day).status(JudgementStatus.NOT_APPLICABLE).build());
    }
    return input(runs, List.of(run().day(-5).build(), run().day(-3).build()));
  }

  // 3회 · 12.4km · 1시간 18분. 1번째가 가장 좋았던 run(90%), 2번째가 아쉬웠던 run(실패, 피로 신호).
  private static List<WeeklyRun> baseRuns() {
    return List.of(
        run().day(0).distance(4100).moving(1_560_000).ratio(0.9).build(),
        run()
            .day(2)
            .status(JudgementStatus.FAILED)
            .distance(4200)
            .moving(1_560_000)
            .ratio(0.5)
            .fatigue()
            .build(),
        run().day(4).kind(RunKind.CHALLENGE).distance(4100).moving(1_560_000).ratio(0.8).build());
  }

  private static WeeklyReportInput input(List<WeeklyRun> runs, List<WeeklyRun> previous) {
    return input(
        runs, previous, List.of(RunKind.MAINTENANCE, RunKind.MAINTENANCE, RunKind.CHALLENGE));
  }

  private static WeeklyReportInput input(
      List<WeeklyRun> runs, List<WeeklyRun> previous, List<RunKind> slotKinds) {
    WeeklyReportInput.Plan plan =
        new WeeklyReportInput.Plan(7, false, 3, slotKinds, RecommendationKind.MAINTENANCE);
    return new WeeklyReportInputAssembler(new FeedbackInputAssembler())
        .assemble(
            runs,
            new WeeklySummaryCalculator().calculate(runs, new WeeklyGuide(3, 3), previous),
            new ReviewPicker().pick(runs),
            new WeeklyReportInputAssembler.Context(plan, "PAST", 14, Map.of()));
  }

  private WeeklyValidationOutcome validate(WeeklyProviderOutputs output, WeeklyReportInput input) {
    return validator.validate("{...}", output.value(), input);
  }

  private void assertRejected(
      String reason, WeeklyProviderOutputs output, WeeklyReportInput input) {
    WeeklyValidationOutcome outcome = validate(output, input);
    WeeklyValidationOutcome.Rejected rejected =
        assertInstanceOf(WeeklyValidationOutcome.Rejected.class, outcome, outcome.toString());
    assertEquals(reason, rejected.reason(), rejected.detail());
  }

  private static WeeklyProviderOutputs weekly(
      List<String> summary,
      @Nullable List<String> best,
      @Nullable List<String> worst,
      List<String> trends,
      List<String> plan) {
    return new WeeklyProviderOutputs(
        new ProviderOutput.Weekly(
            summary, best, worst, best != null || worst != null, trends, plan));
  }

  // 한글만으로 된 해요체 문장. 끝의 "요."를 포함해 length자다.
  private static String sentence(int length) {
    return String.join("", Collections.nCopies(length - 2, "가")) + "요.";
  }

  private record WeeklyProviderOutputs(ProviderOutput.Weekly value) {}
}
