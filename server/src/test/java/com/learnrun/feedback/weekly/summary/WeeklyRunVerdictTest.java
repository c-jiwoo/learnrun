package com.learnrun.feedback.weekly.summary;

import static com.learnrun.feedback.weekly.summary.WeeklyRunSamples.run;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.learnrun.run.JudgementStatus;
import com.learnrun.stage.RunKind;
import org.junit.jupiter.api.Test;

/** Bug S15P31E104-485: 짚어보기 판정은 결과 화면·기록 탭(011 RecordVerdictRule)과 같은 기준이다. */
class WeeklyRunVerdictTest {

  @Test
  void 기록_유지는_004_판정_상태가_NOT_APPLICABLE이어도_009_report_passed로_통과_실패를_정한다() {
    WeeklyRun passed = run().kind(RunKind.MAINTENANCE).status(JudgementStatus.PASSED).build();
    WeeklyRun failed = run().kind(RunKind.MAINTENANCE).status(JudgementStatus.FAILED).build();

    assertEquals(JudgementStatus.NOT_APPLICABLE, passed.judgementStatus());
    assertEquals(JudgementStatus.PASSED, passed.verdict());
    assertEquals(JudgementStatus.FAILED, failed.verdict());
  }

  @Test
  void 판정_없이_보관한_기록_유지와_결과가_없는_run은_판정이_없다() {
    assertNull(
        run().kind(RunKind.MAINTENANCE).status(JudgementStatus.NOT_APPLICABLE).build().verdict());
    assertNull(run().kind(RunKind.MAINTENANCE).noReport().build().verdict());
  }

  @Test
  void 기록_도전은_004_판정_상태를_쓰고_대기_중이거나_판정_대상이_아니면_판정이_없다() {
    assertEquals(
        JudgementStatus.PASSED,
        run().kind(RunKind.CHALLENGE).status(JudgementStatus.PASSED).build().verdict());
    assertEquals(
        JudgementStatus.FAILED,
        run().kind(RunKind.CHALLENGE).status(JudgementStatus.FAILED).build().verdict());
    assertNull(run().kind(RunKind.CHALLENGE).status(JudgementStatus.PENDING).build().verdict());
    assertNull(
        run().kind(RunKind.CHALLENGE).status(JudgementStatus.NOT_APPLICABLE).build().verdict());
  }

  @Test
  void 측정은_판정이_없다() {
    assertNull(run().kind(RunKind.ASSESSMENT).status(JudgementStatus.PASSED).build().verdict());
  }
}
