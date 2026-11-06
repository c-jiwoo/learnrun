package com.learnrun.stage.rule;

import java.util.function.DoublePredicate;

/**
 * Daniels–Gilbert VDOT(research §13). 앱 스테이지 규칙과 같은 식이고 역산은 이분법으로 푼다. 거리는 m, 시간은 ms로 받는다.
 *
 * <p>VDOT는 시간이 고정이면 거리가 길수록, 거리가 고정이면 시간이 짧을수록 커진다. 역산은 이 단조성에 기대어 푼다.
 */
public final class Vdot {
  /** 부동소수 비교와 이분법 종료에 쓰는 허용 오차(research §13, StageRuleConfig와 같은 값). */
  public static final double TOLERANCE = 1e-9;

  private static final double MS_PER_MINUTE = 60_000.0;
  private static final double MIN_DISTANCE_METERS = 1e-3;
  private static final double MAX_DISTANCE_METERS = 1e7;
  private static final double MIN_DURATION_MS = 1e-6;
  private static final double MAX_DURATION_MS = 1e10;
  private static final int MAX_ITERATIONS = 400;

  private Vdot() {}

  /** 거리와 시간으로 VDOT를 낸다. */
  public static double of(double distanceMeters, double durationMs) {
    requirePositive(distanceMeters, "distanceMeters");
    requirePositive(durationMs, "durationMs");
    double minutes = durationMs / MS_PER_MINUTE;
    double velocity = distanceMeters / minutes;
    double vo2 = -4.60 + 0.182258 * velocity + 0.000104 * velocity * velocity;
    double percent =
        0.8
            + 0.1894393 * Math.exp(-0.012778 * minutes)
            + 0.2989558 * Math.exp(-0.1932605 * minutes);
    return vo2 / percent;
  }

  /** 같은 VDOT로 주어진 시간 동안 달릴 수 있는 거리(m). */
  public static double distanceFor(double vdot, double durationMs) {
    requirePositive(vdot, "vdot");
    requirePositive(durationMs, "durationMs");
    // 거리가 길수록 VDOT가 커지므로 목표보다 작은 쪽을 아래 끝으로 둔다.
    return bisect(MIN_DISTANCE_METERS, MAX_DISTANCE_METERS, d -> of(d, durationMs) < vdot);
  }

  /** 같은 VDOT로 주어진 거리를 달리는 데 걸리는 시간(ms). */
  public static double durationFor(double vdot, double distanceMeters) {
    requirePositive(vdot, "vdot");
    requirePositive(distanceMeters, "distanceMeters");
    // 시간이 짧을수록 VDOT가 커지므로 목표보다 큰 쪽을 아래 끝으로 둔다.
    return bisect(MIN_DURATION_MS, MAX_DURATION_MS, t -> of(distanceMeters, t) > vdot);
  }

  /** {@code belowAnswer}가 참인 아래 끝과 거짓인 위 끝 사이를 좁혀 경계값을 낸다. */
  static double bisect(double low, double high, DoublePredicate belowAnswer) {
    if (!belowAnswer.test(low) || belowAnswer.test(high))
      throw new IllegalArgumentException("역산 범위 밖의 값이에요.");
    for (int i = 0; i < MAX_ITERATIONS && high - low > TOLERANCE; i++) {
      double middle = low + (high - low) / 2;
      // 두 끝이 이웃한 double이면 더 좁힐 수 없다.
      if (middle == low || middle == high) break;
      if (belowAnswer.test(middle)) low = middle;
      else high = middle;
    }
    return low + (high - low) / 2;
  }

  private static void requirePositive(double value, String name) {
    if (!Double.isFinite(value) || value <= 0)
      throw new IllegalArgumentException(name + "는 0보다 큰 유한한 값이어야 해요.");
  }
}
