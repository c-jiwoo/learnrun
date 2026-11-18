package com.learnrun.run;

import static com.learnrun.run.RunSamples.dropFields;
import static com.learnrun.run.RunSamples.node;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.event.RunSection;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.MeasurementConfiguration;
import com.learnrun.stage.RunKind;
import com.learnrun.support.TestObjectMapper;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** T108: 1.1.0 run payload 형식·불변 규칙. DB 없이 validator만 본다. */
class RunPayloadValidatorTest {
  private final ObjectMapper mapper = TestObjectMapper.instance;
  private final RunPayloadValidator validator = new RunPayloadValidator(mapper);

  @Test
  @DisplayName("segments 시각 역전은 400이다")
  void reversedSegmentIsRejected() {
    TrackSegment reversed = RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 300, 200L);

    ValidationException e =
        rejected(RunSection.TRACKING, RunSamples.tracking().withSegments(List.of(reversed)));

    assertViolation(e, "segments[0]");
  }

  @Test
  @DisplayName("같은 kind segment가 겹치면 400이고 다른 kind끼리는 겹쳐도 된다")
  void overlappingSegmentsOfSameKindAreRejected() {
    List<TrackSegment> overlap =
        List.of(
            RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 100, 200L),
            RunSamples.segment(1, TrackSegmentKind.SIGNAL_LOST, 150, 250L));
    assertViolation(
        rejected(RunSection.TRACKING, RunSamples.tracking().withSegments(overlap)), "overlap");

    List<TrackSegment> mixed =
        List.of(
            RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 100, 200L),
            RunSamples.segment(1, TrackSegmentKind.STOPPED_EXCLUDED, 150, 250L));
    RunPayload parsed = accepted(RunSection.TRACKING, RunSamples.tracking().withSegments(mixed));
    assertEquals(2, ((TrackingPayload) parsed).value().segments().size());
  }

  @Test
  @DisplayName("구버전 앱이 보낸 HEADWIND 구간과 맞바람 키는 400 없이 받고 구간은 버린다")
  void retiredHeadwindSegmentsAreDropped() {
    ObjectNode tracking = node(mapper, RunSamples.tracking());
    ArrayNode segments = tracking.putArray("segments");
    segments
        .addObject()
        .put("seq", 0)
        .put("kind", "SIGNAL_LOST")
        .put("startedAt", RunSamples.STARTED_AT.plusSeconds(100).toString())
        .put("endedAt", RunSamples.STARTED_AT.plusSeconds(200).toString())
        .putNull("headingDegrees")
        .putNull("headwindMps")
        .put("announced", false);
    segments
        .addObject()
        .put("seq", 1)
        .put("kind", "HEADWIND")
        .put("startedAt", RunSamples.STARTED_AT.plusSeconds(150).toString())
        .put("endedAt", RunSamples.STARTED_AT.plusSeconds(250).toString())
        .put("headingDegrees", 270.0)
        .put("headwindMps", 6.0)
        .put("announced", true);

    TrackingPayload parsed = (TrackingPayload) accepted(RunSection.TRACKING, tracking);

    assertEquals(
        List.of(TrackSegmentKind.SIGNAL_LOST),
        parsed.value().segments().stream().map(TrackSegment::kind).toList());
  }

  @Test
  @DisplayName("segment seq 중복은 400이다")
  void duplicateSegmentSeqIsRejected() {
    List<TrackSegment> dup =
        List.of(
            RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 100, 200L),
            RunSamples.segment(0, TrackSegmentKind.APP_GAP, 300, 400L));
    assertViolation(rejected(RunSection.TRACKING, RunSamples.tracking().withSegments(dup)), "seq");
  }

  @Test
  @DisplayName("종료된 run에 열린 segment가 있으면 400이고 진행 중 run에서는 받는다")
  void openSegmentOnlyWhileRunning() {
    List<TrackSegment> open =
        List.of(RunSamples.segment(0, TrackSegmentKind.SIGNAL_LOST, 100, null));

    assertViolation(
        rejected(RunSection.TRACKING, RunSamples.tracking().withSegments(open)),
        "segments[0].endedAt");
    accepted(RunSection.TRACKING, RunSamples.tracking(null, null).withSegments(open));
  }

  @Test
  @DisplayName("NaN과 시각 역전, 표본 seq 중복, 이동 시간 초과는 400이다")
  void invalidNumbersAndOrderAreRejected() {
    Tracking base = RunSamples.tracking();
    assertViolation(
        rejected(RunSection.TRACKING, base.withDistanceMeters(Double.NaN)), "distanceMeters");
    assertViolation(
        rejected(RunSection.TRACKING, base.withMovingMs(base.elapsedMs() + 1)), "movingMs");
    List<RoutePoint> dupPoints = base.routePoints().stream().map(it -> it.withSeq(0)).toList();
    assertViolation(rejected(RunSection.TRACKING, base.withRoutePoints(dupPoints)), "routePoints");
    List<RoutePoint> reversedPoints =
        List.of(
            base.routePoints().get(0).withAt(base.routePoints().get(1).at().plusSeconds(1)),
            base.routePoints().get(1));
    assertViolation(
        rejected(RunSection.TRACKING, base.withRoutePoints(reversedPoints)), "routePoints");
    List<Pause> reversedPause =
        List.of(
            new Pause(
                RunSamples.STARTED_AT.plusSeconds(20),
                RunSamples.STARTED_AT.plusSeconds(10),
                PauseKind.MANUAL));
    assertViolation(rejected(RunSection.TRACKING, base.withPauses(reversedPause)), "pauses[0]");
  }

  @Test
  @DisplayName("종료된 run의 열린 pause는 endedAt으로 닫는다")
  void openPauseIsClosedAtEnd() {
    List<Pause> open =
        List.of(new Pause(RunSamples.STARTED_AT.plusSeconds(20), null, PauseKind.MANUAL));

    TrackingPayload parsed =
        (TrackingPayload) accepted(RunSection.TRACKING, RunSamples.tracking().withPauses(open));

    assertEquals(RunSamples.ENDED_AT, parsed.value().pauses().get(0).endedAt());
  }

  @Test
  @DisplayName("splitPaceCv는 0부터 1까지다")
  void splitPaceCvIsRatio() {
    assertViolation(
        rejected(RunSection.REPORT, RunSamples.report().withSplitPaceCv(1.2)), "splitPaceCv");
    assertViolation(
        rejected(RunSection.REPORT, RunSamples.report().withSplitPaceCv(-0.1)), "splitPaceCv");
    accepted(RunSection.REPORT, RunSamples.report().withSplitPaceCv(0.0));
    accepted(RunSection.REPORT, RunSamples.report().withSplitPaceCv(1.0));
    accepted(RunSection.REPORT, RunSamples.report().withSplitPaceCv(null));
  }

  @Test
  @DisplayName("trackingEndReason은 고정 코드만 받는다")
  void reasonCodesAreFixed() {
    ObjectNode badEnd = node(mapper, RunSamples.tracking()).put("trackingEndReason", "CRASHED");
    assertViolation(rejectedNode(RunSection.TRACKING, badEnd), "trackingEndReason");
  }

  @Test
  @DisplayName("인터벌 러닝 제거(2026-11-05) 뒤 tracking의 intervals·intervalSummary 키는 모르는 필드로 400이다")
  void removedIntervalKeysAreUnknown() {
    ObjectNode withIntervals = node(mapper, RunSamples.tracking()).putNull("intervals");
    assertViolation(rejectedNode(RunSection.TRACKING, withIntervals), "intervals");
    ObjectNode withSummary = node(mapper, RunSamples.tracking()).putNull("intervalSummary");
    assertViolation(rejectedNode(RunSection.TRACKING, withSummary), "intervalSummary");
  }

  @Test
  @DisplayName("completed와 goalCompletedAt은 확정 뒤 바꿀 수 없다")
  void completedIsImmutable() {
    Tracking before = RunSamples.tracking(RunSamples.ENDED_AT, true);

    ConflictException flipped =
        assertThrows(
            ConflictException.class,
            () -> validator.checkTrackingChange(before, before.withCompleted(false), Set.of()));
    assertEquals("COMPLETED_IMMUTABLE", flipped.getDetails().get("reason"));
    assertNotNull(before.goalCompletedAt());
    ConflictException moved =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(
                    before,
                    before.withGoalCompletedAt(before.goalCompletedAt().plusSeconds(1)),
                    Set.of()));
    assertEquals("COMPLETED_IMMUTABLE", moved.getDetails().get("reason"));

    // 아직 null이면 채울 수 있다(진행 중 run).
    Tracking running = RunSamples.tracking(null, null);
    assertInstanceOf(
        TrackingChange.Replaced.class,
        validator.checkTrackingChange(running, running.withCompleted(true), Set.of()));
  }

  @Test
  @DisplayName("종료된 run은 보충 묶음을 함께 받고 일회성 묶음과 확정 측정값을 보호한다")
  void endedTrackingAcceptsOneSupplementGroupOnce() {
    Tracking before = RunSamples.tracking();
    Tracking gap = before.withGapSplits(List.of(RunSamples.split(0, 350_000)));
    Tracking fatigue =
        before
            .withFatigueSignals(List.of(RunSamples.fatigueSignal()))
            .withFatigueEvaluation(RunSamples.fatigueEvaluation());

    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.GAP),
        validator.checkTrackingChange(before, gap, Set.of()));
    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.FATIGUE),
        validator.checkTrackingChange(before, fatigue, Set.of()));
    assertEquals(
        TrackingChange.UNCHANGED, validator.checkTrackingChange(before, copy(before), Set.of()));

    ConflictException again =
        assertThrows(
            ConflictException.class,
            () -> validator.checkTrackingChange(before, gap, Set.of(SupplementGroup.GAP)));
    assertEquals("SUPPLEMENT_ALREADY_APPLIED", again.getDetails().get("reason"));
    ConflictException outside =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(before, before.withDistanceMeters(5100.0), Set.of()));
    assertEquals("TRACKING_FINALIZED", outside.getDetails().get("reason"));
    assertEquals(
        new TrackingChange.Supplemented(Set.of(SupplementGroup.GAP, SupplementGroup.FATIGUE)),
        validator.checkTrackingChange(
            before, gap.withFatigueSignals(fatigue.fatigueSignals()), Set.of()));
    ConflictException mixedAgain =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(
                    before,
                    gap.withFatigueSignals(fatigue.fatigueSignals()),
                    Set.of(SupplementGroup.GAP)));
    assertEquals("SUPPLEMENT_ALREADY_APPLIED", mixedAgain.getDetails().get("reason"));
  }

  @Test
  @DisplayName("411: 합쳐진 심박·케이던스·피로 보충을 받고 한 묶음이라도 잘못되면 거절한다")
  void coalescedTrackingSupplementsAreValidatedIndividually() {
    HeartRateSample live =
        new HeartRateSample(
            0, RunSamples.STARTED_AT.plusSeconds(30), 140, true, HeartRateSource.WATCH_LIVE);
    HeartRateSample retry =
        new HeartRateSample(
            1, RunSamples.STARTED_AT.plusSeconds(60), 145, true, HeartRateSource.WATCH_RETRY);
    CadenceSample cadence = new CadenceSample(0, live.at(), 170.0, CadenceSource.WATCH);
    Tracking before =
        RunSamples.tracking()
            .withHeartRateSamples(List.of(live))
            .withCadenceSamples(List.of(cadence));
    Tracking after =
        before
            .withHeartRateSamples(List.of(live, retry))
            .withCadenceSamples(
                List.of(cadence, new CadenceSample(1, retry.at(), 172.0, CadenceSource.WATCH)))
            .withFatigueSignals(List.of(RunSamples.fatigueSignal()))
            .withFatigueEvaluation(RunSamples.fatigueEvaluation());
    assertEquals(
        new TrackingChange.Supplemented(
            Set.of(SupplementGroup.HEART_RATE, SupplementGroup.CADENCE, SupplementGroup.FATIGUE)),
        validator.checkTrackingChange(before, after, Set.of()));

    ConflictException lostHeartRate =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(
                    before, after.withHeartRateSamples(List.of(retry)), Set.of()));
    assertEquals("SUPPLEMENT_NOT_APPEND_ONLY", lostHeartRate.getDetails().get("reason"));
    ConflictException lostCadence =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(
                    before, after.withCadenceSamples(List.of()), Set.of()));
    assertEquals("SUPPLEMENT_NOT_APPEND_ONLY", lostCadence.getDetails().get("reason"));
    ConflictException changedDistance =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(before, after.withDistanceMeters(5100.0), Set.of()));
    assertEquals("TRACKING_FINALIZED", changedDistance.getDetails().get("reason"));
  }

  @Test
  @DisplayName("피로 재보충은 심박 요약과 DRIFT만 바꾸고 최초 평가·다른 신호는 유지한다")
  void fatigueRecalculationOnlyChangesHeartRateDerivedValues() {
    FatigueEvaluation evaluation = RunSamples.fatigueEvaluation();
    FatigueSignal fatigue = RunSamples.fatigueSignal();
    FatigueSignal drift =
        new FatigueSignal(
            UUID.randomUUID(),
            FatigueSignalKind.DRIFT,
            fatigue.startedAt(),
            fatigue.endedAt(),
            List.of("DECOUPLING"),
            Map.of("decouplingPct", 8.0),
            false,
            false,
            fatigue.ruleVersion());
    Tracking before =
        RunSamples.tracking()
            .withFatigueEvaluation(evaluation)
            .withFatigueSignals(List.of(fatigue))
            .withHeartRateSamples(
                List.of(
                    new HeartRateSample(
                        0,
                        RunSamples.STARTED_AT.plusSeconds(60),
                        145,
                        true,
                        HeartRateSource.WATCH_RETRY)));
    Tracking after =
        before
            .withFatigueEvaluation(
                evaluation
                    .withHrLimitBpm(180)
                    .withHrLimitSource(HrLimitSource.BIRTH_YEAR)
                    .withDecouplingPct(8.0)
                    .withDriftDetected(true)
                    .withOverloadTotalMs(0L))
            .withFatigueSignals(List.of(fatigue, drift));
    Set<SupplementGroup> applied = Set.of(SupplementGroup.FATIGUE);
    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.FATIGUE),
        validator.checkTrackingChange(before, after, applied));
    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.FATIGUE),
        validator.checkTrackingChange(
            after,
            after
                .withFatigueSignals(List.of(fatigue))
                .withFatigueEvaluation(after.fatigueEvaluation().withDriftDetected(false)),
            applied));

    List<Tracking> invalid =
        List.of(
            after.withFatigueEvaluation(after.fatigueEvaluation().withSensitive(true)),
            after.withFatigueEvaluation(
                after.fatigueEvaluation().withEvaluatedAt(RunSamples.ENDED_AT)),
            after.withFatigueEvaluation(null),
            after.withFatigueSignals(List.of(drift)));
    for (Tracking changed : invalid) {
      ConflictException error =
          assertThrows(
              ConflictException.class,
              () -> validator.checkTrackingChange(before, changed, applied));
      assertEquals("SUPPLEMENT_ALREADY_APPLIED", error.getDetails().get("reason"));
    }
    Tracking withoutHeartRate = before.withHeartRateSamples(List.of());
    ConflictException missingSamples =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(
                    withoutHeartRate, after.withHeartRateSamples(List.of()), applied));
    assertEquals("SUPPLEMENT_ALREADY_APPLIED", missingSamples.getDetails().get("reason"));
    FatigueEvaluation unevaluated =
        evaluation.withEvaluated(false).withNotEvaluatedReason(NotEvaluatedReason.TOO_SHORT);
    Tracking shortRun = before.withFatigueEvaluation(unevaluated);
    ConflictException addedDrift =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(
                    shortRun, shortRun.withFatigueSignals(List.of(fatigue, drift)), applied));
    assertEquals("SUPPLEMENT_ALREADY_APPLIED", addedDrift.getDetails().get("reason"));
  }

  @Test
  @DisplayName("종료된 run의 심박 묶음은 기존 표본을 지키고 더하는 변경을 여러 번 받는다")
  void heartRateSupplementIsAppendOnlyAndRepeatable() {
    HeartRateSample live =
        new HeartRateSample(
            0, Instant.parse("2026-11-02T03:01:00Z"), 140, true, HeartRateSource.WATCH_LIVE);
    HeartRateSample filled =
        new HeartRateSample(
            0, Instant.parse("2026-11-02T03:00:30Z"), 135, true, HeartRateSource.HEALTH_CONNECT);
    Tracking before = RunSamples.tracking().withHeartRateSamples(List.of(live));
    // 시각 순으로 seq를 다시 매긴다.
    Tracking added = before.withHeartRateSamples(List.of(filled, withSeq(live, 1)));

    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.HEART_RATE),
        validator.checkTrackingChange(before, added, Set.of()));
    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.HEART_RATE),
        validator.checkTrackingChange(before, added, Set.of(SupplementGroup.HEART_RATE)));

    ConflictException replaced =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(
                    before, before.withHeartRateSamples(List.of(filled)), Set.of()));
    assertEquals("SUPPLEMENT_NOT_APPEND_ONLY", replaced.getDetails().get("reason"));
  }

  @Test
  @DisplayName("종료된 run의 케이던스 묶음은 기존 표본을 지키고 더하는 변경을 여러 번 받는다")
  void cadenceSupplementIsAppendOnlyAndRepeatable() {
    CadenceSample live =
        new CadenceSample(0, Instant.parse("2026-11-02T03:01:00Z"), 170.0, CadenceSource.WATCH);
    CadenceSample retried =
        new CadenceSample(0, Instant.parse("2026-11-02T03:00:30Z"), 168.0, CadenceSource.WATCH);
    Tracking before = RunSamples.tracking().withCadenceSamples(List.of(live));
    // 시각 순으로 seq를 다시 매긴다.
    Tracking added =
        before.withCadenceSamples(
            List.of(retried, new CadenceSample(1, live.at(), live.spm(), live.source())));

    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.CADENCE),
        validator.checkTrackingChange(before, added, Set.of()));
    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.CADENCE),
        validator.checkTrackingChange(before, added, Set.of(SupplementGroup.CADENCE)));

    ConflictException replaced =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(
                    before, before.withCadenceSamples(List.of(retried)), Set.of()));
    assertEquals("SUPPLEMENT_NOT_APPEND_ONLY", replaced.getDetails().get("reason"));
    assertEquals("CADENCE", replaced.getDetails().get("group"));
  }

  @Test
  @DisplayName("추정 케이던스만 같은 5초 구간의 실제 워치 값으로 대체하고 실제 값과 먼 표본은 보호한다")
  void estimatedCadenceCanBeReplacedOnlyByNearbyMeasuredWatchSample() {
    Instant at = RunSamples.STARTED_AT.plusSeconds(60);
    CadenceSample estimate = new CadenceSample(0, at, 104.0, CadenceSource.WATCH, true);
    CadenceSample actual = new CadenceSample(0, at.plusSeconds(1), 108.0, CadenceSource.WATCH);
    Tracking before = RunSamples.tracking().withCadenceSamples(List.of(estimate));
    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.CADENCE),
        validator.checkTrackingChange(
            before, before.withCadenceSamples(List.of(actual)), Set.of()));
    Tracking measuredBefore =
        before.withCadenceSamples(List.of(new CadenceSample(0, at, 104.0, CadenceSource.WATCH)));
    assertThrows(
        ConflictException.class,
        () ->
            validator.checkTrackingChange(
                measuredBefore, measuredBefore.withCadenceSamples(List.of(actual)), Set.of()));
    CadenceSample far = new CadenceSample(0, at.plusSeconds(5), 108.0, CadenceSource.WATCH);
    assertThrows(
        ConflictException.class,
        () ->
            validator.checkTrackingChange(
                before, before.withCadenceSamples(List.of(far)), Set.of()));
    ObjectNode legacy = node(mapper, measuredBefore);
    ((ObjectNode) legacy.withArray("cadenceSamples").get(0)).remove("estimated");
    assertEquals(
        false,
        ((TrackingPayload) accepted(RunSection.TRACKING, legacy))
            .value()
            .cadenceSamples()
            .getFirst()
            .estimated());
  }

  @Test
  @DisplayName("새 실측값은 추정값 하나만 대체하고 기존 실측값을 재사용하지 않는다")
  void cadenceReplacementReservesExistingSamplesAndConsumesNewActuals() {
    Instant at = RunSamples.STARTED_AT.plusSeconds(60);
    CadenceSample first = new CadenceSample(0, at, 104.0, CadenceSource.WATCH, true);
    CadenceSample second =
        new CadenceSample(1, at.plusSeconds(5), 105.0, CadenceSource.WATCH, true);
    CadenceSample actual = new CadenceSample(0, at.plusSeconds(2), 108.0, CadenceSource.WATCH);
    Tracking before = RunSamples.tracking().withCadenceSamples(List.of(first, second));
    assertThrows(
        ConflictException.class,
        () ->
            validator.checkTrackingChange(
                before, before.withCadenceSamples(List.of(actual)), Set.of()));
    Tracking withActual = before.withCadenceSamples(List.of(first, actual));
    assertThrows(
        ConflictException.class,
        () ->
            validator.checkTrackingChange(
                withActual, withActual.withCadenceSamples(List.of(actual)), Set.of()));
    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.CADENCE),
        validator.checkTrackingChange(
            before, before.withCadenceSamples(List.of(actual, second)), Set.of()));
    CadenceSample later = new CadenceSample(1, at.plusSeconds(7), 110.0, CadenceSource.WATCH);
    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.CADENCE),
        validator.checkTrackingChange(
            before, before.withCadenceSamples(List.of(actual, later)), Set.of()));
  }

  @Test
  @DisplayName("케이던스 대체는 4.999초를 허용하되 PHONE과 추정값 변조는 거절한다")
  void cadenceReplacementChecksBoundarySourceAndEstimatedMutation() {
    Instant at = RunSamples.STARTED_AT.plusSeconds(60);
    CadenceSample estimate = new CadenceSample(0, at, 104.0, CadenceSource.WATCH, true);
    Tracking before = RunSamples.tracking().withCadenceSamples(List.of(estimate));
    CadenceSample near = new CadenceSample(0, at.plusMillis(4999), 108.0, CadenceSource.WATCH);
    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.CADENCE),
        validator.checkTrackingChange(before, before.withCadenceSamples(List.of(near)), Set.of()));
    Tracking phoneBefore =
        before.withCadenceSamples(
            List.of(new CadenceSample(0, at, 104.0, CadenceSource.PHONE, true)));
    assertThrows(
        ConflictException.class,
        () ->
            validator.checkTrackingChange(
                phoneBefore, phoneBefore.withCadenceSamples(List.of(near)), Set.of()));
    for (CadenceSample invalid :
        List.of(
            new CadenceSample(0, at, 108.0, CadenceSource.PHONE),
            new CadenceSample(0, at, 108.0, CadenceSource.WATCH, true),
            new CadenceSample(0, at, 104.0, CadenceSource.PHONE, true))) {
      assertThrows(
          ConflictException.class,
          () ->
              validator.checkTrackingChange(
                  before, before.withCadenceSamples(List.of(invalid)), Set.of()));
    }
  }

  @Test
  @DisplayName("1초 안에 워치 값이 들어온 Health Connect 표본은 빠질 수 있다")
  void watchValueReplacesHealthConnectSample() {
    HeartRateSample filled =
        new HeartRateSample(
            0, Instant.parse("2026-11-02T03:00:30Z"), 135, true, HeartRateSource.HEALTH_CONNECT);
    HeartRateSample retry =
        new HeartRateSample(
            0, Instant.parse("2026-11-02T03:00:30.500Z"), 138, true, HeartRateSource.WATCH_RETRY);
    HeartRateSample far =
        new HeartRateSample(
            0, Instant.parse("2026-11-02T03:00:32Z"), 138, true, HeartRateSource.WATCH_RETRY);
    Tracking before = RunSamples.tracking().withHeartRateSamples(List.of(filled));

    assertEquals(
        new TrackingChange.Supplemented(SupplementGroup.HEART_RATE),
        validator.checkTrackingChange(
            before, before.withHeartRateSamples(List.of(retry)), Set.of()));

    ConflictException dropped =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkTrackingChange(
                    before, before.withHeartRateSamples(List.of(far)), Set.of()));
    assertEquals("SUPPLEMENT_NOT_APPEND_ONLY", dropped.getDetails().get("reason"));
  }

  private static HeartRateSample withSeq(HeartRateSample sample, int seq) {
    return new HeartRateSample(seq, sample.at(), sample.bpm(), sample.trusted(), sample.source());
  }

  @Test
  @DisplayName("1_0_0 painArea만 있는 체크인은 한 항목짜리 painAreas로 읽는다")
  void legacyPainAreaBecomesPainAreas() {
    ObjectNode payload = node(mapper, RunSamples.start());
    ((ObjectNode) payload.get("checkIn")).put("painArea", "KNEE").remove("painAreas");

    StartPayload parsed = (StartPayload) accepted(RunSection.START, payload, "1.0.0");

    assertNotNull(parsed.value().checkIn());
    assertEquals(List.of("KNEE"), parsed.value().checkIn().painAreas());
  }

  @Test
  @DisplayName("1_0_0 tracking·report는 1_1_0 필드 없이 받고 null·빈 목록으로 읽는다")
  void legacyTrackingAndReportReadAsEmpty() {
    ObjectNode tracking =
        dropFields(node(mapper, RunSamples.tracking()), RunSamples.TRACKING_1_1_0);
    ObjectNode report =
        dropFields(node(mapper, RunSamples.report()), RunSamples.REPORT_1_1_0)
            .put("splitPaceVariationSecPerKm", 12.5);

    Tracking t = ((TrackingPayload) accepted(RunSection.TRACKING, tracking, "1.0.0")).value();
    Report r = ((ReportPayload) accepted(RunSection.REPORT, report, "1.0.0")).value();

    assertTrue(t.segments().isEmpty());
    assertNull(t.completed());
    assertNull(t.fatigueEvaluation());
    assertNull(r.splitPaceCv());
    assertEquals(12.5, r.splitPaceVariationSecPerKm());
  }

  @Test
  @DisplayName("Key Entities에 없는 필드와 required 필드 누락은 400이고 경로를 알려 준다")
  void unknownAndMissingFieldsAreRejectedWithPath() {
    ObjectNode extra = node(mapper, RunSamples.tracking()).put("stars", 3);
    assertViolation(rejectedNode(RunSection.TRACKING, extra), "stars");

    ObjectNode nestedExtra = node(mapper, RunSamples.tracking());
    ((ObjectNode) nestedExtra.get("routePoints").get(0)).put("speed", 3.0);
    assertViolation(rejectedNode(RunSection.TRACKING, nestedExtra), "routePoints[0].speed");

    // endedAt은 null을 허용하지만 키는 있어야 한다.
    ObjectNode missing = dropFields(node(mapper, RunSamples.tracking()), "endedAt");
    assertViolation(rejectedNode(RunSection.TRACKING, missing), "endedAt");
    ObjectNode missingNested = node(mapper, RunSamples.tracking());
    ((ObjectNode) missingNested.get("routePoints").get(1)).remove("altitudeMeters");
    assertViolation(
        rejectedNode(RunSection.TRACKING, missingNested), "routePoints[1].altitudeMeters");
  }

  @Test
  @DisplayName("시작 조건은 시간대 날짜·소속 주·거리 고정 목표 거리·도전 목표를 맞춰야 한다")
  void startMustMatchZoneWeekAndGoals() {
    RunStart start = RunSamples.start();
    assertViolation(
        rejected(RunSection.START, start.withLocalDate(start.localDate().minusDays(1))),
        "localDate");
    assertViolation(
        rejected(RunSection.START, start.withBelongingWeek(start.belongingWeek().plusDays(7))),
        "belongingWeek");
    assertViolation(
        rejected(
            RunSection.START,
            start
                .withStageRuleVersion(RunSamples.STAGE_RULE_VERSION)
                .withTargetDistanceMeters(null)),
        "targetDistanceMeters is required for DISTANCE");
    assertViolation(
        rejected(RunSection.START, start.withAxis(Axis.RECORD).withTargetDistanceMeters(null)),
        "targetDistanceMeters is required for RECORD");
    assertViolation(
        rejected(RunSection.START, RunSamples.start(RunKind.CHALLENGE).withChallengeGoal(null)),
        "challengeGoal");
    assertViolation(
        rejected(RunSection.START, start.withWeightKg(Double.POSITIVE_INFINITY)), "weightKg");
  }

  @Test
  @DisplayName("1_6_0 여정 run은 journeyId·journeyKind를 받고 여정 종류와 축이 맞아야 한다")
  void journeyKindMustFitAxis() {
    UUID journeyId = UUID.randomUUID();
    UUID ladderId = UUID.randomUUID();
    StartPayload extend =
        (StartPayload)
            accepted(
                RunSection.START,
                RunSamples.journeyStart(
                    RunKind.CHALLENGE, JourneyKind.EXTEND, Axis.DURATION, journeyId, ladderId));
    assertEquals(journeyId, extend.value().journeyId());
    assertEquals(JourneyKind.EXTEND, extend.value().journeyKind());
    accepted(
        RunSection.START,
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.REDUCE, Axis.DISTANCE, journeyId, ladderId));
    accepted(
        RunSection.START,
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.HOLD, Axis.DURATION, journeyId, ladderId));
    accepted(
        RunSection.START,
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.HOLD, Axis.DISTANCE, journeyId, ladderId));

    assertViolation(
        rejected(
            RunSection.START,
            RunSamples.journeyStart(
                RunKind.MAINTENANCE, JourneyKind.EXTEND, Axis.DISTANCE, journeyId, ladderId)),
        "not allowed for journeyKind EXTEND");
    assertViolation(
        rejected(
            RunSection.START,
            RunSamples.journeyStart(
                RunKind.MAINTENANCE, JourneyKind.REDUCE, Axis.DURATION, journeyId, ladderId)),
        "not allowed for journeyKind REDUCE");
    assertViolation(
        rejected(
            RunSection.START,
            RunSamples.journeyStart(
                    RunKind.MAINTENANCE, JourneyKind.REDUCE, Axis.DISTANCE, journeyId, ladderId)
                .withTargetDistanceMeters(null)),
        "targetDistanceMeters is required for DISTANCE");
    assertViolation(
        rejected(
            RunSection.START,
            RunSamples.journeyStart(
                    RunKind.MAINTENANCE, JourneyKind.REDUCE, Axis.DISTANCE, journeyId, ladderId)
                .withJourneyKind(null)),
        "journeyId·journeyKind must be both set");
  }

  @Test
  @DisplayName("1_6_0 필드가 없는 이전 run은 그대로 받고 null로 읽는다")
  void legacyRunWithoutNewFieldsIsAccepted() {
    ObjectNode start = dropFields(node(mapper, RunSamples.start()), RunSamples.START_1_6_0);
    ObjectNode tracking =
        dropFields(node(mapper, RunSamples.tracking()), RunSamples.TRACKING_1_6_0);
    ObjectNode report = dropFields(node(mapper, RunSamples.report()), RunSamples.REPORT_1_6_0);
    ((ObjectNode) report.get("recommendation")).remove("levelGuidance");

    RunStart s = ((StartPayload) accepted(RunSection.START, start)).value();
    Tracking t = ((TrackingPayload) accepted(RunSection.TRACKING, tracking)).value();
    Report r = ((ReportPayload) accepted(RunSection.REPORT, report)).value();

    assertNull(s.journeyId());
    assertNull(s.journeyKind());
    assertNull(t.maxContinuousDistanceMeters());
    assertNull(r.fixedTimeDistanceMeasurement());
    assertNotNull(r.recommendation());
    assertNull(r.recommendation().levelGuidance());
  }

  @Test
  @DisplayName("측정 run은 여정 필드를 채울 수 없다")
  void assessmentHasNoJourney() {
    RunStart assessment =
        RunSamples.start()
            .withKind(RunKind.ASSESSMENT)
            .withGoalSnapshot(
                new GoalSnapshot(
                    GoalSnapshotKind.ASSESSMENT,
                    null,
                    null,
                    null,
                    MeasurementConfiguration.COMFORTABLE,
                    5_400_000L))
            .withLadderId(null)
            .withCurrentStageNumber(null)
            .withSelectedStageNumber(null);
    accepted(RunSection.START, assessment);
    assertViolation(
        rejected(
            RunSection.START,
            assessment.withJourneyId(UUID.randomUUID()).withJourneyKind(JourneyKind.HOLD)),
        "must be null for ASSESSMENT");
  }

  @Test
  @DisplayName("새 run start의 축 RECORD는 422 INVALID_TRANSITION이다")
  void newRecordStartIsRejected() {
    RunStart record = RunSamples.legacyRecordStart(RunKind.MAINTENANCE);
    // 형식은 맞는 이전 값이라 400이 아니다. 서버에 없던 run으로 처음 저장할 때 거절한다.
    accepted(RunSection.START, record);

    BusinessRuleException e =
        assertThrows(BusinessRuleException.class, () -> validator.checkNewStart(record));
    assertEquals(ErrorCodes.INVALID_TRANSITION, e.getCode());
    assertEquals("LEGACY_VALUE", e.getDetails().get("reason"));
    validator.checkNewStart(RunSamples.start());
  }

  @Test
  @DisplayName("1_6_0 tracking·report 새 필드의 형식을 본다")
  void checksNewFieldShapes() {
    assertViolation(
        rejected(RunSection.TRACKING, RunSamples.tracking().withMaxContinuousDistanceMeters(-1.0)),
        "maxContinuousDistanceMeters");
    assertViolation(
        rejected(
            RunSection.REPORT,
            RunSamples.report().withFixedTimeDistanceMeasurement(RunSamples.fixedTimeDistance(0))),
        "fixedTimeDistanceMeasurement.fixedDurationMs");

    Report canClear =
        RunSamples.report()
            .withRecommendation(
                challengeRecommendation(new LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 7)));
    Report parsed = ((ReportPayload) accepted(RunSection.REPORT, canClear)).value();
    assertEquals(7, parsed.recommendation().levelGuidance().stageNumber());
    accepted(
        RunSection.REPORT,
        RunSamples.report()
            .withRecommendation(
                challengeRecommendation(new LevelGuidance(LevelGuidanceKind.TRY_AGAIN, null))));

    assertViolation(
        rejected(
            RunSection.REPORT,
            RunSamples.report()
                .withRecommendation(
                    challengeRecommendation(
                        new LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 31)))),
        "levelGuidance.stageNumber must be 1..30");
    assertViolation(
        rejected(
            RunSection.REPORT,
            RunSamples.report()
                .withRecommendation(
                    challengeRecommendation(new LevelGuidance(LevelGuidanceKind.TRY_AGAIN, 3)))),
        "levelGuidance.stageNumber must be set only");
    assertViolation(
        rejected(
            RunSection.REPORT,
            RunSamples.report()
                .withRecommendation(
                    new Recommendation(
                        RecommendationKind.MAINTENANCE,
                        null,
                        null,
                        null,
                        new LevelGuidance(LevelGuidanceKind.TRY_AGAIN, null)))),
        "recommendation.kind must be CHALLENGE");
  }

  @Test
  @DisplayName("확정된 고정 시간 안 거리는 바꿀 수 없고 비어 있으면 채운다")
  void fixedTimeDistanceIsFinalOnceSet() {
    Report empty = RunSamples.report();
    Report filled = empty.withFixedTimeDistanceMeasurement(RunSamples.fixedTimeDistance());
    validator.checkReportChange(empty, filled);

    Report changed =
        empty.withFixedTimeDistanceMeasurement(
            RunSamples.fixedTimeDistance().withDistanceMeters(4000.0));
    ConflictException e =
        assertThrows(ConflictException.class, () -> validator.checkReportChange(filled, changed));
    assertEquals("REPORT_FINALIZED", e.getDetails().get("reason"));
    assertEquals(
        List.of("fixedTimeDistanceMeasurement.distanceMeters"), e.getDetails().get("fields"));
  }

  @Test
  @DisplayName("사다리가 이 계정 여정의 사다리면 journeyId·journeyKind가 그 여정과 같아야 하고 이전 사다리는 여정 없이 받는다")
  void stageRunMustMatchLadderJourney() {
    UUID journeyId = UUID.randomUUID();
    UUID ladderId = UUID.randomUUID();
    var journey = new RunPayloadValidator.LadderJourney(journeyId, ladderId, JourneyKind.REDUCE);
    RunStart reduce =
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.REDUCE, Axis.DISTANCE, journeyId, ladderId);

    validator.checkJourney(reduce, List.of(journey));
    assertJourneyMismatch(
        reduce.withJourneyId(null).withJourneyKind(null), List.of(journey)); // 여정 사다리인데 여정 없음
    assertJourneyMismatch(reduce.withJourneyId(UUID.randomUUID()), List.of(journey));
    assertJourneyMismatch(reduce.withJourneyKind(JourneyKind.HOLD), List.of(journey)); // 종류가 여정과 다름

    // 여정에 속하지 않은 이전 사다리 run은 여정 없이 받는다.
    validator.checkJourney(RunSamples.start(), List.of());
    // 여정의 사다리는 늘 새 규칙으로 새로 만든 사다리다(004 FR-043도 이전 사다리를 기록용으로 남기고 새로 만든다). 그래서 업데이트 전
    // 앱이 outbox에 남긴 이전 사다리 run은 계정에 여정이 생긴 뒤에 와도 여정 필드 없이 받는다.
    var newLadderJourney =
        new RunPayloadValidator.LadderJourney(
            UUID.randomUUID(), UUID.randomUUID(), JourneyKind.REDUCE);
    validator.checkJourney(RunSamples.start(), List.of(newLadderJourney));
    // journeyId가 이 계정의 다른 사다리 여정이면 422다.
    var other =
        new RunPayloadValidator.LadderJourney(journeyId, UUID.randomUUID(), JourneyKind.REDUCE);
    assertJourneyMismatch(reduce, List.of(other));
    // 측정 run은 사다리·여정을 보지 않는다.
    validator.checkJourney(RunSamples.start().withKind(RunKind.ASSESSMENT), List.of(journey));
  }

  @Test
  @DisplayName("목표 거리 실측은 DISTANCE run과 이전 RECORD run에서 받고 시간 고정 run은 400이다")
  void targetDistanceMeasurementIsForDistanceRuns() {
    UUID journeyId = UUID.randomUUID();
    UUID ladderId = UUID.randomUUID();
    Report report = RunSamples.report();
    validator.checkAgainstStart(
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.REDUCE, Axis.DISTANCE, journeyId, ladderId),
        reportPayload(report));
    validator.checkAgainstStart(RunSamples.start(), reportPayload(report));
    validator.checkAgainstStart(
        RunSamples.legacyRecordStart(RunKind.MAINTENANCE), reportPayload(report));

    RunStart hold =
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.HOLD, Axis.DURATION, journeyId, ladderId);
    assertViolation(
        assertThrows(
            ValidationException.class,
            () -> validator.checkAgainstStart(hold, reportPayload(report))),
        "targetDistanceMeasurement is only for DISTANCE");
  }

  @Test
  @DisplayName("고정 시간 안 거리와 시작 목표 관계는 009 일관성 검사에서 422로 거절한다")
  void fixedTimeDistanceIsForExtendWithSameDuration() {
    var consistency =
        new com.learnrun.run.report.ReportConsistencyValidator(
            new com.learnrun.run.report.ReportValidationRules(
                mapper,
                new org.springframework.core.io.ClassPathResource("rules/report-rules.json")));
    UUID journeyId = UUID.randomUUID();
    UUID ladderId = UUID.randomUUID();
    Report report =
        RunSamples.report()
            .withTargetDistanceMeasurement(null)
            .withFixedTimeDistanceMeasurement(RunSamples.fixedTimeDistance());
    RunStart extend =
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.EXTEND, Axis.DURATION, journeyId, ladderId);
    consistency.check(extend, report);
    var mismatch =
        report.withFixedTimeDistanceMeasurement(
            RunSamples.fixedTimeDistance(RunSamples.FIXED_DURATION_MS + 60_000));
    // payload 자체는 올바르다. 시작 목표와의 관계 오류는 400 대신 REPORT_INCONSISTENT다.
    validator.checkAgainstStart(extend, reportPayload(mismatch));
    var duration =
        assertThrows(BusinessRuleException.class, () -> consistency.check(extend, mismatch));
    assertEquals("REPORT_INCONSISTENT", duration.getDetails().get("reason"));
    for (JourneyKind kind : List.of(JourneyKind.HOLD, JourneyKind.REDUCE)) {
      var start =
          RunSamples.journeyStart(
              RunKind.MAINTENANCE,
              kind,
              kind == JourneyKind.HOLD ? Axis.DURATION : Axis.DISTANCE,
              journeyId,
              ladderId);
      var error = assertThrows(BusinessRuleException.class, () -> consistency.check(start, report));
      assertEquals("REPORT_INCONSISTENT", error.getDetails().get("reason"));
    }
  }

  @Test
  @DisplayName("가장 긴 연속 구간 거리는 HOLD DISTANCE run에만 총 거리 이하로 받는다")
  void maxContinuousDistanceIsForHoldDistance() {
    UUID journeyId = UUID.randomUUID();
    UUID ladderId = UUID.randomUUID();
    Tracking tracking = RunSamples.tracking().withMaxContinuousDistanceMeters(4200.0);
    validator.checkAgainstStart(
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.HOLD, Axis.DISTANCE, journeyId, ladderId),
        new TrackingPayload(tracking, Set.of()));

    for (RunStart start :
        List.of(
            RunSamples.journeyStart(
                RunKind.MAINTENANCE, JourneyKind.HOLD, Axis.DURATION, journeyId, ladderId),
            RunSamples.journeyStart(
                RunKind.MAINTENANCE, JourneyKind.REDUCE, Axis.DISTANCE, journeyId, ladderId),
            RunSamples.start())) {
      assertViolation(
          assertThrows(
              ValidationException.class,
              () -> validator.checkAgainstStart(start, new TrackingPayload(tracking, Set.of()))),
          "maxContinuousDistanceMeters is only for HOLD DISTANCE");
    }
    assertViolation(
        rejected(RunSection.TRACKING, tracking.withMaxContinuousDistanceMeters(5000.1)),
        "maxContinuousDistanceMeters must be <= distanceMeters");
  }

  private void assertJourneyMismatch(
      RunStart start, List<RunPayloadValidator.LadderJourney> journeys) {
    BusinessRuleException e =
        assertThrows(BusinessRuleException.class, () -> validator.checkJourney(start, journeys));
    assertEquals(ErrorCodes.INVALID_TRANSITION, e.getCode());
    assertEquals("JOURNEY_MISMATCH", e.getDetails().get("reason"));
  }

  private static ReportPayload reportPayload(Report report) {
    return new ReportPayload(report, Set.of());
  }

  @Test
  @DisplayName("fatigueEvaluation·improvement·elevationProfile 형식을 본다")
  void checksSummaryEvaluationImprovementAndElevation() {
    FatigueEvaluation badEvaluation =
        RunSamples.fatigueEvaluation().withEvaluated(false).withNotEvaluatedReason(null);
    assertViolation(
        rejected(RunSection.TRACKING, RunSamples.tracking().withFatigueEvaluation(badEvaluation)),
        "notEvaluatedReason");

    Report badImprovement =
        RunSamples.report()
            .withImprovement(new Improvement(ImprovementKind.FAST, "k", Map.of("x", Double.NaN)));
    assertViolation(rejected(RunSection.REPORT, badImprovement), "improvement.numbers");
    ElevationProfile tooMany =
        new ElevationProfile(
            "copernicus-glo30",
            IntStream.rangeClosed(0, 4000)
                .mapToObj(it -> new ElevationPoint(it * 10.0, 30.0))
                .toList(),
            RunSamples.ENDED_AT);
    assertViolation(
        rejected(RunSection.REPORT, RunSamples.report().withElevationProfile(tooMany)),
        "elevationProfile.points");
  }

  @Test
  @DisplayName("판정은 PENDING만 finalizedAt이 null이고 확정 뒤 덮어쓸 수 없다")
  void judgementFinalizedRules() {
    Judgement pendingWithTime =
        RunSamples.judgement(JudgementStatus.PENDING).withFinalizedAt(RunSamples.ENDED_AT);
    assertViolation(rejected(RunSection.JUDGEMENT, pendingWithTime), "finalizedAt");

    Judgement passed = RunSamples.judgement(JudgementStatus.PASSED);
    ConflictException overwrite =
        assertThrows(
            ConflictException.class,
            () ->
                validator.checkJudgementChange(
                    RunKind.MAINTENANCE, passed, RunSamples.judgement(JudgementStatus.FAILED)));
    assertEquals("JUDGEMENT_FINALIZED", overwrite.getDetails().get("reason"));
  }

  @Test
  @DisplayName("배치는 지원하는 contractVersion과 1~100개 항목만 받는다")
  void batchVersionAndSize() {
    RunMutation item =
        new RunMutation(
            UUID.randomUUID(),
            UUID.randomUUID(),
            RunSection.JUDGEMENT,
            0,
            node(mapper, RunSamples.judgement()));
    assertThrows(
        ValidationException.class, () -> validator.validate(new RunBatch("2.0.0", List.of(item))));
    assertThrows(
        ValidationException.class, () -> validator.validate(new RunBatch("1.1.0", List.of())));
    assertThrows(
        ValidationException.class,
        () ->
            validator.validate(
                new RunBatch(
                    "1.1.0",
                    IntStream.range(0, 101)
                        .mapToObj(i -> item.withMutationId(UUID.randomUUID()))
                        .toList())));
    assertEquals(1, validator.validate(new RunBatch("1.0.0", List.of(item))).size());
  }

  @Test
  @DisplayName("목록 안 null 원소는 경로를 붙여 400이다")
  void nullListElementsAreRejectedWithPath() {
    ObjectNode pauses = node(mapper, RunSamples.tracking());
    pauses.putArray("pauses").addNull();
    assertViolation(rejectedNode(RunSection.TRACKING, pauses), "pauses[0] must not be null");

    ObjectNode routePoints = node(mapper, RunSamples.tracking());
    ((ArrayNode) routePoints.get("routePoints")).addNull();
    assertViolation(
        rejectedNode(RunSection.TRACKING, routePoints), "routePoints[2] must not be null");

    ObjectNode painAreas = node(mapper, RunSamples.start());
    ((ObjectNode) painAreas.get("checkIn")).putArray("painAreas").addNull();
    assertViolation(
        rejectedNode(RunSection.START, painAreas), "checkIn.painAreas[0] must not be null");
  }

  @Test
  @DisplayName("Map 안 null 값은 경로를 붙여 400이다")
  void nullMapValuesAreRejectedWithPath() {
    ObjectNode evidence =
        node(mapper, RunSamples.tracking().withFatigueSignals(List.of(RunSamples.fatigueSignal())));
    ((ObjectNode) evidence.get("fatigueSignals").get(0)).putObject("evidence").putNull("x");
    assertViolation(
        rejectedNode(RunSection.TRACKING, evidence),
        "fatigueSignals[0].evidence.x must not be null");

    ObjectNode numbers = node(mapper, RunSamples.report());
    ((ObjectNode) numbers.get("improvement")).putObject("numbers").putNull("x");
    assertViolation(
        rejectedNode(RunSection.REPORT, numbers), "improvement.numbers.x must not be null");
  }

  @Test
  @DisplayName("선택 필드 목록은 record 구성 요소이고 keepStored가 1_1_0 필드를 모두 지킨다")
  void optionalFieldsMatchRecordsAndKeepStored() throws Exception {
    Field field = RunPayloadValidator.class.getDeclaredField("OPTIONAL_FIELDS");
    field.setAccessible(true);
    @SuppressWarnings("unchecked")
    Map<Class<?>, Set<String>> optional = (Map<Class<?>, Set<String>>) field.get(null);
    optional.forEach(
        (type, names) ->
            assertTrue(
                componentNames(type).containsAll(names),
                type.getSimpleName() + "에 없는 선택 필드: " + names));
    assertEquals(Set.of(RunSamples.TRACKING_1_1_0), RunPayloadValidator.TRACKING_1_1_0);
    assertEquals(Set.of(RunSamples.REPORT_1_1_0), RunPayloadValidator.REPORT_1_1_0);
    assertEquals(Set.of(RunSamples.START_1_6_0), RunPayloadValidator.START_1_6_0);
    assertEquals(Set.of(RunSamples.TRACKING_1_6_0), RunPayloadValidator.TRACKING_1_6_0);
    assertEquals(Set.of(RunSamples.REPORT_1_6_0), RunPayloadValidator.REPORT_1_6_0);

    // 1.1.0·1.6.0 필드가 빠진 재전송은 저장된 값을 지키고 나머지는 새 값을 쓴다.
    Tracking storedTracking =
        RunSamples.tracking()
            .withSegments(List.of(RunSamples.segment(0, TrackSegmentKind.STOPPED_EXCLUDED, 0, 60L)))
            .withFatigueEvaluation(RunSamples.fatigueEvaluation())
            .withMaxContinuousDistanceMeters(4200.0);
    ObjectNode legacyTracking =
        dropFields(
                dropFields(node(mapper, RunSamples.tracking()), RunSamples.TRACKING_1_1_0),
                RunSamples.TRACKING_1_6_0)
            .put("distanceMeters", 5100.0);
    TrackingPayload trackingPayload =
        (TrackingPayload) accepted(RunSection.TRACKING, legacyTracking, "1.0.0");
    assertKeptOnlyOptional(
        union(RunPayloadValidator.TRACKING_1_1_0, RunPayloadValidator.TRACKING_1_6_0),
        storedTracking,
        trackingPayload.value(),
        RunSyncService.keepStored(trackingPayload, storedTracking));

    LevelGuidance guidance = new LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 5);
    Report storedReport =
        RunSamples.report(true, 0.04, GapSource.DEM)
            .withFixedTimeDistanceMeasurement(RunSamples.fixedTimeDistance())
            .withRecommendation(challengeRecommendation(guidance));
    ObjectNode legacyReport =
        dropFields(
                dropFields(
                    node(
                        mapper,
                        RunSamples.report().withRecommendation(challengeRecommendation(null))),
                    RunSamples.REPORT_1_1_0),
                RunSamples.REPORT_1_6_0)
            .put("perceivedExertion", 4);
    ((ObjectNode) legacyReport.get("recommendation")).remove("levelGuidance");
    ReportPayload reportPayload =
        (ReportPayload) accepted(RunSection.REPORT, legacyReport, "1.0.0");
    Report merged = RunSyncService.keepStored(reportPayload, storedReport);
    assertKeptOnlyOptional(
        union(
            union(RunPayloadValidator.REPORT_1_1_0, RunPayloadValidator.REPORT_1_6_0),
            Set.of("recommendation")),
        storedReport,
        reportPayload.value(),
        merged);
    assertEquals(guidance, merged.recommendation().levelGuidance());

    // levelGuidance 키를 null로 보내면 저장된 값을 지키지 않고 그대로 받는다(지우는 것은 checkReportChange가 막는다).
    ObjectNode explicitNull =
        node(mapper, RunSamples.report().withRecommendation(challengeRecommendation(null)));
    ReportPayload explicitPayload =
        (ReportPayload) accepted(RunSection.REPORT, explicitNull, "1.1.0");
    assertNull(
        RunSyncService.keepStored(explicitPayload, storedReport).recommendation().levelGuidance());
  }

  private static Recommendation challengeRecommendation(LevelGuidance guidance) {
    return new Recommendation(RecommendationKind.CHALLENGE, "GO", null, null, guidance);
  }

  private static Set<String> union(Set<String> a, Set<String> b) {
    Set<String> all = new HashSet<>(a);
    all.addAll(b);
    return all;
  }

  private static Set<String> componentNames(Class<?> type) {
    Set<String> names = new HashSet<>();
    for (RecordComponent c : type.getRecordComponents()) names.add(c.getName());
    return names;
  }

  private static void assertKeptOnlyOptional(
      Set<String> optional, Record stored, Record sent, Record merged) throws Exception {
    for (RecordComponent c : stored.getClass().getRecordComponents()) {
      Method accessor = c.getAccessor();
      Object expected =
          optional.contains(c.getName()) ? accessor.invoke(stored) : accessor.invoke(sent);
      assertEquals(expected, accessor.invoke(merged), c.getName());
    }
  }

  // 같은 값으로 새 인스턴스를 만든다.
  private static Tracking copy(Tracking t) {
    return t.withSegments(List.copyOf(t.segments()));
  }

  private RunPayload accepted(RunSection section, Object payload) {
    return accepted(section, payload, "1.1.0");
  }

  private RunPayload accepted(RunSection section, Object payload, String version) {
    ObjectNode node = payload instanceof ObjectNode o ? o : node(mapper, payload);
    List<ParsedMutation> parsed =
        validator.validate(
            new RunBatch(
                version,
                List.of(new RunMutation(UUID.randomUUID(), UUID.randomUUID(), section, 0, node))));
    assertEquals(1, parsed.size());
    return parsed.get(0).payload();
  }

  private ValidationException rejected(RunSection section, Object payload) {
    return rejectedNode(section, node(mapper, payload));
  }

  private ValidationException rejectedNode(RunSection section, ObjectNode payload) {
    return assertThrows(
        ValidationException.class,
        () ->
            validator.validate(
                new RunBatch(
                    "1.1.0",
                    List.of(
                        new RunMutation(
                            UUID.randomUUID(), UUID.randomUUID(), section, 0, payload)))));
  }

  private static void assertViolation(ValidationException e, String fragment) {
    String text = String.join(" ", e.getDetails().values().stream().map(String::valueOf).toList());
    assertTrue(text.contains(fragment), "'" + fragment + "' 위반이 없다: " + text);
  }
}
