package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.consent.ConsentKind;
import com.learnrun.consent.ConsentSamples;
import com.learnrun.run.RunSamples;
import com.learnrun.support.AuthTestConfig;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.MutableClock;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import lombok.SneakyThrows;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.lang.Nullable;

/**
 * T012: {@link ConsentGate}는 run 시작 snapshot의 AI 피드백 동의 참조와 서버 동의 이력만 보고 판정한다(research R2). 막으면 외부
 * 호출 없이 {@code CONSENT_*} 사유를 돌려준다.
 */
@Import(AuthTestConfig.class)
class ConsentGateTest extends EmbeddedPostgresIntegrationTest {
  private static final Instant AGREED_AT = Instant.parse("2026-10-20T00:00:00Z");
  private static final Instant STARTED_AT = Instant.parse("2026-10-26T22:00:00Z");
  private static final Instant NOW = Instant.parse("2026-11-02T00:00:00Z");
  private static final String SEED_VERSION = "1.1.0";

  @Autowired ConsentGate gate;
  @Autowired MutableClock clock;

  @BeforeEach
  void fixClock() {
    clock.setNow(NOW);
  }

  @AfterEach
  void removeAddedDocuments() {
    // 동의 행이 문구를 FK로 참조하므로 계정을 먼저 지운다. seed 문구는 남긴다.
    jdbc.execute("DELETE FROM users");
    jdbc.update(ConsentSamples.MIGRATION_SEEDS_ONLY);
  }

  @Test
  void 시작_전에_동의했고_지금도_유효하면_허용하고_문구_버전을_남긴다() {
    TestAccount account = createAccount();
    UUID consent = insertConsent(account.userId(), AGREED_AT, null);
    UUID run = insertRun(account.userId(), consent);

    ConsentGate.Verdict verdict = gate.check(account.userId(), run);

    assertTrue(verdict.allowed());
    assertEquals(consent, verdict.consentId());
    assertEquals(SEED_VERSION, verdict.consentTextVersion());
    assertNull(verdict.failureReason());
  }

  @Test
  void 시작_snapshot에_동의_참조가_없으면_막는다() {
    TestAccount account = createAccount();
    insertConsent(account.userId(), AGREED_AT, null);
    UUID run = insertRun(account.userId(), null);

    assertDenied(gate.check(account.userId(), run), "CONSENT_NONE_AT_START");
  }

  @Test
  void 다른_계정의_동의_행을_가리키면_막는다() {
    TestAccount account = createAccount();
    TestAccount other = createAccount();
    UUID othersConsent = insertConsent(other.userId(), AGREED_AT, null);
    UUID run = insertRun(account.userId(), othersConsent);

    assertDenied(gate.check(account.userId(), run), "CONSENT_UNKNOWN");
  }

  @Test
  void 달리기를_시작한_뒤에_동의한_행이면_막는다() {
    TestAccount account = createAccount();
    UUID consent = insertConsent(account.userId(), STARTED_AT.plusSeconds(60), null);
    UUID run = insertRun(account.userId(), consent);

    assertDenied(gate.check(account.userId(), run), "CONSENT_AGREED_AFTER_START");
  }

  @Test
  void 시작_전에_철회했으면_막는다() {
    TestAccount account = createAccount();
    UUID consent = insertConsent(account.userId(), AGREED_AT, STARTED_AT.minusSeconds(60));
    UUID run = insertRun(account.userId(), consent);

    assertDenied(gate.check(account.userId(), run), "CONSENT_WITHDRAWN_BEFORE_START");
  }

  @Test
  void 시작_뒤_판정_전에_철회했으면_막는다() {
    TestAccount account = createAccount();
    UUID consent = insertConsent(account.userId(), AGREED_AT, STARTED_AT.plusSeconds(600));
    UUID run = insertRun(account.userId(), consent);

    assertDenied(gate.check(account.userId(), run), "CONSENT_WITHDRAWN");
  }

  @Test
  void 시작_뒤_문구가_바뀌어_재동의_전이면_막는다() {
    TestAccount account = createAccount();
    UUID consent = insertConsent(account.userId(), AGREED_AT, null);
    UUID run = insertRun(account.userId(), consent);
    jdbc.update(
        "INSERT INTO consent_documents (kind, text_version, effective_at, required_for_signup, body)"
            + " VALUES ('AI_FEEDBACK', '1.2.0', ?, true, '테스트 문구 1.2.0')",
        STARTED_AT.plusSeconds(3_600).atOffset(ZoneOffset.UTC));

    assertDenied(gate.check(account.userId(), run), "CONSENT_RECONSENT_REQUIRED");
  }

  @Test
  void 다른_계정의_run은_없는_run처럼_막는다() {
    TestAccount account = createAccount();
    TestAccount other = createAccount();
    UUID consent = insertConsent(other.userId(), AGREED_AT, null);
    UUID othersRun = insertRun(other.userId(), consent);

    assertDenied(gate.check(account.userId(), othersRun), "CONSENT_RUN_NOT_FOUND");
  }

  private static void assertDenied(ConsentGate.Verdict verdict, String reason) {
    assertFalse(verdict.allowed());
    assertEquals(reason, verdict.failureReason());
  }

  private UUID insertConsent(UUID userId, Instant agreedAt, @Nullable Instant withdrawnAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO consent_records
            (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?)""",
        id,
        userId,
        ConsentKind.AI_FEEDBACK.name(),
        SEED_VERSION,
        agreedAt.atOffset(ZoneOffset.UTC),
        withdrawnAt == null ? null : withdrawnAt.atOffset(ZoneOffset.UTC),
        withdrawnAt == null ? null : withdrawnAt.atOffset(ZoneOffset.UTC),
        agreedAt.atOffset(ZoneOffset.UTC));
    return id;
  }

  @SneakyThrows
  private UUID insertRun(UUID userId, @Nullable UUID aiConsentId) {
    UUID run = UUID.randomUUID();
    String start = objectMapper.writeValueAsString(RunSamples.start(STARTED_AT, aiConsentId, null));
    jdbc.update(
        """
        INSERT INTO runs (id, user_id, contract_version, kind, mode, started_at, zone_id,
            local_date, belonging_week, start_snapshot, updated_at)
        VALUES (?, ?, '1.1.0', 'MAINTENANCE', 'PHONE', ?, 'Asia/Seoul', DATE '2026-10-27',
            DATE '2026-10-26', CAST(? AS jsonb), ?)""",
        run,
        userId,
        STARTED_AT.atOffset(ZoneOffset.UTC),
        start,
        NOW.atOffset(ZoneOffset.UTC));
    return run;
  }
}
