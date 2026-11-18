package com.learnrun.feedback.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.FeedbackProperties;
import com.learnrun.feedback.input.FeedbackInput;
import com.learnrun.feedback.input.FeedbackInputAssembler;
import com.learnrun.feedback.input.LevelGuidanceReader;
import com.learnrun.feedback.input.PlacementReader;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.port.ProviderOutput;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.port.ResponseFormat;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.feedback.validation.RecommendationReasonValidator;
import com.learnrun.feedback.validation.ReportOutputValidator;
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
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 대기 중인 피드백 요청을 하나씩 집어 문장을 만든다(T030, research R7·R8). 요청이 생긴 커밋 직후 바로 깨어나고, 놓친 행은 주기 poller가 집는다.
 * 같은 계정은 먼저 만든 요청부터 하나씩 처리한다. provider 호출은 트랜잭션 밖에서 하고, 호출 직전에 동의·생성 중지·동의 문구 반영 대기를 다시 확인한다.
 *
 * <p>재시도(FR-015, research R7·R8): timeout·네트워크·5xx·429만 한 번 더 부른다. 429는 {@code Retry-After}가 시도별
 * hard timeout 안이면 그만큼 뒤로 미루고, 넘으면 바로 실패다. 4xx·검사 탈락은 다시 부르지 않는다. 두 시도 모두 timeout이면 TIMED_OUT, 그 밖의
 * 실패는 FAILED다. provider 호출 중 worker가 죽어 lease가 지난 REQUESTING 행은 그 시도를 실패 1회로 세고 같은 규칙을 적용한다.
 *
 * <p>출력 형식(018 research R1): 요청 행의 {@code prompt_version}이 아니라 호출 시점에 렌더링한 활성 템플릿의 형식으로 검사를 고르고 결과를
 * 쓴다. {@code report-v1}이면 세 칸({@code SECTIONS_V1})이고, 배포 전에 쌓인 대기 요청도 배포 뒤 처리하면 세 칸이 된다.
 */
@Component
public class FeedbackWorker {
  private static final int DRAIN_LIMIT = 50;
  private static final int CLAIM_CANDIDATES = 10;

  /** 첫 측정 배치 요약(018 FR-046)을 위해 첫 여정이 만들어지기를 기다리는 최대 시간(초안 값). 지나면 배치 근거 없이 만든다. */
  static final Duration PLACEMENT_WAIT = Duration.ofMinutes(10);

  private static final int MAX_ATTEMPTS = 2;
  static final String LEASE_EXPIRED = "LEASE_EXPIRED";
  private static final Set<FailureKind> RETRYABLE =
      EnumSet.of(
          FailureKind.TIMEOUT, FailureKind.NETWORK, FailureKind.HTTP_5XX, FailureKind.HTTP_429);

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
  private final InputItemsVersionGuard versionGuard;
  private final FeedbackInputAssembler assembler;
  private final LevelGuidanceReader levelGuidance;
  private final PlacementReader placements;
  private final PromptTemplateRegistry prompts;
  private final FeedbackProvider provider;
  private final ReportOutputValidator validator;
  private final RecommendationReasonValidator reasonValidator;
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
      InputItemsVersionGuard versionGuard,
      FeedbackInputAssembler assembler,
      LevelGuidanceReader levelGuidance,
      PlacementReader placements,
      PromptTemplateRegistry prompts,
      FeedbackProvider provider,
      ReportOutputValidator validator,
      RecommendationReasonValidator reasonValidator,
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
    this.versionGuard = versionGuard;
    this.assembler = assembler;
    this.levelGuidance = levelGuidance;
    this.placements = placements;
    this.prompts = prompts;
    this.provider = provider;
    this.validator = validator;
    this.reasonValidator = reasonValidator;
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
    Claimed claimed = claim();
    if (claimed == null) {
      return false;
    }
    UUID id = claimed.id();
    if (claimed.leaseExpired() && claimed.attempts() >= MAX_ATTEMPTS) {
      // 두 번째 시도 중에 멈췄다. 세 번째 외부 호출은 하지 않는다.
      FeedbackLogging.leaseExpired(id, claimed.attempts());
      finish(id, FeedbackStatus.FAILED, LEASE_EXPIRED);
      return true;
    }
    try {
      process(id);
    } catch (RuntimeException e) {
      FeedbackLogging.workerError(id, e);
      finish(id, FeedbackStatus.FAILED, "WORKER_ERROR");
    }
    return true;
  }

  private void drain() {
    for (int i = 0; i < DRAIN_LIMIT && runOnce(); i++) {
      // 하나씩 처리한다.
    }
  }

  // 같은 계정에 처리 중인 요청이 있으면 건너뛴다. 측정 run은 측정 결과가 생길 때까지 집지 않는다. lease가 지난 REQUESTING 행은 다시
  // 집고, 같은 계정의 다른 요청도 막지 않는다.
  // 후보 조회의 NOT EXISTS는 문장 시작 시점 기준이라, 두 트랜잭션이 같은 계정의 서로 다른 행을 동시에 집을 수 있다. 그래서 후보마다 계정
  // advisory lock을 잡고 REQUESTING을 다시 본다. lock은 커밋 때 풀리므로 뒤에 온 트랜잭션은 앞 트랜잭션이 바꾼 REQUESTING을 본다.
  @Nullable
  private Claimed claim() {
    Instant now = clock.instant();
    OffsetDateTime at = now.atOffset(ZoneOffset.UTC);
    return transaction.execute(
        status -> {
          List<Claimed> candidates =
              jdbc.query(
                  """
                  SELECT r.id, r.user_id, r.status, r.attempts FROM feedback_requests r
                  JOIN runs run ON run.id = r.run_id
                  WHERE ((r.status = 'PENDING' AND (r.next_attempt_at IS NULL OR r.next_attempt_at <= ?))
                         OR (r.status = 'REQUESTING' AND r.lease_until < ?))
                    AND (run.kind <> 'ASSESSMENT'
                         OR EXISTS (SELECT 1 FROM measurement_results m WHERE m.run_id = r.run_id))
                    AND (run.kind <> 'ASSESSMENT' OR NOT ?
                         OR NOT EXISTS (SELECT 1 FROM measurement_results m
                                        WHERE m.run_id = r.run_id AND m.type = 'FIRST' AND m.valid)
                         OR EXISTS (SELECT 1 """
                      + " "
                      + PlacementReader.LADDER_JOIN.replace("m.run_id = ?", "m.run_id = r.run_id")
                      + """
                         )
                         OR r.created_at <= ?)
                    AND NOT EXISTS (
                        SELECT 1 FROM feedback_requests other
                        WHERE other.user_id = r.user_id AND other.id <> r.id
                          AND other.status = 'REQUESTING' AND other.lease_until >= ?)
                  ORDER BY r.created_at
                  LIMIT ?
                  FOR UPDATE OF r SKIP LOCKED""",
                  (rs, rowNum) ->
                      new Claimed(
                          rs.getObject("id", UUID.class),
                          rs.getObject("user_id", UUID.class),
                          "REQUESTING".equals(rs.getString("status")),
                          rs.getInt("attempts")),
                  at,
                  at,
                  prompts.explainsPlacement(),
                  now.minus(PLACEMENT_WAIT).atOffset(ZoneOffset.UTC),
                  at,
                  CLAIM_CANDIDATES);
          for (Claimed candidate : candidates) {
            if (!lockAccount(candidate.userId()) || accountBusy(candidate, at)) {
              continue;
            }
            // lease가 지난 시도는 실패 1회다. 다음 시도가 실패하면 이 사유와 비교해 최종 상태를 정한다.
            jdbc.update(
                """
                UPDATE feedback_requests
                SET status = 'REQUESTING', lease_until = ?, next_attempt_at = NULL,
                    failure_reason = CASE WHEN ? THEN ? ELSE failure_reason END
                WHERE id = ?""",
                now.plus(properties.worker().lease()).atOffset(ZoneOffset.UTC),
                candidate.leaseExpired(),
                LEASE_EXPIRED,
                candidate.id());
            return candidate;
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

  private boolean accountBusy(Claimed candidate, OffsetDateTime now) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            """
            SELECT EXISTS (
                SELECT 1 FROM feedback_requests
                WHERE user_id = ? AND id <> ? AND status = 'REQUESTING' AND lease_until >= ?)""",
            Boolean.class,
            candidate.userId(),
            candidate.id(),
            now));
  }

  /**
   * @param leaseExpired lease가 지난 REQUESTING 행을 다시 집었다
   * @param attempts 지금까지 보낸 시도 수
   */
  private record Claimed(UUID id, UUID userId, boolean leaseExpired, int attempts) {}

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
      finish(id, FeedbackStatus.NO_CONSENT, verdict.failureReason());
      return;
    }
    if (versionGuard.blocks()) {
      finish(id, FeedbackStatus.PAUSED, InputItemsVersionGuard.REASON);
      return;
    }
    if (!settings.generationEnabled()) {
      finish(id, FeedbackStatus.PAUSED, "PAUSED");
      return;
    }
    if (pendingConsentGuard.blocks(provider)) {
      finish(id, FeedbackStatus.PAUSED, InputItemsPendingConsentGuard.REASON);
      return;
    }
    if (run.getTracking() == null || run.getReport() == null) {
      finish(id, FeedbackStatus.FAILED, "RUN_INCOMPLETE");
      return;
    }

    Report runReport = read(run.getReport(), Report.class);
    RunStart start = read(run.getStartSnapshot(), RunStart.class);
    Tracking tracking = read(run.getTracking(), Tracking.class);
    FeedbackInput input =
        assembler.assemble(
            start,
            tracking,
            runReport,
            new FeedbackInputAssembler.Extras(
                stageRunOrdinal(run),
                experience(run.getUserId()),
                // 결과 수준 안내는 그 이유를 받는 템플릿(report-v3)에만 보낸다. 쓰지 않는 템플릿에 값을 더 보내지 않는다.
                prompts.explainsLevelGuidance()
                    ? levelGuidance.read(run.getUserId(), start, tracking, runReport)
                    : null,
                // 첫 측정 배치 요약(018 US8)도 그 지시가 있는 템플릿(report-v5)에만 보낸다.
                prompts.explainsPlacement() && RunKind.ASSESSMENT.name().equals(run.getKind())
                    ? placements.read(run.getId())
                    : null));
    RenderedPrompt prompt = prompts.render(input);
    // 재배포 전부터 대기하던 요청도 실제 호출·검사에 사용하는 버전을 남긴다.
    FeedbackRequestEntity.Versions versions = prompts.versions();
    int attempt = request.getAttempts() + 1;
    Instant sentAt = clock.instant();
    transaction.executeWithoutResult(
        status ->
            jdbc.update(
                """
                UPDATE feedback_requests
                SET input_summary = CASE WHEN purged_at IS NULL THEN CAST(? AS jsonb) ELSE NULL END,
                    consent_id = ?, consent_text_version = ?,
                    prompt_version = ?, input_items_version = ?, validator_version = ?, coach_rules_version = ?,
                    provider_name = ?,
                    attempts = attempts + 1, first_sent_at = COALESCE(first_sent_at, ?), last_sent_at = ?
                WHERE id = ?""",
                json(input),
                verdict.consentId(),
                verdict.consentTextVersion(),
                versions.prompt(),
                versions.inputItems(),
                versions.validator(),
                versions.coachRules(),
                provider.name(),
                sentAt.atOffset(ZoneOffset.UTC),
                sentAt.atOffset(ZoneOffset.UTC),
                id));

    ProviderOutcome outcome =
        provider.generate(new ProviderRequest(id, attempt, prompt, properties.gms().timeout()));

    switch (outcome) {
      case ProviderOutcome.Failure failure ->
          failed(id, attempt, request.getFailureReason(), failure);
      case ProviderOutcome.Success success -> {
        // 호출하는 사이 동의를 철회했으면 응답 원문·검사 결과·문장을 저장하지 않는다(research R12).
        ConsentGate.Verdict afterCall = consentGate.check(request.getUserId(), request.getRunId());
        if (!afterCall.allowed()) {
          finish(id, FeedbackStatus.NO_CONSENT, afterCall.failureReason());
          return;
        }
        ValidationOutcome checked =
            validator.validate(prompt.responseFormat(), success.rawText(), success.parsed(), input);
        FeedbackFormatVersion format = formatOf(prompt.responseFormat());
        Map<String, Object> report = new LinkedHashMap<>();
        switch (checked) {
          case ValidationOutcome.Passed passed -> {
            report.put("passed", passed.passedSteps());
            finish(
                id,
                FeedbackStatus.GENERATED,
                null,
                new Content(format, passed.sentences(), null, null),
                success,
                report,
                success.model());
          }
          case ValidationOutcome.SectionsPassed passed -> {
            report.put("passed", passed.passedSteps());
            RecommendationReasonResult reason =
                recommendationReason(success.parsed(), input, runReport, report);
            finish(
                id,
                FeedbackStatus.GENERATED,
                null,
                new Content(
                    format,
                    List.of(),
                    new ReportSections(passed.good(), passed.shortfall(), passed.next()),
                    reason,
                    input.placement() != null),
                success,
                report,
                success.model());
          }
          case ValidationOutcome.Rejected rejected -> {
            report.put("passed", rejected.passedSteps());
            report.put("failed", rejected.reason());
            report.put("detail", rejected.detail());
            finish(
                id,
                FeedbackStatus.REJECTED,
                rejected.reason(),
                new Content(format, List.of(), null, null),
                success,
                report,
                success.model());
          }
        }
      }
    }
  }

  /**
   * 세 칸이 통과한 응답에서 추천 이유를 검사한다(018 US7, research R19). 템플릿이 이유를 받지 않거나 이 run에 받을 이유가 없으면 저장하지 않는다.
   * report-v2는 기록 도전·기록 유지 추천만, report-v3는 결과 수준 안내(더 높은 단계, 근거 있음)까지 받고 사유가 NOT_CHALLENGE 하나뿐인 기록
   * 유지는 받지 않는다(T119). 검사 결과는 요청 행 검사 map에 남긴다.
   */
  @Nullable
  private RecommendationReasonResult recommendationReason(
      @Nullable ProviderOutput parsed,
      FeedbackInput input,
      @Nullable Report runReport,
      Map<String, Object> report) {
    if (!prompts.asksRecommendationReason()) {
      return null;
    }
    String raw =
        parsed instanceof ProviderOutput.Sections sections ? sections.recommendationReason() : null;
    // report-v2 입력에는 결과 수준 안내를 넣지 않으므로 안내가 있는 run인지는 report에서 본다.
    boolean levelGuidance =
        runReport != null
            && runReport.recommendation() != null
            && runReport.recommendation().levelGuidance() != null;
    boolean expected =
        prompts.explainsLevelGuidance()
            ? RecommendationReasonValidator.expectsWithLevel(input)
            : RecommendationReasonValidator.expects(input) && !levelGuidance;
    if (!expected) {
      if (raw != null && !raw.isBlank()) {
        report.put("recommendationReason", Map.of("failed", "REASON_UNEXPECTED"));
      }
      return null;
    }
    RecommendationReasonResult.Basis basis =
        new RecommendationReasonResult.Basis(
            input.recommendationKind().name(),
            input.recommendationReasons(),
            input.levelGuidance() == null ? null : input.levelGuidance().stageNumber());
    ValidationOutcome checked = reasonValidator.validate(raw, true, input);
    Map<String, Object> detail = new LinkedHashMap<>();
    if (checked instanceof ValidationOutcome.Passed passed) {
      detail.put("passed", passed.passedSteps());
      report.put("recommendationReason", detail);
      return new RecommendationReasonResult(
          RecommendationReasonResult.Status.GENERATED, passed.sentences().get(0), basis);
    }
    ValidationOutcome.Rejected rejected = (ValidationOutcome.Rejected) checked;
    detail.put("passed", rejected.passedSteps());
    detail.put("failed", rejected.reason());
    detail.put("detail", rejected.detail());
    report.put("recommendationReason", detail);
    return new RecommendationReasonResult(RecommendationReasonResult.Status.REJECTED, null, basis);
  }

  private static FeedbackFormatVersion formatOf(ResponseFormat format) {
    return format == ResponseFormat.JSON_SECTIONS
        ? FeedbackFormatVersion.SECTIONS_V1
        : FeedbackFormatVersion.SENTENCES_V1;
  }

  /**
   * 결과 행에 쓸 내용. 문장·칸은 GENERATED일 때만 남는다.
   *
   * @param format 이번 호출에 쓴 템플릿의 출력 형식
   */
  private record Content(
      FeedbackFormatVersion format,
      List<String> sentences,
      @Nullable ReportSections sections,
      @Nullable RecommendationReasonResult reason,
      boolean placement) {
    static final Content NONE =
        new Content(FeedbackFormatVersion.SENTENCES_V1, List.of(), null, null, false);

    Content(
        FeedbackFormatVersion format,
        List<String> sentences,
        @Nullable ReportSections sections,
        @Nullable RecommendationReasonResult reason) {
      this(format, sentences, sections, reason, false);
    }
  }

  // 재시도할 수 있으면 대기로 되돌리고, 아니면 최종 상태로 닫는다. 두 시도 모두 timeout일 때만 TIMED_OUT이다.
  private void failed(
      UUID id, int attempt, @Nullable String previousReason, ProviderOutcome.Failure failure) {
    FailureKind kind = failure.kind();
    Duration delay = failure.retryAfter() == null ? Duration.ZERO : failure.retryAfter();
    boolean retry =
        attempt < MAX_ATTEMPTS
            && RETRYABLE.contains(kind)
            && delay.compareTo(properties.gms().timeout()) <= 0;
    if (retry) {
      Instant next = clock.instant().plus(delay);
      transaction.executeWithoutResult(
          tx ->
              jdbc.update(
                  """
                  UPDATE feedback_requests
                  SET status = 'PENDING', lease_until = NULL, next_attempt_at = ?, failure_reason = ?
                  WHERE id = ?""",
                  next.atOffset(ZoneOffset.UTC),
                  kind.name(),
                  id));
      return;
    }
    boolean timedOut =
        kind == FailureKind.TIMEOUT
            && attempt == MAX_ATTEMPTS
            && FailureKind.TIMEOUT.name().equals(previousReason);
    finish(id, timedOut ? FeedbackStatus.TIMED_OUT : FeedbackStatus.FAILED, kind.name());
  }

  // 외부 응답 없이 닫는다.
  private void finish(UUID id, FeedbackStatus status, @Nullable String failureReason) {
    finish(id, status, failureReason, Content.NONE, null, null, null);
  }

  // 요청 행을 최종 상태로 닫고 앱에 보일 결과 행을 쓴다. 문장·칸은 GENERATED일 때만 남긴다.
  private void finish(
      UUID id,
      FeedbackStatus status,
      @Nullable String failureReason,
      Content content,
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
                  validation = CASE WHEN purged_at IS NULL THEN CAST(? AS jsonb) ELSE NULL END,
                  raw_response = CASE WHEN purged_at IS NULL THEN ? ELSE NULL END,
                  provider_model = ?, lease_until = NULL,
                  next_attempt_at = NULL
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
              content.format(),
              generated ? content.sentences() : List.of(),
              generated ? content.sections() : null,
              generated ? content.reason() : null,
              generated
                  && latencyMs != null
                  && latencyMs <= properties.displayDeadline().toMillis(),
              request.getCreatedAt(),
              generated ? now : null,
              now);
          // 배치 요약(018 US8)이면 앱이 칸 이름을 바꾸도록 표시한다. 같은 트랜잭션이라 change_seq는 위에서 올린 값을 쓴다.
          jdbc.update(
              "UPDATE feedback_results SET placement = ? WHERE run_id = ?",
              generated && content.placement(),
              request.getRunId());
        });
  }

  private boolean invalidMeasurement(UUID runId) {
    List<Boolean> valid =
        jdbc.queryForList(
            "SELECT valid FROM measurement_results WHERE run_id = ?", Boolean.class, runId);
    return !valid.isEmpty() && valid.stream().noneMatch(Boolean.TRUE::equals);
  }

  // 같은 계정의 스테이지 달리기(유지·도전) 중 몇 번째인지. 날짜 대신 보낸다(FR-007).
  @Nullable
  private Integer stageRunOrdinal(RunEntity run) {
    if (RunKind.ASSESSMENT.name().equals(run.getKind())) {
      return null;
    }
    return jdbc.queryForObject(
        """
        SELECT count(*) FROM runs
        WHERE user_id = ? AND kind IN ('MAINTENANCE', 'CHALLENGE') AND started_at <= ?""",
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
