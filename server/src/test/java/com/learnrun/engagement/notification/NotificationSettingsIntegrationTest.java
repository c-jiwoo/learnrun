package com.learnrun.engagement.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T062: 알림 설정은 시간·요일을 001 user_profiles에, 켜짐·알림 기기를 notification_settings에 한 번에 쓴다(research R12).
 * 켜려면 시간·요일·기기가 필요하고, 마지막으로 저장한 기기가 알림 기기다(FR-026). 실제 PostgreSQL 16(embedded)에서 012 계약과 대조한다.
 */
class NotificationSettingsIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String PATH = "/api/v1/me/notification-settings";
  private final OpenApiContractValidator contract =
      OpenApiContractValidator.forSpec("012-streak-xp-notifications");

  @Test
  @DisplayName("저장한 적이 없으면 꺼짐 기본값이다")
  void defaults() {
    TestAccount account = createAccount();

    JsonNode settings = json(call(account, MockMvcRequestBuilders.get(PATH), null, 200));

    assertEquals(false, settings.get("enabled").asBoolean());
    assertTrue(settings.get("notificationTime").isNull());
    assertEquals(0, settings.get("notificationDays").size());
    assertEquals(0, settings.get("revision").asLong());
  }

  @Test
  @DisplayName("저장하면 프로필 시간·요일과 켜짐·알림 기기를 함께 쓴다")
  void savesProfileAndSettings() {
    TestAccount account = createAccount();
    UUID device = UUID.randomUUID();
    Long profileRevision = profileRevision(account);

    JsonNode saved =
        json(
            call(
                account,
                MockMvcRequestBuilders.put(PATH),
                body(true, "19:00:00", List.of(6, 2, 4), device),
                200));

    assertEquals(true, saved.get("enabled").asBoolean());
    assertEquals("19:00:00", saved.get("notificationTime").asText());
    assertEquals("[2,4,6]", saved.get("notificationDays").toString());
    assertEquals(device.toString(), saved.get("notificationDeviceId").asText());
    assertEquals(1, saved.get("revision").asLong());
    Map<String, Object> profile =
        jdbc.queryForMap(
            "SELECT notification_time::text AS time, array_to_string(notification_days, ',') AS days, revision"
                + " FROM user_profiles WHERE user_id = ?",
            account.userId());
    assertEquals("19:00:00", profile.get("time"));
    assertEquals("2,4,6", profile.get("days"));
    // 001 profile 동기화와 부딪히지 않게 profile revision은 그대로 둔다.
    assertEquals(profileRevision, profile.get("revision"));
  }

  @Test
  @DisplayName("요일 없이 켜면 422 DAYS_REQUIRED, 시간 없이 켜면 TIME_REQUIRED다")
  void validation() {
    TestAccount account = createAccount();
    UUID device = UUID.randomUUID();

    JsonNode noDays =
        json(
            call(
                account,
                MockMvcRequestBuilders.put(PATH),
                body(true, "19:00:00", List.of(), device),
                422));
    JsonNode noTime =
        json(
            call(
                account,
                MockMvcRequestBuilders.put(PATH),
                body(true, null, List.of(2), device),
                422));

    assertEquals("DAYS_REQUIRED", noDays.get("error").get("code").asText());
    assertEquals("TIME_REQUIRED", noTime.get("error").get("code").asText());
  }

  @Test
  @DisplayName("두 기기가 차례로 저장하면 마지막 기기가 알림 기기다")
  void lastWriterIsNotificationDevice() {
    TestAccount account = createAccount();
    UUID first = UUID.randomUUID();
    UUID second = UUID.randomUUID();
    call(
        account,
        MockMvcRequestBuilders.put(PATH),
        body(true, "07:00:00", List.of(1, 3, 5), first),
        200);
    call(
        account,
        MockMvcRequestBuilders.put(PATH),
        body(true, "08:00:00", List.of(1, 3, 5), second),
        200);

    JsonNode settings = json(call(account, MockMvcRequestBuilders.get(PATH), null, 200));

    assertEquals(second.toString(), settings.get("notificationDeviceId").asText());
    assertEquals("08:00:00", settings.get("notificationTime").asText());
    assertEquals(2, settings.get("revision").asLong());
  }

  private Long profileRevision(TestAccount account) {
    return jdbc.queryForObject(
        "SELECT revision FROM user_profiles WHERE user_id = ?", Long.class, account.userId());
  }

  private Map<String, Object> body(boolean enabled, String time, List<Integer> days, UUID device) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("mutationId", UUID.randomUUID().toString());
    body.put("enabled", enabled);
    body.put("notificationTime", time);
    body.put("notificationDays", days);
    body.put("notificationDeviceId", device.toString());
    return body;
  }

  @SneakyThrows
  private MvcResult call(
      TestAccount account, MockHttpServletRequestBuilder request, Object body, int status) {
    request.header("Authorization", "Bearer " + account.accessToken());
    if (body != null) {
      request
          .contentType(MediaType.APPLICATION_JSON)
          .content(objectMapper.writeValueAsString(body));
    }
    MvcResult result = mockMvc.perform(request).andReturn();
    if (status == 200) contract.assertValid(result);
    assertEquals(
        status, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return result;
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
