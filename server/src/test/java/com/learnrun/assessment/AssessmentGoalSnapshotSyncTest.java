package com.learnrun.assessment;

import static com.learnrun.run.RunSamples.batch;
import static com.learnrun.run.RunSamples.item;
import static com.learnrun.stage.FoundationSamples.measurement;
import static com.learnrun.stage.FoundationSamples.mutation;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.run.GoalSnapshot;
import com.learnrun.run.GoalSnapshotKind;
import com.learnrun.run.PhonePosition;
import com.learnrun.run.RunMode;
import com.learnrun.run.RunStart;
import com.learnrun.run.WeightSource;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.MeasurementConfiguration;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.stage.MeasurementType;
import com.learnrun.stage.RunKind;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T020: 목표가 없거나 일부만 있는 측정도 001 계약 1.1.0대로 받는다(research R3, quickstart 1-13). run은 {@code POST
 * /me/runs:sync}, 측정 결과는 {@code POST /me/foundation:sync}로 보낸다.
 */
class AssessmentGoalSnapshotSyncTest extends EmbeddedPostgresIntegrationTest {
  private static final String RUNS = "/api/v1/me/runs:sync";
  private static final String FOUNDATION = "/api/v1/me/foundation:sync";
  private static final Instant STARTED_AT = Instant.parse("2026-10-11T22:00:00Z");

  @Test
  @DisplayName("시간 목표가 없는 측정 run은 goal이 null이어도 받는다")
  void acceptsDurationWithoutGoal() {
    assertApplied(assessmentStart(Axis.DURATION, null, null, MeasurementConfiguration.COMFORTABLE));
  }

  @Test
  @DisplayName("체중 줄이기 측정 run은 목표가 없어도 받는다")
  void acceptsWeightWithoutGoal() {
    assertApplied(assessmentStart(Axis.WEIGHT, null, null, MeasurementConfiguration.WALK_RUN));
  }

  @Test
  @DisplayName("체중 줄이기 측정 run은 목표 체중만 있어도 받는다")
  void acceptsWeightWithPartialGoal() {
    Goal weight = new Goal(Axis.WEIGHT, null, null, null, 63.0, null);
    assertApplied(assessmentStart(Axis.WEIGHT, weight, null, MeasurementConfiguration.COMFORTABLE));
  }

  @Test
  @DisplayName("거리 고정 측정 run은 목표 기록 없이 거리만 있어도 받는다")
  void acceptsDistanceWithoutTargetTime() {
    // 1.6.0부터 기록 줄이기(RECORD)는 거리 고정(DISTANCE)으로 읽고 새 run의 RECORD는 422다(001 T229).
    Goal distance = new Goal(Axis.DISTANCE, null, 5000.0, null, null, null);
    assertApplied(
        assessmentStart(Axis.DISTANCE, distance, 5000.0, MeasurementConfiguration.COMFORTABLE));
  }

  @Test
  @DisplayName("goal이 null인 측정 결과를 foundation sync가 받는다")
  void acceptsMeasurementWithoutGoal() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    MeasurementResult noGoal =
        measurement(runId, MeasurementType.FIRST, null).withAxis(Axis.DURATION).withGoal(null);

    MvcResult result = post(account, FOUNDATION, mutation(0).withMeasurements(List.of(noGoal)));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    assertTrue(json(result).get("measurements").get(0).get("goal").isNull());
  }

  private void assertApplied(RunStart start) {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();

    MvcResult result =
        post(account, RUNS, batch(objectMapper, item(objectMapper, runId, "start", start)));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode item = json(result).get("results").get(0);
    assertEquals("APPLIED", item.get("status").asText(), item.toString());
  }

  private static RunStart assessmentStart(
      Axis axis,
      @Nullable Goal goal,
      @Nullable Double targetDistanceMeters,
      MeasurementConfiguration configuration) {
    LocalDate localDate = LocalDate.parse("2026-10-12");
    return new RunStart(
        RunKind.ASSESSMENT,
        new GoalSnapshot(GoalSnapshotKind.ASSESSMENT, goal, null, null, configuration, 5_400_000L),
        RunMode.PHONE,
        STARTED_AT,
        axis,
        targetDistanceMeters,
        null,
        null,
        null,
        null,
        null,
        null,
        "Asia/Seoul",
        localDate,
        localDate,
        65.0,
        WeightSource.DEFAULT,
        PhonePosition.POCKET,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  @SneakyThrows
  private String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
