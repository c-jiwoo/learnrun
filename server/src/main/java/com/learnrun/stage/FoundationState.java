package com.learnrun.stage;

import com.learnrun.shared.json.Required;
import java.time.Instant;
import java.util.List;
import org.springframework.lang.Nullable;

public record FoundationState(
    @Required long revision,
    @Required Instant updatedAt,
    @Nullable StageState stage,
    @Required List<GoalChange> goalChanges,
    @Required List<MeasurementResult> measurements,
    @Required List<LadderReservation> ladderReservations,
    @Required List<LadderHistory> ladderHistory) {
  public FoundationState {
    goalChanges = List.copyOf(goalChanges);
    measurements = List.copyOf(measurements);
    ladderReservations = List.copyOf(ladderReservations);
    ladderHistory = List.copyOf(ladderHistory);
  }
}
