package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * T084: 앱·서버 목표 입력 검사가 같은 코드를 쓰는지 공용 표(shared/onboarding/goal-input-cases.json)의 {@code codes}로 묶어
 * 확인한다(SC-004). 앱 쪽은 GoalInputCasesParityTest가 같은 {@code codes}와 앱 상수를 비교하므로, 두 테스트가 모두 통과하면 앱·서버
 * 코드 목록이 같다. 표본별 결과가 같은지는 양쪽이 같은 표로 GoalInputPolicyTest·GoalInputValidatorTest에서 본다.
 */
class GoalInputParityTest {
  private static final Path CASES = Path.of("..", "shared", "onboarding", "goal-input-cases.json");
  private static final Path CONTRACT =
      Path.of("..", "specs", "002-onboarding-goals", "contracts", "onboarding-api.yaml");

  @Test
  @DisplayName("서버 GoalInputPolicy 코드 목록이 공용 표 codes와 같다")
  void serverCodesMatchSharedCodes() {
    assertEquals(sharedCodes(), serverCodes());
  }

  @Test
  @DisplayName("공용 표 codes는 모두 계약 GoalValidationCode enum에 있다")
  void sharedCodesAreInContract() {
    Set<String> contract = new HashSet<>();
    contractRoot()
        .at("/components/schemas/GoalValidationCode/enum")
        .forEach(it -> contract.add(it.asText()));

    Set<String> missing = new TreeSet<>(sharedCodes());
    missing.removeAll(contract);
    assertTrue(missing.isEmpty(), "계약에 없는 코드: " + missing);
  }

  @Test
  @DisplayName("공용 표 codes는 표본에서 한 번 이상 기대값으로 쓰인다")
  void everyCodeIsExercised() {
    Set<String> used = new HashSet<>();
    casesRoot()
        .get("cases")
        .forEach(it -> it.get("expected").forEach(v -> used.add(v.get("code").asText())));

    Set<String> unused = new TreeSet<>(sharedCodes());
    unused.removeAll(used);
    assertTrue(unused.isEmpty(), "표본에서 쓰이지 않는 코드: " + unused);
  }

  @Test
  @DisplayName("공용 표는 시간·거리 선택 목표 필드의 거절과 허용을 모두 포함한다")
  void optionalGoalFieldsHaveValidAndInvalidCases() {
    for (String axis : java.util.List.of("DURATION", "DISTANCE")) {
      String field = axis.equals("DURATION") ? "distanceMeters" : "targetTimeMs";
      boolean valid = false;
      boolean invalid = false;
      for (JsonNode testCase : casesRoot().get("cases")) {
        if (!testCase.get("axis").asText().equals(axis) || !testCase.get("input").hasNonNull(field))
          continue;
        if (testCase.get("expected").isEmpty()) valid = true;
        for (JsonNode violation : testCase.get("expected")) {
          if (violation.get("code").asText().equals("TARGET_TIME_OUT_OF_RANGE")
              && violation.get("field").asText().equals("goal." + field)) invalid = true;
        }
      }
      assertTrue(valid && invalid, axis + " 선택 목표의 허용·거절 표본이 필요하다");
    }
  }

  private static Set<String> sharedCodes() {
    Set<String> codes = new TreeSet<>();
    casesRoot().get("codes").forEach(it -> codes.add(it.asText()));
    return codes;
  }

  // GoalInputPolicy의 public static final String 상수가 내보내는 코드 전체다.
  @SneakyThrows
  private static Set<String> serverCodes() {
    Set<String> codes = new TreeSet<>();
    for (Field field :
        Arrays.stream(GoalInputPolicy.class.getFields())
            .filter(f -> Modifier.isStatic(f.getModifiers()) && f.getType() == String.class)
            .toList()) {
      codes.add((String) field.get(null));
    }
    return codes;
  }

  @SneakyThrows
  private static JsonNode casesRoot() {
    return new ObjectMapper().readTree(CASES.toFile());
  }

  @SneakyThrows
  private static JsonNode contractRoot() {
    return new ObjectMapper(new YAMLFactory()).readTree(CONTRACT.toFile());
  }
}
