package com.learnrun.assessment;

import static com.learnrun.stage.FoundationSamples.awaiting;
import static com.learnrun.stage.FoundationSamples.measurement;
import static com.learnrun.stage.FoundationSamples.mutation;
import static com.learnrun.stage.FoundationSamples.reserved;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.stage.LadderChoice;
import com.learnrun.stage.LadderReservation;
import com.learnrun.stage.LadderReservationStatus;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.stage.MeasurementType;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T050: 무효 사유 코드, 예약 상태 전이, 무효 측정 예약 검증(research R6·R9·R14).
 *
 * <p>1.6.0에서 없앤 예약 값(RESERVED·KEPT·KEEP)과 무효 측정 참조는 001 {@code FoundationTransitions}가 먼저 막아 001
 * 코드({@code RESERVATION_TRANSITION_INVALID}, {@code INVALID_MEASUREMENT})로 확인한다. 모르는 무효 사유 코드와 사용자당
 * 대기 제안 두 개는 003 hook이 막는다.
 */
class ReassessmentValidationTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/foundation:sync";

  @Test
  @DisplayName("무효 측정의 사유가 003 코드가 아니면 422 INVALID_REASON_MISMATCH다")
  void rejectsUnknownInvalidReason() {
    TestAccount account = createAccount();
    MeasurementResult m = invalid(account).withInvalidReason("TOO_SHORT");

    MvcResult result = post(account, SYNC, mutation(0).withMeasurements(List.of(m)));

    assertRejected(result, "INVALID_REASON_MISMATCH");
  }

  @Test
  @DisplayName("003 무효 사유 코드는 모두 받는다")
  void acceptsKnownInvalidReasons() {
    TestAccount account = createAccount();
    List<MeasurementResult> all =
        List.of("PERMISSION_REVOKED", "POOR_GPS", "SHORT_MOVING_TIME", "SHORT_DISTANCE").stream()
            .map(code -> invalid(account).withInvalidReason(code))
            .toList();

    MvcResult result = post(account, SYNC, mutation(0).withMeasurements(all));

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  @Test
  @DisplayName("유효 측정에 무효 사유가 있으면 422다")
  void rejectsValidWithReason() {
    TestAccount account = createAccount();
    MeasurementResult m =
        measurement(insertRun(account.userId())).withInvalidReason("SHORT_DISTANCE");

    MvcResult result = post(account, SYNC, mutation(0).withMeasurements(List.of(m)), false);

    assertRejected(result, "MEASUREMENT_VALIDITY");
  }

  @Test
  @DisplayName("무효 측정을 참조하는 예약은 422다")
  void rejectsReservationOnInvalidMeasurement() {
    TestAccount account = createAccount();
    MeasurementResult m = invalid(account);
    LadderReservation reservation = awaiting(m.id());

    MvcResult result =
        post(
            account,
            SYNC,
            mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(reservation)));

    assertRejected(result, "INVALID_MEASUREMENT");
  }

  // T109: 재측정은 "새 여정 시작"(APPLIED)이나 "지금 여정 계속"(CANCELLED)만 고른다. 교체 예약(RESERVED)과 유지(KEEP·KEPT)는
  // 1.6.0부터 새로 쓰지 않는다(contracts/README.md, research R9).
  @Test
  @DisplayName("재측정 예약을 RESERVED로 보내면 422 RESERVATION_TRANSITION_INVALID다")
  void rejectsReservedOnReassessment() {
    TestAccount account = createAccount();
    MeasurementResult m = reassessment(account);

    MvcResult result =
        post(
            account,
            SYNC,
            mutation(0)
                .withMeasurements(List.of(m))
                .withLadderReservations(List.of(reserved(awaiting(m.id())))));

    assertRejected(result, "RESERVATION_TRANSITION_INVALID");
  }

  @Test
  @DisplayName("재측정 예약에 유지(choice=KEEP)를 고르거나 KEPT로 보내면 422 RESERVATION_TRANSITION_INVALID다")
  void rejectsKeepOnReassessment() {
    TestAccount account = createAccount();
    MeasurementResult keepMeasurement = reassessment(account);
    MeasurementResult keptMeasurement = reassessment(account);
    LadderReservation keep = awaiting(keepMeasurement.id()).withChoice(LadderChoice.KEEP);
    LadderReservation kept =
        reserved(awaiting(keptMeasurement.id())).withStatus(LadderReservationStatus.KEPT);

    MvcResult keepResult =
        post(
            account,
            SYNC,
            mutation(0)
                .withMeasurements(List.of(keepMeasurement))
                .withLadderReservations(List.of(keep)));
    MvcResult keptResult =
        post(
            account,
            SYNC,
            mutation(0)
                .withMeasurements(List.of(keptMeasurement))
                .withLadderReservations(List.of(kept)));

    assertRejected(keepResult, "RESERVATION_TRANSITION_INVALID");
    assertRejected(keptResult, "RESERVATION_TRANSITION_INVALID");
  }

  @Test
  @DisplayName("지금 여정 계속은 재측정 대기 제안을 CANCELLED로 닫아 받는다")
  void acceptsContinueCurrentJourney() {
    TestAccount account = createAccount();
    MeasurementResult m = reassessment(account);
    LadderReservation waiting = awaiting(m.id());
    MvcResult saved =
        post(
            account,
            SYNC,
            mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(waiting)));
    assertEquals(200, saved.getResponse().getStatus(), body(saved));

    MvcResult result =
        post(
            account,
            SYNC,
            mutation(1)
                .withLadderReservations(
                    List.of(waiting.withStatus(LadderReservationStatus.CANCELLED))));

    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  private MeasurementResult invalid(TestAccount account) {
    return measurement(insertRun(account.userId()), MeasurementType.FIRST, null)
        .withValid(false)
        .withPerceivedExertion(null)
        .withInvalidReason("SHORT_DISTANCE");
  }

  private MeasurementResult reassessment(TestAccount account) {
    return measurement(insertRun(account.userId()), MeasurementType.REASSESSMENT, null);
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
