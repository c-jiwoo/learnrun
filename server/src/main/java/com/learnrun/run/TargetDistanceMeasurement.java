package com.learnrun.run;

import java.time.Instant;

public record TargetDistanceMeasurement(
    double targetDistanceMeters,
    long movingMs,
    Instant reachedAt,
    Instant calculatedAt,
    String ruleVersion) {}
