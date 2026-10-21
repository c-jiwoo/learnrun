package com.learnrun.onboarding;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * T060: 체중 목표 규칙(002 FR-009~012, research R13). 공용 표 표본은 GoalInputPolicyTest가 돌리고, 여기서는 프로필
 * currentWeightKg 단독 검사와 여러 위반이 함께 나는 순서를 본다. 값은 30~200kg·0.1kg, 기간 4~24주(초안)다.
 */
class WeightGoalPolicyTest {
  private final GoalInputPolicy policy = new GoalInputPolicy();

  @Test
  @DisplayName("프로필 현재 체중은 30~200kg·0.1kg 단위만 받는다")
  void currentWeightRange() {
    assertNull(policy.currentWeight(30.0));
    assertNull(policy.currentWeight(200.0));
    assertNull(policy.currentWeight(69.8));
    assertEquals(
        new GoalViolation(GoalInputPolicy.WEIGHT_OUT_OF_RANGE, "currentWeightKg"),
        policy.currentWeight(29.9));
    assertEquals(
        new GoalViolation(GoalInputPolicy.WEIGHT_STEP_MISMATCH, "currentWeightKg"),
        policy.currentWeight(70.05));
  }

  @Test
  @DisplayName("현재 체중·목표 체중·기간이 모두 틀리면 그 순서로 모두 알린다")
  void reportsAllViolationsInOrder() {
    Goal goal = new Goal(Axis.WEIGHT, null, null, null, 25.0, 30);

    assertEquals(
        List.of(
            new GoalViolation(GoalInputPolicy.WEIGHT_OUT_OF_RANGE, "currentWeightKg"),
            new GoalViolation(GoalInputPolicy.WEIGHT_OUT_OF_RANGE, "goal.targetWeightKg"),
            new GoalViolation(GoalInputPolicy.PERIOD_OUT_OF_RANGE, "goal.periodWeeks")),
        policy.validate(Axis.WEIGHT, null, goal, 250.0));
  }

  @Test
  @DisplayName("현재 체중이 틀리면 목표 체중이 더 커도 비교하지 않는다")
  void skipsComparisonWhenCurrentInvalid() {
    Goal goal = new Goal(Axis.WEIGHT, null, null, null, 80.0, null);

    assertEquals(
        List.of(new GoalViolation(GoalInputPolicy.WEIGHT_STEP_MISMATCH, "currentWeightKg")),
        policy.validate(Axis.WEIGHT, null, goal, 70.05));
  }

  @Test
  @DisplayName("달리기 축은 현재 체중을 보지 않는다")
  void runningAxesIgnoreWeight() {
    Goal goal = new Goal(Axis.DURATION, 1_800_000L, null, null, null, null);

    assertEquals(List.of(), policy.validate(Axis.DURATION, null, goal, null));
  }
}
