package com.learnrun.stage.rule;

import static org.junit.jupiter.api.Assertions.*;

import com.learnrun.run.*;
import com.learnrun.shared.model.*;
import com.learnrun.stage.RunKind;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 006 FR-038·039, 007 완료 저장 계약, 004 FR-011·025의 과거 기록 경로. */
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
  void intervalsWaitForStoredCompletionAndNeverUseTheirPassForPromotion() {
    var start = RunSamples.start(RunKind.INTERVAL);
    var tracking = RunSamples.tracking().withCompleted(null).withIntervals(List.of());
    assertNull(StageRules.completed(start, tracking));
    assertEquals(
        JudgementStatus.PENDING,
        StageRules.status(RunKind.INTERVAL, StageRules.completed(start, tracking), null));
    var summary =
        new IntervalSummary(
            IntervalVariant.DEFAULT,
            IntervalSource.USER_SELECTED,
            RunSamples.PACE,
            null,
            null,
            4,
            4,
            true,
            0.9,
            0.9,
            true,
            true,
            0,
            List.of(),
            null,
            "interval-1.0.0");
    var completed = tracking.withIntervalSummary(summary);
    assertTrue(StageRules.completed(start, completed));
    assertFalse(StageRules.completed(start, completed.withCompleted(false)));
    assertEquals(
        JudgementStatus.NOT_APPLICABLE,
        StageRules.status(RunKind.INTERVAL, true, RunSamples.report()));
    assertFalse(
        StageRules.promotes(RunKind.INTERVAL, JudgementStatus.NOT_APPLICABLE, true, 3, 3, 4));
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
