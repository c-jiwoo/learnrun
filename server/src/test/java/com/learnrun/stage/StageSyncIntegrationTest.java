package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.run.*;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.rule.StageRules;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;

class StageSyncIntegrationTest extends StageApiTestSupport {
  @ServiceConnection
  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

  static {
    POSTGRES.start();
  }

  @Test
  void firstOfflineLadderRetriesAfterPreparingExistingFoundationShapes() {
    var b = prepare(createAccount(), false);
    UUID mutation = UUID.randomUUID();
    assertEquals(
        "RESERVATION_REFERENCE",
        ladderSync(b.account(), mutation, b.ladder())
            .at("/results/0/error/error/details/reason")
            .asText());
    assertEquals(
        200,
        post(
                b.account(),
                "/api/v1/me/foundation:sync",
                FoundationSamples.mutation(0)
                    .withMeasurements(List.of(b.measurement()))
                    .withLadderReservations(List.of(b.reservation())))
            .getResponse()
            .getStatus());
    assertEquals(
        "APPLIED", ladderSync(b.account(), mutation, b.ladder()).at("/results/0/status").asText());
    var result =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(1)
                .withStage(b.stage())
                .withLadderReservations(
                    List.of(
                        FoundationSamples.applied(b.reservation(), b.ladder().id(), 1, APPLIED))));
    assertEquals(200, result.getResponse().getStatus(), json(result).toString());
  }

  @Test
  void immutableLaddersAndOuterBodyBinding() {
    var b = bootstrap();
    UUID mutation = UUID.randomUUID();
    assertEquals(
        "DUPLICATE",
        ladderSync(b.account(), mutation, b.ladder()).at("/results/0/status").asText());
    assertEquals(
        "DUPLICATE",
        ladderSync(b.account(), mutation, b.ladder()).at("/results/0/status").asText());
    var changed = b.ladder().withFirstPaceRange(new com.learnrun.shared.model.PaceRange(350, 380));
    var conflict = ladderSync(b.account(), UUID.randomUUID(), changed);
    assertEquals("CONFLICT", conflict.at("/results/0/status").asText());
    assertEquals(
        b.ladder().id().toString(),
        conflict.at("/results/0/error/error/details/server/id").asText());
    var result =
        stageCall(
            b.account(),
            "POST",
            LADDERS + ":sync",
            new com.learnrun.stage.ladder.StageLadderService.Request(mutation, List.of(changed)),
            true);
    assertEquals(409, result.getResponse().getStatus());
    assertEquals("MUTATION_CONFLICT", json(result).at("/error/code").asText());
  }

  @Test
  void invalidReplacementNumberAndForeignBasisAreRejected() {
    var b = bootstrap();
    var replacement =
        b.ladder()
            .withId(UUID.randomUUID())
            .withSource(StageLadderCreate.Source.REASSESSMENT)
            .withFirstStageNumber(3)
            .withMaxStageNumber(32);
    var rejected = ladderSync(b.account(), UUID.randomUUID(), replacement);
    assertEquals("STAGE_RULE_VIOLATION", rejected.at("/results/0/error/error/code").asText());
    var other = prepare(createAccount());
    var foreign =
        other
            .ladder()
            .withLadderReservationId(b.reservation().id())
            .withId(
                com.learnrun.stage.rule.StageIds.ladder(
                    other.account().userId(), b.reservation().id()));
    assertEquals(
        "REJECTED",
        ladderSync(other.account(), UUID.randomUUID(), foreign).at("/results/0/status").asText());
  }

  @Test
  void goalChangeUsesAppliedAssessmentActualValuesWithoutRecommendationRatio() {
    var b = bootstrap();
    jdbc.update(
        "UPDATE user_profiles SET axis='DISTANCE',target_distance_meters=NULL,goal=CAST(? AS jsonb)"
            + " WHERE user_id=?",
        "{\"axis\":\"DISTANCE\",\"distanceMeters\":10000}",
        b.account().userId());
    var configured =
        new com.learnrun.shared.model.Goal(Axis.DISTANCE, null, 10000.0, null, null, null);
    var appliedProfile = new StageLadderCreate.AppliedProfileGoal(Axis.DISTANCE, configured, null);
    var change = com.learnrun.stage.rule.StageIds.profileChange(b.ladder().id(), appliedProfile);
    var id = com.learnrun.stage.rule.StageIds.ladder(b.account().userId(), change);
    var actual = new com.learnrun.shared.model.Goal(Axis.DISTANCE, null, 5000.0, null, null, null);
    var pace = new com.learnrun.shared.model.PaceRange(343, 373);
    var at = APPLIED.plusSeconds(3600);
    var ladder =
        b.ladder()
            .withId(id)
            .withAxis(Axis.DISTANCE)
            .withSource(StageLadderCreate.Source.GOAL_CHANGE)
            .withLadderReservationId(null)
            .withProfileChangeId(change)
            .withAppliedProfileGoal(appliedProfile)
            .withFirstStageNumber(2)
            .withFirstStageGoal(actual)
            .withFirstPaceRange(pace)
            .withMaxStageNumber(31)
            .withCreatedAt(at)
            .withAppliedAt(at);
    assertEquals(
        "APPLIED",
        ladderSync(b.account(), UUID.randomUUID(), ladder).at("/results/0/status").asText());
    var stage =
        b.stage()
            .withLadderId(id)
            .withAxis(Axis.DISTANCE)
            .withFirstStageNumber(2)
            .withCurrentStageNumber(2)
            .withFirstStageGoal(actual)
            .withMaintenanceGoal(actual)
            .withChallengeGoal(StageRules.next(actual))
            .withTargetPace(pace)
            .withReachedAt(at);
    var history =
        new LadderHistory(
            UUID.randomUUID(),
            b.ladder().id(),
            id,
            LadderReplacementReason.GOAL_CHANGE,
            b.assessmentRun(),
            null,
            at,
            at,
            WEEK,
            1,
            2,
            Axis.DISTANCE,
            actual,
            change);
    var result =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(2).withStage(stage).withLadderHistory(List.of(history)));
    assertEquals(200, result.getResponse().getStatus(), json(result).toString());
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM goal_change_reservations WHERE user_id=?",
            Integer.class,
            b.account().userId()));
  }

  @Test
  void weightProfileGoalChangeIsCheckedAsDurationWithoutGoal() {
    var b = bootstrap();
    jdbc.update(
        "UPDATE user_profiles SET axis='WEIGHT',target_distance_meters=NULL,goal=CAST(? AS jsonb)"
            + " WHERE user_id=?",
        "{\"axis\":\"WEIGHT\",\"targetWeightKg\":63.0,\"periodWeeks\":8}",
        b.account().userId());
    var weightAsStage = new StageLadderCreate.AppliedProfileGoal(Axis.DURATION, null, null);
    var change = com.learnrun.stage.rule.StageIds.profileChange(b.ladder().id(), weightAsStage);
    var actual =
        new com.learnrun.shared.model.Goal(Axis.DURATION, 1_790_000L, null, null, null, null);
    var at = APPLIED.plusSeconds(3600);
    var ladder =
        b.ladder()
            .withId(com.learnrun.stage.rule.StageIds.ladder(b.account().userId(), change))
            .withAxis(Axis.DURATION)
            .withSource(StageLadderCreate.Source.GOAL_CHANGE)
            .withLadderReservationId(null)
            .withProfileChangeId(change)
            .withAppliedProfileGoal(weightAsStage)
            .withFirstStageNumber(2)
            .withFirstStageGoal(actual)
            .withFirstPaceRange(new com.learnrun.shared.model.PaceRange(343, 373))
            .withMaxStageNumber(31)
            .withCreatedAt(at)
            .withAppliedAt(at);
    var applied = ladderSync(b.account(), UUID.randomUUID(), ladder);
    assertEquals("APPLIED", applied.at("/results/0/status").asText(), applied.toString());

    // 프로필 행 그대로(WEIGHT 목표)를 적용 스냅샷으로 보내면 스테이지 축이 아니므로 받지 않는다.
    var raw =
        new StageLadderCreate.AppliedProfileGoal(
            Axis.WEIGHT,
            new com.learnrun.shared.model.Goal(Axis.WEIGHT, null, null, null, 63.0, 8),
            null);
    var rawChange = com.learnrun.stage.rule.StageIds.profileChange(b.ladder().id(), raw);
    var rejected =
        ladderSync(
            b.account(),
            UUID.randomUUID(),
            ladder
                .withId(com.learnrun.stage.rule.StageIds.ladder(b.account().userId(), rawChange))
                .withProfileChangeId(rawChange)
                .withAppliedProfileGoal(raw));
    assertNotEquals("APPLIED", rejected.at("/results/0/status").asText());
  }

  @Test
  void guidesUnionPreservesFirstSettingsAndMissingRunRetryCommitsSiblings() {
    var b = bootstrap();
    UUID first = recognized(b, RunKind.MAINTENANCE), second = recognized(b, RunKind.MAINTENANCE);
    assertEquals(
        "APPLIED",
        guideSync(b.account(), UUID.randomUUID(), guide(first)).at("/results/0/status").asText());
    var changed =
        guide(second)
            .withWeeklyFrequency(2)
            .withSlotKinds(StageRules.slots(2))
            .withAxis(Axis.DISTANCE)
            .withZoneId("UTC");
    guideSync(b.account(), UUID.randomUUID(), changed);
    var merged =
        json(stageCall(b.account(), "GET", GUIDES + "?from=" + WEEK + "&to=" + WEEK, null, true))
            .at("/items/0");
    assertEquals(2, merged.path("completedRuns").asInt());
    assertEquals(3, merged.path("weeklyFrequency").asInt());
    assertEquals("DURATION", merged.path("axis").asText());
    assertEquals("Asia/Seoul", merged.path("zoneId").asText());
    UUID missing = UUID.randomUUID(), mutation = UUID.randomUUID();
    var nextWeek = guide().withWeekStart(WEEK.plusWeeks(1));
    var firstTry = guideSync(b.account(), mutation, nextWeek, guide(missing));
    assertEquals("APPLIED", firstTry.at("/results/0/status").asText());
    assertEquals("RUN_NOT_SYNCED", firstTry.at("/results/1/error/error/code").asText());
    assertRunApplied(b.account(), missing, "start", start(b, RunKind.MAINTENANCE));
    assertRunApplied(b.account(), missing, "tracking", tracking(true));
    assertRunApplied(
        b.account(),
        missing,
        "judgement",
        new Judgement(JudgementStatus.NOT_APPLICABLE, RUN_END.plusSeconds(30), false, true));
    var retry = guideSync(b.account(), mutation, nextWeek, guide(missing));
    assertEquals("DUPLICATE", retry.at("/results/0/status").asText());
    assertEquals("APPLIED", retry.at("/results/1/status").asText());
  }

  @Test
  void realJudgementThenFoundationPromotionAndReplay() {
    var b = bootstrap();
    UUID id = UUID.randomUUID();
    var start = start(b, RunKind.CHALLENGE);
    assertRunApplied(b.account(), id, "start", start);
    assertRunApplied(b.account(), id, "tracking", tracking(true));
    var now = RUN_END.plusSeconds(30);
    var claim = new Judgement(JudgementStatus.PASSED, now, true, true);
    assertEquals(
        "REJECTED", runSync(b.account(), id, "judgement", claim).at("/results/0/status").asText());
    assertRunApplied(b.account(), id, "report", report(true));
    assertRunApplied(b.account(), id, "judgement", claim);
    var step = StageRules.step(b.ladder(), 2);
    var promoted =
        b.stage()
            .withCurrentStageNumber(2)
            .withReachedAt(now)
            .withMaintenanceGoal(step.maintenanceGoal())
            .withChallengeGoal(step.challengeGoal())
            .withTargetPace(step.paceRange())
            .withWeeklyCompletedRuns(1);
    assertEquals(
        "PASSED",
        jdbc.queryForObject("SELECT judgement_status FROM runs WHERE id=?", String.class, id));
    var promotedResult =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(2).withStage(promoted));
    assertEquals(200, promotedResult.getResponse().getStatus(), json(promotedResult).toString());
    var replay =
        RunSamples.batch(objectMapper, RunSamples.item(objectMapper, id, "judgement", claim, 1));
    assertEquals(
        "APPLIED",
        json(post(b.account(), "/api/v1/me/runs:sync", replay)).at("/results/0/status").asText());
    assertEquals(
        1,
        jdbc.queryForObject("SELECT judgement_revision FROM runs WHERE id=?", Integer.class, id));
    assertEquals(
        2,
        jdbc.queryForObject(
            "SELECT current_stage_number FROM stage_states WHERE user_id=?",
            Integer.class,
            b.account().userId()));
  }

  @Test
  void incompleteOrFailedChallengesCannotClaimPromotionAndReportCanStillBeFilled() {
    var b = bootstrap();
    UUID incomplete = UUID.randomUUID();
    assertRunApplied(b.account(), incomplete, "start", start(b, RunKind.CHALLENGE));
    assertRunApplied(b.account(), incomplete, "tracking", tracking(false));
    assertRunApplied(b.account(), incomplete, "report", report(true));
    var claim = new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(30), true, true);
    assertEquals(
        "STAGE_RULE_VIOLATION",
        runSync(b.account(), incomplete, "judgement", claim)
            .at("/results/0/error/error/code")
            .asText());
    assertRunApplied(
        b.account(),
        incomplete,
        "judgement",
        new Judgement(JudgementStatus.FAILED, RUN_END.plusSeconds(30), false, false));
    UUID failed = UUID.randomUUID();
    assertRunApplied(b.account(), failed, "start", start(b, RunKind.CHALLENGE));
    assertRunApplied(b.account(), failed, "tracking", tracking(true));
    assertRunApplied(b.account(), failed, "report", report(false));
    assertEquals(
        "REJECTED",
        runSync(b.account(), failed, "judgement", claim).at("/results/0/status").asText());
    assertRunApplied(
        b.account(),
        failed,
        "judgement",
        new Judgement(JudgementStatus.FAILED, RUN_END.plusSeconds(30), false, true));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT current_stage_number FROM stage_states WHERE user_id=?",
            Integer.class,
            b.account().userId()));
  }

  @Test
  void guidesRejectWrongWeekForeignAndUnrecognizedRuns() {
    var b = bootstrap();
    UUID own = recognized(b, RunKind.MAINTENANCE);
    assertEquals(
        "REJECTED",
        guideSync(b.account(), UUID.randomUUID(), guide(own).withWeekStart(WEEK.plusWeeks(1)))
            .at("/results/0/status")
            .asText());
    var other = bootstrap();
    UUID foreign = recognized(other, RunKind.MAINTENANCE);
    assertEquals(
        "STAGE_RULE_VIOLATION",
        guideSync(b.account(), UUID.randomUUID(), guide(foreign))
            .at("/results/0/error/error/code")
            .asText());
    UUID unfinished = UUID.randomUUID();
    assertRunApplied(b.account(), unfinished, "start", start(b, RunKind.MAINTENANCE));
    assertEquals(
        "REJECTED",
        guideSync(b.account(), UUID.randomUUID(), guide(unfinished))
            .at("/results/0/status")
            .asText());
  }

  @Test
  void pendingRecognitionRequiresCompletionBeforeGuideCanCountIt() {
    var b = bootstrap();
    UUID unfinished = UUID.randomUUID();
    assertRunApplied(b.account(), unfinished, "start", start(b, RunKind.MAINTENANCE));
    var rejected =
        runSync(
            b.account(),
            unfinished,
            "judgement",
            new Judgement(JudgementStatus.PENDING, null, false, true));
    assertEquals("REJECTED", rejected.at("/results/0/status").asText());
    assertEquals(
        "JUDGEMENT_EVIDENCE", rejected.at("/results/0/error/error/details/reason").asText());
    assertEquals(
        "REJECTED",
        guideSync(b.account(), UUID.randomUUID(), guide(unfinished))
            .at("/results/0/status")
            .asText());
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM weekly_run_guides WHERE user_id=?",
            Integer.class,
            b.account().userId()));
    assertRunApplied(
        b.account(),
        unfinished,
        "judgement",
        new Judgement(JudgementStatus.PENDING, null, false, null));
    assertNull(
        jdbc.queryForObject(
            "SELECT judgement->>'stageRunRecognized' FROM runs WHERE id=?",
            String.class,
            unfinished));

    UUID completed = UUID.randomUUID();
    assertRunApplied(b.account(), completed, "start", start(b, RunKind.CHALLENGE));
    assertRunApplied(b.account(), completed, "tracking", tracking(true));
    assertRunApplied(
        b.account(),
        completed,
        "judgement",
        new Judgement(JudgementStatus.PENDING, null, false, true));
    assertEquals(
        "APPLIED",
        guideSync(b.account(), UUID.randomUUID(), guide(completed))
            .at("/results/0/status")
            .asText());
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT completed_runs FROM weekly_run_guides WHERE user_id=? AND week_start=?",
            Integer.class,
            b.account().userId(),
            WEEK));
    assertRunApplied(b.account(), completed, "report", report(true));
    var finalItem =
        RunSamples.item(
            objectMapper,
            completed,
            "judgement",
            new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(30), false, true),
            1);
    var result =
        post(b.account(), "/api/v1/me/runs:sync", RunSamples.batch(objectMapper, finalItem));
    assertEquals("APPLIED", json(result).at("/results/0/status").asText());
  }

  @Test
  void maintenanceReportFillIntervalAndAssessmentKeepTheirNormalJudgements() {
    var b = bootstrap();
    UUID maintenance = recognized(b, RunKind.MAINTENANCE);
    assertRunApplied(b.account(), maintenance, "report", report(true));
    UUID interval = recognized(b, RunKind.INTERVAL);
    assertEquals(
        "APPLIED",
        guideSync(b.account(), UUID.randomUUID(), guide(maintenance, interval))
            .at("/results/0/status")
            .asText());
    assertRunApplied(
        b.account(),
        b.assessmentRun(),
        "judgement",
        new Judgement(JudgementStatus.NOT_APPLICABLE, APPLIED, false, false));
    assertEquals(
        "REJECTED",
        guideSync(b.account(), UUID.randomUUID(), guide(b.assessmentRun()))
            .at("/results/0/status")
            .asText());
    assertEquals(
        "NOT_APPLICABLE",
        jdbc.queryForObject(
            "SELECT judgement_status FROM runs WHERE id=?", String.class, maintenance));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT judgement_revision FROM runs WHERE id=?", Integer.class, maintenance));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT current_stage_number FROM stage_states WHERE user_id=?",
            Integer.class,
            b.account().userId()));
  }

  @Test
  void reassessmentBindingPreservesLateOldLadderCompletion() {
    var b = bootstrap();
    UUID old = UUID.randomUUID();
    var original = start(b, RunKind.CHALLENGE);
    assertRunApplied(b.account(), old, "start", original);
    assertRunApplied(b.account(), old, "tracking", tracking(true));
    UUID measuredRun = UUID.randomUUID();
    var assessment =
        RunSamples.start(RunKind.ASSESSMENT)
            .withAxis(Axis.DURATION)
            .withTargetDistanceMeters(null)
            .withLadderId(null)
            .withCurrentStageNumber(null)
            .withSelectedStageNumber(null)
            .withChallengeStageNumber(null)
            .withChallengeGoal(null)
            .withTargetPace(null)
            .withGoalSnapshot(
                new GoalSnapshot(
                    GoalSnapshotKind.ASSESSMENT,
                    null,
                    null,
                    null,
                    MeasurementConfiguration.COMFORTABLE,
                    1200000L));
    assertRunApplied(b.account(), measuredRun, "start", assessment);
    assertRunApplied(b.account(), measuredRun, "tracking", RunSamples.tracking());
    var measurement =
        FoundationSamples.measurement(measuredRun)
            .withType(MeasurementType.REASSESSMENT)
            .withAxis(Axis.DURATION)
            .withGoal(GOAL)
            .withEstimatedTargetTimeMs(null);
    var reservation =
        FoundationSamples.reserved(
            FoundationSamples.awaiting(measurement.id(), LadderBoundary.NEXT_STAGE_RUN)
                .withAxis(Axis.DURATION)
                .withGoal(GOAL)
                .withRecommendedFirstGoal(GOAL)
                .withRecommendedPace(PACE));
    assertEquals(
        200,
        post(
                b.account(),
                "/api/v1/me/foundation:sync",
                FoundationSamples.mutation(2)
                    .withMeasurements(List.of(measurement))
                    .withLadderReservations(List.of(reservation)))
            .getResponse()
            .getStatus());
    var appliedAt = RUN_END.plusSeconds(60);
    var id = com.learnrun.stage.rule.StageIds.ladder(b.account().userId(), reservation.id());
    var ladder =
        b.ladder()
            .withId(id)
            .withSource(StageLadderCreate.Source.REASSESSMENT)
            .withLadderReservationId(reservation.id())
            .withBasisRunId(measuredRun)
            .withBasisMeasurementId(measurement.id())
            .withFirstStageNumber(2)
            .withMaxStageNumber(31)
            .withCreatedAt(appliedAt)
            .withAppliedAt(appliedAt);
    var invalidNumber =
        ladderSync(
            b.account(), UUID.randomUUID(), ladder.withFirstStageNumber(3).withMaxStageNumber(32));
    assertEquals(
        "REPLACEMENT_NUMBER", invalidNumber.at("/results/0/error/error/details/reason").asText());
    assertEquals(
        "APPLIED",
        ladderSync(b.account(), UUID.randomUUID(), ladder).at("/results/0/status").asText());
    var stage =
        b.stage()
            .withLadderId(id)
            .withAssessmentId(measurement.id())
            .withFirstStageNumber(2)
            .withCurrentStageNumber(2)
            .withReachedAt(appliedAt);
    var history =
        new LadderHistory(
            UUID.randomUUID(),
            b.ladder().id(),
            id,
            LadderReplacementReason.REASSESSMENT,
            measuredRun,
            null,
            APPLIED,
            appliedAt,
            WEEK,
            1,
            2,
            Axis.DURATION,
            GOAL);
    var withoutReservation =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(3).withStage(stage).withLadderHistory(List.of(history)));
    assertEquals(422, withoutReservation.getResponse().getStatus());
    assertEquals(
        "APPLIED_RESERVATION_BINDING",
        json(withoutReservation).at("/error/details/reason").asText());
    assertEquals(
        b.ladder().id(),
        jdbc.queryForObject(
            "SELECT ladder_id FROM stage_states WHERE user_id=?",
            UUID.class,
            b.account().userId()));
    assertEquals(
        "RESERVED",
        jdbc.queryForObject(
            "SELECT status FROM ladder_reservations WHERE id=?", String.class, reservation.id()));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM ladder_replacement_history WHERE user_id=?",
            Integer.class,
            b.account().userId()));
    var bound =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(3)
                .withStage(stage)
                .withLadderReservations(
                    List.of(FoundationSamples.applied(reservation, id, 2, appliedAt)))
                .withLadderHistory(List.of(history)));
    assertEquals(200, bound.getResponse().getStatus(), json(bound).toString());
    assertRunApplied(b.account(), old, "report", report(true));
    var now = appliedAt.plusSeconds(30);
    assertRunApplied(
        b.account(), old, "judgement", new Judgement(JudgementStatus.PASSED, now, true, true));
    assertEquals(
        true,
        jdbc.queryForObject(
            "SELECT CAST(judgement->>'promotionApplied' AS boolean) FROM runs WHERE id=?",
            Boolean.class,
            old));
    assertEquals(
        "APPLIED",
        guideSync(b.account(), UUID.randomUUID(), guide(old)).at("/results/0/status").asText());
    assertEquals(
        id,
        jdbc.queryForObject(
            "SELECT ladder_id FROM stage_states WHERE user_id=?",
            UUID.class,
            b.account().userId()));
    assertEquals(
        2,
        jdbc.queryForObject(
            "SELECT current_stage_number FROM stage_states WHERE user_id=?",
            Integer.class,
            b.account().userId()));
    assertEquals(
        true, jdbc.queryForObject("SELECT completed FROM runs WHERE id=?", Boolean.class, old));
    assertEquals(
        original.ladderId().toString(),
        jdbc.queryForObject(
            "SELECT start_snapshot->>'ladderId' FROM runs WHERE id=?", String.class, old));
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT completed_runs FROM weekly_run_guides WHERE user_id=? AND week_start=?",
            Integer.class,
            b.account().userId(),
            WEEK));
  }

  @Test
  @lombok.SneakyThrows
  void concurrentGuideUnionDoesNotLoseEitherRun() {
    var b = bootstrap();
    UUID first = recognized(b, RunKind.MAINTENANCE), second = recognized(b, RunKind.MAINTENANCE);
    try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var a = pool.submit(() -> guideSync(b.account(), UUID.randomUUID(), guide(first)));
      var c = pool.submit(() -> guideSync(b.account(), UUID.randomUUID(), guide(second)));
      assertEquals("APPLIED", a.get().at("/results/0/status").asText());
      assertEquals("APPLIED", c.get().at("/results/0/status").asText());
    }
    assertEquals(
        2,
        jdbc.queryForObject(
            "SELECT completed_runs FROM weekly_run_guides WHERE user_id=? AND week_start=?",
            Integer.class,
            b.account().userId(),
            WEEK));
  }
}
