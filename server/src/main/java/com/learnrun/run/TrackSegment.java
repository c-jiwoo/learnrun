package com.learnrun.run;

import java.time.Instant;
import org.springframework.lang.Nullable;

public record TrackSegment(
    int seq,
    TrackSegmentKind kind,
    Instant startedAt,
    @Nullable Instant endedAt,
    @Nullable Double headingDegrees,
    @Nullable Double headwindMps,
    boolean announced) {}
