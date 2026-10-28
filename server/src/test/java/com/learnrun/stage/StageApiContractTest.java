package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;

/** 실제 MockMvc 요청·응답을 004 원본 계약으로 검증한다. Docker 없을 때 건너뛰지 않는다. */
class StageApiContractTest extends StageApiTestSupport {
  @ServiceConnection
  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

  static {
    POSTGRES.start();
  }

  @Test
  void allFourEndpointsAndStrictRequests() {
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
}
