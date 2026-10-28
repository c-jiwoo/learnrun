package com.learnrun.feedback.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.support.TestObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * S15P31E104-280: 앱 {@code DefaultCoachPhraseRuleChecker}와 같은 공용
 * 사례(shared/coach/coach-phrase-cases.json)로 서버 {@link CoachRuleCheck}가 같은 판정을 내는지 본다. 앱은 위반을 모두 내고
 * 서버는 첫 위반 하나만 내므로, 서버 결과는 사례의 첫 기대 위반(검사 순서: 이름 → 해요체 → 금지 표현)과 비교한다. 금지 표현이면 사례의
 * forbiddenExpression에 걸렸는지까지 본다.
 */
class CoachRuleCheckParityTest {
  private static final CoachRules RULES =
      new CoachRules(new DefaultResourceLoader(), "classpath:" + CoachRules.RESOURCE_PATH);
  private static final CoachRuleCheck CHECK = new CoachRuleCheck(RULES.getCharacter());

  private static JsonNode cases() throws IOException {
    return TestObjectMapper.instance.readTree(
        Files.readString(Path.of(System.getProperty("learnrun.coach.cases.path"))));
  }

  @Test
  void 사례_파일은_지금_코치_규칙_버전으로_만들었다() throws IOException {
    assertEquals(RULES.getVersion(), cases().get("rulesVersion").asText());
  }

  @TestFactory
  Stream<DynamicTest> 공용_사례마다_앱과_같은_첫_위반을_낸다() throws IOException {
    List<DynamicTest> tests = new ArrayList<>();
    for (JsonNode c : cases().get("cases")) {
      String text = c.get("text").asText();
      JsonNode expected = c.get("expected");
      String name = c.get("note").asText() + " | " + text.replace("\t", "\\t").replace("\n", "\\n");
      tests.add(
          DynamicTest.dynamicTest(
              name,
              () -> {
                SentenceCheck.Failure failure = CHECK.check(List.of(text), null, null);
                if (expected.isEmpty()) {
                  assertNull(failure, () -> "통과해야 한다: " + failure);
                  return;
                }
                assertEquals(CoachRuleCheck.COACH_RULE, failure == null ? null : failure.reason());
                String first = expected.get(0).asText();
                if (first.equals("FORBIDDEN_EXPRESSION")) {
                  assertEquals(
                      "FORBIDDEN_EXPRESSION:" + c.get("forbiddenExpression").asText(),
                      failure.detail());
                } else {
                  assertEquals(first, failure.detail());
                }
              }));
    }
    return tests.stream();
  }

  @Test
  void 규칙의_금지_표현마다_그_표현에_걸리는_사례가_있다() throws IOException {
    Set<String> covered = new HashSet<>();
    for (JsonNode c : cases().get("cases")) {
      if (c.has("forbiddenExpression")) {
        covered.add(c.get("forbiddenExpression").asText());
      }
    }
    List<String> missing =
        RULES.getCharacter().forbiddenExpressions().stream()
            .filter(expression -> !covered.contains(expression))
            .toList();
    assertTrue(missing.isEmpty(), () -> "사례가 없는 금지 표현: " + missing);
  }
}
