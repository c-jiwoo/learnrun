package com.learnrun.run.report;

import com.learnrun.run.FixedTimeDistanceMeasurement;
import com.learnrun.run.Report;
import com.learnrun.run.RunStart;
import com.learnrun.run.TargetDistanceMeasurement;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * 009 report 영역 값 사이 관계 검사(research 1절, data-model 1절). 서버는 판정을 다시 계산하지 않고 휴대폰이 보낸 비율·통과·실측 기록이 시작
 * 조건과 맞물리는지만 본다. 어긋나면 422 {@code INVALID_TRANSITION}, details {@code reason=REPORT_INCONSISTENT}·
 * {@code violations}다. 확정 값 변경은 {@link com.learnrun.run.RunPayloadValidator#checkReportChange}가 먼저
 * 막는다.
 *
 * <ul>
 *   <li>목표 페이스 없음(첫 측정·재측정): 비율·통과 모두 null.
 *   <li>비율 null(짧은 기록·판정 시간 0): 통과도 null.
 *   <li>비율과 통과가 모두 있으면 통과 = 비율 ≥ 0.70. RECORD 축 기록 도전은 공통 설정이 true일 때만 실측 기록과 목표 기록 조건도
 *       검사한다(FR-035). false일 때는 앱과 같이 비율만 검사한다.
 *   <li>{@value #DEPTH_GUARD_SINCE}부터는 깊이 가드(009 FR-003) 때문에 비율이 0.70 이상이어도 실패일 수 있다. 서버에는 가드를 다시
 *       계산할 1분 창이 없으므로, 이 버전부터는 통과일 때만 위 조건을 보고 실패는 받는다.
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

  /** 깊이 가드가 들어간 report 규칙 버전. 이 버전 이상이면 비율이 기준 이상이어도 실패를 받는다. */
  public static final String DEPTH_GUARD_SINCE = "report-1.1.0";

  /** 여정별 통과 조건이 들어간 report 규칙 버전. 이보다 낮으면 journeyKind가 있어도 이전 조건으로 본다. */
  public static final String JOURNEY_RULES_SINCE = "report-1.3.0";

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
    FixedTimeDistanceMeasurement fixed = report.fixedTimeDistanceMeasurement();
    Goal savedGoal = start.goalSnapshot() == null ? null : start.goalSnapshot().goal();
    if (fixed != null) {
      if (start.journeyKind() != JourneyKind.EXTEND)
        issues.add("fixedTimeDistanceMeasurement is only for EXTEND");
      if (savedGoal == null || !Objects.equals(savedGoal.durationMs(), fixed.fixedDurationMs())) {
        issues.add(
            "fixedTimeDistanceMeasurement.fixedDurationMs must equal goalSnapshot.goal.durationMs");
      }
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
    boolean failureAllowed = !passed && hasDepthGuard(report.ruleVersion());
    // 여정별 조건(늘리기 실측 거리, 줄이기 기록 유지)은 report-1.3.0부터다. journeyKind가 있어도 업데이트 전에 이전 규칙으로
    // 저장한 결과는 다시 판정하지 않고 이전 조건으로 본다.
    boolean journeyRules = atLeast(report.ruleVersion(), JOURNEY_RULES_SINCE);
    if (journeyRules
        && start.journeyKind() == JourneyKind.EXTEND
        && passed
        && (fixed == null
            || savedGoal == null
            || savedGoal.distanceMeters() == null
            || fixed.distanceMeters() + 1e-6 < savedGoal.distanceMeters())) {
      issues.add(
          "EXTEND passed requires fixedTimeDistanceMeasurement.distanceMeters >= goalSnapshot.goal.distanceMeters");
    }
    boolean reduce =
        journeyRules
            ? (start.journeyKind() == JourneyKind.REDUCE
                    || (start.journeyKind() == null && start.axis() == Axis.RECORD))
                && (start.kind() == RunKind.CHALLENGE || start.kind() == RunKind.MAINTENANCE)
            : isRecordChallenge(start);
    if (!reduce || !rules.recordChallengeRequiresTargetTime()) {
      if (passed != ratioPassed && !failureAllowed) {
        issues.add("payload.passed must equal inRangeTimeRatio >= " + PASS_RATIO);
      }
      return issues;
    }
    TargetDistanceMeasurement measured = report.targetDistanceMeasurement();
    Goal goal = journeyRules ? savedGoal : start.challengeGoal();
    Long targetTimeMs = goal == null ? null : goal.targetTimeMs();
    boolean timeMet =
        measured != null && (targetTimeMs == null || measured.movingMs() <= targetTimeMs);
    if (passed != (ratioPassed && timeMet) && !failureAllowed) {
      issues.add(
          "payload.passed must equal inRangeTimeRatio >= "
              + PASS_RATIO
              + " and targetDistanceMeasurement.movingMs <= goalSnapshot.goal.targetTimeMs");
    }
    return issues;
  }

  /** {@code report-MAJOR.MINOR.PATCH}가 {@link #DEPTH_GUARD_SINCE} 이상인지. 형식이 다르면 옛 규칙으로 본다. */
  static boolean hasDepthGuard(String ruleVersion) {
    return atLeast(ruleVersion, DEPTH_GUARD_SINCE);
  }

  private static boolean atLeast(String ruleVersion, String minimum) {
    int[] version = parse(ruleVersion);
    int[] since = parse(minimum);
    if (version == null) {
      return false;
    }
    for (int i = 0; i < 3; i++) {
      if (version[i] != since[i]) {
        return version[i] > since[i];
      }
    }
    return true;
  }

  private static int[] parse(String ruleVersion) {
    if (ruleVersion == null || !ruleVersion.matches("report-[0-9]+[.][0-9]+[.][0-9]+")) {
      return null;
    }
    String[] parts = ruleVersion.substring("report-".length()).split("[.]");
    return new int[] {
      Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2])
    };
  }

  private static boolean isRecordChallenge(RunStart start) {
    return start.kind() == RunKind.CHALLENGE && start.axis() == Axis.RECORD;
  }
}
