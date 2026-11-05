package com.learnrun.feedback.weekly.summary;

import static com.learnrun.feedback.weekly.summary.WeeklyRunSamples.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.learnrun.run.JudgementStatus;
import com.learnrun.stage.RunKind;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * T032: 한 주 요약(FR-015, research R6). 횟수·거리·이동 시간은 리포트 대상 run 전부로, 목표 달성은 004 가이드 행의 완료 수와 그 주 월요일
 * 빈도로 정한다. 대상 run 조회(무효 측정·결과 없는 측정 제외)는 {@code WeeklyTargetQuery}가 하고, 여기서는 넘어온 run을 모두 센다.
 */
class WeeklySummaryCalculatorTest {
  private final WeeklySummaryCalculator calculator = new WeeklySummaryCalculator();

  @Test
  void 짧은_보관_run과_인터벌까지_횟수_거리_이동_시간에_넣는다() {
    List<WeeklyRun> runs =
        List.of(
            run().day(0).distance(4100).moving(1_560_000).build(),
            // 저장 여부를 물은 짧은 기록: 판정 없이 보관
            run()
                .day(2)
                .status(JudgementStatus.NOT_APPLICABLE)
                .distance(800)
                .moving(300_000)
                .build(),
            run().day(4).kind(RunKind.INTERVAL).distance(5000).moving(1_800_000).build(),
            run().day(6).kind(RunKind.CHALLENGE).distance(2500).moving(1_020_000).build());

    WeeklySummary summary = calculator.calculate(runs, new WeeklyGuide(3, 3), List.of());

    assertEquals(4, summary.runCount());
    assertEquals(12_400.0, summary.distanceMeters(), 1e-9);
    assertEquals(4_680_000L, summary.movingMs());
  }

  @Test
  void 가이드_완료_수가_빈도_이상이면_달성이다() {
    WeeklySummary achieved =
        calculator.calculate(List.of(run().build()), new WeeklyGuide(3, 3), List.of());
    WeeklySummary notAchieved =
        calculator.calculate(List.of(run().build()), new WeeklyGuide(3, 2), List.of());

    assertEquals(new WeeklySummary.Goal(WeeklySummary.GoalStatus.ACHIEVED, 3, 3), achieved.goal());
    assertEquals(
        new WeeklySummary.Goal(WeeklySummary.GoalStatus.NOT_ACHIEVED, 2, 3), notAchieved.goal());
  }

  @Test
  void 주_중간에_빈도를_바꿔도_그_주_월요일_빈도로_판정한다() {
    // 가이드 행은 월요일 빈도 3으로 만들어졌고, 수요일에 프로필 빈도를 5로 바꿔도 그 주 행은 그대로다(012 FR-009).
    WeeklyGuide mondayGuide = new WeeklyGuide(3, 3);

    WeeklySummary summary =
        calculator.calculate(
            List.of(run().day(0).build(), run().day(3).build(), run().day(5).build()),
            mondayGuide,
            List.of());

    assertEquals(WeeklySummary.GoalStatus.ACHIEVED, summary.goal().status());
    assertEquals(3, summary.goal().target());
  }

  @Test
  void 가이드_행이_없으면_해당_없음이다() {
    WeeklySummary summary = calculator.calculate(List.of(run().build()), null, List.of());

    assertEquals(WeeklySummary.Goal.notApplicable(), summary.goal());
  }

  @Test
  void 대상_run이_모두_측정이면_해당_없음이다() {
    WeeklySummary summary =
        calculator.calculate(
            List.of(run().kind(RunKind.ASSESSMENT).status(JudgementStatus.NOT_APPLICABLE).build()),
            new WeeklyGuide(3, 0),
            List.of());

    assertEquals(WeeklySummary.Goal.notApplicable(), summary.goal());
  }

  @Test
  void 지지난주_대상_run이_없으면_비교값이_없다() {
    WeeklySummary summary =
        calculator.calculate(List.of(run().build()), new WeeklyGuide(3, 1), List.of());

    assertNull(summary.previous());
  }

  @Test
  void 지지난주_대상_run으로_같은_세_값을_구한다() {
    WeeklySummary summary =
        calculator.calculate(
            List.of(run().build()),
            new WeeklyGuide(3, 1),
            List.of(
                run().day(-6).distance(3000).moving(1_200_000).build(),
                run().day(-3).distance(3500).moving(1_320_000).build()));

    assertEquals(new WeeklySummary.Previous(2, 6500.0, 2_520_000L), summary.previous());
  }
}
