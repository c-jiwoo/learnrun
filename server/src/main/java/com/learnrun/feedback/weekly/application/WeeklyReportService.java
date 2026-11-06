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
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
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
 *
 * <p>늦은 run이 들어오면 {@link #regenerate}가 같은 행의 수치·카드·포함 run을 다시 계산하고 다음 회차 요청을 만든다(FR-013, research
 * R4·R5). 알림 상태는 건드리지 않아 알림을 다시 보내지 않는다.
 */
@Slf4j
@Service
public class WeeklyReportService {
  static final String PAUSED_REASON = "PAUSED";

  /** 다시 만들기로 대기 중이던 앞 회차 요청을 닫을 때의 사유. 외부 호출 없이 끝난다. */
  static final String SUPERSEDED_REASON = "SUPERSEDED";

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
    Start start = start(userId, runIds);
    Boolean created =
        transaction.execute(
            tx -> insert(userId, weekStart, zone, now, summary, picks, runIds, start));
    return Boolean.TRUE.equals(created) ? Outcome.CREATED : Outcome.EXISTS;
  }

  /**
   * 늦은 run 확인을 기다리는 리포트의 소속 주. 감춘 리포트와 다시 만들기 횟수를 다 쓴 리포트는 빼고, {@code since} 이전 주는 늦은 run 창이 끝나 보지
   * 않는다.
   *
   * @param today 사용자 zone 기준 오늘. {@code last_checked_on}이 이보다 앞인 행만 고른다
   */
  public List<LocalDate> uncheckedWeeks(UUID userId, LocalDate today, LocalDate since) {
    return jdbc.queryForList(
        """
        SELECT week_start FROM weekly_reports
        WHERE user_id = ? AND week_start >= ? AND ai_status <> 'HIDDEN' AND regenerated_count < ?
          AND (last_checked_on IS NULL OR last_checked_on < ?)
        ORDER BY week_start""",
        LocalDate.class,
        userId,
        since,
        properties.maxRegenerations(),
        today);
  }

  /** 오늘 확인을 마쳤다고 남긴다. 같은 날 다음 tick은 이 리포트를 다시 보지 않는다. */
  public void markChecked(UUID userId, LocalDate weekStart, LocalDate today) {
    jdbc.update(
        """
        UPDATE weekly_reports SET last_checked_on = ?
        WHERE user_id = ? AND week_start = ? AND (last_checked_on IS NULL OR last_checked_on < ?)""",
        today,
        userId,
        weekStart,
        today);
  }

  /**
   * 리포트에 없던 대상 run이 있으면 그 주 리포트를 다시 만든다(FR-013). 현재 동의가 현재 문구 버전이 아니거나, 감췄거나, 다시 만들기 횟수를 다 썼거나, 새
   * 대상 run이 없으면 아무것도 바꾸지 않는다. 수치·카드·포함 run·집계 기준 시각을 다시 계산하고, 동의·생성 중지를 다시 판정해 다음 회차 요청을 만든다. 시도
   * 마감은 행에 남긴 zone으로 {@code now}부터 다시 센다. 처음 만든 시각과 알림 상태는 그대로 둔다.
   *
   * @param today 사용자 zone 기준 오늘. 다시 만들면 {@code last_checked_on}도 이 날짜로 남긴다
   * @return 다시 만들었으면 true
   */
  public boolean regenerate(UUID userId, LocalDate weekStart, LocalDate today, Instant now) {
    if (!consent.currentlyGranted(userId)) {
      return false;
    }
    List<WeeklyRun> runs = targets.targetRuns(userId, weekStart);
    List<UUID> runIds = runs.stream().map(WeeklyRun::runId).toList();
    Set<UUID> included = Set.copyOf(includedRunIds(userId, weekStart));
    if (runs.isEmpty() || included.containsAll(runIds)) {
      return false;
    }
    WeeklySummary summary =
        calculator.calculate(
            runs, guide(userId, weekStart), targets.targetRuns(userId, weekStart.minusWeeks(1)));
    List<WeeklyPick> picks = picker.pick(runs);
    Start start = start(userId, runIds);
    return Boolean.TRUE.equals(
        transaction.execute(
            tx -> update(userId, weekStart, today, now, summary, picks, runIds, start)));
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

  // 생성·다시 만들기 시점의 AI 상태 판정. run 동의 → 입력 항목 버전 → 생성 중지 순이다.
  private Start start(UUID userId, List<UUID> runIds) {
    WeeklyConsentGate.Verdict verdict = consent.check(userId, runIds);
    if (!verdict.allowed()) {
      return new Start(WeeklyAiStatus.NO_CONSENT, verdict.failureReason(), verdict);
    }
    if (consent.itemsVersionBlocks()) {
      return new Start(WeeklyAiStatus.PAUSED, WeeklyConsentGate.ITEMS_VERSION_REASON, verdict);
    }
    if (!settings.enabled()) {
      return new Start(WeeklyAiStatus.PAUSED, PAUSED_REASON, verdict);
    }
    return new Start(WeeklyAiStatus.PENDING, null, verdict);
  }

  private record Start(
      WeeklyAiStatus status, @Nullable String reason, WeeklyConsentGate.Verdict verdict) {}

  // 처음 만든 날의 확인은 끝난 것으로 둔다. generate-at 전에 만들었으면 그날 generate-at에 처음 확인한다.
  private LocalDate checkedOn(ZoneId zone, Instant now) {
    LocalDate local = now.atZone(zone).toLocalDate();
    return now.atZone(zone).toLocalTime().isBefore(properties.generateAt())
        ? local.minusDays(1)
        : local;
  }

  private boolean insert(
      UUID userId,
      LocalDate weekStart,
      ZoneId zone,
      Instant now,
      WeeklySummary summary,
      List<WeeklyPick> picks,
      List<UUID> runIds,
      Start start) {
    long next = nextChangeSeq(userId);
    int inserted =
        jdbc.update(
            """
            INSERT INTO weekly_reports (user_id, week_start, zone_id, summary, picks, included_run_ids,
                ai_status, ai_sections, aggregated_at, first_generated_at, regenerated_count, last_checked_on,
                notify_state, revision, change_seq, updated_at)
            VALUES (?, ?, ?, CAST(? AS jsonb), CAST(? AS jsonb), ?, ?, NULL, ?, ?, 0, ?, 'WAITING', 0, ?, ?)
            ON CONFLICT (user_id, week_start) DO NOTHING""",
            userId,
            weekStart,
            zone.getId(),
            json(summary),
            json(picks),
            uuidArray(runIds),
            start.status().name(),
            utc(now),
            utc(now),
            checkedOn(zone, now),
            next,
            utc(now));
    if (inserted == 0) {
      return false;
    }
    insertRequest(userId, weekStart, 0, zone, now, start);
    return true;
  }

  // 감춘 행·횟수를 다 쓴 행은 고치지 않는다. 다른 scheduler가 먼저 다시 만들었으면 regenerated_count 조건에 걸려 0행이다.
  private boolean update(
      UUID userId,
      LocalDate weekStart,
      LocalDate today,
      Instant now,
      WeeklySummary summary,
      List<WeeklyPick> picks,
      List<UUID> runIds,
      Start start) {
    long next = nextChangeSeq(userId);
    List<Regenerated> rows =
        jdbc.query(
            """
            UPDATE weekly_reports
            SET summary = CAST(? AS jsonb), picks = CAST(? AS jsonb), included_run_ids = ?,
                ai_status = ?, ai_sections = NULL, aggregated_at = ?,
                regenerated_count = regenerated_count + 1, last_checked_on = ?,
                revision = revision + 1, change_seq = ?, updated_at = ?
            WHERE user_id = ? AND week_start = ? AND ai_status <> 'HIDDEN' AND regenerated_count < ?
            RETURNING regenerated_count, zone_id""",
            (rs, rowNum) ->
                new Regenerated(rs.getInt("regenerated_count"), ZoneId.of(rs.getString("zone_id"))),
            json(summary),
            json(picks),
            uuidArray(runIds),
            start.status().name(),
            utc(now),
            today,
            next,
            utc(now),
            userId,
            weekStart,
            properties.maxRegenerations());
    if (rows.isEmpty()) {
      return false;
    }
    // 앞 회차가 아직 대기 중이면 외부로 보내지 않고 닫는다. 이미 부르는 중인 요청은 worker가 리포트 행을 덮지 않는다.
    jdbc.update(
        """
        UPDATE weekly_report_requests
        SET status = 'FAILED', completed_at = ?, failure_reason = ?, next_attempt_at = NULL
        WHERE user_id = ? AND week_start = ? AND status = 'PENDING'""",
        utc(now),
        SUPERSEDED_REASON,
        userId,
        weekStart);
    Regenerated row = rows.get(0);
    insertRequest(userId, weekStart, row.generation(), row.zone(), now, start);
    return true;
  }

  private record Regenerated(int generation, ZoneId zone) {}

  private long nextChangeSeq(UUID userId) {
    changeLog.lockAccount(userId);
    return Objects.requireNonNull(
        jdbc.queryForObject(
            "SELECT COALESCE(MAX(change_seq), 0) + 1 FROM weekly_reports WHERE user_id = ?",
            Long.class,
            userId));
  }

  private void insertRequest(
      UUID userId, LocalDate weekStart, int generation, ZoneId zone, Instant now, Start start) {
    WeeklyAiStatus status = start.status();
    WeeklyConsentGate.Verdict verdict = start.verdict();
    jdbc.update(
        """
        INSERT INTO weekly_report_requests (id, user_id, week_start, generation, status, consent_id,
            consent_text_version, prompt_version, input_items_version, validator_version, coach_rules_version,
            attempts, created_at, completed_at, deadline_at, failure_reason, provider_name)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?, ?)""",
        UUID.randomUUID(),
        userId,
        weekStart,
        generation,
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
        start.reason(),
        provider.name());
  }

  private List<UUID> includedRunIds(UUID userId, LocalDate weekStart) {
    List<List<UUID>> rows =
        jdbc.query(
            "SELECT included_run_ids FROM weekly_reports WHERE user_id = ? AND week_start = ?",
            (rs, rowNum) -> Arrays.asList((UUID[]) rs.getArray(1).getArray()),
            userId,
            weekStart);
    return rows.isEmpty() ? List.of() : rows.get(0);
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
