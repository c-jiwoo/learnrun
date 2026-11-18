package com.learnrun.engagement.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** T071: 새 기기 복원 때 누적 XP·최고 연속 기록·알림 설정을 한 번에 받는다. 012 계약과 대조한다. */
class EngagementSummaryIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String PATH = "/api/v1/me/engagement";
  private final OpenApiContractValidator contract =
      OpenApiContractValidator.forSpec("012-streak-xp-notifications");

  @Test
  @DisplayName("아무것도 없으면 XP 0·최고 0·알림 꺼짐이다")
  void empty() {
    JsonNode body = get(createAccount());

    assertEquals(0, body.get("xpTotal").asInt());
    assertEquals(0, body.get("bestStreak").asInt());
    assertEquals(false, body.get("settings").get("enabled").asBoolean());
  }

  @Test
  @DisplayName("적립 합계와 최고 연속 기록을 돌려준다")
  void totals() {
    TestAccount account = createAccount();
    award(account, 30);
    award(account, 50);
    jdbc.update(
        "INSERT INTO streak_best (user_id, best_streak, updated_at) VALUES (?, 4, now())",
        account.userId());

    JsonNode body = get(account);

    assertEquals(80, body.get("xpTotal").asInt());
    assertEquals(4, body.get("bestStreak").asInt());
  }

  private void award(TestAccount account, int amount) {
    jdbc.update(
        "INSERT INTO xp_awards (id, user_id, run_id, run_kind, lines, amount, belonging_week, rule_version,"
            + " earned_at, updated_at) VALUES (?, ?, ?, 'MAINTENANCE', CAST(? AS jsonb), ?, ?, 'test', ?, ?)",
        UUID.randomUUID(),
        account.userId(),
        UUID.randomUUID(),
        "[{\"reason\":\"MAINTENANCE_COMPLETED\",\"amount\":" + amount + "}]",
        amount,
        LocalDate.parse("2026-10-19"),
        Timestamp.from(Instant.now()),
        Timestamp.from(Instant.now()));
  }

  @SneakyThrows
  private JsonNode get(TestAccount account) {
    MvcResult result =
        mockMvc
            .perform(
                MockMvcRequestBuilders.get(PATH)
                    .header("Authorization", "Bearer " + account.accessToken()))
            .andReturn();
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    contract.assertValid(result);
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
