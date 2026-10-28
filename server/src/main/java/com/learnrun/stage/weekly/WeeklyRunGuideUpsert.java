package com.learnrun.stage.weekly;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.learnrun.shared.json.Required;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.RunKind;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.With;

@With
public record WeeklyRunGuideUpsert(
    @Required LocalDate weekStart,
    @Required String zoneId,
    @Required int weeklyFrequency,
    @Required Axis axis,
    @Required List<RunKind> slotKinds,
    @Required List<UUID> recognizedRunIds,
    @JsonProperty(required = true) Instant lowerStageSuggestedAt) {}
