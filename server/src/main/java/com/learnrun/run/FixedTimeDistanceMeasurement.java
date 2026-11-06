package com.learnrun.run;

import java.time.Instant;
import lombok.With;

/**
 * 1.6.0 고정 시간 안 거리 기록(data-model 8-1절). 시간 고정 늘리기 여정에서 이동 시간이 고정 시간에 처음 닿은 시점까지 달린 거리다. 009가 한 번만
 * 계산하고 서버는 {@code run_fixed_time_distance_measurements}에 한 행으로 둔다.
 */
@With
public record FixedTimeDistanceMeasurement(
    long fixedDurationMs,
    double distanceMeters,
    Instant reachedAt,
    Instant calculatedAt,
    String ruleVersion) {}
