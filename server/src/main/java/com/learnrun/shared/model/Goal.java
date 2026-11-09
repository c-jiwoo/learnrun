package com.learnrun.shared.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.learnrun.shared.json.Required;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import lombok.With;
import org.springframework.lang.Nullable;

/**
 * 축에 맞는 값만 채운다(data-model 공통 타입 Goal, 1.1.0·1.6.0). schema가 additionalProperties=false이고 하위 값이
 * null을 허용하지 않아 null 필드는 직렬화하지 않는다.
 */
@With
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Goal(
    @Required Axis axis,
    @Nullable Long durationMs,
    @Nullable Double distanceMeters,
    @Nullable Long targetTimeMs,
    @Nullable Double targetWeightKg,
    @Nullable Integer periodWeeks) {

  /** 위반 사유 목록. 비어 있으면 통과. */
  public List<String> violations() {
    List<String> issues = new ArrayList<>();
    if (durationMs != null && durationMs < 1) {
      issues.add("durationMs must be >= 1");
    }
    if (distanceMeters != null && (!Double.isFinite(distanceMeters) || distanceMeters <= 0)) {
      issues.add("distanceMeters must be > 0");
    }
    if (targetTimeMs != null && targetTimeMs < 1) {
      issues.add("targetTimeMs must be >= 1");
    }
    if (targetWeightKg != null && (!Double.isFinite(targetWeightKg) || targetWeightKg <= 0)) {
      issues.add("targetWeightKg must be > 0");
    }
    if (periodWeeks != null && periodWeeks < 1) {
      issues.add("periodWeeks must be >= 1");
    }
    Set<String> allowed =
        switch (axis) {
          // 1.6.0: 시간 고정은 그 시간 안 목표 거리, 거리 고정은 목표 기록을 선택으로 더 둘 수 있다.
          case DURATION -> Set.of("durationMs", "distanceMeters");
          case DISTANCE -> Set.of("distanceMeters", "targetTimeMs");
          case RECORD -> Set.of("distanceMeters", "targetTimeMs");
          case WEIGHT -> Set.of("targetWeightKg", "periodWeeks");
        };
    Set<String> filled = new LinkedHashSet<>();
    if (durationMs != null) {
      filled.add("durationMs");
    }
    if (distanceMeters != null) {
      filled.add("distanceMeters");
    }
    if (targetTimeMs != null) {
      filled.add("targetTimeMs");
    }
    if (targetWeightKg != null) {
      filled.add("targetWeightKg");
    }
    if (periodWeeks != null) {
      filled.add("periodWeeks");
    }
    for (String field : filled) {
      if (!allowed.contains(field)) {
        issues.add(field + " is not allowed for " + axis);
      }
    }
    switch (axis) {
      case DURATION -> {
        if (durationMs == null) {
          issues.add("durationMs is required for DURATION");
        }
      }
      case DISTANCE, RECORD -> {
        if (distanceMeters == null) {
          issues.add("distanceMeters is required for " + axis);
        }
      }
      case WEIGHT -> {}
    }
    return issues;
  }
}
