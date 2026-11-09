package com.learnrun.training;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.run.*;
import com.learnrun.stage.RunKind;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 원본 영역은 통째로 복사하지 않는다. 학습에 허용한 값만 명시적으로 옮긴다. */
@Component
@RequiredArgsConstructor
public class TrainingRecordMapper {
  private static final Set<String> CAUSES =
      Set.of("CADENCE_DROP", "PACE_SLOWDOWN", "PACE_UNSTABLE", "HR_OVER_LIMIT", "HR_DRIFT");
  private static final Set<String> EVIDENCE =
      Set.of(
          "baselineCadenceSpm",
          "cadenceAtDetectSpm",
          "laterCadenceSpm",
          "cadenceRatio",
          "baselineGapPaceSecPerKm",
          "gapPaceAtDetectSecPerKm",
          "laterGapPaceSecPerKm",
          "paceRatio",
          "gapAvailable",
          "baselinePaceRangeSecPerKm",
          "recentPaceRangeSecPerKm",
          "rangeRatio",
          "hrLimitBpm",
          "hrAtDetectBpm",
          "overloadMs",
          "stopAdvice",
          "firstHalfHrPerSpeed",
          "secondHalfHrPerSpeed",
          "decouplingPct",
          "paceDiffPct",
          "hrRisePct");
  private final ObjectMapper mapper;
  private final FeedbackInputAssembler feedback;

  public Values map(RunStart start, Tracking tracking, Report report, Judgement judgement) {
    return map(start, tracking, report, judgement, null);
  }

  /**
   * @param journeyRefKey 시작 당시 여정의 여정 구분 키({@link PseudonymLinkRepository#journeyRefKey}). 측정과
   *     1.6.0 전 run은 null이다.
   */
  public Values map(
      RunStart start, Tracking tracking, Report report, Judgement judgement, UUID journeyRefKey) {
    var goal =
        start.kind() == RunKind.CHALLENGE
            ? start.challengeGoal()
            : start.goalSnapshot() == null ? null : start.goalSnapshot().goal();
    var checkIn = start.checkIn();
    ObjectNode conditions =
        object(
            "kind",
            start.kind(),
            "axis",
            start.axis(),
            // 1.6.0 여정 종류만 담는다. 원본 journeyId는 원본 사다리 식별자처럼 담지 않는다.
            "journeyKind",
            start.journeyKind(),
            "journeyRefKey",
            start.journeyId() == null ? null : journeyRefKey,
            "currentStage",
            start.currentStageNumber(),
            "selectedStage",
            start.selectedStageNumber(),
            "challengeStage",
            start.challengeStageNumber(),
            "goal",
            goal,
            "targetPace",
            start.targetPace(),
            "checkIn",
            checkIn == null
                ? null
                : object(
                    "pain",
                    checkIn.pain(),
                    "painAreas",
                    checkIn.painAreas(),
                    "fatigue",
                    checkIn.fatigue()));
    JsonNode cadence = null;
    JsonNode heartRate = null;
    if (tracking != null) {
      var summary =
          feedback.assemble(start, tracking, report, new FeedbackInputAssembler.Extras(null, null));
      if (summary.cadenceAvgSpm() != null)
        cadence =
            object(
                "avg",
                summary.cadenceAvgSpm(),
                "early",
                summary.cadenceEarlySpm(),
                "late",
                summary.cadenceLateSpm());
      if (start.mode() != RunMode.PHONE) {
        var trusted =
            tracking.heartRateSamples() == null
                ? List.<HeartRateSample>of()
                : tracking.heartRateSamples().stream().filter(HeartRateSample::trusted).toList();
        if (!trusted.isEmpty() || summary.heartRateDriftPercent() != null) {
          heartRate =
              object(
                  "avg",
                  trusted.isEmpty()
                      ? null
                      : trusted.stream().mapToInt(HeartRateSample::bpm).average().orElseThrow(),
                  "max",
                  trusted.isEmpty()
                      ? null
                      : trusted.stream().mapToInt(HeartRateSample::bpm).max().orElseThrow(),
                  "drift",
                  summary.heartRateDriftPercent());
        }
      }
    }
    ObjectNode outcome =
        object(
            "inRangeTimeRatio",
            report == null ? null : report.inRangeTimeRatio(),
            "passed",
            report == null ? null : report.passed(),
            "judgementStatus",
            judgement == null ? null : judgement.status(),
            "promotionApplied",
            judgement == null ? null : judgement.promotionApplied(),
            "perceivedExertion",
            report == null ? null : report.perceivedExertion(),
            "distanceMeters",
            tracking == null ? null : tracking.distanceMeters(),
            "movingMs",
            tracking == null ? null : tracking.movingMs(),
            "splitPaces",
            tracking == null ? null : splits(tracking.splits()),
            "gapSplitPaces",
            tracking == null ? null : splits(tracking.gapSplits()),
            "cadence",
            cadence,
            "heartRate",
            heartRate,
            "fixedTimeDistance",
            fixedTimeDistance(report),
            "maxContinuousDistanceMeters",
            tracking == null ? null : tracking.maxContinuousDistanceMeters());
    ObjectNode signals =
        object(
            "fatigue",
            tracking == null || tracking.fatigueSignals() == null
                ? null
                : tracking.fatigueSignals().stream().map(this::fatigue).toList(),
            "voice",
            tracking == null || tracking.voiceLogs() == null
                ? null
                : tracking.voiceLogs().stream()
                    .map(
                        voice ->
                            object(
                                "phraseKey",
                                voice.phraseKey(),
                                "triggerKind",
                                tracking.fatigueSignals() == null
                                    ? null
                                    : tracking.fatigueSignals().stream()
                                        .filter(s -> s.id().equals(voice.triggerSignalId()))
                                        .map(FatigueSignal::kind)
                                        .findFirst()
                                        .orElse(null)))
                    .toList());
    var evaluation = tracking == null ? null : tracking.fatigueEvaluation();
    signals.set(
        "fatigueEvaluation",
        evaluation == null
            ? mapper.nullNode()
            : object(
                "evaluated",
                evaluation.evaluated(),
                "notEvaluatedReason",
                evaluation.notEvaluatedReason(),
                "cadenceAvailable",
                evaluation.cadenceAvailable(),
                "gapAvailable",
                evaluation.gapAvailable(),
                "hrLimitBpm",
                evaluation.hrLimitBpm(),
                "hrLimitSource",
                evaluation.hrLimitSource(),
                "decouplingPct",
                evaluation.decouplingPct(),
                "driftDetected",
                evaluation.driftDetected(),
                "overloadTotalMs",
                evaluation.overloadTotalMs()));
    var recommendation = report == null ? null : report.recommendation();
    return new Values(
        conditions,
        outcome,
        signals,
        recommendation == null
            ? mapper.nullNode()
            : object(
                "kind",
                recommendation.kind(),
                "userChoice",
                recommendation.userChoice(),
                "levelGuidance",
                recommendation.levelGuidance() == null
                    ? null
                    : object(
                        "kind",
                        recommendation.levelGuidance().kind(),
                        "stageNumber",
                        recommendation.levelGuidance().stageNumber())),
        object(
            "weather",
            tracking == null || tracking.weather() == null
                ? null
                : tracking.weather().stream()
                    .map(
                        w ->
                            object(
                                "windSpeedMps",
                                w.windSpeedMps(),
                                "windDirectionDegrees",
                                w.windDirectionDegrees()))
                    .toList()));
  }

  /** 늘리기 여정의 고정 시간 안 거리. 원본 러닝 시각인 reachedAt·calculatedAt은 옮기지 않는다. */
  private ObjectNode fixedTimeDistance(Report report) {
    var measurement = report == null ? null : report.fixedTimeDistanceMeasurement();
    return measurement == null
        ? null
        : object(
            "fixedDurationMs",
            measurement.fixedDurationMs(),
            "distanceMeters",
            measurement.distanceMeters());
  }

  private ObjectNode fatigue(FatigueSignal signal) {
    ObjectNode evidence = mapper.createObjectNode();
    if (signal.evidence() != null)
      signal
          .evidence()
          .forEach(
              (key, value) -> {
                if (EVIDENCE.contains(key) && value != null && Double.isFinite(value))
                  evidence.put(key, value);
              });
    return object(
        "kind",
        signal.kind(),
        "causes",
        signal.causes() == null ? null : signal.causes().stream().filter(CAUSES::contains).toList(),
        "evidence",
        evidence,
        "spoken",
        signal.spoken());
  }

  private List<JsonNode> splits(List<Split> splits) {
    return splits == null
        ? null
        : splits.stream()
            .<JsonNode>map(s -> object("index", s.index(), "paceSecPerKm", s.paceSecPerKm()))
            .toList();
  }

  private ObjectNode object(Object... pairs) {
    ObjectNode node = mapper.createObjectNode();
    for (int i = 0; i < pairs.length; i += 2)
      node.set((String) pairs[i], mapper.valueToTree(pairs[i + 1]));
    return node;
  }

  public record Values(
      JsonNode startConditions,
      JsonNode outcome,
      JsonNode signals,
      JsonNode recommendation,
      JsonNode environment) {}
}
