package com.learnrun.admin.users;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.learnrun.admin.AdminErrorCodes;
import com.learnrun.admin.AdminProperties;
import com.learnrun.admin.audit.AdminAuditService;
import com.learnrun.admin.audit.AuditKind;
import com.learnrun.admin.auth.AuthenticatedOperator;
import com.learnrun.consent.ConsentKind;
import com.learnrun.consent.ConsentPolicyService;
import com.learnrun.consent.EffectiveConsent;
import com.learnrun.consent.EffectiveStatus;
import com.learnrun.milestone.DistanceMilestoneService;
import com.learnrun.milestone.MilestoneModels;
import com.learnrun.run.BatchItemResult;
import com.learnrun.run.BatchItemStatus;
import com.learnrun.run.BatchResult;
import com.learnrun.run.RunBatch;
import com.learnrun.run.RunMutation;
import com.learnrun.run.RunSyncService;
import com.learnrun.shared.contract.ContractVersion;
import com.learnrun.shared.error.ApiException;
import com.learnrun.shared.error.BusinessRuleException;
import com.learnrun.shared.error.ErrorCodes;
import com.learnrun.shared.error.ValidationException;
import com.learnrun.shared.event.RunSection;
import com.learnrun.shared.model.Axis;
import com.learnrun.stage.FoundationRepository;
import com.learnrun.stage.StageState;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * QA용 러닝 기록 넣기(S15P31E104-623). 앱이 run을 올리는 {@link RunSyncService#sync} 경로로
 * start·tracking·report·judgement를 차례로 보내므로 XP·AI 피드백 요청·주간 리포트 입력·앱 내려받기(GET /me/runs)가 실제 run과 같게
 * 생긴다. 앱은 다른 기기에서 내려받은 run으로 거리 이정표를 만들지 않으므로(SYNC_RESTORE), 넣은 run이 넘은 이정표는 앱이 올리는 {@link
 * DistanceMilestoneService#sync}로 서버가 대신 만든다.
 *
 * <p>run마다 트랜잭션이 따로라 중간에 실패하면 앞서 넣은 run은 남는다. 실패 감사 로그의 code로 알 수 있고, 남은 run은 {@code
 * admin_qa_runs}로 찾는다. 스테이지 진행(승급·주간 완료 횟수)은 앱이 기반 상태로 올리는 값이라 바뀌지 않는다.
 */
@Service
public class AdminQaRunService {
  static final double MIN_DISTANCE_KM = 0.1;
  static final double MAX_DISTANCE_KM = 42.195;
  static final int MIN_DURATION_MINUTES = 1;
  static final int MAX_DURATION_MINUTES = 360;
  static final int MAX_COUNT = 20;
  static final int MAX_INTERVAL_DAYS = 14;

  /** 1km 2분 30초보다 빠르거나 20분보다 느린 기록은 받지 않는다. */
  static final double MIN_PACE_SEC_PER_KM = 150;

  static final double MAX_PACE_SEC_PER_KM = 1200;

  static final Duration MAX_AGE = Duration.ofDays(365);

  private final AdminProperties properties;
  private final RunSyncService runs;
  private final DistanceMilestoneService milestones;
  private final FoundationRepository foundation;
  private final ConsentPolicyService consents;
  private final AdminAuditService audit;
  private final JdbcTemplate jdbc;
  private final ObjectMapper objectMapper;
  private final Clock clock;
  private final TransactionTemplate transactions;

  public AdminQaRunService(
      AdminProperties properties,
      RunSyncService runs,
      DistanceMilestoneService milestones,
      FoundationRepository foundation,
      ConsentPolicyService consents,
      AdminAuditService audit,
      JdbcTemplate jdbc,
      ObjectMapper objectMapper,
      Clock clock,
      PlatformTransactionManager transactionManager) {
    this.properties = properties;
    this.runs = runs;
    this.milestones = milestones;
    this.foundation = foundation;
    this.consents = consents;
    this.audit = audit;
    this.jdbc = jdbc;
    this.objectMapper = objectMapper;
    this.clock = clock;
    this.transactions = new TransactionTemplate(transactionManager);
  }

  public ActionRequests.InjectRunsResult injectRuns(
      AuthenticatedOperator operator,
      UUID userId,
      ActionRequests.InjectRuns request,
      String traceId) {
    if (!properties.qaRunsEnabled()) {
      throw new ApiException(
          HttpStatus.FORBIDDEN, AdminErrorCodes.QA_RUNS_DISABLED, "이 서버에서는 러닝 기록 넣기를 쓸 수 없어요.");
    }
    String reason = AdminUserActionService.reason(request.reason());
    return audited(
        operator,
        userId,
        reason,
        () -> {
          List<Instant> starts = check(request);
          StageState stage = target(userId);
          // 넣기 전 누적 거리. 이정표는 넣은 run을 이 값 위에 차례로 더해 계산한다.
          double before = completedDistance(userId);
          UUID aiConsent = request.aiFeedback() ? aiConsent(userId) : null;
          double distanceMeters = request.distanceKm() * 1000.0;
          long movingMs = request.durationMinutes() * 60_000L;
          List<UUID> runIds = new ArrayList<>();
          for (int i = 0; i < starts.size(); i++) {
            QaRunFactory.Plan plan =
                QaRunFactory.plan(stage, starts.get(i), distanceMeters, movingMs, i, aiConsent);
            UUID runId = UUID.randomUUID();
            upload(userId, runId, plan, traceId);
            mark(runId, operator);
            runIds.add(runId);
          }
          List<String> keys = createMilestones(userId, before, runIds, distanceMeters, traceId);
          transactions.executeWithoutResult(
              status -> audit.record(operator, AuditKind.INJECT_RUNS, userId, reason));
          return new ActionRequests.InjectRunsResult(runIds, keys);
        });
  }

  /** 범위를 확인하고 시작 시각을 이른 것부터 돌려준다. 같은 시각에 하루 이상 간격이라 run끼리 겹치지 않는다. */
  private List<Instant> check(ActionRequests.InjectRuns r) {
    if (!(r.distanceKm() >= MIN_DISTANCE_KM && r.distanceKm() <= MAX_DISTANCE_KM)) {
      throw invalid("distanceKm", "거리는 " + MIN_DISTANCE_KM + "~" + MAX_DISTANCE_KM + "km로 적어 주세요.");
    }
    if (r.durationMinutes() < MIN_DURATION_MINUTES || r.durationMinutes() > MAX_DURATION_MINUTES) {
      throw invalid(
          "durationMinutes",
          "시간은 " + MIN_DURATION_MINUTES + "~" + MAX_DURATION_MINUTES + "분으로 적어 주세요.");
    }
    double pace = r.durationMinutes() * 60.0 / r.distanceKm();
    if (pace < MIN_PACE_SEC_PER_KM || pace > MAX_PACE_SEC_PER_KM) {
      throw invalid("durationMinutes", "페이스가 1km 2분 30초~20분 안에 들도록 거리와 시간을 맞춰 주세요.");
    }
    if (r.count() < 1 || r.count() > MAX_COUNT) {
      throw invalid("count", "개수는 1~" + MAX_COUNT + "개로 적어 주세요.");
    }
    if (r.intervalDays() < 1 || r.intervalDays() > MAX_INTERVAL_DAYS) {
      throw invalid("intervalDays", "간격은 1~" + MAX_INTERVAL_DAYS + "일로 적어 주세요.");
    }
    Instant now = clock.instant();
    Instant latest = r.latestStartedAt().truncatedTo(ChronoUnit.SECONDS);
    if (latest.plus(Duration.ofMinutes(r.durationMinutes())).isAfter(now)) {
      throw invalid("latestStartedAt", "지금보다 먼저 끝나는 시작 시각을 골라 주세요.");
    }
    List<Instant> starts = new ArrayList<>();
    for (int i = r.count() - 1; i >= 0; i--) {
      starts.add(latest.minus(Duration.ofDays((long) i * r.intervalDays())));
    }
    if (starts.getFirst().isBefore(now.minus(MAX_AGE))) {
      throw invalid("latestStartedAt", "가장 이른 기록이 1년 안에 들도록 시작 시각·개수·간격을 줄여 주세요.");
    }
    return starts;
  }

  /** 정상 계정이고 스테이지가 있어야 한다. 유지 달리기는 현재 스테이지 목표로 넣는다. */
  private StageState target(UUID userId) {
    List<String> status =
        jdbc.queryForList("SELECT status FROM users WHERE id = ?", String.class, userId);
    if (status.isEmpty()) {
      throw new ApiException(HttpStatus.NOT_FOUND, AdminErrorCodes.USER_NOT_FOUND, "찾는 유저가 없어요.");
    }
    if (!"ACTIVE".equals(status.getFirst())) {
      throw new BusinessRuleException(AdminErrorCodes.USER_NOT_ACTIVE, "정상 계정에만 넣을 수 있어요.");
    }
    StageState stage = foundation.load(userId).stage();
    if (stage == null) {
      throw new BusinessRuleException(
          AdminErrorCodes.STAGE_NOT_READY, "아직 스테이지가 없는 계정이에요. 앱에서 첫 측정을 마친 뒤 넣어 주세요.");
    }
    if (stage.axis() != Axis.DURATION && stage.axis() != Axis.DISTANCE) {
      throw new BusinessRuleException(
          AdminErrorCodes.STAGE_NOT_READY, "예전 기록 축(" + stage.axis() + ") 스테이지라 넣을 수 없어요.");
    }
    return stage;
  }

  @Nullable
  private UUID aiConsent(UUID userId) {
    return consents.effective(userId).stream()
        .filter(c -> c.kind() == ConsentKind.AI_FEEDBACK && c.status() == EffectiveStatus.GRANTED)
        .map(EffectiveConsent::consentId)
        .findFirst()
        .orElse(null);
  }

  /** 앱처럼 영역마다 mutation을 하나씩 보낸다. 하나라도 반영되지 않으면 그 code로 실패한다. */
  private void upload(UUID userId, UUID runId, QaRunFactory.Plan plan, String traceId) {
    List<RunMutation> items =
        List.of(
            mutation(runId, RunSection.START, plan.start()),
            mutation(runId, RunSection.TRACKING, plan.tracking()),
            mutation(runId, RunSection.REPORT, plan.report()),
            mutation(runId, RunSection.JUDGEMENT, plan.judgement()));
    BatchResult result = runs.sync(userId, new RunBatch(ContractVersion.CURRENT, items), traceId);
    for (BatchItemResult item : result.results()) {
      if (item.status() != BatchItemStatus.APPLIED) throw rejected(item);
    }
  }

  private RunMutation mutation(UUID runId, RunSection section, Object payload) {
    return new RunMutation(
        UUID.randomUUID(), runId, section, 0L, objectMapper.valueToTree(payload));
  }

  private void mark(UUID runId, AuthenticatedOperator operator) {
    jdbc.update(
        "INSERT INTO admin_qa_runs (run_id, operator_email, injected_at) VALUES (?, ?, ?)",
        runId,
        operator.email(),
        clock.instant().truncatedTo(ChronoUnit.MILLIS).atOffset(ZoneOffset.UTC));
  }

  /** 앱 기록 탭 누적 거리와 같은 기준(완료 run, 무효 측정 제외)이다. */
  private double completedDistance(UUID userId) {
    return Objects.requireNonNull(
        jdbc.queryForObject(
            """
            SELECT coalesce(sum((r.tracking ->> 'distanceMeters')::double precision), 0)
            FROM runs r
            WHERE r.user_id = ? AND r.ended_at IS NOT NULL
              AND NOT EXISTS (SELECT 1 FROM measurement_results m
                              WHERE m.run_id = r.id AND m.user_id = r.user_id AND NOT m.valid)
            """,
            Double.class,
            userId));
  }

  /** 앱 MilestoneOnRunCompleted와 같은 계산이다. 넣기 전 누적 거리에 넣은 run을 시작 순서대로 더해 새로 넘은 대상을 만든다. */
  private List<String> createMilestones(
      UUID userId, double before, List<UUID> injected, double distanceMeters, String traceId) {
    double total = before;
    Set<String> existing =
        new HashSet<>(
            jdbc.queryForList(
                "SELECT target_key FROM distance_milestones WHERE user_id = ?",
                String.class,
                userId));
    Instant now = clock.instant().truncatedTo(ChronoUnit.MILLIS);
    List<MilestoneModels.Mutation> creates = new ArrayList<>();
    for (UUID runId : injected) {
      double after = total + distanceMeters;
      for (String key : DistanceMilestoneService.reachedTargets(total, after)) {
        if (!existing.add(key)) continue;
        creates.add(
            new MilestoneModels.Mutation(
                UUID.randomUUID(),
                MilestoneModels.Action.CREATE,
                new MilestoneModels.Create(
                    UUID.randomUUID(),
                    key,
                    DistanceMilestoneService.VERSION,
                    runId,
                    total,
                    after,
                    now),
                null,
                null));
      }
      total = after;
    }
    if (creates.isEmpty()) return List.of();
    BatchResult result =
        milestones.sync(userId, new MilestoneModels.Batch("1.0.0", List.copyOf(creates)), traceId);
    for (BatchItemResult item : result.results()) {
      if (item.status() != BatchItemStatus.APPLIED && item.status() != BatchItemStatus.DUPLICATE) {
        throw rejected(item);
      }
    }
    return creates.stream().map(m -> m.create().targetKey()).toList();
  }

  private static ApiException rejected(BatchItemResult item) {
    String code = item.error() == null ? ErrorCodes.INTERNAL_ERROR : item.error().error().code();
    return new BusinessRuleException(
        code,
        "기록을 저장하지 못했어요. 앞서 넣은 기록은 남아 있어요.",
        item.error() == null ? Map.of() : item.error().error().details());
  }

  private <T> T audited(
      AuthenticatedOperator operator, UUID userId, String reason, Supplier<T> action) {
    try {
      return action.get();
    } catch (ApiException e) {
      audit.recordFailure(operator, AuditKind.INJECT_RUNS, userId, reason, e.getCode());
      throw e;
    } catch (RuntimeException e) {
      audit.recordFailure(
          operator, AuditKind.INJECT_RUNS, userId, reason, ErrorCodes.INTERNAL_ERROR);
      throw e;
    }
  }

  private static ValidationException invalid(String field, String message) {
    return new ValidationException(message, Map.of("field", field));
  }
}
