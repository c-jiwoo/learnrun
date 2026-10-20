package com.learnrun.assessment;

import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.stage.FoundationPlan;
import com.learnrun.stage.FoundationSnapshot;
import com.learnrun.stage.FoundationSyncHook;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.stage.MeasurementType;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 003 측정 결과·사다리 예약 구조 검증(research R14). 001 {@code foundation:sync}가 전이 검증을 마친 뒤 저장 직전에 부른다. 추천 수치는
 * 다시 계산하지 않는다.
 *
 * <p>참조 run이 같은 사용자의 ASSESSMENT run인지는 001 {@code FoundationTransitions}가 {@code RUN_NOT_FOUND}로 먼저
 * 막으므로 여기서 다시 보지 않는다. 001이 막지 않는 003 규칙만 여기 둔다. 위반은 001 오류 형식의 422이고 {@code error.details.reason}에
 * 코드를 담는다.
 */
@Component
public class MeasurementValidationPolicy implements FoundationSyncHook {
  @Override
  public void beforeSave(UUID userId, FoundationSnapshot before, FoundationPlan plan) {
    for (MeasurementResult m : plan.measurementInserts()) {
      checkFirstBeforeStage(before, m);
    }
  }

  // 첫 측정은 첫 사다리(StageState)가 생기기 전에만 온다. 그 뒤는 재측정이다.
  private static void checkFirstBeforeStage(FoundationSnapshot before, MeasurementResult m) {
    if (m.type() == MeasurementType.FIRST && before.stage() != null) {
      throw reject(m.id(), "FIRST_AFTER_STAGE", "스테이지가 있으면 첫 측정이 아니라 재측정이에요.");
    }
  }

  static BusinessRuleException reject(UUID id, String code, String message) {
    Map<String, Object> details = new LinkedHashMap<>();
    details.put("id", id.toString());
    details.put("reason", code);
    return new BusinessRuleException(ErrorCodes.INVALID_TRANSITION, message, details);
  }
}
