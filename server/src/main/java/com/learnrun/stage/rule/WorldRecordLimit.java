package com.learnrun.stage.rule;

import java.util.List;

/**
 * 세계 기록 기준 목표 한계(research §17, FR-010). 앱 {@code WorldRecordLimit}(T149)과 같은 표·같은 log(거리) 보간을 쓰고,
 * 002 {@code GoalInputPolicy}도 이 클래스를 읽는다. 표가 바뀌면 앱 {@code StageRuleConfig.worldRecords}와 이 표를 같이
 * 고치고 ruleVersion을 올린다.
 *
 * <p>표준 거리 사이 거리는 양옆 표준 거리 기록의 VDOT를 log(거리)로 선형 보간한 점수로 예상 기록을 낸다. 1500m보다 짧으면 1500m, 마라톤보다 길면 마라톤
 * 기록의 VDOT를 쓴다. 표준 거리에서는 표의 기록이 그대로 한계다.
 */
public final class WorldRecordLimit {
  /** 종목 하나의 세계 기록. 성별을 나누지 않고 남자 세계 기록만 둔다(2026-11-06 결정). */
  public record WorldRecord(double distanceMeters, long recordMs) {}

  /** World Athletics 공인 남자 세계 기록, 거리 오름차순. */
  public static final List<WorldRecord> RECORDS =
      List.of(
          new WorldRecord(1500, 206_000), // 3:26.00 Hicham El Guerrouj(1998)
          new WorldRecord(3000, 437_550), // 7:17.55 Jakob Ingebrigtsen(2024)
          new WorldRecord(5000, 755_360), // 12:35.36 Joshua Cheptegei(2020)
          new WorldRecord(10000, 1_571_000), // 26:11.00 Joshua Cheptegei(2020)
          new WorldRecord(21097.5, 3_402_000), // 56:42 Jacob Kiplimo(2025)
          new WorldRecord(42195, 7_235_000)); // 2:00:35 Kelvin Kiptum(2023)

  private static final double[] VDOTS =
      RECORDS.stream().mapToDouble(r -> Vdot.of(r.distanceMeters(), r.recordMs())).toArray();

  private static final int MAX_BRACKET_STEPS = 200;

  private WorldRecordLimit() {}

  /** 거리 d의 한계 VDOT. 표준 거리 사이는 log(거리) 선형 보간이다. */
  public static double vdotAt(double distanceMeters) {
    requirePositive(distanceMeters, "distanceMeters");
    int last = RECORDS.size() - 1;
    if (distanceMeters <= RECORDS.get(0).distanceMeters()) return VDOTS[0];
    if (distanceMeters >= RECORDS.get(last).distanceMeters()) return VDOTS[last];
    int upper = 1;
    while (RECORDS.get(upper).distanceMeters() < distanceMeters) upper++;
    double lowDistance = RECORDS.get(upper - 1).distanceMeters();
    double highDistance = RECORDS.get(upper).distanceMeters();
    double ratio =
        (Math.log(distanceMeters) - Math.log(lowDistance))
            / (Math.log(highDistance) - Math.log(lowDistance));
    return VDOTS[upper - 1] + (VDOTS[upper] - VDOTS[upper - 1]) * ratio;
  }

  /** 거리 고정 목표 기록의 한계(ms). 목표 기록은 이 값보다 느려야 한다. */
  public static double minRecordMs(double distanceMeters) {
    requirePositive(distanceMeters, "distanceMeters");
    for (WorldRecord record : RECORDS)
      if (record.distanceMeters() == distanceMeters) return record.recordMs();
    return Vdot.durationFor(vdotAt(distanceMeters), distanceMeters);
  }

  /**
   * 시간 고정 목표 거리의 한계(m). 고정 시간에서 한계 기록이 그 시간이 되는 거리이고, 목표 거리는 이 값보다 짧아야 한다. 앱 {@code
   * WorldRecordLimit.maxDistanceMeters}와 같은 구간(1500m부터 두 배씩)과 이분법으로 푼다.
   */
  public static double maxDistanceMeters(double durationMs) {
    requirePositive(durationMs, "durationMs");
    double low = 0;
    double high = RECORDS.get(0).distanceMeters();
    int expand = 0;
    while (minRecordMs(high) < durationMs) {
      low = high;
      high *= 2;
      if (++expand >= MAX_BRACKET_STEPS)
        throw new IllegalArgumentException("세계 기록 기준 거리 범위 밖의 값이에요.");
    }
    return Vdot.bisect(low, high, d -> minRecordMs(d) >= durationMs);
  }

  /** 거리 고정 목표 기록이 한계보다 느린지. 한계와 같으면 범위 밖이다(허용 오차 1e-9). */
  public static boolean recordInRange(double distanceMeters, double targetTimeMs) {
    return Double.isFinite(targetTimeMs)
        && targetTimeMs - minRecordMs(distanceMeters) > Vdot.TOLERANCE;
  }

  /** 시간 고정 목표 거리가 한계보다 짧은지. 한계와 같으면 범위 밖이다(허용 오차 1e-9). */
  public static boolean distanceInRange(double durationMs, double distanceMeters) {
    requirePositive(distanceMeters, "distanceMeters");
    return maxDistanceMeters(durationMs) - distanceMeters > Vdot.TOLERANCE;
  }

  private static void requirePositive(double value, String name) {
    if (!Double.isFinite(value) || value <= 0)
      throw new IllegalArgumentException(name + "는 0보다 큰 유한한 값이어야 해요.");
  }
}
