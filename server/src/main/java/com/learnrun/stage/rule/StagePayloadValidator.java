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
