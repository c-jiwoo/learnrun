package com.learnrun.profile;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * 018 T065: 001 UserProfile 1.5.0 선택 필드 {@code weeklyReportNotificationReceive}(018 data-model 5절)를
 * {@code GET·PATCH /me/profile}로 읽고 쓴다. 기록 초기화 뒤에는 기본값으로 돌아가고, 012 알림 설정과는 서로 영향이 없다.
 */
class ProfileWeeklyReportFieldIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String PROFILE = "/api/v1/me/profile";
  private static final String NOTIFICATION_SETTINGS = "/api/v1/me/notification-settings";
  private static final String FIELD = "weeklyReportNotificationReceive";

  private TestAccount account;

  @BeforeEach
  void signUp() {
    account = createAccount();
  }

  @Test
  @DisplayName("처음에는 켜짐이다")
  void defaultsToOn() {
    assertTrue(fields(get(account, PROFILE)).get(FIELD).asBoolean());
  }

  @Test
  @DisplayName("PATCH로 끄면 저장되고 revision과 change log가 늘어난다")
  void patchesField() {
    long before = revision(get(account, PROFILE));

    MvcResult result = patchProfile(Map.of(FIELD, false));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    assertFalse(fields(result).get(FIELD).asBoolean());
    assertFalse(fields(get(account, PROFILE)).get(FIELD).asBoolean());
    assertEquals(before + 1, revision(get(account, PROFILE)));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM change_log WHERE user_id = ? AND entity_type = 'PROFILE'",
            Integer.class,
            account.userId()));
  }

  @Test
  @DisplayName("1.4.0 클라이언트처럼 필드를 보내지 않으면 기존 값을 유지한다")
  void keepsFieldForOlderClients() {
    patchProfile(Map.of(FIELD, false));

    MvcResult result = patchProfile(Map.of("friendNotificationReceive", false));

    assertEquals(200, result.getResponse().getStatus(), body(result));
    assertFalse(fields(get(account, PROFILE)).get(FIELD).asBoolean());
  }

  @Test
  @DisplayName("null이나 boolean이 아닌 값은 400이다")
  void rejectsWrongTypes() {
    Map<String, Object> nullValue = new LinkedHashMap<>();
    nullValue.put(FIELD, null);

    assertInvalid(patchProfile(nullValue, false));
    assertInvalid(patchProfile(Map.of(FIELD, "off"), false));
  }

  @Test
  @DisplayName("기록을 초기화하면 켜짐으로 돌아간다")
  void resetRestoresDefault() {
    patchProfile(Map.of(FIELD, false));

    MvcResult challenge =
        call(account, MockMvcRequestBuilders.post("/api/v1/me/data-reset-challenges"));
    assertEquals(201, challenge.getResponse().getStatus(), body(challenge));
    MvcResult reset =
        call(
            account,
            MockMvcRequestBuilders.post("/api/v1/me/data-reset")
                .header("X-Reset-Confirmation", json(challenge).get("confirmationToken").asText()));
    assertEquals(200, reset.getResponse().getStatus(), body(reset));

    assertTrue(fields(get(account, PROFILE)).get(FIELD).asBoolean());
  }

  @Test
  @DisplayName("012 러닝 알림 설정과 서로 영향을 주지 않는다")
  void independentFromRunReminderSettings() {
    UUID device = UUID.randomUUID();
    assertEquals(200, putReminder(true, device).getResponse().getStatus());

    patchProfile(Map.of(FIELD, false));

    assertEquals(
        true,
        jdbc.queryForObject(
            "SELECT enabled FROM notification_settings WHERE user_id = ?",
            Boolean.class,
            account.userId()));

    patchProfile(Map.of(FIELD, true));
    assertEquals(200, putReminder(false, device).getResponse().getStatus());

    assertTrue(fields(get(account, PROFILE)).get(FIELD).asBoolean());
    assertEquals(
        false,
        jdbc.queryForObject(
            "SELECT enabled FROM notification_settings WHERE user_id = ?",
            Boolean.class,
            account.userId()));
  }

  // 012 계약 경로라 001 검증기를 거치지 않고 보낸다.
  @SneakyThrows
  private MvcResult putReminder(boolean enabled, UUID device) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("mutationId", UUID.randomUUID());
    body.put("enabled", enabled);
    body.put("notificationTime", "19:00:00");
    body.put("notificationDays", List.of(1, 3));
    body.put("notificationDeviceId", device);
    return mockMvc
        .perform(
            put(NOTIFICATION_SETTINGS)
                .header("Authorization", "Bearer " + account.accessToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)))
        .andReturn();
  }

  private void assertInvalid(MvcResult result) {
    assertEquals(400, result.getResponse().getStatus(), body(result));
    JsonNode error = json(result).get("error");
    assertEquals("VALIDATION_FAILED", error.get("code").asText());
    assertEquals(FIELD, error.at("/details/field").asText());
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
