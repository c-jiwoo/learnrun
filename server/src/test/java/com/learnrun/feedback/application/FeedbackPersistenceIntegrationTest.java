package com.learnrun.feedback.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.learnrun.support.EmbeddedPostgresIntegrationTest;
import com.learnrun.support.TestAccount;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** V24 표와 JPA 매핑이 맞는지(ddl validate로 앱이 뜨는지 포함) embedded PostgreSQL에서 확인한다. */
class FeedbackPersistenceIntegrationTest extends EmbeddedPostgresIntegrationTest {
  private static final FeedbackRequestEntity.Versions VERSIONS =
      new FeedbackRequestEntity.Versions(
          "feedback-v1", "input-items-v1", "validator-v1", "coach-rules-1.0.0");

  @Autowired FeedbackRequestRepository requests;
  @Autowired FeedbackResultRepository results;
  @Autowired FeedbackSettingsRepository settings;
  @Autowired FeedbackResultWriter resultWriter;
  @Autowired TransactionTemplate transaction;

  @Test
  void 세_칸_결과를_형식_버전과_함께_쓰고_감추면_칸을_비운다() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    UUID sentencesRun = insertRun(account.userId());
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    ReportSections sections =
        new ReportSections("끝까지 완주했어요.", "이번엔 크게 아쉬운 점이 없었어요.", "다음에도 이렇게 달려 봐요.");

    transaction.executeWithoutResult(
        status -> {
          resultWriter.write(
              runId,
              account.userId(),
              FeedbackStatus.GENERATED,
              FeedbackFormatVersion.SECTIONS_V1,
              List.of(),
              sections,
              true,
              now,
              now,
              now);
          resultWriter.write(
              sentencesRun,
              account.userId(),
              FeedbackStatus.GENERATED,
              List.of("오늘 잘 달렸어요."),
              true,
              now,
              now,
              now);
        });
    FeedbackResultEntity written = results.findById(runId).orElseThrow();
    FeedbackResultEntity sentences = results.findById(sentencesRun).orElseThrow();
    transaction.executeWithoutResult(
        status -> resultWriter.hide(runId, account.userId(), now.plusSeconds(1)));
    FeedbackResultEntity hidden = results.findById(runId).orElseThrow();

    assertEquals(FeedbackFormatVersion.SECTIONS_V1, written.getFormatVersion());
    assertEquals(sections, written.getSections());
    assertEquals(List.of(), written.getSentences());
    assertEquals(FeedbackFormatVersion.SENTENCES_V1, sentences.getFormatVersion());
    assertNull(sentences.getSections());
    assertEquals(FeedbackStatus.HIDDEN, hidden.getStatus());
    assertEquals(FeedbackFormatVersion.SECTIONS_V1, hidden.getFormatVersion());
    assertNull(hidden.getSections());
  }

  @Test
  void 요청과_결과를_저장하고_다시_읽는다() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    FeedbackRequestEntity request =
        new FeedbackRequestEntity(
            UUID.randomUUID(),
            runId,
            account.userId(),
            FeedbackStatus.PENDING,
            VERSIONS,
            "fake",
            now);
    request.setInputSummary("{\"runKind\":\"MAINTENANCE\"}");
    requests.save(request);
    FeedbackResultEntity result =
        new FeedbackResultEntity(runId, account.userId(), FeedbackStatus.GENERATED, now, 1);
    result.setSentences(List.of("오늘 목표 페이스 안에서 92% 달렸어요."));
    result.setGeneratedAt(now);
    results.save(result);

    FeedbackRequestEntity loaded = requests.findByRunId(runId).orElseThrow();
    FeedbackResultEntity loadedResult = results.findById(runId).orElseThrow();

    assertEquals(FeedbackStatus.PENDING, loaded.getStatus());
    assertNull(loaded.getCompletedAt());
    assertEquals("input-items-v1", loaded.getInputItemsVersion());
    assertTrue(loaded.getInputSummary().contains("MAINTENANCE"));
    assertEquals(List.of("오늘 목표 페이스 안에서 92% 달렸어요."), loadedResult.getSentences());
    assertEquals(now, loadedResult.getGeneratedAt());
  }

  @Test
  void 최종_상태로_만든_요청은_완료_시각이_있고_정리하면_입력과_원문이_지워진다() {
    TestAccount account = createAccount();
    UUID runId = insertRun(account.userId());
    Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
    FeedbackRequestEntity request =
        new FeedbackRequestEntity(
            UUID.randomUUID(),
            runId,
            account.userId(),
            FeedbackStatus.NO_CONSENT,
            VERSIONS,
            "fake",
            now);
    request.setInputSummary("{}");
    request.setRawResponse("{\"sentences\":[]}");
    request.setValidation("{}");
    requests.save(request);

    transaction.executeWithoutResult(
        status -> {
          FeedbackRequestEntity stored = requests.findByRunId(runId).orElseThrow();
          stored.purge(PurgeReason.CONSENT_WITHDRAWN, now.plusSeconds(60));
          stored.purge(PurgeReason.RETENTION, now.plusSeconds(120));
        });

    FeedbackRequestEntity purged = requests.findByRunId(runId).orElseThrow();
    assertEquals(now, purged.getCompletedAt());
    assertNull(purged.getInputSummary());
    assertNull(purged.getRawResponse());
    assertNull(purged.getValidation());
    assertEquals(PurgeReason.CONSENT_WITHDRAWN, purged.getPurgeReason());
    assertEquals(now.plusSeconds(60), purged.getPurgedAt());
  }

  @Test
  void 운영_설정은_V24_seed_한_행이고_기본은_생성_켜짐이다() {
    FeedbackSettingsEntity current = settings.current();

    assertTrue(current.isGenerationEnabled());
    assertNotNull(current.getChangedAt());
    assertEquals(1, settings.count());
  }
}
