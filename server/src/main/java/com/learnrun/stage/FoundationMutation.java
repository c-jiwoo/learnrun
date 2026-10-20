package com.learnrun.stage;

import com.learnrun.shared.json.Required;
import java.util.List;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

/** 목록은 id 기준 upsert이고 빠진 행은 지우지 않는다. stage=null은 유지다. */
@With
public record FoundationMutation(
    @Required UUID mutationId,
    @Required long baseRevision,
    @Nullable StageState stage,
    @Required List<GoalChange> goalChanges,
    @Required List<MeasurementResult> measurements,
    @Required List<LadderReservation> ladderReservations,
    @Required List<LadderHistory> ladderHistory) {
  public FoundationMutation {
    goalChanges = List.copyOf(goalChanges);
    measurements = List.copyOf(measurements);
    ladderReservations = List.copyOf(ladderReservations);
    ladderHistory = List.copyOf(ladderHistory);
  }
}
