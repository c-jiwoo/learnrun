package com.learnrun.admin.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.AdminApiTest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** 016 T038: 세션 강제 만료·탈퇴 처리와 조치 감사(spec US4, FR-021~025). */
class AdminUserActionIntegrationTest extends AdminApiTest {

  @Test
  @DisplayName("세션 강제 만료는 두 기기 세션을 모두 끊고 유저 데이터는 그대로다")
  void revokeSessions() {
    String subject = "google-" + UUID.randomUUID();
    JsonNode first = signedUp(subject);
    JsonNode second = json(signIn(subject));
    UUID userId = UUID.fromString(first.get("userId").asText());
    String token = operatorToken();

    MvcResult result =
        admin(
            post(ADMIN + "/users/" + userId + ":revoke-sessions"),
            Map.of("reason", "기기 분실 문의"),
            token);

    assertEquals(200, result.getResponse().getStatus());
    assertEquals(2, json(result).get("revokedCount").asInt());
    assertEquals(401, refresh(first.get("refreshToken").asText()).getResponse().getStatus());
    assertEquals(401, refresh(second.get("refreshToken").asText()).getResponse().getStatus());
    assertEquals(
        "ACTIVE",
        jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, userId));
    Map<String, Object> audit =
        jdbc.queryForMap("SELECT kind, target_user_id, reason, outcome FROM admin_audit_log");
    assertEquals("REVOKE_SESSIONS", audit.get("kind"));
    assertEquals(userId, audit.get("target_user_id"));
    assertEquals("기기 분실 문의", audit.get("reason"));
    assertEquals("SUCCEEDED", audit.get("outcome"));
  }

  @Test
  @DisplayName("탈퇴 처리는 001 직접 탈퇴와 같은 상태·삭제 예정일·세션 폐기·이벤트를 만든다")
  void requestDeletion() {
    JsonNode pair = signedUp();
    UUID userId = UUID.fromString(pair.get("userId").asText());
    String token = operatorToken();

    MvcResult result = requestDeletion(token, userId, "본인 요청(메일)", "러너");

    assertEquals(200, result.getResponse().getStatus());
    Instant requestedAt = Instant.parse(json(result).get("deletionRequestedAt").asText());
    assertEquals(
        requestedAt.plus(Duration.ofDays(30)), Instant.parse(json(result).get("purgeAt").asText()));
    assertEquals(
        "DELETION_PENDING",
        jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, userId));
    assertEquals(401, refresh(pair.get("refreshToken").asText()).getResponse().getStatus());
    assertEquals(1, deletionEvents.getEvents().size());
    assertEquals(
        "SUCCEEDED", jdbc.queryForObject("SELECT outcome FROM admin_audit_log", String.class));
  }

  @Test
  @DisplayName("이미 탈퇴 대기면 409이고 실패로 감사 로그에 남는다")
  void alreadyPending() {
    UUID userId = UUID.fromString(signedUp().get("userId").asText());
    String token = operatorToken();
    requestDeletion(token, userId, "첫 요청", "러너");
    deletionEvents.getEvents().clear();

    MvcResult again = requestDeletion(token, userId, "두 번째 요청", "러너");

    assertEquals(409, again.getResponse().getStatus());
    assertEquals("ALREADY_DELETION_PENDING", errorCode(again));
    assertEquals(0, deletionEvents.getEvents().size());
    assertEquals(List.of("FAILED", "SUCCEEDED"), outcomes());
  }

  @Test
  @DisplayName("두 운영자가 동시에 탈퇴 처리를 해도 한 번만 적용되고 둘 다 감사 로그에 남는다")
  @SneakyThrows
  void concurrentDeletion() {
    UUID userId = UUID.fromString(signedUp().get("userId").asText());
    String first = operatorToken();
    String second = operatorToken();
    CountDownLatch start = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<Integer>> results = new ArrayList<>();
      for (String token : List.of(first, second)) {
        results.add(
            pool.submit(
                () -> {
                  start.await();
                  return requestDeletion(token, userId, "동시 요청", "러너").getResponse().getStatus();
                }));
      }
      start.countDown();
      List<Integer> statuses = new ArrayList<>();
      for (Future<Integer> result : results) {
        statuses.add(result.get());
      }

      assertEquals(List.of(200, 409), statuses.stream().sorted().toList());
    } finally {
      pool.shutdownNow();
    }
    assertEquals(1, deletionEvents.getEvents().size());
    assertEquals(List.of("FAILED", "SUCCEEDED"), outcomes());
  }

  @Test
  @DisplayName("운영자 본인 계정에는 조치할 수 없다")
  void selfActionForbidden() {
    UUID self = UUID.fromString(signedUp(OPERATOR_SUBJECT).get("userId").asText());
    String token = operatorToken();

    MvcResult revoke =
        admin(post(ADMIN + "/users/" + self + ":revoke-sessions"), Map.of("reason", "실수"), token);
    MvcResult delete = requestDeletion(token, self, "실수", "러너");

    assertEquals(409, revoke.getResponse().getStatus());
    assertEquals("SELF_ACTION_FORBIDDEN", errorCode(revoke));
    assertEquals(409, delete.getResponse().getStatus());
    assertEquals(
        "ACTIVE", jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, self));
  }

  @Test
  @DisplayName("닉네임이 다르면 422, 없는 유저면 404이고 둘 다 실패로 남는다")
  void nicknameMismatchAndMissing() {
    UUID userId = UUID.fromString(signedUp().get("userId").asText());
    String token = operatorToken();

    MvcResult mismatch = requestDeletion(token, userId, "본인 요청", "다른이름");
    MvcResult missing = requestDeletion(token, UUID.randomUUID(), "본인 요청", "러너");

    assertEquals(422, mismatch.getResponse().getStatus());
    assertEquals("NICKNAME_MISMATCH", errorCode(mismatch));
    assertEquals(404, missing.getResponse().getStatus());
    assertEquals(List.of("FAILED", "FAILED"), outcomes());
    assertEquals(
        "ACTIVE",
        jdbc.queryForObject("SELECT status FROM users WHERE id = ?", String.class, userId));
  }

  @Test
  @DisplayName("사유가 비었거나 200자를 넘으면 400이고 조치하지 않는다")
  void reasonValidation() {
    JsonNode pair = signedUp();
    UUID userId = UUID.fromString(pair.get("userId").asText());
    String token = operatorToken();

    MvcResult blank =
        admin(post(ADMIN + "/users/" + userId + ":revoke-sessions"), Map.of("reason", " "), token);
    MvcResult tooLong =
        adminInvalidRequest(
            post(ADMIN + "/users/" + userId + ":request-deletion"),
            Map.of("reason", "가".repeat(201), "confirmNickname", "러너"),
            token);

    assertEquals(400, blank.getResponse().getStatus());
    assertEquals(400, tooLong.getResponse().getStatus());
    assertEquals(200, refresh(pair.get("refreshToken").asText()).getResponse().getStatus());
    assertEquals(List.of(), outcomes());
  }

  private MvcResult requestDeletion(
      String token, UUID userId, String reason, String confirmNickname) {
    return admin(
        post(ADMIN + "/users/" + userId + ":request-deletion"),
        Map.of("reason", reason, "confirmNickname", confirmNickname),
        token);
  }

  private List<String> outcomes() {
    return jdbc.queryForList(
        "SELECT outcome FROM admin_audit_log WHERE kind IN ('REVOKE_SESSIONS', 'REQUEST_DELETION') ORDER BY outcome",
        String.class);
  }
}
