package com.learnrun.consent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.learnrun.shared.event.ConsentWithdrawn;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.MutableClock;
import com.learnrun.support.TestAccount;
import java.io.UnsupportedEncodingException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** T118: 동의 이력 규칙(data-model 14절)과 ConsentWithdrawn 발행을 실제 PostgreSQL 16(embedded)에서 확인한다. */
@Import(ConsentHistoryIntegrationTest.Config.class)
class ConsentHistoryIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String CONSENTS = "/api/v1/me/consents";

  @Autowired private MutableClock clock;

  @Autowired private RecordedConsentEvents events;

  @Autowired private ConsentService consents;

  @BeforeEach
  void reset() {
    clock.setNow(Instant.now().truncatedTo(ChronoUnit.MILLIS));
    events.clear();
  }

  @AfterEach
  void removeDocuments() {
    ConsentSamples.deleteAddedDocuments(jdbc);
  }

  @Test
  @DisplayName("같은 종류·버전의 활성 동의는 하나뿐이라 다시 보내도 같은 행을 준다")
  void sameActiveConsentIsReturned() throws Exception {
    TestAccount account = createAccount();
    JsonNode first = json(record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION));
    clock.advance(Duration.ofMinutes(1));

    JsonNode second = json(record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION));

    assertEquals(first, second);
    assertEquals(1, activeRows(account, ConsentKind.AI_FEEDBACK));
  }

  @Test
  @DisplayName("같은 종류·버전에 mutationId만 다른 동의가 동시에 와도 500 없이 같은 행 하나를 준다")
  void concurrentConsentsShareOneRow() throws Exception {
    for (int round = 0; round < 5; round++) {
      TestAccount account = createAccount();
      List<Callable<ConsentRecord>> tasks =
          Collections.nCopies(
              4,
              () ->
                  consents.record(
                      account.getUserId(),
                      new ConsentCreate(
                          UUID.randomUUID(),
                          ConsentKind.AI_FEEDBACK,
                          ConsentSamples.SEED_VERSION,
                          null)));
      List<ConsentRecord> results = concurrently(tasks);

      assertEquals(1, results.stream().map(ConsentRecord::id).collect(Collectors.toSet()).size());
      assertEquals(1, activeRows(account, ConsentKind.AI_FEEDBACK));
    }
  }

  @Test
  @DisplayName("agreedAt·serverReceivedAt이 같으면 id(문자열 순서)가 큰 행을 최신으로 본다")
  void tieBreaksByIdString() throws Exception {
    TestAccount account = createAccount();
    Instant at = clock.getNow().minus(Duration.ofDays(1));
    UUID withdrawn =
        ConsentSamples.insertConsent(
            jdbc, account.getUserId(), ConsentKind.TRAINING, at, ConsentSamples.SEED_VERSION, at);
    UUID active =
        ConsentSamples.insertConsent(
            jdbc, account.getUserId(), ConsentKind.TRAINING, at, ConsentSamples.SEED_VERSION, null);
    UUID latest = withdrawn.toString().compareTo(active.toString()) >= 0 ? withdrawn : active;

    JsonNode training = effective(json(get(account, CONSENTS)), ConsentKind.TRAINING);

    assertEquals(latest.toString(), training.get("consentId").asText());
    assertEquals(latest.equals(active) ? "GRANTED" : "WITHDRAWN", training.get("status").asText());
  }

  @Test
  @DisplayName("철회 뒤 재동의는 새 id 행을 더하고 이전 행은 남긴다")
  void reconsentAddsNewRow() throws Exception {
    TestAccount account = createAccount();
    String first =
        json(record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION))
            .get("id")
            .asText();
    clock.advance(Duration.ofMinutes(1));
    withdraw(account, first, clock.getNow(), UUID.randomUUID());
    clock.advance(Duration.ofMinutes(1));

    JsonNode renewed = json(record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION));

    assertNotEquals(first, renewed.get("id").asText());
    assertEquals(clock.getNow(), Instant.parse(renewed.get("agreedAt").asText()));
    JsonNode view = json(get(account, CONSENTS));
    assertEquals(
        List.of(first, renewed.get("id").asText()),
        list(view.get("records")).stream().map(it -> it.get("id").asText()).toList());
    assertTrue(!view.get("records").get(0).get("withdrawnAt").isNull());
    JsonNode ai = effective(view, ConsentKind.AI_FEEDBACK);
    assertEquals("GRANTED", ai.get("status").asText());
    assertEquals(renewed.get("id"), ai.get("consentId"));
  }

  @Test
  @DisplayName("새 문구가 발효되면 RECONSENT_REQUIRED이고 이전 버전 동의는 409, 새 버전 동의는 새 행이다")
  void newDocumentRequiresReconsent() throws Exception {
    TestAccount account = createAccount();
    String old =
        json(record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION))
            .get("id")
            .asText();
    ConsentSamples.insertDocument(
        jdbc, ConsentKind.AI_FEEDBACK, "1.1.0", clock.getNow().plusSeconds(60));
    assertEquals(
        "GRANTED",
        effective(json(get(account, CONSENTS)), ConsentKind.AI_FEEDBACK).get("status").asText(),
        "발효 전");
    clock.advance(Duration.ofMinutes(2));

    JsonNode required = effective(json(get(account, CONSENTS)), ConsentKind.AI_FEEDBACK);
    assertEquals("RECONSENT_REQUIRED", required.get("status").asText());
    assertEquals(old, required.get("consentId").asText());

    MvcResult stale = record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION);
    assertEquals(409, stale.getResponse().getStatus());
    assertEquals("CONSENT_VERSION_CHANGED", json(stale).get("error").get("code").asText());
    assertEquals(
        "1.1.0", json(stale).get("error").get("details").get("currentTextVersion").asText());

    JsonNode renewed = json(record(account, ConsentKind.AI_FEEDBACK, "1.1.0"));
    assertNotEquals(old, renewed.get("id").asText());
    JsonNode view = json(get(account, CONSENTS));
    assertEquals(
        List.of("1.0.0", "1.1.0"),
        list(view.get("records")).stream().map(it -> it.get("textVersion").asText()).toList());
    assertTrue(view.get("records").get(0).get("withdrawnAt").isNull(), "이전 버전 행은 지우거나 바꾸지 않는다");
    assertEquals(renewed.get("id"), effective(view, ConsentKind.AI_FEEDBACK).get("consentId"));
  }

  @Test
  @DisplayName("offline 철회는 기기 시각을 withdrawalObservedAt에 남기고 효력 시각은 서버 시각을 넘지 않는다")
  void offlineWithdrawalIsCappedByServerTime() throws Exception {
    TestAccount account = createAccount();
    Instant agreedAt = clock.getNow().minus(Duration.ofDays(2));
    UUID past =
        ConsentSamples.insertConsent(
            jdbc,
            account.getUserId(),
            ConsentKind.AI_FEEDBACK,
            agreedAt,
            ConsentSamples.SEED_VERSION,
            null);
    UUID future =
        ConsentSamples.insertConsent(
            jdbc,
            account.getUserId(),
            ConsentKind.TRAINING,
            agreedAt,
            ConsentSamples.SEED_VERSION,
            null);

    // 서버가 알기 전에 기기에서 철회했다. 더 이른 시각부터 막는다.
    Instant observed = clock.getNow().minus(Duration.ofHours(3));
    JsonNode offline = json(withdraw(account, past.toString(), observed, UUID.randomUUID()));
    assertEquals(observed, Instant.parse(offline.get("withdrawnAt").asText()));
    assertEquals(observed, Instant.parse(offline.get("withdrawalObservedAt").asText()));
    assertEquals(agreedAt, Instant.parse(offline.get("serverReceivedAt").asText()));

    // 기기 시계가 앞서 있어도 클라이언트 시각만으로 허용 기간을 늘리지 않는다.
    Instant ahead = clock.getNow().plus(Duration.ofHours(5));
    JsonNode skewed = json(withdraw(account, future.toString(), ahead, UUID.randomUUID()));
    assertEquals(clock.getNow(), Instant.parse(skewed.get("withdrawnAt").asText()));
    assertEquals(ahead, Instant.parse(skewed.get("withdrawalObservedAt").asText()));
  }

  @Test
  @DisplayName("동의보다 앞선 기기 철회 시각은 효력 시각을 동의 시각으로 맞춘다")
  void withdrawalBeforeAgreementUsesAgreedAt() throws Exception {
    TestAccount account = createAccount();
    JsonNode created = json(record(account, ConsentKind.TRAINING, ConsentSamples.SEED_VERSION));
    Instant observed = clock.getNow().minus(Duration.ofMinutes(10));
    clock.advance(Duration.ofMinutes(1));

    JsonNode withdrawn =
        json(withdraw(account, created.get("id").asText(), observed, UUID.randomUUID()));

    assertEquals(created.get("agreedAt"), withdrawn.get("withdrawnAt"));
    assertEquals(observed, Instant.parse(withdrawn.get("withdrawalObservedAt").asText()));
  }

  @Test
  @DisplayName("철회 커밋 뒤 ConsentWithdrawn을 한 번만 낸다")
  void consentWithdrawnIsPublishedOnce() throws Exception {
    TestAccount account = createAccount();
    String id =
        json(record(account, ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION))
            .get("id")
            .asText();
    clock.advance(Duration.ofMinutes(1));
    UUID mutationId = UUID.randomUUID();

    JsonNode withdrawn = json(withdraw(account, id, clock.getNow(), mutationId));
    withdraw(account, id, clock.getNow(), mutationId);
    withdraw(account, id, clock.getNow().plusSeconds(10), UUID.randomUUID());
    withdraw(account, UUID.randomUUID().toString(), clock.getNow(), UUID.randomUUID());

    ConsentWithdrawn event = single(events.all);
    assertEquals(account.getUserId(), event.getUserId());
    assertEquals(UUID.fromString(id), event.getConsentId());
    assertEquals(ConsentKind.AI_FEEDBACK, event.getKind());
    assertEquals(Instant.parse(withdrawn.get("withdrawnAt").asText()), event.getWithdrawnAt());
  }

  @Test
  @DisplayName("동의 기록과 철회는 CONSENT 변경 번호를 남긴다")
  void recordAndWithdrawAppendChangeLog() throws Exception {
    TestAccount account = createAccount();
    String id =
        json(record(account, ConsentKind.TRAINING, ConsentSamples.SEED_VERSION)).get("id").asText();
    withdraw(account, id, clock.getNow(), UUID.randomUUID());

    List<Long> revisions =
        jdbc.queryForList(
            "SELECT revision FROM change_log WHERE user_id = ? AND entity_type = 'CONSENT' AND"
                + " entity_id = ? ORDER BY change_seq",
            Long.class,
            account.getUserId(),
            UUID.fromString(id));
    assertEquals(List.of(1L, 2L), revisions);
  }

  private MvcResult record(TestAccount account, ConsentKind kind, String textVersion) {
    return post(
        account,
        CONSENTS,
        Map.of(
            "mutationId",
            UUID.randomUUID().toString(),
            "kind",
            kind.name(),
            "textVersion",
            textVersion),
        true);
  }

  private MvcResult withdraw(
      TestAccount account, String consentId, Instant observedAt, UUID mutationId) {
    return post(
        account,
        CONSENTS + "/" + consentId + "/withdraw",
        Map.of("mutationId", mutationId.toString(), "observedAt", observedAt.toString()),
        true);
  }

  private int activeRows(TestAccount account, ConsentKind kind) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM consent_records WHERE user_id = ? AND kind = ? AND withdrawn_at IS"
            + " NULL",
        Integer.class,
        account.getUserId(),
        kind.name());
  }

  private static JsonNode effective(JsonNode view, ConsentKind kind) {
    List<JsonNode> matched =
        list(view.get("effective")).stream()
            .filter(it -> it.get("kind").asText().equals(kind.name()))
            .toList();
    return single(matched);
  }

  private static <T> List<T> concurrently(List<Callable<T>> tasks) throws Exception {
    ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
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
      for (Future<T> future : futures) {
        results.add(future.get(30, TimeUnit.SECONDS));
      }
      return results;
    } finally {
      pool.shutdownNow();
    }
  }

  private JsonNode json(MvcResult result)
      throws JsonProcessingException, UnsupportedEncodingException {
    return objectMapper.readTree(result.getResponse().getContentAsString());
  }

  private static List<JsonNode> list(JsonNode array) {
    List<JsonNode> nodes = new ArrayList<>();
    array.forEach(nodes::add);
    return nodes;
  }

  // Kotlin single처럼 원소가 정확히 하나가 아니면 실패한다.
  private static <T> T single(List<T> items) {
    if (items.size() != 1) {
      throw new IllegalArgumentException("원소가 " + items.size() + "개다");
    }
    return items.get(0);
  }

  static class RecordedConsentEvents {
    final List<ConsentWithdrawn> all = new CopyOnWriteArrayList<>();

    void clear() {
      all.clear();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void on(ConsentWithdrawn event) {
      all.add(event);
    }
  }

  @TestConfiguration
  static class Config {
    @Bean
    @Primary
    MutableClock mutableClock() {
      return new MutableClock();
    }

    @Bean
    RecordedConsentEvents recordedConsentEvents() {
      return new RecordedConsentEvents();
    }
  }
}
