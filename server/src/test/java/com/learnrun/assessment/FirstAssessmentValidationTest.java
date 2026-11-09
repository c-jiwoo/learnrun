package com.learnrun.assessment;

import static com.learnrun.stage.FoundationSamples.FIRST_GOAL;
import static com.learnrun.stage.FoundationSamples.SELECTED_AT;
import static com.learnrun.stage.FoundationSamples.applied;
import static com.learnrun.stage.FoundationSamples.awaiting;
import static com.learnrun.stage.FoundationSamples.measurement;
import static com.learnrun.stage.FoundationSamples.mutation;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.stage.FoundationMutation;
import com.learnrun.stage.LadderChoice;
import com.learnrun.stage.LadderReservation;
import com.learnrun.stage.LadderReservationStatus;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.stage.MeasurementType;
import com.learnrun.stage.StageRegressionFixtures;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.List;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T035: 첫 측정 결과·예약 구조 검증(research R14, quickstart 4-1~4-3).
 *
 * <p>체감 강도 조합과 1.6.0에서 없앤 예약 값(KEEP 등)은 001 {@code FoundationTransitions}가 먼저 막아 001 코드({@code
 * MEASUREMENT_VALIDITY}, {@code RESERVATION_TRANSITION_INVALID})로 확인한다. stage가 있는데 첫 측정이 오는 경우는 003
 * hook이 {@code FIRST_AFTER_STAGE}로 막는다.
 */
class FirstAssessmentValidationTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/foundation:sync";

  @Test
  @DisplayName("유효 측정인데 체감 강도가 없으면 422다")
  void rejectsValidWithoutExertion() {
    TestAccount account = createAccount();
    MeasurementResult m = measurement(insertRun(account.userId())).withPerceivedExertion(null);

    MvcResult result = post(account, SYNC, mutation(0).withMeasurements(List.of(m)), false);

    assertRejected(result, "MEASUREMENT_VALIDITY");
  }

  @Test
  @DisplayName("무효 측정인데 체감 강도가 있으면 422다")
  void rejectsInvalidWithExertion() {
    TestAccount account = createAccount();
    MeasurementResult m =
        measurement(insertRun(account.userId()), MeasurementType.FIRST, null)
            .withValid(false)
            .withInvalidReason("SHORT_DISTANCE");

    MvcResult result = post(account, SYNC, mutation(0).withMeasurements(List.of(m)), false);

    assertRejected(result, "MEASUREMENT_VALIDITY");
  }

  @Test
  @DisplayName("stage가 있는 계정에 첫 측정 결과가 오면 422 FIRST_AFTER_STAGE다")
  void rejectsFirstAfterStage() {
    TestAccount account = createAccount();
    long revision = withFirstStage(account);
    MeasurementResult second = measurement(insertRun(account.userId()));

    MvcResult result = post(account, SYNC, mutation(revision).withMeasurements(List.of(second)));

    assertRejected(result, "FIRST_AFTER_STAGE");
  }

  @Test
  @DisplayName("stage가 있는 계정의 재측정 결과는 받는다")
  void acceptsReassessmentAfterStage() {
    TestAccount account = createAccount();
    long revision = withFirstStage(account);
    MeasurementResult re =
        measurement(insertRun(account.userId()), MeasurementType.REASSESSMENT, null);

    MvcResult result = post(account, SYNC, mutation(revision).withMeasurements(List.of(re)));

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  // T095: 첫 측정은 "시작" 하나라 choice=KEEP과 status=KEPT를 새로 쓰지 않는다(contracts/README.md).
  @Test
  @DisplayName("첫 측정 예약에 지금 스테이지 유지(choice=KEEP)를 고르면 422 RESERVATION_TRANSITION_INVALID다")
  void rejectsKeepOnFirst() {
    TestAccount account = createAccount();
    MeasurementResult m = measurement(insertRun(account.userId()));
    LadderReservation keep = awaiting(m.id()).withChoice(LadderChoice.KEEP);

    MvcResult result =
        post(
            account,
            SYNC,
            mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(keep)));

    assertRejected(result, "RESERVATION_TRANSITION_INVALID");
  }

  @Test
  @DisplayName("첫 측정 예약을 유지 상태(status=KEPT)로 보내면 422 RESERVATION_TRANSITION_INVALID다")
  void rejectsKeptOnFirst() {
    TestAccount account = createAccount();
    MeasurementResult m = measurement(insertRun(account.userId()));
    LadderReservation kept =
        awaiting(m.id())
            .withChoice(LadderChoice.DEFAULT)
            .withSelectedFirstGoal(FIRST_GOAL)
            .withSelectedAt(SELECTED_AT)
            .withStatus(LadderReservationStatus.KEPT);

    MvcResult result =
        post(
            account,
            SYNC,
            mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(kept)));

    assertRejected(result, "RESERVATION_TRANSITION_INVALID");
  }

  // 첫 측정 → 기본으로 시작까지 마친 계정. 다음 baseRevision을 돌려준다.
  private long withFirstStage(TestAccount account) {
    MeasurementResult m = measurement(insertRun(account.userId()));
    LadderReservation reservation =
        StageRegressionFixtures.awaiting(
            m.id(), com.learnrun.stage.LadderBoundary.INITIAL_SELECTION);
    UUID ladderId = UUID.randomUUID();
    var ladder =
        StageRegressionFixtures.seedLadder(
            jdbc, objectMapper, account.userId(), m, reservation, ladderId, 1, SELECTED_AT);
    FoundationMutation body =
        mutation(0)
            .withStage(StageRegressionFixtures.state(ladder, m.id()))
            .withMeasurements(List.of(m))
            .withLadderReservations(List.of(applied(reservation, ladderId)));
    MvcResult result = post(account, SYNC, body);
    assertEquals(200, result.getResponse().getStatus(), body(result));
    return json(result).get("revision").asLong();
  }

  private void assertRejected(MvcResult result, String reason) {
    assertEquals(422, result.getResponse().getStatus(), body(result));
    JsonNode error = json(result).get("error");
    assertEquals("INVALID_TRANSITION", error.get("code").asText());
    assertEquals(reason, error.get("details").get("reason").asText());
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
