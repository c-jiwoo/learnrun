package com.learnrun.run.report;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * 서버 report 일관성 검사의 통과 기준이 앱과 같은 {@code shared/rules/report-rules.json} 값인지 본다. 규칙 버전을 올리며 JSON만
 * 바꾸면 이 테스트가 깨져 서버 값도 같이 바꾸게 한다.
 */
class ReportRulesParityTest {
  private static final Path RULES = Path.of("..", "shared", "rules", "report-rules.json");

  @Test
  @DisplayName("통과 기준 0.70은 shared/rules/report-rules.json의 passRatio와 같다")
  @SneakyThrows
  void passRatioMatchesSharedRules() {
    JsonNode rules = new ObjectMapper().readTree(RULES.toFile());

    assertEquals(rules.get("passRatio").asDouble(), ReportConsistencyValidator.PASS_RATIO, 0.0);
  }

  @Test
  @SneakyThrows
  void packagedTargetTimeRuleMatchesSharedRules() {
    ObjectMapper mapper = new ObjectMapper();
    JsonNode source = mapper.readTree(RULES.toFile());
    ReportValidationRules loaded =
        new ReportValidationRules(mapper, new ClassPathResource("rules/report-rules.json"));
    assertEquals(
        source.get("recordChallengeRequiresTargetTime").booleanValue(),
        loaded.recordChallengeRequiresTargetTime());
  }
}
