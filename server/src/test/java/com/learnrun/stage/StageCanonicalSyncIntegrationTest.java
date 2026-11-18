package com.learnrun.stage;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.run.*;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.rule.StageRules;
import java.util.*;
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

  /**
   * stage-2.0.0은 측정 뒤 강도 선택지가 없어(FR-008) 같은 예약의 다른 선택 대신, 여정이 바뀐 뒤 이전 여정 기준으로 출발한 도전을 본다. 결과는 보존하지만
   * 승급을 주장할 수 없고 새 여정 진도의 근거도 되지 않는다. 새 여정의 정규 목표가 아닌 임의 목표도 승급 근거가 아니다.
   */
  @Test
  void staleJourneySelectionPreservesResultButCannotAdvanceOrClaimCanonicalProgress()
      throws Exception {
    var b = bootstrap();
    var s = reassessment(b, APPLIED.plusSeconds(30), 2);
    switchJourney(s, 3);
    var next = s.next();

    UUID stale = UUID.randomUUID();
    var staleStart = start(b, RunKind.CHALLENGE);
    assertRunApplied(b.account(), stale, "start", staleStart);
    assertRunApplied(b.account(), stale, "tracking", tracking(true));
    assertRunApplied(b.account(), stale, "report", report(true));
    var claim = new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(30), true, true);
    var claimed = runSync(b.account(), stale, "judgement", claim);
    assertEquals("REJECTED", claimed.at("/results/0/status").asText(), claimed.toString());
    assertEquals("PROMOTION_TARGET", claimed.at("/results/0/error/error/details/reason").asText());
    var judged = new Judgement(JudgementStatus.PASSED, RUN_END.plusSeconds(30), false, true);
    assertRunApplied(b.account(), stale, "judgement", judged);

    var forgedProgress = stageAt(next, 2, claim.finalizedAt());
    var rejected =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(4).withStage(forgedProgress));
    assertEquals(422, rejected.getResponse().getStatus(), json(rejected).toString());
    assertEquals("PROMOTION_NOT_JUDGED", json(rejected).at("/error/details/reason").asText());

    // 새 여정의 정규 목표가 아닌 임의 목표는 승급 근거가 되지 않는다.
    UUID invented = UUID.randomUUID();
    var arbitrary = new Goal(Axis.DURATION, FIXED_MS, 4500.0, null, null, null);
    var invalid =
        start(next, RunKind.CHALLENGE)
            .withChallengeGoal(arbitrary)
            .withGoalSnapshot(
                new GoalSnapshot(
                    GoalSnapshotKind.STAGE, arbitrary, next.ladder().id(), 2, null, null));
    assertRunApplied(b.account(), invented, "start", invalid);
    assertRunApplied(b.account(), invented, "tracking", tracking(true));
    assertRunApplied(b.account(), invented, "report", report(true));
    var inventedClaim = runSync(b.account(), invented, "judgement", claim);
    assertEquals("REJECTED", inventedClaim.at("/results/0/status").asText());
    assertEquals(
        "PROMOTION_SNAPSHOT", inventedClaim.at("/results/0/error/error/details/reason").asText());

    UUID genuine = UUID.randomUUID();
    assertRunApplied(b.account(), genuine, "start", start(next, RunKind.CHALLENGE));
    assertRunApplied(b.account(), genuine, "tracking", tracking(true));
    assertRunApplied(b.account(), genuine, "report", report(true));
    assertRunApplied(b.account(), genuine, "judgement", claim);
    var promoted =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(4).withStage(forgedProgress));
    assertEquals(200, promoted.getResponse().getStatus(), json(promoted).toString());
    assertEquals(
        "APPLIED",
        guideSync(b.account(), UUID.randomUUID(), guide(stale, genuine))
            .at("/results/0/status")
            .asText());
    var saved = jdbc.queryForMap("SELECT start_snapshot,judgement FROM runs WHERE id=?", stale);
    assertEquals(
        readJson(objectMapper.writeValueAsString(staleStart)),
        readJson(saved.get("start_snapshot").toString()));
    assertEquals(
        readJson(objectMapper.writeValueAsString(judged)),
        readJson(saved.get("judgement").toString()));
  }

  @Test
  void finalizedCanonicalResultSurvivesJourneySwitchWithoutAdvancingIt() throws Exception {
    previousJourneyResult(false, false);
  }

  @Test
  void canonicalResultFinalizedAfterJourneySwitchSurvivesWithoutAdvancingIt() throws Exception {
    previousJourneyResult(true, false);
  }

  /**
   * stage-2.0.0은 번호를 이어 붙이지 않아 교체 번호가 달라지는 경우가 없다. 대신 기기가 여정 전환을 올리기 전에 새 여정 도전을 먼저 끝내 올린 경우, 그 완료
   * 기록은 전환 뒤 판정으로 보존되고 새 여정 진도를 올린다.
   */
  @Test
  void unsentJourneySwitchPreservesItsCompletedChallenge() throws Exception {
    previousJourneyResult(false, true);
  }

  /**
   * 재측정 여정 전환 전에 출발한 이전 여정 도전의 정규 통과는 전환 앞이나 뒤에 확정돼도 보존한다. 그러나 이전 여정의 통과는 새 여정의 승급 근거가 될 수
   * 없다(FR-034).
   */
  private void previousJourneyResult(boolean finalizeAfterSwitch, boolean newJourneyRun)
      throws Exception {
    var b = bootstrap();
    UUID old = UUID.randomUUID();
    var original = start(b, RunKind.CHALLENGE);
    var appliedAt = RUN_END.plusSeconds(60);
    var s = reassessment(b, appliedAt, 2);
    var next = s.next();
    UUID completed = UUID.randomUUID();
    var startedAt = appliedAt.plusSeconds(1);
    var endedAt = startedAt.plus(java.time.Duration.ofMillis(FIXED_MS));
    var immutable = start(next, RunKind.CHALLENGE).withStartedAt(startedAt);
    if (newJourneyRun) {
      assertRunApplied(b.account(), completed, "start", immutable);
      assertRunApplied(
          b.account(),
          completed,
          "tracking",
          tracking(true).withEndedAt(endedAt).withGoalCompletedAt(endedAt.minusSeconds(10)));
      assertRunApplied(b.account(), completed, "report", report(true, endedAt));
    }
    switchJourney(s, 3);

    var finalizedAt = finalizeAfterSwitch ? appliedAt.plusSeconds(30) : RUN_END.plusSeconds(30);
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
        next.ladder().id(),
        jdbc.queryForObject(
            "SELECT ladder_id FROM stage_states WHERE user_id=?",
            UUID.class,
            b.account().userId()));
    int current = 1;
    if (newJourneyRun) {
      var result = new Judgement(JudgementStatus.PASSED, endedAt.plusSeconds(30), true, true);
      assertRunApplied(b.account(), completed, "judgement", result);
      var promoted =
          post(
              b.account(),
              "/api/v1/me/foundation:sync",
              FoundationSamples.mutation(4).withStage(stageAt(next, 2, result.finalizedAt())));
      assertEquals(200, promoted.getResponse().getStatus(), json(promoted).toString());
      current = 2;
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
    var forged = stageAt(next, current + 1, endedAt.plusSeconds(120));
    var rejected =
        post(
            b.account(),
            "/api/v1/me/foundation:sync",
            FoundationSamples.mutation(newJourneyRun ? 5 : 4).withStage(forged));
    assertEquals(422, rejected.getResponse().getStatus(), json(rejected).toString());
    // 이전 여정의 통과(대상 2)는 새 여정의 승급 근거가 될 수 없다.
    if (!newJourneyRun)
      assertEquals("PROMOTION_EVIDENCE", json(rejected).at("/error/details/reason").asText());
    assertEquals(
        current,
        jdbc.queryForObject(
            "SELECT current_stage_number FROM stage_states WHERE user_id=?",
            Integer.class,
            b.account().userId()));
  }

  @lombok.SneakyThrows
  private com.fasterxml.jackson.databind.JsonNode readJson(String json) {
    return objectMapper.readTree(json);
  }
}
