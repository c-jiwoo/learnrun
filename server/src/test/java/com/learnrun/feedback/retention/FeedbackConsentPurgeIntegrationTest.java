package com.learnrun.feedback.retention;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.learnrun.consent.ConsentService;
import com.learnrun.consent.ConsentWithdraw;
import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.application.FeedbackWorker;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * T071: AI_FEEDBACK 동의를 철회하면 그 동의 행에 묶인 요청의 입력 요약·응답 원문·검사 상세·표본 링크와 표본 항목의 입력 요약을 지운다(spec US3-5,
 * FR-023, SC-008, research R12). 사용자에게 보인 문장과 상태는 남기고, 다른 계정·재동의 뒤 새 동의 행의 요청은 건드리지 않는다. 이미
 * RETENTION으로 정리한 행의 사유는 바꾸지 않는다. 이벤트를 놓쳐도 매시 job이 같은 결과를 낸다. 호출 중 철회된 요청이 본문을 저장하지 않는 경우는
 * FeedbackConsentIntegrationTest가 본다.
 */
class FeedbackConsentPurgeIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final Instant WITHDRAWN_AT = Instant.parse("2026-10-21T23:00:00Z");
  private static final Instant RECONSENTED_AT = Instant.parse("2026-10-22T01:00:00Z");

  @Autowired RunSyncService runSync;
  @Autowired FeedbackProvider provider;
  @Autowired FeedbackWorker worker;
  @Autowired ConsentService consents;
  @Autowired FeedbackRetentionJob job;
  @Autowired FeedbackPurgeService purge;

  private FeedbackRunFixture fixture;

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    ((FakeFeedbackProvider) provider).reset();
  }

  @Test
  void 철회하면_그_동의_행의_요청만_정리하고_문장과_다른_계정은_남긴다() {
    TestAccount account = createAccount();
    UUID consent = fixture.consent(account);
    UUID runId = fixture.syncRun(account, consent, FeedbackRunFixture.STARTED_AT);
    TestAccount other = createAccount();
    UUID otherRun = fixture.syncRun(other, fixture.consent(other), FeedbackRunFixture.STARTED_AT);
    drain();
    UUID item = reviewItem(runId);
    UUID otherItem = reviewItem(otherRun);

    withdraw(account, consent);

    assertPurged(runId, "CONSENT_WITHDRAWN");
    assertEquals(0, links(item));
    assertNull(itemSummary(item));
    assertEquals("GENERATED", resultStatus(runId));
    assertEquals(1, sentences(runId));

    assertKept(otherRun);
    assertEquals(1, links(otherItem));
    assertNotNull(itemSummary(otherItem));
  }

  @Test
  void 재동의해도_되살리지_않고_새_동의_행으로_만든_요청은_지우지_않는다() {
    TestAccount account = createAccount();
    UUID consent = fixture.consent(account);
    UUID before = fixture.syncRun(account, consent, FeedbackRunFixture.STARTED_AT);
    drain();
    withdraw(account, consent);

    UUID reconsent = consentAt(account, RECONSENTED_AT);
    UUID after = fixture.syncRun(account, reconsent, RECONSENTED_AT.plusSeconds(3600));
    drain();
    job.run();

    assertPurged(before, "CONSENT_WITHDRAWN");
    assertKept(after);
  }

  @Test
  void 이미_보관_기간으로_정리한_행의_사유는_바꾸지_않는다() {
    TestAccount account = createAccount();
    UUID consent = fixture.consent(account);
    UUID runId = fixture.syncRun(account, consent, FeedbackRunFixture.STARTED_AT);
    drain();
    jdbc.update(
        """
        UPDATE feedback_requests
        SET input_summary = NULL, raw_response = NULL, validation = NULL,
            purged_at = now(), purge_reason = 'RETENTION'
        WHERE run_id = ?""",
        runId);

    withdraw(account, consent);

    assertEquals("RETENTION", request(runId).get("purge_reason"));
  }

  @Test
  void 이벤트를_놓쳐도_매시_job이_같은_결과를_내고_밀린_수를_센다() {
    TestAccount account = createAccount();
    UUID consent = fixture.consent(account);
    UUID runId = fixture.syncRun(account, consent, FeedbackRunFixture.STARTED_AT);
    drain();
    // 001 철회 이벤트 없이 동의 행만 철회 상태가 됐다.
    jdbc.update(
        "UPDATE consent_records SET withdrawn_at = ?, withdrawal_observed_at = ? WHERE id = ?",
        WITHDRAWN_AT.atOffset(ZoneOffset.UTC),
        WITHDRAWN_AT.atOffset(ZoneOffset.UTC),
        consent);

    FeedbackPurgeService.Backlog backlog = purge.withdrawnBacklog();
    assertEquals(1, backlog.requests());
    assertEquals(WITHDRAWN_AT, backlog.oldestWithdrawnAt());

    job.run();

    assertPurged(runId, "CONSENT_WITHDRAWN");
    assertEquals(0, purge.withdrawnBacklog().requests());
    assertNull(purge.withdrawnBacklog().oldestWithdrawnAt());
  }

  private void withdraw(TestAccount account, UUID consent) {
    consents.withdraw(
        account.userId(), consent, new ConsentWithdraw(UUID.randomUUID(), WITHDRAWN_AT));
  }

  private UUID consentAt(TestAccount account, Instant agreedAt) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO consent_records
            (id, user_id, kind, text_version, agreed_at, withdrawn_at, withdrawal_observed_at, server_received_at)
        VALUES (?, ?, 'AI_FEEDBACK', '1.0.0', ?, NULL, NULL, ?)""",
        id,
        account.userId(),
        agreedAt.atOffset(ZoneOffset.UTC),
        agreedAt.atOffset(ZoneOffset.UTC));
    return id;
  }

  // 운영 점검 표본에 이 run의 요청을 하나 담는다(US4가 만들 표본과 같은 모양).
  private UUID reviewItem(UUID runId) {
    UUID sample = UUID.randomUUID();
    UUID item = UUID.randomUUID();
    jdbc.update(
        """
        INSERT INTO feedback_review_samples (id, drawn_at, reviewer_subject_hash, period_from, period_to, size)
        VALUES (?, now(), 'reviewer', now() - interval '1 day', now(), 1)""",
        sample);
    jdbc.update(
        """
        INSERT INTO feedback_review_items (id, sample_id, sentences, input_summary, prompt_version, validator_version)
        SELECT ?, ?, '["오늘도 끝까지 잘 달렸어요."]', r.input_summary, r.prompt_version, r.validator_version
        FROM feedback_requests r WHERE r.run_id = ?""",
        item,
        sample,
        runId);
    jdbc.update(
        """
        INSERT INTO feedback_review_links (review_item_id, request_id)
        SELECT ?, id FROM feedback_requests WHERE run_id = ?""",
        item,
        runId);
    return item;
  }

  private void assertPurged(UUID runId, String reason) {
    Map<String, Object> row = request(runId);
    assertNull(row.get("input_summary"));
    assertNull(row.get("raw_response"));
    assertNull(row.get("validation"));
    assertNotNull(row.get("purged_at"));
    assertEquals(reason, row.get("purge_reason"));
    assertEquals("GENERATED", row.get("status"));
  }

  private void assertKept(UUID runId) {
    Map<String, Object> row = request(runId);
    assertNotNull(row.get("input_summary"));
    assertNotNull(row.get("raw_response"));
    assertNull(row.get("purged_at"));
  }

  private Map<String, Object> request(UUID runId) {
    return jdbc.queryForMap("SELECT * FROM feedback_requests WHERE run_id = ?", runId);
  }

  private int links(UUID item) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM feedback_review_links WHERE review_item_id = ?", Integer.class, item);
  }

  private Object itemSummary(UUID item) {
    return jdbc.queryForObject(
        "SELECT input_summary::text FROM feedback_review_items WHERE id = ?", String.class, item);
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

  private void drain() {
    for (int i = 0; i < 20 && worker.runOnce(); i++) {
      // 하나씩 처리한다.
    }
  }
}
