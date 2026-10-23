package com.learnrun.feedback.application;

import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.run.RunEntity;
import com.learnrun.run.RunEntityRepository;
import com.learnrun.stage.RunKind;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * run 하나의 피드백 요청 행과 결과 행을 만든다(research R1·R2). report가 서버에 반영된 뒤에만 만들고, runId당 하나다. 서버
 * trigger(T029)와 앱의 보강 요청({@code POST /me/runs/{runId}/feedback})이 같은 경로를 쓴다. 동의가 없으면 외부 호출 없이
 * {@code NO_CONSENT}, 생성이 멈춰 있으면 {@code PAUSED}로 바로 끝낸다. 무효 측정은 행을 만들지 않는다.
 */
@Service
@RequiredArgsConstructor
public class FeedbackRequestService {
  private final RunEntityRepository runs;
  private final FeedbackRequestRepository requests;
  private final FeedbackResultRepository results;
  private final FeedbackResultWriter resultWriter;
  private final ConsentGate consentGate;
  private final FeedbackSettingsService settings;
  private final PromptTemplateRegistry prompts;
  private final FeedbackProvider provider;
  private final FeedbackWorker worker;
  private final JdbcTemplate jdbc;
  private final Clock clock;

  /** 요청을 만들거나 이미 있는 요청을 돌려준다. 이벤트 커밋 뒤에도 부를 수 있게 새 트랜잭션에서 돈다. */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public Ensured ensure(UUID userId, UUID runId) {
    RunEntity run = runs.findByIdAndUserId(runId, userId);
    if (run == null) {
      return new Ensured(Outcome.RUN_NOT_FOUND, null);
    }
    if (requests.findByRunId(runId).isPresent()) {
      return new Ensured(Outcome.EXISTING, results.findById(runId).orElse(null));
    }
    if (run.getReport() == null) {
      return new Ensured(Outcome.REPORT_NOT_SYNCED, null);
    }
    if (RunKind.ASSESSMENT.name().equals(run.getKind()) && invalidMeasurement(runId)) {
      return new Ensured(Outcome.NOT_APPLICABLE, null);
    }

    Instant now = clock.instant();
    ConsentGate.Verdict verdict = consentGate.check(userId, runId);
    FeedbackStatus status;
    String failureReason = null;
    if (!verdict.allowed()) {
      status = FeedbackStatus.NO_CONSENT;
      failureReason = verdict.failureReason();
    } else if (!settings.generationEnabled()) {
      status = FeedbackStatus.PAUSED;
      failureReason = "PAUSED";
    } else {
      status = FeedbackStatus.PENDING;
    }
    if (!insertRequest(runId, userId, status, verdict, failureReason, now)) {
      // 같은 runId를 동시에 만든 쪽이 먼저 커밋했다.
      return new Ensured(Outcome.EXISTING, results.findById(runId).orElse(null));
    }
    resultWriter.write(runId, userId, status, List.of(), false, null, null, now);
    if (status == FeedbackStatus.PENDING) {
      wakeWorkerAfterCommit();
    }
    return new Ensured(Outcome.CREATED, results.findById(runId).orElse(null));
  }

  // 무효 측정은 003 결과 흐름만 보여 주고 AI 피드백을 만들지 않는다(spec Edge Cases). 결과가 아직 없으면 worker가 기다린다.
  private boolean invalidMeasurement(UUID runId) {
    List<Boolean> valid =
        jdbc.queryForList(
            "SELECT valid FROM measurement_results WHERE run_id = ?", Boolean.class, runId);
    return !valid.isEmpty() && valid.stream().noneMatch(Boolean.TRUE::equals);
  }

  private boolean insertRequest(
      UUID runId,
      UUID userId,
      FeedbackStatus status,
      ConsentGate.Verdict verdict,
      @Nullable String failureReason,
      Instant now) {
    var versions = prompts.versions();
    int inserted =
        jdbc.update(
            """
            INSERT INTO feedback_requests (id, run_id, user_id, status, consent_id, consent_text_version,
                prompt_version, input_items_version, validator_version, coach_rules_version, attempts,
                created_at, completed_at, failure_reason, provider_name)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?)
            ON CONFLICT (run_id) DO NOTHING""",
            UUID.randomUUID(),
            runId,
            userId,
            status.name(),
            verdict.consentId(),
            verdict.consentTextVersion(),
            versions.prompt(),
            versions.inputItems(),
            versions.validator(),
            versions.coachRules(),
            now.atOffset(ZoneOffset.UTC),
            status.isFinal() ? now.atOffset(ZoneOffset.UTC) : null,
            failureReason,
            provider.name());
    return inserted == 1;
  }

  private void wakeWorkerAfterCommit() {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            worker.wake();
          }
        });
  }

  public enum Outcome {
    CREATED,
    EXISTING,
    RUN_NOT_FOUND,
    REPORT_NOT_SYNCED,
    NOT_APPLICABLE
  }

  /**
   * @param result 결과 행. 행을 만들지 않은 경우 null
   */
  public record Ensured(Outcome outcome, @Nullable FeedbackResultEntity result) {}
}
