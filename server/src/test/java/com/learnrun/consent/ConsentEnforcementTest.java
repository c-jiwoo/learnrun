package com.learnrun.consent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.learnrun.run.BatchItemResult;
import com.learnrun.run.BatchItemStatus;
import com.learnrun.run.CheckIn;
import com.learnrun.run.RunBatch;
import com.learnrun.run.RunSamples;
import com.learnrun.run.RunStart;
import com.learnrun.run.RunSyncService;
import com.learnrun.stage.RunKind;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.MutableClock;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.lang.Nullable;

/**
 * T119: 시작 snapshot 동의 참조 + 서버 이력으로 정하는 전송 허용(SC-007, research 7절, 010 research R2). fixture
 * `CONSENT_WITHDRAWN`·`RECONSENTED`와 같은 주(2026-10-26 월)를 서버에서 재생한다. run은 run 동기화(RunSyncService)로
 * 올려 RunConsentVerifier도 함께 지난다.
 */
@Import(ConsentEnforcementTest.Config.class)
class ConsentEnforcementTest extends EmbeddedPostgresIntegrationTest {
  private static final Instant NOW = Instant.parse("2026-11-02T00:00:00Z");
  private static final Instant AGREED_AT = Instant.parse("2026-10-20T00:00:00Z");

  // 서울 기준 화 07:00, 수 12:00, 목 07:00
  private static final Instant TUESDAY = Instant.parse("2026-10-26T22:00:00Z");
  private static final Instant WEDNESDAY_NOON = Instant.parse("2026-10-28T03:00:00Z");
  private static final Instant THURSDAY = Instant.parse("2026-10-28T22:00:00Z");
  private static final String V2 = "1.1.0";
  private static final Instant V2_EFFECTIVE_AT = Instant.parse("2026-10-27T12:00:00Z");

  private static final RunSamples SAMPLES = RunSamples.INSTANCE;

  @Autowired private MutableClock clock;

  @Autowired private RunSyncService runSync;

  @Autowired private ConsentService consents;

  @Autowired private ConsentPolicyService policy;

  @BeforeEach
  void fixClock() {
    clock.setNow(NOW);
  }

  @AfterEach
  void removeDocuments() {
    ConsentSamples.deleteAddedDocuments(jdbc);
  }

  @Test
  @DisplayName("CONSENT_WITHDRAWN 철회 뒤 시작한 run은 aiConsentId가 null이고 이전 run도 미발송 요청은 불허한다")
  void withdrawnConsentBlocksBeforeAndAfterRuns() {
    TestAccount account = createAccount();
    UUID ai = insertConsent(account, ConsentKind.AI_FEEDBACK, AGREED_AT);
    UUID training = insertConsent(account, ConsentKind.TRAINING, AGREED_AT);
    UUID before = UUID.randomUUID();
    sync(
        account,
        item(before, "start", start(TUESDAY, ai, training)),
        item(before, "tracking", tracking()),
        item(before, "report", SAMPLES.report(true, 0.04, null)));
    assertTrue(
        policy.decide(account.getUserId(), before, ConsentKind.AI_FEEDBACK).allowed(), "철회 전에는 허용");
    Map<String, Object> runBefore = runRow(before);

    consents.withdraw(
        account.getUserId(), ai, new ConsentWithdraw(UUID.randomUUID(), WEDNESDAY_NOON));
    UUID after = UUID.randomUUID();
    sync(account, item(after, "start", start(THURSDAY, null, training)));

    assertNull(storedConsentId(after, "aiConsentId"));
    assertDenied(account, after, ConsentKind.AI_FEEDBACK, ConsentDenial.NONE_AT_START);
    assertDenied(account, before, ConsentKind.AI_FEEDBACK, ConsentDenial.WITHDRAWN);
    assertTrue(
        policy.decide(account.getUserId(), before, ConsentKind.TRAINING).allowed(),
        "철회하지 않은 용도는 그대로");
    assertTrue(policy.decide(account.getUserId(), after, ConsentKind.TRAINING).allowed());
    // 철회는 과거 run의 동의 참조와 이미 만든 결과(report)를 바꾸지 않는다. 생성된 피드백 보존은 010이 이 판단 위에서 지킨다.
    assertEquals(ai.toString(), storedConsentId(before, "aiConsentId"));
    assertEquals(runBefore, runRow(before));
  }

  @Test
  @DisplayName("철회한 동의 id를 들고 철회 뒤 시작한 run은 저장하되 전송은 불허한다")
  void runWithWithdrawnConsentIsStoredButDenied() {
    TestAccount account = createAccount();
    UUID ai = insertConsent(account, ConsentKind.AI_FEEDBACK, AGREED_AT);
    consents.withdraw(
        account.getUserId(), ai, new ConsentWithdraw(UUID.randomUUID(), WEDNESDAY_NOON));
    UUID runId = UUID.randomUUID();

    // 다른 기기가 철회를 모른 채 시작한 run이다. 기록은 잃지 않는다.
    BatchItemResult result = single(sync(account, item(runId, "start", start(THURSDAY, ai, null))));

    assertEquals(BatchItemStatus.APPLIED, result.getStatus());
    assertDenied(account, runId, ConsentKind.AI_FEEDBACK, ConsentDenial.WITHDRAWN_BEFORE_START);
  }

  @Test
  @DisplayName("시작 때 미동의였던 run은 나중에 동의해도 불허한다")
  void unconsentedRunStaysDenied() {
    TestAccount account = createAccount();
    UUID unconsented = UUID.randomUUID();
    sync(account, item(unconsented, "start", start(TUESDAY, null, null)));

    consents.record(
        account.getUserId(),
        new ConsentCreate(
            UUID.randomUUID(), ConsentKind.AI_FEEDBACK, ConsentSamples.SEED_VERSION, null));

    assertDenied(account, unconsented, ConsentKind.AI_FEEDBACK, ConsentDenial.NONE_AT_START);
    assertDenied(account, unconsented, ConsentKind.TRAINING, ConsentDenial.NONE_AT_START);
  }

  @Test
  @DisplayName("시작보다 늦게 서버에 기록된 동의를 가리키는 run은 불허한다")
  void consentAgreedAfterStartIsDenied() {
    TestAccount account = createAccount();
    // offline 재동의 뒤 ack 전에 시작한 run. 서버 agreedAt은 수신 시각이라 시작보다 늦다.
    UUID lateConsent = insertConsent(account, ConsentKind.AI_FEEDBACK, THURSDAY);
    UUID runId = UUID.randomUUID();

    sync(account, item(runId, "start", start(TUESDAY, lateConsent, null)));

    assertDenied(account, runId, ConsentKind.AI_FEEDBACK, ConsentDenial.AGREED_AFTER_START);
  }

  @Test
  @DisplayName("offline 동의는 기기 동의 시각(agreedObservedAt)을 agreedAt으로 써서 그 뒤 시작한 run을 허용한다")
  void offlineConsentUsesObservedTime() {
    TestAccount account = createAccount();
    // 화요일 시작 전에 offline으로 동의하고, 동기화는 NOW(11-02)에 됐다.
    Instant observed = TUESDAY.minusSeconds(600);
    ConsentRecord consent =
        consents.record(
            account.getUserId(),
            create(ConsentKind.AI_FEEDBACK, observed, ConsentSamples.SEED_VERSION));
    UUID runId = UUID.randomUUID();

    sync(account, item(runId, "start", start(TUESDAY, consent.id(), null)));

    assertEquals(observed, consent.agreedAt());
    assertEquals(NOW, consent.serverReceivedAt());
    assertNull(
        policy.startDenial(account.getUserId(), ConsentKind.AI_FEEDBACK, consent.id(), TUESDAY));
    assertTrue(policy.decide(account.getUserId(), runId, ConsentKind.AI_FEEDBACK).allowed());
  }

  @Test
  @DisplayName("agreedObservedAt이 없으면 서버 수신 시각이 agreedAt이라 그 전에 시작한 run은 불허한다")
  void missingObservedTimeUsesServerTime() {
    TestAccount account = createAccount();
    ConsentRecord consent =
        consents.record(
            account.getUserId(),
            create(ConsentKind.AI_FEEDBACK, null, ConsentSamples.SEED_VERSION));
    UUID runId = UUID.randomUUID();

    sync(account, item(runId, "start", start(TUESDAY, consent.id(), null)));

    assertEquals(NOW, consent.agreedAt());
    assertDenied(account, runId, ConsentKind.AI_FEEDBACK, ConsentDenial.AGREED_AFTER_START);
  }

  @Test
  @DisplayName("agreedObservedAt은 서버 시각을 넘지 않고 문구 발효 시각과 이전 동의 시각보다 앞서지 않는다")
  void observedTimeIsBounded() {
    TestAccount account = createAccount();
    // 기기 시계가 앞서 있어도 서버 시각까지만 인정한다.
    ConsentRecord ahead =
        consents.record(
            account.getUserId(),
            create(ConsentKind.TRAINING, NOW.plusSeconds(18_000), ConsentSamples.SEED_VERSION));
    assertEquals(NOW, ahead.agreedAt());

    // 문구 발효 전 시각은 발효 시각으로 맞춘다.
    ConsentSamples.insertDocument(jdbc, ConsentKind.AI_FEEDBACK, V2, V2_EFFECTIVE_AT);
    ConsentRecord early =
        consents.record(account.getUserId(), create(ConsentKind.AI_FEEDBACK, AGREED_AT, V2));
    assertEquals(V2_EFFECTIVE_AT, early.agreedAt());

    // 철회 뒤 재동의가 이전 동의보다 이른 시각으로 오면 이전 행이 최신으로 읽혀 효력이 뒤집히므로 이전 동의 시각으로 맞춘다.
    consents.withdraw(account.getUserId(), early.id(), new ConsentWithdraw(UUID.randomUUID(), NOW));
    clock.setNow(NOW.plusSeconds(60));
    ConsentRecord renewed =
        consents.record(
            account.getUserId(),
            create(ConsentKind.AI_FEEDBACK, V2_EFFECTIVE_AT.minusSeconds(60), V2));
    assertEquals(V2_EFFECTIVE_AT, renewed.agreedAt());
    EffectiveConsent ai =
        single(
            policy.effective(account.getUserId()).stream()
                .filter(it -> it.kind() == ConsentKind.AI_FEEDBACK)
                .toList());
    assertEquals(EffectiveStatus.GRANTED, ai.status());
    assertEquals(renewed.id(), ai.consentId());
  }

  @Test
  @DisplayName("RECONSENTED 새 버전 발효 뒤에는 재동의 전까지 막고 재동의 뒤 시작한 run만 새 id로 허용한다")
  void reconsentedVersionAllowsOnlyNewRuns() {
    TestAccount account = createAccount();
    UUID v1 = insertConsent(account, ConsentKind.AI_FEEDBACK, AGREED_AT);
    ConsentSamples.insertDocument(jdbc, ConsentKind.AI_FEEDBACK, V2, V2_EFFECTIVE_AT);
    UUID before = UUID.randomUUID();
    UUID between = UUID.randomUUID();
    sync(
        account,
        item(before, "start", start(TUESDAY, v1, null)),
        // 새 문구 발효 뒤, 재동의 전에 이전 동의 id로 시작했다.
        item(between, "start", start(V2_EFFECTIVE_AT.plusSeconds(3_600), v1, null)));

    assertDenied(account, before, ConsentKind.AI_FEEDBACK, ConsentDenial.RECONSENT_REQUIRED);

    UUID renewed =
        ConsentSamples.insertConsent(
            jdbc, account.getUserId(), ConsentKind.AI_FEEDBACK, WEDNESDAY_NOON, V2, null);
    UUID after = UUID.randomUUID();
    sync(account, item(after, "start", start(THURSDAY, renewed, null)));

    ConsentDecision allowed = policy.decide(account.getUserId(), after, ConsentKind.AI_FEEDBACK);
    assertTrue(allowed.allowed());
    assertEquals(renewed, allowed.consentId());
    assertDenied(account, between, ConsentKind.AI_FEEDBACK, ConsentDenial.OUTDATED_AT_START);
    // 시작 때 유효했고 철회하지 않은 동의라 효력이 다시 GRANTED가 되면 허용한다(010 research R2 1~4).
    assertTrue(policy.decide(account.getUserId(), before, ConsentKind.AI_FEEDBACK).allowed());
    assertEquals(v1.toString(), storedConsentId(before, "aiConsentId"), "과거 run에 새 동의를 소급하지 않는다");
  }

  @Test
  @DisplayName("서버가 모르는 동의 id는 run을 저장하고 전송만 막는다")
  void unknownConsentIdIsStoredButDenied() {
    TestAccount account = createAccount();
    TestAccount other = createAccount();
    UUID othersConsent = insertConsent(other, ConsentKind.AI_FEEDBACK, AGREED_AT);
    UUID localOnly = UUID.randomUUID();
    List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());

    List<BatchItemResult> results =
        sync(
            account,
            item(ids.get(0), "start", start(TUESDAY, localOnly, null)),
            item(ids.get(1), "start", start(TUESDAY, othersConsent, null)));

    assertEquals(
        List.of(BatchItemStatus.APPLIED, BatchItemStatus.APPLIED),
        results.stream().map(BatchItemResult::getStatus).toList());
    ids.forEach(it -> assertDenied(account, it, ConsentKind.AI_FEEDBACK, ConsentDenial.UNKNOWN));
  }

  @Test
  @DisplayName("다른 종류 동의를 가리키는 시작 snapshot은 422로 거절한다")
  void kindMismatchIsRejected() {
    TestAccount account = createAccount();
    UUID training = insertConsent(account, ConsentKind.TRAINING, AGREED_AT);
    UUID runId = UUID.randomUUID();

    BatchItemResult result =
        single(sync(account, item(runId, "start", start(TUESDAY, training, training))));

    assertEquals(BatchItemStatus.REJECTED, result.getStatus());
    assertEquals(
        "CONSENT_REFERENCE_INVALID",
        result.getError() == null ? null : result.getError().getError().getCode());
    assertEquals(
        "aiConsentId",
        result.getError() == null ? null : result.getError().getError().getDetails().get("field"));
    assertEquals(
        0, jdbc.queryForObject("SELECT count(*) FROM runs WHERE id = ?", Integer.class, runId));
  }

  @Test
  @DisplayName("다른 계정의 run은 판단하지 않는다")
  void othersRunIsNotJudged() {
    TestAccount account = createAccount();
    TestAccount other = createAccount();
    UUID ai = insertConsent(other, ConsentKind.AI_FEEDBACK, AGREED_AT);
    UUID runId = UUID.randomUUID();
    sync(other, item(runId, "start", start(TUESDAY, ai, null)));

    assertTrue(policy.decide(other.getUserId(), runId, ConsentKind.AI_FEEDBACK).allowed());
    assertDenied(account, runId, ConsentKind.AI_FEEDBACK, ConsentDenial.RUN_NOT_FOUND);
  }

  private UUID insertConsent(TestAccount account, ConsentKind kind, Instant agreedAt) {
    return ConsentSamples.insertConsent(
        jdbc, account.getUserId(), kind, agreedAt, ConsentSamples.SEED_VERSION, null);
  }

  private static ConsentCreate create(
      ConsentKind kind, @Nullable Instant agreedObservedAt, String textVersion) {
    return new ConsentCreate(UUID.randomUUID(), kind, textVersion, agreedObservedAt);
  }

  // RunSamples.start 기본값에 동의 참조만 바꾼 시작 payload.
  private ObjectNode start(
      Instant startedAt, @Nullable UUID aiConsentId, @Nullable UUID trainingConsentId) {
    RunStart start =
        SAMPLES.start(
            RunKind.MAINTENANCE,
            startedAt,
            new CheckIn(true, null, 2, startedAt, List.of("KNEE")),
            65.0);
    ObjectNode node = SAMPLES.node(objectMapper, start);
    node.put("aiConsentId", aiConsentId == null ? null : aiConsentId.toString());
    node.put("trainingConsentId", trainingConsentId == null ? null : trainingConsentId.toString());
    return node;
  }

  // RunSamples.tracking 기본값.
  private static Object tracking() {
    return SAMPLES.tracking(
        SAMPLES.getEndedAt(), 5000.0, true, List.of(), List.of(), null, List.of());
  }

  private ObjectNode item(UUID runId, String section, Object payload) {
    return SAMPLES.item(objectMapper, runId, section, payload, 0L, UUID.randomUUID());
  }

  private List<BatchItemResult> sync(TestAccount account, ObjectNode... items) {
    RunBatch body;
    try {
      body = objectMapper.treeToValue(SAMPLES.batch(objectMapper, items, "1.1.0"), RunBatch.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
    return runSync.sync(account.getUserId(), body, "test").getResults();
  }

  private void assertDenied(
      TestAccount account, UUID runId, ConsentKind kind, ConsentDenial denial) {
    ConsentDecision decision = policy.decide(account.getUserId(), runId, kind);
    assertFalse(decision.allowed(), kind + " 전송이 허용됐다");
    assertEquals(denial, decision.denial());
  }

  @Nullable
  private String storedConsentId(UUID runId, String field) {
    return jdbc.queryForObject(
        "SELECT start_snapshot ->> ? FROM runs WHERE id = ?", String.class, field, runId);
  }

  private Map<String, Object> runRow(UUID runId) {
    return jdbc.queryForMap(
        "SELECT revision, start_snapshot::text, report::text, updated_at FROM runs WHERE id = ?",
        runId);
  }

  // Kotlin single처럼 원소가 정확히 하나가 아니면 실패한다.
  private static <T> T single(List<T> items) {
    if (items.size() != 1) {
      throw new IllegalArgumentException("원소가 " + items.size() + "개다");
    }
    return items.get(0);
  }

  @TestConfiguration
  static class Config {
    @Bean
    @Primary
    MutableClock mutableClock() {
      return new MutableClock(NOW);
    }
  }
}
