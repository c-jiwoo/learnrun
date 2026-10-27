package com.learnrun.milestone;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.run.RunSamples;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.PostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class DistanceMilestoneApiTest extends PostgresIntegrationTest {
  private static final String ROOT = "/api/v1/me/distance-milestones";
  private final OpenApiContractValidator milestones =
      new OpenApiContractValidator(
          OpenApiContractValidator.defaultSpecPath()
              .toAbsolutePath()
              .getParent()
              .getParent()
              .getParent()
              .resolve("011-my-records/contracts/openapi.yaml"));

  @Test
  void API_MILESTONE_RACE_firstArrivalWinsInParallelTransactions() throws Exception {
    TestAccount account = createAccount();
    UUID runA = insertRun(account.userId());
    UUID runB = insertRun(account.userId());
    ObjectNode a = create(runA, "FULL_MARATHON", 40000, 43000);
    ObjectNode b = create(runB, "FULL_MARATHON", 41000, 44000);
    CountDownLatch start = new CountDownLatch(1);
    try (var pool = Executors.newFixedThreadPool(2)) {
      var first =
          pool.submit(
              () -> {
                start.await();
                return sync(account, a);
              });
      var second =
          pool.submit(
              () -> {
                start.await();
                return sync(account, b);
              });
      start.countDown();
      JsonNode ar = first.get(30, TimeUnit.SECONDS).path("results").get(0);
      JsonNode br = second.get(30, TimeUnit.SECONDS).path("results").get(0);
      assertEquals(
          List.of("APPLIED", "DUPLICATE"),
          List.of(ar.path("status").asText(), br.path("status").asText()).stream()
              .sorted()
              .toList());
      assertEquals(ar.path("entityId"), br.path("entityId"));
      JsonNode winner = ar.path("status").asText().equals("APPLIED") ? a : b;
      JsonNode row = page(account, "").path("items").get(0);
      assertEquals(winner.path("create").path("runId"), row.path("runId"));
      assertEquals(winner.path("create").path("id"), row.path("id"));
      assertEquals(
          1, jdbc.queryForObject("SELECT count(*) FROM distance_milestones", Integer.class));
      assertEquals(
          1, jdbc.queryForObject("SELECT count(*) FROM distance_milestone_changes", Integer.class));
    }
  }

  @Test
  void API_MILESTONE_CELEBRATE_firstValueAndMutationReplay() throws Exception {
    TestAccount account = createAccount();
    UUID run = insertRun(account.userId());
    String original =
        jdbc.queryForObject("SELECT start_snapshot::text FROM runs WHERE id=?", String.class, run);
    ObjectNode mutation = create(run, "EIFFEL_TOWER", 0, 500);
    JsonNode applied = sync(account, mutation).path("results").get(0);
    JsonNode replay = sync(account, mutation).path("results").get(0);
    assertEquals("DUPLICATE", replay.path("status").asText());
    assertEquals(applied.path("revision"), replay.path("revision"));
    ObjectNode mark = mark("EIFFEL_TOWER", "2026-10-23T12:00:00Z");
    assertEquals("APPLIED", sync(account, mark).path("results").get(0).path("status").asText());
    assertEquals("DUPLICATE", sync(account, mark).path("results").get(0).path("status").asText());
    assertEquals(
        "DUPLICATE",
        sync(account, mark("EIFFEL_TOWER", "2026-10-24T12:00:00Z"))
            .path("results")
            .get(0)
            .path("status")
            .asText());
    JsonNode row = page(account, "").path("items").get(0);
    assertEquals("2026-10-23T12:00:00Z", row.path("celebratedAt").asText());
    assertEquals(2, row.path("revision").asInt());
    mutation.withObject("/create").put("cumulativeAfterMeters", 600);
    assertEquals(
        "MUTATION_CONFLICT",
        sync(account, mutation)
            .path("results")
            .get(0)
            .path("error")
            .path("error")
            .path("code")
            .asText());
    assertEquals(
        original,
        jdbc.queryForObject("SELECT start_snapshot::text FROM runs WHERE id=?", String.class, run));
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM xp_awards", Integer.class));
  }

  @Test
  void API_MILESTONE_RUN_MISSING_foreignRunAndPartialFailureRollback() throws Exception {
    TestAccount owner = createAccount();
    TestAccount other = createAccount();
    ObjectNode missing = create(UUID.randomUUID(), "EIFFEL_TOWER", 0, 500);
    ObjectNode foreign = create(insertRun(other.userId()), "EIFFEL_TOWER", 0, 500);
    ObjectNode good = create(insertRun(owner.userId()), "LOTTE_WORLD_TOWER", 500, 700);
    JsonNode results = sync(owner, missing, foreign, good).path("results");
    for (int i = 0; i < 2; i++) {
      assertEquals("REJECTED", results.get(i).path("status").asText());
      assertEquals(
          "RUN_NOT_SYNCED", results.get(i).path("error").path("error").path("code").asText());
    }
    assertEquals("APPLIED", results.get(2).path("status").asText());
    assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM sync_mutations", Integer.class));
    assertEquals(1, page(owner, "").path("items").size());
    assertEquals(0, page(other, "").path("items").size());
    assertEquals(
        "REJECTED",
        sync(other, mark("LOTTE_WORLD_TOWER", "2026-10-23T12:00:00Z"))
            .path("results")
            .get(0)
            .path("status")
            .asText());
    assertTrue(page(owner, "").path("items").get(0).path("celebratedAt").isNull());
  }

  @Test
  void API_RESTORE_snapshotPaginationThenIncrementalAndAccountIsolation() throws Exception {
    TestAccount owner = createAccount();
    TestAccount other = createAccount();
    UUID run = insertRun(owner.userId());
    sync(owner, create(run, "EIFFEL_TOWER", 0, 500), create(run, "LOTTE_WORLD_TOWER", 500, 700));
    JsonNode first = page(owner, "?limit=1");
    assertTrue(first.path("hasMore").asBoolean());
    String cursor = first.path("nextCursor").asText();
    sync(owner, mark("LOTTE_WORLD_TOWER", "2026-10-23T12:00:00Z"));
    sync(owner, create(run, "HALLASAN", 1000, 2000));
    JsonNode second = page(owner, "?limit=1&cursor=" + cursor);
    assertFalse(second.path("hasMore").asBoolean());
    assertEquals("LOTTE_WORLD_TOWER", second.path("items").get(0).path("targetKey").asText());
    JsonNode incremental = page(owner, "?cursor=" + second.path("nextCursor").asText());
    assertEquals(2, incremental.path("items").size());
    assertEquals(
        0, page(owner, "?cursor=" + incremental.path("nextCursor").asText()).path("items").size());
    assertEquals(
        400,
        request(other, MockMvcRequestBuilders.get(ROOT).param("cursor", cursor), null, true)
            .getResponse()
            .getStatus());
    assertEquals(
        400,
        request(owner, MockMvcRequestBuilders.get(ROOT).param("cursor", "broken"), null, true)
            .getResponse()
            .getStatus());
    assertEquals(
        401, request(null, MockMvcRequestBuilders.get(ROOT), null, true).getResponse().getStatus());
  }

  @Test
  void API_MILESTONE_validationAndIdentityConflictsDoNotChangeCanonicalRow() throws Exception {
    TestAccount account = createAccount();
    UUID run = insertRun(account.userId());
    ObjectNode wrong = create(run, "EIFFEL_TOWER", 330, 500);
    assertEquals("REJECTED", sync(account, wrong).path("results").get(0).path("status").asText());
    wrong.withObject("/create").put("cumulativeBeforeMeters", 0).put("catalogVersion", "future");
    assertEquals("REJECTED", sync(account, wrong).path("results").get(0).path("status").asText());
    ObjectNode good = create(run, "EIFFEL_TOWER", 0, 500);
    sync(account, good);
    ObjectNode collision = create(run, "LOTTE_WORLD_TOWER", 0, 600);
    collision.withObject("/create").set("id", good.path("create").path("id"));
    assertEquals(
        "CONFLICT", sync(account, collision).path("results").get(0).path("status").asText());
    assertEquals(1, page(account, "").path("items").size());
    assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM sync_mutations", Integer.class));
    ObjectNode batch = batch(good).put("contractVersion", "1.1.0");
    assertEquals(
        400,
        request(account, MockMvcRequestBuilders.post(ROOT + ":sync"), batch, false)
            .getResponse()
            .getStatus());
    assertEquals(
        400,
        request(account, MockMvcRequestBuilders.post(ROOT + ":sync"), batch(), false)
            .getResponse()
            .getStatus());
    assertEquals(
        400,
        request(account, MockMvcRequestBuilders.get(ROOT).param("limit", "101"), null, true)
            .getResponse()
            .getStatus());
  }

  @Test
  void API_MILESTONE_failedChangeLogRollsBackEntityAndLedgerThenRetryApplies() throws Exception {
    TestAccount account = createAccount();
    ObjectNode mutation = create(insertRun(account.userId()), "EIFFEL_TOWER", 0, 500);
    jdbc.execute(
        """
        CREATE FUNCTION milestone_test_fail() RETURNS trigger LANGUAGE plpgsql AS $$
        BEGIN RAISE EXCEPTION 'injected history failure'; END; $$
        """);
    jdbc.execute(
        "CREATE TRIGGER milestone_test_fail BEFORE INSERT ON distance_milestone_changes FOR EACH"
            + " ROW EXECUTE FUNCTION milestone_test_fail()");
    try {
      assertEquals(
          500,
          request(account, MockMvcRequestBuilders.post(ROOT + ":sync"), batch(mutation), true)
              .getResponse()
              .getStatus());
      assertEquals(
          0, jdbc.queryForObject("SELECT count(*) FROM distance_milestones", Integer.class));
      assertEquals(
          0, jdbc.queryForObject("SELECT count(*) FROM distance_milestone_changes", Integer.class));
      assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM sync_mutations", Integer.class));
      assertEquals(
          0, jdbc.queryForObject("SELECT count(*) FROM distance_milestone_streams", Integer.class));
    } finally {
      jdbc.execute("DROP TRIGGER milestone_test_fail ON distance_milestone_changes");
      jdbc.execute("DROP FUNCTION milestone_test_fail()");
    }
    assertEquals("APPLIED", sync(account, mutation).path("results").get(0).path("status").asText());
  }

  @Test
  void API_MILESTONE_preservesFoundationNormalRunAndStoredResult() throws Exception {
    TestAccount account = createAccount();
    UUID run = UUID.randomUUID();
    // 기존 RunSyncIntegrationTest의 정상 표본을 실제 run API로 저장한다.
    ObjectNode runBatch =
        RunSamples.batch(
            objectMapper,
            RunSamples.item(objectMapper, run, "start", RunSamples.start()),
            RunSamples.item(objectMapper, run, "tracking", RunSamples.tracking()),
            RunSamples.item(objectMapper, run, "report", RunSamples.report()));
    MvcResult result = post(account, "/api/v1/me/runs:sync", runBatch);
    assertEquals(200, result.getResponse().getStatus());
    JsonNode applied =
        objectMapper.readTree(result.getResponse().getContentAsString()).path("results");
    for (JsonNode item : applied) assertEquals("APPLIED", item.path("status").asText());
    String before =
        jdbc.queryForObject(
            "SELECT row_to_json(r)::text FROM runs r WHERE id=?", String.class, run);
    var rewards = jdbc.queryForList("SELECT * FROM xp_awards WHERE user_id=?", account.userId());
    ObjectNode milestone = create(run, "FULL_MARATHON", 40000, 45000);
    sync(account, milestone);
    sync(account, milestone);
    sync(account, mark("FULL_MARATHON", "2026-10-23T12:00:00Z"));
    page(account, "");
    assertEquals(
        before,
        jdbc.queryForObject(
            "SELECT row_to_json(r)::text FROM runs r WHERE id=?", String.class, run));
    assertEquals(
        rewards, jdbc.queryForList("SELECT * FROM xp_awards WHERE user_id=?", account.userId()));
  }

  private ObjectNode create(UUID run, String target, double before, double after) {
    ObjectNode m =
        objectMapper
            .createObjectNode()
            .put("mutationId", UUID.randomUUID().toString())
            .put("action", "CREATE");
    m.putObject("create")
        .put("id", UUID.randomUUID().toString())
        .put("targetKey", target)
        .put("catalogVersion", "draft-2026-10-19")
        .put("runId", run.toString())
        .put("cumulativeBeforeMeters", before)
        .put("cumulativeAfterMeters", after)
        .put("reachedAt", "2026-10-23T12:00:00Z");
    return m;
  }

  private ObjectNode mark(String target, String at) {
    return objectMapper
        .createObjectNode()
        .put("mutationId", UUID.randomUUID().toString())
        .put("action", "MARK_CELEBRATED")
        .put("targetKey", target)
        .put("celebratedAt", at);
  }

  private ObjectNode batch(ObjectNode... items) {
    ObjectNode b = objectMapper.createObjectNode().put("contractVersion", "1.0.0");
    var array = b.putArray("items");
    for (ObjectNode item : items) array.add(item);
    return b;
  }

  private JsonNode sync(TestAccount account, ObjectNode... items) throws Exception {
    MvcResult result =
        request(account, MockMvcRequestBuilders.post(ROOT + ":sync"), batch(items), true);
    assertEquals(200, result.getResponse().getStatus());
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private JsonNode page(TestAccount account, String query) throws Exception {
    MvcResult result = request(account, MockMvcRequestBuilders.get(ROOT + query), null, true);
    assertEquals(200, result.getResponse().getStatus());
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private MvcResult request(
      TestAccount account, MockHttpServletRequestBuilder builder, Object body, boolean valid)
      throws Exception {
    if (account != null) builder.header("Authorization", "Bearer " + account.accessToken());
    if (body != null)
      builder
          .contentType(MediaType.APPLICATION_JSON)
          .content(objectMapper.writeValueAsString(body));
    MvcResult result = mockMvc.perform(builder).andReturn();
    if (valid) milestones.assertValid(result);
    else milestones.assertValidResponse(result);
    return result;
  }
}
