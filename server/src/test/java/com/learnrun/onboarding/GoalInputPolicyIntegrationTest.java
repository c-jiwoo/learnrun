package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.support.EmbeddedPostgresSpringTest;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.test.web.servlet.MvcResult;

/** T093: 공용 달리기 목표 표본으로 실제 PATCH의 범위 검사·422 세부 정보·저장 원자성을 확인한다. */
class GoalInputPolicyIntegrationTest extends EmbeddedPostgresSpringTest {
  private String accessToken;

  @BeforeEach
  void signUp() {
    accessToken = signedUp().get("accessToken").asText();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("runningGoalCases")
  void patchUsesSharedGoalInputCases(JsonNode testCase) {
    JsonNode before = profile();
    ObjectNode fields = objectMapper.createObjectNode();
    fields.put("axis", testCase.get("axis").asText());
    JsonNode input = testCase.get("input");
    if (testCase.get("axis").asText().equals("RECORD")) {
      fields.set("targetDistanceMeters", input.get("distanceMeters"));
    }
    if (input.isEmpty()) {
      fields.putNull("goal");
    } else {
      ObjectNode goal = input.deepCopy();
      goal.set("axis", testCase.get("axis"));
      fields.set("goal", goal);
    }

    MvcResult result = patchProfile(UUID.randomUUID(), fields);
    JsonNode expected = testCase.get("expected");
    if (expected.isEmpty()) {
      assertEquals(200, result.getResponse().getStatus(), json(result).toString());
      JsonNode saved = profile();
      fields
          .properties()
          .forEach(entry -> assertEquals(entry.getValue(), saved.at("/fields/" + entry.getKey())));
      assertEquals(before.get("revision").asLong() + 1, saved.get("revision").asLong());
    } else {
      assertViolation(
          result, expected.get(0).get("code").asText(), expected.get(0).get("field").asText());
      assertEquals(before, profile(), "422는 필드·revision·updatedAt을 바꾸지 않아야 한다");
    }
  }

  @Test
  @DisplayName("목표만 보내는 부분 PATCH도 기존 축과 합쳐 검사하고 실패하면 기존 목표를 유지한다")
  void validatesMergedProfileForGoalOnlyPatch() {
    ObjectNode initial = objectMapper.createObjectNode().put("axis", "DURATION");
    initial.set(
        "goal",
        objectMapper.createObjectNode().put("axis", "DURATION").put("durationMs", 1_800_000));
    assertEquals(200, patchProfile(UUID.randomUUID(), initial).getResponse().getStatus());
    JsonNode before = profile();
    ObjectNode update = objectMapper.createObjectNode();
    update.set(
        "goal", objectMapper.createObjectNode().put("axis", "DURATION").put("durationMs", 720_000));

    assertViolation(
        patchProfile(UUID.randomUUID(), update), "DURATION_STEP_MISMATCH", "goal.durationMs");
    assertEquals(before, profile());
  }

  @Test
  @DisplayName("거절된 mutationId는 성공으로 기록하지 않아 올바른 값으로 다시 저장할 수 있다")
  void rejectedMutationCanBeCorrected() {
    UUID mutationId = UUID.randomUUID();
    ObjectNode fields = objectMapper.createObjectNode().put("axis", "DURATION");
    ObjectNode goal = objectMapper.createObjectNode().put("axis", "DURATION").put("durationMs", 1);
    fields.set("goal", goal);
    assertViolation(patchProfile(mutationId, fields), "DURATION_OUT_OF_RANGE", "goal.durationMs");
    goal.put("durationMs", 1_800_000);
    assertEquals(200, patchProfile(mutationId, fields).getResponse().getStatus());
    assertEquals(1_800_000, profile().at("/fields/goal/durationMs").asLong());
  }

  @Test
  @DisplayName("RECORD 거리 누락은 목표 범위 검사 전에 001 필드 간 검증이 400으로 거절한다")
  void missingRecordDistanceIsStructuralValidation() {
    ObjectNode fields = objectMapper.createObjectNode().put("axis", "RECORD");
    fields.putNull("goal");
    fields.putNull("targetDistanceMeters");
    JsonNode before = profile();
    assertEquals(400, patchProfile(UUID.randomUUID(), fields).getResponse().getStatus());
    assertEquals(before, profile());
  }

  @SneakyThrows
  static Stream<Arguments> runningGoalCases() {
    JsonNode root =
        new ObjectMapper()
            .readTree(Path.of("..", "shared", "onboarding", "goal-input-cases.json").toFile());
    List<Arguments> cases = new ArrayList<>();
    for (JsonNode testCase : root.get("cases")) {
      // 현재 체중은 011 소유이며 PATCH가 검사하지 않는다(001 T156). WEIGHT 표본은 정책 단위 테스트에서 본다.
      if (testCase.get("axis").asText().equals("WEIGHT")) continue;
      // RECORD 거리 누락은 범위 정책보다 001의 필드 간 검증이 먼저 400으로 막는다.
      if (testCase.get("axis").asText().equals("RECORD")
          && !testCase.get("input").hasNonNull("distanceMeters")) continue;
      // 선택 최종 목표만 있고 고정값이 없는 goal은 001 구조 검증이 먼저 400으로 막는다.
      if (missingFixedValue(testCase)) continue;
      cases.add(Arguments.of(Named.of(testCase.get("name").asText(), testCase)));
    }
    return cases.stream();
  }

  @Test
  @DisplayName("고정값 없이 최종 목표만 보낸 goal은 001 구조 검증에서 거절하고 저장하지 않는다")
  @SneakyThrows
  void missingFixedValuesAreStructuralValidation() {
    JsonNode root =
        new ObjectMapper()
            .readTree(Path.of("..", "shared", "onboarding", "goal-input-cases.json").toFile());
    JsonNode before = profile();
    int checked = 0;
    for (JsonNode testCase : root.get("cases")) {
      if (!missingFixedValue(testCase)) continue;
      ObjectNode fields = objectMapper.createObjectNode();
      fields.set("axis", testCase.get("axis"));
      ObjectNode goal = testCase.get("input").deepCopy();
      goal.set("axis", testCase.get("axis"));
      fields.set("goal", goal);
      MvcResult result = patchProfile(UUID.randomUUID(), fields);
      assertEquals(400, result.getResponse().getStatus(), json(result).toString());
      assertEquals(before, profile());
      checked++;
    }
    assertEquals(2, checked);
  }

  private static boolean missingFixedValue(JsonNode testCase) {
    JsonNode input = testCase.get("input");
    return switch (testCase.get("axis").asText()) {
      case "DURATION" -> input.hasNonNull("distanceMeters") && !input.hasNonNull("durationMs");
      case "DISTANCE" -> input.hasNonNull("targetTimeMs") && !input.hasNonNull("distanceMeters");
      default -> false;
    };
  }

  private MvcResult patchProfile(UUID mutationId, ObjectNode fields) {
    return call(
        patch(API + "/me/profile"),
        Map.of("mutationId", mutationId, "fields", fields),
        accessToken);
  }

  private JsonNode profile() {
    return json(call(get(API + "/me/profile"), null, accessToken)).get("profile");
  }

  private void assertViolation(MvcResult result, String code, String field) {
    assertEquals(422, result.getResponse().getStatus(), json(result).toString());
    JsonNode error = json(result).get("error");
    assertEquals(code, error.get("code").asText());
    assertEquals(code, error.at("/details/code").asText());
    assertEquals(field, error.at("/details/field").asText());
  }
}
