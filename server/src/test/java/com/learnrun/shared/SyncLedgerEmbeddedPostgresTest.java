package com.learnrun.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.shared.error.ConflictException;
import com.learnrun.shared.sync.ChangeEntityType;
import com.learnrun.shared.sync.ChangeEntry;
import com.learnrun.shared.sync.ChangeLogService;
import com.learnrun.shared.sync.LedgerResult;
import com.learnrun.shared.sync.MutationLedger;
import com.learnrun.support.EmbeddedPostgresSupport;
import com.learnrun.support.TestObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.LongStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** T081 멱등 처리·changeSeq 발급을 Docker 없이 실제 PostgreSQL 16(embedded)에서 확인한다. */
class SyncLedgerEmbeddedPostgresTest {
  private final DataSource dataSource = EmbeddedPostgresSupport.migratedDatabase();
  private final JdbcTemplate jdbc = new JdbcTemplate(dataSource);
  private final TransactionTemplate tx =
      new TransactionTemplate(new DataSourceTransactionManager(dataSource));
  private final ChangeLogService changeLog = new ChangeLogService(jdbc);
  private final MutationLedger ledger =
      new MutationLedger(jdbc, TestObjectMapper.instance, changeLog, Clock.systemUTC());

  record Ack(int value) {}

  record Body(int n, Map<String, Integer> tags) {}

  @Test
  @DisplayName("같은 mutation은 원래 응답을 돌려주고 다시 실행하지 않는다")
  void returnsStoredResponse() {
    UUID user = newUser();
    UUID mutationId = UUID.randomUUID();
    AtomicInteger runs = new AtomicInteger();
    Supplier<Ack> apply = () -> new Ack(runs.incrementAndGet());

    LedgerResult<Ack> first =
        tx.execute(
            s ->
                ledger.execute(
                    user,
                    mutationId,
                    "scope",
                    new Body(1, ordered("b", 2, "a", 1)),
                    Ack.class,
                    apply));
    LedgerResult<Ack> second =
        tx.execute(
            s ->
                ledger.execute(
                    user,
                    mutationId,
                    "scope",
                    new Body(1, ordered("a", 1, "b", 2)),
                    Ack.class,
                    apply));

    assertFalse(first.duplicate());
    assertTrue(second.duplicate());
    assertEquals(new Ack(1), second.response());
    assertEquals(1, runs.get());
  }

  @Test
  @DisplayName("같은 mutationId에 다른 body나 다른 endpoint면 409다")
  void conflictsOnDifferentRequest() {
    UUID user = newUser();
    UUID mutationId = UUID.randomUUID();
    tx.execute(
        s ->
            ledger.execute(
                user, mutationId, "scope", new Body(1, Map.of()), Ack.class, () -> new Ack(1)));

    ConflictException differentBody =
        assertThrows(
            ConflictException.class,
            () ->
                tx.execute(
                    s ->
                        ledger.execute(
                            user,
                            mutationId,
                            "scope",
                            new Body(2, Map.of()),
                            Ack.class,
                            () -> new Ack(2))));
    assertEquals("MUTATION_CONFLICT", differentBody.getCode());
    assertThrows(
        ConflictException.class,
        () ->
            tx.execute(
                s ->
                    ledger.execute(
                        user,
                        mutationId,
                        "other",
                        new Body(1, Map.of()),
                        Ack.class,
                        () -> new Ack(1))));
    // 다른 계정은 같은 mutationId를 따로 쓴다.
    UUID other = newUser();
    assertFalse(
        tx.execute(
                s ->
                    ledger.execute(
                        other,
                        mutationId,
                        "scope",
                        new Body(9, Map.of()),
                        Ack.class,
                        () -> new Ack(9)))
            .duplicate());
  }

  @Test
  @DisplayName("적용이 실패하면 기록과 changeSeq가 함께 롤백된다")
  void rollsBackOnFailure() {
    UUID user = newUser();
    UUID mutationId = UUID.randomUUID();

    assertThrows(
        IllegalStateException.class,
        () ->
            tx.execute(
                s ->
                    ledger.execute(
                        user,
                        mutationId,
                        "scope",
                        new Body(1, Map.of()),
                        Ack.class,
                        () -> {
                          changeLog.append(
                              user, ChangeEntityType.FOUNDATION, user, 1, Instant.now());
                          throw new IllegalStateException("boom");
                        })));

    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM sync_mutations", Integer.class));
    assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM change_log", Integer.class));
    LedgerResult<Ack> retried =
        tx.execute(
            s ->
                ledger.execute(
                    user, mutationId, "scope", new Body(1, Map.of()), Ack.class, () -> new Ack(7)));
    assertEquals(new Ack(7), retried.response());
  }

  @Test
  @DisplayName("동시에 발급해도 계정별 changeSeq는 1부터 빈틈없고 계정끼리 섞이지 않는다")
  void issuesGaplessSequences() throws Exception {
    UUID a = newUser();
    UUID b = newUser();
    ExecutorService pool = Executors.newFixedThreadPool(8);
    try {
      List<Callable<Long>> tasks = new ArrayList<>();
      for (int i = 1; i <= 40; i++) {
        UUID user = i % 4 == 0 ? b : a;
        tasks.add(
            () ->
                tx.execute(
                    s ->
                        changeLog.append(
                            user, ChangeEntityType.RUN, UUID.randomUUID(), 1, Instant.now())));
      }
      for (Future<Long> future : pool.invokeAll(tasks)) {
        future.get();
      }
    } finally {
      pool.shutdown();
    }

    assertEquals(LongStream.rangeClosed(1, 30).boxed().toList(), seqs(a));
    assertEquals(LongStream.rangeClosed(1, 10).boxed().toList(), seqs(b));
    List<ChangeEntry> page = tx.execute(s -> changeLog.after(a, 25, 100));
    assertEquals(
        LongStream.rangeClosed(26, 30).boxed().toList(),
        page.stream().map(ChangeEntry::changeSeq).toList());
  }

  @Test
  @DisplayName("트랜잭션 밖에서는 쓰지 못한다")
  void requiresTransaction() {
    assertThrows(
        IllegalStateException.class,
        () ->
            changeLog.append(newUser(), ChangeEntityType.RUN, UUID.randomUUID(), 1, Instant.now()));
  }

  private List<Long> seqs(UUID user) {
    return jdbc.queryForList(
        "SELECT change_seq FROM change_log WHERE user_id = ? ORDER BY change_seq",
        Long.class,
        user);
  }

  private static Map<String, Integer> ordered(String k1, int v1, String k2, int v2) {
    Map<String, Integer> map = new LinkedHashMap<>();
    map.put(k1, v1);
    map.put(k2, v2);
    return map;
  }

  private UUID newUser() {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO users (id, provider, provider_subject, nickname, created_at, status, age_verified_at, age_verified_on, account_hint)
        VALUES (?, 'GOOGLE', ?, '러너' || left(md5(random()::text), 8), now(), 'ACTIVE', now(), CURRENT_DATE, '0123456789abcdef')""",
        id,
        "sub-" + id);
    return id;
  }
}
