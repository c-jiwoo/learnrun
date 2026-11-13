package com.learnrun.push;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.shared.event.AccountDeletionRequested;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code PUT·DELETE /me/push-devices/{deviceId}}(018 주간 리포트 알림이 쓰는 FCM 기기 등록). 같은 기기는 갱신하고, 같은
 * token이 다른 계정에 있으면 그 행을 지운다. 응답·로그에 token 원문이 없고, 계정 삭제 요청 뒤 기기 행이 지워진다.
 */
@ExtendWith(OutputCaptureExtension.class)
class PushDeviceIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String API = "/api/v1/me";
  private static final String TOKEN = "fcm-token-" + "x".repeat(140);

  @Autowired ApplicationEventPublisher events;
  @Autowired TransactionTemplate transactions;
  @Autowired PushDeviceService devices;

  @Test
  void 등록하고_같은_기기는_갱신한다(CapturedOutput output) {
    TestAccount me = createAccount();
    UUID device = UUID.randomUUID();

    MvcResult first = put(me, device, body(TOKEN, "1.0.0"), 204);
    Instant firstSeen = lastSeen(me, device);
    put(me, device, body(TOKEN + "-new", "1.1.0"), 204);

    assertEquals("", body(first));
    assertEquals(1, count(me.userId()));
    assertEquals(
        TOKEN + "-new",
        jdbc.queryForObject(
            "SELECT fcm_token FROM push_devices WHERE user_id = ?", String.class, me.userId()));
    assertFalse(lastSeen(me, device).isBefore(firstSeen));
    assertFalse(output.getAll().contains(TOKEN), "로그에 token 원문이 없다");
  }

  @Test
  void 같은_token이_다른_계정에_있으면_그_행을_지운다() {
    TestAccount before = createAccount();
    TestAccount after = createAccount();
    UUID device = UUID.randomUUID();
    put(before, device, body(TOKEN, "1.0.0"), 204);

    put(after, device, body(TOKEN, "1.0.0"), 204);

    assertEquals(0, count(before.userId()));
    assertEquals(1, count(after.userId()));
  }

  @Test
  void token_형식이_틀리면_400이다() {
    TestAccount me = createAccount();

    assertEquals(
        "VALIDATION_FAILED", errorCode(put(me, UUID.randomUUID(), body("", "1.0.0"), 400)));
    assertEquals(
        "VALIDATION_FAILED",
        errorCode(put(me, UUID.randomUUID(), body("t".repeat(4097), "1.0.0"), 400)));
    assertEquals(0, count(me.userId()));
  }

  @Test
  void 삭제는_없어도_204이고_내_기기만_지운다() {
    TestAccount me = createAccount();
    TestAccount other = createAccount();
    UUID device = UUID.randomUUID();
    put(other, device, body(TOKEN, "1.0.0"), 204);

    delete(me, device);
    delete(me, UUID.randomUUID());

    assertEquals(1, count(other.userId()));
    put(me, device, body(TOKEN + "-me", "1.0.0"), 204);
    delete(me, device);
    assertEquals(0, count(me.userId()));
  }

  @Test
  void 계정_삭제_요청_뒤_기기_행이_지워진다() {
    TestAccount me = createAccount();
    put(me, UUID.randomUUID(), body(TOKEN, "1.0.0"), 204);

    transactions.executeWithoutResult(
        status ->
            events.publishEvent(new AccountDeletionRequested(this, me.userId(), Instant.now())));

    assertEquals(0, count(me.userId()));
  }

  @Test
  void 받는_사람의_기기를_모두_돌려주고_문자열에_token이_없다() {
    TestAccount me = createAccount();
    put(me, UUID.randomUUID(), body(TOKEN + "-1", "1.0.0"), 204);
    put(me, UUID.randomUUID(), body(TOKEN + "-2", "1.0.0"), 204);

    assertEquals(2, devices.devicesOf(me.userId()).size());
    assertTrue(devices.devicesOf(me.userId()).getFirst().toString().contains("***"));
    assertFalse(devices.devicesOf(me.userId()).getFirst().toString().contains(TOKEN));
  }

  private MvcResult put(TestAccount account, UUID device, Map<String, String> body, int expected) {
    return send(
        account, MockMvcRequestBuilders.put(API + "/push-devices/" + device), body, expected);
  }

  private void delete(TestAccount account, UUID device) {
    send(account, MockMvcRequestBuilders.delete(API + "/push-devices/" + device), null, 204);
  }

  private static Map<String, String> body(String token, String appVersion) {
    return Map.of("fcmToken", token, "platform", "ANDROID", "appVersion", appVersion);
  }

  private int count(UUID userId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM push_devices WHERE user_id = ?", Integer.class, userId);
  }

  private Instant lastSeen(TestAccount account, UUID device) {
    return jdbc.queryForObject(
            "SELECT last_seen_at FROM push_devices WHERE user_id = ? AND device_id = ?",
            Timestamp.class,
            account.userId(),
            device)
        .toInstant();
  }

  private String errorCode(MvcResult result) {
    return json(result).path("error").path("code").asText();
  }

  @SneakyThrows
  private String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  @SneakyThrows
  private MvcResult send(
      TestAccount account,
      MockHttpServletRequestBuilder builder,
      @Nullable Object body,
      int expected) {
    builder.header("Authorization", "Bearer " + account.accessToken());
    if (body != null) {
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(objectMapper.writeValueAsString(body));
    }
    MvcResult result = mockMvc.perform(builder).andReturn();
    if (result.getResponse().getStatus() != expected) {
      throw new AssertionError(
          "expected "
              + expected
              + " but "
              + result.getResponse().getStatus()
              + ": "
              + body(result));
    }
    return result;
  }
}
