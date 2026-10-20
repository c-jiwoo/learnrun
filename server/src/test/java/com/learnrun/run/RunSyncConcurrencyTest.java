package com.learnrun.run;

import static com.learnrun.run.RunSamples.batch;
import static com.learnrun.run.RunSamples.item;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.lang.Nullable;

/** 같은 run에 동시에 들어온 mutation이 서로를 덮지 않고, 동시 start가 batch 전체를 500으로 만들지 않는지 본다. */
@Import(RunSyncConcurrencyTest.VerifierConfig.class)
class RunSyncConcurrencyTest extends EmbeddedPostgresIntegrationTest {
  @Autowired private RunSyncService syncService;

  @Autowired private StartGate gate;

  @AfterEach
  void closeGate() {
    gate.barrier = null;
  }

  @Test
  @DisplayName("같은 계정이 같은 baseRevision으로 동시에 보내면 하나만 반영되고 나머지는 409다")
  void sameBaseRevisionAppliesOnce() throws Exception {
    TestAccount account = createAccount();
    for (int n = 0; n < 5; n++) {
      UUID runId = UUID.randomUUID();
      sync(account, item(getObjectMapper(), runId, "start", RunSamples.start()));

      List<BatchItemResult> results =
          flatten(
              concurrently(
                  () ->
                      sync(
                          account,
                          item(
                              getObjectMapper(),
                              runId,
                              "report",
                              RunSamples.report().withPassed(null))),
                  () ->
                      sync(
                          account,
                          item(
                              getObjectMapper(),
                              runId,
                              "report",
                              RunSamples.report().withPassed(null).withGapSource(null)))));

      assertEquals(
          List.of(BatchItemStatus.APPLIED, BatchItemStatus.CONFLICT),
          results.stream().map(BatchItemResult::status).sorted().toList());
      assertEquals(
          1L,
          getJdbc()
              .queryForObject("SELECT report_revision FROM runs WHERE id = ?", Long.class, runId));
    }
  }

  @Test
  @DisplayName("다른 계정이 같은 runId로 동시에 start하면 한쪽은 항목 결과로 거절된다")
  void concurrentForeignStartIsRejectedPerItem() throws Exception {
    TestAccount owner = createAccount();
    TestAccount intruder = createAccount();
    UUID runId = UUID.randomUUID();
    // 두 요청 모두 run이 없다고 읽은 뒤에 INSERT하도록 verifier에서 맞춘다.
    gate.barrier = new CyclicBarrier(2);

    List<BatchItemResult> results =
        flatten(
            concurrently(
                () -> sync(owner, item(getObjectMapper(), runId, "start", RunSamples.start())),
                () -> sync(intruder, item(getObjectMapper(), runId, "start", RunSamples.start()))));

    assertEquals(
        List.of(BatchItemStatus.APPLIED, BatchItemStatus.REJECTED),
        results.stream().map(BatchItemResult::status).sorted().toList());
    BatchItemResult rejected =
        results.stream().filter(it -> it.status() == BatchItemStatus.REJECTED).findFirst().get();
    assertNotNull(rejected.error());
    assertEquals("NOT_FOUND", rejected.error().getError().getCode());
    assertEquals(
        1,
        getJdbc().queryForObject("SELECT count(*) FROM runs WHERE id = ?", Integer.class, runId));
  }

  private List<BatchItemResult> sync(TestAccount account, ObjectNode... items) throws Exception {
    return syncService
        .sync(
            account.getUserId(),
            getObjectMapper().treeToValue(batch(getObjectMapper(), items), RunBatch.class),
            "trace")
        .results();
  }

  private static <T> List<T> flatten(List<List<T>> lists) {
    List<T> all = new ArrayList<>();
    lists.forEach(all::addAll);
    return all;
  }

  @SafeVarargs
  private static <T> List<T> concurrently(Callable<T>... tasks) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(tasks.length);
    try {
      CountDownLatch ready = new CountDownLatch(1);
      List<Future<T>> futures = new ArrayList<>();
      for (Callable<T> task : tasks) {
        futures.add(
            pool.submit(
                () -> {
                  ready.await();
                  return task.call();
                }));
      }
      ready.countDown();
      List<T> results = new ArrayList<>();
      for (Future<T> future : futures) results.add(future.get(30, TimeUnit.SECONDS));
      return results;
    } finally {
      pool.shutdownNow();
    }
  }

  static class StartGate implements RunStartVerifier {
    @Nullable volatile CyclicBarrier barrier;

    @Override
    @SneakyThrows
    public void verify(UUID userId, UUID runId, RunStart start) {
      CyclicBarrier current = barrier;
      if (current != null) current.await(10, TimeUnit.SECONDS);
    }
  }

  @TestConfiguration
  static class VerifierConfig {
    @Bean
    StartGate startGate() {
      return new StartGate();
    }
  }
}
