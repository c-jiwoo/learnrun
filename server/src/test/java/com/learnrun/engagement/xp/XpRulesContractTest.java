package com.learnrun.engagement.xp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.learnrun.engagement.xp.XpAwardEntity.XpLine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * T014: 앱 XpRules와 같은 사례 파일(shared/engagement/xp-rule-cases.json)과 같은 규칙 원본(xp-rules.json)으로 서버가 같은
 * lines·amount를 만드는지 본다. 앱 쪽은 core:domain XpRulesContractCasesTest가 같은 파일을 읽는다.
 */
class XpRulesContractTest {
  private static final JsonMapper MAPPER = JsonMapper.builder().build();
  private static final XpRuleTable RULES = XpRuleTable.fromClasspath();

  @Test
  @DisplayName("사례 파일의 규칙 버전이 xp-rules.json과 같다")
  void sameRuleVersion() throws IOException {
    assertEquals(cases().path("ruleVersion").asText(), RULES.version());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("caseIds")
  @DisplayName("사례마다 앱과 같은 적립 내역을 만든다")
  void matchesCase(String id) throws IOException {
    JsonNode entry = find(id);
    List<XpLine> expected = new ArrayList<>();
    entry
        .path("expectedLines")
        .forEach(
            line ->
                expected.add(
                    new XpLine(line.path("reason").asText(), line.path("amount").asInt())));

    List<XpLine> actual =
        RULES
            .award(
                new XpRuleTable.Input(
                    entry.path("runKind").asText(),
                    entry.path("completed").isNull() ? null : entry.path("completed").asBoolean(),
                    entry.path("judgementStatus").asText(),
                    entry.path("promotionApplied").asBoolean(),
                    entry.path("measurementEndReason").isNull()
                        ? null
                        : entry.path("measurementEndReason").asText()))
            .orElse(List.of());

    assertEquals(expected, actual);
    assertFalse(actual.stream().anyMatch(line -> line.amount() <= 0));
  }

  static Stream<String> caseIds() throws IOException {
    List<String> ids = new ArrayList<>();
    cases().path("cases").forEach(entry -> ids.add(entry.path("id").asText()));
    return ids.stream();
  }

  private static JsonNode find(String id) throws IOException {
    for (JsonNode entry : cases().path("cases")) {
      if (entry.path("id").asText().equals(id)) return entry;
    }
    throw new IllegalArgumentException(id);
  }

  private static JsonNode cases() throws IOException {
    return MAPPER.readTree(
        Files.readString(Path.of(System.getProperty("learnrun.engagement.xp-cases.path"))));
  }
}
