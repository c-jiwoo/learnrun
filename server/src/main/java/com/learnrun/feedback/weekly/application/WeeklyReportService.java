package com.learnrun.feedback.weekly.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.feedback.port.FeedbackProvider;
import com.learnrun.feedback.prompt.PromptTemplateRegistry;
import com.learnrun.feedback.weekly.WeeklyReportProperties;
import com.learnrun.feedback.weekly.input.WeeklyInputItemsFile;
import com.learnrun.feedback.weekly.schedule.WeeklyTargetQuery;
import com.learnrun.feedback.weekly.summary.ReviewPicker;
import com.learnrun.feedback.weekly.summary.WeeklyGuide;
import com.learnrun.feedback.weekly.summary.WeeklyPick;
import com.learnrun.feedback.weekly.summary.WeeklyRun;
import com.learnrun.feedback.weekly.summary.WeeklySummary;
import com.learnrun.feedback.weekly.summary.WeeklySummaryCalculator;
import com.learnrun.feedback.weekly.validation.WeeklyOutputValidator;
import com.learnrun.shared.coach.CoachRules;
import com.learnrun.shared.sync.ChangeLogService;
import java.sql.Array;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 주간 리포트 행을 만든다(FR-010~FR-015, research R4~R7·R11). 수치 요약·짚어보기 카드는 여기서 서버 값으로 계산해 저장하고, AI 글은 요청 행을
 * 남겨 {@code WeeklyReportWorker}가 만든다.
 *
 * <p>사용자·소속 주마다 행은 하나다({@code INSERT ... ON CONFLICT DO NOTHING}, FR-012). 현재 동의가 현재 문구 버전이 아니면 수치
 * 요약을 포함해 아무것도 만들지 않는다. 대상 run 중 하나라도 동의가 유효하지 않으면 AI 상태는 {@code NO_CONSENT}, 주간 생성이 멈춰 있으면 {@code
 * PAUSED}이고 외부 요청이 없다(FR-014·FR-027).
 */
@Slf4j
@Service
public class WeeklyReportService {
  static final String PAUSED_REASON = "PAUSED";

  private final JdbcTemplate jdbc;
  private final TransactionTemplate transaction;
  private final ObjectMapper objectMapper;
  private final WeeklyTargetQuery targets;
  private final WeeklySummaryCalculator calculator;
  private final ReviewPicker picker;
  private final WeeklyConsentGate consent;
  private final WeeklyGenerationSettings settings;
  private final ChangeLogService changeLog;
  private final WeeklyReportProperties properties;
  private final WeeklyInputItemsFile items;
  private final CoachRules coachRules;
  private final FeedbackProvider provider;

  public WeeklyReportService(
      JdbcTemplate jdbc,
      TransactionTemplate transaction,
      ObjectMapper objectMapper,
      WeeklyTargetQuery targets,
      WeeklySummaryCalculator calculator,
      ReviewPicker picker,
      WeeklyConsentGate consent,
      WeeklyGenerationSettings settings,
      ChangeLogService changeLog,
      WeeklyReportProperties properties,
      WeeklyInputItemsFile items,
      CoachRules coachRules,
      @Qualifier("weeklyReportProvider") FeedbackProvider provider) {
    this.jdbc = jdbc;
    this.transaction = transaction;
    this.objectMapper = objectMapper;
    this.targets = targets;
    this.calculator = calculator;
    this.picker = picker;
    this.consent = consent;
    this.settings = settings;
    this.changeLog = changeLog;
    this.properties = properties;
    this.items = items;
    this.coachRules = coachRules;
    this.provider = provider;
  }

  /** 처리 결과. {@link #CREATED}만 행을 새로 만들었다. */
  public enum Outcome {
    CREATED,
    EXISTS,
    NO_CONSENT,
    NO_RUNS
  }

  /**
   * 그 주 리포트가 없으면 만든다. 이미 있으면 아무것도 바꾸지 않는다.
   *
   * @param zone 지금 사용자 시간대. 행에 남겨 알림 시각·시도 마감 계산에 쓴다
   */
  public Outcome createIfAbsent(UUID userId, LocalDate weekStart, ZoneId zone, Instant now) {
    if (exists(userId, weekStart)) {
      return Outcome.EXISTS;
    }
    if (!consent.currentlyGranted(userId)) {
      return Outcome.NO_CONSENT;
    }
    List<WeeklyRun> runs = targets.targetRuns(userId, weekStart);
    if (runs.isEmpty()) {
      return Outcome.NO_RUNS;
    }
    WeeklySummary summary =
        calculator.calculate(
            runs, guide(userId, weekStart), targets.targetRuns(userId, weekStart.minusWeeks(1)));
    List<WeeklyPick> picks = picker.pick(runs);
    List<UUID> runIds = runs.stream().map(WeeklyRun::runId).toList();
    WeeklyConsentGate.Verdict verdict = consent.check(userId, runIds);
    WeeklyAiStatus status;
    String reason;
    if (!verdict.allowed()) {
      status = WeeklyAiStatus.NO_CONSENT;
      reason = verdict.failureReason();
    } else if (consent.itemsVersionBlocks()) {
      status = WeeklyAiStatus.PAUSED;
      reason = WeeklyConsentGate.ITEMS_VERSION_REASON;
    } else if (!settings.enabled()) {
      status = WeeklyAiStatus.PAUSED;
      reason = PAUSED_REASON;
    } else {
      status = WeeklyAiStatus.PENDING;
      reason = null;
    }
    Boolean created =
        transaction.execute(
            tx ->
                insert(
                    userId, weekStart, zone, now, summary, picks, runIds, status, reason, verdict));
    return Boolean.TRUE.equals(created) ? Outcome.CREATED : Outcome.EXISTS;
  }

  /** {@code max(만든 날 사용자 zone의 deadline-at, 만든 시각 + attempt-window)}(spec FR-026, research R10). */
  public Instant deadline(ZoneId zone, Instant createdAt) {
    Instant dayDeadline =
        createdAt
            .atZone(zone)
            .toLocalDate()
            .atTime(properties.deadlineAt())
            .atZone(zone)
            .toInstant();
    Instant window = createdAt.plus(properties.attemptWindow());
    return dayDeadline.isAfter(window) ? dayDeadline : window;
  }

  private boolean insert(
      UUID userId,
      LocalDate weekStart,
      ZoneId zone,
      Instant now,
      WeeklySummary summary,
      List<WeeklyPick> picks,
      List<UUID> runIds,
      WeeklyAiStatus status,
      @Nullable String reason,
      WeeklyConsentGate.Verdict verdict) {
    changeLog.lockAccount(userId);
    long next =
        Objects.requireNonNull(
            jdbc.queryForObject(
                "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM weekly_reports WHERE user_id = ?",
                Long.class,
                userId));
    int inserted =
        jdbc.update(
            """
            INSERT INTO weekly_reports (user_id, week_start, zone_id, summary, picks, included_run_ids,
                ai_status, ai_sections, aggregated_at, first_generated_at, regenerated_count, notify_state,
                revision, change_seq, updated_at)
            VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, NULL, ?, ?, 0, 'WAITING', 0, ?, ?)
            ON CONFLICT (user_id, week_start) DO NOTHING""",
            userId,
            weekStart,
            zone.getId(),
            json(summary),
            json(picks),
            uuidArray(runIds),
            status.name(),
            utc(now),
            utc(now),
            next,
            utc(now));
    if (inserted == 0) {
      return false;
    }
    jdbc.update(
        """
        INSERT INTO weekly_report_requests (id, user_id, week_start, generation, status, consent_id,
            consent_text_version, prompt_version, input_items_version, validator_version, coach_rules_version,
            attempts, created_at, completed_at, deadline_at, failure_reason, provider_name)
        VALUES (?, ?, ?, 0, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?)""",
        UUID.randomUUID(),
        userId,
        weekStart,
        status.name(),
        verdict.consentId(),
        verdict.consentTextVersion(),
        PromptTemplateRegistry.WEEKLY_PROMPT_VERSION,
        items.version(),
        WeeklyOutputValidator.VERSION,
        coachRules.getVersion(),
        utc(now),
        status.isFinal() ? utc(now) : null,
        utc(deadline(zone, now)),
        reason,
        provider.name());
    return true;
  }

  private boolean exists(UUID userId, LocalDate weekStart) {
    return Boolean.TRUE.equals(
        jdbc.queryForObject(
            "SELECT EXISTS (SELECT 1 FROM weekly_reports WHERE user_id = ? AND week_start = ?)",
            Boolean.class,
            userId,
            weekStart));
  }

  // 004 가이드 행. 스테이지 상태가 없던 주는 행이 없다.
  @Nullable
  private WeeklyGuide guide(UUID userId, LocalDate weekStart) {
    List<WeeklyGuide> rows =
        jdbc.query(
            "SELECT weekly_frequency, completed_runs FROM weekly_run_guides WHERE user_id = ? AND week_start = ?",
            (rs, rowNum) ->
                new WeeklyGuide(rs.getInt("weekly_frequency"), rs.getInt("completed_runs")),
            userId,
            weekStart);
    return rows.isEmpty() ? null : rows.get(0);
  }

  private Array uuidArray(List<UUID> ids) {
    return jdbc.execute(
        (ConnectionCallback<Array>)
            connection -> createArray(connection, ids.toArray(UUID[]::new)));
  }

  private static Array createArray(Connection connection, UUID[] ids) throws SQLException {
    return connection.createArrayOf("uuid", ids);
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
}
