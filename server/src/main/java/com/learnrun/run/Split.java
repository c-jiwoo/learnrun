package com.learnrun.run;

import org.springframework.lang.Nullable;

public record Split(
    int index, double distanceMeters, long movingMs, @Nullable Double paceSecPerKm) {}
