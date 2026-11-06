package com.learnrun.stage;

import static com.learnrun.stage.FoundationSamples.applied;
import static com.learnrun.stage.FoundationSamples.firstStage;
import static com.learnrun.stage.FoundationSamples.measurement;
import static com.learnrun.stage.FoundationSamples.mutation;
import static com.learnrun.stage.FoundationSamples.reserved;
import static com.learnrun.stage.FoundationSamples.weeklyFrequencyChange;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.sync.ChangeEntityType;
import com.learnrun.shared.sync.ChangeEntry;
import com.learnrun.shared.sync.ChangeLogService;
import com.learnrun.support.PostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.LongStream;
import lombok.SneakyThrows;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;

/** T079: 기반 상태 동기화의 전이·이력·changeSeq·멱등을 실제 PostgreSQL에서 확인한다. */
class FoundationSyncIntegrationTest extends PostgresIntegrationTest {
  private static final String SYNC = "/api/v1/me/foundation:sync";
  private static final String FOUNDATION = "/api/v1/me/foundation";

  @Autowired private ChangeLogService changeLog;

  @Autowired private TransactionTemplate transactions;

  @Test
  @DisplayName("목표 변경 예약은 PENDING에서 APPLIED로 가고 profile에 반영된다")
  void appliesGoalChangeToProfile() {
    TestAccount account = createAccount();
    GoalChange change = weeklyFrequencyChange();
    sync(account, mutation(0).withGoalChanges(List.of(change)));

    Instant appliedAt = Instant.parse("2026-10-18T15:00:00Z"); // 서울 10-19(월) 00:00
    JsonNode state =
        sync(
            account,
            mutation(1)
                .withGoalChanges(
                    List.of(change.withStatus(GoalChangeStatus.APPLIED).withAppliedAt(appliedAt))));

    assertEquals("APPLIED", state.get("goalChanges").get(0).get("status").asText());
    assertEquals(
        4,
        jdbc.queryForObject(
            "SELECT weekly_frequency FROM user_profiles WHERE user_id = ?",
            Integer.class,
            account.userId()));
  }

  @Test
  @DisplayName("목표 변경 예약은 PENDING에서 CANCELLED로 가고 그 뒤에는 바꿀 수 없다")
  void cancelledChangeIsFinal() {
    TestAccount account = createAccount();
    GoalChange change = weeklyFrequencyChange();
    sync(account, mutation(0).withGoalChanges(List.of(change)));
    GoalChange cancelled =
        change
            .withStatus(GoalChangeStatus.CANCELLED)
            .withCancelledAt(Instant.parse("2026-10-15T00:00:00Z"));
    sync(account, mutation(1).withGoalChanges(List.of(cancelled)));

    GoalChange reapplied =
        cancelled
            .withStatus(GoalChangeStatus.APPLIED)
            .withCancelledAt(null)
            .withAppliedAt(Instant.parse("2026-10-19T00:00:00Z"));
    MvcResult result = post(account, SYNC, mutation(2).withGoalChanges(List.of(reapplied)));

    assertEquals(422, result.getResponse().getStatus());
    assertEquals(
        "GOAL_CHANGE_FINAL", json(result).get("error").get("details").get("reason").asText());
    assertEquals(
        3,
        jdbc.queryForObject(
            "SELECT weekly_frequency FROM user_profiles WHERE user_id = ?",
            Integer.class,
            account.userId()));
  }

  @Test
  @DisplayName("같은 항목 재변경은 이전 예약 취소와 새 예약을 함께 보내야 한다")
  void rechangeNeedsCancel() {
    TestAccount account = createAccount();
    GoalChange first = weeklyFrequencyChange(4);
    sync(account, mutation(0).withGoalChanges(List.of(first)));

    GoalChange second =
        weeklyFrequencyChange(5).withChangedAt(Instant.parse("2026-10-14T05:00:00Z"));
    MvcResult rejected = post(account, SYNC, mutation(1).withGoalChanges(List.of(second)));
    assertEquals(
        "DUPLICATE_PENDING", json(rejected).get("error").get("details").get("reason").asText());

    GoalChange cancelled =
        first
            .withStatus(GoalChangeStatus.CANCELLED)
            .withCancelledAt(Instant.parse("2026-10-14T04:00:00Z"));
    JsonNode state = sync(account, mutation(1).withGoalChanges(List.of(cancelled, second)));
    List<String> statuses = new ArrayList<>();
    state.get("goalChanges").forEach(it -> statuses.add(it.get("status").asText()));
    assertEquals(List.of("CANCELLED", "PENDING"), statuses);
  }

  @Test
  @DisplayName("첫 사다리 선택은 예약 APPLIED와 첫 stage를 한 번에 반영한다")
  void initialLadderAppliesWithStage() {
    TestAccount account = createAccount();
    MeasurementResult m = measurement(insertRun(account.userId()));
    LadderReservation reservation =
        StageRegressionFixtures.awaiting(m.id(), LadderBoundary.INITIAL_SELECTION);
    sync(
        account,
        mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(reservation)));

    UUID ladderId = com.learnrun.stage.rule.StageIds.ladder(account.userId(), reservation.id());
    var ladder =
        StageRegressionFixtures.seedLadder(
            jdbc,
            objectMapper,
            account.userId(),
            m,
            reservation,
            ladderId,
            1,
            FoundationSamples.SELECTED_AT);
    MvcResult withoutStage =
        post(
            account,
            SYNC,
            mutation(1).withLadderReservations(List.of(applied(reservation, ladderId))));
    assertEquals(422, withoutStage.getResponse().getStatus());
    assertEquals(
        "INITIAL_STAGE_MISMATCH",
        json(withoutStage).get("error").get("details").get("reason").asText());
    assertEquals(0, count("stage_states", account));

    JsonNode state =
        sync(
            account,
            mutation(1)
                .withStage(StageRegressionFixtures.state(ladder, m.id()))
                .withLadderReservations(List.of(applied(reservation, ladderId))));
    assertEquals("APPLIED", state.get("ladderReservations").get(0).get("status").asText());
    assertEquals(ladderId.toString(), state.get("stage").get("ladderId").asText());
    assertEquals(1, state.get("stage").get("currentStageNumber").asInt());
  }

  @Test
  @DisplayName("도달 시각은 밀리초로 비교해 마이크로초가 섞인 값도 같은 stage로 본다")
  void stageReachedAtComparesInMillis() {
    TestAccount account = createAccount();
    MeasurementResult m = measurement(insertRun(account.userId()));
    LadderReservation reservation =
        StageRegressionFixtures.awaiting(m.id(), LadderBoundary.INITIAL_SELECTION);
    sync(
        account,
        mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(reservation)));
    UUID ladderId = com.learnrun.stage.rule.StageIds.ladder(account.userId(), reservation.id());
    var ladder =
        StageRegressionFixtures.seedLadder(
            jdbc,
            objectMapper,
            account.userId(),
            m,
            reservation,
            ladderId,
            1,
            FoundationSamples.SELECTED_AT);
    StageState stage = StageRegressionFixtures.state(ladder, m.id());

    // Android 14+ Instant.now()처럼 밀리초 아래 자리가 붙어 와도 밀리초로 잘라 저장한다.
    sync(
        account,
        mutation(1)
            .withStage(stage.withReachedAt(stage.reachedAt().plusNanos(480_123)))
            .withLadderReservations(List.of(applied(reservation, ladderId))));
    assertEquals(
        stage.reachedAt(),
        jdbc.queryForObject(
                "SELECT reached_at FROM stage_states WHERE user_id = ?",
                java.time.OffsetDateTime.class,
                account.userId())
            .toInstant());

    // 수정 전에 마이크로초로 저장된 행도 앱이 Room(epoch millis)에서 다시 보낸 값과 같게 본다.
    jdbc.update(
        "UPDATE stage_states SET reached_at = reached_at + interval '480 microseconds'"
            + " WHERE user_id = ?",
        account.userId());
    MvcResult resent = post(account, SYNC, mutation(2).withStage(stage));
    assertEquals(200, resent.getResponse().getStatus(), json(resent).path("error").toString());
  }

  @Test
  @DisplayName("마이크로초로 저장된 측정·사다리 예약·사다리·stage 행에 밀리초 값을 다시 보내도 같은 값으로 본다")
  void legacyMicrosecondRowsCompareInMillis() {
    TestAccount account = createAccount();
    MeasurementResult m = measurement(insertRun(account.userId()));
    LadderReservation reservation =
        StageRegressionFixtures.awaiting(m.id(), LadderBoundary.INITIAL_SELECTION);
    sync(
        account,
        mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(reservation)));
    UUID ladderId = com.learnrun.stage.rule.StageIds.ladder(account.userId(), reservation.id());
    var ladder =
        StageRegressionFixtures.seedLadder(
            jdbc,
            objectMapper,
            account.userId(),
            m,
            reservation,
            ladderId,
            1,
            FoundationSamples.SELECTED_AT);
    StageState stage = StageRegressionFixtures.state(ladder, m.id());
    LadderReservation applied = applied(reservation, ladderId);
    sync(account, mutation(1).withStage(stage).withLadderReservations(List.of(applied)));

    // 수정 전 서버가 앱이 보낸 마이크로초 값을 그대로 저장한 상태를 만든다.
    shiftMicros("measurement_results", account, "measured_at");
    shiftMicros("ladder_reservations", account, "selected_at", "applied_at");
    shiftMicros("stage_ladders", account, "created_at", "applied_at");
    shiftMicros("stage_states", account, "reached_at");

    // 앱은 Room(epoch millis)에서 읽은 같은 항목을 다시 보낸다.
    MvcResult resent =
        post(
            account,
            SYNC,
            mutation(2)
                .withStage(stage)
                .withMeasurements(List.of(m))
                .withLadderReservations(List.of(applied)));
    assertEquals(200, resent.getResponse().getStatus(), json(resent).path("error").toString());
  }

  @Test
  @DisplayName("run 판정 jsonb에 마이크로초 finalizedAt이 저장돼 있어도 밀리초 도달 시각으로 승급할 수 있다")
  void promotionMatchesMicrosecondFinalizedAtInJsonb() {
    TestAccount account = createAccount();
    MeasurementResult m = measurement(insertRun(account.userId()));
    var reservation = StageRegressionFixtures.awaiting(m.id(), LadderBoundary.INITIAL_SELECTION);
    UUID ladderId = com.learnrun.stage.rule.StageIds.ladder(account.userId(), reservation.id());
    var ladder =
        StageRegressionFixtures.seedLadder(
            jdbc,
            objectMapper,
            account.userId(),
            m,
            reservation,
            ladderId,
            1,
            FoundationSamples.SELECTED_AT);
    StageState stage = StageRegressionFixtures.state(ladder, m.id());
    sync(
        account,
        mutation(0)
            .withStage(stage)
            .withMeasurements(List.of(m))
            .withLadderReservations(List.of(applied(reservation, ladderId))));
    Instant reachedAt = Instant.parse("2026-10-20T00:00:00.255Z");
    StageState promoted =
        stage
            .withCurrentStageNumber(2)
            .withReachedAt(reachedAt)
            .withMaintenanceGoal(
                com.learnrun.stage.rule.StageRules.step(ladder, 2).maintenanceGoal())
            .withChallengeGoal(com.learnrun.stage.rule.StageRules.step(ladder, 2).challengeGoal())
            .withTargetPace(com.learnrun.stage.rule.StageRules.step(ladder, 2).paceRange());
    UUID run = seedPassedChallenge(account, ladder, ladderId, reachedAt);
    jdbc.update(
        "UPDATE runs SET judgement = jsonb_set(judgement, '{finalizedAt}',"
            + " '\"2026-10-20T00:00:00.255480Z\"') WHERE id = ?",
        run);

    MvcResult result = post(account, SYNC, mutation(1).withStage(promoted));
    assertEquals(200, result.getResponse().getStatus(), json(result).path("error").toString());
    assertEquals(2, json(result).get("stage").get("currentStageNumber").asInt());
  }

  @Test
  @DisplayName("stage만 따로 만들거나 판정 없이 승급할 수 없다")
  void stageNeedsLadderAndJudgedPromotion() {
    TestAccount account = createAccount();
    MeasurementResult m = measurement(insertRun(account.userId()));
    UUID ladderId = UUID.randomUUID();
    MvcResult alone =
        post(
            account,
            SYNC,
            mutation(0).withStage(firstStage(ladderId, m.id())).withMeasurements(List.of(m)));
    assertEquals("STAGE_CREATE", json(alone).get("error").get("details").get("reason").asText());

    var reservation = StageRegressionFixtures.awaiting(m.id(), LadderBoundary.INITIAL_SELECTION);
    ladderId = com.learnrun.stage.rule.StageIds.ladder(account.userId(), reservation.id());
    var ladder =
        StageRegressionFixtures.seedLadder(
            jdbc,
            objectMapper,
            account.userId(),
            m,
            reservation,
            ladderId,
            1,
            FoundationSamples.SELECTED_AT);
    StageState stage = StageRegressionFixtures.state(ladder, m.id());
    sync(
        account,
        mutation(0)
            .withStage(stage)
            .withMeasurements(List.of(m))
            .withLadderReservations(List.of(applied(reservation, ladderId))));
    StageState promoted =
        stage
            .withCurrentStageNumber(2)
            .withReachedAt(Instant.parse("2026-10-20T00:00:00Z"))
            .withMaintenanceGoal(
                com.learnrun.stage.rule.StageRules.step(ladder, 2).maintenanceGoal())
            .withChallengeGoal(com.learnrun.stage.rule.StageRules.step(ladder, 2).challengeGoal())
            .withTargetPace(com.learnrun.stage.rule.StageRules.step(ladder, 2).paceRange());
    MvcResult arbitrary = post(account, SYNC, mutation(1).withStage(promoted));
    assertEquals(
        "PROMOTION_NOT_JUDGED", json(arbitrary).get("error").get("details").get("reason").asText());

    seedPassedChallenge(account, ladder, ladderId, promoted.reachedAt());
    assertEquals(
        2,
        sync(account, mutation(1).withStage(promoted))
            .get("stage")
            .get("currentStageNumber")
            .asInt());
  }

  @Test
  @DisplayName("1.6.0 전 재측정 예약 값은 새로 쓰면 422이고 저장된 RESERVED는 그대로 읽혀 CANCELLED로만 닫힌다")
  void legacyReassessmentValues() {
    TestAccount account = createAccount();
    MeasurementResult first = measurement(insertRun(account.userId()));
    var initial = StageRegressionFixtures.awaiting(first.id(), LadderBoundary.INITIAL_SELECTION);
    UUID ladderId = com.learnrun.stage.rule.StageIds.ladder(account.userId(), initial.id());
    var ladder =
        StageRegressionFixtures.seedLadder(
            jdbc,
            objectMapper,
            account.userId(),
            first,
            initial,
            ladderId,
            1,
            FoundationSamples.SELECTED_AT);
    sync(
        account,
        mutation(0)
            .withStage(StageRegressionFixtures.state(ladder, first.id()))
            .withMeasurements(List.of(first))
            .withLadderReservations(List.of(applied(initial, ladderId))));

    UUID reRunId =
        insertRun(
            account.userId(),
            "ASSESSMENT",
            Instant.parse("2026-10-13T00:00:00Z"),
            "PENDING",
            null,
            null);
    MeasurementResult re = measurement(reRunId, MeasurementType.REASSESSMENT, null);
    LadderReservation waiting =
        StageRegressionFixtures.awaiting(re.id(), LadderBoundary.NEXT_STAGE_RUN);
    MvcResult rejected =
        post(
            account,
            SYNC,
            mutation(1).withMeasurements(List.of(re)).withLadderReservations(List.of(waiting)));
    assertEquals(422, rejected.getResponse().getStatus());
    assertEquals("INVALID_TRANSITION", json(rejected).get("error").get("code").asText());
    assertEquals(
        "RESERVATION_TRANSITION_INVALID",
        json(rejected).get("error").get("details").get("reason").asText());

    // 1.5.0 때 저장된 RESERVED 행. 서버는 그대로 읽어 돌려준다.
    sync(account, mutation(1).withMeasurements(List.of(re)));
    LadderReservation reservedRow = reserved(waiting);
    new FoundationRepository(jdbc, objectMapper)
        .upsertReservation(account.userId(), reservedRow, 2, FoundationSamples.SELECTED_AT);
    JsonNode stored = reservationById(json(get(account, FOUNDATION)), reservedRow.id());
    assertEquals("RESERVED", stored.get("status").asText());
    assertEquals("NEXT_STAGE_RUN", stored.get("boundary").asText());
    assertTrue(stored.get("appliedJourneyId").isNull());
    assertTrue(stored.get("journeyKind").isNull());

    JsonNode state =
        sync(
            account,
            mutation(2)
                .withLadderReservations(
                    List.of(reservedRow.withStatus(LadderReservationStatus.CANCELLED))));
    assertEquals("CANCELLED", reservationById(state, reservedRow.id()).get("status").asText());
  }

  @Test
  @DisplayName("여정 전환 이력은 append-only이고 1.6.0 전 이력은 여정 필드 없이 읽힌다")
  void historyIsAppendOnly() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    UUID previousLadder = UUID.randomUUID();
    UUID newLadder = UUID.randomUUID();
    LadderHistory history =
        new LadderHistory(
            UUID.randomUUID(),
            previousLadder,
            newLadder,
            LadderReplacementReason.REASSESSMENT,
            runId,
            null,
            FoundationSamples.SELECTED_AT,
            FoundationSamples.SELECTED_AT,
            FoundationSamples.MONDAY,
            1,
            2,
            Axis.RECORD,
            FoundationSamples.RECORD_GOAL);
    new FoundationRepository(jdbc, objectMapper)
        .insertHistory(account.userId(), history, 0, FoundationSamples.SELECTED_AT);

    JsonNode stored = json(get(account, FOUNDATION)).get("ladderHistory").get(0);
    assertEquals("RECORD", stored.get("newAxis").asText());
    assertEquals(2, stored.get("newStartStageNumber").asInt());
    assertTrue(stored.get("newJourneyId").isNull());
    assertTrue(stored.get("referenceMeasurementId").isNull());

    MvcResult edited =
        post(
            account,
            SYNC,
            mutation(0)
                .withLadderHistory(
                    List.of(history.withPreviousLastStageNumber(2).withNewStartStageNumber(3))));
    assertEquals(
        "HISTORY_APPEND_ONLY", json(edited).get("error").get("details").get("reason").asText());
    assertThrows(
        DataAccessException.class,
        () ->
            jdbc.update(
                "UPDATE ladder_replacement_history SET new_start_stage_number = 9 WHERE id = ?",
                history.id()));
  }

  @Test
  @DisplayName("여정 전이 위반은 422이고 아무것도 저장하지 않는다")
  void rejectsJourneyTransitions() {
    TestAccount account = createAccount();
    Journey journey = FoundationSamples.journey(UUID.randomUUID());
    sync(account, mutation(0).withJourneys(List.of(journey)));

    Journey ended =
        journey
            .withEndedAt(FoundationSamples.SELECTED_AT.plusSeconds(60))
            .withEndReason(JourneyEndReason.NEXT_JOURNEY);
    MvcResult withoutSwitch = post(account, SYNC, mutation(1).withJourneys(List.of(ended)));
    assertEquals(422, withoutSwitch.getResponse().getStatus());
    assertEquals(
        "JOURNEY_SWITCH", json(withoutSwitch).get("error").get("details").get("reason").asText());

    MvcResult edited =
        post(account, SYNC, mutation(1).withJourneys(List.of(journey.withStageCount(20))));
    assertEquals(
        "JOURNEY_IMMUTABLE", json(edited).get("error").get("details").get("reason").asText());

    UUID previousLadder = UUID.randomUUID();
    LadderHistory nextJourney =
        new LadderHistory(
            UUID.randomUUID(),
            previousLadder,
            journey.ladderId(),
            LadderReplacementReason.NEXT_JOURNEY,
            null,
            null,
            FoundationSamples.SELECTED_AT,
            FoundationSamples.SELECTED_AT,
            FoundationSamples.MONDAY,
            10,
            1,
            Axis.DISTANCE,
            FoundationSamples.FIRST_GOAL,
            null,
            UUID.randomUUID(),
            journey.id(),
            journey.kind(),
            null);
    MvcResult noRun = post(account, SYNC, mutation(1).withLadderHistory(List.of(nextJourney)));
    assertEquals(
        "HISTORY_REFERENCE", json(noRun).get("error").get("details").get("reason").asText());

    assertEquals(1, count("journeys", account));
    assertEquals(0, count("ladder_replacement_history", account));
    assertTrue(json(get(account, FOUNDATION)).get("journeys").get(0).get("endedAt").isNull());
  }

  @Test
  @DisplayName("여정과 stage·예약의 여정 열을 저장하고 진행 중 여정은 하나만 둔다")
  void savesJourneys() {
    TestAccount account = createAccount();
    MeasurementResult m =
        measurement(insertRun(account.userId())).withStageRuleVersion("stage-2.0.0");
    LadderReservation reservation =
        StageRegressionFixtures.awaiting(m.id(), LadderBoundary.INITIAL_SELECTION)
            .withJourneyKind(JourneyKind.REDUCE);
    sync(
        account,
        mutation(0).withMeasurements(List.of(m)).withLadderReservations(List.of(reservation)));
    UUID ladderId = com.learnrun.stage.rule.StageIds.ladder(account.userId(), reservation.id());
    var ladder =
        StageRegressionFixtures.seedLadder(
            jdbc,
            objectMapper,
            account.userId(),
            m,
            reservation,
            ladderId,
            1,
            FoundationSamples.SELECTED_AT);
    Journey journey =
        FoundationSamples.journey(ladderId).withKind(JourneyKind.REDUCE).withStartBasisId(m.id());
    StageState stage =
        StageRegressionFixtures.state(ladder, m.id())
            .withJourneyId(journey.id())
            .withJourneyKind(journey.kind());
    LadderReservation applied = applied(reservation, ladderId).withAppliedJourneyId(journey.id());

    JsonNode state =
        sync(
            account,
            mutation(1)
                .withStage(stage)
                .withLadderReservations(List.of(applied))
                .withJourneys(List.of(journey)));

    assertEquals(journey.id().toString(), state.get("stage").get("journeyId").asText());
    assertEquals("REDUCE", state.get("stage").get("journeyKind").asText());
    assertEquals(
        journey.id().toString(),
        state.get("ladderReservations").get(0).get("appliedJourneyId").asText());
    assertEquals("REDUCE", state.get("ladderReservations").get(0).get("journeyKind").asText());
    assertEquals(1, state.get("journeys").size());
    assertEquals(1, count("journeys", account));
    assertEquals(
        "stage-2.0.0",
        jdbc.queryForObject(
            "SELECT stage_rule_version FROM measurement_results WHERE id = ?",
            String.class,
            m.id()));

    MvcResult second =
        post(
            account,
            SYNC,
            mutation(2).withJourneys(List.of(FoundationSamples.journey(UUID.randomUUID()))));
    assertEquals(422, second.getResponse().getStatus());
    assertEquals(
        "JOURNEY_ACTIVE_ONE", json(second).get("error").get("details").get("reason").asText());
  }

  @Test
  @DisplayName("changeSeq는 계정마다 1부터 빈틈없이 늘고 동시에 써도 누락되지 않는다")
  void changeSeqIsGapless() throws Exception {
    TestAccount a = createAccount();
    TestAccount b = createAccount();
    sync(a, mutation(0).withGoalChanges(List.of(weeklyFrequencyChange())));
    sync(b, mutation(0).withGoalChanges(List.of(weeklyFrequencyChange())));

    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Callable<Long>> tasks = new ArrayList<>();
      for (int i = 1; i <= 20; i++) {
        tasks.add(
            () ->
                transactions.execute(
                    s ->
                        changeLog.append(
                            a.userId(),
                            ChangeEntityType.RUN,
                            UUID.randomUUID(),
                            1,
                            Instant.now())));
      }
      for (Future<Long> future : pool.invokeAll(tasks)) {
        future.get();
      }
    } finally {
      pool.shutdown();
    }

    assertEquals(LongStream.rangeClosed(1, 21).boxed().toList(), seqs(a));
    assertEquals(List.of(1L), seqs(b));
    // cursor 이후 조회는 순서대로 빠짐없이 이어진다.
    List<ChangeEntry> firstPage =
        Objects.requireNonNull(transactions.execute(s -> changeLog.after(a.userId(), 0, 10)));
    long lastSeq = firstPage.get(firstPage.size() - 1).changeSeq();
    List<ChangeEntry> secondPage =
        Objects.requireNonNull(
            transactions.execute(s -> changeLog.after(a.userId(), lastSeq, 100)));
    List<Long> all = new ArrayList<>();
    firstPage.forEach(it -> all.add(it.changeSeq()));
    secondPage.forEach(it -> all.add(it.changeSeq()));
    assertEquals(LongStream.rangeClosed(1, 21).boxed().toList(), all);
  }

  @Test
  @DisplayName("같은 mutationId 재전송은 원래 응답을 돌려주고 다시 반영하지 않는다")
  void resendReturnsStoredResponse() {
    TestAccount account = createAccount();
    FoundationMutation body = mutation(0).withGoalChanges(List.of(weeklyFrequencyChange()));

    MvcResult first = post(account, SYNC, body);
    MvcResult again = post(account, SYNC, body);

    assertEquals(200, again.getResponse().getStatus());
    assertEquals(json(first), json(again));
    assertEquals(1, json(get(account, FOUNDATION)).get("revision").asLong());
    assertEquals(1, count("sync_mutations", account));

    MvcResult different =
        post(account, SYNC, body.withGoalChanges(List.of(weeklyFrequencyChange(5))));
    assertEquals(409, different.getResponse().getStatus());
    assertEquals("MUTATION_CONFLICT", json(different).get("error").get("code").asText());
  }

  @Test
  @DisplayName("다른 계정의 측정 달리기는 참조할 수 없다")
  void rejectsOtherAccountsRun() {
    TestAccount owner = createAccount();
    TestAccount other = createAccount();
    UUID runId = insertRun(owner.userId());

    MvcResult result = post(other, SYNC, mutation(0).withMeasurements(List.of(measurement(runId))));

    assertEquals(422, result.getResponse().getStatus());
    assertEquals("RUN_NOT_FOUND", json(result).get("error").get("details").get("reason").asText());
    assertTrue(json(get(other, FOUNDATION)).get("measurements").isEmpty());
  }

  /** 1→2단계 승급 근거가 되는 통과한 도전 run을 만든다. 판정 확정 시각이 승급 stage의 도달 시각이다. */
  @SneakyThrows
  @Test
  @DisplayName("journeys는 계정과 함께 지워지고 종류·축·종료 사유가 목록 밖이거나 종류와 축이 안 맞으면 막힌다")
  void journeyConstraints() {
    TestAccount account = createAccount();
    insertJourneyRow(account.userId(), "EXTEND", "DURATION", null);
    insertJourneyRow(account.userId(), "REDUCE", "DISTANCE", "'NEXT_JOURNEY'");
    insertJourneyRow(account.userId(), "HOLD", "DISTANCE", "'GOAL_CHANGE'");
    insertJourneyRow(account.userId(), "HOLD", "DURATION", "'REASSESSMENT'");

    for (String[] bad :
        new String[][] {
          {"EXTEND", "DISTANCE", "'NEXT_JOURNEY'"},
          {"REDUCE", "DURATION", "'NEXT_JOURNEY'"},
          {"HOLD", "RECORD", "'NEXT_JOURNEY'"},
          {"KEEP", "DURATION", "'NEXT_JOURNEY'"},
          {"HOLD", "DURATION", "'RESET'"}
        }) {
      assertThrows(
          DataAccessException.class,
          () -> insertJourneyRow(account.userId(), bad[0], bad[1], bad[2]),
          String.join(",", bad));
    }
    assertThrows(
        DataAccessException.class,
        () -> insertJourneyRow(UUID.randomUUID(), "HOLD", "DURATION", "'NEXT_JOURNEY'"));

    assertEquals(4, count("journeys", account));
    jdbc.update("DELETE FROM users WHERE id = ?", account.userId());
    assertEquals(0, count("journeys", account));
  }

  private void insertJourneyRow(UUID userId, String kind, String axis, String endReason) {
    String goal =
        axis.equals("DISTANCE")
            ? "'{\"axis\": \"DISTANCE\", \"distanceMeters\": 5000}'"
            : "'{\"axis\": \"DURATION\", \"durationMs\": 1800000}'";
    jdbc.update(
        """
        INSERT INTO journeys (id, user_id, kind, axis, fixed_goal, final_goal, ladder_id, stage_count,
            start_basis, start_basis_id, started_at, ended_at, end_reason, revision, updated_at)
        VALUES (?, ?, ?, ?, CAST(%s AS jsonb), CAST(%s AS jsonb), ?, 10, 'MEASUREMENT', ?,
            now() - interval '2 days', %s, %s, 0, now())
        """
            .formatted(
                goal,
                goal,
                endReason == null ? "NULL" : "now()",
                endReason == null ? "NULL" : endReason),
        UUID.randomUUID(),
        userId,
        kind,
        axis,
        UUID.randomUUID(),
        UUID.randomUUID());
  }

  private UUID seedPassedChallenge(
      TestAccount account,
      com.learnrun.stage.ladder.StageLadderCreate ladder,
      UUID ladderId,
      Instant finalizedAt) {
    var endedAt = finalizedAt.minusSeconds(20);
    var startedAt = endedAt.minusSeconds(1800);
    UUID promotedRun =
        insertRun(
            account.userId(),
            "CHALLENGE",
            startedAt,
            "PASSED",
            "{\"status\":\"PASSED\",\"promotionApplied\":true}",
            2);
    var target = com.learnrun.stage.rule.StageRules.select(ladder, 1, RunKind.CHALLENGE, null);
    var snapshot =
        com.learnrun.run.RunSamples.start(RunKind.CHALLENGE, startedAt, null, 65.0)
            .withAxis(target.axis())
            .withTargetDistanceMeters(target.targetDistanceMeters())
            .withLadderId(ladderId)
            .withCurrentStageNumber(1)
            .withSelectedStageNumber(1)
            .withChallengeStageNumber(2)
            .withChallengeGoal(target.goal())
            .withTargetPace(target.paceRange())
            .withGoalSnapshot(
                new com.learnrun.run.GoalSnapshot(
                    com.learnrun.run.GoalSnapshotKind.STAGE,
                    target.goal(),
                    ladderId,
                    2,
                    null,
                    null));
    jdbc.update(
        "UPDATE runs SET start_snapshot=CAST(? AS jsonb), tracking=CAST(? AS jsonb), report=CAST(?"
            + " AS jsonb), judgement=CAST(? AS jsonb), ended_at=?, completed=true WHERE id=?",
        objectMapper.valueToTree(snapshot).toString(),
        objectMapper.valueToTree(StageRegressionFixtures.completedTracking(endedAt)).toString(),
        objectMapper
            .valueToTree(
                new com.learnrun.run.Report(
                    null,
                    0.82,
                    null,
                    true,
                    null,
                    new com.learnrun.run.TargetDistanceMeasurement(
                        5000.0, 1_790_000, endedAt.minusSeconds(10), finalizedAt, "009-1"),
                    null,
                    "009-1",
                    null,
                    null,
                    null,
                    null,
                    null))
            .toString(),
        objectMapper
            .valueToTree(
                new com.learnrun.run.Judgement(
                    com.learnrun.run.JudgementStatus.PASSED, finalizedAt, true, true))
            .toString(),
        endedAt.atOffset(java.time.ZoneOffset.UTC),
        promotedRun);
    return promotedRun;
  }

  private void shiftMicros(String table, TestAccount account, String... columns) {
    String set =
        java.util.Arrays.stream(columns)
            .map(c -> c + " = " + c + " + interval '480 microseconds'")
            .collect(java.util.stream.Collectors.joining(", "));
    int rows =
        jdbc.update("UPDATE " + table + " SET " + set + " WHERE user_id = ?", account.userId());
    assertTrue(rows > 0, table);
  }

  @SneakyThrows
  private JsonNode sync(TestAccount account, FoundationMutation body) {
    MvcResult result = post(account, SYNC, body);
    assertEquals(200, result.getResponse().getStatus(), result.getResponse().getContentAsString());
    return json(result);
  }

  private List<Long> seqs(TestAccount account) {
    return jdbc.queryForList(
        "SELECT change_seq FROM change_log WHERE user_id = ? ORDER BY change_seq",
        Long.class,
        account.userId());
  }

  private int count(String table, TestAccount account) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT count(*) FROM " + table + " WHERE user_id = ?",
            Integer.class,
            account.userId()));
  }

  private static JsonNode reservationById(JsonNode state, UUID id) {
    for (JsonNode r : state.get("ladderReservations")) {
      if (r.get("id").asText().equals(id.toString())) return r;
    }
    throw new AssertionError("reservation " + id + " not found");
  }

  @SneakyThrows
  private JsonNode json(MvcResult result) {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }
}
