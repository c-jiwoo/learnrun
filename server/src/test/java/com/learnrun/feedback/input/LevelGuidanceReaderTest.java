package com.learnrun.feedback.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.run.FixedTimeDistanceMeasurement;
import com.learnrun.run.LevelGuidanceKind;
import com.learnrun.run.Report;
import com.learnrun.run.RunSamples;
import com.learnrun.run.TargetDistanceMeasurement;
import com.learnrun.run.Tracking;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.rule.JourneyLadder;
import com.learnrun.stage.rule.StageRules;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T118: 결과 수준 안내 근거를 앱 ResultLevelRule.basisOf와 같은 값으로 고르고, 안내 단계 목표는 저장 여정을 다시 풀어 얻는다. */
class LevelGuidanceReaderTest {
  private static final Instant AT = Instant.parse("2026-11-02T03:00:00Z");
  private static final PaceRange PACE = new PaceRange(360, 390);
  private static final Tracking TRACKING =
      RunSamples.tracking(RunSamples.STARTED_AT.plusSeconds(1800), true);

  @Test
  void 늘리기는_고정_시간_안_거리와_안내_단계_목표_거리를_담는다() {
    StageLadderCreate ladder =
        ladder(
            new JourneyLadder.Input(
                JourneyKind.EXTEND,
                Axis.DURATION,
                1_800_000L,
                null,
                new Goal(Axis.DURATION, 1_800_000L, 3_970.0, null, null, null),
                new Goal(Axis.DURATION, 1_800_000L, 5_000.0, null, null, null),
                PACE));
    Goal goal = JourneyLadder.step(StageRules.plan(ladder), 5).maintenanceGoal();
    Report report =
        RunSamples.report()
            .withFixedTimeDistanceMeasurement(
                new FixedTimeDistanceMeasurement(1_800_000L, 4_321.0, AT, AT, "report-1.6.0"));

    FeedbackInput.LevelGuidance level =
        LevelGuidanceReader.withBasis(bare(5), ladder, TRACKING, report);

    assertTrue(level.explainable());
    assertEquals(JourneyKind.EXTEND, level.journeyKind());
    assertEquals(4_321.0, level.todayDistanceMeters());
    assertNull(level.todayDurationMs());
    assertEquals(1_800_000L, level.stageGoalDurationMs());
    assertEquals(goal.distanceMeters(), level.stageGoalDistanceMeters());
  }

  @Test
  void 고정_시간이_다른_측정이면_근거_없이_단계만_남긴다() {
    StageLadderCreate ladder =
        ladder(
            new JourneyLadder.Input(
                JourneyKind.EXTEND,
                Axis.DURATION,
                1_800_000L,
                null,
                new Goal(Axis.DURATION, 1_800_000L, 3_970.0, null, null, null),
                new Goal(Axis.DURATION, 1_800_000L, 5_000.0, null, null, null),
                PACE));
    Report report =
        RunSamples.report()
            .withFixedTimeDistanceMeasurement(
                new FixedTimeDistanceMeasurement(1_200_000L, 3_000.0, AT, AT, "report-1.6.0"));

    FeedbackInput.LevelGuidance level =
        LevelGuidanceReader.withBasis(bare(5), ladder, TRACKING, report);

    assertFalse(level.explainable());
    assertEquals(5, level.stageNumber());
    assertNull(level.journeyKind());
  }

  @Test
  void 줄이기는_목표_거리_기록과_안내_단계_목표_기록을_담는다() {
    StageLadderCreate ladder =
        ladder(
            new JourneyLadder.Input(
                JourneyKind.REDUCE,
                Axis.DISTANCE,
                null,
                5_000.0,
                new Goal(Axis.DISTANCE, null, 5_000.0, 2_100_000L, null, null),
                new Goal(Axis.DISTANCE, null, 5_000.0, 1_680_000L, null, null),
                PACE));
    Goal goal = JourneyLadder.step(StageRules.plan(ladder), 4).maintenanceGoal();
    Report report =
        RunSamples.report()
            .withTargetDistanceMeasurement(
                new TargetDistanceMeasurement(5_000.0, 1_900_000L, AT, AT, "report-1.6.0"));

    FeedbackInput.LevelGuidance level =
        LevelGuidanceReader.withBasis(bare(4), ladder, TRACKING, report);

    assertTrue(level.explainable());
    assertEquals(1_900_000L, level.todayDurationMs());
    assertEquals(5_000.0, level.stageGoalDistanceMeters());
    assertEquals(goal.targetTimeMs(), level.stageGoalTargetTimeMs());
  }

  @Test
  void 시간_버티기는_최대_연속_이동_시간을_담는다() {
    StageLadderCreate ladder =
        ladder(
            new JourneyLadder.Input(
                JourneyKind.HOLD,
                Axis.DURATION,
                1_800_000L,
                null,
                new Goal(Axis.DURATION, 600_000L, null, null, null, null),
                new Goal(Axis.DURATION, 1_800_000L, null, null, null, null),
                PACE));
    Goal goal = JourneyLadder.step(StageRules.plan(ladder), 3).maintenanceGoal();

    FeedbackInput.LevelGuidance level =
        LevelGuidanceReader.withBasis(
            bare(3), ladder, TRACKING.withMaxContinuousMovingMs(1_500_000L), RunSamples.report());

    assertTrue(level.explainable());
    assertEquals(1_500_000L, level.todayDurationMs());
    assertEquals(goal.durationMs(), level.stageGoalDurationMs());
  }

  @Test
  void 여정에_없는_단계면_근거를_만들지_않는다() {
    StageLadderCreate ladder =
        ladder(
            new JourneyLadder.Input(
                JourneyKind.HOLD,
                Axis.DURATION,
                1_800_000L,
                null,
                new Goal(Axis.DURATION, 600_000L, null, null, null, null),
                new Goal(Axis.DURATION, 1_800_000L, null, null, null, null),
                PACE));

    FeedbackInput.LevelGuidance level =
        LevelGuidanceReader.withBasis(
            bare(31), ladder, TRACKING.withMaxContinuousMovingMs(1_500_000L), RunSamples.report());

    assertFalse(level.explainable());
  }

  private static FeedbackInput.LevelGuidance bare(int stage) {
    return FeedbackInput.LevelGuidance.withoutBasis(LevelGuidanceKind.CAN_CLEAR_HIGHER, stage);
  }

  // 여정 계산 결과를 그대로 저장한 사다리.
  private static StageLadderCreate ladder(JourneyLadder.Input input) {
    JourneyLadder.Plan plan = JourneyLadder.create(input);
    return new StageLadderCreate(
        UUID.randomUUID(),
        UUID.randomUUID(),
        1,
        plan.axis(),
        plan.kind(),
        plan.fixedDurationMs(),
        plan.targetDistanceMeters(),
        null,
        null,
        plan.journeyGoal(),
        false,
        StageLadderCreate.Source.FIRST_ASSESSMENT,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        1,
        plan.firstStageGoal(),
        plan.startVdot(),
        plan.firstGap(),
        plan.firstPaceRange(),
        plan.maxStageNumber(),
        "stage-2.0.0",
        AT,
        AT);
  }
}
