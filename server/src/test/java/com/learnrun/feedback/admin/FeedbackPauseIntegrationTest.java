package com.learnrun.feedback.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.feedback.adapter.fake.FakeFeedbackProvider;
import com.learnrun.feedback.application.FeedbackRequestService;
import com.learnrun.feedback.application.FeedbackRunFixture;
import com.learnrun.feedback.application.FeedbackSettingsService;
import com.learnrun.feedback.application.FeedbackWorker;
import com.learnrun.feedback.application.InputItemsVersionGuard;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.run.RunSyncService;
import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** T053: trigger·worker의 중지 상태와 재개 후 소급 생성 금지, 실제 동의 문서 버전 비교를 검증한다. */
class FeedbackPauseIntegrationTest extends EmbeddedPostgresIntegrationTest {
  @Autowired RunSyncService runSync;
  @Autowired FeedbackSettingsService settings;
  @Autowired FeedbackWorker worker;
  @Autowired FeedbackProvider provider;
  @Autowired FeedbackRequestService requests;
  @Autowired InputItemsVersionGuard versionGuard;
  private FeedbackRunFixture fixture;

  @BeforeEach
  void prepare() {
    reset();
    fixture = new FeedbackRunFixture(runSync, objectMapper, jdbc);
    ((FakeFeedbackProvider) provider).reset();
  }

  @AfterEach
  void reset() {
    jdbc.update("DELETE FROM consent_documents WHERE text_version = 'guard-test'");
    jdbc.update("UPDATE feedback_settings SET generation_enabled = true, reason = NULL");
  }

  @Test
  void trigger와_worker가_중지_상태를_보존하고_재개해도_다시_생성하지_않는다() {
    var account = createAccount();
    UUID consent = fixture.consent(account);
    UUID waiting = fixture.syncRun(account, consent, FeedbackRunFixture.STARTED_AT);
    settings.disable("점검", "test");
    UUID paused =
        fixture.syncRun(account, consent, FeedbackRunFixture.STARTED_AT.plusSeconds(3600));
    assertEquals("PAUSED", status(paused));
    assertTrue(worker.runOnce());
    assertEquals("PAUSED", status(waiting));
    assertEquals(0, ((FakeFeedbackProvider) provider).received().size());
    settings.enable(null, "test");
    requests.ensure(account.userId(), paused);
    assertFalse(worker.runOnce());
    assertEquals("PAUSED", status(paused));
    assertEquals("PAUSED", status(waiting));
    assertEquals(0, ((FakeFeedbackProvider) provider).received().size());
  }

  @Test
  void 현재_동의_문서가_항목_버전과_다르면_기동_가드가_설정과_이력을_중지로_남긴다() {
    jdbc.update(
        """
        INSERT INTO consent_documents(kind, text_version, effective_at, required_for_signup, body)
        VALUES ('AI_FEEDBACK', 'guard-test', now() - interval '1 second', true, '테스트 문구')
        """);
    versionGuard.onApplicationReady();
    assertFalse(settings.generationEnabled());
    assertEquals(
        InputItemsVersionGuard.REASON,
        jdbc.queryForObject("SELECT reason FROM feedback_settings", String.class));
    assertTrue(
        jdbc.queryForObject(
                "SELECT count(*) FROM feedback_settings_history WHERE reason = ?",
                Integer.class,
                InputItemsVersionGuard.REASON)
            > 0);
  }

  private String status(UUID runId) {
    return jdbc.queryForObject(
        "SELECT status FROM feedback_requests WHERE run_id = ?", String.class, runId);
  }
}
