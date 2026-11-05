package com.learnrun.feedback.weekly.summary;

import java.util.List;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 한 주 요약을 계산한다(FR-015, research R6). 횟수·거리·이동 시간은 리포트 대상 run 전부(짧은 보관 run·인터벌 포함)로 계산하고, 목표 달성은 004
 * 완료 수와 그 주 월요일 시점 빈도로 정한다. AI는 이 값을 입력으로 받기만 한다.
 */
@Component
public class WeeklySummaryCalculator {

  /**
   * @param runs 그 주 리포트 대상 run. 비어 있으면 리포트를 만들지 않으므로 부르지 않는다
   * @param guide 그 주 {@code weekly_run_guides} 행. 스테이지 상태가 없던 주는 null
   * @param previousRuns 지지난주 리포트 대상 run
   */
  public WeeklySummary calculate(
      List<WeeklyRun> runs, @Nullable WeeklyGuide guide, List<WeeklyRun> previousRuns) {
    if (runs.isEmpty()) {
      throw new IllegalArgumentException("대상 run이 없는 주는 요약하지 않는다");
    }
    return new WeeklySummary(
        runs.size(),
        distance(runs),
        moving(runs),
        goal(runs, guide),
        previousRuns.isEmpty()
            ? null
            : new WeeklySummary.Previous(
                previousRuns.size(), distance(previousRuns), moving(previousRuns)));
  }

  // 가이드 행이 없거나 대상 run이 모두 측정(첫 측정·재측정)이면 판정하지 않는다(spec Edge Cases).
  private static WeeklySummary.Goal goal(List<WeeklyRun> runs, @Nullable WeeklyGuide guide) {
    if (guide == null || runs.stream().allMatch(WeeklyRun::assessment)) {
      return WeeklySummary.Goal.notApplicable();
    }
    int target = guide.weeklyFrequency();
    int completed = guide.completedRuns();
    return new WeeklySummary.Goal(
        completed >= target
            ? WeeklySummary.GoalStatus.ACHIEVED
            : WeeklySummary.GoalStatus.NOT_ACHIEVED,
        completed,
        target);
  }

  // 011 completed_records 합과 같은 순서(시작 시각 순)로 더한다.
  private static double distance(List<WeeklyRun> runs) {
    double sum = 0;
    for (WeeklyRun run : runs) {
      sum += run.distanceMeters();
    }
    return sum;
  }

  private static long moving(List<WeeklyRun> runs) {
    return runs.stream().mapToLong(WeeklyRun::movingMs).sum();
  }
}
