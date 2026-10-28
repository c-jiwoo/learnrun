package com.learnrun.weight;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.PostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.lang.Nullable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

@Import(WeightApiTest.TimeConfig.class)
class WeightApiTest extends PostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/weights:sync";
  private static final String WEIGHTS = "/api/v1/me/weights";
  private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.MILLIS);
  private final OpenApiContractValidator weights =
      new OpenApiContractValidator(
          OpenApiContractValidator.defaultSpecPath()
              .toAbsolutePath()
              .getParent()
              .getParent()
              .getParent()
              .resolve(Path.of("011-my-records", "contracts", "openapi.yaml")));

  @TestConfiguration
  static class TimeConfig {
    @Bean
    @Primary
    Clock weightClock() {
      return Clock.fixed(NOW, ZoneOffset.UTC);
    }
  }

  @Test
  void API_WEIGHT_DUP_andImmutableIdKeepCanonicalMetadata() throws Exception {
    TestAccount a = createAccount();
    ObjectNode record = manual("70.2");
    ObjectNode mutation = mutation(record);
    JsonNode first = results(send(a, true, mutation)).get(0);
    assertEquals("APPLIED", first.path("status").asText());
    JsonNode duplicate = results(send(a, true, mutation)).get(0);
    assertEquals("DUPLICATE", duplicate.path("status").asText());
    assertEquals(first.path("updatedAt"), duplicate.path("updatedAt"));
    JsonNode sameId = results(send(a, true, mutation(record))).get(0);
    assertEquals("DUPLICATE", sameId.path("status").asText());
    assertEquals(first.path("updatedAt"), sameId.path("updatedAt"));

    ObjectNode changed = record.deepCopy().put("weightKg", new BigDecimal("71.2"));
    JsonNode conflict = results(send(a, true, mutation.deepCopy().set("record", changed))).get(0);
    assertEquals("CONFLICT", conflict.path("status").asText());
    assertEquals("MUTATION_CONFLICT", conflict.at("/error/error/code").asText());
    assertEquals(
        "CONFLICT", results(send(a, true, mutation(changed))).get(0).path("status").asText());
    JsonNode page = page(a, null, 100);
    assertEquals(1, page.path("items").size());
    JsonNode stored = page.at("/items/0");
    assertEquals(record.path("id"), stored.path("id"));
    assertEquals(70.2, stored.path("weightKg").asDouble());
    assertEquals(first.path("updatedAt"), stored.path("updatedAt"));
    assertEquals(stored.path("createdAt"), stored.path("updatedAt"));
    assertEquals(1, stored.path("revision").asLong());
    assertEquals(2, count("sync_mutations", a));
    assertEquals(1, count("weight_records", a));
  }

  @Test
  void API_WEIGHT_HC_DUP_raceReturnsFirstCanonicalRowAndPreservesPrecision() throws Exception {
    TestAccount a = createAccount();
    String external = "hc-" + UUID.randomUUID();
    ObjectNode left = hc("70.1234567890123456789", external);
    ObjectNode right = hc("71.9876543210987654321", external);
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(2)) {
      var one =
          executor.submit(
              () -> {
                assertTrue(start.await(10, TimeUnit.SECONDS));
                return results(send(a, true, mutation(left))).get(0);
              });
      var two =
          executor.submit(
              () -> {
                assertTrue(start.await(10, TimeUnit.SECONDS));
                return results(send(a, true, mutation(right))).get(0);
              });
      start.countDown();
      JsonNode r1 = one.get(30, TimeUnit.SECONDS);
      JsonNode r2 = two.get(30, TimeUnit.SECONDS);
      assertEquals(
          List.of("APPLIED", "DUPLICATE"),
          java.util.stream.Stream.of(r1, r2).map(r -> r.path("status").asText()).sorted().toList());
      assertEquals(r1.path("entityId"), r2.path("entityId"));
      assertEquals(r1.path("updatedAt"), r2.path("updatedAt"));
      ObjectNode winner = r1.path("entityId").equals(left.path("id")) ? left : right;
      assertEquals(
          0,
          new BigDecimal(winner.path("weightKg").asText())
              .compareTo(
                  jdbc.queryForObject(
                      "SELECT weight_kg FROM weight_records WHERE user_id = ?",
                      BigDecimal.class,
                      a.userId())));
      JsonNode stored = page(a, null, 100).at("/items/0");
      assertEquals(winner.path("id"), stored.path("id"));
      assertEquals("+09:00", stored.path("zoneId").asText());
      assertEquals(1, count("weight_records", a));
      assertEquals(2, count("sync_mutations", a));
    }
    TestAccount other = createAccount();
    assertEquals(
        "APPLIED",
        results(send(other, true, mutation(hc("72.2", external)))).get(0).path("status").asText());
    assertEquals(1, count("weight_records", other));
  }

  @Test
  void API_WEIGHT_concurrentDistinctMutationsKeepEveryRowAndOrderedCursor() throws Exception {
    TestAccount a = createAccount();
    CountDownLatch start = new CountDownLatch(1);
    try (var executor = Executors.newFixedThreadPool(6)) {
      var futures = new ArrayList<java.util.concurrent.Future<JsonNode>>();
      for (int i = 0; i < 6; i++) {
        ObjectNode item = mutation(manual("70.2"));
        futures.add(
            executor.submit(
                () -> {
                  assertTrue(start.await(10, TimeUnit.SECONDS));
                  return results(send(a, true, item)).get(0);
                }));
      }
      start.countDown();
      var ids = new java.util.HashSet<String>();
      for (var future : futures) {
        JsonNode response = future.get(30, TimeUnit.SECONDS);
        assertEquals("APPLIED", response.path("status").asText());
        ids.add(response.path("entityId").asText());
      }
      assertEquals(6, ids.size());
      assertEquals(
          List.of(1L, 2L, 3L, 4L, 5L, 6L),
          jdbc.queryForList(
              "SELECT change_seq FROM weight_records WHERE user_id = ? ORDER BY change_seq",
              Long.class,
              a.userId()));
      JsonNode first = page(a, null, 3);
      JsonNode second = page(a, first.path("nextCursor").asText(), 3);
      var pagedIds = new java.util.HashSet<String>();
      first.path("items").forEach(row -> assertTrue(pagedIds.add(row.path("id").asText())));
      second.path("items").forEach(row -> assertTrue(pagedIds.add(row.path("id").asText())));
      assertEquals(ids, pagedIds);
      assertFalse(second.path("hasMore").asBoolean());
      assertEquals(0, page(createAccount(), null, 100).path("items").size());
    }
  }

  @Test
  void conflictingMutationDoesNotAbortValidSiblingsOrConsumeTheirChanges() throws Exception {
    TestAccount a = createAccount();
    ObjectNode original = mutation(manual("70.2"));
    send(a, true, original);
    ObjectNode conflict = original.deepCopy();
    ((ObjectNode) conflict.path("record")).put("weightKg", new BigDecimal("71.2"));
    JsonNode result =
        results(send(a, true, mutation(manual("72.2")), conflict, mutation(manual("73.2"))));
    assertEquals(
        List.of("APPLIED", "CONFLICT", "APPLIED"),
        java.util.stream.StreamSupport.stream(result.spliterator(), false)
            .map(r -> r.path("status").asText())
            .toList());
    assertEquals(3, count("weight_records", a));
    assertEquals(3, count("sync_mutations", a));
    assertEquals(
        3L,
        jdbc.queryForObject(
            "SELECT max(change_seq) FROM weight_records WHERE user_id = ?",
            Long.class,
            a.userId()));
    assertEquals("DUPLICATE", results(send(a, true, original)).get(0).path("status").asText());
  }

  @Test
  void API_WEIGHT_RANGE_mixedItemsCommitIndependentlyAndFailedMutationsCanRetry() throws Exception {
    TestAccount a = createAccount();
    List<ObjectNode> invalid = new ArrayList<>();
    invalid.add(manual("29.9"));
    invalid.add(manual("200.1"));
    invalid.add(manual("70.25"));
    invalid.add(manual("70.2").put("measuredAt", NOW.plusSeconds(301).toString()));
    invalid.add(manual("70.2").put("localDate", "2020-01-01"));
    invalid.add(manual("70.2").put("zoneId", "Invalid/Zone"));
    invalid.add(manual("70.2").put("entryPoint", "HEALTH_CONNECT"));
    invalid.add(hc("70.2", "hc").putNull("externalRecordId"));
    invalid.add(manual("70.2").put("source", "OTHER"));
    ObjectNode[] mutations = new ObjectNode[invalid.size() + 2];
    mutations[0] = mutation(manual("30"));
    for (int i = 0; i < invalid.size(); i++) mutations[i + 1] = mutation(invalid.get(i));
    mutations[mutations.length - 1] = mutation(manual("200"));
    JsonNode result = results(send(a, false, mutations));
    assertEquals("APPLIED", result.get(0).path("status").asText());
    assertEquals("APPLIED", result.get(mutations.length - 1).path("status").asText());
    for (int i = 1; i < mutations.length - 1; i++) {
      assertEquals("REJECTED", result.get(i).path("status").asText());
      assertEquals(422, result.get(i).at("/error/error/details/status").asInt());
      assertFalse(result.get(i).at("/error/error/traceId").asText().isBlank());
    }
    assertEquals(2, count("weight_records", a));
    assertEquals(2, count("sync_mutations", a));
    ObjectNode retry = mutations[1].deepCopy();
    ((ObjectNode) retry.path("record")).put("weightKg", new BigDecimal("70.2"));
    assertEquals("APPLIED", results(send(a, true, retry)).get(0).path("status").asText());
    assertEquals(3, count("weight_records", a));
    assertEquals(
        3L,
        jdbc.queryForObject(
            "SELECT max(change_seq) FROM weight_records WHERE user_id = ?",
            Long.class,
            a.userId()));
  }

  @Test
  void normalWriterEntryPointsOffsetsPastDatesAndNanosecondsRoundTrip() throws Exception {
    TestAccount a = createAccount();
    for (String entry : List.of("ONBOARDING", "GOAL_CHANGE", "RECORDS")) {
      ObjectNode record =
          manual("70.2")
              .put("entryPoint", entry)
              .put("measuredAt", "2020-01-01T23:59:59.123456789Z")
              .put("zoneId", "Z")
              .put("localDate", "2020-01-01");
      assertEquals(
          "APPLIED", results(send(a, true, mutation(record))).get(0).path("status").asText());
      assertEquals(
          "DUPLICATE", results(send(a, true, mutation(record))).get(0).path("status").asText());
    }
    JsonNode rows = page(a, null, 100).path("items");
    assertEquals(3, rows.size());
    for (JsonNode row : rows)
      assertEquals("2020-01-01T23:59:59.123456789Z", row.path("measuredAt").asText());
    ObjectNode boundary = manual("70.2");
    Instant at = NOW.plusSeconds(300);
    boundary
        .put("measuredAt", at.toString())
        .put("localDate", at.atZone(java.time.ZoneId.of("Asia/Seoul")).toLocalDate().toString());
    assertEquals(
        "APPLIED", results(send(a, true, mutation(boundary))).get(0).path("status").asText());
  }

  @Test
  void API_RESTORE_snapshotPagesThenIncrementalAreAccountBound() throws Exception {
    TestAccount a = createAccount();
    ObjectNode first = manual("70.1"), second = manual("70.2"), later = manual("70.3");
    send(a, true, mutation(first), mutation(second));
    JsonNode p1 = page(a, null, 1);
    assertTrue(p1.path("hasMore").asBoolean());
    assertEquals(first.path("id"), p1.at("/items/0/id"));
    send(a, true, mutation(later));
    JsonNode p2 = page(a, p1.path("nextCursor").asText(), 1);
    assertFalse(p2.path("hasMore").asBoolean());
    assertEquals(second.path("id"), p2.at("/items/0/id"));
    JsonNode delta = page(a, p2.path("nextCursor").asText(), 100);
    assertEquals(1, delta.path("items").size());
    assertEquals(later.path("id"), delta.at("/items/0/id"));
    send(a, true, mutation(later));
    assertEquals(0, page(a, delta.path("nextCursor").asText(), 100).path("items").size());
    TestAccount b = createAccount();
    assertEquals(0, page(b, null, 100).path("items").size());
    assertEquals(
        400,
        exchange(
                b,
                MockMvcRequestBuilders.get(WEIGHTS).param("cursor", p1.path("nextCursor").asText()),
                null,
                true)
            .getResponse()
            .getStatus());
    JsonNode rejected = results(send(b, true, mutation(first))).get(0);
    assertEquals("REJECTED", rejected.path("status").asText());
    assertEquals("NOT_FOUND", rejected.at("/error/error/code").asText());
    assertTrue(rejected.path("revision").isNull());
    assertEquals(0, count("sync_mutations", b));
    assertEquals(
        401,
        exchange(null, MockMvcRequestBuilders.get(WEIGHTS), null, true).getResponse().getStatus());
    assertEquals(
        401,
        exchange(null, MockMvcRequestBuilders.post(SYNC), batch(mutation(manual("70"))), true)
            .getResponse()
            .getStatus());
    jdbc.update(
        "UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = now(), purge_at ="
            + " now() + interval '30 days' WHERE id = ?",
        b.userId());
    assertEquals(
        403,
        exchange(b, MockMvcRequestBuilders.get(WEIGHTS), null, true).getResponse().getStatus());
    assertEquals(
        403,
        exchange(b, MockMvcRequestBuilders.post(SYNC), batch(mutation(manual("70"))), true)
            .getResponse()
            .getStatus());
  }

  @Test
  void malformedBatchDoesNotCommitValidPrefixAndContractInputStaysClosed() throws Exception {
    TestAccount a = createAccount();
    ObjectNode valid = mutation(manual("70.2"));
    ObjectNode extra = mutation(manual("70.3"));
    ((ObjectNode) extra.path("record")).put("createdAt", NOW.toString());
    assertFalse(weights.validateRequest("POST", SYNC, batch(extra).toString()).isEmpty());
    assertEquals(400, send(a, false, valid, extra).getResponse().getStatus());
    assertEquals(0, count("weight_records", a));
    assertEquals(
        400,
        exchange(
                a,
                MockMvcRequestBuilders.post(SYNC)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(batch(valid) + " {}"),
                null,
                false)
            .getResponse()
            .getStatus());
    for (ObjectNode body :
        List.of(
            batch(),
            batch(valid).put("contractVersion", "2.0.0"),
            batch(valid).put("extra", true))) {
      assertEquals(
          400,
          exchange(a, MockMvcRequestBuilders.post(SYNC), body, false).getResponse().getStatus());
    }
    ObjectNode[] tooMany = new ObjectNode[101];
    java.util.Arrays.fill(tooMany, valid);
    assertEquals(400, send(a, false, tooMany).getResponse().getStatus());
    assertEquals(0, count("sync_mutations", a));
    assertEquals(
        400,
        exchange(a, MockMvcRequestBuilders.get(WEIGHTS).param("limit", "0"), null, true)
            .getResponse()
            .getStatus());
    assertEquals(
        400,
        exchange(a, MockMvcRequestBuilders.get(WEIGHTS).param("cursor", "invalid"), null, true)
            .getResponse()
            .getStatus());
    ObjectNode[] hundred = new ObjectNode[100];
    for (int i = 0; i < 100; i++) hundred[i] = mutation(manual("70.2"));
    assertEquals(100, results(send(a, true, hundred)).size());
    assertEquals(100, count("weight_records", a));
  }

  @Test
  void weightWritesNeverPatchProfileRunsCaloriesRewardsOrFoundationChanges() throws Exception {
    TestAccount a = createAccount();
    UUID run = insertRun(a.userId());
    jdbc.update("UPDATE user_profiles SET current_weight_kg = 65 WHERE user_id = ?", a.userId());
    String profile =
        jdbc.queryForObject(
            "SELECT to_jsonb(r)::text FROM user_profiles r WHERE user_id = ?",
            String.class,
            a.userId());
    String originalRun =
        jdbc.queryForObject("SELECT to_jsonb(r)::text FROM runs r WHERE id = ?", String.class, run);
    send(a, true, mutation(manual("80")), mutation(hc("81.1234", "hc")));
    page(a, null, 100);
    assertEquals(
        profile,
        jdbc.queryForObject(
            "SELECT to_jsonb(r)::text FROM user_profiles r WHERE user_id = ?",
            String.class,
            a.userId()));
    assertEquals(
        originalRun,
        jdbc.queryForObject(
            "SELECT to_jsonb(r)::text FROM runs r WHERE id = ?", String.class, run));
    assertEquals(0, count("change_log", a));
    assertEquals(0, count("xp_awards", a));
    jdbc.update("DELETE FROM users WHERE id = ?", a.userId());
    assertEquals(0, count("weight_records", a));
    assertEquals(0, count("sync_mutations", a));
  }

  private ObjectNode manual(String weight) {
    Instant measured = NOW.minusSeconds(3600);
    ObjectNode n = objectMapper.createObjectNode();
    n.put("id", UUID.randomUUID().toString())
        .put("measuredAt", measured.toString())
        .put("zoneId", "Asia/Seoul")
        .put(
            "localDate",
            measured.atZone(java.time.ZoneId.of("Asia/Seoul")).toLocalDate().toString())
        .put("weightKg", new BigDecimal(weight))
        .put("source", "MANUAL")
        .put("entryPoint", "RECORDS")
        .putNull("externalRecordId");
    return n;
  }

  private ObjectNode hc(String weight, String external) {
    return manual(weight)
        .put("source", "HEALTH_CONNECT")
        .put("entryPoint", "HEALTH_CONNECT")
        .put("zoneId", "+09:00")
        .put("externalRecordId", external);
  }

  private ObjectNode mutation(ObjectNode record) {
    return objectMapper
        .createObjectNode()
        .put("mutationId", UUID.randomUUID().toString())
        .set("record", record);
  }

  private ObjectNode batch(ObjectNode... items) {
    ObjectNode b = objectMapper.createObjectNode().put("contractVersion", "1.0.0");
    var array = b.putArray("items");
    for (ObjectNode item : items) array.add(item);
    return b;
  }

  private MvcResult send(TestAccount a, boolean checkRequest, ObjectNode... items)
      throws Exception {
    return exchange(a, MockMvcRequestBuilders.post(SYNC), batch(items), checkRequest);
  }

  private JsonNode results(MvcResult result) throws Exception {
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return objectMapper.readTree(result.getResponse().getContentAsString()).path("results");
  }

  private JsonNode page(TestAccount a, @Nullable String cursor, int limit) throws Exception {
    var request = MockMvcRequestBuilders.get(WEIGHTS).param("limit", Integer.toString(limit));
    if (cursor != null) request.param("cursor", cursor);
    MvcResult r = exchange(a, request, null, true);
    assertEquals(200, r.getResponse().getStatus());
    return objectMapper.readTree(r.getResponse().getContentAsString());
  }

  private MvcResult exchange(
      @Nullable TestAccount a,
      MockHttpServletRequestBuilder request,
      @Nullable ObjectNode body,
      boolean checkRequest)
      throws Exception {
    if (a != null) request.header("Authorization", "Bearer " + a.accessToken());
    if (body != null)
      request.contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsBytes(body));
    MvcResult result = mockMvc.perform(request).andReturn();
    if (checkRequest) weights.assertValid(result);
    else weights.assertValidResponse(result);
    return result;
  }

  private int count(String table, TestAccount a) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM " + table + " WHERE user_id = ?", Integer.class, a.userId());
  }
}
