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
 * 014 T008: 001 UserProfile 1.2.0 친구 필드(014 data-model 7절)를 {@code GET·PATCH /me/profile}로 읽고 쓴다.
 */
class ProfileFriendFieldsIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String PROFILE = "/api/v1/me/profile";

  private TestAccount account;

  @BeforeEach
  void signUp() {
    account = createAccount();
  }

  @Test
  @DisplayName("처음에는 알리기 꺼짐·받기 켜짐이고 질문 시각은 비어 있다")
  void defaults() {
    JsonNode fields = fields(get(account, PROFILE));

    assertFalse(fields.get("friendNotificationPublic").asBoolean());
    assertTrue(fields.get("friendNotificationReceive").asBoolean());
    assertTrue(fields.get("friendSharePromptedAt").isNull());
  }

  @Test
  @DisplayName("받기와 질문 시각을 PATCH하면 저장되고 revision과 change log가 늘어난다")
  void patchesFriendFields() {
    long before = revision(get(account, PROFILE));

    MvcResult result =
        patchProfile(
            Map.of(
                "friendNotificationReceive", false,
                "friendNotificationPublic", true,
                "friendSharePromptedAt", "2026-10-26T01:02:03.456789Z"));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode fields = fields(get(account, PROFILE));
    assertFalse(fields.get("friendNotificationReceive").asBoolean());
    assertTrue(fields.get("friendNotificationPublic").asBoolean());
    assertEquals("2026-10-26T01:02:03.456Z", fields.get("friendSharePromptedAt").asText());
    assertEquals(before + 1, revision(get(account, PROFILE)));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM change_log WHERE user_id = ? AND entity_type = 'PROFILE'",
            Integer.class,
            account.userId()));
  }

  @Test
  @DisplayName("한 번 채운 질문 시각은 명시적 null로 지워지지 않는다")
  void ignoresNullPromptedAt() {
    patchProfile(Map.of("friendSharePromptedAt", "2026-10-26T01:00:00Z"));

    Map<String, Object> clear = new LinkedHashMap<>();
    clear.put("friendSharePromptedAt", null);
    clear.put("friendNotificationReceive", false);
    MvcResult result = patchProfile(clear);

    assertEquals(200, result.getResponse().getStatus(), body(result));
    JsonNode fields = fields(get(account, PROFILE));
    assertEquals("2026-10-26T01:00:00Z", fields.get("friendSharePromptedAt").asText());
    assertFalse(fields.get("friendNotificationReceive").asBoolean());
  }

  @Test
  @DisplayName("1.1.0 클라이언트처럼 친구 필드를 보내지 않으면 기존 값을 유지한다")
  void keepsFieldsForOlderClients() {
    patchProfile(Map.of("friendNotificationReceive", false));

    MvcResult result = patchProfile(Map.of("autoPause", false));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    assertFalse(fields(get(account, PROFILE)).get("friendNotificationReceive").asBoolean());
  }

  @Test
  @DisplayName("받기는 boolean, 질문 시각은 RFC3339만 받는다")
  void rejectsWrongTypes() {
    Map<String, Object> nullReceive = new LinkedHashMap<>();
    nullReceive.put("friendNotificationReceive", null);

    assertInvalid(patchProfile(nullReceive, false), "friendNotificationReceive");
    assertInvalid(
        patchProfile(Map.of("friendNotificationReceive", "yes"), false),
        "friendNotificationReceive");
    assertInvalid(
        patchProfile(Map.of("friendSharePromptedAt", "어제"), false), "friendSharePromptedAt");
  }

  private void assertInvalid(MvcResult result, String field) {
    assertEquals(400, result.getResponse().getStatus(), body(result));
    JsonNode error = json(result).get("error");
    assertEquals("VALIDATION_FAILED", error.get("code").asText());
    assertEquals(field, error.at("/details/field").asText());
  }

  private MvcResult patchProfile(Map<String, Object> fields) {
    return patchProfile(fields, true);
  }

  private MvcResult patchProfile(Map<String, Object> fields, boolean checkRequest) {
    return call(
        account,
        patch(PROFILE),
        Map.of("mutationId", UUID.randomUUID(), "fields", fields),
        checkRequest);
  }

  private JsonNode fields(MvcResult result) {
    return json(result).at("/profile/fields");
  }

  private long revision(MvcResult result) {
    return json(result).at("/profile/revision").asLong();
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
