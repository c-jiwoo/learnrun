package com.learnrun.run;

import lombok.With;
import org.springframework.lang.Nullable;

@With
public record Report(
    @Nullable Integer perceivedExertion,
    @Nullable Double inRangeTimeRatio,
    // 1.0.0 필드(deprecated). 1.1.0은 splitPaceCv를 쓰고 이 값은 null로 보낸다.
    @Nullable Double splitPaceVariationSecPerKm,
    @Nullable Boolean passed,
    @Nullable CalorieEstimate calories,
    @Nullable TargetDistanceMeasurement targetDistanceMeasurement,
    @Nullable Recommendation recommendation,
    String ruleVersion,
    // 여기부터 1.1.0 선택 필드. 1.0.0 payload에 없으면 null로 읽는다.
    @Nullable Double splitPaceCv,
    @Nullable Improvement improvement,
    @Nullable GapSource gapSource,
    @Nullable ElevationProfile elevationProfile,
    // 1.6.0 선택 필드. 시간 고정 늘리기 여정에서만 채운다(data-model 8-1절).
    @Nullable FixedTimeDistanceMeasurement fixedTimeDistanceMeasurement) {}
