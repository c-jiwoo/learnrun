package com.learnrun.feedback.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.support.TestObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.core.io.DefaultResourceLoader;

/**
 * S15P31E104-280: 앱 {@code DefaultCoachPhraseRuleChecker}와 같은 공용
 * 사례(shared/coach/coach-phrase-cases.json)로 서버 {@link CoachRuleCheck}가 같은 판정을 내는지 본다. 앱은 위반을 모두 내고
 * 서버는 첫 위반 하나만 내므로, 서버 결과는 사례의 첫 기대 위반(검사 순서: 이름 → 해요체 → 금지 표현)과 비교한다.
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
                String detail = failure.detail();
                String kind =
                    detail.startsWith("FORBIDDEN_EXPRESSION") ? "FORBIDDEN_EXPRESSION" : detail;
                assertEquals(expected.get(0).asText(), kind);
              }));
    }
    return tests.stream();
  }
}
