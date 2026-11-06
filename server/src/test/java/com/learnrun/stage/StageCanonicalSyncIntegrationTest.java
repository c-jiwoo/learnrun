package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.run.*;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.rule.StageRules;
import java.util.*;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.containers.PostgreSQLContainer;

class StageCanonicalSyncIntegrationTest extends StageApiTestSupport {
  @ServiceConnection
  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

  static {
    POSTGRES.start();
  }

  @Test
  void sameCanonicalTargetPreservesIndependentResultsBeforeAndAfterFoundationAck()
      throws Exception {
    var b = bootstrap();
    var judged = new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(30), true, true);
    var ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
    var immutable = start(b, RunKind.CHALLENGE);
    for (var id : ids) {
      assertRunApplied(b.account(), id, "start", immutable);
      assertRunApplied(b.account(), id, "tracking", tracking(true));
      assertRunApplied(b.account(), id, "report", report(true));
    }
    assertRunApplied(b.account(), ids.get(0), "judgement", judged);
    // 첫 승급 foundation ACK 전에도 별개 기기의 같은 목표 통과가 유실되면 안 된다.
    assertRunApplied(b.account(), ids.get(1), "judgement", judged);
    var step = StageRules.step(b.ladder(), 2);
    var promoted =
        b.stage()
            .withCurrentStageNumber(2)
            .withReachedAt(judged.finalizedAt())
            .withMaintenanceGoal(step.maintenanceGoal())
            .withChallengeGoal(step.challengeGoal())
            .withTargetPace(step.paceRange());
    var reply =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(2).withStage(promoted));
    assertEquals(200, reply.getResponse().getStatus(), json(reply).toString());
    assertRunApplied(b.account(), ids.get(2), "judgement", judged);
    assertEquals(
        "APPLIED",
        guideSync(b.account(), UUID.randomUUID(), guide(ids.toArray(UUID[]::new)))
            .at("/results/0/status")
            .asText());
    for (var id : ids) {
      var saved = jdbc.queryForMap("SELECT start_snapshot,judgement FROM runs WHERE id=?", id);
      assertEquals(
          readJson(objectMapper.writeValueAsString(immutable)),
          readJson(saved.get("start_snapshot").toString()));
      assertEquals(
          readJson(objectMapper.writeValueAsString(judged)),
          readJson(saved.get("judgement").toString()));
    }
    var third = StageRules.step(b.ladder(), 3);
    var invented =
        promoted
            .withCurrentStageNumber(3)
            .withMaintenanceGoal(third.maintenanceGoal())
            .withChallengeGoal(third.challengeGoal())
            .withTargetPace(third.paceRange());
    var rejected =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(3).withStage(invented));
    assertEquals(422, rejected.getResponse().getStatus(), json(rejected).toString());
    assertEquals("PROMOTION_NOT_JUDGED", json(rejected).at("/error/details/reason").asText());
  }

  @Test
  void challengeToHigherTargetPromotesInOneStepAndLateHigherPassStillApplies() throws Exception {
    var b = bootstrap();
    // 1에서 2 도전(A)과 4 도전(B)을 함께 출발한다.
    UUID next = UUID.randomUUID();
    UUID higher = UUID.randomUUID();
    UUID lower = UUID.randomUUID();
    assertRunApplied(b.account(), next, "start", challenge(b, 1, 2));
    assertRunApplied(b.account(), higher, "start", challenge(b, 1, 4));
    assertRunApplied(b.account(), lower, "start", challenge(b, 1, 3));
    for (var id : List.of(next, higher, lower)) {
      assertRunApplied(b.account(), id, "tracking", tracking(true));
      assertRunApplied(b.account(), id, "report", report(true));
    }

    // 판정 없이 여러 단계를 건너뛰는 승급은 받지 않는다.
    var noEvidence =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(2).withStage(stageAt(b, 4, RUN_END.plusSeconds(30))));
    assertEquals(422, noEvidence.getResponse().getStatus(), json(noEvidence).toString());
    assertEquals("PROMOTION_NOT_JUDGED", json(noEvidence).at("/error/details/reason").asText());

    var first = new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(30), true, true);
    assertRunApplied(b.account(), next, "judgement", first);
    var two =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(2).withStage(stageAt(b, 2, first.finalizedAt())));
    assertEquals(200, two.getResponse().getStatus(), json(two).toString());

    // 출발 당시 현재(1)와 달라도 판정 시점 현재(2)보다 높은 대상(4)까지 한 번에 오른다.
    var late = new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(60), true, true);
    assertRunApplied(b.account(), higher, "judgement", late);
    var four =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(3).withStage(stageAt(b, 4, late.finalizedAt())));
    assertEquals(200, four.getResponse().getStatus(), json(four).toString());

    // 판정 시점 현재 이하인 대상(3)의 통과는 결과만 남기고 단계를 바꾸지 않는다.
    assertRunApplied(
        b.account(),
        lower,
        "judgement",
        new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(90), false, true));
    var down =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(4).withStage(stageAt(b, 3, RUN_END.plusSeconds(90))));
    assertEquals(422, down.getResponse().getStatus(), json(down).toString());
    assertEquals("STAGE_NUMBER", json(down).at("/error/details/reason").asText());
    assertEquals(
        4,
        jdbc.queryForObject(
            "SELECT current_stage_number FROM stage_states WHERE user_id=?",
            Integer.class,
            b.account().userId()));
  }

  private RunStart challenge(Bootstrap b, int current, int target) {
    var selected = StageRules.select(b.ladder(), current, RunKind.CHALLENGE, null, target);
    return start(b, RunKind.CHALLENGE)
        .withCurrentStageNumber(current)
        .withSelectedStageNumber(current)
        .withChallengeStageNumber(target)
        .withChallengeGoal(selected.challengeGoal())
        .withTargetPace(selected.paceRange())
        .withGoalSnapshot(
            new GoalSnapshot(
                GoalSnapshotKind.STAGE, selected.goal(), b.ladder().id(), target, null, null));
  }

  private StageState stageAt(Bootstrap b, int number, java.time.Instant reachedAt) {
    var step = StageRules.step(b.ladder(), number);
    return b.stage()
        .withCurrentStageNumber(number)
        .withReachedAt(reachedAt)
        .withMaintenanceGoal(step.maintenanceGoal())
        .withChallengeGoal(step.challengeGoal())
        .withTargetPace(step.paceRange());
  }

  @Test
  @Disabled("[1.6.0-보류] 재측정 사다리 교체(RESERVED·이어 붙인 번호) 전제(001 T227에서 거절). 004 T139에서 여정 전환으로 다시 씀")
  void historicalSelectionPreservesResultButCannotAdvanceOrClaimCanonicalProgress()
      throws Exception {
    var draft = prepare(createAccount(), false);
    var recommended = new Goal(Axis.DURATION, 240000L, null, null, null, null);
    var easier = recommended.withDurationMs(120000L);
    var reservation = draft.reservation().withRecommendedFirstGoal(recommended);
    var awaiting =
        post(
            draft.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(0)
                .withMeasurements(List.of(draft.measurement()))
                .withLadderReservations(List.of(reservation)));
    assertEquals(200, awaiting.getResponse().getStatus());
    var ladder = draft.ladder().withFirstStageGoal(easier);
    assertEquals(
        "APPLIED",
        ladderSync(draft.account(), UUID.randomUUID(), ladder).at("/results/0/status").asText());
    var applied =
        FoundationSamples.applied(reservation, ladder.id(), 1, APPLIED)
            .withChoice(LadderChoice.EASIER)
            .withSelectedFirstGoal(easier);
    var stage =
        draft
            .stage()
            .withFirstStageGoal(easier)
            .withMaintenanceGoal(easier)
            .withChallengeGoal(StageRules.next(easier));
    var bound =
        post(
            draft.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(1)
                .withLadderReservations(List.of(applied))
                .withStage(stage));
    assertEquals(200, bound.getResponse().getStatus(), json(bound).toString());

    var historicalLadder = ladder.withFirstStageGoal(recommended);
    var historical =
        new Bootstrap(
            draft.account(),
            draft.assessmentRun(),
            draft.measurement(),
            reservation,
            historicalLadder,
            stage);
    UUID old = UUID.randomUUID();
    var oldStart = start(historical, RunKind.CHALLENGE);
    assertRunApplied(draft.account(), old, "start", oldStart);
    assertRunApplied(draft.account(), old, "tracking", tracking(true));
    assertRunApplied(draft.account(), old, "report", report(true));
    var judged = new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(30), true, true);
    assertRunApplied(draft.account(), old, "judgement", judged);

    var next = StageRules.step(ladder, 2);
    var forgedProgress =
        stage
            .withCurrentStageNumber(2)
            .withReachedAt(judged.finalizedAt())
            .withMaintenanceGoal(next.maintenanceGoal())
            .withChallengeGoal(next.challengeGoal())
            .withTargetPace(next.paceRange());
    var rejected =
        post(
            draft.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(2).withStage(forgedProgress));
    assertEquals(422, rejected.getResponse().getStatus(), json(rejected).toString());
    assertEquals("PROMOTION_EVIDENCE", json(rejected).at("/error/details/reason").asText());

    var canonical =
        new Bootstrap(
            draft.account(),
            draft.assessmentRun(),
            draft.measurement(),
            reservation,
            ladder,
            stage);
    UUID genuine = UUID.randomUUID();
    var genuineStart = start(canonical, RunKind.CHALLENGE);
    assertRunApplied(draft.account(), genuine, "start", genuineStart);
    assertRunApplied(draft.account(), genuine, "tracking", tracking(true));
    assertRunApplied(draft.account(), genuine, "report", report(true));
    assertRunApplied(draft.account(), genuine, "judgement", judged);
    var promoted =
        post(
            draft.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(2).withStage(forgedProgress));
    assertEquals(200, promoted.getResponse().getStatus(), json(promoted).toString());
    assertEquals(
        "APPLIED",
        guideSync(draft.account(), UUID.randomUUID(), guide(old, genuine))
            .at("/results/0/status")
            .asText());
    var saved = jdbc.queryForMap("SELECT start_snapshot,judgement FROM runs WHERE id=?", old);
    assertEquals(
        readJson(objectMapper.writeValueAsString(oldStart)),
        readJson(saved.get("start_snapshot").toString()));
    assertEquals(
        readJson(objectMapper.writeValueAsString(judged)),
        readJson(saved.get("judgement").toString()));

    // 정규 목표도, 같은 예약의 다른 선택도 아닌 임의 목표는 보존 예외에 들지 않는다.
    UUID invented = UUID.randomUUID();
    var invalid =
        start(historical, RunKind.CHALLENGE)
            .withChallengeGoal(recommended.withDurationMs(999000L))
            .withGoalSnapshot(
                new GoalSnapshot(
                    GoalSnapshotKind.STAGE,
                    recommended.withDurationMs(999000L),
                    ladder.id(),
                    2,
                    null,
                    null));
    assertRunApplied(draft.account(), invented, "start", invalid);
    assertRunApplied(draft.account(), invented, "tracking", tracking(true));
    assertRunApplied(draft.account(), invented, "report", report(true));
    assertEquals(
        "REJECTED",
        runSync(draft.account(), invented, "judgement", judged).at("/results/0/status").asText());
  }

  @Test
  @Disabled("[1.6.0-보류] 재측정 사다리 교체(RESERVED·이어 붙인 번호) 전제(001 T227에서 거절). 004 T139에서 여정 전환으로 다시 씀")
  void finalizedCanonicalResultSurvivesReplacementWithoutAdvancingIt() throws Exception {
    historicalCanonicalResult(false);
  }

  @Test
  @Disabled("[1.6.0-보류] 재측정 사다리 교체(RESERVED·이어 붙인 번호) 전제(001 T227에서 거절). 004 T139에서 여정 전환으로 다시 씀")
  void canonicalResultFinalizedAfterReplacementSurvivesWithoutAdvancingIt() throws Exception {
    historicalCanonicalResult(true);
  }

  @Test
  @Disabled("[1.6.0-보류] 재측정 사다리 교체(RESERVED·이어 붙인 번호) 전제(001 T227에서 거절). 004 T139에서 여정 전환으로 다시 씀")
  void renumberedUnsentReplacementPreservesItsCompletedChallenge() throws Exception {
    historicalCanonicalResult(false, true);
  }

  private void historicalCanonicalResult(boolean finalizeAfterReplacement) throws Exception {
    historicalCanonicalResult(finalizeAfterReplacement, false);
  }

  private void historicalCanonicalResult(boolean finalizeAfterReplacement, boolean descendant)
      throws Exception {
    var b = descendant ? divergentBootstrap() : bootstrap();
    UUID old = UUID.randomUUID();
    var historical =
        descendant
            ? new Bootstrap(
                b.account(),
                b.assessmentRun(),
                b.measurement(),
                b.reservation(),
                b.ladder().withFirstStageGoal(b.reservation().recommendedFirstGoal()),
                b.stage())
            : b;
    var original = start(historical, RunKind.CHALLENGE);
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
    var finalizedAt =
        finalizeAfterReplacement ? appliedAt.plusSeconds(30) : RUN_END.plusSeconds(30);
    var judged = new Judgement(JudgementStatus.PASSED, finalizedAt, true, true);
    assertRunApplied(b.account(), old, "start", original);
    assertRunApplied(b.account(), old, "tracking", tracking(true));
    assertRunApplied(b.account(), old, "report", report(true));
    assertRunApplied(b.account(), old, "judgement", judged);
    assertEquals(
        "APPLIED",
        guideSync(b.account(), UUID.randomUUID(), guide(old)).at("/results/0/status").asText());
    var saved = jdbc.queryForMap("SELECT start_snapshot,judgement FROM runs WHERE id=?", old);
    assertEquals(
        readJson(objectMapper.writeValueAsString(original)),
        readJson(saved.get("start_snapshot").toString()));
    assertEquals(
        readJson(objectMapper.writeValueAsString(judged)),
        readJson(saved.get("judgement").toString()));
    assertEquals(
        id,
        jdbc.queryForObject(
            "SELECT ladder_id FROM stage_states WHERE user_id=?",
            UUID.class,
            b.account().userId()));
    if (descendant) {
      var alternative = ladder.withFirstStageNumber(3).withMaxStageNumber(32);
      var target = StageRules.select(alternative, 3, RunKind.CHALLENGE, null);
      var startedAt = appliedAt.plusSeconds(1);
      var endedAt = startedAt.plusSeconds(1800);
      var immutable =
          original
              .withStartedAt(startedAt)
              .withLadderId(id)
              .withCurrentStageNumber(3)
              .withSelectedStageNumber(3)
              .withChallengeStageNumber(4)
              .withChallengeGoal(target.goal())
              .withTargetPace(target.paceRange())
              .withGoalSnapshot(
                  new GoalSnapshot(GoalSnapshotKind.STAGE, target.goal(), id, 4, null, null));
      UUID completed = UUID.randomUUID();
      var result = new Judgement(JudgementStatus.PASSED, endedAt.plusSeconds(30), true, true);
      assertRunApplied(b.account(), completed, "start", immutable);
      assertRunApplied(
          b.account(),
          completed,
          "tracking",
          tracking(true).withEndedAt(endedAt).withGoalCompletedAt(endedAt.minusSeconds(10)));
      assertRunApplied(b.account(), completed, "report", report(true));
      assertRunApplied(b.account(), completed, "judgement", result);
      assertEquals(
          "APPLIED",
          guideSync(b.account(), UUID.randomUUID(), guide(old, completed))
              .at("/results/0/status")
              .asText());
      var preserved =
          jdbc.queryForMap("SELECT start_snapshot,judgement FROM runs WHERE id=?", completed);
      assertEquals(
          readJson(objectMapper.writeValueAsString(immutable)),
          readJson(preserved.get("start_snapshot").toString()));
      assertEquals(
          readJson(objectMapper.writeValueAsString(result)),
          readJson(preserved.get("judgement").toString()));
    }
    var step = StageRules.step(ladder, 3);
    var forged =
        stage
            .withCurrentStageNumber(3)
            .withReachedAt(judged.finalizedAt().plusSeconds(120))
            .withMaintenanceGoal(step.maintenanceGoal())
            .withChallengeGoal(step.challengeGoal())
            .withTargetPace(step.paceRange());
    var rejected =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(4).withStage(forged));
    assertEquals(422, rejected.getResponse().getStatus(), json(rejected).toString());
    // 이전 사다리의 통과는 교체된 사다리의 승급 근거가 될 수 없다.
    assertEquals(
        2,
        jdbc.queryForObject(
            "SELECT current_stage_number FROM stage_states WHERE user_id=?",
            Integer.class,
            b.account().userId()));
  }

  private Bootstrap divergentBootstrap() throws Exception {
    var draft = prepare(createAccount(), false);
    var recommended = GOAL.withDurationMs(180000L);
    var reservation = draft.reservation().withRecommendedFirstGoal(recommended);
    assertEquals(
        200,
        post(
                draft.account(),
                "/api/v1/me/foundation:sync",
                FoundationSamples.mutation(0)
                    .withMeasurements(List.of(draft.measurement()))
                    .withLadderReservations(List.of(reservation)))
            .getResponse()
            .getStatus());
    assertEquals(
        "APPLIED",
        ladderSync(draft.account(), UUID.randomUUID(), draft.ladder())
            .at("/results/0/status")
            .asText());
    var applied =
        FoundationSamples.applied(reservation, draft.ladder().id(), 1, APPLIED)
            .withChoice(LadderChoice.EASIER)
            .withSelectedFirstGoal(GOAL);
    var reply =
        post(
            draft.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(1)
                .withStage(draft.stage())
                .withLadderReservations(List.of(applied)));
    assertEquals(200, reply.getResponse().getStatus(), json(reply).toString());
    return new Bootstrap(
        draft.account(),
        draft.assessmentRun(),
        draft.measurement(),
        reservation,
        draft.ladder(),
        draft.stage());
  }

  @lombok.SneakyThrows
  private com.fasterxml.jackson.databind.JsonNode readJson(String json) {
    return objectMapper.readTree(json);
  }
}
