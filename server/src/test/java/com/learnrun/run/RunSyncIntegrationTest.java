package com.learnrun.run;

import static com.learnrun.run.RunSamples.STARTED_AT;
import static com.learnrun.run.RunSamples.batch;
import static com.learnrun.run.RunSamples.item;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.shared.event.RunAreaApplied;
import com.learnrun.shared.event.RunSection;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** T107: run 동기화의 갱신·보존·멱등·충돌·보충 묶음·계정 범위·이벤트를 실제 PostgreSQL 16(embedded)에서 확인한다. */
@Import(RunSyncIntegrationTest.EventConfig.class)
class RunSyncIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/runs:sync";
  private static final String RUNS = "/api/v1/me/runs";

  @Autowired private RecordedRunEvents events;

  @BeforeEach
  void clearEvents() {
    events.clear();
  }

  @Test
  @DisplayName("같은 runId는 영역을 갱신하고 다른 id는 시작 시각이 같아도 따로 보존한다")
  void sameRunIdUpdatesAndOtherIdsAreKept() throws Exception {
    TestAccount account = createAccount();
    UUID a = UUID.randomUUID();
    UUID b = UUID.randomUUID();
    sync(
        account,
        item(objectMapper, a, "start", RunSamples.start()),
        item(objectMapper, b, "start", RunSamples.start()));

    sync(account, item(objectMapper, a, "tracking", RunSamples.tracking(null, null)));
    JsonNode updated =
        single(sync(account, item(objectMapper, a, "tracking", RunSamples.tracking(), 1)));

    assertEquals("APPLIED", updated.get("status").asText());
    assertEquals(2, updated.get("sectionRevision").asLong());
    assertEquals(3, updated.get("revision").asLong());
    assertEquals(2, count(account));
    Map<String, Object> row =
        jdbc.queryForMap("SELECT completed, ended_at, tracking_revision FROM runs WHERE id = ?", a);
    assertEquals(true, row.get("completed"));
    assertEquals(RunSamples.ENDED_AT, ((Timestamp) row.get("ended_at")).toInstant());
    assertEquals(2L, row.get("tracking_revision"));
  }

  @Test
  @DisplayName("같은 mutationId 재전송은 원래 ack를 주고 다른 body는 409다")
  void resendReturnsOriginalAckAndDifferentBodyConflicts() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    UUID mutationId = UUID.randomUUID();
    JsonNode first =
        single(
            sync(account, item(objectMapper, runId, "start", RunSamples.start(), 0, mutationId)));
    events.clear();

    JsonNode again =
        single(
            sync(account, item(objectMapper, runId, "start", RunSamples.start(), 0, mutationId)));
    assertEquals("DUPLICATE", again.get("status").asText());
    assertEquals(first.get("revision"), again.get("revision"));
    assertEquals(first.get("updatedAt"), again.get("updatedAt"));

    JsonNode other =
        single(
            sync(
                account,
                item(objectMapper, runId, "start", RunSamples.start(70.0), 0, mutationId)));
    assertEquals("CONFLICT", other.get("status").asText());
    assertEquals("MUTATION_CONFLICT", other.get("error").get("error").get("code").asText());
    assertTrue(events.all.isEmpty(), "DUPLICATE·충돌은 이벤트를 내지 않는다");
  }

  @Test
  @DisplayName("오래된 영역 revision은 409이고 현재 revision을 알려 준다")
  void staleSectionRevisionConflicts() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    sync(account, item(objectMapper, runId, "start", RunSamples.start()));
    sync(account, item(objectMapper, runId, "report", RunSamples.report().withPassed(null)));

    JsonNode stale =
        single(sync(account, item(objectMapper, runId, "report", RunSamples.report(), 0)));

    assertEquals("CONFLICT", stale.get("status").asText());
    assertEquals("REVISION_CONFLICT", stale.get("error").get("error").get("code").asText());
    assertEquals(1, stale.get("error").get("error").get("details").get("currentRevision").asLong());
    assertTrue(stale.get("revision").isNull());
  }

  @Test
  @DisplayName("시작 snapshot 수정은 409이고 같은 값 재전송은 바꾸지 않는다")
  void startSnapshotIsImmutable() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    sync(account, item(objectMapper, runId, "start", RunSamples.start()));
    events.clear();

    JsonNode same = single(sync(account, item(objectMapper, runId, "start", RunSamples.start())));
    assertEquals("APPLIED", same.get("status").asText());
    assertEquals(1, same.get("revision").asLong());

    JsonNode changed =
        single(sync(account, item(objectMapper, runId, "start", RunSamples.start(72.0))));
    assertEquals("CONFLICT", changed.get("status").asText());
    assertEquals(
        "START_IMMUTABLE", changed.get("error").get("error").get("details").get("reason").asText());
    assertTrue(events.all.isEmpty());
  }

  @Test
  @DisplayName("확정 판정과 승급은 덮어쓸 수 없다")
  void finalJudgementAndPromotionAreKept() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    var challenge =
        com.learnrun.stage.StageRegressionFixtures.activeChallenge(
            jdbc,
            objectMapper,
            account.userId(),
            insertRun(
                account.userId(),
                "ASSESSMENT",
                STARTED_AT.minusSeconds(3600),
                "PENDING",
                null,
                null));
    sync(account, item(objectMapper, runId, "start", challenge));
    sync(account, item(objectMapper, runId, "tracking", RunSamples.tracking().withCompleted(true)));
    sync(
        account,
        item(
            objectMapper,
            runId,
            "report",
            RunSamples.report().withTargetDistanceMeasurement(null)));
    sync(
        account,
        item(objectMapper, runId, "judgement", RunSamples.judgement(JudgementStatus.PENDING)));
    sync(
        account,
        item(objectMapper, runId, "judgement", RunSamples.judgement(JudgementStatus.PASSED), 1));
    assertEquals("PASSED", judgementStatus(runId));

    JsonNode failed =
        single(
            sync(
                account,
                item(
                    objectMapper,
                    runId,
                    "judgement",
                    RunSamples.judgement(JudgementStatus.FAILED),
                    2)));
    assertEquals("CONFLICT", failed.get("status").asText());
    assertEquals(
        "JUDGEMENT_FINALIZED",
        failed.get("error").get("error").get("details").get("reason").asText());

    Judgement promoted = RunSamples.judgement(JudgementStatus.PASSED, true);
    assertEquals(
        "APPLIED",
        single(sync(account, item(objectMapper, runId, "judgement", promoted, 2)))
            .get("status")
            .asText());
    JsonNode reset =
        single(
            sync(
                account,
                item(
                    objectMapper,
                    runId,
                    "judgement",
                    RunSamples.judgement(JudgementStatus.PASSED),
                    3)));
    assertEquals(
        "PROMOTION_FINAL", reset.get("error").get("error").get("details").get("reason").asText());
    assertEquals("PASSED", judgementStatus(runId));
  }

  @Test
  @DisplayName("유지 달리기는 승급을 반영할 수 없다")
  void maintenanceRunCannotPromote() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    sync(account, item(objectMapper, runId, "start", RunSamples.start()));

    JsonNode result =
        single(
            sync(
                account,
                item(
                    objectMapper,
                    runId,
                    "judgement",
                    RunSamples.judgement(JudgementStatus.PASSED, true))));

    assertEquals("REJECTED", result.get("status").asText());
    assertEquals(
        "PROMOTION_NOT_ALLOWED",
        result.get("error").get("error").get("details").get("reason").asText());
  }

  @Test
  @DisplayName("종료된 run의 tracking은 보충 묶음별로 한 번만 받고 묶음 밖 변경은 409다")
  void endedTrackingAcceptsEachSupplementGroupOnce() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    Tracking ended = RunSamples.tracking();
    sync(
        account,
        item(objectMapper, runId, "start", RunSamples.start()),
        item(objectMapper, runId, "tracking", ended));

    Tracking gap =
        ended.withGapSplits(
            IntStream.range(0, 5).mapToObj(i -> RunSamples.split(i, 350_000)).toList());
    assertEquals(
        "APPLIED",
        single(sync(account, item(objectMapper, runId, "tracking", gap, 1)))
            .get("status")
            .asText());
    assertEquals(List.of("GAP"), groups(runId));

    Tracking gapAgain =
        gap.withGapSplits(
            IntStream.range(0, 5).mapToObj(i -> RunSamples.split(i, 340_000)).toList());
    JsonNode second = single(sync(account, item(objectMapper, runId, "tracking", gapAgain, 2)));
    assertEquals("CONFLICT", second.get("status").asText());
    assertEquals(
        "SUPPLEMENT_ALREADY_APPLIED",
        second.get("error").get("error").get("details").get("reason").asText());

    JsonNode outside =
        single(
            sync(
                account, item(objectMapper, runId, "tracking", gap.withDistanceMeters(5050.0), 2)));
    assertEquals(
        "TRACKING_FINALIZED",
        outside.get("error").get("error").get("details").get("reason").asText());

    Tracking fatigue =
        gap.withFatigueSignals(List.of(RunSamples.fatigueSignal()))
            .withFatigueEvaluation(RunSamples.fatigueEvaluation());
    assertEquals(
        "APPLIED",
        single(sync(account, item(objectMapper, runId, "tracking", fatigue, 2)))
            .get("status")
            .asText());
    assertEquals(List.of("FATIGUE", "GAP"), groups(runId).stream().sorted().toList());

    Tracking fatigueAgain =
        fatigue.withFatigueEvaluation(RunSamples.fatigueEvaluation().withDriftDetected(true));
    JsonNode third = single(sync(account, item(objectMapper, runId, "tracking", fatigueAgain, 3)));
    assertEquals(
        "SUPPLEMENT_ALREADY_APPLIED",
        third.get("error").get("error").get("details").get("reason").asText());
    assertEquals(
        3,
        json(get(account, RUNS))
            .get("items")
            .get(0)
            .get("sectionRevisions")
            .get("tracking")
            .asLong());
  }

  @Test
  @DisplayName("종료된 run의 심박 보충은 HEART_RATE 묶음으로 남고 더하기만 하는 변경을 거듭 받는다")
  void endedTrackingAcceptsRepeatedHeartRateSupplement() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    HeartRateSample live =
        new HeartRateSample(0, STARTED_AT.plusSeconds(10), 140, true, HeartRateSource.WATCH_LIVE);
    Tracking ended = RunSamples.tracking().withHeartRateSamples(List.of(live));
    sync(
        account,
        item(objectMapper, runId, "start", RunSamples.start()),
        item(objectMapper, runId, "tracking", ended));

    HeartRateSample filled =
        new HeartRateSample(
            1, STARTED_AT.plusSeconds(300), 135, true, HeartRateSource.HEALTH_CONNECT);
    Tracking health = ended.withHeartRateSamples(List.of(live, filled));
    assertEquals(
        "APPLIED",
        single(sync(account, item(objectMapper, runId, "tracking", health, 1)))
            .get("status")
            .asText());
    assertEquals(List.of("HEART_RATE"), groups(runId));

    // 워치 재전송 값이 1초 안의 Health Connect 표본을 대체해도 다시 받는다(013 FR-020).
    HeartRateSample retry =
        new HeartRateSample(
            1, STARTED_AT.plusMillis(300_500), 138, true, HeartRateSource.WATCH_RETRY);
    Tracking watch = ended.withHeartRateSamples(List.of(live, retry));
    assertEquals(
        "APPLIED",
        single(sync(account, item(objectMapper, runId, "tracking", watch, 2)))
            .get("status")
            .asText());
    assertEquals(List.of("HEART_RATE"), groups(runId));
    assertEquals(
        3,
        json(get(account, RUNS))
            .get("items")
            .get(0)
            .get("sectionRevisions")
            .get("tracking")
            .asLong());
  }

  @Test
  @DisplayName("411: 합쳐진 보충은 모두 커밋되고 잘못된 보충은 다른 묶음도 반영하지 않는다")
  void coalescedSupplementsCommitAtomicallyAndAllowHeartRateRecalculation() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    HeartRateSample live =
        new HeartRateSample(0, STARTED_AT.plusSeconds(10), 140, true, HeartRateSource.WATCH_LIVE);
    HeartRateSample retry =
        new HeartRateSample(1, STARTED_AT.plusSeconds(60), 145, true, HeartRateSource.WATCH_RETRY);
    CadenceSample cadence = new CadenceSample(0, live.at(), 170.0, CadenceSource.WATCH);
    Tracking ended =
        RunSamples.tracking()
            .withHeartRateSamples(List.of(live))
            .withCadenceSamples(List.of(cadence));
    sync(
        account,
        item(objectMapper, runId, "start", RunSamples.start()),
        item(objectMapper, runId, "tracking", ended));
    Tracking supplement =
        ended
            .withHeartRateSamples(List.of(live, retry))
            .withCadenceSamples(
                List.of(cadence, new CadenceSample(1, retry.at(), 172.0, CadenceSource.WATCH)))
            .withFatigueSignals(List.of(RunSamples.fatigueSignal()))
            .withFatigueEvaluation(RunSamples.fatigueEvaluation());
    JsonNode invalid =
        single(
            sync(
                account,
                item(
                    objectMapper, runId, "tracking", supplement.withCadenceSamples(List.of()), 1)));
    assertEquals("CONFLICT", invalid.get("status").asText());
    assertEquals(List.of(), groups(runId));
    assertEquals(
        1L,
        jdbc.queryForObject("SELECT tracking_revision FROM runs WHERE id = ?", Long.class, runId));

    assertEquals(
        "APPLIED",
        single(sync(account, item(objectMapper, runId, "tracking", supplement, 1)))
            .get("status")
            .asText());
    assertEquals(
        List.of("CADENCE", "FATIGUE", "HEART_RATE"), groups(runId).stream().sorted().toList());
    // 심박 보충이 먼저 ACK된 뒤 피로 재계산이 별도 요청으로 와도 받는다.
    Tracking recalculated =
        supplement.withFatigueEvaluation(
            supplement
                .fatigueEvaluation()
                .withHrLimitBpm(180)
                .withHrLimitSource(HrLimitSource.BIRTH_YEAR)
                .withDecouplingPct(8.0)
                .withDriftDetected(true)
                .withOverloadTotalMs(0L));
    assertEquals(
        "APPLIED",
        single(sync(account, item(objectMapper, runId, "tracking", recalculated, 2)))
            .get("status")
            .asText());
    JsonNode stored = json(get(account, RUNS)).get("items").get(0);
    assertEquals(3, stored.get("sectionRevisions").get("tracking").asInt());
    assertEquals(2, stored.get("tracking").get("heartRateSamples").size());
    assertEquals(2, stored.get("tracking").get("cadenceSamples").size());
    assertEquals(
        8.0, stored.get("tracking").get("fatigueEvaluation").get("decouplingPct").asDouble());
    List<String> storedGroups = groups(runId);
    Tracking invalidRecalculation =
        recalculated
            .withHeartRateSamples(
                List.of(
                    live,
                    retry,
                    new HeartRateSample(
                        2, STARTED_AT.plusSeconds(120), 148, true, HeartRateSource.WATCH_RETRY)))
            .withFatigueEvaluation(
                recalculated
                    .fatigueEvaluation()
                    .withEvaluatedAt(
                        recalculated.fatigueEvaluation().evaluatedAt().plusSeconds(1)));
    JsonNode rejected =
        single(sync(account, item(objectMapper, runId, "tracking", invalidRecalculation, 3)));
    assertEquals("CONFLICT", rejected.get("status").asText());
    assertEquals(
        "SUPPLEMENT_ALREADY_APPLIED",
        rejected.get("error").get("error").get("details").get("reason").asText());
    assertEquals(storedGroups, groups(runId));
    assertEquals(stored, json(get(account, RUNS)).get("items").get(0));
  }

  @Test
  @DisplayName("다른 계정의 run은 보충할 수 없고 같은 id로 시작할 수도 없다")
  void foreignRunCannotBeTouched() throws Exception {
    TestAccount owner = createAccount();
    TestAccount intruder = createAccount();
    UUID runId = UUID.randomUUID();
    sync(owner, item(objectMapper, runId, "start", RunSamples.start()));

    List<JsonNode> results =
        sync(
            intruder,
            item(objectMapper, runId, "tracking", RunSamples.tracking()),
            item(objectMapper, runId, "start", RunSamples.start()),
            item(objectMapper, UUID.randomUUID(), "report", RunSamples.report()));

    assertEquals(
        List.of("REJECTED", "REJECTED", "REJECTED"),
        results.stream().map(it -> it.get("status").asText()).toList());
    assertTrue(
        results.stream()
            .allMatch(it -> it.get("error").get("error").get("code").asText().equals("NOT_FOUND")));
    assertEquals(0, count(intruder));
    assertNull(
        jdbc.queryForObject("SELECT tracking::text FROM runs WHERE id = ?", String.class, runId));
  }

  @Test
  @DisplayName("항목별 트랜잭션이라 일부가 실패해도 나머지는 반영된다")
  void itemsCommitIndependently() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();

    List<JsonNode> results =
        sync(
            account,
            item(objectMapper, runId, "start", RunSamples.start()),
            item(objectMapper, runId, "report", RunSamples.report(), 5),
            item(objectMapper, runId, "tracking", RunSamples.tracking()));

    assertEquals(
        List.of("APPLIED", "CONFLICT", "APPLIED"),
        results.stream().map(it -> it.get("status").asText()).toList());
    assertEquals(2, results.get(2).get("revision").asLong());
  }

  @Test
  @DisplayName("항목 커밋 뒤 RunAreaApplied를 한 번씩 내고 DUPLICATE·충돌은 내지 않는다")
  void publishesRunAreaAppliedAfterCommitOnly() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    ObjectNode startItem = item(objectMapper, runId, "start", RunSamples.start());
    sync(account, startItem, item(objectMapper, runId, "tracking", RunSamples.tracking()));

    assertEquals(
        List.of(Map.entry(RunSection.START, 1L), Map.entry(RunSection.TRACKING, 2L)),
        events.all.stream().map(it -> Map.entry(it.getSection(), it.getRevision())).toList());
    assertTrue(
        events.all.stream()
            .allMatch(
                it -> it.getUserId().equals(account.userId()) && it.getRunId().equals(runId)));

    events.clear();
    sync(account, startItem, item(objectMapper, runId, "tracking", RunSamples.tracking(), 0));
    assertTrue(events.all.isEmpty());
  }

  @Test
  @DisplayName("시작 체크인은 check_ins에, 보고 칼로리와 목표 거리 실측은 하위 표에 남긴다")
  void storesCheckInAndReportRows() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    sync(
        account,
        item(objectMapper, runId, "start", RunSamples.start()),
        item(objectMapper, runId, "report", RunSamples.report()));

    Map<String, Object> checkIn =
        jdbc.queryForMap(
            "SELECT pain, pain_areas::text AS areas, fatigue FROM check_ins WHERE run_id = ?",
            runId);
    assertEquals("{KNEE}", checkIn.get("areas"));
    assertEquals(2, checkIn.get("fatigue"));
    assertEquals(
        330.0,
        jdbc.queryForObject(
            "SELECT calories_kcal FROM run_calorie_estimates WHERE run_id = ?",
            Double.class,
            runId));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT count(*) FROM run_target_distance_measurements WHERE run_id = ?",
            Integer.class,
            runId));
  }

  @Test
  @DisplayName("보고의 확정 값은 null로 되돌리거나 바꿀 수 없고 비어 있던 값만 채운다")
  void reportOnlyFillsEmptyValues() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    sync(
        account,
        item(objectMapper, runId, "start", RunSamples.start()),
        item(objectMapper, runId, "report", RunSamples.report().withGapSource(null)));

    JsonNode filled =
        single(
            sync(
                account,
                item(
                    objectMapper,
                    runId,
                    "report",
                    RunSamples.report().withGapSource(GapSource.DEM),
                    1)));
    assertEquals("APPLIED", filled.get("status").asText());
    JsonNode reset =
        single(
            sync(
                account,
                item(
                    objectMapper,
                    runId,
                    "report",
                    RunSamples.report().withPassed(null).withGapSource(GapSource.DEM),
                    2)));
    assertEquals("CONFLICT", reset.get("status").asText());
    assertEquals(
        "REPORT_FINALIZED", reset.get("error").get("error").get("details").get("reason").asText());
  }

  @Test
  @DisplayName("고정 시간 안 거리는 report와 함께 하위 표에 한 행으로 남고 확정 뒤 바꾸면 409다")
  void storesFixedTimeDistanceRowAndKeepsItFinal() throws Exception {
    TestAccount account = createAccount();
    UUID runId = UUID.randomUUID();
    RunStart start =
        RunSamples.journeyStart(
            RunKind.MAINTENANCE,
            JourneyKind.EXTEND,
            Axis.DURATION,
            UUID.randomUUID(),
            UUID.randomUUID());
    Report report =
        RunSamples.report()
            .withTargetDistanceMeasurement(null)
            .withFixedTimeDistanceMeasurement(RunSamples.fixedTimeDistance());
    List<JsonNode> applied =
        sync(
            account,
            item(objectMapper, runId, "start", start),
            item(objectMapper, runId, "report", report));
    assertTrue(applied.stream().allMatch(it -> it.get("status").asText().equals("APPLIED")));

    Map<String, Object> row =
        jdbc.queryForMap(
            "SELECT fixed_duration_ms, distance_meters, rule_version"
                + " FROM run_fixed_time_distance_measurements WHERE run_id = ?",
            runId);
    assertEquals(RunSamples.FIXED_DURATION_MS, row.get("fixed_duration_ms"));
    assertEquals(5050.0, row.get("distance_meters"));
    assertEquals("009-1", row.get("rule_version"));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM run_target_distance_measurements WHERE run_id = ?",
            Integer.class,
            runId));

    JsonNode changed =
        single(
            sync(
                account,
                item(
                    objectMapper,
                    runId,
                    "report",
                    report.withFixedTimeDistanceMeasurement(
                        RunSamples.fixedTimeDistance().withDistanceMeters(4000.0)),
                    1)));
    assertEquals("CONFLICT", changed.get("status").asText());
    assertEquals(
        "REPORT_FINALIZED",
        changed.get("error").get("error").get("details").get("reason").asText());
    assertEquals(
        5050.0,
        jdbc.queryForObject(
            "SELECT distance_meters FROM run_fixed_time_distance_measurements WHERE run_id = ?",
            Double.class,
            runId));
  }

  @Test
  @DisplayName("새 run start의 축 RECORD는 422이고 저장된 이전 RECORD run은 그대로 받는다")
  void newRecordStartIsRejectedButStoredRecordRunIsKept() throws Exception {
    TestAccount account = createAccount();
    RunStart record = RunSamples.legacyRecordStart(RunKind.CHALLENGE);

    JsonNode rejected =
        single(sync(account, item(objectMapper, UUID.randomUUID(), "start", record)));
    assertEquals("REJECTED", rejected.get("status").asText());
    assertEquals("INVALID_TRANSITION", rejected.get("error").get("error").get("code").asText());
    assertEquals(
        "LEGACY_VALUE", rejected.get("error").get("error").get("details").get("reason").asText());
    assertEquals(0, count(account));

    // 1.6.0 전에 저장된 RECORD run: 같은 시작 조건 재전송과 나머지 영역은 그대로 받는다.
    UUID legacy = UUID.randomUUID();
    sync(account, item(objectMapper, legacy, "start", RunSamples.start(RunKind.CHALLENGE)));
    RunSamples.storeLegacyStart(jdbc, objectMapper, legacy, record);

    JsonNode again = single(sync(account, item(objectMapper, legacy, "start", record)));
    assertEquals("APPLIED", again.get("status").asText());
    assertEquals(1, again.get("revision").asLong());
    List<JsonNode> rest =
        sync(
            account,
            item(objectMapper, legacy, "tracking", RunSamples.tracking()),
            // 기록 도전 실측(1,790,000ms)이 목표 기록(1,750,000ms)보다 길어 통과가 아니다.
            item(objectMapper, legacy, "report", RunSamples.report().withPassed(false)));
    assertEquals(
        List.of("APPLIED", "APPLIED"),
        rest.stream().map(it -> it.get("status").asText()).toList(),
        rest.toString());
  }

  @Test
  @DisplayName("여정 사다리의 새 run은 그 여정의 journeyId·journeyKind를 써야 하고 어긋나면 422다")
  void stageRunMustUseLadderJourney() throws Exception {
    TestAccount account = createAccount();
    UUID journeyId = UUID.randomUUID();
    UUID ladderId = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO journeys (id, user_id, kind, axis, fixed_goal, final_goal, ladder_id, stage_count,
            start_basis, start_basis_id, started_at, ended_at, end_reason, revision, updated_at)
        VALUES (?, ?, 'REDUCE', 'DISTANCE', CAST(? AS jsonb), CAST(? AS jsonb), ?, 10, 'MEASUREMENT',
            NULL, now(), NULL, NULL, 0, now())
        """,
        journeyId,
        account.userId(),
        "{\"axis\":\"DISTANCE\",\"distanceMeters\":5000}",
        "{\"axis\":\"DISTANCE\",\"distanceMeters\":5000,\"targetTimeMs\":1500000}",
        ladderId);
    RunStart reduce =
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.REDUCE, Axis.DISTANCE, journeyId, ladderId);

    JsonNode applied =
        single(sync(account, item(objectMapper, UUID.randomUUID(), "start", reduce)));
    assertEquals("APPLIED", applied.get("status").asText(), applied.toString());

    for (RunStart wrong :
        List.of(
            reduce.withJourneyId(null).withJourneyKind(null),
            reduce.withJourneyKind(JourneyKind.HOLD))) {
      JsonNode rejected =
          single(sync(account, item(objectMapper, UUID.randomUUID(), "start", wrong)));
      assertEquals("REJECTED", rejected.get("status").asText());
      assertEquals(
          "JOURNEY_MISMATCH",
          rejected.get("error").get("error").get("details").get("reason").asText());
    }
    assertEquals(1, count(account));
  }

  private List<JsonNode> sync(TestAccount account, ObjectNode... items) throws Exception {
    MvcResult result = post(account, SYNC, batch(objectMapper, items), true);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    List<JsonNode> results = new ArrayList<>();
    json(result).get("results").forEach(results::add);
    return results;
  }

  private static JsonNode single(List<JsonNode> results) {
    assertEquals(1, results.size());
    return results.get(0);
  }

  private int count(TestAccount account) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT count(*) FROM runs WHERE user_id = ?", Integer.class, account.userId()));
  }

  private String judgementStatus(UUID runId) {
    return Objects.requireNonNull(
        jdbc.queryForObject("SELECT judgement_status FROM runs WHERE id = ?", String.class, runId));
  }

  private List<String> groups(UUID runId) {
    return jdbc.queryForList(
        "SELECT unnest(supplemented_groups) FROM runs WHERE id = ?", String.class, runId);
  }

  private JsonNode json(MvcResult result) throws Exception {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  static class RecordedRunEvents {
    final List<RunAreaApplied> all = new CopyOnWriteArrayList<>();

    void clear() {
      all.clear();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(RunAreaApplied event) {
      all.add(event);
    }
  }

  @TestConfiguration
  static class EventConfig {
    @Bean
    RecordedRunEvents recordedRunEvents() {
      return new RecordedRunEvents();
    }
  }
}
