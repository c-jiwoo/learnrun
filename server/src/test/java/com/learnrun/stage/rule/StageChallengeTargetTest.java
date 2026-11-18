package com.learnrun.stage.rule;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.run.*;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.model.*;
import com.learnrun.stage.RunKind;
import com.learnrun.stage.StageState;
import com.learnrun.stage.ladder.StageLadderCreate;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 현재보다 높은 아무 스테이지를 고르는 기록 도전(2026-11-05, FR-012·FR-019·FR-020·FR-031). */
class StageChallengeTargetTest {
  private static final Instant EPOCH = Instant.parse("2026-10-19T00:00:00Z");
  private static final UUID LADDER = new UUID(0, 2);
  private static final Goal FIRST = new Goal(Axis.DURATION, 720000L, null, null, null, null);
  private static final StageLadderCreate L =
      new StageLadderCreate(
          LADDER,
          null,
          null,
          Axis.DURATION,
          null,
          null,
          null,
          null,
          null,
          null,
          false,
          StageLadderCreate.Source.FIRST_ASSESSMENT,
          null,
          new UUID(0, 4),
          null,
          null,
          null,
          null,
          new UUID(0, 3),
          1,
          FIRST,
          null,
          null,
          new PaceRange(345, 375),
          StageRules.maximum(FIRST, 1),
          StageRules.LEGACY_VERSION,
          EPOCH,
          EPOCH);

  @Test
  @DisplayName("기록 도전 대상을 주지 않으면 바로 다음 스테이지다")
  void defaultTargetIsNextStage() {
    var target = StageRules.select(L, 5, RunKind.CHALLENGE, null);
    assertEquals(6, target.challengeStageNumber());
    assertEquals(StageRules.step(L, 6).maintenanceGoal(), target.goal());
  }

  @Test
  @DisplayName("기록 도전은 사다리 최고 스테이지까지 고를 수 있고 목표는 대상의 기록 유지 목표다")
  void explicitTargetUsesTargetMaintenanceGoal() {
    var target = StageRules.select(L, 5, RunKind.CHALLENGE, null, 8);
    assertEquals(8, target.challengeStageNumber());
    assertEquals(5, target.selectedStageNumber());
    assertEquals(StageRules.step(L, 8).maintenanceGoal(), target.goal());
    assertEquals(StageRules.step(L, 8).maintenanceGoal(), target.challengeGoal());
    assertEquals(StageRules.step(L, 8).paceRange(), target.paceRange());
    assertEquals(
        L.maxStageNumber(),
        StageRules.select(L, 5, RunKind.CHALLENGE, null, L.maxStageNumber())
            .challengeStageNumber());

    // 앱 SelectionPolicy·공용 사례와 같은 오류 코드다.
    assertReason("SELECTION_STALE", () -> StageRules.select(L, 5, RunKind.CHALLENGE, null, 5));
    assertReason("SELECTION_STALE", () -> StageRules.select(L, 5, RunKind.CHALLENGE, null, 4));
    assertReason(
        "CHALLENGE_UNAVAILABLE",
        () -> StageRules.select(L, 5, RunKind.CHALLENGE, null, L.maxStageNumber() + 1));
    // 도전이 아닌 선택은 대상을 읽지 않는다.
    assertEquals(
        null, StageRules.select(L, 5, RunKind.MAINTENANCE, null, 8).challengeStageNumber());
  }

  @Test
  @DisplayName("통과한 도전은 판정 시점 현재보다 높은 대상까지만 올린다")
  void promotesOnlyAboveCurrent() {
    assertTrue(StageRules.promotes(RunKind.CHALLENGE, JudgementStatus.PASSED, true, 5, 5, 8));
    // 5에서 출발한 8 도전 중 6이 먼저 반영됐어도 8까지 오른다.
    assertTrue(StageRules.promotes(RunKind.CHALLENGE, JudgementStatus.PASSED, true, 6, 5, 8));
    assertFalse(StageRules.promotes(RunKind.CHALLENGE, JudgementStatus.PASSED, true, 8, 5, 8));
    assertFalse(StageRules.promotes(RunKind.CHALLENGE, JudgementStatus.PASSED, true, 9, 5, 8));
    assertFalse(StageRules.promotes(RunKind.CHALLENGE, JudgementStatus.FAILED, true, 5, 5, 8));
    assertFalse(StageRules.promotes(RunKind.CHALLENGE, JudgementStatus.PASSED, false, 5, 5, 8));
  }

  @Test
  @DisplayName("5에서 8 도전을 통과하면 8이 되고, 6이 먼저 반영돼도 늦은 8 통과로 8이 된다")
  void judgeJumpsAndAcceptsLateHigherTarget() {
    var jumped = judge(state(5), 101, 5, 8, true, EPOCH.plusSeconds(3600));
    assertTrue(jumped.judgement().promotionApplied());
    assertStage(jumped.state(), 8, EPOCH.plusSeconds(3600));

    var six = judge(state(5), 102, 5, 6, true, EPOCH.plusSeconds(1800)).state();
    assertStage(six, 6, EPOCH.plusSeconds(1800));
    var late = judge(six, 101, 5, 8, true, EPOCH.plusSeconds(3600));
    assertTrue(late.judgement().promotionApplied());
    assertStage(late.state(), 8, EPOCH.plusSeconds(3600));

    // 대상이 판정 시점 현재 이하면 무시하고, 실패는 승급하지 않는다.
    var ignored = judge(late.state(), 102, 5, 6, true, EPOCH.plusSeconds(5400));
    assertFalse(ignored.judgement().promotionApplied());
    assertStage(ignored.state(), 8, EPOCH.plusSeconds(3600));
    var failed = judge(state(5), 103, 5, 8, false, EPOCH.plusSeconds(3600));
    assertEquals(JudgementStatus.FAILED, failed.judgement().status());
    assertFalse(failed.judgement().promotionApplied());
    assertStage(failed.state(), 5, EPOCH);
  }

  private static StageRules.Decision judge(
      StageState state, long runId, int started, int target, boolean passed, Instant now) {
    var goal = StageRules.step(L, target);
    var start =
        RunSamples.start(RunKind.CHALLENGE)
            .withAxis(Axis.DURATION)
            .withLadderId(LADDER)
            .withTargetDistanceMeters(null)
            .withCurrentStageNumber(started)
            .withSelectedStageNumber(started)
            .withChallengeStageNumber(target)
            .withChallengeGoal(goal.maintenanceGoal())
            .withTargetPace(goal.paceRange())
            .withBelongingWeek(state.belongingWeek())
            .withGoalSnapshot(
                new GoalSnapshot(
                    GoalSnapshotKind.STAGE, goal.maintenanceGoal(), LADDER, target, null, null));
    return StageRules.judge(
        L,
        state,
        Set.of(),
        new UUID(0, runId),
        start,
        RunSamples.tracking().withCompleted(true),
        RunSamples.report().withPassed(passed),
        new Judgement(JudgementStatus.PENDING, null, false, null),
        now);
  }

  private static StageState state(int current) {
    var step = StageRules.step(L, current);
    return new StageState(
        current,
        EPOCH,
        Axis.DURATION,
        step.maintenanceGoal(),
        step.challengeGoal(),
        step.paceRange(),
        LADDER,
        1,
        FIRST,
        new UUID(0, 3),
        0,
        LocalDate.parse("2026-10-19"));
  }

  private static void assertStage(StageState state, int stage, Instant reachedAt) {
    var step = StageRules.step(L, stage);
    assertEquals(stage, state.currentStageNumber());
    assertEquals(reachedAt, state.reachedAt());
    assertEquals(step.maintenanceGoal(), state.maintenanceGoal());
    assertEquals(step.challengeGoal(), state.challengeGoal());
    assertEquals(step.paceRange(), state.targetPace());
  }

  private static void assertReason(String reason, Runnable block) {
    var e = assertThrows(BusinessRuleException.class, block::run);
    assertEquals(reason, e.getDetails().get("reason"));
  }
}
