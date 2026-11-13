package com.learnrun.admin.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.AdminApiTest;
import com.learnrun.feedback.weekly.WeeklyReportFixture;
import com.learnrun.feedback.weekly.notify.LoggingWeeklyReportPushPublisher;
import com.learnrun.feedback.weekly.notify.WeeklyReportNotifier;
import com.learnrun.feedback.weekly.notify.WeeklyReportPushPublisher;
import com.learnrun.friends.notify.FriendPushMessage;
import com.learnrun.friends.notify.FriendPushPublisher;
import com.learnrun.friends.notify.LoggingFriendPushPublisher;
import com.learnrun.friends.push.PushDeviceService;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.TestAccount;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 019 T040: 운영자 푸시 조작(019 FR-026~028, research R17). 테스트 서버는 push provider가 log라 검사를 다 통과하면 로그
 * publisher로 넘어가고 결과는 PUSH_DISABLED다. 시계는 2026-10-27 12:00(서울, 월)로 두고 지난주는 2026-10-19 주다.
 */
class AdminPushActionIntegrationTest extends AdminApiTest {
  private static final Instant SEOUL_MONDAY_NOON = Instant.parse("2026-10-27T03:00:00Z");

  @Autowired RunSyncService runSync;
  @Autowired PushDeviceService devices;
  @Autowired WeeklyReportNotifier notifier;
  // 기본은 로그 publisher 그대로 동작하고, 실제 발송 경로는 테스트마다 delivers()만 true로 바꿔 본다.
  @MockitoSpyBean WeeklyReportPushPublisher weeklyPublisher;
  @MockitoSpyBean FriendPushPublisher friendPublisher;

  private LoggingWeeklyReportPushPublisher weeklySent;
  private LoggingFriendPushPublisher friendSent;

  @BeforeEach
  void prepare() {
    weeklySent = (LoggingWeeklyReportPushPublisher) weeklyPublisher;
    friendSent = (LoggingFriendPushPublisher) friendPublisher;
    weeklySent.clear();
    friendSent.clear();
    // 가입·운영자 토큰도 이 시각에 만든다.
    clock.setNow(SEOUL_MONDAY_NOON);
  }

  @Test
  @DisplayName("주간 리포트 보내기는 지난주 리포트를 만들고 시간대와 관계없이 바로 보내며 정기 알림은 다시 보내지 않는다")
  void sendWeeklyReport() {
    UUID userId = userWithRuns(true);
    String token = operatorToken();

    MvcResult result = sendWeekly(token, userId, "QA 주간 리포트 확인");

    assertEquals(200, result.getResponse().getStatus());
    assertEquals("PUSH_DISABLED", json(result).get("result").asText());
    assertEquals(WeeklyReportFixture.WEEK.toString(), json(result).get("weekStart").asText());
    Map<String, Object> report =
        jdbc.queryForMap(
            "SELECT notify_state, notified_at FROM weekly_reports WHERE user_id = ? AND week_start = ?",
            userId,
            WeeklyReportFixture.WEEK);
    assertEquals("SENT", report.get("notify_state"));
    assertEquals(SEOUL_MONDAY_NOON, ((Timestamp) report.get("notified_at")).toInstant());
    assertEquals(1, weeklySent.sent().size());
    assertEquals(
        WeeklyReportFixture.WEEK.toString(), weeklySent.sent().getFirst().data().get("weekStart"));
    assertEquals(0, notifier.runTick(clock.instant()));
    assertEquals(1, weeklySent.sent().size());
    Map<String, Object> audit =
        jdbc.queryForMap("SELECT kind, target_user_id, reason, outcome FROM admin_audit_log");
    assertEquals("SEND_WEEKLY_REPORT", audit.get("kind"));
    assertEquals(userId, audit.get("target_user_id"));
    assertEquals("QA 주간 리포트 확인", audit.get("reason"));
    assertEquals("SUCCEEDED", audit.get("outcome"));

    // 이미 있는 리포트면 새로 만들지 않고 운영자 요청대로 다시 보낸다.
    MvcResult again = sendWeekly(token, userId, "다시 확인");
    assertEquals("PUSH_DISABLED", json(again).get("result").asText());
    assertEquals(1, count("weekly_reports", userId));
    assertEquals(2, weeklySent.sent().size());
  }

  @Test
  @DisplayName("주간 리포트 알림을 꺼 둔 유저에게는 보내지 않고 정기 알림 상태도 그대로 둔다")
  void weeklyReceiveOff() {
    UUID userId = userWithRuns(true);
    jdbc.update(
        "UPDATE user_profiles SET weekly_report_notification_receive = false WHERE user_id = ?",
        userId);

    MvcResult result = sendWeekly(operatorToken(), userId, "QA");

    assertEquals("RECEIVE_OFF", json(result).get("result").asText());
    assertEquals(
        "WAITING",
        jdbc.queryForObject(
            "SELECT notify_state FROM weekly_reports WHERE user_id = ?", String.class, userId));
    assertTrue(weeklySent.sent().isEmpty());
  }

  @Test
  @DisplayName("기기가 없으면 NO_DEVICE, run이 없으면 NO_RUNS, 정상 계정이 아니면 NOT_ACTIVE다")
  void weeklyNotSent() {
    String token = operatorToken();
    UUID noDevice = userWithRuns(false);
    assertEquals("NO_DEVICE", json(sendWeekly(token, noDevice, "QA")).get("result").asText());

    UUID noRuns = UUID.fromString(signedUp().get("userId").asText());
    JsonNode none = json(sendWeekly(token, noRuns, "QA"));
    assertEquals("NO_RUNS", none.get("result").asText());
    assertTrue(none.get("weekStart").isNull());

    UUID pending = userWithRuns(true);
    pending(pending);
    JsonNode notActive = json(sendWeekly(token, pending, "QA"));
    assertEquals("NOT_ACTIVE", notActive.get("result").asText());
    assertEquals(0, count("weekly_reports", pending));
    assertTrue(weeklySent.sent().isEmpty());
    assertEquals(
        3,
        jdbc.queryForObject(
            "SELECT count(*) FROM admin_audit_log WHERE kind = 'SEND_WEEKLY_REPORT' AND outcome = 'SUCCEEDED'",
            Integer.class));
  }

  @Test
  @DisplayName("push provider가 실제로 보내는 구현이면 주간 리포트 보내기와 테스트 알림 결과는 SENT다")
  void sentWhenProviderDelivers() {
    doReturn(true).when(weeklyPublisher).delivers();
    doReturn(true).when(friendPublisher).delivers();
    UUID weeklyUser = userWithRuns(true);
    UUID testUser = userWithDevice();
    String token = operatorToken();

    assertEquals("SENT", json(sendWeekly(token, weeklyUser, "실제 발송 확인")).get("result").asText());
    assertEquals(1, weeklySent.sent().size());
    for (String type :
        List.of(
            "WEEKLY_REPORT_READY",
            "FRIEND_REQUEST_RECEIVED",
            "FRIEND_REQUEST_ACCEPTED",
            "FRIEND_RUN_FINISHED")) {
      assertEquals(
          "SENT", json(sendTest(token, testUser, type, "실제 발송 확인")).get("result").asText());
    }
    assertEquals(2, weeklySent.sent().size());
    assertEquals(3, friendSent.sent().size());
  }

  @Test
  @DisplayName("커밋 뒤 발송이 예외로 실패해도 응답과 감사 기록은 성공으로 남고 리포트는 SENT라 정기 알림이 다시 보내지 않는다")
  void publishFailureAfterCommit() {
    doReturn(true).when(weeklyPublisher).delivers();
    doThrow(new IllegalStateException("fcm down")).when(weeklyPublisher).publish(any());
    UUID userId = userWithRuns(true);

    MvcResult result = sendWeekly(operatorToken(), userId, "발송 실패 확인");

    assertEquals(200, result.getResponse().getStatus());
    assertEquals("SENT", json(result).get("result").asText());
    assertEquals(
        "SENT",
        jdbc.queryForObject(
            "SELECT notify_state FROM weekly_reports WHERE user_id = ?", String.class, userId));
    assertEquals(
        "SUCCEEDED",
        jdbc.queryForObject(
            "SELECT outcome FROM admin_audit_log WHERE kind = 'SEND_WEEKLY_REPORT'", String.class));
  }

  @Test
  @DisplayName("테스트 알림은 네 종류 모두 '테스트' 이름으로 보내고 친구 요청·리포트를 만들지 않는다")
  void sendTestPush() {
    UUID userId = userWithDevice();
    String token = operatorToken();

    for (String type :
        List.of(
            "WEEKLY_REPORT_READY",
            "FRIEND_REQUEST_RECEIVED",
            "FRIEND_REQUEST_ACCEPTED",
            "FRIEND_RUN_FINISHED")) {
      MvcResult result = sendTest(token, userId, type, "QA 알림 확인");
      assertEquals(200, result.getResponse().getStatus());
      assertEquals("PUSH_DISABLED", json(result).get("result").asText());
    }

    assertEquals(1, weeklySent.sent().size());
    // 리포트가 없으면 지난주를 담는다.
    assertEquals(
        WeeklyReportFixture.WEEK.toString(), weeklySent.sent().getFirst().data().get("weekStart"));
    List<FriendPushMessage.Type> types =
        friendSent.sent().stream().map(sent -> sent.message().type()).toList();
    assertEquals(
        List.of(
            FriendPushMessage.Type.FRIEND_REQUEST_RECEIVED,
            FriendPushMessage.Type.FRIEND_REQUEST_ACCEPTED,
            FriendPushMessage.Type.FRIEND_RUN_FINISHED),
        types);
    assertTrue(
        friendSent.sent().stream().allMatch(sent -> "테스트".equals(sent.message().nickname())));
    assertEquals(0, count("weekly_reports", userId));
    assertEquals(0, count("friend_requests"));
    assertEquals(
        4,
        jdbc.queryForObject(
            "SELECT count(*) FROM admin_audit_log WHERE kind = 'SEND_TEST_PUSH' AND reason = 'QA 알림 확인'",
            Integer.class));
  }

  @Test
  @DisplayName("친구 알림을 꺼 두면 러닝 완료 테스트는 RECEIVE_OFF이고 요청 알림은 실제처럼 보낸다")
  void testPushReceiveOff() {
    UUID userId = userWithDevice();
    jdbc.update(
        "UPDATE user_profiles SET friend_notification_receive = false, weekly_report_notification_receive = false WHERE user_id = ?",
        userId);
    String token = operatorToken();

    assertEquals(
        "RECEIVE_OFF",
        json(sendTest(token, userId, "FRIEND_RUN_FINISHED", "QA")).get("result").asText());
    assertEquals(
        "RECEIVE_OFF",
        json(sendTest(token, userId, "WEEKLY_REPORT_READY", "QA")).get("result").asText());
    assertEquals(
        "PUSH_DISABLED",
        json(sendTest(token, userId, "FRIEND_REQUEST_RECEIVED", "QA")).get("result").asText());
    assertEquals(1, friendSent.sent().size());
    assertTrue(weeklySent.sent().isEmpty());
  }

  @Test
  @DisplayName("기기가 없으면 NO_DEVICE, 정상 계정이 아니면 NOT_ACTIVE다")
  void testPushNotSent() {
    String token = operatorToken();
    UUID noDevice = UUID.fromString(signedUp().get("userId").asText());
    assertEquals(
        "NO_DEVICE",
        json(sendTest(token, noDevice, "FRIEND_REQUEST_ACCEPTED", "QA")).get("result").asText());

    UUID pending = userWithDevice();
    pending(pending);
    assertEquals(
        "NOT_ACTIVE",
        json(sendTest(token, pending, "FRIEND_REQUEST_ACCEPTED", "QA")).get("result").asText());
    assertTrue(friendSent.sent().isEmpty());
  }

  @Test
  @DisplayName("없는 유저는 404이고 실패로 감사 로그에 남는다. 사유가 없거나 종류가 틀리면 400이다")
  void failures() {
    String token = operatorToken();
    UUID missing = UUID.randomUUID();

    MvcResult notFound = sendTest(token, missing, "FRIEND_REQUEST_RECEIVED", "QA");
    assertEquals(404, notFound.getResponse().getStatus());
    assertEquals("USER_NOT_FOUND", errorCode(notFound));
    Map<String, Object> audit =
        jdbc.queryForMap("SELECT kind, outcome, failure_code FROM admin_audit_log");
    assertEquals("SEND_TEST_PUSH", audit.get("kind"));
    assertEquals("FAILED", audit.get("outcome"));
    assertEquals("USER_NOT_FOUND", audit.get("failure_code"));
    assertEquals(404, sendWeekly(token, missing, "QA").getResponse().getStatus());

    UUID userId = userWithDevice();
    MvcResult blank =
        adminInvalidRequest(
            post(ADMIN + "/users/" + userId + ":send-weekly-report"), Map.of("reason", " "), token);
    assertEquals(400, blank.getResponse().getStatus());
    MvcResult wrongType =
        adminInvalidRequest(
            post(ADMIN + "/users/" + userId + ":send-test-push"),
            Map.of("type", "MARKETING", "reason", "QA"),
            token);
    assertEquals(400, wrongType.getResponse().getStatus());
    assertTrue(friendSent.sent().isEmpty());
  }

  private MvcResult sendWeekly(String token, UUID userId, String reason) {
    return admin(
        post(ADMIN + "/users/" + userId + ":send-weekly-report"), Map.of("reason", reason), token);
  }

  private MvcResult sendTest(String token, UUID userId, String type, String reason) {
    return admin(
        post(ADMIN + "/users/" + userId + ":send-test-push"),
        Map.of("type", type, "reason", reason),
        token);
  }

  /** 기기를 등록한 가입 유저. */
  private UUID userWithDevice() {
    UUID userId = UUID.fromString(signedUp().get("userId").asText());
    devices.register(userId, UUID.randomUUID(), "token-" + userId, "ANDROID", "1");
    return userId;
  }

  private void pending(UUID userId) {
    jdbc.update(
        """
        UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = now(),
            purge_at = now() + interval '30 days'
        WHERE id = ?""",
        userId);
  }

  /** 지난주(2026-10-19 주) 서울 run 셋이 있는 가입 유저. 가입 때 동의는 fixture가 2026-10-20 동의로 바꾼다. */
  private UUID userWithRuns(boolean device) {
    UUID userId = UUID.fromString(signedUp().get("userId").asText());
    if (device) {
      devices.register(userId, UUID.randomUUID(), "token-" + userId, "ANDROID", "1");
    }
    jdbc.update("DELETE FROM consent_records WHERE user_id = ? AND kind = 'AI_FEEDBACK'", userId);
    new WeeklyReportFixture(runSync, objectMapper, jdbc)
        .threeRuns(new TestAccount(userId, UUID.randomUUID(), "unused"));
    return userId;
  }
}
