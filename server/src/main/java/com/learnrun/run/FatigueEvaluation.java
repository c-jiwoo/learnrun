package com.learnrun.run;

import java.time.Instant;
import java.util.List;
import lombok.With;
import org.springframework.lang.Nullable;

@With
public record FatigueEvaluation(
    String ruleVersion,
    boolean evaluated,
    @Nullable NotEvaluatedReason notEvaluatedReason,
    boolean sensitive,
    // 계약이 uniqueItems라 중복을 조용히 합치지 않도록 List로 받아 검사한다.
    List<SensitiveReason> sensitiveReasons,
    boolean cadenceAvailable,
    boolean gapAvailable,
    @Nullable Integer hrLimitBpm,
    @Nullable HrLimitSource hrLimitSource,
    @Nullable Double decouplingPct,
    @Nullable Boolean driftDetected,
    @Nullable Long overloadTotalMs,
    boolean liveEvaluated,
    Instant evaluatedAt) {
  public FatigueEvaluation {
    sensitiveReasons = RunCollections.copyOrNull(sensitiveReasons);
  }
}
