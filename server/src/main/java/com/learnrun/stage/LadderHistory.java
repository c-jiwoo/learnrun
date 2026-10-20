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
    @Required Goal newGoal) {}
