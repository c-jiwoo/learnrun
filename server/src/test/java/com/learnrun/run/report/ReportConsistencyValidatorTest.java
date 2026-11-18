package com.learnrun.run.report;

import static com.learnrun.run.RunSamples.batch;
import static com.learnrun.run.RunSamples.item;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.run.Report;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.TargetDistanceMeasurement;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.stage.RunKind;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T025: 서버 report 일관성 검사(research 1절, data-model 1절). 서버는 다시 계산하지 않고 비율 ↔ 통과 ↔ 실측 기록 ↔ 목표 기록 관계만
 * 본다. 관계가 어긋나면 runs:sync 항목이 422 {@code INVALID_TRANSITION}(reason {@code REPORT_INCONSISTENT})로
 * REJECTED되고, 확정된 비율을 바꾸면 001 계약대로 {@code REPORT_FINALIZED}로 거절된다.
 */
class ReportConsistencyValidatorTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/runs:sync";

  @Autowired private ReportConsistencyValidator validator;

  // RunSamples 기본: MAINTENANCE, DISTANCE 축, 목표 페이스 360~420, 비율 0.82·통과, 실측 1,790,000ms.
  private final RunStart maintenance = RunSamples.start();
  // 1.6.0 전 RECORD 기록 도전. 목표 기록은 1,750,000ms라 기본 실측(1,790,000ms)은 목표보다 길다. 001 T229부터 새 run
  // start로는 422라 동기화 테스트는 저장된 이전 run으로 만든다(startLegacyChallenge).
  private final RunStart challenge = RunSamples.legacyRecordStart(RunKind.CHALLENGE);

  @Test
  @DisplayName("줄이기 기록 유지와 도전 모두 러닝 목표 기록을 사용한다")
  void reduceUsesSnapshotGoalForBothKinds() {
    for (RunKind kind : List.of(RunKind.CHALLENGE, RunKind.MAINTENANCE)) {
      RunStart start =
          RunSamples.journeyStart(
              kind,
              com.learnrun.stage.JourneyKind.REDUCE,
              com.learnrun.shared.model.Axis.DISTANCE,
              UUID.randomUUID(),
              RunSamples.LADDER_ID);
      Report base = report(0.8, true).withRuleVersion("report-1.3.0");
      // goalSnapshot 30분, challengeGoal 29분10초. 실측 29분50초는 해당 러닝 목표 안이다.
      assertDoesNotThrow(() -> validator.check(start, base));
      assertInconsistent(
          () -> validator.check(start, base.withTargetDistanceMeasurement(measurement(1_810_000))));
      assertInconsistent(() -> validator.check(start, base.withTargetDistanceMeasurement(null)));
      // journeyKind가 있어도 업데이트 전 report-1.2.0으로 저장한 결과는 이전 조건으로 본다.
      assertDoesNotThrow(
          () ->
              validator.check(
                  start, base.withRuleVersion("report-1.2.0").withTargetDistanceMeasurement(null)));
    }
    RunStart legacy = RunSamples.legacyRecordStart(RunKind.MAINTENANCE);
    assertInconsistent(
        () ->
            validator.check(
                legacy,
                report(0.8, true)
                    .withRuleVersion("report-1.3.0")
                    .withTargetDistanceMeasurement(null)));
    // 이전 규칙으로 저장된 기록 유지는 새 조건을 덧씌우지 않는다.
    assertDoesNotThrow(
        () ->
            validator.check(
                legacy,
                report(0.8, true)
                    .withRuleVersion("report-1.2.0")
                    .withTargetDistanceMeasurement(null)));
  }

  @Test
  @DisplayName("늘리기 통과는 목표 시간 안 실측 거리가 목표 거리 이상이어야 한다")
  void extendNeedsFixedTimeDistance() {
    RunStart start =
        RunSamples.journeyStart(
            RunKind.CHALLENGE,
            com.learnrun.stage.JourneyKind.EXTEND,
            com.learnrun.shared.model.Axis.DURATION,
            UUID.randomUUID(),
            RunSamples.LADDER_ID);
    Report base =
        report(0.8, true).withRuleVersion("report-1.3.0").withTargetDistanceMeasurement(null);
    var measured =
        new com.learnrun.run.FixedTimeDistanceMeasurement(
            1_800_000L, 5100.0, RunSamples.ENDED_AT, RunSamples.ENDED_AT, "report-1.3.0");
    assertInconsistent(() -> validator.check(start, base));
    // 업데이트 전 report-1.2.0으로 저장한 늘리기 통과는 실측 거리 없이도 받는다.
    assertDoesNotThrow(() -> validator.check(start, base.withRuleVersion("report-1.2.0")));
    assertDoesNotThrow(
        () -> validator.check(start, base.withFixedTimeDistanceMeasurement(measured)));
    assertInconsistent(
        () ->
            validator.check(
                start, base.withFixedTimeDistanceMeasurement(measured.withDistanceMeters(4900.0))));
    assertInconsistent(
        () ->
            validator.check(
                start,
                base.withFixedTimeDistanceMeasurement(measured.withFixedDurationMs(900_000L))));
    assertInconsistent(
        () -> validator.check(maintenance, base.withFixedTimeDistanceMeasurement(measured)));
  }

  @Test
  @DisplayName("일반 달리기는 passed가 ratio ≥ 0.70과 같아야 한다")
  void passedFollowsRatio() {
    assertDoesNotThrow(() -> validator.check(maintenance, report(0.70, true)));
    assertDoesNotThrow(() -> validator.check(maintenance, report(0.69, false)));
    assertDoesNotThrow(() -> validator.check(maintenance, report(0.82, null)));

    assertInconsistent(() -> validator.check(maintenance, report(0.69, true)));
    assertInconsistent(() -> validator.check(maintenance, report(0.70, false)));
  }

  @Test
  @DisplayName("report-1.1.0부터는 깊이 가드로 비율이 기준 이상이어도 실패를 받고, 통과 조건은 그대로 본다")
  void depthGuardAllowsFailureFromRuleVersion() {
    Report guarded = report(0.85, false).withRuleVersion("report-1.1.0");
    Report newer = report(0.85, false).withRuleVersion("report-1.2.0");
    Report older = report(0.85, false).withRuleVersion("report-1.0.1");

    assertDoesNotThrow(() -> validator.check(maintenance, guarded));
    assertDoesNotThrow(() -> validator.check(maintenance, newer));
    assertInconsistent(() -> validator.check(maintenance, older));
    // 통과는 여전히 비율 ≥ 0.70이어야 한다.
    assertInconsistent(
        () -> validator.check(maintenance, report(0.69, true).withRuleVersion("report-1.1.0")));
    // 기록 도전도 실패는 받고, 실측 기록이 목표보다 느린 통과는 막는다.
    assertDoesNotThrow(
        () ->
            validator.check(
                challenge,
                report(0.85, false)
                    .withRuleVersion("report-1.1.0")
                    .withTargetDistanceMeasurement(measurement(1_700_000))));
    assertInconsistent(
        () -> validator.check(challenge, report(0.85, true).withRuleVersion("report-1.1.0")));
  }

  @Test
  @DisplayName("기록 도전은 실측 기록이 있고 목표 기록 이하여야 통과다(FR-035)")
  void recordChallengeNeedsMeasurement() {
    Report noMeasurement = report(0.80, true).withTargetDistanceMeasurement(null);
    Report slower = report(0.80, true);
    Report faster = report(0.80, true).withTargetDistanceMeasurement(measurement(1_750_000));

    assertInconsistent(() -> validator.check(challenge, noMeasurement));
    assertInconsistent(() -> validator.check(challenge, slower));
    assertDoesNotThrow(() -> validator.check(challenge, faster));
    assertDoesNotThrow(() -> validator.check(challenge, report(0.80, false)));
    assertDoesNotThrow(() -> validator.check(challenge, noMeasurement.withPassed(false)));
    // 비율이 기준 미만이면 실측 기록이 빨라도 미통과다.
    assertInconsistent(
        () ->
            validator.check(
                challenge,
                report(0.60, true).withTargetDistanceMeasurement(measurement(1_700_000))));
  }

  @Test
  @DisplayName("목표 페이스가 없으면 비율·통과가 null이고, 비율이 null이면 통과도 null이다")
  void nullRatioRules() {
    RunStart noTarget = maintenance.withTargetPace(null);

    assertDoesNotThrow(() -> validator.check(noTarget, report(null, null)));
    assertInconsistent(() -> validator.check(noTarget, report(0.82, null)));
    assertInconsistent(() -> validator.check(noTarget, report(null, true)));
    assertInconsistent(() -> validator.check(maintenance, report(null, false)));
  }

  @Test
  @DisplayName("runs:sync: 비율 0.69 + passed=true는 422로 REJECTED되고 저장되지 않는다")
  void syncRejectsRatioMismatch() {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    sync(account, item(objectMapper, runId, "start", maintenance));

    JsonNode result =
        single(sync(account, item(objectMapper, runId, "report", report(0.69, true))));

    assertRejected(result);
    assertEquals(0, reportRevision(runId));
  }

  @Test
  @DisplayName("runs:sync: 기록 도전 실측 null + passed=true는 422로 REJECTED된다")
  void syncRejectsChallengeWithoutMeasurement() {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    startLegacyChallenge(account, runId);

    JsonNode result =
        single(
            sync(
                account,
                item(
                    objectMapper,
                    runId,
                    "report",
                    report(0.80, true).withTargetDistanceMeasurement(null))));

    assertRejected(result);
    assertEquals(0, reportRevision(runId));
  }

  @Test
  @DisplayName("runs:sync: 확정된 비율을 바꾸는 mutation은 REPORT_FINALIZED로 거절된다")
  void syncRejectsFinalizedRatioChange() {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    sync(
        account,
        item(objectMapper, runId, "start", maintenance),
        item(objectMapper, runId, "report", report(0.82, true)));

    JsonNode result =
        single(sync(account, item(objectMapper, runId, "report", report(0.90, true), 1)));

    // 001 계약(openapi Error 표)은 확정 값 변경을 409 INVALID_TRANSITION, reason REPORT_FINALIZED로 정했다.
    assertEquals("CONFLICT", result.get("status").asText());
    JsonNode error = result.get("error").get("error");
    assertEquals(ErrorCodes.INVALID_TRANSITION, error.get("code").asText());
    assertEquals("REPORT_FINALIZED", error.get("details").get("reason").asText());
    assertEquals("inRangeTimeRatio", error.get("details").get("fields").get(0).asText());
    assertEquals(1, reportRevision(runId));
  }

  @Test
  @DisplayName("runs:sync: 관계가 맞는 report는 그대로 저장된다")
  void syncAcceptsConsistentReport() {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    startLegacyChallenge(account, runId);

    JsonNode result =
        single(
            sync(
                account,
                item(
                    objectMapper,
                    runId,
                    "report",
                    report(0.80, true).withTargetDistanceMeasurement(measurement(1_740_000)))));

    assertEquals("APPLIED", result.get("status").asText(), result.toString());
    assertEquals(1, reportRevision(runId));
  }

  private void startLegacyChallenge(TestAccount account, UUID runId) {
    sync(account, item(objectMapper, runId, "start", RunSamples.start(RunKind.CHALLENGE)));
    RunSamples.storeLegacyStart(jdbc, objectMapper, runId, challenge);
  }

  private static Report report(Double ratio, Boolean passed) {
    return RunSamples.report().withInRangeTimeRatio(ratio).withPassed(passed);
  }

  private static TargetDistanceMeasurement measurement(long movingMs) {
    TargetDistanceMeasurement base = RunSamples.report().targetDistanceMeasurement();
    return new TargetDistanceMeasurement(
        base.targetDistanceMeters(),
        movingMs,
        base.reachedAt(),
        base.calculatedAt(),
        base.ruleVersion());
  }

  private static void assertInconsistent(org.junit.jupiter.api.function.Executable check) {
    BusinessRuleException e = assertThrows(BusinessRuleException.class, check);
    assertEquals(422, e.getStatus().value());
    assertEquals(ErrorCodes.INVALID_TRANSITION, e.getCode());
    assertEquals("REPORT_INCONSISTENT", e.getDetails().get("reason"));
    assertTrue(e.getDetails().get("violations") instanceof List<?> list && !list.isEmpty());
  }

  private static void assertRejected(JsonNode result) {
    assertEquals("REJECTED", result.get("status").asText(), result.toString());
    JsonNode error = result.get("error").get("error");
    assertEquals(ErrorCodes.INVALID_TRANSITION, error.get("code").asText());
    assertEquals("REPORT_INCONSISTENT", error.get("details").get("reason").asText());
  }

  private long reportRevision(UUID runId) {
    Long revision =
        jdbc.queryForObject("SELECT report_revision FROM runs WHERE id = ?", Long.class, runId);
    return revision == null ? -1 : revision;
  }

  @SneakyThrows
  private List<JsonNode> sync(TestAccount account, ObjectNode... items) {
    MvcResult result = post(account, SYNC, batch(objectMapper, items), true);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    List<JsonNode> results = new ArrayList<>();
    objectMapper
        .readTree(result.getResponse().getContentAsString())
        .get("results")
        .forEach(results::add);
    return results;
  }

  private static JsonNode single(List<JsonNode> results) {
    assertEquals(1, results.size());
    return results.get(0);
  }
}
