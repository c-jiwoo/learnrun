package com.learnrun.onboarding;

import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.rule.WorldRecordLimit;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 목표 범위·단위 검사(002 FR-005~008, research R8·R9). 앱 GoalInputValidator와 같은 규칙이고 같은 표
 * (shared/onboarding/goal-input-cases.json)로 검증한다. 값은 research R13 초안이며 앱 OnboardingRules와 같다.
 *
 * <p>입력은 프로필 필드(axis·targetDistanceMeters·goal·currentWeightKg)다. WEIGHT 규칙(T065)은 앱과 같다. 체중 줄이기는
 * 프로필에 그대로 저장하고 스테이지에서는 시간 고정 30분으로 해석한다(2026-11-06, {@link
 * com.learnrun.shared.model.Axis#stageAxis()}).
 */
@Component
public class GoalInputPolicy {
  public static final String DURATION_OUT_OF_RANGE = "DURATION_OUT_OF_RANGE";
  public static final String DURATION_STEP_MISMATCH = "DURATION_STEP_MISMATCH";
  public static final String DISTANCE_OUT_OF_RANGE = "DISTANCE_OUT_OF_RANGE";
  public static final String DISTANCE_STEP_MISMATCH = "DISTANCE_STEP_MISMATCH";
  public static final String TARGET_DISTANCE_REQUIRED = "TARGET_DISTANCE_REQUIRED";
  public static final String TARGET_TIME_OUT_OF_RANGE = "TARGET_TIME_OUT_OF_RANGE";
  public static final String CURRENT_WEIGHT_REQUIRED = "CURRENT_WEIGHT_REQUIRED";
  public static final String WEIGHT_OUT_OF_RANGE = "WEIGHT_OUT_OF_RANGE";
  public static final String WEIGHT_STEP_MISMATCH = "WEIGHT_STEP_MISMATCH";
  public static final String TARGET_WEIGHT_NOT_LOWER = "TARGET_WEIGHT_NOT_LOWER";
  public static final String PERIOD_OUT_OF_RANGE = "PERIOD_OUT_OF_RANGE";

  private static final long MINUTE_MS = 60_000L;
  private static final int DURATION_MIN_MINUTES = 10;
  private static final int DURATION_MAX_MINUTES = 120;
  private static final int DURATION_STEP_MINUTES = 5;
  private static final Set<Double> DISTANCE_PRESETS_METERS =
      Set.of(1_000.0, 3_000.0, 5_000.0, 10_000.0, 21_097.5, 42_195.0);
  private static final double DISTANCE_MIN_METERS = 1_000.0;
  private static final double DISTANCE_MAX_METERS = 42_195.0;
  private static final double DISTANCE_STEP_METERS = 500.0;
  private static final int TARGET_TIME_MAX_SEC_PER_KM = 900;
  private static final double WEIGHT_MIN_KG = 30.0;
  private static final double WEIGHT_MAX_KG = 200.0;
  private static final double WEIGHT_STEP_KG = 0.1;
  private static final int PERIOD_MIN_WEEKS = 4;
  private static final int PERIOD_MAX_WEEKS = 24;

  /** WEIGHT 축이면 [currentWeightKg]가 필요하다. 달리기 축은 보지 않는다. */
  public List<GoalViolation> validate(
      @Nullable Axis axis,
      @Nullable Double targetDistanceMeters,
      @Nullable Goal goal,
      @Nullable Double currentWeightKg) {
    if (axis == null) {
      return List.of();
    }
    return switch (axis) {
      case DURATION -> durationGoal(goal);
      case DISTANCE -> distanceGoal(goal);
      case RECORD -> record(targetDistanceMeters, goal);
      case WEIGHT -> weight(goal, currentWeightKg);
    };
  }

  /** 프로필 currentWeightKg 단독 검사(30~200kg·0.1kg). */
  @Nullable
  public GoalViolation currentWeight(double kg) {
    return weightViolation(kg, "currentWeightKg");
  }

  @Nullable
  private static GoalViolation duration(@Nullable Long durationMs) {
    if (durationMs == null) {
      return null;
    }
    String field = "goal.durationMs";
    if (durationMs < DURATION_MIN_MINUTES * MINUTE_MS
        || durationMs > DURATION_MAX_MINUTES * MINUTE_MS) {
      return new GoalViolation(DURATION_OUT_OF_RANGE, field);
    }
    if (durationMs % MINUTE_MS != 0 || (durationMs / MINUTE_MS) % DURATION_STEP_MINUTES != 0) {
      return new GoalViolation(DURATION_STEP_MISMATCH, field);
    }
    return null;
  }

  /** 프리셋은 그대로 받고, 직접 입력은 범위 안의 0.5km 배수만 받는다. 반올림하지 않는다. */
  @Nullable
  private static GoalViolation distance(@Nullable Double meters, String field) {
    if (meters == null || DISTANCE_PRESETS_METERS.contains(meters)) {
      return null;
    }
    if (!Double.isFinite(meters) || meters < DISTANCE_MIN_METERS || meters > DISTANCE_MAX_METERS) {
      return new GoalViolation(DISTANCE_OUT_OF_RANGE, field);
    }
    double ratio = meters / DISTANCE_STEP_METERS;
    if (Math.abs(ratio - Math.round(ratio)) >= 1e-9) {
      return new GoalViolation(DISTANCE_STEP_MISMATCH, field);
    }
    return null;
  }

  private static List<GoalViolation> record(
      @Nullable Double targetDistanceMeters, @Nullable Goal goal) {
    String field = "targetDistanceMeters";
    if (targetDistanceMeters == null) {
      return List.of(new GoalViolation(TARGET_DISTANCE_REQUIRED, field));
    }
    GoalViolation distance = distance(targetDistanceMeters, field);
    // 목표 거리가 틀리면 1km당 기록 범위를 계산할 수 없다.
    if (distance != null) {
      return List.of(distance);
    }
    Long targetTimeMs = goal == null ? null : goal.targetTimeMs();
    if (targetTimeMs == null) {
      return List.of();
    }
    return optional(targetTime(targetDistanceMeters, targetTimeMs));
  }

  private static List<GoalViolation> durationGoal(@Nullable Goal goal) {
    if (goal == null) return List.of();
    GoalViolation duration = duration(goal.durationMs());
    if (duration != null) return List.of(duration);
    Double meters = goal.distanceMeters();
    if (meters == null) return List.of();
    long fixed = goal.durationMs() == null ? 1_800_000L : goal.durationMs();
    if (!Double.isFinite(meters)
        || meters <= 0
        || !WorldRecordLimit.distanceInRange(fixed, meters)) {
      return List.of(new GoalViolation(TARGET_TIME_OUT_OF_RANGE, "goal.distanceMeters"));
    }
    return List.of();
  }

  private static List<GoalViolation> distanceGoal(@Nullable Goal goal) {
    if (goal == null) return List.of();
    GoalViolation distance = distance(goal.distanceMeters(), "goal.distanceMeters");
    if (distance != null) return List.of(distance);
    if (goal.targetTimeMs() == null) return List.of();
    return optional(
        targetTime(
            goal.distanceMeters() == null ? 5_000.0 : goal.distanceMeters(), goal.targetTimeMs()));
  }

  @Nullable
  private static GoalViolation targetTime(double meters, long timeMs) {
    if (!WorldRecordLimit.recordInRange(meters, timeMs)
        || timeMs / meters > TARGET_TIME_MAX_SEC_PER_KM) {
      return new GoalViolation(TARGET_TIME_OUT_OF_RANGE, "goal.targetTimeMs");
    }
    return null;
  }

  /** 현재 체중은 꼭 받고, 목표 체중(현재보다 작아야 함)과 기간은 각각 비워 둘 수 있다. 위반은 모두 알린다. */
  private static List<GoalViolation> weight(@Nullable Goal goal, @Nullable Double currentWeightKg) {
    List<GoalViolation> violations = new ArrayList<>();
    GoalViolation current =
        currentWeightKg == null
            ? new GoalViolation(CURRENT_WEIGHT_REQUIRED, "currentWeightKg")
            : weightViolation(currentWeightKg, "currentWeightKg");
    if (current != null) {
      violations.add(current);
    }
    Double targetWeightKg = goal == null ? null : goal.targetWeightKg();
    if (targetWeightKg != null) {
      String field = "goal.targetWeightKg";
      GoalViolation target = weightViolation(targetWeightKg, field);
      // 현재 체중이 유효할 때만 목표 체중과 비교한다.
      if (target == null && current == null && targetWeightKg >= currentWeightKg) {
        target = new GoalViolation(TARGET_WEIGHT_NOT_LOWER, field);
      }
      if (target != null) {
        violations.add(target);
      }
    }
    Integer periodWeeks = goal == null ? null : goal.periodWeeks();
    if (periodWeeks != null && (periodWeeks < PERIOD_MIN_WEEKS || periodWeeks > PERIOD_MAX_WEEKS)) {
      violations.add(new GoalViolation(PERIOD_OUT_OF_RANGE, "goal.periodWeeks"));
    }
    return violations;
  }

  @Nullable
  private static GoalViolation weightViolation(double kg, String field) {
    if (kg < WEIGHT_MIN_KG || kg > WEIGHT_MAX_KG) {
      return new GoalViolation(WEIGHT_OUT_OF_RANGE, field);
    }
    double ratio = kg / WEIGHT_STEP_KG;
    if (Math.abs(ratio - Math.round(ratio)) >= 1e-9) {
      return new GoalViolation(WEIGHT_STEP_MISMATCH, field);
    }
    return null;
  }

  private static List<GoalViolation> optional(@Nullable GoalViolation violation) {
    return violation == null ? List.of() : List.of(violation);
  }
}
