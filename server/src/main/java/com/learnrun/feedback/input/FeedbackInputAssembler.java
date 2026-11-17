package com.learnrun.feedback.input;

import com.learnrun.run.CadenceSample;
import com.learnrun.run.CheckIn;
import com.learnrun.run.FatigueEvaluation;
import com.learnrun.run.FatigueSignal;
import com.learnrun.run.Report;
import com.learnrun.run.RunMode;
import com.learnrun.run.RunStart;
import com.learnrun.run.Split;
import com.learnrun.run.Tracking;
import com.learnrun.shared.model.Goal;
import com.learnrun.shared.model.PaceRange;
import com.learnrun.stage.RunKind;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * run 기록에서 provider 입력 요약을 만든다(research R3). {@link FeedbackInput}에 없는 정보는 담을 수 없으므로 여기서 좌표·이름·날짜를
 * 실수로 넣을 수 없다. 008·009가 기록에 넣은 값을 그대로 쓰고 다시 계산하지 않는다(spec Assumptions). 계정·run 조회는 부르는 쪽이 하고 이
 * class는 값만 바꾼다.
 */
@Component
public class FeedbackInputAssembler {
  /** 009 FR-019 기록 도전 추천 기준 비율(초안 값 95%). 앱 RecommendationRules와 같은 값이다. */
  static final int CHALLENGE_THRESHOLD_PERCENT = 95;

  /** 앱 RecommendationPolicy가 {@code Recommendation.reason}에 쉼표로 잇는 억제 사유 코드(009 data-model 1절). */
  static final Set<String> RECOMMENDATION_REASONS =
      Set.of(
          "BELOW_THRESHOLD", "FATIGUE_SIGNAL", "RPE_HIGH", "CHECKIN_FATIGUE_HIGH", "NOT_CHALLENGE");

  /** 1km 완주 구간으로 보는 최소 거리. GPS 반올림 오차를 1m 허용한다. */
  private static final double FULL_SPLIT_METERS = 999.0;

  public FeedbackInput assemble(
      RunStart start, Tracking tracking, @Nullable Report report, Extras extras) {
    boolean assessment = start.kind() == RunKind.ASSESSMENT;
    Goal goal = goal(start);
    PaceRange pace = start.targetPace();
    // 자동 종료를 끄고 목표 뒤에 더 달린 기록은 구간 페이스·케이던스·피로 신호를 목표 시점까지로 자른다(S15P31E104-690).
    // 거리·이동 시간 합계는 실제로 달린 값 그대로 넣는다.
    Tracking coached = GoalCut.apply(tracking);
    Cadence cadence = cadence(coached.cadenceSamples());
    Report result = assessment ? null : report;
    HeartRate heartRate = heartRate(start.mode(), tracking.fatigueEvaluation());
    return new FeedbackInput(
        start.kind(),
        assessment ? null : start.selectedStageNumber(),
        assessment ? null : extras.stageRunOrdinal(),
        start.axis(),
        goal == null ? null : goal.durationMs(),
        goal == null ? null : goal.distanceMeters(),
        goal == null ? null : goal.targetTimeMs(),
        pace == null ? null : pace.fastSecPerKm(),
        pace == null ? null : pace.slowSecPerKm(),
        fullSplitPaces(coached.gapSplits()),
        cadence.average(),
        cadence.early(),
        cadence.late(),
        tracking.distanceMeters(),
        tracking.movingMs(),
        result == null ? null : result.inRangeTimeRatio(),
        result == null ? null : result.passed(),
        report == null ? null : report.perceivedExertion(),
        checkIn(start.checkIn()),
        fatigueSignals(start.startedAt(), coached.fatigueSignals()),
        heartRate.drift(),
        heartRate.overloadMs(),
        result == null || result.improvement() == null ? null : result.improvement().kind(),
        result == null || result.improvement() == null
            ? Map.of()
            : nonNull(result.improvement().numbers()),
        result == null || result.recommendation() == null ? null : result.recommendation().kind(),
        recommendationReasons(result),
        result == null || result.recommendation() == null ? null : CHALLENGE_THRESHOLD_PERCENT,
        result == null ? null : extras.levelGuidance(),
        assessment ? extras.placement() : null,
        experience(extras.experience()));
  }

  // 기록 유지 추천의 억제 사유(018 US7, FR-038). 알 수 없는 코드는 빼서 모델에 넘기지 않는다.
  private static List<String> recommendationReasons(@Nullable Report result) {
    if (result == null
        || result.recommendation() == null
        || result.recommendation().reason() == null
        || result.recommendation().kind() != com.learnrun.run.RecommendationKind.MAINTENANCE) {
      return List.of();
    }
    List<String> reasons = new ArrayList<>();
    for (String code : result.recommendation().reason().split(",")) {
      String trimmed = code.strip();
      if (RECOMMENDATION_REASONS.contains(trimmed) && !reasons.contains(trimmed)) {
        reasons.add(trimmed);
      }
    }
    return reasons;
  }

  // 도전 달리기는 도전 목표를, 그 밖의 스테이지 달리기는 단계 목표를 쓴다. 측정은 목표가 없다.
  @Nullable
  private static Goal goal(RunStart start) {
    if (start.kind() == RunKind.CHALLENGE && start.challengeGoal() != null) {
      return start.challengeGoal();
    }
    return start.goalSnapshot() == null ? null : start.goalSnapshot().goal();
  }

  private static List<Double> fullSplitPaces(@Nullable List<Split> splits) {
    if (splits == null) {
      return List.of();
    }
    return splits.stream()
        .filter(split -> split.distanceMeters() >= FULL_SPLIT_METERS)
        .filter(split -> split.paceSecPerKm() != null)
        .map(Split::paceSecPerKm)
        .toList();
  }

  // 표본 시각 범위를 셋으로 나눠 앞·뒤 1/3의 평균을 낸다. 표본이 없으면 셋 다 null이다.
  private static Cadence cadence(@Nullable List<CadenceSample> samples) {
    if (samples == null || samples.isEmpty()) {
      return new Cadence(null, null, null);
    }
    Instant first = samples.get(0).at();
    Instant last = samples.get(samples.size() - 1).at();
    for (CadenceSample sample : samples) {
      if (sample.at().isBefore(first)) first = sample.at();
      if (sample.at().isAfter(last)) last = sample.at();
    }
    long span = Duration.between(first, last).toMillis();
    Instant earlyEnd = first.plusMillis(span / 3);
    Instant lateStart = last.minusMillis(span / 3);
    Double all = mean(samples);
    return new Cadence(
        all,
        span == 0 ? all : averageBefore(samples, earlyEnd),
        span == 0 ? all : averageFrom(samples, lateStart));
  }

  @Nullable
  private static Double averageBefore(List<CadenceSample> samples, Instant end) {
    return mean(samples.stream().filter(sample -> sample.at().isBefore(end)).toList());
  }

  @Nullable
  private static Double averageFrom(List<CadenceSample> samples, Instant start) {
    return mean(samples.stream().filter(sample -> !sample.at().isBefore(start)).toList());
  }

  @Nullable
  private static Double mean(List<CadenceSample> samples) {
    if (samples.isEmpty()) {
      return null;
    }
    return samples.stream().mapToDouble(CadenceSample::spm).average().orElseThrow();
  }

  @Nullable
  private static FeedbackInput.CheckIn checkIn(@Nullable CheckIn checkIn) {
    if (checkIn == null) {
      return null;
    }
    return new FeedbackInput.CheckIn(checkIn.pain(), checkIn.painAreas(), checkIn.fatigue());
  }

  private static List<FeedbackInput.FatigueSignal> fatigueSignals(
      Instant startedAt, @Nullable List<FatigueSignal> signals) {
    if (signals == null) {
      return List.of();
    }
    return signals.stream()
        .map(
            signal ->
                new FeedbackInput.FatigueSignal(
                    signal.kind(),
                    (int) Math.max(0, Duration.between(startedAt, signal.startedAt()).toSeconds()),
                    nonNull(signal.causes())))
        .toList();
  }

  // 워치를 찬 기록(PHONE_WATCH·WATCH)에서 008이 디커플링·과강도를 남긴 경우만(FR-006).
  private static HeartRate heartRate(RunMode mode, @Nullable FatigueEvaluation evaluation) {
    if (mode == RunMode.PHONE || evaluation == null) {
      return new HeartRate(null, null);
    }
    return new HeartRate(evaluation.decouplingPct(), evaluation.overloadTotalMs());
  }

  @Nullable
  private static FeedbackInput.Experience experience(@Nullable String value) {
    if (value == null) {
      return null;
    }
    for (FeedbackInput.Experience experience : FeedbackInput.Experience.values()) {
      if (experience.name().equals(value)) {
        return experience;
      }
    }
    return null;
  }

  private static <T> List<T> nonNull(@Nullable List<T> values) {
    return values == null ? List.of() : values;
  }

  private static <K, V> Map<K, V> nonNull(@Nullable Map<K, V> values) {
    return values == null ? Map.of() : values;
  }

  /**
   * run 밖에서 읽는 값.
   *
   * @param stageRunOrdinal 같은 계정의 스테이지 달리기(유지·도전) 중 몇 번째인지. 측정이면 쓰지 않는다
   * @param experience 001 profile의 러닝 경험(NEW·PAST·CURRENT)
   * @param levelGuidance {@link LevelGuidanceReader}가 읽은 결과 수준 안내와 근거. 없으면 null
   * @param placement {@link PlacementReader}가 읽은 첫 측정 배치 근거. 측정 run이 아니거나 없으면 null
   */
  public record Extras(
      @Nullable Integer stageRunOrdinal,
      @Nullable String experience,
      @Nullable FeedbackInput.LevelGuidance levelGuidance,
      @Nullable FeedbackInput.Placement placement) {
    public Extras(@Nullable Integer stageRunOrdinal, @Nullable String experience) {
      this(stageRunOrdinal, experience, null, null);
    }

    public Extras(
        @Nullable Integer stageRunOrdinal,
        @Nullable String experience,
        @Nullable FeedbackInput.LevelGuidance levelGuidance) {
      this(stageRunOrdinal, experience, levelGuidance, null);
    }
  }

  private record Cadence(@Nullable Double average, @Nullable Double early, @Nullable Double late) {}

  private record HeartRate(@Nullable Double drift, @Nullable Long overloadMs) {}
}
