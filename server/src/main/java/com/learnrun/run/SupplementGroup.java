package com.learnrun.run;

import java.util.Set;

/** 종료 뒤 tracking 보충 묶음(data-model 16절). 값은 runs.supplemented_groups에 남긴다. */
public enum SupplementGroup {
  // 009. 짝인 gapSource는 Report에 저장한다.
  GAP(Set.of("gapSplits")),

  // 008
  FATIGUE(Set.of("fatigueSignals", "fatigueEvaluation"));

  private final Set<String> fields;

  SupplementGroup(Set<String> fields) {
    this.fields = fields;
  }

  public Set<String> fields() {
    return fields;
  }
}
