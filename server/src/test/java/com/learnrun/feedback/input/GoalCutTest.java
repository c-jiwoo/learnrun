package com.learnrun.feedback.input;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.learnrun.run.CadenceSample;
import com.learnrun.run.CadenceSource;
import com.learnrun.run.FatigueSignal;
import com.learnrun.run.FatigueSignalKind;
import com.learnrun.run.RoutePoint;
import com.learnrun.run.RunSamples;
import com.learnrun.run.Split;
import com.learnrun.run.Tracking;
import com.learnrun.run.TrackingEndReason;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * S15P31E104-690: 자동 종료를 끄고 목표 뒤에 더 달린 기록은 AI 입력 요약의 구간 페이스·케이던스·피로 신호를 목표 시점까지로 자른다. 앱
 * GoalCutTest와 같은 예제(같은 페이스 12분, 6분에 목표, 목표 뒤 정리 달리기 두 구간)를 쓴다.
 */
class GoalCutTest {
  private static final Instant STARTED = RunSamples.STARTED_AT;
  private static final Instant GOAL_AT = STARTED.plusSeconds(6 * 60);
  private static final FeedbackInputAssembler.Extras EXTRAS =
      new FeedbackInputAssembler.Extras(12, "CURRENT");

  private final FeedbackInputAssembler assembler = new FeedbackInputAssembler();

  // 1분마다 같은 거리만큼 북쪽으로 간 12분 경로.
  private static final List<RoutePoint> ROUTE =
      IntStream.rangeClosed(0, 12)
          .mapToObj(
              minute ->
                  new RoutePoint(
                      minute,
                      STARTED.plusSeconds(minute * 60L),
                      37.5 + minute * 0.003,
                      127.0,
                      null,
                      5.0))
          .toList();

  private static final List<Split> SPLITS =
      List.of(
          new Split(0, 1_000.0, 420_000, 420.0),
          new Split(1, 1_000.0, 422_000, 422.0),
          new Split(2, 1_000.0, 600_000, 600.0),
          new Split(3, 1_000.0, 640_000, 640.0));

  private static FatigueSignal signal(long startedSecond) {
    return new FatigueSignal(
        UUID.nameUUIDFromBytes(("s" + startedSecond).getBytes()),
        FatigueSignalKind.FATIGUE,
        STARTED.plusSeconds(startedSecond),
        null,
        List.of("CADENCE_DROP"),
        Map.of(),
        false,
        true,
        "008-1");
  }

  private static CadenceSample cadence(int seq, long second, double spm) {
    return new CadenceSample(seq, STARTED.plusSeconds(second), spm, CadenceSource.PHONE);
  }

  private static Tracking continued() {
    return RunSamples.tracking()
        .withEndedAt(STARTED.plusSeconds(12 * 60))
        .withTrackingEndReason(TrackingEndReason.USER)
        .withGoalCompletedAt(GOAL_AT)
        .withRoutePoints(ROUTE)
        .withSplits(SPLITS)
        .withGapSplits(SPLITS)
        .withCadenceSamples(
            List.of(
                cadence(0, 60, 170.0),
                cadence(1, 300, 170.0),
                cadence(2, 480, 150.0),
                cadence(3, 660, 150.0)))
        .withFatigueSignals(List.of(signal(3 * 60), signal(9 * 60)));
  }

  @Test
  void 목표_뒤_30초_넘게_더_달린_GOAL_아닌_기록만_자른다() {
    assertNotNull(GoalCut.of(continued()));
    assertNull(GoalCut.of(continued().withTrackingEndReason(TrackingEndReason.GOAL)));
    assertNull(GoalCut.of(continued().withGoalCompletedAt(null)));
    assertNull(GoalCut.of(continued().withGoalCompletedAt(STARTED.plusSeconds(12 * 60 - 30))));
    assertEquals(0.5, GoalCut.of(continued()).routeShare(), 0.01);
  }

  @Test
  void 입력_요약은_목표_시점까지의_구간_케이던스_피로_신호를_쓰고_거리_시간은_전체다() {
    Tracking tracking = continued();

    FeedbackInput input =
        assembler.assemble(RunSamples.start(), tracking, RunSamples.report(), EXTRAS);

    assertEquals(List.of(420.0, 422.0), input.gapSplitPacesSecPerKm());
    assertEquals(170.0, input.cadenceLateSpm());
    assertEquals(1, input.fatigueSignals().size());
    assertEquals(180, input.fatigueSignals().get(0).startOffsetSec());
    assertEquals(tracking.distanceMeters(), input.distanceMeters());
    assertEquals(tracking.movingMs(), input.movingMs());
  }

  @Test
  void 자동_종료한_기록은_지금처럼_전체를_쓴다() {
    Tracking tracking = continued().withTrackingEndReason(TrackingEndReason.GOAL);

    FeedbackInput input =
        assembler.assemble(RunSamples.start(), tracking, RunSamples.report(), EXTRAS);

    assertEquals(List.of(420.0, 422.0, 600.0, 640.0), input.gapSplitPacesSecPerKm());
    assertEquals(150.0, input.cadenceLateSpm());
    assertEquals(2, input.fatigueSignals().size());
  }
}
