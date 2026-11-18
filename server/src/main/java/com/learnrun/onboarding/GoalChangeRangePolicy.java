package com.learnrun.onboarding;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.FoundationPlan;
import com.learnrun.stage.FoundationSnapshot;
import com.learnrun.stage.FoundationSyncHook;
import com.learnrun.stage.GoalChange;
import com.learnrun.stage.GoalChangeField;
import com.learnrun.stage.GoalChangeStatus;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 목표 변경 예약의 새 목표 값 범위 검사(002 research R8, T094). 온보딩 뒤 목표를 바꾸는 경로는 {@code POST
 * /me/foundation:sync}의 목표 변경 예약뿐이라, 001 {@link FoundationSyncHook}으로 저장 직전에 {@link
 * GoalInputPolicy}를 부른다. 001 코드는 고치지 않는다.
 *
 * <p>새로 들어오는 PENDING GOAL 예약만 본다. 취소·적용 같은 상태 전이는 새 값을 바꾸지 않는다. 위반은 422이고 {@code error.details}에 예약
 * id, GoalValidationCode, 예약 안의 필드 경로(newValue.…)를 담는다.
 */
@Component
@RequiredArgsConstructor
public class GoalChangeRangePolicy implements FoundationSyncHook {
  private final GoalInputPolicy policy;
  private final ObjectMapper objectMapper;

  @Override
  public void beforeSave(UUID userId, FoundationSnapshot before, FoundationPlan plan) {
    for (GoalChange change : plan.goalChangeInserts()) {
      if (change.field() != GoalChangeField.GOAL || change.status() != GoalChangeStatus.PENDING) {
        continue;
      }
      Goal goal = readGoal(change);
      // 체중 목표는 즉시 patch로 바꾸고 예약을 만들지 않는다(FR-018 개정, 스테이지는 목표 없는 DURATION으로 해석). 현재 체중이 예약에 없어 검사하지
      // 않는다.
      if (goal.axis() == Axis.WEIGHT) {
        continue;
      }
      // 예약의 RECORD 목표 거리는 goal.distanceMeters다.
      Double targetDistance = goal.axis() == Axis.RECORD ? goal.distanceMeters() : null;
      List<GoalViolation> violations = policy.validate(goal.axis(), targetDistance, goal, null);
      if (!violations.isEmpty()) {
        throw reject(change.id(), violations.get(0));
      }
    }
  }

  // 001 FoundationPayloadValidator가 Goal 형식을 이미 검증했다.
  private Goal readGoal(GoalChange change) {
    try {
      return objectMapper.treeToValue(change.newValue(), Goal.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("검증된 GOAL 예약 값을 읽지 못했다", e);
    }
  }

  private static BusinessRuleException reject(UUID id, GoalViolation violation) {
    Map<String, Object> details = new LinkedHashMap<>();
    details.put("id", id.toString());
    details.put("code", violation.code());
    details.put("field", "newValue." + fieldInGoal(violation.field()));
    return new BusinessRuleException(violation.code(), "목표 범위를 다시 확인해 주세요.", details);
  }

  // 프로필 필드 경로(goal.durationMs, targetDistanceMeters)를 예약 Goal 안의 필드 이름으로 바꾼다.
  // RECORD 거리 누락(TARGET_DISTANCE_REQUIRED, field=targetDistanceMeters)은 001
  // FoundationPayloadValidator가 hook보다 먼저
  // 400으로 막아 예약 경로에서는 오지 않는다. 같은 규칙을 PATCH 경로(001 T156)도 쓰므로 변환은 남겨 둔다.
  private static String fieldInGoal(String profileField) {
    if (profileField.equals("targetDistanceMeters")) {
      return "distanceMeters";
    }
    return profileField.startsWith("goal.")
        ? profileField.substring("goal.".length())
        : profileField;
  }
}
