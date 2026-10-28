package com.learnrun.stage.weekly;

import com.learnrun.run.*;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.json.Required;
import com.learnrun.stage.rule.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WeeklyRunGuideService {
  private final StageStore store;
  private final StageRuleValidator validator;
  private final StageBatchSync batches;
  private final Clock clock;

  public record Request(@Required UUID mutationId, @Required List<WeeklyRunGuideUpsert> items) {}

  public record Response(List<WeeklyRunGuide> items) {}

  @Transactional(readOnly = true)
  public Response list(UUID user, LocalDate from, LocalDate to) {
    LocalDate end =
        to == null
            ? LocalDate.now(clock).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            : to;
    LocalDate start = from == null ? end.minusWeeks(11) : from;
    if (start.getDayOfWeek() != DayOfWeek.MONDAY
        || end.getDayOfWeek() != DayOfWeek.MONDAY
        || start.isAfter(end)
        || ChronoUnit.WEEKS.between(start, end) >= 53)
      throw new ValidationException("월요일 기준 최대 53주까지 조회할 수 있어요.");
    return new Response(store.guides(user, start, end));
  }

  public BatchResult sync(UUID user, Request request, String trace) {
    if (request.items().isEmpty()
        || request.items().size() > 53
        || request.items().stream().anyMatch(Objects::isNull))
      throw new ValidationException("주간 안내는 1~53개씩 보내 주세요.");
    request.items().forEach(StagePayloadValidator::guide);
    return batches.sync(
        user,
        request.mutationId(),
        "weekly-run-guides:sync",
        request.items(),
        v -> StageBatchSync.entityId(user, v.weekStart().toString()),
        v -> {
          var old = store.guide(user, v.weekStart());
          validator.guide(
              user,
              old == null ? v : old.value().withRecognizedRunIds(v.recognizedRunIds()),
              old == null);
          var saved = store.save(user, v, old, clock.instant().truncatedTo(ChronoUnit.MILLIS));
          return new BatchItemResult(
              request.mutationId(),
              StageBatchSync.entityId(user, v.weekStart().toString()),
              old == saved ? BatchItemStatus.DUPLICATE : BatchItemStatus.APPLIED,
              saved.revision(),
              null,
              saved.updatedAt(),
              null);
        },
        trace);
  }
}
