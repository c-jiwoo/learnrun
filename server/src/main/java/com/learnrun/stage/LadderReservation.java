package com.learnrun.stage;

import com.learnrun.shared.json.Required;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

/**
 * @param appliedJourneyId 1.6.0 적용해 만든 여정
 * @param journeyKind 1.6.0 추천한 여정 종류
 */
@With
public record LadderReservation(
    @Required UUID id,
    @Required UUID measurementId,
    @Required Axis axis,
    @Nullable Goal goal,
    @Required Goal recommendedFirstGoal,
    @Required String reason,
    @Required PaceRange recommendedPace,
    @Nullable LadderChoice choice,
    @Nullable Goal selectedFirstGoal,
    @Nullable Instant selectedAt,
    @Required LadderBoundary boundary,
    @Required LadderReservationStatus status,
    @Nullable UUID appliedLadderId,
    @Nullable Integer startStageNumber,
    @Nullable Instant appliedAt,
    @Nullable LocalDate appliedWeek,
    @Nullable UUID appliedJourneyId,
    @Nullable JourneyKind journeyKind) {
  /** 1.6.0 전 예약. 여정 필드는 null이다. */
  public LadderReservation(
      UUID id,
      UUID measurementId,
      Axis axis,
      @Nullable Goal goal,
      Goal recommendedFirstGoal,
      String reason,
      PaceRange recommendedPace,
      @Nullable LadderChoice choice,
      @Nullable Goal selectedFirstGoal,
      @Nullable Instant selectedAt,
      LadderBoundary boundary,
      LadderReservationStatus status,
      @Nullable UUID appliedLadderId,
      @Nullable Integer startStageNumber,
      @Nullable Instant appliedAt,
      @Nullable LocalDate appliedWeek) {
    this(
        id,
        measurementId,
        axis,
        goal,
        recommendedFirstGoal,
        reason,
        recommendedPace,
        choice,
        selectedFirstGoal,
        selectedAt,
        boundary,
        status,
        appliedLadderId,
        startStageNumber,
        appliedAt,
        appliedWeek,
        null,
        null);
  }
}
