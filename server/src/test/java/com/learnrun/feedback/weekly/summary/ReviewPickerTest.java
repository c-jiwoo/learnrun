package com.learnrun.feedback.weekly.summary;

import static com.learnrun.feedback.weekly.summary.WeeklyRunSamples.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.run.JudgementStatus;
import com.learnrun.stage.RunKind;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T033: 짚어보기 run 선택 규칙(spec FR-017, research R7). */
class ReviewPickerTest {
  private final ReviewPicker picker = new ReviewPicker();

  @Test
  void 통과_중_비교값이_가장_높은_run이_가장_좋았던_run이다() {
    WeeklyRun low = run().day(0).ratio(0.7).build();
    WeeklyRun high = run().day(1).ratio(0.9).build();
    WeeklyRun failedHigher = run().day(2).status(JudgementStatus.FAILED).ratio(0.95).build();

    List<WeeklyPick> picks = picker.pick(List.of(low, high, failedHigher));

    assertPick(picks.get(0), WeeklyPick.Role.BEST, high, 2);
    assertPick(picks.get(1), WeeklyPick.Role.WORST, failedHigher, 3);
  }

  @Test
  void 비교값이_같으면_이동_시간이_긴_run_그다음_늦게_시작한_run을_고른다() {
    WeeklyRun shorter = run().day(0).ratio(0.8).moving(1_200_000).build();
    WeeklyRun longer = run().day(1).ratio(0.8).moving(1_500_000).build();
    WeeklyRun longerLater = run().day(2).ratio(0.8).moving(1_500_000).build();

    List<WeeklyPick> picks = picker.pick(List.of(shorter, longer, longerLater));

    assertEquals(longerLater.runId(), picks.get(0).runId());
  }

  @Test
  void 통과가_없으면_비교값이_가장_높은_run이_가장_좋았던_run이다() {
    WeeklyRun first = run().day(0).status(JudgementStatus.FAILED).ratio(0.6).build();
    WeeklyRun second = run().day(1).status(JudgementStatus.FAILED).ratio(0.7).build();

    List<WeeklyPick> picks = picker.pick(List.of(first, second));

    assertPick(picks.get(0), WeeklyPick.Role.BEST, second, 2);
    assertPick(picks.get(1), WeeklyPick.Role.WORST, first, 1);
  }

  @Test
  void 아쉬웠던_run은_실패_중_비교값이_가장_낮은_run이다() {
    WeeklyRun best = run().day(0).ratio(0.9).build();
    WeeklyRun passedLow = run().day(1).ratio(0.5).fatigue().build();
    WeeklyRun failedA = run().day(2).status(JudgementStatus.FAILED).ratio(0.7).build();
    WeeklyRun failedB = run().day(3).status(JudgementStatus.FAILED).ratio(0.6).build();

    List<WeeklyPick> picks = picker.pick(List.of(best, passedLow, failedA, failedB));

    assertEquals(failedB.runId(), picks.get(1).runId());
  }

  @Test
  void 실패가_없으면_피로_신호가_있는_run_중_비교값이_가장_낮은_run이다() {
    WeeklyRun best = run().day(0).ratio(0.9).build();
    WeeklyRun lowest = run().day(1).ratio(0.5).build();
    WeeklyRun tiredA = run().day(2).ratio(0.8).fatigue().build();
    WeeklyRun tiredB = run().day(3).ratio(0.7).fatigue().build();

    List<WeeklyPick> picks = picker.pick(List.of(best, lowest, tiredA, tiredB));

    assertEquals(tiredB.runId(), picks.get(1).runId());
  }

  @Test
  void 실패도_피로_신호도_없으면_나머지_중_비교값이_가장_낮은_run이고_같으면_늦게_시작한_run이다() {
    WeeklyRun best = run().day(0).ratio(0.9).build();
    WeeklyRun earlier = run().day(1).ratio(0.6).build();
    WeeklyRun later = run().day(2).ratio(0.6).build();

    List<WeeklyPick> picks = picker.pick(List.of(best, earlier, later));

    assertEquals(later.runId(), picks.get(1).runId());
  }

  @Test
  void 인터벌은_빠른_구간_평균_달성률로_비교한다() {
    WeeklyRun maintenance = run().day(0).ratio(0.8).build();
    WeeklyRun interval = run().day(1).kind(RunKind.INTERVAL).ratio(0.95).build();

    List<WeeklyPick> picks = picker.pick(List.of(maintenance, interval));

    assertPick(picks.get(0), WeeklyPick.Role.BEST, interval, 2);
    assertEquals(RunKind.INTERVAL, picks.get(0).kind());
  }

  @Test
  void 판정_없는_run과_판정할_수_없는_인터벌과_측정은_후보에서_뺀다() {
    WeeklyRun judged = run().day(3).ratio(0.6).build();
    List<WeeklyRun> runs =
        List.of(
            run().day(0).status(JudgementStatus.NOT_APPLICABLE).ratio(0.99).build(),
            run().day(1).status(JudgementStatus.PENDING).ratio(0.99).build(),
            run().day(2).kind(RunKind.INTERVAL).ratio(0.99).intervalJudgeable(false).build(),
            judged,
            run().day(4).kind(RunKind.ASSESSMENT).status(JudgementStatus.NOT_APPLICABLE).build());

    List<WeeklyPick> picks = picker.pick(runs);

    assertEquals(1, picks.size());
    assertPick(picks.get(0), WeeklyPick.Role.ONLY, judged, 4);
  }

  @Test
  void 후보가_하나면_ONLY_카드_하나다() {
    WeeklyRun only = run().day(2).status(JudgementStatus.FAILED).ratio(0.4).build();

    List<WeeklyPick> picks = picker.pick(List.of(only));

    assertEquals(1, picks.size());
    assertPick(picks.get(0), WeeklyPick.Role.ONLY, only, 1);
    assertEquals(JudgementStatus.FAILED, picks.get(0).verdict());
  }

  @Test
  void 후보가_없으면_빈_목록이다() {
    List<WeeklyPick> picks =
        picker.pick(List.of(run().status(JudgementStatus.NOT_APPLICABLE).build()));

    assertTrue(picks.isEmpty());
  }

  private static void assertPick(
      WeeklyPick pick, WeeklyPick.Role role, WeeklyRun run, int ordinal) {
    assertEquals(role, pick.role());
    UUID runId = run.runId();
    assertEquals(runId, pick.runId());
    assertEquals(ordinal, pick.ordinal());
    assertEquals(run.localDate(), pick.localDate());
    assertEquals(run.distanceMeters(), pick.distanceMeters());
  }
}
