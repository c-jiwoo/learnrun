package com.learnrun.stage.rule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.run.*;
import com.learnrun.shared.error.*;
import com.learnrun.shared.sync.MutationLedger;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 004의 bare-items 요청에 001 ledger를 연결한다. 바깥 요청 잠금은 자식 항목 전에 해제한다. */
@Service
@RequiredArgsConstructor
public class StageBatchSync {
  private final MutationLedger ledger;
  private final ObjectMapper mapper;
  private final PlatformTransactionManager transactionManager;

  public static UUID entityId(UUID user, String week) {
    return named("weekly-run-guide:" + user + ":" + week);
  }

  private static UUID named(String value) {
    return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
  }

  public <T> BatchResult sync(
      UUID user,
      UUID mutation,
      String scope,
      List<T> items,
      Function<T, UUID> entity,
      Function<T, BatchItemResult> apply,
      String trace) {
    TransactionTemplate tx = new TransactionTemplate(transactionManager);
    tx.setPropagationBehavior(
        org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    Object body = mapper.convertValue(Map.of("mutationId", mutation, "items", items), Map.class);
    // 성공·거절 여부와 무관하게 같은 outer id의 본문을 고정한다. 거절된 항목 receipt는 남기지 않는다.
    tx.execute(status -> ledger.execute(user, mutation, scope, body, UUID.class, () -> mutation));
    List<BatchItemResult> results = new ArrayList<>();
    for (int index = 0; index < items.size(); index++) {
      T item = items.get(index);
      UUID child = named("stage-item:" + scope + ":" + mutation + ":" + index);
      try {
        com.learnrun.shared.sync.LedgerResult<BatchItemResult> result;
        try {
          result =
              Objects.requireNonNull(
                  tx.execute(
                      status ->
                          ledger.execute(
                              user,
                              child,
                              scope + ":item",
                              body,
                              BatchItemResult.class,
                              () -> apply.apply(item))));
        } catch (org.springframework.dao.DataIntegrityViolationException race) {
          // 다른 계정의 동일 id INSERT 경쟁도 롤백 뒤 계정 검증으로 정리한다(001 runs:sync와 같은 순서).
          result =
              Objects.requireNonNull(
                  tx.execute(
                      status ->
                          ledger.execute(
                              user,
                              child,
                              scope + ":item",
                              body,
                              BatchItemResult.class,
                              () -> apply.apply(item))));
        }
        results.add(
            result.duplicate()
                ? result.response().withStatus(BatchItemStatus.DUPLICATE)
                : result.response());
      } catch (ApiException e) {
        results.add(
            new BatchItemResult(
                mutation,
                entity.apply(item),
                e.getStatus() == HttpStatus.CONFLICT
                    ? BatchItemStatus.CONFLICT
                    : BatchItemStatus.REJECTED,
                null,
                null,
                null,
                new ErrorResponse(
                    new ErrorBody(e.getCode(), e.getMessage(), trace, e.getDetails()))));
      }
    }
    return new BatchResult(results);
  }
}
