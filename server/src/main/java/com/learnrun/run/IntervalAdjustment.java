package com.learnrun.run;

import com.learnrun.shared.model.PaceRange;
import java.time.Instant;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record IntervalAdjustment(
    Instant at,
    IntervalAdjustmentReason reason,
    UUID signalId,
    int segmentIndex,
    @Nullable PaceRange fromPace,
    @Nullable PaceRange toPace) {}
