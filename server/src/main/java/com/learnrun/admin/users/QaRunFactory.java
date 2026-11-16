package com.learnrun.admin.users;

import com.learnrun.run.CadenceSample;
import com.learnrun.run.CadenceSource;
import com.learnrun.run.CalorieEstimate;
import com.learnrun.run.FixedTimeDistanceMeasurement;
import com.learnrun.run.GoalSnapshot;
import com.learnrun.run.GoalSnapshotKind;
import com.learnrun.run.Judgement;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.PhonePosition;
import com.learnrun.run.Report;
import com.learnrun.run.RoutePoint;
import com.learnrun.run.RunMode;
import com.learnrun.run.RunStart;
import com.learnrun.run.Split;
import com.learnrun.run.TargetDistanceMeasurement;
import com.learnrun.run.Tracking;
import com.learnrun.run.TrackingEndReason;
import com.learnrun.run.WeightSource;
import com.learnrun.run.report.ReportConsistencyValidator;
import com.learnrun.shared.model.Axis;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.JourneyKind;
import com.learnrun.stage.RunKind;
import com.learnrun.stage.StageState;
import com.learnrun.stage.rule.StageRules;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.lang.Nullable;

/**
 * QA용 유지 달리기 한 번을 앱이 보내는 네 영역(start·tracking·report·judgement) 값으로 만든다(S15P31E104-623). 일정한 페이스에
 * 1km 구간마다 조금씩 흔들림을 주고, 여의도 한강공원 둘레를 도는 경로를 그린다. 완료·통과·판정은 앱·서버 규칙과 같은 조건으로 계산해 run 동기화 검증을 그대로
 * 통과하게 한다. 일시정지·심박·피로 신호는 없다.
 */
final class QaRunFactory {
  static final String ZONE = "Asia/Seoul";
  static final String TRACKING_RULE_VERSION = "tracking-4";
  static final String REPORT_RULE_VERSION = "report-1.3.0";
  static final String MET_VERSION = "met-1.0.0";

  /** 앱 report 규칙의 기본 체중(shared/rules/report-rules.json defaultWeightKg). */
  static final double DEFAULT_WEIGHT_KG = 65.0;

  // 여의도 한강공원. 경로는 이 점에서 시작해 원을 돈다.
  private static final double START_LATITUDE = 37.5283;
  private static final double START_LONGITUDE = 126.9326;
  private static final double METERS_PER_DEGREE = 111_320.0;
  private static final double MAX_LOOP_RADIUS_METERS = 800.0;
  private static final int MAX_ROUTE_POINTS = 1500;
  private static final long CADENCE_INTERVAL_MS = 60_000;
  private static final double CADENCE_SPM = 168.0;

  record Plan(RunStart start, Tracking tracking, Report report, Judgement judgement) {}

  private QaRunFactory() {}

  /**
   * @param seed 구간 페이스 흔들림을 run마다 다르게 하는 값.
   * @param aiConsentId 시작 기록에 넣을 AI 피드백 동의. 없으면 피드백은 동의 없음으로 끝난다.
   */
  static Plan plan(
      StageState stage,
      Instant startedAt,
      double distanceMeters,
      long movingMs,
      int seed,
      @Nullable UUID aiConsentId) {
    ZoneId zone = ZoneId.of(ZONE);
    LocalDate localDate = startedAt.atZone(zone).toLocalDate();
    Goal goal = stage.maintenanceGoal();
    Axis axis = stage.axis();
    boolean journey = stage.journeyId() != null;
    RunStart start =
        new RunStart(
            RunKind.MAINTENANCE,
            new GoalSnapshot(
                GoalSnapshotKind.STAGE,
                goal,
                stage.ladderId(),
                stage.currentStageNumber(),
                null,
                null),
            RunMode.PHONE,
            startedAt,
            axis,
            axis == Axis.DURATION ? null : goal.distanceMeters(),
            stage.ladderId(),
            stage.currentStageNumber(),
            stage.currentStageNumber(),
            null,
            null,
            stage.targetPace(),
            ZONE,
            localDate,
            localDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
            DEFAULT_WEIGHT_KG,
            WeightSource.DEFAULT,
            PhonePosition.POCKET,
            null,
            aiConsentId,
            // 넣은 기록이 학습 데이터에 들어가지 않게 학습 동의는 비운다.
            null,
            journey ? StageRules.VERSION : null,
            stage.journeyId(),
            stage.journeyKind());

    Pacing pacing = new Pacing(distanceMeters, movingMs, seed);
    Instant endedAt = startedAt.plusMillis(movingMs);
    boolean completed =
        switch (axis) {
          case DURATION -> goal.durationMs() != null && movingMs >= goal.durationMs();
          default -> goal.distanceMeters() != null && distanceMeters >= goal.distanceMeters();
        };
    Instant goalCompletedAt = null;
    if (completed) {
      goalCompletedAt =
          axis == Axis.DURATION
              ? startedAt.plusMillis(goal.durationMs())
              : startedAt.plusMillis(pacing.timeAt(goal.distanceMeters()));
    }
    boolean holdDistance = stage.journeyKind() == JourneyKind.HOLD && axis == Axis.DISTANCE;
    double averagePace = movingMs / distanceMeters;
    Tracking tracking =
        new Tracking(
            endedAt,
            movingMs,
            movingMs,
            movingMs,
            axis == Axis.DURATION ? completed : null,
            distanceMeters,
            averagePace,
            route(pacing, startedAt),
            pacing.splits(),
            List.of(),
            cadence(startedAt, movingMs),
            Math.round(movingMs / 60_000.0 * CADENCE_SPM),
            List.of(),
            List.of(),
            null,
            List.of(),
            List.of(),
            TrackingEndReason.USER,
            List.of(),
            completed,
            goalCompletedAt,
            true,
            TRACKING_RULE_VERSION,
            null,
            holdDistance ? distanceMeters : null);

    Instant calculatedAt = endedAt.plusSeconds(5);
    TargetDistanceMeasurement targetDistance = null;
    if (start.targetDistanceMeters() != null && distanceMeters >= start.targetDistanceMeters()) {
      long reachedMs = pacing.timeAt(start.targetDistanceMeters());
      targetDistance =
          new TargetDistanceMeasurement(
              start.targetDistanceMeters(),
              reachedMs,
              startedAt.plusMillis(reachedMs),
              calculatedAt,
              REPORT_RULE_VERSION);
    }
    FixedTimeDistanceMeasurement fixedTime = null;
    if (stage.journeyKind() == JourneyKind.EXTEND
        && goal.durationMs() != null
        && movingMs >= goal.durationMs()) {
      fixedTime =
          new FixedTimeDistanceMeasurement(
              goal.durationMs(),
              pacing.distanceAt(goal.durationMs()),
              startedAt.plusMillis(goal.durationMs()),
              calculatedAt,
              REPORT_RULE_VERSION);
    }
    double ratio = pacing.inRangeRatio(stage.targetPace());
    Report report =
        new Report(
            3,
            ratio,
            null,
            passed(stage, goal, ratio, targetDistance, fixedTime),
            new CalorieEstimate(
                DEFAULT_WEIGHT_KG,
                WeightSource.DEFAULT,
                movingMs,
                averagePace,
                MET_VERSION,
                // 달리기 소모 열량 근사(체중 × km). 앱 MET 계산과 크게 다르지 않은 값이다.
                Math.round(DEFAULT_WEIGHT_KG * distanceMeters / 1000.0 * 10) / 10.0,
                calculatedAt),
            targetDistance,
            null,
            REPORT_RULE_VERSION,
            pacing.splitPaceCv(),
            null,
            null,
            null,
            fixedTime);
    // 유지 달리기는 판정 대상이 아니다(StageRules.status). 승급은 하지 않는다.
    Judgement judgement =
        new Judgement(JudgementStatus.NOT_APPLICABLE, endedAt.plusSeconds(10), false, completed);
    return new Plan(start, tracking, report, judgement);
  }

  // ReportConsistencyValidator와 같은 조건(report-1.3.0). 여정별 조건을 못 채우면 실패로 둔다.
  private static boolean passed(
      StageState stage,
      Goal goal,
      double ratio,
      @Nullable TargetDistanceMeasurement targetDistance,
      @Nullable FixedTimeDistanceMeasurement fixedTime) {
    if (ratio < ReportConsistencyValidator.PASS_RATIO) return false;
    if (stage.journeyKind() == JourneyKind.EXTEND) {
      return fixedTime != null
          && goal.distanceMeters() != null
          && fixedTime.distanceMeters() >= goal.distanceMeters();
    }
    boolean reduce =
        stage.journeyKind() == JourneyKind.REDUCE
            || (stage.journeyKind() == null && stage.axis() == Axis.RECORD);
    if (reduce) {
      return targetDistance != null
          && (goal.targetTimeMs() == null || targetDistance.movingMs() <= goal.targetTimeMs());
    }
    return true;
  }

  private static List<RoutePoint> route(Pacing pacing, Instant startedAt) {
    double radius = Math.min(pacing.distanceMeters / (2 * Math.PI), MAX_LOOP_RADIUS_METERS);
    long step = Math.max(5_000, ceilDiv(pacing.movingMs, MAX_ROUTE_POINTS - 1));
    List<RoutePoint> points = new ArrayList<>();
    double cosLat = Math.cos(Math.toRadians(START_LATITUDE));
    for (long at = 0; ; at = Math.min(at + step, pacing.movingMs)) {
      double angle = pacing.distanceAt(at) / radius;
      double north = radius * Math.sin(angle);
      double east = radius * (1 - Math.cos(angle));
      points.add(
          new RoutePoint(
              points.size(),
              startedAt.plusMillis(at),
              START_LATITUDE + north / METERS_PER_DEGREE,
              START_LONGITUDE + east / (METERS_PER_DEGREE * cosLat),
              15.0,
              5.0));
      if (at >= pacing.movingMs) break;
    }
    return points;
  }

  private static List<CadenceSample> cadence(Instant startedAt, long movingMs) {
    List<CadenceSample> samples = new ArrayList<>();
    for (long at = CADENCE_INTERVAL_MS; at <= movingMs; at += CADENCE_INTERVAL_MS) {
      int seq = samples.size();
      samples.add(
          new CadenceSample(
              seq,
              startedAt.plusMillis(at),
              CADENCE_SPM + 3 * Math.sin(seq * 0.7),
              CadenceSource.PHONE));
    }
    return samples;
  }

  private static long ceilDiv(long a, long b) {
    return (a + b - 1) / b;
  }

  /** 1km 구간별 시간. 구간 페이스를 ±3% 안에서 흔들고 전체 시간은 입력과 같게 맞춘다. */
  static final class Pacing {
    final double distanceMeters;
    final long movingMs;
    private final double[] lengths;
    private final long[] durations;

    Pacing(double distanceMeters, long movingMs, int seed) {
      this.distanceMeters = distanceMeters;
      this.movingMs = movingMs;
      int full = (int) Math.floor(distanceMeters / 1000.0);
      double rest = distanceMeters - full * 1000.0;
      // 1m 미만 잔여 구간은 앞 구간에 붙인다.
      boolean tail = rest >= 1.0 || full == 0;
      int n = full + (tail ? 1 : 0);
      lengths = new double[n];
      for (int i = 0; i < n; i++) lengths[i] = 1000.0;
      if (tail) lengths[n - 1] = full == 0 ? distanceMeters : rest;
      else lengths[n - 1] += rest;
      double[] weights = new double[n];
      double total = 0;
      for (int i = 0; i < n; i++) {
        weights[i] = lengths[i] * (1 + 0.03 * Math.sin(i * 1.3 + seed));
        total += weights[i];
      }
      durations = new long[n];
      long assigned = 0;
      for (int i = 0; i < n; i++) {
        durations[i] = i == n - 1 ? movingMs - assigned : Math.round(movingMs * weights[i] / total);
        assigned += durations[i];
      }
    }

    List<Split> splits() {
      List<Split> splits = new ArrayList<>(lengths.length);
      for (int i = 0; i < lengths.length; i++) {
        splits.add(new Split(i, lengths[i], durations[i], pace(i)));
      }
      return splits;
    }

    private double pace(int i) {
      return durations[i] / lengths[i];
    }

    /** 출발 뒤 ms 시점까지 간 거리. */
    double distanceAt(long ms) {
      double distance = 0;
      long elapsed = 0;
      for (int i = 0; i < lengths.length; i++) {
        if (ms <= elapsed + durations[i]) {
          return distance + lengths[i] * (ms - elapsed) / Math.max(1, durations[i]);
        }
        distance += lengths[i];
        elapsed += durations[i];
      }
      return distanceMeters;
    }

    /** meters 지점에 닿은 출발 뒤 시간(ms). */
    long timeAt(double meters) {
      double distance = 0;
      long elapsed = 0;
      for (int i = 0; i < lengths.length; i++) {
        if (meters <= distance + lengths[i]) {
          return elapsed + Math.round(durations[i] * (meters - distance) / lengths[i]);
        }
        distance += lengths[i];
        elapsed += durations[i];
      }
      return movingMs;
    }

    /** 목표 페이스 범위 안에서 달린 시간 비율. */
    double inRangeRatio(PaceRange range) {
      long inside = 0;
      for (int i = 0; i < lengths.length; i++) {
        double pace = pace(i);
        if (pace >= range.fastSecPerKm() && pace <= range.slowSecPerKm()) inside += durations[i];
      }
      return movingMs == 0 ? 0 : Math.round(inside * 1000.0 / movingMs) / 1000.0;
    }

    /** 1km 구간 페이스의 변동계수. 1km 구간이 둘 미만이면 null이다. */
    @Nullable
    Double splitPaceCv() {
      List<Double> paces = new ArrayList<>();
      for (int i = 0; i < lengths.length; i++) {
        if (lengths[i] >= 1000.0) paces.add(pace(i));
      }
      if (paces.size() < 2) return null;
      double mean = paces.stream().mapToDouble(Double::doubleValue).average().orElse(0);
      double variance =
          paces.stream().mapToDouble(p -> (p - mean) * (p - mean)).average().orElse(0);
      return Math.round(Math.sqrt(variance) / mean * 10_000) / 10_000.0;
    }
  }
}
