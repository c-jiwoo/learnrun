package com.learnrun.training;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.run.*;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TrainingRecordMapperTest {
  private final TrainingRecordMapper mapper =
      new TrainingRecordMapper(
          new ObjectMapper().findAndRegisterModules(), new FeedbackInputAssembler());

  static Tracking richTracking() {
    var start = RunSamples.STARTED_AT;
    UUID signalId = UUID.randomUUID();
    return RunSamples.tracking()
        .withGapSplits(List.of(new Split(0, 1000, 350_000, 350.0)))
        .withCadenceSamples(
            List.of(
                new CadenceSample(0, start, 160.0, CadenceSource.WATCH),
                new CadenceSample(1, start.plusSeconds(15), 170.0, CadenceSource.WATCH),
                new CadenceSample(2, start.plusSeconds(30), 180.0, CadenceSource.WATCH)))
        .withHeartRateSamples(
            List.of(
                new HeartRateSample(
                    0, start.plusSeconds(10), 140, true, HeartRateSource.WATCH_LIVE),
                new HeartRateSample(
                    1, start.plusSeconds(20), 160, true, HeartRateSource.WATCH_LIVE),
                new HeartRateSample(
                    2, start.plusSeconds(30), 200, false, HeartRateSource.HEALTH_CONNECT)))
        .withFatigueSignals(
            List.of(
                new FatigueSignal(
                    signalId,
                    FatigueSignalKind.FATIGUE,
                    start.plusSeconds(1200),
                    start.plusSeconds(1300),
                    List.of("CADENCE_DROP", "PACE_SLOWDOWN"),
                    Map.of(
                        "baselineCadenceSpm", 172.0, "laterCadenceSpm", 160.0, "paceRatio", 1.12),
                    false,
                    true,
                    "fatigue-1.0.0"),
                new FatigueSignal(
                    UUID.randomUUID(),
                    FatigueSignalKind.OVERLOAD,
                    start.plusSeconds(300),
                    start.plusSeconds(420),
                    List.of("HR_OVER_LIMIT"),
                    Map.of(
                        "hrLimitBpm", 160.0,
                        "hrAtDetectBpm", 170.0,
                        "overloadMs", 120_000.0,
                        "stopAdvice", 0.0),
                    false,
                    true,
                    "fatigue-1.0.0"),
                new FatigueSignal(
                    UUID.randomUUID(),
                    FatigueSignalKind.OVERLOAD,
                    start.plusSeconds(1080),
                    start.plusSeconds(1380),
                    List.of("HR_OVER_LIMIT"),
                    Map.of(
                        "hrLimitBpm", 160.0,
                        "hrAtDetectBpm", 170.0,
                        "overloadMs", 300_000.0,
                        "stopAdvice", 1.0),
                    false,
                    true,
                    "fatigue-1.0.0")))
        .withVoiceLogs(
            List.of(
                new VoiceLog(
                    start.plusSeconds(1201),
                    "fatigue.cadence",
                    "원문은 수집하지 않는다",
                    signalId,
                    false,
                    "008-1")))
        .withFatigueEvaluation(
            RunSamples.fatigueEvaluation()
                .withDecouplingPct(7.5)
                .withDriftDetected(true)
                .withOverloadTotalMs(180_000L));
  }

  @Test
  void TR_FIELD_MAP_preservesRealTypedSourcesAndOwnerEnumMeanings() {
    var start = RunSamples.start().withMode(RunMode.PHONE_WATCH);
    var tracking = richTracking();
    var report =
        RunSamples.report()
            .withRecommendation(
                new Recommendation(
                    RecommendationKind.CHALLENGE, null, "ACKNOWLEDGED", RunSamples.ENDED_AT, null));
    var mapped =
        mapper.map(start, tracking, report, RunSamples.judgement(JudgementStatus.PASSED, true));
    var conditions = mapped.startConditions();
    assertTrue(conditions.path("checkIn").path("pain").asBoolean());
    assertEquals("KNEE", conditions.path("checkIn").path("painAreas").get(0).asText());
    assertEquals(2, conditions.path("checkIn").path("fatigue").asInt());
    assertEquals(5000.0, conditions.path("goal").path("distanceMeters").asDouble());
    assertEquals(1_800_000, conditions.path("goal").path("targetTimeMs").asLong());
    assertEquals("DISTANCE", conditions.path("axis").asText());
    assertEquals(3, conditions.path("selectedStage").asInt());
    assertFalse(conditions.has("ladderId"));
    assertFalse(conditions.toString().contains(start.ladderId().toString()));
    var outcome = mapped.outcome();
    assertEquals(0.82, outcome.path("inRangeTimeRatio").asDouble());
    assertTrue(outcome.path("passed").asBoolean());
    assertTrue(outcome.path("promotionApplied").asBoolean());
    assertEquals("PASSED", outcome.path("judgementStatus").asText());
    assertEquals(3, outcome.path("perceivedExertion").asInt());
    assertEquals(tracking.distanceMeters(), outcome.path("distanceMeters").asDouble());
    assertEquals(tracking.movingMs(), outcome.path("movingMs").asLong());
    assertEquals(360.0, outcome.path("splitPaces").get(0).path("paceSecPerKm").asDouble());
    assertEquals(350.0, outcome.path("gapSplitPaces").get(0).path("paceSecPerKm").asDouble());
    assertEquals(170.0, outcome.path("cadence").path("avg").asDouble());
    assertEquals(160.0, outcome.path("cadence").path("early").asDouble());
    assertEquals(180.0, outcome.path("cadence").path("late").asDouble());
    assertEquals(150.0, outcome.path("heartRate").path("avg").asDouble());
    assertEquals(160, outcome.path("heartRate").path("max").asInt());
    assertEquals(7.5, outcome.path("heartRate").path("drift").asDouble());
    var signal = mapped.signals().path("fatigue").get(0);
    assertEquals("FATIGUE", signal.path("kind").asText());
    assertEquals("PACE_SLOWDOWN", signal.path("causes").get(1).asText());
    assertEquals(172.0, signal.path("evidence").path("baselineCadenceSpm").asDouble());
    assertEquals(160.0, signal.path("evidence").path("laterCadenceSpm").asDouble());
    assertEquals(1.12, signal.path("evidence").path("paceRatio").asDouble());
    assertTrue(signal.path("spoken").asBoolean());
    for (int index = 1; index <= 2; index++) {
      var source = tracking.fatigueSignals().get(index);
      var overload = mapped.signals().path("fatigue").get(index);
      assertEquals("OVERLOAD", overload.path("kind").asText());
      assertEquals("HR_OVER_LIMIT", overload.path("causes").get(0).asText());
      for (String key : List.of("hrLimitBpm", "hrAtDetectBpm", "overloadMs", "stopAdvice")) {
        assertTrue(overload.path("evidence").path(key).isNumber(), key);
        assertEquals(
            source.evidence().get(key).doubleValue(),
            overload.path("evidence").path(key).asDouble(),
            key);
      }
    }
    assertEquals(
        "fatigue.cadence", mapped.signals().path("voice").get(0).path("phraseKey").asText());
    assertEquals("FATIGUE", mapped.signals().path("voice").get(0).path("triggerKind").asText());
    assertEquals(
        180_000L, mapped.signals().path("fatigueEvaluation").path("overloadTotalMs").asLong());
    assertEquals(7.5, mapped.signals().path("fatigueEvaluation").path("decouplingPct").asDouble());
    assertEquals("ACKNOWLEDGED", mapped.recommendation().path("userChoice").asText());
    assertEquals(2.5, mapped.environment().path("weather").get(0).path("windSpeedMps").asDouble());
    assertEquals(
        270.0, mapped.environment().path("weather").get(0).path("windDirectionDegrees").asDouble());
  }

  @Test
  void TR_FIELD_MAP_missingAreasStayNullAndPhoneDoesNotAcquireWatchHeartRate() {
    var mapped = mapper.map(RunSamples.start().withCheckIn(null), null, null, null);
    assertTrue(mapped.startConditions().path("checkIn").isNull());
    for (String field :
        List.of(
            "passed",
            "promotionApplied",
            "distanceMeters",
            "movingMs",
            "perceivedExertion",
            "cadence",
            "heartRate")) assertTrue(mapped.outcome().path(field).isNull(), field);
    assertTrue(mapped.signals().path("fatigue").isNull());
    assertTrue(mapped.signals().path("fatigueEvaluation").isNull());
    assertTrue(mapped.recommendation().isNull());
    assertTrue(mapped.environment().path("weather").isNull());
    assertTrue(
        mapper
            .map(RunSamples.start(), richTracking(), null, null)
            .outcome()
            .path("heartRate")
            .isNull());
  }

  @Test
  void TR_FIELD_MAP_contract160JourneyValuesWithoutRawJourneyId() {
    UUID journeyId = UUID.randomUUID();
    var start =
        RunSamples.journeyStart(
                RunKind.CHALLENGE, JourneyKind.EXTEND, Axis.DURATION, journeyId, UUID.randomUUID())
            .withCurrentStageNumber(2)
            .withSelectedStageNumber(2)
            .withChallengeStageNumber(3);
    var report =
        RunSamples.report()
            .withTargetDistanceMeasurement(null)
            .withFixedTimeDistanceMeasurement(RunSamples.fixedTimeDistance())
            .withRecommendation(
                new Recommendation(
                    RecommendationKind.CHALLENGE,
                    null,
                    "ACKNOWLEDGED",
                    RunSamples.ENDED_AT,
                    new LevelGuidance(LevelGuidanceKind.CAN_CLEAR_HIGHER, 5)));
    UUID journeyRefKey = UUID.randomUUID();
    var mapped = mapper.map(start, RunSamples.tracking(), report, null, journeyRefKey);
    var conditions = mapped.startConditions();
    assertEquals(journeyRefKey.toString(), conditions.path("journeyRefKey").asText());
    // 1.6.0 스테이지 번호는 여정 안 번호라 여정 종류와 함께 둔다.
    assertEquals("EXTEND", conditions.path("journeyKind").asText());
    assertEquals(2, conditions.path("currentStage").asInt());
    assertEquals(2, conditions.path("selectedStage").asInt());
    assertEquals(3, conditions.path("challengeStage").asInt());
    var fixed = mapped.outcome().path("fixedTimeDistance");
    assertEquals(RunSamples.FIXED_DURATION_MS, fixed.path("fixedDurationMs").asLong());
    assertEquals(5050.0, fixed.path("distanceMeters").asDouble());
    // 원본 러닝 시각(reachedAt·calculatedAt)은 옮기지 않는다.
    assertFalse(fixed.has("reachedAt"));
    assertFalse(fixed.has("calculatedAt"));
    assertTrue(mapped.outcome().path("maxContinuousDistanceMeters").isNull());
    var guidance = mapped.recommendation().path("levelGuidance");
    assertEquals("CAN_CLEAR_HIGHER", guidance.path("kind").asText());
    assertEquals(5, guidance.path("stageNumber").asInt());
    for (var node :
        List.of(
            conditions,
            mapped.outcome(),
            mapped.signals(),
            mapped.recommendation(),
            mapped.environment())) {
      assertFalse(node.toString().contains(journeyId.toString()));
      assertFalse(node.toString().contains("journeyId"));
    }

    var hold =
        RunSamples.journeyStart(
            RunKind.MAINTENANCE, JourneyKind.HOLD, Axis.DISTANCE, journeyId, UUID.randomUUID());
    var holdMapped =
        mapper.map(
            hold,
            RunSamples.tracking().withMaxContinuousDistanceMeters(3200.0),
            RunSamples.report()
                .withRecommendation(
                    new Recommendation(
                        RecommendationKind.CHALLENGE,
                        null,
                        null,
                        null,
                        new LevelGuidance(LevelGuidanceKind.TRY_AGAIN, null))),
            null);
    assertEquals("HOLD", holdMapped.startConditions().path("journeyKind").asText());
    assertEquals(3200.0, holdMapped.outcome().path("maxContinuousDistanceMeters").asDouble());
    assertTrue(holdMapped.outcome().path("fixedTimeDistance").isNull());
    assertEquals(
        "TRY_AGAIN", holdMapped.recommendation().path("levelGuidance").path("kind").asText());
    assertTrue(holdMapped.recommendation().path("levelGuidance").path("stageNumber").isNull());
  }

  @Test
  void TR_FIELD_MAP_pre160RunKeepsJourneyValuesNull() {
    var mapped = mapper.map(RunSamples.start(), RunSamples.tracking(), RunSamples.report(), null);
    assertTrue(mapped.startConditions().has("journeyKind"));
    assertTrue(mapped.startConditions().path("journeyKind").isNull());
    assertTrue(mapped.startConditions().path("journeyRefKey").isNull());
    // 여정 없는 run에는 키가 잘못 넘어와도 담지 않는다.
    assertTrue(
        mapper
            .map(RunSamples.start(), null, null, null, UUID.randomUUID())
            .startConditions()
            .path("journeyRefKey")
            .isNull());
    assertTrue(mapped.outcome().path("fixedTimeDistance").isNull());
    assertTrue(mapped.outcome().path("maxContinuousDistanceMeters").isNull());
    assertTrue(mapped.recommendation().has("levelGuidance"));
    assertTrue(mapped.recommendation().path("levelGuidance").isNull());
  }
}
