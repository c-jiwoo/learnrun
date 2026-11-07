package com.learnrun.stage.rule;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** research §13 VDOT 예시와 역산 왕복. 앱 golden case(T148)와 같은 값이다. */
class VdotTest {
  @Test
  void 예시_기록의_VDOT는_앱과_같다() {
    assertEquals(26.32, Vdot.of(3000, 1_200_000), 0.005);
    assertEquals(22.95, Vdot.of(3970, 1_800_000), 0.005);
  }

  @Test
  void 시간과_거리_역산은_같은_VDOT로_돌아온다() {
    double[][] samples = {{3000, 1_200_000}, {3970, 1_800_000}, {10000, 4_103_000}, {400, 90_000}};
    for (double[] sample : samples) {
      double vdot = Vdot.of(sample[0], sample[1]);

      double distance = Vdot.distanceFor(vdot, sample[1]);
      double duration = Vdot.durationFor(vdot, sample[0]);

      assertEquals(vdot, Vdot.of(distance, sample[1]), Vdot.TOLERANCE);
      assertEquals(vdot, Vdot.of(sample[0], duration), Vdot.TOLERANCE);
      assertEquals(sample[0], distance, 1e-6);
      assertEquals(sample[1], duration, 1e-6);
    }
  }

  @Test
  void VDOT_26_32로_30분이면_약_4_41km를_달린다() {
    double vdot = Vdot.of(3000, 1_200_000);

    // research §13 예시의 4.41km는 4414.97m다. 1단계 3.97km는 이 거리의 90%를 10m 내림한 값이다.
    assertEquals(4414.97, Vdot.distanceFor(vdot, 1_800_000), 0.01);
  }

  @Test
  void 시간이_같으면_거리가_길수록_거리가_같으면_시간이_짧을수록_VDOT가_크다() {
    assertTrue(Vdot.of(5000, 1_800_000) > Vdot.of(4000, 1_800_000));
    assertTrue(Vdot.of(5000, 1_500_000) > Vdot.of(5000, 1_800_000));
  }

  @Test
  void 영_이하나_유한하지_않은_값은_받지_않는다() {
    assertThrows(IllegalArgumentException.class, () -> Vdot.of(0, 1_200_000));
    assertThrows(IllegalArgumentException.class, () -> Vdot.of(3000, -1));
    assertThrows(IllegalArgumentException.class, () -> Vdot.distanceFor(Double.NaN, 1_200_000));
    assertThrows(
        IllegalArgumentException.class, () -> Vdot.durationFor(30, Double.POSITIVE_INFINITY));
  }
}
