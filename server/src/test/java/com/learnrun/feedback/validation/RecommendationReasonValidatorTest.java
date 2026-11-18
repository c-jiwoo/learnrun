package com.learnrun.feedback.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.run.ImprovementKind;
import com.learnrun.run.LevelGuidanceKind;
import com.learnrun.run.RecommendationKind;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import com.learnrun.support.TestObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.lang.Nullable;

/** T100: 결과 화면 추천 이유 검사 표본(018 US7, research R19, quickstart R1~R3). 처음 실패한 사유만 남긴다. */
class RecommendationReasonValidatorTest {
  private final RecommendationReasonValidator validator =
      RecommendationReasonValidator.standard(
          TestObjectMapper.instance,
          new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH));

  @Test
  void 기록_도전_추천의_정상_이유는_통과한다() {
    FeedbackInput input = input(RecommendationKind.CHALLENGE, List.of(), 0.97);

    ValidationOutcome outcome = validator.validate("목표 페이스를 97% 지켰고 피로 신호가 없었어요.", true, input);

    ValidationOutcome.Passed passed =
        assertInstanceOf(ValidationOutcome.Passed.class, outcome, outcome.toString());
    assertEquals(List.of("목표 페이스를 97% 지켰고 피로 신호가 없었어요."), passed.sentences());
    assertEquals(
        List.of(
            "reason-shape",
            "reason-length",
            "reason-language",
            "reason-coach",
            "reason-painCause",
            "reason-number",
            "reason-action",
            "reason-basis"),
        passed.passedSteps());
  }

  @Test
  void 기록_유지_추천은_사유_목록에_있는_사유를_말하면_통과한다() {
    FeedbackInput input = input(RecommendationKind.MAINTENANCE, List.of("RPE_HIGH"), 0.96);

    assertPassed(validator.validate("체감 강도를 5로 골라 이번엔 한 번 더 같은 단계로 가요.", true, input));
  }

  @Test
  void 기준_비율_95는_입력에_없어도_허용한다() {
    FeedbackInput input = input(RecommendationKind.MAINTENANCE, List.of("BELOW_THRESHOLD"), 0.82);

    assertPassed(validator.validate("목표 페이스 범위 안 비율이 82%로 기준 95%보다 낮았어요.", true, input));
    assertRejected(
        validator.validate("목표 페이스 범위 안 비율이 82%로 기준 90%보다 낮았어요.", true, input),
        "REASON_NUMBER_MISMATCH");
  }

  @Test
  void 받아야_할_이유가_없거나_비면_REASON_EMPTY() {
    FeedbackInput input = input(RecommendationKind.CHALLENGE, List.of(), 0.97);

    assertRejected(validator.validate(null, true, input), "REASON_EMPTY");
    assertRejected(validator.validate("   ", true, input), "REASON_EMPTY");
  }

  @Test
  void 받지_않을_run에_이유가_오면_REASON_UNEXPECTED() {
    FeedbackInput input = input(null, List.of(), null);

    assertFalse(RecommendationReasonValidator.expects(input));
    assertRejected(validator.validate("피로 신호가 없었어요.", false, input), "REASON_UNEXPECTED");
  }

  @Test
  void 두_문장이나_91자는_탈락한다() {
    FeedbackInput input = input(RecommendationKind.CHALLENGE, List.of(), 0.97);

    assertRejected(
        validator.validate("목표 페이스를 97% 지켰어요. 피로 신호도 없었어요.", true, input), "REASON_MULTI_SENTENCE");
    assertRejected(validator.validate("가".repeat(90) + "요", true, input), "REASON_TOO_LONG");
  }

  @Test
  void 입력에_없는_숫자는_탈락한다() {
    FeedbackInput input = input(RecommendationKind.CHALLENGE, List.of(), 0.97);

    assertRejected(
        validator.validate("목표 페이스를 99% 지켰고 피로 신호가 없었어요.", true, input), "REASON_NUMBER_MISMATCH");
  }

  @Test
  void 기록_유지에_도전을_권하면_REASON_ACTION_MISMATCH() {
    FeedbackInput input = input(RecommendationKind.MAINTENANCE, List.of("RPE_HIGH"), 0.96);

    assertRejected(
        validator.validate("체감 강도는 높았지만 다음엔 도전해 봐요.", true, input), "REASON_ACTION_MISMATCH");
  }

  @Test
  void 기록_도전에_쉬어_가라고_하면_REASON_ACTION_MISMATCH() {
    FeedbackInput input = input(RecommendationKind.CHALLENGE, List.of(), 0.97);

    assertRejected(
        validator.validate("97%를 지켰지만 한 번 쉬어 가요.", true, input), "REASON_ACTION_MISMATCH");
  }

  @Test
  void 사유에_없는_피로_신호를_말하면_REASON_BASIS_MISMATCH() {
    FeedbackInput input = input(RecommendationKind.MAINTENANCE, List.of("RPE_HIGH"), 0.96);

    assertRejected(validator.validate("후반에 피로 신호가 있었어요.", true, input), "REASON_BASIS_MISMATCH");
  }

  @Test
  void 기록_유지인데_사유를_하나도_말하지_않으면_REASON_BASIS_MISMATCH() {
    FeedbackInput input = input(RecommendationKind.MAINTENANCE, List.of("FATIGUE_SIGNAL"), 0.96);

    assertRejected(validator.validate("오늘도 잘 달렸어요.", true, input), "REASON_BASIS_MISMATCH");
  }

  @Test
  void 부정으로_말한_억제_사유는_사유로_세지_않는다() {
    FeedbackInput maintenance = input(RecommendationKind.MAINTENANCE, List.of("RPE_HIGH"), 0.96);
    FeedbackInput challenge = input(RecommendationKind.CHALLENGE, List.of(), 0.97);

    assertPassed(validator.validate("피로 신호는 없었지만 체감 강도가 높았어요.", true, maintenance));
    assertRejected(
        validator.validate("97%를 지켰지만 피로 신호가 보였어요.", true, challenge), "REASON_BASIS_MISMATCH");
  }

  @Test
  void 나열한_사유를_끝에서_한_번에_부정하면_사유로_세지_않는다() {
    FeedbackInput challenge = input(RecommendationKind.CHALLENGE, List.of(), 1.0);

    // T115 실측에서 모델이 실제로 쓴 모양이다.
    assertPassed(
        validator.validate(
            "목표 페이스 범위 안에서 100% 달렸고 피로 신호와 높은 체감 강도, 높은 체크인 피로도가 없었어요.", true, challenge));
    assertRejected(
        validator.validate("피로 신호가 보였고 체감 강도는 높지 않았어요.", true, challenge), "REASON_BASIS_MISMATCH");
    assertRejected(
        validator.validate("피로 신호가 보였지만 페이스는 문제없었어요.", true, challenge), "REASON_BASIS_MISMATCH");
    // 다른 절의 부정이 앞 절의 억제 사유를 가리지 않는다.
    assertRejected(
        validator.validate("피로 신호가 보이고 페이스를 무리하지 않게 지켰어요.", true, challenge),
        "REASON_BASIS_MISMATCH");
    assertRejected(
        validator.validate("체감 강도가 높았으며 페이스는 흔들리지 않았어요.", true, challenge),
        "REASON_BASIS_MISMATCH");
  }

  @Test
  void 기록_유지가_말할_사유는_뒤쪽_부정에_가려지지_않는다() {
    FeedbackInput notChallenge =
        input(RecommendationKind.MAINTENANCE, List.of("NOT_CHALLENGE"), 0.9);
    FeedbackInput below = input(RecommendationKind.MAINTENANCE, List.of("BELOW_THRESHOLD"), 0.82);

    assertPassed(validator.validate("기록 유지 달리기라 부담 없이 달린 날이에요.", true, notChallenge));
    assertPassed(validator.validate("목표 페이스 범위 안 비율이 82%로 기준 95%에 미치지 않았어요.", true, below));
    assertRejected(
        validator.validate("기록 유지 달리기였고 피로 신호가 보였어요.", true, notChallenge),
        "REASON_BASIS_MISMATCH");
  }

  @Test
  void 사유를_알_수_없는_기록_유지는_말할_사유를_강제하지_않는다() {
    FeedbackInput input = input(RecommendationKind.MAINTENANCE, List.of(), 0.82);

    assertPassed(validator.validate("이번 단계를 한 번 더 같은 페이스로 다져 봐요.", true, input));
  }

  @Test
  void 기록_도전과_기록_유지만_이유를_받는다() {
    assertTrue(
        RecommendationReasonValidator.expects(input(RecommendationKind.CHALLENGE, List.of(), 0.9)));
    assertTrue(
        RecommendationReasonValidator.expects(
            input(RecommendationKind.MAINTENANCE, List.of(), 0.9)));
    assertFalse(
        RecommendationReasonValidator.expects(input(RecommendationKind.NONE, List.of(), 0.9)));
  }

  @Test
  void 사유가_NOT_CHALLENGE_하나뿐인_기록_유지는_v3에서_이유를_받지_않는다() {
    FeedbackInput only = input(RecommendationKind.MAINTENANCE, List.of("NOT_CHALLENGE"), 0.97);
    FeedbackInput mixed =
        input(RecommendationKind.MAINTENANCE, List.of("NOT_CHALLENGE", "RPE_HIGH"), 0.97);

    assertTrue(RecommendationReasonValidator.expects(only));
    assertFalse(RecommendationReasonValidator.expectsWithLevel(only));
    assertTrue(RecommendationReasonValidator.expectsWithLevel(mixed));
    assertTrue(
        RecommendationReasonValidator.expectsWithLevel(
            input(RecommendationKind.CHALLENGE, List.of(), 0.97)));
  }

  @Test
  void 결과_수준_안내는_더_높은_단계이고_근거가_있을_때만_v3에서_받는다() {
    assertTrue(RecommendationReasonValidator.expectsWithLevel(levelInput(extend())));
    assertFalse(RecommendationReasonValidator.expects(levelInput(extend())));
    assertFalse(
        RecommendationReasonValidator.expectsWithLevel(
            levelInput(
                FeedbackInput.LevelGuidance.withoutBasis(LevelGuidanceKind.TRY_AGAIN, null))));
    assertFalse(
        RecommendationReasonValidator.expectsWithLevel(
            levelInput(
                FeedbackInput.LevelGuidance.withoutBasis(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7))));
  }

  @Test
  void 결과_수준_안내_이유는_오늘_값과_안내_단계_목표를_소수_2자리_km로_말해도_통과한다() {
    FeedbackInput input = levelInput(extend());

    assertPassed(
        validator.validate(
            "오늘 30분 동안 4.32km를 달려 7단계 목표 4.30km를 넘었으니 다음엔 7단계까지 도전해 봐도 괜찮아요.", true, input));
    assertPassed(validator.validate("지금 3단계지만 오늘 4.32km로 7단계 목표 4.3km를 채웠어요.", true, input));
  }

  @Test
  void 결과_수준_안내_이유가_안내_단계를_말하지_않거나_다른_단계를_말하면_REASON_BASIS_MISMATCH() {
    FeedbackInput input = levelInput(extend());

    assertRejected(
        validator.validate("오늘 30분 동안 4.32km를 달려 목표 4.30km를 넘었어요.", true, input),
        "REASON_BASIS_MISMATCH");
    assertRejected(
        validator.validate("오늘 4.32km를 달려 2단계 목표를 넘었어요.", true, input), "REASON_BASIS_MISMATCH");
    assertRejected(
        validator.validate("오늘 기록이 좋아서 7단계까지 도전해 봐도 괜찮아요.", true, input), "REASON_BASIS_MISMATCH");
  }

  @Test
  void 결과_수준_안내_이유가_근거에_없는_숫자를_쓰면_REASON_NUMBER_MISMATCH() {
    assertRejected(
        validator.validate("오늘 4.35km를 달려 7단계 목표 4.30km를 넘었어요.", true, levelInput(extend())),
        "REASON_NUMBER_MISMATCH");
  }

  @Test
  void 결과_수준_안내_이유가_쉬어_가라고_하면_REASON_ACTION_MISMATCH() {
    assertRejected(
        validator.validate("7단계 목표를 넘었지만 이번엔 쉬어 가요.", true, levelInput(extend())),
        "REASON_ACTION_MISMATCH");
  }

  @Test
  void 줄이기_안내_이유는_목표_거리_기록과_단계_목표_기록을_분_초로_말한다() {
    FeedbackInput.LevelGuidance reduce =
        new FeedbackInput.LevelGuidance(
            LevelGuidanceKind.CAN_CLEAR_HIGHER,
            6,
            JourneyKind.REDUCE,
            1_745_000L,
            null,
            null,
            5_000.0,
            1_750_000L);

    assertPassed(
        validator.validate("오늘 5km를 29분 5초에 달려 6단계 목표 29분 10초보다 빨랐어요.", true, levelInput(reduce)));
  }

  private static FeedbackInput.LevelGuidance extend() {
    return new FeedbackInput.LevelGuidance(
        LevelGuidanceKind.CAN_CLEAR_HIGHER,
        7,
        JourneyKind.EXTEND,
        null,
        4_321.0,
        1_800_000L,
        4_300.0,
        null);
  }

  private static FeedbackInput levelInput(FeedbackInput.LevelGuidance level) {
    FeedbackInput base = input(RecommendationKind.MAINTENANCE, List.of("NOT_CHALLENGE"), 0.97);
    return new FeedbackInput(
        base.runKind(),
        base.stageNumber(),
        base.stageRunOrdinal(),
        base.axis(),
        base.goalDurationMs(),
        base.goalDistanceMeters(),
        base.goalTargetTimeMs(),
        base.targetPaceFastSecPerKm(),
        base.targetPaceSlowSecPerKm(),
        base.gapSplitPacesSecPerKm(),
        base.cadenceAvgSpm(),
        base.cadenceEarlySpm(),
        base.cadenceLateSpm(),
        base.distanceMeters(),
        base.movingMs(),
        base.inRangeTimeRatio(),
        base.passed(),
        base.perceivedExertion(),
        base.checkIn(),
        base.fatigueSignals(),
        base.heartRateDriftPercent(),
        base.overloadMs(),
        base.improvementKind(),
        base.improvementEvidence(),
        base.recommendationKind(),
        base.recommendationReasons(),
        base.challengeThresholdPercent(),
        level,
        base.experience());
  }

  private static void assertPassed(ValidationOutcome outcome) {
    assertInstanceOf(ValidationOutcome.Passed.class, outcome, outcome.toString());
  }

  private static void assertRejected(ValidationOutcome outcome, String reason) {
    ValidationOutcome.Rejected rejected =
        assertInstanceOf(ValidationOutcome.Rejected.class, outcome, outcome.toString());
    assertEquals(reason, rejected.reason(), rejected.detail());
  }

  private static FeedbackInput input(
      @Nullable RecommendationKind kind, List<String> reasons, @Nullable Double inRangeTimeRatio) {
    return new FeedbackInput(
        RunKind.MAINTENANCE,
        3,
        12,
        Axis.DURATION,
        1_200_000L,
        null,
        null,
        385.0,
        415.0,
        List.of(400.0, 398.0),
        172.0,
        174.0,
        169.0,
        3_100.0,
        1_200_000L,
        inRangeTimeRatio,
        true,
        5,
        new FeedbackInput.CheckIn(false, List.of(), 2),
        List.of(),
        null,
        null,
        ImprovementKind.NONE,
        Map.of(),
        kind,
        reasons,
        kind == null ? null : 95,
        FeedbackInput.Experience.CURRENT);
  }
}
