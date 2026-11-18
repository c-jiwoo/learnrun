package com.learnrun.shared.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** 프로필 축 → 스테이지 축 매핑(002 data-model 1.1, 2026-11-06). 스테이지 축은 시간 고정·거리 고정 둘뿐이다. */
class AxisTest {
  @Test
  void profileAxesReadAsDurationOrDistance() {
    assertEquals(Axis.DURATION, Axis.WEIGHT.stageAxis());
    assertEquals(Axis.DURATION, Axis.DURATION.stageAxis());
    assertEquals(Axis.DISTANCE, Axis.DISTANCE.stageAxis());
    assertEquals(Axis.DISTANCE, Axis.RECORD.stageAxis());
  }
}
