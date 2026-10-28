package com.learnrun.feedback.retention;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** 트랜잭션 매니저 호출로 배치별 commit·rollback 경계를 확인한다. 실제 DB 잠금은 통합 테스트에서 검증한다. */
class FeedbackPurgeBatchTest {
  @Test
  void 이백건씩_새_트랜잭션을_커밋한_뒤_다음_배치를_읽는다() {
    verifyBatches(false);
  }

  @Test
  void 다음_배치가_실패하면_그_배치만_롤백하고_앞선_커밋은_유지한다() {
    verifyBatches(true);
  }

  private void verifyBatches(boolean failSecond) {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
    AtomicInteger commits = new AtomicInteger();
    AtomicInteger queries = new AtomicInteger();
    List<UUID> first =
        IntStream.range(0, FeedbackPurgeService.BATCH_SIZE)
            .mapToObj(index -> UUID.randomUUID())
            .toList();
    when(manager.getTransaction(any()))
        .thenAnswer(
            call -> {
              TransactionDefinition definition = call.getArgument(0);
              assertEquals(
                  TransactionDefinition.PROPAGATION_REQUIRES_NEW,
                  definition.getPropagationBehavior());
              return new SimpleTransactionStatus();
            });
    doAnswer(
            call -> {
              commits.incrementAndGet();
              return null;
            })
        .when(manager)
        .commit(any());
    when(jdbc.queryForList(
            contains("LIMIT 200 FOR UPDATE SKIP LOCKED"), eq(UUID.class), any(Object[].class)))
        .thenAnswer(
            call -> {
              int batch = queries.getAndIncrement();
              assertEquals(batch, commits.get(), "다음 배치 전에 앞선 트랜잭션을 커밋해야 한다");
              if (batch == 0) return first;
              if (failSecond) throw new IllegalStateException("두 번째 배치 실패");
              return batch == 1 ? List.of(UUID.randomUUID()) : List.of();
            });
    var service =
        new FeedbackPurgeService(
            jdbc, Clock.fixed(Instant.parse("2026-10-27T00:00:00Z"), ZoneOffset.UTC), manager);
    if (failSecond) {
      assertThrows(IllegalStateException.class, () -> service.purgeExpired(Duration.ofDays(90)));
      assertEquals(1, commits.get());
      verify(manager).rollback(any());
    } else {
      assertEquals(FeedbackPurgeService.BATCH_SIZE + 1, service.purgeExpired(Duration.ofDays(90)));
      assertEquals(3, commits.get());
      verify(manager, never()).rollback(any());
    }
  }
}
