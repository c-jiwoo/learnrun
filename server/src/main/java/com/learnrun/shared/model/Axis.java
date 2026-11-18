package com.learnrun.shared.model;

public enum Axis {
  DURATION,
  DISTANCE,
  RECORD,
  WEIGHT;

  /**
   * 프로필 축을 스테이지 축으로 읽는다(002 data-model 1.1 {@code ProfileStageTarget}, 2026-11-06). 이어 달리는 시간 → 시간
   * 고정, 달리는 거리·기록 줄이기 → 거리 고정, 레거시 체중 줄이기(WEIGHT) → 시간 고정이다. 스테이지 축에는 RECORD를 새로 쓰지 않는다.
   */
  public Axis stageAxis() {
    return switch (this) {
      case DURATION, WEIGHT -> DURATION;
      case DISTANCE, RECORD -> DISTANCE;
    };
  }
}
