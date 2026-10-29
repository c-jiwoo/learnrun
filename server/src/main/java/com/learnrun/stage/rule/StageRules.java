package com.learnrun.stage.rule;

import com.learnrun.run.*;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.RunKind;
import com.learnrun.stage.ladder.StageLadderCreate;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Objects;
import java.util.stream.IntStream;

/** Kotlin LadderCalculator·WeeklyPlanner·CompletionRule와 같은 stage-1.0.0 순수 규칙. */
public final class StageRules {
  public static final String VERSION = "stage-1.0.0";

  private StageRules() {}

  public static BusinessRuleException violation(String reason) {
    return new BusinessRuleException(
        "STAGE_RULE_VIOLATION", "스테이지 규칙과 맞지 않아요.", java.util.Map.of("reason", reason));
  }

  public static Goal clamp(Goal g) {
    if (g == null || g.axis() == null || g.axis() == Axis.WEIGHT) throw violation("STAGE_AXIS");
    try {
      return switch (g.axis()) {
        case DURATION -> g.withDurationMs(Math.max(60000, Math.min(7200000, g.durationMs())));
        case DISTANCE -> g.withDistanceMeters(Math.max(100, Math.min(42195, g.distanceMeters())));
        case RECORD -> g.withTargetTimeMs(Math.max(1000, g.targetTimeMs()));
        case WEIGHT -> throw violation("STAGE_AXIS");
      };
    } catch (NullPointerException e) {
      throw violation("GOAL_FIELDS");
    }
  }

  public static Goal next(Goal g) {
    return switch (g.axis()) {
      case DURATION -> g.withDurationMs(Math.min(7200000, g.durationMs() + 120000));
      case DISTANCE -> g.withDistanceMeters(Math.min(42195, g.distanceMeters() + 300));
      case RECORD -> g.withTargetTimeMs(Math.max(1000, g.targetTimeMs() - 60000));
      case WEIGHT -> throw violation("STAGE_AXIS");
    };
  }

  public static int maximum(Goal first, int number) {
    Goal goal = clamp(first);
    if (number < 1) throw violation("FIRST_STAGE_NUMBER");
    for (int i = 0; i < 29; i++) {
      Goal next = next(goal);
      if (next.equals(goal)) return number;
      if (number == Integer.MAX_VALUE) throw violation("STAGE_OVERFLOW");
      number++;
      goal = next;
    }
    return number;
  }

  public record Step(
      int stageNumber,
      Goal maintenanceGoal,
      Goal challengeGoal,
      PaceRange paceRange,
      boolean isMaxStage) {}

  public static Step step(StageLadderCreate l, int number) {
    if (!VERSION.equals(l.ruleVersion())
        || maximum(l.firstStageGoal(), l.firstStageNumber()) != l.maxStageNumber())
      throw violation("RULE_VERSION_OR_MAXIMUM");
    if (number < l.firstStageNumber() || number > l.maxStageNumber()) return null;
    Goal goal = l.firstStageGoal();
    for (int i = l.firstStageNumber(); i < number; i++) goal = next(goal);
    PaceRange pace = l.firstPaceRange();
    if (l.axis() == Axis.RECORD && number != l.firstStageNumber()) {
      double center = (double) goal.targetTimeMs() / goal.distanceMeters();
      double half = (pace.slowSecPerKm() - pace.fastSecPerKm()) / 2;
      double fast = Math.max(1, center - half);
      pace = new PaceRange(fast, Math.max(fast, center + half));
    }
    return new Step(
        number,
        goal,
        number == l.maxStageNumber() ? null : next(goal),
        pace,
        number == l.maxStageNumber());
  }

  public static List<RunKind> slots(int frequency) {
    if (frequency < 2 || frequency > 5) throw violation("WEEKLY_FREQUENCY");
    return IntStream.range(0, frequency)
        .mapToObj(i -> i == frequency - 1 ? RunKind.CHALLENGE : RunKind.MAINTENANCE)
        .toList();
  }

  public static RunKind nextRun(int frequency, int completed) {
    return completed < frequency ? slots(frequency).get(completed) : RunKind.MAINTENANCE;
  }

  public static LocalDate week(Instant at, ZoneId zone) {
    return at.atZone(zone).toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
  }

  /** null은 007 완료 근거 또는 추적 종료를 기다리는 상태다. tracking은 변경하지 않는다. */
  public static Boolean completed(RunStart start, Tracking t) {
    if (t == null || t.endedAt() == null) return null;
    if (start.kind() == RunKind.ASSESSMENT) return false;
    if (t.completed() != null) return t.completed();
    if (start.kind() == RunKind.INTERVAL || t.intervals() != null || t.intervalSummary() != null) {
      return t.intervalSummary() == null ? null : t.intervalSummary().completed();
    }
    Goal goal = start.goalSnapshot().goal();
    if (goal == null) return false;
    return switch (goal.axis()) {
      case DURATION -> Boolean.TRUE.equals(t.durationGoalAchieved());
      case DISTANCE, RECORD -> t.distanceMeters() >= goal.distanceMeters();
      case WEIGHT -> false;
    };
  }

  public static JudgementStatus status(RunKind kind, Boolean completed, Report report) {
    if (completed == null || (kind == RunKind.CHALLENGE && report == null))
      return JudgementStatus.PENDING;
    if (kind != RunKind.CHALLENGE) return JudgementStatus.NOT_APPLICABLE;
    return completed && Boolean.TRUE.equals(report.passed())
        ? JudgementStatus.PASSED
        : JudgementStatus.FAILED;
  }

  public static boolean promotes(
      RunKind kind,
      JudgementStatus status,
      boolean sameLadder,
      int current,
      Integer startedStage,
      Integer target) {
    return kind == RunKind.CHALLENGE
        && status == JudgementStatus.PASSED
        && sameLadder
        && target != null
        && startedStage != null
        && (long) target == (long) startedStage + 1
        && target > current;
  }

  public record Decision(
      Judgement judgement,
      com.learnrun.stage.StageState state,
      java.util.Set<java.util.UUID> recognized,
      boolean stateChanged,
      boolean guideChanged) {}

  public static Decision judge(
      StageLadderCreate ladder,
      com.learnrun.stage.StageState state,
      java.util.Set<java.util.UUID> recognized,
      java.util.UUID runId,
      RunStart start,
      Tracking tracking,
      Report report,
      Judgement before,
      Instant now) {
    if (before.status() != JudgementStatus.PENDING
        || tracking == null
        || tracking.endedAt() == null) return new Decision(before, state, recognized, false, false);
    Boolean complete = completed(start, tracking);
    JudgementStatus status = status(start.kind(), complete, report);
    if (status == JudgementStatus.PENDING)
      return new Decision(before, state, recognized, false, false);
    boolean promotion =
        promotes(
            start.kind(),
            status,
            Objects.equals(start.ladderId(), ladder.id()),
            state.currentStageNumber(),
            start.currentStageNumber(),
            start.challengeStageNumber());
    Step promoted = promotion ? step(ladder, start.challengeStageNumber()) : null;
    promotion = promoted != null;
    var updated = state;
    if (promotion)
      updated =
          updated
              .withCurrentStageNumber(promoted.stageNumber())
              .withReachedAt(now)
              .withMaintenanceGoal(promoted.maintenanceGoal())
              .withChallengeGoal(promoted.challengeGoal())
              .withTargetPace(promoted.paceRange());
    var ids = new java.util.LinkedHashSet<>(recognized);
    boolean guideChanged = Boolean.TRUE.equals(complete) && ids.add(runId);
    if (state.belongingWeek().equals(start.belongingWeek()))
      updated = updated.withWeeklyCompletedRuns(ids.size());
    return new Decision(
        new Judgement(status, now, promotion, complete),
        updated,
        java.util.Collections.unmodifiableSet(ids),
        !updated.equals(state),
        guideChanged);
  }

  public record Target(
      RunKind kind,
      Axis axis,
      Double targetDistanceMeters,
      int currentStageNumber,
      int selectedStageNumber,
      Integer challengeStageNumber,
      Goal challengeGoal,
      Goal goal,
      PaceRange paceRange,
      String intervalStyle) {}

  public static Target select(
      StageLadderCreate ladder, int current, RunKind kind, Integer lower, boolean beginner) {
    Step original = step(ladder, current);
    if (original == null) throw violation("SELECTION_STALE");
    boolean challenge = kind == RunKind.CHALLENGE;
    if (challenge && original.isMaxStage()) throw violation("CHALLENGE_UNAVAILABLE");
    if (!challenge && lower != null && (lower < ladder.firstStageNumber() || lower >= current))
      throw violation("SELECTION_STALE");
    int selected = challenge || lower == null ? current : lower;
    Step target = Objects.requireNonNull(step(ladder, challenge ? current + 1 : selected));
    return new Target(
        kind,
        ladder.axis(),
        ladder.targetDistanceMeters(),
        current,
        selected,
        challenge ? current + 1 : null,
        challenge ? target.maintenanceGoal() : null,
        target.maintenanceGoal(),
        target.paceRange(),
        kind == RunKind.INTERVAL ? beginner ? "WALK_RUN" : "STANDARD" : null);
  }
}
