package com.learnrun.run;

import org.springframework.lang.Nullable;

public record ElevationPoint(double distanceMeters, @Nullable Double elevationMeters) {}
