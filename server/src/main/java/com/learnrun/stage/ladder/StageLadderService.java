package com.learnrun.stage.ladder;

import com.learnrun.run.*;
import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.json.Required;
import com.learnrun.stage.rule.*;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class StageLadderService {
  private final StageStore store;
  private final StageRuleValidator validator;
  private final StageBatchSync batches;
  private final Clock clock;

  public record Request(@Required UUID mutationId, @Required List<StageLadderCreate> items) {}

  public record Response(List<StageLadder> items) {}

  @Transactional(readOnly = true)
  public Response list(UUID user) {
    return new Response(store.ladders(user));
  }

  public BatchResult sync(UUID user, Request request, String trace) {
    if (request.items().isEmpty()
        || request.items().size() > 20
        || request.items().stream().anyMatch(Objects::isNull))
      throw new com.learnrun.shared.error.ValidationException("사다리는 1~20개씩 보내 주세요.");
    request.items().forEach(StagePayloadValidator::ladder);
    return batches.sync(
        user,
        request.mutationId(),
        "stage-ladders:sync",
        request.items(),
        StageLadderCreate::id,
        item -> {
          var old = store.ladder(user, item.id());
          if (store.foreignLadder(user, item.id())) throw StageRules.violation("LADDER_ACCOUNT");
          if (old != null && !old.value().equals(item))
            throw new ConflictException(
                "REVISION_CONFLICT", "같은 id의 사다리 내용이 달라요.", Map.of("server", old));
          if (old != null)
            return new BatchItemResult(
                request.mutationId(),
                item.id(),
                BatchItemStatus.DUPLICATE,
                old.revision(),
                null,
                old.updatedAt(),
                null);
          validator.ladder(user, item);
          var saved = store.insert(user, item, clock.instant().truncatedTo(ChronoUnit.MILLIS));
          return new BatchItemResult(
              request.mutationId(),
              item.id(),
              BatchItemStatus.APPLIED,
              saved.revision(),
              null,
              saved.updatedAt(),
              null);
        },
        trace);
  }
}
