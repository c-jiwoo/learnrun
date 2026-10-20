package com.learnrun.stage;

import java.util.UUID;
import org.springframework.lang.Nullable;

/** 검증에 필요한 다른 표 조회. 모두 현재 계정 범위다. */
public interface FoundationReferences {
  /** 이 계정의 run kind. 없거나 다른 계정 run이면 null. */
  @Nullable
  RunKind runKind(UUID runId);

  /** 다른 계정이 이미 쓰는 id인지(같은 표 기준). */
  boolean isForeignId(FoundationTable table, UUID id);

  /** 판정 PASSED·승급 반영된 도전 run 중 도전 단계가 {@code stageNumber}인 것이 있는지. */
  boolean hasPromotedChallenge(int stageNumber);
}
