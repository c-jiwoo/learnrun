package com.learnrun.engagement.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T051: 알람이 울릴 때마다 남긴 기록은 같은 날 여러 행이어도 모두 받고, 같은 PK 재전송은 무시하며, SENT면 lastSentOn을 max로 올린다(research
 * R14). 실제 PostgreSQL 16(embedded)에서 012 계약과 대조한다.
 */
class ReminderLogSyncIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/reminder-logs:sync";
  private final OpenApiContractValidator contract =
      OpenApiContractValidator.forSpec("012-streak-xp-notifications");
  private final UUID device = UUID.randomUUID();

  @Test
  @DisplayName("같은 날 firedAt이 다른 두 행을 모두 받고 같은 PK 재전송은 무시한다")
  void appendsAndIgnoresDuplicates() {
    TestAccount account = createAccount();
    Map<String, Object> first = log("2026-10-21T22:00:00Z", "SENT");
    Map<String, Object> second = log("2026-10-21T22:05:00Z", "SKIPPED_ALREADY_SENT");

    JsonNode result = sync(account, List.of(first, second));
    assertEquals(2, result.get("accepted").asInt());
    assertEquals("2026-10-22", result.get("lastSentOn").asText());

    JsonNode again = sync(account, List.of(first));
    assertEquals(0, again.get("accepted").asInt());
    assertEquals(
        2,
        jdbc.queryForObject(
            "SELECT count(*) FROM reminder_logs WHERE user_id = ?",
            Integer.class,
            account.userId()));
  }

  @Test
  @DisplayName("lastSentOn은 늦은 날짜로만 바뀐다")
  void lastSentOnMax() {
    TestAccount account = createAccount();
    sync(account, List.of(log("2026-10-23T22:00:00Z", "SENT")));

    JsonNode older = sync(account, List.of(log("2026-10-21T22:00:00Z", "SENT")));

    assertEquals("2026-10-24", older.get("lastSentOn").asText());
  }

  private Map<String, Object> log(String firedAt, String outcome) {
    boolean sent = "SENT".equals(outcome);
    Map<String, Object> log = new LinkedHashMap<>();
    log.put("deviceId", device.toString());
    // 서울 시간 기준 날짜다(firedAt + 9시간).
    log.put(
        "localDate",
        java.time.Instant.parse(firedAt)
            .atZone(java.time.ZoneId.of("Asia/Seoul"))
            .toLocalDate()
            .toString());
    log.put("scheduledFor", "2026-10-21T22:00:00Z");
    log.put("firedAt", firedAt);
    log.put("postedAt", sent ? firedAt : null);
    log.put("outcome", outcome);
    log.put("runKindShown", sent ? "MAINTENANCE" : null);
    log.put("lookbackIncluded", false);
    log.put("exact", true);
    return log;
  }

  @SneakyThrows
  private JsonNode sync(TestAccount account, List<Map<String, Object>> logs) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("mutationId", UUID.randomUUID().toString());
    body.put("logs", logs);
    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.post(SYNC)
                    .header("Authorization", "Bearer " + account.accessToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(objectMapper.writeValueAsString(body)))
            .andReturn();
    contract.assertValid(result);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
