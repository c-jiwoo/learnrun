package com.learnrun.stage.weekly;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.Instant;

public record WeeklyRunGuide(
    @JsonUnwrapped WeeklyRunGuideUpsert value,
    int completedRuns,
    Instant createdAt,
    long revision,
    Instant updatedAt) {}
