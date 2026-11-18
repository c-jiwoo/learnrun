package com.learnrun.feedback.input;

import com.learnrun.run.FixedTimeDistanceMeasurement;
import com.learnrun.run.LevelGuidance;
import com.learnrun.run.LevelGuidanceKind;
import com.learnrun.run.Report;
import com.learnrun.run.RunStart;
import com.learnrun.run.TargetDistanceMeasurement;
import com.learnrun.run.Tracking;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.ladder.StageLadder;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.rule.JourneyLadder;
import com.learnrun.stage.rule.StageRules;
import com.learnrun.stage.rule.StageStore;
import java.util.Objects;
import java.util.UUID;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * report의 결과 수준 안내(009 FR-044)에 004 ResultLevelRule이 본 근거를 붙인다(018 T118). 앱 {@code
 * ResultLevelRule.basisOf}와 같은 값을 고르고, 안내 단계의 유지 목표는 저장된 여정을 {@link JourneyLadder#step}으로 다시 풀어
 * 얻는다. 단계는 report 값을 그대로 쓰고 다시 정하지 않는다.
 */
@Component
public class LevelGuidanceReader {
  private final StageStore stages;

  public LevelGuidanceReader(StageStore stages) {
    this.stages = stages;
  }

  /** report에 수준 안내가 없으면 null. 여정·근거를 못 읽으면 단계만 담는다. */
  @Nullable
  public FeedbackInput.LevelGuidance read(
      UUID userId, RunStart start, Tracking tracking, @Nullable Report report) {
    LevelGuidance guidance =
        report == null || report.recommendation() == null
            ? null
            : report.recommendation().levelGuidance();
    if (guidance == null) {
      return null;
    }
    FeedbackInput.LevelGuidance bare =
        FeedbackInput.LevelGuidance.withoutBasis(guidance.kind(), guidance.stageNumber());
    if (guidance.kind() != LevelGuidanceKind.CAN_CLEAR_HIGHER
        || guidance.stageNumber() == null
        || start.ladderId() == null) {
      return bare;
    }
    StageLadder ladder = stages.ladder(userId, start.ladderId());
    if (ladder == null
        || StageRules.legacy(ladder.value())
        || ladder.value().kind() == null
        || !StageRules.sameJourney(ladder.value(), start)) {
      return bare;
    }
    return withBasis(bare, ladder.value(), tracking, report);
  }

  static FeedbackInput.LevelGuidance withBasis(
      FeedbackInput.LevelGuidance bare,
      StageLadderCreate ladder,
      Tracking tracking,
      Report report) {
    Goal goal;
    try {
      StageRules.Step step = JourneyLadder.step(StageRules.plan(ladder), bare.stageNumber());
      goal = step == null ? null : step.maintenanceGoal();
    } catch (IllegalArgumentException e) {
      // 검증에 실패한 저장 여정으로 근거를 만들지 않는다(앱 ResultLevelRule과 같다).
      return bare;
    }
    if (goal == null) {
      return bare;
    }
    JourneyKind kind = ladder.kind();
    Long todayMs = null;
    Double todayMeters = null;
    switch (kind) {
      case HOLD -> {
        if (ladder.axis() == Axis.DURATION) {
          todayMs = tracking.maxContinuousMovingMs();
        } else {
          todayMeters = tracking.maxContinuousDistanceMeters();
        }
      }
      case EXTEND -> {
        FixedTimeDistanceMeasurement measured = report.fixedTimeDistanceMeasurement();
        if (measured != null
            && Objects.equals(measured.fixedDurationMs(), ladder.fixedDurationMs())) {
          todayMeters = measured.distanceMeters();
        }
      }
      case REDUCE -> {
        TargetDistanceMeasurement measured = report.targetDistanceMeasurement();
        if (measured != null
            && Objects.equals(measured.targetDistanceMeters(), ladder.targetDistanceMeters())) {
          todayMs = measured.movingMs();
        }
      }
    }
    if (todayMs == null && todayMeters == null) {
      return bare;
    }
    return new FeedbackInput.LevelGuidance(
        bare.kind(),
        bare.stageNumber(),
        kind,
        todayMs,
        todayMeters,
        goal.durationMs(),
        goal.distanceMeters(),
        goal.targetTimeMs());
  }
}
