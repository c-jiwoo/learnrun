package com.learnrun.admin.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.admin.AdminApiTest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/** 016 T039: 감사 로그 조회(spec FR-027). 시각은 서울 2026-11-02 12:00이다. */
class AuditControllerIntegrationTest extends AdminApiTest {

  @Test
  @DisplayName("한국 시간 날짜·운영자·유저·종류로 거르고 최신순이다")
  void filters() {
    UUID target = UUID.randomUUID();
    // 서울 11-01 23:59, 11-02 00:00, 11-02 09:00
    insert("2026-11-01T14:59:00Z", "a@example.com", "VIEW_USER", target);
    insert("2026-11-01T15:00:00Z", "b@example.com", "REVOKE_SESSIONS", target);
    insert("2026-11-02T00:00:00Z", "a@example.com", "SEARCH", null);
    String token = operatorToken();
    jdbc.update("DELETE FROM admin_audit_log WHERE operator_email = ?", OPERATOR_EMAIL);

    assertEquals(
        List.of("SEARCH", "REVOKE_SESSIONS"), kinds(list(token, "from=2026-11-02&to=2026-11-02")));
    assertEquals(List.of("VIEW_USER"), kinds(list(token, "to=2026-11-01")));
    assertEquals(List.of("SEARCH", "VIEW_USER"), kinds(list(token, "operator=a@example.com")));
    assertEquals(List.of("REVOKE_SESSIONS", "VIEW_USER"), kinds(list(token, "userId=" + target)));
    assertEquals(List.of("SEARCH"), kinds(list(token, "kind=SEARCH")));
  }

  @Test
  @DisplayName("한 페이지는 50건이고, 시작이 끝보다 늦거나 page가 너무 크면 400이다")
  void pageAndValidation() {
    for (int i = 0; i < 51; i++) {
      insert("2026-11-01T00:%02d:00Z".formatted(i), "a@example.com", "SEARCH", null);
    }
    String token = operatorToken();
    jdbc.update("DELETE FROM admin_audit_log WHERE operator_email = ?", OPERATOR_EMAIL);

    JsonNode first = json(list(token, "page=0"));
    assertEquals(50, first.get("items").size());
    assertTrue(first.get("hasNext").asBoolean());
    assertFalse(json(list(token, "page=1")).get("hasNext").asBoolean());
    assertEquals(
        400,
        admin(get(ADMIN + "/audit-logs?from=2026-11-02&to=2026-11-01"), token)
            .getResponse()
            .getStatus());
    assertEquals(
        400, admin(get(ADMIN + "/audit-logs?page=10001"), token).getResponse().getStatus());
  }

  @Test
  @DisplayName("운영자가 아니면 401이다")
  void requiresOperator() {
    assertEquals(401, admin(get(ADMIN + "/audit-logs"), null).getResponse().getStatus());
  }

  private MvcResult list(String token, String query) {
    MvcResult result = admin(get(ADMIN + "/audit-logs?" + query), token);
    assertEquals(200, result.getResponse().getStatus(), query);
    return result;
  }

  private List<String> kinds(MvcResult result) {
    List<String> kinds = new ArrayList<>();
    json(result).get("items").forEach(item -> kinds.add(item.get("kind").asText()));
    return kinds;
  }

  private void insert(String occurredAt, String email, String kind, UUID target) {
    boolean action = kind.equals("REVOKE_SESSIONS") || kind.equals("REQUEST_DELETION");
    jdbc.update(
        """
        INSERT INTO admin_audit_log (id, occurred_at, operator_subject_hash, operator_email, kind, target_user_id,
            reason, outcome)
        VALUES (?, ?::timestamptz, 'hash', ?, ?, ?, ?, 'SUCCEEDED')""",
        UUID.randomUUID(),
        occurredAt,
        email,
        kind,
        target,
        action ? "사유" : null);
  }
}
