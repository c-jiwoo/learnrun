package com.learnrun.onboarding;

import static com.learnrun.stage.FoundationSamples.mutation;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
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

  /** 2026-10-14(수) 서울에서 RECORD 5km → 새 목표 변경. 적용일은 10-19(월). */
  private static GoalChange recordGoal(double distanceMeters, Long targetTimeMs) {
    ObjectNode previous =
        JsonNodeFactory.instance.objectNode().put("axis", "RECORD").put("distanceMeters", 5_000.0);
    ObjectNode next =
        JsonNodeFactory.instance
            .objectNode()
            .put("axis", "RECORD")
            .put("distanceMeters", distanceMeters);
    if (targetTimeMs != null) {
      next.put("targetTimeMs", targetTimeMs);
    }
    return new GoalChange(
        UUID.randomUUID(),
        GoalChangeField.GOAL,
        previous,
        next,
        Instant.parse("2026-10-14T03:00:00Z"),
        LocalDate.of(2026, 10, 19),
        "Asia/Seoul",
        GoalChangeStatus.PENDING,
        null,
        null);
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
