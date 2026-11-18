package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.learnrun.consent.ConsentKind;
import com.learnrun.consent.ConsentSamples;
import com.learnrun.consent.ConsentService;
import com.learnrun.consent.ConsentWithdraw;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.lang.Nullable;

/**
 * T046: 동의 상태별 요청(quickstart 18~21, spec US3). 철회 뒤 시작한 run과 문구가 바뀐 뒤 재동의 전 run은 외부 호출 없이
 * NO_CONSENT다. 철회 전 run의 문장은 남는다. 재동의 뒤 시작한 run만 다시 만들고 그 사이 run에는 소급하지 않는다. 요청을 만든 뒤 철회하면 호출 직전
 * 재확인에서 막는다.
 */
class FeedbackConsentIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final String SEED_VERSION = "1.1.0";
  private static final Instant AGREED_AT = Instant.parse("2026-10-20T00:00:00Z");
  private static final Instant FIRST_RUN = Instant.parse("2026-10-21T22:00:00Z");
  private static final Instant CHANGED_AT = Instant.parse("2026-10-21T23:00:00Z");
  private static final Instant SECOND_RUN = Instant.parse("2026-10-22T00:00:00Z");
  private static final Instant RECONSENTED_AT = Instant.parse("2026-10-22T01:00:00Z");
  private static final Instant THIRD_RUN = Instant.parse("2026-10-22T02:00:00Z");

  @Autowired RunSyncService runSync;
  @Autowired FeedbackProvider provider;
  @Autowired FeedbackWorker worker;
  @Autowired ConsentService consents;
  @Autowired Clock clock;
  @Autowired ApplicationContext context;

  private FakeFeedbackProvider fake;
  private FeedbackRunFixture fixture;

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
  }

  @AfterEach
  void removeAddedDocuments() {
    // 동의 행이 문구를 FK로 참조하므로 계정을 먼저 지운다. seed 문구는 남긴다.
    jdbc.execute("DELETE FROM users");
    jdbc.update(ConsentSamples.MIGRATION_SEEDS_ONLY);
  }

  @Test
  void 철회_뒤_시작한_run은_호출_없이_NO_CONSENT이고_철회_전_문장은_남는다() {
    TestAccount account = createAccount();
    UUID consent = consent(account, SEED_VERSION, AGREED_AT);
    UUID before = fixture.syncRun(account, consent, FIRST_RUN);
    drain();
    assertEquals("GENERATED", resultStatus(before));

    withdraw(account, consent, CHANGED_AT);
    UUID withConsentRef = fixture.syncRun(account, consent, SECOND_RUN);
    UUID withoutRef = fixture.syncRun(account, null, SECOND_RUN.plusSeconds(600));
    drain();

    assertEquals("NO_CONSENT", resultStatus(withConsentRef));
    assertEquals("CONSENT_WITHDRAWN_BEFORE_START", failureReason(withConsentRef));
    assertEquals("NO_CONSENT", resultStatus(withoutRef));
    assertEquals(1, fake.received().size());
    assertEquals("GENERATED", resultStatus(before));
    assertEquals(1, sentences(before));
  }

  @Test
  void 문구가_바뀐_뒤_재동의_전에_시작한_run은_NO_CONSENT다() {
    TestAccount account = createAccount();
    UUID consent = consent(account, SEED_VERSION, AGREED_AT);
    newDocument("1.2.0", CHANGED_AT);

    UUID runId = fixture.syncRun(account, consent, SECOND_RUN);
    drain();

    assertEquals("NO_CONSENT", resultStatus(runId));
    assertEquals(0, fake.received().size());
  }

  @Test
  void 동의_문구_1_0_0에만_동의한_계정은_1_1_0_재동의_전까지_막고_재동의_뒤_시작한_run만_만든다() {
    // S15P31E104-279: 1.1.0(V36)이 010 입력 항목을 모두 적은 문구로 효력을 가지므로 1.0.0 동의로는 보내지 않는다(010 FR-008).
    TestAccount account = createAccount();
    UUID old = consent(account, "1.0.0", AGREED_AT);
    UUID beforeReconsent = fixture.syncRun(account, old, SECOND_RUN);

    UUID renewed = consent(account, SEED_VERSION, RECONSENTED_AT);
    UUID afterReconsent = fixture.syncRun(account, renewed, THIRD_RUN);
    drain();

    assertEquals("NO_CONSENT", resultStatus(beforeReconsent));
    assertEquals("GENERATED", resultStatus(afterReconsent));
    assertEquals(1, fake.received().size());
  }

  @Test
  void 재동의_뒤_시작한_run만_만들고_그_사이_run에는_소급하지_않는다() {
    TestAccount account = createAccount();
    UUID consent = consent(account, SEED_VERSION, AGREED_AT);
    withdraw(account, consent, CHANGED_AT);
    UUID duringWithdrawal = fixture.syncRun(account, null, SECOND_RUN);

    UUID reconsent = consent(account, SEED_VERSION, RECONSENTED_AT);
    UUID afterReconsent = fixture.syncRun(account, reconsent, THIRD_RUN);
    drain();

    assertEquals("NO_CONSENT", resultStatus(duringWithdrawal));
    assertEquals("GENERATED", resultStatus(afterReconsent));
    assertEquals(1, fake.received().size());
    assertEquals(1, requestRows(duringWithdrawal));
  }

  @Test
  void 요청을_만든_뒤_철회하면_호출_직전_재확인에서_막는다() {
    TestAccount account = createAccount();
    UUID consent = consent(account, SEED_VERSION, AGREED_AT);
    UUID runId = fixture.syncRun(account, consent, FIRST_RUN);
    assertEquals("PENDING", resultStatus(runId));

    withdraw(account, consent, CHANGED_AT);
    drain();

    assertEquals("NO_CONSENT", resultStatus(runId));
    assertEquals("CONSENT_WITHDRAWN", failureReason(runId));
    assertEquals(0, fake.received().size());
  }

  @Test
  void 호출_중에_철회되면_응답이_와도_본문을_저장하지_않고_NO_CONSENT다() {
    TestAccount account = createAccount();
    UUID consent = consent(account, SEED_VERSION, AGREED_AT);
    UUID runId = fixture.syncRun(account, consent, FIRST_RUN);
    fake.enqueue(FakeScript.ok(List.of("오늘도 끝까지 잘 달렸어요."), "MAINTENANCE"));
    // provider가 응답하기 전에 사용자가 철회한다.
    FeedbackProvider withdrawing =
        new FeedbackProvider() {
          @Override
          public String name() {
            return fake.name();
          }

          @Override
          public ProviderOutcome generate(ProviderRequest request) {
            withdraw(account, consent, CHANGED_AT);
            return fake.generate(request);
          }
        };
    FeedbackWorker calling = TestWorkers.create(context, withdrawing, clock);
    try {
      for (int i = 0; i < 5 && calling.runOnce(); i++) {
        // 하나씩 처리한다.
      }
    } finally {
      calling.shutdown();
    }

    assertEquals("NO_CONSENT", resultStatus(runId));
    assertEquals("CONSENT_WITHDRAWN", failureReason(runId));
    assertEquals(1, fake.received().size());
    assertEquals(
        0,
        jdbc.queryForObject(
            """
            SELECT count(*) FROM feedback_requests
            WHERE run_id = ? AND (raw_response IS NOT NULL OR validation IS NOT NULL)""",
            Integer.class,
            runId));
    assertEquals(0, sentences(runId));
  }

  private UUID consent(TestAccount account, String version, Instant agreedAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO consent_records
            (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
        VALUES (?, ?, ?, ?, ?, NULL, NULL, ?)""",
        id,
        account.userId(),
        ConsentKind.AI_FEEDBACK.name(),
        version,
        agreedAt.atOffset(ZoneOffset.UTC),
        agreedAt.atOffset(ZoneOffset.UTC));
    return id;
  }

  private void withdraw(TestAccount account, UUID consent, Instant observedAt) {
    consents.withdraw(
        account.userId(), consent, new ConsentWithdraw(UUID.randomUUID(), observedAt));
  }

  private void newDocument(String version, Instant effectiveAt) {
    jdbc.update(
        "INSERT INTO consent_documents (kind, text_version, effective_at, required_for_signup, body)"
            + " VALUES ('AI_FEEDBACK', ?, ?, true, '테스트 문구')",
        version,
        effectiveAt.atOffset(ZoneOffset.UTC));
  }

  private void drain() {
    for (int i = 0; i < 20 && worker.runOnce(); i++) {
      // 하나씩 처리한다.
    }
  }

  private String resultStatus(UUID runId) {
    return jdbc.queryForObject(
        "SELECT status FROM feedback_results WHERE run_id = ?", String.class, runId);
  }

  private int sentences(UUID runId) {
    return jdbc.queryForObject(
        "SELECT jsonb_array_length(sentences) FROM feedback_results WHERE run_id = ?",
        Integer.class,
        runId);
  }

  @Nullable
  private String failureReason(UUID runId) {
    return jdbc.queryForObject(
        "SELECT failure_reason FROM feedback_requests WHERE run_id = ?", String.class, runId);
  }

  private int requestRows(UUID runId) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM feedback_requests WHERE run_id = ?", Integer.class, runId);
  }
}
