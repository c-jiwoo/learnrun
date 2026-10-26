package com.learnrun.feedback.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.learnrun.run.CadenceSample;
import com.learnrun.run.CadenceSource;
import com.learnrun.run.FatigueEvaluation;
import com.learnrun.run.FatigueSignal;
import com.learnrun.run.FatigueSignalKind;
import com.learnrun.run.GoalSnapshot;
import com.learnrun.run.GoalSnapshotKind;
import com.learnrun.run.Improvement;
import com.learnrun.run.ImprovementKind;
import com.learnrun.run.IntervalSource;
import com.learnrun.run.IntervalSummary;
import com.learnrun.run.IntervalVariant;
import com.learnrun.run.Report;
import com.learnrun.run.RunMode;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.Split;
import com.learnrun.run.Tracking;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.RunKind;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** T018: research R3 산출 규칙. 001 run 표본(RunSamples)을 시나리오별로 바꿔 입력 요약을 만든다. */
class FeedbackInputAssemblerTest {
  private static final Instant STARTED = RunSamples.STARTED_AT;
  private static final FeedbackInputAssembler.Extras EXTRAS =
      new FeedbackInputAssembler.Extras(12, "CURRENT");

  private final FeedbackInputAssembler assembler = new FeedbackInputAssembler();

  @Test
  void 피로_신호는_달리기_시작_기준_offset_초와_원인만_넣는다() {
    FatigueSignal signal =
        new FatigueSignal(
            UUID.randomUUID(),
            FatigueSignalKind.FATIGUE,
            STARTED.plusSeconds(900),
            STARTED.plusSeconds(1000),
            List.of("CADENCE_DROP", "PACE_DROP"),
            Map.of("cadenceDropPct", 6.0),
            false,
            true,
            "008-1");
    Tracking tracking = RunSamples.tracking().withFatigueSignals(List.of(signal));

    FeedbackInput input =
        assembler.assemble(RunSamples.start(), tracking, RunSamples.report(), EXTRAS);

    assertEquals(1, input.fatigueSignals().size());
    assertEquals(FatigueSignalKind.FATIGUE, input.fatigueSignals().get(0).kind());
    assertEquals(900, input.fatigueSignals().get(0).startOffsetSec());
    assertEquals(List.of("CADENCE_DROP", "PACE_DROP"), input.fatigueSignals().get(0).causes());
  }

  @Test
  void 심박_값은_워치를_찬_기록에서만_넣는다() {
    FatigueEvaluation evaluation =
        RunSamples.fatigueEvaluation().withDecouplingPct(7.5).withOverloadTotalMs(180_000L);
    Tracking withEvaluation = RunSamples.tracking().withFatigueEvaluation(evaluation);

    FeedbackInput watch =
        assembler.assemble(
            RunSamples.start().withMode(RunMode.PHONE_WATCH),
            withEvaluation,
            RunSamples.report(),
            EXTRAS);
    FeedbackInput phone =
        assembler.assemble(RunSamples.start(), withEvaluation, RunSamples.report(), EXTRAS);
    FeedbackInput watchWithoutEvaluation =
        assembler.assemble(
            RunSamples.start().withMode(RunMode.WATCH),
            RunSamples.tracking(),
            RunSamples.report(),
            EXTRAS);

    assertEquals(7.5, watch.heartRateDriftPercent());
    assertEquals(180_000L, watch.overloadMs());
    assertNull(phone.heartRateDriftPercent());
    assertNull(phone.overloadMs());
    assertNull(watchWithoutEvaluation.heartRateDriftPercent());
    assertNull(watchWithoutEvaluation.overloadMs());
  }

  @Test
  void 인터벌_run은_요약_다섯_값을_넣고_판정_불가면_달성률과_통과를_비운다() {
    IntervalSummary summary = intervalSummary(true, 0.75, true);
    Tracking tracking = RunSamples.tracking().withIntervalSummary(summary);
    RunStart interval = RunSamples.start(RunKind.INTERVAL);

    FeedbackInput judged = assembler.assemble(interval, tracking, RunSamples.report(), EXTRAS);
    FeedbackInput notJudgeable =
        assembler.assemble(
            interval,
            tracking.withIntervalSummary(intervalSummary(false, 0.4, null)),
            RunSamples.report(),
            EXTRAS);
    FeedbackInput maintenance =
        assembler.assemble(RunSamples.start(), tracking, RunSamples.report(), EXTRAS);

    assertEquals(0.75, judged.intervalFastAverageRatio());
    assertEquals(Boolean.TRUE, judged.intervalPassed());
    assertEquals(5, judged.intervalFinishedSegments());
    assertEquals(6, judged.intervalPlannedSegments());
    assertEquals(Boolean.TRUE, judged.intervalCompleted());
    assertNull(notJudgeable.intervalFastAverageRatio());
    assertNull(notJudgeable.intervalPassed());
    assertEquals(5, notJudgeable.intervalFinishedSegments());
    assertNull(maintenance.intervalFastAverageRatio());
    assertNull(maintenance.intervalPassed());
    assertNull(maintenance.intervalFinishedSegments());
    assertNull(maintenance.intervalPlannedSegments());
    assertNull(maintenance.intervalCompleted());
  }

  @Test
  void 도전_통과는_도전_목표와_고칠_점_근거_추천_종류를_넣는다() {
    Report report =
        RunSamples.report()
            .withImprovement(
                new Improvement(
                    ImprovementKind.FAST, "improvement.fast", Map.of("fastOutPct", 12.0)));

    FeedbackInput input =
        assembler.assemble(
            RunSamples.start(RunKind.CHALLENGE), RunSamples.tracking(), report, EXTRAS);

    assertEquals(RunKind.CHALLENGE, input.runKind());
    assertEquals(3, input.stageNumber());
    assertEquals(12, input.stageRunOrdinal());
    assertEquals(Axis.RECORD, input.axis());
    assertEquals(1_750_000L, input.goalTargetTimeMs());
    assertEquals(5000.0, input.goalDistanceMeters());
    assertEquals(0.82, input.inRangeTimeRatio());
    assertEquals(Boolean.TRUE, input.passed());
    assertEquals(3, input.perceivedExertion());
    assertEquals(ImprovementKind.FAST, input.improvementKind());
    assertEquals(Map.of("fastOutPct", 12.0), input.improvementEvidence());
    assertEquals(com.learnrun.run.RecommendationKind.MAINTENANCE, input.recommendationKind());
    assertEquals(FeedbackInput.Experience.CURRENT, input.experience());
  }

  @Test
  void 첫_측정은_비율_통과_추천_단계_순번_고칠_점_목표를_비운다() {
    RunStart assessment =
        RunSamples.start(RunKind.ASSESSMENT)
            .withGoalSnapshot(
                new GoalSnapshot(GoalSnapshotKind.ASSESSMENT, null, null, null, null, 1_800_000L))
            .withSelectedStageNumber(null)
            .withCurrentStageNumber(null);

    FeedbackInput input =
        assembler.assemble(
            assessment,
            RunSamples.tracking(),
            RunSamples.report(),
            new FeedbackInputAssembler.Extras(5, "NEW"));

    assertNull(input.stageNumber());
    assertNull(input.stageRunOrdinal());
    assertNull(input.goalDurationMs());
    assertNull(input.goalDistanceMeters());
    assertNull(input.goalTargetTimeMs());
    assertNull(input.inRangeTimeRatio());
    assertNull(input.passed());
    assertNull(input.recommendationKind());
    assertNull(input.improvementKind());
    assertEquals(Map.of(), input.improvementEvidence());
    assertEquals(FeedbackInput.Experience.NEW, input.experience());
  }

  @Test
  void 통증_부위는_목록으로_넣고_report가_없으면_결과_값을_비운다() {
    RunStart start =
        RunSamples.start()
            .withCheckIn(
                new com.learnrun.run.CheckIn(true, null, 4, STARTED, List.of("KNEE", "ANKLE")));

    FeedbackInput input = assembler.assemble(start, RunSamples.tracking(), null, EXTRAS);

    assertEquals(new FeedbackInput.CheckIn(true, List.of("KNEE", "ANKLE"), 4), input.checkIn());
    assertNull(input.inRangeTimeRatio());
    assertNull(input.passed());
    assertNull(input.perceivedExertion());
    assertNull(input.improvementKind());
    assertEquals(Map.of(), input.improvementEvidence());
  }

  @Test
  void GAP은_완주한_1km_구간만_넣고_케이던스는_앞뒤_3분의_1_평균을_낸다() {
    List<Split> gapSplits =
        List.of(
            new Split(0, 1000.0, 400_000, 400.0),
            new Split(1, 1000.0, 398_000, 398.0),
            new Split(2, 430.0, 170_000, 395.0));
    List<CadenceSample> cadence =
        List.of(
            new CadenceSample(0, STARTED.plusSeconds(0), 170.0, CadenceSource.PHONE),
            new CadenceSample(1, STARTED.plusSeconds(100), 172.0, CadenceSource.PHONE),
            new CadenceSample(2, STARTED.plusSeconds(500), 168.0, CadenceSource.PHONE),
            new CadenceSample(3, STARTED.plusSeconds(800), 160.0, CadenceSource.PHONE),
            new CadenceSample(4, STARTED.plusSeconds(900), 162.0, CadenceSource.PHONE));
    Tracking tracking = RunSamples.tracking().withGapSplits(gapSplits).withCadenceSamples(cadence);

    FeedbackInput input =
        assembler.assemble(RunSamples.start(), tracking, RunSamples.report(), EXTRAS);

    assertEquals(List.of(400.0, 398.0), input.gapSplitPacesSecPerKm());
    assertEquals(166.4, input.cadenceAvgSpm(), 1e-9);
    assertEquals(171.0, input.cadenceEarlySpm(), 1e-9);
    assertEquals(161.0, input.cadenceLateSpm(), 1e-9);
    assertEquals(5000.0, input.distanceMeters());
    assertEquals(1_790_000L, input.movingMs());
    assertEquals(new PaceRange(360.0, 420.0).fastSecPerKm(), input.targetPaceFastSecPerKm());
  }

  @Test
  void 케이던스_표본이_없으면_세_값_모두_null이다() {
    FeedbackInput input =
        assembler.assemble(
            RunSamples.start(),
            RunSamples.tracking().withCadenceSamples(List.of()),
            RunSamples.report(),
            EXTRAS);

    assertNull(input.cadenceAvgSpm());
    assertNull(input.cadenceEarlySpm());
    assertNull(input.cadenceLateSpm());
  }

  private static IntervalSummary intervalSummary(
      boolean judgeable, double fastRatio, Boolean passed) {
    return new IntervalSummary(
        IntervalVariant.DEFAULT,
        IntervalSource.USER_SELECTED,
        new PaceRange(360.0, 420.0),
        null,
        null,
        6,
        5,
        true,
        fastRatio,
        0.9,
        judgeable,
        passed,
        0,
        List.of(),
        null,
        "007-1");
  }
}
