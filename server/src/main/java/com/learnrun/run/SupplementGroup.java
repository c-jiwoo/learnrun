package com.learnrun.run;

import java.util.Set;

/** 종료 뒤 tracking 보충 묶음(data-model 16절). 값은 runs.supplemented_groups에 남긴다. */
public enum SupplementGroup {
  // 009. 짝인 gapSource는 Report에 저장한다.
  GAP(Set.of("gapSplits"), false),

  // 008 최초 보충은 한 번만 받는다. 이후 심박 기반 재계산 예외는 RunPayloadValidator가 필드별로 검사한다.
  FATIGUE(Set.of("fatigueSignals", "fatigueEvaluation"), false),

  // 013 심박 공백 보충. Health Connect 값이 늦게 들어와 기존 표본을 두고 더하기만 하는 변경을 여러 번 받는다.
  // 워치 값이 1초 안에 들어온 Health Connect 표본만 빠질 수 있다(FR-020).
  // 007이 보충된 심박으로 다시 계산한 구간별 inHeartRateRangeRatio도 이 묶음으로 받는다. intervals의 다른 값은 바꿀 수 없다.
  HEART_RATE(Set.of("heartRateSamples", "intervals"), true),

  // 013 케이던스 공백 보충. 워치가 끊긴 동안 잰 값을 다시 보내므로 기존 표본을 두고 더하기만 하는 변경을 여러 번 받는다.
  CADENCE(Set.of("cadenceSamples"), true);

  private final Set<String> fields;
  private final boolean appendOnly;

  SupplementGroup(Set<String> fields, boolean appendOnly) {
    this.fields = fields;
    this.appendOnly = appendOnly;
  }

  public Set<String> fields() {
    return fields;
  }

  /** true면 한 번만이 아니라 기존 값을 지키고 더하는 변경을 계속 받는다. */
  public boolean appendOnly() {
    return appendOnly;
  }
}
