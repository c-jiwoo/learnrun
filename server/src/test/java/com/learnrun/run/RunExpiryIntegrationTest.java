package com.learnrun.run;

import static com.learnrun.run.RunSamples.STARTED_AT;
import static com.learnrun.run.RunSamples.batch;
import static com.learnrun.run.RunSamples.item;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.shared.sync.ChangeLogService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;

/** T179: 24시간 넘게 종료되지 않은 run의 만료 표시와 종료 tracking 수신 시 만료 해제를 실제 PostgreSQL 16(embedded)에서 확인한다. */
class RunExpiryIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/runs:sync";
  private static final String RUNS = "/api/v1/me/runs";
  private static final Duration DAY = Duration.ofHours(24);

  @Autowired private ChangeLogService changeLog;
  @Autowired private PlatformTransactionManager transactionManager;

  @Test
  @DisplayName("시작 뒤 24시간이 지난 미종료 run만 만료하고 revision·change_log를 남긴다")
  void expiresOnlyOpenRunsOlderThanLimit() throws Exception {
    TestAccount account = createAccount();
    UUID open = UUID.randomUUID();
    UUID ended = UUID.randomUUID();
    UUID recent = UUID.randomUUID();
    sync(
        account,
        item(objectMapper, open, "start", RunSamples.start()),
        item(objectMapper, ended, "start", RunSamples.start()),
        item(objectMapper, recent, "start", RunSamples.start(STARTED_AT.plusSeconds(1))));
    sync(account, item(objectMapper, ended, "tracking", RunSamples.tracking()));

    // 정확히 24시간째는 아직 만료가 아니다.
    assertEquals(0, job(STARTED_AT.plus(DAY)).expireDue());
    assertNull(expiredAt(open));

    Instant now = STARTED_AT.plus(DAY).plusMillis(500);
    assertEquals(1, job(now).expireDue());

    assertEquals(now, expiredAt(open));
    assertNull(expiredAt(ended));
    assertNull(expiredAt(recent));
    Map<String, Object> row =
        jdbc.queryForMap("SELECT revision, updated_at FROM runs WHERE id = ?", open);
    assertEquals(2L, row.get("revision"));
    assertEquals(now, ((Timestamp) row.get("updated_at")).toInstant());
    Map<String, Object> change =
        jdbc.queryForMap(
            """
            SELECT entity_type, revision, created_at FROM change_log
            WHERE user_id = ? AND entity_id = ? ORDER BY change_seq DESC LIMIT 1""",
            account.userId(),
            open);
    assertEquals("RUN", change.get("entity_type"));
    assertEquals(2L, change.get("revision"));
  }

  @Test
  @DisplayName("이미 만료한 run은 다시 만료하지 않는다")
  void alreadyExpiredRunIsSkipped() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    sync(account, item(objectMapper, runId, "start", RunSamples.start()));
    Instant first = STARTED_AT.plus(DAY).plusSeconds(1);
    assertEquals(1, job(first).expireDue());
    int changes = changeCount(account);

    assertEquals(0, job(first.plus(Duration.ofHours(1))).expireDue());

    assertEquals(first, expiredAt(runId));
    assertEquals(2L, revision(runId));
    assertEquals(changes, changeCount(account));
  }

  @Test
  @DisplayName("만료 표시는 GET /me/runs에 expiredAt으로 나가고, 종료 tracking을 받으면 풀린다")
  void endedTrackingClearsExpiry() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    sync(account, item(objectMapper, runId, "start", RunSamples.start()));
    Instant now = STARTED_AT.plus(DAY).plusSeconds(1);
    job(now).expireDue();

    JsonNode expired = runs(account).get("items").get(0);
    assertEquals(now.toString(), expired.get("expiredAt").asText());
    assertTrue(expired.get("tracking").isNull());

    JsonNode applied =
        sync(account, item(objectMapper, runId, "tracking", RunSamples.tracking())).get(0);
    assertEquals("APPLIED", applied.get("status").asText());
    assertEquals(3, applied.get("revision").asLong());

    assertNull(expiredAt(runId));
    JsonNode restored = runs(account).get("items").get(0);
    assertTrue(restored.get("expiredAt").isNull());
    assertNotNull(restored.get("tracking").get("endedAt").asText());
  }

  @Test
  @DisplayName("만료 전 run의 GET /me/runs 응답은 expiredAt이 null이다")
  void openRunHasNullExpiredAt() throws Exception {
    TestAccount account = createAccount();
    sync(account, item(objectMapper, UUID.randomUUID(), "start", RunSamples.start()));

    JsonNode run = runs(account).get("items").get(0);
    assertTrue(run.has("expiredAt"));
    assertTrue(run.get("expiredAt").isNull());
  }

  private RunExpiryJob job(Instant now) {
    return new RunExpiryJob(
        jdbc,
        changeLog,
        transactionManager,
        Clock.fixed(now, ZoneOffset.UTC),
        new RunExpiryProperties(DAY));
  }

  private List<JsonNode> sync(TestAccount account, ObjectNode... items) throws Exception {
    MvcResult result = post(account, SYNC, batch(objectMapper, items), true);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    List<JsonNode> results = new java.util.ArrayList<>();
    objectMapper
        .readTree(result.getResponse().getContentAsString())
        .get("results")
        .forEach(results::add);
    return results;
  }

  private JsonNode runs(TestAccount account) throws Exception {
    MvcResult result = get(account, RUNS);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private Instant expiredAt(UUID runId) {
    Map<String, Object> row =
        new HashMap<>(jdbc.queryForMap("SELECT expired_at FROM runs WHERE id = ?", runId));
    Timestamp value = (Timestamp) row.get("expired_at");
    return value == null ? null : value.toInstant();
  }

  private long revision(UUID runId) {
    return jdbc.queryForObject("SELECT revision FROM runs WHERE id = ?", Long.class, runId);
  }

  private int changeCount(TestAccount account) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM change_log WHERE user_id = ?", Integer.class, account.userId());
  }
}
