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
    @Nullable TrackingEndReason trackingEndReason,
    // 여기부터 1.1.0 선택 필드. 1.0.0 payload에 없으면 빈 목록·null로 읽는다.
    List<TrackSegment> segments,
    @Nullable Boolean completed,
    @Nullable Instant goalCompletedAt,
    @Nullable Boolean cadenceValid,
    @Nullable String trackingRuleVersion,
    @Nullable FatigueEvaluation fatigueEvaluation,
    // 1.6.0 선택 필드. 버티기 여정 거리 고정에서 가장 긴 연속 구간의 거리이고 그 밖에는 null이다.
    @Nullable Double maxContinuousDistanceMeters) {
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
    // 맞바람 구간은 저장하지 않는다(S15P31E104-622). 구버전 앱이 보낸 HEADWIND는 여기서 버린다.
    segments =
        RunCollections.copyOrEmpty(segments).stream()
            .filter(it -> it.kind() != TrackSegmentKind.HEADWIND)
            .toList();
  }
}
