package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.shared.model.*;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.rule.StageStore;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;

/** 실제 MockMvc 요청·응답을 004 원본 계약(stage-api 2.0.0)으로 검증한다. Docker 없을 때 건너뛰지 않는다. */
class StageApiContractTest extends StageApiTestSupport {
  @ServiceConnection
  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

  static {
    POSTGRES.start();
  }

  private static final List<String> JOURNEY_FIELDS =
      List.of("journeyId", "journeyIndex", "kind", "journeyGoal", "startVdot", "firstGap");

  @Autowired StageStore store;

  @Test
  void allFourEndpointsAndStrictRequests() {
    assertEquals("2.0.0", stageContract.getVersion());
    var b = bootstrap();
    var list = stageCall(b.account(), "GET", LADDERS, null, true);
    assertEquals(1, json(list).path("items").size());
    assertEquals(b.account().userId().toString(), json(list).at("/items/0/userId").asText());
    assertEquals(
        "APPLIED",
        guideSync(b.account(), UUID.randomUUID(), guide()).at("/results/0/status").asText());
    var guides =
        stageCall(b.account(), "GET", GUIDES + "?from=" + WEEK + "&to=" + WEEK, null, true);
    assertEquals(0, json(guides).at("/items/0/completedRuns").asInt());
    var extra =
        objectMapper.valueToTree(
            new com.learnrun.stage.ladder.StageLadderService.Request(
                UUID.randomUUID(), List.of(b.ladder())));
    ((com.fasterxml.jackson.databind.node.ObjectNode) extra).put("unknown", true);
    assertEquals(
        400,
        stageCall(b.account(), "POST", LADDERS + ":sync", extra, false).getResponse().getStatus());
    assertEquals(401, stageCall(null, "GET", LADDERS, null, true).getResponse().getStatus());
    assertEquals(
        400,
        stageCall(b.account(), "GET", GUIDES + "?from=2026-10-13&to=2026-10-19", null, false)
            .getResponse()
            .getStatus());
    var nested =
        objectMapper.valueToTree(
            new com.learnrun.stage.ladder.StageLadderService.Request(
                UUID.randomUUID(), List.of(b.ladder())));
    ((com.fasterxml.jackson.databind.node.ObjectNode) nested.at("/items/0"))
        .put("mutationId", UUID.randomUUID().toString());
    assertEquals(
        400,
        stageCall(b.account(), "POST", LADDERS + ":sync", nested, false).getResponse().getStatus());
    assertEquals(
        400,
        stageCall(
                b.account(),
                "POST",
                LADDERS + ":sync",
                new com.learnrun.stage.ladder.StageLadderService.Request(
                    UUID.randomUUID(), Collections.nCopies(21, b.ladder())),
                false)
            .getResponse()
            .getStatus());
    assertEquals(
        400,
        stageCall(
                b.account(),
                "POST",
                GUIDES + ":sync",
                new com.learnrun.stage.weekly.WeeklyRunGuideService.Request(
                    UUID.randomUUID(), Collections.nCopies(54, guide())),
                false)
            .getResponse()
            .getStatus());
  }

  /** stage-1.x 사다리는 여정 필드를 null, intermediateGoal을 false로 같은 StageLadder 형식으로 돌려준다. */
  @Test
  void legacyLadderReturnsNullJourneyFields() {
    var b = prepare(createAccount());
    var legacy = legacyLadder(b);
    store.insert(b.account().userId(), legacy, APPLIED);

    var item = json(stageCall(b.account(), "GET", LADDERS, null, true)).at("/items/0");

    assertEquals(legacy.id().toString(), item.path("id").asText());
    assertEquals("stage-1.0.0", item.path("ruleVersion").asText());
    for (String field : JOURNEY_FIELDS) {
      assertTrue(item.has(field), field);
      assertTrue(item.get(field).isNull(), field);
    }
    assertFalse(item.path("intermediateGoal").asBoolean(true));
  }

  /** 2.0.0의 여정 필드와 새 LadderSource(LEGACY_RESET·NEXT_JOURNEY)가 응답 계약에 맞는다. */
  @Test
  void journeyLaddersWithNewSourcesMatchContract() {
    var b = prepare(createAccount());
    UUID user = b.account().userId();
    store.insert(user, legacyLadder(b), APPLIED);
    var reset = legacyReset(b);
    store.insert(user, reset, APPLIED);
    var next = nextJourney(b, reset.id());
    store.insert(user, next, APPLIED);

    var items = json(stageCall(b.account(), "GET", LADDERS, null, true)).path("items");

    assertEquals(3, items.size());
    var byId = new HashMap<String, com.fasterxml.jackson.databind.JsonNode>();
    items.forEach(it -> byId.put(it.path("id").asText(), it));
    var first = byId.get(reset.id().toString());
    assertEquals("LEGACY_RESET", first.path("source").asText());
    assertEquals(1, first.path("journeyIndex").asInt());
    assertTrue(first.path("previousLadderId").isNull());
    assertEquals("EXTEND", first.path("kind").asText());
    var second = byId.get(next.id().toString());
    assertEquals("NEXT_JOURNEY", second.path("source").asText());
    assertEquals(2, second.path("journeyIndex").asInt());
    assertEquals(reset.id().toString(), second.path("previousLadderId").asText());
    assertEquals("HOLD", second.path("kind").asText());
    assertTrue(second.path("startVdot").isNull());
  }

  /** 여정 생성 요청은 여정 필드 키를 모두 보내야 하고 stage-1.x 사다리 값은 null로 보낸다(StageLadderCreate). */
  @Test
  void ladderCreateSchemaRequiresJourneyKeys() {
    var b = prepare(createAccount());
    ObjectNode journey = objectMapper.valueToTree(legacyReset(b));
    assertEquals(List.of(), stageContract.validateSchema("StageLadderCreate", journey.toString()));
    ObjectNode legacy = objectMapper.valueToTree(legacyLadder(b));
    assertEquals(List.of(), stageContract.validateSchema("StageLadderCreate", legacy.toString()));
    for (String field : List.of("journeyId", "journeyIndex", "kind", "journeyGoal", "firstGap")) {
      ObjectNode missing = journey.deepCopy();
      missing.remove(field);
      assertFalse(
          stageContract.validateSchema("StageLadderCreate", missing.toString()).isEmpty(), field);
    }
    ObjectNode unknownSource = journey.deepCopy().put("source", "LEGACY_REPLACEMENT");
    assertFalse(
        stageContract.validateSchema("StageLadderCreate", unknownSource.toString()).isEmpty());
  }

  private static StageLadderCreate legacyLadder(Bootstrap b) {
    return b.ladder()
        .withId(UUID.randomUUID())
        .withJourneyId(null)
        .withJourneyIndex(null)
        .withKind(null)
        .withFixedDurationMs(null)
        .withFinalTargetDistanceMeters(null)
        .withFinalTargetRecordMs(null)
        .withJourneyGoal(null)
        .withIntermediateGoal(false)
        .withPreviousLadderId(null)
        .withStartVdot(null)
        .withFirstGap(null)
        .withSource(StageLadderCreate.Source.FIRST_ASSESSMENT)
        .withLadderReservationId(b.reservation().id())
        .withBasisRunId(b.assessmentRun())
        .withBasisMeasurementId(b.measurement().id())
        .withFirstStageGoal(new Goal(Axis.DURATION, FIXED_MS, null, null, null, null))
        .withFirstPaceRange(new PaceRange(345, 375))
        .withMaxStageNumber(30)
        .withRuleVersion("stage-1.0.0")
        .withAppliedAt(APPLIED.minusSeconds(60))
        .withCreatedAt(APPLIED.minusSeconds(60));
  }

  /** 3km/20분 측정으로 기존 계정을 처리한 30분 늘리기 첫 여정(research §13·§15). */
  private static StageLadderCreate legacyReset(Bootstrap b) {
    return new StageLadderCreate(
        UUID.randomUUID(),
        UUID.randomUUID(),
        1,
        Axis.DURATION,
        JourneyKind.EXTEND,
        1_800_000L,
        null,
        5000.0,
        null,
        new Goal(Axis.DURATION, 1_800_000L, 5000.0, null, null, null),
        false,
        StageLadderCreate.Source.LEGACY_RESET,
        null,
        null,
        null,
        null,
        null,
        b.assessmentRun(),
        b.measurement().id(),
        1,
        new Goal(Axis.DURATION, 1_800_000L, 3970.0, null, null, null),
        22.94568481743328,
        0.5922969958888142,
        new PaceRange(438.4, 468.4),
        19,
        "stage-2.0.0",
        APPLIED,
        APPLIED);
  }

  /** 다음 목표로 정한 5km 버티기 여정. 버티기는 startVdot이 없다. */
  private static StageLadderCreate nextJourney(Bootstrap b, UUID previous) {
    Instant at = APPLIED.plusSeconds(1);
    return new StageLadderCreate(
        UUID.randomUUID(),
        UUID.randomUUID(),
        2,
        Axis.DISTANCE,
        JourneyKind.HOLD,
        null,
        5000.0,
        null,
        null,
        new Goal(Axis.DISTANCE, null, 5000.0, null, null, null),
        false,
        StageLadderCreate.Source.NEXT_JOURNEY,
        previous,
        null,
        null,
        UUID.randomUUID(),
        new StageLadderCreate.AppliedProfileGoal(
            Axis.DISTANCE, new Goal(Axis.DISTANCE, null, 5000.0, null, null, null), 5000.0),
        null,
        b.measurement().id(),
        1,
        new Goal(Axis.DISTANCE, null, 2700.0, null, null, null),
        null,
        0.05,
        new PaceRange(385, 415),
        12,
        "stage-2.0.0",
        at,
        at);
  }
}
