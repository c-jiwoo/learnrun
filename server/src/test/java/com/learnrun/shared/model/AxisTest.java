package com.learnrun.shared.model;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** 프로필 축 → 스테이지 축 매핑(2026-10-29 결정, 앱 ProfileStageTarget과 같음). */
class AxisTest {
  @Test
  void weightReadsAsDurationAndRunningAxesStayTheSame() {
    assertEquals(Axis.DURATION, Axis.WEIGHT.stageAxis());
    assertEquals(Axis.DURATION, Axis.DURATION.stageAxis());
    assertEquals(Axis.DISTANCE, Axis.DISTANCE.stageAxis());
    assertEquals(Axis.RECORD, Axis.RECORD.stageAxis());
  }
}
