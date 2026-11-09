package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.run.*;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.rule.JourneyLadder;
import com.learnrun.stage.rule.StageIds;
import com.learnrun.stage.rule.StageRuleValidator;
import com.learnrun.stage.rule.StageRules;
import com.learnrun.stage.rule.Vdot;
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

  // 2026-11-09(004 T167, 003 FR-013): 이전 처음 달려요(WALK_RUN) 측정도 무조건 버티기가 아니라 같은 규칙으로 판단한다.
  @Test
  void legacyWalkRunMeasurementAcceptsMeasuredExtendLadder() {
    var b = prepare(createAccount(), true, MeasurementConfiguration.WALK_RUN);

    assertEquals(
        "APPLIED",
        ladderSync(b.account(), UUID.randomUUID(), b.ladder()).at("/results/0/status").asText());
  }

  // 업데이트 전 앱이 처음 달려요 측정의 가장 긴 연속 구간으로 만든 버티기 사다리도 동기화에서 받는다(호환). 1단계가 측정 전체 값 × 0.9보다
  // 어려우면 그때와 같이 거절한다.
  @Test
  void legacyWalkRunHoldLadderMadeBeforeUpdateIsStillAccepted() {
    var hold =
        new LadderShape(
            JourneyKind.HOLD,
            new Goal(Axis.DURATION, 162_000L, null, null, null, null),
            new Goal(Axis.DURATION, 600_000L, null, null, null, null),
            true,
            new PaceRange(385.0, 415.0));
    var accepted = prepare(createAccount(), true, MeasurementConfiguration.WALK_RUN, hold);
    assertEquals(
        "APPLIED",
        ladderSync(accepted.account(), UUID.randomUUID(), accepted.ladder())
            .at("/results/0/status")
            .asText());

    var tooHard =
        new LadderShape(
            JourneyKind.HOLD,
            new Goal(Axis.DURATION, 19L * 60_000, null, null, null, null),
            new Goal(Axis.DURATION, 1_800_000L, null, null, null, null),
            false,
            new PaceRange(385.0, 415.0));
    var rejected = prepare(createAccount(), true, MeasurementConfiguration.WALK_RUN, tooHard);
    assertEquals(
        "FIRST_STAGE_GOAL",
        ladderSync(rejected.account(), UUID.randomUUID(), rejected.ladder())
            .at("/results/0/error/error/details/reason")
            .asText());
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
                .withJourneys(List.of(journey(b)))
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

  // 교체 번호 이어 붙이기(firstStageNumber = 직전 current + 1) 검사는 여정이 1부터 다시 시작해 없앴다(research §11).
  @Test
  void foreignReservationBasisIsRejected() {
    var b = bootstrap();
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

  /**
   * 측정만 있는 계정이 10km 거리 고정으로 바꾸면 적용한 측정의 실제 값(VDOT 환산, 0.9 없이)으로 줄이기 여정 1단계를 만들고, 이전 여정 종료·전환 이력과 함께
   * 새 여정 스테이지 1로 바꾼다(FR-042). 즉시 반영이라 목표 변경 예약은 만들지 않는다.
   */
  @Test
  void goalChangeUsesAppliedAssessmentActualValuesWithoutRecommendationRatio() {
    var b = bootstrap();
    jdbc.update(
        "UPDATE user_profiles SET axis='DISTANCE',target_distance_meters=NULL,goal=CAST(? AS jsonb)"
            + " WHERE user_id=?",
        "{\"axis\":\"DISTANCE\",\"distanceMeters\":10000}",
        b.account().userId());
    var fixed = new Goal(Axis.DISTANCE, null, 10000.0, null, null, null);
    var ladder =
        goalChange(b, new StageLadderCreate.AppliedProfileGoal(Axis.DISTANCE, fixed, null), 1.0);
    assertEquals(JourneyKind.REDUCE, ladder.kind());
    assertEquals(
        "APPLIED",
        ladderSync(b.account(), UUID.randomUUID(), ladder).at("/results/0/status").asText());
    var first = StageRules.step(ladder, 1);
    var stage =
        b.stage()
            .withLadderId(ladder.id())
            .withJourneyId(ladder.journeyId())
            .withJourneyKind(ladder.kind())
            .withAxis(Axis.DISTANCE)
            .withFirstStageGoal(ladder.firstStageGoal())
            .withMaintenanceGoal(first.maintenanceGoal())
            .withChallengeGoal(first.challengeGoal())
            .withTargetPace(first.paceRange())
            .withReachedAt(ladder.appliedAt());
    var closed =
        journey(b).withEndedAt(ladder.appliedAt()).withEndReason(JourneyEndReason.GOAL_CHANGE);
    var opened =
        new Journey(
            ladder.journeyId(),
            ladder.kind(),
            Axis.DISTANCE,
            fixed,
            ladder.journeyGoal(),
            ladder.id(),
            ladder.maxStageNumber(),
            JourneyStartBasis.GOAL_CHANGE,
            ladder.profileChangeId(),
            ladder.appliedAt(),
            null,
            null);
    var history =
        new LadderHistory(
            UUID.randomUUID(),
            b.ladder().id(),
            ladder.id(),
            LadderReplacementReason.GOAL_CHANGE,
            b.assessmentRun(),
            null,
            ladder.appliedAt(),
            ladder.appliedAt(),
            WEEK,
            1,
            1,
            Axis.DISTANCE,
            ladder.firstStageGoal(),
            ladder.profileChangeId(),
            closed.id(),
            opened.id(),
            ladder.kind(),
            b.measurement().id());
    var result =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(2)
                .withStage(stage)
                .withLadderHistory(List.of(history))
                .withJourneys(List.of(closed, opened)));
    assertEquals(200, result.getResponse().getStatus(), json(result).toString());
    assertEquals(
        ladder.id(),
        jdbc.queryForObject(
            "SELECT ladder_id FROM stage_states WHERE user_id=?",
            UUID.class,
            b.account().userId()));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM goal_change_reservations WHERE user_id=?",
            Integer.class,
            b.account().userId()));
  }

  /** 레거시 체중 줄이기 프로필(WEIGHT 목표가 남아 있음)은 시간 고정 30분·최종 목표 없음으로 읽어 비교한다(FR-042, T161). */
  @Test
  void weightProfileGoalChangeIsCheckedAsDurationWithoutGoal() {
    var b = bootstrap();
    jdbc.update(
        "UPDATE user_profiles SET axis='WEIGHT',target_distance_meters=NULL,goal=CAST(? AS jsonb)"
            + " WHERE user_id=?",
        "{\"axis\":\"WEIGHT\",\"targetWeightKg\":63.0,\"periodWeeks\":8}",
        b.account().userId());
    var weightAsStage =
        new StageLadderCreate.AppliedProfileGoal(
            Axis.DURATION, new Goal(Axis.DURATION, FIXED_MS, null, null, null, null), null);
    var applied = ladderSync(b.account(), UUID.randomUUID(), goalChange(b, weightAsStage));
    assertEquals("APPLIED", applied.at("/results/0/status").asText(), applied.toString());

    // 프로필 행 그대로(WEIGHT 목표)를 적용 스냅샷으로 보내는 요청은 계약(AppliedProfileGoal.axis enum)이 먼저 막아 여기서 다루지 않는다.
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
  void maintenanceReportFillAndAssessmentKeepTheirNormalJudgements() {
    var b = bootstrap();
    UUID maintenance = recognized(b, RunKind.MAINTENANCE);
    assertRunApplied(b.account(), maintenance, "report", report(true));
    UUID second = recognized(b, RunKind.MAINTENANCE);
    assertEquals(
        "APPLIED",
        guideSync(b.account(), UUID.randomUUID(), guide(maintenance, second))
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

  /**
   * 여정 중간 재측정은 지금 여정을 끝내고 새 여정(직전 + 1번)을 스테이지 1부터 만든다(FR-034, 001 T227). 예약 적용 없이 바꾸면 거절하고, 바꾼 뒤 늦게
   * 도착한 이전 여정 도전의 완료·통과 결과는 보존하지만 새 여정 진도는 바꾸지 않는다.
   */
  @Test
  void reassessmentBindingPreservesLateOldJourneyCompletion() {
    var b = bootstrap();
    UUID old = UUID.randomUUID();
    var original = start(b, RunKind.CHALLENGE);
    assertRunApplied(b.account(), old, "start", original);
    assertRunApplied(b.account(), old, "tracking", tracking(true));
    var appliedAt = RUN_END.plusSeconds(60);
    var s = reassessment(b, appliedAt, 2);
    // 새 여정은 이전 여정 번호를 이어 붙이지 않고 스테이지 1에서 시작한다.
    assertRuleViolation(
        "FIRST_STAGE_NUMBER",
        ladderSync(b.account(), UUID.randomUUID(), s.next().ladder().withFirstStageNumber(2)));
    syncLadder(s);
    var withoutReservation =
        post(b.account(), "/api/v1/me/foundation:sync", switchMutation(s, 3, false));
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
        "AWAITING_SELECTION",
        jdbc.queryForObject(
            "SELECT status FROM ladder_reservations WHERE id=?", String.class, s.applied().id()));
    assertEquals(
        0,
        jdbc.queryForObject(
            "SELECT count(*) FROM ladder_replacement_history WHERE user_id=?",
            Integer.class,
            b.account().userId()));
    var bound = post(b.account(), "/api/v1/me/foundation:sync", switchMutation(s, 3, true));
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
    var state =
        jdbc.queryForMap(
            "SELECT ladder_id,journey_id,current_stage_number FROM stage_states WHERE user_id=?",
            b.account().userId());
    assertEquals(s.next().ladder().id(), state.get("ladder_id"));
    assertEquals(s.next().ladder().journeyId(), state.get("journey_id"));
    assertEquals(1, ((Number) state.get("current_stage_number")).intValue());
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

  // ---- T139: stage-2.0.0 여정 생성·승급·늘리기 통과 거절(research §11) ----

  /** 여정 번호·시작 번호·칸 계산 값·여정 목표·종류와 축 조합이 규칙과 다르면 만들지 않는다. */
  @Test
  void journeyCreateRejectsIndexStartPlanGoalAndKindMismatch() {
    var b = prepare(createAccount());
    var l = b.ladder();
    assertRuleViolation(
        "JOURNEY_INDEX", ladderSync(b.account(), UUID.randomUUID(), l.withJourneyIndex(2)));
    assertRuleViolation(
        "FIRST_STAGE_NUMBER",
        ladderSync(b.account(), UUID.randomUUID(), l.withFirstStageNumber(2)));
    assertRuleViolation(
        "JOURNEY_PLAN",
        ladderSync(b.account(), UUID.randomUUID(), l.withFirstGap(l.firstGap() + 0.1)));
    assertRuleViolation(
        "JOURNEY_PLAN",
        ladderSync(b.account(), UUID.randomUUID(), l.withMaxStageNumber(l.maxStageNumber() + 1)));
    assertRuleViolation(
        "JOURNEY_GOAL",
        ladderSync(
            b.account(),
            UUID.randomUUID(),
            l.withJourneyGoal(JOURNEY_GOAL.withDistanceMeters(4990.0))));
    // 줄이기는 거리 고정(DISTANCE) 여정에만 있다.
    assertRuleViolation(
        "JOURNEY_KIND", ladderSync(b.account(), UUID.randomUUID(), l.withKind(JourneyKind.REDUCE)));
    assertEquals(0, json(stageCall(b.account(), "GET", LADDERS, null, true)).path("items").size());

    // 다음 여정 번호는 서버가 아는 직전 여정 + 1이다.
    var applied = bootstrap();
    var s = reassessment(applied, RUN_END.plusSeconds(60), 2);
    assertRuleViolation(
        "JOURNEY_INDEX",
        ladderSync(applied.account(), UUID.randomUUID(), s.next().ladder().withJourneyIndex(3)));
    syncLadder(s);
  }

  /** 여정의 마지막 단계(maxStageNumber)를 넘는 도전 대상의 승급 판정은 받지 않는다. */
  @Test
  void promotionBeyondMaxStageIsRejected() {
    var b = bootstrap();
    int beyond = b.ladder().maxStageNumber() + 1;
    UUID id = UUID.randomUUID();
    var start =
        start(b, RunKind.CHALLENGE)
            .withChallengeStageNumber(beyond)
            .withChallengeGoal(JOURNEY_GOAL)
            .withGoalSnapshot(
                new GoalSnapshot(
                    GoalSnapshotKind.STAGE, JOURNEY_GOAL, b.ladder().id(), beyond, null, null));
    assertRunApplied(b.account(), id, "start", start);
    assertRunApplied(b.account(), id, "tracking", tracking(true));
    assertRunApplied(b.account(), id, "report", report(true));
    var rejected =
        runSync(
            b.account(),
            id,
            "judgement",
            new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(30), true, true));
    assertEquals("REJECTED", rejected.at("/results/0/status").asText(), rejected.toString());
    assertEquals("STAGE_RULE_VIOLATION", rejected.at("/results/0/error/error/code").asText());
    assertEquals(
        1,
        jdbc.queryForObject(
            "SELECT current_stage_number FROM stage_states WHERE user_id=?",
            Integer.class,
            b.account().userId()));
  }

  /** 늘리기 도전 통과는 고정 시간 안 거리가 목표 거리 이상이어야 한다(FR-037). 모자라거나 없으면 통과로 받지 않는다. */
  @Test
  void extendPassNeedsFixedTimeDistanceAtLeastTheGoal() {
    var b = bootstrap();
    var goal = StageRules.step(b.ladder(), 2).maintenanceGoal().distanceMeters();
    var claim = new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(30), true, true);
    var reachedAt = RUN_START.plus(Duration.ofMillis(FIXED_MS));
    var shortRun =
        new FixedTimeDistanceMeasurement(
            FIXED_MS, goal - 10, reachedAt, reachedAt.plusSeconds(10), "009-1");
    for (var report :
        List.of(report(true, shortRun), report(true, (FixedTimeDistanceMeasurement) null))) {
      UUID id = UUID.randomUUID();
      assertRunApplied(b.account(), id, "start", start(b, RunKind.CHALLENGE));
      assertRunApplied(b.account(), id, "tracking", tracking(true));
      assertRunApplied(b.account(), id, "report", report);
      assertRuleViolation("FIXED_TIME_DISTANCE", runSync(b.account(), id, "judgement", claim));
    }
    UUID enough = UUID.randomUUID();
    assertRunApplied(b.account(), enough, "start", start(b, RunKind.CHALLENGE));
    assertRunApplied(b.account(), enough, "tracking", tracking(true));
    assertRunApplied(
        b.account(),
        enough,
        "report",
        report(
            true,
            new FixedTimeDistanceMeasurement(
                FIXED_MS, goal, reachedAt, reachedAt.plusSeconds(10), "009-1")));
    assertRunApplied(b.account(), enough, "judgement", claim);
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

  // ---- T162: stage-2.0.0 여정 생성 거절(FR-010, FR-042, research §11·§17) ----

  /** 배포 첫날부터 stage-1.x 사다리와 스테이지 축 RECORD 여정은 만들지 않는다. */
  @Test
  void legacyLadderAndRecordAxisAreRejectedFromDayOne() {
    var b = prepare(createAccount());
    var legacy =
        b.ladder()
            .withJourneyId(null)
            .withJourneyIndex(null)
            .withKind(null)
            .withFixedDurationMs(null)
            .withFinalTargetDistanceMeters(null)
            .withJourneyGoal(null)
            .withStartVdot(null)
            .withFirstGap(null)
            .withFirstStageGoal(new Goal(Axis.DURATION, FIXED_MS, null, null, null, null))
            .withMaxStageNumber(30)
            .withRuleVersion(StageRules.LEGACY_VERSION);
    assertRuleViolation("RULE_VERSION", ladderSync(b.account(), UUID.randomUUID(), legacy));
    var record = new Goal(Axis.RECORD, null, 5000.0, 1_800_000L, null, null);
    var recordAxis =
        b.ladder()
            .withAxis(Axis.RECORD)
            .withKind(JourneyKind.REDUCE)
            .withFixedDurationMs(null)
            .withTargetDistanceMeters(5000.0)
            .withFinalTargetDistanceMeters(null)
            .withFirstStageGoal(record)
            .withJourneyGoal(record);
    assertRuleViolation("STAGE_AXIS", ladderSync(b.account(), UUID.randomUUID(), recordAxis));
    assertEquals(0, json(stageCall(b.account(), "GET", LADDERS, null, true)).path("items").size());
  }

  /** 최종 목표 거리는 고정 시간 안 세계 기록 거리보다 짧아야 한다(30분 한계 약 11.41km). */
  @Test
  void finalTargetBeyondWorldRecordIsRejected() {
    var b = prepare(createAccount());
    var tooFar = b.ladder().withFinalTargetDistanceMeters(12_000.0);
    assertRuleViolation("WORLD_RECORD_LIMIT", ladderSync(b.account(), UUID.randomUUID(), tooFar));
  }

  /** 중간 목표는 30단계로 닿지 않는 최종 목표보다 쉬우면서 30단계 안에 닿는 값이어야 한다(FR-010). */
  @Test
  void intermediateGoalMustBeReachableWithinThirtyStages() {
    var b = prepare(createAccount());
    // 3.97km에서 30단계·첫 칸 1.0점으로 닿는 가장 먼 거리. 9km 최종 목표에는 닿지 않는다.
    double q = JourneyLadder.GAP_DECAY;
    double reach = b.ladder().startVdot() + (1 - Math.pow(q, 29)) / (1 - q);
    double farthest =
        JourneyLadder.scoredGoal(JourneyKind.EXTEND, FIXED_MS, null, reach).distanceMeters();
    var beyond = intermediate(b.ladder(), 9000.0, farthest + 500, false);
    assertRuleViolation(
        "INTERMEDIATE_GOAL_OUT_OF_RANGE", ladderSync(b.account(), UUID.randomUUID(), beyond));
    // 최종 목표 5km는 30단계 안에 닿으므로 중간 목표를 고를 수 없다.
    var notNeeded = intermediate(b.ladder(), 5000.0, 4500.0, false);
    assertRuleViolation("INTERMEDIATE_GOAL", ladderSync(b.account(), UUID.randomUUID(), notNeeded));
    var chosen = intermediate(b.ladder(), 9000.0, farthest - 300, true);
    assertEquals(
        "APPLIED",
        ladderSync(b.account(), UUID.randomUUID(), chosen).at("/results/0/status").asText());
  }

  /** 프로필 기록 줄이기 5km는 거리 고정 5km(T161)로 읽어 PROFILE_GOAL_SNAPSHOT을 비교한다. */
  @Test
  void profileGoalSnapshotUsesStageTargetMapping() {
    var b = bootstrap();
    // createAccount 프로필은 RECORD 5km다.
    var record =
        StageRuleValidator.profileTarget(
            Axis.RECORD, new Goal(Axis.RECORD, null, 5000.0, null, null, null), 5000.0);
    assertEquals(Axis.DISTANCE, record.axis());
    assertEquals(
        "APPLIED",
        ladderSync(b.account(), UUID.randomUUID(), goalChange(b, record))
            .at("/results/0/status")
            .asText());

    var weight = bootstrap();
    jdbc.update(
        "UPDATE user_profiles SET axis='WEIGHT', goal=NULL, target_distance_meters=NULL WHERE"
            + " user_id=?",
        weight.account().userId());
    assertRuleViolation(
        "PROFILE_GOAL_SNAPSHOT",
        ladderSync(weight.account(), UUID.randomUUID(), goalChange(weight, record)));
    // 체중 줄이기는 시간 고정 30분이다.
    var thirtyMinutes = StageRuleValidator.profileTarget(Axis.WEIGHT, null, null);
    assertEquals(new Goal(Axis.DURATION, FIXED_MS, null, null, null, null), thirtyMinutes.goal());
    assertEquals(
        "APPLIED",
        ladderSync(weight.account(), UUID.randomUUID(), goalChange(weight, thirtyMinutes))
            .at("/results/0/status")
            .asText());
  }

  private static void assertRuleViolation(String reason, JsonNode result) {
    assertEquals("REJECTED", result.at("/results/0/status").asText(), result.toString());
    assertEquals("STAGE_RULE_VIOLATION", result.at("/results/0/error/error/code").asText());
    assertEquals(reason, result.at("/results/0/error/error/details/reason").asText());
  }

  /** 첫 여정을 최종 목표 거리와 사용자가 고른 중간 목표로 바꾼다. 닿는 값이면 단계 수·첫 칸을 다시 푼다. */
  private static StageLadderCreate intermediate(
      StageLadderCreate ladder, double finalTarget, double chosen, boolean reachable) {
    var goal = new Goal(Axis.DURATION, FIXED_MS, Math.floor(chosen / 10) * 10, null, null, null);
    var changed =
        ladder
            .withFinalTargetDistanceMeters(finalTarget)
            .withIntermediateGoal(true)
            .withJourneyGoal(goal);
    if (!reachable) return changed;
    var plan =
        JourneyLadder.create(
            new JourneyLadder.Input(
                JourneyKind.EXTEND, Axis.DURATION, FIXED_MS, null, GOAL, goal, PACE));
    return changed.withMaxStageNumber(plan.maxStageNumber()).withFirstGap(plan.firstGap());
  }

  /** 측정(3km/20분)만 있는 계정의 즉시 목표 변경 여정(FR-042). 해 본 적 없는 고정값이라 × 0.9·÷ 0.9로 1단계를 잡고 최종 목표는 비운다. */
  private static StageLadderCreate goalChange(
      Bootstrap b, StageLadderCreate.AppliedProfileGoal profile) {
    return goalChange(b, profile, 0.9);
  }

  /** {@code ratio}가 1.0이면 해 본 적 있는 고정값으로 보고 VDOT 환산값을 그대로 1단계로 쓴다(FR-042). */
  private static StageLadderCreate goalChange(
      Bootstrap b, StageLadderCreate.AppliedProfileGoal profile, double ratio) {
    double vdot = Vdot.of(3000, 1_200_000);
    boolean duration = profile.axis() == Axis.DURATION;
    JourneyKind kind = duration ? JourneyKind.EXTEND : JourneyKind.REDUCE;
    Long fixedMs = duration ? profile.goal().durationMs() : null;
    Double fixedMeters = duration ? null : profile.goal().distanceMeters();
    Goal first =
        duration
            ? new Goal(
                Axis.DURATION,
                fixedMs,
                JourneyLadder.floorTo(Vdot.distanceFor(vdot, fixedMs) * ratio, 10),
                null,
                null,
                null)
            : new Goal(
                Axis.DISTANCE,
                null,
                fixedMeters,
                (long) JourneyLadder.ceilTo(Vdot.durationFor(vdot, fixedMeters) / ratio, 1000),
                null,
                null);
    double center =
        duration
            ? fixedMs.doubleValue() / first.distanceMeters()
            : first.targetTimeMs().doubleValue() / fixedMeters;
    var pace = new PaceRange(center - 15, center + 15);
    var plan =
        JourneyLadder.create(
            new JourneyLadder.Input(kind, profile.axis(), fixedMs, fixedMeters, first, null, pace));
    UUID change = StageIds.profileChange(b.ladder().id(), profile);
    Instant at = APPLIED.plus(Duration.ofDays(1));
    return new StageLadderCreate(
        StageIds.ladder(b.account().userId(), change),
        UUID.randomUUID(),
        2,
        profile.axis(),
        kind,
        fixedMs,
        fixedMeters,
        null,
        null,
        plan.journeyGoal(),
        false,
        StageLadderCreate.Source.GOAL_CHANGE,
        b.ladder().id(),
        null,
        null,
        change,
        profile,
        b.assessmentRun(),
        b.measurement().id(),
        1,
        first,
        plan.startVdot(),
        plan.firstGap(),
        pace,
        plan.maxStageNumber(),
        StageRules.VERSION,
        at,
        at);
  }
}
