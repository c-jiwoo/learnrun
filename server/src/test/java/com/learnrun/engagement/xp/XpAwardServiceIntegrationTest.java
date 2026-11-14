package com.learnrun.engagement.xp;

import static com.learnrun.run.RunSamples.batch;
import static com.learnrun.run.RunSamples.item;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.RunSamples;
import com.learnrun.stage.FoundationSamples;
import com.learnrun.stage.MeasurementType;
import com.learnrun.stage.RunKind;
import com.learnrun.stage.StageRegressionFixtures;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.OpenApiContractValidator;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T015: 서버가 run·측정 반영 뒤 xp_awards를 runId당 한 번 만들고(FR-004), 기록 삭제·사다리 교체 뒤에도 남기는지(FR-003)를 실제
 * PostgreSQL 16(embedded)에서 본다. 조회 응답은 012 contracts/openapi.yaml과 대조한다.
 */
class XpAwardServiceIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String RUNS = "/api/v1/me/runs:sync";
  private static final String FOUNDATION = "/api/v1/me/foundation:sync";
  private static final String XP_AWARDS = "/api/v1/me/xp-awards";
  private static final int CONCURRENT_ROUNDS = 10;
  private final OpenApiContractValidator engagementContract =
      OpenApiContractValidator.forSpec("012-streak-xp-notifications");
  @Autowired private XpAwardService xpAwardService;

  @Test
  @DisplayName("완료한 기록 유지 run은 10 XP 한 행이고 같은 run을 세 번 보내도 한 행이다")
  void maintenanceOncePerRun() {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    List<ObjectNode> items =
        finishedRun(account, runId, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, false);

    for (int i = 0; i < 3; i++) syncAll(account, items);

    assertEquals(List.of(Map.of("run_id", runId, "amount", 10)), awards(account));
  }

  @Test
  @DisplayName("승급을 반영한 도전 통과는 완료 10과 보너스 10을 한 행에 담는다")
  @SneakyThrows
  void challengePassWithBonus() {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    syncAll(account, finishedRun(account, runId, RunKind.CHALLENGE, JudgementStatus.PASSED, true));

    assertEquals(20, awards(account).get(0).get("amount"));
    JsonNode lines =
        objectMapper.readTree(
            jdbc.queryForObject(
                "SELECT lines::text FROM xp_awards WHERE run_id = ?", String.class, runId));
    assertEquals(
        objectMapper.readTree(
            "[{\"reason\":\"CHALLENGE_COMPLETE\",\"amount\":10},"
                + "{\"reason\":\"CHALLENGE_PASS_BONUS\",\"amount\":10}]"),
        lines);
  }

  @Test
  @DisplayName("판정 전이거나 미완료면 만들지 않는다")
  void pendingOrIncompleteHasNoAward() {
    TestAccount account = createAccount();
    UUID pending = UUID.randomUUID();
    syncAll(
        account,
        List.of(
            item(objectMapper, pending, "start", RunSamples.start()),
            item(objectMapper, pending, "tracking", RunSamples.tracking())));
    UUID incomplete = UUID.randomUUID();
    syncAll(
        account,
        List.of(
            item(objectMapper, incomplete, "start", RunSamples.start()),
            item(
                objectMapper,
                incomplete,
                "tracking",
                RunSamples.tracking(RunSamples.ENDED_AT, false)),
            item(
                objectMapper,
                incomplete,
                "judgement",
                RunSamples.judgement(JudgementStatus.NOT_APPLICABLE)
                    .withStageRunRecognized(false))));

    assertEquals(List.of(), awards(account));
  }

  @Test
  @DisplayName("측정 결과는 foundation sync에서 10 XP를 만든다")
  void measurementAwardsOnFoundationSync() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());

    MvcResult result =
        post(
            account,
            FOUNDATION,
            FoundationSamples.mutation(0)
                .withMeasurements(List.of(FoundationSamples.measurement(runId))));

    assertEquals(200, result.getResponse().getStatus());
    assertEquals(List.of(Map.of("run_id", runId, "amount", 10)), awards(account));
  }

  @Test
  @DisplayName("측정 XP는 하루 1회다: 같은 날 두 번째 측정은 XP가 없고 다음 날 측정은 다시 받는다")
  void measurementXpOncePerDay() {
    TestAccount account = createAccount();
    UUID first = insertRun(account.userId());
    UUID sameDay =
        insertRun(
            account.userId(),
            "ASSESSMENT",
            Instant.parse("2026-10-12T05:00:00Z"),
            "PENDING",
            null,
            null);
    UUID nextDay =
        insertRun(
            account.userId(),
            "ASSESSMENT",
            Instant.parse("2026-10-13T00:00:00Z"),
            "PENDING",
            null,
            null);

    MvcResult result =
        post(
            account,
            FOUNDATION,
            FoundationSamples.mutation(0)
                .withMeasurements(
                    List.of(
                        FoundationSamples.measurement(first),
                        FoundationSamples.measurement(sameDay, MeasurementType.REASSESSMENT, null),
                        FoundationSamples.measurement(
                            nextDay, MeasurementType.REASSESSMENT, null))));

    assertEquals(200, result.getResponse().getStatus());
    List<UUID> awarded = awards(account).stream().map(row -> (UUID) row.get("run_id")).toList();
    // 같은 날 두 측정 가운데 하나만 받는다(먼저 처리된 쪽). 다음 날 측정은 받는다.
    assertEquals(2, awarded.size());
    assertEquals(1, awarded.stream().filter(id -> id.equals(first) || id.equals(sameDay)).count());
    assertEquals(true, awarded.contains(nextDay));
  }

  @Test
  @DisplayName("같은 날 두 측정을 동시에 적립해도 하루 1회 잠금으로 한 행만 생긴다")
  @SneakyThrows
  void concurrentSameDayMeasurementsAwardOnce() {
    // 잠금이 없으면 두 트랜잭션이 서로의 행을 보지 못해 둘 다 적립한다. 경합은 매번 나지 않아 여러 계정으로 되풀이한다.
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      for (int round = 0; round < CONCURRENT_ROUNDS; round++) {
        TestAccount account = createAccount();
        UUID first = insertMeasuredRun(account.userId(), Instant.parse("2026-10-12T01:00:00Z"));
        UUID second = insertMeasuredRun(account.userId(), Instant.parse("2026-10-12T02:00:00Z"));
        CyclicBarrier barrier = new CyclicBarrier(2);
        Future<Boolean> a =
            pool.submit(
                () -> {
                  barrier.await(5, TimeUnit.SECONDS);
                  return xpAwardService.awardForRun(account.userId(), first);
                });
        Future<Boolean> b =
            pool.submit(
                () -> {
                  barrier.await(5, TimeUnit.SECONDS);
                  return xpAwardService.awardForRun(account.userId(), second);
                });

        assertEquals(
            1, (a.get(10, TimeUnit.SECONDS) ? 1 : 0) + (b.get(10, TimeUnit.SECONDS) ? 1 : 0));
        assertEquals(1, awards(account).size(), "round " + round);
      }
    } finally {
      pool.shutdownNow();
    }
  }

  /** 측정 결과 행까지 있는 측정 run. foundation sync를 거치지 않아 적립은 테스트가 직접 부른다. */
  private UUID insertMeasuredRun(UUID userId, Instant startedAt) {
    UUID runId = insertRun(userId, "ASSESSMENT", startedAt, "PENDING", null, null);
    jdbc.update(
        """
        INSERT INTO measurement_results (id, user_id, run_id, type, configuration, sustained_ms, distance_meters, end_reason,
            perceived_exertion, valid, measured_at, axis, revision, updated_at)
        VALUES (?, ?, ?, 'FIRST', 'COMFORTABLE', 600000, 1500, 'USER', 3, true, now(), 'DURATION', 1, now())""",
        UUID.randomUUID(),
        userId,
        runId);
    return runId;
  }

  @Test
  @DisplayName("run을 지워도 XP 행은 남고 조회는 runId당 한 행을 계약대로 돌려준다")
  void awardSurvivesRunDeletion() {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    syncAll(
        account,
        finishedRun(account, runId, RunKind.MAINTENANCE, JudgementStatus.NOT_APPLICABLE, false));

    jdbc.update("DELETE FROM runs WHERE id = ?", runId);

    JsonNode page = listAwards(account, null);
    assertEquals(1, page.get("items").size());
    assertEquals(runId.toString(), page.get("items").get(0).get("runId").asText());
    assertEquals(10, page.get("items").get(0).get("amount").asInt());
    assertEquals(false, page.get("hasMore").asBoolean());
    assertEquals(0, listAwards(account, page.get("nextCursor").asText()).get("items").size());
  }

  private List<ObjectNode> finishedRun(
      TestAccount account, UUID runId, RunKind kind, JudgementStatus status, boolean promotion) {
    var start = RunSamples.start(kind);
    if (kind == RunKind.CHALLENGE) {
      start =
          StageRegressionFixtures.activeChallenge(
              jdbc,
              objectMapper,
              account.userId(),
              insertRun(
                  account.userId(),
                  "ASSESSMENT",
                  RunSamples.STARTED_AT.minusSeconds(3600),
                  "PENDING",
                  null,
                  null));
    }
    List<ObjectNode> items = new ArrayList<>();
    items.add(item(objectMapper, runId, "start", start));
    items.add(item(objectMapper, runId, "tracking", RunSamples.tracking()));
    if (kind == RunKind.CHALLENGE) {
      items.add(
          item(
              objectMapper,
              runId,
              "report",
              RunSamples.report().withTargetDistanceMeasurement(null)));
    }
    items.add(item(objectMapper, runId, "judgement", RunSamples.judgement(status, promotion)));
    return items;
  }

  @SneakyThrows
  private void syncAll(TestAccount account, List<ObjectNode> items) {
    MvcResult result =
        post(account, RUNS, batch(objectMapper, items.toArray(ObjectNode[]::new)), true);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    for (JsonNode row :
        objectMapper.readTree(result.getResponse().getContentAsString()).get("results")) {
      assertEquals(
          true,
          List.of("APPLIED", "DUPLICATE").contains(row.get("status").asText()),
          row.toString());
    }
  }

  private List<Map<String, Object>> awards(TestAccount account) {
    return jdbc.queryForList(
        "SELECT run_id, amount FROM xp_awards WHERE user_id = ? ORDER BY earned_at",
        account.userId());
  }

  @SneakyThrows
  private JsonNode listAwards(TestAccount account, String cursor) {
    var request = MockMvcRequestBuilders.get(XP_AWARDS);
    if (cursor != null) request.param("cursor", cursor);
    request.header("Authorization", "Bearer " + account.accessToken());
    MvcResult result = mockMvc.perform(request).andReturn();
    engagementContract.assertValid(result);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
