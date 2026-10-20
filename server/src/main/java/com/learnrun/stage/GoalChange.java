package com.learnrun.stage;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.shared.json.Required;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

/**
 * @param previousValue field에 맞는 Axis·Goal·Int. 검증 뒤 FoundationPayloadValidator가 정규화한 값이다.
 */
@With
public record GoalChange(
    @Required UUID id,
    @Required GoalChangeField field,
    // JSON null은 NullNode로 들어온다. 빠진 경우만 막는다.
    @JsonProperty(required = true) JsonNode previousValue,
    @JsonProperty(required = true) JsonNode newValue,
    @Required Instant changedAt,
    @Required LocalDate effectiveOn,
    @Required String zoneId,
    @Required GoalChangeStatus status,
    @Nullable Instant appliedAt,
    @Nullable Instant cancelledAt) {}
