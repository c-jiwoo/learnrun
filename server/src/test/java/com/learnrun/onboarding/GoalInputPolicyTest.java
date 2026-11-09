package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.rule.WorldRecordLimit;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * T036: 앱 GoalInputValidator와 같은 표(shared/onboarding/goal-input-cases.json)로 서버 GoalInputPolicy를
 * 확인한다(SC-004). 표의 입력은 목표 화면 값이라 프로필 필드(axis·targetDistanceMeters·goal)로 바꿔 넣는다.
 */
class GoalInputPolicyTest {
  private static final Path CASES = Path.of("..", "shared", "onboarding", "goal-input-cases.json");

  private final GoalInputPolicy policy = new GoalInputPolicy();

  @ParameterizedTest
  @MethodSource("cases")
  void sameViolationsAsClient(JsonNode testCase) {
    Axis axis = Axis.valueOf(testCase.get("axis").asText());
    JsonNode input = testCase.get("input");
    Double distance = doubleOrNull(input, "distanceMeters");
    Long durationMs = longOrNull(input, "durationMs");
    Long targetTimeMs = longOrNull(input, "targetTimeMs");
    Double targetWeightKg = doubleOrNull(input, "targetWeightKg");
    Integer periodWeeks = input.hasNonNull("periodWeeks") ? input.get("periodWeeks").asInt() : null;
    Goal goal =
        switch (axis) {
          case DURATION ->
              durationMs == null && distance == null
                  ? null
                  : new Goal(axis, durationMs, distance, null, null, null);
          case DISTANCE ->
              distance == null && targetTimeMs == null
                  ? null
                  : new Goal(axis, null, distance, targetTimeMs, null, null);
          case RECORD ->
              distance == null && targetTimeMs == null
                  ? null
                  : new Goal(axis, null, distance, targetTimeMs, null, null);
          case WEIGHT ->
              targetWeightKg == null && periodWeeks == null
                  ? null
                  : new Goal(axis, null, null, null, targetWeightKg, periodWeeks);
        };
    Double targetDistanceMeters = axis == Axis.RECORD ? distance : null;

    List<GoalViolation> expected = new ArrayList<>();
    testCase
        .get("expected")
        .forEach(
            it ->
                expected.add(new GoalViolation(it.get("code").asText(), it.get("field").asText())));

    Double currentWeightKg = doubleOrNull(testCase, "currentWeightKg");
    assertEquals(expected, policy.validate(axis, targetDistanceMeters, goal, currentWeightKg));
  }

  // T183: 앱이 DURATION·DISTANCE만 저장해도(2026-11-09) 서버가 최종 목표를 받는지 본다. 공용 표는 앱 픽스처와 같아야 해서
  // 건드리지 않고, 앱이 따로 보지 않는 서버 경계만 여기서 본다.

  @ParameterizedTest(name = "{0}분 고정")
  @CsvSource({"10", "30", "60", "120"})
  @DisplayName("DURATION 목표 거리는 세계 기록 거리보다 0.1km 짧으면 받고, 그 거리 이상이면 거절한다")
  void durationTargetDistanceWorldRecordBoundary(long minutes) {
    long durationMs = minutes * 60_000L;
    double max = WorldRecordLimit.maxDistanceMeters(durationMs);
    double below = Math.floor(max / 100.0) * 100.0;
    double above = Math.ceil(max / 100.0) * 100.0;
    assertTrue(below < max && above > max, "경계가 0.1km 배수에 걸리면 표본을 바꿔야 한다: " + max);

    assertEquals(List.of(), durationGoal(durationMs, below));
    assertEquals(
        List.of(new GoalViolation(GoalInputPolicy.TARGET_TIME_OUT_OF_RANGE, "goal.distanceMeters")),
        durationGoal(durationMs, above));
  }

  @Test
  @DisplayName("DURATION 목표 거리는 0.1km 단위 값을 그대로 받는다")
  void durationTargetDistanceAcceptsTenthKilometer() {
    assertEquals(List.of(), durationGoal(1_800_000L, 6_300.0));
    assertEquals(List.of(), durationGoal(3_600_000L, 12_700.0));
  }

  @ParameterizedTest(name = "5km {0}ms")
  @CsvSource({
    "1500000", // 25:00, 분 단위
    "1530000", // 25:30, 예전 설정에서 초까지 저장한 값
    "1530500", // 초 아래 단위도 서버는 거절하지 않는다
    "755361", // 세계 기록 바로 느린 값
    "4500000" // 1km당 15분
  })
  @DisplayName("DISTANCE 목표 기록은 분 단위가 아니어도 세계 기록~1km당 15분 안이면 받는다")
  void distanceTargetTimeAcceptsLegacySeconds(long targetTimeMs) {
    assertEquals(List.of(), distanceGoal(5_000.0, targetTimeMs));
  }

  @ParameterizedTest(name = "5km {0}ms")
  @CsvSource({"755360", "4500001"})
  @DisplayName("DISTANCE 목표 기록은 세계 기록 이하나 1km당 15분 초과면 RECORD와 같은 코드로 거절한다")
  void distanceTargetTimeOutOfRange(long targetTimeMs) {
    List<GoalViolation> expected =
        List.of(new GoalViolation(GoalInputPolicy.TARGET_TIME_OUT_OF_RANGE, "goal.targetTimeMs"));
    assertEquals(expected, distanceGoal(5_000.0, targetTimeMs));
    assertEquals(
        expected,
        policy.validate(
            Axis.RECORD,
            5_000.0,
            new Goal(Axis.RECORD, null, 5_000.0, targetTimeMs, null, null),
            null));
  }

  @Test
  @DisplayName("예전 RECORD 저장 요청은 그대로 받는다")
  void legacyRecordStillAccepted() {
    assertEquals(
        List.of(),
        policy.validate(
            Axis.RECORD,
            5_000.0,
            new Goal(Axis.RECORD, null, 5_000.0, 1_530_000L, null, null),
            null));
    assertEquals(
        List.of(),
        policy.validate(
            Axis.RECORD, 10_000.0, new Goal(Axis.RECORD, null, 10_000.0, null, null, null), null));
  }

  private List<GoalViolation> durationGoal(long durationMs, double distanceMeters) {
    return policy.validate(
        Axis.DURATION,
        null,
        new Goal(Axis.DURATION, durationMs, distanceMeters, null, null, null),
        null);
  }

  private List<GoalViolation> distanceGoal(double distanceMeters, long targetTimeMs) {
    return policy.validate(
        Axis.DISTANCE,
        null,
        new Goal(Axis.DISTANCE, null, distanceMeters, targetTimeMs, null, null),
        null);
  }

  @SneakyThrows
  static Stream<Arguments> cases() {
    JsonNode root = new ObjectMapper().readTree(CASES.toFile());
    List<Arguments> list = new ArrayList<>();
    root.get("cases").forEach(it -> list.add(Arguments.of(Named.of(it.get("name").asText(), it))));
    return list.stream();
  }

  private static Double doubleOrNull(JsonNode node, String field) {
    return node.hasNonNull(field) ? node.get(field).asDouble() : null;
  }

  private static Long longOrNull(JsonNode node, String field) {
    return node.hasNonNull(field) ? node.get(field).asLong() : null;
  }
}
