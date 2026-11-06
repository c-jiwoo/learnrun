package com.learnrun.stage.rule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** research §17 세계 기록 기준. 앱 golden case(T148)와 같은 표본이고, 공용 사례 파일 연결은 뒤 task가 맡는다. */
class WorldRecordLimitTest {
  @Test
  void 표준_거리는_표의_기록이_그대로_한계다() {
    assertEquals(206_000.0, WorldRecordLimit.minRecordMs(1500));
    assertEquals(437_550.0, WorldRecordLimit.minRecordMs(3000));
    assertEquals(755_360.0, WorldRecordLimit.minRecordMs(5000));
    assertEquals(1_571_000.0, WorldRecordLimit.minRecordMs(10000));
    assertEquals(3_402_000.0, WorldRecordLimit.minRecordMs(21097.5));
    assertEquals(7_235_000.0, WorldRecordLimit.minRecordMs(42195));
  }

  @Test
  void 사이_거리는_양옆_VDOT를_log_거리로_보간한_점수의_예상_기록이다() {
    double low = Vdot.of(5000, 755_360);
    double high = Vdot.of(10000, 1_571_000);
    double ratio = (Math.log(7500) - Math.log(5000)) / (Math.log(10000) - Math.log(5000));
    double expected = low + (high - low) * ratio;

    assertEquals(expected, WorldRecordLimit.vdotAt(7500), Vdot.TOLERANCE);
    assertEquals(85.4133, WorldRecordLimit.vdotAt(7500), 1e-4);
    // 약 19분 22.1초
    assertEquals(1_162_121.87, WorldRecordLimit.minRecordMs(7500), 0.01);
    assertTrue(WorldRecordLimit.minRecordMs(7500) > 755_360);
    assertTrue(WorldRecordLimit.minRecordMs(7500) < 1_571_000);
  }

  @Test
  void 천오백m보다_짧으면_1500m_기록의_VDOT를_쓴다() {
    double vdot1500 = Vdot.of(1500, 206_000);

    assertEquals(vdot1500, WorldRecordLimit.vdotAt(1000), Vdot.TOLERANCE);
    assertEquals(Vdot.durationFor(vdot1500, 1000), WorldRecordLimit.minRecordMs(1000), 1e-6);
    assertEquals(133_296.71, WorldRecordLimit.minRecordMs(1000), 0.01);
  }

  @Test
  void 마라톤보다_길면_마라톤_기록의_VDOT를_쓴다() {
    assertEquals(Vdot.of(42195, 7_235_000), WorldRecordLimit.vdotAt(50_000), Vdot.TOLERANCE);
  }

  @Test
  void 한계와_같거나_빠른_목표_기록은_범위_밖이다() {
    assertFalse(WorldRecordLimit.recordInRange(5000, 755_360));
    assertFalse(WorldRecordLimit.recordInRange(5000, 755_359));
    assertTrue(WorldRecordLimit.recordInRange(5000, 755_361));
    double limit = WorldRecordLimit.minRecordMs(7500);
    assertFalse(WorldRecordLimit.recordInRange(7500, limit));
    assertTrue(WorldRecordLimit.recordInRange(7500, Math.ceil(limit)));
  }

  @Test
  void 시간_고정의_거리_한계는_같은_기준을_시간으로_역산한_거리다() {
    // 표준 거리 기록 시간이면 그 표준 거리가 한계다.
    assertEquals(5000, WorldRecordLimit.maxDistanceMeters(755_360), 1e-6);
    assertEquals(10000, WorldRecordLimit.maxDistanceMeters(1_571_000), 1e-6);
    // 30분 한계 거리에서는 한계 기록이 다시 30분이다.
    double limit = WorldRecordLimit.maxDistanceMeters(1_800_000);
    assertEquals(1_800_000, WorldRecordLimit.minRecordMs(limit), 1e-6);
    assertTrue(limit > 10000 && limit < 21097.5);

    assertFalse(WorldRecordLimit.distanceInRange(1_800_000, limit));
    assertFalse(WorldRecordLimit.distanceInRange(1_800_000, limit + 1));
    assertTrue(WorldRecordLimit.distanceInRange(1_800_000, Math.floor(limit)));
  }

  @Test
  void 한계_기록은_거리가_길수록_길다() {
    double previous = 0;
    for (int d = 100; d <= 60_000; d += 100) {
      double limit = WorldRecordLimit.minRecordMs(d);
      int distance = d;
      assertTrue(limit > previous, () -> "거리 " + distance);
      previous = limit;
    }
  }
}
