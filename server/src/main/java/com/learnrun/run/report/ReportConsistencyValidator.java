package com.learnrun.run.report;

import com.learnrun.run.Report;
import com.learnrun.run.RunStart;
import com.learnrun.run.TargetDistanceMeasurement;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.RunKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 009 report 영역 값 사이 관계 검사(research 1절, data-model 1절). 서버는 판정을 다시 계산하지 않고 휴대폰이 보낸 비율·통과·실측 기록이 시작
 * 조건과 맞물리는지만 본다. 어긋나면 422 {@code INVALID_TRANSITION}, details {@code reason=REPORT_INCONSISTENT}·
 * {@code violations}다. 확정 값 변경은 {@link com.learnrun.run.RunPayloadValidator#checkReportChange}가 먼저
 * 막는다.
 *
 * <ul>
 *   <li>인터벌: 통과는 007 빠른 구간 평균 달성률이라 비율과 비교하지 않는다(비율 null은 001 검사가 본다).
 *   <li>목표 페이스 없음(첫 측정·재측정): 비율·통과 모두 null.
 *   <li>비율 null(짧은 기록·판정 시간 0): 통과도 null.
 *   <li>비율과 통과가 모두 있으면 통과 = 비율 ≥ 0.70. RECORD 축 기록 도전은 공통 설정이 true일 때만 실측 기록과 목표 기록 조건도
 *       검사한다(FR-035). false일 때는 앱과 같이 비율만 검사한다.
 * </ul>
 *
 * 통과가 아직 null이면(판정 전 보충) 비율만 있어도 받는다.
 */
@Component
public class ReportConsistencyValidator {
  /**
   * research 13절 초안 값. {@code shared/rules/report-rules.json}의 {@code passRatio}와 같아야 하고
   * ReportRulesParityTest가 확인한다.
   */
  public static final double PASS_RATIO = 0.70;

  public static final String REASON = "REPORT_INCONSISTENT";

  private final ReportValidationRules rules;

  public ReportConsistencyValidator(ReportValidationRules rules) {
    this.rules = rules;
  }

  public void check(RunStart start, Report report) {
    List<String> violations = violations(start, report);
    if (!violations.isEmpty()) {
      Map<String, Object> details = new LinkedHashMap<>();
      details.put("reason", REASON);
      details.put("violations", List.copyOf(violations));
      throw new BusinessRuleException(
          ErrorCodes.INVALID_TRANSITION, "결과 값끼리 맞지 않아요. 다시 계산해서 보내 주세요.", details);
    }
  }

  private List<String> violations(RunStart start, Report report) {
    List<String> issues = new ArrayList<>();
    if (start.kind() == RunKind.INTERVAL) {
      return issues;
    }
    Double ratio = report.inRangeTimeRatio();
    Boolean passed = report.passed();
    if (start.targetPace() == null) {
      if (ratio != null) {
        issues.add("payload.inRangeTimeRatio must be null without start.targetPace");
      }
      if (passed != null) {
        issues.add("payload.passed must be null without start.targetPace");
      }
      return issues;
    }
    if (ratio == null) {
      if (passed != null) {
        issues.add("payload.passed must be null when inRangeTimeRatio is null");
      }
      return issues;
    }
    if (passed == null) {
      return issues;
    }
    boolean ratioPassed = ratio >= PASS_RATIO;
    if (!isRecordChallenge(start) || !rules.recordChallengeRequiresTargetTime()) {
      if (passed != ratioPassed) {
        issues.add("payload.passed must equal inRangeTimeRatio >= " + PASS_RATIO);
      }
      return issues;
    }
    TargetDistanceMeasurement measured = report.targetDistanceMeasurement();
    Goal goal = start.challengeGoal();
    Long targetTimeMs = goal == null ? null : goal.targetTimeMs();
    boolean timeMet =
        measured != null && (targetTimeMs == null || measured.movingMs() <= targetTimeMs);
    if (passed != (ratioPassed && timeMet)) {
      issues.add(
          "payload.passed must equal inRangeTimeRatio >= "
              + PASS_RATIO
              + " and targetDistanceMeasurement.movingMs <= start.challengeGoal.targetTimeMs");
    }
    return issues;
  }

  private static boolean isRecordChallenge(RunStart start) {
    return start.kind() == RunKind.CHALLENGE && start.axis() == Axis.RECORD;
  }
}
