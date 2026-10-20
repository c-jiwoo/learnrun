package com.learnrun.run;

import java.time.Instant;
import org.springframework.lang.Nullable;

public record CalorieEstimate(
    double weightKg,
    WeightSource weightSource,
    long movingMs,
    @Nullable Double paceSecPerKm,
    String metVersion,
    double caloriesKcal,
    Instant calculatedAt) {}
