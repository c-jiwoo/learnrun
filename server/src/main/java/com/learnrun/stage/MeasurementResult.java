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
 * @param stageRuleVersion 1.6.0 측정 당시 004 스테이지 규칙 버전. 1.6.0 전 측정은 null이다.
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
    @Nullable Long estimatedTargetTimeMs,
    @Nullable String stageRuleVersion) {
  /** 1.6.0 전 측정. 스테이지 규칙 버전은 null이다. */
  public MeasurementResult(
      UUID id,
      UUID runId,
      MeasurementType type,
      MeasurementConfiguration configuration,
      long sustainedMs,
      double distanceMeters,
      @Nullable Double comfortablePaceSecPerKm,
      MeasurementEndReason endReason,
      @Nullable Integer perceivedExertion,
      boolean valid,
      @Nullable String invalidReason,
      Instant measuredAt,
      Axis axis,
      @Nullable Goal goal,
      @Nullable Long estimatedTargetTimeMs) {
    this(
        id,
        runId,
        type,
        configuration,
        sustainedMs,
        distanceMeters,
        comfortablePaceSecPerKm,
        endReason,
        perceivedExertion,
        valid,
        invalidReason,
        measuredAt,
        axis,
        goal,
        estimatedTargetTimeMs,
        null);
  }
}
