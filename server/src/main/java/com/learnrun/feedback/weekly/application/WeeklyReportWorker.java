package com.learnrun.feedback.weekly.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.application.InputItemsPendingConsentGuard;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.port.ProviderOutcome;
import com.learnrun.feedback.port.ProviderOutcome.FailureKind;
import com.learnrun.feedback.port.ProviderRequest;
import com.learnrun.feedback.port.RenderedPrompt;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.feedback.weekly.input.WeeklyInputItemsFile;
import com.learnrun.feedback.weekly.input.WeeklyPlanReader;
import com.learnrun.feedback.weekly.input.WeeklyReportInput;
import com.learnrun.feedback.weekly.input.WeeklyReportInputAssembler;
import com.learnrun.feedback.weekly.schedule.WeeklyTargetQuery;
import com.learnrun.feedback.weekly.summary.WeeklyPick;
import com.learnrun.feedback.weekly.summary.WeeklyRun;
import com.learnrun.feedback.weekly.summary.WeeklySummary;
import com.learnrun.feedback.weekly.validation.WeeklyAiSections;
import com.learnrun.feedback.weekly.validation.WeeklyOutputValidator;
import com.learnrun.feedback.weekly.validation.WeeklyValidationOutcome;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.shared.sync.ChangeLogService;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 대기 중인 주간 리포트 요청을 하나씩 집어 AI 글을 만든다(FR-014·FR-016·FR-024, research R10·R11). 010 {@code
 * FeedbackWorker}와 같은 {@code FOR UPDATE SKIP LOCKED} + lease 방식이지만 재시도 횟수·시간 한도·대상 단위가 달라 따로 둔다.
 * provider는 010 결과 화면 경로와 limiter를 나눈 {@code weeklyReportProvider}다.
 *
 * <p>호출 직전과 응답 저장 직전에 동의를 다시 보고, 막히면 본문 없이 {@code NO_CONSENT}로 끝낸다. 검사를 통과하면 {@code GENERATED}와 AI
 * 글, 탈락하면 {@code REJECTED}다. 실패는 지금은 한 번으로 끝내고(모두 timeout이면 {@code TIMED_OUT}), 재시도·마감은 US3가 더한다.
 * 어떤 결과든 수치 요약·짚어보기 카드는 그대로 남는다(FR-025).
 */
@Slf4j
@Component
public class WeeklyReportWorker {
  private static final int DRAIN_LIMIT = 50;
  static final String LEASE_EXPIRED = "LEASE_EXPIRED";
  static final String RUN_INCOMPLETE = "RUN_INCOMPLETE";

  private final WeeklyReportProperties properties;
  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final ObjectMapper objectMapper;
  private final WeeklyConsentGate consent;
  private final WeeklyGenerationSettings settings;
  private final InputItemsPendingConsentGuard pendingConsentGuard;
  private final WeeklyTargetQuery targets;
  private final WeeklyPlanReader planReader;
  private final WeeklyReportInputAssembler assembler;
  private final PromptTemplateRegistry prompts;
  private final FeedbackProvider provider;
  private final WeeklyOutputValidator validator;
  private final WeeklyInputItemsFile items;
  private final CoachRules coachRules;
  private final ChangeLogService changeLog;
  private final Clock clock;

  public WeeklyReportWorker(
      WeeklyReportProperties properties,
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      ObjectMapper objectMapper,
      WeeklyConsentGate consent,
      WeeklyGenerationSettings settings,
      InputItemsPendingConsentGuard pendingConsentGuard,
      WeeklyTargetQuery targets,
      WeeklyPlanReader planReader,
      WeeklyReportInputAssembler assembler,
      PromptTemplateRegistry prompts,
      @Qualifier("weeklyReportProvider") FeedbackProvider provider,
      WeeklyOutputValidator validator,
      WeeklyInputItemsFile items,
      CoachRules coachRules,
      ChangeLogService changeLog,
      Clock clock) {
    this.properties = properties;
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.objectMapper = objectMapper;
    this.consent = consent;
    this.settings = settings;
    this.pendingConsentGuard = pendingConsentGuard;
    this.targets = targets;
    this.planReader = planReader;
    this.assembler = assembler;
    this.prompts = prompts;
    this.provider = provider;
    this.validator = validator;
    this.items = items;
    this.coachRules = coachRules;
    this.changeLog = changeLog;
    this.clock = clock;
  }

  @Scheduled(fixedDelayString = "${learnrun.feedback.weekly.worker.poll-interval:5s}")
  public void poll() {
    if (properties.enabled()) {
      for (int i = 0; i < DRAIN_LIMIT && runOnce(); i++) {
        // 하나씩 처리한다.
      }
    }
  }

  /** 대기 요청 하나를 처리한다. 집을 요청이 없으면 false. */
  public boolean runOnce() {
    Claimed claimed = claim();
    if (claimed == null) {
      return false;
    }
    if (claimed.leaseExpired() && claimed.attempts() >= properties.maxAttempts()) {
      finish(claimed.id(), WeeklyAiStatus.FAILED, LEASE_EXPIRED, null, null, null);
      return true;
    }
    try {
      process(claimed.id());
    } catch (RuntimeException e) {
      log.warn("주간 리포트 요청 처리 중 오류 requestId={}: {}", claimed.id(), e.getClass().getSimpleName());
      finish(claimed.id(), WeeklyAiStatus.FAILED, "WORKER_ERROR", null, null, null);
    }
    return true;
  }

  // 다른 worker가 잡은 행은 건너뛴다. lease가 지난 REQUESTING 행은 다시 집는다.
  @Nullable
  private Claimed claim() {
    Instant now = clock.instant();
    return transaction.execute(
        status -> {
          List<Claimed> rows =
              jdbc.query(
                  """
                  SELECT id, status, attempts FROM weekly_report_requests
                  WHERE (status = 'PENDING' AND (next_attempt_at IS NULL OR next_attempt_at <= ?))
                     OR (status = 'REQUESTING' AND lease_until < ?)
                  ORDER BY created_at
                  LIMIT 1
                  FOR UPDATE SKIP LOCKED""",
                  (rs, rowNum) ->
                      new Claimed(
                          rs.getObject("id", UUID.class),
                          "REQUESTING".equals(rs.getString("status")),
                          rs.getInt("attempts")),
                  utc(now),
                  utc(now));
          if (rows.isEmpty()) {
            return null;
          }
          Claimed claimed = rows.get(0);
          jdbc.update(
              """
              UPDATE weekly_report_requests
              SET status = 'REQUESTING', lease_until = ?, next_attempt_at = NULL,
                  failure_reason = CASE WHEN ? THEN ? ELSE failure_reason END
              WHERE id = ?""",
              utc(now.plus(properties.worker().lease())),
              claimed.leaseExpired(),
              LEASE_EXPIRED,
              claimed.id());
          return claimed;
        });
  }

  private record Claimed(UUID id, boolean leaseExpired, int attempts) {}

  private void process(UUID id) {
    Request request =
        jdbc.queryForObject(
            """
            SELECT q.user_id, q.week_start, q.attempts, w.summary, w.picks, w.included_run_ids
            FROM weekly_report_requests q
            JOIN weekly_reports w ON w.user_id = q.user_id AND w.week_start = q.week_start
            WHERE q.id = ?""",
            (rs, rowNum) ->
                new Request(
                    rs.getObject("user_id", UUID.class),
                    rs.getObject("week_start", LocalDate.class),
                    rs.getInt("attempts"),
                    rs.getString("summary"),
                    rs.getString("picks"),
                    uuids(rs.getArray("included_run_ids"))),
            id);
    Objects.requireNonNull(request);
    WeeklyConsentGate.Verdict verdict = consent.check(request.userId(), request.runIds());
    if (!verdict.allowed()) {
      finish(id, WeeklyAiStatus.NO_CONSENT, verdict.failureReason(), null, null, null);
      return;
    }
    if (consent.itemsVersionBlocks()) {
      finish(id, WeeklyAiStatus.PAUSED, WeeklyConsentGate.ITEMS_VERSION_REASON, null, null, null);
      return;
    }
    if (!settings.enabled()) {
      finish(id, WeeklyAiStatus.PAUSED, WeeklyReportService.PAUSED_REASON, null, null, null);
      return;
    }
    if (pendingConsentGuard.blocks(provider)) {
      finish(id, WeeklyAiStatus.PAUSED, InputItemsPendingConsentGuard.REASON, null, null, null);
      return;
    }
    Set<UUID> included = Set.copyOf(request.runIds());
    List<WeeklyRun> runs =
        targets.targetRuns(request.userId(), request.weekStart()).stream()
            .filter(run -> included.contains(run.runId()))
            .toList();
    if (runs.size() != included.size()) {
      // 집계 뒤 run이 지워졌거나 무효가 됐다. 저장된 수치와 맞지 않는 입력은 보내지 않는다.
      finish(id, WeeklyAiStatus.FAILED, RUN_INCOMPLETE, null, null, null);
      return;
    }
    WeeklyReportInput input = input(request, runs);
    RenderedPrompt prompt = prompts.renderWeekly(input);
    int attempt = request.attempts() + 1;
    Instant sentAt = clock.instant();
    transaction.executeWithoutResult(
        tx ->
            jdbc.update(
                """
                UPDATE weekly_report_requests
                SET input_summary = CASE WHEN purged_at IS NULL THEN CAST(? AS jsonb) ELSE NULL END,
                    consent_id = ?, consent_text_version = ?,
                    prompt_version = ?, input_items_version = ?, validator_version = ?, coach_rules_version = ?,
                    provider_name = ?,
                    attempts = attempts + 1, first_sent_at = COALESCE(first_sent_at, ?), last_sent_at = ?
                WHERE id = ?""",
                json(input),
                verdict.consentId(),
                verdict.consentTextVersion(),
                prompt.promptVersion(),
                items.version(),
                WeeklyOutputValidator.VERSION,
                coachRules.getVersion(),
                provider.name(),
                utc(sentAt),
                utc(sentAt),
                id));

    ProviderOutcome outcome =
        provider.generate(new ProviderRequest(id, attempt, prompt, properties.gmsTimeout()));
    switch (outcome) {
      case ProviderOutcome.Failure failure ->
          finish(
              id,
              failure.kind() == FailureKind.TIMEOUT
                  ? WeeklyAiStatus.TIMED_OUT
                  : WeeklyAiStatus.FAILED,
              failure.kind().name(),
              null,
              null,
              null);
      case ProviderOutcome.Success success -> {
        // 호출하는 사이 동의를 철회했으면 응답 원문·검사 결과·AI 글을 저장하지 않는다.
        WeeklyConsentGate.Verdict afterCall = consent.check(request.userId(), request.runIds());
        if (!afterCall.allowed()) {
          finish(id, WeeklyAiStatus.NO_CONSENT, afterCall.failureReason(), null, null, null);
          return;
        }
        WeeklyValidationOutcome checked =
            validator.validate(success.rawText(), success.parsed(), input);
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("passed", checked.passedSteps());
        switch (checked) {
          case WeeklyValidationOutcome.Passed passed ->
              finish(id, WeeklyAiStatus.GENERATED, null, passed.sections(), success, report);
          case WeeklyValidationOutcome.Rejected rejected -> {
            report.put("failed", rejected.reason());
            report.put("detail", rejected.detail());
            finish(id, WeeklyAiStatus.REJECTED, rejected.reason(), null, success, report);
          }
        }
      }
    }
  }

  private WeeklyReportInput input(Request request, List<WeeklyRun> runs) {
    WeeklySummary summary = read(request.summary(), new TypeReference<>() {});
    List<WeeklyPick> picks = read(request.picks(), new TypeReference<>() {});
    Map<UUID, Integer> stageRunOrdinals = new HashMap<>();
    for (WeeklyPick pick : picks) {
      runs.stream()
          .filter(run -> run.runId().equals(pick.runId()))
          .findFirst()
          .ifPresent(
              run -> {
                Integer ordinal = planReader.stageRunOrdinal(request.userId(), run);
                if (ordinal != null) {
                  stageRunOrdinals.put(run.runId(), ordinal);
                }
              });
    }
    return assembler.assemble(
        runs,
        summary,
        picks,
        new WeeklyReportInputAssembler.Context(
            planReader.plan(request.userId(), request.weekStart().plusWeeks(1), runs),
            planReader.experience(request.userId()),
            properties.maxRunLines(),
            stageRunOrdinals));
  }

  // 요청 행을 최종 상태로 닫고 앱에 보일 리포트 행의 AI 상태를 바꾼다. 운영자가 감춘 리포트는 건드리지 않는다.
  private void finish(
      UUID id,
      WeeklyAiStatus status,
      @Nullable String failureReason,
      @Nullable WeeklyAiSections sections,
      @Nullable ProviderOutcome.Success success,
      @Nullable Map<String, Object> validation) {
    Instant now = clock.instant();
    transaction.executeWithoutResult(
        tx -> {
          Owner owner =
              jdbc.queryForObject(
                  "SELECT user_id, week_start, first_sent_at FROM weekly_report_requests WHERE id = ?",
                  (rs, rowNum) ->
                      new Owner(
                          rs.getObject("user_id", UUID.class),
                          rs.getObject("week_start", LocalDate.class),
                          rs.getObject("first_sent_at", OffsetDateTime.class)),
                  id);
          Objects.requireNonNull(owner);
          UUID userId = owner.userId();
          LocalDate weekStart = owner.weekStart();
          Long latencyMs =
              owner.firstSentAt() == null
                  ? null
                  : Duration.between(owner.firstSentAt().toInstant(), now).toMillis();
          jdbc.update(
              """
              UPDATE weekly_report_requests
              SET status = ?, completed_at = ?, latency_ms = ?, failure_reason = ?,
                  validation = CASE WHEN purged_at IS NULL THEN CAST(? AS jsonb) ELSE NULL END,
                  raw_response = CASE WHEN purged_at IS NULL THEN ? ELSE NULL END,
                  provider_model = ?, lease_until = NULL, next_attempt_at = NULL
              WHERE id = ?""",
              status.name(),
              utc(now),
              latencyMs,
              failureReason,
              validation == null ? null : json(validation),
              success == null ? null : success.rawText(),
              success == null ? null : success.model(),
              id);
          changeLog.lockAccount(userId);
          long next =
              Objects.requireNonNull(
                  jdbc.queryForObject(
                      "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM weekly_reports WHERE user_id = ?",
                      Long.class,
                      userId));
          jdbc.update(
              """
              UPDATE weekly_reports
              SET ai_status = ?, ai_sections = CAST(? AS jsonb), revision = revision + 1,
                  change_seq = ?, updated_at = ?
              WHERE user_id = ? AND week_start = ? AND ai_status <> 'HIDDEN'""",
              status.name(),
              status == WeeklyAiStatus.GENERATED && sections != null ? json(sections) : null,
              next,
              utc(now),
              userId,
              weekStart);
        });
  }

  private static List<UUID> uuids(Array array) throws SQLException {
    return Arrays.asList((UUID[]) array.getArray());
  }

  private <T> T read(String json, TypeReference<T> type) {
    try {
      return objectMapper.readValue(json, type);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("주간 리포트 행을 읽지 못했다", e);
    }
  }

  private String json(Object value) {
    try {
      return objectMapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }

  private static OffsetDateTime utc(Instant instant) {
    return instant.atOffset(ZoneOffset.UTC);
  }

  private record Owner(UUID userId, LocalDate weekStart, @Nullable OffsetDateTime firstSentAt) {}

  private record Request(
      UUID userId,
      LocalDate weekStart,
      int attempts,
      String summary,
      String picks,
      List<UUID> runIds) {}
}
