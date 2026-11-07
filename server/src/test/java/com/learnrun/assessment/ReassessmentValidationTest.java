package com.learnrun.assessment;

import static com.learnrun.stage.FoundationSamples.awaiting;
import static com.learnrun.stage.FoundationSamples.measurement;
import static com.learnrun.stage.FoundationSamples.mutation;
import static com.learnrun.stage.FoundationSamples.reserved;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.stage.LadderBoundary;
import com.learnrun.stage.LadderReservation;
import com.learnrun.stage.LadderReservationStatus;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.stage.MeasurementType;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T050: 무효 사유 코드, 예약 상태 전이, 무효 측정 예약 검증(research R6·R9·R14).
 *
 * <p>상태 전이와 무효 측정 참조는 001 {@code FoundationTransitions}가 먼저 막아 001 코드({@code
 * RESERVATION_TRANSITION}, {@code INVALID_MEASUREMENT})로 확인한다. 모르는 무효 사유 코드와 사용자당 대기·예약 두 개는 003
 * hook이 막는다.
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

  @Test
  @Disabled(
      "[1.6.0-보류] 재측정 RESERVED 전이 전제(001 T227에서 새 RESERVED 거절). 003 T109에서 새 여정 시작·계속 흐름으로 다시 씀")
  @DisplayName("취소된 교체 예약을 다시 RESERVED로 돌리면 422다")
  void rejectsCancelledBackToReserved() {
    TestAccount account = createAccount();
    MeasurementResult m = reassessment(account);
    LadderReservation reserved = reserved(awaiting(m.id(), LadderBoundary.NEXT_STAGE_RUN));
    LadderReservation cancelled = reserved.withStatus(LadderReservationStatus.CANCELLED);
    MvcResult first =
        post(
            account,
            SYNC,
            mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(cancelled)));
    assertEquals(200, first.getResponse().getStatus(), body(first));

    MvcResult result = post(account, SYNC, mutation(1).withLadderReservations(List.of(reserved)));

    assertRejected(result, "RESERVATION_TRANSITION");
  }

  @Test
  @DisplayName("사용자당 대기 제안이 둘이 되면 422 RESERVATION_TRANSITION_INVALID다")
  void rejectsTwoAwaiting() {
    TestAccount account = createAccount();
    MeasurementResult a = reassessment(account);
    MeasurementResult b = reassessment(account);

    MvcResult result =
        post(
            account,
            SYNC,
            mutation(0)
                .withMeasurements(List.of(a, b))
                .withLadderReservations(
                    List.of(
                        awaiting(a.id(), LadderBoundary.NEXT_STAGE_RUN),
                        awaiting(b.id(), LadderBoundary.NEXT_STAGE_RUN))));

    assertRejected(result, "RESERVATION_TRANSITION_INVALID");
  }

  @Test
  @DisplayName("사용자당 RESERVED가 둘이 되면 422 RESERVATION_TRANSITION_INVALID다")
  void rejectsTwoReserved() {
    TestAccount account = createAccount();
    MeasurementResult a = reassessment(account);
    MeasurementResult b = reassessment(account);
    LadderReservation first = reserved(awaiting(a.id(), LadderBoundary.NEXT_STAGE_RUN));
    LadderReservation second = reserved(awaiting(b.id(), LadderBoundary.NEXT_STAGE_RUN));

    MvcResult result =
        post(
            account,
            SYNC,
            mutation(0)
                .withMeasurements(List.of(a, b))
                .withLadderReservations(List.of(first, second)));

    assertRejected(result, "RESERVATION_TRANSITION_INVALID");
  }

  @Test
  @Disabled(
      "[1.6.0-보류] 재측정 RESERVED 전이 전제(001 T227에서 새 RESERVED 거절). 003 T109에서 새 여정 시작·계속 흐름으로 다시 씀")
  @DisplayName("다시 새로 짜기는 앞선 RESERVED 취소와 함께 보내면 받는다")
  void acceptsReplacingReserved() {
    TestAccount account = createAccount();
    MeasurementResult a = reassessment(account);
    LadderReservation first = reserved(awaiting(a.id(), LadderBoundary.NEXT_STAGE_RUN));
    MvcResult saved =
        post(
            account,
            SYNC,
            mutation(0).withMeasurements(List.of(a)).withLadderReservations(List.of(first)));
    assertEquals(200, saved.getResponse().getStatus(), body(saved));
    MeasurementResult b = reassessment(account);
    LadderReservation second = reserved(awaiting(b.id(), LadderBoundary.NEXT_STAGE_RUN));

    MvcResult result =
        post(
            account,
            SYNC,
            mutation(1)
                .withMeasurements(List.of(b))
                .withLadderReservations(
                    List.of(first.withStatus(LadderReservationStatus.CANCELLED), second)));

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
