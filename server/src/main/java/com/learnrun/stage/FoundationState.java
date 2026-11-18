package com.learnrun.stage;

import com.learnrun.shared.json.Required;
import java.time.Instant;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * @param journeys 1.6.0 여정 목록. 없으면 빈 목록이다.
 */
public record FoundationState(
    @Required long revision,
    @Required Instant updatedAt,
    @Nullable StageState stage,
    @Required List<GoalChange> goalChanges,
    @Required List<MeasurementResult> measurements,
    @Required List<LadderReservation> ladderReservations,
    @Required List<LadderHistory> ladderHistory,
    @Nullable List<Journey> journeys) {
  public FoundationState {
    goalChanges = List.copyOf(goalChanges);
    measurements = List.copyOf(measurements);
    ladderReservations = List.copyOf(ladderReservations);
    ladderHistory = List.copyOf(ladderHistory);
    journeys = journeys == null ? List.of() : List.copyOf(journeys);
  }
}
