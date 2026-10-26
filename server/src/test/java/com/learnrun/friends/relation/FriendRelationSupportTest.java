package com.learnrun.friends.relation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

/** 014 T014: 쌍 잠금은 방향과 관계없이 같은 쌍을 순서대로 처리하고, 사용자 조회는 ACTIVE 계정만 돌려준다. */
class FriendRelationSupportTest extends EmbeddedPostgresIntegrationTest {
  @Autowired FriendPairLock pairLock;
  @Autowired FriendUserDirectory directory;
  @Autowired TransactionTemplate transactions;

  @Test
  void 잠금_키는_방향과_관계없이_같다() {
    UUID one = UUID.randomUUID();
    UUID other = UUID.randomUUID();

    assertEquals(FriendPairLock.key(one, other), FriendPairLock.key(other, one));
  }

  @Test
  void 트랜잭션_밖에서는_잠그지_않는다() {
    assertThrows(
        IllegalTransactionStateException.class,
        () -> pairLock.lock(UUID.randomUUID(), UUID.randomUUID()));
  }

  @Test
  void 같은_쌍을_반대_방향으로_잠가도_먼저_잡은_트랜잭션이_끝날_때까지_기다린다() throws Exception {
    UUID one = UUID.randomUUID();
    UUID other = UUID.randomUUID();
    List<String> order = new CopyOnWriteArrayList<>();
    CountDownLatch firstLocked = new CountDownLatch(1);

    CompletableFuture<Void> first =
        CompletableFuture.runAsync(
            () ->
                transactions.executeWithoutResult(
                    status -> {
                      pairLock.lock(one, other);
                      firstLocked.countDown();
                      sleep(300);
                      order.add("first-done");
                    }));
    assertTrue(firstLocked.await(5, TimeUnit.SECONDS));
    CompletableFuture<Void> second =
        CompletableFuture.runAsync(
            () ->
                transactions.executeWithoutResult(
                    status -> {
                      pairLock.lock(other, one);
                      order.add("second-locked");
                    }));

    CompletableFuture.allOf(first, second).get(10, TimeUnit.SECONDS);

    assertEquals(List.of("first-done", "second-locked"), order);
  }

  @Test
  void 삭제_대기_계정은_찾지_않고_여러_명을_한_번에_찾는다() {
    TestAccount active = createAccount();
    TestAccount pending = createAccount();
    jdbc.update(
        "UPDATE users SET status = 'DELETION_PENDING', deletion_requested_at = now(),"
            + " purge_at = now() + interval '30 days' WHERE id = ?",
        pending.userId());

    assertEquals("러너", directory.findActive(active.userId()).orElseThrow().nickname());
    assertTrue(directory.findActive(pending.userId()).isEmpty());

    Map<UUID, FriendUserDirectory.FriendUser> found =
        directory.findActive(List.of(active.userId(), pending.userId(), UUID.randomUUID()));
    assertEquals(List.of(active.userId()), List.copyOf(found.keySet()));
    assertEquals(16, found.get(active.userId()).accountHint().length());
    assertEquals(Map.of(), directory.findActive(List.of()));
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
  }
}
