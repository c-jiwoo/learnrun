package com.learnrun.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 친구 기능(014)을 지운 뒤의 구버전 앱 호환. 이미 배포된 앱은 프로필 PATCH에 친구 필드 세 개를 보낼 수 있고, 응답의 {@code
 * friendNotificationPublic}을 필수로 읽는다. 서버는 세 키를 400 없이 무시하고, 응답에는 {@code
 * friendNotificationPublic=false}만 고정으로 넣는다. 응답은 001 계약과 대조한다.
 */
class ProfileRetiredFriendFieldsIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String PROFILE = "/api/v1/me/profile";

  private TestAccount account;

  @BeforeEach
  void signUp() {
    account = createAccount();
  }

  @Test
  @DisplayName("응답에는 friendNotificationPublic=false만 남고 받기·질문 시각은 없다")
  void responseKeepsOnlyPublicFlag() {
    JsonNode fields = fields(get(account, PROFILE));

    assertTrue(fields.has("friendNotificationPublic"));
    assertFalse(fields.get("friendNotificationPublic").asBoolean());
    assertFalse(fields.has("friendNotificationReceive"));
    assertFalse(fields.has("friendSharePromptedAt"));
  }

  @Test
  @DisplayName("구버전 앱이 친구 필드 세 개를 보내도 200이고 값은 무시한다")
  void ignoresRetiredFieldsFromOlderApps() {
    Map<String, Object> retired = new LinkedHashMap<>();
    retired.put("friendNotificationPublic", true);
    retired.put("friendNotificationReceive", false);
    retired.put("friendSharePromptedAt", "2026-10-26T01:02:03Z");
    retired.put("weeklyReportNotificationReceive", false);

    MvcResult result = patchProfile(retired);

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode fields = fields(result);
    assertFalse(fields.get("friendNotificationPublic").asBoolean());
    assertFalse(fields.has("friendNotificationReceive"));
    assertFalse(fields.has("friendSharePromptedAt"));
    assertFalse(fields.get("weeklyReportNotificationReceive").asBoolean());
  }

  @Test
  @DisplayName("친구 필드만 보내도, 형식이 틀리거나 null이어도 400이 아니다")
  void ignoresRetiredFieldsEvenWhenMalformed() {
    Map<String, Object> malformed = new LinkedHashMap<>();
    malformed.put("friendNotificationPublic", null);
    malformed.put("friendNotificationReceive", "yes");
    malformed.put("friendSharePromptedAt", "어제");

    MvcResult result = patchProfile(malformed);

    assertEquals(200, result.getResponse().getStatus(), body(result));
    assertFalse(fields(result).get("friendNotificationPublic").asBoolean());
  }

  @Test
  @DisplayName("지운 맞춤 질문 답·워치 연결 이력도 400 없이 무시하고 응답에는 null·false로 남는다")
  void ignoresRetiredRunAnswerAndWatchConnected() {
    Map<String, Object> retired = new LinkedHashMap<>();
    retired.put("continuousRunAnswerMinutes", 10);
    retired.put("watchConnected", true);

    MvcResult result = patchProfile(retired);

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode profile = json(result).get("profile");
    assertTrue(profile.get("fields").get("continuousRunAnswerMinutes").isNull());
    assertFalse(profile.get("watchConnected").asBoolean());
  }

  private MvcResult patchProfile(Map<String, Object> fields) {
    // 형식이 틀린 값도 보내므로 요청은 계약과 대조하지 않는다. 응답은 call이 대조한다.
    return call(
        account, patch(PROFILE), Map.of("mutationId", UUID.randomUUID(), "fields", fields), false);
  }

  private JsonNode fields(MvcResult result) {
    return json(result).at("/profile/fields");
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  @SneakyThrows
  private String body(MvcResult result) {
    return result.getResponse().getContentAsString();
  }
}
