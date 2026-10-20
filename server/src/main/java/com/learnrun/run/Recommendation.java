package com.learnrun.run;

import java.time.Instant;
import org.springframework.lang.Nullable;

public record Recommendation(
    RecommendationKind kind,
    @Nullable String reason,
    @Nullable String userChoice,
    @Nullable Instant chosenAt) {}
