package com.learnrun.stage.rule;

import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.ladder.StageLadderCreate;
import com.learnrun.stage.weekly.WeeklyRunGuideUpsert;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.util.HashSet;

public final class StagePayloadValidator {
  private StagePayloadValidator() {}

  public static void ladder(StageLadderCreate v) {
    if (v == null
        || v.axis() == Axis.WEIGHT
        || v.firstStageNumber() < 1
        || v.maxStageNumber() < 1
        || !v.firstStageGoal().violations().isEmpty()
        || !v.firstPaceRange().violations().isEmpty()
        || v.firstStageGoal().axis() != v.axis())
      throw new ValidationException("사다리 값의 형식이 맞지 않아요.");
    journey(v);
    if (v.appliedProfileGoal() != null) {
      var p = v.appliedProfileGoal();
      if (p.axis() != v.axis()
          || (p.goal() != null && (!p.goal().violations().isEmpty() || p.goal().axis() != p.axis()))
          || (p.axis() == Axis.RECORD
              ? p.targetDistanceMeters() == null
                  || !Double.isFinite(p.targetDistanceMeters())
                  || p.targetDistanceMeters() <= 0
                  || (p.goal() != null
                      && !p.goal().distanceMeters().equals(p.targetDistanceMeters()))
              : p.targetDistanceMeters() != null))
        throw new ValidationException("적용한 프로필 목표의 형식이 맞지 않아요.");
    }
  }

  /**
   * 여정 필드 형식(stage-api 2.0.0). stage-1.x 사다리(journeyId = null)는 여정 필드가 모두 비고 이전 근거만 쓴다. 여정은
   * 번호·종류·여정 목표·첫 칸이 있어야 한다. 종류와 축 조합, 단계 수·첫 칸 재계산, 세계 기록 범위는 {@link StageRuleValidator}가 422로
   * 거절한다.
   */
  private static void journey(StageLadderCreate v) {
    if (v.journeyId() == null) {
      if (v.journeyIndex() != null
          || v.kind() != null
          || v.fixedDurationMs() != null
          || v.finalTargetDistanceMeters() != null
          || v.finalTargetRecordMs() != null
          || v.journeyGoal() != null
          || v.intermediateGoal()
          || v.previousLadderId() != null
          || v.startVdot() != null
          || v.firstGap() != null
          || v.source() == StageLadderCreate.Source.NEXT_JOURNEY
          || v.source() == StageLadderCreate.Source.LEGACY_RESET)
        throw new ValidationException("stage-1.x 사다리에는 여정 값을 넣을 수 없어요.");
      return;
    }
    if (v.journeyIndex() == null
        || v.journeyIndex() < 1
        || v.kind() == null
        || v.journeyGoal() == null
        || !v.journeyGoal().violations().isEmpty()
        || v.journeyGoal().axis() != v.axis()
        || v.firstGap() == null
        || !Double.isFinite(v.firstGap())
        || v.firstGap() < 0
        || (v.startVdot() != null && (!Double.isFinite(v.startVdot()) || v.startVdot() <= 0))
        || (v.fixedDurationMs() != null && v.fixedDurationMs() < 1)
        || (v.finalTargetDistanceMeters() != null
            && (!Double.isFinite(v.finalTargetDistanceMeters())
                || v.finalTargetDistanceMeters() <= 0))
        || (v.finalTargetRecordMs() != null && v.finalTargetRecordMs() < 1))
      throw new ValidationException("여정 값의 형식이 맞지 않아요.");
  }

  public static void guide(WeeklyRunGuideUpsert v) {
    if (v == null
        || v.weekStart().getDayOfWeek() != DayOfWeek.MONDAY
        || v.axis() == Axis.WEIGHT
        || v.weeklyFrequency() < 1
        || v.weeklyFrequency() > 7
        || v.slotKinds().size() != v.weeklyFrequency()
        || v.slotKinds().stream()
            .anyMatch(k -> k == null || k == com.learnrun.stage.RunKind.ASSESSMENT)
        || v.recognizedRunIds().stream().anyMatch(java.util.Objects::isNull)
        || new HashSet<>(v.recognizedRunIds()).size() != v.recognizedRunIds().size())
      throw new ValidationException("주간 안내 값의 형식이 맞지 않아요.");
    try {
      ZoneId.of(v.zoneId());
    } catch (RuntimeException e) {
      throw new ValidationException("시간대가 올바르지 않아요.");
    }
  }
}
