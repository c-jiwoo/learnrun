package com.learnrun.feedback.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import com.learnrun.support.TestObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.lang.Nullable;

/**
 * T125: 첫 측정 배치 요약 검사(018 US8, FR-045, research R25). 1단계 목표 값이 없거나, 1이 아닌 단계를 말하거나, 칸이 앞 칸을 가리키는
 * 말로 시작하거나, 입력에 없는 숫자를 담으면 세 칸 모두 버린다. placement가 없는 측정 run은 이 검사를 하지 않는다.
 */
class PlacementCheckTest {
  private static final Set<String> KEYS = Set.of("good", "shortfall", "next");
  private static final String GOOD = "쉬지 않고 20분 동안 3km를 달렸어요.";
  private static final String SHORTFALL = "이 페이스면 30분에 4.4km쯤 갈 수 있어서, 조금 여유를 두고 3.97km부터 시작해요.";
  private static final String NEXT = "1단계는 1km당 7분 18초~7분 48초로 30분을 채워 봐요.";

  private final ReportOutputValidator validator =
      ReportOutputValidator.standard(
          TestObjectMapper.instance,
          new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH));

  // 003 예시: 3km/20분 측정, 시간 고정 30분 → 갈 수 있는 거리 4.42km, 1단계 30분 3.97km, 범위 7:18~7:48.
  private static FeedbackInput.Placement extend() {
    return new FeedbackInput.Placement(
        JourneyKind.EXTEND,
        Axis.DURATION,
        1_800_000L,
        null,
        1_200_000L,
        3_000.0,
        4_420.0,
        null,
        0.9,
        1_800_000L,
        3_970.0,
        null,
        438.4,
        468.4,
        null);
  }

  // 4km/26분 측정, 거리 고정 10km → 기록 68:23, 1단계 10km 75:59.
  private static FeedbackInput.Placement reduce() {
    return new FeedbackInput.Placement(
        JourneyKind.REDUCE,
        Axis.DISTANCE,
        null,
        10_000.0,
        1_560_000L,
        4_000.0,
        null,
        4_103_000L,
        0.9,
        null,
        10_000.0,
        4_559_000L,
        440.9,
        470.9,
        null);
  }

  // 15분 쉬지 않고 1.5km, 페이스가 걷기 기준보다 느려 시간 버티기 → 1단계 13분 30초.
  private static FeedbackInput.Placement hold() {
    return new FeedbackInput.Placement(
        JourneyKind.HOLD,
        Axis.DURATION,
        1_800_000L,
        null,
        900_000L,
        1_500.0,
        2_900.0,
        null,
        0.9,
        810_000L,
        null,
        null,
        585.0,
        615.0,
        510.0);
  }

  private static FeedbackInput input(@Nullable FeedbackInput.Placement placement) {
    long moving = placement == null ? 1_200_000L : placement.measuredSustainedMs();
    double distance = placement == null ? 3_000.0 : placement.measuredDistanceMeters();
    return new FeedbackInput(
        RunKind.ASSESSMENT,
        null,
        null,
        Axis.DURATION,
        null,
        null,
        null,
        null,
        null,
        List.of(),
        null,
        null,
        null,
        distance,
        moving,
        null,
        null,
        3,
        null,
        List.of(),
        null,
        null,
        null,
        Map.of(),
        null,
        List.of(),
        null,
        null,
        placement,
        FeedbackInput.Experience.NEW);
  }

  private ValidationOutcome validate(
      FeedbackInput input, String good, String shortfall, String next) {
    return validator.validate(
        ResponseFormat.JSON_SECTIONS,
        "{}",
        new ProviderOutput.Sections(good, shortfall, next, null, KEYS),
        input);
  }

  private static void assertPassed(ValidationOutcome outcome) {
    assertInstanceOf(ValidationOutcome.SectionsPassed.class, outcome, outcome.toString());
  }

  private static void assertRejected(ValidationOutcome outcome, String reason) {
    ValidationOutcome.Rejected rejected =
        assertInstanceOf(ValidationOutcome.Rejected.class, outcome, outcome.toString());
    assertEquals(reason, rejected.reason(), rejected.toString());
  }

  @Test
  void 늘리기_배치_요약은_측정_값_갈_수_있는_거리_1단계_거리로_통과한다() {
    assertPassed(validate(input(extend()), GOOD, SHORTFALL, NEXT));
    // 1단계 거리를 "1단계는" 칸에만 써도 된다.
    assertPassed(
        validate(
            input(extend()),
            GOOD,
            "이 페이스면 30분에 4.4km쯤 갈 수 있어요.",
            "1단계는 30분 동안 3.97km를 1km당 7분 18초~7분 48초로 달려 봐요."));
  }

  @Test
  void 줄이기와_버티기는_1단계_기록이나_시간을_말해야_한다() {
    assertPassed(
        validate(
            input(reduce()),
            "쉬지 않고 26분 동안 4km를 달렸어요.",
            "이 페이스면 10km를 68분쯤에 달릴 수 있어서, 조금 여유를 두고 75분 59초부터 시작해요.",
            "1단계는 1km당 7분 21초~7분 51초로 10km를 75분 59초 안에 달려 봐요."));
    assertRejected(
        validate(
            input(reduce()),
            "쉬지 않고 26분 동안 4km를 달렸어요.",
            "이 페이스면 10km를 68분쯤에 달릴 수 있어요.",
            "1단계는 10km를 끝까지 달려 봐요."),
        PlacementCheck.PLACEMENT_MISMATCH);
    assertPassed(
        validate(
            input(hold()),
            "쉬지 않고 15분 동안 1.5km를 달렸어요.",
            "아직은 1km당 8분 30초보다 느려서, 쉬지 않고 이어 달리는 시간부터 늘려요.",
            "1단계는 쉬지 않고 13분 30초를 이어 달려 봐요."));
  }

  @Test
  void 단계_목표_값이_없으면_탈락한다() {
    assertRejected(
        validate(input(extend()), GOOD, "조금 여유를 두고 시작해요.", "1단계는 30분을 채워 봐요."),
        PlacementCheck.PLACEMENT_MISMATCH);
  }

  @Test
  void 앞_칸을_가리키는_말로_시작하면_탈락한다() {
    assertRejected(
        validate(input(extend()), GOOD, "그 기록이면 30분에 4.4km쯤 갈 수 있어서 3.97km부터 시작해요.", NEXT),
        PlacementCheck.PLACEMENT_MISMATCH);
    assertRejected(
        validate(input(extend()), GOOD, SHORTFALL, "그래서 1단계는 30분 동안 3.97km예요."),
        PlacementCheck.PLACEMENT_MISMATCH);
  }

  @Test
  void 첫_단계가_아닌_단계를_말하면_탈락한다() {
    assertRejected(
        validate(input(extend()), GOOD, SHORTFALL, "2단계는 1km당 7분 18초~7분 48초로 30분을 채워 봐요."),
        PlacementCheck.PLACEMENT_MISMATCH);
  }

  @Test
  void 입력에_없는_거리는_숫자_검사에서_탈락한다() {
    assertRejected(
        validate(
            input(extend()), GOOD, "이 페이스면 30분에 5.2km쯤 갈 수 있어서, 조금 여유를 두고 3.97km부터 시작해요.", NEXT),
        "NUMBER_MISMATCH");
  }

  @Test
  void 늘리기_줄이기는_갈_수_있는_거리와_기록을_말해야_한다() {
    // Bug 513: 갈 수 있는 거리 자리에 1단계 거리를 쓰면 여유를 둔 이유가 사라진다.
    assertRejected(
        validate(
            input(extend()), GOOD, "이 페이스면 30분에 3.97km쯤 갈 수 있어서, 조금 여유를 두고 3.97km부터 시작해요.", NEXT),
        PlacementCheck.PLACEMENT_MISMATCH);
    assertRejected(
        validate(
            input(reduce()),
            "쉬지 않고 26분 동안 4km를 달렸어요.",
            "조금 여유를 두고 1단계 기록을 75분 59초로 정했어요.",
            "1단계는 1km당 7분 21초~7분 51초로 10km를 75분 59초 안에 달려 봐요."),
        PlacementCheck.PLACEMENT_MISMATCH);
    // 버티기는 갈 수 있는 값이 없어 이 검사를 하지 않는다.
    assertTrue(PlacementCheck.reachableTokens(hold()).isEmpty());
  }

  @Test
  void 갈_수_있는_거리와_기록은_어림한_모양도_통과한다() {
    // 늘리기 4,420m → 4.4km·4.42km·4420m.
    assertTrue(
        PlacementCheck.reachableTokens(extend()).containsAll(Set.of("4.4km", "4.42km", "4420m")));
    // 줄이기 4,103,000ms(68분 23초) → 분 초와 내림·반올림 분.
    assertTrue(PlacementCheck.reachableTokens(reduce()).containsAll(Set.of("68분23초", "68분")));
    assertPassed(
        validate(
            input(extend()), GOOD, "이 페이스면 30분에 4.42km쯤 갈 수 있어서, 조금 여유를 두고 3.97km부터 시작해요.", NEXT));
    assertPassed(
        validate(
            input(reduce()),
            "쉬지 않고 26분 동안 4km를 달렸어요.",
            "이 페이스면 10km를 68분 23초쯤에 달릴 수 있어서, 조금 여유를 두고 75분 59초부터 시작해요.",
            "1단계는 1km당 7분 21초~7분 51초로 10km를 75분 59초 안에 달려 봐요."));
  }

  @Test
  void 목표_값은_숫자_경계로_찾는다() {
    assertTrue(PlacementCheck.mentions("3.97km부터시작해요", "3.97km"));
    assertTrue(PlacementCheck.mentions("1단계는4분을채워봐요", "4분"));
    assertFalse(PlacementCheck.mentions("14km를달려봐요", "4km"));
    assertFalse(PlacementCheck.mentions("0.4km를달려봐요", "4km"));
    assertFalse(PlacementCheck.mentions("24분을달려봐요", "4분"));
    assertFalse(PlacementCheck.mentions("4분30초를달려봐요", "4분"));
    assertFalse(PlacementCheck.mentions("13.97km를채워봐요", "3.97km"));
  }

  @Test
  void placement가_없는_측정_run은_배치_검사를_하지_않는다() {
    assertPassed(
        validate(
            input(null), "쉬지 않고 20분 동안 3km를 달렸어요.", "이번엔 크게 아쉬운 점이 없었어요.", "다음에도 편한 페이스로 달려 봐요."));
  }
}
