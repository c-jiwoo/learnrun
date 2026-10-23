package com.learnrun.engagement.api;

import com.learnrun.auth.AuthenticatedUser;
import com.learnrun.engagement.streak.StreakWeekEntity;
import com.learnrun.engagement.streak.StreakWeekMergeService;
import com.learnrun.engagement.streak.StreakWeekMergeService.WeekInput;
import com.learnrun.engagement.streak.StreakWeekRepository;
import com.learnrun.shared.error.ValidationException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 012 주 결과 병합·조회(contracts/openapi.yaml StreakWeekBatch·StreakWeekPage). 항목 결과는 HTTP 200 results에
 * 담는다.
 */
@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
public class StreakWeekController {
  static final String STREAM = "streak-weeks";
  private static final int MAX_WEEKS = 100;
  private final StreakWeekMergeService service;
  private final StreakWeekRepository weeks;

  @PostMapping("/engagement/streak-weeks:sync")
  public StreakWeekBatchResult sync(
      @AuthenticationPrincipal AuthenticatedUser user, @RequestBody StreakWeekBatch body) {
    if (body.weeks() == null || body.weeks().size() > MAX_WEEKS || body.bestStreak() < 0) {
      throw new ValidationException("weeks는 100개까지예요.", Map.of("parameter", "weeks"));
    }
    var result =
        service.merge(
            user.userId(),
            body.weeks().stream()
                .map(
                    w ->
                        new WeekInput(
                            w.weekStart(),
                            w.weeklyFrequency(),
                            w.completedCount(),
                            w.success(),
                            w.state(),
                            w.zoneId(),
                            w.closesAt(),
                            w.evaluatedAt()))
                .toList(),
            body.bestStreak());
    return new StreakWeekBatchResult(
        result.results().stream()
            .map(
                r ->
                    new StreakWeekResult(
                        r.weekStart(),
                        r.outcome().name(),
                        r.stored() == null ? null : stored(r.stored())))
            .toList(),
        result.bestStreak());
  }

  @GetMapping("/streak-weeks")
  public StreakWeekPage list(
      @AuthenticationPrincipal AuthenticatedUser user,
      @RequestParam(name = "cursor", required = false) @Nullable String cursor,
      @RequestParam(name = "limit", defaultValue = "100") int limit) {
    EngagementCursor.checkLimit(limit);
    UUID userId = user.userId();
    long after = EngagementCursor.decode(userId, STREAM, cursor);
    List<StreakWeekEntity> rows = weeks.findChanges(userId, after, limit + 1);
    boolean hasMore = rows.size() > limit;
    List<StreakWeekEntity> page = hasMore ? rows.subList(0, limit) : rows;
    long last = page.isEmpty() ? after : page.get(page.size() - 1).getChangeSeq();
    return new StreakWeekPage(
        page.stream().map(StreakWeekController::stored).toList(),
        service.bestOf(userId),
        EngagementCursor.encode(userId, STREAM, last),
        hasMore);
  }

  private static StreakWeekStored stored(StreakWeekEntity e) {
    return new StreakWeekStored(
        e.getWeekStart(),
        e.getWeeklyFrequency(),
        e.getCompletedCount(),
        e.getSuccess(),
        e.getState(),
        e.getZoneId(),
        e.getClosesAt(),
        e.getEvaluatedAt(),
        e.getRevision(),
        e.getUpdatedAt());
  }

  public record StreakWeek(
      LocalDate weekStart,
      int weeklyFrequency,
      int completedCount,
      @Nullable Boolean success,
      String state,
      String zoneId,
      Instant closesAt,
      @Nullable Instant evaluatedAt) {}

  public record StreakWeekBatch(UUID mutationId, List<StreakWeek> weeks, int bestStreak) {}

  public record StreakWeekStored(
      LocalDate weekStart,
      int weeklyFrequency,
      int completedCount,
      @Nullable Boolean success,
      String state,
      String zoneId,
      Instant closesAt,
      @Nullable Instant evaluatedAt,
      long revision,
      Instant updatedAt) {}

  public record StreakWeekResult(
      LocalDate weekStart, String outcome, @Nullable StreakWeekStored stored) {}

  public record StreakWeekBatchResult(List<StreakWeekResult> results, int bestStreak) {}

  public record StreakWeekPage(
      List<StreakWeekStored> items, int bestStreak, String nextCursor, boolean hasMore) {}
}
