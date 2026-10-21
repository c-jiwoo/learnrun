package com.learnrun.onboarding;

import static com.learnrun.stage.FoundationSamples.mutation;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.learnrun.stage.GoalChange;
import com.learnrun.stage.GoalChangeField;
import com.learnrun.stage.GoalChangeStatus;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T094: 목표 변경 예약({@code POST /me/foundation:sync}의 GOAL 예약)의 새 목표 값도 앱과 같은 범위 규칙으로 막는다(research
 * R8). 온보딩 뒤 목표를 바꾸는 유일한 경로다. 테스트 계정 프로필은 RECORD 5km다.
 */
class GoalChangeRangeValidationTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/foundation:sync";

  @Test
  void rejectsTargetTimeOutOfRange() {
    TestAccount account = createAccount();

    // 5km를 5분: 1km당 1분이라 2~15분 밖이다.
    MvcResult result =
        post(account, SYNC, mutation(0).withGoalChanges(List.of(recordGoal(5_000.0, 300_000L))));

    assertRejected(result, GoalInputPolicy.TARGET_TIME_OUT_OF_RANGE, "newValue.targetTimeMs");
    assertEquals(0, count(account));
  }

  @Test
  void rejectsDistanceNotOnHalfKilometerStep() {
    TestAccount account = createAccount();

    MvcResult result =
        post(account, SYNC, mutation(0).withGoalChanges(List.of(recordGoal(5_300.0, null))));

    assertRejected(result, GoalInputPolicy.DISTANCE_STEP_MISMATCH, "newValue.distanceMeters");
    assertEquals(0, count(account));
  }

  @Test
  @SneakyThrows
  void acceptsGoalInRange() {
    TestAccount account = createAccount();

    // 10km를 50분: 1km당 5분.
    MvcResult result =
        post(account, SYNC, mutation(0).withGoalChanges(List.of(recordGoal(10_000.0, 3_000_000L))));

    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    assertEquals(1, count(account));
  }

  @Test
  void rejectsDurationOutOfRange() {
    TestAccount account = createAccount();
    ObjectNode next = goal("DURATION").put("durationMs", 1L);

    MvcResult result = post(account, SYNC, mutation(0).withGoalChanges(List.of(goalChange(next))));

    assertRejected(result, GoalInputPolicy.DURATION_OUT_OF_RANGE, "newValue.durationMs");
    assertEquals(0, count(account));
  }

  @Test
  void rejectsDistanceOutOfRange() {
    TestAccount account = createAccount();
    ObjectNode next = goal("DISTANCE").put("distanceMeters", 43_000.0);

    MvcResult result = post(account, SYNC, mutation(0).withGoalChanges(List.of(goalChange(next))));

    assertRejected(result, GoalInputPolicy.DISTANCE_OUT_OF_RANGE, "newValue.distanceMeters");
    assertEquals(0, count(account));
  }

  @Test
  @SneakyThrows
  void axisChangeIsNotChecked() {
    TestAccount account = createAccount();
    GoalChange axis =
        change(
            GoalChangeField.AXIS,
            TextNode.valueOf("RECORD"),
            TextNode.valueOf("DURATION"),
            GoalChangeStatus.PENDING);

    MvcResult result = post(account, SYNC, mutation(0).withGoalChanges(List.of(axis)));

    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    assertEquals(1, count(account));
  }

  // 취소된 예약은 적용되지 않으므로 새 값을 검사하지 않는다(PENDING만 본다).
  @Test
  @SneakyThrows
  void cancelledChangeIsNotChecked() {
    TestAccount account = createAccount();
    GoalChange cancelled =
        change(
            GoalChangeField.GOAL,
            recordPrevious(),
            goal("RECORD").put("distanceMeters", 5_300.0),
            GoalChangeStatus.CANCELLED);

    MvcResult result = post(account, SYNC, mutation(0).withGoalChanges(List.of(cancelled)));

    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
  }

  // RECORD 거리 누락은 001 FoundationPayloadValidator가 hook보다 먼저 400으로 막는다. 그래서 예약 경로에서는
  // GoalInputPolicy의 TARGET_DISTANCE_REQUIRED가 나오지 않는다.
  @Test
  @SneakyThrows
  void recordWithoutDistanceIsRejectedBy001First() {
    TestAccount account = createAccount();
    ObjectNode next = goal("RECORD").put("targetTimeMs", 1_800_000L);

    MvcResult result = post(account, SYNC, mutation(0).withGoalChanges(List.of(goalChange(next))));

    assertEquals(400, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    assertEquals(0, count(account));
  }

  /** 2026-10-14(수) 서울에서 RECORD 5km → 새 목표 변경. 적용일은 10-19(월). */
  private static GoalChange recordGoal(double distanceMeters, Long targetTimeMs) {
    ObjectNode next = goal("RECORD").put("distanceMeters", distanceMeters);
    if (targetTimeMs != null) {
      next.put("targetTimeMs", targetTimeMs);
    }
    return goalChange(next);
  }

  private static GoalChange goalChange(JsonNode next) {
    return change(GoalChangeField.GOAL, recordPrevious(), next, GoalChangeStatus.PENDING);
  }

  private static ObjectNode goal(String axis) {
    return JsonNodeFactory.instance.objectNode().put("axis", axis);
  }

  // 테스트 계정 프로필의 현재 목표.
  private static ObjectNode recordPrevious() {
    return goal("RECORD").put("distanceMeters", 5_000.0);
  }

  private static GoalChange change(
      GoalChangeField field, JsonNode previous, JsonNode next, GoalChangeStatus status) {
    Instant changedAt = Instant.parse("2026-10-14T03:00:00Z");
    return new GoalChange(
        UUID.randomUUID(),
        field,
        previous,
        next,
        changedAt,
        LocalDate.of(2026, 10, 19),
        "Asia/Seoul",
        status,
        null,
        status == GoalChangeStatus.CANCELLED ? changedAt.plusSeconds(3_600) : null);
  }

  @SneakyThrows
  private void assertRejected(MvcResult result, String code, String field) {
    assertEquals(422, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    JsonNode details =
        objectMapper.readTree(result.getResponse().getContentAsString()).at("/error/details");
    assertEquals(code, details.get("code").asText());
    assertEquals(field, details.get("field").asText());
  }

  private int count(TestAccount account) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM goal_change_reservations WHERE user_id = ?",
        Integer.class,
        account.userId());
  }
}
