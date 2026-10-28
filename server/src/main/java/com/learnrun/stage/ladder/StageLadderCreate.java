package com.learnrun.stage.ladder;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.shared.json.Required;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import java.time.Instant;
import java.util.UUID;
import lombok.With;

@With
public record StageLadderCreate(
    @Required UUID id,
    @Required Axis axis,
    @JsonProperty(required = true) Double targetDistanceMeters,
    @Required Source source,
    @JsonProperty(required = true) UUID ladderReservationId,
    @JsonProperty(required = true) UUID goalChangeReservationId,
    UUID profileChangeId,
    AppliedProfileGoal appliedProfileGoal,
    @JsonProperty(required = true) UUID basisRunId,
    @JsonProperty(required = true) UUID basisMeasurementId,
    @Required int firstStageNumber,
    @Required Goal firstStageGoal,
    @Required PaceRange firstPaceRange,
    @Required int maxStageNumber,
    @Required String ruleVersion,
    @Required Instant createdAt,
    @Required Instant appliedAt) {
  public enum Source {
    FIRST_ASSESSMENT,
    REASSESSMENT,
    GOAL_CHANGE
  }

  public record AppliedProfileGoal(
      @Required Axis axis,
      @JsonProperty(required = true) Goal goal,
      @JsonProperty(required = true) Double targetDistanceMeters) {}
}
