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
    @Nullable LocalDate appliedWeek) {}
