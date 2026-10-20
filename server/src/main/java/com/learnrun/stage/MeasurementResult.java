package com.learnrun.stage;

import com.learnrun.shared.json.Required;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import java.time.Instant;
import java.util.UUID;
import lombok.With;
import org.springframework.lang.Nullable;

/**
 * @param estimatedTargetTimeMs 1.1.0 선택 필드. 1.0.0 payload에는 없어 null로 읽는다.
 */
@With
public record MeasurementResult(
    @Required UUID id,
    @Required UUID runId,
    @Required MeasurementType type,
    @Required MeasurementConfiguration configuration,
    @Required long sustainedMs,
    @Required double distanceMeters,
    @Nullable Double comfortablePaceSecPerKm,
    @Required MeasurementEndReason endReason,
    @Nullable Integer perceivedExertion,
    @Required boolean valid,
    @Nullable String invalidReason,
    @Required Instant measuredAt,
    @Required Axis axis,
    @Nullable Goal goal,
    @Nullable Long estimatedTargetTimeMs) {}
