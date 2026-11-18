package com.learnrun.stage.rule;

import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.JourneyKind;
import java.util.Objects;
import java.util.function.DoublePredicate;

/**
 * stage-2.0.0 여정 칸 계산(FR-007·010, research §13). 앱 {@code
 * LadderCalculator.create(JourneyLadderInput)}·{@code stepAt(JourneyLadderPlan)}을 같은 연산 순서로 옮겨 서버가
 * 단계 수·첫 칸·단계 목표를 다시 풀어 앱 값과 비교한다.
 *
 * <ul>
 *   <li>EXTEND: 시간 고정. 목표는 {@code Goal(DURATION, 고정 시간, 목표 거리)}.
 *   <li>REDUCE: 거리 고정. 목표는 {@code Goal(DISTANCE, 고정 거리, 목표 기록)}.
 *   <li>HOLD: 쉬지 않고 채울 시간 또는 거리만 담는다.
 * </ul>
 */
public final class JourneyLadder {
  /** FR-007 감쇠 비 q = (1/3)^(1/29). 30단계면 첫 칸이 마지막 칸의 3배다. */
  public static final double GAP_DECAY = Math.pow(1.0 / 3.0, 1.0 / 29.0);

  public static final int MAX_STAGES = 30;
  public static final long MIN_DURATION_MS = 60_000;
  public static final long MAX_DURATION_MS = 14_400_000;
  public static final double MIN_DISTANCE_METERS = 100;
  public static final double MAX_DISTANCE_METERS = 42_195;
  static final long MIN_RECORD_MS = 1_000;
  static final double HOLD_FIRST_GAP_MAX = 0.10;
  static final double HOLD_GAP_MIN = 0.01;
  static final double HOLD_GAP_MIN_DURATION_MS = 15_000;
  static final double HOLD_GAP_MIN_DISTANCE_METERS = 30;
  static final double VDOT_FIRST_GAP_MAX = 1.0;
  static final double VDOT_GAP_MIN = 0.3;
  static final double DISTANCE_ROUNDING_METERS = 10;
  static final double TIME_ROUNDING_MS = 1_000;
  static final double PACE_FLOOR_SEC_PER_KM = 1.0;
  private static final double TOLERANCE = Vdot.TOLERANCE;
  private static final int BISECTION_STEPS = 400;

  private JourneyLadder() {}

  /** 여정 계산 입력. {@code journeyGoal}이 null이면 EXTEND·REDUCE의 최종 목표 없음이다. HOLD는 반드시 있다. */
  public record Input(
      JourneyKind kind,
      Axis axis,
      Long fixedDurationMs,
      Double targetDistanceMeters,
      Goal firstStageGoal,
      Goal journeyGoal,
      PaceRange firstPaceRange) {}

  /** 다시 푼 여정 값. 사다리의 같은 이름 필드와 1:1로 비교한다. */
  public record Plan(
      JourneyKind kind,
      Axis axis,
      Long fixedDurationMs,
      Double targetDistanceMeters,
      Goal firstStageGoal,
      Goal journeyGoal,
      Double startVdot,
      double firstGap,
      int maxStageNumber,
      PaceRange firstPaceRange) {}

  /** 30단계와 첫 칸 상한으로도 여정 목표에 닿지 않는다. 사용자가 중간 목표를 골라야 한다(FR-010). */
  public static final class UnreachableException extends IllegalArgumentException {
    UnreachableException(String message) {
      super(message);
    }
  }

  /**
   * FR-007 여정 생성. 입력이 규칙에 맞지 않으면 {@link IllegalArgumentException}, 닿지 않으면 {@link
   * UnreachableException}.
   */
  public static Plan create(Input input) {
    validate(input);
    return input.kind() == JourneyKind.HOLD ? createHold(input) : createScored(input);
  }

  /** 여정 n단계. 1단계는 1단계 목표, 마지막 단계는 여정 목표 그대로이며 그 사이만 칸 규칙으로 계산한다. 범위 밖이면 null. */
  public static StageRules.Step step(Plan plan, int n) {
    if (plan.maxStageNumber() < 1 || plan.maxStageNumber() > MAX_STAGES)
      throw new IllegalArgumentException("여정 단계 수가 범위 밖이에요.");
    if (!Double.isFinite(plan.firstGap()) || plan.firstGap() < 0)
      throw new IllegalArgumentException("여정 첫 칸이 올바르지 않아요.");
    if (plan.kind() != JourneyKind.HOLD
        && (plan.startVdot() == null || !Double.isFinite(plan.startVdot())))
      throw new IllegalArgumentException("늘리기·줄이기 여정에는 startVdot이 있어야 해요.");
    if (n < 1 || n > plan.maxStageNumber()) return null;
    Goal goal = goalAt(plan, n);
    boolean last = n == plan.maxStageNumber();
    return new StageRules.Step(
        n, goal, last ? null : goalAt(plan, n + 1), paceAt(plan, goal, n), last);
  }

  /** 늘리기는 고정 시간 안 목표 거리 10m 내림, 줄이기는 고정 거리 목표 기록 1초 올림. */
  public static Goal scoredGoal(
      JourneyKind kind, Long fixedDurationMs, Double fixedDistanceMeters, double vdot) {
    if (kind == JourneyKind.EXTEND) {
      long fixed = Objects.requireNonNull(fixedDurationMs);
      double distance = floorTo(Vdot.distanceFor(vdot, fixed), DISTANCE_ROUNDING_METERS);
      return new Goal(Axis.DURATION, fixed, distance, null, null, null);
    }
    double fixed = Objects.requireNonNull(fixedDistanceMeters);
    long record = (long) ceilTo(Vdot.durationFor(vdot, fixed), TIME_ROUNDING_MS);
    return new Goal(Axis.DISTANCE, null, fixed, record, null, null);
  }

  /** FR-010 상한 안에서 가장 어려운 목표. 늘리기 = 42.195km와 세계 기록 거리 미만의 10m 단위, 줄이기 = 세계 기록보다 느린 1초 단위. */
  public static Goal scoredLimit(JourneyKind kind, Long fixedDurationMs, Double fixedDistance) {
    if (kind == JourneyKind.EXTEND) {
      long fixed = Objects.requireNonNull(fixedDurationMs);
      double bound = WorldRecordLimit.maxDistanceMeters(fixed);
      double distance = floorTo(bound, DISTANCE_ROUNDING_METERS);
      if (bound - distance <= TOLERANCE) distance -= DISTANCE_ROUNDING_METERS;
      return new Goal(
          Axis.DURATION, fixed, Math.min(distance, MAX_DISTANCE_METERS), null, null, null);
    }
    double fixed = Objects.requireNonNull(fixedDistance);
    double bound = WorldRecordLimit.minRecordMs(fixed);
    double record = ceilTo(bound, TIME_ROUNDING_MS);
    if (record - bound <= TOLERANCE) record += TIME_ROUNDING_MS;
    return new Goal(Axis.DISTANCE, null, fixed, Math.max((long) record, MIN_RECORD_MS), null, null);
  }

  /** 늘리기는 거리가 길수록, 줄이기는 기록이 짧을수록 어렵다. */
  public static boolean isHarderOrEqual(JourneyKind kind, Goal goal, Goal other) {
    return kind == JourneyKind.EXTEND
        ? goal.distanceMeters() >= other.distanceMeters()
        : goal.targetTimeMs() <= other.targetTimeMs();
  }

  // 부동소수 오차로 경계값이 한 단위 밀리지 않도록 허용 오차만큼 보정해 내림·올림한다.
  public static double floorTo(double value, double unit) {
    return Math.floor(value / unit + TOLERANCE) * unit;
  }

  public static double ceilTo(double value, double unit) {
    return Math.ceil(value / unit - TOLERANCE) * unit;
  }

  private static void validate(Input input) {
    if (input.kind() == null || input.axis() == null || !input.kind().allows(input.axis()))
      throw new IllegalArgumentException("여정 종류와 축이 맞지 않아요.");
    if (input.firstPaceRange() == null || !input.firstPaceRange().violations().isEmpty())
      throw new IllegalArgumentException("1단계 페이스 범위가 올바르지 않아요.");
    if (input.axis() == Axis.DURATION) {
      Long fixed = input.fixedDurationMs();
      if (fixed == null || fixed < MIN_DURATION_MS || fixed > MAX_DURATION_MS)
        throw new IllegalArgumentException("고정 시간이 범위 밖이에요.");
      if (input.targetDistanceMeters() != null)
        throw new IllegalArgumentException("시간 고정 여정에는 고정 거리가 없어요.");
    } else {
      Double fixed = input.targetDistanceMeters();
      if (fixed == null
          || !Double.isFinite(fixed)
          || fixed < MIN_DISTANCE_METERS
          || fixed > MAX_DISTANCE_METERS) throw new IllegalArgumentException("고정 거리가 범위 밖이에요.");
      if (input.fixedDurationMs() != null)
        throw new IllegalArgumentException("거리 고정 여정에는 고정 시간이 없어요.");
    }
    Goal first = input.firstStageGoal();
    Goal goal = input.journeyGoal();
    if (first == null
        || first.axis() != input.axis()
        || (goal != null && goal.axis() != input.axis())
        || !first.violations().isEmpty()
        || (goal != null && !goal.violations().isEmpty()))
      throw new IllegalArgumentException("여정 목표가 축과 맞지 않아요.");
    switch (input.kind()) {
      case EXTEND -> {
        long fixed = input.fixedDurationMs();
        for (Goal it : goal == null ? new Goal[] {first} : new Goal[] {first, goal}) {
          if (!Objects.equals(it.durationMs(), fixed) || it.distanceMeters() == null)
            throw new IllegalArgumentException("늘리기 목표는 고정 시간과 목표 거리를 가져요.");
          if (it.distanceMeters() > MAX_DISTANCE_METERS
              || !WorldRecordLimit.distanceInRange(fixed, it.distanceMeters()))
            throw new IllegalArgumentException("늘리기 목표 거리가 FR-010 범위 밖이에요.");
        }
        if (goal != null && goal.distanceMeters() < first.distanceMeters())
          throw new IllegalArgumentException("여정 목표가 1단계보다 쉬워요.");
      }
      case REDUCE -> {
        double fixed = input.targetDistanceMeters();
        for (Goal it : goal == null ? new Goal[] {first} : new Goal[] {first, goal}) {
          if (!Objects.equals(it.distanceMeters(), fixed) || it.targetTimeMs() == null)
            throw new IllegalArgumentException("줄이기 목표는 고정 거리와 목표 기록을 가져요.");
          if (it.targetTimeMs() < MIN_RECORD_MS
              || !WorldRecordLimit.recordInRange(fixed, it.targetTimeMs()))
            throw new IllegalArgumentException("줄이기 목표 기록이 FR-010 범위 밖이에요.");
        }
        if (goal != null && goal.targetTimeMs() > first.targetTimeMs())
          throw new IllegalArgumentException("여정 목표가 1단계보다 쉬워요.");
      }
      case HOLD -> {
        if (goal == null) throw new IllegalArgumentException("버티기 여정에는 여정 목표가 있어야 해요.");
        if (first.targetTimeMs() != null || goal.targetTimeMs() != null)
          throw new IllegalArgumentException("버티기 목표에는 기록이 없어요.");
        if (input.axis() == Axis.DURATION
            && (first.distanceMeters() != null || goal.distanceMeters() != null))
          throw new IllegalArgumentException("시간 버티기 목표에는 거리가 없어요.");
        double start = holdValue(input.axis(), first);
        double end = holdValue(input.axis(), goal);
        double fixed =
            input.fixedDurationMs() != null
                ? input.fixedDurationMs().doubleValue()
                : input.targetDistanceMeters();
        if (!(start > 0 && start <= end && end <= fixed))
          throw new IllegalArgumentException("버티기는 1단계에서 고정값까지 늘어야 해요.");
      }
    }
  }

  private static Plan createHold(Input input) {
    Goal goal = input.journeyGoal();
    double start = holdValue(input.axis(), input.firstStageGoal());
    double end = holdValue(input.axis(), goal);
    double floor = holdFloor(input.axis());
    double q = GAP_DECAY;
    int stages = 0;
    double gap = 0;
    if (end - start <= TOLERANCE) {
      if (!goal.equals(input.firstStageGoal()))
        throw new IllegalArgumentException("한 단계 여정은 1단계에서 끝나야 해요.");
      stages = 1;
    } else {
      for (int n = MAX_STAGES; n >= 2; n--) {
        if (holdLast(start, n, 0, floor) > end + TOLERANCE) continue;
        if (holdLast(start, n, HOLD_FIRST_GAP_MAX, floor) < end - TOLERANCE)
          throw new UnreachableException("버티기 여정 목표에 30단계 안에 닿지 않아요.");
        int count = n;
        double solved = bisect(0, HOLD_FIRST_GAP_MAX, x -> holdLast(start, count, x, floor) >= end);
        if (solved * Math.pow(q, n - 2) >= HOLD_GAP_MIN - TOLERANCE) {
          stages = n;
          gap = solved;
          break;
        }
      }
    }
    // 남은 차이가 칸 하한보다 작아 어떤 단계 수로도 하한을 지킬 수 없으면 한 칸으로 여정 목표까지 간다.
    if (stages == 0) {
      stages = 2;
      gap = (end - start) / start;
    }
    return new Plan(
        input.kind(),
        input.axis(),
        input.fixedDurationMs(),
        input.targetDistanceMeters(),
        input.firstStageGoal(),
        goal,
        null,
        gap,
        stages,
        input.firstPaceRange());
  }

  private static Plan createScored(Input input) {
    Goal first = input.firstStageGoal();
    double startVdot = scoreOf(input.kind(), input.fixedDurationMs(), input, first);
    Goal target = input.journeyGoal();
    int stages;
    double gap;
    Goal goal;
    if (target != null) {
      double delta = scoreOf(input.kind(), input.fixedDurationMs(), input, target) - startVdot;
      double[] solved = solveScoredGaps(delta, first.equals(target));
      stages = (int) solved[0];
      gap = solved[1];
      goal = target;
    } else {
      gap = VDOT_FIRST_GAP_MAX;
      Goal limit = scoredLimit(input.kind(), input.fixedDurationMs(), input.targetDistanceMeters());
      if (isHarderOrEqual(input.kind(), first, limit)) {
        stages = 1;
        gap = 0;
        goal = first;
      } else {
        stages = MAX_STAGES;
        goal = first;
        for (int stage = 2; stage <= MAX_STAGES; stage++) {
          Goal raw =
              scoredGoal(
                  input.kind(),
                  input.fixedDurationMs(),
                  input.targetDistanceMeters(),
                  startVdot + gapSum(gap, stage));
          Goal capped = isHarderOrEqual(input.kind(), raw, limit) ? limit : raw;
          goal = capped;
          if (isHarderOrEqual(input.kind(), capped, limit)) {
            stages = stage;
            break;
          }
        }
      }
    }
    return new Plan(
        input.kind(),
        input.axis(),
        input.fixedDurationMs(),
        input.targetDistanceMeters(),
        first,
        goal,
        startVdot,
        gap,
        stages,
        input.firstPaceRange());
  }

  /** {@code Σ_{k=0}^{N−2} x·q^k = delta}의 등비합을 닫힌 식으로 풀고, 마지막 칸이 하한 이상인 가장 큰 N을 고른다. */
  private static double[] solveScoredGaps(double delta, boolean sameGoal) {
    if (delta < -TOLERANCE) throw new IllegalArgumentException("여정 목표가 1단계보다 쉬워요.");
    if (delta <= TOLERANCE) {
      if (!sameGoal) throw new IllegalArgumentException("한 단계 여정은 1단계에서 끝나야 해요.");
      return new double[] {1, 0};
    }
    double q = GAP_DECAY;
    for (int stages = MAX_STAGES; stages >= 2; stages--) {
      double gap = delta * (1.0 - q) / (1.0 - Math.pow(q, stages - 1));
      if (gap * Math.pow(q, stages - 2) >= VDOT_GAP_MIN - TOLERANCE) {
        if (gap > VDOT_FIRST_GAP_MAX + TOLERANCE)
          throw new UnreachableException("여정 목표에 30단계 안에 닿지 않아요.");
        return new double[] {stages, gap};
      }
    }
    // 목표 차이가 칸 하한보다 작으면 한 칸으로 여정 목표까지 간다.
    return new double[] {2, delta};
  }

  private static Goal goalAt(Plan plan, int n) {
    if (n == 1) return plan.firstStageGoal();
    if (n == plan.maxStageNumber()) return plan.journeyGoal();
    if (plan.kind() == JourneyKind.HOLD) {
      double start = holdValue(plan.axis(), plan.firstStageGoal());
      double value = holdLast(start, n, plan.firstGap(), holdFloor(plan.axis()));
      return plan.axis() == Axis.DURATION
          ? new Goal(Axis.DURATION, (long) floorTo(value, TIME_ROUNDING_MS), null, null, null, null)
          : new Goal(
              Axis.DISTANCE, null, floorTo(value, DISTANCE_ROUNDING_METERS), null, null, null);
    }
    return scoredGoal(
        plan.kind(),
        plan.fixedDurationMs(),
        plan.targetDistanceMeters(),
        plan.startVdot() + gapSum(plan.firstGap(), n));
  }

  /** FR-007 페이스 범위. HOLD는 1단계 범위, EXTEND는 고정 시간 ÷ 목표 거리, REDUCE는 목표 기록 ÷ 고정 거리를 중심으로 같은 폭을 둔다. */
  private static PaceRange paceAt(Plan plan, Goal goal, int n) {
    if (plan.kind() == JourneyKind.HOLD || n == 1) return plan.firstPaceRange();
    double center =
        plan.kind() == JourneyKind.EXTEND
            ? goal.durationMs().doubleValue() / goal.distanceMeters()
            : goal.targetTimeMs().doubleValue() / goal.distanceMeters();
    PaceRange first = plan.firstPaceRange();
    double halfWidth = (first.slowSecPerKm() - first.fastSecPerKm()) / 2.0;
    double fast = Math.max(PACE_FLOOR_SEC_PER_KM, center - halfWidth);
    return new PaceRange(fast, Math.max(fast, center + halfWidth));
  }

  /** 첫 칸부터 k−1개 칸의 VDOT 합. */
  private static double gapSum(double firstGap, int stage) {
    double q = GAP_DECAY;
    return firstGap * (1.0 - Math.pow(q, stage - 1)) / (1.0 - q);
  }

  private static double scoreOf(JourneyKind kind, Long fixedDurationMs, Input input, Goal goal) {
    return kind == JourneyKind.EXTEND
        ? Vdot.of(goal.distanceMeters(), fixedDurationMs.doubleValue())
        : Vdot.of(input.targetDistanceMeters(), goal.targetTimeMs().doubleValue());
  }

  /** 버티기 값 수열의 마지막 값. {@code v(k+1) = v(k) + max(v(k)·x·q^(k−1), 하한)}이며 반올림 전 값이다. */
  private static double holdLast(double start, int stages, double firstGap, double floor) {
    double q = GAP_DECAY;
    double value = start;
    for (int k = 0; k < stages - 1; k++)
      value += Math.max(value * firstGap * Math.pow(q, k), floor);
    return value;
  }

  private static double holdValue(Axis axis, Goal goal) {
    if (axis == Axis.DURATION) {
      if (goal.durationMs() == null) throw new IllegalArgumentException("시간 버티기 목표에는 시간이 있어야 해요.");
      return goal.durationMs().doubleValue();
    }
    if (goal.distanceMeters() == null)
      throw new IllegalArgumentException("거리 버티기 목표에는 거리가 있어야 해요.");
    return goal.distanceMeters();
  }

  private static double holdFloor(Axis axis) {
    return axis == Axis.DURATION ? HOLD_GAP_MIN_DURATION_MS : HOLD_GAP_MIN_DISTANCE_METERS;
  }

  /** {@code isHigh}가 low에서 거짓, high에서 참인 경계를 부동소수 한계까지 좁히고 high 쪽 값을 돌려준다. */
  private static double bisect(double low, double high, DoublePredicate isHigh) {
    double lo = low;
    double hi = high;
    for (int i = 0; i < BISECTION_STEPS; i++) {
      double mid = lo + (hi - lo) / 2.0;
      if (mid <= lo || mid >= hi) return hi;
      if (isHigh.test(mid)) hi = mid;
      else lo = mid;
    }
    return hi;
  }
}
