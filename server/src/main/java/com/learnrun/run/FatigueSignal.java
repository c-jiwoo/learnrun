package com.learnrun.run;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.lang.Nullable;

public record FatigueSignal(
    UUID id,
    FatigueSignalKind kind,
    Instant startedAt,
    @Nullable Instant endedAt,
    List<String> causes,
    Map<String, Double> evidence,
    boolean sensitive,
    boolean spoken,
    String ruleVersion) {
  public FatigueSignal {
    causes = RunCollections.copyOrNull(causes);
    evidence = RunCollections.copyOrNull(evidence);
  }
}
