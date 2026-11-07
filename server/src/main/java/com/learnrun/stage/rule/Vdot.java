package com.learnrun.stage.rule;

import java.util.function.DoublePredicate;

/**
 * Daniels–Gilbert VDOT(research §13). 앱 {@code Vdot}과 같은 식·같은 이분법 구간·같은 종료 조건으로 풀어 반올림 경계에서도 앱과 같은
 * 값을 낸다. 거리는 m, 시간은 ms로 받는다.
 *
 * <p>VDOT는 시간이 고정이면 거리가 길수록, 거리가 고정이면 시간이 짧을수록 커진다. 역산은 이 단조성에 기대어 푼다.
 */
public final class Vdot {
  /** 부동소수 비교 허용 오차(research §13, 앱 StageRuleConfig.tolerance와 같은 값). */
  public static final double TOLERANCE = 1e-9;

  private static final double MS_PER_MINUTE = 60_000.0;
  private static final int MAX_BISECTION_STEPS = 400;
  private static final int MAX_BRACKET_STEPS = 200;

  private Vdot() {}

  /** 거리와 시간으로 VDOT를 낸다. */
  public static double of(double distanceMeters, double durationMs) {
    requirePositive(distanceMeters, "distanceMeters");
    requirePositive(durationMs, "durationMs");
    return score(distanceMeters, durationMs);
  }

  /** 같은 VDOT로 주어진 시간 동안 달릴 수 있는 거리(m). */
  public static double distanceFor(double vdot, double durationMs) {
    requirePositive(vdot, "vdot");
    requirePositive(durationMs, "durationMs");
    double low = 0;
    double high = 1_000;
    int expand = 0;
    while (score(high, durationMs) < vdot) {
      low = high;
      high *= 2;
      if (++expand >= MAX_BRACKET_STEPS) throw new IllegalArgumentException("역산 범위 밖의 값이에요.");
    }
    return bisect(low, high, d -> score(d, durationMs) >= vdot);
  }

  /** 같은 VDOT로 주어진 거리를 달리는 데 걸리는 시간(ms). */
  public static double durationFor(double vdot, double distanceMeters) {
    requirePositive(vdot, "vdot");
    requirePositive(distanceMeters, "distanceMeters");
    double low = 1;
    double high = MS_PER_MINUTE;
    int expand = 0;
    while (score(distanceMeters, low) < vdot) {
      high = low;
      low /= 2;
      if (++expand >= MAX_BRACKET_STEPS) throw new IllegalArgumentException("역산 범위 밖의 값이에요.");
    }
    while (score(distanceMeters, high) > vdot) {
      low = high;
      high *= 2;
      if (++expand >= MAX_BRACKET_STEPS) throw new IllegalArgumentException("역산 범위 밖의 값이에요.");
    }
    return bisect(low, high, t -> score(distanceMeters, t) <= vdot);
  }

  private static double score(double distanceMeters, double durationMs) {
    double minutes = durationMs / MS_PER_MINUTE;
    double velocity = distanceMeters / minutes;
    double vo2 = -4.60 + 0.182258 * velocity + 0.000104 * velocity * velocity;
    double percent =
        0.8
            + 0.1894393 * Math.exp(-0.012778 * minutes)
            + 0.2989558 * Math.exp(-0.1932605 * minutes);
    return vo2 / percent;
  }

  /** {@code isHigh}가 low에서 거짓, high에서 참인 경계를 부동소수 한계까지 좁힌다. 앱 {@code Vdot.bisect}와 같다. */
  static double bisect(double low, double high, DoublePredicate isHigh) {
    double lo = low;
    double hi = high;
    for (int i = 0; i < MAX_BISECTION_STEPS; i++) {
      double mid = lo + (hi - lo) / 2;
      if (mid <= lo || mid >= hi) return mid;
      if (isHigh.test(mid)) hi = mid;
      else lo = mid;
    }
    return lo + (hi - lo) / 2;
  }

  private static void requirePositive(double value, String name) {
    if (!Double.isFinite(value) || value <= 0)
      throw new IllegalArgumentException(name + "는 0보다 큰 유한한 값이어야 해요.");
  }
}
