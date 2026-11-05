package com.learnrun.feedback.weekly.input;

import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.weekly.summary.WeeklyPick;
import com.learnrun.feedback.weekly.summary.WeeklyRun;
import com.learnrun.feedback.weekly.summary.WeeklySummary;
import com.learnrun.run.CadenceSample;
import com.learnrun.run.CheckIn;
import com.learnrun.run.FatigueEvaluation;
import com.learnrun.run.FatigueSignal;
import com.learnrun.run.JudgementStatus;
import com.learnrun.run.RecommendationKind;
import com.learnrun.run.Split;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Component;

/**
 * 대상 run과 서버 계산 값으로 주간 입력 요약을 만든다(FR-022, research R8). {@link WeeklyReportInput}에 없는 정보는 담을 수 없으므로
 * 여기서 날짜·좌표·run id를 실수로 넣을 수 없다. 계정·run·계획 조회는 부르는 쪽이 하고 이 class는 값만 바꾼다.
 *
 * <ul>
 *   <li>run 순번은 그 주 시작 시각 순(1부터)이다.
 *   <li>러닝별 줄은 짚어보기 run을 먼저 넣고 나머지는 최근 run부터 채워 {@code maxRunLines}개까지다. 줄은 순번 순서로 보낸다.
 *   <li>짚어보기 run에는 010 {@link FeedbackInputAssembler} 결과를 붙인다.
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class WeeklyReportInputAssembler {
  /** 1km 완주 구간으로 보는 최소 거리. 010 입력과 같은 기준이다. */
  private static final double FULL_SPLIT_METERS = 999.0;

  private final FeedbackInputAssembler feedbackInputs;

  /**
   * @param runs 그 주 리포트 대상 run 전부(시작 시각 순)
   * @param context 계획·경험·줄 수·스테이지 달리기 순번
   */
  public WeeklyReportInput assemble(
      List<WeeklyRun> runs, WeeklySummary summary, List<WeeklyPick> picks, Context context) {
    Map<UUID, Integer> ordinals = new LinkedHashMap<>();
    for (int i = 0; i < runs.size(); i++) {
      ordinals.put(runs.get(i).runId(), i + 1);
    }
    Set<UUID> selected = selectLines(runs, picks, context.maxRunLines());
    List<WeeklyReportInput.RunLine> lines = new ArrayList<>();
    for (WeeklyRun run : runs) {
      if (selected.contains(run.runId())) {
        lines.add(line(run, ordinals.get(run.runId())));
      }
    }
    List<WeeklyReportInput.PickInput> pickInputs = new ArrayList<>();
    for (WeeklyPick pick : picks) {
      WeeklyRun run =
          runs.stream()
              .filter(candidate -> candidate.runId().equals(pick.runId()))
              .findFirst()
              .orElseThrow(() -> new IllegalArgumentException("짚어보기 run이 대상 run에 없다"));
      pickInputs.add(
          new WeeklyReportInput.PickInput(
              pick.role(), ordinals.get(run.runId()), feedbackInput(run, context)));
    }
    return new WeeklyReportInput(
        summary,
        lines,
        runs.size() - lines.size(),
        pickInputs,
        runs.stream().anyMatch(WeeklyRun::watch),
        context.plan(),
        experience(context.experience()));
  }

  /** 지난주 마지막 판정 run의 009 추천 종류(FR-020). 판정 run이 없으면 null. */
  @Nullable
  public static RecommendationKind lastRecommendation(List<WeeklyRun> runs) {
    return runs.stream()
        .filter(run -> run.verdict() != null)
        .max(Comparator.comparing(WeeklyRun::startedAt))
        .map(WeeklyRun::report)
        .map(report -> report.recommendation() == null ? null : report.recommendation().kind())
        .orElse(null);
  }

  // 짚어보기 run을 먼저, 나머지는 최근 run부터.
  private static Set<UUID> selectLines(List<WeeklyRun> runs, List<WeeklyPick> picks, int max) {
    Set<UUID> selected = new HashSet<>();
    for (WeeklyPick pick : picks) {
      if (selected.size() < max) {
        selected.add(pick.runId());
      }
    }
    for (int i = runs.size() - 1; i >= 0 && selected.size() < max; i--) {
      selected.add(runs.get(i).runId());
    }
    return selected;
  }

  private FeedbackInput feedbackInput(WeeklyRun run, Context context) {
    return feedbackInputs.assemble(
        run.start(),
        run.tracking(),
        run.report(),
        new FeedbackInputAssembler.Extras(
            context.stageRunOrdinals().get(run.runId()), context.experience()));
  }

  private static WeeklyReportInput.RunLine line(WeeklyRun run, int ordinal) {
    boolean assessment = run.assessment();
    JudgementStatus verdict = run.verdict();
    HeartRate heartRate = heartRate(run);
    CheckIn checkIn = run.start().checkIn();
    return new WeeklyReportInput.RunLine(
        ordinal,
        run.kind(),
        assessment ? null : run.start().selectedStageNumber(),
        run.start().axis(),
        run.distanceMeters(),
        run.movingMs(),
        run.interval() ? null : gapPace(run.tracking().gapSplits()),
        cadence(run.tracking().cadenceSamples()),
        assessment || run.interval() || run.report() == null
            ? null
            : run.report().inRangeTimeRatio(),
        run.intervalFastAverageRatio(),
        verdict == null
            ? WeeklyReportInput.Verdict.NONE
            : WeeklyReportInput.Verdict.valueOf(verdict.name()),
        fatigue(run),
        checkIn == null
            ? null
            : new FeedbackInput.CheckIn(checkIn.pain(), checkIn.painAreas(), checkIn.fatigue()),
        run.report() == null ? null : run.report().perceivedExertion(),
        heartRate.drift(),
        heartRate.overloadMs());
  }

  // 완주한 1km 구간의 GAP 페이스를 거리로 가중 평균한다. 구간이 없으면 null이다.
  @Nullable
  private static Double gapPace(@Nullable List<Split> splits) {
    if (splits == null) {
      return null;
    }
    double seconds = 0;
    double kilometers = 0;
    for (Split split : splits) {
      if (split.distanceMeters() >= FULL_SPLIT_METERS && split.paceSecPerKm() != null) {
        double km = split.distanceMeters() / 1000.0;
        seconds += split.paceSecPerKm() * km;
        kilometers += km;
      }
    }
    return kilometers == 0 ? null : seconds / kilometers;
  }

  @Nullable
  private static Double cadence(@Nullable List<CadenceSample> samples) {
    if (samples == null || samples.isEmpty()) {
      return null;
    }
    return samples.stream().mapToDouble(CadenceSample::spm).average().orElseThrow();
  }

  private static WeeklyReportInput.FatigueLine fatigue(WeeklyRun run) {
    List<FatigueSignal> signals = run.tracking().fatigueSignals();
    if (signals == null || signals.isEmpty()) {
      return new WeeklyReportInput.FatigueLine(false, null);
    }
    FatigueSignal first =
        signals.stream().min(Comparator.comparing(FatigueSignal::startedAt)).get();
    long offset = Duration.between(run.startedAt(), first.startedAt()).toSeconds();
    return new WeeklyReportInput.FatigueLine(true, (int) Math.max(0, offset));
  }

  // 워치를 찬 run에서 008이 남긴 값만(FR-019).
  private static HeartRate heartRate(WeeklyRun run) {
    FatigueEvaluation evaluation = run.tracking().fatigueEvaluation();
    if (!run.watch() || evaluation == null) {
      return new HeartRate(null, null);
    }
    return new HeartRate(evaluation.decouplingPct(), evaluation.overloadTotalMs());
  }

  @Nullable
  private static FeedbackInput.Experience experience(@Nullable String value) {
    for (FeedbackInput.Experience experience : FeedbackInput.Experience.values()) {
      if (experience.name().equals(value)) {
        return experience;
      }
    }
    return null;
  }

  private record HeartRate(@Nullable Double drift, @Nullable Long overloadMs) {}

  /**
   * run 밖에서 읽는 값.
   *
   * @param plan 다음 주 계획 입력
   * @param experience 001 profile 러닝 경험
   * @param maxRunLines 러닝별 줄 최대 수(설정 {@code max-run-lines})
   * @param stageRunOrdinals 짚어보기 run의 스테이지 달리기 순번(010 입력 {@code stageRunOrdinal})
   */
  public record Context(
      WeeklyReportInput.Plan plan,
      @Nullable String experience,
      int maxRunLines,
      Map<UUID, Integer> stageRunOrdinals) {}
}
