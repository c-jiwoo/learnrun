package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.adapter.fake.FakeScript;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * T038: worker가 provider 호출 중에 죽어 lease가 지난 REQUESTING 행은 진행 중 시도를 실패 1회로 세고 재시도 규칙을 적용한다(research
 * R8). 두 번째 시도였으면 더 부르지 않고 FAILED로 닫는다. lease가 남은 행은 건드리지 않고, lease가 지난 행은 같은 계정의 다른 요청을 막지 않는다.
 */
class FeedbackWorkerLeaseIntegrationTest extends EmbeddedPostgresIntegrationTest {
  @Autowired RunSyncService runSync;
  @Autowired FeedbackProvider provider;
  @Autowired FeedbackWorker worker;

  private FakeFeedbackProvider fake;
  private FeedbackRunFixture fixture;

  @BeforeEach
  void setUp() {
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    fake = (FakeFeedbackProvider) provider;
    fake.reset();
  }

  @Test
  void 첫_시도_중에_lease가_지나면_두_번째_시도로_다시_부른다() {
    UUID runId = runWithConsent();
    requesting(runId, 1, Instant.now().minusSeconds(1));
    fake.enqueue(FakeScript.ok(List.of("오늘도 끝까지 잘 달렸어요."), "MAINTENANCE"));

    assertTrue(worker.runOnce());

    assertEquals("GENERATED", status(runId));
    assertEquals(2, attempts(runId));
    assertEquals(1, fake.received().size());
  }

  @Test
  void 두_번째_시도_중에_lease가_지나면_더_부르지_않고_FAILED로_닫는다() {
    UUID runId = runWithConsent();
    requesting(runId, 2, Instant.now().minusSeconds(1));

    assertTrue(worker.runOnce());

    assertEquals("FAILED", status(runId));
    assertEquals("LEASE_EXPIRED", failureReason(runId));
    assertEquals("FAILED", resultStatus(runId));
    assertEquals(0, fake.received().size());
  }

  @Test
  void lease가_남은_행은_건드리지_않고_같은_계정의_다음_요청도_기다린다() {
    TestAccount account = createAccount();
    UUID consent = fixture.consent(account);
    UUID first = fixture.syncRun(account, consent, FeedbackRunFixture.STARTED_AT);
    UUID second =
        fixture.syncRun(account, consent, FeedbackRunFixture.STARTED_AT.plusSeconds(3600));
    requesting(first, 1, Instant.now().plusSeconds(60));

    drain();

    assertEquals("REQUESTING", status(first));
    assertEquals("PENDING", status(second));
    assertEquals(0, fake.received().size());

    // lease가 지나면 앞 요청을 다시 부르고, 그 뒤에 같은 계정의 다음 요청을 처리한다.
    requesting(first, 1, Instant.now().minusSeconds(1));
    drain();

    assertEquals("GENERATED", status(first));
    assertEquals("GENERATED", status(second));
    assertEquals(2, fake.received().size());
  }

  private UUID runWithConsent() {
    TestAccount account = createAccount();
    return fixture.syncRun(account, fixture.consent(account), FeedbackRunFixture.STARTED_AT);
  }

  // worker가 attempt번째 호출을 보낸 뒤 멈춘 상태를 만든다.
  private void requesting(UUID runId, int attempt, Instant leaseUntil) {
    jdbc.update(
        """
        UPDATE feedback_requests
        SET status = 'REQUESTING', attempts = ?, lease_until = ?,
            first_sent_at = COALESCE(first_sent_at, ?), last_sent_at = ?
        WHERE run_id = ?""",
        attempt,
        leaseUntil.atOffset(ZoneOffset.UTC),
        Instant.now().minusSeconds(70).atOffset(ZoneOffset.UTC),
        Instant.now().minusSeconds(70).atOffset(ZoneOffset.UTC),
        runId);
  }

  private void drain() {
    for (int i = 0; i < 10 && worker.runOnce(); i++) {
      // 하나씩 처리한다.
    }
  }

  private String status(UUID runId) {
    return jdbc.queryForObject(
        "SELECT status FROM feedback_requests WHERE run_id = ?", String.class, runId);
  }

  private String resultStatus(UUID runId) {
    return jdbc.queryForObject(
        "SELECT status FROM feedback_results WHERE run_id = ?", String.class, runId);
  }

  private String failureReason(UUID runId) {
    return jdbc.queryForObject(
        "SELECT failure_reason FROM feedback_requests WHERE run_id = ?", String.class, runId);
  }

  private int attempts(UUID runId) {
    return jdbc.queryForObject(
        "SELECT attempts FROM feedback_requests WHERE run_id = ?", Integer.class, runId);
  }
}
