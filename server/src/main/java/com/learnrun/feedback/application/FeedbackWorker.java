package com.learnrun.feedback.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.feedback.validation.FeedbackOutputValidator;
import com.learnrun.feedback.validation.ValidationOutcome;
import com.learnrun.run.Report;
import com.learnrun.run.RunEntity;
import com.learnrun.run.RunEntityRepository;
import com.learnrun.run.RunStart;
import com.learnrun.run.Tracking;
import com.learnrun.stage.RunKind;
import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 대기 중인 피드백 요청을 하나씩 집어 문장을 만든다(T030, research R7·R8). 요청이 생긴 커밋 직후 바로 깨어나고, 놓친 행은 주기 poller가 집는다.
 * 같은 계정은 먼저 만든 요청부터 하나씩 처리한다. provider 호출은 트랜잭션 밖에서 하고, 호출 직전에 동의·생성 중지·동의 문구 반영 대기를 다시 확인한다.
 *
 * <p>US1 범위: 실패는 재시도 없이 최종 상태로 끝낸다. 재시도·hard timeout·lease 만료 복구는 US2(T042)가 더한다.
 */
@Slf4j
@Component
public class FeedbackWorker {
  private static final int DRAIN_LIMIT = 50;
  private static final int CLAIM_CANDIDATES = 10;

  /** 계정별 claim advisory lock의 첫 키. 다른 기능의 advisory lock과 겹치지 않게 이름을 해시한다. */
  static final String CLAIM_LOCK = "feedback-claim";

  private final FeedbackProperties properties;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final RunEntityRepository runs;
  private final FeedbackRequestRepository requests;
  private final FeedbackResultWriter resultWriter;
  private final ConsentGate consentGate;
  private final FeedbackSettingsService settings;
  private final InputItemsPendingConsentGuard pendingConsentGuard;
  private final FeedbackInputAssembler assembler;
  private final PromptTemplateRegistry prompts;
  private final FeedbackProvider provider;
  private final FeedbackOutputValidator validator;
  private final ObjectMapper objectMapper;
  private final Clock clock;
  private final ExecutorService executor;

  public FeedbackWorker(
      FeedbackProperties properties,
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      RunEntityRepository runs,
      FeedbackRequestRepository requests,
      FeedbackResultWriter resultWriter,
      ConsentGate consentGate,
      FeedbackSettingsService settings,
      InputItemsPendingConsentGuard pendingConsentGuard,
      FeedbackInputAssembler assembler,
      PromptTemplateRegistry prompts,
      FeedbackProvider provider,
      FeedbackOutputValidator validator,
      ObjectMapper objectMapper,
      Clock clock) {
    this.properties = properties;
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.runs = runs;
    this.requests = requests;
    this.resultWriter = resultWriter;
    this.consentGate = consentGate;
    this.settings = settings;
    this.pendingConsentGuard = pendingConsentGuard;
    this.assembler = assembler;
    this.prompts = prompts;
    this.provider = provider;
    this.validator = validator;
    this.objectMapper = objectMapper;
    this.clock = clock;
    this.executor = Executors.newFixedThreadPool(properties.worker().concurrency());
  }

  /** 요청이 생긴 커밋 직후 부른다. worker가 꺼져 있으면 아무것도 하지 않는다. */
  public void wake() {
    if (properties.worker().enabled()) {
      executor.submit(this::drain);
    }
  }

  @Scheduled(fixedDelayString = "${learnrun.feedback.worker.poll-interval:1s}")
  public void poll() {
    if (properties.worker().enabled()) {
      drain();
    }
  }

  @PreDestroy
  void shutdown() {
    executor.shutdownNow();
  }

  /** 대기 요청 하나를 처리한다. 집을 요청이 없으면 false. */
  public boolean runOnce() {
    UUID id = claim();
    if (id == null) {
      return false;
    }
    try {
      process(id);
    } catch (RuntimeException e) {
      log.warn("feedback worker 실패 requestId={} error={}", id, e.getClass().getSimpleName());
      finish(id, FeedbackStatus.FAILED, "WORKER_ERROR", null, null, null);
    }
    return true;
  }

  private void drain() {
    for (int i = 0; i < DRAIN_LIMIT && runOnce(); i++) {
      // 하나씩 처리한다.
    }
  }

  // 같은 계정에 처리 중인 요청이 있으면 건너뛴다. 측정 run은 측정 결과가 생길 때까지 집지 않는다.
  // 후보 조회의 NOT EXISTS는 문장 시작 시점 기준이라, 두 트랜잭션이 같은 계정의 서로 다른 행을 동시에 집을 수 있다. 그래서 후보마다 계정
  // advisory lock을 잡고 REQUESTING을 다시 본다. lock은 커밋 때 풀리므로 뒤에 온 트랜잭션은 앞 트랜잭션이 바꾼 REQUESTING을 본다.
  @Nullable
  private UUID claim() {
    Instant now = clock.instant();
    return transaction.execute(
        status -> {
          List<Candidate> candidates =
              jdbc.query(
                  """
                  SELECT r.id, r.user_id FROM feedback_requests r
                  JOIN runs run ON run.id = r.run_id
                  WHERE r.status = 'PENDING'
                    AND (r.next_attempt_at IS NULL OR r.next_attempt_at <= ?)
                    AND (run.kind <> 'ASSESSMENT'
                         OR EXISTS (SELECT 1 FROM measurement_results m WHERE m.run_id = r.run_id))
                    AND NOT EXISTS (
                        SELECT 1 FROM feedback_requests other
                        WHERE other.user_id = r.user_id AND other.status = 'REQUESTING')
                  ORDER BY r.created_at
                  LIMIT ?
                  FOR UPDATE OF r SKIP LOCKED""",
                  (rs, rowNum) ->
                      new Candidate(
                          rs.getObject("id", UUID.class), rs.getObject("user_id", UUID.class)),
                  now.atOffset(ZoneOffset.UTC),
                  CLAIM_CANDIDATES);
          for (Candidate candidate : candidates) {
            if (!lockAccount(candidate.userId()) || accountBusy(candidate.userId())) {
              continue;
            }
            jdbc.update(
                """
                UPDATE feedback_requests
                SET status = 'REQUESTING', lease_until = ?
                WHERE id = ?""",
                now.plus(properties.worker().lease()).atOffset(ZoneOffset.UTC),
                candidate.id());
            return candidate.id();
          }
          return null;
        });
  }

  // 다른 worker가 이 계정을 집는 중이면 기다리지 않고 다음 후보로 넘어간다.
  private boolean lockAccount(UUID userId) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT pg_try_advisory_xact_lock(hashtext(?), hashtext(?))",
            Boolean.class,
            CLAIM_LOCK,
            userId.toString()));
  }

  private boolean accountBusy(UUID userId) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            SELECT EXISTS (
                SELECT 1 FROM feedback_requests WHERE user_id = ? AND status = 'REQUESTING')""",
            Boolean.class,
            userId));
  }

  private record Candidate(UUID id, UUID userId) {}

  private void process(UUID id) {
    FeedbackRequestEntity request = requests.findById(id).orElseThrow();
    RunEntity run = runs.findById(request.getRunId()).orElseThrow();
    if (RunKind.ASSESSMENT.name().equals(run.getKind()) && invalidMeasurement(run.getId())) {
      // 무효 측정은 피드백을 만들지 않는다. 외부 호출 전이라 운영 기록 손실이 없다.
      transaction.executeWithoutResult(
          status -> {
            jdbc.update("DELETE FROM feedback_results WHERE run_id = ?", run.getId());
            jdbc.update("DELETE FROM feedback_requests WHERE id = ?", id);
          });
      return;
    }
    ConsentGate.Verdict verdict = consentGate.check(request.getUserId(), request.getRunId());
    if (!verdict.allowed()) {
      finish(id, FeedbackStatus.NO_CONSENT, verdict.failureReason(), null, null, null);
      return;
    }
    if (!settings.generationEnabled()) {
      finish(id, FeedbackStatus.PAUSED, "PAUSED", null, null, null);
      return;
    }
    if (pendingConsentGuard.blocks(provider)) {
      finish(id, FeedbackStatus.PAUSED, InputItemsPendingConsentGuard.REASON, null, null, null);
      return;
    }
    if (run.getTracking() == null || run.getReport() == null) {
      finish(id, FeedbackStatus.FAILED, "RUN_INCOMPLETE", null, null, null);
      return;
    }

    FeedbackInput input =
        assembler.assemble(
            read(run.getStartSnapshot(), RunStart.class),
            read(run.getTracking(), Tracking.class),
            read(run.getReport(), Report.class),
            new FeedbackInputAssembler.Extras(stageRunOrdinal(run), experience(run.getUserId())));
    RenderedPrompt prompt = prompts.render(input);
    Instant sentAt = clock.instant();
    transaction.executeWithoutResult(
        status ->
            jdbc.update(
                """
                UPDATE feedback_requests
                SET input_summary = CAST(? AS jsonb), consent_id = ?, consent_text_version = ?,
                    attempts = attempts + 1, first_sent_at = COALESCE(first_sent_at, ?), last_sent_at = ?
                WHERE id = ?""",
                json(input),
                verdict.consentId(),
                verdict.consentTextVersion(),
                sentAt.atOffset(ZoneOffset.UTC),
                sentAt.atOffset(ZoneOffset.UTC),
                id));

    ProviderOutcome outcome =
        provider.generate(new ProviderRequest(id, 1, prompt, properties.gms().timeout()));

    switch (outcome) {
      case ProviderOutcome.Failure failure ->
          finish(
              id,
              failure.kind() == ProviderOutcome.FailureKind.TIMEOUT
                  ? FeedbackStatus.TIMED_OUT
                  : FeedbackStatus.FAILED,
              failure.kind().name(),
              null,
              null,
              null);
      case ProviderOutcome.Success success -> {
        ValidationOutcome checked = validator.validate(success.parsed(), input);
        Map<String, Object> report = new LinkedHashMap<>();
        if (checked instanceof ValidationOutcome.Passed passed) {
          report.put("passed", passed.passedSteps());
          finish(
              id,
              FeedbackStatus.GENERATED,
              null,
              passed.sentences(),
              success,
              report,
              success.model());
        } else if (checked instanceof ValidationOutcome.Rejected rejected) {
          report.put("passed", rejected.passedSteps());
          report.put("failed", rejected.reason());
          report.put("detail", rejected.detail());
          finish(
              id,
              FeedbackStatus.REJECTED,
              rejected.reason(),
              null,
              success,
              report,
              success.model());
        }
      }
    }
  }

  private void finish(
      UUID id,
      FeedbackStatus status,
      @Nullable String failureReason,
      @Nullable List<String> sentences,
      @Nullable ProviderOutcome.Success success,
      @Nullable Map<String, Object> validation) {
    finish(id, status, failureReason, sentences, success, validation, null);
  }

  // 요청 행을 최종 상태로 닫고 앱에 보일 결과 행을 쓴다. 문장은 GENERATED일 때만 남긴다.
  private void finish(
      UUID id,
      FeedbackStatus status,
      @Nullable String failureReason,
      @Nullable List<String> sentences,
      @Nullable ProviderOutcome.Success success,
      @Nullable Map<String, Object> validation,
      @Nullable String model) {
    Instant now = clock.instant();
    transaction.executeWithoutResult(
        tx -> {
          FeedbackRequestEntity request = requests.findById(id).orElseThrow();
          Instant firstSentAt = request.getFirstSentAt();
          Long latencyMs =
              firstSentAt == null ? null : Duration.between(firstSentAt, now).toMillis();
          jdbc.update(
              """
              UPDATE feedback_requests
              SET status = ?, completed_at = ?, latency_ms = ?, failure_reason = ?,
                  validation = CAST(? AS jsonb), raw_response = ?, provider_model = ?, lease_until = NULL
              WHERE id = ?""",
              status.name(),
              now.atOffset(ZoneOffset.UTC),
              latencyMs,
              failureReason,
              validation == null ? null : json(validation),
              success == null ? null : success.rawText(),
              model,
              id);
          boolean generated = status == FeedbackStatus.GENERATED;
          resultWriter.write(
              request.getRunId(),
              request.getUserId(),
              status,
              generated ? sentences : List.of(),
              generated
                  && latencyMs != null
                  && latencyMs <= properties.displayDeadline().toMillis(),
              firstSentAt,
              generated ? now : null,
              now);
        });
  }

  private boolean invalidMeasurement(UUID runId) {
    List<Boolean> valid =
        jdbc.queryForList(
            "SELECT valid FROM measurement_results WHERE run_id = ?", Boolean.class, runId);
    return !valid.isEmpty() && valid.stream().noneMatch(Boolean.TRUE::equals);
  }

  // 같은 계정의 스테이지 달리기(유지·도전·인터벌) 중 몇 번째인지. 날짜 대신 보낸다(FR-007).
  @Nullable
  private Integer stageRunOrdinal(RunEntity run) {
    if (RunKind.ASSESSMENT.name().equals(run.getKind())) {
      return null;
    }
    return jdbc.queryForObject(
        """
        SELECT count(*) FROM runs
        WHERE user_id = ? AND kind IN ('MAINTENANCE', 'CHALLENGE', 'INTERVAL') AND started_at <= ?""",
        Integer.class,
        run.getUserId(),
        run.getStartedAt().atOffset(ZoneOffset.UTC));
  }

  @Nullable
  private String experience(UUID userId) {
    List<String> values =
        jdbc.queryForList(
            "SELECT experience FROM user_profiles WHERE user_id = ?", String.class, userId);
    return values.isEmpty() ? null : values.get(0);
  }

  private <T> T read(String json, Class<T> type) {
    try {
      return objectMapper.readValue(json, type);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("run 기록을 읽지 못했다: " + type.getSimpleName(), e);
    }
  }

  private String json(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }
}
