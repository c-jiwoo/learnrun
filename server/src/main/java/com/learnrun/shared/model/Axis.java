package com.learnrun.shared.model;

public enum Axis {
  DURATION,
  DISTANCE,
  RECORD,
  WEIGHT;

  /**
   * 프로필 축을 스테이지 사다리 축으로 읽는다. 체중 줄이기(WEIGHT)는 목표 없는 이어 달리는 시간(DURATION) 사다리로 해석하고 나머지는
   * 그대로다(2026-10-29 결정). 앱 {@code ProfileStageTarget}과 같은 규칙이다.
   */
  public Axis stageAxis() {
    return this == WEIGHT ? DURATION : this;
  }
}
