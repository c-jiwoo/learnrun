package com.learnrun.feedback.input;

import com.learnrun.run.CadenceSample;
import com.learnrun.run.FatigueSignal;
import com.learnrun.run.RoutePoint;
import com.learnrun.run.Split;
import com.learnrun.run.Tracking;
import com.learnrun.run.TrackingEndReason;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.springframework.lang.Nullable;

/**
 * 목표를 채운 뒤에도 더 달린 기록에서 AI 입력 요약이 볼 구간을 목표 시점까지로 자른다(018 Session 2026-11-17, 009 FR-003,
 * S15P31E104-690). 앱 core/domain {@code GoalCut}과 같은 규칙이다.
 *
 * <p>적용 조건: {@code goalCompletedAt}이 있고, 종료 사유가 {@code GOAL}이 아니며, 종료가 완료보다 30초 넘게 뒤다. 1km 구간에는 시각이
 * 없어서 경로 거리에서 목표 시점까지의 비율로 완료 지점을 구하고 그 안(50m 여유)에서 끝난 구간만 남긴다. 거리·이동 시간 합계는 자르지 않는다.
 */
final class GoalCut {
  static final long MIN_AFTER_GOAL_MS = 30_000L;
  static final double TOLERANCE_METERS = 50.0;
  private static final double EARTH_RADIUS_M = 6_371_000.0;

  private final Instant goalCompletedAt;
  private final double routeShare;

  private GoalCut(Instant goalCompletedAt, double routeShare) {
    this.goalCompletedAt = goalCompletedAt;
    this.routeShare = routeShare;
  }

  /** 자를 기록이면 {@link GoalCut}, 아니면 null. */
  @Nullable
  static GoalCut of(Tracking tracking) {
    Instant goalAt = tracking.goalCompletedAt();
    Instant endedAt = tracking.endedAt();
    if (goalAt == null || endedAt == null) {
      return null;
    }
    if (tracking.trackingEndReason() == TrackingEndReason.GOAL) {
      return null;
    }
    if (Duration.between(goalAt, endedAt).toMillis() <= MIN_AFTER_GOAL_MS) {
      return null;
    }
    return new GoalCut(goalAt, routeShare(tracking.routePoints(), goalAt));
  }

  /** 잘라야 하면 구간·케이던스·피로 신호를 목표 시점까지로 자른 기록, 아니면 그대로. */
  static Tracking apply(Tracking tracking) {
    GoalCut cut = of(tracking);
    if (cut == null) {
      return tracking;
    }
    return tracking
        .withSplits(cut.splits(tracking.splits()))
        .withGapSplits(cut.splits(tracking.gapSplits()))
        .withCadenceSamples(cut.cadence(tracking.cadenceSamples()))
        .withFatigueSignals(cut.signals(tracking.fatigueSignals()));
  }

  double routeShare() {
    return routeShare;
  }

  List<Split> splits(@Nullable List<Split> splits) {
    if (splits == null || splits.isEmpty()) {
      return splits == null ? List.of() : splits;
    }
    double total = splits.stream().mapToDouble(Split::distanceMeters).sum();
    double until = total * routeShare + TOLERANCE_METERS;
    List<Split> kept = new ArrayList<>();
    double cumulative = 0.0;
    for (Split split : splits) {
      cumulative += split.distanceMeters();
      if (cumulative > until) {
        break;
      }
      kept.add(split);
    }
    return kept;
  }

  List<FatigueSignal> signals(@Nullable List<FatigueSignal> signals) {
    if (signals == null) {
      return List.of();
    }
    return signals.stream().filter(signal -> !signal.startedAt().isAfter(goalCompletedAt)).toList();
  }

  List<CadenceSample> cadence(@Nullable List<CadenceSample> samples) {
    if (samples == null) {
      return List.of();
    }
    return samples.stream().filter(sample -> !sample.at().isAfter(goalCompletedAt)).toList();
  }

  private static double routeShare(@Nullable List<RoutePoint> points, Instant until) {
    if (points == null || points.size() < 2) {
      return 1.0;
    }
    double total = 0.0;
    double before = 0.0;
    for (int i = 1; i < points.size(); i++) {
      RoutePoint a = points.get(i - 1);
      RoutePoint b = points.get(i);
      double d = distanceMeters(a.latitude(), a.longitude(), b.latitude(), b.longitude());
      total += d;
      if (!b.at().isAfter(until)) {
        before += d;
      }
    }
    return total <= 0.0 ? 1.0 : Math.min(1.0, Math.max(0.0, before / total));
  }

  // 앱 Geo.distanceMeters와 같은 haversine 식이다.
  private static double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
    double dLat = Math.toRadians(lat2 - lat1);
    double dLon = Math.toRadians(lon2 - lon1);
    double a =
        Math.sin(dLat / 2) * Math.sin(dLat / 2)
            + Math.cos(Math.toRadians(lat1))
                * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2)
                * Math.sin(dLon / 2);
    return 2 * EARTH_RADIUS_M * Math.asin(Math.sqrt(a));
  }
}
