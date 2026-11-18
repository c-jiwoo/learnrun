package com.learnrun.run;

import static com.learnrun.run.RunSamples.batch;
import static com.learnrun.run.RunSamples.dropFields;
import static com.learnrun.run.RunSamples.item;
import static com.learnrun.run.RunSamples.node;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T106: {@code POST /me/runs:sync}, {@code GET /me/runs}를 openapi.yaml 1.1.0과 대조한다(embedded
 * PostgreSQL 16).
 */
class RunSyncContractTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/runs:sync";
  private static final String RUNS = "/api/v1/me/runs";

  @Test
  @DisplayName("start부터 judgement까지 영역별로 올리고 결과는 계약 형식이다")
  void syncAllSectionsInContractShape() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();

    List<JsonNode> results =
        sync(
            account,
            batch(
                objectMapper,
                item(objectMapper, runId, "start", RunSamples.start()),
                item(objectMapper, runId, "tracking", RunSamples.tracking()),
                item(objectMapper, runId, "report", RunSamples.report()),
                item(
                    objectMapper,
                    runId,
                    "judgement",
                    RunSamples.judgement(JudgementStatus.NOT_APPLICABLE))));

    assertEquals(
        List.of("APPLIED", "APPLIED", "APPLIED", "APPLIED"),
        results.stream().map(it -> it.get("status").asText()).toList());
    assertEquals(
        List.of(1L, 2L, 3L, 4L), results.stream().map(it -> it.get("revision").asLong()).toList());
    assertEquals(
        List.of(1L, 1L, 1L, 1L),
        results.stream().map(it -> it.get("sectionRevision").asLong()).toList());
    assertTrue(
        results.stream()
            .allMatch(
                it ->
                    it.get("entityId").asText().equals(runId.toString())
                        && it.get("error").isNull()));

    JsonNode items = json(get(account, RUNS)).get("items");
    assertEquals(1, items.size());
    JsonNode run = items.get(0);
    assertEquals(runId.toString(), run.get("id").asText());
    assertEquals(account.userId().toString(), run.get("userId").asText());
    assertEquals(4, run.get("revision").asLong());
    assertEquals(List.of("KNEE"), texts(run.get("start").get("checkIn").get("painAreas")));
    assertEquals("NOT_APPLICABLE", run.get("judgement").get("status").asText());
  }

  @Test
  @DisplayName("GET me runs는 opaque cursor로 최대 limit개씩 주고 마지막 cursor로 증분만 받는다")
  void pagesWithOpaqueCursorAndDelta() throws Exception {
    TestAccount account = createAccount();
    List<UUID> ids = IntStream.range(0, 3).mapToObj(i -> UUID.randomUUID()).toList();
    sync(
        account,
        batch(
            objectMapper,
            ids.stream()
                .map(id -> item(objectMapper, id, "start", RunSamples.start()))
                .toArray(ObjectNode[]::new)));

    JsonNode first = json(get(account, RUNS + "?limit=2"));
    assertEquals(ids.subList(0, 2).stream().map(UUID::toString).toList(), ids(first.get("items")));
    assertTrue(first.get("hasMore").asBoolean());
    JsonNode second =
        json(get(account, RUNS + "?limit=2&cursor=" + first.get("nextCursor").asText()));
    assertEquals(List.of(ids.get(2).toString()), ids(second.get("items")));
    assertFalse(second.get("hasMore").asBoolean());

    // 다음 증분 조회에는 그 뒤 바뀐 run만 온다.
    String cursor = second.get("nextCursor").asText();
    assertTrue(json(get(account, RUNS + "?cursor=" + cursor)).get("items").isEmpty());
    sync(
        account,
        batch(objectMapper, item(objectMapper, ids.get(0), "tracking", RunSamples.tracking())));
    JsonNode delta = json(get(account, RUNS + "?cursor=" + cursor));
    assertEquals(List.of(ids.get(0).toString()), ids(delta.get("items")));
    assertEquals(1, delta.get("items").get(0).get("sectionRevisions").get("tracking").asLong());
  }

  @Test
  @DisplayName("cursor는 계정 범위이고 limit은 1부터 100까지다")
  void cursorIsAccountScopedAndLimitBounded() throws Exception {
    TestAccount account = createAccount();
    TestAccount other = createAccount();
    sync(
        account,
        batch(objectMapper, item(objectMapper, UUID.randomUUID(), "start", RunSamples.start())));
    String cursor = json(get(account, RUNS + "?limit=1")).get("nextCursor").asText();

    assertTrue(json(get(other, RUNS)).get("items").isEmpty());
    assertEquals(400, get(other, RUNS + "?cursor=" + cursor).getResponse().getStatus());
    assertEquals(400, get(account, RUNS + "?cursor=not-a-cursor").getResponse().getStatus());
    assertEquals(400, get(account, RUNS + "?limit=101").getResponse().getStatus());
    assertEquals(400, get(account, RUNS + "?limit=0").getResponse().getStatus());
  }

  @Test
  @DisplayName("Key Entities에 없는 필드는 payload 안이든 항목이든 400이다")
  void unknownFieldsAreRejected() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    ObjectNode start = node(objectMapper, RunSamples.start()).put("shoeBrand", "x");

    MvcResult inPayload =
        post(account, SYNC, batch(objectMapper, item(objectMapper, runId, "start", start)), false);
    assertEquals(400, inPayload.getResponse().getStatus());
    assertEquals("VALIDATION_FAILED", json(inPayload).get("error").get("code").asText());
    assertTrue(
        json(inPayload)
            .get("error")
            .get("details")
            .toString()
            .contains("items[0].payload.shoeBrand"));

    ObjectNode inItem =
        item(objectMapper, runId, "start", RunSamples.start()).put("deviceName", "pixel");
    assertEquals(
        400, post(account, SYNC, batch(objectMapper, inItem), false).getResponse().getStatus());
    assertEquals(0, count(account));
  }

  @Test
  @DisplayName("baseRevision이 null이면 0으로 읽지 않고 400이다")
  void nullBaseRevisionIsRejected() throws Exception {
    TestAccount account = createAccount();
    ObjectNode item =
        item(objectMapper, UUID.randomUUID(), "start", RunSamples.start()).putNull("baseRevision");

    MvcResult result = post(account, SYNC, batch(objectMapper, item), false);

    assertEquals(400, result.getResponse().getStatus());
    assertEquals("VALIDATION_FAILED", json(result).get("error").get("code").asText());
    assertEquals(0, count(account));
  }

  @Test
  @DisplayName("contractVersion 1_0_0 payload도 받고 1_1_0 필드는 null·빈 목록으로 돌려준다")
  void acceptsLegacyPayloadAndReturnsEmptyNewFields() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    ObjectNode start = node(objectMapper, RunSamples.start());
    ((ObjectNode) start.get("checkIn")).put("painArea", "ANKLE").remove("painAreas");
    ObjectNode tracking =
        dropFields(node(objectMapper, RunSamples.tracking()), RunSamples.TRACKING_1_1_0);
    ObjectNode report =
        dropFields(node(objectMapper, RunSamples.report()), RunSamples.REPORT_1_1_0);

    List<JsonNode> results =
        sync(
            account,
            batch(
                objectMapper,
                "1.0.0",
                item(objectMapper, runId, "start", start),
                item(objectMapper, runId, "tracking", tracking),
                item(objectMapper, runId, "report", report)));

    assertEquals(
        List.of("APPLIED", "APPLIED", "APPLIED"),
        results.stream().map(it -> it.get("status").asText()).toList());
    JsonNode items = json(get(account, RUNS)).get("items");
    assertEquals(1, items.size());
    JsonNode run = items.get(0);
    assertEquals("1.0.0", run.get("contractVersion").asText());
    assertEquals(List.of("ANKLE"), texts(run.get("start").get("checkIn").get("painAreas")));
    assertTrue(run.get("tracking").get("segments").isEmpty());
    assertTrue(run.get("tracking").get("completed").isNull());
    assertTrue(run.get("report").get("splitPaceCv").isNull());
  }

  @Test
  @DisplayName("1_6_0 여정·연속 거리·고정 시간 안 거리·수준 안내를 받아 GET me runs로 돌려준다")
  void roundTripsContract160Fields() throws Exception {
    TestAccount account = createAccount();
    UUID extendRun = UUID.randomUUID();
    UUID holdRun = UUID.randomUUID();
    UUID extendJourney = UUID.randomUUID();
    UUID holdJourney = UUID.randomUUID();
    RunStart extend =
        RunSamples.journeyStart(
            RunKind.CHALLENGE, JourneyKind.EXTEND, Axis.DURATION, extendJourney, UUID.randomUUID());
    RunStart hold =
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.HOLD, Axis.DISTANCE, holdJourney, UUID.randomUUID());
    Report extendReport =
        RunSamples.report()
            .withTargetDistanceMeasurement(null)
            .withFixedTimeDistanceMeasurement(RunSamples.fixedTimeDistance())
            .withRecommendation(
                new Recommendation(
                    RecommendationKind.CHALLENGE,
                    null,
                    null,
                    null,
                    new LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 5)));

    List<JsonNode> results =
        sync(
            account,
            batch(
                objectMapper,
                item(objectMapper, extendRun, "start", extend),
                item(objectMapper, extendRun, "report", extendReport),
                item(objectMapper, holdRun, "start", hold),
                item(
                    objectMapper,
                    holdRun,
                    "tracking",
                    RunSamples.tracking().withMaxContinuousDistanceMeters(4200.0))));

    assertEquals(
        List.of("APPLIED", "APPLIED", "APPLIED", "APPLIED"),
        results.stream().map(it -> it.get("status").asText()).toList(),
        results.toString());
    JsonNode items = json(get(account, RUNS)).get("items");
    JsonNode extendView = byId(items, extendRun);
    assertEquals(extendJourney.toString(), extendView.get("start").get("journeyId").asText());
    assertEquals("EXTEND", extendView.get("start").get("journeyKind").asText());
    assertEquals("DURATION", extendView.get("start").get("axis").asText());
    JsonNode fixed = extendView.get("report").get("fixedTimeDistanceMeasurement");
    assertEquals(RunSamples.FIXED_DURATION_MS, fixed.get("fixedDurationMs").asLong());
    assertEquals(5050.0, fixed.get("distanceMeters").asDouble());
    JsonNode guidance = extendView.get("report").get("recommendation").get("levelGuidance");
    assertEquals("CAN_CLEAR_HIGHER", guidance.get("kind").asText());
    assertEquals(5, guidance.get("stageNumber").asInt());
    JsonNode holdView = byId(items, holdRun);
    assertEquals("HOLD", holdView.get("start").get("journeyKind").asText());
    assertEquals(4200.0, holdView.get("tracking").get("maxContinuousDistanceMeters").asDouble());
  }

  @Test
  @DisplayName("1_6_0 필드가 없는 이전 run payload도 받고 새 필드는 null로 돌려준다")
  void acceptsPayloadWithout160Fields() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    ObjectNode report =
        dropFields(node(objectMapper, RunSamples.report()), RunSamples.REPORT_1_6_0);
    ((ObjectNode) report.get("recommendation")).remove("levelGuidance");

    List<JsonNode> results =
        sync(
            account,
            batch(
                objectMapper,
                item(
                    objectMapper,
                    runId,
                    "start",
                    dropFields(node(objectMapper, RunSamples.start()), RunSamples.START_1_6_0)),
                item(
                    objectMapper,
                    runId,
                    "tracking",
                    dropFields(
                        node(objectMapper, RunSamples.tracking()), RunSamples.TRACKING_1_6_0)),
                item(objectMapper, runId, "report", report)));

    assertEquals(
        List.of("APPLIED", "APPLIED", "APPLIED"),
        results.stream().map(it -> it.get("status").asText()).toList());
    JsonNode run = json(get(account, RUNS)).get("items").get(0);
    assertTrue(run.get("start").get("journeyId").isNull());
    assertTrue(run.get("start").get("journeyKind").isNull());
    assertTrue(run.get("tracking").get("maxContinuousDistanceMeters").isNull());
    assertTrue(run.get("report").get("fixedTimeDistanceMeasurement").isNull());
    assertTrue(run.get("report").get("recommendation").get("levelGuidance").isNull());
  }

  @Test
  @DisplayName("여정 종류와 축이 맞지 않거나 1_6_0 거리 고정에 목표 거리가 없으면 400이다")
  void rejectsJourneyAxisMismatchAndMissingTargetDistance() throws Exception {
    TestAccount account = createAccount();
    RunStart extendDistance =
        RunSamples.journeyStart(
            RunKind.MAINTENANCE,
            JourneyKind.EXTEND,
            Axis.DISTANCE,
            UUID.randomUUID(),
            UUID.randomUUID());
    RunStart reduceWithoutTarget =
        RunSamples.journeyStart(
                RunKind.MAINTENANCE,
                JourneyKind.REDUCE,
                Axis.DISTANCE,
                UUID.randomUUID(),
                UUID.randomUUID())
            .withTargetDistanceMeters(null);

    for (RunStart start : List.of(extendDistance, reduceWithoutTarget)) {
      MvcResult result =
          post(
              account,
              SYNC,
              batch(objectMapper, item(objectMapper, UUID.randomUUID(), "start", start)),
              false);
      assertEquals(400, result.getResponse().getStatus());
      assertEquals("VALIDATION_FAILED", json(result).get("error").get("code").asText());
    }
    assertEquals(0, count(account));
  }

  @Test
  @DisplayName("지원하지 않는 contractVersion과 100개 초과 batch는 400이다")
  void unsupportedVersionAndOversizedBatchAreRejected() throws Exception {
    TestAccount account = createAccount();
    ObjectNode one = item(objectMapper, UUID.randomUUID(), "start", RunSamples.start());

    assertEquals(
        400,
        post(account, SYNC, batch(objectMapper, "2.0.0", one), false).getResponse().getStatus());
    ObjectNode[] many =
        IntStream.range(0, 101)
            .mapToObj(i -> item(objectMapper, UUID.randomUUID(), "start", RunSamples.start()))
            .toArray(ObjectNode[]::new);
    assertEquals(
        400, post(account, SYNC, batch(objectMapper, many), false).getResponse().getStatus());
  }

  @Test
  @DisplayName("인증 없이 부르면 401이다")
  void unauthenticatedIs401() throws Exception {
    assertEquals(401, get(null, RUNS).getResponse().getStatus());
    ObjectNode one = item(objectMapper, UUID.randomUUID(), "start", RunSamples.start());
    assertEquals(401, post(null, SYNC, batch(objectMapper, one), true).getResponse().getStatus());
  }

  private List<JsonNode> sync(TestAccount account, ObjectNode body) throws Exception {
    MvcResult result = post(account, SYNC, body, true);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    List<JsonNode> results = new ArrayList<>();
    json(result).get("results").forEach(results::add);
    return results;
  }

  private int count(TestAccount account) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT count(*) FROM runs WHERE user_id = ?", Integer.class, account.userId()));
  }

  private JsonNode json(MvcResult result) throws Exception {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private static JsonNode byId(JsonNode items, UUID id) {
    return StreamSupport.stream(items.spliterator(), false)
        .filter(it -> it.get("id").asText().equals(id.toString()))
        .findFirst()
        .orElseThrow();
  }

  private static List<String> ids(JsonNode items) {
    return StreamSupport.stream(items.spliterator(), false)
        .map(it -> it.get("id").asText())
        .toList();
  }

  private static List<String> texts(JsonNode array) {
    return StreamSupport.stream(array.spliterator(), false).map(JsonNode::asText).toList();
  }
}
