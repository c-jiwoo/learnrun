package com.learnrun.run;

import java.time.Instant;
import java.util.List;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record Tracking(
    @Nullable Instant endedAt,
    long elapsedMs,
    long movingMs,
    @Nullable Long maxContinuousMovingMs,
    @Nullable Boolean durationGoalAchieved,
    double distanceMeters,
    @Nullable Double averagePaceSecPerKm,
    List<RoutePoint> routePoints,
    List<Split> splits,
    List<Split> gapSplits,
    List<CadenceSample> cadenceSamples,
    @Nullable Long stepCount,
    List<Pause> pauses,
    List<WeatherHour> weather,
    @Nullable List<HeartRateSample> heartRateSamples,
    List<FatigueSignal> fatigueSignals,
    List<VoiceLog> voiceLogs,
    @Nullable List<Interval> intervals,
    @Nullable TrackingEndReason trackingEndReason,
    // 여기부터 1.1.0 선택 필드. 1.0.0 payload에 없으면 빈 목록·null로 읽는다.
    List<TrackSegment> segments,
    @Nullable Boolean completed,
    @Nullable Instant goalCompletedAt,
    @Nullable Boolean cadenceValid,
    @Nullable String trackingRuleVersion,
    @Nullable IntervalSummary intervalSummary,
    @Nullable FatigueEvaluation fatigueEvaluation) {
  public Tracking {
    routePoints = RunCollections.copyOrNull(routePoints);
    splits = RunCollections.copyOrNull(splits);
    gapSplits = RunCollections.copyOrNull(gapSplits);
    cadenceSamples = RunCollections.copyOrNull(cadenceSamples);
    pauses = RunCollections.copyOrNull(pauses);
    weather = RunCollections.copyOrNull(weather);
    heartRateSamples = RunCollections.copyOrNull(heartRateSamples);
    fatigueSignals = RunCollections.copyOrNull(fatigueSignals);
    voiceLogs = RunCollections.copyOrNull(voiceLogs);
    intervals = RunCollections.copyOrNull(intervals);
    segments = RunCollections.copyOrEmpty(segments);
  }
}
