package com.learnrun.stage;

import com.learnrun.shared.json.Required;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record LadderHistory(
    @Required UUID id,
    @Required UUID previousLadderId,
    @Required UUID newLadderId,
    @Required LadderReplacementReason reason,
    @Nullable UUID referenceRunId,
    @Nullable UUID goalChangeReservationId,
    @Required Instant selectedAt,
    @Required Instant appliedAt,
    @Required LocalDate appliedWeek,
    @Required int previousLastStageNumber,
    @Required int newStartStageNumber,
    @Required Axis newAxis,
    @Required Goal newGoal,
    @Nullable UUID profileChangeId,
    @Nullable UUID previousJourneyId,
    @Nullable UUID newJourneyId,
    @Nullable JourneyKind newJourneyKind,
    @Nullable UUID referenceMeasurementId) {
  /** 1.6.0 전 이력. 여정 필드는 null이다. */
  public LadderHistory(
      UUID id,
      UUID previousLadderId,
      UUID newLadderId,
      LadderReplacementReason reason,
      @Nullable UUID referenceRunId,
      @Nullable UUID goalChangeReservationId,
      Instant selectedAt,
      Instant appliedAt,
      LocalDate appliedWeek,
      int previousLastStageNumber,
      int newStartStageNumber,
      Axis newAxis,
      Goal newGoal,
      @Nullable UUID profileChangeId) {
    this(
        id,
        previousLadderId,
        newLadderId,
        reason,
        referenceRunId,
        goalChangeReservationId,
        selectedAt,
        appliedAt,
        appliedWeek,
        previousLastStageNumber,
        newStartStageNumber,
        newAxis,
        newGoal,
        profileChangeId,
        null,
        null,
        null,
        null);
  }

  /** 여정 필드가 있는 1.6.0 이력인지. 없으면 이전 규칙(이어 붙인 번호)으로 읽는다. */
  public boolean journeyBased() {
    return newJourneyId != null;
  }

  public LadderHistory(
      UUID id,
      UUID previousLadderId,
      UUID newLadderId,
      LadderReplacementReason reason,
      @Nullable UUID referenceRunId,
      @Nullable UUID goalChangeReservationId,
      Instant selectedAt,
      Instant appliedAt,
      LocalDate appliedWeek,
      int previousLastStageNumber,
      int newStartStageNumber,
      Axis newAxis,
      Goal newGoal) {
    this(
        id,
        previousLadderId,
        newLadderId,
        reason,
        referenceRunId,
        goalChangeReservationId,
        selectedAt,
        appliedAt,
        appliedWeek,
        previousLastStageNumber,
        newStartStageNumber,
        newAxis,
        newGoal,
        null);
  }
}
