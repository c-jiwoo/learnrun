package com.learnrun.run;

import com.learnrun.shared.model.PaceRange;
import java.time.Instant;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record Interval(
    int index,
    IntervalKind kind,
    long plannedMs,
    @Nullable PaceRange targetPace,
    @Nullable Integer targetHeartRateMin,
    @Nullable Integer targetHeartRateMax,
    boolean adjusted,
    @Nullable PaceRange originalTargetPace,
    @Nullable Instant startedAt,
    @Nullable Instant endedAt,
    @Nullable Long movingMs,
    @Nullable Double averagePaceSecPerKm,
    @Nullable Double inRangeTimeRatio,
    @Nullable Double inHeartRateRangeRatio,
    boolean excluded,
    @Nullable IntervalExcludedReason excludedReason) {}
