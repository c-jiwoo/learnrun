package com.learnrun.run.report;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.run.Report;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.TargetDistanceMeasurement;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.stage.RunKind;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;

/** S15P31E104-330: 앱 recordTimeMet과 같은 true·false 분기와 목표 기록 경계를 검사한다. */
class ReportTargetTimeRuleTest {
  @ParameterizedTest
  @CsvSource(
      value = {
        "true, 0.80, 1740000, false, true",
        "true, 0.80, 1750000, false, true",
        "true, 0.80, 1750001, false, false",
        "true, 0.80, none, false, false",
        "true, 0.80, 1790000, true, true",
        "true, 0.80, none, true, false",
        "false, 0.80, 1790000, false, true",
        "false, 0.80, none, false, true",
        "false, 0.69, none, false, false",
        "true, 0.69, 1740000, false, false"
      },
      nullValues = "none")
  void targetTimeRuleMatchesPhone(
      boolean requiresTime,
      double ratio,
      Long movingMs,
      boolean missingTarget,
      boolean expectedPassed) {
    ReportConsistencyValidator validator =
        new ReportConsistencyValidator(
            rules("{\"recordChallengeRequiresTargetTime\":" + requiresTime + "}"));
    // 1.6.0 전 RECORD 기록 도전 규칙을 본다.
    RunStart start = RunSamples.legacyRecordStart(RunKind.CHALLENGE);
    if (missingTarget)
      start = start.withChallengeGoal(start.challengeGoal().withTargetTimeMs(null));
    TargetDistanceMeasurement base = RunSamples.report().targetDistanceMeasurement();
    TargetDistanceMeasurement measured =
        movingMs == null
            ? null
            : new TargetDistanceMeasurement(
                base.targetDistanceMeters(),
                movingMs,
                base.reachedAt(),
                base.calculatedAt(),
                base.ruleVersion());
    Report report =
        RunSamples.report()
            .withInRangeTimeRatio(ratio)
            .withPassed(expectedPassed)
            .withTargetDistanceMeasurement(measured);
    RunStart fixedStart = start;
    assertDoesNotThrow(() -> validator.check(fixedStart, report));
    assertThrows(
        BusinessRuleException.class,
        () -> validator.check(fixedStart, report.withPassed(!expectedPassed)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{}",
        "{\"recordChallengeRequiresTargetTime\":null}",
        "{\"recordChallengeRequiresTargetTime\":\"false\"}"
      })
  void missingOrNonBooleanRuleFailsAtStartup(String json) {
    assertThrows(IllegalStateException.class, () -> rules(json));
  }

  private static ReportValidationRules rules(String json) {
    return new ReportValidationRules(
        new ObjectMapper(), new ByteArrayResource(json.getBytes(StandardCharsets.UTF_8)));
  }
}
