package com.learnrun.feedback.weekly.summary;

import com.learnrun.run.JudgementStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import org.springframework.stereotype.Component;

/**
 * 짚어보기 run을 서버 규칙으로 고른다(FR-017, research R7). 같은 입력이면 늘 같은 run을 고른다.
 *
 * <ul>
 *   <li>후보: 판정(통과·실패)과 비교 값이 있는 run. 측정, 판정 없이 보관한 run, 판정할 수 없는 인터벌은 뺀다.
 *   <li>가장 좋았던 run: 통과 중 비교 값이 가장 높은 run. 같으면 이동 시간이 긴 run, 그래도 같으면 늦게 시작한 run. 통과가 없으면 전체에서 같은 규칙.
 *   <li>아쉬웠던 run: 나머지 중 실패가 있으면 그중, 없으면 피로 신호가 있는 run 중, 그것도 없으면 나머지 전체에서 비교 값이 가장 낮은 run. 같으면 늦게
 *       시작한 run.
 *   <li>후보가 하나면 {@code ONLY} 카드 하나, 없으면 빈 목록.
 * </ul>
 */
@Component
public class ReviewPicker {
  private static final Comparator<Candidate> BEST_FIRST =
      Comparator.comparingDouble(Candidate::value)
          .thenComparingLong(candidate -> candidate.run().movingMs())
          .thenComparing(candidate -> candidate.run().startedAt())
          .reversed();
  private static final Comparator<Candidate> WORST_FIRST =
      Comparator.comparingDouble(Candidate::value)
          .thenComparing(
              candidate -> candidate.run().startedAt(), Comparator.<Instant>reverseOrder());

  /**
   * @param runs 그 주 리포트 대상 run 전부(시작 시각 순). 순번은 이 목록의 위치로 정한다
   */
  public List<WeeklyPick> pick(List<WeeklyRun> runs) {
    List<Candidate> candidates =
        IntStream.range(0, runs.size())
            .filter(i -> runs.get(i).verdict() != null && runs.get(i).comparisonValue() != null)
            .mapToObj(i -> new Candidate(runs.get(i), i + 1, runs.get(i).comparisonValue()))
            .toList();
    if (candidates.isEmpty()) {
      return List.of();
    }
    if (candidates.size() == 1) {
      return List.of(card(WeeklyPick.Role.ONLY, candidates.get(0)));
    }
    List<Candidate> passed = filter(candidates, c -> c.verdict() == JudgementStatus.PASSED);
    Candidate best =
        (passed.isEmpty() ? candidates : passed).stream().min(BEST_FIRST).orElseThrow();
    List<Candidate> rest = filter(candidates, c -> c != best);
    List<Candidate> failed = filter(rest, c -> c.verdict() == JudgementStatus.FAILED);
    List<Candidate> tired = filter(rest, c -> c.run().fatigue());
    List<Candidate> pool = !failed.isEmpty() ? failed : !tired.isEmpty() ? tired : rest;
    Candidate worst = pool.stream().min(WORST_FIRST).orElseThrow();
    List<WeeklyPick> picks = new ArrayList<>();
    picks.add(card(WeeklyPick.Role.BEST, best));
    picks.add(card(WeeklyPick.Role.WORST, worst));
    return List.copyOf(picks);
  }

  private static List<Candidate> filter(List<Candidate> candidates, Predicate<Candidate> keep) {
    return candidates.stream().filter(keep).toList();
  }

  private static WeeklyPick card(WeeklyPick.Role role, Candidate candidate) {
    WeeklyRun run = candidate.run();
    return new WeeklyPick(
        role,
        run.runId(),
        candidate.ordinal(),
        run.localDate(),
        run.kind(),
        run.distanceMeters(),
        candidate.verdict());
  }

  private record Candidate(WeeklyRun run, int ordinal, double value) {
    JudgementStatus verdict() {
      return run.verdict();
    }
  }
}
