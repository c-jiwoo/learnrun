package com.learnrun.stage.rule;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.run.*;
import com.learnrun.shared.model.*;
import com.learnrun.stage.RunKind;
import org.junit.jupiter.api.Test;

/** 006 FR-038·039, 004 FR-011·025의 과거 기록 경로. */
class StageCompletionRegressionTest {
  @Test
  void cumulativeDurationDoesNotCompleteAContinuousGoal() {
    var start =
        RunSamples.start()
            .withAxis(Axis.DURATION)
            .withGoalSnapshot(
                new GoalSnapshot(
                    GoalSnapshotKind.STAGE,
                    new Goal(Axis.DURATION, 1200000L, null, null, null, null),
                    RunSamples.LADDER_ID,
                    3,
                    null,
                    null));
    var tracking =
        RunSamples.tracking()
            .withCompleted(null)
            .withMovingMs(1200000)
            .withMaxContinuousMovingMs(600000L)
            .withDurationGoalAchieved(false);
    assertFalse(StageRules.completed(start, tracking));
    assertEquals(
        JudgementStatus.FAILED,
        StageRules.status(
            RunKind.CHALLENGE, StageRules.completed(start, tracking), RunSamples.report()));
    assertTrue(StageRules.completed(start, tracking.withDurationGoalAchieved(true)));
    assertTrue(StageRules.completed(start, tracking.withCompleted(true)));
  }

  @Test
  void distanceUsesFrozenRunGoalAndAssessmentRemainsExcluded() {
    var start = RunSamples.start();
    var tracking = RunSamples.tracking().withCompleted(null).withDistanceMeters(4999);
    assertFalse(StageRules.completed(start, tracking));
    assertTrue(StageRules.completed(start, tracking.withDistanceMeters(5000)));
    assertFalse(
        StageRules.completed(start.withKind(RunKind.ASSESSMENT), tracking.withCompleted(true)));
  }
}
