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

/**
 * Kotlin LadderCalculator·WeeklyPlanner·CompletionRule와 같은 순수 규칙. 새 사다리는 stage-2.0.0 여정({@link
 * JourneyLadder})만 만들고, 저장된 stage-1.x 사다리는 고정 폭 규칙({@link #clamp}·{@link #next}·{@link #maximum})으로
 * 읽기만 한다.
 */
public final class StageRules {
  /** 새 여정의 규칙 버전(research 머리말). */
  public static final String VERSION = "stage-2.0.0";

  /** 저장된 고정 폭 사다리의 규칙 버전. 새로 만들지 않는다. */
  public static final String LEGACY_VERSION = "stage-1.0.0";

  private StageRules() {}

  public static BusinessRuleException violation(String reason) {
    return new BusinessRuleException(
        "STAGE_RULE_VIOLATION", "스테이지 규칙과 맞지 않아요.", java.util.Map.of("reason", reason));
  }

  /** stage-1.x 사다리 전용. 고정 폭 규칙의 목표 범위로 자른다. */
  public static Goal clamp(Goal g) {
    if (g == null || g.axis() == null || g.axis() == Axis.WEIGHT) throw violation("STAGE_AXIS");
    try {
      return switch (g.axis()) {
        case DURATION ->
            g.withDurationMs(
                Math.max(60000, Math.min(JourneyLadder.MAX_DURATION_MS, g.durationMs())));
        case DISTANCE -> g.withDistanceMeters(Math.max(100, Math.min(42195, g.distanceMeters())));
        case RECORD -> g.withTargetTimeMs(Math.max(1000, g.targetTimeMs()));
        case WEIGHT -> throw violation("STAGE_AXIS");
      };
    } catch (NullPointerException e) {
      throw violation("GOAL_FIELDS");
    }
  }

  /** stage-1.x 사다리 전용. 시간 +2분, 거리 +0.3km, 기록 -1분. */
  public static Goal next(Goal g) {
    return switch (g.axis()) {
      case DURATION ->
          g.withDurationMs(Math.min(JourneyLadder.MAX_DURATION_MS, g.durationMs() + 120000));
      case DISTANCE -> g.withDistanceMeters(Math.min(42195, g.distanceMeters() + 300));
      case RECORD -> g.withTargetTimeMs(Math.max(1000, g.targetTimeMs() - 60000));
      case WEIGHT -> throw violation("STAGE_AXIS");
    };
  }

  /** stage-1.x 사다리 전용. 고정 폭으로 늘려 상한에 닿거나 30단계가 되는 마지막 번호. */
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

  /** stage-1.x 사다리(여정 필드 없음)인지. */
  public static boolean legacy(StageLadderCreate l) {
    return l.journeyId() == null;
  }

  /** 저장된 여정 값을 칸 계산 입력 그대로 옮긴다. 값이 맞는지는 생성 때 {@link StageRuleValidator}가 다시 풀어 확인했다. */
  public static JourneyLadder.Plan plan(StageLadderCreate l) {
    return new JourneyLadder.Plan(
        l.kind(),
        l.axis(),
        l.fixedDurationMs(),
        l.targetDistanceMeters(),
        l.firstStageGoal(),
        l.journeyGoal(),
        l.startVdot(),
        l.firstGap() == null ? Double.NaN : l.firstGap(),
        l.maxStageNumber(),
        l.firstPaceRange());
  }

  /** 같은 여정인지. 여정은 journeyId로, stage-1.x 사다리는 사다리 id로 본다. */
  public static boolean sameJourney(StageLadderCreate l, RunStart start) {
    return legacy(l)
        ? Objects.equals(start.ladderId(), l.id())
        : Objects.equals(start.journeyId(), l.journeyId())
            && Objects.equals(start.ladderId(), l.id());
  }

  public static Step step(StageLadderCreate l, int number) {
    if (!legacy(l)) {
      if (!VERSION.equals(l.ruleVersion()) || l.firstStageNumber() != 1)
        throw violation("RULE_VERSION_OR_MAXIMUM");
      try {
        return JourneyLadder.step(plan(l), number);
      } catch (IllegalArgumentException | NullPointerException e) {
        throw violation("RULE_VERSION_OR_MAXIMUM");
      }
    }
    if (!LEGACY_VERSION.equals(l.ruleVersion())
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
    if (frequency < 1 || frequency > 7) throw violation("WEEKLY_FREQUENCY");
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

  /** null은 추적 종료를 기다리는 상태다. tracking은 변경하지 않는다. */
  public static Boolean completed(RunStart start, Tracking t) {
    if (t == null || t.endedAt() == null) return null;
    if (start.kind() == RunKind.ASSESSMENT) return false;
    if (t.completed() != null) return t.completed();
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

  /**
   * 같은 사다리의 통과한 도전은 대상이 판정 시점 현재보다 높으면 그 대상까지 올린다. 출발 당시 현재와 달라도 되고 여러 단계를 건너뛸 수 있다 (2026-11-05).
   * 사다리 최고 스테이지를 넘는 대상은 {@link #step}이 걸러 낸다.
   */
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
        && target > startedStage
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
            sameJourney(ladder, start),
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
      PaceRange paceRange) {}

  /** 기록 도전 대상을 따로 주지 않으면 주간 기본 배치와 같은 current + 1을 대상으로 한다. */
  public static Target select(StageLadderCreate ladder, int current, RunKind kind, Integer lower) {
    return select(ladder, current, kind, lower, null);
  }

  /** 기록 도전은 현재보다 높고 사다리 최고 스테이지 이하인 대상을 고를 수 있다(2026-11-05). 목표·페이스는 대상 스테이지의 기록 유지 값이다. */
  public static Target select(
      StageLadderCreate ladder, int current, RunKind kind, Integer lower, Integer challengeTarget) {
    Step original = step(ladder, current);
    if (original == null) throw violation("SELECTION_STALE");
    boolean challenge = kind == RunKind.CHALLENGE;
    if (challenge && original.isMaxStage()) throw violation("CHALLENGE_UNAVAILABLE");
    if (!challenge && lower != null && (lower < ladder.firstStageNumber() || lower >= current))
      throw violation("SELECTION_STALE");
    // 앱(SelectionPolicy)·공용 사례와 같은 코드다. 도전이 아니면 대상을 읽지 않고, 이미 열린 대상은 오래된 선택,
    // 사다리 최고를 넘는 대상은 도전할 수 없는 대상이다.
    int goal = !challenge || challengeTarget == null ? current + 1 : challengeTarget;
    if (challenge && goal <= current) throw violation("SELECTION_STALE");
    if (challenge && (goal > ladder.maxStageNumber() || step(ladder, goal) == null))
      throw violation("CHALLENGE_UNAVAILABLE");
    int selected = challenge || lower == null ? current : lower;
    Step target = Objects.requireNonNull(step(ladder, challenge ? goal : selected));
    return new Target(
        kind,
        ladder.axis(),
        ladder.targetDistanceMeters(),
        current,
        selected,
        challenge ? goal : null,
        challenge ? target.maintenanceGoal() : null,
        target.maintenanceGoal(),
        target.paceRange());
  }
}
