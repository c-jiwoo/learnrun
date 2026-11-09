package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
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
