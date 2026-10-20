package com.learnrun.assessment;

import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.stage.FoundationPlan;
import com.learnrun.stage.FoundationSnapshot;
import com.learnrun.stage.FoundationSyncHook;
import com.learnrun.stage.LadderReservation;
import com.learnrun.stage.LadderReservationStatus;
import com.learnrun.stage.MeasurementResult;
import com.learnrun.stage.MeasurementType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
  // research R6 무효 사유 코드.
  static final Set<String> INVALID_REASONS =
      Set.of("PERMISSION_REVOKED", "POOR_GPS", "SHORT_MOVING_TIME", "SHORT_DISTANCE");

  @Override
  public void beforeSave(UUID userId, FoundationSnapshot before, FoundationPlan plan) {
    for (MeasurementResult m : plan.measurementInserts()) {
      checkFirstBeforeStage(before, m);
      checkInvalidReason(m);
    }
    checkOnePerStatus(plan, LadderReservationStatus.AWAITING_SELECTION);
    checkOnePerStatus(plan, LadderReservationStatus.RESERVED);
  }

  // 첫 측정은 첫 사다리(StageState)가 생기기 전에만 온다. 그 뒤는 재측정이다.
  private static void checkFirstBeforeStage(FoundationSnapshot before, MeasurementResult m) {
    if (m.type() == MeasurementType.FIRST && before.stage() != null) {
      throw reject(m.id(), "FIRST_AFTER_STAGE", "스테이지가 있으면 첫 측정이 아니라 재측정이에요.");
    }
  }

  // 유효·무효와 사유 유무의 조합은 001이 본다. 여기서는 무효 사유가 003 코드인지만 본다.
  private static void checkInvalidReason(MeasurementResult m) {
    if (!m.valid() && !INVALID_REASONS.contains(m.invalidReason())) {
      throw reject(m.id(), "INVALID_REASON_MISMATCH", "알 수 없는 무효 사유예요.");
    }
  }

  // 사용자당 고르기 전 제안과 교체 예약은 하나씩이다(data-model 3절). 새 제안·새 선택은 앞선 것의 취소와 함께 와야 한다.
  private static void checkOnePerStatus(FoundationPlan plan, LadderReservationStatus status) {
    List<LadderReservation> same =
        plan.after().ladderReservations().values().stream()
            .filter(it -> it.status() == status)
            .toList();
    if (same.size() > 1) {
      throw reject(
          same.get(same.size() - 1).id(),
          "RESERVATION_TRANSITION_INVALID",
          "고르기 전 제안과 교체 예약은 하나씩만 둘 수 있어요.");
    }
  }

  static BusinessRuleException reject(UUID id, String code, String message) {
    Map<String, Object> details = new LinkedHashMap<>();
    details.put("id", id.toString());
    details.put("reason", code);
    return new BusinessRuleException(ErrorCodes.INVALID_TRANSITION, message, details);
  }
}
