package com.learnrun.stage;

import com.learnrun.shared.json.Required;
import java.util.List;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

/**
 * 목록은 id 기준 upsert이고 빠진 행은 지우지 않는다. stage=null은 유지다.
 *
 * @param journeys 1.6.0 여정. 빠지면 빈 목록으로 읽는다.
 */
@With
public record FoundationMutation(
    @Required UUID mutationId,
    @Required long baseRevision,
    @Nullable StageState stage,
    @Required List<GoalChange> goalChanges,
    @Required List<MeasurementResult> measurements,
    @Required List<LadderReservation> ladderReservations,
    @Required List<LadderHistory> ladderHistory,
    @Nullable List<Journey> journeys) {
  public FoundationMutation {
    goalChanges = List.copyOf(goalChanges);
    measurements = List.copyOf(measurements);
    ladderReservations = List.copyOf(ladderReservations);
    ladderHistory = List.copyOf(ladderHistory);
    journeys = journeys == null ? List.of() : List.copyOf(journeys);
  }

  /** 1.6.0 전 형태. 여정은 빈 목록이다. */
  public FoundationMutation(
      UUID mutationId,
      long baseRevision,
      @Nullable StageState stage,
      List<GoalChange> goalChanges,
      List<MeasurementResult> measurements,
      List<LadderReservation> ladderReservations,
      List<LadderHistory> ladderHistory) {
    this(
        mutationId,
        baseRevision,
        stage,
        goalChanges,
        measurements,
        ladderReservations,
        ladderHistory,
        List.of());
  }
}
