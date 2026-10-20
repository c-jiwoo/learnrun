package com.learnrun.run;

import com.learnrun.shared.model.PaceRange;
import java.time.Instant;
import java.util.List;
import org.springframework.lang.Nullable;

public record IntervalSummary(
    IntervalVariant variant,
    IntervalSource source,
    PaceRange stageTargetPace,
    @Nullable Integer maxHeartRate,
    @Nullable Boolean maxHeartRateEstimated,
    int plannedWorkSegments,
    int finishedWorkSegments,
    @Nullable Boolean completed,
    @Nullable Double fastAverageRatio,
    @Nullable Double recoveryAverageRatio,
    @Nullable Boolean judgeable,
    @Nullable Boolean passed,
    int adjustmentCount,
    List<IntervalAdjustment> adjustments,
    @Nullable Instant finishSuggestedAt,
    String ruleVersion) {
  public IntervalSummary {
    adjustments = RunCollections.copyOrNull(adjustments);
  }
}
