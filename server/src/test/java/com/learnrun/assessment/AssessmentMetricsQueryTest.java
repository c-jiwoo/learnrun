package com.learnrun.assessment;

import static com.learnrun.stage.FoundationSamples.FIRST_GOAL;
import static com.learnrun.stage.FoundationSamples.awaiting;
import static com.learnrun.stage.FoundationSamples.measurement;
import static com.learnrun.stage.FoundationSamples.mutation;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.stage.LadderChoice;
import com.learnrun.stage.LadderReservation;
import com.learnrun.stage.LadderReservationStatus;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.stage.MeasurementType;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T066: quickstart 3절 SC-001·SC-003 집계 SQL을 서버 테스트 데이터로 돌린다(research R15).
 *
 * <p>SC-001이 읽는 {@code onboarding_progress}는 002 표라 아직 migration이 없다. 테스트에서는 같은 이름의 CTE로 온보딩 완료 시각을
 * 대신 넣고 SQL 본문은 quickstart 그대로 쓴다. 002 표가 생기면 CTE를 빼고 실제 표로 돌린다(tasks.md 협의 사항).
 */
class AssessmentMetricsQueryTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/foundation:sync";
  private static final Instant ONBOARDED = Instant.parse("2026-10-05T00:00:00Z");

  // quickstart SC-001
  private static final String SC_001 =
      """
      SELECT avg((EXISTS (
        SELECT 1 FROM measurement_results m
        WHERE m.user_id = o.user_id AND m.valid AND m.type = 'FIRST'
          AND m.measured_at <= o.completed_at + interval '7 days'))::int)
      FROM onboarding_progress o WHERE o.completed_at IS NOT NULL""";

  // quickstart SC-003
  private static final String SC_003 =
      """
      SELECT avg((r.selected_at - m.measured_at <= interval '1 minute')::int)
      FROM ladder_reservations r JOIN measurement_results m ON m.id = r.measurement_id
      WHERE m.valid AND r.selected_at IS NOT NULL""";

  @Test
  @DisplayName("SC-001: 온보딩 뒤 7일 안에 유효한 첫 측정을 끝낸 사용자 비율")
  void firstWeekValidAssessmentRate() {
    TestAccount inTime = createAccount();
    TestAccount late = createAccount();
    TestAccount none = createAccount();
    syncMeasurement(inTime, ONBOARDED.plus(Duration.ofDays(3)));
    syncMeasurement(late, ONBOARDED.plus(Duration.ofDays(8)));

    String onboarding =
        "WITH onboarding_progress(user_id, completed_at) AS (VALUES "
            + "(CAST(? AS uuid), CAST(? AS timestamptz)), "
            + "(CAST(? AS uuid), CAST(? AS timestamptz)), "
            + "(CAST(? AS uuid), CAST(? AS timestamptz))) ";
    Double rate =
        jdbc.queryForObject(
            onboarding + SC_001,
            Double.class,
            inTime.userId(),
            ONBOARDED.toString(),
            late.userId(),
            ONBOARDED.toString(),
            none.userId(),
            ONBOARDED.toString());

    assertEquals(1.0 / 3, rate, 1e-9);
  }

  @Test
  // SC-003 지표는 "첫 여정 시작"(APPLIED)이지만 집계 SQL은 상태와 관계없이 selected_at만 본다. 이 테스트는 SQL만 확인하므로
  // 서버에서 첫 여정 생성까지 재현하지 않고, 재측정 제안에 답한 시각(CANCELLED)으로 selected_at을 남긴다.
  @DisplayName("SC-003 집계 SQL: 유효 측정 뒤 1분 안에 selected_at이 남은 비율")
  void selectionWithinOneMinuteRate() {
    TestAccount fast = createAccount();
    TestAccount slow = createAccount();
    Instant measuredAt = Instant.parse("2026-10-12T01:00:00Z");
    syncSelection(fast, measuredAt, measuredAt.plusSeconds(45));
    syncSelection(slow, measuredAt, measuredAt.plusSeconds(300));

    Double rate = jdbc.queryForObject(SC_003, Double.class);

    assertEquals(0.5, rate, 1e-9);
  }

  private void syncMeasurement(TestAccount account, Instant measuredAt) {
    MeasurementResult m = measurement(insertRun(account.userId())).withMeasuredAt(measuredAt);
    MvcResult result = post(account, SYNC, mutation(0).withMeasurements(List.of(m)));
    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  // 측정 결과·대기 제안을 올린 뒤 답한 시각을 남긴다. 1.6.0에서 답은 "시작"(APPLIED, 여정 생성 동반)이나 재측정 "지금 여정
  // 계속"(CANCELLED)이다. 첫 여정 생성 없이 선택 시각만 남기려고 재측정 제안을 "지금 여정 계속"으로 닫는다(003 T109).
  private void syncSelection(TestAccount account, Instant measuredAt, Instant selectedAt) {
    MeasurementResult m =
        measurement(insertRun(account.userId()), MeasurementType.REASSESSMENT, null)
            .withMeasuredAt(measuredAt);
    LadderReservation waiting = awaiting(m.id());
    MvcResult saved =
        post(
            account,
            SYNC,
            mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(waiting)));
    assertEquals(200, saved.getResponse().getStatus(), body(saved));
    LadderReservation answered =
        waiting
            .withChoice(LadderChoice.DEFAULT)
            .withSelectedFirstGoal(FIRST_GOAL)
            .withSelectedAt(selectedAt)
            .withStatus(LadderReservationStatus.CANCELLED);
    MvcResult result = post(account, SYNC, mutation(1).withLadderReservations(List.of(answered)));
    assertEquals(200, result.getResponse().getStatus(), body(result));
  }

  @SneakyThrows
  private String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }
}
