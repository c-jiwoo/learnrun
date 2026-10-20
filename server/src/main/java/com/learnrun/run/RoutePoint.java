package com.learnrun.run;

import java.time.Instant;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record RoutePoint(
    int seq,
    Instant at,
    double latitude,
    double longitude,
    @Nullable Double altitudeMeters,
    double accuracyMeters) {}
