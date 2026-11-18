package com.learnrun.stage.ladder;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.shared.json.Required;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.JourneyKind;
import java.time.Instant;
import java.util.UUID;
import lombok.With;

/**
 * 사다리 = 여정(004 data-model 1절, stage-api 2.0.0). 여정 필드(journeyId·journeyIndex·kind·고정값·최종 목표·
 * journeyGoal·previousLadderId·startVdot·firstGap)는 stage-2.0.0 여정에만 있고 stage-1.x 사다리는 null,
 * intermediateGoal은 false다.
 */
@With
public record StageLadderCreate(
    @Required UUID id,
    @JsonProperty(required = true) UUID journeyId,
    @JsonProperty(required = true) Integer journeyIndex,
    @Required Axis axis,
    @JsonProperty(required = true) JourneyKind kind,
    @JsonProperty(required = true) Long fixedDurationMs,
    @JsonProperty(required = true) Double targetDistanceMeters,
    @JsonProperty(required = true) Double finalTargetDistanceMeters,
    @JsonProperty(required = true) Long finalTargetRecordMs,
    @JsonProperty(required = true) Goal journeyGoal,
    @Required boolean intermediateGoal,
    @Required Source source,
    @JsonProperty(required = true) UUID previousLadderId,
    @JsonProperty(required = true) UUID ladderReservationId,
    @JsonProperty(required = true) UUID goalChangeReservationId,
    UUID profileChangeId,
    AppliedProfileGoal appliedProfileGoal,
    @JsonProperty(required = true) UUID basisRunId,
    @JsonProperty(required = true) UUID basisMeasurementId,
    @Required int firstStageNumber,
    @Required Goal firstStageGoal,
    @JsonProperty(required = true) Double startVdot,
    @JsonProperty(required = true) Double firstGap,
    @Required PaceRange firstPaceRange,
    @Required int maxStageNumber,
    @Required String ruleVersion,
    @Required Instant createdAt,
    @Required Instant appliedAt) {
  public enum Source {
    FIRST_ASSESSMENT,
    /** 마지막 단계를 깨고 다음 목표를 정한 여정(stage-2.0.0). */
    NEXT_JOURNEY,
    GOAL_CHANGE,
    REASSESSMENT,
    /** stage-1.x 사다리만 있는 기존 계정을 새 규칙 첫 여정으로 처리한 여정(research §15). */
    LEGACY_RESET
  }

  public record AppliedProfileGoal(
      @Required Axis axis,
      @JsonProperty(required = true) Goal goal,
      @JsonProperty(required = true) Double targetDistanceMeters) {}
}
