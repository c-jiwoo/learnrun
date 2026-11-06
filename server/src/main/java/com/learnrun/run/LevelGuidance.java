package com.learnrun.run;

import org.springframework.lang.Nullable;

/**
 * 1.6.0 결과 수준 안내(009 FR-044). {@code CAN_CLEAR_HIGHER}면 오늘 결과로 깰 수 있는 같은 여정 안 가장 높은 스테이지 번호가 있고
 * {@code TRY_AGAIN}은 번호가 null이다.
 */
public record LevelGuidance(LevelGuidanceKind kind, @Nullable Integer stageNumber) {}
